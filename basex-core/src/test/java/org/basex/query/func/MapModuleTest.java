package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import org.basex.*;
import org.basex.query.expr.*;
import org.basex.query.expr.constr.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * This class tests the functions of the Map Module.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class MapModuleTest extends SandboxTest {
  /** Months. */
  private static final String MONTHS = " ('January', 'February', 'March', 'April', 'May', "
      + "'June', 'July', 'August', 'September', 'October', 'November', 'December')";

  /** Test method. */
  @Test public void build() {
    final Function func = _MAP_BUILD;

    // the value function is called once per item (also if no key is returned)
    query("let $m := " + func.args(1, " fn { 'a', 'b', 'c' }", " fn { <x/> }") +
        " return $m?a is $m?c", true);
    query(func.args(" (1, 2)", " fn { 'a', 'b', . }", " fn { random:double() }",
        " { 'duplicates': 'use-first' }") + " => map:items() => distinct-values() => count()", 2);
    error(func.args(1, " fn { () }", " fn { error() }"), FUNERR1);

    query(func.args(" ()", " boolean#1"), "{}");
    check(func.args(" (1 to 3)[. > 1]", " (string#1, fn($i as item()?) { string($i) }) => " +
        "items-at(" + _RANDOM_INTEGER.args(2) + " + 1)"), "{\"2\":2,\"3\":3}",
        type(func, "map(xs:string, xs:integer+)"));
    query(func.args(" 0", " boolean#1"), "{false():0}");
    query(func.args(" 1", " boolean#1"), "{true():1}");
    query(func.args(" (0, 1)", " boolean#1") + " => map:size()", 2);
    query(func.args(" (0, 1)", " function($i) { boolean($i)[.] }"), "{true():1}");

    query(func.args(" (1 to 100)", " function($i) {}"), "{}");
    query(func.args(" (1 to 100)", " boolean#1") + " => map:size()", 1);
    query(func.args(" (1 to 100)", " string#1") + " => map:size()", 100);
    query(func.args(" (1 to 100)", " function($i) { $i mod 10 }") + " => map:size()", 10);

    query(func.args(MONTHS, " string-length#1") + " => map:size()", 7);
    query(func.args(" <xml>{ (1 to 9) ! <sub>{ . }</sub> }</xml>/*", " string-length#1")
        + " => map:keys()", 1);
    query("for $f in (true#0, false#0, concat#2, substring#2, contains#2, identity#1)"
        + "[function-arity(.) = 1] return " + func.args(5, " $f"), "{5:5}");
    query("for $f in (1, 2, 3, 4, string#1, 6)"
        + "[. instance of function(*)] return " + func.args(8, " $f"), "{\"8\":8}");

    query("for $f in (1, 2, 3, 4, string#1, 6)"
        + "[. instance of function(*)] return " + func.args(8, " $f"), "{\"8\":8}");
    query("map:for-each(" + func.args(1, " fn { 'x' }", " fn { 'y' }") + ", concat#2)", "xy");

    inline(true);
    try {
      check(func.args("a", " fn($x) { if($x instance of xs:string) then 1 else 'x' }"),
          "{1:\"a\"}", type(func, "map(xs:integer, xs:string+)"));
      final String input = " (1, 1)", id = " fn($i) { $i }";
      check(func.args(input, " ()", id, " { 'duplicates': op('+') }"),
          "{1:2}", type(func, "map(xs:integer, xs:integer)"));
      check(func.args(input, " ()", id, " { 'duplicates': op(',') }"),
          "{1:(1,1)}", type(func, "map(xs:integer, xs:integer+)"));
    } finally {
      inline(false);
    }

    // GH-2312
    query("map:for-each(" + func.args("a", " ()", " fn($f) { 1[$f = 'x'] }") +
        ", fn($_, $v) { $v })", "");
    query(func.args(" <a>A</a>"), "{\"A\":<a>A</a>}");

    final String input = " (1, 1)", empty = " ()", pos = " fn($i, $p) { $p }";
    query(func.args(input), "{1:(1,1)}");
    query(func.args(input, pos), "{1:1,2:1}");
    query(func.args(input, pos, pos), "{1:1,2:2}");
    query(func.args(input, empty, empty, " { 'duplicates': op('*') }"), "{1:1}");
    query(func.args(input, empty, pos, " { 'duplicates': op('*') }"), "{1:2}");
    query(func.args(input, pos, empty, " { 'duplicates': op('*') }"), "{1:1,2:1}");
    query(func.args(input, pos, pos, " { 'duplicates': op('*') }"), "{1:1,2:2}");

    check(func.args(input, empty, pos),
        "{1:(1,2)}", type(func, "map(xs:integer, item()*)"));
    check(func.args(input, empty, pos, " { 'duplicates': 'use-first' }"),
        "{1:1}", type(func, "map(xs:integer, item()*)"));
    check(func.args(input, empty, pos, " { 'duplicates': 'use-any' }"),
        "{1:2}", type(func, "map(xs:integer, item()*)"));
    check(func.args(input, empty, pos, " { 'duplicates': 'use-last' }"),
        "{1:2}", type(func, "map(xs:integer, item()*)"));
    check(func.args(input, empty, pos, " { 'duplicates': 'combine' }"),
        "{1:(1,2)}", type(func, "map(xs:integer, item()*)"));
    check(func.args(input, empty, pos, " { 'duplicates': op('+') }"),
        "{1:3}", type(func, "map(xs:integer, item()*)"));
    check(func.args(input, empty, pos, " { " + wrap("duplicates") + ": op('+') }"),
        "{1:3}", type(func, "map(xs:integer, item()*)"));
    error(func.args(input, empty, pos, " { 'duplicates': 'reject' }"),
        MERGE_DUPLICATE_X);
    error(func.args(input, empty, pos, " { 'duplicates': 'rejecting' }"),
        INVALIDOPTION_X_X_X_X);

    check(func.args(empty) + " => map:keys()", "", empty());
    check(func.args(1) + " => map:keys()", 1, root(Itr.class));

    check("sum(" + func.args(" 1 to 10", " string#1") + " => map:items())",
        55, type(func, "map(xs:string, xs:integer+)"));
  }

  /** Test method. */
  @Test public void contains() {
    final Function func = _MAP_CONTAINS;
    query(func.args(" {}", 1), false);
    query(func.args(_MAP_ENTRY.args(1, 2), 1), true);

    check(func.args(" {}", "true#0"), false, root(Bln.class));
    check(func.args(_MAP_ENTRY.args(1, wrap(0)), 1), true, root(func));
    check(func.args(_MAP_ENTRY.args(wrap("a"), wrap(0)), "a"), true, root(func));

    String record = "declare record local:x(x as xs:integer);";
    check(record + func.args(" local:x(" + wrap(0) + ")", "x"), true, root(Bln.class));
    check(record + func.args(" local:x(" + wrap(0) + ")", "y"), false, root(func));

    record = "declare record local:x(x as xs:integer?);";
    check(record + func.args(" local:x(" + wrap(0) + ")", "x"), true, root(Bln.class));
    check(record + func.args(" local:x(" + wrap(0) + ")", "y"), false, root(func));
  }

  /** Test method. */
  @Test public void emptyy() {
    final Function func = _MAP_EMPTY;

    query(func.args(" {}"), true);
    query(func.args(" { 1: () }"), false);
  }

  /** Test method. */
  @Test public void entries() {
    final Function func = _MAP_ENTRIES;
    query(func.args(" {}"), "");
    query(func.args(" { 1: 2 }") + " !" + _MAP_KEYS.args(" ."), 1);
    query(func.args(" { 1: 2 }") + " !" + _MAP_ITEMS.args(" ."), 2);
    query(func.args(" { 1: (2, 3) }") + " !" + _MAP_KEYS.args(" ."), 1);
    query(func.args(" { 1: (2, 3) }") + " !" + _MAP_ITEMS.args(" ."), "2\n3");
    query(func.args(" { 1: 2, 3: 4 }") + " !" + _MAP_KEYS.args(" ."), "1\n3");
    query(func.args(" { 1: 2, 3: 4 }") + " !" + _MAP_ITEMS.args(" ."), "2\n4");

    // map:entries(E) ! map:keys(.) → map:keys(E)
    final String map = " map:merge((1 to 6) ! map:entry(., (., -.)[. != 2]))";
    check(func.args(map) + " !" + _MAP_KEYS.args(" ."), "1\n2\n3\n4\n5\n6",
        empty(func), root(_MAP_KEYS));
    check("for $e in " + func.args(map) + " return " + _MAP_KEYS.args(" $e"), "1\n2\n3\n4\n5\n6",
        empty(func), root(_MAP_KEYS));
    // map:entries(E) ! map:items(.) → map:items(E)
    check(func.args(map) + " !" + _MAP_ITEMS.args(" ."), "1\n-1\n-2\n3\n-3\n4\n-4\n5\n-5\n6\n-6",
        empty(func), root(_MAP_ITEMS));
    // no rewriting: argument is not the context value
    check(func.args(map) + " !" + _MAP_KEYS.args(" map:put(., 0, 0)") + " => count()", 12,
        exists(func));
  }

  /** Test method. */
  @Test public void entry() {
    final Function func = _MAP_ENTRY;
    query("exists(" + func.args("A", "B") + ')', true);
    query("exists(" + func.args(1, 2) + ')', true);
    query("exists(" + _MAP_MERGE.args(func.args(1, 2)) + ')', true);

    check(func.args(" <_>A</_>", 0), "{\"A\":0}", empty(CElem.class), root(XQSingletonMap.class));

    error("exists(" + func.args(" ()", 2) + ')', INVTYPE_X);
    error("exists(" + func.args(" (1, 2)", 2) + ')', INVTYPE_X);
  }

  /** Test method. */
  @Test public void filter() {
    final Function func = _MAP_FILTER;
    query(func.args(" {}", " function($k, $v) { true() } "), "{}");
    query(func.args(" {}", " function($k, $v) { false() } "), "{}");

    query(func.args(" { 1: 2 }", " function($k, $v) { true() } "), "{1:2}");
    query(func.args(" { 1: 2 }", " function($k, $v) { false() } "), "{}");
    query(func.args(" { 1: 2 }", " function($k, $v) { $k = 1 } "), "{1:2}");
    query(func.args(" { 1: 2 }", " function($k, $v) { $k = 2 } "), "{}");
    query(func.args(" { 1: 2 }", " function($k, $v) { $v = 1 } "), "{}");
    query(func.args(" { 1: 2 }", " function($k, $v) { $v = 2 } "), "{1:2}");

    query(func.args(" map:merge((1 to 10) ! map:entry(., string()))",
        " function($k, $v) { $k < 2 } ") + " => map:keys()", 1);
    query(func.args(" map:merge((1 to 10) ! map:entry(., string()))",
        " function($k, $v) { $v < '2' } ") + "?* => sort()", "1\n10");
    query(func.args(" { 'abc': 'a', 'def': 'g' }", " contains#2") + "?*", "a");
    query("{ 'aba': 'a', 'abc': 'a', 'cba': 'a' }" +
        " =>" + func.args(" contains#2") +
        " =>" + func.args(" starts-with#2") +
        " =>" + func.args(" ends-with#2") +
        " => map:keys()", "aba");

    // function coercion: allow function with lower arity
    query(func.args(" { 1: 2 }", " true#0"), "{1:2}");
    // reject function with higher arity
    error(func.args(" { 'abc': 'a', 'def': 'g' }", " substring#2"), INVTYPE_X);

    query(func.args(" map:build(3 to 8)", " fn($k, $v, $p) { $p mod 5 = 0 }"), "{7:7}");
  }

  /** Test method. */
  @Test public void find() {
    final Function func = _MAP_FIND;

    // no input, empty map, empty array: no results
    check(func.args(" ()", "k"), "[]", empty(func));
    check(func.args(" {}", "k"), "[]", empty(func));
    check(func.args(" []", "k"), "[]", empty(func));

    query(func.args(" { 'k': 1 }", "k"), "[1]");
    query(func.args(" { 'k': (1, 2) }", "x"), "[]");

    // empty values
    query(func.args(" { 'k': () }", "k"), "[()]");
    query(func.args(" (1, { 'k': { 'k': 2 } }, [ [ { 'k': () } ] ])", "k") + " => array:size()", 3);
  }

  /** Test method. */
  @Test public void forEach() {
    final Function func = _MAP_FOR_EACH;

    query("(1, { 1: 2 })[. instance of map(*)] ! " +
        func.args(" .", " function($k, $v) { $v }"), 2);
    query("(1, matches#2)[. instance of function(*)] ! " +
        func.args(" { 'aa': 'a' }", " ."), true);

    query(func.args(" {}", " function($k, $v) { 1 }"), "");
    query(func.args(" { 1: 2 }", " function($k, $v) { $k+$v }"), 3);
    query(func.args(" { 'a': 1, 'b': 2 }", " function($k, $v) { $v }"), "1\n2");

    query("count(" + func.args(" map:merge((1 to 10) ! map:entry(., ()))",
        " function($k, $v) { $v }") + ')', 0);
    query("count(" + func.args(" map:merge((1 to 10) ! map:entry(., .))",
        " function($k, $v) { $v }") + ')', 10);
    query("count(" + func.args(" map:merge((1 to 10) ! map:entry(., (., .)))",
        " function($k, $v) { $v }") + ')', 20);

    check(func.args(" { 'aa': 'a' }", " matches#2"), true,
        type(func, "xs:boolean"));
    check(func.args(" { 'aa': 'a', 'bb': 'b' }", " matches#2"), "true\ntrue",
        type(func, "xs:boolean+"));

    query(func.args(" map:build(3 to 8)", " fn($k, $v, $p) { $p }"), "1\n2\n3\n4\n5\n6");

    // random access into the result must report correct positions (Iter.get)
    final String positions = func.args(" { 'a': 0, 'b': 0, 'c': 0 }", " fn($k, $v, $p) { $p }");
    query(positions + "[2]", 2);
    query("reverse(" + positions + ')', "3\n2\n1");

    // map:for-each(E, fn($k, $v) { $k }) → map:keys(E)
    final String map = " map:merge((1 to 6) ! map:entry(., (., -.)[. != 2]))";
    check(func.args(map, " fn($k, $v) { $k }"), "1\n2\n3\n4\n5\n6", empty(func), root(_MAP_KEYS));
    // map:for-each(E, fn($k, $v) { $v }) → map:items(E)
    check(func.args(map, " fn($k, $v) { $v }"), "1\n-1\n-2\n3\n-3\n4\n-4\n5\n-5\n6\n-6",
        empty(func), root(_MAP_ITEMS));
    // no rewriting: position is returned, arguments or results are coerced
    check(func.args(map, " fn($k, $v, $p) { $p }"), "1\n2\n3\n4\n5\n6", root(func));
    check(func.args(map, " fn($k as xs:double, $v) { $k }") + " ! (. instance of xs:double)",
        "true\ntrue\ntrue\ntrue\ntrue\ntrue", exists(func));
    error(func.args(map, " fn($k, $v as xs:integer) { $k }"), INVTYPE_X);
    error(func.args(map, " fn($k, $v) as xs:string { $k }"), INVTYPE_X);
    error(func.args(map, " fn($k, $v, $p, $x) { $k }"), INVARITY_X_X);

    // rewritings do not depend on the static type of the map
    check("(1, { 1: 2 })[. instance of map(*)] ! " + func.args(" .", " fn($k, $v) { $v }"), 2,
        empty(func), exists(_MAP_ITEMS));

    // map:for-each(E, fn($k) { ... }) → for-each(map:keys(E), fn($k) { ... })
    inline(true);
    check(func.args(map, " identity#1"), "1\n2\n3\n4\n5\n6", empty(func), root(_MAP_KEYS));
    check(func.args(map, " fn($k as xs:integer) { $k }"), "1\n2\n3\n4\n5\n6",
        empty(func), root(_MAP_KEYS));
    check(func.args(map, " fn($k) { $k * 2 }"), "2\n4\n6\n8\n10\n12",
        empty(func), exists(_MAP_KEYS));
    check(func.args(map, " fn() { 'x' }"), "x\nx\nx\nx\nx\nx", empty(func));
    check("for $i in (1 to 2)[. > 0] return " + func.args(map, " fn($k) { $k * $i }") +
        " => sum()", "21\n42", empty(func), exists(_MAP_KEYS));
    check(_MAP_MERGE.args(func.args(map, " fn($k) { map:entry($k, -$k) }")),
        "{1:-1,2:-2,3:-3,4:-4,5:-5,6:-6}", empty(func), exists(_MAP_KEYS));
    error(func.args(map, " fn($k as xs:string) { $k }"), INVTYPE_X);
    // no rewriting: value is accessed
    check(func.args(map, " fn($k, $v) { $k + count($v) }"), "3\n3\n5\n6\n7\n8", exists(func));

    // map:for-each(E, fn($k, $v) { () }) → ()
    check(func.args(map, " fn($k, $v) { () }"), "", empty());
    check(func.args(map, " fn($k, $v, $p) { () }"), "", empty());
    error(func.args(map, " fn($k, $v, $p, $x) { () }"), INVARITY_X_X);
  }

  /** Test method. */
  @Test public void get() {
    final Function func = _MAP_GET;
    query(func.args(" {}", 1), "");
    query(func.args(_MAP_ENTRY.args(1, 2), 1), 2);

    query(func.args(_MAP_ENTRY.args(1, 2), 3), "");
    query(func.args(_MAP_ENTRY.args(1, 2), 3, " ()"), "");
    query(func.args(_MAP_ENTRY.args(1, 2), 3, " (4, 5)"), "4\n5");

    check(func.args(" {}", "true#0"), "", empty());
    check(func.args(_MAP_ENTRY.args(1, wrap(0)), 1), 0, root(func));
    check(func.args(_MAP_ENTRY.args(wrap("a"), wrap(0)), "a"), 0, root(func));

    String record = "declare record local:x(x as xs:integer);";
    check(record + func.args(" local:x(" + wrap(0) + ")", "x"), 0,
        type(ShapeGet.class, "xs:integer"));
    check(record + func.args(" local:x(" + wrap(0) + ")", "y"), "", root(func));

    record = "declare record local:x(x as xs:integer?);";
    check(record + func.args(" local:x(" + wrap(0) + ")", "x"), 0,
        type(ShapeGet.class, "xs:integer?"));
    check(record + func.args(" local:x(" + wrap(0) + ")", "y"), "", root(func));

    // preserve side effects of a nondeterministic map
    final String ndt = " (" + MESSAGE.args("m") + ", { 'a': 1 })";
    check(func.args(ndt, "b"), "", root(VOID), exists(MESSAGE));
    check(func.args(ndt, "b", " 'D'"), "D", exists(VOID), exists(MESSAGE));
    // ... also on the key-type mismatch path
    check(func.args(" (" + MESSAGE.args("m") + ", { 1: 'a' })", "y"), "",
        root(VOID), exists(MESSAGE));

    // $map(KEY) → map:get($map, KEY)
    record = "declare record local:x(x as xs:integer);";
    check("(" + _MAP_ENTRY.args(1, wrap(0)) + ")(1)", 0, root(func));
    check(record + "local:x(" + wrap(0) + ")('x')", 0, type(ShapeGet.class, "xs:integer"));
    // keep the call if a strict record may lack the key
    check("(" + _MAP_ENTRY.args(" string(" + wrap("a") + ")", wrap(0)) + ")('a')", 0,
        empty(func));
    error(record + "local:x(" + wrap(0) + ")('y')", RECORDFIELD_X);
  }

  /** Test method. */
  @Test public void items() {
    final Function func = _MAP_ITEMS;

    query(func.args(" {}"), "");
    query(func.args(" { 1: 2 }"), 2);
    query(func.args(" { 1: (2, 3) }"), "2\n3");
    query(func.args(" { 1: 2, 3: 4 }"), "2\n4");

    // several shapes: the number of fields must not be taken as the size of each step input
    query("let $s := { 'a': 1, 'b': <b/> } return count("
        + func.args(" { 'x': $s, 'y': $s }") + "/*)", 4);
  }

  /** Test method. */
  @Test public void keys() {
    final Function func = _MAP_KEYS;
    query("for $i in " + func.args(
        _MAP_MERGE.args(" for $i in 1 to 3 return " +
        _MAP_ENTRY.args(" $i", " $i+1"))) + " order by $i return $i", "1\n2\n3");
    query("let $map := " + _MAP_MERGE.args(" for $i in 1 to 3 return " +
        _MAP_ENTRY.args(" $i", " $i + 1")) +
        "for $k in " + func.args(" $map") + " order by $k return " +
        _MAP_GET.args(" $map", " $k"), "2\n3\n4");

    // keys of maps built with map:put are typed
    final String map = "fold-left(1 to 5, {}, fn($m, $i) { " +
        _MAP_PUT.args(" $m", " $i", true) + " })";
    query(_INSPECT_TYPE.args(" " + func.args(" " + map)), "xs:integer+");
    query(_INSPECT_TYPE.args(" " + func.args(" " + _MAP_PUT.args(" " + map, "a", 1))),
        "xs:anyAtomicType+");
  }

  /** Test method. */
  @Test public void merge() {
    // no entry
    final Function func = _MAP_MERGE;

    // large first map, more than two maps: incremental update
    final String large =
        " map:build(1 to 100, value := fn { . + " + _RANDOM_INTEGER.args(1) + " })";
    final String maps = " (" + large + ", { 101: 'x' }, { 1: 'a' }, { 1: 'b' })";
    query(func.args(maps) + " => map:size()", 101);
    query(func.args(maps) + " => map:keys() => foot()", 101);
    query(func.args(maps) + "?1", 1);
    query(func.args(maps, " { 'duplicates': 'use-last' }") + "?1", "b");
    query(func.args(maps, " { 'duplicates': 'combine' }") + "?1", "1\na\nb");
    query("fold-left(1 to 20_000, {}, fn($m, $i) { " +
        func.args(" ($m, { $i: 1 }, { -$i: 1 })") + " }) => map:size()", 40_000);

    query("exists(" + func.args(" ()") + ')', true);
    checkSize(_MAP_ENTRY.args(1, 2), 1);
    checkSize(func.args(" ()"), 0);
    // single entry
    query("exists(" + func.args(" { 'a': 'b' }") + ')', true);
    checkSize(func.args(" { 'a': 'b' }"), 1);
    // single entry
    query("exists(" + func.args(" { 'a': 'b', 'b': 'c' }") + ')', true);
    checkSize(func.args(" { 'a': 'b', 'b': 'c' }"), 2);

    query(func.args(" ({ xs:time('01:01:01'): '' }, { xs:time('01:01:01+01:00'): '' })"));

    // duplicates option
    query(func.args(" ({ 1: 2 }, { 1: 3 })") + "(1)", 2);
    query(func.args(" ({ 1: 2 }, { 1: 3 })",
        " { 'duplicates': 'use-first' }") + "(1)", 2);
    query(func.args(" ({ 1: 2 }, { 1: 3 })",
        " { 'duplicates': 'use-last' }") + "(1)", 3);
    query(func.args(" ({ 1: 2 }, { 1: 3 })",
        " { 'duplicates': 'combine' }") + "(1)", "2\n3");
    error(func.args(" ({ 1: 2 }, { 1: 3 })",
        " { 'duplicates': 'reject' }") + "(1)",
        MERGE_DUPLICATE_X);

    // E ! map:entry(K, V): entries are added without creating single maps
    final String entries = " (1 to 6) ! map:entry(. mod 3, .)";
    query(func.args(entries), "{1:1,2:2,0:3}");
    query(func.args(entries, " { 'duplicates': 'combine' }"), "{1:(1,4),2:(2,5),0:(3,6)}");
    query(func.args(entries, " { 'duplicates': fn($a, $b) { $a + $b } }"), "{1:5,2:7,0:9}");
    error(func.args(entries, " { 'duplicates': 'reject' }"), MERGE_DUPLICATE_X);
    query(func.args(" (1 to 6)[. > 6] ! map:entry(., .)"), "{}");
    query(func.args(" (1 to 6)[. = 6] ! map:entry(., ())"), "{6:()}");
    query(func.args(" (1 to 2) ! map:entry('a', .)"), "{\"a\":1}");
    query("(7, 8) ! (" + func.args(" (1 to 2)[. < 7] ! map:entry(., .)") + " => map:size(), .)",
        "2\n7\n2\n8");
    error(func.args(" (1 to 6) ! map:entry((., .)[. > 3], .)"), INVTYPE_X);

    // map:for-each(E, fn($k, $v) { map:entry($k, V) }): values are replaced in a single step
    final Function each = _MAP_FOR_EACH;
    final String map = " map:build(1 to 3)";
    query(func.args(each.args(map, " fn($k, $v) { map:entry($k, $v * 2) }")), "{1:2,2:4,3:6}");
    query(func.args(each.args(map, " fn($k, $v) { { $k: () } }")), "{1:(),2:(),3:()}");
    query(func.args(each.args(map, " fn($k, $v, $p) { map:entry($k, $p + $v) }"),
        " { 'duplicates': 'reject' }"), "{1:2,2:4,3:6}");
    query("map:size(" + func.args(each.args(" map:build(1 to 100)",
        " fn($k, $v) { map:entry($k, -$v) }")) + ')', 100);
    query(func.args(each.args(" map:build((1 to 3)[. > 3])",
        " fn($k, $v) { map:entry($k, $v) }")), "{}");
    // captured values and context
    query("for $i in (1 to 2)[. > 0] return " + func.args(each.args(map,
        " fn($k, $v) { map:entry($k, $v * $i) }")), "{1:1,2:2,3:3}\n{1:2,2:4,3:6}");
    query("(5, 6) ! (let $c := . return " + func.args(each.args(map,
        " fn($k, $v) { map:entry($k, $v + $c) }")) + "(1), .)", "6\n5\n7\n6");
    // result can be updated
    query(func.args(each.args(map, " fn($k, $v) { map:entry($k, $v) }")) +
        " => map:put(1, 'x') => map:remove(2)", "{1:\"x\",3:3}");
    // other keys, coerced keys, other results
    query(func.args(each.args(map, " fn($k, $v) { map:entry($v mod 2, $k) }")), "{1:1,0:2}");
    query(func.args(each.args(map, " fn($k, $v) { map:entry($v, $k) }")), "{1:1,2:2,3:3}");
    query(_MAP_KEYS.args(func.args(each.args(map,
        " fn($k as xs:double, $v) { map:entry($k, $v) }"))) + " ! (. instance of xs:double)",
        "true\ntrue\ntrue");
    query(func.args(each.args(map, " fn($k, $v) { if($v > 1) { map:entry($k, $v) } }")),
        "{2:2,3:3}");
    error(func.args(each.args(map, " fn($k as xs:string, $v) { map:entry($k, $v) }")), INVTYPE_X);
    error(func.args(each.args(map, " fn($k, $v) { map:entry($k, $v + 'a') }")),
        CALCTYPE_X_X_X_X_X);

    // GH-1543
    query("map:for-each(" + func.args(" ({ 'a': () }, { 'a': () })") +
        ", function($k, $v) { () })", "");
    query("map:for-each(" + func.args(" ({ 'a': () }, { 'a': () })",
        " { 'duplicates': 'combine' }") + ", function($k, $v) { () })", "");
    query("map:for-each(" + func.args(" ({ 'a': () }, { 'a': () })",
        " { 'duplicates': 'use-first' }") + ", function($k, $v) { () })", "");
    query("map:for-each(" + func.args(" ({ 'a': () }, { 'b': () })") +
        ", function($k, $v) { $v })", "");
    query("map:for-each(" + func.args(" ({ 'a': () }, { 'b': () })",
        " { 'duplicates': 'combine' }") + ", function($k, $v) { $v })", "");
    query("map:for-each(" + func.args(" ({ 'a': () }, { 'b': () })",
        " { 'duplicates': 'use-first' }") + ", function($k, $v) { $v })", "");

    // GH-1561
    final String arg1 = " ({ 'A': 'a' }, { 'A': 'a', 'B': 'b' })";
    query("map:size(" + func.args(arg1) + ")", 2);
    query("map:size(" + func.args(arg1, " { 'duplicates': 'use-first' }") + ")", 2);
    query("map:size(" + func.args(arg1, " { 'duplicates': 'use-last' }") + ")", 2);
    query("map:size(" + func.args(arg1, " { 'duplicates': 'combine' }") + ")", 2);

    // GH-1602
    query("let $_ := 'duplicates' return " + func.args(" { 0:1 }",
        " { 'duplicates': $_ }") + "?0", 1);

    check(func.args(" { 1: <a/> }") + "?1", "<a/>", empty(func));
    check(func.args(" ({ 1: <a/> }, {})") + "?1", "<a/>", empty(func));
    check(func.args(" ({ 1: <a/> }, {})") + "?*", "<a/>", empty(func));

    // the result is no record
    final String record = "declare record local:x(x); ";
    query(record + func.args(" local:x(1)") + " instance of local:x", false);
    query(record + func.args(" local:x(" + wrap(1) + ")") + " instance of local:x", false);
    query(record + func.args(" (local:x(" + wrap(1) + "), { 'x': 2 })") +
        " instance of record(*)", false);
    query("let $r as record(x) := { 'x': " + wrap(1) + " } return " + func.args(" $r") +
        "?y", "");
    // the fields of a record are preserved
    query(record + func.args(" local:x(" + wrap(1) + ")") + "?x", 1);
    query(record + func.args(" local:x(" + wrap(1) + ")") + " => map:size()", 1);

    // GH-1954
    query(func.args(" if (<a/>/text()) then {} else ()") + " ! map:keys(.)", "");

    // entry order is preserved
    query(func.args(" (map:entry(1, <a/>), { 1: <b/> })") + "?*", "<a/>");
    query("map:keys(" + func.args(" ({ 'a': " + wrap(1) + " }, { 'b': " + wrap(2) + " })") +
        ")", "a\nb");

    query(func.args(" ({ 1: <x/> })"), "{1:<x/>}");
    query(func.args(" ({ 1: <x/> }, { 1: <y/> })"), "{1:<x/>}");
    query(func.args(" ({ 1: <x/> }, { 1: <y/> })[name(?*) = 'x']"), "{1:<x/>}");
    query(func.args(" ({ 1: <x/> }, { 1: <y/> })[name(?*) = 'z']"), "{}");

    final String input = " ({ 1: 2 }, { 1: " + wrap(3) + " cast as xs:integer })";
    query(func.args(input, " { 'duplicates': op('*') }"), "{1:6}");

    check(func.args(input),
        "{1:2}", type(func, "map(xs:integer, xs:integer)"));
    check(func.args(input, " { 'duplicates': 'use-first' }"),
        "{1:2}", type(func, "map(xs:integer, xs:integer)"));
    check(func.args(input, " { 'duplicates': 'use-any' }"),
        "{1:3}", type(func, "map(xs:integer, xs:integer)"));
    check(func.args(input, " { 'duplicates': 'use-last' }"),
        "{1:3}", type(func, "map(xs:integer, xs:integer)"));
    check(func.args(input, " { 'duplicates': 'combine' }"),
        "{1:(2,3)}", type(func, "map(xs:integer, xs:integer+)"));
    check(func.args(input, " { 'duplicates': op('+') }"),
        "{1:5}", type(func, "map(xs:integer, xs:anyAtomicType?)"));
    check(func.args(input, " { " + wrap("duplicates") + ": op('+') }"),
        "{1:5}", type(func, "map(xs:integer, item()*)"));
    error(func.args(input, " { 'duplicates': 'reject' }"),
        MERGE_DUPLICATE_X);
    error(func.args(input, " { 'duplicates': 'rejecting' }"),
        INVALIDOPTION_X_X_X_X);

    check(func.args(" {}") + " => map:keys()", "", empty());
    check(func.args(" { 1: 2 }") + " => map:keys()", 1, root(Itr.class));

    inline(true);
    try {
      check(func.args(input, " { 'duplicates': op('+') }"),
          "{1:5}", type(func, "map(xs:integer, xs:integer)"));
      check(func.args(input, " { 'duplicates': op(',') }"),
          "{1:(2,3)}", type(func, "map(xs:integer, xs:integer+)"));
    } finally {
      inline(false);
    }
  }

  /**
   * Regression tests for {@code map:merge(...)} in the presence of hash collisions.
   */
  @Test public void gh1779() {
    final Function func = _MAP_MERGE;
    final Str[] keys = { Str.get("DENW21AL100077Hs"), Str.get("DENW21AL100076i5"),
        Str.get("DENW21AL100076hT") };
    assertEquals(keys[0].hashCode(), keys[1].hashCode());
    assertEquals(keys[1].hashCode(), keys[2].hashCode());

    final String mapAB = Util.info("{ '%': %, '%': % }", keys[0], 1, keys[1], 1);
    final String mapABC = Util.info("{ '%': %, '%': %, '%': % }",
        keys[0], 2, keys[2], 2, keys[1], 2);
    // use-first
    query(
        DEEP_EQUAL.args(
            func.args(" (" + mapAB + "," + mapABC + ")", " { 'duplicates': 'use-first' }"),
            Util.info(" { '%': %, '%': %, '%': % }", keys[0], 1, keys[1], 1, keys[2], 2)
        ),
        true
    );
    query(
        DEEP_EQUAL.args(
            func.args(" (" + mapABC + "," + mapAB + ")", " { 'duplicates': 'use-first' }"),
            Util.info(" { '%': %, '%': %, '%': % }", keys[0], 2, keys[1], 2, keys[2], 2)
        ),
        true
    );
    // use-last
    query(
        DEEP_EQUAL.args(
            func.args(" (" + mapAB + "," + mapABC + ")", " { 'duplicates': 'use-last' }"),
            Util.info(" { '%': %, '%': %, '%': % }", keys[0], 2, keys[1], 2, keys[2], 2)
        ),
        true
    );
    query(
        DEEP_EQUAL.args(
            func.args(" (" + mapABC + "," + mapAB + ")", " { 'duplicates': 'use-last' }"),
            Util.info(" { '%': %, '%': %, '%': % }", keys[0], 1, keys[1], 1, keys[2], 2)
        ),
        true
    );
    // merge
    query(
        DEEP_EQUAL.args(
            func.args(" (" + mapAB + "," + mapABC + ")", " { 'duplicates': 'combine' }"),
            Util.info(" { '%': (%, %), '%': (%, %), '%': % }",
                keys[0], 1, 2, keys[1], 1, 2, keys[2], 2)
        ),
        true
    );
    query(
        DEEP_EQUAL.args(
            func.args(" (" + mapABC + "," + mapAB + ")", " { 'duplicates': 'combine' }"),
            Util.info(" { '%': (%, %), '%': (%, %), '%': % }",
                keys[0], 2, 1, keys[1], 2, 1, keys[2], 2)
        ),
        true
    );
  }

  /** Test method. */
  @Test public void put() {
    // no entry
    final Function func = _MAP_PUT;
    checkSize(func.args(" {}", 1, 2), 1);
    checkSize(func.args(" {}", "a", "b"), 1);
    checkSize(func.args(" { 'a': 'b' }", "c", "d"), 2);
    checkSize(func.args(" { 'a': 'b' }", "c", "d"), 2);

    query(func.args(" { xs:time('01:01:01'): 'b' }", "xs:time('01:01:02+01:00')", 1));

    check(func.args(" { <?_ 1?>: 2, 3: 4 }", " <_>5</_>", 6) + "?* => sort()",
        "2\n4\n6", empty(CElem.class));

    query("deep-equal(" + func.args(" { 0: 1 }", -1, 2) + ", { 0: 1, -1: 2 })", true);

    check(func.args(_MAP_ENTRY.args(1, wrap(0)), 1, " true#0"), "{1:fn:true#0}",
        type(func, "map(xs:integer, item())"));
    check(func.args(_MAP_ENTRY.args(1, wrap(0)), "a", 0), "{1:\"0\",\"a\":0}",
        type(func, "map(xs:anyAtomicType, xs:anyAtomicType)"));

    // labeled record types are lower bounds: records of extending types have additional fields
    final String record = "declare record local:x(x as xs:integer);";
    final String any = "map(xs:string, item()*)";
    check(record + func.args(" local:x(" + wrap(0) + ")", "x", 1), "{\"x\":1}",
        type(func, any));
    check(record + func.args(" local:x(" + wrap(0) + ")", "x", "y"), "{\"x\":\"y\"}",
        type(func, any));
    check(record + func.args(" local:x(" + wrap(0) + ")", "y", 2), "{\"x\":0,\"y\":2}",
        type(func, any));

    // shapes of maps are updated
    check(func.args(" { 'x': " + wrap(0) + " }", "x", 1), "{\"x\":1}",
        type(ShapeSet.class, "record(x as xs:integer)"), shape(ShapeSet.class, "x"));
    check(func.args(" { 'x': " + wrap(0) + " }", "y", 2), "{\"x\":\"0\",\"y\":2}",
        type(func, "record(x as xs:untypedAtomic, y as xs:integer)"));
  }

  /** Test method. */
  @Test public void remove() {
    final Function func = _MAP_REMOVE;
    checkSize(func.args(_MAP_ENTRY.args(1, 2), 1), 0);
    // duplicate keys: map:remove($map, replicate(1, 3)) → map:remove($map, 1)
    check(func.args(" { 1: 2, 3: 4 }", REPLICATE.args(" random:integer(1) + 1", 3)), "{3:4}",
        empty(REPLICATE));

    check("map:remove({}, 'x')", "{}", root(XQTrieMap.class));

    check(func.args(_MAP_ENTRY.args(1, wrap(0)), 1), "{}",
        type(func, "map(xs:integer, xs:untypedAtomic)"));
    check(func.args(_MAP_ENTRY.args(1, wrap(0)), "a"), "{1:\"0\"}",
        empty(func));

    // labeled record types are lower bounds: records of extending types have additional fields
    final String record = "declare record local:x(x as xs:integer);";
    check(record + func.args(" local:x(" + wrap(0) + ")", "x"), "{}",
        root(func));
    check(record + func.args(" local:x(" + wrap(0) + ")", "y"), "{\"x\":0}",
        root(func));
    // the only field of a shape is removed
    check(func.args(" { 'x': " + wrap(0) + " }", "x"), "{}", root(XQTrieMap.class));

    // the result is no record, even if nothing is removed
    query(record + func.args(" local:x(1)", "y") + " instance of local:x", false);
    query(record + func.args(" local:x(1)", " ('y', 'z')[" + wrap(0) + " = 1]") +
        " instance of record(*)", false);

    // GH-2438
    query("let $f := fn($map) { fold-left(map:keys($map), $map, map:remove#2) } " +
        "return $f({ 'a': () })", "{}");
    // GH-2615
    query("{ 'aa': 1, 'bb': 2, 'cc': 3 } => map:remove('aa') => map:remove('bb')", "{\"cc\":3}");
    query("{ 'aa': 1, 'bb': 2, 'cc': 3 } => map:remove('aa') => map:remove('cc')", "{\"bb\":2}");
    query("{ 'aa': 1, 'bb': 2, 'cc': 3 } => map:remove('bb') => map:remove('cc')", "{\"aa\":1}");
  }

  /** Test method. */
  @Test public void size() {
    final Function func = _MAP_SIZE;

    query("{ (1 to 6) ! { .: . }[?* = 1] } =>" + func.args(), 1);

    check("declare record local:coord(x, y); local:coord(1, 2) =>" + func.args(), 2, root(func));
    check("({}," + opaque("<a/>") + "/*) =>" + func.args(), 0, root(func));
    // record(*): the number of fields is unknown
    query("declare record local:r(a); declare record local:s(a, b);"
        + " declare %basex:inline(0) function local:f($m as map(xs:string, record(*))) {"
        + " map:get($m, 'x', local:r(1)) => map:size() }; local:f({ 'x': local:s(1, 2) })", 2);

    check("map:build(1 to 1_000_000_000) =>" + func.args(), 1_000_000_000, root(Itr.class));

    check(func.args(" {}"), 0, root(Itr.class));
    check(func.args(" { 'a': <a/> }"), 1, root(Itr.class));
    check(func.args(" { " + wrap("a") + ": <a/> }"), 1, root(Itr.class));
    // the key must be a single item
    query(func.args(" { (1 to 2)[. > " + wrap(1) + "]: <a/> }"), 1);
    error(func.args(" { (1 to 2)[. > " + wrap(0) + "]: <a/> }"), INVTYPE_X);
    error(func.args(" { (1 to 2)[. > " + wrap(2) + "]: <a/> }"), INVTYPE_X);
    check(func.args(" { " + wrap("a") + ": <a/>, 1: 2 }"), 2, root(Itr.class));
    query(func.args(" { (1 to 2)[. > " + wrap(1) + "]: <a/>, 'a': 2 }"), 2);
    error(func.args(" { (1 to 2)[. > " + wrap(0) + "]: <a/>, 'a': 2 }"), INVTYPE_X);
    error(func.args(" { (1 to 2)[. > " + wrap(2) + "]: <a/>, 'a': 2 }"), INVTYPE_X);
    check("{} => map:put('a', <a/>) => map:put('b', <b/>) =>" + func.args(), 2, root(Itr.class));
    check("{ 'a': 1, 'b': <b/> } => map:put('a', <a/>) =>" + func.args(), 2, root(Itr.class));

    // record constructor calls are only rewritten to constructors if they are inlined
    inline(true);
    check("declare record local:p(a, b); local:p(1, <b/>) => map:put('a', <a/>) =>"
        + func.args(), 2, root(Itr.class));
    inline(false);
  }

  /**
   * Derives many maps from one shared base map in parallel and checks that the insertion order of
   * each result stays consistent. Regression: the order tracking mutated a shared key array in
   * place, so concurrent {@code map:put} calls on a shared map could leak keys between results.
   */
  @Test @Timeout(60) public void concurrentPut() {
    query("""
let $base := fold-left(1 to 8, {}, fn($m, $i) { map:put($m, 'b' || $i, $i) })
return sum(
  for $rep in 1 to 8
  return count(
    xquery:fork-join(
      for $k in 1 to 64
      return fn() {
        let $m := fold-left(1 to 40, $base, fn($mm, $j) { map:put($mm, `t{ $k }_{ $j }`, $j) })
        let $ks := map:keys($m) ! string(.)
        return
          if(count($ks) ne map:size($m) or (some $x in $ks
             satisfies starts-with($x, 't') and not(starts-with($x, 't' || $k || '_'))))
          then 1 else ()
      }
    )
  )
)""", 0);
  }

  /** Insertion-order and key-equality semantics that are visible at the XQuery level. */
  @Test public void order() {
    // same-key deduplication: the second entry overwrites, size stays 1
    query("map:put(map:put({}, xs:double('NaN'), 1), xs:double('NaN'), 2) => map:size()", 1);
    query("map:put(map:put({}, xs:double('NaN'), 1), xs:double('NaN'), 2)(xs:double('NaN'))", 2);
    query("map:put(map:put({}, xs:double('0'), 1), xs:double('-0'), 2) => map:size()", 1);
    query("map:put(map:put({}, 1, 'a'), 1.0e0, 'b') => map:size()", 1);
    query("map:put({}, 1, 'a')(1.0e0)", "a");
    query("map:put({}, 1.0e0, 'a')(1)", "a");

    // xs:anyURI is the same key as xs:string
    query("map:contains({ 'a': 1 }, xs:anyURI('a'))", true);
    query("map:put(map:put({}, xs:anyURI('a'), 1), 'a', 2) => map:size()", 1);

    // distinct large integers do not collide; Integer.MIN_VALUE is a usable key
    query("map:put(map:put({}, 4294967297, 'a'), 1, 'b') => map:size()", 2);
    query("empty(map:put({}, 4294967297, 'a')(1))", true);
    query("map:put({}, -2147483648, 'x')(-2147483648)", "x");
    query("map:merge((map { -2147483648: 'x' }, map { 7: 'y' }))(-2147483648)", "x");

    // insertion order: merge keeps the first position, uses the last value
    query("map:keys(map:merge((map { 1: 1 }, map { 2: 2 }, map { 1: 3 }), "
        + "map { 'duplicates': 'use-last' }))", "1\n2");
    // filter preserves relative order
    query("map:keys(map:filter(map:build(1 to 10, fn($k) { $k }, fn($k) { $k }), "
        + "fn($k, $v) { $v mod 2 = 0 }))", "2\n4\n6\n8\n10");
    // for-each visits in insertion order
    query("string-join(map:for-each({} => map:put('z', 1) => map:put('a', 2) => map:put('m', 3), "
        + "fn($k, $v) { $k }))", "zam");
    // JSON serialization preserves insertion order
    query("serialize({} => map:put('z', 1) => map:put('a', 2) => map:put('m', 3), "
        + "map { 'method': 'json' })", "{\"z\":1,\"a\":2,\"m\":3}");

    // deep-equal: the map-order option makes the comparison order-sensitive
    query("let $a := {} => map:put('x', 1) => map:put('y', 2) "
        + "let $b := {} => map:put('y', 2) => map:put('x', 1) "
        + "return (deep-equal($a, $b), deep-equal($a, $b, map { 'map-order': true() }))",
        "true\nfalse");
  }

  /**
   * Counts the map entries.
   * @param query query string
   * @param count expected number of entries
   */
  private static void checkSize(final String query, final int count) {
    query(_MAP_SIZE.args(' ' + query), count);
  }
}
