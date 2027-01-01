package org.basex.query;

import static org.basex.query.QueryError.*;
import static org.junit.jupiter.api.Assertions.*;

import org.basex.*;
import org.basex.io.*;
import org.junit.jupiter.api.Test;

/**
 * Tests for query error messages.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ErrorMessageTest extends SandboxTest {
  /** Unknown keyword parameter: hint to similar parameter name. */
  @Test public void unknownKeyword() {
    // Levenshtein match for typo
    unknownName("declare function local:x($alpha) { }; local:x(alph := 0)",
        PARAMUNKNOWN_X_X, "alpha");
    // prefix fallback for input that is too far in Levenshtein distance
    unknownName("declare function local:c($langitude, $longitude) { };"
        + " local:c(langi := 1, longitude := 2)", PARAMUNKNOWN_X_X, "langitude");
  }

  /** Unknown built-in function: hint to similar function name. */
  @Test public void unknownFunction() {
    // Levenshtein match for typo (unprefixed call, hint without fn: prefix)
    unknownName("coun()", WHICHFUNC_X, "count");
    // prefix fallback for input that is too far in Levenshtein distance
    unknownName("all-eq()", WHICHFUNC_X, "all-equal");
    // shortest name wins among multiple prefix matches
    unknownName("fold-(1)", WHICHFUNC_X, "fold-left");
    // no hint for inputs that cover less than half of the closest name
    noHint("x()", WHICHFUNC_X);
    // functions of other namespaces are ignored
    noHint("null()", WHICHFUNC_X);
    // prefix fallback for user-defined function (local: prefix is preserved)
    unknownName("declare function local:abcde($john) { }; local:abc()",
        WHICHFUNC_X, "local:abcde");
    // built-in match preferred over user-defined when both exist
    unknownName("declare function local:subsequence-after() { };"
        + " subsequenc(1, 2, 3)", WHICHFUNC_X, "subsequence");
  }

  /** All unresolved names are collected. */
  @Test public void unresolvedNames() {
    // type annotations, variables
    unresolved("typeswitch($c/a) { case $a as element(*, U) return $a case element(*, V) " +
        "return 1 default return $d }", TYPEUNDEF_X, TYPEUNDEF_X, VARUNDEF_X, VARUNDEF_X);
    // named types, map keys, cast targets
    unresolved("1 instance of a, 2 instance of map(b, c), 3 cast as d",
        TYPEUNKNOWN_X, TYPEUNKNOWN_X, TYPEUNKNOWN_X, TYPEUNKNOWN_X);
    // repeated types
    unresolved("declare type t as a; 1 instance of a, 2 instance of t, 3 cast as a",
        TYPEUNKNOWN_X, TYPEUNKNOWN_X, TYPEUNKNOWN_X);
    // nested function calls, function references, default values
    unresolved("declare function local:f($a := local:x()) { $a }; local:f(), local:y(local:z()), " +
        "local:g#1", WHICHFUNC_X, WHICHFUNC_X, WHICHFUNC_X, WHICHFUNC_X);
    // other errors are raised after the collected ones
    unresolved("1 instance of element(*, U), <a b='' b=''/>", TYPEUNDEF_X, ATTDUPL_X);
    unresolved("true(", INCOMPLETE);
    unresolved("1 + count(2)");
  }

  /**
   * Compares the errors of a query.
   * @param query query
   * @param errors expected errors
   */
  private static void unresolved(final String query, final QueryError... errors) {
    try(QueryContext qc = new QueryContext(context)) {
      assertArrayEquals(errors, qc.check(query, null).stream().map(QueryException::error).
        toArray(QueryError[]::new), query);
    }
  }

  /** Incomplete argument list: report the missing token instead of a missing argument. */
  @Test public void incompleteArgumentList() {
    error("true(", INCOMPLETE);
    error("true(1", WRONGCHAR_X_X);
    error("true(1 2)", WRONGCHAR_X_X);
    error("true(1,", FUNCARG_X);
    error("true(,", FUNCARG_X);
  }

  /** Keyword used as QName prefix does not trigger an alternative error. */
  @Test public void keywordPrefix() {
    error("{ 'a': 2 } => map:keys() ! 1", QUERYEND_X);
    error("[ 1 ] => array:size() ! 1", QUERYEND_X);
    error("<a/>/attribute::b ! 1 1", QUERYEND_X);
  }

  /** Keyword parsed as a name: the hint is reported after the keyword. */
  @Test public void keywordHint() {
    errorAt("for x in 1 return x", EXPECTAFTER_X_X, 5);
    errorAt("let x := 1 return x", EXPECTAFTER_X_X, 5);
    errorAt("return 1", QUERYEND_X, 8);
    errorAt("copy x := <a/> modify () return x", EXPECTAFTER_X_X, 6);
    errorAt("delete $x", EXPECTAFTER_X_X, 8);
    errorAt("insert $a into $b", EXPECTAFTER_X_X, 8);
    errorAt("rename $a as 'b'", EXPECTAFTER_X_X, 8);
    errorAt("replace $a with $b", EXPECTAFTER_X_X, 9);
    errorAt("element a 1", EXPECTAFTER_X_X, 9);
    errorAt("element { 1 }", EXPECTAFTER_X_X, 9);
    errorAt("attribute a 1", EXPECTAFTER_X_X, 11);
    errorAt("text 1", EXPECTAFTER_X_X, 6);
    errorAt("comment 'x' 1", EXPECTAFTER_X_X, 9);
    errorAt("function $x { $x }", EXPECTAFTER_X_X, 10);
    errorAt("fn $x { $x }", EXPECTAFTER_X_X, 4);
    // clauses of a FLWOR expression
    errorAt("let $a := 1 let b := 2 return $a", EXPECTAFTER_X_X, 17);
    // brackets
    errorAt("(1, for b in 2 return b)", EXPECTAFTER_X_X, 9);
    errorAt("abs(if 1 then 2 else 3)", EXPECTAFTER_X_X, 8);
    errorAt("[ delete $x ]", EXPECTAFTER_X_X, 10);
    errorAt("{ 'a': some x in 1 satisfies x }", EXPECTAFTER_X_X, 13);
    errorAt("<a>{ let x := 1 return x }</a>", EXPECTAFTER_X_X, 10);
    errorAt("declare function f() { return 1 }; f()", QUERYEND_X, 31);
    errorAt("(1 = 1 ? 2 : 3)", QUERYCOLON, 12);
  }

  /** No hint for keywords that are parsed successfully or not followed by an operand. */
  @Test public void noKeywordHint() {
    errorAt("if/a 1", QUERYEND_X, 6);
    errorAt("if/child::a 1", QUERYEND_X, 13);
    errorAt("for $x in 1 count $c retrun $x", FLWORRETURN, 22);
    errorAt("for $x in 1 where if group by $x retrun $x", FLWORRETURN, 34);
    errorAt("(delete div 2 3)", WRONGCHAR_X_X, 15);
    errorAt("map { } 1", QUERYEND_X, 9);
    errorAt("1 instance of empty-sequence() 2", QUERYEND_X, 32);
    errorAt("<a/>/text = 1 2", QUERYEND_X, 15);
    errorAt("<a/>/functions 1", QUERYEND_X, 16);
    errorAt("fn:abs(1) 2", QUERYEND_X, 11);
    errorAt("<a/>/element(a) 1", QUERYEND_X, 17);
    error("{ { }?a : 1 } 2", QUERYEND_X);
    error("<local:a/>/self::local :*", QUERYEND_X);
  }

  /** Common mistakes are reported with specific messages. */
  @Test public void commonMistakes() {
    errorAt("1; 2", QUERYSEMI, 2);
    errorAt("1 = 1 ? 2 : 3", QUERYCOLON, 11);
    errorAt("1 == 2", UNKNOWNOP_X_X, 3);
    errorAt("(1 && 2)", UNKNOWNOP_X_X, 4);
    errorAt("1 <> 2", UNKNOWNOP_X_X, 3);
    errorAt("1 % 2", UNKNOWNOP_X_X, 3);
    errorAt("if(!true()) { 1 }", UNKNOWNOP_X_X, 4);
    errorAt("true() and !true()", UNKNOWNOP_X_X, 12);
    errorAt("where 1 return 1", QUERYEND_X, 7);
    errorAt("(else 1)", QUERYEND_X, 7);
    errorAt("declare functoin local:f() { 1 }; 1", DECLINCOMPLETE, 9);
    errorAt("import modul 'a'; 1", EXPECTAFTER_X_X, 8);
    errorAt("try { 1 } catch { 2 }", EXPECTAFTER_X_X, 17);
    errorAt("if (1) 2 else 3", NOTHEN_X, 8);
    errorAt("insert node $a in $b", INSERTMODE, 16);
    errorAt("1 instance of empty-sequence x", QUERYEND_X, 30);
    errorAt("for $x in 1 where return $x", QUERYEND_X, 26);
    errorAt("for $x in", NOEXPR, 10);
    errorAt("validate type xs:integer {<e>2026</e>}", IMPLVAL, 1);
  }

  /** Missing operands are reported with the operator. */
  @Test public void missingOperand() {
    for(final String op : new String[] { "!", "to", "||", "+", "div", "=", "eq", "is", ",", "and",
        "or", "otherwise", "->" }) {
      errorMessage("1 " + op, EXPECTAFTER_X_X, "after '" + op + "'");
    }
    errorMessage("some x in 1 satisfies x", EXPECTAFTER_X_X, "'$' after 'some'");
    errorMessage("switch 1 case 1 return 2 default return 3", EXPECTAFTER_X_X,
        "'(' after 'switch'");
    errorMessage("map a", EXPECTAFTER_X_X, "'{' after 'map'");
    errorMessage("for $x in 1 count c return 1", EXPECTAFTER_X_X, "'$' after 'count'");
  }

  /** Error messages report the complete name that was found. */
  @Test public void found() {
    errorMessage("some $x in 1 where $x", WRONGCHAR_X_X, "found 'where'");
    errorMessage("1 instance xs:integer", WRONGCHAR_X_X, "found 'xs:integer'");
    errorMessage("fn($a) => $a", WRONGCHAR_X_X, "found '=>'");
    errorMessage("declare namespace a := 'a'; 1", WRONGCHAR_X_X, "found ':='");
    errorMessage("1a", NUMBER_X, "'1a'");
    errorMessage("0b12", NUMBER_X, "'0b12'");
    errorMessage("1_", NUMBER_X, "'1_'");
    errorMessage("'a' contains text 'a' using", FTMATCH_X, "Expecting match option.");
    errorMessage("'a' contains text 'a' using x", FTMATCH_X, "found 'x'");
    errorMessage("1 => 1", ARROWSPEC_X, "found '1'");
    errorMessage("1 =>", ARROWSPEC_X, "arrow operator.");
    errorMessage("1 => a#b()", WRONGCHAR_X_X, "Expecting '(', found '#'");
    errorMessage("1 => if()", RESERVED_X, "'if'");
    errorMessage("1 => element a { }()", RESERVED_X, "'element'");
    errorMessage("1 cast as 2", TYPEINVALID_X, "found '2'");
    errorMessage("declare ft-option; 1", WRONGCHAR_X_X, "Expecting 'using', found ';'");
  }

  /** Coercion errors in record constructors are reported at the call site. */
  @Test public void recordConstructor() {
    errorAt("declare record local:r(x as xs:integer); local:r('a')", INVTYPE_X, 42);
  }

  /** Coercion errors in function calls are reported at the call site. */
  @Test public void functionCall() {
    final String inlined = "declare function local:f($x as xs:integer) { $x }; ";
    errorAt(inlined + "local:f('a')", INVTYPE_X, 52);
    errorAt(inlined + "for $s in ('1', 'a') return local:f(if($s = '1') then 1 else $s)",
        INVTYPE_X, 80);
    final String recursive = "declare function local:f($x as xs:integer) "
        + "{ if($x > 3) then $x else local:f($x + 1) }; ";
    errorAt(recursive + "for $s in ('1', 'a') return local:f(if($s = '1') then 1 else $s)",
        INVTYPE_X, 117);
  }

  /** Destructuring errors name the binding pattern. */
  @Test public void destructuring() {
    errorMessage("let $( $a, $b ) as xs:integer := ('x', 2) return $a", INVTYPE_X,
        "$( $a, $b ): ");
    errorMessage("let $[ $a ] := 1 return $a", INVTYPE_X, "$[ $a ]: ");
    errorMessage("let ${ $a } := 1 return $a", INVTYPE_X, "${ $a }: ");
  }

  /** Atomization and cardinality errors of arguments name the parameter. */
  @Test public void argumentName() {
    errorMessage("highest((1, 2), { 'a': 1 })", FIATOMIZE_X, "$collation: atomic item required");
    errorMessage("substring('abc', [ { 'a': 1 } ])", FIATOMIZE_X, "$start: ");
    errorMessage("substring('abc', (1, 2))", INVTYPE_X, "$start: one item expected");
    errorMessage("substring('abc', 1, (1, 2))", INVTYPE_X, "$length: one item expected");
    errorMessage("round(1.5, 0, { 'a': 1 })", FIATOMIZE_X, "$mode: ");
    errorMessage("bit:and(1, { 'a': 1 })", FIATOMIZE_X, "$value2: ");
    errorMessage("data((1, fn() { 1 }))", FIATOMIZE_X, "$input: ");
    errorMessage("array:remove([ 1 ], [ { 'a': 1 } ])", FIATOMIZE_X, "$positions: ");
    errorMessage("fn($x as xs:string) { $x }(('a', { 'a': 1 }))", FIATOMIZE_X, "$x: ");
    errorMessage("let $x as xs:string := { 'a': 1 } return $x", FIATOMIZE_X, "$x: ");
    errorMessage("declare record local:r(a as xs:string); local:r({ 'a': 1 })", FIATOMIZE_X,
        "$a: ");
    errorMessage("{ 'a': 1 } + 1", FIATOMIZE_X, "Atomic item required");
    query("substring('abc', ([], 2))", "bc");
    // an inlined argument is reported at the call site
    errorAt("declare function local:f($n) { let $m := { $n: 1 } return substring('abc', $m) };"
        + " local:f(random:uuid())", FIATOMIZE_X, 59);
  }

  /** Unprefixed call of a user-defined function with wrong arity reports an arity mismatch. */
  @Test public void wrongArityNoNamespace() {
    error("declare function abc($j) { }; abc()", PARAMMISSING_X_X);
  }

  /** Unprefixed call of a built-in must still resolve when a same-named user function exists. */
  @Test public void shadowedBuiltin() {
    query("declare function abs($x as xs:integer, $y as xs:integer) as xs:integer"
        + " { $x + $y }; abs(-5)", 5);
  }

  /** Unknown variable: hint to similar variable name. */
  @Test public void unknownVariable() {
    unknownName("for $letter in 1 to 5 return $lette", VARUNDEF_X, "$letter");
    // innermost binding wins on Levenshtein ties
    unknownName("let $l1 := 1 let $l2 := 2 return $l", VARUNDEF_X, "$l2");
  }

  /** Unknown annotation: hint to similar annotation name. */
  @Test public void unknownAnnotation() {
    // XQuery namespace (reserved): "private" is the spec annotation
    unknownName("declare %privte function local:f() { 1 }; local:f()",
        ANNRESERVED_X, "%private");
    // BaseX namespace: "lazy" is a valid annotation
    unknownName("declare %basex:lasy function local:f() { 1 }; local:f()",
        BASEX_ANN1_X, "%basex:lazy");
    // prefix fallback for short input
    unknownName("declare %output:inden('yes') function local:f() { 1 }; local:f()",
        BASEX_ANN1_X, "%output:indent");
  }

  /** Unknown atomic type: hint to similar type name. */
  @Test public void unknownType() {
    // Levenshtein match for typo
    unknownName("'a' cast as xs:strin", TYPEUNKNOWN_X, "xs:string");
    // prefix fallback for short input that is too far in Levenshtein distance
    unknownName("'a' cast as xs:integ", TYPEUNKNOWN_X, "xs:integer");
  }

  /** Java call with an object of the wrong class: report the class of the value. */
  @Test public void javaInstance() {
    errorMessage("let $l := Q{java:java.util.ArrayList}new() return Q{String}length($l)",
        JAVANOINSTANCE_X_X, "ArrayList found");
    errorMessage("Q{String}toString(123)", JAVANOINSTANCE_X_X, "xs:integer found");
    errorMessage("Q{java.time.LocalDate}isSupported(xs:date('2024-02-01'), 1)",
        JAVANONE_X_X_X, "(xs:integer)");
    errorMessage("let $m := { 'a': 1 } return Q{java:java.lang.Integer}new($m)",
        JAVANONE_X_X_X, "(record(a as xs:integer))");
  }

  /** Names of functions, variables and types are shown as written. */
  @Test public void names() {
    final IOFile sandbox = sandbox();
    final IOFile m = new IOFile(sandbox, "m.xqm"), n = new IOFile(sandbox, "n.xqm");
    write(m, "module namespace m = 'm';\n"
        + "declare %private function m:private() { 1 };\n"
        + "declare function m:public() { 1 };\n"
        + "declare %private variable $m:v := 1;\n"
        + "declare variable $m:w := 1;");
    write(n, "module namespace n = 'n';\n"
        + "import module namespace m = 'm' at '" + m.path() + "';");

    final String imprt = "import module namespace m = 'm' at '" + m.path() + "'; ";
    final String indirect = "import module namespace n = 'n' at '" + n.path() + "'; ";
    errorMessage(imprt + "m:private()", FUNCPRIVATE_X, ": m:private.");
    errorMessage(imprt + "m:private#0", FUNCPRIVATE_X, ": m:private.");
    errorMessage(imprt + "Q{m}private()", FUNCPRIVATE_X, ": Q{m}private.");
    errorMessage(indirect + "declare namespace m = 'm'; m:public()", INVISIBLEFUNC_X,
        ": m:public.");
    errorMessage("copy $c := (<a/>, <b/>) modify () return $c", UPSINGLE_X_X, "Value of $c is");

    errorMessage(imprt + "$m:v", VARPRIVATE_X, "Variable $m:v is");
    errorMessage(imprt + "$Q{m}v", VARPRIVATE_X, "Variable $Q{m}v is");
    errorMessage(indirect + "$Q{m}w", INVISIBLEVAR_X, ": $Q{m}w.");
    errorMessage("declare variable $Q{m}v := 1; declare variable $Q{m}v := 2; $Q{m}v",
        VARDUPL_X, ": $Q{m}v.");
    errorMessage("declare variable $Q{m}v external; $Q{m}v", VAREMPTY_X, " $Q{m}v.");

    errorMessage("declare type Q{m}t as item(); declare type Q{m}t as item(); 1",
        DUPLTYPE_X, ": Q{m}t.");
    errorMessage("declare type Q{m}t as Q{m}t; 1", CIRCTYPE_X, ": Q{m}t.");
    errorMessage("declare type Q{http://www.w3.org/2001/XMLSchema}t as item(); 1",
        TYPERESERVED_X, ": xs:t.");
    errorMessage("declare function Q{http://www.w3.org/2005/xpath-functions}f() { 1 }; 1",
        FNRESERVED_X, ": fn:f.");
    errorMessage("parse-html('', { 'heuristics': 'CHARDET' })", BASEX_CLASSPATH_X_X,
        "Function fn:parse-html has");
    errorMessage("import module 'java:java.util.HashSet'; Q{java:java.util.HashSet}xyz()",
        JAVAMEMBER_X, ": Q{java:java.util.HashSet}xyz.");
    errorMessage("1 instance of schema-element(Q{m}e)", SCHEMAINV_X, ": Q{m}e.");
  }

  /** Unexpected trailing input: dots indicate further input after a line break. */
  @Test public void remaining() {
    errorMessage("1 2\n3", QUERYEND_X, "'2...'");
    errorMessage("1 2\n", QUERYEND_X, "'2'");
    errorMessage("1 2", QUERYEND_X, "'2'");
  }

  /**
   * Checks that the error message includes a similar-name hint.
   * @param query query that should fail
   * @param code expected error code
   * @param similar expected leading substring of the "maybe: ..." hint
   */
  private static void unknownName(final String query, final QueryError code,
      final String similar) {
    errorMessage(query, code, "(maybe: " + similar);
  }

  /**
   * Checks that a query fails with the specified error at the specified column.
   * @param query query that should fail
   * @param code expected error code
   * @param column expected column
   */
  private static void errorAt(final String query, final QueryError code, final int column) {
    final QueryException ex = fails(query, code);
    assertEquals(column, ex.column(), ex.getLocalizedMessage());
  }

  /**
   * Checks that a query fails with the specified error and message.
   * @param query query that should fail
   * @param code expected error code
   * @param text expected substring of the error message
   */
  private static void errorMessage(final String query, final QueryError code, final String text) {
    final String msg = fails(query, code).getLocalizedMessage();
    assertTrue(msg.contains(text), msg);
  }

  /**
   * Checks that the error message includes no similar-name hint.
   * @param query query that should fail
   * @param code expected error code
   */
  private static void noHint(final String query, final QueryError code) {
    final String msg = fails(query, code).getLocalizedMessage();
    assertFalse(msg.contains("maybe"), msg);
  }

  /**
   * Evaluates a query that is expected to fail with the specified error.
   * @param query query that should fail
   * @param code expected error code
   * @return raised exception
   */
  private static QueryException fails(final String query, final QueryError code) {
    try {
      eval(query);
    } catch(final QueryException ex) {
      assertSame(code, ex.error(), ex.getLocalizedMessage());
      return ex;
    } catch(final Exception ex) {
      return fail(ex);
    }
    return fail("Query did not fail.");
  }
}
