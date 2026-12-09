package org.basex.gui.text;

import static org.basex.gui.text.XQueryColors.Kind.*;
import static org.basex.util.Token.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

import org.basex.gui.text.XQueryColors.*;
import org.junit.jupiter.api.*;

/**
 * Tests for parser-derived XQuery colors.
 *
 * @author BaseX Team, BSD License
 */
public final class XQueryColorsTest {
  /** Provisional painting retains only whole spans in unchanged text. */
  @Test public void rebase() {
    final byte[] before = token("'\u00e9', $x"), after = token("'\u00e9\ud83d\ude00', $x");
    final Span[] spans = parse(before, () -> false);
    final Span[] rebased = XQueryColors.rebase(spans, before, after);
    assertEquals(1, rebased.length);
    assertEquals(VAR, rebased[0].kind());
    assertEquals("$x", string(after, rebased[0].start(), rebased[0].end() - rebased[0].start()));
    assertEquals(0, XQueryColors.rebase(spans, before, token(" ")).length);
    assertSame(spans, XQueryColors.rebase(spans, before, before.clone()));
  }

  /** Keywords in the role of names. */
  @Test public void names() {
    check("let $for := <return a=\"1\"/> return $for",
        KWD + ":let", VAR + ":$for", OPR + "::=", "TAG:<", ELM + ":return",
        ATR + ":a", OPR + ":=", STR + ":\"1\"", "TAG:/>", KWD + ":return",
        VAR + ":$for");
    check("declare function local:f($a as xs:integer) { fn:count($a) + 1 }",
        KWD + ":declare", KWD + ":function", FNC + ":local:f", VAR + ":$a",
        KWD + ":as", TYP + ":xs:integer", FNC + ":fn:count", VAR + ":$a", OPR + ":+",
        NUM + ":1");
    check("declare function Q{}map() { Q{urn:x}for() };",
        KWD + ":declare", KWD + ":function", FNC + ":Q{}map", FNC + ":Q{urn:x}for");
    check("/return/@for", OPR + ":/", ATR + ":return", OPR + ":/@", ATR + ":for");
  }

  /** Wildcards are operators in paths, names and catch clauses. */
  @Test public void wildcards() {
    check("$p/*, @*, file:*", VAR + ":$p", OPR + ":/*", OPR + ":@*",
        OPR + ":file:*");
    check("try { 1 } catch * { 2 }", KWD + ":try", NUM + ":1", KWD + ":catch",
        OPR + ":*", NUM + ":2");
  }

  /** References retain their distinct GUI color inside string literals. */
  @Test public void references() {
    check("('a&amp;b', \"x&#65;y\", '\u00e9&#x1F600;\ud83d\ude00')",
        STR + ":'a", Kind.REF + ":&amp;",
        STR + ":b'", STR + ":\"x", Kind.REF + ":&#65;", STR + ":y\"", STR + ":'\u00e9",
        Kind.REF + ":&#x1F600;", STR + ":\ud83d\ude00'");
    check("'&amp;&lt;'", STR + ":'", Kind.REF + ":&amp;&lt;", STR + ":'");
    check("'&unfinished", STR + ":'&unfinished");
    check("<a x='&lt;'/>", "TAG:<", ELM + ":a", ATR + ":x", OPR + ":=", STR + ":'",
        Kind.REF + ":&lt;", STR + ":'", "TAG:/>");
  }

  /** Strings and nested constructors. */
  @Test public void constructors() {
    check("<a x=\"a{<b/>}b\">it's {$v}</a>", "TAG:<", ELM + ":a", ATR + ":x",
        OPR + ":=", STR + ":\"a", "TAG:<", ELM + ":b", "TAG:/>", STR + ":b\"",
        "TAG:>", VAR + ":$v", "TAG:</", ELM + ":a", "TAG:>");
    check("<a><!-- comment --><![CDATA[text]]><?pi data?></a>", "TAG:<", ELM + ":a",
        "TAG:>", CMT + ":<!-- comment -->", "TAG:<![CDATA[", STR + ":text", "TAG:]]><?",
        KWD + ":pi", STR + ":data", "TAG:?></", ELM + ":a", "TAG:>");
    check("('(: text :)', \"a\"\"b\", 0xFF, 1.5e2)", STR + ":'(: text :)'",
        STR + ":\"a\"\"b\"", NUM + ":0xFF", NUM + ":1.5e2");
  }

  /** Comments are recognized only in gaps between terminals. */
  @Test public void comments() {
    check("(: outer (: inner :)\n :)1", CMT + ":(: outer (: inner :)\n :)", NUM + ":1");
    check("(: unfinished", CMT + ":(: unfinished");
    check("<a>(: text :)</a>", "TAG:<", ELM + ":a", "TAG:>", "TAG:</", ELM + ":a",
        "TAG:>");
  }

  /** Markup in comments, strings and element text keeps its surrounding context. */
  @Test public void markupText() {
    check("(: a <b>x</b> c :) 1 + 2", CMT + ":(: a <b>x</b> c :)", NUM + ":1",
        OPR + ":+", NUM + ":2");
    check("\"x</a>\" || 1 + $y", STR + ":\"x</a>\"", OPR + ":||", NUM + ":1",
        OPR + ":+", VAR + ":$y");
    check("<a>(: not comment :)</a>, $z", "TAG:<", ELM + ":a", "TAG:>", "TAG:</",
        ELM + ":a", "TAG:>", VAR + ":$z");
  }

  /** Attribute expressions retain their code and literal contexts. */
  @Test public void attributeExpressions() {
    final String first = "<g t=\"{$x}z\">{$svg}</g>";
    check(first, VAR, "$x", "$svg");
    check(first, Kind.STR, "\"", "z\"");
    final String second = "<g t=\"{$x} {$y}\">{$svg}</g>";
    check(second, VAR, "$x", "$y", "$svg");
    check(second, Kind.STR, "\"", " ", "\"");
    final String third = "<g t=\"a({$x}, {$y})\">{$svg}</g>";
    check(third, VAR, "$x", "$y", "$svg");
    check(third, Kind.STR, "\"a(", ", ", ")\"");

    final String comment = "<a v=\"{ (: c :) $x }\">{$s}</a>, $y";
    check(comment, Kind.CMT, "(: c :)");
    check(comment, VAR, "$x", "$s", "$y");
    final String call = "<a v=\"{ f((: c > :) $x) }\"/>, $y";
    check(call, Kind.CMT, "(: c > :)");
    check(call, VAR, "$x", "$y");
    check(call, Kind.FNC, "f");
    final String literal = "<a v=\"{ 's', $x }\"/>";
    check(literal, Kind.STR, "\"", "'s'", "\"");
    check(literal, VAR, "$x");

    final String predicate = "<a v=\"{ $p[. < $q], (: c :) if ($x) then 1 else 2 }\"/>";
    check(predicate, VAR, "$p", "$q", "$x");
    check(predicate, Kind.KWD, "if", "then", "else");
    check(predicate, Kind.NUM, "1", "2");
    check(predicate, Kind.CMT, "(: c :)");
    final String nested = "<a v=\"{ <b c=\"{$z}\">{$w}</b>, $x }\">{$s}</a>, $y";
    check(nested, VAR, "$z", "$w", "$x", "$s", "$y");
    check(nested, Kind.ELM, "a", "b", "b", "a");
    check(nested, Kind.STR, "\"", "\"", "\"", "\"");
  }

  /** Escaped braces do not open or close attribute expressions. */
  @Test public void escapedBraces() {
    for(final String value : new String[] { "{{x}}", "x{{y}}z" }) {
      final String query = "<a v=\"" + value + "\">{$s}</a>";
      check(query, Kind.STR, '"' + value + '"');
      check(query, VAR, "$s");
    }
    final String attribute = "<a v=\"{ $x }{{y}}\">{$s}</a>";
    check(attribute, Kind.STR, "\"", "{{y}}\"");
    check(attribute, VAR, "$x", "$s");
    final String template = "`a{ $x }b{{c`, $y";
    check(template, Kind.STR, "`a", "b{{c`");
    check(template, VAR, "$x", "$y");
    check("<a>{{x}}{$s}</a>, $y", VAR, "$s", "$y");
  }

  /** Comparison operators are not constructor delimiters. */
  @Test public void comparisons() {
    for(final String operator : new String[] { "<<", ">>", "<" }) {
      final String query = "$a " + operator + " $b, $c";
      check(query, VAR, "$a", "$b", "$c");
      check(query, Kind.OPR, operator);
      check(query, Kind.TAG);
      check(query, Kind.ELM);
    }
    check("$a < $b and $c", VAR, "$a", "$b", "$c");
    check("$a < $b and $c", Kind.KWD, "and");
    check("$a<$b", VAR + ":$a", OPR + ":<", VAR + ":$b");
  }

  /** Incomplete input retains recognized tokens without requiring a complete module. */
  @Test public void incomplete() {
    check("\"unterminated string return 1", STR + ":\"unterminated string return 1");
    check("(: open comment for $x in 1", CMT + ":(: open comment for $x in 1");
    check("<a>{ $x", VAR, "$x");
    check("let $x := 1 return", VAR, "$x");
    check("let $x := 1 return", Kind.NUM, "1");
    final String error = "1 + ) for $x in 2 return $x";
    check(error, Kind.KWD, "for", "in", "return");
    check(error, VAR, "$x", "$x");
    check(error, Kind.NUM, "1", "2");
    check("`unfinished { $x } text", Kind.STR, "`unfinished ", " text");
    check("`unfinished { $x } text", VAR, "$x");
    check("<a><![CDATA[unfinished for $x", VAR);
    check("<a><![CDATA[unfinished for $x", Kind.KWD);
    check("<a><![CDATA[unfinished for $x", Kind.STR, "unfinished for $x");
    for(final String ending : new String[] { "", "]", "]]" }) {
      check("<a><![CDATA[(: $x" + ending, Kind.STR, "(: $x" + ending);
      check("<a><![CDATA[(: $x" + ending, Kind.CMT);
    }
  }

  /** Useful colors remain while typing and after errors. */
  @Test public void recovery() {
    check("fn:count(", FNC + ":fn:count");
    check("'(: unfinished", STR + ":'(: unfinished");
    check("\"(: unfinished", STR + ":\"(: unfinished");
    check("1 + 'a''(: unfinished", NUM + ":1", OPR + ":+", STR + ":'a''(: unfinished");
    check("'&invalid;(: string :)' + 1", STR + ":'", Kind.REF + ":&invalid;",
        STR + ":(: string :)'", OPR + ":+", NUM + ":1");
    final String query = "let $x := (1, 2 return $x ; for $y in 3 return $y";
    final ArrayList<String> spans = show(query);
    assertEquals(List.of(KWD + ":for", VAR + ":$y", KWD + ":in", NUM + ":3",
        KWD + ":return", VAR + ":$y"), spans.subList(spans.size() - 6, spans.size()));
    assertNotNull(parse(token("} ".repeat(10000)), () -> false));
  }

  /** BaseX extensions use the same grammar as query execution. */
  @Test public void extensions() {
    check("switch(1) { case 1 return 2 }", KWD + ":switch", NUM + ":1", KWD + ":case",
        NUM + ":1", KWD + ":return", NUM + ":2");
    check("$a =?> f(1)", VAR + ":$a", OPR + ":=?>", FNC + ":f", NUM + ":1");
    check("element return { attribute for { 1 } }", KWD + ":element", ELM + ":return",
        KWD + ":attribute", ATR + ":for", NUM + ":1");
  }

  /** Offsets refer to UTF-8 bytes, including text after supplementary characters. */
  @Test public void unicode() {
    final String query = "<\u00e9>\u2014\ud83d\ude00e\u0301</\u00e9>\r\n + $\u00e9";
    final byte[] text = token(query);
    final Span[] spans = parse(text, () -> false);
    int last = 0;
    for(final Span span : spans) {
      assertTrue(span.start() >= last);
      assertTrue(span.end() > span.start() && span.end() <= text.length);
      assertTrue(text[span.start()] >= -64);
      assertTrue(span.end() == text.length || text[span.end()] >= -64);
      last = span.end();
    }
    final Span variable = spans[spans.length - 1];
    assertEquals(VAR, variable.kind());
    assertEquals(text.length - token("$\u00e9").length, variable.start());
    assertEquals("$\u00e9", string(text, variable.start(), variable.end() - variable.start()));
    assertArrayEquals(new Span[] { new Span(0, 11, Kind.STR), new Span(14, 15, Kind.OPR),
        new Span(16, 18, VAR) },
        parse(token("'\u00e9\u2014\ud83d\ude00'\r\n + $x"), () -> false));
  }

  /** Superseded analyses stop without publishing partial colors. */
  @Test public void cancellation() {
    assertNull(parse(token("1"), () -> true));
    final AtomicInteger calls = new AtomicInteger();
    assertNull(parse(token("(1, 2, 3)"), () -> calls.incrementAndGet() > 3));
    assertEquals(0, parse(EMPTY, () -> false).length);
  }

  /**
   * Collects colored byte ranges.
   * @param text UTF-8 text
   * @param obsolete cancellation check
   * @return ranges, or {@code null} if superseded
   */
  private static Span[] parse(final byte[] text, final BooleanSupplier obsolete) {
    final XQueryAnalysis result = XQueryColors.analyze(text, obsolete);
    return result == null ? null : result.colors;
  }

  /**
   * Compares colored spans.
   * @param query query
   * @param expected expected spans
   */
  private static void check(final String query, final String... expected) {
    assertEquals(Arrays.asList(expected), show(query), query);
  }

  /**
   * Compares the texts of spans of one kind.
   * @param query query
   * @param kind kind
   * @param expected expected texts
   */
  private static void check(final String query, final Kind kind, final String... expected) {
    final byte[] text = token(query);
    final ArrayList<String> actual = new ArrayList<>();
    for(final Span span : parse(text, () -> false)) {
      if(span.kind() == kind) actual.add(string(text, span.start(), span.end() - span.start()));
    }
    assertEquals(Arrays.asList(expected), actual, query);
  }

  /**
   * Returns the kinds and texts of colored spans.
   * @param query query
   * @return spans
   */
  private static ArrayList<String> show(final String query) {
    final byte[] text = token(query);
    final ArrayList<String> result = new ArrayList<>();
    for(final Span span : parse(text, () -> false)) {
      result.add(span.kind() + ":" + string(text, span.start(), span.end() - span.start()));
    }
    return result;
  }
}
