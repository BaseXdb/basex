package org.basex.query.expr;

import static org.basex.query.QueryError.*;

import org.basex.*;
import org.junit.jupiter.api.*;

/**
 * Tests for cast and castable expressions with sequence, item, array, map, and record targets.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CastTest extends SandboxTest {
  /** Casts to atomic types, with and without the question mark. */
  @Test public void singleItems() {
    query("() cast as xs:integer?", "");
    query("1 cast as xs:integer", 1);
    query("'1' cast as xs:integer?", 1);

    // the input must be a single item, or empty if the question mark is specified
    error("() cast as xs:integer", INVTYPE_X);
    error("(1, 2) cast as xs:integer", INVTYPE_X);
    error("(1, 2) cast as xs:integer?", INVTYPE_X);

    // failing conversions remain dynamic errors
    error("'x' cast as xs:integer", FUNCCAST_X_X);
    error("'x' cast as xs:integer?", FUNCCAST_X_X);
  }

  /** Name characters of XML 1.0, 5th edition. */
  @Test public void names() {
    query("char(0x2F00) castable as xs:NCName", true);
    query("char(0x2FEF) castable as xs:NCName", true);
    query("char(0x2FF0) castable as xs:NCName", false);
  }

  /** The cast target has no occurrence indicator: * and + are arithmetic operators. */
  @Test public void occurrenceIndicators() {
    query("2 cast as xs:integer * 3", 6);
    query("2 cast as xs:integer + 3", 5);
    query("2 cast as xs:integer? * 3", 6);

    error("2 cast as xs:integer*", EXPECTAFTER_X_X);
    error("2 cast as xs:integer+", EXPECTAFTER_X_X);
    error("2 castable as xs:integer*", EXPECTAFTER_X_X);
  }

  /** item() is not a cast target, but it is accepted as a component type. */
  @Test public void items() {
    error("<x/> cast as item()", SIMPLETYPE_X, EXPREMPTY);
    error("() cast as item()?", SIMPLETYPE_X, EXPREMPTY);
    error("1 castable as item()", SIMPLETYPE_X, EXPREMPTY);

    // members that are instances of the component type are left unchanged
    query("([ <x/> ] cast as array(item())) instance of array(*)", true);
    query("({ 1: true#0 } cast as map(xs:integer, item()*)) instance of map(*)", true);
    error("[ 1, 2 ] cast as array(element())", INVCONVERT_X_X);
  }

  /** Casts to array types. */
  @Test public void arrays() {
    query("[ '1', '2' ] cast as array(xs:integer)", "[1,2]");
    query("[[ 1 ], [ 2 ]] cast as array(xs:integer)", "[1,2]");
    query("[] cast as array(xs:integer)", "[]");
    query("[ (1, 2) ] cast as array(xs:string*)", "[(\"1\",\"2\")]");

    // the input is coerced to array(*) or array(*)?
    error("1 cast as array(xs:integer)", INVTYPE_X);
    error("([ 1 ], [ 2 ]) cast as array(xs:integer)", INVTYPE_X);
    error("[ 'x' ] cast as array(xs:integer)", FUNCCAST_X_X);
  }

  /** Casts to map types. */
  @Test public void maps() {
    query("{ '1': 'a' } cast as map(xs:integer, xs:string)", "{1:\"a\"}");
    query("{ '1': 'a', '2': 'b' } cast as map(xs:integer, xs:string)", "{1:\"a\",2:\"b\"}");
    query("{} cast as map(xs:integer, xs:string)", "{}");
    query("{ 'a': ('1', '2') } cast as map(xs:string, xs:integer+)", "{\"a\":(1,2)}");

    // casting the keys must not produce duplicates
    error("{ '1': 'a', '01': 'b' } cast as map(xs:integer, xs:string)", MAPDUPLKEY_X);
    // the input is coerced to map(*) or map(*)?
    error("1 cast as map(xs:integer, xs:string)", INVTYPE_X);
    error("{ 'x': 'a' } cast as map(xs:integer, xs:string)", FUNCCAST_X_X);
  }

  /** Casts to record types: missing fields default to (), undeclared entries are discarded. */
  @Test public void records() {
    query("{ 'a': '1' } cast as record(a as xs:integer)", "{\"a\":1}");
    // undeclared entries are discarded
    query("{ 'a': 1, 'b': 2 } cast as record(a as xs:integer)", "{\"a\":1}");
    query("{ 'a': 1 } cast as record()", "{}");
    // missing fields default to the empty sequence
    query("{} cast as record(a as xs:integer?)", "{\"a\":()}");
    query("{ 'a': 1 } cast as record(a as xs:integer, b as xs:integer?)", "{\"a\":1,\"b\":()}");
    // a missing field whose type is not emptiable is a type error
    error("{} cast as record(a as xs:integer)", INVCONVERT_X_X);
    error("{ 'a': 1 } cast as record(a as xs:integer, b as xs:integer)", INVCONVERT_X_X);

    // labeled record types (the use case of issue #2644)
    query("declare record local:point(x as xs:double, y as xs:double);\n"
        + "{ 'x': '1', 'y': '2' } cast as local:point", "{\"x\":1,\"y\":2}");
    // a map that coercion would reject can be cast
    query("declare record local:point(x as xs:double, y as xs:double);\n"
        + "({ 'x': 1, 'y': 2, 'z': 3 } cast as local:point) instance of local:point", true);
    error("declare record local:point(x as xs:double, y as xs:double);\n"
        + "fn($p as local:point) { $p }({ 'x': 1, 'y': 2, 'z': 3 })", INVTYPE_X);

    // the input is coerced to map(*) or map(*)?
    error("1 cast as record(a)", INVTYPE_X);
  }

  /** Casts to list types: a single input item may yield several result items. */
  @Test public void lists() {
    query("string-join('a b' cast as xs:IDREFS, ',')", "a,b");
    query("count('a b c' cast as xs:IDREFS)", 3);
    query("count('a b c' cast as xs:IDREFS?)", 3);
    query("count(() cast as xs:IDREFS?)", 0);
    query("string-join('a b' cast as xs:NMTOKENS, ',')", "a,b");

    // the question mark constrains the input, not the result
    error("() cast as xs:IDREFS", INVTYPE_X);
    error("('a b', 'c d') cast as xs:IDREFS", INVTYPE_X);
    error("('a b', 'c d') cast as xs:IDREFS?", INVTYPE_X);

    // a list type is only permitted as the direct target of a cast: the item type of a sequence
    // type is an atomic or union type. List types can therefore never be nested.
    error("['a b'] cast as array(xs:IDREFS)", TYPEUNKNOWN_X);
    error("{ 'k': 'a b' } cast as map(xs:string, xs:IDREFS)", TYPEUNKNOWN_X);
    error("{ 'ids': 'a b' } cast as record(ids as xs:IDREFS)", TYPEUNKNOWN_X);
    error("'a b' instance of xs:IDREFS", TYPEUNKNOWN_X);
  }

  /** Casts to the wildcard types array(*), map(*) and record(*). */
  @Test public void wildcards() {
    query("[ 1, 'a' ] cast as array(*)", "[1,\"a\"]");
    query("{ 'a': 1 } cast as map(*)", "{\"a\":1}");
    // record(*) is abstract: only a labeled record can be cast to it
    query("declare record local:a(a); local:a(1) cast as record(*)", "{\"a\":1}");
    error("let $r as record(a) := { 'a': 1 } return $r cast as record(*)", INVTYPE_X);
    error("{ 'a': 1 } cast as record(*)", INVTYPE_X);

    query("([ 1 ] cast as array(*)) instance of array(*)", true);
    query("({ 'a': 1 } cast as map(*)) instance of map(*)", true);

    error("1 cast as array(*)", INVTYPE_X);
    error("1 cast as map(*)", INVTYPE_X);
  }

  /** Recursive composition of the cast rules. */
  @Test public void composition() {
    query("[ { 'x': ('1', '2') } ] cast as array(record(x as xs:integer+))", "[{\"x\":(1,2)}]");
    query("{ 'a': [ { 'b': '1' } ] } cast as record(a as array(record(b as xs:integer)))",
        "{\"a\":[{\"b\":1}]}");
    query("{ 'k': [ '1' ] } cast as map(xs:string, array(xs:integer))", "{\"k\":[1]}");
    query("[[ '1' ]] cast as array(array(xs:integer))", "[[1]]");
    // errors propagate out of nested casts
    error("[ { 'x': 'y' } ] cast as array(record(x as xs:integer))", FUNCCAST_X_X);
  }

  /** The result of a successful cast is an instance of the target type. */
  @Test public void resultType() {
    query("(() cast as xs:integer?) instance of xs:integer?", true);
    query("('1' cast as xs:integer) instance of xs:integer", true);
    query("(['1'] cast as array(xs:integer)) instance of array(xs:integer)", true);
    query("({ '1': 'a' } cast as map(xs:integer, xs:string)) "
        + "instance of map(xs:integer, xs:string)", true);
    query("({ 'a': '1' } cast as record(a as xs:integer)) "
        + "instance of record(a as xs:integer)", true);
    query("({ 'a': 1, 'b': 2 } cast as record(a as xs:integer)) "
        + "instance of record(a as xs:integer)", true);
    query("([ { 'b': '1' } ] cast as array(record(b as xs:integer)))"
        + " instance of array(record(b as xs:integer))", true);
    // a cast never returns a subtype of the target type
    query("(1 cast as xs:decimal) instance of xs:integer", false);
    query("declare %basex:inline(0) function f($x as xs:integer) { xs:integer($x) };"
        + "f(xs:byte(1)) instance of xs:byte", false);
    query("declare %basex:inline(0) function f($x as xs:decimal) { $x + 0.0 };"
        + "f(1) instance of xs:integer", false);
  }

  /** Castable mirrors cast, but reports failures as false. */
  @Test public void castables() {
    query("1 castable as xs:integer", true);
    query("(1, 2) castable as xs:integer", false);
    query("() castable as xs:integer?", true);
    query("'x' castable as xs:integer?", false);

    query("[ '1' ] castable as array(xs:integer)", true);
    query("[ 'x' ] castable as array(xs:integer)", false);
    query("1 castable as array(xs:integer)", false);

    query("{ 'a': 1 } castable as record(a as xs:integer)", true);
    // undeclared entries are discarded, so the cast succeeds
    query("{ 'a': 1, 'b': 2 } castable as record(a as xs:integer)", true);
    query("{} castable as record(a as xs:integer)", false);

    // a dynamic error inside the cast yields false, it is not propagated
    query("{ '1': 'a', '01': 'b' } castable as map(xs:integer, xs:string)", false);
    // an error while atomizing the operand yields false
    query("true#0 castable as xs:string", false);
    query("[ 1, 2 ] castable as xs:integer", false);
    // a JNode whose jvalue is no single array yields false
    query("jtree({ 'a': 1 }) castable as array(*)", false);
    query("jtree({ 'a': (1, 2) })/a castable as array(*)", false);

    // an error while evaluating the operand is propagated
    error("(1 div 0) castable as xs:integer", DIVZERO_X);
    error("({} + 42) castable as xs:integer", FIATOMIZE_X);
  }

  /** Atomization of the operand (only for atomic, list, union and enumeration targets). */
  @Test public void atomization() {
    // nodes are atomized
    query("<x>1</x> cast as xs:integer", 1);
    query("string-join(<x>a b</x> cast as xs:IDREFS, ',')", "a,b");
    query("(<x>1</x>/@*, <y a='2'/>/@a) cast as xs:integer", 2);

    // arrays are atomized, i.e. flattened into their members
    query("[ 1 ] cast as xs:integer", 1);
    query("[[ 1 ]] cast as xs:integer", 1);
    query("[] cast as xs:integer?", "");
    // the members of [1, 2] atomize to two items, which exceeds the target cardinality
    error("[ 1, 2 ] cast as xs:integer?", INVTYPE_X);

    // maps and functions cannot be atomized
    error("{ 'a': 1 } cast as xs:integer", FIATOMIZE_X);
    error("true#0 cast as xs:string", FIATOMIZE_X);
  }

  /** The empty sequence as operand. */
  @Test public void emptySequence() {
    query("count(() cast as xs:integer?)", 0);
    query("count(() cast as array(xs:integer)?)", 0);
    query("count(() cast as map(xs:string, xs:integer)?)", 0);
    query("count(() cast as record(a)?)", 0);

    query("() castable as record(a)?", true);
    query("() castable as array(xs:integer)", false);
    error("() cast as array(xs:integer)", INVTYPE_X);
    error("() cast as record(a)", INVTYPE_X);
    error("() cast as map(xs:string, xs:integer)", INVTYPE_X);
  }

  /** Edge cases of array casts. */
  @Test public void arrayEdges() {
    query("[] cast as array(xs:integer)", "[]");
    query("[ () ] cast as array(xs:integer*)", "[()]");
    query("[ 1, 2 ] cast as array(xs:integer+)", "[1,2]");

    // a member is cast to the member type: its cardinality must match
    error("[ () ] cast as array(xs:integer)", INVTYPE_X);
    // the items of a member are cast one by one, so [1, 2] does not atomize to a single item
    error("[[ 1, 2 ]] cast as array(xs:integer)", INVTYPE_X);
    error("[[ 1, 2 ]] cast as array(xs:integer*)", INVTYPE_X);
    // ...whereas the members of [[1], [2]] atomize to one item each (the example of the PR)
    query("[[ 1 ], [ 2 ], [ 3 ]] cast as array(xs:integer)", "[1,2,3]");
  }

  /** Edge cases of map casts. */
  @Test public void mapEdges() {
    query("{} cast as map(xs:integer, xs:string)", "{}");
    query("{ 1: 'a' } cast as map(xs:string, xs:string)", "{\"1\":\"a\"}");
    query("{ xs:untypedAtomic('1'): 'a' } cast as map(xs:integer, xs:string)", "{1:\"a\"}");
    // the insertion order is preserved
    query("{ '2': 'b', '1': 'a' } cast as map(xs:integer, xs:string)", "{2:\"b\",1:\"a\"}");
    // an empty value is allowed if the value type is emptiable
    query("{ 'a': () } cast as map(xs:string, xs:integer*)", "{\"a\":()}");
    error("{ 'a': () } cast as map(xs:string, xs:integer)", INVTYPE_X);

    // keys of different types can collapse into duplicates
    error("{ 1: 'a', '1': 'b' } cast as map(xs:string, xs:string)", MAPDUPLKEY_X);
  }

  /** Edge cases of record casts. */
  @Test public void recordEdges() {
    // entries with non-string keys are discarded, like any other undeclared entry
    query("{ 1: 'a', 'b': 2 } cast as record(b as xs:integer)", "{\"b\":2}");
    // entries keep their order, missing fields are appended
    query("{ 'b': 2, 'a': 1 } "
        + "cast as record(a as xs:integer, b as xs:integer)", "{\"b\":2,\"a\":1}");
    query("{ 'b': 2 } cast as record(a, b as xs:integer)", "{\"b\":2,\"a\":()}");
    // the empty record type discards all entries
    query("{ 'a': 1, 'b': 2 } cast as record()", "{}");

    // record-to-record projection (a record is a map)
    query("declare record local:xyz(x, y, z);\n"
        + "declare record local:xy(x, y);\n"
        + "(local:xyz(1, 2, 3) cast as local:xy) instance of local:xy", true);

    // recursive record types
    query("declare record local:n(v as xs:integer, next as local:n?);\n"
        + "({ 'v': '1', 'next': { 'v': '2' } } cast as local:n)?next?v", 2);

    // sequence-valued fields
    query("{ 'a': ('1', '2') } cast as record(a as xs:integer+)", "{\"a\":(1,2)}");
    error("{ 'a': ('1', '2') } cast as record(a as xs:integer)", INVTYPE_X);

    // a missing field yields the value of its initializer
    query("declare record local:r(a as xs:integer := 5); local:r()?a", 5);
    query("declare record local:r(a as xs:integer := 5); ({} cast as local:r)?a", 5);
    error("declare record local:r(%fixed a := 5); { 'a': 1 } cast as local:r", INVTYPE_X);
    query("declare record local:r(a as xs:integer := 5); ({ 'a': '1' } cast as local:r)?a", 1);
  }

  /** Enumeration and choice item types. */
  @Test public void enumsAndChoices() {
    query("'a' cast as enum('a', 'b')", "a");
    query("'b' castable as enum('a', 'b')", true);
    query("'c' castable as enum('a', 'b')", false);
    query("[ 'a' ] cast as array(enum('a', 'b'))", "[\"a\"]");
    query("{ 'k': 'a' } cast as map(xs:string, enum('a', 'b'))", "{\"k\":\"a\"}");

    query("'1' cast as (xs:integer | xs:string)", 1);
    query("({ 'a': '1' } cast as record(a as (xs:integer | xs:date))) ?a", 1);
    query("1 castable as (xs:integer | xs:date)", true);
  }

  /** Namespace-sensitive types use the static context of the cast expression. */
  @Test public void nsSensitive() {
    query("prefix-from-QName('xs:string' cast as xs:QName)", "xs");
    query("prefix-from-QName(({ 'q': 'xs:string' } cast as record(q as xs:QName))?q)", "xs");
    query("prefix-from-QName((([ 'xs:string' ] cast as array(xs:QName))?1))", "xs");
    // a cast resolves an atomized node against the static context (the 'surprise' the spec warns
    // about); coercion, in contrast, rejects namespace-sensitive conversion from untypedAtomic
    query("prefix-from-QName(({ 'q': <x>xs:string</x> } cast as record(q as xs:QName))?q)", "xs");
    error("fn($r as record(q as xs:QName)) { $r }({ 'q': <x>xs:string</x> })", NSSENS_X_X);
  }

  /** Cast-target eligibility: the top-level type is checked statically, components at runtime. */
  @Test public void eligibility() {
    // top-level target types that are not eligible are static errors
    error("1 cast as xs:anyAtomicType", INVALIDCAST_X);
    error("1 cast as xs:NOTATION", INVALIDCAST_X);
    error("1 cast as function(*)", INVALIDCAST_X, EXPREMPTY);
    error("1 castable as xs:anyAtomicType", INVALIDCAST_X);
    // a named type must resolve to an eligible type
    error("declare type local:f as fn(*); 1 cast as local:f", INVALIDCAST_X);
    error("1 cast as local:unknown", TYPEUNKNOWN_X);
    error("1 cast as fn:dateTime-pseudo-record", TYPEUNKNOWN_X);
    error("1 cast as xs:anyType", WHICHCAST_X);

    // a component type need not be a valid cast target; a value that already matches is kept as-is
    query("([ <a/> ] cast as array(element())) instance of array(element())", true);
    query("([ true#0 ] cast as array(function(*))) instance of array(function(*))", true);
    query("({ 'k': <a/> } cast as map(xs:string, element())) "
        + "instance of map(xs:string, element())", true);
    query("({ 'a': <e/> } cast as record(a as element())) "
        + "instance of record(a as element())", true);
    query("[ <a/> ] castable as array(element())", true);

    // a component value that neither matches nor can be cast raises a type error
    error("[ 1 ] cast as array(element())", INVCONVERT_X_X);
    error("[ 1 ] cast as array(function(*))", INVCONVERT_X_X);
    error("{ 'k': 1 } cast as map(xs:string, element())", INVCONVERT_X_X);
    error("{ 'a': 1 } cast as record(a as element())", INVCONVERT_X_X);
    query("[ 1 ] castable as array(element())", false);
  }

  /** Whitespace following a cast-target type. */
  @Test public void gh2765() {
    query("42 castable as xs:byte(:true:)", true);
  }

  /** Numbers beyond the integer range. */
  @Test public void integerRange() {
    query("xs:integer(-9.223372036854775808E18)", Long.MIN_VALUE);
    error("xs:integer(9.223372036854775807E18)", INTRANGE_X);
    error("xs:integer(xs:float('9.223372E18'))", INTRANGE_X);
    query("xs:integer(9223372036854775807.9)", Long.MAX_VALUE);
    query("xs:integer(-9223372036854775808.9)", Long.MIN_VALUE);
    error("xs:integer(9223372036854775808.0)", INTRANGE_X);
    error("xs:integer(-9223372036854775809.0)", INTRANGE_X);
    error("xs:integer(xs:unsignedLong('9223372036854775808'))", INTRANGE_X);
    query("xs:integer(xs:unsignedLong('9223372036854775807'))", Long.MAX_VALUE);

    // strings: implementation limit for unbounded types, invalid value for bounded types
    error("xs:integer('99999999999999999999')", INTRANGE_X);
    error("xs:integer(<a> +99999999999999999999 </a>)", INTRANGE_X);
    error("xs:nonNegativeInteger('18446744073709551615')", INTRANGE_X);
    error("xs:integer('9999999999999999999x')", FUNCCAST_X_X);
    error("xs:long('9223372036854775808')", FUNCCAST_X_X);
    error("xs:long(1e19)", FUNCCAST_X_X_X);
    error("xs:long(99999999999999999999.0)", FUNCCAST_X_X_X);
    error("xs:unsignedLong('18446744073709551615')", INTRANGE_X);
    error("xs:unsignedLong('18446744073709551616')", FUNCCAST_X_X);
    error("xs:unsignedLong(18446744073709551616.0)", FUNCCAST_X_X_X);
    error("xs:unsignedLong(-1e19)", FUNCCAST_X_X_X);
    error("xs:nonNegativeInteger('-99999999999999999999')", FUNCCAST_X_X);
    error("xs:negativeInteger(1e19)", FUNCCAST_X_X_X);

    // fractional parts are discarded before the facets are checked
    query("xs:byte(127.5e0)", 127);
    query("xs:unsignedByte(-0.5e0)", 0);
    query("xs:unsignedByte(-0.5)", 0);
    error("xs:positiveInteger(0.5e0)", FUNCCAST_X_X_X);
    query("xs:unsignedLong(-0.5)", 0);
    query("xs:unsignedLong(9223372036854775807.9)", Long.MAX_VALUE);
  }

  /** Lexical forms: Java syntax and non-XML whitespace. */
  @Test public void lexicalForms() {
    query("xs:float(' 1.5e0 ')", 1.5);
    query("xs:float('+INF')", "INF");
    for(final String f : new String[] { "1f", "1d", "1.f", "0x1p3", "+NaN", "-NaN" }) {
      query("'" + f + "' castable as xs:float", false);
    }
    for(final String[] tv : new String[][] {
      { "float", "1" }, { "date", "2020-01-01" }, { "time", "12:00:00" },
      { "dateTime", "2020-01-01T12:00:00" }, { "gYear", "2020" }, { "duration", "P1D" },
      { "dayTimeDuration", "P1D" }, { "yearMonthDuration", "P1Y" }, { "base64Binary", "AA==" }
    }) {
      final String type = tv[0], value = tv[1];
      query("'&#x9;" + value + "&#xa;' castable as xs:" + type, true);
      query("(char(11) || '" + value + "') castable as xs:" + type, false);
      query("('" + value + "' || char(12)) castable as xs:" + type, false);
    }
    query("('AA' || char(11) || '==') castable as xs:base64Binary", false);
  }

  /** Lexical forms of date, time and duration values. */
  @Test public void dateTimeForms() {
    query("xs:dateTime(' -0044-03-15T24:00:00+14:00 ')", "-0044-03-16T00:00:00+14:00");
    query("xs:time('23:59:59.50Z')", "23:59:59.5Z");
    query("xs:duration('-P1Y2M3DT4H5M6.70S')", "-P1Y2M3DT4H5M6.7S");
    query("xs:dayTimeDuration('PT9223372036854775807S')", "P106751991167300DT15H30M7S");
    query("xs:gMonthDay('--02-29Z')", "--02-29Z");

    error("xs:dateTime('2000-01-01ZT10:00:00')", DATEFORMAT_X_X_X);
    error("xs:dateTime('2000-01-01 T10:00:00')", DATEFORMAT_X_X_X);
    error("xs:dateTime('2000-01-01T 10:00:00')", DATEFORMAT_X_X_X);
    error("xs:duration('PTS')", DATEFORMAT_X_X_X);
    error("xs:duration('PT1HS')", DATEFORMAT_X_X_X);
    error("xs:duration('PT1.5M')", DATEFORMAT_X_X_X);
    error("xs:dayTimeDuration('P1T2H')", DATEFORMAT_X_X_X);
    error("xs:yearMonthDuration('P1Y1D')", DATEFORMAT_X_X_X);
    error("xs:duration('PT1S') * 1e30", SECDURRANGE_X);
  }
}
