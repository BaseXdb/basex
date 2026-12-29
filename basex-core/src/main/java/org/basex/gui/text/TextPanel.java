package org.basex.gui.text;

import static org.basex.gui.GUIConstants.*;
import static org.basex.gui.layout.BaseXKeys.*;
import static org.basex.util.Token.*;

import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.function.*;

import javax.swing.*;
import javax.swing.Timer;

import org.basex.core.*;
import org.basex.gui.*;
import org.basex.gui.dialog.*;
import org.basex.gui.layout.*;
import org.basex.gui.listener.*;
import org.basex.gui.text.SearchBar.*;
import org.basex.gui.text.TextEditor.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.QueryInfo.*;
import org.basex.query.debug.*;
import org.basex.query.edit.*;
import org.basex.query.parse.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.basex.util.options.*;

/**
 * Renders and provides edit capabilities for text.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class TextPanel extends BaseXPanel {
  /** Vertical anchor of the text after a layout change. */
  private enum Align {
    /** Caret at the top. */ TOP,
    /** Caret in the middle. */ CENTER,
    /** Caret at the bottom. */ BOTTOM,
    /** Scroll position kept. */ KEEP,
    /** Anchored line kept in place. */ LINE;

    /**
     * Indicates if the caret will be scrolled into view.
     * @return result of check
     */
    boolean caret() {
      return this != KEEP && this != LINE;
    }
  }

  /** Maximum number of displayed lines of a remark. */
  private static final int MAX_REMARK_LINES = 30;

  /** Text editor. */
  public final TextEditor editor;
  /** Undo history. */
  public final History hist;

  /** Code completion popup. */
  private final CompletionPopup completion;
  /** Proposals of the current code completion, ordered by relevance (initially empty). */
  private ArrayList<ArrayList<Completion>> proposals = new ArrayList<>();
  /** Popup with the signature of the current function call. */
  private final SignaturePopup signature;
  /** Popup with the outline of the function or variable referenced by the mouse pointer. */
  private final SignaturePopup outline;
  /** Start of the line whose remark is shown ({@code -1}: no remark). */
  private int remarked = -1;

  /** Text caret. */
  private final Timer caretTimer;
  /** Renderer reference. */
  private final TextRenderer rend;
  /** Scrollbar reference. */
  private final BaseXScrollBar scroll;
  /** Horizontal scrollbar reference. */
  private final BaseXScrollBar hscroll;
  /** Panel with the horizontal scrollbar (hidden if long lines are wrapped). */
  private final BaseXBack hpanel;
  /** Editable flag. */
  private final boolean editable;

  /** Search bar (can be {@code null}). */
  protected SearchBar search;
  /** Link listener (can be {@code null}). */
  private LinkListener linkListener;
  /** Edit listener (can be {@code null}). */
  private EditListener editListener;

  /** Alignment of the scheduled layout update (can be {@code null}: no update scheduled). */
  private Align alignment;
  /** Indicates if the last key press was processed by the completion popup. */
  private boolean completed;
  /** Last number of mouse clicks. */
  private int clicks;
  /** Start point of a column selection (can be {@code null}). */
  private Point column;
  /** Last horizontal position. */
  private int lastX = -1;
  /** Last mouse position in the panel (can be {@code null}). */
  private Point mouse;
  /** Last checked mouse pointer (can be {@code null}). */
  private Pointer pointed;

  /**
   * Text, checked range and mode of a mouse pointer check.
   * @param text text
   * @param start start of the checked range (position of the pointer, or start of a name)
   * @param end end of the checked range
   * @param definition check for a definition
   */
  private record Pointer(byte[] text, int start, int end, boolean definition) {
    /**
     * Checks if the specified pointer position has already been checked.
     * @param txt text (compared by identity)
     * @param pos position of the pointer
     * @param def check for a definition
     * @return result of check
     */
    boolean covers(final byte[] txt, final int pos, final boolean def) {
      return text == txt && definition == def && pos >= start && pos <= end;
    }
  }

  /**
   * Constructor for a read-only panel.
   * @param win parent window
   */
  public TextPanel(final BaseXWindow win) {
    this(win, "");
  }

  /**
   * Constructor for a read-only panel.
   * @param win parent window
   * @param text initial text
   */
  public TextPanel(final BaseXWindow win, final String text) {
    this(win, text, false);
  }

  /**
   * Default constructor.
   * @param win parent window
   * @param text initial text
   * @param editable editable flag
   */
  protected TextPanel(final BaseXWindow win, final String text, final boolean editable) {
    super(win);
    this.editable = editable;
    final EditorOptions opts = new EditorOptions(gui.gopts);
    editor = new TextEditor(opts);
    completion = new CompletionPopup(this);
    signature = new SignaturePopup(this, false);
    // the outline is placed above the pointed row: the mouse cursor would hide it
    outline = new SignaturePopup(this, true);

    setFocusable(true);
    setFocusTraversalKeysEnabled(!editable);
    setCursor(CURSORTEXT);
    setBackground(backColor);
    setOpaque(editable);

    addMouseMotionListener(this);
    addMouseWheelListener(this);
    addComponentListener(this);
    // a layout update is postponed while the panel is hidden, e.g. in an inactive tab
    addHierarchyListener(e -> {
      if((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
        update(Align.LINE);
      }
    });
    addMouseListener(this);
    addKeyListener(this);

    addFocusListener((FocusGainedListener) e -> {
      if(isEnabled()) caret(true);
    });
    addFocusListener((FocusLostListener) e -> {
      caret(false);
      hidePopups();
    });

    setFont(dmfont);
    layout(new BorderLayout());

    scroll = new BaseXScrollBar(this);
    hscroll = new BaseXScrollBar(this, true);
    // popups are positioned relative to the text: hide them when the scrollbars are used
    final MouseAdapter hide = new MouseAdapter() {
      @Override
      public void mousePressed(final MouseEvent e) { hidePopups(); }
      @Override
      public void mouseWheelMoved(final MouseWheelEvent e) { hidePopups(); }
    };
    scroll.addMouseListener(hide);
    hscroll.addMouseListener(hide);
    // the vertical scrollbar forwards wheel events to this panel
    hscroll.addMouseWheelListener(hide);

    // the filler keeps the horizontal scrollbar clear of the vertical one
    final BaseXBack filler = new BaseXBack();
    BaseXLayout.setWidth(filler, scroll.getPreferredSize().width);
    hpanel = new BaseXBack().layout(new BorderLayout());
    hpanel.add(hscroll, BorderLayout.CENTER);
    hpanel.add(filler, BorderLayout.EAST);

    // the antialiasing option applies to the texts of the main window
    rend = new TextRenderer(editor, scroll, hscroll, editable, win.dialog() == null, opts);
    hpanel.setVisible(!rend.wrap());

    add(rend, BorderLayout.CENTER);
    add(scroll, BorderLayout.EAST);
    add(hpanel, BorderLayout.SOUTH);

    hist = new History(editable ? EMPTY : null);
    setText(text);
    // the initial text is no undoable change
    if(editable) hist.init(editor.text());

    final ArrayList<GUICommand> cmds = new ArrayList<>(Arrays.asList(
      new FindCmd(), new FindHitCmd(true), new FindHitCmd(false),
      new ToggleCmd(Text.MATCH_CASE, MATCHCASE, sb -> sb.mcase),
      new ToggleCmd(Text.WHOLE_WORD, WHOLEWORD, sb -> sb.word),
      new ToggleCmd(Text.REGULAR_EXPR, REGEX, sb -> sb.regex),
      new ToggleCmd(Text.DOT_ALL, DOTALL, sb -> sb.dotall), null));
    if(editable) {
      Collections.addAll(cmds, new HistoryCmd(true), new HistoryCmd(false), null,
        new AllCmd(), new CutCmd(), new CopyCmd(), new PasteCmd(), new DelCmd());
    } else {
      Collections.addAll(cmds, new AllCmd(), new CopyCmd());
    }
    final BaseXPopup popup = new BaseXPopup(this, cmds.toArray(GUICommand[]::new));
    if(editable) popup.area(p -> rend.gutter(p) && xquery() != null,
      GUIMenuCmd.C_TOGGLE_BREAKPOINT, GUIMenuCmd.C_BREAKPOINT_CONDITION,
      GUIMenuCmd.C_DISABLE_BREAKPOINT, null, GUIMenuCmd.C_RUN_TO_CURSOR);

    caretTimer = new Timer(500, e -> rend.blink());
    // names with a definition are indicated while the shortcut key is pressed
    final int key = Prop.MAC ? KeyEvent.VK_META : KeyEvent.VK_CONTROL;
    addKeyListener((KeyPressedListener) e -> {
      if(e.getKeyCode() == key) pointer(true);
    });
    addKeyListener((KeyReleasedListener) e -> {
      if(e.getKeyCode() == key) pointer(false);
    });
  }

  @Override
  public void removeNotify() {
    caretTimer.stop();
    super.removeNotify();
  }

  /**
   * Sets the output text.
   * @param t output text
   */
  public void setText(final String t) {
    setText(token(t));
  }

  /**
   * Sets the output text.
   * @param t output text
   */
  public void setText(final byte[] t) {
    setText(t, t.length);
  }

  /**
   * Returns a currently marked string if it does not extend over more than one line.
   * @return search string
   */
  public final String searchString() {
    final String string = editor.selected();
    return string.indexOf('\n') == -1 ? string : "";
  }

  /**
   * Returns the line and column of the current caret position.
   * @return line/column
   */
  public final int[] caretPos() {
    return rend.caretPos();
  }

  /**
   * Sets the output text.
   * @param text output text
   * @param size text size
   */
  public final void setText(final byte[] text, final int size) {
    byte[] txt = text.length == size ? text : Arrays.copyOf(text, size);
    // remove carriage returns
    txt = Token.replace(txt, new byte[] { '\r' }, Token.EMPTY);
    if(editor.text(txt)) hist.store(txt, editor.pos(), 0);
    resetError();
    update(Align.KEEP);
  }

  /**
   * Sets a syntax highlighter, based on the file format.
   * @param file file reference
   * @param opened indicates if file was opened from disk
   */
  protected final void setSyntax(final IO file, final boolean opened) {
    setSyntax(!opened ? new SyntaxXQuery() :
      binary(editor.text()) ? Syntax.SIMPLE :
      file.hasSuffix(IO.XQSUFFIXES) ? new SyntaxXQuery() :
      file.hasSuffix(IO.JSONSUFFIXES) ? new SyntaxJSON() :
      file.hasSuffix(IO.JSSUFFIXES) ? new SyntaxJS() :
      file.hasSuffix(IO.TSSUFFIXES) ? new SyntaxJS(SyntaxJS.Language.TYPESCRIPT) :
      file.hasSuffix(IO.JAVASUFFIX) ? new SyntaxJS(SyntaxJS.Language.JAVA) :
      file.hasSuffix(IO.BASEXSUFFIX) ?
      new SyntaxProperties(StaticOptions.class, MainOptions.class) :
      file.hasSuffix(IO.GUISUFFIX) ? new SyntaxProperties(GUIOptions.class) :
      file.hasSuffix(IO.PROPSUFFIXES) ? new SyntaxProperties() :
      file.hasSuffix(IO.DTDSUFFIXES) ? new SyntaxDTD() :
      file.hasSuffix(IO.MDSUFFIXES) ? new SyntaxMD() :
      file.hasSuffix(IO.CSVSUFFIXES) ? new SyntaxCSV() :
      file.hasSuffix(IO.CSSSUFFIX) ? new SyntaxCSS() :
      file.hasSuffix(IO.BXSSUFFIX) &&
      Syntax.cp(editor.text(), skipWs(editor.text(), 0)) != '<' ?
      new SyntaxCommands() :
      file.hasSuffix(gui.gopts.xmlSuffixes()) || file.hasSuffix(IO.HTMLSUFFIXES) ||
      file.hasSuffix(IO.XSLSUFFIXES) || file.hasSuffix(IO.BXSSUFFIX) ?
      new SyntaxXML() : Syntax.SIMPLE);
  }

  /**
   * Checks if the specified text starts with binary data.
   * @param text text
   * @return result of check
   */
  private static boolean binary(final byte[] text) {
    // control characters other than whitespace indicate binary data
    for(int t = 0, tl = Math.min(text.length, 4096); t < tl; t++) {
      final byte b = text[t];
      if(b >= 0 && b < ' ' && !ws(b)) return true;
    }
    return false;
  }

  /**
   * Returns the editable flag.
   * @return boolean result
   */
  public final boolean isEditable() {
    return editable;
  }

  /**
   * Sets a syntax highlighter.
   * @param syntax syntax reference
   */
  public final void setSyntax(final Syntax syntax) {
    rend.syntax(syntax);
    update(Align.KEEP);
  }

  /**
   * Sets the caret to the specified position. A text selection will be removed.
   * @param pos caret position
   */
  public final void setCaret(final int pos) {
    editor.singleCaret();
    editor.pos(pos);
    update(Align.CENTER);
    caret(true);
  }

  /**
   * Jumps to the specified position and remembers the previous one.
   * @param pos caret position
   */
  private void jumpTo(final int pos) {
    visit();
    setCaret(pos);
    gui.editor.posCode.invokeLater();
  }

  /**
   * Returns the caret position.
   * @return caret position
   */
  public final int getCaret() {
    return editor.pos();
  }

  /**
   * Remembers the caret position before a jump.
   */
  protected void visit() { }

  /**
   * Returns the output text.
   * @return output text
   */
  public final byte[] getText() {
    return editor.text();
  }

  /**
   * Tests if text has been selected.
   * @return result of check
   */
  public final boolean selected() {
    return editor.isSelected();
  }

  @Override
  public final void setFont(final Font f) {
    super.setFont(f);
    // the renderer is assigned after the first font
    if(rend == null) return;

    // the anchored line is remembered before the renderer discards the line cache
    final int size = rend.getFont().getSize(), pos = scroll.pos(), top = anchor();
    final int y = rend.topY(top);
    rend.setFont(f);
    // a visibility change of the scrollbar must be propagated to the layout
    hpanel.setVisible(!rend.wrap());
    revalidate();
    if(isShowing()) {
      // the position is read after the renderer has reset it for wrapped text
      final int hpos = hscroll.pos();
      // the extent must be up-to-date: the new scroll positions are clipped against it
      rend.computeHeight();
      scroll.pos(rend.topY(top) - y + pos);
      // the horizontal position has no line cache: it scales with the font size
      hscroll.pos((int) ((long) hpos * f.getSize() / size));
    }
    update(Align.KEEP);
  }

  /**
   * Removes the error markers.
   */
  public final void resetError() {
    editor.error(-1, List.of());
    rend.repaint();
  }

  /**
   * Sets the error marker, and marks all syntax errors or, if there are none, the supplied errors.
   * @param pos start of optional error mark
   * @param exceptions exceptions, indexed by their positions
   * @return start of the marked code
   */
  public final int error(final int pos, final TreeMap<Integer, QueryException> exceptions) {
    final XQueryCode code = xquery();
    final ArrayList<CodeError> errors = code != null ? code.errors() : new ArrayList<>();
    int start = pos;
    if(code != null && errors.isEmpty()) {
      for(final Map.Entry<Integer, QueryException> entry : exceptions.entrySet()) {
        final CodeError error = code.error(entry.getKey(), entry.getValue());
        errors.add(error);
        // the name of a function is preceded by the arrow operator
        if(entry.getKey() == pos) start = error.start();
      }
    }
    editor.error(start, errors);
    rend.repaint();
    return start;
  }

  /**
   * Jumps to the next or previous error, starting from the caret.
   * @param next next/previous flag
   * @param wrap continue at the other end if the caret is placed on the last/first error
   * @return {@code false} if there is no error to jump to
   */
  public final boolean jumpToError(final boolean next, final boolean wrap) {
    final int pos = editor.error(next, wrap);
    if(pos == -1) return false;
    jumpTo(pos);
    return true;
  }

  /**
   * Returns the message of the error that starts at the caret.
   * @return message (can be {@code null})
   */
  public final String errorMessage() {
    return editor.errorMessage();
  }

  /**
   * Corrects the error at the caret: inserts the suggested name, or adds a missing import.
   */
  public final void quickFix() {
    final XQueryCode code = xquery();
    if(code == null) return;
    final int caret = editor.pos();
    final Edit edit = editor.fix();
    final boolean changed = editor.apply(edit != null ? List.of(edit) :
      code.missing(caret, modules()));
    // place the caret behind the correction
    if(edit != null && caret > edit.start()) editor.pos(edit.start() + edit.text().length);
    finish(caret, changed);
  }

  /**
   * Adds or removes a comment.
   */
  public final void comment() {
    edit(true, () -> editor.comment(rend.syntax()));
  }

  /**
   * Case conversion.
   * @param cs case type
   */
  public final void toCase(final Case cs) {
    edit(false, () -> editor.toCase(cs));
  }

  /**
   * Runs an edit command for each caret and finishes it.
   * @param lines line command (one caret per line)
   * @param op edit command
   */
  private void edit(final boolean lines, final Runnable op) {
    final int caret = editor.pos();
    final byte[] text = editor.text();
    if(lines) editor.forEachLine(op);
    else editor.forEach(op);
    finish(caret, text != editor.text());
  }

  /**
   * Jumps to a matching bracket.
   */
  public final void bracket() {
    setCaret(editor.bracket(rend.syntax()));
  }

  /**
   * Duplicates the selected lines, or the line with the caret.
   */
  public final void duplicateLines() {
    edit(true, editor::duplLines);
  }

  /**
   * Deletes the selected lines, or the line with the caret.
   */
  public final void deleteLines() {
    edit(true, editor::deleteLines);
  }

  /**
   * Moves the selected lines, or the line with the caret, up or down.
   * @param down down/up flag
   */
  public final void moveLines(final boolean down) {
    editor.singleCaret();
    edit(false, () -> editor.move(down));
  }

  /**
   * Joins the selected lines, or the line with the caret and the next one.
   */
  public final void joinLines() {
    edit(true, editor::joinLines);
  }

  /**
   * Splits the selected lines, or the line with the caret, if they exceed the line margin.
   */
  public final void splitLines() {
    edit(true, () -> editor.splitLines(rend.syntax()));
  }

  /**
   * Expands the selection to the enclosing name or bracket.
   */
  public final void expandSelection() {
    editor.expandSelection(rend.syntax());
    rend.repaint();
  }

  /**
   * Restores the selection that was replaced by the last expansion.
   */
  public final void shrinkSelection() {
    editor.shrinkSelection();
    rend.repaint();
  }

  /**
   * Removes the bookmark and the remark of the line with the caret, or adds a bookmark.
   */
  public final void toggleBookmark() {
    editor.toggleBookmark();
    rend.repaint();
  }

  /**
   * Adds or removes the breakpoint of the line with the caret.
   */
  public final void toggleBreakpoint() {
    toggleBreakpoint(editor.pos());
  }

  /**
   * Adds or removes the breakpoint of a line.
   * @param pos position
   */
  private void toggleBreakpoint(final int pos) {
    editor.toggleBreakpoint(pos);
    rend.repaint();
    gui.editor.breakpoints();
  }

  /**
   * Enables or disables the breakpoint of the line with the caret.
   */
  public final void disableBreakpoint() {
    editor.disableBreakpoint(editor.bol(editor.pos()));
    rend.repaint();
    gui.editor.breakpoints();
  }

  /**
   * Edits the properties of the breakpoint of the line with the caret.
   */
  public final void breakpointCondition() {
    final byte[] text = editor.text();
    final int pos = editor.bol(editor.pos());
    final DialogBreakpoint dialog = new DialogBreakpoint(gui, caretPos()[0],
      editor.breakpoint(pos));
    // the text may have been reloaded while the dialog was open
    if(!dialog.ok() || editor.text() != text) return;
    editor.breakpoint(pos, dialog.breakpoint());
    rend.repaint();
    gui.editor.breakpoints();
  }

  /**
   * Assigns breakpoints.
   * @param lines line numbers and breakpoints
   */
  public final void breakpoints(final Map<Integer, Breakpoint> lines) {
    editor.breakpoints(lines);
    rend.repaint();
  }

  /**
   * Assigns the expression at which a query is stopped.
   * @param range start and end in the debugged text (can be {@code null})
   * @param caller range belongs to a caller of the current function
   * @return position of the expression or its line, or {@code -1} if the line does not exist
   */
  public final int stop(final int[] range, final boolean caller) {
    // values of variables may have changed
    if(pointed != null) {
      pointed = null;
      outline.hide();
    }
    rend.repaint();
    return editor.stop(range, caller);
  }

  /**
   * Jumps to the next or previous line with a bookmark or a remark, and shows the remark.
   * @param next next/previous flag
   */
  public final void bookmark(final boolean next) {
    final int pos = editor.bookmark(next);
    if(pos == -1) return;
    outline.hide();
    jumpTo(pos);
    // the position of the popup is known once the text has been scrolled
    SwingUtilities.invokeLater(() -> {
      final Remark remark = editor.remark(pos);
      final int y = rend.cursorBottom();
      if(remark != null && y != -1) remark(remark, pos, y - rend.fontHeight());
    });
  }

  /**
   * Shows a remark above a line.
   * @param remark remark
   * @param start start of the line
   * @param top top of the rendered row, relative to the text panel
   */
  private void remark(final Remark remark, final int start, final int top) {
    final StringList lines = new StringList();
    for(final String line : remark.message().split("\r?\n")) {
      if(lines.size() == MAX_REMARK_LINES) {
        lines.add(Text.DOTS);
        break;
      }
      lines.add(string(chop(token(line), 200)));
    }
    outline.show(lines, new Point(rend.x(start), top));
  }

  /**
   * Sorts text.
   */
  public final void sort() {
    final int caret = editor.pos();
    final DialogSort ds = new DialogSort(gui);
    finish(caret, ds.ok() && editor.sort());
  }

  /**
   * Renames the name at the caret in this text.
   */
  public void rename() {
    final XQueryCode code = xquery();
    if(code == null) return;
    final int caret = editor.pos();
    final XQueryRename rename = new XQueryRename(code);
    final ArrayList<int[]> names = rename.renames(caret);
    if(names == null) {
      // syntax errors prevent a renaming
      if(!code.tree.errors.isEmpty()) error(editor.error(), new TreeMap<>());
      return;
    }
    final int[] first = names.getFirst();
    final DialogText dialog = DialogText.rename(gui,
      string(code.text, first[0], first[1] - first[0]), name -> rename.rename(names, name) != null);
    // the text may have been reloaded while the dialog was open
    if(dialog.ok() && editor.text() == code.text)
      finish(caret, editor.apply(rename.rename(names, token(dialog.text()))));
  }

  /**
   * Replaces names in this text.
   * @param renaming renaming
   * @param name new name
   */
  public final void rename(final Renaming renaming, final byte[] name) {
    final XQueryRename rename = new XQueryRename(xquery());
    final ArrayList<int[]> names = rename.renames(renaming, modules().file());
    finish(editor.pos(), editor.apply(rename.rename(names, name)));
  }

  /**
   * Cleans up XQuery code.
   */
  public final void cleanUp() {
    final XQueryCode code = xquery();
    if(code == null) return;
    if(!code.tree.errors.isEmpty()) {
      error(editor.error(), new TreeMap<>());
      return;
    }
    final int caret = editor.pos();
    // the text may have been reloaded while the dialog was open
    if(!new DialogCleanUp(gui).ok() || editor.text() != code.text) return;

    // unused code may contain the only references to a module or a namespace
    int changes = cleanUp(GUIOptions.CLEANMISSING, cleanup -> cleanup.missing(modules())) +
      cleanUp(GUIOptions.CLEANCODE, XQueryCleanup::code) +
      cleanUp(GUIOptions.CLEANIMPORTS, XQueryCleanup::imports) +
      cleanUp(GUIOptions.CLEANNS, XQueryCleanup::namespaces) +
      cleanUp(GUIOptions.CLEANQUOTES, XQueryCleanup::quotes) +
      cleanUp(GUIOptions.CLEANDOC, XQueryCleanup::docs);
    if(gui.gopts.get(GUIOptions.CLEANFORMAT)) {
      editor.resetSelection();
      if(editor.format(rend.syntax())) changes++;
    }
    finish(caret, editor.text() != code.text);
    gui.status.setText(Text.CLEAN_UP + Text.COLS + Util.info(Text.CHANGES_X, changes), true);
  }

  /**
   * Repeats a cleanup until the text does not change anymore.
   * @param option option that enables the cleanup
   * @param cleanup cleanup
   * @return number of changes
   */
  private int cleanUp(final BooleanOption option,
      final Function<XQueryCleanup, List<Edit>> cleanup) {
    int changes = 0;
    if(gui.gopts.get(option)) {
      for(List<Edit> edits; !(edits = cleanup.apply(new XQueryCleanup(xquery()))).isEmpty();) {
        // single edits preserve the breakpoints and bookmarks between them
        for(final Edit edit : edits.reversed()) editor.apply(List.of(edit));
        changes += edits.size();
      }
    }
    return changes;
  }

  /**
   * Completes an empty documentation comment if the caret is placed behind its opening characters.
   * @return {@code true} if the comment was completed
   */
  private boolean document() {
    // parse the text only if a comment has been opened
    final int pos = editor.pos();
    final XQueryCode code = pos > 2 && startsWith(editor.text(), "(:~", pos - 3) ? xquery() : null;
    final Edit edit = code != null ? new XQueryCleanup(code).comment(pos) : null;
    if(edit == null) return false;
    editor.apply(List.of(edit));
    // place the caret behind the first line prefix
    editor.pos(edit.start() + indexOf(edit.text(), token(" : ")) + 3);
    return true;
  }

  /**
   * Removes trailing whitespace and appends a final newline.
   * @param trim remove trailing whitespace
   * @param nl append a final newline
   * @return {@code true} if text has changed
   */
  public final boolean tidy(final boolean trim, final boolean nl) {
    final int caret = editor.pos();
    if(!editor.tidy(trim, nl)) return false;
    // no edit notification: the tidied text is written to disk right afterwards
    hist.store(editor.text(), caret, editor.pos());
    update(Align.CENTER);
    caret(true);
    return true;
  }

  /**
   * Formats the selected text.
   */
  public final void format() {
    final int caret = editor.pos();
    finish(caret, editor.format(rend.syntax()));
  }

  @Override
  public final void setEnabled(final boolean enabled) {
    super.setEnabled(enabled);
    rend.setEnabled(enabled);
    scroll.setEnabled(enabled);
    caret(enabled);
  }

  /**
   * Selects the whole text.
   */
  private void selectAll() {
    editor.singleCaret();
    editor.selectAll();
    rend.repaint();
  }

  // SEARCH OPERATIONS ============================================================================

  /**
   * Installs a link listener.
   * @param ll link listener
   */
  public final void setLinkListener(final LinkListener ll) {
    linkListener = ll;
  }

  /**
   * Installs an edit listener.
   * @param el edit listener
   */
  public final void setEditListener(final EditListener el) {
    editListener = el;
  }

  /**
   * Notifies the edit listener that the text was changed by an edit command.
   */
  private void edited() {
    if(editListener != null) editListener.edited();
  }

  /**
   * Installs a search bar.
   * @param s search bar
   */
  final void setSearch(final SearchBar s) {
    search = s;
  }

  /**
   * Returns the search bar.
   * @return search bar, or {@code null}
   */
  public final SearchBar getSearch() {
    return search;
  }

  /**
   * Performs a search.
   * @param sc search context
   * @param jump jump to next hit
   */
  final void search(final SearchContext sc, final boolean jump) {
    editor.search.find(sc, jump);
  }

  /**
   * Replaces the text. May throw if the replacement references a non-existent group.
   * @param rc replace context
   */
  final void replace(final ReplaceContext rc) {
    final int[] range = editor.replace(rc);
    // a replacement in a selection reselects its new range; otherwise, the caret is preserved
    setText(rc.text);
    if(range != null) editor.select(range[0], range[1]);
    else setCaret(rc.caret);
    edited();
  }

  /**
   * Replaces the current search hit and moves the caret behind the replacement.
   * May throw if the replacement references a non-existent group.
   * @param rc replace context
   * @return {@code true} if a hit was replaced
   */
  final boolean replaceNext(final ReplaceContext rc) {
    final int[] select = editor.search.replaceHit(rc);
    if(select == null) return false;
    setText(rc.text);
    setCaret(select[1]);
    edited();
    return true;
  }

  /**
   * Updates the search-hit markers of the scroll bar.
   */
  final void marks() {
    rend.marks();
  }

  /**
   * Jumps to the current, next or previous search string.
   * @param dir search direction
   * @param select select hit
   */
  protected final void jump(final SearchDir dir, final boolean select) {
    SwingUtilities.invokeLater(() -> {
      editor.singleCaret();
      scroll(rend.jump(dir, select), Align.CENTER);
      if(search != null) search.refreshCount();
    });
  }

  // MOUSE INTERACTIONS ===========================================================================

  @Override
  public final void mouseMoved(final MouseEvent e) {
    mouse = e.getPoint();
    if(!remark()) pointer(sc(e));
  }

  @Override
  public final void mouseExited(final MouseEvent e) {
    mouse = null;
    remarked = -1;
    pointer(false);
  }

  /**
   * Shows the remark for a line if the mouse points to the left margin.
   * @return {@code true} if a remark is available
   */
  private boolean remark() {
    final int start = editor.hasMessages() && rend.gutter(mouse) ?
      editor.bol(rend.jump(mouse).pos()) : -1;
    final Remark remark = editor.remark(start);
    final boolean show = remark != null && remarked != start;
    remarked = remark != null ? start : -1;
    if(show) {
      // discard the outline and underline of a name
      pointer(false);
      remark(remark, start, rend.rowTop());
    }
    return remark != null;
  }

  /**
   * Assigns remarks to the lines of the text.
   * @param remarks remarks, indexed by line numbers
   */
  public final void remarks(final Map<Integer, Remark> remarks) {
    editor.remarks(remarks);
    rend.repaint();
  }

  /**
   * Shows a hand cursor if the mouse points to a link or to a name with a definition, and the value
   * of a variable if a query is stopped.
   * @param definition check for a definition
   */
  private void pointer(final boolean definition) {
    final boolean link = linkListener != null, def = definition && hist.active();
    final boolean paused = editable && mouse != null && gui.editor.debug.paused() &&
      !rend.gutter(mouse);
    boolean hand = false;
    int[] reference = null;
    boolean outlined = false;
    if(mouse != null && (link || def || paused)) {
      final TextIterator iter = rend.jump(mouse);
      final byte[] text = editor.text();
      final int pos = iter.pos();
      // the text is only checked again if the pointer leaves the checked position or name
      if(pointed != null && pointed.covers(text, pos, def)) return;
      pointed = new Pointer(text, pos, pos, def);
      if(link && iter.link() != null) {
        hand = true;
      } else if(def || paused) {
        // the name of the reference is underlined
        // a checked name is not checked again
        final XQueryCode code = xquery();
        final SyntaxName name = code != null ? code.name(pos) : null;
        // values are not shown if the mouse points to the space after a line
        if(name != null && (def || pos < name.node.end)) {
          final int start = name.start, end = name.node.end;
          pointed = new Pointer(text, start, def ? end : end - 1, def);
          if(def && !name.declares() &&
              (name.decl() != null || !code.files(name, modules()).isEmpty())) {
            reference = new int[] { start, end };
            hand = true;
          }
          // the outline is aligned with the name, above the pointed row
          String string = paused ? value(code, name) : null;
          int max = 200;
          if(string == null && def) {
            string = code.outline(name, modules());
            max = 100;
          }
          if(string != null) {
            outline.show(new StringList(string(chop(token(string), max))),
              new Point(rend.x(start), rend.rowTop()));
            outlined = true;
          }
        }
      }
    } else {
      pointed = null;
    }
    if(!outlined) outline.hide();
    rend.underline(reference);
    final Cursor cursor = hand ? CURSORHAND : CURSORTEXT;
    if(mouse != null && getCursor() != cursor) setCursor(cursor);
  }

  /**
   * Returns the value of a variable if a query is stopped.
   * @param code code
   * @param name name
   * @return name and value (can be {@code null})
   */
  private String value(final XQueryCode code, final SyntaxName name) {
    if(!name.variable()) return null;
    final boolean global = name.global();
    if(!global) {
      final int[] stop = editor.stop();
      if(stop == null || !code.visible(name, stop[0])) return null;
    }
    return gui.editor.debug.value(new QNm(name.local, name.uri), global);
  }

  @Override
  public void mouseReleased(final MouseEvent e) {
    if(!SwingUtilities.isLeftMouseButton(e) || linkListener == null) return;

    editor.endSelection();
    // evaluate link
    if(!editor.isSelected()) {
      final TextIterator iter = rend.jump(e.getPoint());
      final String link = iter.link();
      if(link != null) linkListener.linkClicked(link);
    }
  }

  @Override
  public final void mouseDragged(final MouseEvent e) {
    if(SwingUtilities.isLeftMouseButton(e) && clicks == 1) {
      if(column != null) selectColumns(e.getPoint());
      else select(e.getPoint(), false);
      final int y = Math.max(20, Math.min(e.getY(), getHeight() - 20));
      if(y != e.getY()) scroll.pos(scroll.pos() + e.getY() - y);
      final int x = Math.max(20, Math.min(e.getX(), getWidth() - 20));
      if(x != e.getX()) rend.moveX(e.getX() - x);
    }
  }

  @Override
  public final void mousePressed(final MouseEvent e) {
    signature.hide();
    outline.hide();
    // copy and paste text with middle mouse button (Unix only)
    if(SwingUtilities.isMiddleMouseButton(e)) {
      if(!Prop.WIN && !Prop.MAC) {
        if(copy()) {
          editor.singleCaret();
          editor.resetSelection();
          rend.repaint();
        } else if(editable && isEnabled()) {
          final ArrayList<Object> clips = BaseXLayout.fromClipboard(null);
          if(!clips.isEmpty()) paste(clips.getFirst().toString());
        }
      }
      return;
    }

    if(!isEnabled() || !isFocusable()) return;

    completion.hide();
    requestFocusInWindow();
    caret(true);

    final boolean shift = e.isShiftDown(), selected = editor.isSelected();
    final boolean gutter = rend.gutter(e.getPoint()) && xquery() != null;
    if(SwingUtilities.isLeftMouseButton(e)) {
      if(gutter) {
        // the selection must not be changed if the mouse is dragged
        clicks = 0;
        toggleBreakpoint(rend.jump(e.getPoint()).pos());
        return;
      }
      clicks = e.getClickCount();
      if(clicks == 1) {
        if(sc(e) && !shift && hist.active()) {
          // a click with the shortcut key jumps to the definition of the clicked name
          editor.singleCaret();
          select(e.getPoint(), true);
          gotoDefinition();
        } else if(e.isAltDown() && !shift && hist.active()) {
          editor.addCaret(rend.jump(e.getPoint()).pos());
          column = e.getPoint();
          rend.repaint();
        } else {
          // selection mode
          column = null;
          editor.singleCaret();
          if(shift) editor.startSelection(true);
          select(e.getPoint(), !shift);
        }
      } else if(clicks == 2) {
        editor.selectWord();
      } else {
        editor.selectLine();
      }
    } else if(!selected && !editor.multiple() || gutter) {
      // selections and multiple carets are kept for the popup commands
      editor.singleCaret();
      select(e.getPoint(), true);
    }
  }

  /**
   * Selects the text at the specified position.
   * @param point mouse position
   * @param start states if selection has just been started
   */
  private void select(final Point point, final boolean start) {
    final int p = rend.jump(point).pos();
    if(start) editor.selectFrom(p);
    else editor.selectTo(p);
    editor.atRowEnd(rend.rowEnd());
    rend.repaint();
  }

  /**
   * Selects the text in the rectangle between the start of the column selection and the
   * specified position.
   * @param point mouse position
   */
  private void selectColumns(final Point point) {
    final IntList starts = new IntList(), ends = new IntList();
    final int fh = rend.fontHeight(), step = point.y < column.y ? -fh : fh;
    // one selection per rendered row; the row of the mouse position is added last
    for(int y = column.y;; y += step) {
      final boolean last = step > 0 ? y >= point.y : y <= point.y;
      final int yy = last ? point.y : y;
      starts.add(rend.jump(new Point(column.x, yy)).pos());
      ends.add(rend.jump(new Point(point.x, yy)).pos());
      if(last) break;
    }
    // a slight move after an Alt click keeps the existing carets
    if(starts.size() == 1 && starts.get(0) == ends.get(0)) return;
    editor.columns(starts, ends);
    rend.repaint();
  }

  // KEY INTERACTIONS ===========================================================================

  /**
   * Adds or removes carets.
   * @param e key event
   * @return {@code true} if the key was processed
   */
  private boolean caretKey(final KeyEvent e) {
    if(NEXTOCCUR.is(e)) {
      editor.nextOccurrence();
    } else if(PREVOCCUR.is(e)) {
      editor.prevOccurrence();
    } else if(ALLOCCUR.is(e)) {
      editor.allOccurrences();
    } else if(CARETUP.is(e) || CARETDOWN.is(e)) {
      // the column of the first caret is kept
      final int[] caret = rend.caretRows(CARETUP.is(e) ? -1 : 1, lastX);
      if(caret != null) {
        editor.cloneCaret(caret[0]);
        editor.atRowEnd(rend.rowEnd());
        lastX = caret[1];
      }
    } else {
      return false;
    }
    return true;
  }

  /**
   * Invokes special keys.
   * @param e key event
   * @return {@code true} if special key was processed
   */
  private boolean specialKey(final KeyEvent e) {
    if(!ESCAPE.is(e)) return false;
    if(editor.multiple()) {
      // return to a single caret
      editor.singleCaret();
      rend.repaint();
    } else if(search != null) {
      search.deactivate(true);
      hidePopups();
    } else {
      return false;
    }
    return true;
  }

  @Override
  public void keyPressed(final KeyEvent e) {
    // navigate in the completion popup
    completed = false;
    if(completion.visible() && completion.key(e)) {
      completed = true;
      e.consume();
      return;
    }

    // hide the outline and signature popups
    if(ESCAPE.is(e)) outline.hide();
    if(ESCAPE.is(e) && signature.visible()) {
      signature.hide();
      e.consume();
      return;
    }

    // ignore modifier keys
    if(specialKey(e) || modifier(e)) {
      e.consume();
      return;
    }

    // re-animate cursor
    caret(true);
    outline.hide();

    // operations without cursor movement...
    final int fh = rend.fontHeight();
    if(SCROLLDOWN.is(e) || SCROLLUP.is(e)) {
      hidePopups();
      scroll.pos(scroll.pos() + (SCROLLDOWN.is(e) ? fh : -fh));
      return;
    }

    // add or remove carets
    if(hist.active() && caretKey(e)) {
      hidePopups();
      update(Align.BOTTOM);
      e.consume();
      return;
    }
    // multiple carets are only kept by horizontal moves and deletions
    if(TEXTSTART.is(e) || TEXTEND.is(e) || PREVPAGE.is(e) || NEXTPAGE.is(e) || PREVLINE.is(e) ||
        NEXTLINE.is(e) || MOVEUP.is(e) || MOVEDOWN.is(e) || COMPLETE.is(e)) editor.singleCaret();

    // set cursor position
    final boolean selected = editor.isSelected();
    final int pos = editor.pos();

    final boolean shift = e.isShiftDown();
    boolean down = true, moved = true;

    // move caret
    int lc = Integer.MIN_VALUE;
    final byte[] txt = editor.text();
    if(NEXTWORD.is(e)) {
      editor.forEach(() -> editor.nextWord(shift));
    } else if(PREVWORD.is(e)) {
      editor.forEach(() -> editor.prevWord(shift));
      down = false;
    } else if(TEXTSTART.is(e)) {
      editor.moveTo(0, shift);
      down = false;
    } else if(TEXTEND.is(e)) {
      editor.moveTo(editor.size(), shift);
    } else if(LINESTART.is(e)) {
      editor.forEach(() -> moveRow(false, shift));
      down = false;
    } else if(LINEEND.is(e)) {
      editor.forEach(() -> moveRow(true, shift));
    } else if(PREVPAGE_RO.is(e) && !hist.active()) {
      lc = moveCaret(-(getHeight() / fh), false);
      down = false;
    } else if(NEXTPAGE_RO.is(e) && !hist.active()) {
      lc = moveCaret(getHeight() / fh, false);
    } else if(PREVPAGE.is(e) && !sc(e)) {
      lc = moveCaret(-(getHeight() / fh), shift);
      down = false;
    } else if(NEXTPAGE.is(e) && !sc(e)) {
      lc = moveCaret(getHeight() / fh, shift);
    } else if(NEXTLINE.is(e) && !MOVEDOWN.is(e)) {
      lc = moveCaret(1, shift);
    } else if(PREVLINE.is(e) && !MOVEUP.is(e)) {
      lc = moveCaret(-1, shift);
      down = false;
    } else if(NEXTCHAR.is(e)) {
      editor.forEach(() -> editor.nextChar(shift));
    } else if(PREVCHAR.is(e)) {
      editor.forEach(() -> editor.prevChar(shift));
      down = false;
    } else {
      moved = false;
    }
    lastX = lc == Integer.MIN_VALUE ? -1 : lc;

    // edit text
    boolean edited = false;
    if(hist.active()) {
      if(COMPLETE.is(e)) {
        complete(true);
        return;
      }

      edited = true;
      if(MOVEDOWN.is(e)) {
        editor.move(true);
      } else if(MOVEUP.is(e)) {
        editor.move(false);
      } else if(DUPLLINES.is(e)) {
        editor.forEachLine(editor::duplLines);
      } else if(DELLINES.is(e)) {
        editor.forEachLine(editor::deleteLines);
      } else if(DELNEXTWORD.is(e)) {
        editor.forEach(() -> editor.delete(true, true));
      } else if(DELLINEEND.is(e)) {
        editor.forEach(() -> editor.delete(false, true));
      } else if(DELNEXT.is(e)) {
        editor.forEach(editor::delete);
      } else if(DELPREVWORD.is(e)) {
        editor.forEach(() -> editor.delete(true, false));
        down = false;
      } else if(DELLINESTART.is(e)) {
        editor.forEach(() -> editor.delete(false, false));
        down = false;
      } else if(DELPREV.is(e)) {
        editor.forEach(editor::deletePrev);
        down = false;
      } else {
        edited = false;
      }
    }
    if(moved || edited) e.consume();

    final byte[] tmp = editor.text();
    final boolean changed = txt != tmp;
    // text has changed: add old text to history
    if(changed) hist.store(tmp, pos, editor.pos());
    // text, cursor position or selection state has changed
    if(changed || pos != editor.pos() || selected != editor.isSelected() || editor.multiple()) {
      update(down ? Align.BOTTOM : Align.TOP);
    }
    // refresh visible completions; cursor moves discard a scheduled popup
    if(hist.active() && (moved || edited) && !editor.multiple()) {
      if(moved && !completion.visible()) completion.hide();
      refreshCompletion(false);
      signatureCode.invokeLater(false);
    } else if(editor.multiple() || control(e) || e.getKeyChar() == KeyEvent.CHAR_UNDEFINED) {
      // close the popups: the key press will be processed as a shortcut
      hidePopups();
    }
  }

  /**
   * Moves the caret up or down by the specified number of rendered rows.
   * @param count number of rows (negative: upwards)
   * @param select selection flag
   * @return new horizontal position, or {@code -1} if the text has not been rendered yet
   */
  private int moveCaret(final int count, final boolean select) {
    final int[] caret = rend.caretRows(count, lastX);
    // no rendered text: fall back to logical lines
    if(caret == null) {
      editor.lines(count, select);
      return -1;
    }
    editor.moveTo(caret[0], select);
    editor.atRowEnd(rend.rowEnd());
    return caret[1];
  }

  /**
   * Moves the caret to the beginning or end of the rendered row.
   * @param end end of row
   * @param select selection flag
   */
  private void moveRow(final boolean end, final boolean select) {
    final int p = rend.caretRow(end);
    // no rendered text: fall back to logical lines
    if(p == -1) {
      if(end) editor.lineEnd(select);
      else editor.lineStart(select);
      return;
    }
    if(end) editor.rowEnd(p, select);
    else editor.rowStart(p, select);
    editor.atRowEnd(rend.rowEnd());
  }

  /**
   * Recomputes the text layout after all pending events.
   * @param align vertical alignment of the caret
   */
  private void update(final Align align) {
    // a scheduled caret alignment is not discarded by a subsequent layout update
    if(alignment == null || !alignment.caret() || align.caret()) alignment = align;
    updateCode.invokeLater();
  }

  /** Recomputes the text height and adjusts the scroll bars. */
  private final GUICode<Void> updateCode = new GUICode<>() {
    @Override
    public void execute(final Void arg) {
      // the alignment is preserved: an invisible panel is updated as soon as it is shown
      if(!isShowing()) return;
      final Align align = alignment;
      alignment = null;
      // the anchored line is remembered before the layout assigns new positions to the text
      final int pos = scroll.pos(), top = align == Align.LINE ? anchor() : -1, y = rend.topY(top);
      rend.computeHeight();
      switch(align) {
        case KEEP, LINE -> {
          scroll.pos(rend.topY(top) - y + pos);
          // keep the horizontal position within the valid range
          hscroll.pos(hscroll.pos());
          rend.repaint();
        }
        default -> scroll(rend.cursorY(), align);
      }
    }
  };

  /**
   * Returns the text position of the line that is anchored if the layout changes.
   * @return caret line, or topmost line if the caret is not visible ({@code -1}: no cache)
   */
  private int anchor() {
    final int pos = scroll.pos(), caret = editor.pos(), y = rend.topY(caret);
    return y >= pos && y + rend.fontHeight() <= pos + getHeight() ? caret : rend.topPos();
  }

  /** Refreshes the signature popup ({@code true}: show the signature of a new call). */
  private final GUICode<Boolean> signatureCode = new GUICode<>() {
    @Override
    public void execute(final Boolean show) {
      refreshSignature(show);
    }
  };

  /**
   * Scrolls to the specified position.
   * @param y new vertical position
   * @param align vertical alignment of the caret
   */
  private void scroll(final int y, final Align align) {
    if(y != -1) {
      final int h = getHeight(), m = y + rend.fontHeight() * 2 - h, p = scroll.pos();
      if(p < m || p > y) {
        scroll.pos(switch(align) {
          case TOP -> y;
          case CENTER -> y - h / 2;
          default -> m;
        });
      }
    }
    rend.scrollX();
    rend.repaint();
  }

  @Override
  public void keyTyped(final KeyEvent e) {
    // the key press was consumed by the completion popup
    if(completed) {
      e.consume();
      return;
    }
    if(!hist.active() || control(e) || DELNEXT.is(e) || DELPREV.is(e) || ESCAPE.is(e) ||
        CUT.is(e)) return;

    final int caret = editor.pos();
    final char ch = e.getKeyChar();
    final boolean tab = TAB.is(e), enter = ENTER.is(e), shift = e.isShiftDown();
    final Runnable op = () -> {
      // remember if marked text is to be deleted
      final StringBuilder sb = new StringBuilder(1).append(ch);
      final boolean indent = tab && editor.indent(sb, shift);

      // surround or delete marked text
      if(!editor.surround(ch)) {
        final boolean selected = editor.isSelected() && !indent;
        if(selected) editor.delete();
        if(!enter) editor.add(sb, selected);
        else if(editor.multiple() || !document()) editor.enter(sb);
      }
    };
    // lines are indented or unindented once
    if(tab && (shift || editor.anySelected())) editor.forEachLine(op);
    else editor.forEach(op);

    // refresh history, adjust text height
    hist.store(editor.text(), caret, editor.pos());
    update(Align.BOTTOM);
    e.consume();
    if(editor.multiple()) return;

    // refresh completions, or show them after a delay if a completion was started
    refreshCompletion(Character.isLetter(ch) || rend.syntax().completeStart(ch));
    // a signature is proposed if an argument list is opened or continued
    signatureCode.invokeLater(ch == '(' || ch == ',');
  }

  /**
   * Refreshes the layout.
   * @param f used font
   */
  public final void refreshLayout(final Font f) {
    setFont(f);
    scroll.refreshLayout();
    hscroll.refreshLayout();
  }

  // EDITOR COMMANDS ==============================================================================

  /**
   * Pastes a string.
   * @param string string to be pasted
   */
  private void paste(final String string) {
    final int pos = editor.pos();
    editor.paste(string);
    finish(pos, true);
  }

  /**
   * Copies the selected text to the clipboard.
   * @return true if text was copied
   */
  private boolean copy() {
    final boolean copy = editor.anySelected();
    if(copy) BaseXLayout.toClipboard(editor.selectedAll());
    return copy;
  }

  /**
   * Deletes the selected text of all carets.
   */
  private void deleteSelected() {
    final int pos = editor.pos();
    editor.forEach(() -> {
      if(editor.isSelected()) editor.delete();
    });
    finish(pos, true);
  }

  /**
   * Finishes an edit command: records history and re-checks if the text changed, and always
   * recomputes the layout.
   * @param old cursor position before the edit ({@code -1} to skip the history entry)
   * @param changed whether the text was modified
   */
  private void finish(final int old, final boolean changed) {
    if(changed) {
      if(old != -1) hist.store(editor.text(), old, editor.pos());
      edited();
    }
    update(Align.BOTTOM);
  }

  /**
   * Stops an old text cursor thread and, if requested, starts a new one.
   * @param start start/stop flag
   */
  private void caret(final boolean start) {
    caretTimer.stop();
    if(start) caretTimer.start();
    rend.caret(start);
  }

  @Override
  public final void mouseWheelMoved(final MouseWheelEvent e) {
    hidePopups();
    final int units = e.getUnitsToScroll() * 20;
    if(e.isShiftDown()) rend.moveX(units);
    else scroll.pos(scroll.pos() + units);
    rend.repaint();
    mouseMoved(e);
  }

  @Override
  public final void componentResized(final ComponentEvent e) {
    update(Align.LINE);
  }

  /** Undo/redo command. */
  private class HistoryCmd extends GUIPopupCmd {
    /** Undo/redo flag. */
    private final boolean undo;

    /**
     * Constructor.
     * @param undo undo/redo flag
     */
    HistoryCmd(final boolean undo) {
      super(undo ? Text.UNDO : Text.REDO, undo ? UNDOSTEP : REDOSTEP);
      this.undo = undo;
    }

    @Override
    public void execute() { history(undo); }
    @Override
    public boolean enabled(final GUI main) { return hasHistory(undo); }
  }

  /**
   * Undoes or redoes the last modification.
   * @param undo undo/redo flag
   */
  public final void history(final boolean undo) {
    if(!hist.active()) return;
    final byte[] text = undo ? hist.prev() : hist.next();
    if(text == null) return;
    editor.text(text);
    editor.pos(hist.caret());
    finish(-1, true);
  }

  /**
   * Indicates if a modification can be undone or redone.
   * @param undo undo/redo flag
   * @return result of check
   */
  public final boolean hasHistory(final boolean undo) {
    return undo ? !hist.first() : !hist.last();
  }

  /** Cut command. */
  private class CutCmd extends GUIPopupCmd {
    /** Constructor. */
    CutCmd() { super(Text.CUT, CUT); }

    @Override
    public void execute() {
      if(copy()) deleteSelected();
    }
    @Override
    public boolean enabled(final GUI main) { return hist.active() && editor.anySelected(); }
  }

  /** Copy command. */
  private class CopyCmd extends GUIPopupCmd {
    /** Constructor. */
    CopyCmd() { super(Text.COPY, COPY); }

    @Override
    public void execute() { copy(); }
    @Override
    public boolean enabled(final GUI main) { return editor.anySelected(); }
  }

  /** Paste command. */
  private class PasteCmd extends GUIPopupCmd {
    /** Constructor. */
    PasteCmd() { super(Text.PASTE, PASTE); }

    @Override
    public void execute() {
      final ArrayList<Object> contents = BaseXLayout.fromClipboard(null);
      if(!contents.isEmpty()) paste(contents.getFirst().toString());
    }
    @Override
    public boolean enabled(final GUI main) {
      return hist.active() && !BaseXLayout.fromClipboard(null).isEmpty();
    }
  }

  /** Delete command. */
  private class DelCmd extends GUIPopupCmd {
    /** Constructor. */
    DelCmd() { super(Text.DELETE, DELNEXT); }

    @Override
    public void execute() {
      deleteSelected();
    }
    @Override
    public boolean enabled(final GUI main) { return hist.active() && editor.anySelected(); }
  }

  /** Select all command. */
  private class AllCmd extends GUIPopupCmd {
    /** Constructor. */
    AllCmd() { super(Text.SELECT_ALL, SELECTALL); }

    @Override
    public void execute() { selectAll(); }
  }

  /** Open search bar. */
  private class FindCmd extends GUIPopupCmd {
    /** Constructor. */
    FindCmd() { super(Text.FIND + Text.ELLIPSIS, FIND); }

    @Override
    public void execute() { find(); }
    @Override
    public boolean enabled(final GUI main) { return searchable(); }
  }

  /**
   * Activates the search bar.
   */
  public final void find() {
    // the adopted selection is a hit of the new search, and restricts no replacement
    search.activate(searchString(), true, false);
  }

  /**
   * Indicates if the text is attached to a search bar.
   * @return result of check
   */
  public final boolean searchable() {
    return search != null;
  }

  /** Find next or previous hit. */
  private class FindHitCmd extends GUIPopupCmd {
    /** Next/previous flag. */
    private final boolean next;

    /**
     * Constructor.
     * @param next next/previous flag
     */
    FindHitCmd(final boolean next) {
      super(next ? Text.FIND_NEXT : Text.FIND_PREVIOUS, next ? FINDNEXT : FINDPREV);
      this.next = next;
    }

    @Override
    public void execute() { search(next); }
    @Override
    public boolean enabled(final GUI main) { return searchable(); }
  }

  /** Toggles a search mode. */
  private class ToggleCmd extends GUIPopupCmd {
    /** Button of the search mode. */
    private final Function<SearchBar, AbstractButton> button;

    /**
     * Constructor.
     * @param label label
     * @param shortcut shortcut
     * @param button button of the search mode
     */
    ToggleCmd(final String label, final BaseXKeys shortcut,
        final Function<SearchBar, AbstractButton> button) {
      super(label, shortcut);
      this.button = button;
    }

    @Override
    public void execute() { search.toggle(button.apply(search)); }
    @Override
    public boolean toggle() { return true; }
    @Override
    public boolean enabled(final GUI main) {
      return search != null && button.apply(search).isEnabled();
    }
    @Override
    public boolean selected(final GUI main) {
      return search != null && button.apply(search).isSelected();
    }
  }

  /**
   * Highlights the next/previous hit.
   * @param next next/previous hit
   */
  public final void search(final boolean next) {
    // a hidden search bar adopts the selected string: its first hit is the current one
    search.find(searchString(), search.isVisible() ?
      next ? SearchDir.FORWARD : SearchDir.BACKWARD : SearchDir.CURRENT);
  }

  /**
   * Jumps to a specific line.
   */
  public final void gotoLine() {
    final DialogText dialog = new DialogText(gui, Text.GO_TO_LINE, Text.LINE_NUMBER,
      Integer.toString(caretPos()[0]), string -> Strings.toInt(string) >= 0 ? null :
      Util.info(Text.INVALID_X, Text.LINE_NUMBER), null);
    if(dialog.ok()) gotoLine(Strings.toInt(dialog.text()));
  }

  /**
   * Jumps to a line.
   * @param number line number
   */
  public final void gotoLine(final int number) {
    final byte[] text = editor.text();
    final int tl = text.length;
    int line = 1, pos = 0;
    for(int t = 0; t < tl && line < number; t++) {
      if(text[t] != '\n') continue;
      pos = t + 1;
      ++line;
    }
    jumpTo(pos);
  }

  /**
   * Indicates if the current text can have function and variable declarations.
   * @return result of check
   */
  public final boolean hasDeclarations() {
    return rend.syntax() instanceof SyntaxXQuery;
  }

  /**
   * Returns the function and variable declarations of the current text.
   * @return declarations
   */
  protected final ArrayList<Declaration> declarations() {
    final XQueryCode code = xquery();
    return code != null ? code.declarations() : new ArrayList<>();
  }

  /**
   * Returns the function, type, variable or annotation at the caret.
   * @return name (can be {@code null})
   */
  public final Declaration symbol() {
    final XQueryCode code = xquery();
    return code != null ? code.symbol(editor.pos(), modules()) : null;
  }

  /**
   * Returns the renaming of the name at the caret if it can be used in other files.
   * @return renaming (can be {@code null})
   */
  public final Renaming renaming() {
    final XQueryCode code = xquery();
    return code == null ? null : new XQueryRename(code).renaming(editor.pos(), modules());
  }

  /**
   * Returns the XQuery code of the current text.
   * @return code (can be {@code null})
   */
  private XQueryCode xquery() {
    return rend.syntax().xquery(editor.text());
  }

  /**
   * Jumps to the definition of the function or variable at the caret.
   */
  public final void gotoDefinition() {
    final XQueryCode code = xquery();
    final SyntaxName name = code != null ? code.name(editor.pos()) : null;
    if(name == null || name.declares()) return;
    if(name.decl() != null) {
      jumpTo(name.decl().start);
    } else {
      final ArrayList<IOFile> files = code.files(name, modules());
      if(files.isEmpty()) return;
      visit();
      definition(files, name);
    }
  }

  /**
   * Jumps to the definition of a function or variable in an imported module.
   * @param modules module files
   * @param name name of the function or variable
   */
  @SuppressWarnings("unused")
  protected void definition(final ArrayList<IOFile> modules, final SyntaxName name) { }

  /**
   * Returns the resolver for the modules that can be used by this text.
   * @return resolver
   */
  protected ModuleResolver modules() {
    return (uri, location) -> new ArrayList<>();
  }

  /**
   * Code completion.
   * @param explicit invoked via keyboard shortcut
   */
  void complete(final boolean explicit) {
    if(selected()) return;

    // the popup is placed at the beginning of the completed string, before the cursor is moved
    final int start = editor.completionStart(), caret = editor.pos();
    final int[] cursor = rend.cursor();
    final Point point = new Point(Math.max(0, cursor[0] - rend.width(start, caret)), cursor[1]);
    // the cursor jumps to the end of the edited string
    if(explicit) setCaret(editor.completionEnd());

    final ArrayList<Completion> candidates = candidates(start, explicit);
    if(explicit && candidates.size() == 1) {
      // insert single candidate
      complete(candidates.getFirst(), start);
    } else if(!candidates.isEmpty()) {
      completion.show(candidates, word(start), start, point);
      // both popups are placed at the same position: the candidates take precedence
      signature.hide();
    }
  }

  /**
   * Returns the completion candidates for the string before the cursor. The text is scanned:
   * as long as the popup stays open, the resulting candidates are only filtered again.
   * @param start start position of the string
   * @param explicit invoked via keyboard shortcut
   * @return candidates
   */
  private ArrayList<Completion> candidates(final int start, final boolean explicit) {
    final byte[] text = editor.text();
    final Syntax syntax = rend.syntax();
    // no completions in strings, comments, tags and other non-code tokens
    if(!completing(start, explicit) || !syntax.completable(text, editor.pos()))
      return new ArrayList<>();

    proposals = syntax.completions(text, start, modules(), gui.context.data());
    return Completions.candidates(word(start), proposals);
  }

  /**
   * Indicates if candidates may be proposed for the string before the cursor.
   * @param start start position of the string
   * @param explicit invoked via keyboard shortcut
   * @return result of check
   */
  private boolean completing(final int start, final boolean explicit) {
    if(explicit) return true;
    final byte[] text = editor.text();
    final int caret = editor.pos();
    // a completion is started by a name character, or by the character before an empty string
    final int ch = caret == start ? Syntax.prev(text, start) : cp(text, start);
    if(!rend.syntax().completeStart(ch) && !XMLToken.isNCStartChar(ch)) return false;
    // a function call is already complete
    final int end = editor.completionEnd();
    return end >= text.length || text[end] != '(';
  }

  /**
   * Returns the string that is completed.
   * @param start start position
   * @return string
   */
  private String word(final int start) {
    return string(editor.text(), start, editor.pos() - start);
  }

  /**
   * Hides the completion, signature and outline popups.
   */
  protected final void hidePopups() {
    completion.hide();
    signature.hide();
    outline.hide();
  }

  /**
   * Refreshes the signature of the function call that encloses the caret.
   * @param show show the signature of a call that has no visible signature yet
   */
  private void refreshSignature(final boolean show) {
    if(!show && !signature.active()) return;

    // both popups are placed at the same position: the candidates take precedence
    final XQueryCode code = completion.visible() ? null : xquery();
    final XQueryCode.Call call = code != null ? code.call(editor.pos()) : null;
    if(call != null) {
      final SyntaxNode name = call.name().node;
      final Signature sig = code.signature(call.name(), modules());
      // the signature is shown if the function is known and can take a further argument
      if(sig != null && call.arg() < sig.params().length) {
        // a keyword argument emphasizes the parameter it names, others the one at its position
        final String keyword = call.keyword();
        final int index = keyword != null ? sig.names().indexOf(keyword) :
          call.arg();
        // the popup is aligned with the called function, below the rendered row with the caret
        final int y = rend.cursorBottom();
        if(y != -1) {
          signature.show(sig, string(code.tree.text(name)), index,
            new Point(rend.x(name.start), y));
          return;
        }
      }
    }
    signature.hide();
  }


  /**
   * Refreshes the candidates of a visible completion popup.
   * @param schedule show a new popup after a delay if none is visible
   */
  private void refreshCompletion(final boolean schedule) {
    if(completion.visible()) {
      // the popup is closed if the cursor leaves the completed string
      final int start = completion.start();
      // the text is not scanned again: the proposals of the visible popup are filtered
      final ArrayList<Completion> candidates = editor.completionStart() == start &&
        completing(start, false) ? Completions.candidates(word(start), proposals) :
        new ArrayList<>();
      if(candidates.isEmpty()) completion.hide();
      else completion.update(candidates, word(start));
    }
    // completions are only proposed automatically if the corresponding option is activated
    if(schedule && !completion.visible() && gui.gopts.get(GUIOptions.COMPLETION) == 0)
      completion.schedule();
  }

  /**
   * Inserts a candidate of the code completion, and the module import it requires.
   * @param candidate candidate
   * @param start start position
   */
  void complete(final Completion candidate, final int start) {
    final int pos = editor.pos();
    editor.complete(candidate.value(), start);
    if(candidate.imprt() != null)
      editor.apply(new XQueryImports(xquery().tree).add(candidate.imprt()));
    finish(pos, true);
    // an inserted function call is annotated with its signature
    signatureCode.invokeLater(true);
  }
}
