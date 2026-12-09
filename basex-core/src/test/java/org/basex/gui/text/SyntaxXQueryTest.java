package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.*;
import java.io.*;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Function;

import org.basex.core.*;
import org.basex.gui.*;
import org.basex.io.*;
import org.basex.query.util.pkg.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the XQuery syntax highlighter ({@link SyntaxXQuery}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxXQueryTest {
  /** Default color. */
  private static final Color PLAIN = new Color(1, 0, 0);

  /** Assigns distinctive highlighting colors. */
  @BeforeAll public static void beforeAll() {
    GUIConstants.blue = new Color(2, 0, 0);
    GUIConstants.green = new Color(3, 0, 0);
    GUIConstants.purple = new Color(4, 0, 0);
    GUIConstants.cyan = new Color(5, 0, 0);
    GUIConstants.brown = new Color(6, 0, 0);
  }

  /** Reserved words, built-in functions and user-defined names. */
  @Test public void names() {
    // hyphenated names and QNames are highlighted as a whole
    check("analyze-string('')", "KKKKKKKKKKKKKK.SS.");
    check("string:ngrams(1)", "KKKKKKKKKKKKK.N.");
    check("xs:integer", "NNNNNNNNNN");
    // a dollar sign marks a variable if a name follows, possibly after whitespace ('$ x')
    check("$x", "VV");
    check("$ x", "V.V");
    // malformed variable tokens retain their parser recovery role
    check("$+", "VV");
    // declared and built-in function calls share the function role
    check("local:get-value()", "KKKKKKKKKKKKKKK..");
    check("for $x in 1", "KKK.VV.KK.N");
    check("let $x := 1", "KKK.VV....N");
    check("child::text()", "KKKKK..KKKK..");
    check("declare %updating function f() {}", "KKKKKKK.KKKKKKKKK.KKKKKKKK.K.....");
  }

  /** Path steps: names of built-in functions and reserved words are no keywords. */
  @Test public void steps() {
    // 'id', 'name' and 'count' are built-in functions, but here they are name tests
    check("@id", ".NN");
    check("//name", "..NNNN");
    check("$x/count", "VV.NNNNN");
    // 'text' and 'item' are reserved words, but here they are name tests
    check("$x/text", "VV.NNNN");
    check("$x/@item", "VV..NNNN");
    // map lookups and name tests of an axis step are no keywords either
    check("$m?key", "VV.NNN");
    // a lookup is glued to its name; a detached question mark is an occurrence indicator
    check("$x as xs:string? external", "VV...............NNNNNNNN");
    check("child::text", "KKKKK..NNNN");
    // function calls, node tests and axes are still highlighted
    check("count(1)", "KKKKK.N.");
    check("$x/text()", "VV.KKKK..");
    // the axis is highlighted, the name test is not
    check("$x/child::name", "VV.KKKKK..NNNN");
    check("count#1", "KKKKK.N");
    check("child::text()", "KKKKK..KKKK..");
    // a colon that does not belong to an axis must not suppress a keyword
    check("map { 'a': for $x in 1 }", "KKK...SSS..KKK.VV.KK.N..");
  }

  /** Numeric literals. */
  @Test public void numbers() {
    check("1.5 + 1e3", "NNN...NNN");
    check(".5", "NN");
    check("a.b", "NNN");
    // digit separators, exponents and hexadecimal digits belong to the literal
    check("10_000", "NNNNNN");
    check("1_000.000_1", "NNNNNNNNNNN");
    check("1.5e10", "NNNNNN");
    check("0xFF_FF", "NNNNNNN");
  }

  /** Comments. */
  @Test public void comments() {
    check("(: a :)1", "CCCCCCCN");
    // comments nest
    check("(: a (: b :) c :)1", "CCCCCCCCCCCCCCCCCN");
    // a comment is not closed by the colon of its own opening delimiter
    check("(:)1", "CCCC");
    check("(# p #)1", "KK.K.KKN");
    // a pragma is followed by whitespace: '(#name' is a parenthesized QName literal
    check("(#p#)1", "..N..N");
    check("error(#code, .)", "KKKKK..NNNN....");
  }

  /** EQNames: the URI must not be parsed as code. */
  @Test public void eqNames() {
    check("Q{http://x.com}local(1)", "KKKKKKKKKKKKKKKKKKKK.N.");
    // an apostrophe in the URI must not open a string literal
    check("Q{a'b}c 1", "........N");
    // a character or entity reference in the URI is highlighted, as in string literals
    check("Q{&amp;}c", "NNNNNNNNN");
  }

  /** EQNames receive the role of the complete name, including the braced URI. */
  @Test public void eqNameKeywords() {
    final String xs = "Q{http://www.w3.org/2001/XMLSchema}";
    final String fn = "Q{http://www.w3.org/2005/xpath-functions}";
    final String uri = "Q{http://x.com}";
    // a bare QName is a name test; a called QName has the function role
    check("xs:integer", "NNNNNNNNNN");
    check(xs + "integer", "N".repeat(xs.length() + 7));
    check(xs + "xs:integer", "N".repeat(xs.length() + 10));
    check(fn + "count(1)", "K".repeat(fn.length() + 5) + ".N.");
    check(uri + "count(1)", "K".repeat(uri.length() + 5) + ".N.");
    check(uri + "f(1)", "K".repeat(uri.length() + 1) + ".N.");
  }

  /** String literals. */
  @Test public void strings() {
    // keywords are not highlighted in strings
    check("'for'", "SSSSS");
    // doubled quotes are escaped
    check("\"a\"\"b\"1", "SSSSSSN");
    check("'a'1", "SSSN");
  }

  /** Direct constructors. */
  @Test public void constructors() {
    check("<p>Index of x</p>", "KKK..........KKKK");
    // quotes in element content do not open a string literal
    check("<a>don't</a>", "KKK.....KKKK");
    check("<p a=\"1\">x</p>", "KK.N.SSSK.KKKK");
    check("<a>{1}</a>", "KKK.N.KKKK");
    check("<a b=\"{$x}\"/>", "KK.N.S.VV.SKK");
    check("<a>{{}}</a>", "KKKSSSSKKKK");
    check("<a><!-- c --></a>", "KKKCCCCCCCCCCKKKK");
    check("<a><![CDATA[<]]></a>", "KKKKKKKKKKKKSKKKKKKK");
    check("<a/>1", "KKKKN");
  }

  /** Deeply nested constructors: the mode stack grows on demand. */
  @Test public void nesting() {
    final int levels = 100;
    final StringBuilder query = new StringBuilder(), expected = new StringBuilder();
    for(int l = 0; l < levels; l++) {
      query.append("<a>");
      expected.append("KKK");
    }
    // the innermost content must still be recognized as element content, not as code
    query.append("for");
    expected.append("...");
    for(int l = 0; l < levels; l++) {
      query.append("</a>");
      expected.append("KKKK");
    }
    check(query.toString(), expected.toString());
  }

  /** Angle brackets: comparison operator or direct constructor. */
  @Test public void angleBrackets() {
    check("$a<$b", "VV.VV");
    // a name that ends an operand is followed by a comparison
    check("$a<b", "VV.N");
    // a keyword is followed by an expression
    check("return <a/>", "NNNNNN..N..");
    check("1 < 2", "N...N");
    // comments do not end an operand
    check("concat((::) <a/>, <b/>)", "KKKKKK.CCCC.KKKK..KKKK.");
    check("(: (::) :)<a/>", "CCCCCCCCCCKKKK");
    check("$a (: c :) < $b", "VV.CCCCCCC...VV");
  }

  /** Only brackets in code are paired (see {@link TextRenderer}). */
  @Test public void brackets() {
    // the closing bracket of the string must not be paired with the opening one
    brackets("(1, \")\")", "B......B");
    brackets("'('", "...");
    // the bracket in the comment is ignored; the comment delimiters pair with each other
    brackets("(: ( :)1", "B.....B.");
    // brackets in element content are literal text
    brackets("<a>(x)</a>", "..........");
    // brackets of an enclosed expression are code
    brackets("<a>{1}</a>", "...B.B....");
  }

  /**
   * Compares the brackets of a query that are recognized as code with the expected legend.
   * @param query query string
   * @param expected expected legend ({@code B}: bracket in code)
   */
  private static void brackets(final String query, final String expected) {
    final byte[] text = Token.token(query);
    final Syntax syntax = new SyntaxXQuery();
    syntax.init(PLAIN);

    final StringBuilder sb = new StringBuilder();
    for(int p = 0; p < text.length; p += Token.cl(text, p)) {
      syntax.color(text, p, p + Token.cl(text, p));
      final boolean code = syntax.codeBefore() || syntax.codeAfter();
      sb.append(code && "()[]{}".indexOf(Token.cp(text, p)) != -1 ? 'B' : '.');
    }
    assertEquals(expected, sb.toString(), query);
  }

  /** Function and variable declarations. */
  @Test public void declarations() {
    declarations("declare function local:f() { 1 };", "local:f 1");
    declarations("declare variable $x := 1;", "$x 1");
    declarations("declare variable $local:X external;", "$local:X 1");
    // annotations and their arguments are skipped, including numeric ones
    declarations("declare %private function f() {};", "f 1");
    declarations("declare %rest:GET %rest:query-param('p', '{$p}', 1) function f($p) {};", "f 1");
    declarations("declare updating function f() {};", "f 1");
    declarations("declare record x();", "x 1");
    declarations("declare %private record r(a, %fixed b as xs:integer := 1);", "r 1");
    // other prolog declarations are skipped
    declarations("declare namespace a = 'b'; declare option db:chop 'true';");
    declarations("declare default function namespace 'a';");
    declarations("declare context item as function(*) external;");
    // declarations in strings and comments are ignored
    declarations("'declare function f()'");
    declarations("(: declare function f() :)");
    // the line of each declaration is returned
    declarations("declare function a() {};\ndeclare\n  variable $b := 1;", "a 1", "$b 3");
  }

  /** Declaration recovery, comments and byte offsets. */
  @Test public void rexDeclarations() {
    declarations("declare (: a :) function (: b :) f($x) { $x };", "f 1");
    declarations("<a>declare function fake() {}</a>");
    declarations("`declare function fake() {}`");
    declarations("declare function a() { 1 + ) }; declare function b() {};", "a 1", "b 1");
    declarations("declare function a($x, ; declare function b() {};", "a 1", "b 1");
    final Syntax syntax = new SyntaxXQuery();
    final byte[] text = Token.token("(: \u00e9 \u2014 \ud83d\ude00 :)\r\n" +
        "declare function caf\u00e9($x) { $x };");
    final Declaration declaration = syntax.declarations(text).getFirst();
    assertEquals("caf\u00e9", declaration.name());
    assertEquals(2, declaration.line());
    assertEquals(Token.token("(: \u00e9 \u2014 \ud83d\ude00 :)\r\ndeclare function ").length,
        declaration.pos());
    final String query = "let $ (: c :) x := 1 return $ (: c :) x";
    definition(query, query.length(), query.indexOf("x :="));
    final String call = "declare function f($a) {}; f (: c :) (1)";
    assertTrue(syntax.definition(Token.token(call), call.lastIndexOf("f (:")).found());
  }

  /** Completion uses grammar context across comments and nested expressions. */
  @Test public void rexCompletion() {
    completion("declare _f", "function", "function |() {};");
    completion("declare variable $v := 1; declare _f", "function", "function |() {};");
    completion("declare function f($a := map { 'x': $undefined }, $b) {}; _", "f", "f(|)");
    assertEquals("(a?, b)", new SyntaxXQuery().declarations(Token.token(
      "declare function f($a := map { 'x': $undefined, 'y': " +
      "let $z := 1 return $z }, $b) {};")).getFirst().args());
    completion("let $x := 1 return (: c :) _", "$x", "$x");
    completion("let $x := 1 return $undefined, _", "$undefined", null);
    completion("declare function f($a) {}; f((: c :) _", "a", "a := ");
    completion("declare function f($zzparameter) {}; $ f(_", "zzparameter", null);
    completion("declare type t as xs:string; let $v as (: c :) _", "t", "t");
    completion("<a>declare function fake() {}</a>, _", "fake", null);
    completion("<a><b/></_", "a", "a");
    completion("<a x=\"{<b/>}\"><c/></_", "a", "a");
    final Syntax syntax = new SyntaxXQuery();
    for(final String query : new String[] { "'string", "<a>text", "<a x=\"text", "`text" }) {
      final byte[] text = Token.token(query);
      assertFalse(syntax.completable(text, text.length), query);
    }
    for(final String query : new String[] { "let $x := 1 return ", "<a", "<a></", "(:~ @" }) {
      final byte[] text = Token.token(query);
      assertTrue(syntax.completable(text, text.length), query);
    }
  }

  /** Imports are read only from grammar reductions, including comments and escaped literals. */
  @Test public void rexImports() {
    final Syntax syntax = new SyntaxXQuery();
    final StringList imports = new StringList();
    final BiFunction<String, String, ArrayList<IOFile>> modules = (uri, location) -> {
      imports.add(uri + '|' + location);
      return new ArrayList<>();
    };
    syntax.imported(Token.token("(: import module namespace fake = 'x' at 'fake'; :)\n" +
      "import (: c :) module namespace m = 'a&amp;b' at 'a''b', 'c&#x2E;xqm';"), modules);
    assertArrayEquals(new String[] { "a&b|a'b", "a&b|c.xqm" }, imports.toArray());
    imports.reset();
    syntax.imported(Token.token("\"import module namespace fake = 'x' at 'fake';\""), modules);
    assertTrue(imports.isEmpty());
    syntax.imported(Token.token("import module namespace m = 'u';"), modules);
    assertArrayEquals(new String[] { "u|null" }, imports.toArray());
  }

  /** Unfinished code and qualified name prefixes retain completion. */
  @Test public void editingCompletion() {
    final Syntax syntax = new SyntaxXQuery();
    for(final String query : new String[] {
      "let $x := 1 return <a>{ $", "let $x := 1 return <a b='{$x}'>{ $",
      "let $x := 1 return <a b='{ $x", "declare function f($x) { <a>{ $\n</a> };",
      "fn:", "1 + fn:", "im", "modul", "module namespace "
    }) {
      final byte[] text = Token.token(query);
      final int caret = query.indexOf('\n') == -1 ? text.length : query.indexOf('\n');
      assertTrue(syntax.completable(text, caret), query);
      final ArrayList<ArrayList<Completion>> lists = syntax.completions(text, caret,
        (uri, location) -> new ArrayList<>());
      assertFalse(lists.isEmpty(), query);
    }
    completion("let $x := 1 return <a>{ $_", "$x", "$x");
    completion("let $x := 1 return <a b='{$x}'>{ $_", "$x", "$x");
    completion("let $x := 1 return <a b='{ $_", "$x", "$x");
    completion("declare function f($x) { <a>{ $_\n</a> };", "$x", "$x");
    completion("let $_se", "$se", null);
    completion("declare function f($_mes", "$mes", null);
    completion("declare variable $x as xs:integer _", "return", null);
    completion("declare function f($a as xs:string) as xs:string _", "return", null);
    assertTrue(proposed("_fn:", "fn:count"));
    assertTrue(proposed("1 + _fn:", "fn:count"));
    final String query = "let $x := 1 let $x := 2 return $x";
    definition(query, query.indexOf("$x := 2") + 1, -1);
  }

  /** Follower suggestions preserve their spellings, insertion text and relevance order. */
  @Test public void followerKeywords() {
    final byte[] text = Token.token("1 ");
    final ArrayList<Completion> followers = new SyntaxXQuery().completions(text, text.length,
      (uri, location) -> new ArrayList<>()).getFirst();
    final String[] expected = { "return", "where", "order by", "group by", "stable order by",
      "then", "else", "in", "at", "as", "satisfies", "case", "default", "ascending", "descending",
      "and", "or", "otherwise", "to", "div", "idiv", "mod", "union", "intersect", "except",
      "instance of", "treat as", "castable as", "cast as" };
    assertEquals(expected.length, followers.size());
    for(int f = 0; f < expected.length; f++) {
      final String keyword = expected[f];
      assertEquals(new Completion(keyword, keyword, keyword + ' ', false), followers.get(f));
    }
  }

  /** Binding symbols retain variable completion and the keyword prefix of their outlines. */
  @Test public void bindingKeywords() {
    final String entries = "for key $k value $v in map { 'key': 1 } return ";
    completion(entries + "$_", "$k", "$k");
    completion(entries + "$_", "$v", "$v");
    outline(entries + "$v", "$k", "key $k");
    outline(entries + "$v", "$v", "value $v");
    final String window = "for tumbling window $w in 1 " +
      "start $s at $p previous $prev next $next when true() end $e when true() return ";
    for(final String name : new String[] { "$w", "$s", "$p", "$prev", "$next", "$e" }) {
      completion(window + "$_", name, name);
    }
    outline(window + "$w", "$s", "start $s");
    outline(window + "$w", "$e", "end $e");
    outline(window + "$w", "$prev", "previous $prev");
    outline(window + "$w", "$next", "next $next");
    // A keyword spelling used as a name must not become a binding keyword.
    outline("value $x", "$x", "$x");
    outline("end $x", "$x", "$x");
    completion("value $x, $_", "$x", null);
    completion("end $x, $_", "$x", null);
  }

  /** Completion uses current text even before background analysis is available. */
  @Test public void largeCompletion() {
    final String prefix = "(: padding :)\n".repeat(4000);
    final Syntax syntax = new SyntaxXQuery();
    for(final String query : new String[] {
      prefix + "let $x := 1 return <a>{ $", prefix + "fn:"
    }) {
      final byte[] text = Token.token(query);
      assertFalse(syntax.completable(text, 0), query);
      assertFalse(syntax.completable(text, text.length), query);
    }
    final SyntaxXQuery xquery = new SyntaxXQuery();
    final byte[] text = Token.token(prefix + "declare variable $x := 1; $");
    final int pos = text.length - 1;
    xquery.analysis(XQueryColors.analyze(text, () -> false));
    assertTrue(xquery.completable(text, 0));
    final ArrayList<ArrayList<Completion>> warm = xquery.completions(text, pos,
      (uri, location) -> new ArrayList<>());
    assertTrue(warm.stream().flatMap(Collection::stream).anyMatch(
      candidate -> candidate.value().equals("$x")));
    final byte[] changed = text.clone();
    assertTrue(xquery.completable(changed, changed.length));
    final ArrayList<ArrayList<Completion>> cold = xquery.completions(changed, pos,
      (uri, location) -> new ArrayList<>());
    assertTrue(cold.stream().flatMap(Collection::stream).anyMatch(
      candidate -> candidate.value().equals("$x")));
    completion(prefix + "(:~ @_param", "param", "param ");
  }

  /** Current declarations and bindings remain available after a large-file edit. */
  @Test public void incrementalCompletion() {
    final StringBuilder module = new StringBuilder("module namespace m='u';\n");
    for(int f = 0; f < 600; f++) {
      module.append("(:~ A declaration for completion. :)\n");
      module.append("declare function m:f").append(f).append("($x) { $x + 1 };\n");
    }
    module.append("declare function m:edit($parameter) { let $local := 1 ");
    module.append("return <a>{ $local }</a> };");
    final String original = module.toString();
    final SyntaxXQuery syntax = new SyntaxXQuery();
    syntax.analysis(XQueryAnalysis.parse(Token.token(original), () -> false));
    final String edited = original.replace("return <a>{ $local", "return <a>{ $ $local");
    final byte[] text = Token.token(edited);
    final int pos = edited.lastIndexOf("$ $local") + 1;
    assertTrue(syntax.completable(text, pos));
    final ArrayList<ArrayList<Completion>> lists = syntax.completions(text, pos - 1,
      (uri, location) -> new ArrayList<>());
    for(final String value : new String[] { "$parameter", "$local", "m:f599(|)" }) {
      assertTrue(lists.stream().flatMap(Collection::stream).anyMatch(
        candidate -> candidate.value().equals(value)), value);
    }
  }

  /** Oversized declarations wait for current analysis before offering their bindings. */
  @Test public void largeDeclarationCompletion() {
    final String original = "declare variable $global := 1; " +
      "declare function f($parameter) { let $local := '" + "x".repeat(30000) +
      "' return ($local) };";
    final SyntaxXQuery syntax = new SyntaxXQuery();
    syntax.analysis(XQueryAnalysis.parse(Token.token(original), () -> false));
    final String edited = original.replace("return ($local)", "return ($ $local)");
    final byte[] text = Token.token(edited);
    final int pos = edited.lastIndexOf("$ $local") + 1;
    assertNull(syntax.analyze(text));
    assertFalse(syntax.completable(text, pos));
    syntax.analysis(XQueryAnalysis.parse(text, () -> false));
    assertTrue(syntax.completable(text, pos));
    final ArrayList<ArrayList<Completion>> lists = syntax.completions(text, pos - 1,
      (uri, location) -> new ArrayList<>());
    for(final String value : new String[] { "$parameter", "$local", "$global" }) {
      assertTrue(lists.stream().flatMap(Collection::stream).anyMatch(
        candidate -> candidate.value().equals(value)), value);
    }
  }

  /** Literal end-tag delimiters do not trigger completion. */
  @Test public void literalEndTags() {
    final Syntax syntax = new SyntaxXQuery();
    for(final String query : new String[] {
      "<a>{ `hello </", "<a>{ ``[hello </", "<a><![CDATA[</", "<a><!-- </", "<a><?p </",
      "<a v='</", "<a>{ 'hello </", "<a>{ ``[<b x", "<a>{ ``[<b></"
    }) {
      final byte[] text = Token.token(query);
      assertFalse(syntax.completable(text, text.length), query);
      final ArrayList<ArrayList<Completion>> lists = syntax.completions(text, text.length,
        (uri, location) -> new ArrayList<>());
      assertTrue(lists.isEmpty(), query);
    }
    completion("<a>text</_", "a", "a");
    completion("<a><b>text</_", "b", "b");
    completion("<a><![CDATA[</]]></_", "a", "a");
    completion("$a </_", "count", "count(|)");
  }

  /** Partial tag names pass the caret check and still have completion candidates. */
  @Test public void partialTags() {
    final Syntax syntax = new SyntaxXQuery();
    for(final String query : new String[] {
      "<abc/>, <ab", "<a id='x'/>, <b i", "<a><b></b", "<a></a", "1 + ) <b x"
    }) {
      final byte[] text = Token.token(query);
      assertTrue(syntax.completable(text, text.length), query);
    }
    completion("<abc/>, _<ab", "<abc", "<abc");
    completion("<a id='x'/>, <b _i", "id", "id");
    completion("<a><b></_b", "b", "b");
    completion("<a></_a", "a", "a");
  }

  /** URI-qualified declarations can be looked up by local name. */
  @Test public void expandedDeclarations() {
    final Syntax syntax = new SyntaxXQuery();
    final byte[] text = Token.token("module namespace m = 'urn:test'; " +
      "declare function Q{urn:test}f() {}; declare variable $Q{urn:test}v := 1;");
    assertEquals("f", syntax.declarations(text).getFirst().local());
    assertEquals("$v", syntax.declarations(text).getLast().local());
    assertNotNull(syntax.declaration(text, "f", true));
    assertNotNull(syntax.declaration(text, "$v", true));
    assertEquals("f", new Declaration("Q{urn:test}m:f", "()", 0, 1).local());
  }

  /**
   * Keyword import prefixes and URI-qualified names retain their local names.
   * @throws IOException I/O exception
   */
  @Test public void importPrefixes() throws IOException {
    final IOFile dir = Sandbox.sandbox(), module = new IOFile(dir, "expanded.xqm");
    dir.md();
    module.write("module namespace m = 'urn:test'; " +
      "declare function Q{urn:test}hello($x) { $x }; declare variable $Q{urn:test}v := 1;");
    try {
      final String imprt = "import module namespace namespace = 'urn:test' at 'expanded.xqm'; ";
      completion(imprt + '_', "namespace:hello", "namespace:hello(|)");
      completion(imprt + '_', "$namespace:v", "$namespace:v");
      final String query = imprt + "namespace:hello(1)";
      final Definition definition = new SyntaxXQuery().definition(Token.token(query),
        query.lastIndexOf("namespace:hello"));
      assertNotNull(definition);
      assertEquals("expanded.xqm", definition.location());
    } finally {
      module.delete();
    }
  }

  /** Definitions of functions and variables. */
  @Test public void definition() {
    // declared functions and variables
    String q = "declare function local:f($a) { $a }; local:f(1)";
    definition(q, q.lastIndexOf("local:f") + 2, q.indexOf("local:f"));
    definition(q, q.lastIndexOf("$a") + 1, q.indexOf("$a") + 1);
    q = "declare record x(); x()";
    definition(q, q.length() - 2, q.indexOf("x"));
    q = "declare variable $v := 1; $v";
    definition(q, q.length(), q.indexOf("$v") + 1);
    // the closest preceding binding of a local variable
    q = "let $x := 1 let $x := 2 return $x";
    definition(q, q.length() - 1, q.lastIndexOf("$x :=") + 1);
    q = "for $i at $p in 1 to 3 return $p";
    definition(q, q.length() - 1, q.indexOf("$p") + 1);
    // whitespace between dollar sign and name
    q = "let $x := 1 return $ x";
    definition(q, q.length(), q.indexOf("$x") + 1);
    q = "fn($y) { $y }";
    definition(q, q.lastIndexOf("$y") + 1, q.indexOf("$y") + 1);
    // function calls are no bindings
    q = "declare variable $z := 1; f($z, $z)";
    definition(q, q.lastIndexOf("$z") + 1, q.indexOf("$z") + 1);
    // declarations and bindings themselves have no definition
    q = "declare function local:f($a) { $a }; declare variable $v := let $w := 1 return $w;";
    definition(q, q.indexOf("local:f") + 2, -1);
    definition(q, q.indexOf("$a") + 1, -1);
    definition(q, q.indexOf("$v") + 1, -1);
    definition(q, q.indexOf("$w") + 1, -1);
    // names in strings and unknown names
    definition("'local:f()'", 3, -1);
    definition("local:g()", 3, -1);

    // functions and variables of imported modules
    q = "import module namespace m = 'u' at 'm.xqm'; m:f(1), $m:v";
    final Syntax syntax = new SyntaxXQuery();
    syntax.init(PLAIN);
    // names without definition are returned with their range
    assertEquals(new Definition(null, "local:g", -1, 0, 7), syntax.definition(Token.token(
        "local:g()"), 3));
    assertFalse(syntax.definition(Token.token("local:g()"), 3).found());
    assertNull(syntax.definition(Token.token("'local:g()'"), 3));
    final int f = q.indexOf("m:f"), v = q.indexOf("m:v");
    assertEquals(new Definition("m.xqm", "Q{u}f", -1, f, f + 3), syntax.definition(Token.token(q),
        f + 1));
    assertEquals(new Definition("m.xqm", "$Q{u}v", -1, v, v + 3), syntax.definition(Token.token(q),
        q.length()));
  }

  /** Declarations with a local name. */
  @Test public void declarationLocal() {
    final Syntax syntax = new SyntaxXQuery();
    syntax.init(PLAIN);
    final String q = "declare function m:f() {}; declare variable $m:v := 1; " +
      "declare variable $w := 2;";
    final byte[] text = Token.token(q);
    assertEquals(q.indexOf("m:f"), syntax.declaration(text, "f", true).pos());
    assertEquals(q.indexOf("m:v"), syntax.declaration(text, "$v", true).pos());
    assertEquals(q.indexOf("w :="), syntax.declaration(text, "$w", true).pos());
    assertNull(syntax.declaration(text, "v", true));
    assertNull(syntax.declaration(text, "f", false));
  }

  /** Outlines of variable bindings. */
  @Test public void outline() {
    outline("declare %private variable $m:v as xs:int := 1;\n", "$m:v", "$m:v as xs:int");
    outline("let $x := 1 + 2\nreturn $x", "$x", "let $x");
    outline("let $x as item()* := 1 return $x", "$x", "let $x as item()*");
    outline("for $i at $p in 1 to 3\nreturn $p", "$i", "for $i");
    outline("for $i at $p in 1 to 3\nreturn $p", "$p", "at $p");
    outline("for $i as xs:int in 1 to 3\nreturn $i", "$i", "for $i as xs:int");
    outline("fn($args) { $args }", "$args", "$args");
    outline("declare function f(\n  $a  as map( * ),\n  $b := (1, 2)\n) { };", "$a",
      "$a as map( * )");
    outline("declare function f(\n  $a  as map(*),\n  $b := (1, 2)\n) { };", "$b", "$b");
    outline("fn($a as (xs:int | xs:string)?) { }", "$a", "$a as (xs:int | xs:string)?");
    outline("$x", "$x", "$x");
  }

  /**
   * Checks the outline of the variable binding with the specified name.
   * @param query query string
   * @param name variable name, which is located at its first occurrence
   * @param expected expected outline
   */
  private static void outline(final String query, final String name, final String expected) {
    final SyntaxXQuery syntax = new SyntaxXQuery();
    syntax.init(PLAIN);
    assertEquals(expected, syntax.outline(Token.token(query), query.indexOf(name) + 1), query);
  }

  /**
   * Checks the definition of the name at the specified position.
   * @param query query string
   * @param pos position of the name
   * @param expected expected position of the definition ({@code -1}: none)
   */
  private static void definition(final String query, final int pos, final int expected) {
    final Syntax syntax = new SyntaxXQuery();
    syntax.init(PLAIN);
    final Definition definition = syntax.definition(Token.token(query), pos);
    assertEquals(expected, definition == null ? -1 : definition.pos(), query);
  }

  /** Code completion snippets. */
  @Test public void snippets() {
    // main modules: no prefix
    snippet("", "declare function |() {};");
    snippet("declare variable $x := 1;", "declare function |() {};");
    snippet("import module namespace m = 'uri';", "declare function |() {};");
    // library modules: prefix of the module declaration
    snippet("module namespace m = 'uri';", "declare function m:|() {};");
    snippet("module namespace m='uri'; declare function m:f() {};",
      "declare function m:|() {};");
    // version declarations and comments are skipped
    snippet("xquery version '4.0'; module namespace m = 'uri';",
      "declare function m:|() {};");
    snippet("(: module namespace x = 'uri' :) module namespace m = 'uri';",
      "declare function m:|() {};");
  }

  /** Code completion for annotations. */
  @Test public void annotations() {
    // annotations of the XQuery namespace are proposed without prefix
    completion("%_", "public", "public");
    completion("declare %_", "updating", "updating");
    // the cursor is placed inside the parentheses of an annotation with arguments
    completion("declare %_", "rest:path", "rest:path(|)");
    completion("declare %_", "unit:test", "unit:test(|)");
    // annotations are only proposed after a percent sign
    completion("declare _", "rest:path", null);
    // other candidates are skipped after a percent sign
    completion("%_", "count", null);
  }

  /** Code completion for the keywords of a prolog declaration. */
  @Test public void prolog() {
    // the syntax of the declaration is supplied
    completion("declare _", "function", "function |() {};");
    completion("declare _", "namespace", "namespace | = '';");
    completion("declare _", "base-uri", "base-uri '|';");
    completion("module namespace m = 'uri'; declare _", "function", "function m:|() {};");
    // the default keyword introduces further declarations
    completion("declare _", "default", "default collation '|';");
    completion("declare default _", "element", "element namespace '|';");
    completion("declare default _", "order", "order empty |;");
    completion("declare default _", "function", "function namespace '|';");
    // no candidates of the enclosing context
    completion("declare default _", "count", null);
    completion("declare default _", "variable", null);
    // the updating keyword and annotations are skipped
    completion("declare updating _", "function", "function |() {};");
    completion("declare %private _", "function", "function |() {};");
    completion("declare %rest:path('a;b') _", "function", "function |() {};");
    // snippets, functions and types are no candidates
    completion("declare _", "for", null);
    completion("declare _", "count", null);
    completion("declare _", "xs:string", null);
    // the name of a declaration is a new one
    completion("declare function _", "count", null);
    completion("declare variable _", "count", null);
    // the body of a function is no declaration
    completion("declare function f() { _ };", "count", "count(|)");
  }

  /** Code completion for the start of a prolog declaration. */
  @Test public void declare() {
    completion("_", "declare", "declare ");
    completion("xquery version '4.0'; _", "declare", "declare ");
    completion("declare variable $x := 1; _", "declare", "declare ");
    completion("declare function f() { 1 }; _", "declare", "declare ");
    // declarations are proposed with the keyword that introduces them
    completion("_", "contextvalue", "declare context value := |;");
    completion("_", "base-uri", "declare base-uri '|';");
    completion("_", "module", "module namespace | = '';");
    // a declaration cannot follow an expression
    completion("let $a := 1 return _", "declare", null);
    completion("1, _", "contextvalue", null);
    completion("1, _", "module", null);
    // expression snippets are proposed in expressions
    completion("1, _", "for", "for $| in \nreturn");
    completion("declare function f() { _ };", "declare", null);
    completion("declare _", "declare", null);
    completion("'a', _", "declare", null);
    // semicolons in strings and comments start no declaration
    completion("let $a := 'x;y' return 1, _", "declare", null);
    completion("let $a := 1 (: ; :) return 1, _", "declare", null);
  }

  /** Code completion for sequence types. */
  @Test public void types() {
    completion("declare variable $x as _", "xs:string", "xs:string");
    completion("1 instance of _", "element()", "element()");
    completion("1 cast as _", "xs:integer", "xs:integer");
    completion("for $x as _", "map", "map(|)");
    // no other candidates
    completion("declare variable $x as _", "count", null);
    completion("1 instance of _", "for", null);
    // a variable is no keyword
    completion("let $as := 1 return $as _", "count", "count(|)");
  }

  /** Code completion for lookups. */
  @Test public void lookups() {
    completion("$map?key, $map?_", "key", "key");
    // lookups are collected in the whole module
    completion("declare function f() { $map?key }; $m?_", "key", "key");
    // no other candidates
    completion("$map?_", "count", null);
    // lookups in strings and comments are ignored
    completion("'?key', $map?_", "key", null);
    completion("(: $map?key :) $map?_", "key", null);
  }

  /** Code completion in the tags of element constructors. */
  @Test public void tags() {
    // the angle bracket is part of the completed element name
    completion("<title/>, _<t", "<title", "<title");
    completion("<xhtml:div/>, _<x", "<xhtml:div", "<xhtml:div");
    // attribute names are completed after the element name
    completion("<a id='x'/>, <b _", "id", "id");
    // element names are no attribute names, and vice versa
    completion("<a id='x'/>, <b _", "<a", null);
    completion("<a id='x'/>, _<a", "id", null);
    // no other candidates in a tag
    completion("<a/>, _<a", "count", null);
    completion("<a id='x'/>, <b _", "count", null);
    // an angle bracket that starts no constructor is a comparison
    completion("<a/>, 1 _<a", "<a", null);
    // names in comments are ignored
    completion("<b/>, (: <a/> :) 1, _<b", "<a", null);
    completion("<b/>, (: <a/> :) 1, _<b", "<b", "<b");
  }

  /** Code completion for end tags. */
  @Test public void endTags() {
    completion("<a></_", "a", "a");
    completion("<a><b></_", "b", "b");
    completion("<a><b/></_", "a", "a");
    completion("<a><b></b></_", "a", "a");
    // no element is open
    assertFalse(proposals("<a></a></_", Completion::value).contains("a"));
    // no other candidates
    completion("<a></_", "count", null);
  }

  /** Code completion for documentation tags. */
  @Test public void docTags() {
    // a tag is followed by its description
    completion("(:~\n : @_", "param", "param ");
    completion("(:~\n : @_", "author", "author ");
    completion("(:~\n : @_", "return", "return ");
    // tags are also proposed in ordinary comments
    completion("(: @_ :) 1", "param", "param ");
    // no other candidates in comments
    completion("(:~\n : @_", "count", null);
    completion("(:~\n : _", "author", null);
    completion("(: _ :) 1", "count", null);
    // outside comments, no tags are proposed
    completion("@_", "author", null);
    // tags are proposed in lexicographic order
    assertEquals("author", proposals("(:~\n : @_").get(0));
  }

  /** Code completion for variables in scope. */
  @Test public void variables() {
    // global variables are in scope in the whole module
    completion("declare variable $g := 1; _", "$g", "$g");
    completion("declare variable $g := 1; declare function f() { _ };", "$g", "$g");
    // parameters and local variables of the current declaration are in scope
    completion("declare function f($p) { _ };", "$p", "$p");
    completion("declare function f() { let $a := 1 return _ };", "$a", "$a");
    // local variables of other declarations are out of scope
    completion("declare function f() { let $a := 1 return $a }; _", "$a", null);
    completion("declare function f() { let $a := 1 return $a };\n" +
      "declare function g() { _ };", "$a", null);
    // variables that are declared after the completed string are out of scope
    completion("_ let $a := 1 return $a", "$a", null);
    // semicolons in strings and comments end no declaration
    completion("let $a := 'x;y' return _", "$a", "$a");
    completion("let $a := 1 (: ; :) return _", "$a", "$a");  }

  /** Candidates that are already typed are not proposed. */
  @Test public void typed() {
    assertFalse(proposed("declare variable $x := 1; _declare", "declare"));
    assertTrue(proposed("declare variable $x := 1; _decl", "declare"));
    // the only element name is the one that is being typed
    assertFalse(proposed("<a/>, _<a", "<a"));
    assertTrue(proposed("<abc/>, _<a", "<abc"));
    // annotations
    assertFalse(proposed("declare %_public", "public"));
    assertTrue(proposed("declare %_publi", "public"));
  }

  /** Declarations are also matched by the keywords that introduce them. */
  @Test public void declareKeywords() {
    assertTrue(proposed("_decl", "declare decimal-format"));
    assertTrue(proposed("_declare f", "declare function"));
    assertTrue(proposed("_declare context", "declare context value"));
    // the keywords of a declaration do not match expression snippets
    assertFalse(proposed("1, _decl", "declare decimal-format"));
    // no duplicates
    final StringList proposals = proposals("_dec");
    assertFalse(proposals.contains("decimal-format") &&
        proposals.contains("declare decimal-format"));
    // continuations are unaffected
    assertFalse(proposed("declare _", "declare function"));
  }

  /** Keywords are proposed first after an operand. */
  @Test public void operandKeywords() {
    assertEquals("return", proposals("for $x in 1 to 3 _re").get(0));
    assertEquals("return", proposals("for $x in foo _re").get(0));
    assertEquals("return", proposals("for $x in $y/foo _re").get(0));
    assertEquals("return", proposals("for $x in #local:f _re").get(0));
    assertEquals("order by", proposals("for $x in 1 to 3 where $x > 1 _ord").get(0));
    assertEquals("then", proposals("if (1) _th").get(0));
    assertEquals("else", proposals("if ($a) then 'b' _el").get(0));
    assertEquals("in", proposals("for $x _i").get(0));
    // no keywords at the start of an expression
    assertFalse(proposed("for $x in _re", "return"));
    assertFalse(proposed("1, _re", "return"));
    assertFalse(proposed("_re", "return"));
  }

  /** Variables are only proposed if they are bound. */
  @Test public void boundVariables() {
    completion("let $a as xs:integer := 1 return _", "$a", "$a");
    completion("for $a at $p in 1 return _", "$p", "$p");
    completion("function($a) { _ }", "$a", "$a");
    completion("$undefined, _", "$undefined", null);
  }

  /** Declared types and the fields of records. */
  @Test public void declaredTypes() {
    completion("declare record person(name, age); declare variable $p as _", "person", "person");
    completion("declare type my-type as xs:string; let $v as _", "my-type", "my-type");
    completion("declare record person(name, age as xs:integer); $p?_", "age", "age");
    completion("declare record person(name, age); $p?_", "name", "name");
  }

  /** Arities of a function are merged if their parameter names match. */
  @Test public void arities() {
    labels("declare function abc($a) {}; declare function abc($a, $b) {}; _abc", "abc(a, b?)");
    labels("declare function abc($a, $b) {}; declare function abc() {}; _abc", "abc(a?, b?)");
    labels("declare function abc($a, $b := 1) {}; declare function abc($a, $b, $c) {}; _abc",
      "abc(a, b?, c?)");
    // the signature of a declared function
    final Syntax syntax = new SyntaxXQuery();
    syntax.init(PLAIN);
    final byte[] text = Token.token("declare function ab($a) {}; declare function ab($a, $b) {};");
    assertEquals("(a, b?)", syntax.signature(text, "ab", (uri, location) -> null).args());
  }

  /** Parameter names are proposed as keyword arguments. */
  @Test public void keywordArguments() {
    completion("replace('a', 'b', 'c', _", "flags", "flags := ");
    completion("fn:replace(_", "value", "value := ");
    completion("array:put(_", "position", "position := ");
    completion("array:put(_", "source", null);
    completion("declare function f($a, $b) { 1 }; f(1, _", "b", "b := ");
    completion("declare function f($a, $b) { 1 }; declare function f($a) { 1 }; f(1, _", "b",
      "b := ");
    // no keyword arguments outside of argument lists
    completion("replace('a', 'b', 'c') + _", "flags", null);
    completion("(1, _", "flags", null);
  }

  /**
   * Functions and variables of imported modules.
   * @throws IOException I/O exception
   */
  @Test public void modules() throws IOException {
    final IOFile dir = Sandbox.sandbox(), module = new IOFile(dir, "m.xqm");
    dir.md();
    module.write("module namespace x = 'x';\n" +
      "declare variable $x:v := 1;\n" +
      "declare function x:hello($a) { $a };");
    try {
      final String imprt = "import module namespace m = 'x' at 'm.xqm'; ";
      completion(imprt + '_', "m:hello", "m:hello(|)");
      completion(imprt + '_', "$m:v", "$m:v");
      completion(imprt + "m:hello(_", "a", "a := ");
      final Syntax syntax = new SyntaxXQuery();
      syntax.init(PLAIN);
      final byte[] text = Token.token(imprt + "m:hello($m:v)");
      final BiFunction<String, String, ArrayList<IOFile>> modules = (uri, location) ->
        new ArrayList<>(Collections.singletonList(new IOFile(dir, location)));
      assertEquals("(a)", syntax.signature(text, "m:hello", modules).args());
      final int f = imprt.length() + 2, v = f + 8;
      assertEquals("m:hello(a)", syntax.outline(text, syntax.definition(text, f), modules));
      assertEquals("$x:v", syntax.outline(text, syntax.definition(text, v), modules));
      // declarations are not outlined
      final byte[] decl = Token.token("declare %private function f($a) { }; f(1)");
      assertNull(syntax.outline(decl, syntax.definition(decl, 26), modules));
      assertEquals("f(a)", syntax.outline(decl, syntax.definition(decl, 37), modules));
      // modules without location are ignored
      completion("import module namespace m = 'x'; _", "m:hello", null);
    } finally {
      module.delete();
    }
  }

  /**
   * Functions of imported repository modules.
   * @throws IOException I/O exception
   */
  @Test public void repoModules() throws IOException {
    final String uri = "http://basex.org/modules/syntax-test";
    final IOFile module = new IOFile(Sandbox.sandbox(), Strings.uri2path(uri) + IO.XQMSUFFIX);
    module.parent().md();
    module.write("module namespace x = '" + uri + "';\n" +
      "declare function x:hello($a) { $a };");
    try {
      completion("import module namespace r = '" + uri + "'; _", "r:hello", "r:hello(|)");
      completion("import module namespace r = 'http://unknown'; _", "r:hello", null);
    } finally {
      module.delete();
    }
  }

  /** Full names are proposed before abbreviated ones. */
  @Test public void ranking() {
    final StringList proposals = proposals("declare %_pu");
    assertEquals("public", proposals.get(0));
    assertTrue(proposals.contains("rest:put"));
  }

  /**
   * Checks if a candidate is proposed for the completed string, which ends with the query.
   * @param query query string, in which an underscore marks the completed string
   * @param match name to be matched
   * @return result of check
   */
  private static boolean proposed(final String query, final String match) {
    return proposals(query).contains(match);
  }

  /**
   * Returns the candidates that are proposed for the completed string, which ends with the query.
   * @param query query string, in which an underscore marks the completed string
   * @return matched names, ordered by relevance
   */
  private static StringList proposals(final String query) {
    return proposals(query, Completion::match);
  }

  /**
   * Returns the strings of the candidates that are proposed for the completed string.
   * @param query query string, in which an underscore marks the completed string
   * @param string string of a candidate
   * @return strings, ordered by relevance
   */
  private static StringList proposals(final String query,
      final Function<Completion, String> string) {
    final int pos = query.indexOf('_');
    final StringList strings = new StringList();
    for(final Completion completion :
        Completions.candidates(query.substring(pos + 1), lists(query))) {
      if(completion != null) strings.add(string.apply(completion));
    }
    return strings;
  }

  /**
   * Compares the labels of the candidates that are proposed for the completed string.
   * @param query query string, in which an underscore marks the completed string
   * @param expected expected labels
   */
  private static void labels(final String query, final String... expected) {
    assertArrayEquals(expected, proposals(query, Completion::label).finish(), query);
  }

  /**
   * Returns the candidate lists for the completed string of a query.
   * @param query query string, in which an underscore marks the completed string
   * @return candidates, ordered by relevance
   */
  private static ArrayList<ArrayList<Completion>> lists(final String query) {
    final Syntax syntax = new SyntaxXQuery();
    syntax.init(PLAIN);

    final int pos = query.indexOf('_');
    return syntax.completions(Token.token(query.substring(0, pos) + query.substring(pos + 1)), pos,
      (uri, location) -> {
        final IOFile file = location != null ? new IOFile(Sandbox.sandbox(), location) :
          ModuleLoader.file(Sandbox.sandbox(), uri);
        return file != null ? new ArrayList<>(Collections.singletonList(file)) : new ArrayList<>();
      });
  }

  /**
   * Compares the function snippet of a query with the expected one.
   * @param query query string
   * @param expected expected snippet
   */
  private static void snippet(final String query, final String expected) {
    completion(query + '_', "function", expected);
  }

  /**
   * Compares the completion value of a query with the expected one.
   * @param query query string, in which an underscore marks the completed string
   * @param match name to be matched
   * @param expected expected value (can be {@code null})
   */
  private static void completion(final String query, final String match, final String expected) {
    String value = null;
    for(final ArrayList<Completion> list : lists(query)) {
      for(final Completion completion : list) {
        if(value == null && match.equals(completion.match())) value = completion.value();
      }
    }
    assertEquals(expected, value, query);
  }

  /**
   * Compares the declarations of a query with the expected ones.
   * @param query query string
   * @param expected expected declarations (name, followed by the line)
   */
  private static void declarations(final String query, final String... expected) {
    final Syntax syntax = new SyntaxXQuery();
    syntax.init(PLAIN);

    final StringList names = new StringList();
    for(final Declaration declaration : syntax.declarations(Token.token(query))) {
      names.add(declaration.name() + ' ' + declaration.line());
    }
    assertArrayEquals(expected, names.finish(), query);
  }

  /**
   * Compares the colors that are assigned to a query with the expected legend.
   * @param query query string
   * @param expected expected legend ({@code .}: plain, {@code K}: keyword/name,
   *   {@code V}: variable, {@code N}: number/reference/property, {@code C}: comment,
   *   {@code S}: string)
   */
  private static void check(final String query, final String expected) {
    final byte[] text = Token.token(query);
    final Syntax syntax = new SyntaxXQuery();
    syntax.init(PLAIN);

    final StringBuilder sb = new StringBuilder();
    for(int p = 0; p < text.length; p += Token.cl(text, p)) {
      final char color = legend(syntax.color(text, p, p + Token.cl(text, p)));
      for(int c = 0; c < Token.cl(text, p); c++) sb.append(color);
    }
    assertEquals(expected, sb.toString(), query);
  }

  /**
   * Returns the legend character for a color.
   * @param color color
   * @return character
   */
  private static char legend(final Color color) {
    if(color.equals(GUIConstants.blue)) return 'K';
    if(color.equals(GUIConstants.green)) return 'V';
    if(color.equals(GUIConstants.purple)) return 'N';
    if(color.equals(GUIConstants.cyan)) return 'C';
    if(color.equals(GUIConstants.brown)) return 'S';
    return '.';
  }
}
