package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;
import java.util.function.Function;

import org.basex.build.*;
import org.basex.build.json.*;
import org.basex.build.json.JsonOptions.*;
import org.basex.core.*;
import org.basex.data.*;
import org.basex.io.*;
import org.basex.io.parse.json.*;
import org.basex.query.edit.*;
import org.basex.query.parse.*;
import org.basex.query.parse.SyntaxName.*;
import org.basex.query.util.pkg.*;
import org.basex.query.value.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the XQuery syntax highlighter ({@link SyntaxXQuery}, {@link XQueryCode}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxXQueryTest extends SyntaxTest {
  /** Resolver that finds no modules. */
  private static final ModuleResolver UNKNOWN = (uri, location) -> new ArrayList<>();

  /** Reserved words, built-in functions and user-defined names. */
  @Test public void names() {
    // hyphenated names and QNames are highlighted as a whole
    check("analyze-string('')", "KKKKKKKKKKKKKK.SS.");
    check("string:ngrams(1)", "KKKKKKKKKKKKK.N.");
    check("xs:integer", "KKKKKKKKKK");
    // a dollar sign marks a variable if a name follows, possibly after whitespace ('$ x')
    check("$x", "VV");
    check("$ x", "V.V");
    // a bare dollar sign is no variable marker
    check("$+", "..");
    // user-defined names are no keywords
    check("local:get-value()", ".................");
    check("for $x in 1", "KKK.VV.KK.N");
    check("let $x := 1", "KKK.VV....N");
    check("child::text()", "KKKKK..KKKK..");
    check("declare %updating function f() {}", "KKKKKKK.KKKKKKKKK.KKKKKKKK.......");
  }

  /** Path steps: names of built-in functions and reserved words are no keywords. */
  @Test public void steps() {
    // 'id', 'name' and 'count' are built-in functions, but here they are name tests
    check("@id", "...");
    check("//name", "......");
    check("$x/count", "VV......");
    // 'text' and 'item' are reserved words, but here they are name tests
    check("$x/text", "VV.....");
    check("$x/@item", "VV......");
    // map lookups and name tests of an axis step are no keywords either
    check("$m?key", "VV....");
    // a lookup is glued to its name; a detached question mark is an occurrence indicator
    check("declare variable $x as xs:string? external; 1",
      "KKKKKKK.KKKKKKKK.VV.KK.KKKKKKKKK..KKKKKKKK..N");
    check("child::text", "KKKKK......");
    // function calls, node tests and axes are still highlighted
    check("count(1)", "KKKKK.N.");
    check("$x/text()", "VV.KKKK..");
    // the axis is highlighted, the name test is not
    check("$x/child::name", "VV.KKKKK......");
    check("count#1", "KKKKK.N");
    check("child::text()", "KKKKK..KKKK..");
    // a colon that does not belong to an axis must not suppress a keyword
    check("map { 'a': for $x in 1 }", "KKK...SSS..KKK.VV.KK.N..");
  }

  /** Numeric literals. */
  @Test public void numbers() {
    check("1.5 + 1e3", "NNN...NNN");
    check(".5", "NN");
    check("a.b", "...");
    // digit separators, exponents and hexadecimal digits belong to the literal
    check("10_000", "NNNNNN");
    check("1_000.000_1", "NNNNNNNNNNN");
    check("1.5e10", "NNNNNN");
    check("0xFF_FF", "NNNNNNN");
    check("1.5e+10", "NNNNNNN");
  }

  /** Comments. */
  @Test public void comments() {
    check("(: a :)1", "CCCCCCCN");
    // comments nest
    check("(: a (: b :) c :)1", "CCCCCCCCCCCCCCCCCN");
    // a comment is not closed by the colon of its own opening delimiter
    check("(:)1", "CCCC");
    check("(# p #)1", "CCCCCCCN");
    // a pragma is followed by whitespace: '(#name' is a parenthesized QName literal
    check("(#p#)1", ".....N");
    check("error(#code, .)", "KKKKK..........");
  }

  /** EQNames: the URI must not be parsed as code. */
  @Test public void eqNames() {
    check("Q{http://x.com}local(1)", "SSSSSSSSSSSSSSS......N.");
    // an apostrophe in the URI must not open a string literal
    check("Q{a'b}c 1", "SSSSSS..N");
    // a character or entity reference in the URI is highlighted, as in string literals
    check("Q{&amp;}c", "SSNNNNNS.");
    check("$Q{u}c", "VSSSSV");
  }

  /** EQNames are resolved via their braced URI; a lexical prefix is ignored. */
  @Test public void eqNameKeywords() {
    final String xs = "Q{http://www.w3.org/2001/XMLSchema}";
    final String fn = "Q{http://www.w3.org/2005/xpath-functions}";
    final String uri = "Q{http://x.com}";
    // all four EQName forms of a type denote xs:integer
    check("xs:integer", "KKKKKKKKKK");
    check(xs + "integer", "S".repeat(xs.length()) + "KKKKKKK");
    check(xs + "xs:integer", "S".repeat(xs.length()) + "KKKKKKKKKK");
    // a built-in function, addressed by its namespace
    check(fn + "count(1)", "S".repeat(fn.length()) + "KKKKK.N.");
    // the local name of a user-defined namespace is no keyword, even if a built-in shares it
    check(uri + "count(1)", "S".repeat(uri.length()) + "......N.");
    check(uri + "f(1)", "S".repeat(uri.length()) + "..N.");
  }

  /** String literals. */
  @Test public void strings() {
    // keywords are not highlighted in strings
    check("'for'", "SSSSS");
    // doubled quotes are escaped
    check("\"a\"\"b\"1", "SSSSSSN");
    check("'a'1", "SSSN");
    // strings that are not closed end with the line
    check("'a\n1", "SS.N");
  }

  /** Direct constructors. */
  @Test public void constructors() {
    check("<p>Index of x</p>", "KKK..........KKKK");
    // quotes in element content do not open a string literal
    check("<a>don't</a>", "KKK.....KKKK");
    check("<p a=\"1\">x</p>", "KK.NKSSSK.KKKK");
    check("<a>{1}</a>", "KKK.N.KKKK");
    check("<a b=\"{$x}\"/>", "KK.NKS.VV.SKK");
    check("<a>{{}}</a>", "KKK....KKKK");
    check("<a><!-- c --></a>", "KKKCCCCCCCCCCKKKK");
    check("<a><![CDATA[<]]></a>", "KKKCCCCCCCCCCCCCKKKK");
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
    check("$a<b", "VV..");
    // a keyword is followed by an expression
    check("for $a in 1 return <a/>", "KKK.VV.KK.N.KKKKKK.KKKK");
    check("1 < 2", "N...N");
    // operators and wildcards, steps with the name of a keyword
    check("2 * <a>b</a>", "N...KKK.KKKK");
    check("* <b", "....");
    check("a[text <b]", "..KKKK....");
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
    final TextEditor editor = new TextEditor(EditorOptions.DEFAULTS);
    editor.text(Token.token(query));
    final TextIterator iter = new TextIterator(editor);
    final Syntax syntax = new SyntaxXQuery();
    syntax.init(PLAIN);

    final StringBuilder sb = new StringBuilder();
    while(iter.moreStrings(1000)) {
      syntax.getColor(iter);
      final boolean code = syntax.codeBefore() || syntax.codeAfter();
      for(int p = iter.pos(); p < iter.posEnd(); p++) {
        sb.append(code && "()[]{}".indexOf(query.charAt(p)) != -1 ? 'B' : '.');
      }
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

  /** Definitions of functions and variables. */
  @Test public void definition() {
    // position within a name
    String q = "declare function local:f($a) { $a }; local:f(1)";
    definition(q, q.lastIndexOf("local:f") + 2, q.indexOf("local:f"));
    // whitespace between dollar sign and name
    q = "let $x := 1 return $ x";
    definition(q, q.length(), q.indexOf("$x") + 1);
    definition(q, q.lastIndexOf('$'), q.indexOf("$x") + 1);
    // function calls are no bindings
    q = "declare variable $z := 1; f($z, $z)";
    definition(q, q.lastIndexOf("$z") + 1, q.indexOf("$z") + 1);
    // declarations and bindings themselves have no definition
    q = "declare function local:f($a) { $a }; declare variable $v := let $w := 1 return $w;";
    definition(q, q.indexOf("local:f") + 2, -1);
    definition(q, q.indexOf("$a") + 1, -1);
    definition(q, q.indexOf("$v") + 1, -1);
    definition(q, q.indexOf("$w") + 1, -1);
    // a function with the name of a built-in function, called with a different arity
    q = "declare function Q{u}count($a, $b) { 1 }; Q{u}count(1)";
    definition(q, q.lastIndexOf("count"), q.indexOf("count"));
    // names in strings and unknown names
    definition("'local:f()'", 3, -1);
    definition("local:g()", 3, -1);

    // declared functions hide built-in ones if they accept the number of arguments
    q = "declare function count($a) { $a }; declare function count($a, $b) { $a }; ";
    definition(q + "count(1, 2, 3)", q.length() + 2, -1);
    // constructor functions of named types
    q = "declare type t as xs:integer; ";
    definition(q + "t#0", q.length(), q.indexOf("t as"));
    // records and types are in the default element namespace
    q = "declare default element namespace 'u'; declare record r(a); ";
    definition(q + "Q{u}r(1)", q.length() + 5, q.indexOf("r(a)"));
    definition(q + "r(1)", q.length(), -1);
    // functions with other arities may be declared by a module with the same namespace
    q = "import module namespace m = 'm'; declare function m:f() { 1 }; ";
    definition(q + "m:f()", q.length(), q.indexOf("m:f"));
    definition(q + "m:f(1)", q.length(), -1);

    // functions and variables of imported modules
    q = "import module namespace m = 'u' at 'm.xqm'; m:f(1), $m:v";
    // names without definition
    final ArrayList<IOFile> none = new ArrayList<>();
    assertNull(code("local:g()").name(3).decl());
    assertNull(code("'local:g()'").name(3));
    // the module may have been imported without location
    for(final String query : new String[] { q, q.replace(" at 'm.xqm'", "") }) {
      final String location = query.equals(q) ? "m.xqm" : null;
      final ArrayList<IOFile> files = new ArrayList<>(List.of(new IOFile("m.xqm")));
      final ModuleResolver modules = (uri, loc) ->
        "u".equals(uri) && Objects.equals(location, loc) ? files : none;
      final XQueryCode code = code(query);
      final int f = query.indexOf("m:f"), v = query.indexOf("m:v");
      for(final int pos : new int[] { f, v }) {
        final SyntaxName name = code.name(pos + 1);
        assertNull(name.decl());
        assertEquals(pos, name.start);
        assertSame(files, code.files(name, modules).isEmpty() ? null : files);
        // modules that do not exist
        assertTrue(code.files(name, UNKNOWN).isEmpty());
      }
      assertEquals(1, code.name(f).arity);
    }
  }

  /** Occurrences of functions and variables. */
  @Test public void occurrences() {
    // shadowed variables, strings and comments
    occurrences("let ~$x~ := 1 let $y := (let $x := 2 return $x) return ~$|x~ (: $x :), '$x'");
    occurrences("let $x := 1 let $y := (let ~|$x~ := 2 return ~$x~) return $x");
    occurrences("let ~$x~ := 1 let $x := ~$x|~ + 1 return $x");
    occurrences("for ~$x~ in 1 group by ~$x~ return ~$ |x~");
    occurrences("declare variable ~$local:v~ := 1; fn($v) { $v, ~$local:|v~ }");
    // functions: overloads, references, different prefixes
    occurrences("declare function ~local:f~($a) { 1 }; declare function local:f() { 1 }; " +
      "~local:|f~(1), 1 => ~local:f~(), ~local:f~#1, local:f(), <local:f/>, 'local:f(1)'");
    occurrences("declare namespace a = 'u'; declare namespace b = 'u'; ~a:|f~(), ~b:f~(), c:f()");
    // names with braced URIs
    occurrences("let ~$Q{u}x~ := 1 let $x := 2 return (~|$Q{u}x~, $x)");
    occurrences("let ~$Q{u}x~ := 1 let $x := 2 return (~$Q{|u}x~, $x)");
    // unknown variables
    occurrences("~$a~, ~$|a~, a, a()");
    // names of other kinds
    for(final String query : new String[] { "a|a/aa", "'a|a'", "<a|a/>",
        "declare record r|r(); rr()", "declare record rr(); r|r()", "1", "" }) {
      assertNull(code(query.replace("|", "")).occurrences(
        Math.max(0, query.indexOf('|'))), query);
    }
  }

  /**
   * Checks the occurrences of a function or variable.
   * @param query query string: vertical bar for the position, tildes around expected occurrences
   */
  private static void occurrences(final String query) {
    final String text = query.replaceAll("[|~]", "");
    final StringBuilder sb = new StringBuilder(text);
    for(final int[] range : code(text).occurrences(
        query.replace("~", "").indexOf('|')).reversed()) {
      sb.insert(range[1], '~').insert(range[0], '~');
    }
    assertEquals(query.replace("|", ""), sb.toString());
  }

  /** Usages of functions, types, variables and annotations. */
  @Test public void usages() {
    // functions: declarations, calls, references; other arities are ignored
    final String f = "declare namespace m = 'm'; ";
    usages(f + "declare function ~m:f~($a, $b := 1) { 1 }; ~m:|f~(1), " +
      "1 => ~m:f~(2), ~m:f~#2, m:f()");
    usages(f + "declare function ~m:|f~($a) { 1 }; declare function m:f() { m:f() }; ~m:f~(1)");
    usages(f + "~Q{m}|f~(1), ~m:f~(), $m:f, <m:f/>, 'm:f'");
    // built-in functions
    usages("~cou|nt~(1), ~fn:count~(2), 1 => ~count~(), count, Q{u}count(1)");
    usages("declare function ~count~($a) { 1 }; ~co|unt~(1), fn:count(1), count(1, 2)");
    // records and types
    usages("declare default element namespace 'u'; declare record ~|r~(a); ~Q{u}r~(1), r(1), " +
      "1 instance of ~r~");
    usages("declare record ~r~(a); ~r~(1), ~|r~#1, 1 instance of ~r~, " +
      "fn($a as ~r~*) { $a }, r, $r");
    usages("declare record ~r~(a); declare function f() as ~r|~ { ~r~(1) }; 1");
    usages("declare type ~m:t~ as xs:string; 1 cast as ~m:|t~, 1 instance of element(a, ~m:t~)");
    usages("let $r as ~|r~ := 1 return ($r treat as ~r~, r treat as xs:string, fn() as ~r~ { 1 })");
    usages("declare type ~|r~ as ~r~; declare variable $r as ~r~? external; $r coerce as ~r~");
    usages("typeswitch(1) case ~|r~ return r case $r as ~r~ | ~r~ return r default return 1");
    usages("1 instance of fn(~|r~, ~r~*) as ~r~, 1 instance of array(~r~), " +
      "1 instance of (a|~r~), 1 instance of map(~r~, ~r~), 1 instance of record(r as ~r~), " +
      "%r fn($r := r) { r }");
    // variables: local variables hide global ones
    usages(f + "declare variable ~$m:x~ := 1; let $y := ~$m|:x~ let $m:x := 1 return $m:x");
    usages("declare variable ~$x~ := 1; ~$|x~, let $x := 2 return $x");
    usages("let $x := 1 let ~$x~ := 2 return ~$|x~");
    // annotations
    usages("declare %~a:|b~ function f() { a:b() }; declare %~a:b~('x') %a:c variable $x := 1; 1");
    usages("declare %~priv|ate~ function f() { private() }; fn { %~private~ fn() { 1 } }");

    // other names
    for(final String query : new String[] { "|a", "<|a/>", "'|a'", "", "{ 'a': 1 }?|a" }) {
      assertNull(symbol(query), query);
    }

    // names that can be used in other files
    assertTrue(symbol(f + "|m:f()").global());
    assertTrue(symbol("|count()").global());
    assertTrue(symbol("$m:|f").global());
    assertTrue(symbol("%|private fn() { 1 }").global());
    for(final String query : new String[] { "local:|f()", "|f()", "$|x",
        "let $m:|x := 1 return 1" }) {
      assertFalse(symbol(query).global(), query);
    }
  }

  /**
   * Checks the usages of a name.
   * @param query query string: vertical bar for the position, tildes around expected usages
   */
  private static void usages(final String query) {
    final String text = query.replace("~", "").replaceFirst("\\|", "");
    final StringBuilder sb = new StringBuilder(text);
    final ArrayList<int[]> usages = code(text).usages(symbol(query));
    for(final int[] range : usages.reversed()) {
      sb.insert(range[1], '~').insert(range[0], '~');
    }
    assertEquals(query.replaceFirst("\\|", ""), sb.toString());
  }

  /**
   * Returns the symbol of a query.
   * @param query query string: vertical bar for the position, optional tildes
   * @return symbol (can be {@code null})
   */
  private static Declaration symbol(final String query) {
    return code(query.replace("~", "").replaceFirst("\\|", "")).symbol(
      Math.max(0, query.replace("~", "").indexOf('|')), UNKNOWN);
  }

  /** Unused variables, functions and imports. */
  @Test public void unused() {
    // local variables
    unused("let ~$x~ := 1 return 2");
    unused("let $x := 1 let ~$x~ := $x return 2");
    unused("let ~$x~ as xs:integer := 1 return (let $x := 2 return $x)");
    unused("for $x at ~$y~ in 1 count ~$z~ return 1");
    unused("for $x in 1 group by $x return 1");
    unused("for key $k value ~$v~ in {} return 1");
    unused("for tumbling window $w in 1 start $s at ~$p~ when $s = 1 return 1");
    unused("typeswitch(1) case ~$a~ as xs:integer return 1 default $b return $b");
    unused("let ${ $a, ~$b~ } := {} return $a, let $($c, $d) := 1 return $d");
    // names that are required or ignored
    unused("some $x in 1 satisfies 1, copy $c := <a/> modify () return 1, fn($a) { 1 }");
    unused("let $_ := 1 let $_x := 1 return 1");

    // functions and variables of main modules
    unused("declare variable ~$x~ := 1; declare variable $y external; 1");
    unused("declare function ~f~($a) { 1 }; declare function g() { 1 }; g#0");
    unused("declare function ~f~() { 1 }; declare function f($a) { 1 }; 1 => f()");
    unused("declare function count($a) { 1 }; declare function ~count~($a, $b) { 1 }; count(1)");
    unused("declare %rest:path('') function local:f() { 1 }; 1");
    unused("declare function local:f() { 1 }; function-lookup(#local:f, 0)");
    // library modules
    final String module = "module namespace m = 'm'; ";
    unused(module + "declare function m:f() { 1 }; declare variable $m:x := 1;");
    unused(module + "declare %private function ~m:f~() { 1 };");
    unused(module + "declare %private variable ~$m:x~ := 1;");
    unused(module + "declare %private function m:f() { 1 }; declare function m:g() { m:f() };");
    unused(module + "declare %unit:test %private function m:f() { 1 };");
    unused(module + "declare %Q{u}private function m:f() { 1 };");

    // imports
    final String imprt = "import module namespace n = 'n' at 'n.xqm'";
    unused('~' + imprt + "~; 1");
    for(final String query : new String[] { "n:f()", "$n:x", "1 instance of n:type", "<n:a/>",
        "//n:*", "Q{n}f()", "'n:f'", "function-lookup($n, 1)" }) {
      unused(imprt + "; declare variable $n external; ($n, " + query + ')');
    }
    unused(imprt + "; declare namespace o = 'n'; o:f()");
    unused("import module 'n'; 1");
    unused("import module namespace n = 'n'; xs:QName(`n:{ 1 }`)");
    unused("import module namespace n = 'n'; <a xmlns:p='n'>{ p:f() }</a>");

    // namespaces, records, types
    unused("~declare namespace n = 'n'~; declare namespace o = 'o'; o:f()");
    unused("~declare namespace map = 'http://www.w3.org/2005/xpath-functions/map'~; map:size({})");
    unused("declare record ~r~(a); declare type ~t~ as xs:string; 1");
    unused("declare record r(a); declare type t as r; 1 instance of t");
    unused(module + "declare record m:r(a); declare %private type ~m:t~ as xs:string;");

    // syntax errors
    unused("let $x := 1 return 1 +");
  }

  /**
   * Checks the unused code of a query.
   * @param query query string, with tildes around unused code
   */
  private static void unused(final String query) {
    final String text = query.replace("~", "");
    final StringBuilder sb = new StringBuilder(text);
    for(final int[] range : code(text).unused().reversed()) {
      sb.insert(range[1], '~').insert(range[0], '~');
    }
    assertEquals(query, sb.toString());
  }

  /** Renamed functions, types and variables. */
  @Test public void rename() {
    // references and declarations, shadowed variables
    rename("let $|x := 1 return $x + (let $x := 2 return $x)", "y",
      "let $y := 1 return $y + (let $x := 2 return $x)");
    rename("let $x := 1 let $x := $x|  return $x", "long",
      "let $long := 1 let $x := $long  return $x");
    rename("for $x in 1 group by $x return $|x", "y", "for $y in 1 group by $y return $y");
    rename("fn($|a, $b) { $a }", "c", "fn($c, $b) { $c }");
    rename("let $($a, $b) := 1 return $|a", "c", "let $($c, $b) := 1 return $c");
    // prefixes and URIs are preserved
    rename("declare namespace p = 'u'; let $p:x := 1 return $Q{u}|x", "y",
      "declare namespace p = 'u'; let $p:y := 1 return $Q{u}y");
    // unrelated variables with the same name
    rename("let $|x := 1 return $x, let $y := 2 return $y", "y",
      "let $y := 1 return $y, let $y := 2 return $y");
    // keyword arguments and annotations
    rename("declare function local:f($|a, $b := 1) { $a }; local:f(a := 1, b := 2), f(a := 1)", "c",
      "declare function local:f($c, $b := 1) { $c }; local:f(c := 1, b := 2), f(a := 1)");
    rename("declare %rest:path('/{$a}/{ $ab }/{$a=.+}/$a') function local:f($a, $ab) { $|a }; 1",
      "c", "declare %rest:path('/{$c}/{ $ab }/{$c=.+}/$a') function local:f($c, $ab) { $c }; 1");

    rename("declare %rest:path('/{$a}/{$a.b}/{$aß}') function local:f($|a, $a.b, $aß) { $a }; 1",
      "c", "declare %rest:path('/{$c}/{$a.b}/{$aß}') function local:f($c, $a.b, $aß) { $c }; 1");
    // documentation of parameters
    rename("(:~ @param $a A @param a: A @param $a.b $a :) declare function f($|a, $a.b) { 1 }; 1",
      "c", "(:~ @param $c A @param c: A @param $a.b $a :) declare function f($c, $a.b) { 1 }; 1");
    rename("(:~ @param $a :) declare function f($a) { 1 }; declare function g($|a) { 1 }; 1", "c",
      "(:~ @param $a :) declare function f($a) { 1 }; declare function g($c) { 1 }; 1");
    rename("module namespace m = 'm'; (:~ @param $a :) declare %private function m:f($|a) { 1 };",
      "c", "module namespace m = 'm'; (:~ @param $c :) declare %private function m:f($c) { 1 };");

    // global variables
    rename("declare variable $|x := 1; $x + (let $x := $x return $x)", "y",
      "declare variable $y := 1; $y + (let $x := $y return $x)");
    rename("declare variable $x := 1; $|x", "y", "declare variable $y := 1; $y");
    // functions with a specific number of parameters, references, unit annotations
    rename("declare function |f($a) { f(1), f#1, f() }; declare function f() { 1 }; f(1), $f", "g",
      "declare function g($a) { g(1), g#1, f() }; declare function f() { 1 }; g(1), $f");
    rename("declare function local:f($a, $b := 1) { 1 }; 1 => local:|f()", "g",
      "declare function local:g($a, $b := 1) { 1 }; 1 => local:g()");
    rename("declare %unit:test function local:|f() { 1 }; declare %unit:before('f') function " +
      "local:g() { 'f' }; 1", "h", "declare %unit:test function local:h() { 1 }; " +
      "declare %unit:before('h') function local:g() { 'f' }; 1");
    rename("declare namespace m = 'm'; declare %unit:test function m:|f() { 1 }; " +
      "declare %unit:before('m:f') %unit:after('Q{m}f') function local:g() { 1 }; " +
      "declare %unit:before('f') %unit:after('x:f') function local:h() { 1 }; 1", "h",
      "declare namespace m = 'm'; declare %unit:test function m:h() { 1 }; " +
      "declare %unit:before('m:h') %unit:after('Q{m}h') function local:g() { 1 }; " +
      "declare %unit:before('f') %unit:after('x:f') function local:h() { 1 }; 1");
    // records and types
    rename("declare record |r(a); declare type t as r; r(1) instance of r, r/@r", "s",
      "declare record s(a); declare type t as s; s(1) instance of s, r/@r");
    rename("declare type t as xs:string; fn($t as |t) { $t }", "u",
      "declare type u as xs:string; fn($t as u) { $t }");
    rename("declare type |t as xs:string; a/jnode(t, t)", "u",
      "declare type u as xs:string; a/jnode(t, u)");

    rename("for $a in (let $|x := 1 return $x) return $a", "a",
      "for $a in (let $a := 1 return $a) return $a");
    // conflicts: other declarations, built-in functions, local variables
    rename("declare variable $|x := 1; declare variable $y := 1; $x", "y", null);
    rename("declare variable $|x := 1; let $y := 1 return $x", "y", null);
    rename("declare function |f($a) { 1 }; declare function g($a, $b := 1) { 1 }; 1", "g", null);
    rename("declare function |f($a) { 1 }; f(1), count(1)", "count", null);
    rename("declare function |f($a) { 1 }; f(1)", "if", null);
    rename("declare record |r(a); declare type t as r; 1", "t", null);
    rename("declare record |r(a, b); declare type t as xs:string; 1", "t", null);
    rename("declare function db:|c() { 1 }; 1", "get", null);
    // conflicts: changed references, duplicate names, invalid names
    rename("let $|x := 1 let $y := 2 return $x", "y", null);
    rename("let $y := 1 let $|x := 2 return $y", "y", null);
    rename("declare variable $y := 1; let $|x := 2 return $y", "y", null);
    rename("let $|x := 2 return $y", "y", null);
    rename("fn($|a, $b) { 1 }", "b", null);
    rename("for $|a at $b in 1 return 1", "b", null);
    rename("for tumbling window $|a in 1 start $b when true() return 1", "b", null);
    for(final String name : new String[] { "", "1", "a b", "a:b", "$a" }) {
      rename("let $|x := 1 return $x", name, null);
    }

    // unknown and implicit variables, keys of maps, other names, syntax errors
    for(final String query : new String[] { "$|x", "try { 1 } catch * { $err:|code }",
        "let ${ $|a } := { 'a': 1 } return $a", "let ${ $a } := { 'a': 1 } return $|a",
        "a|a()", "let $|x := 1 return $x +", "let $x as m:|t := 1 return $x",
        "fn($a as |t) { 1 }", "cou|nt(1)", "declare %|x function f() { 1 }; 1", "a/|b",
        "declare record |r(a); declare function r($a, $b) { 1 }; 1" }) {
      assertNull(new XQueryRename(code(query.replace("|", ""))).renames(
        query.indexOf('|')), query);
    }
  }

  /**
   * Renames a function, type or variable.
   * @param query query string: vertical bar for the position
   * @param name new name
   * @param expected expected result (can be {@code null})
   */
  private static void rename(final String query, final String name, final String expected) {
    final XQueryCode code = code(query.replace("|", ""));
    final XQueryRename rename = new XQueryRename(code);
    final ArrayList<Edit> edits = rename.rename(rename.renames(query.indexOf('|')),
      Token.token(name));
    assertEquals(expected, edits == null ? null :
      Token.string(Edit.apply(code.text, edits)), query);
  }

  /**
   * Names of the opened database.
   * @throws IOException I/O exception
   */
  @Test public void databasePaths() throws IOException {
    final Data data = MemBuilder.build(new IOContent("<r><aa id='1'><bb/></aa><ab/></r>"));
    final String fn = "declare function m:f() { ";
    paths(data, "/_", "r");
    paths(data, "/r/_", "aa", "ab");
    paths(data, "//aa/_", "@id", "bb");
    paths(data, "//aa/@_", "id");
    paths(data, "//aa[_", "@id", "bb");
    paths(data, "descendant::_", "aa", "ab", "bb", "r");
    paths(data, "//aa/attribute::_", "id");
    paths(data, "//bb/ancestor::_", "aa", "r");
    paths(data, "/r/_ return 1 }", "aa", "ab");
    // declarations of main and library modules
    paths(data, fn + "/r/_", "aa", "ab");
    paths(data, "module namespace m = 'm'; " + fn + "/r/_ }; " + fn + "1 };", "aa", "ab");
    // no path, unknown context
    paths(data, "_");
    paths(data, "count(_");
    paths(data, "$x/_");
  }

  /**
   * Compares the proposed names of a database with the expected ones.
   * @param data data reference
   * @param query query string, in which an underscore marks the completed string
   * @param expected expected names
   */
  private static void paths(final Data data, final String query, final String... expected) {
    final StringList names = new StringList();
    for(final Completion completion : lists(query, data).getFirst()) names.add(completion.value());
    assertArrayEquals(expected, names.finish(), query);
  }

  /**
   * Definitions, shared with basex-lsp (use: vertical bar, declaration: angle quotation marks).
   * @throws Exception exception
   */
  @Test public void sharedDefinitions() throws Exception {
    final JsonParserOptions options = new JsonParserOptions();
    options.set(JsonOptions.FORMAT, JsonFormat.W3);
    final Value cases = JsonConverter.get(options).convert(
      new IOFile("src/test/resources/definitions.json"));
    assertEquals(24, ((XQArray) cases).structSize());
    for(final Value value : ((XQArray) cases).members()) {
      final String query = Token.string(((XQMap) value).get(Str.get("query")).itemAt(0).
        string(null)), text = query.replaceAll("[|\u2039\u203a]", "");
      final int pos = query.replaceAll("[\u2039\u203a]", "").indexOf('|');
      final int end = query.replaceAll("[|\u2039]", "").indexOf('\u203a');
      // the definition refers to the name without dollar sign
      int start = query.replaceAll("[|\u203a]", "").indexOf('\u2039');
      if(end != -1 && text.charAt(start) == '$') {
        start = end;
        while(XMLToken.isNCChar(text.charAt(start - 1))) start--;
      }
      definition(text, bytes(text, pos), start == -1 ? -1 : bytes(text, start));
    }
  }

  /**
   * Converts a string offset to a byte offset.
   * @param string string
   * @param offset string offset
   * @return byte offset
   */
  private static int bytes(final String string, final int offset) {
    return Token.token(string.substring(0, offset)).length;
  }

  /** Definitions with regard to the scope of a variable. */
  @Test public void scopes() {
    // a variable is not visible in its own binding
    String q = "copy $x := $x modify () return 1";
    definition(q, q.indexOf("$x modify") + 1, -1);
    // arguments of arrow expressions
    q = "declare function f($a, $b) { 1 }; 1 => f(2), 1 => $g(f)";
    definition(q, q.indexOf("f)"), -1);
    // variables after unexpected input
    for(final String body : new String[] { "let $x := 1 return if($x) then 1 esle ",
        "let $x := 1 return $x adn ", "for $x in 1 return <a>{ $x }</a> ",
        "some $x in 1 satisfies $x adn ", "if(1) then let $x := 1 retrun ",
        "(let $x := (b, a) return $x adn 1 ", "let $a b, $x := 1 return ",
        "et $x := 1 return ", "let $x := { 'a': 1 return ", "let $x := fn($a) { 1 return ",
        "let $x := f(1) return $x/(b, a) itersect " }) {
      q = body + "$x";
      definition(q, q.length(), q.indexOf("$x") + 1);
    }
    q = "(let $x := 1 return $x) $x";
    definition(q, q.length(), -1);
    q = "let $x := 1 return $x, $x";
    definition(q, q.length(), -1);
    // base type of a record
    q = "declare record local:p(x); declare record local:q extends local:p(z); 1";
    definition(q, q.lastIndexOf("local:p"), q.indexOf("local:p"));
  }

  /** Declarations of a text with syntax errors. */
  @Test public void recovery() {
    for(final String error : new String[] { "declare function a() { let $x := };",
        "declare function a() { let $x := 1 };", "declare function a() { for $i in (1, 2 };",
        "declare function a() { 1 2 };", "declare function a() { f(1 };",
        "declare function a() { [ 1 };", "declare function a() { if(1 };",
        "declare function a() { <a><b></a> };", "declare function a() { <a b='{ 1 2 }'/> };",
        "declare function a() { 1", "declare function a() { let $x := 1 return",
        "declare function a(", "declare function a($a $b) { 1 };",
        "declare function a() { 1 + };", "declare function a() { 'x\n};" }) {
      declarations(error + "\ndeclare variable $b := 1; $b", "a 1",
        "$b " + (error.contains("\n") ? 3 : 2));
    }
    // missing opening braces, attributes without value
    for(final String body : new String[] { "<p>{ if($x) { 1 } else }: text</p>",
        "<p>{ if($x) then 1 else }: text</p>", "<a>{ $x update }</a>",
        "<p>{ try { $x } catch * }: text</p>", "<p>{ sort($x, (), fn($y) ) }: text</p>",
        "<p>{ (# a:b #) }: text</p>", "<b c= d='e'/>, ", "<b c=>1</b>", "<b c=d/>", "<b c d='e'/>",
        "f($x, a => b, 1)"}) {
      declarations("declare function a($x) { " + body + " };\ndeclare variable $b := 1; $b",
        "a 1", "$b 2");
    }
    declarations("declare fnction a() { 1 }; declare variable $b := 1; $b", "$b 1");
    declarations("declare variable $a := ; declare variable $b := 1; $b", "$a 1", "$b 1");
    declarations("1 + 2; declare variable $b := 1; $b", "$b 1");
  }

  /** Names that are also keywords or built-in functions. */
  @Test public void keywordNames() {
    check("declare function count($for) { 1 };", "KKKKKKK.KKKKKKKK.......VVVV....N...");
    check("for/return", "..........");
    check("f(value := 1)", "...........N.");
    check("{ 'a': 1 }?map", "..SSS..N......");
  }

  /** Declarations with a local name. */
  @Test public void declarationLocal() {
    final String q = "declare function m:f() {}; declare variable $m:v := 1; " +
      "declare variable $w := 2;";
    final ArrayList<Declaration> decls = code(q).declarations();
    assertEquals(q.indexOf("m:f"), Declaration.find(decls, Kind.FUNCTION, "f", 0).pos());
    assertEquals(q.indexOf("m:v"), Declaration.find(decls, Kind.VARIABLE, "v", -1).pos());
    assertEquals(q.indexOf("w :="), Declaration.find(decls, Kind.VARIABLE, "w", -1).pos());
    assertNull(Declaration.find(decls, Kind.FUNCTION, "v", -1));
    // functions with a matching number of parameters are preferred
    final String o = "declare function m:f() {}; declare function m:f($a, $b := 1) {};";
    final ArrayList<Declaration> overloads = code(o).declarations();
    final int first = o.indexOf("m:f"), last = o.lastIndexOf("m:f");
    assertEquals(first, Declaration.find(overloads, Kind.FUNCTION, "f", -1).pos());
    assertEquals(first, Declaration.find(overloads, Kind.FUNCTION, "f", 0).pos());
    assertEquals(last, Declaration.find(overloads, Kind.FUNCTION, "f", 1).pos());
    assertEquals(last, Declaration.find(overloads, Kind.FUNCTION, "f", 2).pos());
    assertEquals(first, Declaration.find(overloads, Kind.FUNCTION, "f", 3).pos());
  }

  /** Private declarations, incomplete annotations. */
  @Test public void declarationHidden() {
    for(final String annotation : new String[] { "", "%private", "% %private", "%(1)" }) {
      final String query = "declare " + annotation + " function local:f() { 1 }; 1";
      final ArrayList<Declaration> decls = code(query).declarations();
      assertEquals("[local:f]", decls.toString(), query);
      assertEquals(annotation.contains("private"), decls.getFirst().hidden(), query);
    }
  }

  /** Outlines of variable bindings. */
  @Test public void outline() {
    outline("declare %private variable $m:v as xs:int := 1;\n", "$m:v", "$m:v as xs:int");
    outline("let $x := 1 + 2\nreturn $x", "$x", "let $x");
    outline("let $x as item()* := 1 return $x", "$x", "let $x as item()*");
    outline("for $i at $p in 1 to 3\nreturn $p", "$i", "for $i");
    outline("for $i at $p in 1 to 3\nreturn $p", "$p", "at $p");
    outline("for $i as xs:int in 1 to 3\nreturn $i", "$i", "for $i as xs:int");
    outline("for (: comment :) $i in 1 to 3 return $i", "$i", "for $i");
    outline("fn($args) { $args }", "$args", "$args");
    outline("declare function f(\n  $a  as map( * ),\n  $b := (1, 2)\n) { };", "$a",
      "$a as map( * )");
    outline("declare function f(\n  $a  as map(*),\n  $b := (1, 2)\n) { };", "$b", "$b");
    outline("fn($a as (xs:int | xs:string)?) { }", "$a", "$a as (xs:int | xs:string)?");
    outline("$x", "$x", "$x");
    outline("typeswitch(1) case $a as xs:int | xs:string return $a default return 1", "$a",
      "case $a as xs:int | xs:string");
    outline("typeswitch(1) case a return 1 default $b return $b", "$b", "default $b");
  }

  /**
   * Checks the outline of the variable binding with the specified name.
   * @param query query string
   * @param name variable name, which is located at its first occurrence
   * @param expected expected outline
   */
  private static void outline(final String query, final String name, final String expected) {
    assertEquals(expected, code(query).outline(code(query).name(query.indexOf(name) + 1)), query);
  }

  /** Visibility of variables. */
  @Test public void visible() {
    // positions: variable (_), expression (|)
    visible("let $_x := 1 return |$x", true);
    visible("let $x := 1 return |$_x", true);
    visible("let $_x := |1 return $x", false);
    // hidden variables
    visible("let $_x := 1 let $x := $x + 1 return |$x", false);
    visible("let $x := 1 let $_x := $x + 1 return |$x", true);
    visible("let $x := 1 let $x := |$_x + 1 return $x", true);
    visible("let $x := 1 let $_x := |$x + 1 return $x", false);
    // functions
    visible("declare function local:f($_n) { |$n }; let $n := 1 return $n", true);
    visible("declare function local:f($n) { |$n }; let $_n := 1 return $n", false);
    visible("let $_x := 1 return fn($y) { |$x + $y }", true);
    visible("let $x := 1 return |(fn($y) { $x + $_y })", false);
  }

  /**
   * Checks if a variable is visible at the position of an expression.
   * @param query query string with markers for the variable (_) and the expression (|)
   * @param expected expected result
   */
  private static void visible(final String query, final boolean expected) {
    final XQueryCode code = code(query.replaceAll("[_|]", ""));
    assertEquals(expected, code.visible(code.name(query.replace("|", "").indexOf('_')),
      query.replace("_", "").indexOf('|')), query);
  }

  /**
   * Checks the definition of the name at the specified position.
   * @param query query string
   * @param pos position of the name
   * @param expected expected position of the definition ({@code -1}: none)
   */
  private static void definition(final String query, final int pos, final int expected) {
    final SyntaxName name = code(query).name(pos);
    assertEquals(expected, name == null || name.declares() || name.decl() == null ? -1 :
      name.decl().start, query);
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
    completion("declare default element _", "namespace", "namespace '|';");
    completion("import _", "module", "module namespace | = '';");
    completion("import module _", "namespace", "namespace | = '';");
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
    completion("1 instance of (: comment :) _", "count", null);
    // variables and steps are no keywords
    completion("let $as := 1 return $as _", "count", "count(|)");
    completion("//as _", "count", "count(|)");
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
    // the typed name may equal the name of an outer element
    completion("<p><pre></_p", "pre", "pre");
    completion("<p><pre></_p", "p", null);
    // no element is open
    completion("<a></a></_", "a", null);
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
    completion("let $a := 1 (: ; :) return _", "$a", "$a");
    // default values cannot refer to other parameters
    completion("declare function f($a, $b := _) { 1 };", "$a", null);
    completion("declare function f($a, $b := 1) { _ };", "$a", "$a");
    // variables of a catch clause
    completion("try { 1 } catch * { _ }", "$err:code", "$err:code");
    completion("try { _ } catch * { 1 }", "$err:code", null);
  }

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
    assertEquals("order by", proposals("for $x in 1 to 3 where $x > 1 _ord").get(0));
    assertEquals("then", proposals("if (1) _th").get(0));
    assertEquals("else", proposals("if ($a) then 'b' _el").get(0));
    assertEquals("in", proposals("for $x _i").get(0));
    assertEquals("and", proposals("1 instance of item()* _an").get(0));
    // only keywords that can follow the operand
    assertFalse(proposed("for $x in 1 _th", "then"));
    assertFalse(proposed("if (1) _re", "return"));
    assertFalse(proposed("2 * _an", "and"));
    assertFalse(proposed("declare function f() { 1 }; 1 _sa", "satisfies"));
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
    // unexpected input continues the preceding expression
    for(final String start : new String[] { "", "(", "f(", "if(", "typeswitch(", "validate {",
        "(# a:b #) {" }) {
      completion(start + "let $x := 1 return $x _$y", "$x", "$x");
      completion(start + "let $x := 1 return $x, _$y", "$x", null);
      completion(start + "$x := 1 _$y", "$x", "$x");
    }
  }

  /** Declared types and the fields of records. */
  @Test public void declaredTypes() {
    completion("declare record person(name, age); declare variable $p as _", "person", "person");
    completion("declare type my-type as xs:string; let $v as _", "my-type", "my-type");
    // constructors of named types
    for(final String type : new String[] { "xs:string", "enum('a')", "(xs:string | xs:integer)" }) {
      completion("declare type my-type as " + type + "; _", "my-type", "my-type(|)");
    }
    for(final String type : new String[] { "map(*)", "fn(*)", "node()", "item()", "r" }) {
      final String decl = "declare record r(a); declare type my-type as " + type + "; ";
      completion(decl + '_', "my-type", null);
      completion(decl + "let $v as _", "my-type", "my-type");
    }
    completion("declare type my-type as map(*); declare function my-type($a) { 1 }; _", "my-type",
      "my-type(|)");
    completion("declare record person(name, age as xs:integer); $p?_", "age", "age");
    completion("declare record person(name, age); $p?_", "name", "name");
  }

  /** Arities of a function are merged if their parameter names match. */
  @Test public void arities() {
    labels("declare function abc($a) {}; declare function abc($a, $b) {}; _abc", "abc(a, b?)");
    labels("declare function abc($a, $b) {}; declare function abc() {}; _abc", "abc(a?, b?)");
    labels("declare function abc($a, $b := 1) {}; declare function abc($a, $b, $c) {}; _abc",
      "abc(a, b?, c?)");
    labels("declare function abc($a.c, $x:y := 1) {}; _abc", "abc(a.c, x:y?)");
    labels("declare function abc($a.) {}; declare function abc($a., $b) {}; _abc", "abc(a., b?)");
    // fixed fields are no parameters
    labels("declare record abc(%fixed a := 1, b, c := 2); _abc", "abc(b, c?)");
    // the signature of a declared function
    signature("declare function ab($a) {}; declare function ab($a, $b) {}; ab(_", "(a, b?)");
  }

  /** Signatures of called functions. */
  @Test public void signatures() {
    final String fn = "http://www.w3.org/2005/xpath-functions";
    signature("count(_", "(input)");
    signature("fn:count(_", "(input)");
    signature("Q{" + fn + "}count(_", "(input)");
    signature("declare namespace f = '" + fn + "'; f:count(_", "(input)");
    signature("unknown(_", null);
    // functions of other namespaces with the name of a built-in function
    signature("Q{u}count(_", null);
    signature("declare namespace array = 'u'; array:put(_", null);
    signature("declare default function namespace 'u'; count(_", null);
    // declared functions, called with different names
    final String decl = "declare namespace p = 'u'; declare function p:count($a, $b) {}; ";
    signature(decl + "p:count(_", "(a, b)");
    signature(decl + "Q{u}count(_", "(a, b)");
    signature(decl + "count(_", "(input)");
    // declarations with different parameter names are not merged
    signature("declare function f($a) {}; declare function f($b, $c) {}; f(_", "(a)");
  }

  /**
   * Compares the signature of the function call that encloses the caret with the expected one.
   * @param query query string, in which an underscore marks the caret
   * @param expected argument string (can be {@code null})
   */
  private static void signature(final String query, final String expected) {
    final XQueryCode code = code(query.replace("_", ""));
    final Signature signature = code.signature(code.call(query.indexOf('_')).name(), UNKNOWN);
    assertEquals(expected, signature == null ? null : signature.toString(), query);
  }

  /** Function call that encloses the caret. */
  @Test public void calls() {
    call("replace(_", "replace 0");
    call("replace('a', _", "replace 1");
    call("replace('a', _) + 1", "replace 1");
    call("fn:replace(_)", "fn:replace 0");
    call("Q{u}replace(_)", "Q{u}replace 0");
    call("replace(count(1), _", "replace 1");
    call("replace(count(_), 1", "count 0");
    // brackets and commas in strings, comments and constructors
    call("replace('(,', (: (, :) <a>(,</a>, _", "replace 2");
    call("replace(<a>{ count(_ }</a>", "count 0");
    // keyword arguments can be specified in any order
    call("replace('a', flags := _", "replace -1 flags");
    call("replace('a', flags := 'x', _", "replace -1");
    // no argument list
    call("replace_('a')", null);
    call("replace('a')_", null);
    call("replace((_", null);
    call("replace([_", null);
    call("replace($a[_", null);
    call("if(_", null);
    call("declare function f(_", null);
    // the arrow operator supplies the first argument
    call("$a => replace(_", "replace 1");
    call("$a =!> replace('a', _", "replace 2");
    // the commas and assignments of clauses are no part of the argument list
    call("replace(let $a := 1, $b := _", "replace 0");
    call("replace(for $a in 1, $b in 2 return _", "replace 0");
  }

  /** Parameter names are proposed as keyword arguments. */
  @Test public void keywordArguments() {
    completion("replace('a', 'b', 'c', _", "flags", "flags := ");
    completion("fn:replace(_", "value", "value := ");
    completion("array:put(_", "position", "position := ");
    completion("array:put(_", "source", null);
    completion("Q{u}replace(_", "flags", null);
    completion("replace((: comment :) _", "value", "value := ");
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
    final IOFile module2 = new IOFile(dir, "m2.xqm");
    dir.md();
    module.write("module namespace x = 'x';\n" +
      "declare variable $x:v := 1;\n" +
      "declare record x:rec(a); declare type x:type as xs:string;\n" +
      "declare %private type x:priv as xs:string;\n" +
      "declare function x:hello($a) { $a };");
    try {
      final String imprt = "import module namespace m = 'x' at 'm.xqm'; ";
      completion(imprt + '_', "m:hello", "m:hello(|)");
      completion(imprt + '_', "$m:v", "$m:v");
      completion(imprt + "m:hello(_", "a", "a := ");
      final XQueryCode code = code(imprt + "m:hello($m:v)");
      final ModuleResolver modules = (uri, location) ->
        new ArrayList<>(Collections.singletonList(new IOFile(dir, location)));
      final int f = imprt.length() + 2, v = f + 8;
      assertEquals("(a)", code.signature(code.call(v).name(), modules).toString());
      assertEquals("m:hello(a)", code.outline(code.name(f), modules));
      assertEquals("$x:v", code.outline(code.name(v), modules));
      // declarations are not outlined
      final XQueryCode decl = code("declare %private function f($a) { }; f(1)");
      assertNull(decl.outline(decl.name(26), modules));
      assertEquals("f(a)", decl.outline(decl.name(37), modules));
      // records and types
      completion(imprt + "1 instance of _", "m:rec", "m:rec");
      completion(imprt + "declare variable $v as _", "m:type", "m:type");
      completion(imprt + "1 instance of _", "m:priv", null);
      completion(imprt + "1 instance of _", "m:hello", null);
      completion("import module 'x' at 'm.xqm'; 1 instance of _", "type", "Q{x}type");
      // imports without prefix
      completion("import module 'x' at 'm.xqm'; h_", "hello", "Q{x}hello(|)");
      completion("import module 'x' at 'm.xqm'; $v_", "$v", "$Q{x}v");
      // modules without location are ignored
      completion("import module namespace m = 'x'; _", "m:hello", null);
      // modules with several locations
      module2.write("module namespace x = 'x'; declare function x:bye($b) { $b };");
      final String imprts = "import module namespace m = 'x' at 'm.xqm', 'm2.xqm'; ";
      completion(imprts + '_', "m:hello", "m:hello(|)");
      completion(imprts + '_', "m:bye", "m:bye(|)");
      final XQueryCode bye = code(imprts + "m:bye(1)");
      final int b = imprts.length() + 2;
      assertEquals("m:bye(b)", bye.outline(bye.name(b), modules));
    } finally {
      module.delete();
      module2.delete();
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
        Completions.candidates(query.substring(pos + 1), lists(query, null))) {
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
   * @param data opened database (can be {@code null})
   * @return candidates, ordered by relevance
   */
  private static ArrayList<ArrayList<Completion>> lists(final String query, final Data data) {
    final Syntax syntax = new SyntaxXQuery();
    syntax.init(PLAIN);

    final int pos = query.indexOf('_');
    return syntax.completions(Token.token(query.substring(0, pos) + query.substring(pos + 1)), pos,
      (uri, location) -> {
        final IOFile file = location != null ? new IOFile(Sandbox.sandbox(), location) :
          ModuleLoader.file(Sandbox.sandbox(), uri);
        return file != null ? new ArrayList<>(Collections.singletonList(file)) : new ArrayList<>();
      }, data);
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
    for(final ArrayList<Completion> list : lists(query, null)) {
      for(final Completion completion : list) {
        if(value == null && match.equals(completion.match())) value = completion.value();
      }
    }
    assertEquals(expected, value, query);
  }

  /**
   * Compares the function call that encloses the caret with the expected one.
   * @param query query string, in which an underscore marks the caret
   * @param expected name, index of the parameter, and keyword (can be {@code null})
   */
  private static void call(final String query, final String expected) {
    final int pos = query.indexOf('_');
    final String text = query.substring(0, pos) + query.substring(pos + 1);
    final XQueryCode.Call call = code(text).call(pos);
    assertEquals(expected, call == null ? null :
      text.substring(call.name().node.start, call.name().node.end) + ' ' + call.arg() +
      (call.keyword() == null ? "" : ' ' + call.keyword()), query);
  }

  /**
   * Compares the declarations of a query with the expected ones.
   * @param query query string
   * @param expected expected declarations (name, followed by the line)
   */
  private static void declarations(final String query, final String... expected) {
    final StringList names = new StringList();
    for(final Declaration declaration : code(query).declarations()) {
      names.add(declaration.name() + ' ' + query.substring(0, declaration.pos()).split("\n", -1).
        length);
    }
    assertArrayEquals(expected, names.finish(), query);
  }

  /**
   * Returns the code of a query.
   * @param query query string
   * @return code
   */
  private static XQueryCode code(final String query) {
    return new XQueryCode(Token.token(query));
  }

  /**
   * Compares the colors that are assigned to a query with the expected legend.
   * @param query query string
   * @param expected expected legend ({@code .}: plain, {@code K}: keyword, {@code V}: variable,
   *   {@code N}: number, {@code C}: comment, {@code S}: string)
   */
  private static void check(final String query, final String expected) {
    assertEquals(expected, legend(new SyntaxXQuery(), query, "KVNCS."), query);
  }
}
