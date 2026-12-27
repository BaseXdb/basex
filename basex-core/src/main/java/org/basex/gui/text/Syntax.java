package org.basex.gui.text;

import static org.basex.util.Token.*;

import java.awt.*;
import java.util.*;

import org.basex.data.*;
import org.basex.query.edit.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Framework for syntax highlighting: assigns a stackable mode to every character.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
abstract class Syntax {
  /** Empty highlighter state. */
  private static final int[] NO_STATE = {};

  /** Opening brackets. */
  static final String OPENING = "{([";
  /** Closing brackets. */
  static final String CLOSING = "})]";

  /**
   * Indentation of a line of code.
   * @param extra additional levels this line is indented by
   * @param reference additional levels of the expression this line belongs to
   */
  record Indent(int extra, int reference) {
    /** Line that is not indented. */
    static final Indent NONE = new Indent(0, 0);

    /**
     * Returns the indentation of the last line.
     * @param indents indentations and the positions they start to apply
     * @return indentation
     */
    static Indent last(final TreeMap<Integer, Indent> indents) {
      return indents.isEmpty() ? NONE : indents.lastEntry().getValue();
    }
  }

  /** State index: current mode. */
  static final int MODE = 0;
  /** State index: characters to be skipped (rest of a multi-character delimiter). */
  static final int SKIP = 1;
  /** State index: mode to be entered after the skipped characters (mode + 1, 0 for none). */
  static final int PENDING = 2;
  /** State index: stack pointer. */
  static final int SP = 3;
  /** State index: first stack entry (8 bits per enclosing mode; the stack grows on demand). */
  static final int STACK = 4;

  /** Standard color. */
  Color plain;
  /** Highlighter state; allows resuming mid-document (see {@link TextLineCache}). */
  int[] state = NO_STATE;
  /** Mode before the last processed character. */
  private int modeBefore;
  /** Mode after the last processed character. */
  private int modeAfter;
  /** Indicates if the last processed token is erroneous. */
  private boolean erroneous;

  /** Simple syntax: no highlighting, no state. */
  static final Syntax SIMPLE = new Syntax() {
    @Override
    void reset() {
      state = NO_STATE;
    }
  };

  /**
   * Initializes the highlighter.
   * @param color default color
   */
  public final void init(final Color color) {
    plain = color;
    reset();
  }

  /**
   * Resets the highlighter state.
   */
  void reset() {
    state = new int[STACK + 1];
  }

  /**
   * Returns the color for the current token.
   * @param iter iterator
   * @return color
   */
  public final Color getColor(final TextIterator iter) {
    return color(iter.text(), iter.pos(), iter.posEnd());
  }

  /**
   * Returns the color of the token at the specified position and advances the state.
   * @param text text
   * @param pos start position of the token
   * @param end end position of the token
   * @return color
   */
  Color color(final byte[] text, final int pos, final int end) {
    erroneous = false;
    // stateless highlighter: everything is code
    if(state.length == 0) return plain;

    final int mode = state[MODE];
    final Color color;
    if(state[SKIP] > 0) {
      // remaining characters of a delimiter: keep the current color
      state[SKIP] = Math.max(0, state[SKIP] - (end - pos));
      if(state[SKIP] == 0 && state[PENDING] != 0) {
        state[MODE] = state[PENDING] - 1;
        state[PENDING] = 0;
      }
      color = color(mode);
    } else {
      color = mode(text, pos, end, cp(text, pos), mode);
    }
    modes(mode, state[MODE]);
    return color;
  }

  /**
   * Assigns the modes before and after the last processed character.
   * @param before mode before the character
   * @param after mode after the character
   */
  final void modes(final int before, final int after) {
    modeBefore = before;
    modeAfter = after;
  }

  /**
   * Flags the current token as erroneous.
   * @return standard color
   */
  final Color error() {
    erroneous = true;
    return plain;
  }

  /**
   * Indicates if the last processed token is erroneous.
   * @return result of check
   */
  final boolean erroneous() {
    return erroneous;
  }

  /**
   * Returns the mode before the last processed character.
   * @return mode
   */
  final int modeBefore() {
    return modeBefore;
  }

  /**
   * Returns the mode after the last processed character.
   * @return mode
   */
  final int modeAfter() {
    return modeAfter;
  }

  /**
   * Indicates if the last processed character was code.
   * @return result of check
   */
  final boolean code() {
    return codeBefore() && codeAfter();
  }

  /**
   * Indicates if code precedes the last processed character (it may close an enclosed expression).
   * @return result of check
   */
  final boolean codeBefore() {
    return code(modeBefore);
  }

  /**
   * Indicates if code follows the last processed character (it may open an enclosed expression).
   * @return result of check
   */
  final boolean codeAfter() {
    return code(modeAfter);
  }

  /**
   * Indicates if the last processed character is element content.
   * @return result of check
   */
  final boolean content() {
    return content(modeBefore) && content(modeAfter);
  }

  /**
   * Indicates if element content starts after the last processed character.
   * @return result of check
   */
  final boolean contentStart() {
    return !content(modeBefore) && content(modeAfter);
  }

  /**
   * Indicates if element content ends with the last processed character (which opens a tag or an
   * enclosed expression).
   * @return result of check
   */
  final boolean contentEnd() {
    return content(modeBefore) && !content(modeAfter);
  }

  /**
   * Returns a snapshot of the current highlighting state.
   * @return state (empty if the highlighter is stateless)
   */
  public final int[] state() {
    // the state of a nested highlighter is appended, followed by the length of the own state
    final Syntax nested = state.length == 0 ? null : nested(state[MODE]);
    if(nested == null) return state.clone();
    final int[] ns = nested.state();
    final int sl = state.length, nl = ns.length;
    final int[] st = Arrays.copyOf(state, sl + nl + 1);
    System.arraycopy(ns, 0, st, sl, nl);
    st[sl + nl] = sl;
    return st;
  }

  /**
   * Restores a highlighting state previously returned by {@link #state()}.
   * @param st state to restore
   */
  public final void state(final int[] st) {
    final Syntax nested = st.length == 0 ? null : nested(st[MODE]);
    if(nested == null) {
      state = st.clone();
    } else {
      final int sl = st.length, length = st[sl - 1];
      state = Arrays.copyOf(st, length);
      nested.state(Arrays.copyOfRange(st, length, sl - 1));
    }
  }

  // MODE STACK ===================================================================================

  /**
   * Enters a mode, and skips the remaining characters of its opening delimiter.
   * @param mode mode to be entered
   * @param skip characters to be skipped
   */
  final void enter(final int mode, final int skip) {
    push(state[MODE]);
    state[MODE] = mode;
    state[SKIP] = skip;
  }

  /**
   * Returns to the enclosing mode, and skips the remaining characters of the closing delimiter.
   * @param skip characters to be skipped
   */
  final void close(final int skip) {
    final int mode = pop();
    if(skip == 0) {
      state[MODE] = mode;
    } else {
      state[SKIP] = skip;
      state[PENDING] = mode + 1;
    }
  }

  /**
   * Returns to the enclosing mode if the specified closing delimiter starts at the given position.
   * @param text text
   * @param pos position
   * @param delim closing delimiter
   */
  final void close(final byte[] text, final int pos, final String delim) {
    if(startsWith(text, delim, pos)) close(delim.length() - 1);
  }

  /**
   * Pushes the enclosing mode to the stack.
   * @param mode mode
   */
  final void push(final int mode) {
    final int sp = state[SP], i = STACK + (sp >> 2), shift = (sp & 3) << 3;
    if(i >= state.length) state = Arrays.copyOf(state, i + 1);
    state[i] = state[i] & ~(0xFF << shift) | mode << shift;
    state[SP] = sp + 1;
  }

  /**
   * Pops the enclosing mode from the stack.
   * @return mode
   */
  final int pop() {
    final int sp = state[SP];
    if(sp == 0) return 0;
    state[SP] = sp - 1;
    return state[STACK + (sp - 1 >> 2)] >> ((sp - 1 & 3) << 3) & 0xFF;
  }

  // OVERRIDABLE METHODS ==========================================================================

  /**
   * Determines the color of a token and advances the state.
   * @param text text
   * @param pos start position of the token
   * @param end end position of the token
   * @param ch current character
   * @param mode current mode
   * @return color
   */
  @SuppressWarnings("unused")
  Color mode(final byte[] text, final int pos, final int end, final int ch, final int mode) {
    return plain;
  }

  /**
   * Returns the color of a mode.
   * @param mode mode
   * @return color
   */
  @SuppressWarnings("unused")
  Color color(final int mode) {
    return plain;
  }

  /**
   * Indicates if the specified mode is code. Brackets are only paired in code (see
   * {@link TextRenderer} and {@link TextEditor#bracket(Syntax)}); a syntax with strings, comments
   * or literal text must override this method, or their brackets will be paired as well.
   * @param mode mode
   * @return result of check
   */
  @SuppressWarnings("unused")
  boolean code(final int mode) {
    return true;
  }

  /**
   * Returns the nested highlighter of a mode.
   * @param mode mode
   * @return highlighter (can be {@code null})
   */
  @SuppressWarnings("unused")
  Syntax nested(final int mode) {
    return null;
  }

  /**
   * Returns the XQuery code of the specified text.
   * @param text text
   * @return code (can be {@code null})
   */
  @SuppressWarnings("unused")
  XQueryCode xquery(final byte[] text) {
    return null;
  }

  /**
   * Indicates if code completions can be proposed at the specified position.
   * @param text text
   * @param caret caret position
   * @return result of check
   */
  final boolean completable(final byte[] text, final int caret) {
    if(caret == 0) return true;
    // the state of a character is known after it has been processed
    scan(text, caret);
    return completable();
  }

  /**
   * Resets the state and processes the text up to the specified position.
   * @param text text
   * @param end end position
   */
  final void scan(final byte[] text, final int end) {
    reset();
    for(int p = 0; p < end;) {
      final int cl = cl(text, p);
      color(text, p, p + cl);
      p += cl;
    }
  }

  /**
   * Indicates if code completions can be proposed for the last processed character.
   * @return result of check
   */
  boolean completable() {
    return code();
  }

  /**
   * Indicates if the specified character introduces a code completion.
   * @param ch character
   * @return result of check
   */
  @SuppressWarnings("unused")
  boolean completeStart(final int ch) {
    return false;
  }

  /**
   * Returns the code completion candidates for the specified text.
   * @param text text
   * @param pos start position of the completed string
   * @param modules resolver for imported modules (URI, optional location)
   * @param data opened database (can be {@code null})
   * @return candidates, ordered by relevance
   */
  @SuppressWarnings("unused")
  ArrayList<ArrayList<Completion>> completions(final byte[] text, final int pos,
      final ModuleResolver modules, final Data data) {
    return new ArrayList<>();
  }

  /**
   * Returns a single list of candidates.
   * @param candidates candidates
   * @return candidate lists
   */
  static ArrayList<ArrayList<Completion>> single(final ArrayList<Completion> candidates) {
    final ArrayList<ArrayList<Completion>> lists = new ArrayList<>(1);
    lists.add(candidates);
    return lists;
  }

  /**
   * Converts the specified names to completion candidates.
   * @param names names
   * @param prefix string to be prefixed to each name
   * @return candidates
   */
  static ArrayList<Completion> candidates(final TokenSet names, final String prefix) {
    final ArrayList<Completion> list = new ArrayList<>(names.size());
    for(final byte[] name : names) {
      list.add(Completion.get(prefix + string(name)));
    }
    return list;
  }

  /**
   * Returns the indentation of a line, relative to the expression that encloses it.
   * @param text text
   * @param pos start of the line (first character that is no whitespace)
   * @param start position of the first character of the previous line ({@code -1}: none)
   * @param newlines number of line breaks between the two lines
   * @param indents indentations of the previous lines in the current bracket, and the positions
   *   they start to apply
   * @return indentation
   */
  @SuppressWarnings("unused")
  Indent indent(final byte[] text, final int pos, final int start, final int newlines,
      final TreeMap<Integer, Indent> indents) {
    // the attributes of a tag are indented
    return tag() ? new Indent(1, 1) : Indent.NONE;
  }

  /**
   * Returns the position of the next code, skipping comments and the whitespace behind them.
   * @param text text
   * @param pos start position (no whitespace)
   * @return position
   */
  @SuppressWarnings("unused")
  int next(final byte[] text, final int pos) {
    return pos;
  }

  /**
   * Indicates if an expression may be wrapped.
   * @param text text
   * @param pos position of the opening bracket
   * @param spans the operands of the expression span lines (otherwise, it exceeds the margin)
   * @return result of check
   */
  @SuppressWarnings("unused")
  boolean wrappable(final byte[] text, final int pos, final boolean spans) {
    return true;
  }

  /**
   * Indicates if a separator of a broken list is followed by a new line.
   * @param text text
   * @param pos position of the separator
   * @param fits the current line can be retained
   * @return result of check
   */
  @SuppressWarnings("unused")
  boolean separates(final byte[] text, final int pos, final boolean fits) {
    return true;
  }

  /**
   * Returns the number of spaces that are placed before a character.
   * @param text text
   * @param pos position of the character
   * @param count number of existing or required spaces
   * @return number of spaces
   */
  @SuppressWarnings("unused")
  int spaces(final byte[] text, final int pos, final int count) {
    return Math.min(1, count);
  }

  /**
   * Indicates if a line starts a new section and must be preceded by an empty line.
   * @param text text
   * @param pos start of the line
   * @return result of check
   */
  @SuppressWarnings("unused")
  boolean section(final byte[] text, final int pos) {
    return false;
  }

  /**
   * Indicates if a character opens the body of a declaration.
   * @param text text
   * @param pos position of the character
   * @return result of check
   */
  @SuppressWarnings("unused")
  boolean body(final byte[] text, final int pos) {
    return false;
  }

  /**
   * Indicates if the boundary whitespace of element constructors may be indented.
   * @param text text
   * @return result of check
   */
  @SuppressWarnings("unused")
  boolean boundarySpace(final byte[] text) {
    return false;
  }

  /**
   * Indicates if the last processed character opened an element (the {@code >} of a start tag).
   * @param text text
   * @param pos position of the character
   * @return result of check
   */
  @SuppressWarnings("unused")
  boolean elementOpen(final byte[] text, final int pos) {
    return false;
  }

  /**
   * Indicates if the last processed character closed an element (the {@code <} of an end tag).
   * @return result of check
   */
  boolean elementClose() {
    return false;
  }

  /**
   * Indicates if the last processed character occurs in a tag.
   * @return result of check
   */
  boolean tag() {
    return false;
  }

  /**
   * Indicates if the specified mode is element content.
   * @param mode mode
   * @return result of check
   */
  @SuppressWarnings("unused")
  boolean content(final int mode) {
    return false;
  }

  /**
   * Indicates if the syntax can be formatted.
   * @return result of check
   */
  boolean formatted() {
    return !separators().isEmpty();
  }

  /**
   * Returns the characters that separate the operands of an expression.
   * @return separators (empty if the syntax has no code)
   */
  String separators() {
    return "";
  }

  /**
   * Returns the opening brackets of lists.
   * @return brackets (empty if the language has no lists)
   */
  String lists() {
    return "";
  }

  /**
   * Returns the start of a comment.
   * @return comment start
   */
  public byte[] commentOpen() {
    return EMPTY;
  }

  /**
   * Returns the end of a comment.
   * @return comment end
   */
  public byte[] commentEnd() {
    return EMPTY;
  }

  /**
   * Returns a formatted version of a range of the specified text.
   * @param text text
   * @param start start of the range
   * @param end end of the range
   * @param spaces indentation of a single level
   * @param margin line margin ({@code 0}: expressions will not be wrapped)
   * @return formatted range
   */
  public final byte[] format(final byte[] text, final int start, final int end,
      final byte[] spaces, final int margin) {
    byte[] range = substring(text, start, end);
    if(!formatted()) return range;
    // lines are measured before spaces are added: the result is formatted until it is stable
    byte[] input = text;
    for(int i = 0; i < 3; i++) {
      final byte[] output = new Formatter(this, spaces, margin).format(input, start,
        start + range.length);
      if(Token.eq(output, range)) break;
      range = output;
      input = concat(substring(text, 0, start), range, substring(text, end));
    }
    return range;
  }

  // CHARACTERS ===================================================================================

  /**
   * Checks if a line break follows the specified position, preceded by whitespace only.
   * @param text text
   * @param pos position
   * @return result of check
   */
  static boolean newline(final byte[] text, final int pos) {
    final int tl = text.length;
    for(int p = pos; p < tl && ws(text[p]); p++) {
      if(text[p] == '\n') return true;
    }
    return false;
  }

  /**
   * Checks if the line contains only whitespace from the specified position.
   * @param text text
   * @param pos position
   * @return result of check
   */
  static boolean blank(final byte[] text, final int pos) {
    return newline(text, pos) || skipWs(text, pos) == text.length;
  }

  /**
   * Returns the position of the first non-whitespace character before the specified position.
   * @param text text
   * @param pos position
   * @return position ({@code -1} if there is none)
   */
  static int skipWsBack(final byte[] text, final int pos) {
    int p = back(text, pos);
    while(p >= 0 && ws(cp(text, p))) p = back(text, p);
    return p;
  }

  /**
   * Returns the start of the sequence of name characters that ends at the specified position.
   * @param text text
   * @param pos position
   * @return start position
   */
  static int nameStart(final byte[] text, final int pos) {
    int start = pos;
    for(int p; (p = back(text, start)) >= 0 && XMLToken.isNCChar(cp(text, p)); start = p);
    return start;
  }

  /**
   * Returns the character at the specified position.
   * @param text text
   * @param pos position
   * @return character, or {@code 0} if the position is invalid
   */
  static int cp(final byte[] text, final int pos) {
    return pos >= 0 && pos < text.length ? Token.cp(text, pos) : 0;
  }

  /**
   * Returns the character before the specified position.
   * @param text text
   * @param pos position
   * @return character, or {@code 0} if there is none
   */
  static int prev(final byte[] text, final int pos) {
    return cp(text, back(text, pos));
  }

  /**
   * Returns the position of the character before the specified position.
   * @param text text
   * @param pos position
   * @return position, or {@code -1} if there is none
   */
  static int back(final byte[] text, final int pos) {
    int p = pos - 1;
    while(p >= 0 && (text[p] & 0xC0) == 0x80) p--;
    return p;
  }
}
