package org.basex.gui.text;

import static org.basex.util.Token.*;

import java.text.*;
import java.util.*;
import java.util.function.*;

import org.basex.core.*;
import org.basex.gui.*;
import org.basex.gui.text.SearchBar.*;
import org.basex.query.*;
import org.basex.query.QueryInfo.*;
import org.basex.query.debug.*;
import org.basex.query.edit.*;
import org.basex.query.parse.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Provides methods for editing a text that is visualized by the {@link TextPanel}.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class TextEditor {
  /** Case conversions. */
  public enum Case {
    /** Lower case. */ LOWER,
    /** Upper case. */ UPPER,
    /** Title case. */ TITLE
  }

  /** Search. */
  final TextSearch search = new TextSearch(this);
  /** Editor options. */
  private final EditorOptions opts;

  /** Start position of a text selection ({@code -1} if no text is selected). */
  private int start = -1;
  /** End position of a text selection +1 ({@code -1} if no text is selected). */
  private int end = -1;
  /** Start position of an error highlighting ({@code -1} for no error). */
  private int error = -1;
  /** All syntax or static errors in ascending order. */
  private List<CodeError> errors = List.of();
  /** Error messages, indexed by the start positions of their lines. */
  private Map<Integer, Remark> messages = Map.of();
  /** Text to which the errors refer (can be {@code null}). */
  private byte[] erroneous;
  /** Text array to be written. */
  private byte[] text = EMPTY;
  /** Number of lines. Required for displaying line numbers. */
  private int lines = -1;
  /** Caret/edit position. */
  private int pos;
  /** Caret position at the end of a rendered row ({@code -1} if the caret is elsewhere). */
  private int rowEndPos = -1;
  /** Empty caret array. */
  private static final Caret[] NO_CARETS = {};
  /** Secondary carets, in the order in which they were added. */
  private final ArrayList<Caret> carets = new ArrayList<>();
  /** Bookmarks, indexed by the start positions of their lines (values are empty). */
  private final TreeMap<Integer, String> bookmarks = new TreeMap<>();
  /** Breakpoints, indexed by the start positions of their lines. */
  private final TreeMap<Integer, Breakpoint> breakpoints = new TreeMap<>();
  /** Debugged text (can be {@code null}). */
  private byte[] source;
  /** Line numbers of the debugged text, indexed by the start positions of the current lines. */
  private final TreeMap<Integer, Integer> sourceLines = new TreeMap<>();
  /** Lines of the debugged text at which the query can be stopped (can be {@code null}). */
  private TreeSet<Integer> stopLines;
  /** Range of the stopped expression in the debugged text (can be {@code null}). */
  private int[] stop;
  /** Start position of the stopped line ({@code -1} if it does not exist). */
  private int stopStart = -1;
  /** Indicates if the stop belongs to a caller of the current function. */
  private boolean caller;
  /** Remarks, indexed by the start positions of their lines. */
  private Map<Integer, Remark> remarks = Map.of();
  /** Text to which the remarks refer (can be {@code null}). */
  private byte[] remarked;
  /** Selections that were replaced by expanding them (start and end positions). */
  private final IntList expanded = new IntList();
  /** Range of the last expanded selection (can be {@code null}). */
  private int[] expansion;

  /**
   * Caret with an optional text selection.
   * @param pos caret position
   * @param start start position of a text selection ({@code -1} if no text is selected)
   * @param end end position of a text selection ({@code -1} if no text is selected)
   */
  record Caret(int pos, int start, int end) {
    /**
     * Constructor; an empty selection is stored as no selection.
     * @param pos caret position
     * @param start start position of a text selection
     * @param end end position of a text selection
     */
    Caret {
      if(start == end) {
        start = -1;
        end = -1;
      }
    }

    /**
     * Returns the first offset of the caret or its selection.
     * @return offset
     */
    int min() {
      return start != end ? Math.min(start, end) : pos;
    }

    /**
     * Returns the last offset of the caret or its selection.
     * @return offset
     */
    int max() {
      return start != end ? Math.max(start, end) : pos;
    }

    /**
     * Checks if this caret overlaps with another one.
     * @param c other caret
     * @return result of check
     */
    boolean overlaps(final Caret c) {
      return pos == c.pos || min() < c.max() && c.min() < max();
    }

    /**
     * Returns a caret whose positions are measured from the other end of the text.
     * @param length text length
     * @return new caret
     */
    Caret mirror(final int length) {
      return new Caret(length - pos, length - start, length - end);
    }

    /**
     * Returns a caret whose positions do not exceed the specified limit.
     * @param p limit
     * @return new caret
     */
    Caret limit(final int p) {
      return new Caret(Math.min(pos, p), Math.min(start, p), Math.min(end, p));
    }
  }

  /**
   * Constructor.
   * @param opts editor options
   */
  TextEditor(final EditorOptions opts) {
    this.opts = opts;
  }

  /**
   * Sets a new text.
   * @param txt new text
   * @return {@code true} if text has changed
   */
  boolean text(final byte[] txt) {
    if(eq(txt, text)) return false;
    final int tl = txt.length;
    adjust(bookmarks, text, txt);
    adjust(breakpoints, text, txt);
    trackLines(text, txt);
    stopStart = stopStart();
    text = txt;
    lines = -1;
    resetSelection();
    carets.clear();
    search.textChanged();
    if(pos > tl) pos = tl;
    return true;
  }

  /**
   * Returns the name at the caret, the occurrences of which are highlighted.
   * @return name, or {@code null} if no name is to be highlighted
   */
  byte[] occurrence() {
    // no name is highlighted if the marking is disabled, or if text is selected
    if(!opts.get(GUIOptions.MARKOCCURRENCES) || isSelected()) return null;

    // determine the name at the caret
    final int tl = text.length;
    int s = pos, e = pos;
    while(s > 0 && nameChar(text[s - 1])) --s;
    while(e < tl && nameChar(text[e])) ++e;
    if(s > 0 && text[s - 1] == '$') {
      // the dollar sign of a variable name is part of the name
      --s;
    } else if(s == pos && e == pos && pos < tl && text[pos] == '$') {
      // the caret is placed before a variable name
      while(++e < tl && nameChar(text[e]));
    }
    // single characters and numbers are no candidates
    return e - s < 2 || digit(text[s]) ? null : substring(text, s, e);
  }

  /**
   * Replaces all hits; a selection restricts the replacement.
   * @param rc replace context
   * @return new range of the selection, or {@code null} if the whole text was replaced
   */
  int[] replace(final ReplaceContext rc) {
    final int[] range = selectionRange();
    rc.caret = pos;
    final int[] rng = search.replace(rc, range != null ? range[0] : 0,
        range != null ? range[1] : size());
    return range != null ? rng : null;
  }

  /**
   * Applies edits to the text and preserves the place of the caret in the code.
   * @param edits edits in ascending order
   * @return {@code true} if text has changed
   */
  boolean apply(final List<Edit> edits) {
    int p = pos;
    for(final Edit edit : edits) {
      final int s = edit.start(), e = edit.end();
      final byte[] txt = edit.text();
      if(pos > s && pos < e) {
        // the caret follows its line, or keeps its offset if the line was changed
        final int b = Math.max(s, bol(pos));
        final int i = indexOf(txt, substring(text, b, Math.min(e, eol(pos))));
        p += i != -1 ? i + s - b : Math.min(0, s + txt.length - pos);
      } else if(pos > s || pos == e && endsWith(txt, '\n')) {
        // lines that are inserted at the caret precede it
        p += txt.length - (e - s);
      }
    }
    if(!text(Edit.apply(text, edits))) return false;
    // do not split a character
    while(p < size() && text[p] < -64) p--;
    pos = p;
    return true;
  }

  /**
   * Returns the current text selection if it restricts a replacement.
   * A selected search hit does not: Replace All must not be reduced to a single hit.
   * @return offsets, or {@code null}
   */
  private int[] selectionRange() {
    if(!isSelected()) return null;
    final int s = selMin(), e = selMax();
    return search.isHit(s, e) ? null : new int[] { s, e };
  }

  /**
   * Counts the number of lines in the text.
   * @return number of lines in the text
   */
  int lines() {
    if(lines == -1) lines = newlines(text, 0, text.length) + 1;
    return lines;
  }

  /**
   * Moves one character forward.
   * @param select selection flag
   */
  private void forward(final boolean select) {
    if(select || !isSelected()) {
      next();
    } else {
      pos(selMax());
    }
  }

  /**
   * Moves one character forward.
   * @param select selection flag
   */
  void nextChar(final boolean select) {
    keepSelection(select);
    forward(select);
    if(select) endSelection();
  }

  /**
   * Moves one character back.
   * @param select selection flag
   */
  void prevChar(final boolean select) {
    keepSelection(select);
    back(select);
    if(select) endSelection();
  }

  /**
   * Moves one token forward.
   * @param select selection flag
   */
  void nextWord(final boolean select) {
    keepSelection(select);

    int ch = curr();
    forward(select);
    if(ch != '\n') {
      if(FTToken.lod(ch)) {
        while(FTToken.lod(ch)) ch = next();
      } else if(!FTToken.ws(ch)) {
        while(ch != '\n' && !FTToken.lod(ch) && !FTToken.ws(ch)) ch = next();
      }
      while(ch != '\n' && FTToken.ws(ch)) ch = next();
      if(pos != size()) prev();
    }
    if(select) endSelection();
  }

  /**
   * Moves one token back.
   * @param select selection flag
   */
  void prevWord(final boolean select) {
    keepSelection(select);

    int ch = back(select);
    if(ch != '\n') {
      if(FTToken.lod(ch)) {
        while(FTToken.lod(ch)) ch = prev();
      } else if(FTToken.ws(ch)) {
        while(ch != '\n' && FTToken.ws(ch)) ch = prev();
        while(FTToken.lod(ch)) ch = prev();
      } else {
        while(ch != '\n' && !FTToken.lod(ch) && !FTToken.ws(ch)) ch = prev();
      }
      if(pos != 0) next();
    }
    if(select) endSelection();
  }

  /**
   * Returns the position of the first character of the current auto-completion input.
   * @return position
   */
  int completionStart() {
    int p = pos;
    while(p > 0 && nameChar(text[p - 1]) && !colons(p - 2)) --p;
    // include a dollar sign or angle bracket, which introduce variable and element names
    if(p > 0 && (text[p - 1] == '$' || text[p - 1] == '<')) --p;
    return p;
  }

  /**
   * Returns the position after the last character of the current auto-completion input.
   * @return position
   */
  int completionEnd() {
    int p = pos;
    final int tl = text.length;
    while(p < tl && nameChar(text[p]) && !colons(p)) ++p;
    return p;
  }

  /**
   * Checks if two colons, which separate an axis from its node test, start at a position.
   * @param p position
   * @return result of check
   */
  private boolean colons(final int p) {
    return p >= 0 && startsWith(text, "::", p);
  }

  /**
   * Checks if the specified character is part of a name.
   * @param ch character
   * @return result of check
   */
  static boolean nameChar(final byte ch) {
    return letterOrDigit(ch) || ch == ':' || ch == '-';
  }

  /**
   * Returns the original text array.
   * @return text
   */
  public byte[] text() {
    return text;
  }

  // POSITION =====================================================================================

  /**
   * Moves to the beginning of the line.
   * @param select selection flag
   */
  private void startOfLine(final boolean select) {
    if(pos == 0) {
      if(!select) resetSelection();
      return;
    }
    while(back(select) != '\n');
    if(pos != 0 || curr() == '\n') forward(select);
  }

  /**
   * Returns the column of the caret.
   * @return number of characters up to and including the one at the caret
   */
  private int column() {
    return columns(bol(pos), pos) + (pos < size() && text[pos] == '\t' ? opts.indent() : 1);
  }

  /**
   * Moves to the beginning of a line.
   * @param select selection flag
   */
  void lineStart(final boolean select) {
    keepSelection(select);

    // find beginning of line
    final int p = pos;
    startOfLine(select);

    // move to first non-whitespace character, or back to line start if cursor was already there
    final int bol = pos;
    while(FTToken.ws(curr()) && curr() != '\n') forward(select);
    if(pos == p) pos = bol;

    if(select) endSelection();
  }

  /**
   * Moves to the end of a line.
   * @param select selection flag
   */
  void lineEnd(final boolean select) {
    startSelection(select);
    forwardTo(Integer.MAX_VALUE, select);
    if(select) endSelection();
  }

  /**
   * Moves one character back and returns the found character.
   * @param select selection flag
   * @return previous character
   */
  private int back(final boolean select) {
    if(select || !isSelected()) return prev();
    pos(selMin());
    return curr();
  }

  /**
   * Moves one character back and returns the found character. A newline character is
   * returned if the cursor is placed at the beginning of the text.
   * @return previous character, or newline
   */
  private int prev() {
    if(pos == 0) return '\n';
    while(--pos > 0 && text[pos] < -64);
    return curr();
  }

  /**
   * Moves to the specified column or the end of the line.
   * @param p column to move to
   * @param select selection flag
   */
  private void forwardTo(final int p, final boolean select) {
    final int ind = opts.indent();
    int nc = 0;
    while(curr() != '\n') {
      nc += curr() == '\t' ? ind : 1;
      if(nc >= p) return;
      forward(select);
    }
  }

  /**
   * Moves the cursor up or down. The current column position is remembered and, if possible,
   * restored.
   * @param l number of lines to move cursor (negative: upwards)
   * @param select selection flag
   */
  void lines(final int l, final boolean select) {
    startSelection(select);

    final int col = column();
    startOfLine(select);
    // skip upward movement at the beginning of the text
    if(l > 0 || pos() != 0) {
      for(int i = 0; i < -l; i++) {
        back(select);
        startOfLine(select);
      }
      for(int i = 0; i < l; i++) {
        forwardTo(Integer.MAX_VALUE, select);
        forward(select);
      }
      forwardTo(col, select);
    }
    if(select) endSelection();
  }

  /**
   * Moves to the beginning of a rendered row.
   * @param p first position of the row
   * @param select selection flag
   */
  void rowStart(final int p, final boolean select) {
    int t = p;
    // first row of a line: move to first non-whitespace character, or back to the row start
    if(p == 0 || text[p - 1] == '\n') {
      while(t < size() && text[t] != '\n' && FTToken.ws(text[t])) t++;
      if(t == pos) t = p;
    }
    moveTo(t, select);
  }

  /**
   * Moves to the end of a rendered row.
   * @param p last position of the row
   * @param select selection flag
   */
  void rowEnd(final int p, final boolean select) {
    int t = p;
    // wrapped row: skip trailing whitespace, as the position is shared with the next row
    if(p < size() && text[p] != '\n') {
      while(t > 0 && text[t - 1] != '\n' && FTToken.ws(text[t - 1])) t--;
    }
    moveTo(t, select);
  }

  /**
   * Indicates if the caret is placed at the end of a rendered row. A wrapped row shares this
   * position with the next one, which is where the caret would otherwise be rendered.
   * @return result of check
   */
  boolean atRowEnd() {
    return rowEndPos == pos;
  }

  /**
   * Remembers if the caret is placed at the end of a rendered row. As the position is recorded,
   * any subsequent caret movement discards the flag.
   * @param rowEnd flag
   */
  void atRowEnd(final boolean rowEnd) {
    rowEndPos = rowEnd ? pos : -1;
  }

  /**
   * Moves the cursor to the specified position.
   * @param p caret position
   * @param select selection flag
   */
  void moveTo(final int p, final boolean select) {
    startSelection(select);
    pos = p;
    if(select) endSelection();
  }

  /**
   * Adds a string at the current position.
   * @param str string
   */
  void insert(final String str) {
    final int cl = str.length();
    final TokenBuilder tb = new TokenBuilder(cl);
    for(int c = 0; c < cl; c++) {
      // skip invalid characters
      int ch = str.charAt(c);
      if(ch == '\r' || ch < ' ' && !ws(ch)) continue;
      if(Character.isHighSurrogate((char) ch) && c + 1 < cl) {
        ch = Character.toCodePoint((char) ch, str.charAt(++c));
      }
      tb.add(ch);
    }
    insert(tb.finish(), pos, pos);
    pos += tb.size();
  }

  /**
   * (Un)comments highlighted text or line.
   * @param syntax syntax highlighter
   * @return {@code true} if text has changed
   */
  boolean comment(final Syntax syntax) {
    final byte[] st = syntax.commentOpen(), en = syntax.commentEnd();
    final byte[] ste = concat(st, cpToken(' ')), ene = concat(cpToken(' '), en);
    final int sl = st.length, el = en.length, sle = ste.length, ele = ene.length;
    final boolean sel = isSelected();
    final int caret = pos;

    if(!sel) {
      // no selection: select line
      start = bol(pos);
      end = eol(pos);
    } else if(start > end) {
      // selection: start < end
      final int s = start;
      start = end;
      end = s;
    }

    // ignore whitespace
    while(start < end && ws(text[start])) ++start;
    while(end > start && ws(text[end - 1])) --end;

    final int min = start;
    int max = end;
    if(isSelected() && text[max - 1] == '\n') max--;

    // check for an existing comment, with or without spaces
    final int mx = Math.max(min + sl, max - el), mxe = Math.max(min + sle, max - ele);
    final boolean spaced = indexOf(text, ste, min) == min && indexOf(text, ene, mxe) == mxe;
    final boolean plain = !spaced && indexOf(text, st, min) == min && indexOf(text, en, mx) == mx;

    // create new text with or without comment
    final TokenBuilder tb = new TokenBuilder();
    final int off, open;
    if(spaced || plain) {
      // remove existing comment
      final int sc = spaced ? sle : sl, ec = spaced ? ele : el;
      tb.add(text, min + sc, max - ec);
      open = -sc;
      off = open - ec;
    } else {
      // add new comment
      tb.add(ste).add(text, min, max).add(ene);
      open = sle;
      off = open + ele;
    }
    final boolean added = insert(tb.finish(), min, max);
    // selected text is reselected; otherwise, the caret is shifted by the opening comment
    if(sel) select(min, max + off);
    else pos(caret < min ? caret : caret > max ? caret + off :
      Math.max(min, Math.min(caret + open, max + off)));
    return added;
  }

  /**
   * Inserts a string into the given text.
   * @param string new string
   * @param offset offset where to add the new string
   * @param rem offset of remaining text
   * @return {@code true} if text has changed
   */
  private boolean insert(final byte[] string, final int offset, final int rem) {
    final int ts = size();
    final ByteList bl = new ByteList(offset + string.length + ts - rem);
    bl.add(text, 0, offset).add(string).add(text, rem, ts);
    return text(bl.finish());
  }

  /**
   * Case conversion.
   * @param cs case type
   * @return {@code true} if text has changed
   */
  boolean toCase(final Case cs) {
    if(!isSelected()) return false;
    final int s = selMin(), e = selMax();
    final byte[] tmp = substring(text, s, e);
    final byte[] cased = cs == Case.LOWER ? lc(tmp) : cs == Case.UPPER ? uc(tmp) : tc(tmp);
    final boolean changed = insert(cased, s, e);
    select(s, s + cased.length);
    return changed;
  }

  /**
   * Jumps to a matching bracket. Brackets in strings, comments and element content are ignored.
   * @param syntax syntax highlighter
   * @return new caret position
   */
  int bracket(final Syntax syntax) {
    // the highlighter is a forward-only lexer: pair all brackets in a single pass
    syntax.reset();
    final IntList positions = new IntList();
    final int caret = pos(), tl = size();

    for(int p = 0; p < tl; p += cl(text, p)) {
      syntax.color(text, p, p + cl(text, p));
      final int cp = cp(text, p);
      final boolean code = syntax.code();
      final int opening = Syntax.OPENING.indexOf(cp), closing = Syntax.CLOSING.indexOf(cp);
      // the caret is on no bracket, or on one that is no code: jump to the enclosing bracket
      if(p == caret && (!code || opening == -1 && closing == -1)) break;
      if(!code) continue;

      if(opening != -1) {
        positions.add(p);
      } else if(closing != -1 && !positions.isEmpty() &&
          Syntax.OPENING.indexOf(cp(text, positions.peek())) == closing) {
        final int open = positions.pop();
        if(open == caret) return p;
        if(p == caret) return open;
      }
    }
    // the caret is on no bracket: jump to the enclosing one
    return positions.isEmpty() ? caret : positions.peek();
  }

  /**
   * Moves the current line or the selected lines up or down.
   * @param down down/up flag
   */
  void move(final boolean down) {
    if(!extend()) return;

    final int s = start, e = end, ts = size();
    final byte[] tmp = Arrays.copyOf(text, ts);
    if(down) {
      if(e == ts) return;
      pos = e;
      lineEnd(true);
      int c = s;
      for(int i = e; i < pos; i++) tmp[c++] = text[i];
      tmp[c++] = '\n';
      for(int i = s; i < e - 1; i++) tmp[c++] = text[i];
      text(tmp);
      select(s + pos - e + 1, Math.min(ts, pos + 1));
    } else {
      if(s == 0) return;
      pos = s - 1;
      startOfLine(true);
      int c = pos;
      for(int i = s; i < e; i++) tmp[c++] = text[i];
      if(tmp[c - 1] != '\n') tmp[c++] = '\n';
      for(int i = pos; i < s && c < ts; i++) tmp[c++] = text[i];
      text(tmp);
      select(pos, pos + e - s);
    }
  }

  /**
   * Inserts the specified value and updates the cursor position.
   * @param value value
   * @param p position to start completion from
   */
  void complete(final String value, final int p) {
    // remove the first vertical bar, which indicates the new cursor position
    String v = value;
    final int car = v.indexOf('|');
    if(car != -1) v = v.substring(0, car) + v.substring(car + 1);
    // adopt current indentation
    final int ind = open();
    if(ind != 0) {
      v = new TokenBuilder().addAll(v.split("\n"), "\n" + " ".repeat(ind)).toString();
    }
    // delete old string, add new one (the colons of an existing axis are replaced as well)
    final int e = completionEnd();
    replace(p, v.endsWith("::") && colons(e) ? e + 2 : e, v);
    // adjust cursor
    if(car != -1) pos = p + car;
  }

  /**
   * Formats the selected text.
   * @param syntax syntax highlighter
   * @return {@code true} if text has changed
   */
  boolean format(final Syntax syntax) {
    final boolean sel = isSelected();
    final int s = sel ? selMin() : 0;
    final int e = sel ? selMax() : size();
    final Anchor anchor = anchor(s);
    final byte[] format = syntax.format(text, s, e, opts.spaces(), opts.margin());
    final boolean changed = insert(format, s, e);
    // selected text is reselected; otherwise, the caret keeps its place in the text
    final int to = s + format.length;
    if(sel) select(s, to);
    else restore(anchor, to);
    return changed;
  }

  /**
   * Removes trailing whitespace and appends a final newline.
   * @param trim remove trailing whitespace
   * @param nl append a final newline
   * @return {@code true} if text has changed
   */
  boolean tidy(final boolean trim, final boolean nl) {
    // carriage returns have already been removed from the editor contents
    final int tl = size();
    final Anchor anchor = anchor(0);
    final byte[] tmp = new byte[tl + 1];
    // size of the new text, start of the current whitespace run ({@code -1}: no run)
    int size = 0, run = -1;
    for(int t = 0; t < tl; t++) {
      final byte b = text[t];
      if(trim && (b == ' ' || b == '\t')) {
        if(run == -1) run = size;
      } else {
        if(b == '\n' && run != -1) size = run;
        run = -1;
      }
      tmp[size++] = b;
    }
    if(run != -1) size = run;
    if(nl && size > 0 && tmp[size - 1] != '\n') tmp[size++] = '\n';

    if(!text(size == tmp.length ? tmp : Arrays.copyOf(tmp, size))) return false;
    restore(anchor, size);
    return true;
  }

  /**
   * Caret position in a text whose whitespace is about to be changed.
   * @param start start offset
   * @param count non-whitespace characters that precede the caret
   * @param broken line break separates the caret from the last of these characters
   */
  private record Anchor(int start, int count, boolean broken) { }

  /**
   * Anchors the caret in the non-whitespace characters that precede it.
   * @param s start offset
   * @return anchor
   */
  private Anchor anchor(final int s) {
    int count = 0;
    for(int p = s; p < pos; p++) {
      if(!ws(text[p])) count++;
    }
    // check if a line break separates the caret from the last of these characters
    boolean brk = false;
    for(int p = pos - 1; p >= s && ws(text[p]) && !brk; p--) {
      brk = text[p] == '\n';
    }
    return new Anchor(s, count, brk);
  }

  /**
   * Restores an anchored caret in a text in which only whitespace was changed.
   * @param anchor caret anchor
   * @param e end offset
   */
  private void restore(final Anchor anchor, final int e) {
    // skip the characters that precede the caret
    int c = 0, p = anchor.start();
    while(p < e && c < anchor.count()) {
      if(!ws(text[p])) c++;
      p++;
    }
    // the caret was placed in a new line: skip the whitespace that precedes the next character
    if(anchor.broken()) {
      while(p < e && ws(text[p])) p++;
    }
    pos(p);
  }

  /**
   * Sorts the selected text.
   * @return {@code true} if text has changed
   */
  boolean sort() {
    final boolean sel = isSelected();
    final int caret = pos;
    if(!sel) selectAll();
    if(!extend()) return false;

    // collect lines to be sorted
    final int s = start, e = end, ts = size();
    final byte[] tmp = Arrays.copyOf(text, ts);
    final TokenList tl = new TokenList();
    final ByteList bl = new ByteList();
    for(int i = s; i < e; i++) {
      final byte ch = tmp[i];
      if(ch == '\n') {
        tl.add(bl.next());
      } else {
        bl.add(ch);
      }
    }
    if(!bl.isEmpty()) tl.add(bl.finish());

    // line with the caret, and column in this line
    final int cl = newlines(text, s, caret), cc = caret - bol(caret);
    final byte[] caretLine = sel || cl >= tl.size() ? null : tl.get(cl);
    sort(tl);

    // copy lines back to text
    int i = s;
    for(final byte[] line : tl) {
      final int ll = line.length;
      Array.copyFromStart(line, ll, tmp, i);
      i += ll;
      if(i < e) tmp[i++] = '\n';
    }
    if(i < e) Array.copy(tmp, e, ts - e, tmp, i);
    final boolean changed = text(i == e ? tmp : Arrays.copyOf(tmp, ts - e + i));
    // selected text is reselected; otherwise, the caret follows its line
    if(sel) {
      select(s, i);
    } else {
      int p = i;
      if(caretLine != null) {
        p = s;
        for(final byte[] ln : tl) {
          if(eq(ln, caretLine)) break;
          p += ln.length + 1;
        }
        p = Math.min(p + cc, i);
      }
      pos(p);
    }
    return changed;
  }

  /**
   * Sorts the specified data.
   * @param tokens list of tokens
   */
  private void sort(final TokenList tokens) {
    final boolean unicode = opts.get(GUIOptions.UNICODE);
    final int column = opts.get(GUIOptions.COLUMN) - 1;

    // stable sort: before custom sort, apply default sort
    if(!unicode || column > 0) tokens.sort(true, true);

    // choose the cheapest comparator
    final Comparator<byte[]> cc;
    if(!unicode) {
      final Collator coll = Collator.getInstance();
      cc = (t1, t2) -> coll.compare(string(sub(t1, column)), string(sub(t2, column)));
    } else if(opts.get(GUIOptions.CASESORT)) {
      cc = (t1, t2) -> compare(sub(t1, column), sub(t2, column));
    } else {
      cc = (t1, t2) -> compare(lc(sub(t1, column)), lc(sub(t2, column)));
    }
    tokens.sort(cc, opts.get(GUIOptions.ASCSORT));

    // remove duplicates
    if(opts.get(GUIOptions.MERGEDUPL)) tokens.unique();
  }

  /**
   * Returns a substring.
   * @param token token
   * @param column column position
   * @return sub string
   */
  private static byte[] sub(final byte[] token, final int column) {
    final int tl = token.length;
    int t = 0;
    for(int c = 0; t < tl && c < column; t += cl(token, t), c++);
    return substring(token, t);
  }

  /**
   * Indents the current line or text.
   * @param sb typed in string
   * @param shift shift key
   * @return indentation flag
   */
  boolean indent(final StringBuilder sb, final boolean shift) {
    // no selection, shift pressed: select current line
    if(!isSelected() && shift && size() != 0) selectLine();

    // check if something is selected
    if(isSelected()) {
      indent(shift);
      sb.setLength(0);
      return isSelected();
    }

    if(shift) {
      sb.setLength(0);
    } else {
      for(int p = pos - 1; p >= 0; p--) {
        final byte b = text[p];
        if(!ws(b)) return false;
        if(b == '\n') break;
      }
      sb.setLength(0);
      sb.append(string(opts.spaces()));
    }
    return false;
  }

  /**
   * Processes the enter key and checks for opening brackets.
   * @param sb typed in string
   */
  void enter(final StringBuilder sb) {
    // indent after opening bracket
    final boolean opening = pos > 0 && Syntax.OPENING.indexOf(text[pos - 1]) != -1;
    final boolean closing = pos < size() && Syntax.CLOSING.indexOf(text[pos]) != -1;

    final int ind = opts.indent();
    int indent = open(), move = 0;
    if(opening) {
      if(closing) {
        sb.repeat(' ', Math.max(0, indent + ind));
        move = indent + ind + 1;
        sb.append('\n');
      } else {
        indent += ind;
      }
    } else if(closing) {
      // unindent before closing bracket
      indent -= ind;
    }
    sb.repeat(' ', Math.max(0, indent));
    final int p = pos;
    add(sb, false);
    if(move != 0) pos(p + move);
  }

  /**
   * Processes and adds the specified string.
   * @param sb string to be added
   * @param selected states if the text was selected
   */
  void add(final StringBuilder sb, final boolean selected) {
    if(sb.isEmpty()) return;

    int move = 0;
    if(!selected && opts.get(GUIOptions.AUTO)) {
      final char ch = sb.charAt(0);
      final int next = pos + 1 < size() ? text[pos + 1] : 0;
      final int curr = pos < size() ? text[pos] : 0;
      final int prev = pos > 0 ? text[pos - 1] : 0;
      final int pprv = pos > 1 ? text[pos - 2] : 0;
      final int opening = Syntax.OPENING.indexOf(ch);
      if(opening != -1) {
        // adds a closing to an opening bracket
        if(Syntax.CLOSING.indexOf(curr) != -1 || curr == 0 || ws(curr) || curr == '<' ||
            curr == ',' || curr == ';') {
          sb.append(Syntax.CLOSING.charAt(opening));
          move = 1;
        }
      } else if(Syntax.CLOSING.indexOf(ch) != -1) {
        // closing bracket: ignore if it equals next character
        if(ch == curr) {
          sb.setLength(0);
          move = 1;
        }
        close();
      } else if(quote(ch)) {
        // quote: ignore if it equals next character, unless the next character opens a string
        if(ch == curr && !opens(next)) sb.setLength(0);
        // add second quote
        else if(!name(prev) && !opens(curr)) sb.append(ch);
        move = 1;
      } else if(ch == '>') {
        // closes an opening element
        closeElem(sb);
        move = 1;
      } else if(ch == ':') {
        // closes XQuery comments, unless they are already closed
        if(prev == '(' && (curr == ')' || SyntaxTree.comment(text, pos - 2) == -1)) {
          sb.append(':');
          if(curr != ')') sb.append(')');
          move = 1;
        }
      } else if(ch == '~') {
        // closes XQuery comments, unless they are already closed
        if(prev == ':' && pprv == '(') {
          if(SyntaxTree.comment(text, pos - 2) == -1) {
            sb.append(" :");
            if(curr != ')') sb.append(')');
          } else if(curr == ':') {
            sb.append(' ');
          }
          move = 1;
        }
      } else if(ch == '-') {
        // closes XML comments, unless they are already closed
        if(prev == '-' && pprv == '!' && pos > 2 && text[pos - 3] == '<' &&
            !closed("<!--", "-->")) {
          sb.append("  -->");
          move = 2;
        }
      } else if(ch == '?') {
        // closes XML processing instructions, unless they are already closed
        if(prev == '<' && !closed("<?", "?>")) {
          sb.append(" ?>");
          move = 1;
        }
      }
    }
    // the caret is placed relative to the insertion point
    final int p = pos;
    insert(sb.toString());
    if(move != 0) pos(p + move);
  }

  /**
   * Surrounds the selected text with the specified character and its counterpart.
   * @param ch typed character
   * @return {@code true} if the text has been surrounded
   */
  boolean surround(final char ch) {
    if(!isSelected() || !opts.get(GUIOptions.AUTO)) return false;
    final int opening = Syntax.OPENING.indexOf(ch);
    final int closing = opening != -1 ? Syntax.CLOSING.charAt(opening) :
      quote(ch) ? ch : 0;
    if(closing == 0) return false;

    final int s = selMin(), e = selMax();
    // a single selected bracket or quote is replaced
    if(e - s == 1 && delimiter(text[s])) return false;
    final boolean backward = start > end;
    insert(new TokenBuilder(e - s + 2).add(ch).add(text, s, e).add(closing).finish(), s, e);
    // reselect the surrounded text and preserve the direction of the selection
    select(backward ? e + 1 : s + 1, backward ? s + 1 : e + 1);
    return true;
  }

  /**
   * Indicates if the specified character is a bracket or quote.
   * @param ch character
   * @return result of check
   */
  private static boolean delimiter(final int ch) {
    return Syntax.OPENING.indexOf(ch) != -1 || Syntax.CLOSING.indexOf(ch) != -1 || quote(ch);
  }

  /**
   * Indicates if the specified character is a quote.
   * @param ch character
   * @return result of check
   */
  private static boolean quote(final int ch) {
    return ch == '"' || ch == '\'' || ch == '`';
  }

  /**
   * Indicates if a quote followed by the specified character opens a string.
   * @param next next character
   * @return result of check
   */
  private static boolean opens(final int next) {
    return name(next) || quote(next);
  }

  /**
   * Indicates if the specified byte is part of a name (non-ASCII bytes are always accepted).
   * @param b byte
   * @return result of check
   */
  private static boolean name(final int b) {
    return b < 0 || XMLToken.isNCChar(b);
  }

  /**
   * Indicates if the markup at the caret is closed before the next one is opened.
   * @param open opening delimiter
   * @param close closing delimiter
   * @return result of check
   */
  private boolean closed(final String open, final String close) {
    final int o = indexOf(text, token(open), pos), c = indexOf(text, token(close), pos);
    return c != -1 && (o == -1 || c < o);
  }

  /**
   * Closes a bracket and unindents leading whitespace.
   */
  private void close() {
    int p = pos - 1;
    for(; p >= 0; p--) {
      final byte b = text[p];
      if(b == '\n') break;
      if(!ws(b)) return;
    }
    if(++p >= pos) return;
    start = Math.max(pos - opts.indent(), p);
    end = Math.max(pos, p);
    if(start != end) delete();
  }

  /**
   * Tries to close an opening tag.
   * @param sb string builder
   */
  private void closeElem(final StringBuilder sb) {
    int s = pos - 1;
    while(s >= 0 && text[s] != '<') s--;
    final int n = s + 1;
    if(s < 0 || n >= pos || !XMLToken.isNCStartChar(cp(text, n))) return;
    int e = n;
    while(e < pos && !ws(text[e]) && text[e] != '/' && text[e] != '>') e++;

    int quote = 0;
    boolean slash = false;
    for(int q = e; q < pos; q++) {
      final int cp = text[q];
      if(quote != 0) {
        if(cp == quote) quote = 0;
      } else if(cp == '"' || cp == '\'') {
        quote = cp;
      } else if(cp == '>') {
        return;
      } else if(!ws(cp)) {
        slash = cp == '/';
      }
    }
    if(quote == 0 && !slash) sb.append("</").append(string(text, n, e - n)).append('>');
  }

  /**
   * Deletes the previous character or the current selection.
   */
  void deletePrev() {
    if(!isSelected()) {
      if(pos == 0) return;
      anchorSelection();
      final int curr = curr(), prev = prev();
      endSelection();

      if(opts.get(GUIOptions.AUTO)) {
        final int next = start + 1 < size() ? text[start + 1] : 0;
        if(curr == prev && quote(curr) && !opens(next)) {
          // remove closing quote, unless it opens a string
          start++;
        } else {
          // remove closing bracket
          final int open = Syntax.OPENING.indexOf(prev);
          if(open != -1 && Syntax.CLOSING.indexOf(curr) == open) start++;
        }
      }
    }
    deleteSelection();
  }

  /**
   * Deletes the current character or selection.
   * Assumes that the current position allows a deletion.
   */
  void delete() {
    if(!isSelected()) {
      if(pos == size()) return;
      start = pos;
      end = pos + cl(text, pos);
    }
    deleteSelection();
  }

  /**
   * Deletes the current selection.
   */
  private void deleteSelection() {
    final int s = selMin(), e = selMax(), ts = size();
    text(new ByteList(ts - e + s).add(text, 0, s).add(text, e, ts).finish());
    pos = s;
  }

  /**
   * Deletes lines.
   */
  void deleteLines() {
    extend();
    delete();
  }

  /**
   * Duplicates lines.
   */
  void duplLines() {
    final int p = pos, s = start, e = end;
    extend();
    final String selected = selected();
    if(selected.isEmpty()) return;

    final StringBuilder sb = new StringBuilder();
    if(end > 0 && text[end - 1] != '\n') sb.append('\n');
    pos = end;
    insert(sb.append(selected).toString());
    pos = p;
    start = s;
    end = e;
  }

  /**
   * Deletes the word or line that precedes or follows the cursor.
   * @param word word/line flag
   * @param next next/previous flag
   */
  void delete(final boolean word, final boolean next) {
    if(!isSelected()) {
      if(pos == (next ? size() : 0)) return;
      anchorSelection();
      if(next) {
        if(word) nextWord(true);
        else lineEnd(true);
      } else {
        if(word) prevWord(true);
        else lineStart(true);
      }
      checkSelection();
      // the caret was already placed at the beginning of the line: delete the line break
      if(!next && !isSelected()) prev();
    }
    delete();
  }

  // PRIVATE METHODS ==============================================================================

  /**
   * Replaces the specified text area with another string.
   * @param s start
   * @param e end
   * @param value new value
   */
  private void replace(final int s, final int e, final String value) {
    select(s, e);
    // an empty area is no selection: the next character must not be deleted
    if(isSelected()) delete();
    insert(value);
  }

  /**
   * Extends the current selection to the beginning of the first and the end of the last line.
   * @return if text is selected
   */
  private boolean extend() {
    if(!isSelected()) {
      selectLine();
      if(!isSelected()) return false;
    }

    final int s = selMin(), e = selMax();
    start = bol(s);
    end = Math.min(eol(e - 1) + 1, size());
    return true;
  }

  /**
   * Indents lines.
   * @param shift shift flag
   */
  private void indent(final boolean shift) {
    if(!extend()) return;

    final int s = start, e = end, ind = opts.indent();
    final byte[] spaces = opts.spaces();

    // build new text
    final TokenBuilder tb = new TokenBuilder();
    for(int p = s; p < e; p++) {
      if(p == 0 || text[p - 1] == '\n') {
        // find leading whitespace
        int i = 0;
        do {
          final int cp = text[p];
          if(cp == '\t') {
            i += ind;
          } else if(cp == ' ') {
            i++;
          } else {
            break;
          }
        } while(++p < e);

        // calculate indentation, add indentation and remaining spaces
        i = shift ? Math.max(0, i - ind) : i + ind;
        for(int c = 0; c < i / ind; c++) tb.add(spaces);
        tb.repeat(' ', i % ind);
      }
      if(p < e) tb.addByte(text[p]);
    }

    insert(tb.finish(), s, e);
    select(s, s + tb.size());
  }

  /**
   * Returns the indentation of the current line.
   * @return number of spaces to indent
   */
  private int open() {
    // adopt indentation from previous line
    final int ind = opts.indent();
    int indent = 0;
    for(int p = pos - 1; p >= 0; p--) {
      final byte b = text[p];
      if(b == '\n') break;
      if(b == '\t') {
        indent += ind;
      } else if(b == ' ') {
        indent++;
      } else {
        indent = 0;
      }
    }
    return indent;
  }

  // TEXT NAVIGATION AND SELECTION ================================================================

  /**
   * Returns the text size.
   * @return text size
   */
  int size() {
    return text.length;
  }

  /**
   * Returns the caret position.
   * @return caret position
   */
  int pos() {
    return pos;
  }

  /**
   * Sets the caret position and resets a selection.
   * @param p caret position
   */
  void pos(final int p) {
    pos = p;
    resetSelection();
  }

  /**
   * Resets the selection.
   */
  void resetSelection() {
    start = -1;
    end = -1;
  }

  /**
   * Places the caret at the specified position and starts a new selection.
   * @param p position
   */
  void selectFrom(final int p) {
    pos = p;
    anchorSelection();
  }

  /**
   * Places the caret at the specified position and extends the current selection.
   * @param p position
   */
  void selectTo(final int p) {
    pos = p;
    end = pos;
  }

  /**
   * Selects the whole text.
   */
  void selectAll() {
    select(0, size());
  }

  /**
   * Selects the specified area and places the caret at the end of the selection.
   * @param s start position
   * @param e end position
   */
  void select(final int s, final int e) {
    start = s;
    end = e;
    pos = e;
    checkSelection();
  }

  /**
   * Initializes the selection.
   * @param select select flag
   */
  void startSelection(final boolean select) {
    if(select) keepSelection(true);
    else resetSelection();
  }

  /**
   * Initializes a selection and preserves an existing one.
   * @param select select flag
   */
  private void keepSelection(final boolean select) {
    if(select && !isSelected()) anchorSelection();
  }

  /**
   * Finishes a text selection.
   */
  void endSelection() {
    end = pos;
    checkSelection();
  }

  /**
   * Checks the validity of the selection.
   */
  private void checkSelection() {
    if(start == end) resetSelection();
  }

  /**
   * Tests if text has been selected.
   * @return result of check
   */
  boolean isSelected() {
    return start != end;
  }

  /**
   * Returns the start position of a text selection.
   * @return position ({@code -1} if no text is selected)
   */
  int start() {
    return start;
  }

  /**
   * Returns the end position of a text selection.
   * @return position ({@code -1} if no text is selected)
   */
  int end() {
    return end;
  }

  /**
   * Returns the first offset of a text selection.
   * @return offset
   */
  private int selMin() {
    return Math.min(start, end);
  }

  /**
   * Returns the offset after a text selection.
   * @return offset
   */
  private int selMax() {
    return Math.max(start, end);
  }

  /**
   * Returns the selected string.
   * @return string
   */
  String selected() {
    return selected(selMin(), selMax());
  }

  /**
   * Returns the string in the specified range without invalid characters.
   * @param s start position
   * @param e end position
   * @return string
   */
  private String selected(final int s, final int e) {
    final TokenBuilder tb = new TokenBuilder(e - s);
    for(int p = s; p < e; p += cl(text, p)) {
      final int cp = cp(text, p);
      if(cp >= ' ' && cp < TokenBuilder.PRIVATE_START || cp == 0x0A || cp == 0x09 ||
         cp > TokenBuilder.PRIVATE_END) tb.add(cp);
    }
    return tb.toString();
  }

  /**
   * Selects the word at the cursor position.
   */
  void selectWord() {
    final boolean ch = FTToken.lod(curr());
    while(pos() > 0) {
      final int cp = back(true);
      if(cp == '\n' || ch != FTToken.lod(cp)) {
        forward(true);
        break;
      }
    }
    anchorSelection();
    while(pos() < size()) {
      final int cp = curr();
      if(cp == '\n' || ch != FTToken.lod(cp)) break;
      forward(true);
    }
    endSelection();
  }

  /**
   * Selects the line at the cursor position.
   */
  void selectLine() {
    startOfLine(false);
    anchorSelection();
    forwardTo(Integer.MAX_VALUE, true);
    next();
    endSelection();
  }

  /**
   * Returns the current character, or the newline character if the position is out of bounds.
   * @return current character, or newline
   */
  private int curr() {
    return pos < 0 || pos >= size() ? '\n' : cp(text, pos);
  }

  /**
   * Returns the current character and moves to the next character.
   * @return current character
   */
  private int next() {
    final int c = curr();
    if(pos < size()) pos += cl(text, pos);
    return c;
  }

  /**
   * Anchors a new text selection at the current position.
   */
  private void anchorSelection() {
    start = pos;
    end = pos;
  }

  // MULTIPLE CARETS ==============================================================================

  /**
   * Indicates if secondary carets exist.
   * @return result of check
   */
  boolean multiple() {
    return !carets.isEmpty();
  }

  /**
   * Returns the secondary carets, sorted by their position.
   * @return carets
   */
  Caret[] carets() {
    if(carets.isEmpty()) return NO_CARETS;
    final Caret[] array = carets.toArray(Caret[]::new);
    Arrays.sort(array, Comparator.comparingInt(Caret::min));
    return array;
  }

  /**
   * Removes all secondary carets.
   */
  void singleCaret() {
    carets.clear();
  }

  /**
   * Adds a caret at the specified position, or removes a secondary caret placed there.
   * @param p position
   */
  void addCaret(final int p) {
    if(carets.removeIf(c -> c.pos() == p)) return;
    carets.add(caret());
    selectFrom(p);
    normalize();
  }

  /**
   * Adds a caret in the row above or below, or removes the primary caret if a caret exists there.
   * @param p position in the adjacent row
   */
  void cloneCaret(final int p) {
    if(p == pos) return;
    final Caret c = new Caret(p, -1, -1);
    if(carets.remove(c)) {
      caret(c);
    } else {
      carets.add(caret());
      pos(p);
      normalize();
    }
  }

  /**
   * Indicates if the primary caret or a secondary caret has a text selection.
   * @return result of check
   */
  boolean anySelected() {
    return isSelected() || carets.stream().anyMatch(c -> c.start() != -1);
  }

  /**
   * Returns the selected text of all carets, separated by newlines.
   * @return string
   */
  String selectedAll() {
    if(carets.isEmpty()) return selected();
    final ArrayList<Caret> list = new ArrayList<>(carets);
    list.add(caret());
    list.sort(Comparator.comparingInt(Caret::min));
    final StringList strings = new StringList();
    for(final Caret c : list) strings.add(c.start() != -1 ? selected(c.min(), c.max()) : "");
    return String.join("\n", strings);
  }

  /**
   * Inserts a string at all carets, or one line per caret if the numbers match.
   * @param string string
   */
  void paste(final String string) {
    final String[] strings = multiple() ? string.split("\n", -1) : new String[0];
    final int[] s = { strings.length };
    final boolean spread = s[0] == carets.size() + 1;
    forEach(() -> {
      if(isSelected()) delete();
      insert(spread ? strings[--s[0]] : string);
    });
  }

  /**
   * Selects the word at the caret, or adds a caret for the next occurrence of the selected text.
   */
  void nextOccurrence() {
    if(!isSelected()) {
      selectWord();
      return;
    }
    final int s = selMin(), e = selMax(), sl = e - s;
    final byte[] sel = substring(text, s, e);
    boolean wrapped = false;
    for(int p = e;;) {
      int f = indexOf(text, sel, p);
      if(f == -1 && !wrapped) {
        wrapped = true;
        f = indexOf(text, sel, 0);
      }
      // stop if all occurrences have been visited
      if(f == -1 || wrapped && f >= s) return;
      final Caret c = new Caret(f + sl, f, f + sl);
      if(!c.overlaps(caret()) && carets.stream().noneMatch(c::overlaps)) {
        carets.add(caret());
        caret(c);
        return;
      }
      p = f + 1;
    }
  }

  /**
   * Removes the caret that was added last.
   */
  void prevOccurrence() {
    if(!carets.isEmpty()) caret(carets.removeLast());
  }

  /**
   * Adds carets for all occurrences of the selected text or the word at the caret.
   */
  void allOccurrences() {
    if(!isSelected()) selectWord();
    if(!isSelected()) return;

    final int s = selMin(), e = selMax(), sl = e - s;
    final byte[] sel = substring(text, s, e);
    carets.clear();
    for(int f = indexOf(text, sel, 0); f != -1; f = indexOf(text, sel, f + sl)) {
      if(f != s) carets.add(new Caret(f + sl, f, f + sl));
    }
    normalize();
  }

  /**
   * Runs an operation for each caret, starting with the last one in the text.
   * @param op operation
   */
  void forEach(final Runnable op) {
    if(carets.isEmpty()) {
      op.run();
      return;
    }
    // the primary caret is the last entry
    final ArrayList<Caret> list = new ArrayList<>(carets);
    list.add(caret());
    carets.clear();

    final int cs = list.size();
    final int[] order = Array.createOrder(cs,
        (c1, c2) -> list.get(c2).min() - list.get(c1).min());
    boolean rowEnd = false;
    for(int o = 0; o < cs; o++) {
      final int c = order[o];
      final int min = list.get(c).min();
      caret(list.get(c));
      final byte[] old = text;
      op.run();
      if(c == cs - 1) rowEnd = atRowEnd();
      final int m = Arrays.mismatch(old, text);
      if(m != -1) {
        // edited range: unchanged prefix of length p, unchanged suffix of length n
        final int ol = old.length, tl = text.length, l = Math.min(ol, tl);
        int n = 0;
        while(n < l && old[ol - 1 - n] == text[tl - 1 - n]) n++;
        // repeated text: choose the edit position next to the caret
        final int p = m + n < l ? m : Math.max(l - n, Math.min(m, Math.min(min, caret().min())));
        n = Math.min(n, l - p);
        // carets inside the edited text are moved to its boundaries
        for(int i = o + 1; i < cs && list.get(order[i]).max() > p; i++) {
          list.set(order[i], list.get(order[i]).limit(p));
        }
        for(int i = o - 1; i >= 0 && list.get(order[i]).max() > n; i--) {
          list.set(order[i], list.get(order[i]).limit(n));
        }
      }
      // processed carets are stored as distances from the text end
      list.set(c, caret().mirror(text.length));
    }
    for(int o = 0; o < cs; o++) list.set(o, list.get(o).mirror(text.length));
    caret(list.removeLast());
    atRowEnd(rowEnd);
    carets.addAll(list);
    normalize();
  }

  /**
   * Returns the primary caret.
   * @return caret
   */
  private Caret caret() {
    return new Caret(pos, start, end);
  }

  /**
   * Assigns the primary caret.
   * @param c caret
   */
  private void caret(final Caret c) {
    pos = c.pos();
    start = c.start();
    end = c.end();
  }

  /**
   * Replaces all carets with a column selection; the last caret becomes the primary one.
   * @param starts start positions of the selections
   * @param ends end positions of the selections
   */
  void columns(final IntList starts, final IntList ends) {
    carets.clear();
    final int cs = starts.size();
    for(int c = 0; c < cs; c++) carets.add(new Caret(ends.get(c), starts.get(c), ends.get(c)));
    caret(carets.removeLast());
    normalize();
  }

  /**
   * Removes secondary carets whose lines are touched by the primary caret or by later ones.
   */
  void caretPerLine() {
    normalize((c1, c2) -> bol(c1.min()) <= eol(c2.max()) && bol(c2.min()) <= eol(c1.max()));
  }

  /**
   * Runs a line operation for each caret, keeping one caret per line.
   * @param op operation
   */
  void forEachLine(final Runnable op) {
    caretPerLine();
    forEach(op);
  }

  /**
   * Returns the start of the line that contains the specified position.
   * @param p position
   * @return line start
   */
  int bol(final int p) {
    return bol(text, p);
  }

  /**
   * Returns the end of the line that contains the specified position.
   * @param p position
   * @return line end
   */
  private int eol(final int p) {
    return eol(text, p);
  }

  /**
   * Returns the start of the line that contains the specified position.
   * @param text text
   * @param p position
   * @return line start
   */
  static int bol(final byte[] text, final int p) {
    int s = p;
    while(s > 0 && text[s - 1] != '\n') s--;
    return s;
  }

  /**
   * Returns the end of the line that contains the specified position.
   * @param text text
   * @param p position
   * @return line end
   */
  static int eol(final byte[] text, final int p) {
    int e = p;
    while(e < text.length && text[e] != '\n') e++;
    return e;
  }

  /**
   * Removes secondary carets that overlap with the primary caret or with later ones.
   */
  private void normalize() {
    normalize(Caret::overlaps);
  }

  /**
   * Removes secondary carets that collide with the primary caret or with later ones.
   * @param collides collision check
   */
  private void normalize(final BiPredicate<Caret, Caret> collides) {
    final Caret primary = caret();
    for(int c = carets.size() - 1; c >= 0; c--) {
      final Caret caret = carets.get(c);
      boolean coll = collides.test(caret, primary);
      for(int d = c + 1; !coll && d < carets.size(); d++) {
        coll = collides.test(caret, carets.get(d));
      }
      if(coll) carets.remove(c);
    }
  }

  // LINES AND SELECTIONS =========================================================================

  /**
   * Joins the selected lines, or the line with the caret and the next one.
   * @return {@code true} if text has changed
   */
  boolean joinLines() {
    final int s = caret().min(), e = linesEnd(), ls = bol(s), first = eol(s);
    if(first == size()) return false;
    final int le = eol(Math.max(e, first + 1));

    // the lines are separated by single spaces; leading and trailing whitespace is removed
    final ByteList bl = new ByteList();
    int join = 0;
    for(int p = ls;; p++) {
      final int lineEnd = eol(p);
      int a = p, b = lineEnd;
      if(p != ls) while(a < b && ws(text[a])) a++;
      if(lineEnd < le) while(b > a && ws(text[b - 1])) b--;
      if(a < b) {
        if(!bl.isEmpty()) bl.add(' ');
        bl.add(text, a, b);
      }
      if(p == ls) join = bl.size();
      if(lineEnd == le) break;
      p = lineEnd;
    }
    return replaceLines(ls, le, bl.finish(), ls + join);
  }

  /**
   * Returns the end of the selected lines; a line that is only touched by the end of the
   * selection is excluded.
   * @return end of the selection, or the caret position
   */
  private int linesEnd() {
    if(!isSelected()) return pos;
    final int e = selMax();
    return text[e - 1] == '\n' ? e - 1 : e;
  }

  /**
   * Replaces lines; selected lines are reselected, otherwise the caret is placed.
   * @param ls start of the first line
   * @param le end of the last line
   * @param list new lines
   * @param caret caret position (ignored if text is selected)
   * @return {@code true} if text has changed
   */
  private boolean replaceLines(final int ls, final int le, final byte[] list, final int caret) {
    final boolean sel = isSelected(), changed = insert(list, ls, le);
    if(sel) select(ls, ls + list.length);
    else pos(caret);
    return changed;
  }

  /**
   * Splits the selected lines, or the line with the caret, if they exceed the line margin.
   * @param syntax syntax highlighter
   * @return {@code true} if text has changed
   */
  boolean splitLines(final Syntax syntax) {
    final int ls = bol(caret().min()), le = eol(linesEnd());
    final int margin = Math.max(1, opts.get(GUIOptions.MARGIN));

    // lines are only split at whitespace in code: strings and comments are preserved
    final boolean[] breaks = new boolean[le - ls];
    syntax.reset();
    for(int p = 0; p < le; p += cl(text, p)) {
      syntax.color(text, p, p + cl(text, p));
      if(p >= ls && ws(text[p]) && text[p] != '\n') breaks[p - ls] = syntax.code();
    }

    // words are added to a line as long as they fit; continued lines adopt the indentation
    final ByteList bl = new ByteList();
    for(int p = ls;; p++) {
      final int lineEnd = eol(p);
      int w = p;
      while(w < lineEnd && ws(text[w])) w++;
      final byte[] indent = Arrays.copyOfRange(text, p, w);
      bl.add(indent);
      final int ic = columns(p, w);
      int col = ic;
      for(boolean first = true; w < lineEnd; first = false) {
        // whitespace before the word, word up to the next breakable whitespace
        int ws = w;
        while(!first && breaks[ws - 1 - ls]) ws--;
        int we = w;
        while(we < lineEnd && !breaks[we - ls]) we++;
        final int width = columns(ws, we);
        if(!first && col + width > margin) {
          bl.add('\n').add(indent);
          col = ic + columns(w, we);
        } else {
          bl.add(text, ws, w);
          col += width;
        }
        bl.add(text, w, we);
        w = we;
        while(w < lineEnd && breaks[w - ls]) w++;
        // trailing whitespace is preserved
        if(w == lineEnd) bl.add(text, we, lineEnd);
      }
      if(lineEnd == le) break;
      bl.add('\n');
      p = lineEnd;
    }
    final byte[] split = bl.finish();
    return replaceLines(ls, le, split, ls + split.length);
  }

  /**
   * Returns the number of columns of the specified text range.
   * @param s start position
   * @param e end position
   * @return columns
   */
  private int columns(final int s, final int e) {
    final int indent = opts.indent();
    int cols = 0;
    for(int p = s; p < e; p += cl(text, p)) cols += text[p] == '\t' ? indent : 1;
    return cols;
  }

  /**
   * Returns the number of columns a line is indented by.
   * @param p start of the line
   * @return columns, or {@code -1} if the line is empty
   */
  private int indentation(final int p) {
    int w = p;
    final int tl = text.length;
    while(w < tl && ws(text[w]) && text[w] != '\n') w++;
    return w == tl || text[w] == '\n' ? -1 : columns(p, w);
  }

  /**
   * Returns the number of columns of the indentation guides of a line; empty lines adopt the
   * smaller indentation of the surrounding lines.
   * @param p start of the line
   * @return columns
   */
  int guides(final int p) {
    final int indent = indentation(p);
    if(indent != -1) return indent;
    int prev = -1, next = -1;
    for(int l = p, n = 0; prev == -1 && l > 0 && n < 100; n++) prev = indentation(l = bol(l - 1));
    for(int l = eol(p), n = 0; next == -1 && l < size() && n < 100; n++) {
      next = indentation(++l);
      l = eol(l);
    }
    return Math.max(0, Math.min(prev, next));
  }

  /**
   * Returns the name, bracket or expression that encloses the selection or the caret.
   * @param syntax syntax highlighter
   * @return start and end of the enclosing range, or {@code null} if the whole text is selected
   */
  int[] enclosing(final Syntax syntax) {
    final Caret c = caret();
    final int s = c.min(), e = c.max(), tl = size();
    if(s == 0 && e == tl) return null;

    // name at the caret, or extended name of a selected name
    boolean name = true;
    for(int p = s; p < e && name; p++) name = nameChar(text[p]);
    if(name) {
      int ns = s, ne = e;
      while(ns > 0 && nameChar(text[ns - 1])) ns--;
      while(ne < tl && nameChar(text[ne])) ne++;
      if(ns < s || ne > e) return new int[] { ns, ne };
    }

    // the smaller range is chosen
    final XQueryCode code = syntax.xquery(text);
    final int[] brackets = brackets(syntax, s, e);
    final int[] expr = code != null ? code.enclosing(s, e) : null;
    return expr != null && expr[1] - expr[0] < brackets[1] - brackets[0] ? expr : brackets;
  }

  /**
   * Returns the brackets that enclose a range, their contents, or the whole text.
   * @param syntax syntax highlighter
   * @param s start of the range
   * @param e end of the range
   * @return start and end of the enclosing range
   */
  private int[] brackets(final Syntax syntax, final int s, final int e) {
    // the innermost pair is closed first
    syntax.reset();
    final IntList positions = new IntList();
    final int tl = size();
    for(int p = 0; p < tl; p += cl(text, p)) {
      syntax.color(text, p, p + cl(text, p));
      if(!syntax.code()) continue;
      final int cp = cp(text, p), closing = Syntax.CLOSING.indexOf(cp);
      if(Syntax.OPENING.indexOf(cp) != -1) {
        positions.add(p);
      } else if(closing != -1 && !positions.isEmpty() &&
          Syntax.OPENING.indexOf(cp(text, positions.peek())) == closing) {
        final int o = positions.pop();
        if(o > s || p + 1 < e) continue;
        // contents without surrounding whitespace, then contents with brackets
        int is = o + 1, ie = p;
        while(is < ie && ws(text[is])) is++;
        while(ie > is && ws(text[ie - 1])) ie--;
        if(is < ie && encloses(is, ie, s, e)) return new int[] { is, ie };
        if(encloses(o, p + 1, s, e)) return new int[] { o, p + 1 };
      }
    }
    return new int[] { 0, tl };
  }

  /**
   * Expands the selection to the enclosing name, bracket or expression.
   * @param syntax syntax highlighter
   */
  void expandSelection(final Syntax syntax) {
    singleCaret();
    final int[] range = enclosing(syntax);
    if(range == null) return;
    if(!expanded()) expanded.reset();
    final boolean sel = isSelected();
    expanded.add(sel ? start : pos).add(sel ? end : pos);
    select(range[0], range[1]);
    expansion = range;
  }

  /**
   * Restores the selection that was replaced by the last expansion.
   */
  void shrinkSelection() {
    if(!expanded() || expanded.isEmpty()) return;
    final int e = expanded.pop(), s = expanded.pop();
    if(s == e) {
      pos(s);
      expansion = null;
    } else {
      select(s, e);
      expansion = new int[] { selMin(), selMax() };
    }
  }

  /**
   * Indicates if the current selection results from an expansion.
   * @return result of check
   */
  private boolean expanded() {
    return expansion != null && isSelected() && !multiple() && selMin() == expansion[0] &&
      selMax() == expansion[1];
  }

  /**
   * Checks if a range encloses and exceeds another one.
   * @param os start of the outer range
   * @param oe end of the outer range
   * @param s start of the inner range
   * @param e end of the inner range
   * @return result of check
   */
  private static boolean encloses(final int os, final int oe, final int s, final int e) {
    return os <= s && e <= oe && (os < s || e < oe);
  }

  // BOOKMARKS ====================================================================================

  /**
   * Removes the bookmark and the remark of the line with the caret, or adds a bookmark.
   */
  void toggleBookmark() {
    final int b = bol(pos);
    final boolean remark = hasRemarks() && remarks.remove(b) != null;
    if(bookmarks.remove(b) == null && !remark) bookmarks.put(b, "");
  }

  /**
   * Returns the start of the next or previous line with a bookmark or a remark.
   * @param next next/previous flag
   * @return position, or {@code -1} if no such line exists
   */
  int bookmark(final boolean next) {
    final TreeSet<Integer> starts = new TreeSet<>(bookmarks.keySet());
    if(hasRemarks()) starts.addAll(remarks.keySet());
    if(starts.isEmpty()) return -1;
    final int b = bol(pos);
    final Integer s = next ? starts.higher(b) : starts.lower(b);
    return s != null ? s : next ? starts.first() : starts.last();
  }

  /**
   * Indicates if the specified line is bookmarked.
   * @param p start of the line
   * @return result of check
   */
  boolean bookmarked(final int p) {
    return bookmarks.containsKey(p);
  }

  /**
   * Adjusts marked lines to a text change; the marks of replaced lines are dropped if the number of
   * lines changes.
   * @param <T> type of marks
   * @param marks marks, indexed by the start positions of their lines
   * @param old old text
   * @param txt new text
   */
  private static <T> void adjust(final TreeMap<Integer, T> marks, final byte[] old,
      final byte[] txt) {
    if(marks.isEmpty() || eq(old, txt)) return;
    final int ol = old.length, tl = txt.length, mis = Arrays.mismatch(old, txt);
    int suf = 0;
    while(suf < ol - mis && suf < tl - mis && old[ol - 1 - suf] == txt[tl - 1 - suf]) suf++;

    // inserted or deleted text starts with the preceding characters of the line: include them
    final int bol = bol(old, mis), d = tl - ol, l = Math.abs(d);
    final byte[] longer = d > 0 ? txt : old;
    final boolean line = mis < Math.min(ol, tl) && suf == Math.min(ol, tl) - mis &&
        Arrays.equals(longer, bol, mis, longer, bol + l, mis + l);
    final int pre = line ? bol : mis, tail = ol - suf - (mis - pre);
    // a line break that is inserted at the start of a line moves the line down
    final boolean down = tail == pre && d > 0 && txt[pre + d - 1] == '\n';

    // number of lines is the same: several lines may have been edited at once
    final boolean same = newlines(old, pre, tail) == newlines(txt, pre, tail + d);

    final TreeMap<Integer, T> map = new TreeMap<>(marks);
    marks.clear();
    int op = pre, tp = pre;
    for(final Map.Entry<Integer, T> entry : map.entrySet()) {
      final int b = entry.getKey();
      final T mark = entry.getValue();
      if(b <= pre || b >= tail) {
        final int p = b >= tail && (b > pre || down) ? b + d : b, s = bol(txt, p);
        // joined lines: the first mark is kept
        if(p == s) marks.put(s, mark);
        else marks.putIfAbsent(s, mark);
      } else if(same) {
        while(op < b) {
          if(old[op++] == '\n') while(txt[tp++] != '\n');
        }
        marks.put(tp, mark);
      }
    }
  }

  /**
   * Counts newlines.
   * @param text text
   * @param s start offset
   * @param e end offset
   * @return number of newlines
   */
  private static int newlines(final byte[] text, final int s, final int e) {
    int n = 0;
    for(int p = s; p < e; p++) {
      if(text[p] == '\n') n++;
    }
    return n;
  }

  // BREAKPOINTS ==================================================================================

  /**
   * Adds or removes the breakpoint of a line.
   * @param p position
   */
  void toggleBreakpoint(final int p) {
    final int b = bol(p);
    if(breakpoints.remove(b) == null) breakpoints.put(b, new Breakpoint(""));
  }

  /**
   * Enables or disables the breakpoint of a line.
   * @param p start of the line
   */
  void disableBreakpoint(final int p) {
    breakpoints.computeIfPresent(p, (k, bp) -> bp.enable(!bp.enabled()));
  }

  /**
   * Returns the breakpoint of a line.
   * @param p start of the line
   * @return breakpoint (can be {@code null})
   */
  Breakpoint breakpoint(final int p) {
    return breakpoints.get(p);
  }

  /**
   * Assigns the breakpoint of a line, or removes it if it has no properties.
   * @param p start of the line
   * @param breakpoint breakpoint
   */
  void breakpoint(final int p, final Breakpoint breakpoint) {
    if(breakpoint.plain()) breakpoints.remove(p);
    else breakpoints.put(p, breakpoint);
  }

  /**
   * Indicates if a debugged query can be stopped at the breakpoint of a line.
   * @param p start of the line
   * @return result of check
   */
  boolean reachable(final int p) {
    return stopLines == null || stopLines.ceiling(trackedLine(p)) != null;
  }

  /**
   * Moves enabled breakpoints to the next lines at which a debugged query can be stopped.
   * @param list line numbers of the debugged text (can be {@code null})
   */
  public void moveBreakpoints(final TreeSet<Integer> list) {
    stopLines = list;
    if(list != null) new TreeMap<>(breakpoints).forEach((b, breakpoint) -> {
      // lines that do not exist in the debugged text are skipped
      final Integer line = breakpoint.enabled() && sourceLines.containsKey(b) ?
        list.ceiling(sourceLines.get(b)) : null;
      final int p = line != null ? lineStart(line) : -1;
      // different breakpoints of the same line are both kept
      if(p != -1 && breakpoint.equals(breakpoints.getOrDefault(p, breakpoint)))
        breakpoints.put(p, breakpoints.remove(b));
    });
  }

  /**
   * Returns the breakpoints in another version of the text.
   * @param txt text
   * @return line numbers in ascending order and breakpoints
   */
  public Map<Integer, Breakpoint> breakpoints(final byte[] txt) {
    final TreeMap<Integer, Breakpoint> marks = new TreeMap<>(breakpoints), map = new TreeMap<>();
    adjust(marks, text, txt);
    marks.forEach((m, breakpoint) -> map.put(newlines(txt, 0, m) + 1, breakpoint));
    return map;
  }

  /**
   * Assigns breakpoints.
   * @param map line numbers and breakpoints
   */
  void breakpoints(final Map<Integer, Breakpoint> map) {
    breakpoints.clear();
    final int tl = text.length;
    for(int p = 0, line = 1; p <= tl; line++) {
      final Breakpoint breakpoint = map.get(line);
      if(breakpoint != null) breakpoints.put(p, breakpoint);
      p = eol(p) + 1;
    }
  }

  /**
   * Tracks the lines of a debugged text.
   * @param txt debugged text (can be {@code null})
   */
  public void track(final byte[] txt) {
    if(eq(txt, source)) return;
    source = txt;
    stopLines = null;
    stop = null;
    stopStart = -1;
    trackLines(source, text);
  }

  /**
   * Adjusts the lines of the debugged text to a text change.
   * @param old old text
   * @param txt new text
   */
  private void trackLines(final byte[] old, final byte[] txt) {
    if(old == source || eq(txt, source)) {
      sourceLines.clear();
      for(int p = 0, line = 1; source != null && p <= source.length; line++) {
        sourceLines.put(p, line);
        p = eol(source, p) + 1;
      }
      adjust(sourceLines, source, txt);
    } else {
      adjust(sourceLines, old, txt);
    }
  }

  /**
   * Returns the line of the debugged text that corresponds to a line of the current text.
   * @param p position
   * @return line number
   */
  public int trackedLine(final int p) {
    final int b = bol(p);
    final Integer line = sourceLines.get(b);
    if(line != null) return line;
    // new line: choose the one that follows the previous line
    final Map.Entry<Integer, Integer> previous = sourceLines.lowerEntry(b);
    return previous != null ? previous.getValue() + 1 : 1;
  }

  /**
   * Returns the breakpoints in the debugged text.
   * @return line numbers in ascending order and breakpoints
   */
  public Map<Integer, Breakpoint> trackedBreakpoints() {
    final TreeMap<Integer, Breakpoint> map = new TreeMap<>();
    breakpoints.forEach((b, breakpoint) -> map.merge(trackedLine(b), breakpoint,
        Breakpoint::merge));
    return map;
  }

  /**
   * Assigns the expression at which a query is stopped.
   * @param range start and end in the debugged text (can be {@code null})
   * @param call range belongs to a caller of the current function
   * @return position of the expression or its line, or {@code -1} if the line does not exist
   */
  int stop(final int[] range, final boolean call) {
    stop = range;
    stopStart = stopStart();
    caller = call;
    final int[] current = stop();
    return current != null ? current[0] : stopStart;
  }

  /**
   * Returns the start position of the line in which a query is stopped.
   * @return position, or {@code -1} if the line does not exist
   */
  private int stopStart() {
    return stop != null ? lineStart(newlines(source, 0, stop[0]) + 1) : -1;
  }

  /**
   * Returns the start position of a line of the debugged text.
   * @param line line number
   * @return position, or {@code -1} if the line does not exist
   */
  private int lineStart(final int line) {
    for(final Map.Entry<Integer, Integer> entry : sourceLines.entrySet()) {
      if(entry.getValue() == line) return entry.getKey();
    }
    return -1;
  }

  /**
   * Returns the current range of the expression at which a query is stopped.
   * @return start and end, or {@code null} if the expression was changed
   */
  int[] stop() {
    if(stopStart == -1) return null;
    final int bol = stopStart, eol = eol(bol), s = stop[0], e = stop[1], l = e - s;
    // the line may have been indented, or edited before or after the expression
    for(final int p : new int[] {
      skipWs(text, bol) + s - skipWs(source, bol(source, s)),
      eol + s - eol(source, s)
    }) {
      if(p >= bol && p < eol && p + l <= text.length &&
          Arrays.equals(source, s, e, text, p, p + l) &&
          inName(source, s) == inName(text, p) && inName(source, e) == inName(text, p + l))
        return new int[] { p, p + l };
    }
    return null;
  }

  /**
   * Indicates if a position is located inside a name or number.
   * @param text text
   * @param p position
   * @return result of check
   */
  private static boolean inName(final byte[] text, final int p) {
    return p > 0 && p < text.length && nameChar(text[p - 1]) && nameChar(text[p]);
  }

  /**
   * Indicates if the stop belongs to a caller of the current function.
   * @return result of check
   */
  boolean caller() {
    return caller;
  }

  /**
   * Indicates if a query is stopped in the specified line.
   * @param p start position of the line
   * @return result of check
   */
  boolean stopped(final int p) {
    return !caller && stopStart == p;
  }

  // REMARKS ======================================================================================

  /**
   * Assigns remarks to the lines of the current text; they are hidden if the text is changed.
   * @param list remarks, indexed by line numbers
   */
  void remarks(final Map<Integer, Remark> list) {
    remarks = new HashMap<>();
    remarked = text;
    final int tl = text.length, max = list.isEmpty() ? 0 : Collections.max(list.keySet());
    for(int t = 0, line = 1; line <= max && t <= tl; line++) {
      final Remark remark = list.get(line);
      if(remark != null) remarks.put(t, remark);
      t = eol(t) + 1;
    }
  }

  /**
   * Checks if the current text has remarks.
   * @return result of check
   */
  private boolean hasRemarks() {
    return remarked == text && !remarks.isEmpty();
  }

  /**
   * Checks if the current text has errors or remarks.
   * @return result of check
   */
  boolean hasMessages() {
    return hasRemarks() || !errors().isEmpty();
  }

  /**
   * Returns the error messages and the remark for a line.
   * @param p start of the line
   * @return remark (can be {@code null})
   */
  Remark remark(final int p) {
    final Remark message = erroneous == text ? messages.get(p) : null;
    final Remark remark = remarked == text ? remarks.get(p) : null;
    return message == null ? remark : remark == null ? message : message.merge(remark);
  }

  // ERROR HIGHLIGHTING ===========================================================================

  /**
   * Sets the errors.
   * @param s start position ({@code -1} for no error)
   * @param list all syntax or static errors in ascending order
   */
  void error(final int s, final List<CodeError> list) {
    error = s;
    errors = list;
    erroneous = text;
    messages = new HashMap<>();
    for(final CodeError err : list) messages.merge(bol(err.start()), new Remark(null,
      Text.LI + err.message(), Severity.ERROR), Remark::merge);
  }

  /**
   * Returns the error position.
   * @return position ({@code -1} if there is no error)
   */
  int error() {
    return erroneous == text ? error : -1;
  }

  /**
   * Returns all syntax or static errors of the current text.
   * @return errors in ascending order
   */
  List<CodeError> errors() {
    return erroneous == text ? errors : List.of();
  }

  /**
   * Returns the correction of the error at the caret.
   * @return edit (can be {@code null})
   */
  Edit fix() {
    for(final CodeError err : errors()) {
      if(err.fix() != null && pos >= err.start() && pos <= err.end())
        return new Edit(err.start(), err.end(), token(err.fix()));
    }
    return null;
  }

  /**
   * Returns the message of the error that starts at the caret.
   * @return message (can be {@code null})
   */
  String errorMessage() {
    for(final CodeError err : errors()) {
      if(err.start() == pos) return err.message();
    }
    return null;
  }

  /**
   * Returns the position of the next or previous error, starting from the caret.
   * @param next next/previous flag
   * @param wrap continue at the other end if the caret is placed on the last/first error
   * @return position ({@code -1} if there is no error)
   */
  int error(final boolean next, final boolean wrap) {
    final TreeSet<Integer> starts = new TreeSet<>();
    for(final CodeError err : errors()) starts.add(err.start());
    // errors of other languages have no description
    if(starts.isEmpty() && error() != -1) starts.add(error);
    final NavigableSet<Integer> set = next ? starts : starts.descendingSet();
    if(set.isEmpty() || !wrap && pos == set.last()) return -1;
    final Integer higher = set.higher(pos);
    return higher != null ? higher : set.first();
  }

  // SEARCH HIGHLIGHTING ==========================================================================

  /**
   * Selects a search string.
   * @param dir search direction
   * @param select select hit
   * @return new cursor position, or {@code -1}
   */
  int jump(final SearchDir dir, final boolean select) {
    final int hit = search.jump(dir, select);
    if(hit == -1) {
      if(select) resetSelection();
      return -1;
    }
    final int p = search.start(hit);
    if(select) {
      start = search.end(hit);
      end = p;
    }
    pos = p;
    return p;
  }
}
