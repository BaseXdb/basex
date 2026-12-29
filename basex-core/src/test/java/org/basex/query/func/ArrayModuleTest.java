package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;

import org.basex.*;
import org.basex.query.expr.*;
import org.basex.query.expr.constr.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.junit.jupiter.api.*;

/**
 * This class tests the functions of the Array Module.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ArrayModuleTest extends SandboxTest {
  /** Months. */
  private static final String MONTHS = " ('January', 'February', 'March', 'April', 'May', "
      + "'June', 'July', 'August', 'September', 'October', 'November', 'December')";
  /** Array with two members that is not pre-evaluated at compile time. */
  private static final String ARRAY = " array { (1 to 3)[. > " + wrap(1) + "] }";

  /** Test method. */
  @Test public void append() {
    final Function func = _ARRAY_APPEND;
    query(func.args(" [ ]", " ()"), "[()]");
    query(func.args(" [ () ]", " ()"), "[(),()]");
    query(func.args(" [ ]", 1), "[1]");
    query(func.args(" [ 1 ]", 2), "[1,2]");
    query(func.args(" [ 1, 2, 3 ]", " (4, 5)"), "[1,2,3,(4,5)]");

    check(func.args(" [ 1 ]", "x"), "[1,\"x\"]",
        type(ItemArray.class, "array(xs:anyAtomicType)"), type(ItemSeq.class, "xs:anyAtomicType+"));
  }

  /** Test method. */
  @Test public void emptyy() {
    final Function func = _ARRAY_EMPTY;

    query(func.args(" [ ]"), true);
    query(func.args(" array { () }"), true);
    query(func.args(" [ () ]"), false);
    query(func.args(" [ 1 ]"), false);
  }

  /** Test method. */
  @Test public void filter() {
    final Function func = _ARRAY_FILTER;
    query("([ 1 ], 1)[. instance of array(*)] ! " + func.args(" .",
        " function($a) { true() }"), "[1]");

    query(func.args(" [ 1]", " function($a) { true() }"), "[1]");
    query(func.args(" [ 1]", " function($a) { false() }"), "[]");
    query(func.args(" [ 1, -2 ]", " function($a) { $a > 0 }"), "[1]");
    query(func.args(" [ 0, 1 ]", " boolean#1"), "[1]");

    query(func.args(" array { 2 to 7 }", " op('=')"), "[]");
    query(func.args(" array { 1 to 9 }", " op('=')"), "[1,2,3,4,5,6,7,8,9]");
    query(func.args(" array { reverse(1 to 9) }", " op('=')"), "[5]");
  }

  /** Test method. */
  @Test public void flatten() {
    final Function func = _ARRAY_FLATTEN;

    // array:flatten(array { E }) → array:flatten(E), array:flatten([ E ]) → array:flatten(E)
    final String rnd = " " + _RANDOM_INTEGER.args(1);
    check(func.args(" array {" + rnd + " to 2 }"), "0\n1\n2", empty(func));
    check(func.args(" [ (" + rnd + ", 2) ]"), "0\n2", empty(func));
    check(func.args(" array { [" + rnd + "], 2 }"), "0\n2", empty(CItemArray.class));

    query(func.args(" [ 1, 2 ]"), "1\n2");
    query(func.args(" ([ 1 ], [ 2 ])"), "1\n2");
    query(func.args(" for $c in (1, 2) return [ $c ]"), "1\n2");
    query(func.args(" [ for $c in (1, 2) return [ $c ] ]"), "1\n2");
    query("head(" + func.args(" 1 to 1000000000000") + ')', "1");
    query(func.args(" array { 1 to 100000 }") + "[last()]", "100000");

    // check that the input sequence is evaluated lazily
    query(func.args(" ([ 1, [ [ 2 ] ] ], [ 3 ], error())") + "[3]", "3");
    error("declare %basex:inline(0) function local:value($val) { $val };"
        + "local:value(array:flatten(([ 1, [ [ 2 ] ] ], [ 3 ], error())))[3]", FUNERR1);

    // some more complex tests for the iterative variant using a complex, deeply nested array
    final String nested = "let $nested := "
        + "  fold-left(1 to $n, [ 0 ], function($seq, $i) { "
            + _ARRAY_APPEND.args(" $seq", " [ $seq, $i ]") + " }) ";
    // each distinct value `x` should occur `2^(10 - x)` times
    query("let $n := 10 "
        + nested
        + "for $v at $p in " + func.args(" $nested") + " "
        + "group by $v "
        + "order by $v descending "
        + "return count($p)",
        "1\n2\n4\n8\n16\n32\n64\n128\n256\n512\n1024");
    // the first occurrence of `x` should be at position `2^(x + 1) - 1`
    query("let $n := 10 "
        + nested
        + "return fold-left(" + func.args(" $nested") + ", [ (), 0 ], function($acc, $v) {"
        + "  let $seq := $acc(1),"
        + "      $idx := $acc(2) + 1"
        + "  return ("
        + "    if(count($seq) gt $v) then [ $seq, $idx ]"
        + "    else [ ($seq, $idx), $idx ]"
        + "  )"
        + "})(1)",
        "1\n3\n7\n15\n31\n63\n127\n255\n511\n1023\n2047");
    // the flattened result should be the same as that of a reference implementation
    query("declare function local:flatten($seq) {"
        + "  for $it in $seq"
        + "  return typeswitch($it)"
        + "    case array(*) return local:flatten($it?*)"
        + "    default return $it"
        + "};"
        + "let $n := 13 "
        + nested
        + "return deep-equal("
        + "  for $it in " + func.args(" $nested")
        + "  where " + _RANDOM_DOUBLE.args() + " le 1"
        + "  return $it,"
        + "  local:flatten($nested)"
        + ")",
        "true");
  }

  /** Test method. */
  @Test public void foldLeft() {
    final Function func = _ARRAY_FOLD_LEFT;
    query(func.args(" [ 1, 2 ]", 0, " function($a, $b) { $a + $b }"), 3);
    query(func.args(" array { 1 to 6 }", "ok", " fn($r, $i, $p) { $r[$i = $p] }"), "ok");
    query(func.args(" array { 2 to 7 }", "-", " fn($r, $i, $p) { $r[$i = $p] }"), "");

    // result types: non-empty arrays never return the initial value
    check(func.args(" array { 1, <_>2</_> }", " ()", " fn($a, $b) { $a, string($b) }") +
        " => exists()", true, root(Bln.class));
    check(func.args(" array { <_>2</_>[. = 1] }", " ()", " fn($a, $b) { $a, string($b) }") +
        " => exists()", false, root(EXISTS));
    query("let $i := random:integer(2) + 1 return " + func.args(" array { <_>2</_>[. = 1] }",
        "x", " (fn($a, $b) { abs($b) }, fn($a, $b) { abs($b) })[$i]") +
        " instance of xs:numeric", false);

    // unknown array type: members may be sequences
    query("declare %basex:inline(0) function local:f($i as item()*) as item()* { $i }; " +
        func.args(" local:f([ (1, 2), () ])", " ()", " fn($r, $m) { $r, count($m) }"), "2\n0");

    // early exits: recognized patterns
    query(func.args(" array { 1 to 100 }", 0,
        " fn($r, $v) { if($r >= 10) then $r else $r + $v }"), 10);
    query(func.args(" array { 1 to 100 }", " ()",
        " fn($r, $v) { $r otherwise $v[. = 42] }"), 42);

    // flattened folds: appended and added values
    inline(true);
    final String array = " array { 1 to 100 } => array:put(2, (1, 2))";
    check(func.args(array, " ()", " fn($r, $m) { $r, count($m) }") + "[position() < 4]",
        "1\n2\n1", empty(func));
    check(func.args(array, " ()", " fn($r, $m) { count($m), $r }") + "[last() - 1]", 2,
        empty(func));
    check(func.args(array, 0, " fn($r, $m) { $r + count($m) }"), 101, empty(func));
  }

  /** Test method. */
  @Test public void foldRight() {
    final Function func = _ARRAY_FOLD_RIGHT;
    query(func.args(" [ 1, 2 ]", " ()", " function($a, $b) { $b, $a }"), "2\n1");
    query(func.args(" array { 1 to 6 }", "ok", " fn($i, $r, $p) { $r[$i = 7 - $p] }"), "ok");
    query(func.args(" array { 2 to 7 }", "-", " fn($i, $r, $p) { $r[$i = $p] }"), "");

    // early exits: check the exit condition before the first call
    query(func.args(" array { 1 to 5 }", 100,
        " fn($v, $r) { if($r >= 10) then $r else $r + $v }"), 100);

    // early exits: recognized patterns
    query(func.args(" array { 1 to 100 }", " ()",
        " fn($v, $r) { $r otherwise $v[. = 42] }"), 42);
    query("for $n in (10, 200)[. > 0] return " + func.args(" array { 1 to 100 }", 0,
        " fn($v, $r) { if($r >= $n) then $r else $r + $v }"), "100\n297");

    // flattened folds: appended values
    inline(true);
    final String array = " array { 1 to 100 } => array:put(2, (1, 2))";
    check(func.args(array, " ()", " fn($m, $r) { count($m), $r }") + "[position() < 4]",
        "1\n2\n1", empty(func));
    check(func.args(array, " ()", " fn($m, $r) { $r, count($m) }") + "[last() - 1]", 2,
        empty(func));
  }

  /** Test method. */
  @Test public void foot() {
    final Function func = _ARRAY_FOOT;

    query(func.args(" [ 1 ]"), 1);
    query(func.args(" array { 1 to 5 }"), 5);
    query(func.args(" [ 1, 2 to 3 ]"), "2\n3");

    error(func.args(" [ ]"), ARRAYEMPTY);
  }

  /** Test method. */
  @Test public void forEach() {
    final Function func = _ARRAY_FOR_EACH;
    query("([ 2 ], 2)[. instance of array(*)] ! " +
        func.args(" .", " function($a) { $a * $a }"), "[4]");
    query("(1, not#1)[. instance of function(*)] ! " +
        func.args(" [ 1 ]", " ."), "[false()]");

    query(func.args(" [ ]", " function($a) { $a }"), "[]");
    query(func.args(" [ 1 ]", " function($a) { $a }"), "[1]");
    query(func.args(" [ 1, 2 ]", " function($a) { $a + 1 }"), "[2,3]");
    query(func.args(" [ 1, 2, 3 ]", " function($a) { () }"), "[(),(),()]");

    query(func.args(" [ 5 ]", " op('*')"), "[5]");
    query(func.args(" array { reverse(1 to 6) }", " op('*')"), "[6,10,12,12,10,6]");
  }

  /** Test method. */
  @Test public void forEachPair() {
    final Function func = _ARRAY_FOR_EACH_PAIR;
    query("([ 2 ], 2)[. instance of array(*)] ! " +
        func.args(" .", " .", " function($a, $b) { $a * $b }"), "[4]");
    query("([ 2 ], 2)[. instance of array(*)] ! " +
        func.args(" [1]", " .", " function($a, $b) { $a * $b }"), "[2]");
    query("([ 2 ], 2)[. instance of array(*)] ! " +
        func.args(" .", " [ 1 ]", " function($a, $b) { $a * $b }"), "[2]");
    query("(1, deep-equal#2)[. instance of function(*)] ! " +
        func.args(" [ 1 ]", " [ 2 ]", " ."), "[false()]");

    query(func.args(" [] ", " []", " function($a, $b) { $a + $b }"), "[]");
    query(func.args(" [ 1, 2 ]", " []", " function($a, $b) { $a + $b }"), "[]");
    query(func.args(" [ 1 ]", " [2]", " function($a, $b) { $a + $b }"), "[3]");
    query(func.args(" [ 1, 2, 3 ]", " [2]", " function($a, $b) { $a + $b }"), "[3]");

    query(func.args(" [ 5 ]", " [ 8 ]", " fn($a, $b, $p) { ($b - $a) * $p }"), "[3]");
    query(func.args(" array { 0 to 5 }", " array { 1 to 6 }", " fn($a, $b, $p) { ($b - $a) * $p }"),
        "[1,2,3,4,5,6]");
  }

  /** Test method. */
  @Test public void get() {
    final Function func = _ARRAY_GET;
    query(func.args(" [ 1, 2 ]", 1), 1);

    // unsigned long keys
    query("[ 1, 2 ](xs:unsignedLong('2'))", 2);
    query("[ 1, 2 ]?(xs:unsignedLong('2'))", 2);
    error("[ 1, 2 ](xs:unsignedLong('18446744073709551615'))", INTRANGE_X);

    error(func.args(" [ 1, 2 ]", 3), ARRAYBOUNDS_X_X);
    query(func.args(" [ 1, 2 ]", 3, " ()"), "");
    query(func.args(" [ 1, 2 ]", 3, " (4, 5)"), "4\n5");

    // $array(POSITION) → array:get($array, POSITION)
    check("(" + ARRAY + ")(2)", 3, root(func));
    error("(" + ARRAY + ")(3)", ARRAYBOUNDS_X_X);
  }

  /** Test method. */
  @Test public void head() {
    final Function func = _ARRAY_HEAD;
    query(func.args(" [ 1 ]"), 1);
    query(func.args(" array { 1 to 5 }"), 1);
    query(func.args(" [ 1 to 2, 3 ]"), "1\n2");

    error(func.args(" [ ]"), ARRAYEMPTY);
  }

  /** Test method. */
  @Test public void indexOf() {
    final Function func = _ARRAY_INDEX_OF;

    query(func.args(" array {}", 1), "");
    query(func.args(" array { 1 }", 1), 1);
    query(func.args(" array { 1 }", 2), "");
    query(func.args(" array { 1, 2, 3, 2 }", 2), "2\n4");
    query(func.args(" array { 'a', 'b', 'a' }", "a"), "1\n3");

    // members that are sequences are compared with deep equality
    query(func.args(" [ 1, (2, 3), 4 ]", " (2, 3)"), 2);
    query(func.args(" [ 1, (2, 3), 4 ]", " (2, 4)"), "");

    // large scan: guarded by qc:checkStop, otherwise an uninterruptible linear search
    query("count(" + func.args(" array { 1 to 1000000 }", -1) + ')', 0);
  }

  /** Test method. */
  @Test public void indexWhere() {
    final Function func = _ARRAY_INDEX_WHERE;

    query(func.args(" array {}", " boolean#1"), "");
    query(func.args(" array { 0 }", " boolean#1"), "");
    query(func.args(" array { 1 }", " boolean#1"), 1);
    query(func.args(" array { 0, 4, 9 }", " boolean#1"), "2\n3");
    query(func.args(" array { 1 to 9 }", " function($n) { $n mod 5 = 0 }"), 5);
    query(func.args(" array { " + MONTHS + " }", " contains(?, 'z')"), "");
    query(func.args(" array { " + MONTHS + " }", " contains(?, 'v')"), 11);
    query(func.args(" array { " + MONTHS + " }", " starts-with(?, 'J')"), "1\n6\n7");
    query(func.args(" [ 1, (2, 3), 4, (5, 6) ]", " function($n) { count($n) > 1 }"), "2\n4");

    query(func.args(" array { 1 to 6 }", " fn($n, $p) { $n = $p }"), "1\n2\n3\n4\n5\n6");
    query(func.args(" array { reverse(1 to 6) }", " fn($n, $p) { $n = $p }"), "");
  }

  /** Test method. */
  @Test public void insertBefore() {
    final Function func = _ARRAY_INSERT_BEFORE;
    query(func.args(" [ ]", 1, 1), "[1]");
    query(func.args(" [ 1 ]", 1, 2), "[2,1]");
    query(func.args(" [ 1 ]", 2, 2), "[1,2]");

    error(func.args(" [ ]", 0, 1), ARRAYBOUNDS_X_X);
    error(func.args(" [ ]", 2, 1), ARRAYBOUNDS_X_X);
    error(func.args(" array { 1 to 9223372036854775807 }", 2, 0), MAX_SIZE_X_X);
  }

  /** Test method. */
  @Test public void items() {
    final Function func = _ARRAY_ITEMS;

    // array:items(array { E }) → E, array:items([ E ]) → E
    final String rnd = " " + _RANDOM_INTEGER.args(1);
    check(func.args(" [" + rnd + ", 2 ]"), "0\n2", empty(func));
    check(func.args(" array {" + rnd + " to 2 }"), "0\n1\n2", empty(func));
    check(func.args(" [ (" + rnd + ", 2) ]"), "0\n2", empty(func));
    check(func.args(" [ (" + rnd + ", 1), 2 ]"), "0\n1\n2", exists(func));

    query(func.args(" []"), "");
    query(func.args(" [ () ]"), "");
    query(func.args(" [ 1 ]"), "1");
    query(func.args(" [ 1, 2 ]"), "1\n2");
    query(func.args(" [ (1, 2) ]"), "1\n2");
    query(func.args(" [ (1, 2), 3 ]"), "1\n2\n3");
    query(func.args(" array { <_>1</_> to 100000 }") + " =>" + FOOT.args(), "100000");
  }

  /** Test method. */
  @Test public void join() {
    final Function func = _ARRAY_JOIN;

    // reuse of large arrays (single-item and multi-item members)
    final String rnd = " " + _RANDOM_INTEGER.args(1);
    final String items = " array:build(1 to 100, fn { . +" + rnd + " })";
    final String pairs = " array:build(101 to 200, fn { ., . +" + rnd + " })";
    query(func.args(" (" + items + ", " + items + ", [ 0 ])") +
        " ! (array:size(.), .(150), .(201))",
        "201\n50\n0");
    query(func.args(" (" + pairs + ", " + pairs + ", [ 0 ])") +
        " ! (array:size(.), .(150), .(201))",
        "201\n150\n150\n0");
    query(func.args(" (" + items + ", " + pairs + ", " + items + ")") +
        " ! (array:size(.), .(100), .(101), .(300))", "300\n100\n101\n101\n100");
    query(func.args(" ([ (1, 2) ], " + items + ")") + " ! (array:size(.), .(1), .(101))",
        "101\n1\n2\n100");
    query("fold-left(1 to 20_000, [], fn($a, $i) { " + func.args(" ($a, [ $i ])") +
        " }) ! (array:size(.), .(20_000))", "20000\n20000");
    query("fold-left(1 to 20_000, [], fn($a, $i) { " + func.args(" ($a, [ ($i, $i) ])") +
        " }) ! (array:size(.), .(20_000))", "20000\n20000\n20000");

    query(func.args(" [ ]"), "[]");
    query(func.args(" [ 1 ]"), "[1]");
    query(func.args(" ([ 1], [ 2 ])"), "[1,2]");
    query(func.args(" ([ 1], [ 2 ], [ 3 ])"), "[1,2,3]");
    query(func.args(" ([ 1], [ () ], [ 2 to 3 ])"), "[1,(),(2,3)]");

    check(func.args(" [ <a/> ]") + "?1", "<a/>", empty(func));
    check(func.args(" ([ <a/> ], [ ])") + "?1", "<a/>", empty(func));
    check(func.args(" ([ <a/> ], [ ])") + "?*", "<a/>", empty(func));

    // GH-1954
    query(func.args(" if (<a/>/text()) then array {} else ()") + " ! array:size(.)", 0);
  }

  /** Test method. */
  @Test public void members() {
    final Function func = _ARRAY_MEMBERS;

    query(func.args(" []"), "");
    query(func.args(" [ () ]") + " =!> jvalue()", "");
    query(func.args(" [ 1 ]") + " =!> jvalue()", 1);
    query(func.args(" [ 1, 2 ]") + " =!> jvalue()", "1\n2");
    query(func.args(" [ (1, 2) ]") + " =!> jvalue()", "1\n2");
    query(func.args(" [ (1, 2), 3 ]") + " ! string-join(jvalue(), '-')", "1-2\n3");
    query(func.args(" [ 'a', 'b' ]") + " =!> jkey()", "1\n2");
    query(func.args(" array { <_>1</_> to 100000 }") + " => foot() =!> jvalue()", 100000);
    // equivalent to jtree($array)/child::*
    query("deep-equal(" + func.args(" [ 1, 2 ]") + ", jtree([ 1, 2 ])/child::*)", true);
  }

  /** Test method. */
  @Test public void ofMembers() {
    final Function func = _ARRAY_OF_MEMBERS;
    query(func.args(" ()"), "[]");
    query(func.args(" jtree(1)"), "[1]");
    query(func.args(" (1 to 3) =!> jtree()"), "[1,2,3]");
    query(func.args(" (jtree(1), jtree(()), jtree(2 to 3))"), "[1,(),(2,3)]");
    query(func.args(" { 'x': 23, 'y': (1 to 5) }/y"), "[(1,2,3,4,5)]");

    query(func.args(" jtree(<a/>)") + "?1", "<a/>");
    query(func.args(" (jtree(<a/>), jtree(()))") + "?1", "<a/>");
    query(func.args(" (jtree(<a/>), jtree(()))") + "?*", "<a/>");

    query(func.args(" if (<a/>/text()) then jtree(()) else ()") + " ! array:size(.)", 0);
    // inverse of array:members
    query("deep-equal([ 1, (2, 3) ], " + func.args(" array:members([ 1, (2, 3) ])") + ")", true);
    error(func.args(" 1"), INVTYPE_X);
  }

  /** Test method. */
  @Test public void put() {
    final Function func = _ARRAY_PUT;
    query(func.args(" [ 1 ]", 1, " ()"), "[()]");
    error(func.args(" [ ]", 1, " ()"), ARRAYEMPTY);
    error(func.args(" [ 1 ]", 2, " ()"), ARRAYBOUNDS_X_X);
  }

  /** Test method. */
  @Test public void remove() {
    final Function func = _ARRAY_REMOVE;
    // duplicate positions: array:remove($array, replicate(1, 3)) → array:remove($array, 1)
    check(func.args(" [ 1, 2 ]", REPLICATE.args(" random:integer(1) + 1", 3)), "[2]",
        empty(REPLICATE));
    query(func.args(" [ 1]", 1), "[]");
    query(func.args(" [ 1, 2 ]", 1), "[2]");
    query(func.args(" [ 1, 2 ]", 2), "[1]");
    query(func.args(" array { 1 to 5 }", 1), "[2,3,4,5]");
    query(func.args(" array { 1 to 5 }", 3), "[1,2,4,5]");
    query(func.args(" array { 1 to 5 }", 5), "[1,2,3,4]");

    // structSize must reflect the number of removed positions, not assume exactly one
    final String arr = "array:append(array { 1 to 4 }, <_>5</_>)";
    query("array:size(array:remove(" + arr + ", (1, 2)))", 3);
    query("array:size(array:remove(" + arr + ", ()))", 5);
    query("array:size(array:remove(" + arr + ", 2))", 4);

    error(func.args(" [ ]", 0), ARRAYEMPTY);
    error(func.args(" [ 1 ]", 0), ARRAYBOUNDS_X_X);
    error(func.args(" [ 1 ]", 2), ARRAYBOUNDS_X_X);
  }

  /** Test method. */
  @Test public void reverse() {
    final Function func = _ARRAY_REVERSE;
    query(func.args(" [ ]"), "[]");
    query(func.args(" [ 1 ]"), "[1]");
    query(func.args(" [ 1, 2 ]"), "[2,1]");
    query(func.args(" [ 1 to 2 ]"), "[(1,2)]");
    query(func.args(" array { 1 to 3 }"), "[3,2,1]");

    // array:reverse(array:reverse($array)) → $array
    check(func.args(func.args(ARRAY)), "[2,3]", empty(func));
    // the rewriting requires an argument that is statically known to be a single array
    check(func.args(func.args(" (1 to 2)[. = " + wrap(1) + "] ! [ . ]")), "[1]",
        "count(//ArrayReverse) = 2");
  }

  /** Test method. */
  @Test public void size() {
    final Function func = _ARRAY_SIZE;
    query(func.args(" [ ]"), 0);
    query(func.args(" [ 1 ]"), 1);
    query(func.args(" [ 1, 2 ]"), 2);
    query(func.args(" [ 1 to 3 ]"), 1);
    query(func.args(" array {}"), 0);
    query(func.args(" array { 1 }"), 1);
    query(func.args(" array { 1, 2 }"), 2);
    query(func.args(" array { 1 to 3 }"), 3);
    query(func.args(_ARRAY_REVERSE.args(ARRAY)), 2);
    query(func.args(_ARRAY_SORT.args(ARRAY)), 2);
    query(func.args(_ARRAY_APPEND.args(ARRAY, 9)), 3);

    check(func.args(ARRAY), 2, root(COUNT));
    check(func.args(_ARRAY_BUILD.args(" (1 to 3)[. > " + wrap(1) + "]", " fn { [ ., . ] }")), 2,
        root(COUNT));
    check(func.args(_ARRAY_REVERSE.args(" [ " + wrap(1) + ", 2 ]")), 2, empty(_ARRAY_REVERSE));
    check(func.args(_ARRAY_SORT.args(" [ " + wrap(1) + ", 2 ]")), 2, empty(_ARRAY_SORT));
    check(func.args(_ARRAY_FOR_EACH.args(" [ " + wrap(1) + ", 2 ]", " fn { (., .) }")), 2,
        empty(_ARRAY_FOR_EACH));
  }

  /** Test method. */
  @Test public void slice() {
    final Function func = _ARRAY_SLICE;

    String in = "array {} =>";
    query(in + func.args(+0), "[]");
    query(in + func.args(+1, +2, +3), "[]");
    query(in + func.args(-1, -2, -3), "[]");
    query(in + func.args(+0, +0, +0), "[]");

    in = "array { 'a' } =>";
    query(in + func.args(0), "[\"a\"]");
    query(in + func.args(0, 0), "[\"a\"]");
    query(in + func.args(0, 0, 0), "[\"a\"]");

    in = "array { 'a', 'b', 'c', 'd', 'e', 'f', 'g' } =>";
    query(in + func.args(+2, +4), "[\"b\",\"c\",\"d\"]");
    query(in + func.args(+2), "[\"b\",\"c\",\"d\",\"e\",\"f\",\"g\"]");
    query(in + func.args(" ()", +2), "[\"a\",\"b\"]");
    query(in + func.args(+3, +3), "[\"c\"]");
    query(in + func.args(+4, +3), "[\"d\",\"c\"]");
    query(in + func.args(+2, +5, +2), "[\"b\",\"d\"]");
    query(in + func.args(+5, +2, -2), "[\"e\",\"c\"]");
    query(in + func.args(+2, +5, -2), "[]");
    query(in + func.args(+5, +2, +2), "[]");
    query(in + func.args(), "[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\",\"g\"]");
    query(in + func.args(-1), "[\"g\"]");
    query(in + func.args(-3), "[\"e\",\"f\",\"g\"]");
    query(in + func.args(" ()", -2), "[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\"]");
    query(in + func.args(+2, -2), "[\"b\",\"c\",\"d\",\"e\",\"f\"]");
    query(in + func.args(-2, +2), "[\"f\",\"e\",\"d\",\"c\",\"b\"]");
    query(in + func.args(-4, -2), "[\"d\",\"e\",\"f\"]");
    query(in + func.args(-2, -4), "[\"f\",\"e\",\"d\"]");
    query(in + func.args(-4, -2, +2), "[\"d\",\"f\"]");
    query(in + func.args(-2, -4, -2), "[\"f\",\"d\"]");

    in = "array { 'a', 'b' } =>";
    query(in + func.args(+0), "[\"a\",\"b\"]");
    query(in + func.args(+1), "[\"a\",\"b\"]");
    query(in + func.args(-1), "[\"b\"]");
    query(in + func.args(+1, +2), "[\"a\",\"b\"]");
    query(in + func.args(-1, +2), "[\"b\"]");
    query(in + func.args(+1, -2), "[\"a\"]");
    query(in + func.args(-1, -2), "[\"b\",\"a\"]");
    query(in + func.args(+1, +2, +3), "[\"a\"]");
    query(in + func.args(+1, +2, -3), "[]");
    query(in + func.args(+1, -2, +3), "[\"a\"]");
    query(in + func.args(+1, -2, -3), "[\"a\"]");
    query(in + func.args(-1, +2, +3), "[\"b\"]");
    query(in + func.args(-1, +2, -3), "[\"b\"]");
    query(in + func.args(-1, -2, +3), "[]");
    query(in + func.args(-1, -2, -3), "[\"b\"]");

    in = "array { 'a' } =>";
    query(in + func.args(+0), "[\"a\"]");
    query(in + func.args(+1), "[\"a\"]");
    query(in + func.args(-1), "[\"a\"]");
    query(in + func.args(+1, +2), "[\"a\"]");
    query(in + func.args(-1, +2), "[\"a\"]");
    query(in + func.args(+1, -2), "[\"a\"]");
    query(in + func.args(-1, -2), "[\"a\"]");
    query(in + func.args(+1, +2, +3), "[\"a\"]");
    query(in + func.args(+1, +2, -3), "[]");
    query(in + func.args(+1, -2, +3), "[]");
    query(in + func.args(+1, -2, -3), "[\"a\"]");
    query(in + func.args(-1, +2, +3), "[\"a\"]");
    query(in + func.args(-1, +2, -3), "[]");
    query(in + func.args(-1, -2, +3), "[]");
    query(in + func.args(-1, -2, -3), "[\"a\"]");

    in = "array { 1 to 1000 } =>";
    query(in + func.args(-1001) + " => array:size()", 1000);
    query(in + func.args(-1000) + " => array:size()", 1000);
    query(in + func.args(-999) + " => array:size()", 999);
    query(in + func.args(-2) + " => array:size()", 2);
    query(in + func.args(-1) + " => array:size()", 1);
    query(in + func.args(0) + " => array:size()", 1000);
    query(in + func.args(1) + " => array:size()", 1000);
    query(in + func.args(2) + " => array:size()", 999);
    query(in + func.args(999) + " => array:size()", 2);
    query(in + func.args(1000) + " => array:size()", 1);
    query(in + func.args(1001) + " => array:size()", 1);

    query(in + func.args(" array { " + wrap(1000) + " }"), "[1000]");
    query(in + func.args(" array { " + 1000 + " }", wrap(1000)), "[1000]");
    query(in + func.args(" array { " + 1000 + " }", 1000, wrap(1)), "[1000]");

    // large positions and steps (no integer overflow)
    query(func.args(" [ 'a', 'b', 'c' ]", " -9223372036854775808", -3, 2), "[]");
    query(func.args(" [ 'a', 'b', 'c' ]", " -9223372036854775808", -3, 5), "[\"a\"]");
    query(func.args(" [ 'a', 'b', 'c' ]", 1, 3, 9223372036854775807L), "[\"a\"]");
    query(func.args(" [ 'a', 'b', 'c' ]", " ()", " ()", " -9223372036854775808"), "[\"c\"]");
    query(func.args(" [ 'a', 'b', 'c' ]", 9223372036854775807L, " -9223372036854775808", -2),
        "[\"c\",\"a\"]");
  }

  /** Test method. */
  @Test public void sort() {
    final Function func = _ARRAY_SORT;

    // nested sort calls are merged
    check(func.args(" " + func.args(" array { tokenize(" + wrap("b a") + ") }")),
        "[\"a\",\"b\"]", count(func, 1));

    query("([ 2, 1 ], 1)[. instance of array(*)] ! " + func.args(" .", " ()", " identity#1"),
        "[1,2]");

    // arrays with a single member are returned as they are
    check(func.args(" [ 1 ]"), "[1]", empty(func));

    query(func.args(" [ 1, 4, 6, 5, 3 ]"), "[1,3,4,5,6]");
    // NaN first, negative and positive zero in input order
    query(func.args(" array { 1e0, xs:double('NaN'), 0e0, -0e0 }") + "?* ! string()",
        "NaN\n0\n-0\n1");
    query(func.args(" [ (1, 0), (1, 1), (0, 1), (0, 0) ]"), "[(0,0),(0,1),(1,0),(1,1)]");
    query(func.args(" [ 3, 2, 1 ]", "http://www.w3.org/2005/xpath-functions/collation/codepoint"),
        "[1,2,3]");
    query(func.args(" [ 1, -2, 5, 10, -10, 10, 8 ]", " ()", " abs#1"),
        "[1,-2,5,8,10,-10,10]");

    check(func.args(" [ 1, 2 ]", " ()", " function($a) { -$a }"),
        "[2,1]", type(func, "array(xs:integer)"));
  }

  /** Test method. */
  @Test public void sortBy() {
    final Function func = _ARRAY_SORT_BY;
    final String array = " array { tokenize(" + wrap("b a") + ") }";

    // single ascending key: rewrite to array:sort
    check(func.args(array, " ()"), "[\"a\",\"b\"]", empty(func), exists(_ARRAY_SORT));
    check(func.args(array, " { 'key': string#1 }"), "[\"a\",\"b\"]",
        empty(func), exists(_ARRAY_SORT));
    check(func.args(array, " { 'order': 'descending' }"), "[\"b\",\"a\"]", exists(func));
    check(func.args(array, " ({}, {})"), "[\"a\",\"b\"]", exists(func));
  }

  /** Test method. */
  @Test public void sortWith() {
    final Function func = _ARRAY_SORT_WITH;
    query(func.args(" [ 'b', 'a' ]", " compare#2"), "[\"a\",\"b\"]");
    check(func.args(" array { 1 to " + wrap(2) + " }",
        " fn($a, $b) { if($a instance of xs:integer) then compare($b, $a) else 0 }"), "[2,1]",
        empty(Instance.class));
  }

  /** Test method. */
  @Test public void subquery() {
    final Function func = _ARRAY_SUBARRAY;
    query(func.args(" [ ]", 1), "[]");
    query(func.args(" [ ]", 1, 0), "[]");
    query(func.args(" [ 1 ]", 1), "[1]");
    query(func.args(" [ 1 ]", 1, 0), "[]");
    query(func.args(" [ 1 ]", 1, 1), "[1]");
    query(func.args(" [ 1 ]", 2, 0), "[]");
    query(func.args(" array { 1 to 5 }", 5), "[5]");
    query(func.args(" array { 1 to 5 }", 6), "[]");
    query(func.args(" array { 1 to 5 }", 1, 1), "[1]");
    query(func.args(" array { 1 to 5 }", 2, 3), "[2,3,4]");

    // array:subarray($array, 1) → $array
    check(func.args(ARRAY, 1), "[2,3]", empty(func));
    check(func.args(ARRAY, 2), "[3]", exists(func));

    error(func.args(" [ 1 ]", 0, 0), ARRAYBOUNDS_X_X);
    error(func.args(" [ 1 ]", 1, " -1"), ARRAYNEG_X);
    error(func.args(" []", 1, 1), ARRAYBOUNDS_X_X);
    error(func.args(" [ 1 ]", 1, 2), ARRAYBOUNDS_X_X);

    error(func.args(" [ 1, 2, 3 ]", 2, 9223372036854775807L), ARRAYBOUNDS_X_X);
    query("try { " + func.args(" [ 1, 2, 3 ]", 2, 9223372036854775807L) +
        " } catch * { starts-with($err:description, 'Array index 9223372036854775807') }", true);
  }

  /** Test method. */
  @Test public void tail() {
    final Function func = _ARRAY_TAIL;
    query(func.args(" [ 1 ]"), "[]");
    query(func.args(" array { 1 to 5 }"), "[2,3,4,5]");
    query(func.args(" [ 1 to 2, 3 ]"), "[3]");

    error(func.args(" [ ]"), ARRAYEMPTY);
  }

  /** Test method. */
  @Test public void trunk() {
    final Function func = _ARRAY_TRUNK;
    query(func.args(" [ 1 ]"), "[]");
    query(func.args(" array { 1 to 5 }"), "[1,2,3,4]");
    query(func.args(" [ 1, 2 to 3 ]"), "[1]");

    error(func.args(" [ ]"), ARRAYEMPTY);
  }
}
