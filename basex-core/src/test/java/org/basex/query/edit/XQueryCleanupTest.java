package org.basex.query.edit;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.function.*;

import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for cleaning up XQuery texts.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XQueryCleanupTest {
  /** Unused clauses and bindings. */
  @Test public void clauses() {
    code("let $x := 1 let $y := 2 return $y", "let $y := 2 return $y");
    code("let $x := 1\nlet $y := 2\nreturn $y", "let $y := 2\nreturn $y");
    code("for $x in 1\n  let $y := 2 (: y :)\n  (: x :)\n  return $x",
      "for $x in 1\n  (: x :)\n  return $x");
    code("let $x := 1, $y := 2 return $y", "let $y := 2 return $y");
    code("let $x := 1, $y := 2 return $x", "let $x := 1 return $x");
    code("let $x := 1,\n    $y := 2,\n    $z := 3\nreturn $x + $z",
      "let $x := 1,\n    $z := 3\nreturn $x + $z");
    // comments of other bindings
    code("let $x := 1, (: x :)\n    $y := 2, (: y :)\n    $z := 3 (: z :)\nreturn $x + $z",
      "let $x := 1, (: x :)\n    $z := 3 (: z :)\nreturn $x + $z");
    code("let $x := 1, (: x :)\n    $y := 2 (: y :)\nreturn $x", "let $x := 1 (: x :)\nreturn $x");
    code("let $x := 1, (: x :)\n    (: y :)\n    $y := 2\nreturn $y",
      "let (: y :)\n    $y := 2\nreturn $y");
    code("for $b in 1 let $a := $b, $y := (1)return $a", "for $b in 1 let $a := $b return $a");
    // removals that allow for other ones
    code("for $a in 1 let $x := 1 let $y := $x return $a", "for $a in 1 return $a");
    // the first clause must introduce a variable
    code("let $x := trace(1) return 2", null);
    code("let $x := 1 where true() return 2", null);
    code("let $x := 1 let $y := 2 return 3", "3");
    // expressions with a single clause
    code("let $x := 1 return 2", "2");
    code("1, (let $x := 1 (: x :)\nreturn (2, 3)), 4", "1, ((2, 3)), 4");
    code("if(1) then let $x := 1 return(: 2 :)2 else 3", "if(1) then (: 2 :)2 else 3");
    code("let $x := 1\n(: r :)\nreturn 2", null);
    code("<a>{let $x := 1 return { 'k': 2 }?k}</a>", "<a>{ { 'k': 2 }?k}</a>");
    code("(let $x := 1 return #a)", "( #a)");
    code("let $x := 1 for $y in 1 return $y", "for $y in 1 return $y");
    code("let $x := 1 for tumbling window $w in 1 start when true() return $w",
      "for tumbling window $w in 1 start when true() return $w");
    // destructuring
    code("let ${ $a, $b } := {} return $a", "let ${ $a } := {} return $a");
    code("let ${ $a, $b } := {} return $b", "let ${ $b } := {} return $b");
    code("for $x in 1 let ${ $a, $b } := {} return $x", "for $x in 1 return $x");
    code("let $($a, $b) := 1 return $b", null);
    // ignored variables
    code("for $x in 1 let $_ := 1 return $x", null);
  }

  /** Other unused variables. */
  @Test public void variables() {
    code("for $x at $y in 1 return $x", "for $x in 1 return $x");
    code("for $x at $y in 1 count $z return $x", "for $x in 1 return $x");
    code("for $x score $s in 1 return $x", "for $x in 1 return $x");
    code("for key $k value $v in {} return $k", "for key $k in {} return $k");
    code("for tumbling window $w in 1 start $s at $p previous $q next $n when $s = 1 return $w",
      "for tumbling window $w in 1 start $s when $s = 1 return $w");
    code("for sliding window $w in 1 start $s when true() end $e at $p when $p = 1 return $w",
      "for sliding window $w in 1 start when true() end at $p when $p = 1 return $w");
    code("typeswitch(1) case $a as xs:integer return 1 default $b return 2",
      "typeswitch(1) case xs:integer return 1 default return 2");
    code("typeswitch(1) case$a as xs:integer return 1 default$b return 2",
      "typeswitch(1) case xs:integer return 1 default return 2");
  }

  /** Values of unused variables with possible side effects. */
  @Test public void effects() {
    for(final String expr : new String[] { "1 + 2", "a/b[c = 'd']", "<a>{ 1 }</a>", "count((1, 2))",
        "1 => string()", "count#1", "xs:integer('1')", "fn($a) { $a }", "db:get('x')",
        "map:size({ 'a': 1 })", "if(1) then 2 else 3", "sort(1)", "function-arity($x)", "doc('x')",
        "deep-equal(1, 2)", "generate-id()", "concat(1, 2, 3)" }) {
      code("for $x in 1 let $y := " + expr + " return $x", "for $x in 1 return $x");
    }
    for(final String expr : new String[] { "trace(1)", "(1, error())", "file:write('a', 'b')",
        "file:exists#1", "local:f()", "local:f#0", "1 => local:f()", "$f()", "$f(1)?a",
        "1 => $f()", "for-each(1, $f)", "sort(1, (), $f)", "sort(1, key := $f)", "sort#3",
        "replace('a', 'b', $f)", "parse-json('1', { 'fallback': $f })",
        "map:merge({}, { 'duplicates': $f })", "deep-equal(1, 2, { 'debug': true() })",
        "Q{java:java.lang.System}gc()", "m:f()",
        "function() { trace(1) }", "(# basex:nondeterministic #) { 1 }", "delete node <a/>",
        "for $a in 1 trace $a return $a" }) {
      code("import module namespace m = 'm'; declare variable $f external; " +
        "declare %rest:path('') function local:f() { 1 }; for $x in 1 let $y := " + expr +
        " return $x", null);
    }
  }

  /** Unused functions and global variables. */
  @Test public void declarations() {
    code("declare variable $x := trace(1); 1", "1");
    code("declare function local:f() { 1 }; 1", "1");
    code("declare function local:f() { local:g() };\ndeclare function local:g() { 1 };\n1", "1");
    code("declare function local:f() { let $x := 1 let $y := 2 return $y }; 1", "1");
    // comments
    code("(: a :)\n(:~ f :)\ndeclare function local:f() { 1 }; (: b :)\n\n1", "(: a :)\n\n1");
    code("declare variable $x external;\ndeclare variable $y := 1;\n\n$x",
      "declare variable $x external;\n\n$x");
    code("(:~ module :)\n\ndeclare variable $x := 1;\n\n1", "(:~ module :)\n\n1");
    code("(:~ module :)\n\n(:~ f :)\ndeclare function local:f() { 1 };\n\n1",
      "(:~ module :)\n\n1");
    code("declare function local:f() { 1 }; (:~ g :)\ndeclare function local:g() { 2 };\nlocal:g()",
      "(:~ g :)\ndeclare function local:g() { 2 };\nlocal:g()");
    // records and types
    code("declare record r(a);\n(:~ t :)\ndeclare type t as xs:string;\n1", "1");
    code("declare record r(a); declare type t as r; 1 instance of t", null);
    code("declare record r(a); declare record s extends r(b); 1", null);
    // library modules
    code("module namespace m = 'm';\n\ndeclare record m:r(a);", null);
    code("module namespace m = 'm';\n\ndeclare %private record m:r(a);",
      "module namespace m = 'm';");
    final String module = "module namespace m = 'm';\n\n",
      func = "declare function m:f() { 1 };\n";
    code(module + "declare %private variable $m:x := 1;\n\n" + func, module + func);
    code(module + func + "\n(:~ g :)\ndeclare %private function m:g() { 1 };\n", module + func);
    code(module + func, null);
  }

  /** Unused and redundant namespace declarations. */
  @Test public void namespaces() {
    namespaces("declare namespace a = 'a'; 1", "1");
    namespaces("declare namespace a = 'a';\ndeclare namespace b = 'b';\nb:c",
      "declare namespace b = 'b';\nb:c");
    namespaces("(:~ module :)\ndeclare namespace a = 'a';\n1", "(:~ module :)\n\n1");
    namespaces("(:~ module :)\n(: a :)\ndeclare namespace a = 'a';\n1",
      "(:~ module :)\n(: a :)\n\n1");
    namespaces("declare namespace p = 'http://p'; 'http://p'", "'http://p'");
    namespaces("declare namespace p = 'http://p'; ' p:a'", null);
    for(final String expr : new String[] { "xs:QName('b')", "QName('b', 'c')",
        "$a treat as xs:QName", "element { 'b' } { }", "rename node $a as 'b'",
        "$a cast as xs:string",
        "local-name-from-QName($a)" }) {
      namespaces("declare namespace a = 'a'; " + expr, expr);
    }
    final String module = "module namespace m = 'm';\n";
    namespaces(module + "declare namespace a = 'a';\ndeclare namespace b = 'b';\n", module);
    // predeclared prefixes
    namespaces("declare namespace map = 'http://www.w3.org/2005/xpath-functions/map'; map:size({})",
      "map:size({})");
    namespaces("declare namespace map = 'map'; map:size({})", null);
    namespaces("declare namespace map = 'map'; 1", "1");
    // other references
    for(final String expr : new String[] { "a:b()", "$a:b", "a:b", "//a:*", "<a:b/>", "<b a:c=''/>",
        "1 instance of element(a:b)", "xs:QName('a:b')", "`a:{ 1 }`", "#a:b", "(# a:b #) { 1 }",
        "element a:b { }", "element { $a } { }", "attribute { $a } { }", "$a cast as xs:QName",
        "$a => xs:QName()", "xs:QName#1", "$a ! xs:QName()", "$a cast as m:q",
        "$a cast as (xs:QName | xs:string)", "map-to-element($a)",
        "Q{http://www.w3.org/2001/XMLSchema}QName($a)", "rename node $a as $b",
        "xs:QName('a' || ':b')", "function-lookup($a, 1)", "declare option a:b 'c'; 1",
        "declare %a:b variable $c := 1; 1",
        "declare type t as xs:QName; $a cast as t", "declare decimal-format a:b NaN = 'x'; 1" }) {
      namespaces("declare namespace a = 'a'; " + expr, null);
    }
    namespaces("declare namespace a = 'a'; declare default element namespace 'b'; 1",
      "declare default element namespace 'b'; 1");
  }

  /** Parameters in documentation comments. */
  @Test public void docs() {
    final String a = " : @param $a A", b = " : @param $b B\n :   more", r = " : @return R";
    final String doc = "(:~\n : Doc.\n";
    docs("$a, $b", doc + a + '\n' + b + '\n' + r + "\n :)", null);
    // order, new and removed parameters
    docs("$a, $b", doc + b + '\n' + a + '\n' + r + "\n :)",
      doc + a + '\n' + b + '\n' + r + "\n :)");
    docs("$a, $b, $c := 1", doc + b + '\n' + r + "\n :)",
      doc + " : @param $a TODO\n" + b + "\n : @param $c TODO\n" + r + "\n :)");
    docs("$b", doc + a + '\n' + b + '\n' + r + "\n :)", doc + b + '\n' + r + "\n :)");
    docs("", doc + a + '\n' + r + "\n :)", doc + r + "\n :)");
    docs("$a", doc + r + "\n :)", doc + " : @param $a TODO\n" + r + "\n :)");
    docs("$a", doc + " :)", doc + " : @param $a TODO\n :)");
    // renamed parameters
    docs("$a, $c", doc + a + '\n' + b + '\n' + r + "\n :)",
      doc + a + '\n' + b.replace("$b", "$c") + '\n' + r + "\n :)");
    docs("$c", doc + " : @param a: A\n :)", doc + " : @param c: A\n :)");
    docs("$a", doc + " : @param $a, A\n :)", null);
    docs("$a", doc + " : @param $a:first value\n :)", null);
    // several parameters may have been renamed
    docs("$c, $d", doc + a + "\n :)", null);
    docs("$c, $d", doc + a + '\n' + b + "\n :)", null);
    docs("$c, $d", doc + " : @param $a\n :)", doc + " : @param $c TODO\n : @param $d TODO\n :)");
    docs("$c, $d", doc + " : @param $a TODO\n : @param $b TODO\n :)",
      doc + " : @param $c TODO\n : @param $d TODO\n :)");
    // other styles
    docs("$a", "(:~ Doc. :)", "(:~\n : Doc.\n : @param $a TODO\n :)");
    docs("$a", "(:~ Doc.\n : More. :)", "(:~ Doc.\n : More.\n : @param $a TODO :)");
    docs("$a", "(:~ @param $a A :)", null);
    docs("$a, $b", "(:~ @param $a A :)", "(:~\n : @param $a A\n : @param $b TODO\n :)");
    docs("$a, $b", "(:~\n  Doc.\n  @param $a A :)",
      "(:~\n  Doc.\n  @param $a A\n  @param $b TODO :)");
    docs("$a, $b", doc + " : @param  a  A\n :)", doc + " : @param  a  A\n : @param  b TODO\n :)");
    docs("$a, $a", doc + a + "\n :)", null);
    docs("$p:a", doc + " : @param $p:a A\n :)", null);
    // tags that are not placed at the start of a line
    docs("$a, $c", "(:~ @param $a A @param $b B :)", null);
    // missing comments, comments of the module, other comments
    final String stub = "(:~\n : TODO\n : @param $a TODO\n : @return TODO\n :)";
    docs("$a", "", '\n' + stub);
    docs("", "", "\n(:~\n : TODO\n : @return TODO\n :)");
    docs("$a", "(: Doc. :)", "(: Doc. :)\n" + stub);
    final String func = "declare function local:g() { 1 };\n";
    docs("", "(:~ F. :)\n" + func + "\n(:~ G. :)\n", null);
    clean("(:~ M. :)\nmodule namespace m = 'm';\n\n(:~ F. :)\n\n" +
      "declare function m:f() { 1 };", null, XQueryCleanup::docs);
    docs("$a", "(:~\n : F.\n : @param $a A\n :)\n", null);
    // descriptions with names of attributes, other tags
    docs("$a", "(:~\n : Value of the\n : @id attribute.\n :)",
      "(:~\n : Value of the\n : @id attribute.\n : @param $a TODO\n :)");
    docs("$a, $b", "(:~\n : @param $a value of the\n : @id attribute\n : @param $b B\n :)", null);
    docs("$a", "(:~\n : @return R\n : @other O\n :)",
      "(:~\n : @param $a TODO\n : @return R\n : @other O\n :)");
  }

  /** Documentation of modules. */
  @Test public void modules() {
    final String stub = "(:~\n : TODO\n :)\n", doc = "(:~ F. :)\n";
    // library modules
    final String decl = "module namespace m = 'm';\n", func = "declare function m:f() { 1 };";
    modules(decl, stub + decl);
    modules("xquery version '4.0';\n" + decl, "xquery version '4.0';\n" + stub + decl);
    modules("(: license :)\n\n" + decl + doc + func,
      "(: license :)\n\n" + stub + decl + doc + func);
    modules(decl + '\n' + doc + '\n' + func, stub + decl + '\n' + doc + '\n' + func);
    modules("(:~ M. :)\n" + decl + doc + func, null);
    modules(decl + "declare %private function m:f($a) { 1 };\n" +
      "declare variable $m:x := 1; declare function m:g() as empty-sequence() { () };",
      stub + decl + "(:~\n : TODO\n : @param $a TODO\n : @return TODO\n :)\n" +
      "declare %private function m:f($a) { 1 };\n(:~ TODO :)\ndeclare variable $m:x := 1; " + stub +
      "declare function m:g() as empty-sequence() { () };");
    modules("(:~ M. :)\n" + decl + "declare function m:f($a) as empty-sequence() { () };",
      "(:~ M. :)\n" + decl + "(:~\n : TODO\n : @param $a TODO\n :)\n" +
      "declare function m:f($a) as empty-sequence() { () };");
    // main modules
    final String local = "declare function local:f() as empty-sequence() { () };\n1";
    modules("1", stub + '1');
    modules("xquery version '4.0';\n1", "xquery version '4.0';\n" + stub + '1');
    modules(local, stub + local);
    modules(doc + local, null);
    modules("declare namespace a = 'a';\n" + doc + local,
      stub + "declare namespace a = 'a';\n" + doc + local);
    modules("(:~ M. :)\n\n" + local, "(:~ M. :)\n\n" + stub + local);
    modules("(:~ M. :)\n1", null);
    // variables, records, types
    modules("declare variable $a := 1;\n$a", "(:~ TODO :)\ndeclare variable $a := 1;\n$a");
    modules("(:~ A. :)\ndeclare variable $a := 1;\ndeclare record r(a);\ndeclare type t as r;\n1",
      "(:~ A. :)\ndeclare variable $a := 1;\n(:~\n : TODO\n : @param a TODO\n :)\n" +
      "declare record r(a);\n" +
      "(:~ TODO :)\ndeclare type t as r;\n1");
    modules("(:~ M. :)\n\ndeclare variable $a := 1; $a",
      "(:~ M. :)\n\n(:~ TODO :)\ndeclare variable $a := 1; $a");
  }

  /** Completed comments. */
  @Test public void comments() {
    final String func = "\ndeclare function local:f($a) { 1 };\n1";
    comment("(:~| :)" + func, "(:~\n : \n : @param $a TODO\n : @return TODO\n :)" + func);
    comment("(:~|:)" + func, "(:~\n : \n : @param $a TODO\n : @return TODO\n :)" + func);
    comment("1;\n  (:~| :)\n  declare record r(a);",
      "1;\n  (:~\n   : \n   : @param a TODO\n   :)\n  declare record r(a);");
    comment("(:~| :)\ndeclare variable $a := 1; $a", "(:~\n : \n :)\ndeclare variable $a := 1; $a");
    comment("(:~| :)\nmodule namespace m = 'm';", "(:~\n : \n :)\nmodule namespace m = 'm';");
    comment("(:~| :)", "(:~\n : \n :)");
    // incomplete code
    final String start = "\ndeclare function local:f($a, ";
    comment("(:~| :)" + start, "(:~\n : \n : @param $a TODO\n : @return TODO\n :)" + start);
    // other comments and positions
    for(final String text : new String[] { "(:| :) 1", "(:~ | :) 1", "(:~| a :) 1",
        "(:~|", "(:~|$a", "(:~|\n1\n", "|1" }) {
      comment(text, null);
    }
  }

  /**
   * Completes a comment.
   * @param text text with a vertical bar for the position of the caret
   * @param expected expected result ({@code null}: unchanged)
   */
  private static void comment(final String text, final String expected) {
    final byte[] token = Token.token(text.replace("|", ""));
    final Edit edit = new XQueryCleanup(new XQueryCode(token)).comment(text.indexOf('|'));
    assertEquals(expected, edit == null ? null : Token.string(Edit.apply(token, List.of(edit))));
  }

  /** Normalized quotes. */
  @Test public void quotes() {
    quotes("import module namespace r=\"X\" at \"Y\"; r:f()",
      "import module namespace r='X' at 'Y'; r:f()");
    quotes("\"\", \"a\", \"&quot;&amp;\", \"a \"\"b\"\"\", \"ä\"",
      "'', 'a', '&quot;&amp;', 'a \"b\"', 'ä'");
    quotes("'a', \"it's\", 'it''s', `\"a\"`, ``[\"a\"]" + "``, (: \"a\" :) 1", null);
    quotes("<a b=\"c\" d='{ \"e\" }'>\"f\" { \"g\" }</a>",
      "<a b=\"c\" d='{ \"e\" }'>\"f\" { 'g' }</a>");
    quotes("declare %a:b(\"c\") variable $d := \"e\"; $d",
      "declare %a:b('c') variable $d := 'e'; $d");
  }

  /**
   * Normalizes the quotes of a text.
   * @param text text
   * @param expected expected result ({@code null}: unchanged)
   */
  private static void quotes(final String text, final String expected) {
    clean(text, expected, XQueryCleanup::quotes);
  }

  /** Documentation of records. */
  @Test public void records() {
    final String a = " : @param a A\n", b = " : @param b B\n", end = " :)\n";
    final String record = "declare record r(a as xs:string, b := 1, %fixed c := 2);\n1";
    modules(record,
      "(:~\n : TODO\n : @param a TODO\n : @param b TODO\n : @param c TODO\n" + end + record);
    modules("declare record r(); 1", "(:~ TODO :)\ndeclare record r(); 1");
    modules("(:~ x :)\ndeclare record s(a, b); 1",
      "(:~\n : x\n : @param a TODO\n : @param b TODO\n :)\ndeclare record s(a, b); 1");
    modules("(:~ x :)\ndeclare record s(); 1", null);
    // order, new and removed fields
    modules("(:~\n : R.\n" + b + a + end + record,
      "(:~\n : R.\n" + a + b + " : @param c TODO\n" + end + record);
    modules("(:~\n : R.\n" + a + b + end + "declare record r(b); 1",
      "(:~\n : R.\n" + b + end + "declare record r(b); 1");
    // inherited fields
    final String ext = "declare record s extends r(b);\n1";
    modules("(:~\n : S.\n" + a + end + ext, null);
    modules("(:~ S. :)\n" + ext, "(:~\n : S.\n : @param b TODO\n" + end + ext);
    modules(ext, "(:~\n : TODO\n : @param b TODO\n" + end + ext);
    // tags of other declarations
    modules("(:~\n : V.\n" + a + end + "declare variable $v := 1; $v", null);
  }

  /**
   * Updates the documentation of a module.
   * @param text text
   * @param expected expected result ({@code null}: unchanged)
   */
  private static void modules(final String text, final String expected) {
    clean(text, expected, XQueryCleanup::docs);
  }

  /**
   * Updates the documentation of a function.
   * @param params parameters
   * @param doc comment
   * @param expected expected comment ({@code null}: unchanged)
   */
  private static void docs(final String params, final String doc, final String expected) {
    final String start = "(:~ M. :)\ndeclare namespace p = 'p';\n\n";
    final String end = "\ndeclare function local:f(" + params + ") { 1 };\n\n1";
    clean(start + doc + end, expected == null ? null : start + expected + end, XQueryCleanup::docs);
  }

  /**
   * Removes the unused code of a text.
   * @param text text
   * @param expected expected result ({@code null}: unchanged)
   */
  private static void code(final String text, final String expected) {
    clean(text, expected, XQueryCleanup::code);
  }

  /**
   * Removes the unused namespaces of a text.
   * @param text text
   * @param expected expected result ({@code null}: unchanged)
   */
  private static void namespaces(final String text, final String expected) {
    clean(text, expected, XQueryCleanup::namespaces);
  }

  /**
   * Cleans up a text.
   * @param text text
   * @param expected expected result ({@code null}: unchanged)
   * @param cleanup cleanup
   */
  public static void clean(final String text, final String expected,
      final Function<XQueryCleanup, List<Edit>> cleanup) {
    byte[] token = Token.token(text);
    while(true) {
      final XQueryCode code = new XQueryCode(token);
      assertTrue(code.tree.errors.isEmpty(), Token.string(token));
      final List<Edit> edits = cleanup.apply(new XQueryCleanup(code));
      if(edits.isEmpty()) break;
      token = Edit.apply(token, edits);
    }
    assertEquals(expected == null ? text : expected, Token.string(token));
  }
}
