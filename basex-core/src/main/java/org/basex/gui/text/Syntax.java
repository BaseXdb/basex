package org.basex.gui.text;

import static org.basex.util.Token.*;

import java.awt.*;
import java.util.*;
import java.util.function.*;

import org.basex.io.*;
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
   * @param type syntax-specific type of the line (XQuery: type of its FLWOR clause)
   * @param separates separators of the line separate the operands of the enclosing list
   * @param branches additional levels of the branches of an enclosing expression
   *   ({@code -1}: none)
   */
  record Indent(int extra, int reference, int type, boolean separates, int branches) {
    /** Line that is not indented. */
    static final Indent NONE = new Indent(0, 0, 0, true, -1);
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
    state[MODE] = initialMode();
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
  final Color color(final byte[] text, final int pos, final int end) {
    erroneous = false;
    // stateless highlighter: everything is code
    if(state.length == 0) return plain;

    final int mode = before(text, pos);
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
    modeBefore = mode;
    modeAfter = state[MODE];
    return color;
  }

  /**
   * Returns the context before a character, including scans starting mid-document.
   * @param text text
   * @param pos position
   * @return mode
   */
  @SuppressWarnings("unused")
  int before(final byte[] text, final int pos) {
    return state[MODE];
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
   * Indicates if the last processed character is code, using the inner side of a bracket.
   * @param ch character
   * @return result of check
   */
  final boolean codeCharacter(final int ch) {
    return OPENING.indexOf(ch) != -1 ? codeAfter() :
      CLOSING.indexOf(ch) != -1 ? codeBefore() : code();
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
    final int sl = state.length, nl = ns.length, st[] = Arrays.copyOf(state, sl + nl + 1);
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

  /**
   * Prepares context for a navigation or selection command.
   * @param text current text
   * @return syntax, or {@code null} if analysis is unavailable
   */
  @SuppressWarnings("unused")
  Syntax navigation(final byte[] text) {
    return this;
  }

  /**
   * Checks if a range has known lexical context.
   * @param start start
   * @param end end
   * @return result
   */
  @SuppressWarnings("unused")
  boolean known(final int start, final int end) {
    return true;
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
    if(startsWith(text, pos, delim)) close(delim.length() - 1);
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
    if(sp == 0) return initialMode();
    state[SP] = sp - 1;
    return state[STACK + (sp - 1 >> 2)] >> ((sp - 1 & 3) << 3) & 0xFF;
  }

  // OVERRIDABLE METHODS ==========================================================================

  /**
   * Returns the mode a document starts with.
   * @return mode
   */
  int initialMode() {
    return 0;
  }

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
   * Indicates if the syntax can have function and variable declarations.
   * @return result of check
   */
  boolean hasDeclarations() {
    return false;
  }

  /**
   * Returns the function and variable declarations of the specified text.
   * @param text text
   * @return declarations
   */
  @SuppressWarnings("unused")
  ArrayList<Declaration> declarations(final byte[] text) {
    return new ArrayList<>();
  }

  /**
   * Returns the declaration with the specified name.
   * @param text text
   * @param name name of the function or variable (variables are prefixed with a dollar sign)
   * @param local compare local names
   * @return declaration, or {@code null} if it is not found
   */
  Declaration declaration(final byte[] text, final String name, final boolean local) {
    for(final Declaration declaration : declarations(text)) {
      if((local ? declaration.local() : declaration.name()).equals(name)) return declaration;
    }
    return null;
  }

  /**
   * Returns the declarations of the modules that are imported by the specified text.
   * @param text text
   * @param modules resolver for imported modules (URI, optional location)
   * @return declarations, with the namespace prefixes of the imports
   */
  @SuppressWarnings("unused")
  ArrayList<Declaration> imported(final byte[] text,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    return new ArrayList<>();
  }

  /**
   * Returns the signature of a built-in, declared or imported function.
   * @param text text
   * @param name function name
   * @param modules resolver for imported modules (URI, optional location)
   * @return signature, or {@code null} if the function is unknown
   */
  final Signature signature(final byte[] text, final String name,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    // built-in functions take precedence; declarations are merged from the matching arities
    final Signature signature = signature(name);
    if(signature != null) return signature;
    final ArrayList<Declaration> declarations = declarations(text);
    declarations.addAll(imported(text, modules));
    return signature(merge(declarations), name);
  }

  /**
   * Returns the signature of the first declared function with the specified name.
   * @param declarations declarations
   * @param name function name
   * @return signature, or {@code null} if the function is not declared
   */
  static Signature signature(final ArrayList<Declaration> declarations, final String name) {
    for(final Declaration declaration : declarations) {
      if(declaration.name().equals(name)) return Signature.get(declaration.args());
    }
    return null;
  }

  /**
   * Merges the declarations of functions with the same name if their parameter names match.
   * @param declarations declarations
   * @return merged declarations
   */
  static ArrayList<Declaration> merge(final ArrayList<Declaration> declarations) {
    final ArrayList<Declaration> list = new ArrayList<>();
    next:
    for(final Declaration declaration : declarations) {
      final String name = declaration.name();
      for(int d = list.size() - 1; d >= 0 && name.indexOf('$') == -1; d--) {
        final Declaration old = list.get(d);
        if(!old.name().equals(name)) continue;
        final Signature merged = Signature.get(old.args()).merge(Signature.get(declaration.args()));
        if(merged != null) {
          list.set(d, new Declaration(name, merged.args(), old.pos(), old.line()));
          continue next;
        }
      }
      list.add(declaration);
    }
    return list;
  }

  /**
   * Returns the definition of the function or variable referenced at the specified position.
   * @param text text
   * @param pos position
   * @return definition (possibly not found), or {@code null} if no name is referenced
   */
  @SuppressWarnings("unused")
  Definition definition(final byte[] text, final int pos) {
    return null;
  }

  /**
   * Resolves a definition including imported modules.
   * @param text text
   * @param pos position
   * @param modules module resolver
   * @return definition, or {@code null}
   */
  @SuppressWarnings("unused")
  Definition definition(final byte[] text, final int pos,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    return definition(text, pos);
  }

  /**
   * Finds a declaration with the specified argument count.
   * @param text text
   * @param name name
   * @param arity argument count
   * @return declaration, or {@code null}
   */
  @SuppressWarnings("unused")
  Declaration declaration(final byte[] text, final String name, final int arity) {
    return declaration(text, name, true);
  }

  /**
   * Finds a declaration by name category and argument count.
   * @param text text
   * @param name name
   * @param arity argument count
   * @param type type reference
   * @return declaration, or {@code null}
   */
  @SuppressWarnings("unused")
  Declaration declaration(final byte[] text, final String name, final int arity,
      final boolean type) {
    return declaration(text, name, arity);
  }

  /**
   * Returns the outline of a referenced function or variable.
   * @param text text
   * @param definition definition of the referenced name
   * @param modules resolver for imported modules (URI, optional location)
   * @return signature of a function, binding of a variable, or {@code null}
   */
  @SuppressWarnings("unused")
  String outline(final byte[] text, final Definition definition,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    return null;
  }

  /**
   * Indicates if code completions can be proposed at the specified position.
   * @param text text
   * @param caret caret position
   * @return result of check
   */
  boolean completable(final byte[] text, final int caret) {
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
   * @return candidates, ordered by relevance
   */
  @SuppressWarnings("unused")
  ArrayList<ArrayList<Completion>> completions(final byte[] text, final int pos,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    return new ArrayList<>();
  }

  /**
   * Returns the signature of the specified function.
   * @param name function name
   * @return signature, or {@code null} if the function is unknown
   */
  @SuppressWarnings("unused")
  Signature signature(final String name) {
    return null;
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
      list.add(Completion.get(prefix + string(name), false));
    }
    return list;
  }

  /**
   * Returns the indentation of a line, relative to the expression that encloses it.
   * @param text text
   * @param pos start of the line (first character that is no whitespace)
   * @param last position after the last character of the previous line ({@code -1}: none)
   * @param start position of the first character of the previous line ({@code -1}: none)
   * @param mode mode of that character ({@code -1}: none)
   * @param newlines number of line breaks between the two lines
   * @param previous indentation of the previous line
   * @return indentation
   */
  @SuppressWarnings("unused")
  Indent indent(final byte[] text, final int pos, final int last, final int start,
      final int mode, final int newlines, final Indent previous) {
    return Indent.NONE;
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
   * Indicates if a constructor's non-empty content is enclosed in spaces.
   * @param text text
   * @param pos opening bracket
   * @return result of check
   */
  @SuppressWarnings("unused")
  boolean padded(final byte[] text, final int pos) {
    return false;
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
   * Returns a formatted version of the specified text.
   * @param text text to be formatted
   * @param spaces indentation of a single level
   * @param margin line margin ({@code 0}: expressions will not be wrapped)
   * @return formatted text
   */
  public final byte[] format(final byte[] text, final byte[] spaces, final int margin) {
    if(!formatted()) return text;
    // lines are measured before spaces are added: the result is formatted until it is stable
    byte[] input = text;
    for(int i = 0; i < 3; i++) {
      final byte[] output = new Formatter(this, spaces, margin).format(input);
      if(Token.eq(output, input)) break;
      input = output;
    }
    return input;
  }

  // OPERANDS =====================================================================================

  /**
   * Checks if the text before the specified position ends an operand. It decides if a character
   * is an operator or if it starts an expression (XQuery: {@code <}, Javascript: {@code /}).
   * @param text text
   * @param pos position of the character
   * @return result of check
   */
  final boolean operand(final byte[] text, final int pos) {
    final int p = skipBack(text, pos);
    if(p < 0) return false;
    final int ch = cp(text, p);
    if(")]}\"'`*".indexOf(ch) != -1) return true;
    return XMLToken.isNCChar(ch) && operandName(text, p);
  }

  /**
   * Returns the position of the last character before the specified position that is neither
   * whitespace nor part of a comment.
   * @param text text
   * @param pos position
   * @return position ({@code -1} if there is none)
   */
  final int skipBack(final byte[] text, final int pos) {
    final byte[] open = commentOpen(), close = commentEnd();
    final int ol = open.length, cl = close.length;
    int p = skipWsBack(text, pos);
    // comments are skipped as well: 'concat((: c :) <a/>, <b/>)', 'return /* c */ /a/'
    while(cl > 0 && p - cl + 1 >= 0 && Token.startsWith(text, close, p - cl + 1)) {
      // comments nest: the delimiters of inner comments are counted
      int s = p - cl + 1 - ol, level = 1;
      for(; s >= 0; s--) {
        if(Token.startsWith(text, open, s)) {
          if(--level == 0) break;
        } else if(Token.startsWith(text, close, s)) {
          level++;
        }
      }
      if(s < 0) return -1;
      p = skipWsBack(text, s);
    }
    return p;
  }

  /**
   * Checks if the name that ends at the specified position ends an operand. Keywords that are
   * followed by an expression do not (XQuery: {@code return}, Javascript: {@code typeof}).
   * @param text text
   * @param pos position of the last character of the name
   * @return result of check
   */
  @SuppressWarnings("unused")
  boolean operandName(final byte[] text, final int pos) {
    return true;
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
   * Returns the position of the first non-whitespace character at or after the specified position.
   * @param text text
   * @param pos position
   * @return position
   */
  static int skipWs(final byte[] text, final int pos) {
    int p = pos;
    while(ws(cp(text, p))) p += cl(text, p);
    return p;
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
   * Checks if the text starts with the specified string at the given position.
   * @param text text
   * @param pos position
   * @param string string
   * @return result of check
   */
  static boolean startsWith(final byte[] text, final int pos, final String string) {
    final int sl = string.length();
    if(pos + sl > text.length) return false;
    for(int s = 0; s < sl; s++) {
      if(text[pos + s] != string.charAt(s)) return false;
    }
    return true;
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
