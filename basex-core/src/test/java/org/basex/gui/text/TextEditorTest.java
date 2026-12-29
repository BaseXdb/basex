package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.function.*;

import org.basex.query.*;
import org.basex.query.QueryInfo.*;
import org.basex.query.debug.*;
import org.basex.query.edit.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the GUI editor cursor movements ({@link TextEditor}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class TextEditorTest {
  /** Home key toggles between the first non-whitespace character and the line start. */
  @Test public void lineStart() {
    // cursor inside the text, indentation, and at both target positions
    assertEquals(4, lineStart("    foo", 6));
    assertEquals(4, lineStart("    foo", 7));
    assertEquals(0, lineStart("    foo", 4));
    assertEquals(4, lineStart("    foo", 0));
    assertEquals(4, lineStart("    foo", 2));
    assertEquals(4, lineStart("    foo", 1));

    // lines without indentation
    assertEquals(0, lineStart("foo", 2));
    assertEquals(0, lineStart("foo", 0));

    // second line
    assertEquals(7, lineStart("ab\n    cd", 8));
    assertEquals(3, lineStart("ab\n    cd", 7));
    assertEquals(7, lineStart("ab\n    cd", 3));
    assertEquals(7, lineStart("ab\n    cd", 5));

    // whitespace-only and empty lines
    assertEquals(2, lineStart("  \nx", 1));
    assertEquals(0, lineStart("  \nx", 2));
    assertEquals(2, lineStart("a\n\nb", 2));
  }

  /** Joins lines. */
  @Test public void joinLines() {
    TextEditor editor = editor("a  \n  b\nc");
    editor.pos(0);
    assertTrue(editor.joinLines());
    assertEquals("a b\nc", Token.string(editor.text()));
    assertEquals(1, editor.pos());

    editor = editor("a\n  b\n\nc\n");
    editor.select(0, 8);
    assertTrue(editor.joinLines());
    assertEquals("a b c\n", Token.string(editor.text()));

    editor = editor("a");
    assertFalse(editor.joinLines());
  }

  /** Splits lines that exceed the line margin. */
  @Test public void splitLines() {
    // default margin: 80 characters
    final Syntax syntax = new SyntaxXQuery();
    syntax.init(java.awt.Color.BLACK);
    final String w = "w".repeat(9), words = String.join(" ", Collections.nCopies(10, w));
    final String seven = String.join(" ", Collections.nCopies(7, w));
    final String three = String.join(" ", Collections.nCopies(3, w));

    TextEditor editor = editor("  " + words + "\nx");
    assertTrue(editor.splitLines(syntax));
    assertEquals("  " + seven + "\n  " + three + "\nx", Token.string(editor.text()));
    // strings and comments are not split, words that exceed the margin are kept
    final String string = "'" + words + "'", comment = "(: " + words + " :)";
    editor = editor("a " + string + ' ' + comment + " b");
    assertTrue(editor.splitLines(syntax));
    assertEquals("a\n" + string + '\n' + comment + "\nb", Token.string(editor.text()));
    // lines that fit are preserved
    editor = editor("a b");
    assertFalse(editor.splitLines(syntax));

    // joining reverts the split
    editor = editor("  " + words);
    editor.splitLines(syntax);
    editor.select(0, editor.size());
    editor.joinLines();
    assertEquals("  " + words, Token.string(editor.text()));
  }

  /** Expands the selection to enclosing names and brackets. */
  @Test public void enclosing() {
    enclosing("f( a-b, (c) )", 4, "a-b", "a-b, (c)", "( a-b, (c) )", "f( a-b, (c) )");
    // expressions
    enclosing("for $a in 1 return $a + f(1) * 2, 3", 26, "1", "(1)", "f(1)", "f(1) * 2",
      "$a + f(1) * 2", "for $a in 1 return $a + f(1) * 2", "for $a in 1 return $a + f(1) * 2, 3");
    enclosing("let $a := 1 where $a = 2 return 3", 19, "a", "$a", "$a = 2", "where $a = 2",
      "let $a := 1 where $a = 2 return 3");
    enclosing("a/b[c = 'd e']", 9, "d", "'d e'", "c = 'd e'", "[c = 'd e']", "b[c = 'd e']",
      "a/b[c = 'd e']");
    // surrounding whitespace, unfinished code
    enclosing(" 1 + 2 ", 1, "1", "1 + 2", " 1 + 2 ");
    enclosing("(1 + , 2", 1, "1", "1 +", "1 + , 2", "(1 + , 2");
    enclosing("", 0);
  }

  /**
   * Checks the ranges to which a selection is expanded.
   * @param string text
   * @param pos caret position
   * @param expected expected selections
   */
  private static void enclosing(final String string, final int pos, final String... expected) {
    final TextEditor editor = editor(string);
    final Syntax syntax = new SyntaxXQuery();
    syntax.init(java.awt.Color.BLACK);
    editor.pos(pos);
    final StringList ranges = new StringList();
    for(int[] range; (range = editor.enclosing(syntax)) != null;) {
      ranges.add(string.substring(range[0], range[1]));
      editor.select(range[0], range[1]);
    }
    assertArrayEquals(expected, ranges.finish(), string);
  }

  /** Bookmarks follow the edited text. */
  @Test public void bookmarks() {
    final TextEditor editor = editor("a\nb\nc");
    editor.pos(2);
    editor.toggleBookmark();
    assertTrue(editor.bookmarked(2));
    // a line that is inserted before the bookmarked line
    editor.text(Token.token("a\nx\nb\nc"));
    assertTrue(editor.bookmarked(4));
    assertEquals(4, editor.bookmark(true));
    // a line break that is inserted at the start of the bookmarked line
    editor.text(Token.token("a\nx\n\nb\nc"));
    assertTrue(editor.bookmarked(5));
    // text that is typed in the bookmarked line
    editor.text(Token.token("a\nx\n\nbb\nc"));
    assertTrue(editor.bookmarked(5));
    // next and previous bookmarks wrap around
    editor.pos(0);
    editor.toggleBookmark();
    assertEquals(5, editor.bookmark(true));
    assertEquals(5, editor.bookmark(false));
    editor.pos(5);
    assertEquals(0, editor.bookmark(true));
    assertEquals(0, editor.bookmark(false));
    editor.pos(0);
    editor.toggleBookmark();
    // the bookmarked line is deleted
    editor.text(Token.token("a\nc"));
    assertEquals(-1, editor.bookmark(true));
  }

  /** Breakpoints are assigned to lines and follow the edited text. */
  @Test public void breakpoints() {
    final TextEditor editor = editor("");
    editor.text(Token.token("a\nb\nc\nd"));
    editor.breakpoints(Map.of(2, bp(""), 4, bp("$a")));
    assertEquals(Map.of(2, bp(""), 4, bp("$a")), editor.breakpoints(editor.text()));
    // line that does not exist (anymore)
    editor.breakpoints(Map.of(2, bp(""), 5, bp("")));
    assertEquals(Map.of(2, bp("")), editor.breakpoints(editor.text()));
    // several lines are changed at once
    editor.breakpoints(Map.of(2, bp("$b"), 3, bp("")));
    editor.text(Token.token("aa\nbb\ncc\ndd"));
    assertEquals(Map.of(2, bp("$b"), 3, bp("")), editor.breakpoints(editor.text()));
    // a line is inserted, a line is removed
    editor.text(Token.token("x\naa\nbb\ncc\ndd"));
    assertEquals(Map.of(3, bp("$b"), 4, bp("")), editor.breakpoints(editor.text()));
    editor.text(Token.token("x\naa\ncc\ndd"));
    assertEquals(1, editor.breakpoints(editor.text()).size());
    // lines in another version of the text
    editor.breakpoints(Map.of(3, bp("$c")));
    assertEquals(Map.of(5, bp("$c")), editor.breakpoints(Token.token("1\n2\nx\naa\ncc\ndd")));
    assertEquals(Map.of(3, bp("$c")), editor.breakpoints(editor.text()));
    // properties are assigned; a breakpoint is removed if it has none
    editor.breakpoint(0, bp("$d"));
    assertEquals(Map.of(1, bp("$d"), 3, bp("$c")), editor.breakpoints(editor.text()));
    editor.breakpoint(0, bp(""));
    assertEquals(Map.of(3, bp("$c")), editor.breakpoints(editor.text()));
    // a disabled breakpoint keeps its properties
    final Breakpoint breakpoint = new Breakpoint("$d", 2, "$e", true);
    editor.breakpoint(0, breakpoint);
    editor.disableBreakpoint(0);
    assertEquals(new Breakpoint("$d", 2, "$e", false), editor.breakpoint(0));
    editor.disableBreakpoint(0);
    assertEquals(breakpoint, editor.breakpoint(0));
    // no breakpoint: nothing changes
    editor.breakpoint(0, bp(""));
    editor.disableBreakpoint(0);
    assertNull(editor.breakpoint(0));
  }

  /** Breakpoints are moved to the lines at which a debugged query can be stopped. */
  @Test public void moveBreakpoints() {
    final TextEditor editor = editor("a\nb\nc\nd\ne");
    editor.track(editor.text());
    final TreeSet<Integer> lines = new TreeSet<>(Set.of(2, 4));
    final Breakpoint disabled = bp("").enable(false);
    // unknown lines
    editor.breakpoints(Map.of(1, bp("$a")));
    editor.moveBreakpoints(null);
    assertEquals(Map.of(1, bp("$a")), editor.breakpoints(editor.text()));
    assertTrue(editor.reachable(8));
    // next line; disabled breakpoints and those after the last line are not moved
    editor.breakpoints(Map.of(1, bp("$a"), 3, disabled, 4, bp(""), 5, bp("")));
    editor.moveBreakpoints(lines);
    assertEquals(Map.of(2, bp("$a"), 3, disabled, 4, bp(""), 5, bp("")),
        editor.breakpoints(editor.text()));
    assertTrue(editor.reachable(6));
    assertFalse(editor.reachable(8));
    // identical breakpoints are merged, different ones are kept
    editor.breakpoints(Map.of(1, bp("$a"), 2, bp("$a"), 3, bp("$b"), 4, bp("")));
    editor.moveBreakpoints(lines);
    assertEquals(Map.of(2, bp("$a"), 3, bp("$b"), 4, bp("")), editor.breakpoints(editor.text()));
    // the edited text has additional lines
    editor.breakpoints(Map.of(1, bp("")));
    editor.text(Token.token("a\nx\ny\nb\nc\nd\ne"));
    editor.moveBreakpoints(lines);
    assertEquals(Map.of(4, bp("")), editor.breakpoints(editor.text()));
    // breakpoints in additional lines are not moved
    editor.breakpoints(Map.of(2, bp("")));
    editor.moveBreakpoints(lines);
    assertEquals(Map.of(2, bp("")), editor.breakpoints(editor.text()));
    // another text is debugged
    editor.track(null);
    assertTrue(editor.reachable(12));
  }

  /**
   * Creates an enabled breakpoint.
   * @param condition condition (can be empty)
   * @return breakpoint
   */
  private static Breakpoint bp(final String condition) {
    return new Breakpoint(condition);
  }

  /** The expression at which a query is stopped follows the edited text. */
  @Test public void stop() {
    final TextEditor editor = editor("a\nbcd\ne");
    editor.breakpoints(Map.of(2, bp("$b")));
    editor.track(editor.text());
    editor.stop(new int[] { 2, 5 }, false);
    // line breaks before, at the start, inside, at the end and after the expression
    editor.text(Token.token("\na\nbcd\ne"));
    assertArrayEquals(new int[] { 3, 6 }, editor.stop());
    editor.text(Token.token("\na\n\nbcd\ne"));
    assertArrayEquals(new int[] { 4, 7 }, editor.stop());
    editor.text(Token.token("\na\n\nb\ncd\ne"));
    assertNull(editor.stop());
    assertTrue(editor.stopped(4));
    editor.text(Token.token("\na\n\nbcd\ne"));
    assertArrayEquals(new int[] { 4, 7 }, editor.stop());
    editor.text(Token.token("\na\n\nbcd\n\ne"));
    editor.text(Token.token("\na\n\nbcd\n\ne\n"));
    assertArrayEquals(new int[] { 4, 7 }, editor.stop());
    // the query is stopped again
    assertEquals(4, editor.stop(new int[] { 2, 5 }, false));
    // lines of the debugged text: a new line refers to the next one
    assertEquals(Map.of(2, bp("$b")), editor.trackedBreakpoints());
    assertEquals(1, editor.trackedLine(1));
    assertEquals(2, editor.trackedLine(3));
    assertEquals(2, editor.trackedLine(6));
    assertEquals(3, editor.trackedLine(9));
    // the line does not exist anymore
    editor.text(Token.token("\na\n\n\ne\n"));
    assertNull(editor.stop());
    editor.track(null);
    assertFalse(editor.stopped(4));
  }

  /** The stopped line moves like a breakpoint; the expression is marked if it is unchanged. */
  @Test public void track() {
    final TextEditor editor = editor("$a\n$a+f($b)+$a\n$a");
    editor.breakpoints(Map.of(2, bp("$b")));
    editor.track(editor.text());
    editor.stop(new int[] { 6, 11 }, false);
    // lines are indented, text is added before and after the expression
    editor.text(Token.token("  $a\n  $a+f($b)+$a\n  $a"));
    assertArrayEquals(new int[] { 10, 15 }, editor.stop());
    editor.text(Token.token("  $a\n  $a+f($b)+$a+1\n  $a"));
    assertArrayEquals(new int[] { 10, 15 }, editor.stop());
    editor.text(Token.token("  $a\n  $a+f($b)+$a\n  $a"));
    editor.text(Token.token("  $a\n  1+$a+f($b)+$a\n  $a"));
    assertArrayEquals(new int[] { 12, 17 }, editor.stop());
    // a similar line is inserted before the stopped one, and removed again
    editor.text(Token.token("  $a\n  1+$c\n  1+$a+f($b)+$a\n  $a"));
    assertArrayEquals(new int[] { 19, 24 }, editor.stop());
    assertTrue(editor.stopped(12));
    assertEquals(Map.of(2, bp("$b")), editor.trackedBreakpoints());
    editor.text(Token.token("  $a\n  1+$a+f($b)+$a\n  $a"));
    assertArrayEquals(new int[] { 12, 17 }, editor.stop());
    // the expression is changed: the line is still marked
    editor.text(Token.token("  $x\n  1+$x+f($c)+$x\n  $x"));
    assertNull(editor.stop());
    assertTrue(editor.stopped(5));
    // the stopped line is deleted; all changes are reverted
    editor.text(Token.token("  $x\n  $x"));
    assertFalse(editor.stopped(5));
    editor.text(Token.token("$a\n$a+f($b)+$a\n$a"));
    assertArrayEquals(new int[] { 6, 11 }, editor.stop());
    // the name continues after the expression
    editor.stop(new int[] { 3, 5 }, false);
    editor.text(Token.token("$a\n$ab+f($b)+$a\n$a"));
    assertNull(editor.stop());
    // a last line is duplicated: the mark is kept
    editor.breakpoints(Map.of(3, bp("")));
    editor.text(Token.token("$a\n$ab+f($b)+$a\n$a\n$a"));
    assertEquals(Map.of(3, bp("")), editor.breakpoints(editor.text()));
    // the duplicate is deleted: its mark is dropped
    editor.breakpoints(Map.of(3, bp("$a"), 4, bp("$b")));
    editor.text(Token.token("$a\n$ab+f($b)+$a\n$a"));
    assertEquals(Map.of(3, bp("$a")), editor.breakpoints(editor.text()));
    // breakpoints of the same line: the one without condition is preferred
    editor.text(Token.token("$a\n$a+f($b)+$a\n$a"));
    editor.text(Token.token("  $x\n\n  1+$x+f($c)+$x\n  $x"));
    editor.breakpoints(Map.of(2, bp(""), 3, bp("$b")));
    assertEquals(Map.of(2, bp("")), editor.trackedBreakpoints());
    // disabled breakpoints do not replace enabled ones
    editor.breakpoints(Map.of(2, bp("").enable(false), 3, bp("$b")));
    assertEquals(Map.of(2, bp("$b")), editor.trackedBreakpoints());
    // another text is tracked
    editor.track(Token.token("$b"));
    assertNull(editor.stop());
    // several lines are replaced by a single one
    editor.text(Token.token("f(\n  1\n)\n2"));
    editor.track(editor.text());
    editor.text(Token.token("g()\n2"));
    assertEquals(1, editor.trackedLine(0));
    assertEquals(4, editor.trackedLine(4));
  }

  /** Remarks are visited and removed like bookmarks. */
  @Test public void bookmarksRemarks() {
    final TextEditor editor = editor("a\nb\nc");
    final Remark mark = new Remark(null, "A", Severity.INFO);
    editor.remarks(Map.of(1, mark, 3, mark));
    editor.pos(2);
    editor.toggleBookmark();
    // bookmarks and remarks are visited in the order of the lines
    assertEquals(4, editor.bookmark(true));
    assertEquals(0, editor.bookmark(false));
    editor.pos(4);
    assertEquals(0, editor.bookmark(true));
    assertEquals(2, editor.bookmark(false));
    // a remark is removed before a bookmark is added
    editor.toggleBookmark();
    assertNull(editor.remark(4));
    assertFalse(editor.bookmarked(4));
    editor.toggleBookmark();
    assertTrue(editor.bookmarked(4));
    // a bookmark and a remark of the same line are removed together
    editor.remarks(Map.of(3, mark));
    editor.toggleBookmark();
    assertNull(editor.remark(4));
    assertFalse(editor.bookmarked(4));
    // hidden remarks are skipped
    editor.remarks(Map.of(1, mark));
    editor.text(Token.token("a\nb\ncc"));
    editor.pos(5);
    assertEquals(2, editor.bookmark(true));
  }

  /** Home key extends an existing selection. */
  @Test public void lineStartSelect() {
    final TextEditor editor = editor("    foo");
    editor.pos(6);
    editor.lineStart(true);
    assertEquals(4, editor.pos());
    assertEquals(6, editor.start());
    assertEquals(4, editor.end());
  }

  /**
   * Moves the cursor to the beginning of the line.
   * @param string text
   * @param pos initial cursor position
   * @return new cursor position
   */
  private static int lineStart(final String string, final int pos) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    editor.lineStart(false);
    return editor.pos();
  }

  /** Vertical cursor movement restores the column; tabs are expanded to the indentation. */
  @Test public void lines() {
    // the column is restored in the target line
    assertEquals(5, lines("abc\nxyz", 1, 1));
    assertEquals(1, lines("abc\nxyz", 5, -1));
    // tabs count as indentation: the caret keeps its rendered column
    assertEquals(6, lines("\tab\n\tcd", 2, 1));
    // shorter target line: the caret stops at its end
    assertEquals(6, lines("abcd\nx", 3, 1));
    // first line: the caret moves to the line start; last line: it stays at the text end
    assertEquals(0, lines("abc\nxyz", 1, -1));
    assertEquals(7, lines("abc\nxyz", 5, 1));
  }

  /**
   * Moves the cursor up or down. This is the fallback for text that has not been rendered yet;
   * the editor moves by rendered rows.
   * @param string text
   * @param pos initial cursor position
   * @param l number of lines to move cursor (negative: upwards)
   * @return new cursor position
   */
  private static int lines(final String string, final int pos, final int l) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    editor.lines(l, false);
    return editor.pos();
  }

  /** Horizontal movement collapses an existing selection to its edges. */
  @Test public void charSelection() {
    // shift+right extends the selection
    final TextEditor extend = editor("abcd");
    extend.pos(1);
    extend.nextChar(true);
    assertEquals(1, extend.start());
    assertEquals(2, extend.end());

    // right and left collapse the selection to its end and to its start
    final TextEditor next = editor("abcd");
    next.select(1, 3);
    next.nextChar(false);
    assertEquals(3, next.pos());

    final TextEditor prev = editor("abcd");
    prev.select(1, 3);
    prev.prevChar(false);
    assertEquals(1, prev.pos());
  }

  /** Words and lines are deleted, and line breaks at the caret. */
  @Test public void deleteWordLine() {
    // delete to the end of the line; at the line end, the line break is deleted
    assertEquals("a\ncd", deleteNext("ab\ncd", 1, false));
    assertEquals("abcd", deleteNext("ab\ncd", 2, false));
    // delete to the beginning of the line; at the line start, the line break is deleted
    assertEquals("ab\nd", deletePrev("ab\ncd", 4, false));
    assertEquals("abcd", deletePrev("ab\ncd", 3, false));
    // delete the next and the previous word
    assertEquals("bar", deleteNext("foo bar", 0, true));
    assertEquals("foo ", deletePrev("foo bar", 7, true));
    // beginning and end of the text: nothing is deleted
    assertEquals("ab", deleteNext("ab", 2, false));
    assertEquals("ab", deletePrev("ab", 0, false));
  }

  /**
   * Deletes the word or line following the cursor.
   * @param string text
   * @param pos cursor position
   * @param word word/line flag
   * @return new text
   */
  private static String deleteNext(final String string, final int pos, final boolean word) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    editor.delete(word, true);
    return Token.string(editor.text());
  }

  /**
   * Deletes the word or line preceding the cursor.
   * @param string text
   * @param pos cursor position
   * @param word word/line flag
   * @return new text
   */
  private static String deletePrev(final String string, final int pos, final boolean word) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    editor.delete(word, false);
    return Token.string(editor.text());
  }

  /** Lines are moved up and down, starting at the beginning of the line. */
  @Test public void moveLine() {
    assertEquals("b\na\nc", move("a\nb\nc", 2, false));
    assertEquals("b\na\nc", move("a\nb\nc", 0, true));
  }

  /**
   * Moves the current line up or down.
   * @param string text
   * @param pos cursor position
   * @param down down/up flag
   * @return new text
   */
  private static String move(final String string, final int pos, final boolean down) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    editor.move(down);
    return Token.string(editor.text());
  }

  /** A line is selected from its start up to the following line break. */
  @Test public void selectLine() {
    final TextEditor editor = editor("  ab\ncd");
    editor.pos(3);
    editor.selectLine();
    assertEquals(0, editor.start());
    assertEquals(5, editor.end());
  }

  /** Tidying with a single option enabled. */
  @Test public void tidyOptions() {
    final TextEditor trim = editor("a  \nb");
    assertTrue(trim.tidy(true, false));
    assertEquals("a\nb", Token.string(trim.text()));

    final TextEditor nl = editor("a  \nb");
    assertTrue(nl.tidy(false, true));
    assertEquals("a  \nb\n", Token.string(nl.text()));
  }

  /** Jumps to a matching bracket; brackets that are no code are ignored. */
  @Test public void bracket() {
    assertEquals(5, bracket("(1, 2)", 0));
    assertEquals(0, bracket("(1, 2)", 5));
    // the closing bracket of the string is no code
    assertEquals(7, bracket("(1, \")\")", 0));
    assertEquals(0, bracket("(1, \")\")", 7));
    // the bracket in the comment is no code
    assertEquals(10, bracket("( (: ) :) )", 0));
    // brackets in element content are literal text: no bracket to jump to
    assertEquals(3, bracket("<a>(x)</a>", 3));
    assertEquals(3, bracket("<a>(x)</a>", 3, new SyntaxXML()));
    // the caret is on no bracket: jump to the enclosing one
    assertEquals(0, bracket("(1, 2)", 1));
    // the caret is on a bracket that is no code: the enclosing bracket is taken at the caret,
    // not at the end of the text (an unclosed bracket must not attract the caret)
    assertEquals(3, bracket("(: ( :)\nlocal:f(", 3));
    assertEquals(0, bracket("((: ( :)\n1)", 4));
  }

  /**
   * Returns the position of the bracket that matches the one at the specified position.
   * @param string text
   * @param pos cursor position
   * @return new cursor position
   */
  private static int bracket(final String string, final int pos) {
    return bracket(string, pos, new SyntaxXQuery());
  }

  /**
   * Returns the position of the bracket that matches the one at the specified position.
   * @param string text
   * @param pos cursor position
   * @param syntax syntax highlighter
   * @return new cursor position
   */
  private static int bracket(final String string, final int pos, final Syntax syntax) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    return editor.bracket(syntax);
  }

  /** Code completion. */
  @Test public void complete() {
    // the completed string is replaced
    assertEquals("declare %public\ndeclare", complete("declare %pu\ndeclare", 11, "public"));
    // an empty completed string deletes no text
    assertEquals("declare %public\ndeclare", complete("declare %\ndeclare", 9, "public"));
    // a vertical bar indicates the new cursor position
    assertEquals("declare %rest:path()\ndeclare",
      complete("declare %\ndeclare", 9, "rest:path(|)"));
    // underscores are inserted as they are
    assertEquals("$param_1", complete("$pa", 3, "$param_1"));
    assertEquals("my_fn()", complete("my", 2, "my_fn(|)"));
    // the axis and the node test of a step are completed separately
    assertEquals("//descendant::city", complete("//descendant::ci", 16, "city"));
    assertEquals("//descendant::city", complete("//descendant::", 14, "city"));
    assertEquals("//child::city", complete("//desc::city", 6, "child::"));
    assertEquals("p:city", complete("p:ci", 4, "p:city"));
  }

  /**
   * Completes the string before the specified position.
   * @param string text
   * @param pos cursor position
   * @param value completion value
   * @return new text
   */
  private static String complete(final String string, final int pos, final String value) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    editor.complete(value, editor.completionStart());
    return Token.string(editor.text());
  }

  /** Formatting keeps the caret at its place in the code if no text is selected. */
  @Test public void formatCaret() {
    // the indentation of the second line is reduced to "if(true()) {\n  1\n}"
    final String string = "if(true()) {\n        1\n}";
    assertEquals(0, format(string, 0));
    assertEquals(18, format(string, 24));
    // caret before and after the reindented character
    assertEquals(15, format(string, 21));
    assertEquals(16, format(string, 22));
    // caret in the discarded indentation: it moves to the code that follows
    assertEquals(15, format(string, 13));
    assertEquals(15, format(string, 17));

    // selected text is reselected
    final TextEditor editor = editor(string);
    editor.selectAll();
    editor.format(new SyntaxXQuery());
    assertEquals(0, editor.start());
    assertEquals(18, editor.end());
  }

  /** All syntax errors are marked. */
  @Test public void syntaxErrors() {
    syntaxErrors("1, 2");
    syntaxErrors("(1 +, 2, 3 *), 4", 4, 12);
    // error at the end of the text
    syntaxErrors("(1 +, 2, 3 * ", 4, 13);
  }

  /**
   * Compares the marked positions of a text with the expected ones.
   * @param string text
   * @param expected expected positions
   */
  private static void syntaxErrors(final String string, final int... expected) {
    final TextEditor editor = editor(string);
    editor.error(-1, new XQueryCode(editor.text()).errors());
    final TextIterator iter = new TextIterator(editor);
    final IntList positions = new IntList();
    while(iter.moreStrings(Integer.MAX_VALUE >> 1)) {
      if(iter.erroneous()) positions.add(iter.pos());
    }
    if(iter.erroneous()) positions.add(iter.pos());
    assertArrayEquals(expected, positions.toArray(), string);
  }

  /** Jumps to the next error. */
  @Test public void nextError() {
    error("1, 2", -1, 0, true, -1, -1);
    // errors at positions 4 and 12
    final String string = "(1 +, 2, 3 *), 4";
    error(string, -1, 0, true, 4, 4);
    error(string, -1, 4, true, 12, 12);
    error(string, -1, 5, true, 12, 12);
    // caret is placed on the last error
    error(string, -1, 12, true, -1, 4);
    // no error follows: return to the first one
    error(string, -1, string.length(), true, 4, 4);
    // single error
    error("(1 +, 2)", -1, 4, true, -1, 4);
    // error of the engine
    error("1, a()", 3, 0, true, 3, 3);
    error("1, a()", 3, 6, true, 3, 3);
    error("1, a()", 3, 3, true, -1, 3);
  }

  /** Message of the error at the caret. */
  @Test public void errorMessage() {
    final TextEditor editor = editor("1, a, b");
    editor.error(3, List.of(new CodeError(3, 4, "A", null), new CodeError(6, 7, "B", null)));
    assertNull(editor.errorMessage());
    for(final String message : new String[] { "A", "B" }) {
      editor.pos(editor.error(true, false));
      assertEquals(message, editor.errorMessage());
    }
    // the errors refer to the previous text
    editor.text(Token.token("1, 2, b"));
    editor.pos(6);
    assertNull(editor.errorMessage());
    assertEquals(-1, editor.error(true, true));
    assertEquals(-1, editor.error());
    assertEquals(List.of(), editor.errors());
  }

  /** Jumps to the previous error. */
  @Test public void previousError() {
    error("1, 2", -1, 0, false, -1, -1);
    // errors at positions 4 and 12
    final String string = "(1 +, 2, 3 *), 4";
    error(string, -1, string.length(), false, 12, 12);
    error(string, -1, 13, false, 12, 12);
    error(string, -1, 12, false, 4, 4);
    error(string, -1, 5, false, 4, 4);
    // caret is placed on the first error
    error(string, -1, 4, false, -1, 12);
    // no error precedes: continue with the last one
    error(string, -1, 0, false, 12, 12);
    // single error
    error("(1 +, 2)", -1, 4, false, -1, 4);
    // error of the engine
    error("1, a()", 3, 0, false, 3, 3);
    error("1, a()", 3, 6, false, 3, 3);
    error("1, a()", 3, 3, false, -1, 3);
  }

  /**
   * Compares the positions of the next or previous error with the expected ones.
   * @param string text
   * @param error error of the engine ({@code -1} for no error)
   * @param pos caret position
   * @param next next/previous flag
   * @param expected expected position
   * @param wrapped expected position if the search continues at the other end
   */
  private static void error(final String string, final int error, final int pos,
      final boolean next, final int expected, final int wrapped) {
    final TextEditor editor = editor(string);
    editor.error(error, new XQueryCode(editor.text()).errors());
    editor.pos(pos);
    assertEquals(expected, editor.error(next, false), string);
    assertEquals(wrapped, editor.error(next, true), string);
  }

  /** Selected text is formatted in the context of the whole text. */
  @Test public void formatSelection() {
    // the declaration precedes the selection: whitespace is significant
    formatSelection("declare boundary-space preserve;\n|<a>\n    <b/>\n</a>|",
      "<a>\n    <b/>\n</a>");
    // fields of a record
    formatSelection("declare record a(\n|from,\nto\n|)", "from,\nto\n");
    // predicate of a preceding operand
    formatSelection("$a|[1,\n2]|", "[\n  1,\n  2\n]");
    // literal text: strings, comments, element content
    formatSelection("'a  |b  (1,2)  c|  d'", "b  (1,2)  c");
    formatSelection("(: a  |b  (1,2)|  c :) 1", "b  (1,2)");
    formatSelection("<a>|x  y,z  |{ 1 }</a>", "x  y,z  ");
    // code that is enclosed in literal text
    formatSelection("<a>{ |(1,2)  }  x  ,y| </a>", "(1, 2) }  x  ,y");
    // mixed content: the text may precede or follow the selection
    formatSelection("<a>x <b/>|\n    <c/>\n    <d/>|</a>", "\n    <c/>\n    <d/>");
    formatSelection("<a>|\n    <c/>\n    <d/>|x</a>", "\n    <c/>\n    <d/>");
    formatSelection("<a>x<b>|<c/></b>\n    <d/>|</a>", "<c/></b>\n    <d/>");
    // boundary whitespace
    formatSelection("<a>\n|<b>\n<c/>\n</b>|\n</a>", "<b>\n  <c/>\n</b>");
    // trailing whitespace is only discarded at the end of a line
    formatSelection("1 |to |5", "to ");
    formatSelection("1 |+   |\n2", "+");
    // a comment is only moved in the selection
    formatSelection("|f(\n(: a\n|   b :)\n1\n)", "f(\n  (: a\n");
    // the brace of a function body is only moved if the header is selected
    formatSelection("declare function a:b()\n|{\n1\n};|", "{\n  1\n};");
    formatSelection("declare function a:b()|\n{\n1\n};|", "\n{\n  1\n};");
  }

  /**
   * Formats selected text and compares it with the expected result.
   * @param string text; the selection is enclosed in vertical bars
   * @param expected expected result
   */
  private static void formatSelection(final String string, final String expected) {
    final String[] parts = string.split("\\|", -1);
    final TextEditor editor = editor(parts[0] + parts[1] + parts[2]);
    editor.select(parts[0].length(), parts[0].length() + parts[1].length());
    editor.format(new SyntaxXQuery());
    assertEquals(parts[0] + expected + parts[2], Token.string(editor.text()), string);
  }

  /**
   * Formats the text.
   * @param string text
   * @param pos cursor position
   * @return new cursor position
   */
  private static int format(final String string, final int pos) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    editor.format(new SyntaxXQuery());
    return editor.pos();
  }

  /** Tidying keeps the caret at the end of its line. */
  @Test public void tidyCaret() {
    // "a  \nb" is trimmed and gets a final newline
    final TextEditor editor = editor("a  \nb");
    assertTrue(editor.tidy(true, true));
    assertEquals("a\nb\n", Token.string(editor.text()));
    assertFalse(editor.tidy(true, true));

    // caret in the removed whitespace: it stays at the end of the first line
    assertEquals(0, tidy("a  \nb", 0));
    assertEquals(1, tidy("a  \nb", 1));
    assertEquals(1, tidy("a  \nb", 2));
    assertEquals(1, tidy("a  \nb", 3));
    // caret in the second line
    assertEquals(2, tidy("a  \nb", 4));
    assertEquals(3, tidy("a  \nb", 5));
  }

  /**
   * Removes trailing whitespace and appends a final newline.
   * @param string text
   * @param pos cursor position
   * @return new cursor position
   */
  private static int tidy(final String string, final int pos) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    editor.tidy(true, true);
    return editor.pos();
  }

  /** Comments shift the caret if no text is selected. */
  @Test public void commentCaret() {
    // "foo" is enclosed by "(: " and " :)"
    assertEquals(3, comment("foo", 0));
    assertEquals(4, comment("foo", 1));
    assertEquals(6, comment("foo", 3));
    // the comment is removed again
    assertEquals(0, comment("(: foo :)", 3));
    assertEquals(1, comment("(: foo :)", 4));
    // caret in the comment delimiters: it is restricted to the commented text
    assertEquals(0, comment("(: foo :)", 1));
    assertEquals(3, comment("(: foo :)", 9));
    // comment without spaces
    assertEquals(0, comment("(:foo:)", 2));
    assertEquals(2, comment("(:foo:)", 4));
  }

  /** Comments are added with spaces, and removed with and without them. */
  @Test public void commentText() {
    assertEquals("(: foo :)", commented("foo", 0));
    assertEquals("foo", commented("(: foo :)", 3));
    assertEquals("foo", commented("(:foo:)", 2));
  }

  /**
   * (Un)comments the current line.
   * @param string text
   * @param pos cursor position
   * @return new text
   */
  private static String commented(final String string, final int pos) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    editor.comment(new SyntaxXQuery());
    return Token.string(editor.text());
  }

  /**
   * (Un)comments the current line.
   * @param string text
   * @param pos cursor position
   * @return new cursor position
   */
  private static int comment(final String string, final int pos) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    editor.comment(new SyntaxXQuery());
    return editor.pos();
  }

  /** Sorting moves the caret to the new position of its line. */
  @Test public void sortCaret() {
    // the lines are sorted to "a\nb\nc"; the caret keeps its column in its line
    assertEquals(4, sort("c\na\nb", 0));
    assertEquals(5, sort("c\na\nb", 1));
    assertEquals(0, sort("c\na\nb", 2));
    assertEquals(2, sort("c\na\nb", 4));
  }

  /**
   * Sorts the lines of the text.
   * @param string text
   * @param pos cursor position
   * @return new cursor position
   */
  private static int sort(final String string, final int pos) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    editor.sort();
    return editor.pos();
  }

  /** Typing a bracket or quote surrounds the selected text. */
  @Test public void surround() {
    // brackets and quotes
    assertEquals("a(bc)d", surround("abcd", 1, 3, '('));
    assertEquals("a[bc]d", surround("abcd", 1, 3, '['));
    assertEquals("a{bc}d", surround("abcd", 1, 3, '{'));
    assertEquals("a\"bc\"d", surround("abcd", 1, 3, '"'));
    assertEquals("a'bc'd", surround("abcd", 1, 3, '\''));
    assertEquals("a`bc`d", surround("abcd", 1, 3, '`'));
    // backward selection, multiple lines, whole text
    assertEquals("a(bc)d", surround("abcd", 3, 1, '('));
    assertEquals("(ab\ncd)", surround("ab\ncd", 0, 5, '('));
    // closing brackets and other characters replace the selection
    assertEquals("abcd", surround("abcd", 1, 3, ')'));
    assertEquals("abcd", surround("abcd", 1, 3, 'x'));
    // no selection
    assertEquals("abcd", surround("abcd", 2, 2, '('));
    // single brackets and quotes are replaced
    assertEquals("a\"b", surround("a\"b", 1, 2, '\''));
    assertEquals("a(b", surround("a(b", 1, 2, '('));
    assertEquals("a)b", surround("a)b", 2, 1, '['));
  }

  /** Typing a quote adds a second quote or skips the next one. */
  @Test public void quote() {
    // second quote is added
    assertEquals("\"|\"", type("", 0, '"'));
    assertEquals("(\"|\")", type("()", 1, '"'));
    // no second quote before quotes and names
    assertEquals("\"|'", type("'", 0, '"'));
    assertEquals("\"|a", type("a", 0, '"'));
    // closing quote is skipped
    assertEquals("\"\"|", type("\"\"", 1, '"'));
    assertEquals("\"a\"|", type("\"a\"", 2, '"'));
    // opening quote is not skipped
    assertEquals("\"|\"a\"", type("\"a\"", 0, '"'));
    assertEquals("x \"|\"a\"", type("x \"a\"", 2, '"'));
    assertEquals("(\"|\"a\")", type("(\"a\")", 1, '"'));
    assertEquals("x \"|\"\"", type("x \"\"", 2, '"'));
    assertEquals("\"|\"ü\"", type("\"ü\"", 0, '"'));
    assertEquals("ä\"|", type("ä", 2, '"'));
    // closing quote after whitespace, brackets and backslashes is skipped
    assertEquals("\", \"|", type("\", \"", 3, '"'));
    assertEquals("\"(\"|", type("\"(\"", 2, '"'));
    assertEquals("\"C:\\\"|", type("\"C:\\\"", 4, '"'));
  }

  /** Typing a bracket adds a closing bracket. */
  @Test public void bracketPair() {
    assertEquals("f(|)", type("f", 1, '('));
    assertEquals("f(|), 1", type("f, 1", 1, '('));
    assertEquals("f(|);", type("f;", 1, '('));
    assertEquals("(|a", type("a", 0, '('));
  }

  /** Typing {@code >} closes an opening element. */
  @Test public void closeElement() {
    assertEquals("<a>|</a>", type("<a", 2, '>'));
    assertEquals("<ä>|</ä>", type("<ä", 3, '>'));
    // no element names
    assertEquals("$a<$b>|", type("$a<$b", 5, '>'));
    assertEquals("$a < 1 >|", type("$a < 1 ", 7, '>'));
  }

  /** Typing the last character of an opening delimiter closes markup if it is still open. */
  @Test public void closeMarkup() {
    // XQuery comments
    assertEquals("(:|:)", type("()", 1, ':'));
    assertEquals("(:|:)", type("(", 1, ':'));
    assertEquals("(:| abcde :)", type("( abcde :)", 1, ':'));
    assertEquals("(:|:)\n(: a :)", type("(\n(: a :)", 1, ':'));
    assertEquals("(: a (:|:) b :)", type("(: a () b :)", 6, ':'));
    // XML comments
    assertEquals("<!-- | -->", type("<!-", 3, '-'));
    assertEquals("<!--| a -->", type("<!- a -->", 3, '-'));
    assertEquals("<!-- | --><!-- a -->", type("<!-<!-- a -->", 3, '-'));
    // XML processing instructions
    assertEquals("<?| ?>", type("<", 1, '?'));
    assertEquals("<?|a b?>", type("<a b?>", 1, '?'));
    assertEquals("<?| ?><?a b?>", type("<<?a b?>", 1, '?'));
  }

  /** Typing {@code ~} closes an XQuery comment if it is still open. */
  @Test public void closeComment() {
    assertEquals("(:~| :)", type("(::)", 2, '~'));
    // comment is already closed
    assertEquals("(:~| abcde :)", type("(: abcde :)", 2, '~'));
    assertEquals("(:~|\n : a (: b :)\n :)", type("(:\n : a (: b :)\n :)", 2, '~'));
    // comment is open
    assertEquals("(:~| :)", type("(:", 2, '~'));
    assertEquals("(:~| :)", type("(:)", 2, '~'));
    assertEquals("(:~| :)\n(: a :)", type("(:\n(: a :)", 2, '~'));
    // no comment
    assertEquals(":~|", type(":", 1, '~'));
  }

  /** Deleting an opening quote or bracket removes the closing one. */
  @Test public void deletePair() {
    assertEquals("|", backspace("\"\"", 1));
    assertEquals("(|)", backspace("(\"\")", 2));
    assertEquals("|", backspace("()", 1));
    // the next quote opens a string
    assertEquals("x |\"a\"", backspace("x \"\"a\"", 3));
  }

  /**
   * Deletes the previous character.
   * @param string text
   * @param pos caret position
   * @return new text, with {@code |} marking the caret
   */
  private static String backspace(final String string, final int pos) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    editor.deletePrev();
    return caret(editor);
  }

  /**
   * Types a character.
   * @param string text
   * @param pos caret position
   * @param ch typed character
   * @return new text, with {@code |} marking the caret
   */
  private static String type(final String string, final int pos, final char ch) {
    final TextEditor editor = editor(string);
    editor.pos(pos);
    editor.add(new StringBuilder().append(ch), false);
    return caret(editor);
  }

  /** The caret is placed relative to the insertion point. */
  @Test public void typeCaret() {
    // closing bracket in leading whitespace: the whitespace is removed
    assertEquals("  )|x", type("    )x", 4, ')'));
    // enter replaces the selected text
    final TextEditor editor = editor("f(abc)");
    editor.select(2, 5);
    editor.delete();
    editor.enter(new StringBuilder("\n"));
    assertEquals("f(\n  |\n)", caret(editor));
  }

  /**
   * Returns the text of an editor with {@code |} marking the caret.
   * @param editor editor
   * @return text
   */
  private static String caret(final TextEditor editor) {
    final byte[] text = editor.text();
    final int pos = editor.pos();
    return Token.string(text, 0, pos) + '|' + Token.string(text, pos, text.length - pos);
  }

  /** The text surrounded by a bracket or quote stays selected. */
  @Test public void surroundSelection() {
    final TextEditor editor = editor("abcd");
    editor.select(3, 1);
    assertTrue(editor.surround('('));
    assertEquals(4, editor.start());
    assertEquals(2, editor.end());
    assertEquals(2, editor.pos());
  }

  /**
   * Surrounds the selected text with the specified character.
   * @param string text
   * @param start start of the selection
   * @param end end of the selection
   * @param ch typed character
   * @return new text
   */
  private static String surround(final String string, final int start, final int end,
      final char ch) {
    final TextEditor editor = editor(string);
    editor.select(start, end);
    editor.surround(ch);
    return Token.string(editor.text());
  }

  /** Typing and deleting at multiple carets. */
  @Test public void multipleCarets() {
    final TextEditor editor = editor("ab\ncd\nef");
    editor.pos(1);
    editor.addCaret(4);
    editor.addCaret(7);
    assertTrue(editor.multiple());
    editor.forEach(() -> editor.insert("x"));
    assertEquals("axb\ncxd\nexf", Token.string(editor.text()));
    assertEquals(10, editor.pos());
    editor.forEach(editor::deletePrev);
    editor.forEach(editor::deletePrev);
    assertEquals("b\nd\nf", Token.string(editor.text()));
    editor.forEach(() -> editor.lineEnd(false));
    editor.forEach(() -> editor.insert(";"));
    assertEquals("b;\nd;\nf;", Token.string(editor.text()));
    // carets that meet are merged
    editor.forEach(() -> editor.moveTo(0, false));
    assertFalse(editor.multiple());
  }

  /** Position of the caret after edits. */
  @Test public void edits() {
    final ArrayList<Edit> edits = new ArrayList<>(List.of(new Edit(1, 3, Token.token("X")),
      new Edit(4, 4, Token.token("YZ"))));
    // abcdef -> aXdYZef
    for(final int[] pos : new int[][] { { 0, 0 }, { 1, 1 }, { 2, 2 }, { 3, 2 }, { 4, 3 },
      { 5, 6 }, { 6, 7 } }) {
      final TextEditor editor = editor("abcdef");
      editor.pos(pos[0]);
      assertTrue(editor.apply(edits));
      assertEquals("aXdYZef", Token.string(editor.text()));
      assertEquals(pos[1], editor.pos());
    }
  }

  /** Position of the caret after cleanups. */
  @Test public void cleanUp() {
    // quotes: caret before, inside and after the string
    cleanUp("|\"abc\" + 1", "|'abc' + 1", XQueryCleanup::quotes);
    cleanUp("\"ab|c\" + 1", "'ab|c' + 1", XQueryCleanup::quotes);
    cleanUp("\"abc\"| + \"d\"", "'abc'| + 'd'", XQueryCleanup::quotes);
    cleanUp("\"a\" + \"b|c\"", "'a' + 'b|c'", XQueryCleanup::quotes);
    // characters are not split
    cleanUp("\"\"\"\u00e4|\u00e4\"", "'\"\u00e4|\u00e4'", XQueryCleanup::quotes);

    // documentation: caret at the start of and inside a declaration, and inside a comment
    final String func = "declare function local:f($a) { $a };\nlocal:f(1)";
    final String doc = "(:~\n : TODO\n :)\n(:~\n : A.\n : @param $a TODO\n : @return B.\n :)\n";
    final String old = "(:~\n : TODO\n :)\n(:~\n : A.\n : @return B.\n :)\n";
    cleanUp(old + '|' + func, doc + '|' + func, XQueryCleanup::docs);
    cleanUp(old + func.replace("{ $a", "{ |$a"), doc + func.replace("{ $a", "{ |$a"),
      XQueryCleanup::docs);
    cleanUp(old.replace("B.", "B|.") + func, doc.replace("B.", "B|.") + func, XQueryCleanup::docs);
    cleanUp(old.replace("A.", "A|.") + func, doc.replace("A.", "A|.") + func, XQueryCleanup::docs);
    // new comments are inserted before the caret
    for(final String query : List.of('|' + func, func.replace("\nlocal", "\n|local"))) {
      final TextEditor editor = cleaned(query, XQueryCleanup::docs);
      final String text = Token.string(editor.text());
      assertTrue(text.startsWith("(:~"), text);
      assertEquals(query.substring(query.indexOf('|') + 1), text.substring(editor.pos()));
    }

    // imports: the caret follows its line
    final String a = "import module namespace a = 'a';", b = "import module namespace b = 'b';";
    final String body = "\n\na:x(), b:x()";
    cleanUp(b.replace("space b", "space |b") + '\n' + a + body,
      a + '\n' + b.replace("space b", "space |b") + body, XQueryCleanup::imports);
    cleanUp(b + '\n' + a + body.replace("b:x", "b:|x"),
      a + '\n' + b + body.replace("b:x", "b:|x"), XQueryCleanup::imports);
  }

  /**
   * Checks the text and the position of the caret after a cleanup.
   * @param query query with a vertical bar at the caret
   * @param expected expected query with a vertical bar at the caret
   * @param cleanup cleanup
   */
  private static void cleanUp(final String query, final String expected,
      final Function<XQueryCleanup, List<Edit>> cleanup) {
    final TextEditor editor = cleaned(query, cleanup);
    final byte[] text = editor.text();
    final int pos = editor.pos();
    assertEquals(expected, Token.string(Token.substring(text, 0, pos)) + '|' +
      Token.string(Token.substring(text, pos)));
  }

  /**
   * Returns an editor with a cleaned up query.
   * @param query query with a vertical bar at the caret
   * @param cleanup cleanup
   * @return editor
   */
  private static TextEditor cleaned(final String query,
      final Function<XQueryCleanup, List<Edit>> cleanup) {
    final int pos = query.indexOf('|');
    final TextEditor editor = editor(query.substring(0, pos) + query.substring(pos + 1));
    editor.pos(Token.token(query.substring(0, pos)).length);
    for(final Edit edit : cleanup.apply(new XQueryCleanup(new XQueryCode(editor.text()))).
        reversed()) editor.apply(List.of(edit));
    return editor;
  }

  /** Remarks are only returned for the text they were assigned to. */
  @Test public void remarks() {
    final byte[] text = Token.token("a\nb\n");
    final TextEditor editor = new TextEditor(EditorOptions.DEFAULTS);
    editor.text(text);
    final Remark a = new Remark(null, "A", Severity.INFO);
    final Remark c = new Remark(null, "C", Severity.ERROR);
    editor.remarks(Map.of(1, a, 3, c, 9, a));
    assertEquals(a, editor.remark(0));
    assertNull(editor.remark(2));
    assertEquals(c, editor.remark(4));
    editor.text(Token.token("b\nb\n"));
    assertNull(editor.remark(0));
    editor.text(text);
    assertEquals(a, editor.remark(0));
    editor.remarks(Map.of());
    assertNull(editor.remark(0));
    assertEquals(new Remark(null, "A\nC", Severity.ERROR), a.merge(c));
    final Remark w = new Remark(null, "W", Severity.WARNING);
    assertEquals(new Remark(null, "W\nA", Severity.WARNING), w.merge(a));
    assertEquals(new Remark(null, "C\nW", Severity.ERROR), c.merge(w));
  }

  /** Position of the caret after a variable has been renamed. */
  @Test public void rename() {
    final String text = "let $ab := 1 return $ab + 1", renamed = "let $abcd := 1 return $abcd + 1";
    final List<int[]> names = List.of(new int[] { 5, 7 }, new int[] { 21, 23 }),
      changed = List.of(new int[] { 5, 9 }, new int[] { 23, 27 });
    // before, inside and after names
    for(final int[] pos : new int[][] { { 0, 0 }, { 5, 5 }, { 6, 6 }, { 7, 9 }, { 12, 14 },
        { 22, 24 }, { 27, 31 } }) {
      final TextEditor editor = editor(text);
      editor.pos(pos[0]);
      assertTrue(editor.apply(Edit.get(names, Token.token("abcd"))));
      assertEquals(renamed, Token.string(editor.text()));
      assertEquals(pos[1], editor.pos());
      // shorter names
      editor.pos(pos[1]);
      assertTrue(editor.apply(Edit.get(changed, Token.token("ab"))));
      assertEquals(text, Token.string(editor.text()));
      assertEquals(pos[0], editor.pos());
    }
    assertFalse(editor(text).apply(Edit.get(names, Token.token("ab"))));
  }

  /** Adding carets for the occurrences of the selected text. */
  @Test public void occurrences() {
    final TextEditor editor = editor("$a + $ab + $a");
    editor.pos(1);
    // select word, add the next occurrences, which wrap around
    editor.nextOccurrence();
    assertEquals("a", editor.selected());
    editor.nextOccurrence();
    editor.nextOccurrence();
    editor.nextOccurrence();
    assertEquals(2, editor.carets().length);
    editor.forEach(() -> {
      editor.delete();
      editor.insert("x");
    });
    assertEquals("$x + $xb + $x", Token.string(editor.text()));

    // remove the caret that was added last
    editor.select(1, 2);
    editor.allOccurrences();
    assertEquals(2, editor.carets().length);
    editor.prevOccurrence();
    assertEquals(1, editor.carets().length);
    editor.singleCaret();
    assertFalse(editor.multiple());

    // a text change from outside discards secondary carets
    editor.allOccurrences();
    editor.text(Token.token("x"));
    assertFalse(editor.multiple());
  }

  /** Adding and removing carets in adjacent rows. */
  @Test public void cloneCaret() {
    final TextEditor editor = editor("ab\ncd\nef");
    editor.pos(1);
    editor.cloneCaret(4);
    editor.cloneCaret(7);
    assertEquals(2, editor.carets().length);
    assertEquals(7, editor.pos());
    // moving back removes the primary caret
    editor.cloneCaret(4);
    assertEquals(1, editor.carets().length);
    assertEquals(4, editor.pos());
    // first or last row: no caret is added
    editor.cloneCaret(4);
    assertEquals(1, editor.carets().length);
  }

  /** Copying and pasting at multiple carets. */
  @Test public void copyPaste() {
    // selections are joined in text order
    final TextEditor editor = editor("ab\ncd\nef");
    editor.pos(0);
    editor.cloneCaret(3);
    editor.forEach(editor::selectWord);
    assertEquals("ab\ncd", editor.selectedAll());

    // lines are distributed if their number matches the number of carets
    editor.paste("1\n2");
    assertEquals("1\n2\nef", Token.string(editor.text()));
    editor.paste("x");
    assertEquals("1x\n2x\nef", Token.string(editor.text()));

    // carets without selection contribute empty lines
    final TextEditor column = editor("abc\n\nghi");
    column.columns(new IntList(new int[] { 1, 4, 6 }), new IntList(new int[] { 2, 4, 7 }));
    assertEquals("b\n\nh", column.selectedAll());
    column.paste("x\ny\nz");
    assertEquals("axc\ny\ngzi", Token.string(column.text()));

    // a selection of a secondary caret counts if the primary one has none
    final TextEditor empty = editor("abc\ndef\n");
    empty.columns(new IntList(new int[] { 1, 5, 8 }), new IntList(new int[] { 2, 6, 8 }));
    assertFalse(empty.isSelected());
    assertTrue(empty.anySelected());
  }

  /** Line commands at multiple carets. */
  @Test public void lineCommands() {
    // one caret per line is kept
    final TextEditor editor = editor("ab\ncd\nef");
    editor.pos(0);
    editor.addCaret(1);
    editor.addCaret(3);
    editor.caretPerLine();
    assertEquals(1, editor.carets().length);
    editor.forEach(editor::duplLines);
    assertEquals("ab\nab\ncd\ncd\nef", Token.string(editor.text()));

    final TextEditor comment = editor("a\nb");
    comment.pos(0);
    comment.addCaret(2);
    comment.forEach(() -> comment.comment(new SyntaxXQuery()));
    assertEquals("(: a :)\n(: b :)", Token.string(comment.text()));
  }

  /** A line with two carets is unindented once. */
  @Test public void lineIndent() {
    final TextEditor indent = editor("    ab");
    indent.pos(4);
    indent.addCaret(5);
    indent.forEachLine(() -> indent.indent(new StringBuilder("\t"), true));
    assertEquals("  ab", Token.string(indent.text()));
  }

  /** Edits at a caret that remove the positions of other carets. */
  @Test public void overlappingEdits() {
    final TextEditor editor = editor("abcdef");
    editor.pos(2);
    editor.addCaret(4);
    editor.forEach(() -> editor.delete(false, false));
    assertEquals("ef", Token.string(editor.text()));

    final TextEditor words = editor("ab cd");
    words.pos(4);
    words.addCaret(5);
    words.forEach(() -> words.delete(true, false));
    assertTrue(words.pos() <= words.size());

    // forward deletion removes the position of a caret that has already been processed
    final TextEditor next = editor("xx ab cd ef");
    next.pos(3);
    next.addCaret(4);
    next.forEach(() -> next.delete(true, true));
    assertEquals(3, next.pos());
    for(final TextEditor.Caret c : next.carets()) assertEquals(3, c.pos());

    // deleted text that repeats the remaining text
    final TextEditor repeat = editor("ababab");
    repeat.pos(1);
    repeat.addCaret(4);
    repeat.forEach(() -> repeat.delete(false, false));
    assertEquals("ab", Token.string(repeat.text()));
  }

  /** Column selections. */
  @Test public void columns() {
    final TextEditor editor = editor("abc\ndef\ng");
    editor.columns(new IntList(new int[] { 1, 5, 9 }), new IntList(new int[] { 2, 6, 9 }));
    assertEquals(2, editor.carets().length);
    assertEquals(9, editor.pos());
    editor.forEach(() -> editor.toCase(TextEditor.Case.UPPER));
    assertEquals("aBc\ndEf\ng", Token.string(editor.text()));
  }

  /**
   * Returns an editor for the specified text.
   * @param string text
   * @return editor
   */
  private static TextEditor editor(final String string) {
    final TextEditor editor = new TextEditor(EditorOptions.DEFAULTS);
    editor.text(Token.token(string));
    return editor;
  }
}
