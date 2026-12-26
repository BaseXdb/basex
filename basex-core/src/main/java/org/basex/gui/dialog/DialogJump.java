package org.basex.gui.dialog;

import static org.basex.core.Text.*;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.function.*;

import javax.swing.*;

import org.basex.core.*;
import org.basex.gui.*;
import org.basex.gui.layout.*;
import org.basex.gui.listener.*;
import org.basex.gui.view.editor.*;
import org.basex.io.*;
import org.basex.query.edit.*;
import org.basex.util.*;

/**
 * Dialog window for jumping to a position of the current file or another file of the project.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DialogJump extends BaseXDialog {
  /** Distance from the bottom right corner of the main window. */
  private static final int MARGIN = 20;

  /** Dialogs, indexed by their titles. */
  private static final HashMap<String, DialogJump> DIALOGS = new HashMap<>();

  /** Filter input. */
  private final BaseXTextField filter;
  /** Filtered targets. */
  private final JList<Target> list = new JList<>();
  /** Targets of the current text, followed by those of the other files of the project. */
  private final ArrayList<Target> targets = new ArrayList<>();

  /** Consumer for jumping to a new selection (can be {@code null}). */
  private IntConsumer jump;
  /** Last filter input. */
  private String last;
  /** Caret position before the dialog was opened. */
  private int start;

  /**
   * Default constructor.
   * @param gui reference to the main window
   * @param title title
   * @param width width of the list
   */
  private DialogJump(final GUI gui, final String title, final int width) {
    super(gui, title);

    filter = new BaseXTextField(this).hint(Text.FIND + ELLIPSIS);
    filter.addKeyListener((KeyPressedListener) e -> {
      // cursor keys scroll through the list instead of moving the caret
      if(BaseXLayout.scroll(list, e)) e.consume();
      else if(KeyStroke.getKeyStrokeForEvent(e).equals(BaseXLayout.keyStroke(
        GUIMenuCmd.C_TOGGLE_BREAKPOINT))) close(true);
    });

    list.setCellRenderer(new Renderer());
    list.setFocusable(false);
    list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    list.addMouseListener((MouseClickedListener) e -> {
      final int index = list.locationToIndex(e.getPoint());
      if(index == -1) return;
      list.setSelectedIndex(index);
      if(e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) close();
    });
    list.addListSelectionListener(e -> jump(list.getSelectedValue()));
    list.setFont(list.getFont().deriveFont((float) GUIConstants.dmfont.getSize() + 2));
    filter.setFont(list.getFont());

    final JScrollPane scroll = new JScrollPane(list);
    BaseXLayout.setWidth(filter, width);
    BaseXLayout.setWidth(scroll, width);
    BaseXLayout.setHeight(scroll, list.getFont().getSize() * 20);

    final BaseXBack p = new BaseXBack(new BorderLayout(0, 8));
    p.add(filter, BorderLayout.NORTH);
    p.add(scroll, BorderLayout.CENTER);
    set(p, BorderLayout.CENTER);

    setResizable(true);
  }

  /**
   * Activates the dialog window.
   * @param gui reference to the main window
   * @param title title
   * @param width width of the list (only considered if the dialog is opened for the first time)
   * @param targets targets of the current text, followed by those of other files
   * @param pos current caret position
   * @param jump consumer for jumping to a position of the current text
   */
  public static void show(final GUI gui, final String title, final int width,
      final List<Target> targets, final int pos, final IntConsumer jump) {
    DialogJump dialog = DIALOGS.get(title);
    final boolean create = dialog == null;
    if(create) {
      dialog = new DialogJump(gui, title, width);
      DIALOGS.put(title, dialog);
    }
    dialog.init(targets, pos, jump);
    if(create) dialog.finish();
    else dialog.setVisible(true);
    // release the navigated editor
    dialog.init(List.of(), 0, null);
  }

  @Override
  protected void place() {
    setLocation(gui.getX() + gui.getWidth() - getWidth() - MARGIN,
        gui.getY() + gui.getHeight() - getHeight() - MARGIN);
  }

  @Override
  public void close() {
    close(false);
  }

  /**
   * Closes the dialog and jumps to the selected target.
   * @param breakpoint add or remove the breakpoint of the line
   */
  private void close(final boolean breakpoint) {
    // the selection does not change if the list has a single entry: jump explicitly
    final Target target = list.getSelectedValue();
    jump(target);
    super.close();
    if(target == null) return;

    // other files are opened after the dialog has been closed
    final boolean other = target.file != null;
    final EditorArea edit = other ? gui.editor.open(target.file) : gui.editor.getEditor();
    if(edit == null) return;
    if(other) edit.jump(target);
    if(breakpoint) edit.toggleBreakpoint();
  }

  @Override
  public void cancel() {
    // return to the original caret position
    if(jump != null) jump.accept(start);
    super.cancel();
  }

  @Override
  public void action(final Object source) {
    final String text = filter.getText();
    if(!text.equals(last)) {
      last = text;
      refresh();
      select(0);
    }
  }

  /**
   * Initializes the dialog.
   * @param trgs targets of the current text, followed by those of other files
   * @param pos current caret position
   * @param consumer consumer for jumping to a position (can be {@code null})
   */
  private void init(final List<Target> trgs, final int pos, final IntConsumer consumer) {
    // the preselected target is not jumped to: the caret is already there
    jump = null;
    start = pos;
    targets.clear();
    targets.addAll(trgs);
    last = "";
    filter.setText("");
    refresh();

    // preselect the last target of the current text that precedes the caret
    int index = 0;
    final int ts = targets.size();
    for(int t = 0; t < ts && targets.get(t).file == null; t++) {
      if(targets.get(t).pos <= pos) index = t;
    }
    select(index);
    jump = consumer;
  }

  /**
   * Jumps to a position of the current text, or to the original position for other files.
   * @param target target (can be {@code null})
   */
  private void jump(final Target target) {
    if(jump != null && target != null) {
      jump.accept(target.file == null ? target.pos : start);
    }
  }

  /**
   * Refreshes the list of targets.
   */
  private void refresh() {
    final String text = last.toLowerCase(Locale.ENGLISH);
    final int max = gui.gopts.get(GUIOptions.MAXHITS);
    final ArrayList<Target> filtered = new ArrayList<>();
    for(final Target target : targets) {
      // declarations of other files are only considered if a string has been entered
      if(target.file != null && (filtered.size() >= max ||
        target.declaration != null && text.isEmpty())) break;
      if(target.toString().toLowerCase(Locale.ENGLISH).contains(text)) filtered.add(target);
    }
    list.setListData(filtered.toArray(Target[]::new));
  }

  /**
   * Selects the specified list entry.
   * @param index entry index
   */
  private void select(final int index) {
    if(index >= 0 && index < list.getModel().getSize()) {
      list.setSelectedIndex(index);
      list.ensureIndexIsVisible(index);
    }
  }

  /**
   * Renderer for targets: name or position, contents and path.
   */
  private final class Renderer extends BaseXFileRenderer<Target> {
    @Override
    protected void render(final Target target) {
      final IOFile file = target.file != null ? target.file : gui.editor.getEditor().file();
      if(target.declaration != null) set(file, target.name, "", file.name());
      else set(file, file.location(target.line), target.name, "");
    }
  }

  /**
   * Target.
   * @param file file ({@code null}: current text)
   * @param name name of the declaration, or contents of the line
   * @param line line number ({@code 0}: declaration)
   * @param pos position in the text
   * @param declaration declaration ({@code null}: usage)
   */
  public record Target(IOFile file, String name, int line, int pos, Declaration declaration) {
    /** Maximum length of a name that shows the contents of a line. */
    private static final int MAX = 100;

    /**
     * Constructor for a declaration.
     * @param file file ({@code null}: current text)
     * @param declaration declaration
     */
    public Target(final IOFile file, final Declaration declaration) {
      this(file, declaration.name(), 0, declaration.pos(), declaration);
    }

    /**
     * Returns targets for ranges of a text, named by the contents of their lines.
     * @param file file ({@code null}: current text)
     * @param text text
     * @param ranges start and end positions in ascending order
     * @return targets
     */
    public static ArrayList<Target> get(final IOFile file, final byte[] text,
        final ArrayList<int[]> ranges) {
      final ArrayList<Target> targets = new ArrayList<>();
      int line = 1, start = 0, p = 0;
      String name = null;
      for(final int[] range : ranges) {
        for(; p < range[0]; p++) {
          if(text[p] != '\n') continue;
          line++;
          start = p + 1;
          name = null;
        }
        if(name == null) {
          final int end = Token.indexOf(text, '\n', p);
          name = Token.string(Token.normalize(
            Token.subtoken(text, start, end == -1 ? text.length : end)));
          if(name.length() > MAX) name = name.substring(0, MAX) + ELLIPSIS;
        }
        targets.add(new Target(file, name, line, range[0], null));
      }
      return targets;
    }

    @Override
    public String toString() {
      return declaration != null ? name : line + COLS + name;
    }
  }
}
