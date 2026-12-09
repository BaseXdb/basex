package org.basex.gui.text;

import static org.basex.gui.text.SyntaxMarkup.*;
import static org.basex.gui.text.SyntaxXQuery.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.gui.*;
import org.basex.query.parse.gen.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for parser-derived lexical contexts.
 *
 * @author BaseX Team, BSD License
 */
public final class XQueryAnalysisTest {
  /** Tolerant contexts retain the grammatical roles of the original input. */
  @Test public void recoveryRoles() {
    final String query = "return if ($a) { 1 }\n(: c :)\nelse { 2 }";
    final XQueryAnalysis analysis = XQueryAnalysis.parse(Token.token(query), () -> false);
    assertEquals(XQueryColors.Kind.KWD, analysis.kind(query.indexOf("else")));
  }

  /** Nested initial clauses stop at their own return keyword, using byte offsets. */
  @Test public void flworPrefixes() {
    final String query = "('\u00e9\ud83d\ude00', for $a in (for $b in 1 return $b) " +
      "let $c := (let $d := 2 return $d) return $a)";
    final XQueryAnalysis analysis = XQueryAnalysis.parse(Token.token(query), () -> false);
    for(final String name : new String[] { "for $a", "for $b", "let $c", "let $d" }) {
      final int start = Token.token(query.substring(0, query.indexOf(name))).length;
      final String returned = name.endsWith("$b") ? "return $b" :
        name.endsWith("$d") ? "return $d" : "return $a";
      final int end = Token.token(query.substring(0, query.indexOf(returned))).length;
      final XQueryAnalysis.Construct scope =
        analysis.construct(Sym.FLWORExpr, start);
      assertNotNull(scope, name);
      assertEquals(end, scope.end(), name);
    }
  }

  /** Grammar-directed completion retains context in unfinished constructs. */
  @Test public void tolerant() {
    for(final String query : new String[] {
      "let $x := 1 return <a>{ $", "let $x := 1 return <a b='{ $x", "fn:",
      "declare function f($x) { <a>{ $", "`a{ $x", "for $x in", "let $x :="
    }) {
      final XQueryAnalysis analysis = XQueryAnalysis.parse(Token.token(query), () -> false);
      assertNotNull(analysis);
      assertEquals(CODE, analysis.mode(analysis.text.length), query);
    }
    final byte[] text = Token.token("declare function f($x) { <a>{ $\n</a> };");
    final int pos = Token.indexOf(text, '\n');
    final XQueryAnalysis analysis = XQueryAnalysis.parse(text, () -> false).prefix(pos, 16384);
    assertEquals(CODE, analysis.mode(pos));
    assertEquals(CODE, analysis.mode(pos - 1));
  }

  /** Projected start tags retain offsets into the original input. */
  @Test public void projectedTags() {
    for(final String query : new String[] { "<a", "<a b", "<a b=", "<a b='x", "<a><b c" }) {
      final XQueryAnalysis analysis = XQueryAnalysis.parse(Token.token(query), () -> false);
      assertNotNull(analysis);
      assertTrue(analysis.tags.length > 0, query);
      for(final XQueryAnalysis.Tag tag : analysis.tags) {
        assertTrue(tag.start() <= tag.nameEnd(), query);
        assertTrue(tag.nameEnd() <= tag.end(), query);
        assertTrue(tag.end() <= analysis.text.length, query);
      }
    }
  }

  /** Editing a declaration retains validated facts and rebases byte offsets. */
  @Test public void incremental() {
    final StringBuilder module = new StringBuilder("module namespace m='u';\n");
    for(int f = 0; f < 1000; f++) {
      module.append("(:~ docs :) declare function m:f").append(f).append("($x) { $x + 1 };\n");
    }
    final String query = module.toString();
    final XQueryAnalysis original = XQueryAnalysis.parse(Token.token(query), () -> false);
    for(final String changed : new String[] {
      query.replace("m:f400($x) { $x + 1 }", "m:f400($x) { $x + 22 }"),
      query.replace("m:f400($x) { $x + 1 }", "m:f400($\u00e9) { $\u00e9 + 1 }"),
      query.replace("(:~ docs :) declare function m:f400",
        "(:~ \ud83d\ude00 @pa :) declare function m:f400")
    }) {
      final byte[] text = Token.token(changed);
      final XQueryAnalysis updated = original.update(text, 16384);
      assertNotNull(updated);
      final XQueryAnalysis full = XQueryAnalysis.parse(text, () -> false);
      assertEquals(syntax(full).declarations(text), syntax(updated).declarations(text));
      for(int p = 0; p <= text.length; p++) {
        assertEquals(full.mode(p), updated.mode(p), "byte " + p);
      }
    }
    assertNull(original.update(Token.token("(:" + query), 16384));
    assertNull(original.update(Token.token(query.replace("(:~ docs :) declare function m:f400",
      "(: open declare function m:f400")), 16384));
  }

  /** Delimiters have a context on either side. */
  @Test public void delimiters() {
    final XQueryAnalysis analysis = analyze("<a v=\"{$x}\">{$s}</a>");
    assertTrue(analysis.complete);
    final int[] positions = { 0, 1, 6, 7, 10, 11, 12, 13, 16, 17, 20 };
    final int[] modes = { CODE, TAG, ATTR_D, CODE, ATTR_D, TAG, CONTENT, CODE, CONTENT,
      ETAG, CODE };
    for(int p = 0; p < positions.length; p++) {
      assertEquals(modes[p], analysis.mode(positions[p]), "position " + positions[p]);
    }
  }

  /** Literal text is distinguished by grammar, including nested expressions. */
  @Test public void literals() {
    mode("(: a <b>x</b> c :) 1 + 2", "<b>", COMMENT);
    mode("\"x</a>\" || 1 + $y", "</a>", STRING_D);
    mode("<a>(: not comment :)</a>, $z", "not comment", CONTENT);
    mode("<g t=\"{$x}z\">{$svg}</g>", "$x", CODE);
    mode("<g t=\"{$x}z\">{$svg}</g>", "z", ATTR_D);
    mode("<g t=\"{$x} {$y}\">{$svg}</g>", "$y", CODE);
    mode("<g t=\"a({$x}, {$y})\">{$svg}</g>", "a(", ATTR_D);
    mode("<a v=\"{ (: c :) $x }\">{$s}</a>, $y", "c :)", COMMENT);
    mode("<a v=\"{ f((: c > :) $x) }\"/>, $y", "$x", CODE);
    mode("<a v=\"{ 's', $x }\"/>", "s", STRING_S);
    mode("<a v=\"{ $p[. < $q], if ($x) then 1 else 2 }\"/>", "$q", CODE);
    mode("<a v=\"{ <b c=\"{$z}\">{$w}</b>, $x }\">{$s}</a>, $y", "$w", CODE);
    mode("<a v=\"{ <b c=\"{$z}\">{$w}</b>, $x }\">{$s}</a>, $y", "$s", CODE);
    mode("<a v=\"{{x}}\">{$s}</a>", "x", ATTR_D);
    mode("<a v=\"x{{y}}z\">{$s}</a>", "y", ATTR_D);
    mode("<a v=\"{ $x }{{y}}\">{$s}</a>", "y", ATTR_D);
    mode("`a{ $x }b{{c`, $y", "$x", CODE);
    mode("`a{ $x }b{{c`, $y", "c", TEMPLATE);
    mode("``[a`{ $x }`b]``", "$x", CODE);
    mode("``[a`{ $x }`b]``", "b", CONSTRUCTOR);
    mode("<a>{{x}}{$s}</a>, $y", "x", CONTENT);
    mode("$a << $b, $c", "$b", CODE);
    mode("$a >> $b, $c", "$b", CODE);
    mode("$a < $b and $c", "$b", CODE);
    mode("$a<$b", "$b", CODE);
  }

  /** Reset, snapshot restoration and nonsequential scans retain both contexts. */
  @Test public void resume() {
    final XQueryAnalysis analysis = analyze("<a>{'x'}</a>");
    final SyntaxXQuery syntax = syntax(analysis);
    syntax.color(analysis.text, 0, 1);
    final int[] state = syntax.state();
    syntax.reset();
    syntax.state(state);
    syntax.color(analysis.text, 1, 2);
    assertEquals(TAG, syntax.modeBefore());
    assertEquals(TAG, syntax.modeAfter());
    syntax.reset();
    syntax.color(analysis.text, 5, 6);
    assertEquals(STRING_S, syntax.modeBefore());
    assertEquals(STRING_S, syntax.modeAfter());
  }

  /** UTF-8 boundaries and CRLF remain offsets into the original input. */
  @Test public void offsets() {
    final XQueryAnalysis analysis = analyze("'\u00e9\u2014\ud83d\ude00'\r\n, <a>\u00e9{$x}</a>");
    final int pos = Token.indexOf(analysis.text, '$');
    assertEquals(CODE, analysis.mode(pos));
    assertEquals(CONTENT, analysis.mode(pos - 1));
    assertEquals(CODE, analysis.mode(analysis.text.length));
  }

  /** Incomplete input explicitly marks uncertain contexts. */
  @Test public void incomplete() {
    for(final String query : new String[] { "\"unterminated string return 1",
      "<a>{ $x",
      "`unterminated { $x", "<a><![CDATA[ $x" }) {
      final XQueryAnalysis analysis = analyze(query);
      assertFalse(analysis.complete, query);
      assertEquals(XQueryAnalysis.UNKNOWN, analysis.mode(analysis.text.length), query);
    }
    final XQueryAnalysis comment = analyze("1 (: c (: nested open");
    assertEquals(COMMENT, comment.mode(comment.text.length));
    final XQueryAnalysis nested = analyze("1 (: outer (: inner :)");
    assertEquals(COMMENT, nested.mode(nested.text.length));
  }

  /** Syntax errors in code do not hide later declarations or incomplete calls. */
  @Test public void recovery() {
    final String query = "declare function local:a() { 1 + ) }; " +
      "declare function local:b() { <a>{ local:f(1, 2) }</a> }; local:b()";
    final XQueryAnalysis analysis = analyze(query);
    assertFalse(analysis.complete);
    assertEquals(XQueryAnalysis.UNKNOWN, analysis.mode(query.indexOf("+ )") + 2));
    assertEquals(CODE, analysis.mode(query.indexOf("declare function local:b")));
    assertEquals(CONTENT, analysis.mode(query.indexOf("<a>") + 3));
    assertEquals(CODE, analysis.mode(query.indexOf("local:f")));
    assertEquals(CODE, analysis.mode(analysis.text.length));
    for(final String incomplete : new String[] { "local:f(", "local:f(1,", "let $x := 1 return" }) {
      final XQueryAnalysis current = analyze(incomplete);
      assertFalse(current.complete);
      assertEquals(CODE, current.mode(current.text.length), incomplete);
    }
  }

  /** Recovery never resumes code inside an unfinished literal or constructor. */
  @Test public void unsafeRecovery() {
    for(final String opening : new String[] { "<a x=\"", "<a>", "<a><![CDATA[", "<!--",
      "<?pi ", "`", "``[", "(# pragma ", "Q{" }) {
      final String query = opening + "\ndeclare function local:fake() { (1, 2) };";
      final XQueryAnalysis analysis = analyze(query);
      assertFalse(analysis.complete, query);
      assertEquals(XQueryAnalysis.UNKNOWN, analysis.mode(query.indexOf("declare")), query);
    }
    final String query = "(: open\ndeclare function local:fake() { (1, 2) };";
    final XQueryAnalysis analysis = analyze(query);
    assertEquals(COMMENT, analysis.mode(query.indexOf("declare")));
    assertTrue(syntax(analysis).declarations(analysis.text).isEmpty());
  }

  /** Unreduced constructors cannot supply known context before the error position. */
  @Test public void unfinishedConstructors() {
    for(final String query : new String[] {
      "let $n := <X><A/><B/><C/</X>",
      "let $n := <gml:Polygon srsName=EPSG:4326><gml:exterior/></gml:Polygon>",
      "let $n := <gml:Polygon srsName=\"EPSG:4326><gml:exterior/></gml:Polygon>",
      "1 < 2, <a/>, <b v=\"{ <c x=\"broken }\" }\"/>",
      "``[a`{ <b v=\"broken }`b]``", "(# a", "(# a b", "(# a b #", "<?pi", "<!--" }) {
      final XQueryAnalysis analysis = analyze(query);
      assertFalse(analysis.complete, query);
      final String opening = query.startsWith("``[") ? "``[" :
        query.contains("(#") ? "(#" : query.startsWith("1 <") ? "<b" : "<";
      final int start = Token.token(query.substring(0, query.indexOf(opening))).length;
      assertEquals(XQueryAnalysis.UNKNOWN, analysis.mode(start), query);
    }
  }

  /** Grammar-valid names and QName arguments are not unterminated literals. */
  @Test public void ambiguousOpenings() {
    mode("attribute data-singQ{1}", "Q{", CODE);
    mode("$i(# a)", "# a", CODE);
    final String query = "$i(# a nvalid) else element { $key }";
    final XQueryAnalysis analysis = analyze(query);
    assertFalse(analysis.complete);
    assertEquals(CODE, analysis.mode(query.indexOf('(')));
    assertEquals(CODE, analysis.mode(query.indexOf('#')));
    assertEquals(CODE, analysis.mode(query.indexOf('a')));
  }

  /** Completed declarations survive a parser restart without a complete module tree. */
  @Test public void declarations() {
    final XQueryAnalysis analysis = analyze("module namespace m = 'm'; " +
      "declare function m:a() { 1 }; ) declare function m:b() { 2 }; " +
      "declare variable $m:v := 3;");
    assertFalse(analysis.complete);
    final ArrayList<Declaration> declarations = syntax(analysis).declarations(analysis.text);
    assertEquals(3, declarations.size());
    assertEquals("m:b", declarations.get(1).name());
    assertEquals("()", declarations.get(1).args());
    assertEquals(Token.string(analysis.text).indexOf("m:b"), declarations.get(1).pos());
  }

  /**
   * Checks the context of literal text or an expression.
   * @param query query
   * @param part substring
   * @param mode expected mode
   */
  private static void mode(final String query, final String part, final int mode) {
    final XQueryAnalysis analysis = analyze(query);
    assertTrue(analysis.complete, query);
    final int pos = Token.token(query.substring(0, query.indexOf(part))).length;
    assertEquals(mode, analysis.mode(pos), query + " at " + part);
  }

  /**
   * Analyzes a query.
   * @param query query
   * @return analysis
   */
  private static XQueryAnalysis analyze(final String query) {
    return XQueryColors.analyze(Token.token(query), () -> false);
  }

  /**
   * Creates the context adapter.
   * @param analysis analysis
   * @return syntax
   */
  private static SyntaxXQuery syntax(final XQueryAnalysis analysis) {
    final SyntaxXQuery syntax = new SyntaxXQuery();
    syntax.init(GUIConstants.textColor);
    syntax.analysis(analysis);
    return syntax;
  }
}
