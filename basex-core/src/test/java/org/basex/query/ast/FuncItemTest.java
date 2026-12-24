package org.basex.query.ast;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import org.basex.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for compiling function items.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class FuncItemTest extends SandboxTest {
  /** Resets optimizations. */
  @BeforeEach public void init() {
    inline(true);
  }

  /** Function items that access the focus. */
  @Test public void focus() {
    query("declare context item := 0; last#0()", 1);
    query("declare context item := 1; let $f := last#0 return (2, 3)[$f()]", 2);
  }

  /** Checks that a named function reference captures the query focus. */
  @Test public void focusLiteral() {
    query("(1, 2, 3)[let $f := last#0 return $f()]", 3);
    query("string-join((7, 8, 9)[let $f := position#0 return $f() = 2])", 8);
    query("let $f := <b/>/name#0 return <a/>/$f()", "b");
    query("for $f in (1 to 3) ! xs:double#0 return $f()", "1\n2\n3");
    query("string('00' ! function-lookup(xs:QName('xs:hexBinary'), 0)())", "00");
    // the body of an inline function is evaluated without a focus
    error("let $f := fn() { . } return (1, 2)[$f()]", NOCTX_X);
    // errors are raised when the function item is called (qtspecs#3054)
    query("(23 ! xs:error#0) => count()", 1);
    error("(23 ! xs:error#0)()", FUNCCAST_X_X);
  }

  /** Checks that captured focuses are compared by fn:deep-equal. */
  @Test public void focusLiteralEquality() {
    query("let $f := (1, 1) ! xs:string#0 return deep-equal($f[1], $f[2])", true);
    query("let $f := (1 to 2) ! xs:string#0 return deep-equal($f[1], $f[2])", false);
    query("let $f := (<a/>, <b/>) ! name#0 return deep-equal($f[1], $f[2])", false);
  }

  /** Checks that a dynamically looked up function reference keeps its type. */
  @Test public void focusLiteralType() {
    query("let $n := xs:QName(('fn:last')[" + _RANDOM_DOUBLE.args() + " < 1]) "
        + "return function-lookup($n, 0) instance of fn() as xs:integer", true);
  }

  /** Dynamic call of multiple function items. */
  @Test public void multipleFunctions() {
    check("(abs#1, round#1)[" + _RANDOM_INTEGER.args(1) + " = 0](2)", "2\n2",
        type(DynFuncCall.class, "xs:numeric*"));
  }

  /** Coercion error in a function call: the variable stack must stay intact. */
  @Test public void coercionError() {
    query("declare function local:x($x as xs:integer) { $x }; "
        + "let $a := 0, $b := 1 return try { local:x( (1 to 20) ) } catch * { $a, $b }", "0\n1");
  }

  /** Checks if the identity function is pre-compiled. */
  @Test public void idTest() {
    check("function($x) { $x }(42)",
        42,
        empty(Closure.class)
    );
  }

  /** Checks if a function literal is pre-compiled. */
  @Test public void literalTest() {
    check("lower-case#1('FooBar')",
        "foobar",
        empty(Closure.class)
    );
  }

  /** Checks if a partial application is pre-compiled. */
  @Test public void partAppTest() {
    check("starts-with('foobar', ?)('foo')",
        true,
        empty(PartFunc.class)
    );
  }

  /** Checks if a partial application with non-empty closure is rewritten to a closure. */
  @Test public void partApp2Test() {
    check("for $sub in ('a', 'b', 'c', 'd', 'e', 'f')" +
        "return starts-with(?, $sub)('a')",
        "true\nfalse\nfalse\nfalse\nfalse\nfalse",
        empty(PartFunc.class)
    );
  }

  /** Checks that partial functions can use default parameters with context value. */
  @Test public void partAppContextDefault() {
    query("declare function f($a, $b:= .) { $a + $b }; 1!f(?)(2)", 3);
    query("declare function f($a, $b:= 3 + .) { $a + $b }; 1!f(?)(2)", 6);
    query("declare function f($a, $b:= 'x' || string()) { $a || $b }; 1!f(?)('a')", "ax1");
    query("declare function f($a, $b:= <a>3</a>/. + .) { $a + $b }; 1!f(?)(2)", 6);
    query("declare function f($a, $b:= .) { $a + $b }; "
        + "let $v := 1!f(?) return 2!$v(3)", 4);

    error("declare function f($a, $b:= .) { $a + $b }; f(?)(2)", NOCTX_X);
    error("declare function f() {.}; 1!f() ", NOCTX_X);
    error("declare function g($x := .) { $x }; "
        + "let $f := fn() { g() } return 1!$f()", NOCTX_X);
  }

  /** Checks that partial application supports function sequences. */
  @Test public void partAppSequence() {
    query("let $f := ()(12, ?) return $f(5)", "");
    query("let $f := (op('+'), 42, op('-'))[. instance of fn(*)](12, ?) return $f(5)", "17\n7");
    query("declare function a($x, $y as xs:integer) {$y};\n"
        + "declare function b($y, $z as xs:decimal) {$z};\n"
        + "(((a#2, b#2)((), ?)(text{'3'}))) =!> type-of()\n",
        "xs:integer\nxs:decimal");

    error("let $f := (op('+'), 42, op('-'))(12, ?) return $f(5)", INVTYPE_X);
  }

  /** Checks that a partial application is rewritten to a closure and inlined. */
  @Test public void partAppClosure() {
    check("declare function local:f($a as xs:integer, $b as xs:integer) { $a + $b };" +
        "for $i in 1 to 2 return local:f(?, $i)(1)",
        "2\n3",
        empty(PartFunc.class),
        empty(DynFuncCall.class)
    );
  }

  /** Checks that a partial application is not rewritten if an argument must be coerced. */
  @Test public void partAppCoercion() {
    // supplied arguments are coerced when the function item is created, not when it is called
    query("let $data := if(current-date() gt xs:date('2000-01-01')) then 23 else 'x' " +
        "return try { contains(?, $data) } catch * { string($err:code) }", "err:XPTY0004");
    query("let $data := if(current-date() gt xs:date('2000-01-01')) then 23 else 'x' " +
        "return try { partial-apply(contains#2, { 2: $data }) } catch * { string($err:code) }",
        "err:XPTY0004");
  }

  /** Checks that a partial application preserves the annotations of the target function. */
  @Test public void partAppAnnotations() {
    final String decl = "declare %basex:lazy function local:f($a, $b) { $a };";
    query(decl + "string-join(function-annotations(local:f(?, 1)) ! map:keys(.) ! string())",
        "basex:lazy");
    query(decl + "string-join(function-annotations(partial-apply(local:f#2, { 2: 1 })) ! " +
        "map:keys(.) ! string())", "basex:lazy");
  }

  /** Checks that a partial application with only placeholders returns the original function. */
  @Test public void partAppIdentity() {
    check("declare function local:f($a, $b) { $a }; local:f(?, ?)(1, 2)",
        1,
        empty(PartFunc.class)
    );
    query("contains(substring := ?, value := ?)('bar', 'foobar')", true);
  }

  /** Checks that fn:partial-apply supports maps and arrays. */
  @Test public void partialApplyStructures() {
    query("partial-apply({ 'a': 1, 'b': 2 }, {})('b')", 2);
    query("partial-apply([ 10, 20, 30 ], { 1: 2 })()", 20);
  }

  /** Checks that the Y combinator is pre-compiled. */
  @Test public void yCombinatorTest() {
    check("function($f) {" +
        "  let $loop := function($x) { $f(function() { $x($x) }) }" +
        "  return $loop($loop)" +
        "}(function($f) { 42 })",
        42,
        // both outer inline functions are pre-compiled
        empty(Closure.class),
        "/*/" + Util.className(Itr.class) + " = '42'"
    );
  }

  /** Checks if statically unused functions are compiled at runtime. */
  @Test public void compStatUnusedTest() {
    check("declare function local:foo() { abs(?) };" +
        "function-lookup(xs:QName(('local:foo')[" + _RANDOM_DOUBLE.args() + " < 1]), 0)()(-42)",
        42,
        empty(Util.className(StaticFuncs.class) + "/*")
    );
  }

  /**
   * Checks if statically used functions are compiled at compile time.
   */
  @Test public void gh382() {
    check("declare function local:a() { local:b() };" +
        "declare function local:b() { 42 };" +
        "local:a#0()",
        42,
        empty(Closure.class)
    );
  }

  /** Checks for circular references leading to stack overflows. */
  @Test public void noLoopTest() {
    check("declare function local:Y($f) { $f(function() { $f }) };" +
        "let $f := local:Y(function($x) { $x() }) return exists($f ! .)",
        true,
        root(Bln.class)
    );
  }

  /** Checks for circular references leading to stack overflows. */
  @Test public void noLoopTest2() {
    check("declare function local:Y($f) { $f(function() { $f }) };" +
        "for-each(function($x) { $x() }, local:Y#1)[2]",
        "",
        empty()
    );
  }

  /** Checks for circular references leading to stack overflows. */
  @Test public void noLoopTest3() {
    check("declare function local:Y($f) { $f(function() { $f }) };" +
        "let $f := for-each(function($x) { $x() }, local:Y#1) return $f[2]",
        "",
        empty()
    );
  }

  /** Checks for circular references leading to stack overflows. */
  @Test public void noLoopTest4() {
    check("declare function local:foo($x) { function($f) { $f($x) } };" +
        "declare function local:bar($f) { $f(function($_) { $f }) };" +
        "let $a := local:foo(local:foo(function($e) { $e() })) " +
        "let $b := local:bar($a) " +
        "return exists($b ! .)",
        true,
        root(Bln.class)
    );
  }

  /** Checks for circular references leading to stack overflows. */
  @Test public void noLoopTest5() {
    check("declare function local:foo($f) { $f($f) };" +
        "let $id := local:foo(function($g) { $g })" +
        "return $id(42)",
        42,
        "//*/" + Util.className(Itr.class) + " = '42'"
    );
  }

  /** Checks that recursive function items are not inlined. */
  @Test public void noLoopTest6() {
    check("let $f := function($f) { $f($f) } return $f($f)",
        null,
        exists(FuncItem.class)
    );
  }

  /** Checks in non-recursive function items are inlined. */
  @Test public void funcItemInlining() {
    check("let $fold-left := function($f, $start, $seq) {\n" +
        "  let $go :=\n" +
        "    function($go, $acc, $xs) {\n" +
        "      if(empty($xs)) then $acc\n" +
        "      else $go($go, $f($acc, head($xs)), tail($xs))\n" +
        "    }\n" +
        "  return $go($go, $start, $seq)\n" +
        "}\n" +
        "return $fold-left(function($a, $b) { $a + $b }, 0, 1 to 100000)",

        5000050000L,

        // all inline functions are pre-compiled
        empty(Closure.class),
        // the addition function was inlined
        count(DynFuncCall.class, 3),
        // the outer function item was inlined and removed
        "every $f in //" + Util.className(FuncItem.class) + " satisfies $f/*[1]/@name = '$go'",
        // there are only three variables left
        "count(distinct-values(//" + Util.className(Var.class) + "/@id)) = 3"
    );
  }

  /**
   * GH-796: inlining a higher-order function whose typed parameter captures a closure used to
   * raise a compile-time "Improper use?" exception.
   */
  @Test public void gh796() {
    query("declare function local:f($x as item()) { function() { $x } };" +
        "declare function local:g($f, $x) {if(fn:empty($f())) then local:f($x) else local:f(())};" +
        "declare variable $x := local:g(function() { () }, function() { () });" +
        "fn:count($x())",
        1);
    // captured closure returns more than one item (original report)
    query("declare function local:f($x as item()) { function() { $x } };" +
        "declare function local:g($f, $x) {if(fn:empty($f())) then local:f($x) else local:f(())};" +
        "declare variable $x := local:g(function() { () }, function() { (), () });" +
        "fn:count($x())",
        1);
    // no type annotation on the captured parameter
    query("declare function local:f($x) { function() { $x } };" +
        "declare function local:g($f, $x) {if(fn:empty($f())) then local:f($x) else local:f(())};" +
        "declare variable $x := local:g(function() { () }, function() { () });" +
        "fn:count($x())",
        1);
  }

  /** Tests for coercion of function items. */
  @Test public void funcItemCoercion() {
    error("let $f := function($g as function() as item()) { $g() }" +
        "return $f(function() { 1, 2 })", INVTYPE_X);
    error("let $x as fn (xs:byte) as item() := fn($x as item()) { $x } return $x(384)", INVTYPE_X);
    // matching maps and arrays are kept, others are wrapped
    query("let $x as fn(xs:anyAtomicType) as xs:string? := { 1:'A', 'x':'B' } return $x?*",
        "A\nB");
    error("let $x as fn(xs:string) as xs:string? := { 1:'A', 'x':'B' } return $x?*", LOOKUP_X);
    query("let $x as fn(xs:integer) as xs:integer := [1, 2] return $x?*", "1\n2");
    error("let $x as fn(xs:integer) as xs:byte := [1, 2] return $x?*", LOOKUP_X);
    error("declare variable $f as fn(xs:integer) as xs:string := string#1; $f('x')",
        INVTYPE_X);

    query("let $f as fn() as xs:anyAtomicType := fn() { <a/> } " +
      "return $f() ! (. = ('1', '2'))", "false");
    // fn(*) is no typed function type: maps and arrays are not coerced
    query("let $x as fn(*) := { 1:'A', 'x':'B' } return $x?*", "A\nB");
    query("let $x as fn(*) := [1, 2] return $x?*", "1\n2");
  }

  /** Checks if nested closures are inlined. */
  @Test public void nestedClosures() {
    check("for $i in 1 to 6 "
        + "let $f := function($x) { $i * $x },"
        + "    $g := function($y) { 2 * $f($y) }"
        + "return $g($g(42))",
        "168\n672\n1512\n2688\n4200\n6048",
        count(Closure.class, 1)
    );
  }

  /** Tests if all functions are compiled when reflection takes places. */
  @Test public void gh839() {
    check("declare function local:f() { function() { () } };"
        + "function-lookup(xs:QName('local:f'), 0)()(),"
        + "inspect:functions()()()", "");
  }

  /** Tests if recursive function items are inlined only once. */
  @Test public void gh879() {
    check("declare function local:foo($root) {" +
        "  let $go :=" +
        "    function($go, $e) {" +
        "      fold-left(" +
        "        $e/foo, (), function($acc, $e) {" +
        "          ($acc, xs:string($e/@ID), $go($go, $e))" +
        "        }" +
        "      )" +
        "    }" +
        "  return $go($go, $root)" +
        "};" +
        "local:foo(document { <foo ID=\"a\"><foo ID=\"b\"/></foo> })",
        "a\nb",
        empty(StaticFuncCall.class),
        exists(DynFuncCall.class),
        exists(FuncItem.class)
    );
  }

  /** Tests if recursive function items are inlined only once. */
  @Test public void gh2033() {
    check("let $p := function($c, $q) { $c/* ! $q(?, $q)(.) } return $p((), $p)",
        "",
        empty()
    );
    // GH-2324
    query("declare variable $f := {"
        + "  'A': function($r, $f) { $r/x ! $f?B(., $f) },"
        + "  'B': function($r, $f) { $r/x ! $f?A(., $f) }"
        + "};"
        + "$f?A(<a/>, $f)", "");
    query("let $even := fn($n, $self, $odd) {"
        + "  $n = 0 and $odd($n - 1, $odd, $self)"
        + "}"
        + "let $odd := fn($n, $self, $even) {"
        + "  $n != 0 or $even($n - 1, $even, $self)"
        + "}"
        + "return $even(1, $even, $odd)", false);
  }

  /** Tests if not-yet-known function references are parsed correctly. */
  @Test public void gh953() {
    check("declare function local:go ($n) { $n, for-each($n/*, local:go(?)) };" +
        "let $source := <a><b/></a> return local:go($source)",
        "<a><b/></a>\n<b/>"
    );
  }

  /** Tests if {@code fn:error()} is allowed with impossible types. */
  @Test public void gh958() {
    error("declare function local:f() as item()+ { error() }; local:f()", FUNERR1);
    error("function() as item()+ { error() }()", FUNERR1);
  }

  /** Checks that runtime values are not inlined into the static AST. */
  @Test public void gh1023() {
    check("for $n in (<a/>, <b/>)"
        + "let $f := function() as element()* { trace($n) }"
        + "return $f()",
        "<a/>\n<b/>");
  }

  /** Checks that functions circularly referenced through function literals are compiled. */
  @Test public void gh1038() {
    check("declare function local:a() { let $a := local:c() return () };"
        + "declare function local:b() { let $a := function() { local:a() } return () };"
        + "declare function local:c() { local:b#0() };"
        + "local:c() ",
        "",
        empty());
  }

  /** Static typing. */
  @Test public void gh1649() {
    check("function($v) { if($v = 0) then () else $v }(<x>0</x>)",
        "",
        root(IterFilter.class));
  }

  /** Simplification of map/array arguments. */
  @Test public void simplify() {
    check("[0](data(<_>1</_>))", 0, empty(DATA));
    check("{ 'a': 0 }(data(<_>a</_>))", 0, empty(DATA));
    check("{ 1: 0 }(data(<_>1</_>))", "", empty(DATA));
  }

  /** Fold optimizations. */
  @Test public void fold() {
    // all expressions will have a terrible runtime when the optimization fails
    inline(true);

    final String seq = " 1 to 1_000_000_000_000_000_000";

    // return unchanged result
    check(FOLD_LEFT.args(seq, 456, " fn($r, $i) { $r }"), 456, root(Itr.class));
    check(FOLD_RIGHT.args(seq, 456, " fn($i, $r) { $r }"), 456, root(Itr.class));

    // return constant value
    check(FOLD_LEFT.args(seq, 1, " fn($r, $i) { 123 }"), 123, root(Itr.class));
    check(FOLD_RIGHT.args(seq, 1, " fn($i, $r) { 123 }"), 123, root(Itr.class));

    // exit early if result will not change anymore
    query(FOLD_LEFT.args(seq, 1, " fn($r, $i) { if($r < 100) then $r + $i else $r }"),
        106);
    query(FOLD_LEFT.args(seq, 1, " fn($r, $i) { if($r > 100) then $r + $i else $r }"),
        1);
    query(FOLD_RIGHT.args(seq, 1, " fn($i, $r) { if($r < 10) then $r + $i else $r }"),
        1000000000000000001L);
    query(FOLD_RIGHT.args(seq, 1, " fn($i, $r) { if($r > 10) then $r else $r + $i }"),
        1000000000000000001L);

    query(FOLD_LEFT.args(seq, 0, " fn($r, $i) { if($r eq 10) then 10 else $r + $i }"),
        10);
    query(FOLD_RIGHT.args(" reverse(" + seq + ")", 0,
        " fn($i, $r) { if($r eq 10) then 10 else $r + $i }"),
        10);
    query(FOLD_LEFT.args(seq, 0, " fn($r, $i) { if($r = 10) then 10 else $r + $i }"),
        10);
    query(FOLD_RIGHT.args(" reverse(" + seq + ")", 0,
        " fn($i, $r) { if($r = 10) then 10 else $r + $i }"),
        10);
    query(FOLD_LEFT.args(seq, '0', " fn($r, $i) { if($r = '9') then '9' else string($i) }"),
        9);
    query(FOLD_RIGHT.args(" reverse(" + seq + "), '0', "
        + "fn($i, $r) { if($r = '9') then '9' else string($i) }"),
        9);

    // bug fix
    query(FOLD_RIGHT.args(" 1 to 100000", 1,
        " fn($a, $b) { if($b > 10000000) then $b else $a + $b }"),
        10094951);

    // return unchanged result
    final String array = " array { 1 to 100000 }";
    check(_ARRAY_FOLD_LEFT.args(array, 456, " fn($r, $i) { $r }"), 456, root(Itr.class));
    check(_ARRAY_FOLD_RIGHT.args(array, 456, " fn($i, $r) { $r }"), 456, root(Itr.class));

    query(FOLD_LEFT.args(seq, 1, " fn() { () }"), "");
    query(FOLD_LEFT.args(seq, 1, " fn() { 1 }"), 1);
    query(FOLD_LEFT.args(seq, 1, " fn() { 1, 2, 3 }"), "1\n2\n3");

    query(FOLD_LEFT.args(seq, 1, " fn { . }"), 1);
    query(FOLD_LEFT.args(seq, 1, " fn { 1 }"), 1);
    query(FOLD_LEFT.args(seq, 1, " fn { if(.) then . else 123 }"), 1);

    query(FOLD_LEFT.args(seq, 1, " fn($r) { $r }"), 1);
    query(FOLD_LEFT.args(seq, 1, " fn($r) { 1 }"), 1);
    query(FOLD_LEFT.args(seq, 1, " fn($r) { if($r) then $r else 123 }"), 1);

    query(FOLD_LEFT.args(seq, 1, " fn($r, $i) { $r }"), 1);
    query(FOLD_LEFT.args(seq, 1, " fn($r, $i) { 1 }"), 1);
    query(FOLD_LEFT.args(seq, 1, " fn($r, $i) { if($r) then $r else 123 }"), 1);

    query(FOLD_LEFT.args(seq, 1, " fn($r, $i) { if($r > 10) then $r else $i }"), 11);
    query(FOLD_LEFT.args(seq, 1, " fn($r, $i) { if($r < 10) then $i else $r }"), 10);

    query(FOLD_LEFT.args(seq, 1, " fn($r, $i) { if($r = 12) then 12 else $i }"), 12);
    query(FOLD_LEFT.args(seq, 1, " fn($r, $i) { if($r != 12) then $i else 12 }"), 12);

    query(FOLD_LEFT.args(seq, 1, " fn($r, $i) { $i }"), 1000000000000000000L);
    query(FOLD_RIGHT.args(seq, 1, " fn($i, $r) { $i }"), 1L);

    query(FOLD_LEFT.args(seq, false, " fn($r, $i) { $r or $i > 10 }"), true);
    query(FOLD_LEFT.args(seq, true,  " fn($r, $i) { $r or $i > 10 }"), true);
    query(FOLD_LEFT.args(seq, false, " fn($r, $i) { $r and $i < 10 }"), false);
    query(FOLD_LEFT.args(seq, true,  " fn($r, $i) { $r and $i < 10 }"), false);

    query(FOLD_LEFT.args(seq, false, " fn($r, $i) { $i > 10 or $r }"), true);
    query(FOLD_LEFT.args(seq, true,  " fn($r, $i) { $i > 10 or $r }"), true);
    query(FOLD_LEFT.args(seq, false, " fn($r, $i) { $i < 10 and $r }"), false);
    query(FOLD_LEFT.args(seq, true,  " fn($r, $i) { $i < 10 and $r }"), false);

    // bug fix
    query(_ARRAY_FOLD_RIGHT.args(array, 1,
        " fn($a, $b) { if($b > 10000000) then $b else $a + $b }"),
        10094951);
  }

  /** Checks order of keyword placeholder parameters of partially evaluated function. */
  @Test public void placeholderOrder() {
    query("declare function local:f($s as xs:string, $i as xs:integer) { $s, $i }; "
        + "let $result := local:f(i := ?, s := ?)(4.0, xs:anyURI('XQuery'))"
        + "return ($result[1] instance of xs:string, $result[2] instance of xs:integer)",
        "true\ntrue");
  }

  /** Checks keyword placeholders that skip optional parameters. */
  @Test public void placeholderDefaults() {
    query("let $f := (' z ' -> trim-space(options := ?)) "
        + "return $f({ 'side': 'end' }) || $f({ 'side': 'start' })", " zz ");
    query("trim-space(options := ?) instance of function(map(*)?) as xs:string", true);
    query("tokenize(?, flags := 'i')('a b')", "a\nb");

    final String decl = "declare function local:f($a := 1, $b := 2, $c := 3) "
        + "{ $a * 100 + $b * 10 + $c }; ";
    query(decl + "local:f(c := ?)(5)", 125);
    query(decl + "local:f(c := ?, a := 7)(5)", 725);
    query("declare function local:f($a := ., $b := 2) { $a || $b }; "
        + "let $f := ('x' -> local:f(b := ?)) return $f(5)", "x5");

    error("declare function local:f($a, $b := 2) { $a + $b }; local:f(b := ?)", PARAMMISSING_X_X);
    error("substring(?, length := ?)", PARAMMISSING_X_X);
  }

  /** Variable declarations with function-lookup. */
  @Test public void gh2324() {
    query("declare variable $a := function-lookup(xs:QName('local:f'), 0);"
        + "declare variable $b := $a;"
        + "declare function local:f() { $b };"
        + "local:f() => function-name()",
        "#local:f");
  }

  /** Circular default parameters: stack overflow. */
  @Test public void gh2525() {
    query("declare record local:rec(i, inc := fn { local:rec(?i + 1) }); local:rec(2)?i", 2);
    query("""
      declare record local:rec(i as xs:integer, inc as fn(local:rec) as local:rec := function ($r) {
        local:rec($r?i + 1)
      });
      local:rec(2)?i""", 2);

    query("declare function local:f($x := local:f#0) { $x }; local:f()", "local:f#0");
    query("declare function f($a := fn() { f() } ) {}; f()", "");
    query("""
      declare function f($a := fn() { g() } ) {};
      declare function g($a := fn() { f() } ) {};
      f()""", "");
    query("""
      declare function f($a := fn() { g() } ) {};
      declare function g($a := fn() { f() } ) { f() };
      f(), g()""", "");
    query("""
      declare function f($a := fn() { g() } ) { $a() };
      declare function g($a := fn() { h() } ) { $a() };
      declare function h() { 1 };
      f()""", 1);
  }

  /** Self-referencing default arguments. */
  @Test public void gh2745() {
    error("declare function f($f := f()) {}; f()", CIRCDFLT_X_X);
    error("declare function f($f := g()) {}; declare function g($g := f()) {}; f()", CIRCDFLT_X_X);
    error("declare record r(a := r()?a); r()?a", CIRCVAR_X);

    query("declare function f($x as xs:int, $y as xs:int := f(3, 4)) { $x + $y }; f(3)", 10);
    query("declare function f($x as xs:int, $y as xs:int := g(3)) { $x + $y };"
        + "declare function g($x as xs:int, $y as xs:int := f(3, 4)) { $x + $y }; f(5)", 15);
  }

  /** Function call, wrong argument type. */
  @Test public void gh2526() {
    query("{1: 2}(<x>1</x>)", "");

    error("""
      declare %basex:inline(0) function local:self($f as fn(xs:string) as item()*) {
        $f(1.1)
      };
      local:self(identity#1)""", INVTYPE_X);
  }

  /** Map lookup causing double to integer comparison; StructFilter context setting. */
  @Test public void gh2546() {
    query("let $m := { 1: 0 } return $m({ \"x\": 1e0 }?x)", "0");
    query("let $m := { 1: 0 } return $m(1e0)", "0");
  }

  /** Refined parameter types, functions invoked without static calls. */
  @Test public void refineParams() {
    final String func = "declare function local:f($a as xs:string?, $n as xs:integer) {"
        + " $a, if($n > 0) { local:f((), $n - 1) } }; ";
    query(func + "local:f((), 1), "
        + "inspect:functions()[function-name(.) = xs:QName('local:f')]('x', 1)", "x");
    query(func + "local:f((), 1), "
        + "for $n in ('f', 'g') return function-lookup(xs:QName('local:' || $n), 2) ! .('x', 1)",
        "x");
    query("load-xquery-module('m', { 'content': \"module namespace m = 'm';"
        + "declare function m:f($a as xs:string?, $n as xs:integer) {"
        + " $a, if($n > 0) { m:f((), $n - 1) } };\" })"
        + "?functions(QName('m', 'f'))?2('x', 1)", "x");
  }

  /** Dynamic calls: parameter types of a supertype must not be applied to the arguments. */
  @Test public void dynCallParamTypes() {
    final String funcs = "declare function local:many($ts as item()*) { count($ts) };"
        + "declare function local:one($t as item()) { $t };"
        + "declare function local:dbl($d as xs:double) { $d instance of xs:double };"
        + "declare function local:any($d) { $d instance of xs:double };";
    query(funcs + "(local:many#1, local:one#1)[xs:integer(<_>1</_>)]((1, 2))", 2);
    query(funcs + "for $i in 1 to 2 return (local:dbl#1, local:any#1)[$i](1)", "true\nfalse");
    query(funcs + "declare function local:apply($f, $x) { $f($x) };"
        + "local:apply(local:many#1, (1, 2)), local:apply(local:one#1, 3)", "2\n3");
    error(funcs + "(local:one#1, local:many#1)[xs:integer(<_>1</_>)]((1, 2))", INVTYPE_X);
  }

  /** Function coercion wraps functions that do not match, and keeps matching ones. */
  @Test public void coerceWrap() {
    final String type = "fn(xs:int) as item()*";
    error("(identity#1 treat as item()) ! (. coerce as " + type + ")('a')", INVTYPE_X);
    error("(identity#1 coerce as (" + type + ")?)('a')", INVTYPE_X);
    error("(array { identity#1 } coerce as array(" + type + "))(1)('a')", INVTYPE_X);
    error("({ 0: identity#1 } coerce as map(xs:anyAtomicType, " + type + "))(0)('a')", INVTYPE_X);
    query("(identity#1 coerce as fn(item()*) as item()*)('a')", "a");
    query("(identity#1 coerce as " + type + ")(1)", 1);
    query("(fn($x as xs:int) as xs:int { $x } coerce as " + type + ") "
        + "instance of fn(xs:int) as xs:int", true);

    // choice: coerce to the first alternative
    final String choice = "(fn(xs:string) as xs:boolean | fn(xs:integer) as xs:boolean)";
    error("let $f as " + choice + "* := fn($x as xs:decimal) as xs:boolean { $x gt 3 } "
        + "return $f(12)", INVTYPE_X);
    error("(fn($x as xs:decimal) as xs:boolean { $x gt 3 } treat as item()) ! "
        + "(. coerce as " + choice + ")(12)", INVTYPE_X);
    query("let $f as " + choice + "* := fn($x as xs:integer) as xs:boolean { $x gt 3 } "
        + "return $f(12)", true);
  }

  /** Function coercion of functions with merged or inferred types. */
  @Test public void coerceMergedType() {
    final String funcs = "declare function local:many($ts as item()*) { count($ts) };"
        + "declare function local:one($t as item()) { $t };";
    error(funcs + "declare function local:apply($f as fn(item()) as item()*) { $f((1, 2)) };"
        + "let $fs := (local:many#1, local:one#1) return local:apply($fs[1])", INVTYPE_X);
    error(funcs + "((local:many#1, local:one#1) coerce as (fn(item()) as item()*)+)[1]((1, 2))",
        INVTYPE_X);
    error(funcs + "([local:many#1, local:one#1] coerce as array(fn(item()) as item()*))(1)((1, 2))",
        INVTYPE_X);
    error(funcs + "(map:merge(for $f at $p in (local:many#1, local:one#1) return { $p: $f }) "
        + "coerce as map(xs:integer, fn(item()) as item()*))(1)((1, 2))", INVTYPE_X);
    error("let $f := (fn($x as xs:int) { $x }, 1)[random:integer(1) + 1] "
        + "treat as fn(xs:int) as item()* "
        + "return ($f coerce as fn(xs:int) as item()*)('a')", INVTYPE_X);

    // returned functions, nested coercions
    error("let $g := fn() { fn($x as item()*) { count($x) } } "
        + "return ($g coerce as fn() as fn(xs:int) as item()*)()(('a', 'b'))", INVTYPE_X);
    error("declare function local:f($f) { (($f coerce as fn(xs:byte) as item()*) "
        + "coerce as fn(xs:integer) as item()*)(1000) };"
        + "local:f((identity#1, abs#1)[random:integer(2) + 1])", INVTYPE_X);

    // identical nested coercions are merged
    check("let $f := (abs#1, 1)[random:integer(2) >= 0][1] "
        + "return (($f coerce as fn(xs:int) as item()*) coerce as fn(xs:int) as item()*)(1)",
        1, count(TypeCheck.class, 1));
    error("let $f := (abs#1, 1)[random:integer(2) >= 0][1] "
        + "return (($f coerce as fn(xs:int) as item()*) coerce as fn(xs:int) as item()*)('a')",
        INVTYPE_X);

    // coercion in variable declarations
    final String e = "let $e := (fn($a) { $a }, 1)[random:integer(2) >= 0][1] return ";
    query(e + "let $x as fn(xs:anyAtomicType) as item()* := "
        + "($e coerce as fn(xs:double) as item()*) return $x(1) instance of xs:double", true);
    query(e + "let $x as fn(xs:double) as item()* := "
        + "($e coerce as fn(xs:anyAtomicType) as item()*) return $x(1) instance of xs:double",
        true);
    error(e + "let $x as fn(xs:anyAtomicType) as item()* := "
        + "($e coerce as fn(xs:string) as item()*) return $x(1)", INVTYPE_X);

    // inferred function types must not be enforced
    final String f = funcs + "declare function local:apply($f) { $f((1, 2)) };"
        + "let $f := (local:many#1, local:one#1)[1] return ";
    query(f + "(%basex:inline(0) fn($g) { $g((1, 2)) })($f)", 2);
    query(f + "(fn($g) { $g((1, 2)) })($f)", 2);
    query(f + "local:apply($f)", 2);
    query(f + "for-each($f, fn($g) { $g((1, 2)) })", 2);
    query(f + "array:build($f, fn($g) { $g((1, 2)) })?*", 2);
    query(f + "fold-left($f, 0, fn($a, $g) { $a + $g((1, 2)) })", 2);
    query(f + "let $h as item() := $f return $h((1, 2))", 2);
  }

  /** Functions that are only referenced by function items in maps are part of the plan. */
  @Test public void funcItemInMap() {
    check("declare %basex:inline(0) function local:f($x) { $x * 2 }; "
        + "sort-by((2, 1)[random:double() < 2], { 'key': fn($x) { local:f($x) } })",
        "1\n2", exists(StaticFunc.class));
  }

  /** Parameter types are refined to the arguments of calls that remain after inlining. */
  @Test public void refineInlinedCalls() {
    final String f = "declare %basex:inline(0) function f($x) { $x instance of xs:integer }; ";
    check(f + "for-each((1, 2), fn($x) { f($x) })", "true\ntrue", empty(Instance.class));
    check(f + "for-each((1, 'a'), fn($x) { f($x) })", "true\nfalse", exists(Instance.class));
  }

  /** Parameter types are not checked if values match, but their static types do not. */
  @Test public void refineValues() {
    final String as = "StaticFunc/Var[@name = '$x']/@as";
    final String map = recursive("map(xs:string, xs:integer)?", "map:put($x, string($n), $n)");
    check(map + "map:size(f({}, <_>2</_>))", 2, empty(as));
    check(map + "map:size(f({}, <_>2</_>)), f((), <_>0</_>)", 2, empty(as));
    error(map + "f({}, 0), f({ 'a': 'x' }, 0)", INVTYPE_X);

    check(recursive("array(xs:integer)", "array:append($x, $n)")
        + "array:size(f([], <_>2</_>))", 2, empty(as));
    check(recursive("array((xs:integer | xs:string))", "$x")
        + "array:size(f([ 1, 'a' ], <_>2</_>))", 2, empty(as));

    // empty maps are no instances of records with mandatory fields
    error("declare %basex:inline(0) function f($x as record(a as xs:integer)) { $x?a }; f({})",
        INVTYPE_X);
    // the type of parameters without declared type is still refined
    check("declare %basex:inline(0) function f($x) { $x instance of map(*) }; f({})",
        true, empty(Instance.class));
  }

  /** Parameter types are not checked if the arguments were coerced by the function call. */
  @Test public void refineCoerced() {
    final String as = "StaticFunc/Var[@name = '$x']/@as";
    final String param = "$x as map(xs:string, xs:integer)";
    final String prolog = "declare variable $m as map(xs:string, xs:integer) external := "
        + "{ 'a': 1 };"
        + "declare variable $i := <_>1</_> ! xs:integer(.);"
        + "declare %basex:inline(0) function ";
    final String func = prolog + "f(" + param + ") { map:size($x) }; ";
    check(func + "f(if(random:integer($i) = 0) then {} else $m)", 0, empty(as));
    check(func + "f(switch(random:integer($i)) { case 0 return {} default return $m })", 0,
        empty(as));
    check(func + "f($m[random:integer($i) = 1] otherwise {})", 0, empty(as));
    error(func + "f(if(random:integer($i) = 0) then { 'a': 'x' } else $m)", INVTYPE_X);

    // default values are not coerced by the function call
    check(prolog + "f(" + param + " := if(random:integer($i) = 0) then {} else $m) "
        + "{ map:size($x) }; f(), f({})", "0\n0", exists(as));
    error(prolog + "f(" + param + " := if(random:integer($i) = 0) then { 'a': 'x' } else $m) "
        + "{ map:size($x) }; f(), f({})", INVTYPE_X);
    error(prolog + "f(" + param + " := { 'a': 'x' }) { map:size($x) }; f(), f({})", INVTYPE_X);
  }

  /** Values that match a choice item type do not widen the type of a map or an array. */
  @Test public void choiceItemTypes() {
    final String type = "(xs:integer | xs:string)";
    check(recursive("array(" + type + ")", "array:append($x, $n)")
        + "array:size(f([ 'a', 1 ], <_>2</_>))", 4, empty(TypeCheck.class));
    check(recursive("map(xs:string, " + type + ")", "map:put($x, string($n), $n)")
        + "map:size(f({ 'a': 'a', 'b': 1 }, <_>2</_>))", 4, empty(TypeCheck.class));
    check("declare %basex:inline(0) function f($a as xs:integer, $b as " + type + ") as " + type
        + "* { $a, $b }; f(<_>1</_>, 'a')", "1\na", empty(TypeCheck.class));
  }

  /**
   * Returns the declaration of a function that recursively updates its first argument.
   * @param type type of the first parameter
   * @param update updated first argument
   * @return function declaration
   */
  private static String recursive(final String type, final String update) {
    return "declare %basex:inline(0) function f($x as " + type + ", $n as xs:integer) "
        + "{ if($n = 0) then $x else f(" + update + ", $n - 1) }; ";
  }

  /** Refined function items are not wrapped if no parameter type is narrowed. */
  @Test public void refineWithoutWrapper() {
    check("declare option db:inlinelimit '10';"
        + "declare %basex:inline function f($n) {"
        + "  fold-left(1 to $n, (1, 1), fn($w, $i) { $w, $w[$i] + $w[$i + 1] + $i * $i })"
        + "};"
        + "f(random:integer(1) + 5)",
        "1\n1\n3\n8\n20\n44\n89", empty(DynFuncCall.class));
  }

  /** Refinement must not narrow the parameters of a shared function item. */
  @Test public void refineShared() {
    error("let $f := fn($g as function(*)) as xs:integer { 42 } "
        + "let $h := fn($x as xs:integer) as xs:integer { $x } "
        + "let $any := ($f, fn($a) { 0 }, 1)[random-number-generator()?number < 2][1] "
        + "return (sort(($h, $h), (), $f) => count(), $any(<x/>))", INVTYPE_X);
  }

  /** Coerced function items are inlined regardless of their size. */
  @Test public void refineInlined() {
    final String limit = "declare option db:inlinelimit '10';";
    final String fold = "; fold-left(1 to random:integer(1) + 5, 0, $f)";
    check(limit + "declare variable $f := fn($s, $i) { $s + $i * $i - $i idiv 2 + $i mod 7 }"
        + fold, "64", empty(DynFuncCall.class));
    check(limit + "declare variable $f := %basex:inline(0) fn($s, $i) { $s + $i }" + fold,
        "15", exists(DynFuncCall.class));

    // global variable with declared function type
    final String typed = limit + "declare variable $f as fn(xs:integer) as xs:integer := ";
    check(typed + "fn($i) { $i * $i - $i idiv 2 + $i mod 7 + $i }; $f(random:integer(1) + 2)",
        "7", count(FuncItem.class, 1));
    error(typed + "fn($i) { $i || '' || $i || '' || $i }; $f(random:integer(1))", INVTYPE_X);
  }

  /** Lookups in maps with nondeterministic functions. */
  @Test public void ndtFuncItemInMap() {
    final String m = "let $m := { 'f': random:double#0 } return ";
    query(m + "count(distinct-values((1 to 2) ! $m('f')()))", 2);
    query(m + "count(distinct-values((1 to 2) ! $m(<_>f</_>)()))", 2);
  }

  /** Function coercion: external values and Java objects. */
  @Test public void coerceExternal() {
    final String f = "let $f := (fn($a) { $a }, 1)[random:integer(2) >= 0][1] return ";
    error(f + "xquery:eval('declare variable $f as fn(xs:integer) as item()* external; "
        + "$f(\"x\")', { 'f': $f })", INVTYPE_X);
    query(f + "xquery:eval('declare variable $f as fn(xs:string) as item()* external; "
        + "$f(\"x\")', { 'f': $f })", "x");
    error(f + "load-xquery-module('x', { 'content': \"module namespace x='x';"
        + "declare variable $x:f as fn(xs:integer) as item()* external;"
        + "declare function x:g() { $x:f('s') };\", 'variables': { QName('x', 'f'): $f } })"
        + "?functions(QName('x', 'g'))?0()", INVTYPE_X);

    final String java = "let $j := Q{java:java.util.ArrayList}new() return ";
    query(java + "let $f as fn() as xs:string* := $j return count($f())", 0);
    error(java + "let $f as fn() as xs:integer := $j return $f()", INVTYPE_X);
  }

  /**
   * Plans of closures with several captured variables are identical across compilations.
   * @throws Exception exception
   */
  @Test public void closurePlanOrder() throws Exception {
    final String vars = "let $a := <a/>, $b := <b/>, $c := <c/>, $d := <d/> ";
    final String[] queries = {
      // parsed closure
      vars + "return fn() { ($a, $b, $c, $d) }",
      "let $n := <n/>, $m := <m/>, $o := <o/> return "
          + "deep-equal(fn($x) { fn() { $x, $n, $o } }, fn($y) { fn() { $y, $m, $o } })",
      // nested closure is inlined into the surrounding closure
      vars + "let $f := fn() { ($a, $b, $c, $d) } return fn() { $f() }",
      // closure is copied when the function body is inlined
      "declare %basex:inline(1000) function local:f($x) { "
          + "let $a := <a/>, $b := <b/>, $c := <c/> return fn() { ($a, $b, $c, $x) } }; "
          + "local:f(<x/>), local:f(<y/>)",
      // partial function application is rewritten to a closure
      "replace(?, random:uuid(), random:uuid(), random:uuid())"
    };
    for(final String query : queries) {
      String first = null;
      for(int r = 0; r < 100; r++) {
        // each run compiles the query anew, without cached code
        try(QueryContext qc = new QueryContext(context)) {
          qc.parseMain(query, null, null);
          qc.optimize();
          final String plan = qc.toXml(false).serialize().toString();
          if(first == null) first = plan;
          else assertEquals(first, plan, "Run " + r + ": " + query);
        }
      }
    }
  }

  /** Coerced closures. */
  @Test public void coercedClosure() {
    final String f = "declare %basex:inline(0) function local:f("
        + "$p as fn(xs:integer) as xs:boolean, $a) { $p($a) }; "
        + "declare %basex:inline(0) function local:g($n, $a) { local:f(";
    // closure of the exact type: no wrapping
    check(f + "fn($i as xs:integer) as xs:boolean { $i > $n }, $a) }; local:g(0, 1)", true,
        empty(TypeCheck.class));
    // untyped closure: adopts the target signature
    check(f + "fn($i) { $i > $n }, $a) }; local:g(0, 1)", true,
        empty(TypeCheck.class), exists("VarRef[@name = '$i'][@type = 'xs:integer']"));
    error(f + "fn($i) { $i > $n }, $a) }; local:g(0, 1.5)", INVTYPE_X);

    final String loop = "for $y in 1 to 10 return ";
    final String type = "fn(xs:integer) as xs:integer";
    check(loop + "fn($x) { $x + $y } coerce as " + type, null,
        empty(TypeCheck.class), type(Closure.class, type));
    check("declare function g($f as " + type + ") { $f(1) };" + loop + "g(fn($x) { $x + $y })",
        "2\n3\n4\n5\n6\n7\n8\n9\n10\n11", root(RangeSeq.class));

    // declared return type is applied first
    query(loop + "(fn($x) as xs:double { $x + $y } coerce as fn(xs:integer) as item())(1)"
        + " instance of xs:double", "true\ntrue\ntrue\ntrue\ntrue\ntrue\ntrue\ntrue\ntrue\ntrue");
    error(loop + "(fn($x) { 'a' } coerce as " + type + ")(1)", INVTYPE_X);
    error(loop + "(fn($x) { $x + $y } coerce as " + type + ")('a')", INVTYPE_X);

    // narrower parameter types: check is kept
    check(loop + "fn($x as xs:integer) { $x + $y } coerce as fn(xs:decimal) as item()*", null,
        exists(TypeCheck.class));
  }

  /** Coerced functions: errors are raised when the function is called. */
  @Test public void coercedLazyError() {
    for(final String query : new String[] {
      "let $f as fn(xs:integer) as xs:string := count#1",
      "let $f as fn(xs:integer) as item()* := fn($i) as empty-sequence() { $i }",
      "let $f as fn(empty-sequence()) as item()* := fn($i as xs:integer) { $i }",
      "let $f as fn(empty-sequence()) as item()* := exactly-one#1"
    }) {
      final String arg = query.contains("$f as fn(xs:integer)") ? "1" : "()";
      query(query + " return function-arity($f)", 1);
      query(query + " return try { $f(" + arg + ") } catch * { 'error' }", "error");
    }
    error("let $f as fn(xs:integer) as xs:string := count#1 return $f(1)", INVTYPE_X);
    query("let $f as array(fn(xs:integer) as xs:string) := [ count#1 ] return array:size($f)", 1);
  }

  /** Function references with captured focus: inlined context expressions. */
  @Test public void capturedFocusInline() {
    final String loop = "for $i in (1, 2)[random:double() < 2] return ";
    query(loop + "($i ! [ string#0 ])?1()", "1\n2");
    query(loop + "($i ! string#0)()", "1\n2");
    query(loop + "($i ! string-length#0)()", "1\n1");
    // context expressions with local variables are bound in the outer scope
    query(loop + "((for $j in $i return $j + 1) ! string#0)()", "2\n3");
    query(loop + "((let $j := $i return $j * 10) ! string-length#0)()", "2\n2");
  }
}
