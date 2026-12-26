package org.basex.query.expr;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.function.UnaryOperator;

import org.basex.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.junit.jupiter.api.*;

/**
 * Tests for XQuery records.
 *
 * @author BaseX Team, BSD License
 * @author Gunther Rademacher
 */
public final class RecordTest extends SandboxTest {
  /** Record type matching. */
  @Test public void instanceOf() {
    // a plain map never matches a labeled record type, however well it fits structurally
    query("declare record x(x); { 'x': () } instance of x", false);
    query("declare record local:empty(); {} instance of local:empty", false);
    query("declare record local:empty(); { 'x': () } instance of local:empty", false);

    // simple record types are matched structurally
    query("{} instance of record()", true);
    query("{ 'x': () } instance of record()", false);

    query("{ 'x': () } instance of record(x)", true);
    query("{} instance of record(x)", false);
    query("{} instance of record(x as xs:integer)", false);

    query("{ 'x': (), 'y': () } instance of record(x, y)", true);
    query("{ 'y': (), 'x': () } instance of record(x, y)", true);
    query("{ 'x': (), 'y': () } instance of record(x)", false);
    query("{ 'x': (), 0: () } instance of record(x, y)", false);
    query("{ 'x': (), 0: () } instance of record(x)", false);
    query("map:build(('x', 'y')) instance of record(x, y)", true);
    query("map:build(('x', 'y'), value := string#1) instance of record(x as xs:integer, y)",
        false);

    query("map:entries({ 'a': 1 }) instance of record(a)", true);
    query("map:entries({ 'x': 1 }) instance of record(a)", false);

    // a labeled record matches simple record types with the same fields
    query("declare record local:r(a); local:r(1) instance of record(a)", true);
    query("declare record local:r(a); local:r(1) instance of record(a as xs:string)", false);
    // record(*) only matches labeled records
    query("declare record local:r(a); local:r(1) instance of record(*)", true);
    query("{ 'a': 1 } instance of record(*)", false);
    query("let $r as record(a) := { 'a': 1 } return $r instance of record(*)", false);

    // coercion attaches the record annotation: the coerced value matches
    query("declare record x(x); let $r as x := { 'x': () } return $r instance of x", true);
    query("let $r as record() := {} return $r instance of record()", true);
    query("declare record local:empty(); let $r as local:empty := {} "
        + "return $r instance of local:empty", true);
    query("let $r as record(x) := { 'x': () } return $r instance of record(x)", true);
    query("let $r as record(x, y) := { 'x': (), 'y': () } return $r instance of record(x, y)",
        true);
    query("let $r as record(a) := map:entries({ 'a': 1 }) return $r instance of record(a)", true);

    // map operations that do not preserve the annotation reduce a record to its shape
    query("declare record local:coord(x as xs:integer, y as xs:integer); "
        + "let $coord := local:coord(1, 2) "
        + "let $new := map:remove($coord, 'x') "
        + "return $new instance of local:coord", false);

    // a non-constant map (node/function value keeps it an expression) must not be statically
    // folded to true: the type intersection of an inferred and a declared record was wrong
    query("let $r as record(a, b) := { 'a': 1, 'b': <x/> } return $r instance of record(a, b)",
        true);
    query("let $r as record(a, b) := { 'a': 1, 'b': fn($x) { $x } } "
        + "return $r instance of record(a, b)", true);
    query("let $r as record(a as xs:integer, b as element(x)) := { 'a': 1, 'b': <x/> } "
        + "return $r instance of record(a as xs:integer, b as element(x))", true);
    query("{ 'a': 1, 'b': <x/> } instance of record(a, b)", true);
    query("{ 'a': 1, 'b': <x/>, 'c': 2 } instance of record(a, b)", false);
    query("{ 'a': <x/>, 'b': 2 } instance of record(a as xs:integer, b)", false);
    // the parsed-csv-structure built-in record (function-valued 'get' field)
    query("let $r as fn:parsed-csv-structure-record :="
        + "  { 'columns': ('a', 'b'), 'column-index': { 'a': 1 }, 'rows': [ 'p' ],\n"
        + "  'get': fn($r as xs:integer, $c as (xs:integer | xs:string))"
        + " as xs:string { 'x' } } return $r instance of fn:parsed-csv-structure-record", true);
    query("{ 'columns': ('a', 'b', 'c'), 'column-index': { 'a': 1, 'b': 2, 'c': 3 },\n"
        + "  'rows': ([ 'p', 'q', 'r' ], [ 's', 't', 'u' ]),\n"
        + "  'get': fn($row as xs:integer, $col as (xs:integer | xs:string))"
        + " as xs:anyAtomicType? { 'banana' } } instance of fn:parsed-csv-structure-record", false);
    query("{ 'number': 0.937e0, 'next': fn() { fn:random-number-generator() },\n"
        + "  'permute': fn($in) { reverse($in) } }"
        + " instance of fn:random-number-generator-record", false);
    query("let $r as fn:schema-type-record :="
        + "  { 'name': xs:QName('platonic'), 'is-simple': true(),\n"
        + "  'base-type': fn() as fn:schema-type-record { atomic-type-annotation(3) },\n"
        + "  'primitive-type': fn() as fn:schema-type-record { atomic-type-annotation(3) },\n"
        + "  'variety': 'atomic',\n"
        + "  'members': fn() as fn:schema-type-record* { () },\n"
        + "  'simple-content-type': fn() as fn:schema-type-record { atomic-type-annotation(3) },\n"
        + "  'matches': fn($x as xs:anyAtomicType) as xs:boolean { true() },\n"
        + "  'constructor': xs:integer#1 } return $r instance of fn:schema-type-record", true);
    error("fn() as fn:schema-type-record* { 1 }()", INVTYPE_X);
    query("let $map := (\n"
        + "  {'x':5, 'y':6}\n"
        + "  => map:put(xs:NCName('x'), true())\n"
        + "  => map:put(xs:NCName('y'), (false(), false()))\n"
        + ")\n"
        + "return (\n"
        + "  $map instance of map(xs:NCName, xs:boolean+) or\n"
        + "  $map instance of map(xs:string, xs:boolean+)\n"
        + ")", true);
  }

  /** Simple record types: coercion and casting create maps without label. */
  @Test public void simple() {
    // matching maps are kept, entries keep their order
    query("({ 'b': 2, 'a': 1 } coerce as record(a, b)) => map:keys()", "b\na");
    // values are coerced, missing optional fields are appended
    query("({ 'b': 2, 'a': 1 } coerce as record(a as xs:double, b as xs:double))?a "
        + "=> type-of()", "xs:double");
    query("({ 'b': 2, 'a': 1 } coerce as record(a as xs:double, b as xs:double)) => map:keys()",
        "b\na");
    query("({ 'b': 2 } coerce as record(a as xs:integer?, b)) => map:keys()", "b\na");
    query("{ 'b': 2 } coerce as record(a as xs:integer?, b) instance of record(*)", false);
    error("{ 'b': 2 } coerce as record(a, b, c as xs:integer)", INVTYPE_X);
    error("{ 'b': 2, 'x': 3 } coerce as record(a as xs:integer?, b)", INVTYPE_X);

    // casting discards undeclared entries and appends missing fields
    query("({ 'c': 3, 'b': 2 } cast as record(a, b)) => map:keys()", "b\na");
    query("({ 'b': '2' } cast as record(a, b as xs:integer))?b => type-of()", "xs:integer");
    query("{ 'b': 2 } cast as record(a, b) instance of record(*)", false);

    // labeled record types: field names are NCNames, %constructor is no longer recognized
    error("declare record local:r('a'); 1", NONCNAME_X);
    error("declare %constructor record local:r(a); 1", ANNRESERVED_X);
  }

  /** Strict field access on records. */
  @Test public void lookup() {
    // labeled record: lookup or call of an undeclared field is a type error
    error("declare record local:c(x, y); local:c(1, 2)?z", RECORDFIELD_X);
    error("declare record local:c(x, y); local:c(1, 2)('z')", RECORDFIELD_X);
    error("declare record local:c(x, y); local:c(1, 2)(('z')[. != ''])", RECORDFIELD_X);
    // simple record type: lookup or call of an undeclared field returns ()
    query("let $r as record(a) := { 'a': 1 } return $r?b", "");
    query("let $r as record(a) := { 'a': 1 } return $r('b')", "");
    query("let $r as record(a) := { 'a': 1 } return $r(('b')[. != ''])", "");
    // declared fields are accessible
    query("let $r as record(a) := { 'a': 1 } return $r?a", 1);
    query("let $r as record(a, b) := { 'a': 1, 'b': 2 } return $r?b", 2);
    query("let $r as record(a) := { 'a': 1 } return $r('a')", 1);
    // a plain map literal is no record: lookup or call of an absent key returns ()
    query("{ 'a': 1 }?b", "");
    query("{ 'a': 1 }('b')", "");
    // map:get stays lenient even on a record
    query("let $r as record(a) := { 'a': 1 } return map:get($r, 'b')", "");
    query("let $r as record(a) := { 'a': 1 } return $r => map:get('b')", "");
    // map:put and map:remove drop the annotation: strict access no longer applies
    query("let $r as record(a) := { 'a': 1 } return map:put($r, 'a', 2)?b", "");
    query("let $r as record(a, b) := { 'a': 1, 'b': 2 } return map:remove($r, 'a')?z", "");
    // a declared return type re-annotates the result of map:put: strict access applies again
    query("declare record local:coord(x, y);\n"
        + "declare function local:reset($c as local:coord) as local:coord { map:put($c, 'x', 0) }; "
        + "local:reset(local:coord(1, 2)) instance of local:coord", true);
    error("declare record local:coord(x, y);\n"
        + "declare function local:reset($c as local:coord) as local:coord { map:put($c, 'x', 0) }; "
        + "local:reset(local:coord(1, 2))?z", RECORDFIELD_X);
    // multiple keys: on labeled records, every key must be a declared field
    query("declare record local:ab(a, b); local:ab(1, 2)?('a', 'b')", "1\n2");
    error("declare record local:ab(a, b); local:ab(1, 2)?('a', 'c')", RECORDFIELD_X);
    query("let $r as record(a, b) := { 'a': 1, 'b': 2 } return $r?('a', 'c')", 1);
    // wildcard returns all field values and never errors
    query("let $r as record(a, b) := { 'a': 1, 'b': 2 } return $r?*", "1\n2");
    // nested record lookup
    query("let $o as record(in as record(x)) := { 'in': { 'x': 5 } } return $o?in?x", 5);
    // map:get with a default stays lenient on a record
    query("let $r as record(a) := { 'a': 1 } return map:get($r, 'b', 99)", 99);
  }

  /** Field lookup in a filter that is copied while the context is inlined. */
  @Test public void shapeGetInlined() {
    query("let $rs as record(a as xs:integer)* := ({ 'a': 1 }, { 'a': 2 }) "
        + "return $rs ! .[?a = 1]?a", 1);
    query("declare function local:f($rs as record(a)*) { $rs[?a = 1] }; "
        + "local:f(({ 'a': 1 }, { 'a': 2 }))?a", 1);
  }

  /** The {@code but with} operator. */
  @Test public void butWith() {
    final String ab = "declare record local:ab(a, b); ", a = "declare record local:a(a); ";
    query(ab + "local:ab(1, 2) but with { 'b': 9 }", "{\"a\":1,\"b\":9}");
    query(ab + "local:ab(1, 2) but with { 'a': 7, 'b': 8 }", "{\"a\":7,\"b\":8}");
    // left-associative chaining
    query(a + "(local:a(1) but with { 'a': 2 }) but with { 'a': 3 }", "{\"a\":3}");
    // coercion applies: an integer is promoted to the required type
    query("declare record local:d(a as xs:double); (local:d(1) but with { 'a': 2 })?a", 2);
    // the result is still a record: looking up an undeclared field errors
    error(a + "(local:a(1) but with { 'a': 2 })?b", RECORDFIELD_X);
    // an undeclared field in the right operand is a type error
    error(a + "local:a(1) but with { 'c': 9 }", INVTYPE_X);
    // a value that does not conform to the field type is a type error
    error("declare record local:i(a as xs:integer); local:i(1) but with { 'a': 'x' }", INVTYPE_X);
    // the left operand must be a record (a map with non-string keys is not)
    error("{ 1: 'a' } but with { 1: 'b' }", INVTYPE_X);
    // a map is no record, even if its field set is statically known or matches a record type
    error("{ 'a': 1 } but with { 'a': 2 }", INVTYPE_X);
    error("{ 'a': 1 } but with { 'b': 2 }", INVTYPE_X);
    error("let $m := { 'a': 1 } return $m but with { 'a': 2 }", INVTYPE_X);
    error("let $r as record(a) := { 'a': 1 } return $r but with { 'a': 2 }", INVTYPE_X);
    // a record passed through a map-typed variable is still a record
    query("declare record local:p(x); let $m as map(*) := local:p(1) "
        + "return ($m but with { 'x': 9 })?x", 9);
    // a narrowing map type does not constrain the declared field types
    query(a + "let $r as map(xs:string, xs:integer) := local:a(1) "
        + "return $r but with { 'a': 's' }", "{\"a\":\"s\"}");
    query(a + "declare function local:f($r as map(xs:string, xs:integer)) { "
        + "($r but with { 'a': 's' }) ! (?a, . instance of map(xs:string, xs:integer)) }; "
        + "local:f(local:a(1))", "s\nfalse");
    // updates a record built by a named constructor; unmentioned fields are preserved
    query("declare record local:p(x, y); local:p(1, 2) but with { 'y': 9 }", "{\"x\":1,\"y\":9}");
    query(ab + "(local:ab(1, 2) but with { 'a': 9 })?b", 2);
    // an empty right operand leaves the record unchanged (annotation included)
    query(a + "local:a(1) but with {}", "{\"a\":1}");
    error(a + "(local:a(1) but with {})?b", RECORDFIELD_X);
  }

  /** Width-invariant subtyping and {@code record(*)}. */
  @Test public void subtyping() {
    // record(*) matches any labeled record, but no plain map
    query("declare record local:e(); local:e() instance of record(*)", true);
    query("declare record local:x(x); local:x(1) instance of record(*)", true);
    query("let $r as record() := {} return $r instance of record(*)", false);
    query("let $r as record(x) := { 'x': 1 } return $r instance of record(*)", false);
    query("{} instance of record(*)", false);
    query("{ 'x': 1 } instance of record(*)", false);
    query("{ 1: 2 } instance of record(*)", false);
    // record(*) is abstract: a plain map cannot be coerced to it
    query("declare record local:c(a, b); "
        + "fn($r as record(*)) { count(map:keys($r)) }(local:c(1, 2))", 2);
    error("fn($r as record(*)) { count(map:keys($r)) }({ 'a': 1, 'b': 2 })", INVTYPE_X);
    // record(*) is no subtype of a concrete record type
    query("fn($r as record()) { 1 } instance of fn(record(*)) as item()*", false);
    query("fn($r as record(c as xs:integer?)) { 1 } instance of fn(record(*)) as item()*", false);
    query("fn($r as record(*)) { 1 } instance of fn(record(*)) as item()*", true);

    // a record only matches record types with the same fields
    query("let $r as record(x, y) := { 'x': 1, 'y': 2 } return $r instance of record(x)", false);
    query("let $r as record(x) := { 'x': 1 } return $r instance of record(x, y)", false);
    query("let $r as record(x) := { 'x': 1 } return $r instance of record(x, y as item())", false);
    // field types are covariant
    query("let $r as record(x as xs:integer) := { 'x': 1 } "
        + "return $r instance of record(x as xs:decimal)", true);

    // a labeled record type is a subtype of a simple one with the same fields
    query("declare record local:coord(x, y); local:coord(1, 2) instance of record(x, y)", true);

    // function-argument coercion widens a narrower record (a missing field becomes ())
    query("fn($r as record(x, y as item()*)) { $r }({ 'x': 1 })", "{\"x\":1,\"y\":()}");
    // but a wider record is not narrowed: an extra field is rejected
    error("fn($r as record(x)) { $r }({ 'x': 1, 'y': 2 })", INVTYPE_X);
  }

  /** Coercion errors name the entry that cannot be coerced. */
  @Test public void coercionErrors() {
    final String prolog = "declare record local:in(b as xs:integer); "
        + "declare record local:r(a as xs:string?, n as xs:string, s as local:in?); "
        + "declare function local:f($r as local:r) { $r }; ";
    final UnaryOperator<String> described = map -> prolog
        + "try { local:f(" + map + ") } catch * { $err:description }";

    // an unknown key is named, not an optional field that is absent
    query(described.apply("{ 'n': 'x', 'b': 1 }"),
        "Field \"b\" of local:r unknown: { \"n\": \"x\", \"b\": 1 }.");
    query(described.apply("{ 'n': 'x', 1: 2 }"),
        "Field 1 of local:r unknown: { \"n\": \"x\", 1: 2 }.");
    // a missing field is only reported if it does not admit the empty sequence
    query(described.apply("{ 'a': 'x' }"),
        "Field \"n\" of local:r missing: { \"a\": \"x\" }.");
    // a field that cannot be coerced is named, also in a nested record
    query(described.apply("{ 'n': () }"),
        "Field \"n\" of local:r: One item expected (xs:string), 0 found.");
    query(described.apply("{ 'n': 1 }"),
        "Field \"n\" of local:r: xs:string expected, xs:integer found: 1.");
    query(described.apply("{ 'n': 'x', 's': { 'b': 'y' } }"), "Field \"s\" of local:r: "
        + "Field \"b\" of local:in: xs:integer expected, xs:string found: \"y\".");
    // other errors are passed on
    error(prolog + "local:f({ 'n': 'x', 's': { 'b': xs:untypedAtomic('y') } })", FUNCCAST_X_X);
  }

  /** The field set of {@code record(*)} is unknown: no field access must be folded away. */
  @Test public void anyRecord() {
    final String prolog = "declare record local:r(a, b := ()); ";
    query(prolog + "fn($r as record(*)) { $r?a }(local:r(1))", 1);
    query(prolog + "fn($r as record(*)) { $r?('a') }(local:r(1))", 1);
    query(prolog + "fn($r as record(*)) { map:get($r, 'a') }(local:r(1))", 1);
    query(prolog + "fn($r as record(*)) { map:contains($r, 'a') }(local:r(1))", true);
    query(prolog + "fn($r as record(*)) { map:remove($r, 'a') }(local:r(1, 2))", "{\"b\":2}");
    query(prolog + "fn($r as record(*)) { map:put($r, 'b', 2)?a }(local:r(1))", 1);
    // record keys are strings: numeric lookups can still be discarded
    query(prolog + "fn($r as record(*)) { map:get($r, 1) }(local:r(1))", "");
  }

  /** Coercion of sequences of records and maps. */
  @Test public void sequenceCoercion() {
    final String prolog = "declare record local:r(a); declare record local:s(a); "
        + "declare function local:apply($f, $v) { $f($v) }; "
        + "let $rs := ((1 to 5) ! (if (. = 3) then 'x' else local:r(.)))[. instance of map(*)] ";

    // records are passed on unchanged, and remain records
    query(prolog + "return local:apply(fn($v as local:r*) { sum($v?a) }, $rs)", 12);
    query(prolog + "return (1 to 3) ! local:apply(fn($v as local:r*) { count($v) }, $rs)",
        "4\n4\n4");
    query(prolog + "return local:apply(fn($v as map(*)*) { $v instance of local:r+ }, $rs)", true);
    query(prolog + "return local:apply(fn($v as array(map(*))*) { count($v) }, "
        + "$rs ! array { . })", 4);

    // maps and records of other types are coerced
    query(prolog + "return local:apply(fn($v as local:r*) { $v instance of local:r+ }, "
        + "(1 to 5) ! { 'a': . })", true);
    query(prolog + "return local:apply(fn($v as local:r*) { $v instance of local:r+ }, "
        + "(1 to 5) ! local:s(.))", true);
    error(prolog + "return local:apply(fn($v as local:r*) { $v }, ($rs, 'x'))", INVTYPE_X);
  }

  /** Recursive records. */
  @Test public void recRec() {
    query("declare variable $v as list := "
        + "{ 'value': 42, 'next': { 'value': 43, 'next': { 'value': 44 } } };\n"
        + "declare record list(value as item()*, next as list?);\n"
        + "$v",
        "{\"value\":42,\"next\":{\"value\":43,\"next\":{\"value\":44,\"next\":()}}}");
    // omitted emptiable field is equivalent to an explicit empty sequence
    query("declare record list(value as item()*, next as list?);\n"
        + "let $v as list := { 'value': 42, 'next': { 'value': 43, 'next': { 'value': 44 } } }\n"
        + "return $v instance of list",
        true);
    query("declare record list(value as item()*, next as list?);\n"
        + "let $v as list := "
        + "  { 'value': 42, 'next': { 'value': 43, 'next': { 'value': 44, 'next': () } } }\n"
        + "return $v instance of list",
        true);
    // recursive ShapeType.instanceOf
    query("declare record list1(value, next as list1?);\n"
        + "declare record list2(value, next as list2?);\n"
        + "fn($l as list2) as list1 { $l }({ 'value': () })",
        "{\"value\":(),\"next\":()}");
    // recursive ShapeType.eq and ShapeType.instanceOf
    query("declare record list1(value, next as list1?);\n"
        + "declare record list2(value, next as list2?);\n"
        + "declare function local:f1($l as list1) as list2 { $l };\n"
        + "declare function local:f2($f as fn(list2) as list1, $l as list1) as list2 { $f($l) };\n"
        + "local:f2(local:f1#1, { 'value': () })",
        "{\"value\":(),\"next\":()}");
    // recursive ShapeType.eq and ShapeType.instanceOf
    query("declare function local:f2($f as fn(list2) as list1, $l as list1) as list2 { $f($l) };\n"
        + "declare record list1(value, next as list1?);\n"
        + "declare record list2(value, next as record(value, next as list2?)?);\n"
        + "local:f2(fn($l as list1) as list2 { $l }, { 'value': 42, 'next': { 'value': 43 } })",
        "{\"value\":42,\"next\":{\"value\":43,\"next\":()}}");
    // recursive ShapeType.union
    query("declare record list1(value, next as list1?);declare record list2(item, next as list2?);"
        + "fn($l1 as list1, $l2 as list2) { "
        + "map:merge(($l1, $l2))}("
        + "{ 'value': 42, 'next': { 'value': 43 } }, { 'item': 44,'next': { 'item': 45 } })",
        "{\"value\":42,\"next\":{\"value\":43,\"next\":()},\"item\":44}");
    // recursive ShapeType.intersect
    query("declare record list1(next as list1?, x, y);\n"
        + "declare record list2(next as list2?, x, z);\n"
        + "let $f := fn($r as record(next as list2?, x as xs:boolean)) as xs:boolean { $r?x }\n"
        + "let $r as record(next as list1?, x as xs:untypedAtomic) := { 'x': <a>0</a> }\n"
        + "return $f($r)",
        "false");
    // ShapeType.intersect: a pair compared in a sibling field is no cycle
    query("declare type R2 as record(x as xs:integer*);\n"
        + "declare type R3 as record(x as xs:decimal?);\n"
        + "declare type R1 as record(a as R2, b as R2);\n"
        + "declare type Q1 as record(a as R3, b as R3);\n"
        + "declare function local:f($p as record(o as R1)) { $p instance of record(o as Q1) };\n"
        + "local:f({ 'o': { 'a': { 'x': 1 }, 'b': { 'x': 1 } } })",
        true);

    // recursive ShapeType.eq and ShapeType.instanceOf
    error("declare function local:f2($f as fn(list2) as list1, $l as list1) as list2 { $f($l) };\n"
        + "declare record list1(value, next as list1?);\n"
        + "declare record list2(value, next as record(value as xs:string, next as list2?)?);\n"
        + "local:f2(fn($l as list1) as list2 { $l }, { 'value': 42, 'next': { 'value': 43 } })",
        INVTYPE_X);
  }

  /** Global variables with a declared record type. */
  @Test public void globalVar() {
    query("declare record r(a as item()*);\n"
        + "declare variable $v as r := { 'a': 1 };\n"
        + "$v instance of r",
        true);
    // recursive record, declared before and after the variables
    query("declare record list(value as item()*, next as list?);\n"
        + "declare variable $v as list := { 'value': 42, 'next': () };\n"
        + "declare variable $w as list := { 'value': 42 };\n"
        + "$v instance of list and $w instance of list",
        true);
    query("declare variable $v as list := { 'value': 42, 'next': () };\n"
        + "declare variable $w as list := { 'value': 42 };\n"
        + "declare record list(value as item()*, next as list?);\n"
        + "$v instance of list and $w instance of list",
        true);
    // nested records are annotated as well
    query("declare record list(value as item()*, next as list?);\n"
        + "declare variable $v as list := { 'value': 42, 'next': { 'value': 43, 'next': () } };\n"
        + "$v?next instance of list",
        true);
  }

  /** Record constructor function. */
  @Test public void recConstr() {
    // constructor of a record in no namespace, called by an unprefixed name (#2257)
    query("declare record coord(x, y); coord(1, 3)", "{\"x\":1,\"y\":3}");
    query("declare record coord(x, y); coord(1, 3) instance of coord", true);
    query("declare record coord(x as xs:integer, y := 0); coord(1)", "{\"x\":1,\"y\":0}");
    // no-namespace constructor coexists with the built-in function namespace
    query("declare record string(x); string(1)", "{\"x\":1}");
    // a default element namespace puts the record in that namespace; prefixed call required
    query("declare default element namespace 'G';\n"
        + "declare namespace g = 'G';\n"
        + "declare record coord(x, y);\n"
        + "g:coord(1, 3) instance of coord",
        true);

    query("declare namespace cx = 'CX';\n"
        + "declare record cx:complex(r as xs:double, i as xs:double := 0);\n"
        + "cx:complex(3, 2), cx:complex(3)",
        "{\"r\":3,\"i\":2}\n{\"r\":3,\"i\":0}");
    query("declare namespace cx = 'CX';\n"
        + "declare record cx:complex(r as xs:double, i as xs:double? := ());\n"
        + "cx:complex(3, 2), cx:complex(3)",
        "{\"r\":3,\"i\":2}\n{\"r\":3,\"i\":()}");
    query("declare namespace p = 'P'\n;"
        + "declare record p:person(first as xs:string, last as xs:string);\n"
        + "p:person('John', 'Smith')",
        "{\"first\":\"John\",\"last\":\"Smith\"}");
    // recursive record type constructor function
    query("declare function local:f($x, $y) {local:list($x, $y)};\n"
        + "declare record local:list (value as item()*, next as local:list?);\n"
        + "local:f(42, local:f(43, local:f(44, ())))",
        "{\"value\":42,\"next\":{\"value\":43,\"next\":{\"value\":44,\"next\":()}}}");
    // function as entry in record
    query("declare namespace geom = 'GEOM';\n"
        + "declare record geom:rectangle(\n"
        + "         width as xs:double,\n"
        + "         height as xs:double,\n"
        + "         area as fn(geom:rectangle) as xs:double :=\n"
        + "            fn($this as geom:rectangle) {\n"
        + "                $this?width \u00d7 $this?height\n"
        + "            }\n"
        + ");\n"
        + "let $box := geom:rectangle(3, 2)\n"
        + "return $box?area($box)",
        6);

    // constructor via function item
    query("declare record local:r(x); local:r#1(42)", "{\"x\":42}");
    // constructor via function lookup
    query("declare record local:r(x); function-lookup(#local:r, 1)(42)", "{\"x\":42}");

    // function declaration and record constructor with the same signature
    error("""
      declare function local:f($x) { local:r($x) };
      declare function local:r($x) { 43 };
      declare record local:r(x);
      local:f(42)
      """,
      DUPLFUNC_X);
    // record constructor and function declaration with the same signature
    error("""
      declare function local:f($x) { local:r($x) };
      declare record local:r(x);
      declare function local:r($x) { 43 };
      local:f(42)
      """,
      DUPLFUNC_X);
    // invalid initializer
    error("""
      declare namespace cx = 'CX';
      declare record cx:complex(r as xs:double, i as xs:double := ());
      cx:complex(3, 2), cx:complex(3)
      """,
      INVTYPE_X);
  }

  /** Static typing. */
  @Test public void typing() {
    check("declare record local:x(x); local:x(1)", "{\"x\":1}",
        type(StaticFuncCall.class, "local:x"));
    check("declare record local:x(x, y); local:x(1, 2)", "{\"x\":1,\"y\":2}",
        type(StaticFuncCall.class, "local:x"));
  }

  /** Inferred record types. */
  @Test public void inferredFieldTypes() {
    check("declare function local:f($cx as xs:double) {"
        + "  fold-left(<x><a/><a/></x>//a, { 'x': 0e0, 'y': 0e0 }, "
        + "    fn($acc, $node) { { 'x': $acc?x + $cx, 'y': $acc?y + 2e0 } })?x"
        + "}; local:f(1e0)",
        2, exists("ShapeGet[@type = 'xs:double']"),
        empty("ShapeGet[contains(@type, 'anyAtomicType')]"));

    inline(true);
    // while-do: 'x' stays xs:double, 'i' stays xs:integer
    check("while-do({ 'x': 0e0, 'i': 0 }, fn($s) { $s?i < 3 }, "
        + "fn($s) { { 'x': $s?x + 1e0, 'i': $s?i + 1 } })?x",
        3, exists("ShapeGet[@type = 'xs:double']"),
        empty("ShapeGet[contains(@type, 'anyAtomicType')]"));
    // fold-left over constructed nodes (not pre-evaluable): same specialization
    check("fold-left(<x><a/><a/></x>//a, { 'x': 0e0, 'y': 0e0 }, "
        + "fn($acc, $node) { { 'x': $acc?x + 1e0, 'y': $acc?y + 2e0 } })?x",
        2, exists("ShapeGet[@type = 'xs:double']"),
        empty("ShapeGet[contains(@type, 'anyAtomicType')]"));
  }

  /** Type propagation when removing entries. */
  @Test public void typeRemove() {
    final Function func = _MAP_REMOVE;
    final String any = "map(xs:string, item()*)";
    // labeled record types are lower bounds: records of extending types have additional fields
    check("declare record local:x(x); local:x(1) => map:remove('x')", "{}",
        root(func), type(func, any));
    check("declare record local:x(x); local:x(1) => map:remove(<_>x</_>)", "{}",
        root(func), type(func, any));
    check("declare record local:x(x); local:x(1) => map:remove('y')", "{\"x\":1}",
        root(func));
    check("declare record local:x(x); local:x(1) => map:remove(<_>y</_>)", "{\"x\":1}",
        root(func));
    check("declare record local:x(x); local:x(1) => map:remove(1)", "{\"x\":1}",
        root(func));

    check("declare record local:x(x, y := ()); local:x(1) => map:remove('x')", "{\"y\":()}",
        type(func, any));
    check("declare record local:x(x, y := ()); local:x(1) => map:remove(<_>x</_>)", "{\"y\":()}",
        type(func, any));
    check("declare record local:x(x, y := ()); local:x(1) => map:remove('y')", "{\"x\":1}",
        type(func, any));
    check("declare record local:x(x, y := ()); local:x(1) => map:remove(<_>y</_>)", "{\"x\":1}",
        type(func, any));
    query("declare record local:x(x, y); local:x(1, 2) => map:remove('x') => map:get('x')", "");
    query("declare record local:x(x, y); local:x(1, 2) => map:remove('x') => map:get('y')", 2);
    check("declare record local:x(x, y := ()); local:x(1) => map:remove('z')", "{\"x\":1,\"y\":()}",
        root(func), type(func, any));
    check("declare record local:x(x, y := ()); local:x(1) => map:remove(1)", "{\"x\":1,\"y\":()}",
        root(func), type(func, any));

    // shapes of maps are narrowed
    check("{ 'x': <x/>, 'y': 2 } => map:remove('x')", "{\"y\":2}",
        type(func, "record(y as xs:integer)"), shape(func, "y"));
    check("{ 'x': <x/>, 'y': 2 } => map:remove('x') => map:get('x')", "", empty());
  }

  /** Type propagation when inserting entries. */
  @Test public void typePut() {
    final Function func = _MAP_PUT;
    final String any = "map(xs:string, item()*)";
    // labeled record types are lower bounds: records of extending types have additional fields
    check("declare record local:x(x); local:x(1) => map:put('x', 2)",
        "{\"x\":2}", type(func, any), empty(ShapeSet.class));
    check("declare record local:x(x); local:x(1) => map:put(<_>x</_>, 2)",
        "{\"x\":2}", type(func, "map(*)"), empty(ShapeSet.class));
    check("declare record local:x(x); local:x(1) => map:put('y', 2)",
        "{\"x\":1,\"y\":2}", type(func, any));
    // the new field is appended, and the record annotation is dropped
    query("declare record local:x(x); local:x(1) => map:put('y', 2) instance of local:x", false);
    check("declare record local:x(x); local:x(1) => map:put(<_>y</_>, 2)",
        "{\"x\":1,\"y\":2}", type(func, "map(*)"));
    check("declare record local:x(x); local:x(1) => map:put(0, 0)",
        "{\"x\":1,0:0}", type(func, "map(*)"));

    query("declare record local:x(x as xs:int); local:x(1) => map:put('x', <x/>)", "{\"x\":<x/>}");
    query("declare record local:x(x, y); local:x(1, 2) => map:put('x', <x/>) => map:get('z')", "");
    query("declare record local:x(x, y := ()); local:x(1) => map:put('y', 2)", "{\"x\":1,\"y\":2}");

    // a mismatching value widens the field type of a shape, the field set is preserved
    check("{ 'x': 1, 'y': <y/> } => map:put('x', <x/>)", "{\"x\":<x/>,\"y\":<y/>}",
        type(ShapeSet.class, "record(x as element(x), y as element(y))"),
        shape(ShapeSet.class, "x, y"));
    check("{ 'x': 1, 'y': <y/> } => map:put('x', <x/>) => map:get('z')", "", empty());
    check("declare record local:x(x, y := ()); local:x(1) => map:put(0, 0)",
        "{\"x\":1,\"y\":(),0:0}", type(func, "map(*)"));

    // inferred shapes are extended as well
    check("{ 'a': 1, 'b': 2 } => map:put('c', <c/>)", "{\"a\":1,\"b\":2,\"c\":<c/>}",
        type(func, "record(a as xs:integer, b as xs:integer, c as element(c))"),
        shape(func, "a, b, c"));
    check("{ 'a': 1, 'b': 2 } => map:put('c', <c/>) => map:size()", 3, root(Itr.class));
    // fields are only added if the maximum shape size is not exceeded
    final StringBuilder sb = new StringBuilder("{");
    for(int f = 1; f <= ShapeType.MAX_GENERATED_SIZE; f++) {
      sb.append(f > 1 ? ", " : " ").append("'f").append(f).append("': ").append(f);
    }
    check(sb + " } => map:put('f0', <f/>)", null, type(func, "map(xs:string, item())"),
        empty(func.className() + "[@shape]"));
  }

  /** Fields of records referenced by name are accessed by position. */
  @Test public void typeRefLookup() {
    // built-in record type, resolved after parsing: the field type is known
    check("declare %basex:inline(0) function local:f($r as fn:random-number-generator-record) "
        + "{ $r?number instance of xs:double, $r?next()?number instance of xs:double }; "
        + "local:f(random-number-generator(1))", "true\ntrue",
        empty(Lookup.class), count(ShapeGet.class, 2), count(Bln.class, 1));
    // recursive record type
    check("declare record local:l(next as local:l?, v as xs:integer); "
        + "declare %basex:inline(0) function local:f($l as local:l) { $l?next?v }; "
        + "local:f(local:l(local:l((), 1), 2))", 1,
        empty(Lookup.class), count(ShapeGet.class, 2));
  }

  /** A field update coerced back to its record type is fused into the {@code but with} operator. */
  @Test public void typePutCoerce() {
    // map:put(R, FIELD, VALUE) coerce as RECORD  ->  R but with map:entry(FIELD, VALUE)
    final String ab = "declare record local:ab(a, b); ";
    // no fusion for labeled types: records of extending types have additional fields
    check(ab + "let $r as local:ab := local:ab(<a/>, 2) "
        + "let $s as local:ab := map:put($r, 'a', 0) return $s",
        "{\"a\":0,\"b\":2}", empty(ButWith.class), empty(ShapeSet.class));
    // the fused result is a record again: strict field access applies
    error("declare record local:coord(x, y);\n"
        + "declare function local:reset($c as local:coord) as local:coord { map:put($c, 'x', 0) }; "
        + "local:reset(local:coord(<x>1</x>, <y>2</y>))?z", RECORDFIELD_X);
    // no fusion when the coercion target is not the record's own (strict) type
    check(ab + "let $r as local:ab := local:ab(<a/>, 2) return map:put($r, 'a', 0)",
        "{\"a\":0,\"b\":2}", empty(ButWith.class));
    // updates of a map that is no record are coerced
    query(ab + "({ 'a': <a/>, 'b': 1 } => map:put('a', 0) => map:put('b', 2) coerce as local:ab)"
        + " instance of local:ab", true);
    // no fusion for simple record types: a matching map is not rebuilt
    check("let $r as record(a, b) := { 'a': <a/>, 'b': 2 } "
        + "let $s as record(a, b) := map:put($r, 'a', 0) return $s",
        "{\"a\":0,\"b\":2}", empty(ButWith.class));
    // a chain of updates unrolls into but with operations, which are folded into the constructor
    check(ab + "let $r as local:ab := local:ab(<a/>, 2) "
        + "let $s as local:ab := $r => map:put('a', 0) => map:put('b', 9) return $s",
        "{\"a\":0,\"b\":9}", empty(ButWith.class), empty(ShapeSet.class));
    error("declare record local:coord(x, y);\n"
        + "declare function local:reset($c as local:coord) as local:coord "
        + "{ $c => map:put('x', 0) => map:put('y', 0) };\n"
        + "local:reset(local:coord(<x>1</x>, 2))?z", RECORDFIELD_X);
  }

  /** Chains of {@code but with} updates. */
  @Test public void butWithChain() {
    // updates of a non-deterministic record are not folded into the constructor
    check("declare record local:c(x, y, z); "
        + "local:c(<x>1</x>, <x>2</x>, 3) but with { 'x': 0 } but with { 'y': 0 }",
        "{\"x\":0,\"y\":0,\"z\":3}", root(ButWith.class), count(ButWith.class, 2));
    check("declare record local:c(x, y); "
        + "local:c(<x>1</x>, <x>2</x>) but with { 'x': 0 } but with { 'y': 0 }",
        "{\"x\":0,\"y\":0}", count(ButWith.class, 2));
    // overlapping keys: use-last holds
    check("declare record local:c(x, y); "
        + "local:c(<x>1</x>, <x>2</x>) but with { 'x': 0 } but with { 'x': 1 }",
        "{\"x\":1,\"y\":<x>2</x>}", count(ButWith.class, 2));
    check("declare record local:c(x, y, z); local:c(<x>1</x>, <x>2</x>, 3) "
        + "but with { 'x': 0 } but with { 'y': 0 } but with { 'x': 9 }",
        "{\"x\":9,\"y\":0,\"z\":3}", count(ButWith.class, 3));
    check("declare record local:c(x, y, z); "
        + "local:c(<x>1</x>, <x>2</x>, 3) but with { 'x': <n/> } but with { 'y': 0 }",
        "{\"x\":<n/>,\"y\":0,\"z\":3}", count(ButWith.class, 2));
    // updates of a deterministic record constructor are folded into it, one by one
    check("declare record local:c(x as xs:integer, y, z);\n"
        + "declare function local:f($c as local:c, $i, $j) as local:c {"
        + " $c => map:put('x', $i) => map:put('y', $j) };\n"
        + "local:f(local:c(1, 2, 3), 4, <y/>)",
        "{\"x\":4,\"y\":<y/>,\"z\":3}", empty(ButWith.class), empty(ShapeSet.class));
    // ... coercion errors are still raised
    error("declare record local:c(x as xs:integer, y, z); "
        + "local:c(1, 2, 3) but with { 'x': string(<_>y</_>) } but with { 'y': 0 }", INVTYPE_X);
    // a record constructor as update
    check("declare record local:c(x, y, z); declare record local:d(x as xs:double); "
        + "local:c(1, 2, 3) but with local:d(<x>4</x>) but with { 'y': <y/> }",
        "{\"x\":4,\"y\":<y/>,\"z\":3}", count(ButWith.class, 2));
    // constant operands are pre-evaluated
    check("declare record local:c(x, y, z); let $r as local:c := { 'x': 1, 'y': 2, 'z': 3 } "
        + "return $r but with { 'z': 0 }",
        "{\"x\":1,\"y\":2,\"z\":0}", empty(ButWith.class), root(XQShapeValueMap.class));
    error("declare record local:c(x, y, z); let $r as local:c := { 'x': 1, 'y': 2, 'z': 3 } "
        + "return $r but with { 'q': 0 }", INVTYPE_X);
    // empty updates are dropped
    check("declare record local:c(x, y); local:c(<x/>, 1) but with { }",
        "{\"x\":<x/>,\"y\":1}", empty(ButWith.class));
    query("declare record local:c(x, y); "
        + "local:c(<x/>, 1) but with map:remove({ 'x': 0 }, string(<_>x</_>))",
        "{\"x\":<x/>,\"y\":1}");
    // the shadowed value is still coerced
    error("declare record local:c(x as xs:integer); "
        + "local:c(1) but with { 'x': 'y' } but with { 'x': 3 }", INVTYPE_X);
  }

  /** An update that supplies every field keeps the operator: the record may have more fields. */
  @Test public void butWithCovered() {
    final String ab = "declare record local:ab(a, b); ", a = "declare record local:a(a); ";
    check(ab + "local:ab(1, 2) but with { 'a': 7, 'b': 8 }",
        "{\"a\":7,\"b\":8}", root(ButWith.class));
    // record(...) but with record(...): every field is overwritten by the right operand
    query("declare record local:rec(a, b); local:rec(1, 2) but with local:rec(4, 5)",
        "{\"a\":4,\"b\":5}");
    check(ab + "local:ab(1, 2) but with { 'a': <c/>, 'b': <d/> }",
        "{\"a\":<c/>,\"b\":<d/>}", root(ButWith.class));
    // field values are coerced: integer arguments, double fields
    query("declare record pt(x as xs:double, y as xs:double);\n"
        + "declare function f($p as pt, $i) as pt { $p but with { 'x': $i, 'y': $i } };\n"
        + "f(pt(0, 0), 3)", "{\"x\":3,\"y\":3}");
    query("declare record pt(x as xs:double, y as xs:double); "
        + "declare record pt3 extends pt(z); "
        + "declare function f($p as pt, $i) as pt { $p but with { 'x': $i, 'y': $i } }; "
        + "f(pt3(0, 0, 0), 3)", "{\"x\":3,\"y\":3,\"z\":0}");
    // coercion still applies on the collapsed path: the integer is promoted to the field type
    query("declare record local:d(a as xs:double); (local:d(1) but with { 'a': 2 })?a", 2);
    // the collapsed result stays a record: an undeclared field in the update still errors
    error(a + "local:a(1) but with { 'a': 2, 'c': 3 }", INVTYPE_X);
    // a partial update does NOT trigger the rewrite: the merge is kept, unmentioned fields survive
    check("declare record local:c(x, y); local:c(<x>1</x>, <y>2</y>) but with { 'x': 0 }",
        "{\"x\":0,\"y\":<y>2</y>}", root(ButWith.class));
    // the left operand must still be a single record
    error(ab + "declare %basex:inline(0) function local:f($n) as local:ab* {"
        + " (1 to $n) ! local:ab(., .) }; local:f(0) but with { 'a': 7, 'b': 8 }", INVTYPE_X);
    error(ab + "declare %basex:inline(0) function local:f($n) as local:ab* {"
        + " (1 to $n) ! local:ab(., .) }; local:f(2) but with { 'a': 7, 'b': 8 }", INVTYPE_X);
    // record(*) has no fields: an update never covers the record
    query("declare record local:ab(a, b); declare %basex:inline(0) function local:f("
        + "$x as record(*)) { $x but with { 'a': 2 } }; local:f(local:ab(1, 3))",
        "{\"a\":2,\"b\":3}");

    inline(true);
    // local:rec(...) is inlined and the whole expression constant-folds to a single record
    check("declare record local:rec(a, b); local:rec(1, 2) but with local:rec(4, 5)",
        "{\"a\":4,\"b\":5}", empty(ButWith.class), root(XQShapeValueMap.class));
  }

  /** Coercions of maps and record updates are rewritten to record constructors. */
  @Test public void constructorRewrites() {
    final String prolog = "declare record xyz(x as xs:double, y as xs:integer, z as xs:string?);\n"
        + "declare variable $i := random:integer(1) + 1;\n";
    final UnaryOperator<String> described = query -> prolog
        + "try { " + query + " } catch * { $err:description }";

    // map constructor coerced to a record type: arguments are reordered, absent fields are empty
    check(prolog + "let $p as xyz := { 'y': $i, 'x': $i } return $p",
        "{\"x\":1,\"y\":1,\"z\":()}", empty(TypeCheck.class), count(ShapeConstructor.class, 1));
    check(prolog + "declare function local:f($x) as xyz { { 'x': $x, 'y': 2 } };\n"
        + "local:f($i)", "{\"x\":1,\"y\":2,\"z\":()}",
        empty(TypeCheck.class), count(ShapeConstructor.class, 1));
    // ... errors of the rewritten coercion still name the field
    query(described.apply("let $p as xyz := { 'x': $i, 'y': string($i) } return $p"),
        "Field \"y\" of xyz: xs:integer expected, xs:string found: \"1\".");
    // ... missing and unknown fields are not rewritten
    query(described.apply("let $p as xyz := { 'x': $i } return $p"),
        "Field \"y\" of xyz missing: { \"x\": 1 }.");
    query(described.apply("let $p as xyz := { 'x': $i, 'y': 2, 'w': 3 } return $p"),
        "Field \"w\" of xyz unknown: { \"x\": 1, \"y\": 2, \"w\": 3 }.");

    // updates of the rewritten record: values are coerced, errors name the field
    final String p = "let $p as xyz := { 'x': $i, 'y': 2 } return $p but with ";
    query(prolog + p + "{ 'x': $i, 'z': string($i) }", "{\"x\":1,\"y\":2,\"z\":\"1\"}");
    query(prolog + "let $p as xyz := { 'x': $i, 'y': 2 } "
        + "return ($p but with { 'x': $i })?x instance of xs:double", true);
    query(described.apply(p + "{ 'y': string($i) }"),
        "Field \"y\" of xyz: xs:integer expected, xs:string found: \"1\".");

    // function values are stored, not invoked: constant records are pre-evaluated
    check("{ 'x': 1, 'f': fn { . } }?x", 1, root(Itr.class));
    check("{ 'x': 1, 'f': fn { . } }?f(2)", 2, empty(ShapeConstructor.class));
  }

  /** Tests for the compact record map implementation. */
  @Test public void recordMap() {
    String map = "{ 'a': 1, 'b': 2 }";
    check(map + " => map:get('a')", 1, root(Itr.class));
    check(map + " => map:get('c')", "", empty());
    check(map + " => map:get(1)", "", empty());
    check(map + " => map:get(<?_ 1?> cast as xs:integer)", "", empty());
    check(map + " => map:put('b', 3)", "{\"a\":1,\"b\":3}", root(XQShapeValueMap.class));
    check(map + " => map:put('b', xs:byte(3))", "{\"a\":1,\"b\":3}", root(XQShapeValueMap.class));
    check(map + " => map:put('b', '3')", "{\"a\":1,\"b\":\"3\"}", root(XQShapeValueMap.class));
    check(map + " => map:put('c', 3)", "{\"a\":1,\"b\":2,\"c\":3}", root(XQShapeValueMap.class));
    check(map + " => map:put(xs:untypedAtomic('c'), 3)", "{\"a\":1,\"b\":2,\"c\":3}",
        root(XQTrieMap.class));
    check(map + " => map:put(3, 3)", "{\"a\":1,\"b\":2,3:3}", root(XQTrieMap.class));
    check("map:entry('a', 1) => map:put('b', 2)", "{\"a\":1,\"b\":2}",
        root(XQShapeValueMap.class));
    // fields are only appended if the maximum shape size is not exceeded
    query("let $m := fold-left(1 to 40, {}, fn($m, $i) { map:put($m, 'f' || $i, $i) }) "
        + "return ($m?f40, count(map:keys($m)))", "40\n40");
    check(map + " => map:remove('b')", "{\"a\":1}", root(XQShapeIntMap.class));
    check(map + " => map:remove(xs:untypedAtomic('b'))", "{\"a\":1}", root(XQShapeIntMap.class));
    check(map + " => map:remove('c')", "{\"a\":1,\"b\":2}", root(XQShapeValueMap.class));
    check(map + " => map:remove(1)", "{\"a\":1,\"b\":2}", root(XQShapeValueMap.class));
    check(map + " => map:remove(<?_ 1?> cast as xs:integer)", "{\"a\":1,\"b\":2}",
        root(XQShapeValueMap.class));

    // a declared record keeps its record type across the inlined representations
    query("declare record local:r(a, b); local:r(1, 2) instance of local:r", true);
    query("declare record local:r(a, b); "
        + "(local:r(1, 2) => map:put('a', 9)) instance of record(*)", false);
    query("declare record local:r(a); local:r(1) instance of local:r", true);
    query("declare record local:r(a, b, c, d, e); local:r(1, 2, 3, 4, 5) instance of local:r",
        true);

    map = "{ 'a': 1, 'b': <?_ 2?> cast as xs:integer }";
    check(map + " => map:get('a')", 1, type(ShapeGet.class, "xs:integer"));
    check(map + " => map:get('c')", "", empty());
    check(map + " => map:get(1)", "", empty());
    check(map + " => map:get(<?_ 1?> cast as xs:integer)", "", empty());
    check(map + " => map:get(<?_ a?>)", 1, type(_MAP_GET, "xs:integer?"));
    check(map + " => map:get(<?_ c?>)", "", type(_MAP_GET, "xs:integer?"));

    map = "for $b in 1 to 6 return { 'a': 1, 'b': $b }";
    check(map + " => map:get('b')", "1\n2\n3\n4\n5\n6", type(DualMap.class, "xs:integer+"));
  }

  /** {@code map:empty} must be structural: a non-singleton empty record is still empty. */
  @Test public void mapEmpty() {
    // constructed empty record: an XQShapeValueMap, not the shared empty map, but still empty
    query("declare record local:e(); "
        + "declare %basex:inline(0) function local:f() as map(*) { local:e() }; "
        + "map:empty(local:f())", true);
    // coerced empty record: same attached type, reached via the coercion path
    query("declare record local:e(); "
        + "declare %basex:inline(0) function local:f($x as local:e) as map(*) { $x }; "
        + "map:empty(local:f({}))", true);
    // a populated record on the same runtime path must report non-empty
    query("declare record local:e(x); "
        + "declare %basex:inline(0) function local:f() as map(*) { local:e(1) }; "
        + "map:empty(local:f())", false);
  }

  /** A record-typed value that is not a compact XQShapeValueMap must still support field access. */
  @Test public void recordFieldAccess() {
    // ShapeGet/ShapeSet index into an XQShapeValueMap by field position; a record-typed plain map
    // (here an XQSingletonMap, kept non-constant so it survives to runtime) must not class-cast
    query("declare function local:f($v) { { 'a': $v }?a }; local:f(1)", 1);   // ShapeGet
    query("map:get({ 'a': (1, 2)[. = 1] }, 'a')", 1);                         // MapGet -> ShapeGet
    query("map:put({ 'a': (1, 2)[. = 1] }, 'a', 5)?a", 5);                    // ShapeSet
    // a two-field record written out of order is materialized as a field-ordered XQShapeValueMap,
    // so positional field access still resolves each field to its own value
    query("declare function local:f($v) { { 'b': $v, 'a': 9 }?a }; local:f(1)", 9);
    query("declare function local:f($v) { { 'b': $v, 'a': 9 }?b }; local:f(1)", 1);
  }

  /**
   * Materialized records with field initializers share their standalone type.
   * @throws QueryException query exception
   */
  @Test public void standaloneType() throws QueryException {
    try(QueryProcessor qp = new QueryProcessor(
        "declare record local:r(a, b := 1); (local:r(1), local:r(2))", context)) {
      final Value value = qp.value();
      final Value r1 = value.itemAt(0).materialize(data -> false, false, null, qp.qc);
      final Value r2 = value.itemAt(1).materialize(data -> false, false, null, qp.qc);
      assertNotSame(value.itemAt(0).type, r1.type);
      assertSame(r1.type, r2.type);
    }
  }

  /**
   * Records with fixed fields share the values of these fields.
   * @throws QueryException query exception
   */
  @Test public void sharedFixed() throws QueryException {
    final String prolog = "declare record local:r(a as xs:integer, "
        + "%fixed f := fn($r) { $r?a }, %fixed g := fn($r) { -$r?a }, "
        + "%fixed h as fn(local:r) as xs:integer := fn($r) { $r?a }); ";
    final String[] queries = {
      "(local:r(1), local:r(2))",
      "let $r := local:r(1) return ($r, $r but with { 'a': 2 })",
      "let $r := local:r(1) return ($r, map:put($r, 'a', 2))",
      "(local:r(1), { 'a': 2 } coerce as local:r)",
      "let $r := local:r(1) return ($r, fold-left(1 to 100, $r, "
          + "fn($s, $i) { $s but with { 'a': $i } }))",
      "let $r := local:r(1) return ($r, fold-left(1 to 100, $r, "
          + "fn($s, $i) { map:put($s, 'a', $i) }))"
    };
    for(final String query : queries) {
      try(QueryProcessor qp = new QueryProcessor(prolog + query, context)) {
        final Value value = qp.value();
        final XQMap r1 = (XQMap) value.itemAt(0), r2 = (XQMap) value.itemAt(1);
        for(int f = 1; f <= 3; f++) assertSame(r1.valueAt(f), r2.valueAt(f), query);
      }
    }
    query(prolog + "let $r := local:r(3) return $r?f($r) + $r?g($r)", 0);
    query(prolog + "(local:r(3) but with { 'a': 4 }) => map:keys()", "a\nf\ng\nh");
    query(prolog + "let $r := map:put(local:r(3), 'a', 5) return $r?f($r)", 5);
    query(prolog + "map:put(local:r(3), 'f', 0)?f", 0);
    query(prolog + "map:remove(local:r(3), 'f') => map:keys()", "a\ng\nh");
  }

  /** Coercion of records. */
  @Test public void coercion() {
    // empty record: only the empty map; any field is rejected
    query("let $m as record() := {} return $m", "{}");
    error("let $m as record() := { 'a': 1 } return $m", INVTYPE_X);
    error("let $m as record() := { 0: 2 } return $m", INVTYPE_X);

    // single field: extra fields are rejected
    query("let $m as record(a) := { 'a': 1 } return $m", "{\"a\":1}");
    error("let $m as record(a) := { 'a': 1, 'b': 2 } return $m", INVTYPE_X);
    error("let $m as record(a) := { 'a': 1, 0: 2 } return $m", INVTYPE_X);
    error("let $m as record(b) := { 'a': 1, 'b': 2 } return $m", INVTYPE_X);
    query("let $m as record(a) := map { xs:untypedAtomic('a'): 1 } return $m", "{\"a\":1}");

    // missing field (untyped, so item()*) becomes the empty sequence
    query("let $m as record(a) := {} return $m", "{\"a\":()}");
    query("let $m as record(a, b) := { 'a': 1 } return $m", "{\"a\":1,\"b\":()}");
    query("let $m as record(b, a) := { 'a': 1 } return $m", "{\"a\":1,\"b\":()}");

    // entries keep their order
    query("let $m as record(a, b) := { 'a': 1, 'b': 2 } return $m", "{\"a\":1,\"b\":2}");
    query("let $m as record(a, b) := { 'b': 2, 'a': 1 } return $m", "{\"b\":2,\"a\":1}");
    query("let $m as record(b, a) := { xs:untypedAtomic('a'): 1, 'b': 2 } return $m",
        "{\"a\":1,\"b\":2}");

    // extra field is rejected even when reordering occurs
    error("let $m as record(b, a) := { 'a': 1, 'x': 9, 'b': 2 } return $m", INVTYPE_X);

    // function-argument coercion rejects extra fields
    error("fn($r as record(a)) { $r } ({ 'a': 1, 'b': 2 })", INVTYPE_X);

    // missing field whose type does not admit the empty sequence is an error
    error("let $m as record(a as xs:integer) := {} return $m", INVTYPE_X);
    error("let $m as record(a, b as xs:integer) := { 'a': 1 } return $m", INVTYPE_X);

    // a record of a subtype is annotated with the required type, whether inlined or not
    final String prolog = "declare record local:A(a as xs:integer); "
        + "declare record local:B(a as xs:decimal); ";
    for(final String inline : new String[] { "", "%basex:inline(0) " }) {
      query(prolog + "declare " + inline + "function local:f($r as local:B) { "
          + "$r instance of local:A }; local:f(local:A(1))", false);
    }
    query(prolog + "let $r as local:B := local:A(1) return $r instance of local:A", false);
    query(prolog + "let $a as array(local:B) := [ local:A(1) ] "
        + "return $a instance of array(local:A)", false);
    query(prolog + "let $r as local:A := local:A(1) return $r instance of local:A", true);
  }

  /** Labeled and simple record types. */
  @Test public void labeled() {
    final String prolog = "declare record local:P(x, y); "
        + "declare record local:Q(x, y); "
        + "declare type local:S as record(x, y); ";

    // a labeled record type is matched by its own instances
    query(prolog + "local:P(1, 2) instance of local:P", true);
    query(prolog + "local:P(1, 2) instance of local:Q", false);
    query(prolog + "let $s as local:S := { 'x': 1, 'y': 2 } return $s instance of local:P", false);
    query(prolog + "typeswitch(local:P(1, 2)) case local:Q return 'Q' case local:P return 'P' "
        + "default return ()", "P");
    // ...and is a subtype of simple record types with the same fields
    query(prolog + "local:P(1, 2) instance of local:S", true);
    query(prolog + "local:P(1, 2) instance of record(x, y)", true);
    query(prolog + "local:P(1, 2) instance of record(x, y, z as item()?)", false);
    // coercion re-annotates the record
    query(prolog + "fn($q as local:Q) { $q instance of local:Q }(local:P(1, 2))", true);
    // fn:type-of reports the label
    query(prolog + "local:P(1, 2) => type-of()",
        "Q{http://www.w3.org/2005/xquery-local-functions}P");
    query(prolog + "(local:P(1, 2), { 'x': 1, 'y': 2 }) => type-of()",
        "(Q{http://www.w3.org/2005/xquery-local-functions}P|map(*))+");
    query("parse-uri('x:y') => type-of()",
        "Q{http://www.w3.org/2005/xpath-functions}uri-structure-record");
    // the type is identified by its declaration: records of other queries must be coerced
    query(prolog + _STORE_PUT.args("record", " local:P(1, 2)"));
    query(prolog + _STORE_GET.args("record") + " instance of local:P", false);
    query(prolog + "(" + _STORE_GET.args("record") + " coerce as local:P) instance of local:P",
        true);
    query(prolog + _STORE_GET.args("record") + " instance of local:Q", false);
    query(_STORE_CLEAR.args());

    // simple record types are matched by the entries of a record
    query("let $r as record(x as xs:decimal) := { 'x': 1 } "
        + "return $r instance of record(x as xs:integer)", true);
    query("let $r as record(x as xs:decimal) := { 'x': 1.5 } "
        + "return $r instance of record(x as xs:integer)", false);
  }

  /** Records whose type declares the same fields in another order. */
  @Test public void fieldOrder() {
    final String prolog = "declare record local:AB(a as xs:integer, b as xs:integer); "
        + "declare type local:BA as record(b as xs:integer, a as xs:integer); "
        + "declare record local:N(r as local:AB); "
        + "declare type local:M as record(r as local:BA); "
        + "declare %basex:inline(0) function local:ab() as local:AB { local:AB(1, 2) }; "
        + "declare %basex:inline(0) function local:item() as item() { local:ab() }; ";

    // the record matches both types
    query(prolog + "local:ab() instance of local:BA", true);
    query(prolog + "local:item() instance of local:BA", true);
    query(prolog + "[ local:item() ] instance of array(local:BA)", true);
    query(prolog + "local:N(local:item()) instance of local:M", true);

    // the record matches the simple record type: coercion keeps it unchanged
    for(final String input : new String[] { "local:ab()", "local:item()" }) {
      query(prolog + "declare function local:f($r as local:BA) { $r?a }; "
          + "local:f(" + input + ")", 1);
      query(prolog + "declare %basex:inline(0) function local:f($r as local:BA) { $r?a }; "
          + "local:f(" + input + ")", 1);
      query(prolog + "declare %basex:inline(0) function local:f($r as local:BA) { map:keys($r) }; "
          + "local:f(" + input + ")", "a\nb");
      query(prolog + "declare %basex:inline(0) function local:f() as local:BA { " + input + " }; "
          + "map:keys(local:f())", "a\nb");
      query(prolog + "let $r as local:BA := " + input + " return ($r?a, map:keys($r))", "1\na\nb");
      query(prolog + "let $a as array(local:BA) := [ " + input + " ] return $a(1)?a", 1);
      query(prolog + "let $m as map(*) := { 'x': " + input + " } "
          + "let $c as map(xs:string, local:BA) := $m return $c?x?a", 1);
      query(prolog + "let $n as local:M := local:N(" + input + ") return $n?r?a", 1);
    }

    // no coercion: lookups must not rely on the field order of the checked type
    query(prolog + "(local:item() treat as local:BA)?a", 1);
    query(prolog + "(local:ab() treat as local:BA)?a", 1);
    query(prolog + "typeswitch(local:item()) case $r as local:BA return $r?a default return 0", 1);
    query(prolog + "typeswitch(local:ab()) case $r as local:BA return $r?a default return 0", 1);
    query(prolog + "(local:item()[. instance of local:BA])?a", 1);
    final String items = "(local:item(), 'x')";
    query(prolog + items + "[. instance of local:BA]?a", 1);
    query(prolog + "for $r in " + items + " where $r instance of local:BA return $r?a", 1);
    query(prolog + "for $i in " + items + " return typeswitch($i) "
        + "case $r as local:BA return $r?a default return ()", 1);
    query(prolog + "([ local:item() ], 'x')[. instance of array(local:BA)] ! .(1)?a", 1);
    query(prolog + "array:of-members(jtree([ local:item(), 'x' ])/jnode(*, local:BA))(1)?a", 1);
    query(prolog + "count(jtree([ local:item() ])/jnode(*, local:AB)/self::jnode(*, local:BA))", 1);
    query(prolog + "let $t := jtree([ local:item() ]) "
        + "return count($t/jnode(*, local:AB) intersect $t/jnode(*, local:BA))", 1);
    // steps with record tests are not merged into a test that accepts plain maps
    query(prolog + "count(jtree([ map:merge({ 'a': 1, 'b': local:item()?b }) ])"
        + "/jnode(*, local:AB)/self::jnode(*, local:BA))", 0);

    // shapes with another field order: positional field access falls back to key lookups
    final String mixed = "declare %basex:inline(0) function local:m($x) { "
        + "if($x) then { 'a': 1, 'b': 2 } else { 'b': 3, 'a': 4 } }; ";
    query(mixed + "(true(), false()) ! local:m(.)?a", "1\n4");
    query(mixed + "(true(), false()) ! map:get(local:m(.), 'b')", "2\n3");
    query(mixed + "(true(), false()) ! map:keys(map:put(local:m(.), 'a', 9))", "a\nb\nb\na");
    query(mixed + "(true(), false()) ! map:put(local:m(.), 'a', 9)?a", "9\n9");
    // inferred shapes in the input of record filters
    query(prolog + "declare %basex:inline(0) function local:r($x) { "
        + "if($x) then local:ab() else { 'a': 5, 'b': 6 } }; "
        + "count(local:r(true())[. instance of local:AB]), "
        + "count(local:r(true())[. instance of local:BA])", "1\n1");

    // nested record types are compared irrespective of the field order
    query(prolog + "declare record local:NA(r as array(local:AB)); "
        + "declare type local:MA as record(r as array(local:BA)); "
        + "let $n := local:NA([ local:item() ]) "
        + "return ($n instance of local:MA, (let $m as local:MA := $n return $m?r(1)?a))",
        "true\n1");

    // the parameters of a function are coerced when it is called
    final String func = "declare %basex:inline(0) function local:f() as item() { "
        + "fn($r as local:AB) { $r?a } }; ";
    // a simple record type is no subtype of a labeled one
    query(prolog + func + "local:f() instance of fn(local:BA) as item()*", false);
    query(prolog + func + "let $f as fn(local:BA) as item()* := local:f() "
        + "return $f(({ 'b': 2, 'a': 1 } coerce as local:BA))", 1);
    // the result of a function is coerced if the function is coerced
    final String result = "declare %basex:inline(0) function local:g() as item() { "
        + "fn() as local:AB { local:ab() } }; ";
    // a labeled record type is no subtype of a simple one (extending types have additional fields)
    query(prolog + result + "local:g() instance of fn() as local:BA", false);
    query(prolog + result + "let $g as fn() as local:BA := local:g() "
        + "return ($g()?a, map:keys($g()))", "1\na\nb");
    query(prolog + "for $i in 1 to 2 "
        + "return (if($i = 1) then local:ab() else "
        + "({ 'b': 2, 'a': 1 } coerce as local:BA))?a", "1\n1");

    // instance checks must not skip subsequent coercions
    final String d = "declare type local:D as record(a as xs:decimal, b as xs:decimal); "
        + "declare %basex:inline(0) function local:d() { let $d as local:D := { 'a': 1, 'b': 2 } "
        + "return $d }; ";
    query(prolog + d + "declare %basex:inline(0) function local:f($r as local:BA*) { "
        + "$r ! string-join(map:keys(.)) }; "
        + "let $s := (local:d(), local:ab()) "
        + "return ($s instance of local:BA+, local:f($s))", "true\nab\nab");
    query(prolog + d + "declare %basex:inline(0) function local:f($a as array(local:BA)) { "
        + "string-join(map:keys($a(2))) }; "
        + "let $a := [ local:d(), local:ab() ] "
        + "return ($a instance of array(local:BA), local:f($a))", "true\nab");
    query(prolog + d + "declare %basex:inline(0) "
        + "function local:f($m as map(xs:string, local:BA)) { "
        + "string-join(map:keys($m?y)) }; "
        + "let $m := { 'x': local:d(), 'y': local:ab() } "
        + "return ($m instance of map(xs:string, local:BA), local:f($m))", "true\nab");
    // union of record types with different field orders
    final String any = "declare %basex:inline(0) function local:any($x) { $x }; ";
    query(prolog + "let $r as local:BA* := (local:AB(1, 2), "
        + "({ 'b': 2, 'a': 1 } coerce as local:BA)) "
        + "return $r ! string-join(map:keys(.))", "ab\nba");
    query(prolog + any
        + "let $r as local:BA* := local:any((({ 'b': 2, 'a': 1 } coerce as local:BA), "
        + "local:ab())) return $r ! string-join(map:keys(.))", "ba\nab");
    query(prolog + any
        + "declare %basex:inline(0) function local:f($a as array(local:BA)*) { "
        + "$a ! string-join(map:keys(.(1))) }; "
        + "local:f(local:any(([ { 'b': 2, 'a': 1 } coerce as local:BA ], [ local:ab() ])))",
        "ba\nab");
    query(prolog + any
        + "declare %basex:inline(0) function local:f($m as map(xs:string, local:BA)*) { "
        + "$m ! string-join(map:keys(?x)) }; "
        + "local:f(local:any((map:build(1, fn { 'x' }, fn { { 'b': 2, 'a': 1 } "
        + "coerce as local:BA }), "
        + "map:build(1, fn { 'x' }, fn { local:ab() }))))", "ba\nab");
  }

  /** Coercion to choice types: first matching alternative. */
  @Test public void choiceCoercion() {
    final String prolog = "declare record local:AB(a as xs:integer, b as xs:integer); "
        + "declare type local:BA as record(b as xs:integer, a as xs:integer); "
        + "declare %basex:inline(0) function local:any($x) { $x }; ";
    query(prolog + "let $r as (local:BA | xs:string)* := local:any((local:AB(1, 2), "
        + "local:AB(3, 4))) return $r ! string-join(map:keys(.))", "ab\nab");
    query(prolog + "let $r as (map(*) | local:BA)* := local:any((local:AB(1, 2), "
        + "local:AB(3, 4))) return $r ! string-join(map:keys(.))", "ab\nab");
    query(prolog + "let $f as (fn(xs:integer) as item()* | xs:string)* := "
        + "local:any((fn($x) { $x }, fn($x) { $x })) "
        + "return $f ! (try { .('x') } catch * { 'coerced' })", "coerced\ncoerced");
    query(prolog + "let $v as (xs:decimal | xs:string)* := local:any((1, 2)) "
        + "return $v ! (. instance of xs:integer)", "true\ntrue");
  }

  /** Records whose type lacks fields that admit the empty sequence. */
  @Test public void missingFields() {
    final String prolog = "declare record local:A(a as xs:integer); "
        + "declare record local:AC(a as xs:integer, c as xs:integer?); "
        + "declare record local:CA(c as xs:integer?, a as xs:integer); "
        + "declare record local:AD(a as xs:integer, d as xs:integer); "
        + "declare %basex:inline(0) function local:a() as item() { local:A(1) }; ";

    // the record does not match types with additional fields
    query(prolog + "local:a() instance of local:AC", false);
    query(prolog + "local:a() instance of local:CA", false);
    query(prolog + "local:a() instance of local:AD", false);
    query(prolog + "local:A(1) instance of local:AC", false);
    query(prolog + "local:A(1) instance of record(a as xs:integer, c)", false);
    query(prolog + "local:A(1) instance of record(c)", false);
    error(prolog + "(local:a() treat as local:AC)?a", NOTREAT_X_X_X);
    query(prolog + "typeswitch(local:a()) case $r as local:CA return $r?a default return 0", 0);

    // coercion adds the missing fields
    query(prolog + "let $r as local:AC := local:a() return ($r?c, map:keys($r))", "a\nc");
    query(prolog + "let $r as local:CA := local:A(1) return ($r?a, map:keys($r))", "1\nc\na");
    error(prolog + "let $r as local:AD := local:a() return $r", INVTYPE_X);
  }

  /** Equality of map/record constructors. */
  @Test public void equal() {
    // empty record
    String constr = "{}";
    check("(" + constr + ", " + constr + ")", "{}\n{}", exists(SingletonSeq.class));
    // a labeled record differs from a map with the same entries
    query("declare record local:e(); declare %basex:inline(0) function local:f($x) {"
        + " $x instance of local:e }; local:f({}), local:f(local:e())", "false\ntrue");
    query("declare record local:a(a); declare record local:b(a); "
        + "declare %basex:inline(0) function local:f($x) { $x instance of local:a };"
        + " local:f(local:a(1)), local:f(local:b(1))", "true\nfalse");

    // single-entry record (compile-time evaluation)
    constr = "{ 'AA': 0 }";
    check("(" + constr + ", " + constr + ")?AA", "0\n0", exists(SingletonSeq.class));
    // small record (compile-time evaluation)
    constr = "{ 'AA': 0, 'AB': 1 }";
    check("(" + constr + ", " + constr + ")?AA", "0\n0", exists(SingletonSeq.class));
    check("(" + constr + ", { 'AA': 0, 'AB': 2 })?AA", "0\n0", empty(SingletonSeq.class));
    // big record (compile-time evaluation)
    constr =
        "{ 'AA': 0, 'AB': 0, 'AC': 0, 'AD': 0, 'AE': 0, 'AF': 0, 'AG': 0, 'AH': 0, 'AI': 0, "
        + "'AJ': 0, 'AK': 0, 'AL': 0, 'AM': 0, 'AN': 0, 'AO': 0, 'AP': 0, 'AQ': 0, 'AR': 0, "
        + "'AS': 0, 'AT': 0, 'AU': 0, 'AV': 0, 'AW': 0, 'AX': 0, 'AY': 0, 'AZ': 0 }";
    check("(" + constr + ", " + constr + ")?AA", "0\n0", exists(SingletonSeq.class));
    // map (compile-time evaluation)
    constr =
        "{ 'AA': 0, 'AB': 0, 'AC': 0, 'AD': 0, 'AE': 0, 'AF': 0, 'AG': 0, 'AH': 0, 'AI': 0, "
        + "'AJ': 0, 'AK': 0, 'AL': 0, 'AM': 0, 'AN': 0, 'AO': 0, 'AP': 0, 'AQ': 0, 'AR': 0, "
        + "'AS': 0, 'AT': 0, 'AU': 0, 'AV': 0, 'AW': 0, 'AX': 0, 'AY': 0, 'AZ': 0, "
        + "'BA': 0, 'BB': 0, 'BC': 0, 'BD': 0, 'BE': 0, 'BF': 0, 'BG': 0 }";
    check("(" + constr + ", " + constr + ")?AA", "0\n0", exists(SingletonSeq.class));

    // single-entry record (runtime evaluation)
    constr = "{ 'AA': <a/> }";
    check("(" + constr + ", " + constr + ")?AA", "<a/>\n<a/>", exists(REPLICATE));
    // small record (runtime evaluation)
    constr = "{ 'AA': 0, 'AB': <a/> }";
    check("(" + constr + ", " + constr + ")?AA", "0\n0", exists(REPLICATE));
    check("(" + constr + ", { 'AA': 0, 'AB': <b/> })?AA", "0\n0", empty(REPLICATE));
    // big record (runtime evaluation)
    constr =
        "{ 'AA': 0, 'AB': 0, 'AC': 0, 'AD': 0, 'AE': 0, 'AF': 0, 'AG': 0, 'AH': 0, 'AI': 0, "
        + "'AJ': 0, 'AK': 0, 'AL': 0, 'AM': 0, 'AN': 0, 'AO': 0, 'AP': 0, 'AQ': 0, 'AR': 0, "
        + "'AS': 0, 'AT': 0, 'AU': 0, 'AV': 0, 'AW': 0, 'AX': 0, 'AY': 0, 'AZ': <a/> }";
    check("(" + constr + ", " + constr + ")?AA", "0\n0", exists(REPLICATE));
    // map (runtime evaluation)
    constr =
        "{ 'AA': 0, 'AB': 0, 'AC': 0, 'AD': 0, 'AE': 0, 'AF': 0, 'AG': 0, 'AH': 0, 'AI': 0, "
        + "'AJ': 0, 'AK': 0, 'AL': 0, 'AM': 0, 'AN': 0, 'AO': 0, 'AP': 0, 'AQ': 0, 'AR': 0, "
        + "'AS': 0, 'AT': 0, 'AU': 0, 'AV': 0, 'AW': 0, 'AX': 0, 'AY': 0, 'AZ': 0, "
        + "'BA': 0, 'BB': 0, 'BC': 0, 'BD': 0, 'BE': 0, 'BF': 0, 'BG': <a/> }";
    check("(" + constr + ", " + constr + ")?AA", "0\n0", exists(REPLICATE));

    // labeled record (runtime evaluation)
    check("declare record local:r(AA, AB); (local:r(0, <a/>), local:r(0, <a/>))?AA",
        "0\n0", exists(REPLICATE));
  }

  /** Checks that no built-in record type has a constructor function. */
  @Test public void builtInRecordsHaveNoConstructors() {
    for(final Records record : Records.values()) {
      assertFalse(Functions.BUILT_IN.contains(record.get().name()),
          "Constructor function for " + record);
    }
    error("fn:division-record(1, 2)", WHICHFUNC_X);
    error("fn:division-record#2", WHICHFUNC_X);
  }

  /** Fixed fields, initializers in coercions, constructor annotation. */
  @Test public void fixedFields() {
    final String prolog = "declare record local:r(a as xs:integer, b := 1 + 2, "
        + "%fixed c as fn(local:r) as xs:integer := fn($r) { $r?a * 10 }); ";
    query(prolog + "let $r := local:r(1, 2) return $r?c($r)", 10);
    query(prolog + "local:r#2 => function-arity()", 2);
    query(prolog + "({ 'a': 2 } coerce as local:r)?b", 3);
    query(prolog + "let $r := { 'a': 3 } coerce as local:r return $r?c($r)", 30);
    query(prolog + "(local:r(1) but with { 'a': 5 })?a", 5);
    error(prolog + "{ 'a': 1, 'c': 0 } coerce as local:r", INVTYPE_X);
    error(prolog + "local:r(1) but with { 'c': 0 }", INVTYPE_X);
    error(prolog + "local:r(1, 2, 3)", INVNARGS_X_X);

    // initializers are evaluated once, without focus
    query("declare record local:s(a := random-number-generator()?number); "
        + "local:s()?a = local:s()?a", true);
    error("declare record local:s(a := .); 1 ! local:s()", NOCTX_X);
    error("declare record local:s(a := local:s()); local:s()", CIRCVAR_X);
    // initializers must not be updating, even if the main expression is
    error("declare record local:s(a := delete node <a/>); local:s()", UPNOT_X);
    error("declare record local:s(a := delete node <a/>); delete node <b/>", UPNOT_X);

    // errors of initializers are not swallowed by the coercion to choice item types
    final String init = "declare record local:t(a as xs:integer, b := error()); ";
    error(init + "{ 'a': 1 } coerce as (local:t | xs:string)", FUNERR1);
    error(init + "{ 'o': { 'a': 1 } } coerce as (record(o as local:t) | xs:string)", FUNERR1);
    error("declare function local:x() as item() { 'x' };"
        + "declare record local:t(a as xs:integer, b as xs:integer := local:x()); "
        + "{ 'o': { 'a': 1 } } coerce as (record(o as local:t) | record(o, p))", INVTYPE_X);
    query("<a>x</a> coerce as (xs:integer | xs:string)", "x");

    // syntax
    error("declare record local:s(%fixed a); 1", WRONGCHAR_X_X);
    query("declare record local:s(% fixed a := 1); local:s()?a", 1);
    query("declare record local:s(%(::)fixed a := 1); local:s()?a", 1);
    error("declare record local:s(%fixeda := 1); 1", WRONGCHAR_X_X);
    error("declare record local:s(%static a := 1); 1", WRONGCHAR_X_X);
    query("declare record local:s(%fixed(::)fixed := 1); local:s()?fixed", 1);
    query("declare record local:s(a := 1, b); local:s(b := 2)", "{\"a\":1,\"b\":2}");
    query("declare record local:s(%fixed a := 1, b := 2, c); local:s(c := 3)",
        "{\"a\":1,\"b\":2,\"c\":3}");
    // fixed fields are not parameters: required fields may follow
    query("declare record local:s(%fixed a := 1, b); local:s(2)", "{\"a\":1,\"b\":2}");
    query("declare record local:s(%fixed a := 1); "
        + "declare record local:t extends local:s(%fixed a := 2, b); local:t(3)",
        "{\"a\":2,\"b\":3}");
    error("declare record local:s('a'); 1", NONCNAME_X);
    error("declare record local:s(1); 1", NONCNAME_X);
    error("declare type local:s as record(a); local:s(1)", WHICHFUNC_X);
  }

  /** Integrity constraints. */
  @Test public void integrityConstraints() {
    final String r = "declare record local:r(x as xs:integer, y as xs:integer) where ?x le ?y; ";
    query(r + "local:r(1, 2)?y", 2);
    error(r + "local:r(2, 1)", RECORDCONSTRAINT_X_X);

    // coercion, cast
    query(r + "({ 'x': 1, 'y': 1 } coerce as local:r)?x", 1);
    error(r + "{ 'x': 2, 'y': 1 } coerce as local:r", RECORDCONSTRAINT_X_X);
    error(r + "declare function local:f($r as local:r) { $r }; local:f({ 'x': 2, 'y': 1 })",
        RECORDCONSTRAINT_X_X);
    error(r + "let $r as local:r := map:put(local:r(1, 1), 'x', 2) return $r",
        RECORDCONSTRAINT_X_X);
    query(r + "({ 'x': 1, 'y': 2, 'z': 3 } cast as local:r)?y", 2);
    error(r + "{ 'x': 2, 'y': 1 } cast as local:r", RECORDCONSTRAINT_X_X);
    query(r + "{ 'x': 2, 'y': 1 } castable as local:r", false);
    query(r + "{ 'x': 1, 'y': 2 } castable as local:r", true);

    // but with: each result must satisfy the constraint
    query(r + "(local:r(1, 1) but with { 'x': 2, 'y': 2 })?x", 2);
    error(r + "local:r(1, 1) but with { 'x': 2 } but with { 'y': 2 }", RECORDCONSTRAINT_X_X);
    error(r + "for $x in 1 to 2 return local:r(1, 1) but with { 'x': $x }",
        RECORDCONSTRAINT_X_X);
    // map:put: only the final result is coerced
    query(r + "declare function local:f($r as local:r) as local:r { "
        + "$r => map:put('x', 2) => map:put('y', 2) }; local:f(local:r(1, 1))?x", 2);

    // effective boolean value; errors are passed on
    query("declare record local:s(a) where ?a; local:s('x')?a", "x");
    error("declare record local:s(a) where ?a; local:s(())", RECORDCONSTRAINT_X_X);
    error("declare record local:s(a) where error(); local:s(1)", FUNERR1);
    // constraints must not be updating, even if they are not evaluated
    final String upd = "declare record local:s(a) where delete node <a/>; ";
    error(upd + "local:s(1)?a", UPNOT_X);
    error(upd + "1", UPNOT_X);
    error(upd + "delete node <b/>", UPNOT_X);
    error("declare record local:s(a) where local:d(); declare %updating function local:d() { "
        + "delete node <a/> }; 1", UPNOT_X);
    query("declare record local:s(a) where exists(fn() { delete node <a/> }); local:s(1)?a", 1);

    // the focus is the unlabeled candidate: coercing it to the record type recurses (qtspecs#3144)
    final String s = "declare record local:s(a as xs:integer*) where local:size(.) le 2; "
        + "declare function local:size($s as local:s) { count($s?a) }; ";
    error(s + "local:s((1, 2))?a", BASEX_OVERFLOW);
    error(s + "local:s((1, 2, 3))", BASEX_OVERFLOW);
    final String m = "declare record local:m(a as xs:integer*, "
        + "%fixed size := fn($m as local:m) { count($m?a) }) where . =?> size() le 2; ";
    // the unlabeled candidate supplies a fixed field: type error
    error(m + "local:m((1, 2)) =?> size()", INVTYPE_X);
    error(m + "local:m((1, 2, 3))", INVTYPE_X);

    // global variables
    query("declare variable $max := 2; declare record local:s(a) where ?a le $max; "
        + "local:s(2)?a", 2);
    error("declare variable $v := local:s(1); declare record local:s(a) where $v; $v",
        CIRCVAR_X);

    // syntax
    error("declare record local:s(a) where; 1", NOEXPR);
    error("declare record local:s(a) where ?a, ?a; 1", WRONGCHAR_X_X);
  }

  /**
   * Records of different declarations have different types.
   * @throws IOException I/O exception
   */
  @Test public void identity() throws IOException {
    final String r = "declare record r(x, y := 1); ";
    query(r + _XQUERY_EVAL.args("declare record r(x, y := 2); r(1)") + " instance of r", false);
    query(r + _XQUERY_EVAL.args("declare record r(y, x); r(1, 2)") + " instance of r", false);
    query(r + _XQUERY_EVAL.args("declare record r(x, y := 1); r(1)") + " instance of r", false);
    query(r + _XQUERY_EVAL.args("declare variable $v external; $v", " { 'v': r(1) }")
        + " instance of r", true);
    // coercion relabels records of other declarations
    query(r + "declare function f($r as r) { $r }; f("
        + _XQUERY_EVAL.args("declare record r(x, y := 2); r(1)") + ")", "{\"x\":1,\"y\":2}");
    error(r + _XQUERY_EVAL.args("declare record r(x, y := 2); r(1)") + " treat as r",
        NOTREAT_X_X_X);

    // records of a library module with a location are identified by its path
    final IOFile lib = new IOFile(sandbox(), "identity.xqm");
    lib.write("module namespace l = 'l'; declare record l:p(x); "
        + "declare record l:list(next as l:list?);");
    final String imp = "import module namespace l = 'l' at '" + lib.path() + "'; ";
    query(imp + _XQUERY_EVAL.args(imp + "l:p(1)") + " instance of l:p", true);
    query(imp + LOAD_XQUERY_MODULE.args("l", " { 'location-hints': '" + lib.path() + "' }")
        + "?functions?(xs:QName('l:p'))?1(1) instance of l:p", true);
    // recursive ShapeType.instanceOf: same declaration, parsed by different queries
    query(imp + _XQUERY_EVAL.args(imp + "l:list(l:list(()))") + " instance of l:list", true);

    // inline modules: records with the same name and path are still different
    final String mod = "module namespace x = \"x\"; declare %private record x:p(a); "
        + "declare function x:make() { x:p(0) }; "
        + "declare function x:is($r) { $r instance of x:p };";
    query("let $load := fn() { "
        + LOAD_XQUERY_MODULE.args("x", " { 'content': '" + mod + "' }") + "?functions } "
        + "let $a := $load(), $b := $load() "
        + "let $is := $a?(QName('x', 'is'))?1, $make := fn($m) { $m?(QName('x', 'make'))?0() } "
        + "return ($is($make($b)), $is($make($a)))", "false\ntrue");
  }

  /** Derived record types. */
  @Test public void extension() {
    final String prolog = "declare record local:p(x as xs:integer, y as xs:integer := 0); "
        + "declare record local:q extends local:p(z as xs:string := 'z'); "
        + "declare function local:f($p as local:p) { $p }; ";

    // constructor, subtyping
    query(prolog + "local:q(1)", "{\"x\":1,\"y\":0,\"z\":\"z\"}");
    query(prolog + "local:q(1, 2, 'a')", "{\"x\":1,\"y\":2,\"z\":\"a\"}");
    query(prolog + "local:q(1) instance of local:q", true);
    query(prolog + "local:q(1) instance of local:p", true);
    query(prolog + "local:q(1) instance of record(*)", true);
    query(prolog + "local:p(1) instance of local:q", false);
    query(prolog + "local:q(1) instance of record(x, y)", false);
    query(prolog + "local:q(1) instance of record(x, y, z)", true);
    query(prolog + "local:p(1) instance of record(x, y)", true);
    query(prolog + "local:f#1 instance of fn(local:q) as item()*", false);
    query(prolog + "local:f#1 instance of fn(local:p) as item()*", true);
    query(prolog + "fn() as local:q { local:q(1) } instance of fn() as local:p", true);
    query(prolog + "fn($q as local:q) { } instance of fn(local:p) as item()*", false);

    // records keep their label
    query(prolog + "local:f(local:q(1)) instance of local:q", true);
    query(prolog + "let $p as local:p := local:q(1) return $p?z", "z");
    query(prolog + "(local:q(1) but with { 'x': 2 }) instance of local:q", true);
    query(prolog + "local:f(local:q(1)) but with { 'x': 5, 'y': 6 }",
        "{\"x\":5,\"y\":6,\"z\":\"z\"}");
    query(prolog + "(if(random-number-generator()?number < 2) then local:q(1) else local:p(1))"
        + " instance of local:q", true);

    // labeled types are lower bounds: subtype records may have more fields
    query(prolog + "local:f(local:q(1))?z", "z");
    error(prolog + "local:f(local:p(1))?z", RECORDFIELD_X);
    query(prolog + "map:size(local:f(local:q(1)))", 3);
    query(prolog + "map:get(local:f(local:q(1)), 'z')", "z");
    query(prolog + "map:contains(local:f(local:q(1)), 'z')", true);
    query(prolog + "map:contains(local:f(local:p(1)), 'z')", false);
    query(prolog + "map:size(map:merge(local:f(local:q(1))))", 3);
    query(prolog + "string-join(local:f(local:q(1))?*, ',')", "1,0,z");
    query(prolog + "string-join(map:keys(map:remove(local:f(local:q(1)), 'x')), ',')", "y,z");
    query(prolog + "map:size(map:remove(local:f(local:q(1)), 'w'))", 3);
    query(prolog + "map:size(map:put(local:f(local:q(1)), 'x', 5))", 3);
    query(prolog + "map:size(map:put(local:f(local:q(1)), 'w', 5))", 4);
    query("declare record local:a(a); declare record local:b extends local:a(b); "
        + "declare function local:f($a as local:a) { map:remove($a, 'a') }; "
        + "local:f(local:b(1, 2))", "{\"b\":2}");
    error(prolog + "map:put(local:f(local:q(1)), 'x', 5) coerce as local:p", INVTYPE_X);

    // casts and coercions to labeled types rebuild records of other types
    query(prolog + "local:q(1) cast as local:p", "{\"x\":1,\"y\":0}");
    query(prolog + "(local:q(1) cast as local:p) instance of local:q", false);
    query(prolog + "local:p(1) coerce as local:q", "{\"x\":1,\"y\":0,\"z\":\"z\"}");

    // chains, forward references, fixed fields
    final String chain = "declare record local:c extends local:b(c := 3); "
        + "declare record local:b extends local:a(b := 2); "
        + "declare record local:a(a := 1, %fixed f := fn($r as local:a) { $r?a * 10 }); ";
    query(chain + "string-join(map:keys(local:c()), ',')", "a,f,b,c");
    query(chain + "local:c() instance of local:a", true);
    query(chain + "let $c := local:c(5) return $c?f($c)", 50);
    query(chain + "local:c#3 => function-arity()", 3);

    // constructor parameters follow the field order
    final String opt = "declare record local:a(x, y := 2); "
        + "declare record local:b extends local:a(z, %fixed s := 0); ";
    query(opt + "local:b(1, 4, 3)", "{\"x\":1,\"y\":4,\"z\":3,\"s\":0}");
    query(opt + "local:b(1, z := 3)", "{\"x\":1,\"y\":2,\"z\":3,\"s\":0}");
    query(opt + "local:b(x := 1, z := 3)?y", 2);
    error(opt + "local:b(1, 3)", PARAMMISSING_X_X);
    query(opt + "local:b#3 => function-arity()", 3);
    error(opt + "local:b#2", PARAMMISSING_X_X);

    // redeclared fixed fields
    final String area = "declare record local:shape(%fixed area as fn(*) := fn { 0 }); "
        + "declare record local:circle extends local:shape(r as xs:double, "
        + "%fixed area := fn { 3 * ?r * ?r }); "
        + "declare record local:square extends local:shape(s as xs:double); ";
    query(area + "(local:circle(1), local:square(2)) =?> area()", "3\n0");
    query(area + "string-join(map:keys(local:circle(1)), ',')", "area,r");
    query(area + "local:circle(1) instance of local:shape", true);
    query("declare record local:a(%fixed f as xs:integer := 1); "
        + "declare record local:b extends local:a(%fixed f as xs:byte := 2); local:b()?f", 2);
    // untyped redeclared fixed fields are coerced to the inherited type
    final String inherited = "declare record local:a(%fixed f as xs:double := 1); "
        + "declare record local:b extends local:a(%fixed f := 2); ";
    query(inherited + "local:b()?f instance of xs:double", true);
    query(inherited + "({ } coerce as local:b)?f instance of xs:double", true);
    query(inherited + "({ } cast as local:b)?f instance of xs:double", true);
    // recursive ShapeType.instanceOf: narrowed fixed field refers to the derived type
    query("declare record local:a(%fixed next as local:a? := ()); "
        + "declare record local:b extends local:a(%fixed next as local:b? := ()); "
        + "local:b() instance of local:a", true);

    // integrity constraints are inherited
    final String where = "declare record local:a(x as xs:integer) where ?x ge 0; "
        + "declare record local:b extends local:a(y as xs:integer) where ?y ge ?x; ";
    query(where + "local:b(1, 2)?y", 2);
    error(where + "local:b(-1, 2)", RECORDCONSTRAINT_X_X);
    error(where + "local:b(2, 1)", RECORDCONSTRAINT_X_X);
    error(where + "local:b(1, 2) but with { 'x': -1 }", RECORDCONSTRAINT_X_X);
    // updates are not merged if a derived type has a constraint
    error("declare record local:r(a, b); declare record local:s extends local:r() where ?a = ?b; "
        + "declare %basex:inline(0) function local:f($r as local:r) { "
        + "$r but with { 'a': 2 } but with { 'b': 2 } }; local:f(local:s(1, 1))",
        RECORDCONSTRAINT_X_X);

    // casts to a base type use its fixed fields
    query("declare record local:a(%fixed m := 1); declare record local:b extends local:a("
        + "%fixed m := 2); (local:b() cast as local:a)?m", 1);
    // instances of base types get the fixed fields of the target type
    final String fixed = "declare record local:a(%fixed m := 1, x := 0); "
        + "declare record local:b extends local:a(%fixed m := 2, y := 0); "
        + "declare record local:c extends local:a(%fixed m := 3, y := 0); ";
    query(fixed + "(local:a() coerce as local:b)?m", 2);
    query(fixed + "(local:a() cast as local:b)?m", 2);
    query(fixed + "(local:c() coerce as local:b)?m", 2);
    query(fixed + "(local:c() cast as local:b)?m", 2);
    query(fixed + "(local:b(y := 1) but with { 'y': 2 })?m", 2);
    error(fixed + "{ 'm': 2 } coerce as local:b", INVTYPE_X);
    error(fixed + "{ 'm': 2 } cast as local:b", INVTYPE_X);
    error(fixed + "local:b() but with { 'm': 2 }", INVTYPE_X);
    error(fixed + "local:b() but with local:a()", INVTYPE_X);
    // base types referenced by aliases
    query("declare type local:b as local:a; declare record local:a(x); "
        + "declare record local:c extends local:b(y); local:c(1, 2) instance of local:a", true);

    // errors
    error("declare record local:a(x); declare record local:b extends local:a(x); 1", DUPFIELD_X);
    error("declare record local:a(%fixed x := 1); "
        + "declare record local:b extends local:a(x); 1", DUPFIELD_X);
    error("declare record local:a(x); "
        + "declare record local:b extends local:a(%fixed x := 1); 1", DUPFIELD_X);
    error("declare record local:a(%fixed x as xs:integer := 1); "
        + "declare record local:b extends local:a(%fixed x as xs:string := ''); 1",
        RECORDFIELD_X_X_X);
    error("declare record local:a(%fixed x as xs:integer := 1); "
        + "declare record local:b extends local:a(%fixed x as item()* := 2); 1",
        RECORDFIELD_X_X_X);
    error("declare record local:a(%fixed x as xs:integer := 1); "
        + "declare record local:b extends local:a(%fixed x := ''); local:b()", INVTYPE_X);
    error("declare type local:a as record(x); declare record local:b extends local:a(y); 1",
        RECORDBASE_X);
    error("declare record local:b extends xs:string(y); 1", RECORDBASE_X);
    error("declare record local:b extends local:unknown(y); 1", RECORDBASE_X);
    error("declare record local:a extends local:a(x); 1", RECORDBASE_X);
    error("declare record local:a extends local:b(x); "
        + "declare record local:b extends local:a(y); 1", RECORDBASE_X);
  }

  /**
   * Derived record types with base types of cyclically imported modules.
   * @throws IOException I/O exception
   */
  @Test public void extensionCyclicImports() throws IOException {
    final IOFile m1 = new IOFile(sandbox(), "ext-m1.xqm"), m2 = new IOFile(sandbox(), "ext-m2.xqm");
    m1.write("module namespace m1 = 'm1'; import module namespace m2 = 'm2' at 'ext-m2.xqm'; "
        + "declare record m1:a(a); declare record m1:d extends m2:c(d); "
        + "declare function m1:d() { m1:d(1, 2, 3, 4) }; "
        + "declare function m1:c() { { 'a': 1, 'b': 2, 'c': 3 } cast as m2:c };");
    m2.write("module namespace m2 = 'm2'; import module namespace m1 = 'm1' at 'ext-m1.xqm'; "
        + "declare %private record m2:p extends m1:a(p); "
        + "declare record m2:b extends m1:a(b); declare record m2:c extends m2:b(c); "
        + "declare function m2:p() as m2:p { m2:p(1, 2) }; "
        + "declare function m2:q() { { 'a': 1, 'p': 2 } cast as m2:p }; "
        + "declare function m2:b($b as m2:b) as m2:b { $b };");
    final String imp = "import module namespace m1 = 'm1' at '" + m1.path() + "'; "
        + "import module namespace m2 = 'm2' at '" + m2.path() + "'; ";
    query(imp + "m1:d() instance of m2:c", true);
    query(imp + "m1:d() instance of m1:a", true);
    query(imp + "m2:p() instance of m1:a", true);
    query(imp + "m2:b(m1:d())", "{\"a\":1,\"b\":2,\"c\":3,\"d\":4}");
    query(imp + "m2:b(1, 2) instance of m2:c", false);
    // casts to derived types that are declared after parsing
    query(imp + "({ 'a': 1, 'b': 2 } cast as m2:b) instance of m2:b", true);
    query(imp + "m1:c() instance of m2:c", true);
    query(imp + "m2:q() instance of m1:a", true);
    error("import module namespace m1 = 'm1' at '" + m1.path() + "'; "
        + "{ 'a': 1, 'b': 2 } cast as Q{m2}b", TYPEUNKNOWN_X);

    // cycles across modules
    m1.write("module namespace m1 = 'm1'; import module namespace m2 = 'm2' at 'ext-m2.xqm'; "
        + "declare record m1:a extends m2:b(a);");
    m2.write("module namespace m2 = 'm2'; import module namespace m1 = 'm1' at 'ext-m1.xqm'; "
        + "declare record m2:b extends m1:a(b);");
    error(imp + "1", RECORDBASE_X);
  }

  /**
   * Named item types of modules that are not imported by the referencing module.
   * @throws IOException I/O exception
   */
  @Test public void typesWithoutImport() throws IOException {
    final IOFile a = new IOFile(sandbox(), "vis-a.xqm"), b = new IOFile(sandbox(), "vis-b.xqm");
    final String moduleA =
        "module namespace a = 'a'; declare type a:t as xs:integer; declare record a:r(x);";
    a.write(moduleA);
    final String imp = "import module namespace a = 'a' at '" + a.path() + "'; "
        + "import module namespace b = 'b' at '" + b.path() + "'; ";

    b.write("module namespace b = 'b'; declare function b:f($x as Q{a}t) { $x };");
    error(imp + "b:f(1)", TYPEUNKNOWN_X);
    b.write("module namespace b = 'b'; declare function b:g($x) { $x instance of Q{a}r };");
    error(imp + "b:g(a:r(1))", TYPEUNKNOWN_X);
    b.write("module namespace b = 'b'; declare record b:s extends Q{a}r(y);");
    error(imp + "1", RECORDBASE_X);
    // no cycle through a type of a module that is not imported
    a.write("module namespace a = 'a'; import module namespace b = 'b' at 'vis-b.xqm'; "
        + "declare type a:t as b:u;");
    b.write("module namespace b = 'b'; declare type b:u as Q{a}t;");
    error("import module namespace a = 'a' at '" + a.path() + "'; 1", TYPEUNKNOWN_X);

    a.write(moduleA);
    b.write("module namespace b = 'b'; import module namespace a = 'a' at 'vis-a.xqm'; "
        + "declare function b:f($x as a:t) { $x }; declare record b:s extends a:r(y);");
    query(imp + "b:f(1), b:s(1, 2) instance of a:r", "1\ntrue");
  }

  /**
   * Named item types of cyclically imported modules.
   * @throws IOException I/O exception
   */
  @Test public void typesCyclicImport() throws IOException {
    final IOFile a = new IOFile(sandbox(), "cyc-a.xqm"), b = new IOFile(sandbox(), "cyc-b.xqm");
    final String impB = "import module namespace b = 'b' at '" + b.path() + "'; ";
    final String imp = "import module namespace a = 'a' at '" + a.path() + "'; " + impB;
    final String moduleB = "module namespace b = 'b'; import module namespace a = 'a' at "
        + "'cyc-a.xqm'; ";
    a.write("module namespace a = 'a'; import module namespace b = 'b' at 'cyc-b.xqm'; "
        + "declare record a:r(x); declare type a:t as xs:integer; "
        + "declare type a:n as element();");

    // runtime lookups
    b.write(moduleB + "declare function b:f() { parse-json('{\"x\":1}', { 'match': #a:r }) };");
    query(imp + "b:f() instance of a:r", true);
    b.write(moduleB + "declare record b:s extends a:r(y); "
        + "declare function b:f() { parse-json('{\"x\":1,\"y\":2}', { 'match': #b:s }) };");
    query(imp + "parse-json('{\"x\":1,\"y\":2}', { 'match': #b:s }) instance of b:s", true);
    query(imp + "b:f() instance of b:s", true);

    // cast targets and map keys
    b.write(moduleB + "declare function b:c($v) { $v cast as a:t };");
    query(imp + "b:c('3')", 3);
    query(impB + "b:c('3')", 3);
    b.write(moduleB + "declare function b:c($v) { $v cast as a:n };");
    error(imp + "b:c('3')", INVALIDCAST_X);
    error(impB + "b:c('3')", INVALIDCAST_X);
    b.write(moduleB + "declare function b:f($m as map(a:n, item())) { $m };");
    error(imp + "b:f({})", MAPKEYATOMIC_X);
    error(impB + "b:f({})", MAPTAAT_X);

    // duplicate types
    b.write(moduleB + "declare %private type a:t as xs:string;");
    error(imp + "1", DUPLTYPE_X);
    error(impB + "1", DUPLTYPE_X);
    final IOFile a2 = new IOFile(sandbox(), "cyc-a2.xqm");
    a2.write("module namespace a = 'a'; declare type a:t as xs:string;");
    error("import module namespace a = 'a' at '" + a.path() + "', '" + a2.path() + "'; 1",
        DUPLTYPE_X);
  }
}
