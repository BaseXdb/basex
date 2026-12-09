package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import org.basex.gui.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for parser-derived editor navigation.
 *
 * @author BaseX Team, BSD License
 */
public final class XQueryNavigationTest {
  /** Delimiters between literal text and code pair in both directions. */
  @Test public void delimiters() {
    pair("<a>|{ (1, 2) |}</a>");
    pair("<a v=\"|{ local:f(')'), (1, 2) |}\"/>");
    pair("`x|{ [1, 2] |}y`");
    pair("``[x`|{ local:f(1) |}`y]``");
    pair("'\u00e9\u2014\ud83d\ude00',\r\nlocal:f|(')', 2|)");
  }

  /** Calls are found in current text, including incomplete calls and recovered code. */
  @Test public void calls() {
    call("local:f(|", "local:f", 0);
    call("local:f(1, |", "local:f", 1);
    call("local:f(<a>(,)</a>, (: , :) |2)", "local:f", 1);
    call("<a v=\"{ local:f('x,y', |$x) }\"/>", "local:f", 1);
    call("local:outer(1 + ) local:inner(1, |", "local:inner", 1);
    final TextEditor editor = editor("local:outer(1 + ) (1, ");
    editor.pos(editor.size());
    assertNull(editor.call(syntax()));
  }

  /** Selection uses enclosed expressions and never crosses an unknown region. */
  @Test public void selection() {
    final String query = "<a>{(1, 2)}</a>";
    final TextEditor editor = editor(query);
    final Syntax syntax = syntax();
    editor.select(query.indexOf('1'), query.indexOf('2') + 1);
    assertArrayEquals(new int[] { query.indexOf('('), query.indexOf(')') + 1 },
      editor.enclosing(syntax));
    editor.select(query.indexOf('('), query.indexOf(')') + 1);
    assertArrayEquals(new int[] { query.indexOf('{'), query.indexOf('}') + 1 },
      editor.enclosing(syntax));

    final TextEditor recovered = editor("1 + ) [1, 2]");
    recovered.select(7, 11);
    assertArrayEquals(new int[] { 6, 12 }, recovered.enclosing(syntax));
    final TextEditor separate = editor("(1 + ) value");
    separate.select(7, separate.size());
    assertNull(separate.enclosing(syntax));
  }

  /** Name lookups cannot extend from known code into an uncertain prefix. */
  @Test public void unknownNames() {
    final Syntax syntax = syntax();
    final TextEditor editor = editor("1value");
    editor.pos(2);
    assertNull(editor.enclosing(syntax));
    editor.expandSelection(syntax);
    assertFalse(editor.isSelected());
    assertEquals(2, editor.pos());
    final TextEditor call = editor("1local:f(");
    call.pos(call.size());
    assertNull(call.call(syntax));
  }

  /** Fake calls and brackets inside unfinished literals are ignored. */
  @Test public void uncertain() {
    for(final String prefix : new String[] { "<a v=\"", "<a>", "<a><![CDATA[", "<!--",
      "<?pi ", "`", "``[", "Q{" }) {
      final TextEditor editor = editor(prefix + "declare function local:fake() (1, 2);");
      final Syntax syntax = syntax();
      final int pos = prefix.length() + "declare function local:fake() ".length();
      editor.pos(pos);
      assertEquals(pos, editor.bracket(syntax), prefix);
      final int[] range = editor.enclosing(syntax);
      if(range != null) assertArrayEquals(new int[] { 0, editor.size() }, range, prefix);
      editor.pos(pos + 1);
      assertNull(editor.call(syntax), prefix);
    }
  }

  /** Large documents need an existing background result for navigation. */
  @Test public void large() {
    final TextEditor editor = editor(" ".repeat(17000) + "(1, 2)");
    final SyntaxXQuery syntax = syntax();
    editor.pos(17000);
    assertEquals(17000, editor.bracket(syntax));
    assertNull(editor.enclosing(syntax));
    assertNull(editor.call(syntax));
    assertFalse(editor.splitLines(syntax));
    syntax.analysis(XQueryColors.analyze(editor.text(), () -> false));
    assertEquals(editor.size() - 1, editor.bracket(syntax));
  }

  /**
   * Checks a function call at a marked caret position.
   * @param query query with a vertical bar marking the caret
   * @param name function name
   * @param argument argument index
   */
  private static void call(final String query, final String name, final int argument) {
    final int pos = Token.token(query.substring(0, query.indexOf('|'))).length;
    final TextEditor editor = editor(query.replace("|", ""));
    editor.pos(pos);
    final TextEditor.Call call = editor.call(syntax());
    assertNotNull(call, query);
    assertEquals(name,
      Token.string(editor.text(), call.start(), call.end() - call.start()), query);
    assertEquals(argument, call.arg(), query);
  }

  /**
   * Checks a bracket pair marked by two vertical bars.
   * @param query query
   */
  private static void pair(final String query) {
    final int first = Token.token(query.substring(0, query.indexOf('|'))).length;
    final int last = Token.token(
      query.substring(0, query.lastIndexOf('|')).replace("|", "")).length;
    final TextEditor editor = editor(query.replace("|", ""));
    final Syntax syntax = syntax();
    editor.pos(first);
    assertEquals(last, editor.bracket(syntax), query);
    editor.pos(last);
    assertEquals(first, editor.bracket(syntax), query);
  }

  /**
   * Creates an editor.
   * @param query query
   * @return editor
   */
  private static TextEditor editor(final String query) {
    final TextEditor editor = new TextEditor(EditorOptions.DEFAULTS);
    editor.text(Token.token(query));
    return editor;
  }

  /**
   * Creates an XQuery syntax.
   * @return syntax
   */
  private static SyntaxXQuery syntax() {
    final SyntaxXQuery syntax = new SyntaxXQuery();
    syntax.init(GUIConstants.textColor);
    return syntax;
  }
}
