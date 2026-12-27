package org.basex.gui.view.editor;

import static org.basex.core.Text.*;
import static org.basex.gui.GUIConstants.*;
import static org.basex.util.Token.*;

import java.awt.*;
import java.io.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BinaryOperator;
import java.util.regex.*;

import javax.swing.*;
import javax.swing.Timer;

import org.basex.build.json.*;
import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.core.jobs.*;
import org.basex.core.jobs.Job.*;
import org.basex.core.parse.*;
import org.basex.data.*;
import org.basex.gui.*;
import org.basex.gui.dialog.*;
import org.basex.gui.layout.*;
import org.basex.gui.layout.BaseXFileChooser.*;
import org.basex.gui.listener.*;
import org.basex.gui.text.*;
import org.basex.gui.view.*;
import org.basex.gui.view.project.*;
import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.io.parse.json.*;
import org.basex.io.parse.xml.*;
import org.basex.query.*;
import org.basex.query.QueryInfo.*;
import org.basex.query.debug.*;
import org.basex.query.func.*;
import org.basex.query.func.fn.*;
import org.basex.query.parse.*;
import org.basex.query.scope.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.basex.util.options.*;
import org.xml.sax.*;

/**
 * This view allows the input and evaluation of queries and documents.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class EditorView extends View {
  /** Delay for showing the "please wait" info. */
  private static final int WAIT_DELAY = 250;
  /** Delay for highlighting an error. */
  private static final int SEARCH_DELAY = 100;
  /** Maximum number of visited positions. */
  private static final int MAX_VISITS = 100;
  /** Link pattern. */
  private static final Pattern LINK = Pattern.compile("(.*?), (\\d+)/(\\d+)");
  /** Scheduler for delayed parsing; serializes the parse runs of all editors. */
  private static final ScheduledExecutorService PARSER =
      Executors.newSingleThreadScheduledExecutor(runnable -> {
        final Thread thread = new Thread(runnable, "basex-editor-parser");
        thread.setDaemon(true);
        return thread;
      });

  /** Project files. */
  final ProjectView project;
  /** Code of the project. */
  public final ProjectCode code = new ProjectCode(this);
  /** Debug button. */
  private final AbstractButton bug;
  /** Test button. */
  private final AbstractButton test;
  /** Declaration button. */
  private final AbstractButton declaration;

  /** History Button. */
  private final AbstractButton history;
  /** Stop Button. */
  private final AbstractButton stop;
  /** Search bar. */
  private final SearchBar search;
  /** Info label. */
  private final BaseXLabel info;
  /** Position label. */
  private final BaseXLabel pos;
  /** Splitter. */
  private final BaseXSplit split;
  /** Splitter for the debug panel. */
  private final BaseXSplit debugSplit;
  /** Debug panel. */
  public final DebugPanel debug;
  /** Tabs. */
  private final BaseXTabs tabs;
  /** Context. */
  private final BaseXLabel context;
  /** Timer for reloading files that have been changed on disk. */
  private final Timer reload;

  /** Query file that has last been evaluated (can be {@code null}). */
  private IOFile execFile;
  /** Lines and breakpoints, grouped by path. */
  private final TreeMap<String, Map<Integer, Breakpoint>> breakpoints =
      new TreeMap<>(IO.COMPARATOR);
  /** Main-memory document (can be {@code null}). */
  private DBNode doc;

  /** Parse counter. */
  private final AtomicInteger parseID = new AtomicInteger();
  /** Query context of the current parse run (can be {@code null}). */
  private final AtomicReference<QueryContext> parsing = new AtomicReference<>();
  /** Current input info (can be {@code null}). */
  private InputInfo inputInfo;
  /** Errors of the last parse run or evaluation. */
  private volatile List<QueryException> exceptions = List.of();

  /** Visited editor positions. */
  private final ArrayList<Visit> visits = new ArrayList<>();
  /** Index of the current position in the visited positions. */
  private int visit;

  /**
   * Default constructor.
   * @param notifier view notifier
   */
  public EditorView(final ViewNotifier notifier) {
    super(EDITORVIEW, notifier, GUIOptions.SHOWEDITOR, false);
    layout(new BorderLayout());
    setBackground(panelColor);

    tabs = new BaseXTabs(gui);
    tabs.setFocusable(Prop.MAC);
    tabs.addDragDrop();
    tabs.setTabLayoutPolicy(gui.gopts.get(GUIOptions.SCROLLTABS) ? JTabbedPane.SCROLL_TAB_LAYOUT :
      JTabbedPane.WRAP_TAB_LAYOUT);
    tabs.addMouseListener((MouseClickedListener) e -> {
      final int i = tabs.indexAtLocation(e.getX(), e.getY());
      if(i != -1 && SwingUtilities.isMiddleMouseButton(e) &&
          tabs.getComponentAt(i) instanceof final EditorArea edit) close(edit);
    });

    final SearchEditor center = new SearchEditor(gui, tabs, null, true);
    search = center.bar();

    final AbstractButton newB = BaseXButton.command(GUIMenuCmd.C_EDIT_NEW, gui);
    final AbstractButton openB = BaseXButton.command(GUIMenuCmd.C_EDIT_OPEN, gui);
    final AbstractButton saveB = BaseXButton.get("c_save", SAVE, false, gui);
    final AbstractButton find = search.button(FIND_REPLACE);
    declaration = BaseXButton.get("c_declarations",
        GUIMenuCmd.C_DECLARATIONS.shortCut(), false, gui);
    final AbstractButton vars = BaseXButton.command(GUIMenuCmd.C_EXTERNAL_VARIABLES, gui);
    final AbstractButton go = BaseXButton.command(GUIMenuCmd.C_GO, gui);

    history = BaseXButton.get("c_history", BaseXLayout.addShortcut(RECENTLY_OPENED,
        BaseXKeys.HISTORY.toString()), false, gui);
    stop = BaseXButton.command(GUIMenuCmd.C_STOP, gui);
    stop.setEnabled(false);
    bug = BaseXButton.command(GUIMenuCmd.C_DEBUG, gui);
    test = BaseXButton.command(GUIMenuCmd.C_TEST, gui);

    final BaseXToolBar buttons = new BaseXToolBar();
    buttons.add(newB);
    buttons.add(openB);
    buttons.add(saveB);
    buttons.add(history);
    buttons.addSeparator();
    buttons.add(go);
    buttons.add(stop);
    buttons.add(bug);
    buttons.add(vars);
    buttons.add(test);
    buttons.addSeparator();
    buttons.add(find);
    buttons.add(declaration);

    context = new BaseXLabel("").resize(1.25f);
    context.setForeground(darkGray);

    final BaseXBack north = new BaseXBack(false).layout(new BorderLayout(10, 0)).border(0, 0, 4, 0);
    north.add(buttons, BorderLayout.WEST);
    north.add(context, BorderLayout.CENTER);
    north.add(new BaseXHeader(EDITOR), BorderLayout.EAST);

    debug = new DebugPanel(this);
    debugSplit = new BaseXSplit(false);
    debugSplit.setOpaque(false);
    debugSplit.add(center);
    debugSplit.add(debug);
    debugSplit.init(new double[] { 0.7, 0.3 }, new double[] { 1, 0 });
    debugSplit.resized(sizes -> gui.gopts.set(debugSize(), debugSplit.anchorSize()));
    debugSplit.visible(false);
    arrangeDebug();
    // entries: line number and path, optionally followed by condition, hits and message
    for(final String entry : gui.gopts.get(GUIOptions.BREAKPOINTS)) {
      // missing properties are empty
      final String[] parts = Strings.split(entry + "\t\t\t\t", '\t', 6);
      final int line = Strings.toInt(parts[0]);
      if(!parts[1].isEmpty()) breakpoints.computeIfAbsent(parts[1], path -> new TreeMap<>()).put(
        Math.abs(line), new Breakpoint(parts[2], Math.max(1, Strings.toInt(parts[3])), parts[4],
        line > 0));
    }
    breakpoints.keySet().removeIf(path -> !new IOFile(path).exists());

    // status and query pane
    search.editor(addTab(), false);

    info = new BaseXLabel().setText(OK, Msg.SUCCESS).resize(1.25f);
    pos = new BaseXLabel(" ").resize(1.25f);
    posCode.invokeLater();

    final BaseXBack south = new BaseXBack(false).border(8, 0, 0, 0);
    south.layout(new BorderLayout(4, 0));
    south.add(info, BorderLayout.CENTER);
    south.add(pos, BorderLayout.EAST);

    final BaseXBack main = new BaseXBack().border(5);
    main.setOpaque(false);
    main.layout(new BorderLayout());
    main.add(north, BorderLayout.NORTH);
    main.add(debugSplit, BorderLayout.CENTER);
    main.add(south, BorderLayout.SOUTH);

    project = new ProjectView(this);
    split = new BaseXSplit(true);
    split.setOpaque(false);
    split.add(project);
    split.add(main);
    split.init(new double[] { 0.3, 0.7 }, new double[] { 0, 1 });
    split.anchor(0, gui.gopts.get(GUIOptions.PROJECTSIZE), 100);
    split.resized(sizes -> gui.gopts.set(GUIOptions.PROJECTSIZE, split.anchorSize()));
    toggleProject();
    add(split, BorderLayout.CENTER);

    refreshLayout();

    // reload the visible editor if its file has been changed on disk
    reload = new Timer(1000, e -> {
      final EditorArea edit = getEditor();
      if(edit != null) edit.refresh();
    });

    // add listeners
    saveB.addActionListener(e -> {
      final JPopupMenu pop = new JPopupMenu();
      final StringBuilder mnem = new StringBuilder();
      final JMenuItem sa = GUIMenu.newItem(GUIMenuCmd.C_EDIT_SAVE, gui, mnem);
      final JMenuItem sas = GUIMenu.newItem(GUIMenuCmd.C_EDIT_SAVE_AS, gui, mnem);
      final JMenuItem sca = GUIMenu.newItem(GUIMenuCmd.C_EDIT_SAVE_COPY_AS, gui, mnem);
      sa.setEnabled(GUIMenuCmd.C_EDIT_SAVE.enabled(gui));
      sas.setEnabled(GUIMenuCmd.C_EDIT_SAVE_AS.enabled(gui));
      sca.setEnabled(GUIMenuCmd.C_EDIT_SAVE_COPY_AS.enabled(gui));
      pop.add(sa);
      pop.add(sas);
      pop.add(sca);
      pop.show(saveB, 0, saveB.getHeight());
    });

    history.addActionListener(e -> historyPopup(0));
    refreshHistory(null);

    info.addMouseListener((MouseClickedListener) e -> {
      if(!SwingUtilities.isLeftMouseButton(e)) return;
      if(inputInfo != null) markError(true);
      else jumpToError(true);
    });
    declaration.addActionListener(e -> getEditor().gotoDeclaration());
    tabs.addChangeListener(e -> {
      // ignore index changes caused by dragged tabs: the selected editor stays the same
      final EditorArea ea = getEditor();
      if(ea == null || tabs.dragged()) return;
      search.editor(ea, true);
      gui.refreshControls(false);
      posCode.invokeLater();
      refreshMark();
      run(ea, Action.PARSE);
      gui.setTitle();
    });

    BaseXLayout.addDrop(this, obj -> {
      if(obj instanceof final File file) open(new IOFile(file));
    });
  }

  @Override
  public void refreshMark() {
    final EditorArea edit = getEditor();
    bug.setEnabled(GUIMenuCmd.C_DEBUG.enabled(gui));
    test.setEnabled(GUIMenuCmd.C_TEST.enabled(gui));
    declaration.setEnabled(edit.hasDeclarations());
  }

  @Override
  public void refreshLayout() {
    for(final EditorArea edit : editors()) edit.refreshLayout(mfont);
    project.refreshLayout();
    debug.refreshLayout();
    search.refreshLayout();
  }

  @Override
  public void addNotify() {
    super.addNotify();
    reload.start();
  }

  @Override
  public void removeNotify() {
    reload.stop();
    super.removeNotify();
  }

  /**
   * Shows a history popup menu.
   * @param start first entry
   */
  public void historyPopup(final int start) {
    // create list of paths; show opened files first
    final TreeSet<String> opened = new TreeSet<>(IO.COMPARATOR);
    for(final EditorArea edit : editors()) opened.add(edit.file().path());
    final TreeSet<String> closed = new TreeSet<>(IO.COMPARATOR);
    Collections.addAll(closed, gui.gopts.get(GUIOptions.EDITOR));
    closed.removeAll(opened);
    final List<String> paths = new ArrayList<>(opened);
    paths.addAll(closed);

    final JPopupMenu menu = new JPopupMenu();
    int p = start - 1;
    final int max = Math.min(paths.size(), start + BaseXHistory.MAXPAGE);
    if(start > 0) menu.add(new JMenuItem(ELLIPSIS)).addActionListener(
        ac -> historyPopup(start - BaseXHistory.MAXPAGE));
    while(++p < max) {
      final String path = paths.get(p);
      final IOFile file = new IOFile(path);
      final String label = file.name() + MIDDOT + BaseXLayout.reversePath(file);
      final JMenuItem item = new JMenuItem(label);
      item.setToolTipText(BaseXLayout.info(file, true));
      if(opened.contains(path)) BaseXLayout.boldFont(item);
      menu.add(item).addActionListener(ac -> open(file));
    }
    if(p < paths.size()) menu.add(new JMenuItem(ELLIPSIS)).addActionListener(
        ac -> historyPopup(start + BaseXHistory.MAXPAGE));
    menu.show(history, 0, history.getHeight());
  }

  /**
   * Refreshes the context label.
   */
  public void refreshContextLabel() {
    String label = context();
    label = label.isEmpty() ? "" : CONTEXT + COLS + label;
    if(!context.getText().equals(label)) context.setText(label);
  }

  /**
   * Sets an XML document as context.
   * @param file file
   */
  public void setContext(final IOFile file) {
    if(!gui.stopDebugging()) return;
    try {
      // close database
      if(Close.close(gui.context)) gui.notify.init();
      doc = new DBNode(file);
      // remove context value binding
      final Map<String, String> map = gui.context.options.toMap(MainOptions.BINDINGS);
      map.remove("");
      DialogBindings.assign(map, gui);
      refreshContextLabel();
    } catch(final IOException ex) {
      Util.debug(ex);
      BaseXDialog.error(gui, Util.info(ex));
    }
  }

  /**
   * Returns a string describing the current context.
   * @return context string (can be empty)
   */
  public String context() {
    // check if context binding was set
    String value = gui.context.options.toMap(MainOptions.BINDINGS).get("");
    if(value != null) {
      value = Strings.concat("xs:untypedAtomic(", Atm.get(value), ')');
    }
    // check if database is opened
    if(value == null) {
      final Data data = gui.context.data();
      if(data != null) value = Function._DB_GET.args(data.meta.name);
    }
    // check if main-memory document exists
    if(value == null) {
      if(doc != null) value = Function.DOC.args(new IOFile(doc.data().meta.original).name());
    } else {
      doc = null;
    }
    return value != null ? value.trim() : "";
  }

  /**
   * Shows the project view.
   */
  public void showProject() {
    if(!gui.gopts.get(GUIOptions.SHOWPROJECT)) {
      gui.gopts.invert(GUIOptions.SHOWPROJECT);
      split.visible(true);
    }
  }

  /**
   * Toggles the project view.
   */
  public void toggleProject() {
    final boolean show = gui.gopts.get(GUIOptions.SHOWPROJECT);
    split.visible(show);
    if(show) {
      project.focus();
    } else {
      focusEditor();
    }
  }

  /**
   * Focuses the project view.
   */
  public void findFiles() {
    project.findFiles(getEditor());
  }

  /**
   * Focuses the current editor.
   */
  public void focusEditor() {
    SwingUtilities.invokeLater(() -> getEditor().requestFocusInWindow());
  }

  /**
   * Focuses the currently edited file in the project view.
   */
  public void jumpToFile() {
    project.jumpTo(getEditor().file(), true);
  }

  /**
   * Switches the current editor tab.
   * @param next next/previous tab
   */
  public void tab(final boolean next) {
    final int s = tabs.getTabCount();
    final int i = (s + tabs.getSelectedIndex() + (next ? 1 : -1)) % s;
    tabs.setSelectedIndex(i);
  }

  /**
   * Opens previously opened and new files.
   * @param files files to be opened
   */
  public void init(final ArrayList<IOFile> files) {
    for(final String file : gui.gopts.get(GUIOptions.OPEN)) open(new IOFile(file), false);
    for(final IOFile file : files) open(file, false);

    // open temporary files
    final EditorArea edit = getEditor();
    final String prefix = Prop.HOMEDIR.hashCode() + "-";
    for(final IOFile file : new IOFile(Prop.TEMPDIR, Prop.PROJECT).children()) {
      if(!file.name().startsWith(prefix)) continue;
      try {
        final byte[] text = read(file);
        if(text != null) {
          final EditorArea ea = addTab();
          ea.setText(text);
          refreshControls(ea, true);
          file.delete();
        }
      } catch(final IOException ex) {
        Util.debug(ex);
      }
    }
    if(!edit.opened()) closeEditor(edit);

    gui.setTitle();
  }

  /**
   * Opens a new file.
   */
  public void open() {
    // open file chooser for XML creation
    final BaseXFileChooser fc = new BaseXFileChooser(gui, OPEN, gui.gopts.get(GUIOptions.WORKPATH));
    fc.filter(XQUERY_FILES, false, IO.XQSUFFIXES);
    fc.filter(BXS_FILES, false, IO.BXSSUFFIX);
    fc.textFilters();
    for(final IOFile f : fc.multi().selectAll(Mode.FOPEN)) open(f);
  }

  /**
   * Saves the contents of the currently opened editor.
   * @return {@code false} if operation was canceled
   */
  public boolean save() {
    final EditorArea edit = getEditor();
    return edit.opened() ? edit.save() : saveAs();
  }

  /**
   * Saves the contents of the currently opened editor under a new name.
   * @return {@code false} if operation was canceled
   */
  public boolean saveAs() {
    final EditorArea edit = getEditor();
    final IOFile file = chooseFile(SAVE_AS);
    if(file == null || !edit.save(file)) return false;
    // success: parse contents
    run(edit, Action.PARSE);
    return true;
  }

  /**
   * Saves a copy of the currently opened editor under a new name and opens it in a new tab.
   * @return {@code false} if operation was canceled
   */
  public boolean saveCopyAs() {
    final EditorArea edit = getEditor();
    final IOFile file = chooseFile(SAVE_COPY_AS);
    if(file == null) return false;
    // chosen file is assigned to the current editor: save contents
    if(file.eq(edit.file())) return edit.save();
    if(!edit.saveCopy(file)) return false;
    // refresh editor if copy was already opened, and open it in a new tab
    final EditorArea copy = editor(file);
    if(copy != null) copy.reopen(true);
    open(file);
    return true;
  }

  /**
   * Opens a file chooser for saving the contents of the currently opened editor.
   * @param title dialog title
   * @return chosen file, or {@code null} if operation was canceled
   */
  private IOFile chooseFile(final String title) {
    final EditorArea edit = getEditor();
    final String path = edit.opened() ? edit.file().path() : gui.gopts.get(GUIOptions.WORKPATH);
    final BaseXFileChooser fc = new BaseXFileChooser(gui, title, path);
    fc.filter(XQUERY_FILES, false, IO.XQSUFFIXES);
    fc.filter(BXS_FILES, false, IO.BXSSUFFIX);
    fc.textFilters();
    fc.suffix(IO.XQSUFFIX);
    return fc.select(Mode.FSAVE);
  }

  /**
   * Creates a new file.
   */
  public void newFile() {
    if(!visible()) GUIMenuCmd.C_SHOW_EDITOR.execute(gui);
    refreshControls(addTab(), true);
  }

  /**
   * Closes the editors of a file or of the files in a directory without saving the options.
   * @param file file or directory
   * @return {@code false} if closing was canceled
   */
  public boolean closeEditors(final IOFile file) {
    for(final EditorArea edit : editors()) {
      if(edit.opened() && file.contains(edit.file()) && !closeEditor(edit)) return false;
    }
    return true;
  }

  /**
   * Opens and parses the specified query file.
   * @param file query file
   * @return opened editor or {@code null} if file could not be opened
   */
  public EditorArea open(final IOFile file) {
    return open(file, true);
  }

  /**
   * Opens, parses and focuses the specified query file.
   * @param file query file
   * @param error display error if file does not exist
   * @return opened editor, or {@code null} if file could not be opened
   */
  private EditorArea open(final IOFile file, final boolean error) {
    if(!visible()) GUIMenuCmd.C_SHOW_EDITOR.execute(gui);

    EditorArea edit = editor(file);
    if(edit != null) {
      // display open file
      tabs.setSelectedComponent(edit);
    } else {
      try {
        // check and retrieve content
        final byte[] text = read(file);
        if(text == null) return null;

        // get current editor
        edit = getEditor();
        // create new tab if text in current tab is stored on disk or has been modified
        if(edit.opened() || edit.modified()) edit = addTab();
        edit.initText(text);
        // breakpoints of an empty tab must not be adopted
        edit.breakpoints(breakpoints.getOrDefault(file.path(), Map.of()));
        edit.file(file, error);
        run(edit, Action.PARSE);
      } catch(final IOException ex) {
        refreshHistory(null);
        Util.debug(ex);
        if(error) BaseXDialog.error(gui, Util.info(FILE_NOT_OPENED_X, file));
        return null;
      }
    }
    focusEditor();
    return edit;
  }

  /**
   * Runs an action for the current file.
   * @param action action
   */
  public void run(final Action action) {
    run(getEditor(), action);
  }

  /**
   * Indicates if the currently opened file can be debugged.
   * @return result of check
   */
  public boolean debuggable() {
    final EditorArea edit = getEditor();
    return edit != null && !edit.file().hasSuffix(IO.BXSSUFFIX);
  }

  /**
   * Indicates if the currently opened file can be tested.
   * @return result of check
   */
  public boolean testable() {
    final EditorArea edit = getEditor();
    return edit != null && edit.file().hasSuffix(IO.XQSUFFIXES) && !edit.modified();
  }

  /**
   * Parses or evaluates the query in the specified editor.
   * @param editor editor
   * @param action action
   */
  void run(final EditorArea editor, final Action action) {
    refreshControls(editor, false);

    // save modified files before executing queries: the texts may be tidied
    final boolean debugged = action == Action.DEBUG || action == Action.DEBUG_CURSOR;
    final boolean execute = debugged || action == Action.EXECUTE;
    if(gui.gopts.get(GUIOptions.SAVERUN) && (execute || action == Action.TEST)) {
      saveAll();
    }

    // skip checks if input has not changed
    final byte[] text = editor.getText();
    if(eq(text, editor.last) && action == Action.CHECK) return;
    editor.last = text;

    IOFile file = editor.file();
    final boolean xquery = file.hasSuffix(IO.XQSUFFIXES) || !file.name().contains(".");
    final boolean script = file.hasSuffix(IO.BXSSUFFIX);

    if(action == Action.TEST) {
      // test query
      if(xquery) gui.execute(true, new Test(file.path()).baseURI(file.path()));
    } else if(action == Action.EXECUTE && script) {
      // execute script
      gui.execute(true, new Execute(string(text)).baseURI(file.path()));
    } else if(execute || xquery) {
      // execute or parse query
      String input = string(text);
      if(execute || gui.gopts.get(GUIOptions.EXECRT) && !debug.active()) {
        // find main module if current file cannot be evaluated; return early if no module is found
        if(!xquery || QueryParser.isLibrary(text)) {
          final EditorArea ea = execEditor();
          if(ea == null) return;
          file = ea.file();
          input = string(ea.getText());
        }
        // execute query
        final XQuery cmd = new XQuery(input);
        if(doc != null) cmd.bind(null, doc);
        if(debugged) debug(cmd, file, token(input));
        else if(execute && debug.failed()) debugged(null);
        if(action == Action.DEBUG_CURSOR) {
          cmd.jc().debug.target(editor.file().path(), editor.editor.trackedLine(editor.getCaret()));
        }
        gui.execute(true, cmd.baseURI(file.path()));
        execFile = file;
      } else {
        // parse: replace empty query with empty sequence (suppresses errors for plain text files)
        parse(input.isEmpty() ? "()" : input, file);
      }
    } else if(file.hasSuffix(IO.JSONSUFFIXES)) {
      try {
        final IOContent io = new IOContent(text);
        io.name(file.path());
        final JsonParserOptions jopts = new JsonParserOptions();
        jopts.set(JsonParserOptions.JSON_LINES, file.hasSuffix(IO.JSONLSUFFIXES));
        JsonConverter.get(jopts).convert(io);
        info(null);
      } catch(final QueryException | IOException ex) {
        info(ex);
      }
    } else if(script || file.hasSuffix(gui.gopts.xmlSuffixes()) || file.hasSuffix(IO.XSLSUFFIXES)) {
      final ArrayInput ai = new ArrayInput(text);
      try {
        // check XML syntax
        if(startsWith(text, '<') || !script) new XmlParser().parse(ai);
        // check command script
        if(script) CommandParser.get(string(text), gui.context).parse();
        info(null);
      } catch(final Exception ex) {
        info(ex);
      }
    } else if(action != Action.CHECK) {
      info(null);
    } else {
      // no particular file format, no particular action: reset status info
      status(OK);
    }
  }

  /**
   * Evaluates the info message resulting from command or query parsing.
   * @param ex exception or {@code null}
   */
  private void info(final Exception ex) {
    info(ex, false, false);
  }

  /**
   * Returns the editor whose contents have been executed last.
   * @return editor or {@code null}
   */
  private EditorArea execEditor() {
    final EditorArea edit = execFile != null ? editor(execFile) : null;
    if(edit == null) execFile = null;
    return edit;
  }

  /**
   * Retrieves the contents of the specified file, or opens it externally.
   * @param file query file
   * @return contents, or {@code null} reference if file is opened externally
   * @throws IOException I/O exception
   */
  byte[] read(final IOFile file) throws IOException {
    try {
      // try to open as validated UTF-8 document
      return new NewlineInput(file).fallback(false).content();
    } catch(final InputException ex) {
      // error...
      Util.debug(ex);
      final String button = BaseXDialog.yesNoCancel(gui, H_FILE_BINARY);
      // open binary as text; do not validate
      if(button == B_NO) return new NewlineInput(file).content();
      // open external application
      if(button == B_YES) {
        try {
          file.open();
        } catch(final IOException ex2) {
          Util.debug(ex2);
          Desktop.getDesktop().open(file.file());
        }
      }
      // return nothing (also applies if dialog is canceled)
      return null;
    }
  }

  /**
   * Refreshes the list of recent query files and updates the query path.
   * @param edit editor with the new file (can be {@code null})
   */
  void refreshHistory(final EditorArea edit) {
    final StringList paths = new StringList();
    if(edit != null) {
      final IOFile file = edit.file();
      if(edit == getEditor()) gui.gopts.setFile(GUIOptions.WORKPATH, file.parent());
      paths.add(file.path());
      tabs.setToolTipTextAt(tabs.indexOfComponent(edit), BaseXLayout.info(file, true));
    }
    for(final String old : gui.gopts.get(GUIOptions.EDITOR)) {
      if(paths.size() < BaseXHistory.MAX && (edit == null || !edit.file().eq(new IOFile(old))))
        paths.add(old);
    }

    // store sorted history
    gui.gopts.setFiles(GUIOptions.EDITOR, paths.finish());
    history.setEnabled(!paths.isEmpty());
  }

  /**
   * Closes all editors.
   */
  public void closeAll() {
    for(final EditorArea ea : editors()) {
      if(!closeEditor(ea)) break;
    }
    gui.saveOptions();
  }

  /**
   * Closes an editor.
   * @param edit editor to be closed (if {@code null}, the currently opened editor will be closed)
   */
  public void close(final EditorArea edit) {
    closeEditor(edit);
    gui.saveOptions();
  }

  /**
   * Closes an editor.
   * @param edit editor to be closed (if {@code null}, the currently opened editor will be closed)
   * @return {@code false} if closing was canceled
   */
  private boolean closeEditor(final EditorArea edit) {
    final EditorArea ea = edit != null ? edit : getEditor();
    if(ea.modified() && !confirm(ea)) return false;

    // remember breakpoints, remove reference to last executed file
    breakpoints();
    if(!ea.opened()) breakpoints.remove(ea.file().path());
    if(execFile != null && ea.file().path().equals(execFile.path())) execFile = null;
    tabs.remove(ea);
    for(int v = visits.size() - 1; v >= 0; v--) {
      if(visits.get(v).edit() != ea) continue;
      visits.remove(v);
      if(v < visit) visit--;
    }
    // no panels left: open default tab
    if(tabs.getTabCount() == 0) {
      addTab();
      SwingUtilities.invokeLater(this::toggleProject);
    } else {
      focusEditor();
    }
    return true;
  }

  /**
   * Starts a thread, which shows a waiting info after a short timeout.
   * @param id thread ID
   */
  public void pleaseWait(final int id) {
    final Timer timer = new Timer(WAIT_DELAY, e -> {
      if(gui.running(id)) {
        if(!debug.paused()) status(PLEASE_WAIT_D);
        stop.setEnabled(true);
      }
    });
    timer.setRepeats(false);
    timer.start();
  }

  // DEBUGGING ====================================================================================

  /**
   * Debugs the current query, or continues or pauses a debugged query.
   */
  public void debug() {
    if(debug.active()) debug.resume();
    else if(!gui.updating) run(Action.DEBUG);
  }

  /**
   * Prepares a command for being debugged.
   * @param cmd command
   * @param file debugged file
   * @param text text of the file
   */
  private void debug(final Command cmd, final IOFile file, final byte[] text) {
    cmd.jc().debug = debug.start();
    cmd.jc().debug.source(file.path(), text);
    breakpoints();
    gui.refreshControls(false);
  }

  /**
   * Shows the debug panel on the right or at the bottom.
   */
  void arrangeDebug() {
    final boolean right = gui.gopts.get(GUIOptions.DEBUGRIGHT);
    debugSplit.anchor(1, gui.gopts.get(debugSize()), 100);
    debugSplit.horizontal(right);
    debug.arrange(right);
  }

  /**
   * Returns the option for the size of the debug panel.
   * @return option
   */
  private NumberOption debugSize() {
    return gui.gopts.get(GUIOptions.DEBUGRIGHT) ? GUIOptions.DEBUGWIDTH : GUIOptions.DEBUGSIZE;
  }

  /**
   * Finishes debugging. The panel stays visible if it shows the state at the error of the query.
   * @param ex exception of the query (can be {@code null})
   */
  public void debugged(final Exception ex) {
    if(!debug.finish(ex)) debugSplit.visible(false);
    gui.refreshControls(false);
  }

  /**
   * Debugs the current query, or continues a debugged query, until the line with the caret is
   * reached.
   */
  public void runToCursor() {
    final EditorArea edit = getEditor();
    if(!debug.active()) {
      if(!gui.updating) run(Action.DEBUG_CURSOR);
    } else {
      track(edit);
      if(source(edit) != null)
        debug.resume(edit.file().path(), edit.editor.trackedLine(edit.getCaret()));
    }
  }

  /**
   * Returns the debugged text of an editor.
   * @param edit editor
   * @return text (can be {@code null})
   */
  private byte[] source(final EditorArea edit) {
    return debug.source(edit.file().path());
  }

  /**
   * Tracks the lines of an editor if a query is debugged.
   * @param edit editor
   */
  private void track(final EditorArea edit) {
    final byte[] source = source(edit);
    // modules that have not been parsed yet will be read from disk
    edit.editor.track(source != null || !debug.active() ? source : edit.saved());
  }

  /**
   * Adopts, moves and saves the breakpoints of all editors, and passes them on to the debugger.
   */
  public void breakpoints() {
    for(final EditorArea edit : editors()) {
      final String path = edit.file().path();
      track(edit);
      // the lines are incomplete while a file is being parsed
      if(debug.paused()) edit.editor.moveBreakpoints(debug.lines(path));
      // stored breakpoints refer to the saved texts
      breakpoints.put(path, edit.editor.breakpoints(edit.saved()));
    }
    // files without breakpoints are passed on as well, as breakpoints may have been removed
    debugBreakpoints();
    breakpoints.values().removeIf(Map::isEmpty);
    saveBreakpoints();
  }

  /**
   * Passes on the breakpoints of all files to the debugger.
   */
  private void debugBreakpoints() {
    final TreeMap<String, Map<Integer, Breakpoint>> map = new TreeMap<>(breakpoints);
    // debugged files that have been closed: keep the breakpoints of the session
    map.keySet().removeIf(path -> debug.source(path) != null);
    for(final EditorArea edit : editors()) {
      // breakpoints of debugged files refer to the debugged texts
      if(source(edit) != null) map.put(edit.file().path(), edit.editor.trackedBreakpoints());
    }
    debug.breakpoints(map);
  }

  /**
   * Saves the breakpoints of all files in the options.
   */
  private void saveBreakpoints() {
    final StringList list = new StringList();
    breakpoints.forEach((path, lines) -> lines.forEach((line, bp) ->
      list.add((bp.enabled() ? line : -line) + "\t" + path + '\t' + bp.condition() + '\t' +
      bp.hits() + '\t' + bp.message())));
    gui.gopts.set(GUIOptions.BREAKPOINTS, list.finish());
  }

  /**
   * Returns the breakpoints of all files.
   * @return lines of the current texts and breakpoints, grouped by path
   */
  public Map<String, Map<Integer, Breakpoint>> allBreakpoints() {
    final TreeMap<String, Map<Integer, Breakpoint>> map = new TreeMap<>(IO.COMPARATOR);
    breakpoints.forEach((path, lines) -> map.put(path, new TreeMap<>(lines)));
    for(final EditorArea edit : editors()) {
      map.put(edit.file().path(), edit.editor.breakpoints(edit.getText()));
    }
    return map;
  }

  /**
   * Assigns the breakpoints of a file.
   * @param file file
   * @param lines lines of the current text and breakpoints
   */
  public void breakpoints(final IOFile file, final Map<Integer, Breakpoint> lines) {
    final EditorArea edit = editor(file);
    if(edit != null) {
      edit.breakpoints(lines);
    } else {
      breakpoints.put(file.path(), lines);
      debug.breakpoints(Map.of(file.path(), lines));
    }
    breakpoints();
  }

  /**
   * Shows the status of a debugged query.
   * @param st stop (can be {@code null})
   */
  void paused(final QueryDebugger.Stop st) {
    if(!debug.paused()) {
      // the query may have finished, but its result is still being displayed
      if(debug.active() && stop.isEnabled()) status(PLEASE_WAIT_D);
      return;
    }
    breakpoints();
    stop.setEnabled(true);
    debugSplit.visible(true);
    final boolean breakpoint = st.reason() == QueryDebugger.Reason.BREAKPOINT;
    status((breakpoint ? BREAKPOINT : PAUSED) + COLS + st.frames().getFirst() +
      (st.locks().locking() ? MIDDOT + st.locks() : ""));
    info.setIcon(null);
    if(st.error() != null) info.setText((breakpoint ? BREAKPOINT_CONDITION + COLS : "") +
      st.error().getLocalizedMessage(), Msg.ERROR);
    gui.refreshControls(false);
  }

  /**
   * Highlights and jumps to the position at which a query is stopped.
   * @param position position (can be {@code null})
   * @param caller position belongs to a caller of the current function
   */
  void position(final DebugPosition position, final boolean caller) {
    for(final EditorArea edit : editors()) {
      edit.stop(null, false);
      // edits of all debugged files are tracked as soon as the query is stopped
      track(edit);
    }
    final IOFile file = position != null ? position.file() : null;
    if(file == null) return;

    EditorArea edit = editor(file);
    if(edit != null) tabs.setSelectedComponent(edit);
    else if(file.exists()) edit = open(file);
    if(edit == null) return;
    // the offsets refer to the debugged text
    track(edit);
    final byte[] source = source(edit);
    if(source == null || position.end > source.length) return;
    final int start = edit.stop(new int[] { position.start, position.end }, caller);
    if(start != -1) edit.jump(start);
  }

  /**
   * Parses the current query after a little delay.
   * @param input query input
   * @param file file
   */
  private void parse(final String input, final IO file) {
    final int id = cancelParse();
    exceptions = List.of();
    PARSER.schedule(() -> {
      // parse (and compile) query, and show the outcome in the event dispatch thread
      final ArrayList<QueryException> errors = new ArrayList<>();
      List<Remark> remarks = null;
      try(QueryContext qc = new QueryContext(gui.context); Binding bound = qc.bind()) {
        // check if the run is obsolete
        parsing.set(qc);
        if(id != parseID.get()) return;
        errors.addAll(qc.check(input, file.path()));
        if(errors.isEmpty() && gui.gopts.get(GUIOptions.COMPILERT)) {
          qc.info.detailed = gui.gopts.get(GUIOptions.ALLOPTS);
          qc.compile();
          remarks = qc.info.remarks();
          final MainModule main = qc.code.main;
          final QueryException ex = main != null ? FnError.compileError(main.expr) : null;
          if(ex != null) throw ex;
        }
      } catch(final QueryException ex) {
        errors.add(ex);
      } catch(final JobException ex) {
        // run has been superseded
        Util.debug(ex);
        return;
      } finally {
        parsing.set(null);
      }
      final List<Remark> list = remarks;
      SwingUtilities.invokeLater(() -> {
        // discard the outcome of a parse run that has been superseded
        if(id != parseID.get()) return;
        exceptions = errors;
        info(errors.isEmpty() ? null : errors.getFirst());
        if(list != null) remarks(list);
      });
    }, SEARCH_DELAY, TimeUnit.MILLISECONDS);
  }

  /**
   * Invalidates the current parse run and stops it.
   * @return new parse ID
   */
  private int cancelParse() {
    final int id = parseID.incrementAndGet();
    final QueryContext running = parsing.get();
    if(running != null) running.stop();
    return id;
  }

  /**
   * Processes the result from a command or query execution.
   * @param th exception or {@code null}
   * @param stopped {@code true} if evaluation was stopped
   * @param refresh refresh buttons
   */
  public void info(final Throwable th, final boolean stopped, final boolean refresh) {
    // do not refresh view when query is running
    if(!refresh && stop.isEnabled()) return;

    cancelParse();
    final EditorArea editor = getEditor();
    String path = "";
    if(editor != null) {
      path = editor.file().path();
      editor.resetError();
    }

    if(refresh) {
      stop.setEnabled(false);
      refreshMark();
    }

    if(stopped || th == null) {
      exceptions = List.of();
      status(stopped ? INTERRUPTED : OK);
    } else {
      final String msg = Util.message(th), local = th.getLocalizedMessage();
      info.setText(local != null ? local : msg, Msg.ERROR);
      final String tt = msg.replace("<", "&lt;").replace(">", "&gt;").
        replaceAll("\r?\n", "<br/>").replaceAll("(<br/>.*?)<br/>.*", "$1");
      info.setToolTipText("<html>" + tt + "</html>");

      final QueryException error = switch(th) {
        case final QueryIOException ex -> ex.getCause();
        case final QueryException ex -> ex;
        default -> null;
      };
      // other errors have no position (failed tests, commands)
      final InputInfo ii = error != null ? error.info() : th instanceof final SAXParseException ex ?
        new InputInfo(path, ex.getLineNumber(), ex.getColumnNumber()) : null;
      inputInfo(ii);
      // an evaluated query raises the first error of the last parse run
      if(!Checks.any(exceptions, ex -> Objects.equals(ex.info(), ii)))
        exceptions = error != null ? List.of(error) : List.of();
      // the first error may be located in another file
      if(editor != null) editor.error(-1, errors(editor, exceptions));
      markError(false);
      // the caret may have been moved to another error
      if(!refresh && editor != null) showError();
    }
  }

  /**
   * Shows the message of the error that starts at the caret.
   */
  private void showError() {
    final EditorArea edit = getEditor();
    final String message = edit.errorMessage();
    if(message == null) return;
    info.setText(message, Msg.ERROR);
    info.setToolTipText(message);
    final int[] caret = edit.caretPos();
    inputInfo(new InputInfo(edit.file().path(), caret[0], caret[1]));
  }

  /**
   * Shows remarks of the optimizer, profiled calls or test results in the margins of the editors.
   * @param remarks remarks
   */
  public void remarks(final List<Remark> remarks) {
    final TreeMap<String, TreeMap<Integer, Remark>> files = new TreeMap<>(IO.COMPARATOR);
    for(final Remark remark : remarks) {
      final InputInfo ii = remark.info();
      // spaces are narrow in proportional fonts
      final String indent = "    ".repeat(remark.level());
      if(ii.path() != null) files.computeIfAbsent(new IOFile(ii.path()).path(),
        path -> new TreeMap<>()).merge(ii.line(), new Remark(ii, indent + LI + remark.message(),
        remark.severity()), Remark::merge);
    }
    SwingUtilities.invokeLater(() -> {
      for(final EditorArea edit : editors()) {
        final TreeMap<Integer, Remark> lines = files.get(edit.file().path());
        // the positions refer to the evaluated text, or to the saved contents of other modules
        if(edit == getEditor() ? eq(edit.getText(), edit.last) || !edit.modified() :
          lines != null && !edit.modified())
          edit.remarks(lines != null ? lines : new TreeMap<>());
      }
    });
  }

  /**
   * Shows a status message without error position.
   * @param text message
   */
  private void status(final String text) {
    info.setText(text, Msg.SUCCESS);
    info.setToolTipText(null);
    inputInfo(null);
  }

  /**
   * Assigns the position to which a click on the status message jumps.
   * @param ii input info (can be {@code null})
   */
  private void inputInfo(final InputInfo ii) {
    inputInfo = ii;
    info.setCursor(ii != null ? CURSORHAND : CURSORARROW);
  }

  /**
   * Jumps to the specified file and position.
   * @param link link
   */
  public void jump(final String link) {
    // discard the enclosing declaration of an error location: "name (path, line/column)"
    final Matcher m = LINK.matcher(link.endsWith(")") ?
      link.substring(link.indexOf('(') + 1, link.length() - 1) : link);
    if(m.matches()) {
      inputInfo(new InputInfo(m.group(1), Strings.toInt(m.group(2)),
        Strings.toInt(m.group(3))));
      markError(true);
    } else {
      Util.stack("No match found: " + link);
    }
  }

  /**
   * Jumps to the next or previous error of the current editor or of another file with errors.
   * @param next next/previous flag
   */
  public void jumpToError(final boolean next) {
    final EditorArea edit = getEditor();
    final boolean found = edit.jumpToError(next, false);
    final InputInfo ii = found ? null : fileError(edit.file(), next);
    if(ii != null) {
      inputInfo(ii);
      markError(true);
      // proceed from the first to the last error of the file
      if(!next) getEditor().jumpToError(false, true);
    } else if(found || edit.jumpToError(next, true)) {
      focusEditor();
    }
    showError();
  }

  /**
   * Returns the error of the next or previous file with errors.
   * @param file current file
   * @param next next/previous flag
   * @return input info (can be {@code null})
   */
  private InputInfo fileError(final IOFile file, final boolean next) {
    // errors of a file can be located in an imported module
    final TreeMap<String, InputInfo> errors = new TreeMap<>(IO.COMPARATOR);
    for(final ArrayList<QueryException> list : project.errors().values()) firstErrors(list, errors);
    final TreeMap<String, InputInfo> current = new TreeMap<>(IO.COMPARATOR);
    firstErrors(exceptions, current);
    final NavigableMap<String, InputInfo> map = next ? errors : errors.descendingMap();
    // prefer the current errors: they may be located in files outside the project
    final ArrayList<InputInfo> candidates = new ArrayList<>(current.values());
    if(inputInfo != null && inputInfo.path() != null) candidates.add(inputInfo);
    candidates.addAll(map.tailMap(file.path()).values());
    candidates.addAll(map.headMap(file.path()).values());
    for(final InputInfo ii : candidates) {
      final IOFile io = new IOFile(ii.path());
      if(!io.eq(file) && io.exists()) return ii;
    }
    return null;
  }

  /**
   * Collects the first error of each file.
   * @param list errors
   * @param errors first errors, indexed by file paths
   */
  private static void firstErrors(final List<QueryException> list,
      final TreeMap<String, InputInfo> errors) {
    for(final QueryException ex : list) {
      if(ex.path() != null) errors.merge(new IOFile(ex.path()).path(), ex.info(),
        BinaryOperator.minBy(Comparator.comparingInt(InputInfo::line).
          thenComparingInt(InputInfo::column)));
    }
  }

  /**
   * Jumps to the current error.
   * @param jump jump to error position (if necessary, open file)
   */
  private void markError(final boolean jump) {
    final InputInfo ii = inputInfo;
    if(ii == null || ii.path() == null) return;

    final IOFile file = new IOFile(ii.path());
    final EditorArea found = editor(file);
    if(jump) getEditor().visit();
    final EditorArea opened = jump ? open(file) : found;
    // no editor available
    if(opened == null) return;

    // mark error, jump to error position
    final TreeMap<Integer, QueryException> errors = errors(opened, exceptions);
    // the opened file has not been parsed yet
    if(errors.isEmpty() && !opened.modified()) {
      for(final ArrayList<QueryException> list : project.errors().values())
        errors.putAll(errors(opened, list));
    }
    final int ep = opened.error(pos(opened.getText(), ii.line(), ii.column()), errors);

    if(jump) {
      opened.setCaret(ep);
      posCode.invokeLater();
      // jump to file in project view if file was opened by this function call
      if(found == null) project.jumpTo(opened.file(), false);
    }
  }

  /**
   * Returns the errors that are located in the text of an editor.
   * @param edit editor
   * @param list errors
   * @return errors, indexed by their positions
   */
  private static TreeMap<Integer, QueryException> errors(final EditorArea edit,
      final List<QueryException> list) {
    final TreeMap<Integer, QueryException> errors = new TreeMap<>();
    for(final QueryException ex : list) {
      if(ex.path() != null && new IOFile(ex.path()).eq(edit.file()))
        errors.putIfAbsent(pos(edit.getText(), ex.line(), ex.column()), ex);
    }
    return errors;
  }

  /**
   * Returns an editor offset for the specified line and column.
   * @param text text
   * @param line line
   * @param col column
   * @return position
   */
  static int pos(final byte[] text, final int line, final int col) {
    final int tl = text.length;
    int ep = tl;
    for(int t = 0, l = 1, c = 1; t < tl; c++, t += cl(text, t)) {
      if(l > line || l == line && c == col) {
        ep = t;
        break;
      }
      if(text[t] == '\n') {
        ++l;
        c = 0;
      }
    }
    if(ep < tl && Character.isLetterOrDigit(cp(text, ep))) {
      while(ep > 0 && Character.isLetterOrDigit(cp(text, ep - 1))) ep--;
    }
    return ep;
  }

  /**
   * Returns paths of all open files.
   * @return file paths
   */
  public String[] openFiles() {
    // remember opened files
    final StringList files = new StringList();
    for(final EditorArea edit : editors()) {
      if(edit.opened()) files.add(edit.file().path());
    }
    return files.finish();
  }

  /**
   * Returns the current editor.
   * @return editor or {@code null}
   */
  public EditorArea getEditor() {
    return tabs.getSelectedComponent() instanceof final EditorArea edit ? edit : null;
  }

  /**
   * Updates the references to renamed files.
   * @param old old file reference
   * @param renamed updated file reference
   */
  public void rename(final IOFile old, final IOFile renamed) {
    // a directory contains its descendants, a file only contains itself
    final int ol = old.path().length();
    for(final EditorArea edit : editors()) {
      final IOFile file = edit.file();
      if(edit.opened() && old.contains(file))
        edit.assign(new IOFile(renamed.path() + file.path().substring(ol)), true);
    }
    // move stored breakpoints
    for(final String path : breakpoints.keySet().toArray(String[]::new)) {
      if(old.contains(new IOFile(path)))
        breakpoints.put(renamed.path() + path.substring(ol), breakpoints.remove(path));
    }
    breakpoints();
  }

  /**
   * Refreshes the query modification flag.
   * @param edit editor
   * @param enforce enforce action
   */
  void refreshControls(final EditorArea edit, final boolean enforce) {
    // update modification flag
    final boolean modified = edit.modified();
    if(modified == edit.marked && !enforce) return;

    edit.marked = modified;

    // update tab title
    String title = edit.file().name();
    if(modified) title += '*';
    edit.label.setText(title);

    // update components
    gui.refreshControls(false);
    gui.setTitle();
    posCode.invokeLater();
    refreshMark();
  }

  /** Code for setting cursor position. */
  public final GUICode<Void> posCode = new GUICode<>() {
    @Override
    public void execute(final Void arg) {
      final int[] cp = getEditor().caretPos();
      pos.setText(cp[0] + "\u2009:\u2009" + cp[1]);
    }
  };

  /**
   * Remembers the caret position of an editor before a jump.
   * @param edit editor
   */
  void visit(final EditorArea edit) {
    visits.subList(visit, visits.size()).clear();
    final Visit position = new Visit(edit);
    if(!visits.isEmpty() && visits.getLast().equals(position)) return;
    visits.add(position);
    if(visits.size() > MAX_VISITS) visits.removeFirst();
    visit = visits.size();
  }

  /**
   * Returns to the previous or next visited position.
   * @param next next/previous flag
   */
  public void visit(final boolean next) {
    // the current position is remembered for returning to it, unless it equals the last one
    final Visit position = new Visit(getEditor());
    if(visit == visits.size() && visit > 0 && visits.getLast().equals(position)) visit--;
    if(next ? visit >= visits.size() - 1 : visit == 0) return;
    if(visit == visits.size()) visits.add(position);
    else visits.set(visit, position);
    visit += next ? 1 : -1;

    final Visit target = visits.get(visit);
    final EditorArea edit = target.edit();
    tabs.setSelectedComponent(edit);
    edit.setCaret(Math.min(target.pos(), edit.getText().length));
    posCode.invokeLater();
    focusEditor();
  }

  /**
   * Saves all opened editors.
   */
  public void saveAll() {
    for(final EditorArea edit : editors()) {
      if(edit.opened()) edit.save();
    }
  }

  /**
   * Finds the editor that contains the specified file.
   * @param file file to be found
   * @return editor or {@code null}
   */
  public EditorArea editor(final IO file) {
    for(final EditorArea edit : editors()) {
      if(edit.file().eq(file)) return edit;
    }
    return null;
  }

  /**
   * Chooses a unique dummy file reference for a new tab.
   * @return io reference
   */
  private IOFile newTabFile() {
    int n = 0;
    for(final EditorArea edit : editors()) {
      final String name = edit.file().name();
      final String num = name.replaceAll("^" + NEW_FILE + "(\\d*)$", "$1");
      if(!edit.opened() && !name.equals(num)) {
        n = Math.max(n, num.isEmpty() ? 1 : Strings.toInt(num));
      }
    }
    return new IOFile(gui.gopts.get(GUIOptions.WORKPATH), NEW_FILE + (n == 0 ? "" : n + 1));
  }

  /**
   * Adds a new editor tab.
   * @return editor reference
   */
  private EditorArea addTab() {
    final EditorArea edit = new EditorArea(this, newTabFile());
    edit.setFont(mfont);

    final BaseXBack tab = new BaseXBack(false).layout(new BorderLayout(10, 0));
    tab.add(edit.label, BorderLayout.CENTER);

    final AbstractButton close = tabButton("e_close", "e_close_hover");
    close.addActionListener(e -> close(edit));
    tab.add(close, BorderLayout.EAST);

    tabs.add(edit, tab, tabs.getTabCount());
    return edit;
  }

  /**
   * Adds a new tab button.
   * @param icon name of button icon
   * @param rollover rollover icon
   * @return button
   */
  private AbstractButton tabButton(final String icon, final String rollover) {
    final AbstractButton close = BaseXButton.get(icon, null, false, gui);
    close.setBorder(BaseXLayout.border(2, 0, 2, 0));
    close.setContentAreaFilled(false);
    close.setFocusable(false);
    close.setRolloverIcon(BaseXImages.icon(rollover));
    return close;
  }

  /**
   * Shows a confirmation dialog for the specified editor, or all editors.
   * @param edit editor to be saved, or {@code null} to save all editors
   * @return {@code true} if all editors were confirmed
   */
  public boolean confirm(final EditorArea edit) {
    final boolean all = edit == null;
    final EditorArea[] eas = all ? editors() : new EditorArea[] { edit };
    final String[] buttons = all && eas.length > 1 ? new String[] { CLOSE_ALL } : new String[0];

    for(final EditorArea ea : eas) {
      tabs.setSelectedComponent(ea);
      if(ea.modified() && (ea.opened() || edit != null && trim(ea.getText()).length != 0)) {
        final String msg = Util.info(CLOSE_FILE_X, ea.file().name());
        final String action = BaseXDialog.yesNoCancel(gui, msg, buttons);
        if(action == null || action.equals(B_YES) && !save()) return false;
        else if(action.equals(CLOSE_ALL)) break;
      }
    }

    // close application: remember opened files
    final IOFile tmpDir = new IOFile(Prop.TEMPDIR, Prop.PROJECT);
    if(edit == null && eas.length > 0 && tmpDir.md()) {
      try {
        final String prefix = Prop.HOMEDIR.hashCode() + "-";
        int c = 0;
        for(final EditorArea ea : eas) {
          final byte[] text = ea.getText();
          if(!ea.opened() && text.length > 0) {
            new IOFile(tmpDir, prefix + c++ + IO.TMPSUFFIX).write(text);
          }
        }
      } catch(final IOException ex) {
        Util.debug(ex);
      }
    }
    return true;
  }

  /**
   * Returns all editors.
   * @return editors
   */
  EditorArea[] editors() {
    final ArrayList<EditorArea> edits = new ArrayList<>();
    // iterate through tab indexes: the order of child components is not updated when tabs are moved
    for(int t = 0; t < tabs.getTabCount(); t++) {
      if(tabs.getComponentAt(t) instanceof final EditorArea edit) edits.add(edit);
    }
    return edits.toArray(EditorArea[]::new);
  }

  /**
   * Visited editor position.
   * @param edit editor
   * @param pos caret position
   */
  private record Visit(EditorArea edit, int pos) {
    /**
     * Constructor for the current caret position of an editor.
     * @param edit editor
     */
    Visit(final EditorArea edit) {
      this(edit, edit.getCaret());
    }
  }
}
