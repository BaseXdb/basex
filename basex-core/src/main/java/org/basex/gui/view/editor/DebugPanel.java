package org.basex.gui.view.editor;

import static org.basex.core.Text.*;

import java.awt.*;
import java.io.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.*;

import javax.swing.*;
import javax.swing.Timer;
import javax.swing.event.*;
import javax.swing.text.StyleContext;
import javax.swing.tree.*;

import org.basex.core.locks.*;
import org.basex.core.users.*;
import org.basex.data.*;
import org.basex.gui.*;
import org.basex.gui.layout.*;
import org.basex.gui.listener.*;
import org.basex.io.*;
import org.basex.io.out.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.debug.*;
import org.basex.query.func.Function;
import org.basex.query.up.primitives.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.util.*;

/**
 * Panel with the call stack and the variables of a debugged query.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DebugPanel extends BaseXBack implements QueryDebugger {
  /** Number of recursive calls that are displayed one by one. */
  private static final int MAX_CALLS = 10;
  /** Delay until the panel is cleared after a query has been continued (milliseconds). */
  private static final int CLEAR_DELAY = 200;

  /** Editor view. */
  private final EditorView view;
  /** Splitter between calls and variables. */
  private final BaseXSplit split;
  /** Rows of the call stack. */
  private final DefaultListModel<Row> rows = new DefaultListModel<>();
  /** List with calls. */
  private final JList<Row> stack = new JList<>(rows);
  /** Tree with variables. */
  private final BaseXTree variables;
  /** Scroll pane with variables. */
  private final JScrollPane scroll;
  /** Button for resuming or pausing a query. */
  private final AbstractButton resume;
  /** Buttons for steps, and for running a query to the cursor. */
  private final AbstractButton[] steps;
  /** Button for stopping a query, or for closing the panel after a query has failed. */
  private final AbstractButton halt;
  /** Text field for expressions. */
  private final BaseXTextField expression;
  /** Expressions that are evaluated at each stop (latest first). */
  private final BaseXHistory watches;
  /** Tasks for the paused query; the evaluation is continued if a command is returned. */
  private final BlockingQueue<Supplier<Command>> tasks = new LinkedBlockingQueue<>();
  /** Timer for clearing the panel. */
  private final Timer clear;

  /** Debug session (can be {@code null}). */
  private volatile DebugSession session;
  /** Displayed stop (can be {@code null}). */
  private Stop stop;
  /** State of the last stop if it was caused by an error (can be {@code null}). */
  private Failure failure;
  /** Root of the displayed tree ({@code null} if the query has been continued). */
  private volatile DefaultMutableTreeNode root;

  /** Keys of the expanded entries. */
  private final HashSet<String> expanded = new HashSet<>();
  /** Key of the selected entry (can be {@code null}). */
  private String selected;
  /** Scroll position of the variables. */
  private Point position = new Point();
  /** Function whose variables were last displayed. */
  private String function = "";
  /** Displayed variables of each function at its last stop. */
  private final HashMap<String, HashMap<String, String>> values = new HashMap<>();
  /** Variables of the current function at its previous stop (can be {@code null}). */
  private HashMap<String, String> previous;

  /**
   * Row of the call stack.
   * @param frame call
   * @param index index of the call (0: innermost call)
   * @param calls number of recursive calls that are represented by this row
   */
  private record Row(Frame frame, int index, int calls) {
    @Override
    public String toString() {
      return calls > 1 ? frame.label() + " (\u00d7 " + calls + ')' : frame.toString();
    }
  }

  /**
   * Renderer for calls: function and location.
   */
  private static final class RowRenderer extends BaseXFileRenderer<Row> {
    /**
     * Constructor.
     */
    private RowRenderer() {
      super(false);
    }

    @Override
    protected void render(final Row row) {
      final Frame frame = row.frame;
      final IOFile file = frame.position().file();
      if(row.calls > 1 || frame.label().isEmpty()) set(file, row.toString(), "", "");
      else set(file, frame.label(), "", frame.location());
    }
  }

  /**
   * State at an error. Contains no values, as databases may be closed when the query has finished.
   * @param stop stop without variables
   * @param variables entries for the variables of each call
   * @param globals entries for the global variables of each call
   * @param sources debugged texts, indexed by their paths
   */
  private record Failure(Stop stop, List<List<DebugNode>> variables,
      List<List<DebugNode>> globals, Map<String, byte[]> sources) { }

  /**
   * Constructor.
   * @param view editor view
   */
  DebugPanel(final EditorView view) {
    this.view = view;
    layout(new BorderLayout(0, 4));
    setOpaque(false);

    final GUI gui = view.gui;
    watches = new BaseXHistory(GUIOptions.WATCHES, gui.gopts);
    resume = BaseXButton.get("c_pause", PAUSE, false, gui);
    resume.addActionListener(e -> resume());
    steps = new AbstractButton[] {
      BaseXButton.command(GUIMenuCmd.C_STEP_INTO, gui),
      BaseXButton.command(GUIMenuCmd.C_STEP_OVER, gui),
      BaseXButton.command(GUIMenuCmd.C_STEP_OUT, gui),
      BaseXButton.command(GUIMenuCmd.C_RUN_TO_CURSOR, gui)
    };
    final AbstractButton right = BaseXButton.get("c_panel_right", SHOW_RIGHT, true, gui);
    right.setSelected(gui.gopts.get(GUIOptions.DEBUGRIGHT));
    right.addActionListener(e -> {
      gui.gopts.invert(GUIOptions.DEBUGRIGHT);
      view.arrangeDebug();
      // keep the current expression visible
      SwingUtilities.invokeLater(() -> {
        if(paused()) position(stack.getSelectedValue());
      });
    });
    halt = BaseXButton.get("c_stop", STOP, false, gui);
    halt.addActionListener(e -> {
      if(failed()) view.debugged(null);
      else gui.stop();
    });

    final BaseXToolBar buttons = new BaseXToolBar();
    for(final AbstractButton step : steps) buttons.add(step);
    buttons.add(resume);
    buttons.add(halt);
    buttons.addSeparator();
    buttons.add(right);
    add(buttons, BorderLayout.NORTH);

    stack.setCellRenderer(new RowRenderer());
    stack.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    stack.addListSelectionListener(e -> {
      if(e.getValueIsAdjusting() || stop == null) return;
      final Row row = stack.getSelectedValue();
      if(row != null && row.calls > 1) {
        // show all calls; the first one stays selected
        final ArrayList<Row> list = new ArrayList<>();
        for(int c = 0; c < row.calls; c++) {
          list.add(new Row(stop.frames().get(row.index + c), row.index + c, 1));
        }
        final int index = stack.getSelectedIndex();
        rows.set(index, list.removeFirst());
        rows.addAll(index + 1, list);
      }
      refresh();
    });
    // highlight the position of a call that is already selected
    stack.addMouseListener((MouseClickedListener) e -> {
      if(stop != null) position(stack.getSelectedValue());
    });
    BaseXLayout.addInteraction(stack, gui);

    variables = new BaseXTree(gui, new DefaultMutableTreeNode()).border(4, 4, 4, 4);
    variables.setRootVisible(false);
    variables.setShowsRootHandles(true);
    variables.setCellRenderer(new DebugRenderer());
    ToolTipManager.sharedInstance().registerComponent(variables);
    new BaseXPopup(variables, gui, new GUIPopupCmd(COPY, BaseXKeys.COPY) {
      @Override
      public void execute() {
        final DebugNode node = entry();
        final int max = gui.gopts.get(GUIOptions.MAXTEXT);
        tasks.add(() -> {
          final ArrayOutput output = new ArrayOutput();
          output.setLimit(max);
          String string = node.string;
          try {
            node.value.serialize(Serializer.get(output, null));
            if(!output.finished()) string = output.toString();
          } catch(final IOException ex) {
            // value cannot be serialized
            Util.debug(ex);
          }
          if(output.finished()) {
            final String info = Util.info(VALUE_TOO_LARGE_X, Performance.formatHuman(max));
            SwingUtilities.invokeLater(() -> gui.status.setText(info, false));
          } else {
            BaseXLayout.toClipboard(string);
          }
          return null;
        });
      }
      @Override
      public boolean enabled(final GUI main) {
        final DebugNode node = entry();
        return node != null && node.value != null;
      }
    }, new GUIPopupCmd(COPY_PATH, BaseXKeys.COPYPATH) {
      @Override
      public void execute() {
        BaseXLayout.toClipboard(entry().path);
      }
      @Override
      public boolean enabled(final GUI main) {
        final DebugNode node = entry();
        return node != null && node.path != null;
      }
    }, null, new GUIPopupCmd(SHOW_VALUE, BaseXKeys.ENTER) {
      @Override
      public void execute() {
        if(!gui.gopts.get(GUIOptions.SHOWTEXT)) GUIMenuCmd.C_SHOW_RESULT.execute(gui);
        gui.text.setText(entry().value);
      }
      @Override
      public boolean enabled(final GUI main) {
        final DebugNode node = entry();
        return node != null && node.value != null;
      }
    }, new GUIPopupCmd(DELETE, BaseXKeys.DELNEXT) {
      @Override
      public void execute() {
        watches.remove(entry().name);
        showVariables();
      }
      @Override
      public boolean enabled(final GUI main) {
        final DebugNode node = paused() ? entry() : null;
        final int index = node != null ? root.getIndex(node) : -1;
        return index != -1 && index < watches.values().length;
      }
    });
    variables.addTreeExpansionListener(new TreeExpansionListener() {
      @Override
      public void treeExpanded(final TreeExpansionEvent e) {
        expanded.add(key(e.getPath()));
      }
      @Override
      public void treeCollapsed(final TreeExpansionEvent e) {
        expanded.remove(key(e.getPath()));
      }
    });
    variables.addTreeWillExpandListener(new TreeWillExpandListener() {
      @Override
      public void treeWillExpand(final TreeExpansionEvent e) throws ExpandVetoException {
        // values must not be accessed after the query has been continued
        if(stop == null) throw new ExpandVetoException(e);
      }
      @Override
      public void treeWillCollapse(final TreeExpansionEvent e) { }
    });
    scroll = new JScrollPane(variables);

    split = new BaseXSplit(true);
    split.setOpaque(false);
    split.add(new JScrollPane(stack));
    split.add(scroll);
    split.sizes(new double[] { 0.3, 0.7 });
    add(split, BorderLayout.CENTER);

    expression = new BaseXTextField(gui).hint(EVALUATE_EXPR + ELLIPSIS);
    expression.addKeyListener((KeyPressedListener) e -> {
      final String query = expression.getText().trim();
      if(!BaseXKeys.ENTER.is(e) || !paused() || query.isEmpty()) return;
      watches.add(query);
      showVariables();
      SwingUtilities.invokeLater(() -> variables.scrollRowToVisible(0));
    });
    add(expression, BorderLayout.SOUTH);

    clear = new Timer(CLEAR_DELAY, e -> show(null));
    clear.setRepeats(false);
  }

  /**
   * Arranges the components.
   * @param right panel is shown on the right or at the bottom
   */
  void arrange(final boolean right) {
    border(right ? 0 : 4, right ? 4 : 0, 0, 0);
    split.horizontal(!right);
  }

  /**
   * Adopts the font of the info view.
   */
  void refreshLayout() {
    // the style context supplies fallback fonts for missing characters
    final Font font = StyleContext.getDefaultStyleContext().getFont(GUIConstants.font.getName(),
      Font.PLAIN, GUIConstants.fontSize);
    stack.setFont(font);
    variables.setFont(font);
    variables.setRowHeight(getFontMetrics(font).getHeight());
    // same size as in the search bar
    expression.setFont(font.deriveFont((float) GUIConstants.dmfont.getSize() + 2));
  }

  // CONTROL ======================================================================================

  /**
   * Starts a new session.
   * @return session
   */
  DebugSession start() {
    finish(null);
    values.clear();
    session = new DebugSession(this, null);
    refreshButtons();
    return session;
  }

  /**
   * Returns the debugged text of a file.
   * @param path path
   * @return text (can be {@code null})
   */
  byte[] source(final String path) {
    return session != null ? session.source(path) :
      failure != null ? failure.sources.get(path) : null;
  }

  /**
   * Assigns breakpoints to the current session.
   * @param breakpoints lines and breakpoints, grouped by path
   */
  void breakpoints(final Map<String, Map<Integer, Breakpoint>> breakpoints) {
    if(session != null) breakpoints.forEach(session::breakpoints);
  }

  /**
   * Returns the lines of a file at which the query can be stopped.
   * @param path path
   * @return line numbers (can be {@code null})
   */
  TreeSet<Integer> lines(final String path) {
    return session != null ? session.lines(path) : null;
  }

  /**
   * Finishes the current session. If the last stop was caused by the error of the query, its state
   * is still displayed.
   * @param ex exception of the query (can be {@code null})
   * @return {@code true} if a state is displayed
   */
  boolean finish(final Exception ex) {
    if(session == null || !session.reported(ex)) failure = null;
    session = null;
    // pending evaluations refer to values
    tasks.clear();
    show(failure != null ? failure.stop : null);
    return failure != null;
  }

  /**
   * Indicates if a query is debugged.
   * @return result of check
   */
  public boolean active() {
    return session != null;
  }

  /**
   * Indicates if the query has been stopped.
   * @return result of check
   */
  public boolean paused() {
    return stop != null && session != null;
  }

  /**
   * Indicates if the state of a failed query is displayed.
   * @return result of check
   */
  public boolean failed() {
    return stop != null && session == null;
  }

  /**
   * Returns the value of a variable of the selected call.
   * @param name name of the variable
   * @param global global or local variable
   * @return name and value (can be {@code null})
   */
  public String value(final QNm name, final boolean global) {
    final Row row = paused() ? stack.getSelectedValue() : null;
    if(row == null) return null;
    for(final Variable var : global ? row.frame.globals() : row.frame.variables()) {
      if(var.qname() != null && var.qname().eq(name))
        return new DebugNode(var.name(), var.value(), null).toString();
    }
    return null;
  }

  /**
   * Focuses the calls.
   */
  public void focusPanel() {
    stack.requestFocusInWindow();
  }

  /**
   * Selects the next or previous call.
   * @param next next/previous flag
   */
  public void selectCall(final boolean next) {
    final int index = stack.getSelectedIndex() + (next ? 1 : -1);
    if(stop == null || index < 0 || index >= rows.size()) return;
    stack.setSelectedIndex(index);
    stack.ensureIndexIsVisible(index);
  }

  /**
   * Continues or pauses the query.
   */
  public void resume() {
    if(paused()) command(Command.RESUME);
    else if(session != null) session.pause();
  }

  /**
   * Continues the query until the specified line is reached.
   * @param path path
   * @param line line
   */
  void resume(final String path, final int line) {
    if(!paused()) return;
    session.target(path, line);
    command(Command.RESUME);
  }

  /**
   * Continues the query.
   * @param command command
   */
  public void command(final Command command) {
    if(!paused()) return;
    // the contents are preserved if the query is stopped again soon
    stop = null;
    root = null;
    clear.restart();
    tasks.add(() -> command);
  }

  /**
   * Evaluates a watched expression and shows the result.
   * @param watch index of the expression
   * @param index index of the call
   * @param strings displayed variables of the function
   */
  private void evaluate(final int watch, final int index, final HashMap<String, String> strings) {
    final String query = watches.values()[watch];
    final DefaultMutableTreeNode parent = root;
    final DebugSession ss = session;
    tasks.add(() -> {
      // skip evaluation if another tree is displayed, or if the query is to be continued
      if(root != parent) return null;
      DebugNode node;
      try {
        node = new DebugNode(query, ss.evaluate(query, index), '(' + query + ')');
      } catch(final QueryException ex) {
        Util.debug(ex);
        node = new DebugNode(query, ex.getLocalizedMessage());
      } catch(final Throwable th) {
        // drop expression that did not terminate
        SwingUtilities.invokeLater(() -> watches.remove(query));
        throw th;
      }
      final DebugNode result = node;
      SwingUtilities.invokeLater(() -> {
        if(root != parent) return;
        // replace the placeholder
        remember();
        final DefaultTreeModel model = (DefaultTreeModel) variables.getModel();
        model.insertNodeInto(mark(result, strings, index == 0), parent, watch);
        model.removeNodeFromParent((DebugNode) parent.getChildAt(watch + 1));
        restore(new TreePath(parent), function);
      });
      return null;
    });
  }

  // STOPS ========================================================================================

  @Override
  public Command stop(final Stop st) throws InterruptedException {
    tasks.clear();
    SwingUtilities.invokeLater(() -> {
      if(session != null) show(st);
    });
    while(true) {
      final Command command = tasks.take().get();
      if(command != null) return command;
    }
  }

  /**
   * Shows a stop.
   * @param st stop (can be {@code null})
   */
  private void show(final Stop st) {
    clear.stop();
    // values must not be referenced after the query has been continued
    stop = null;
    rows.clear();
    stop = st;
    if(st != null) {
      final List<Frame> frames = st.frames();
      final int fs = frames.size();
      for(int f = 0, n; f < fs; f += n) {
        final Frame frame = frames.get(f);
        final String label = frame.label();
        // collapse recursive calls, except for the innermost one
        n = 1;
        if(f > 0 && !label.isEmpty() && label.equals(frames.get(f - 1).label())) {
          while(f + n < fs && label.equals(frames.get(f + n).label())) n++;
          if(n < MAX_CALLS) n = 1;
        }
        rows.addElement(new Row(frame, f, n));
      }
      previous = values.get(st.frames().getFirst().label());
      stack.setSelectedIndex(0);
      if(paused()) failure = st.reason() == Reason.ERROR ? failure() : null;
      // query has failed: remove highlighting
      else position(null);
    } else {
      refresh();
    }
    refreshButtons();
    view.paused(st);
  }

  /**
   * Refreshes the buttons and the input field.
   */
  private void refreshButtons() {
    final boolean paused = paused(), failed = failed();
    halt.setIcon(BaseXImages.icon(failed ? "f_close" : "c_stop"));
    halt.setToolTipText(BaseXLayout.addShortcut(failed ? CLOSE : STOP,
        (String) GUIMenuCmd.C_STOP.shortcuts()));
    resume.setEnabled(session != null);
    resume.setIcon(BaseXImages.icon(paused ? "c_go" : "c_pause"));
    resume.setToolTipText(BaseXLayout.addShortcut(paused ? RESUME : PAUSE,
        (String) GUIMenuCmd.C_RESUME.shortcuts()));
    for(final AbstractButton step : steps) step.setEnabled(paused);
    expression.setEnabled(paused);
  }

  /**
   * Returns the state of the current stop.
   * @return state
   */
  private Failure failure() {
    final List<Frame> frames = new ArrayList<>();
    final List<List<DebugNode>> locals = new ArrayList<>(), globals = new ArrayList<>();
    // global variables are shared by the calls of a query
    final Map<List<Variable>, List<DebugNode>> shared = new IdentityHashMap<>();
    final Map<String, byte[]> sources = new TreeMap<>(DebugSession.PATHS);
    for(final Frame frame : stop.frames()) {
      frames.add(new Frame(frame.label(), frame.position(), List.of(), List.of()));
      locals.add(copies(frame.variables()));
      globals.add(shared.computeIfAbsent(frame.globals(), DebugPanel::copies));
      final String path = frame.position().info.path();
      sources.put(path, session.source(path));
    }
    // the exception is dropped, as it may refer to values
    return new Failure(new Stop(stop.reason(), frames, null, null, List.of(), Empty.VALUE,
        List.of(), stop.locks()), locals, globals, sources);
  }

  /**
   * Returns entries for variables.
   * @param vars variables
   * @return entries
   */
  private static List<DebugNode> nodes(final List<Variable> vars) {
    return vars.stream().map(var -> new DebugNode(var.name(), var.value(), var.name())).toList();
  }

  /**
   * Returns entries for variables that contain no values.
   * @param vars variables
   * @return entries
   */
  private static List<DebugNode> copies(final List<Variable> vars) {
    return nodes(vars).stream().map(DebugNode::new).toList();
  }

  /**
   * Shows the variables and the position of the selected call.
   */
  private void refresh() {
    showVariables();
    position(stack.getSelectedValue());
  }

  /**
   * Remembers the state of the displayed variables.
   */
  private void remember() {
    if(variables.getRowCount() > 0) {
      final TreePath path = variables.getSelectionPath();
      if(path != null) selected = key(path);
      position = scroll.getViewport().getViewPosition();
    }
  }

  /**
   * Shows the watched expressions and the variables of the selected call.
   */
  private void showVariables() {
    remember();
    final Row row = stack.getSelectedValue();
    root = new DefaultMutableTreeNode();
    if(row == null) {
      variables.setModel(new DefaultTreeModel(root));
    } else {
      final String func = row.frame.label();
      final boolean current = row.index == 0, paused = paused();
      final String[] queries = paused ? watches.values() : new String[0];
      for(final String query : queries) root.add(new DebugNode(query, ""));
      final Variable returned = stop.returned();
      if(current && returned != null) {
        root.add(new DebugNode("\u2192 " + returned.name(), returned.value(), null));
      }
      final HashMap<String, String> strings = new HashMap<>();
      final DebugNode globals = new DebugNode(GLOBAL_VARIABLES, "");
      for(final DebugNode node : paused ? nodes(row.frame.variables()) :
        failure.variables.get(row.index)) root.add(mark(node, strings, current));
      for(final DebugNode node : paused ? nodes(row.frame.globals()) :
        failure.globals.get(row.index)) {
        globals.changed |= mark(node, strings, current).changed;
        globals.add(node);
      }
      if(!globals.isLeaf()) root.add(globals);
      final List<Update> updates = stop.updates();
      final Value output = stop.output();
      final int us = updates.size(), size = us + (output.isEmpty() ? 0 : 1);
      if(size > 0) {
        root.add(mark(new DebugNode(PENDING_UPDATES, size, i -> {
          if(i == us) return new DebugNode(
              Token.string(Function._UPDATE_OUTPUT.definition().name.string()), output, null);
          final Update up = updates.get((int) i);
          final InputInfo info = up.info();
          return new DebugNode(Util.className(up) + (info != null ? ", " + info.line() : ""),
              up.target(), null);
        }), strings, current));
      }
      final List<Data> databases = stop.databases();
      if(!databases.isEmpty()) {
        final LockList writes = stop.locks().writes;
        root.add(mark(new DebugNode(DATABASES, databases.size(), i -> {
          final Data data = databases.get((int) i);
          final String name = data.meta.name;
          // main-memory instances are not locked
          final String perm = data.inMemory() ? "" :
            ", " + (writes.covers(name) ? Perm.WRITE : Perm.READ);
          return new DebugNode(name + perm, DBNodeSeq.get(data.resources.docs(), data, true, true),
              null);
        }), strings, current));
      }
      if(current) values.put(func, strings);

      final Point point = func.equals(function) ? position : new Point();
      function = func;
      variables.setModel(new DefaultTreeModel(root));
      restore(new TreePath(root), func);
      // the size of the tree is updated later
      SwingUtilities.invokeLater(() -> scroll.getViewport().setViewPosition(point));

      for(int q = 0; q < queries.length; q++) evaluate(q, row.index, strings);
    }
  }

  /**
   * Shows the position of a call.
   * @param row row of the call stack (can be {@code null})
   */
  private void position(final Row row) {
    view.position(row != null ? row.frame.position() : null, row != null && row.index > 0);
  }

  /**
   * Marks an entry if its value is new or has changed.
   * @param node entry
   * @param strings displayed variables of the function
   * @param current indicates if the current function is displayed
   * @return entry
   */
  private DebugNode mark(final DebugNode node, final HashMap<String, String> strings,
      final boolean current) {
    final String string = node.toString();
    node.changed = current && previous != null && !string.equals(previous.get(node.name));
    strings.put(node.name, string);
    return node;
  }

  /**
   * Returns the selected entry.
   * @return entry ({@code null} if nothing is selected, or if the query has been continued)
   */
  private DebugNode entry() {
    final TreePath path = stop != null ? variables.getSelectionPath() : null;
    return path != null ? (DebugNode) path.getLastPathComponent() : null;
  }

  /**
   * Restores expanded and selected entries.
   * @param path path to the parent entry
   * @param key key of the parent entry
   */
  private void restore(final TreePath path, final String key) {
    final TreeNode parent = (TreeNode) path.getLastPathComponent();
    final int size = parent.getChildCount();
    for(int c = 0; c < size; c++) {
      final DebugNode node = (DebugNode) parent.getChildAt(c);
      final TreePath child = path.pathByAddingChild(node);
      final String ky = key(key, node);
      if(ky.equals(selected)) variables.setSelectionPath(child);
      if(expanded.contains(ky)) {
        variables.expandPath(child);
        restore(child, ky);
      }
    }
  }

  /**
   * Returns a key for an entry of the displayed function.
   * @param path path to the entry
   * @return key
   */
  private String key(final TreePath path) {
    String key = function;
    final int size = path.getPathCount();
    for(int p = 1; p < size; p++) key = key(key, (DebugNode) path.getPathComponent(p));
    return key;
  }

  /**
   * Returns a key for an entry.
   * @param parent key of the parent entry
   * @param node node of the entry
   * @return key
   */
  private static String key(final String parent, final DebugNode node) {
    // child nodes and watched variables may have identical names, the positions may change
    final TreeNode tn = node.getParent();
    final int index = node.name.equals(node.path) ? 0 : tn.getParent() == null ? -1 :
      tn.getIndex(node);
    return parent + '/' + index + node.name;
  }
}
