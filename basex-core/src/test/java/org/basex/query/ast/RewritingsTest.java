package org.basex.query.ast;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.query.expr.*;
import org.basex.query.expr.List;
import org.basex.query.expr.constr.*;
import org.basex.query.expr.gflwor.*;
import org.basex.query.expr.index.*;
import org.basex.query.expr.path.*;
import org.basex.query.func.*;
import org.basex.query.func.fn.*;
import org.basex.query.up.expr.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.seq.tree.*;
import org.basex.util.list.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;

/**
 * Checks query rewritings.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class RewritingsTest extends SandboxTest {
  /** Input file. */
  private static final String FILE = "src/test/resources/input.xml";

  /** Drops the database, resets optimizations. */
  @AfterEach public void tearDown() {
    execute(new DropDB(NAME));
  }

  /** Database node sequences are simplified to their string and atomized values. */
  @Test public void dbNodeSeq() {
    execute(new CreateDB(NAME));
    execute(new Add("a", "<x>1</x>"));
    execute(new Add("b", "<x>2</x>"));

    // string context: the documents are replaced with their string values
    check("string-join(" + _DB_GET.args(NAME) + ")", 12, empty(_DB_GET));
    // numeric context: the documents are replaced with their atomized values
    check("sum(" + _DB_GET.args(NAME) + ")", 3, empty(_DB_GET));
  }

  /** Trivial substring matches under any collation, but a static collation must be valid. */
  @Test public void emptySubstring() {
    final String cp = "'http://www.w3.org/2005/xpath-functions/collation/codepoint'";
    for(final String f : new String[] { "contains", "starts-with", "ends-with" }) {
      check(f + "('abc', '')", true, root(Bln.class));
      check(f + "('abc', '', " + cp + ")", true, root(Bln.class));
      check(f + "('abc', (), " + cp + ")", true, root(Bln.class));
      check("let $a := 'abc' return " + f + "($a, '', " + cp + ")", true, root(Bln.class));
      check("let $a := <_>abc</_> ! string() return " + f + "($a, $a, " + cp + ")", true,
          root(Bln.class));
      error(f + "('abc', '', 'unknown-collation')", WHICHCOLL_X);
      error(f + "('abc', '', string(random:double()))", WHICHCOLL_X);
      error(f + "('abc', ('abc', 'x')[1], ('x', trace('unknown'))[2])", WHICHCOLL_X);
    }
  }

  /** Substring functions with trivial matches under any collation. */
  @Test public void substringTrivial() {
    final String cp = "'http://www.w3.org/2005/xpath-functions/collation/codepoint'";
    // substring-before('', $b) → '', substring-before($a, $a) → ''
    check("substring-before('', 'x', " + cp + ")", "", root(Str.class));
    check("substring-before-last('abc', 'abc', " + cp + ")", "", root(Str.class));
    check("let $a := 'abc' return substring-after($a, $a, " + cp + ")", "", root(Str.class));
    // substring-after($a, '') → string($a), substring-before($a, '') → ''
    check("substring-before('abc', '', " + cp + ")", "", root(Str.class));
    check("substring-after('abc', '', " + cp + ")", "abc", root(Str.class));
    check("substring-before-last('abc', '', " + cp + ")", "abc", root(Str.class));
    check("substring-after-last('abc', '', " + cp + ")", "", root(Str.class));
    // a static collation must be valid, a dynamic collation is checked at runtime
    error("substring-after('abc', '', 'unknown-collation')", WHICHCOLL_X);
    error("substring-after('abc', '', string(random:double()))", WHICHCOLL_X);
  }

  /** Subsequence matches with statically known input or sizes. */
  @Test public void subsequenceTrivial() {
    final String[] f = { "contains-subsequence", "starts-with-subsequence",
        "ends-with-subsequence" };
    for(final String fn : f) {
      check(fn + "((), (1))", false, root(Bln.class));
      check(fn + "((1, 2), (1, 2, 3))", false, root(Bln.class));
      check(fn + "((1, 2), ())", true, root(Bln.class));
      check("let $s := (1, 2) return " + fn + "($s, $s)", true, root(Bln.class));
      // arguments with side effects are still evaluated
      check(fn + "((), (1, trace(2)))", false, exists(TRACE));
      check(fn + "((trace(1)), ())", true, exists(TRACE));    }
  }

  /** Token search with empty input or empty token. */
  @Test public void containsTokenTrivial() {
    final String cp = "'http://www.w3.org/2005/xpath-functions/collation/codepoint'";
    check("contains-token((), 'a')", false, root(Bln.class));
    check("contains-token('a b', '')", false, root(Bln.class));
    check("contains-token('a b', ' ')", false, root(Bln.class));
    check("contains-token('a b', '', " + cp + ")", false, root(Bln.class));
    // arguments with side effects are still evaluated
    check("contains-token((), trace('a'))", false, exists(TRACE));
    check("contains-token(trace('a b'), '')", false, root(Bln.class));
    error("contains-token('a b', '', 'unknown-collation')", WHICHCOLL_X);
    error("contains-token((), 'a', string(random:double()))", WHICHCOLL_X);
  }

  /** Collation-independent rewrites, static collations must be valid. */
  @Test public void collationIndependent() {
    final String cp = "'http://www.w3.org/2005/xpath-functions/collation/codepoint'";
    final String primary = "'http://www.w3.org/2013/collation/UCA?strength=primary'";
    check("all-equal('a', " + cp + ")", true, root(Bln.class));
    check("all-different((), " + cp + ")", true, root(Bln.class));
    check("distinct-values(1 to 3, " + cp + ")", "1\n2\n3", empty(DISTINCT_VALUES));
    check("duplicate-values(1 to 3, " + cp + ")", "", empty());
    check("lowest(1 to 3, " + cp + ")", 1, empty(LOWEST));
    check("sort(1, " + cp + ")", 1, empty(SORT));
    check("min('a', " + cp + ")", "a", empty(MIN));
    check("compare((), 'a', " + cp + ")", "", empty());
    check("index-of((), 1, " + cp + ")", "", empty());
    check("array:index-of([], 1, " + cp + ")", "", empty());
    // rewrites that keep the collation
    check("all-equal(reverse(('a', 'A')), " + primary + ")", true, empty(REVERSE));

    for(final String coll : new String[] { "'unknown'", "string(random:double())" }) {
      for(final String query : new String[] { "all-equal('a', C)", "all-different((), C)",
          "distinct-values(1 to 3, C)", "duplicate-values((), C)", "lowest((), C)",
          "sort((), C)", "min((), C)", "compare((), 'a', C)", "index-of((), 1, C)",
          "array:index-of([], 1, C)", "contains-token((), 'a', C)",
          "substring-after('a', '', C)", "contains('a', '', C)" }) {
        // the runtime does not evaluate the collation for sorting empty input
        if(!query.startsWith("sort") || coll.startsWith("'")) {
          error(query.replace("C", coll), WHICHCOLL_X);
        }
      }
    }
  }

  /** Static types of additions and subtractions with operands of unknown type. */
  @Test public void arithUnknownOperand() {
    final String input = "for $x in (1, <a>2</a>, [ 3 ]) return ";
    check(input + "$x + 1", "2\n3\n4", type(Arith.class, "xs:numeric?"));
    check(input + "1 - $x", "0\n-1\n-2", type(Arith.class, "xs:numeric?"));
    check(input + "xs:untypedAtomic('1') + $x", "2\n3\n4", type(Arith.class, "xs:double?"));
    check(input + "$x * 1", "1\n2\n3", type(Arith.class, "xs:anyAtomicType?"));
  }

  /** Casts. */
  @Test public void gh1795() {
    check("for $n in 1 to 3 return xs:integer($n)[. = 1]", 1, count(Cast.class, 1));
    check("('a', 'b') ! xs:string(.)", "a\nb", count(Cast.class, 1));
    check("xs:string(''[. = <_/>])", "", count(Cast.class, 1));

    check("xs:string(<_/>[. = '']) = ''", true, empty(Cast.class), root(CmpSimpleG.class));
    check("xs:double(" + wrap(1) + ") + 2", 3,
        empty(Cast.class), type(Arith.class, "xs:double"));
    check("(1, 2)[. != 0] ! (xs:byte(.)) ! (xs:integer(.) + 2)", "3\n4",
        count(Cast.class, 1), type(Arith.class, "xs:integer"));

    error("(if(" + wrap("!") + "= 'a') then 'b') cast as xs:string", INVTYPE_X);
    error("((1 to 1000000000) ! (. || 'x')) cast as xs:string", INVTYPE_X);
    error("() cast as xs:string", INVTYPE_X);
    error("(1 to 100000)[. < 3] cast as xs:integer", INVTYPE_X);
  }

  /** Type promotions. */
  @Test public void gh1801() {
    check("{ xs:string(<_/>): '' } instance of map(xs:string, xs:string)", true);
    check("{ string(<_/>): '' } instance of map(xs:string, xs:string)", true);
  }

  /** Test. */
  @Test public void gh1694() {
    check("count(1)", 1, exists(Itr.class));
    execute(new CreateDB(NAME, "<_/>"));
    final String query =
      "declare function local:b($e) as xs:string { $e };\n" +
      "declare function local:a($db) {\n" +
      "  let $ids := local:b(" + _DB_GET.args(" $db ") + ")\n" +
      "  return " + _DB_GET.args(NAME) + "[*[1] = $ids]\n" +
      "};\n" +
      "local:a('" + NAME + "')";

    query(query, "<_/>");
  }

  /** Test. */
  @Test public void gh1726() {
    final String query =
      "let $xml := if((1, 0)[.]) then ( " +
      "  element a { element b {} update {} } " +
      ") else ( " +
      "  error() " +
      ") " +
      "let $b := $xml/* " +
      "return ($b, $b/..)";

    query(query, "<b/>\n<a><b/></a>");
  }

  /** Test. */
  @Test public void gh1723() {
    check("count(<a/>)", 1, root(Itr.class));
    check("count(<a/>/<b/>)", 1, root(Itr.class));
    check("count(<a/>/<b/>/<c/>/<d/>)", 1, root(Itr.class));
  }

  /** Test. */
  @Test public void gh1733() {
    check("(<a/>, <b/>)/1", "1\n1", root(SingletonSeq.class));
    check("<a/>/1", 1, root(Itr.class));
    check("<a/>/<a/>", "<a/>", root(CElem.class));
    check("(<a/>/{ 1:2 })?1", 2, root(Itr.class));
    check("<a/>/self::a/count(.)", 1, root(Itr.class));
    check(opaque("<a/>") + "/a/count(.)", "", root(DualMap.class));

    // no rewriting possible
    check("(<a/>, <b/>)/<c/>", "<c/>\n<c/>", root(MixedPath.class));
  }

  /** Test. */
  @Test public void gh1741() {
    check("<a/>/<b/>[1]", "<b/>", root(CElem.class));
    check("<a/>/.[1]", "<a/>", root(CElem.class));
    check("<doc><x/><y/></doc>/*/..[1] ! name()", "doc", empty(IntPos.class));

    check("<a/>/<b/>[2]", "", empty());
    check("<a/>/.[2]", "", empty());
    check("<doc><x/><y/></doc>/*/..[2] ! name()", "", empty());
  }

  /** Path tests. */
  @Test public void gh1752() {
    check("'1' ! json:parse(.)/descendant::*[text()] = 1", true, empty(IterMap.class));
  }

  /** Static typing of computed maps. */
  @Test public void gh1766() {
    check("let $map := { 'c': 'x' } return $map?(1 to 6)", "", empty());
    check("let $map := { 'c': 'x' } return count($map?(1 to 6))", 0, root(Itr.class));

    check("let $map := { 1: 'x' } return $map?(1 to 6)", "x",
        type(DualMap.class, "xs:string*"));
    check("let $map := { 1: 'x' } return count($map?(1 to 6))", 1,
        type(DualMap.class, "xs:string*"));
  }

  /** Rewrite boolean comparisons. */
  @Test public void gh1775() {
    check("(false(), true()) ! (.  = true())", "false\ntrue", root(BlnSeq.class));
    check("(false(), true()) ! (. != false())", "false\ntrue", root(BlnSeq.class));

    check("(false(), true())[" + _RANDOM_DOUBLE.args() + " < 2] ! (.  = false())",
        "true\nfalse", exists(NOT));
    check("(false(), true())[" + _RANDOM_DOUBLE.args() + " < 2] ! (. != true())",
        "true\nfalse", exists(NOT));

    check("(if(" + _RANDOM_DOUBLE.args() + " + 1) then true() else ()) = true()",
        true, root(BOOLEAN));
  }

  /** Merge predicates. */
  @Test public void gh1777() {
    check("(5, 6, 7)[. > 5][. < 7]", 6, count(CmpIR.class, 1));
    check("('a', 'b')[2][2]", "", empty());
    check("('a', 'b')[1][1]", "a", root(Str.class));

    check("for $n in <x a='1'/>/@* where $n >= 1 where $n <= 2 return $n", "a=\"1\"",
      root(IterPath.class), count(CmpR.class, 1));
    check("for $n in <x a='1'/>/@* where data($n) >= 1 where data($n) <= 2 return $n", "a=\"1\"",
      root(IterPath.class), count(CmpR.class, 1));
    check("for $n in <x a='1'/>/@* where $n/data() >= 1 where $n/data() <= 2 return $n", "a=\"1\"",
      root(IterPath.class), count(CmpR.class, 1));
  }

  /** Merge conjunctions. */
  @Test public void gh1776() {
    check("for $n in (1, 2, 3) where $n != 2 and $n != 3 return $n", 1,
        exists(NOT), exists(RangeSeq.class));

    check("<_>A</_>[. = <a>B</a> and . = 'A']", "", exists(NOT), empty(And.class));
    check("<_>A</_>[. = <a>A</a> and . = 'A']", "<_>A</_>", empty(And.class));
    check("<_>A</_>[. =" + wrap("A") + "and . = 'A']", "<_>A</_>",
        exists(NOT), exists(List.class));
    check("(<a/>, <b/>, <c/>)[name() = 'a' and name() = 'b']", "",
        exists(NOT), exists(StrSeq.class));
  }

  /** Merge of consecutive operations. */
  @Test public void gh1778() {
    check("(1 to 3)[. = 1 or . = 3 or . != 2 or . != 4]", "1\n2\n3", count(BytSeq.class, 2));
    // only merge adjacent operands (preserve guards)
    check("(1 to 3)[. = 1 or . != 2 or . = 3 or . != 4]", "1\n2\n3", empty(BytSeq.class));
    final String h = "declare %basex:inline(0) function h($e, $f) { ";
    check(h + "$f = 1 or $e = 0 or $f = 10 div $e }; h(0, 2)", true);
    check(h + "(1, 2)[. != $f][$e != 0][. != 10 div $e] }; h(0, 1)", "");

    check("for $n in (<a/>, <b/>, <c/>) " +
        "where name($n) != 'a' where name($n) != 'b' where $n = '' " +
        "return $n", "<c/>", exists(NOT), exists(StrSeq.class));
    check("for $n in (<a/>, <b/>, <c/>) " +
        "where name($n) != 'a' and name($n) != 'b' and $n = '' " +
        "return $n", "<c/>", exists(NOT), exists(StrSeq.class));
  }

  /** EBV checks. */
  @Test public void gh1769ebv() {
    check("if((<a/>, <b/>)) then 1 else 2", 1, root(Itr.class));
    check("if(data(<a/>)) then 1 else 2", 2, exists(IterPath.class));
  }

  /** Remove redundant atomizations. */
  @Test public void gh1769data() {
    check("data(" + wrap(1) + ") + 2", 3, empty(DATA));
    check("string-join(data(" + wrap("X") + "))", "X", empty(DATA));
    check("data(data(" + wrap("X") + "))", "X", count(DATA, 1));
    check("string(data(" + wrap("X") + "))", "X", empty(DATA));
    check("data(string(" + wrap("X") + "))", "X", empty(DATA));

    check("<x>A</x>[data() = 'A']", "<x>A</x>", empty(DATA), count(ContextValue.class, 1));
    check("<x>A</x>[data() ! data() ! data() = 'A']", "<x>A</x>",
        empty(DATA), count(ContextValue.class, 1));
    check("<x>A</x>[data() = 'A']", "<x>A</x>", empty(DATA));

    check("<A>A</A> ! data() = data(<A>B</A>)", false, empty(DATA));

    check("data(string(<_/>)) instance of xs:string", true, root(Bln.class));
    check("data(xs:NMTOKENS(<_/>) ! xs:untypedAtomic(.)) instance of xs:untypedAtomic*",
        true, root(Bln.class));
    error("data(data(" + wrap("a") + ") coerce as element(e))", INVTYPE_X);
    error("data(" + wrap("a") + "coerce as element(e))", INVTYPE_X);

    // element with empty content is atomized to an empty string
    final String func = "declare %basex:inline(0) function local:f($e as xs:string?) ";
    query(func + "{ count(data(<a>{ $e }</a>)) }; local:f(())", 1);
    query(func + "{ <a>{ $e }</a> = '' }; local:f(())", true);
  }

  /** Remove redundant atomizations. */
  @Test public void gh1769string() {
    check("('a', 'b')[string() = 'a']", "a", empty(STRING));
    check("('a', 'b')[string(.) = 'b']", "b", empty(STRING));

    check("<x>A</x>[string() = 'A']", "<x>A</x>", empty(STRING));
    check("<x>A</x>[string(.) = 'A']", "<x>A</x>", empty(STRING));
    check("<A>A</A> ! string() = data(<A>B</A>)", false, empty(STRING));

    check("max(" + opaque("<_>1</_>") + " ! string(@a))", "", root(STRING));
    check("max((<_>1</_>, <_>2</_>) ! string(@a))", "", root(MAX));
    check("min(" + opaque("<_ _='A'/>") + "/@_ ! string())", "A", empty(MIN), exists(STRING));

    check("string(" + wrap(1) + "[.= 1]) =" + wrap(1), true, exists(STRING));
  }

  /** Remove redundant atomizations. */
  @Test public void gh1769number() {
    check("(0e0, 1e0)[number() = 1]", 1, empty(NUMBER));
    check("(0e0, 1e0)[number(.) = 1]", 1, empty(NUMBER));
    check("(0e0, 1e0, 2e0, 3e0, 4e0, 5e0)[number() = 1]", 1, empty(NUMBER));
    check("(0e0, 1e0, 2e0, 3e0, 4e0, 5e0)[number(.) = 1]", 1, empty(NUMBER));

    // untyped values are compared as decimals: keep cast
    check("<_>1</_>[xs:double(.) = 1]", "<_>1</_>", exists(Cast.class));
    query("<_>1.0000000000000001</_>[xs:double(.) = 1] => count()", 1);
    check("<_>1</_>[number(.) = 1]", "<_>1</_>", exists(NUMBER));

    check("xs:double(" + wrap(1) + ") + 2", 3, empty(Cast.class));
    check("(1e0, 2e0) ! (xs:double(.) + 1)", "2\n3", empty(Cast.class));
    check("for $v in (1e0, 2e0, 3e0, 4e0, 5e0, 6e0) return xs:double($v) + 1",
        "2\n3\n4\n5\n6\n7", empty(Cast.class));

    check("for $n in (10000000000000000, 1)[. != 0] return number($n) = 10000000000000001",
        "false\nfalse", exists(NUMBER));
    check("for $n in (10000000000000000, 1)[. != 0] return number($n) = "
        + "xs:double(10000000000000001)", "true\nfalse", exists(NUMBER));
    check("for $n in (10000000000000000, 1)[. != 0] return xs:double($n) = 10000000000000001",
        "false\nfalse", exists(Cast.class));
    check("for $n in (10000000000000000, 1)[. != 0] return xs:double($n) = "
        + "xs:double(10000000000000001)", "true\nfalse", exists(Cast.class));

    check("number(<?_ 1?>) + number(<_>2</_>)", 3, count(NUMBER, 1));
    check("xs:double(<?_ 1?>) + xs:double(<_>2</_>)", 3, count(Cast.class, 1));
  }

  /** Inlining of where clauses. */
  @Test public void gh1782() {
    check("1 ! (for $a in (1, 2) where $a = last() return $a)", 1, exists(GFLWOR.class));
    check("(3, 4)[. != 0] ! (for $a in (1, 2) where . = $a return $a)", "", exists(GFLWOR.class));
  }

  /** Rewriting of positional tests that might yield an error. */
  @Test public void gh1783() {
    execute(new Close());
    error("(position() = 3) = (position() = 3)", NOCTX_X);
    error(". = .", NOCTX_X);
  }

  /** Pre-evaluate predicates in filter expressions. */
  @Test public void gh1785() {
    check("<a/>[self::node()]", "<a/>", root(CElem.class));
    check("<a/>[self::*]", "<a/>", root(CElem.class));
    check("<a/>[self::*[name(..) = 'a']]", "", root(IterFilter.class));
    check("<a/>[self::text()]", "", empty());
  }

  /** Better typing of functions with context arguments. */
  @Test public void gh1787() {
    check("path(<a/>) instance of xs:string", true, root(Bln.class));
    check("<a/>[path() instance of xs:string]", "<a/>", root(CElem.class));
    check("<a/>[name() = 'a']", "<a/>", exists(CmpSimpleG.class));

    check("() => void() => node-name()", "", root(VOID));
    check("() => void() => prefix-from-QName()", "", root(VOID));
  }

  /** Functions with database access. */
  @Test public void gh1788() {
    execute(new CreateDB(NAME, "<x>A</x>"));
    check(_DB_TEXT.args(NAME, "A") + "/parent::x", "<x>A</x>", exists(_DB_TEXT));
    check(_DB_TEXT.args(NAME, "A") + "/parent::unknown", "", empty());
  }

  /** Inline context in filter expressions. */
  @Test public void gh1792() {
    check("1[. = 0]", "", empty());
    check("1[. * .]", 1, root(Itr.class));
    check("2[. * . = 4]", 2, root(Itr.class));
    check("2[number()]", "", empty());
    check("1[count(.)]", 1, root(Itr.class));
    check("1[.[.[.[.[.[.[.[.[. = 1]]]]]]]]]", 1, root(Itr.class));
    check("1[1[1[1[1[1[1[1[1[1 = .]]]]]]]]]", 1, root(Itr.class));

    check("''[string()]", "", empty());
    check("'a'[string()]", "a", root(Str.class));
    check("'a'[string(.)]", "a", root(Str.class));
    check("'a'[string-length() = 1]", "a", root(Str.class));
    check("'a'[string-length(.) = 1]", "a", root(Str.class));
    check("' '[normalize-space()]", "", empty());
    check("''[data()]", "", empty());

    check("<_/>[data()]", "", root(IterFilter.class));
    check("(1, 2)[. = 3]", "", root(IterFilter.class));
  }

  /** Type checks. */
  @Test public void gh1791() {
    inline(true);
    check("function() as xs:double { <x>1</x> }() + 2", 3, empty(TypeCheck.class));
    check("declare function local:_() as xs:string { <x>A</x> }; local:_() = 'A'",
        true, empty(TypeCheck.class));
    check("declare function local:f($s as xs:string) { tokenize($s) };\n" +
        "<x/> ! local:f(.)", "", empty(TypeCheck.class));
  }

  /** Unary expression. */
  @Test public void gh1796() {
    check("-xs:byte(-128) instance of xs:byte", false, empty(Unary.class), empty(Cast.class));
    check("for $i in -128 return --xs:byte($i) instance of xs:byte", false,
        empty(Unary.class), empty(Cast.class));
    check("let $i := -128 return --xs:byte($i) instance of xs:byte", false,
        empty(Unary.class), empty(Cast.class));

    check("--xs:byte(" + wrap("-128") + ")", -128, empty(Unary.class), count(Cast.class, 2));

    // non-numeric operand: numeric result
    check("jtree(1) ! (-. instance of xs:numeric)", true);
    check("jtree(parse-json('1')) ! jtree(-.) ! (jvalue() instance of xs:numeric)", true);
  }

  /** Coerce to expression. */
  @Test public void gh1798() {
    check("<a>1</a> coerce as xs:string", 1, root(Str.class));
    check(wrap(1) + "coerce as xs:string", 1, root(TypeCheck.class));
    check("(1, 2) coerce as xs:double+", "1\n2",
        empty(TypeCheck.class), root(DblSeq.class), count(Dbl.class, 2));
    check("(1.5, 2.5) coerce as xs:decimal+", "1.5\n2.5",
        empty(TypeCheck.class), root(DecSeq.class), count(Dec.class, 2));
    check("(1, 2) coerce as xs:float+", "1\n2",
        empty(TypeCheck.class), root(FltSeq.class), count(Flt.class, 2));
    check("(-128, 127) coerce as xs:byte+", "-128\n127",
        empty(TypeCheck.class), root(ItemSeq.class), count(Itr.class, 2));

    error("<a/> coerce as empty-sequence()", INVTYPE_X);
    error("(1, 128) coerce as xs:byte+", INVTYPE_X);
  }

  /** Treat and coerce, error messages. */
  @Test public void gh1799() {
    error("'a' coerce as node()", INVTYPE_X);
    error("'a' treat as  node()", NOTREAT_X_X_X);
  }

  /** Merge of operations with fn:not. */
  @Test public void gh1805() {
    check("<_/>[not(. = ('A', 'B'))][not(. = ('C', 'D'))]", "<_/>", count(CmpHashG.class, 1));
    check("<_/>[. != 'A'][. != 'B'][. != 'C'][. != 'D']", "<_/>",   count(CmpHashG.class, 1));

    check("(3, 4)[not(. = 1) and not(. = (2, 4))]", 3, count(NOT, 1), count(CmpHashG.class, 1));
    check("(3, 4)[not(. = (2, 4)) and . != 1]", 3, count(NOT, 1), count(CmpHashG.class, 1));

    check("(3, 4)[not(. = (2, 3)) and not(. = (1, 4))]", "",
        count(NOT, 1), count(CmpHashG.class, 1));
  }

  /** Comparisons with empty strings. */
  @Test public void gh1803() {
    check("<a/>[namespace-uri() eq '']", "<a/>", exists(NOT), empty(STRING));
    check("<a/>[local-name() eq '']", "", exists(NOT), empty(STRING));
    check("attribute { 'a' } { '' }[local-name() = '']", "", exists(NOT), empty(STRING));
    check("let $x := (<a/>, <a/>) where $x[. eq ''] return $x", "<a/>\n<a/>",
        exists(EMPTY), exists(SingleIterPath.class));

    check("string(<_/>) != ''", false, exists(EXISTS), exists(IterPath.class));
    check("string(<_/>) = ''", true, exists(EMPTY), exists(IterPath.class));
    check("string(<_/>) <= ''", true, exists(EMPTY), exists(IterPath.class));
    check("string(<_/>) >= ''", true, root(Bln.class));
    check("string(<_/>) < ''", false, root(Bln.class));

    check("('', 'a')[string() != '']", "a", root(IterFilter.class), empty(CmpG.class));
    check("('', 'a')[string() = '']", "", root(IterFilter.class), exists(NOT));
  }

  /** Comparisons with simple map operands. */
  @Test public void gh1804() {
    // rewritings in comparisons
    check("<_>A</_> ! text() = 'A'", true, exists(IterPath.class));
    check("let $a :=" + opaque("<_>A</_>") + " return $a ! text() = $a ! text()", true,
        root(Pipeline.class), empty(IterPath.class), empty(IterMap.class));

    // EBV rewritings
    check("<a><b/></a>[b ! ..]", "<a><b/></a>", exists(CachedPath.class));

    // absolute paths
    check("text { 'a' } ! <x>{ . }</x>/text() = 'a'", true, exists(Pipeline.class));
    check("string(<a>a</a>) ! <x>{ . }</x>/text() = 'a'", true, empty(DualIterMap.class));
    check("<a>a</a>/string() ! <x>{ . }</x>/text() = 'a'", true, empty(DualIterMap.class));
  }

  /** Rewrite if to where. */
  @Test public void gh1806() {
    check("let $a := <_/> return if ($a = '') then $a else ()", "<_/>",
        empty(If.class), empty(Where.class), exists(IterFilter.class));
    check("for $a in (1, 2) return if ($a = 3) then $a else ()", "",
        empty(If.class), empty(Where.class), root(IterFilter.class));

    check("for $t in ('a', 'b') return if($t) then $t else ()", "a\nb",
        root(IterFilter.class), exists(ContextValue.class));
    check("for $t in ('a', 'b') return $t[$t]", "a\nb",
        root(IterFilter.class), exists(ContextValue.class));

    check("for $i in 1 to 2\n" +
        "for $f in if ($i = 1) then 1 else ()\n" +
        "return $f + $i\n", 2, empty(GFLWOR.class));
  }

  /** If expression with empty branches. */
  @Test public void gh1809() {
    check("if(" + wrap(1) + "[. = 1]) then () else ()", "", empty());
    check("if(void(1)) then () else ()", "", root(VOID), count(VOID, 1));
  }

  /** EBV simplifications: if, switch, typeswitch. */
  @Test public void gh1813() {
    // if expression
    check("(1, 2) ! boolean(if(.) then 'a' else <a/>)", "true\ntrue", root(SingletonSeq.class));
    check("(1 to 2) ! boolean(if(.) then '' else ())", "false\nfalse", root(SingletonSeq.class));
    check("boolean(if(" + _RANDOM_DOUBLE.args() + ") then '' else 0)", "false",
        root(List.class), exists(VOID));

    check("(1, 2)[if(.) then 0.0e0 else 0.0]", "", empty());
    check("(1, 2)[if(.) then '' else xs:anyURI('')]", "", empty());

    // no rewriting of numbers > 0
    check("(1, 2)[. != 0] ! boolean(if(.) then 'a' else 1)", "true\ntrue", exists(If.class));

    // switch expression
    check("for $i in (1 to 3)\n" +
        "return if(switch($i)\n" +
        "  case 1 return 0\n" +
        "  case 2 return ''\n" +
        "  default return ()\n" +
        ") then 'fail' else ''", "\n\n", root(SingletonSeq.class));

    // typeswitch expression
    check("for $i in ('a', 1)\n" +
        "return if(typeswitch($i)\n" +
        "  case xs:integer return 0\n" +
        "  case xs:string  return ''\n" +
        "  default return ()\n" +
        ") then 'fail' else ''", "\n", root(SingletonSeq.class));
  }

  /** Simple map, index rewritings. */
  @Test public void gh1814() {
    execute(new CreateDB(NAME, "<x><y><z>A</z></y></x>"));
    check("exists(x[y/z = 'A'])", true, exists(ValueAccess.class));
    check("exists(x[y ! z = 'A'])", true, exists(ValueAccess.class));
  }

  /** Typing: data references. */
  @Test public void gh1816() {
    execute(new CreateDB(NAME, "<x><y/></x>"));
    check("x/z", "", empty());
    check("(x, y)/z", "", empty());
    check("(x | y)/z", "", empty());
    check("(if(" + _RANDOM_DOUBLE.args() + ") then x else y)/z", "", empty());
    check("(let $_ := " + _RANDOM_DOUBLE.args() + " return x)/z", "", empty());
    check("((# bla #) { x })/z", "", empty());
    check("(switch (" + _RANDOM_DOUBLE.args() + ")\n" +
      "  case 1 return ()\n" +
      "  default return x\n" +
      ")/z", "", empty());

    check("(x, void(()))/z", "", empty());
    check("(x | void(()))/z", "", empty());
    check("(if(" + _RANDOM_DOUBLE.args() + ") then x)/z", "", empty());
  }

  /** FLWOR, no results, nondeterministic expressions. */
  @Test public void gh1819() {
    check("for $_ in () return <x/>", "", empty());
    check("for $_ in void(1) return 1", "", root(VOID));
    check("let $_ := 1 return <x/>", "<x/>", root(CElem.class));
    check("let $_ := void(1) return 1", 1, root(List.class), exists(VOID));
    check("for $_ in 1 to 2 return 3", "3\n3", root(SingletonSeq.class));
    check("for $_ in 1 to 2 return ()", "", empty());

    // rewrite to simple map
    check("for $_ in 1 to 2 return <a/>", "<a/>\n<a/>", root(REPLICATE));
    check("for $_ in 1 to 2 return void(1)", "", root(REPLICATE));
  }

  /** Merge and/or expressions. */
  @Test public void gh1820() {
    // OR: merge
    check("(<_/>, <_/>) = 'a' or (<_/>, <_/>) = 'b'", false, empty(Or.class));
    check("(<_/>, <_/>) = 'a' or (<_/>, <_/>) = ('b', 'c')", false, empty(Or.class));
    check("<_>1</_>[. = 1 or . = 2]", "<_>1</_>", empty(Or.class), exists(CmpIR.class));
    check("<_>1</_>[not(. = 1) or . != (2, 3)]", "<_>1</_>", empty(Or.class));
    check("exists(let $x := <a><b>c</b><b>d</b></a> return $x[b = 'c' or b = 'd'])", true,
        count(CmpHashG.class, 1));

    // OR: no merge
    check("<_>1</_>[not(. = 1) or not(. = (2, 3))]", "<_>1</_>", exists(Or.class));
    check("<_>1</_>[. = 1 or not(. != (2, 3))]", "<_>1</_>", exists(Or.class));
    check("<_>1</_>[not(. = 1) or . = (2, 3)]", "", exists(Or.class));
    check("<_>1</_>[. = 1 or not(. = (2, 3))]", "<_>1</_>", exists(Or.class));

    check("<_>a</_>[. = 'a' or . != 'b']", "<_>a</_>", exists(Or.class));
    check("<_>a</_>[. = 'a' or .. != 'b']", "<_>a</_>", exists(Or.class));

    // AND: merge
    check("<_>1</_>[not(. = 1) and not(. = 2)]", "",
        exists(CmpIR.class), empty(CmpSimpleG.class));
    check("not((<_/>, <_/>) != 'a') and not((<_/>, <_/>) != 'b')", false,
        exists(CmpG.class), empty(CmpSimpleG.class));

    // AND: no merge
    check("(<_/>, <_/>) = 'a' and (<_/>, <_/>) = ('b', 'c')", false, exists(And.class));

    check("exists(let $x := <a><b>c</b><b>d</b></a> return $x[b = 'c' and b = 'd'])", true,
        count(CmpG.class, 2));

    check("<_>1</_>[. = 1 and . = 2]", "",
        count(CmpG.class, 1));
    check("<_>1</_>[not(. = 1) and . = 2]", "",
        count(CmpSimpleG.class, 2));
    check("<_>1</_>[. = 1 and not(. = 2)]", "<_>1</_>",
        count(CmpSimpleG.class, 2));

    check("(<_/>, <_/>) = '' and (<_/>, <_/>) = 'a'", false, exists(And.class));
  }

  /** Map/array lookups: better typing. */
  @Test public void gh1825() {
    check("[ 1 ](" + wrap(1) + ") instance of xs:integer", true, root(Bln.class));

    check("{ 'a': 2 }(" + wrap("a") + ") instance of xs:integer?", true, root(Bln.class));
    check("{ 1: 2 }(<_/>) instance of xs:integer?", true, root(Bln.class));
    check("{ 1: (2, 'a') }(<_/>) instance of xs:anyAtomicType*", true, root(Bln.class));
  }

  /** Rewriting of positional predicate. */
  @Test public void gh1827() {
    inline(true);
    check("declare function local:f($pos) { (1, 2)[position() < $pos] };\n" +
        "local:f(1)", "", empty());
  }

  /** Merge fn:empty and fn:exist functions. */
  @Test public void gh1829() {
    // paths with constructor roots are guarded: no union
    final String a = opaque("<a/>"), b = opaque("<b/>");
    check("exists(" + a + "/a) or exists(" + b + "/b)",
        false, root(Or.class), empty(BOOLEAN), empty(Union.class));
    check("declare %basex:inline(0) function local:f($a as element(), $b as element()) "
        + "{ exists($a/a) or exists($b/b) }; local:f(<a/>, <b/>)",
        false, exists(EXISTS), empty(Or.class), empty(BOOLEAN), exists(Union.class));
    check("for $i in (1 to 2)[. != 0] return exists($i[. = 1]) or exists($i[. = 2])",
        "true\ntrue", empty(Or.class), empty(EXISTS), root(DualMap.class));

    check(a + "/a or " + b + "/b", false, root(Or.class), empty(Union.class));
    check(a + "[a or b]", "", empty(Or.class), count(SingleIterPath.class, 1));

    check(a + "[empty(b)][empty(c)]", "<a/>", count(EMPTY, 1), count(SingleIterPath.class, 1));
    check(a + "[empty((b, c))]", "<a/>", count(SingleIterPath.class, 1));
    check("for $a in (<b/>, <c/>) return <a/>[empty(($a[. = 'i'], $a[. = 'j']))]", "<a/>\n<a/>",
        root(DualMap.class), exists(NOT), empty(If.class));

    check("for $a in (1 to 6)[. != 0] return <a/>[exists(($a[. = 1], $a[. = 1]))]",
        "<a/>", count(CmpSimpleG.class, 2), empty(EXISTS));

    check("exists(map:keys(map:entry(1, <_/>)))",
        true, root(Bln.class));
    check("exists(map:items(map:entry(1, <_/>)))",
        true, root(Bln.class));
    check("empty(map:keys(map:entry(1, <_/>)))",
        false, root(Bln.class));
    check("empty(map:items(map:entry(1, <_/>)))",
        false, root(Bln.class));

    // no rewritings
    check("exists(" + a + "/a) and exists(" + b + "/b)", false, exists(And.class), empty(EXISTS));
    check("for $i in (1 to 2)[. != 0] return exists($i[. = 1]) and exists($i[. = 2])",
        "false\nfalse", empty(And.class), empty(EXISTS), root(DualMap.class));
    check(a + "/a and " + b + "/b", false, exists(And.class));
    check(a + "[a and b]", "", count(SingleIterPath.class, 2));

    check(a + "[empty(b) or empty(c)]", "<a/>", exists(Or.class));

    final String e1 = " tokenize(" + wrap("a b") + ')', e2 = " tokenize(" + wrap("") + ')';
    check(EMPTY.args(e1)  + " and " + EMPTY.args(e2),  false, root(EMPTY));
    check(EXISTS.args(e1) + " or "  + EXISTS.args(e2), true,  root(EXISTS));
    check(EMPTY.args(e1)  + " or "  + EMPTY.args(e2),  true,  root(Or.class));
    check(EXISTS.args(e1) + " and " + EXISTS.args(e2), false, root(And.class));
    query("for $j in 6 to 11 "
        + "let $i := 1 "
        + "let $a := $i[. >= 2] "
        + "let $b := $j[. >= 11] "
        + "where exists($a) and exists($b) "
        + "return count($a)", "");
  }

  /** Documents with different default namespaces. */
  @Test public void gh1831() {
    execute(new CreateDB(NAME));
    execute(new Add("a.xml", "<x xmlns='x'/>"));
    execute(new Add("b.xml", "<x/>"));
    query("x", "<x/>");
  }

  /** Equality tests on QNames. */
  @Test public void gh1823() {
    query("declare namespace p = 'U';\n" +
      "prefix-from-QName(QName('U', 'a')[. = xs:QName(" + wrap("p:a") + ")]) or\n" +
      "prefix-from-QName(QName('U', 'p:a')[. = xs:QName(" + wrap("p:a") + ")])",
      true);
    query("let $f := function($a) { string($a) }\n" +
      "return distinct-values(($f(QName('U', 'l')), $f(QName('U', 'p:l'))))",
      "l\np:l");
  }

  /** Static typing, maps. */
  @Test public void gh1834() {
    query("declare function local:f() as map(xs:string, xs:string) {" +
      "  map:entry(<e/> ! string(), '')" +
      "}; local:f()?*", "");
    query("declare function local:f() as map(xs:string, xs:string) {" +
      "  map:put({}, <e/> ! string(), '')" +
      "}; local:f()?*", "");
  }

  /** Set Expressions: Merge operands. */
  @Test public void gh1838() {
    check("<_><a/></_>/(* union *[b])", "<a/>",
        empty(Union.class), empty(SingleIterPath.class), count(IterStep.class, 1));
    check("<_><a/></_>/(* intersect *[b])", "",
        empty(Intersect.class), count(SingleIterPath.class, 1), count(IterStep.class, 2));
    check("<_><a/></_>/(* except *[b])", "<a/>",
        empty(Except.class), exists(EMPTY), count(SingleIterPath.class, 1));

    check("<_><a/></_>/*/(.[self::a] union .[self::b])", "<a/>",
        empty(Union.class));

    check("<_><a/></_>/(.[b][c] union .[d])", "",
        empty(Union.class), exists(And.class), exists(Or.class));
    check("<_><a/></_>/(.[b][c] intersect .[d])", "",
        empty(Intersect.class), empty(And.class));
    check("<_><a/></_>/(.[b][c] except .[d])", "",
        empty(Except.class), exists(EMPTY), empty(And.class));

    check("<_><a/></_>/(a union self::a)", "<a/>", empty(Union.class));

    // no optimization
    check("<_><a/></_>/(a union a/*[b])", "<a/>", exists(Union.class));
    check("<_><a/></_>/(a union a/<b/>)", "<a/>\n<b/>", exists(Union.class));
    check("<_><a/></_>/(a[1] union a[2])", "<a/>", exists(Union.class));
    check("<_/>/(<b/>[*] union <c/>[*])", "", exists(Union.class));
  }

  /** Logical expressions, DNFs/CNFs. */
  @Test public void gh1839() {
    // no rewriting
    check(gh1839("$a or $b"), "fttt",
        count(And.class, 0), count(Or.class, 1));
    // no rewriting
    check(gh1839("$a and $b"), "ffft",
        count(And.class, 1), count(Or.class, 0));

    // optimized: $a
    check(gh1839("$a or ($a and $b)"), "fftt",
        count(And.class, 0), count(Or.class, 0));
    // optimized: $a
    check(gh1839("$a and ($a or $b)"), "fftt",
        count(And.class, 0), count(Or.class, 0));

    // optimized: $a and ($b or $c)
    check(gh1839("($a and $b) or ($a and $c)"), "fffffttt",
        count(And.class, 1), count(Or.class, 1));
    // optimized: $a or ($b and $c)
    check(gh1839("($a or $b) and ($a or $c)"), "fffttttt",
        count(And.class, 1), count(Or.class, 1));

    // optimized: $a or ($b and ($c or $d))
    check(gh1839("($a or $b) and ($a or $c or $d)"), "fffffttttttttttt",
        count(And.class, 1), count(Or.class, 2));
    // optimized: $a and ($b or ($c and $d))
    check(gh1839("($a and $b) or ($a and $c and $d)"), "fffffffffffttttt",
        count(And.class, 2), count(Or.class, 1));

    // optimized: $a and $b
    check(gh1839("($a and $b) or ($a and $b and $c)"), "fffffftt",
        count(And.class, 1), count(Or.class, 0));
    // optimized: $a or $b
    check(gh1839("($a or $b) and ($a or $b or $c)"), "fftttttt",
        count(And.class, 0), count(Or.class, 1));

    // no rewriting: common operands are not leading
    check(gh1839("($a and $c) or ($b and $c)"), "ffftfftt",
        count(And.class, 2), count(Or.class, 1));
    check(gh1839("($a or $c) and ($b or $c)"), "ffttfttt",
        count(And.class, 1), count(Or.class, 2));

    // preserve guards
    final String h = "declare %basex:inline(0) function h($e, $f) { ";
    check(h + "($e != 0 and 10 div $e > 1) or ($f and 10 div $e > 1) }; h(0, false())", false);
    check(h + "($e = 0 or 10 div $e > 1) and ($f or 10 div $e > 1) }; h(0, true())", true);
    check(h + "(1, 2)[$e = 0 or 10 div $e > 1][$f or 10 div $e > 1] }; h(0, true())", "1\n2");
  }

  /**
   * Creates a query that concatenates booleans in a string.
   * @param query query string
   * @return query
   */
  private static String gh1839(final String query) {
    // extract variable names from query
    final StringList vars = new StringList();
    for(final String var : query.split("\\$")) {
      if(var.isEmpty()) continue;
      final char ch = var.charAt(0);
      if(Character.isLetter(ch)) vars.addUnique(String.valueOf(ch));
    }

    // generate query string with FLWOR expression
    final StringBuilder sb = new StringBuilder().append("string-join(\n");
    for(final String var : vars) {
      sb.append("  for $").append(var).append(" in (0, 1) !");
      sb.append(wrapContext()).append("! xs:boolean(.)\n");
    }
    sb.append("  return if(").append(query).append(") then 't' else 'f'\n");
    return sb.append(")").toString();
  }

  /** Combine position predicates. */
  @Test public void gh1840() {
    check("(1, 2, 3)[position() = 1 or position() = 1]", 1, root(Itr.class));
    check("(1, 2, 3)[position() = 1 or position() = 2]", "1\n2", root(RangeSeq.class));
    check("(1, 2, 3)[position() = 1 or position() = 3]", "1\n3", count(IntPos.class, 2));

    check("(1, 2, 3)[position() = 1 to 2 or position() = 1]", "1\n2", root(RangeSeq.class));
    check("(1, 2, 3)[position() = 1 to 2 or position() = 2]", "1\n2", root(RangeSeq.class));
    check("(1, 2, 3)[position() = 1 to 2 or position() = 3]", "1\n2\n3", root(RangeSeq.class));

    check("(1, 2, 3)[position() = 1 to 2 and position() = 1]", 1, root(Itr.class));
    check("(1, 2, 3)[position() = 1 to 2 and position() = 2 to 3]", 2, root(Itr.class));
    check("(1, 2, 3)[position() = 1 to 2 and position() = 3]", "", empty());
  }

  /** Distinct integer sequences. */
  @Test public void gh1841() {
    check("<_/>[position() = (1, 1)]", "<_/>", root(CElem.class));
    check("<_/>[position() = (1, 2, 1)]", "<_/>", root(CElem.class));
    check("<_/>[position() = (1, 2, 2.1)]", "<_/>", root(CElem.class));
    check("<_/>[position() = (3, 2, 2.1, 1)]", "<_/>", root(CElem.class));
  }

  /** Flatten expression lists. */
  @Test public void gh1842() {
    check("(<a/>, (<b/>, <c/>))", "<a/>\n<b/>\n<c/>", count(List.class, 1));

    check("count(<a/> union (<b/> union <c/>))", 3, count(Union.class, 1));
    check("count(<a/> intersect (<b/> intersect <c/>))", 0, root(Itr.class));
    check("count(<a/> except (<b/> except <c/>))", 1, root(Itr.class));

    check("<a/> ! (. > '0' or (. < '1' or . < '2'))", true, count(Or.class, 1));
    check("<a/> ! (. = '0' and (. < '1' and . != '2'))", false, count(And.class, 1));

    check("(<_/>[. != 'a'])[. != 'b']\n", "<_/>", count(IterFilter.class, 1), exists(NOT));
  }

  /** Merge simple map and filter expressions. */
  @Test public void gh1843() {
    check("(1, 2) ! .[. = 1]", 1, root(IterFilter.class));
    check("('a', 'b') ! .[. = 'b']", "b", root(IterFilter.class));
    check("(1, 2)[. = 1] ! .[. = 1]", 1, root(IterFilter.class), count(CmpSimpleG.class, 1));
  }

  /** Rewrite filters to simple maps. */
  @Test public void gh1845() {
    check("boolean(<a>A</a>[contains(., 'A')])", true, empty(IterFilter.class));
    check("for $n in (<a/>, <b/>) return if($n[name() = 'a']) then 1 else 2", "1\n2",
        empty(IterFilter.class));
    check("boolean(<a/>[data()][. = 'A'])", false, empty(BOOLEAN));
  }

  /** Name tests in where clauses, index rewritings. */
  @Test public void gh1851() {
    check("for $c in 1 to 10 return $c[. = 1]", 1, root(IterFilter.class));

    // move filters with positional tests and variable references into simple map
    check("for $c in 1 to 10 return $c[.]", 1, root(DualMap.class));
    check("for $c in 1 to 10 return $c[position() = (0, 2)]", "", empty());

    // no rewriting: position checks are replaced by items-at
    check("for $c in 1 to 10 return $c[position() =" + wrap(2) + "]", "", root(DualMap.class));
    check("for $c in 1 to 10 return $c[$c]", 1, root(DualMap.class));
  }

  /** Set expressions, DNFs/CNFs. */
  @Test public void gh1852() {
    // no rewriting
    check(gh1852("$a() union $b()"),
        "fttt", count(Intersect.class, 0), count(Union.class, 1));
    // no rewriting
    check(gh1852("$a() intersect $b()"),
        "ffft", count(Intersect.class, 1), count(Union.class, 0));

    // optimized: $a()
    check(gh1852("$a() union ($a() intersect $b())"),
        "fftt", count(Intersect.class, 0), count(Union.class, 0));
    // optimized: $a()
    check(gh1852("$a() intersect ($a() union $b())"),
        "fftt", count(Intersect.class, 0), count(Union.class, 0));

    // optimized: $a() intersect ($b() union $c)
    check(gh1852("($a() intersect $b()) union ($a() intersect $c())"),
        "fffffttt", count(Intersect.class, 1), count(Union.class, 1));
    // optimized: $a() union ($b() intersect $c())
    check(gh1852("($a() union $b()) intersect ($a() union $c())"),
        "fffttttt", count(Intersect.class, 1), count(Union.class, 1));

    // optimized: $a() union ($b() intersect ($c() union $d))
    check(gh1852("($a() union $b()) intersect ($a() union $c() union $d())"),
        "fffffttttttttttt", count(Intersect.class, 1), count(Union.class, 2));
    // optimized: $a() intersect ($b() union ($c() intersect $d()))
    check(gh1852("($a() intersect $b()) union ($a() intersect $c() intersect $d())"),
        "fffffffffffttttt", count(Intersect.class, 2), count(Union.class, 1));

    // optimized: $a() intersect $b()
    check(gh1852("($a() intersect $b()) union ($a() intersect $b() intersect $c())"),
        "fffffftt", count(Intersect.class, 1), count(Union.class, 0));
    // optimized: $a() union $b()
    check(gh1852("($a() union $b()) intersect ($a() union $b() union $c())"),
        "fftttttt", count(Intersect.class, 0), count(Union.class, 1));
  }

  /**
   * Creates a query that concatenates booleans in a string.
   * @param query query string
   * @return query
   */
  private static String gh1852(final String query) {
    // extract variable names from query
    final StringList vars = new StringList();
    for(final String var : query.split("\\$")) {
      if(var.isEmpty()) continue;
      final char ch = var.charAt(0);
      if(Character.isLetter(ch)) vars.addUnique(String.valueOf(ch));
    }

    // generate query string with FLWOR expression
    final StringBuilder sb = new StringBuilder();
    sb.append("let $n := <n/>\n");
    sb.append("return string-join(\n");
    for(final String var : vars) {
      sb.append("  for $").append(var).append(" in (function() {}, function() { $n })\n");
    }
    sb.append("  return if(").append(query).append(") then 't' else 'f' \n");
    return sb.append(")").toString();
  }

  /** Name tests in where clauses, index rewritings. */
  @Test public void gh1853() {
    execute(new CreateDB(NAME, "<a><b/></a>"));
    check("for $e in //* where name($e) = 'b' return $e", "<b/>", empty(Function.NAME));
    check("for $e in //* where local-name($e) = 'e' return $e", "", empty());
  }

  /** Nested predicates in FLWOR expression. */
  @Test public void gh1855() {
    execute(new CreateDB(NAME, "<a><b c='d'>e</b></a>"));
    check("count(let $e := 'e' return a[b[@c = 'd'] = $e])", 1,
        exists(ValueAccess.class));
    check("count(let $e := 'e' let $f := a[b[@c = 'd'] = $e] return $f)", 1,
        exists(ValueAccess.class));
  }

  /** Reoptimize newly created fn:boolean instances. */
  @Test public void gh1856() {
    check("if(" + opaque("<a/>") + "/text()) then true() else false()", false, root(EXISTS));
  }

  /** Enforce index pragma, full-text. */
  @Test public void gh1860() {
    query(_DB_CREATE.args(NAME, "<_>a</_>", "_.xml", " { 'ftindex': true() }"));
    query("(# db:enforceindex #) {\n" +
      "  let $t := 'a'\n" +
      "  for $db in '" + NAME + "'\n" +
      "  return" + _DB_GET.args(" $db") + "/_[text() contains text { $t }]\n" +
      "}",
      "<_>a</_>");
  }

  /** Logical expressions, tertium non datur. */
  @Test public void gh1863() {
    check("(true(), false()) ! (. and not(.))", "false\nfalse", root(SingletonSeq.class));
    check("(true(), false()) ! (. or  not(.))", "true\ntrue",   root(SingletonSeq.class));
    check("(true(), false()) ! (not(.) and .)", "false\nfalse", root(SingletonSeq.class));
    check("(true(), false()) ! (not(.) or  .)", "true\ntrue",   root(SingletonSeq.class));

    check("(true(), false()) ! (. = false() and . = true())", "false\nfalse",
        root(SingletonSeq.class));
    check("(true(), false()) ! (. = true() or . = false())", "true\ntrue",
        root(SingletonSeq.class));

    check("for $i in 1 to 2 return $i and $i = 1 and not($i)", "false\nfalse",
        root(SingletonSeq.class));

    check("<a/>[text() = 'a']['ignored'][not(text() = 'a')]", "", empty());
    check("<a/>[not(text() = 'a')]['ignored'][text() = 'a']", "", empty());
  }

  /** Inline paths in FLWOR expressions. */
  @Test public void gh1865() {
    execute(new CreateDB(NAME, "<a><b c='d'><c/></b><c/></a>"));

    // child, attribute, self axis: merge steps
    check("for $a in /* return $a/c", "<c/>", empty(GFLWOR.class));
    check("for $n in //* return $n/c", "<c/>\n<c/>", empty(GFLWOR.class));
    check("for $n in //(a, b, c) return $n/@*", "c=\"d\"", empty(GFLWOR.class));
    check("for $n in //(a, b, c) return $n/self::d", "", empty(GFLWOR.class));

    // other axes: rewrite to simple map operator
    check("count(for $c in //c return $c/..)", 2, exists(DualMap.class));
    check("count(for $c in //* return $c//c)", 3, exists(DualIterMap.class));
    check("count(for $c in //* return $c/following::*)", 2, exists(DualIterMap.class));
    check("let $n := reverse((<a>A</a>, <b>B</b>)) return $n/text()", "B\nA",
        root(CachedPath.class));
  }

  /** FLWOR: Return clause, filter expression. */
  @Test public void gh1867() {
    check("for $a at $p in (1, 2) return $a[. = $p]", "1\n2", root(GFLWOR.class));
  }

  /** Distinct-values, optimization of arguments. */
  @Test public void gh1868() {
    check("let $s as xs:string* := distinct-values(" + wrap("x") + "! string()) return $s",
        "x", root(STRING));
  }

  /** Simple map, positional predicates. */
  @Test public void gh1874() {
    check("(1 to 10) ! .[.]", 1);
  }

  /** EBV Rewritings: count(expr), numeric checks. */
  @Test public void gh1875() {
    check("boolean(count(" + wrap("A") + "[. >= 'A']))", true, empty(COUNT));
    check("boolean(count(" + wrap("A") + "[. >= 'A']) != 0)", true, empty(COUNT));
  }

  /** Switch Expression: Rewrite to 'if' expression. */
  @Test public void gh1877() {
    check("switch(<_/>) case '' return 1 default return 2", 1, root(If.class));
    check("switch(<_/>) case '' case 'x' return 1 default return 2", 1, root(If.class));
  }

  /** Singleton sequences in predicates. */
  @Test public void gh1878() {
    query("<a/>[(1 to 2) ! 1]", "<a/>");
    query("<a/>[" + REPLICATE.args(1, 2) + ']', "<a/>");
  }

  /** Lacking filter rewriting. */
  @Test public void gh1879() {
    check("let $a := <a/> return $a[$a/self::a]", "<a/>", root(CElem.class));
    check("let $a := <a/> return $a[./self::a]", "<a/>", root(CElem.class));
    check("let $a := <a/> return $a[self::a]", "<a/>", root(CElem.class));
  }

  /** Single let, inline where clause. */
  @Test public void gh1880() {
    check("let $a := <a/> where $a return $a", "<a/>",
        empty(GFLWOR.class), root(CElem.class));
    check("let $a := <a/> where $a/self::a return $a", "<a/>",
        empty(GFLWOR.class), root(CElem.class));
    check("let $a := <a/> where $a/self::a return $a[. = '']", "<a/>",
        empty(GFLWOR.class), count(IterFilter.class, 1));
    check("let $a := <a/> where $a[. = ''] return $a/self::a", "<a/>",
        empty(GFLWOR.class), root(IterFilter.class));
    check("let $a as element(a) := <a/> where $a return $a", "<a/>",
        root(CElem.class));

    // skip rewritings: let
    check("let $e := (<a/>, <b/>) where $e/self::a return $e", "<a/>\n<b/>", root(GFLWOR.class));
    check("let score $s := <a/> where $s return $s", "", root(GFLWOR.class));
  }

  /** Typeswitch: default branch with variable. */
  @Test public void gh1883() {
    query(
      "typeswitch(<x/> update { delete node x }) " +
      " case $i as xs:int return '-' " +
      " default $i return $i", "<x/>");
  }

  /** Simplify if expressions and comparisons. */
  @Test public void gh1885() {
    check("(0, 1)[. >= 0] ! ((if(.) then 'S' else 'P') = 'S')", "false\ntrue", empty(If.class));
    check("(0, 1)[. >= 0] ! ((if(.) then 'S' else 'P') != 'S')", "true\nfalse", empty(If.class));
    check("(0, 1)[. >= 0] ! ((if(.) then 'S' else 'P') = 'P')", "true\nfalse", empty(If.class));
    check("(0, 1)[. >= 0] ! ((if(.) then 'S' else 'P') != 'P')", "false\ntrue", empty(If.class));

    check("(0, 1) ! ((if(.) then <_/> else ()) = <_/>)", "false\ntrue", empty(If.class));
    check("(0, 1) ! ((if(.) then (1, 2) else ()) = (1, 2))", "false\ntrue", empty(If.class));
    check("(if((1, 2)[. = 0]) then () else (1, 2)) = (1, 2)", true, empty(If.class), root(NOT));

    check("(0, 1)[. >= 0] ! ((if(.) then 'S' else 'P') = 'X')", "false\nfalse", empty(If.class));
  }

  /** Simple map implementation for two operands. */
  @Test public void gh1889() {
    check("(1 to 2) ! <a/>", "<a/>\n<a/>", root(REPLICATE));
    check("(3 to 13) ! void(.)", "", root(DualMap.class));
  }

  /** Rewrite FLWOR to simple map. */
  @Test public void gh1890() {
    check("for $i in (1 to 2)[. >= 0] return ($i + $i)", "2\n4", root(DualMap.class));
    check("for $a in (1 to 2)[. >= 0] for $b in (1 to 2) return ($a * 2)", "2\n2\n4\n4",
        root(DualIterMap.class), exists(REPLICATE));
  }

  /** Inlining in update expression. */
  @Test public void gh1891() {
    query("(<a/>, <b/>) update { rename node . as name() }", "<a/>\n<b/>");
    query("(<a/>, <b/>) ! . update { rename node . as name() }", "<a/>\n<b/>");
    query("(<a/>, <b/>) ! (. update { rename node . as name() })", "<a/>\n<b/>");
    query("for $n in (<a/>, <b/>) return $n ! . update { rename node . as name() }", "<a/>\n<b/>");
    query("'s' ! (<a/> update { delete node . })", "<a/>");
  }

  /** Static properties of closures. */
  @Test public void gh1892() {
    inline(true);
    check("1 ! (let $a := . return function() { $a }) ! .()", 1, root(Itr.class));
    query("function() { for $a in (1, 2) return function() { $a } }() ! .()", "1\n2");
  }

  /** FLWOR, positional variable. */
  @Test public void gh1893() {
    check("for $a at $p in 6 to 8 return $p", "1\n2\n3", root(RangeSeq.class));
    check("for $a at $p in ('a', 'b') return $p", "1\n2", root(RangeSeq.class));
  }

  /** Inline variables into simple map. */
  @Test public void gh1895() {
    check("let $a := (<a/>, <b/>) return $a ! name()", "a\nb", root(DualMap.class));
    check("let $doc := <e a=''/> return $doc/@a ! node-name()", "#a", root(NODE_NAME));
  }

  /** Simple maps, inline operands. */
  @Test public void gh1897() {
    inline(true);
    check("<a/> ! name()", "a", root(Function.NAME));
    check("'s' ! <_>{ . }</_>", "<_>s</_>", root(CElem.class));
    check("count#1 ! .('a')", 1, root(Itr.class));

    // do not generate nested node constructors
    check("namespace-uri(<a><b/></a>) ! <x xmlns='x'>{ . }</x> ! name()",
        "x", root(Pipeline.class));
  }

  /** Rewritings of positional tests. */
  @Test public void gh1898() {
    // argument of items-at can be a sequence of numbers
    check("for $a in (1, 2) return $a[$a[.]]", 1, root(DualMap.class));
    check("for $a in (2, 3) return $a[$a[.]]", "", root(DualMap.class));
  }

  /** Inline filter expressions. */
  @Test public void gh1899() {
    check("for $a in (1, 'a') let $b := $a[.] return $a[$b]", "1\na",
        empty(Let.class), exists(HoistedFilter.class));
    check("function($a, $b) { $a ! element s { .[$b] } }(<a/>, ())", "<s/>",
        exists(HoistedFilter.class));
  }

  /** Inline cast expressions. */
  @Test public void gh1901() {
    check("<a id='x'/>/@id ! xs:string(.)", "x", root(Cast.class));
    check(opaque("<_/>") + "/@id ! data()", "", root(DATA));
    check("<_/>[data()] ! base-uri()", "", root(BASE_URI));
    check("<_/>[not(data())] ! base-uri()", "", root(BASE_URI));
  }

  /** Size of type check results. */
  @Test public void gh1902() {
    inline(true);
    check("function() as xs:string+ {" + REPLICATE.args(" <x/>", 10000000000L) + " }() "
        + "=> count()",
      "10000000000", root(Itr.class));
    check("function() as xs:double+ { 1 to 100000000000000 }() => count()",
      "100000000000000", root(Itr.class));
  }

  /** Inlining of simple map operands. */
  @Test public void gh1905() {
    check("<a>b</a>/self::a ! string() ! element xml { . }", "<xml>b</xml>");
    check("<a>b</a>/self::a ! string() ! string() ! element xml { . }", "<xml>b</xml>");
    check("<a>b</a>/self::a ! string() ! string() ! string() ! element xml { . }", "<xml>b</xml>");
  }

  /** Type check, refine occurrence indicator. */
  @Test public void gh1906() {
    inline(true);
    check("function() as xs:string* { <_/> }() instance of xs:string*", true, root(Bln.class));
    check("function() as xs:string* { <_/> }() instance of xs:string+", true, root(Bln.class));
    check("function() as xs:string* { <_/> }() instance of xs:string?", true, root(Bln.class));
    check("function() as xs:string* { <_/> }() instance of xs:string ", true, root(Bln.class));

    check("function() as xs:string+ { <_/> }() instance of xs:string*", true, root(Bln.class));
    check("function() as xs:string+ { <_/> }() instance of xs:string+", true, root(Bln.class));
    check("function() as xs:string+ { <_/> }() instance of xs:string?", true, root(Bln.class));
    check("function() as xs:string+ { <_/> }() instance of xs:string ", true, root(Bln.class));

    check("function() as xs:string? { <_/> }() instance of xs:string*", true, root(Bln.class));
    check("function() as xs:string? { <_/> }() instance of xs:string+", true, root(Bln.class));
    check("function() as xs:string? { <_/> }() instance of xs:string?", true, root(Bln.class));
    check("function() as xs:string? { <_/> }() instance of xs:string ", true, root(Bln.class));

    check("function() as xs:string  { <_/> }() instance of xs:string*", true, root(Bln.class));
    check("function() as xs:string  { <_/> }() instance of xs:string+", true, root(Bln.class));
    check("function() as xs:string  { <_/> }() instance of xs:string?", true, root(Bln.class));
    check("function() as xs:string  { <_/> }() instance of xs:string ", true, root(Bln.class));
  }

  /** Atomization of group by expressions. */
  @Test public void gh1907() {
    query("let $i := 1 group by $n := ([], [ $i ]) return $n", 1);
    query("let $i := 1 group by $n := ([], [ $i ]) return $i", 1);
    query("let $i := 1 group by $n := ([], [ 1 ]) return $i", 1);
    query("let $i := 1 group by $n := ([], [ ]) return $i", 1);
    query("let $i := 1 group by $n := () return $i", 1);
  }

  /** Node constructors, better typing. */
  @Test public void gh1908() {
    check("<a/> treat as element(a)", "<a/>", root(CElem.class));
    check("attribute a {} treat as attribute(a)", "a=\"\"", root(CAttr.class));
    check("<?a?> treat as processing-instruction(a)", "<?a?>", root(CPI.class));
    check("<xml:a/> treat as element(xml:a)", "<xml:a/>", root(CElem.class));
    check("element Q{_}a {} treat as element(Q{_}a)", "<a xmlns=\"_\"/>", root(CElem.class));

    check("function() as element(a) { <a/> }() " +
        "instance of element(a)",
        true, root(Bln.class));
    check("function() as attribute(a) { attribute a {} }() " +
        "instance of attribute(a)",
        true, root(Bln.class));
    check("function() as processing-instruction(a) { <?a?> }() " +
        "instance of processing-instruction(a)",
        true, root(Bln.class));

    check("function() as element(xml:a) { <xml:a/> }() " +
        "instance of element(xml:a)",
        true, root(Bln.class));
    check("function() as element(Q{_}a) { element Q{_}a {} }() " +
        "instance of element(Q{_}a)",
        true, root(Bln.class));
  }

  /** Elvis Operator rewritings. */
  @Test public void gh1911() {
    check("head((<a/>[data()], 1))", 1, root(Otherwise.class));
    check("head((<a/>[data()], <b/>[data()], <c/>[data()]))", null, empty(Otherwise.class));

    check("head((1, <_/>))", 1, root(Itr.class));
    check("head((<item/>, <default/>))", "<item/>", root(CElem.class));

    check("let $a := <a/>[data()] return if($a) then $a else ()", "", root(IterFilter.class));
    check("let $a := <a/>[data()] return if($a) then $a else 0", 0, root(Otherwise.class));
    check("if(trace(<a/>)) then trace(<a/>) else 0", "<a/>", root(If.class));

    check("let $x := <x/> for $a in 1 to 2 for $b in $x return ($b, $b)[1]", "<x/>\n<x/>",
        root(REPLICATE)
    );
  }

  /** Discard redundant union tests. */
  @Test public void gh1914() {
    check("<a/>/(self::* | self::a)", "<a/>", root(CElem.class));

    final String a = opaque("<a/>");
    check(a + "/(* | a)", "", type(IterStep.class, "element()*"));
    check(a + "/(a | *)", "", type(IterStep.class, "element()*"));
    check(a + "/(a | * | b)", "", type(IterStep.class, "element()*"));

    check("(<a/> | <b/> | <a/>)/self::b", "<b/>", type(Union.class, "element(a|b)+"));
    check("(<a/>, <b/>, <a/>)/self::b", "<b/>", type(Union.class, "element(a|b)+"));
    check("count((<a/> | <b/>, <b/> | <a/>))", 4, type(List.class, "element(a|b)+"));
  }

  /** Push type checks into expressions. */
  @Test public void gh1915() {
    check("(switch(" + wrap("a") + ") "
        + "  case 'a' return <a/> "
        + "  case 'b' return <b/> "
        + "  default  return error()"
        + ") coerce as element(a)",
        "<a/>", exists("SwitchGroup/TypeCheck"));
    check("for $e in (<a/>, <b/>) "
        + "return (typeswitch($e) "
        + "  case element(a) return <a/> "
        + "  case element(b) return <b/> "
        + "  default return error() "
        + ") coerce as element()",
        "<a/>\n<b/>", empty(Treat.class));
  }

  /** Inline type checks. */
  @Test public void inlineTypeCheck() {
    // pipeline
    check("((# basex:nondeterministic #) {" + wrap(1) + " } -> (if(. = 1) then . else 2)) "
        + "coerce as xs:integer",
        1, root(Pipeline.class), exists("Pipeline/If/TypeCheck"));
    // otherwise: leading operands may be empty
    check("(" + wrap(1) + "[. = 2] otherwise" + wrap(3) + ") coerce as xs:integer", 3,
        root(Otherwise.class), exists("Otherwise/TypeCheck[@to = 'xs:integer?']"),
        exists("Otherwise/TypeCheck[@to = 'xs:integer']"));
    // otherwise: arrays may be atomized to empty sequences
    error("(([], 1)[random:integer(1) + 1] otherwise 5) coerce as xs:integer", INVTYPE_X);
    // FLWOR with let clauses: any cardinality
    check("(let $a :=" + wrap(1) + " let $b :=" + wrap(2)
        + " return if($a = $b) then $a else $b) coerce as xs:integer", 2,
        root(GFLWOR.class), exists("If/TypeCheck"));
    // failing branch: the error keeps the result type
    check("(if(" + wrap(1) + " = 2) then 'a' else 1) coerce as xs:integer", 1,
        type(If.class, "xs:integer"), exists(FnError.class));
    // no static error if the return clause may never be evaluated
    check("declare function local:f($x) as xs:integer* { "
        + "for tumbling window $w in $x start when true() return 'a' }; "
        + "local:f(" + wrap(0) + "[. = 1])", "", exists(GFLWOR.class));
  }

  /** Rewrite side-effecting let expressions. */
  @Test public void gh1917() {
    check("let $a := (# basex:nondeterministic #) { <a/> } return $a ! name()",
        "a", root(Pipeline.class));
  }

  /** Rewrite list to replicate. */
  @Test public void gh1918() {
    check("(1, 1)", "1\n1", root(SingletonSeq.class));
    check("let $a := (<a/>, <a/>) return $a[1] is $a[2]", false, exists(REPLICATE));

    // partial rewrites
    check("1, 1, <a/>", "1\n1\n<a/>", exists(SingletonSeq.class));
    check("<a/>, 1, 1", "<a/>\n1\n1", exists(SingletonSeq.class));
  }

  /** Node-constructing functions must not be pre-evaluated (fresh identity per call). */
  @Test public void preEvalConstructors() {
    // constant argument: parse-xml is not pre-evaluated to a document value
    check("parse-xml('<a/>')", "<a/>", exists(PARSE_XML));

    // identical constructions in a list: rewritten to replicate, but nodes stay distinct
    check("let $d := (parse-xml('<a/>'), parse-xml('<a/>')) return $d[1] is $d[2]", false,
        exists(REPLICATE), exists(PARSE_XML));

    // separate calls yield distinct node identities
    check("let $a := parse-xml('<a/>'), $b := parse-xml('<a/>') return $a is $b", false);
    check("count(distinct-ordered-nodes((parse-xml('<a/>'), parse-xml('<a/>'))))", 2,
        exists(PARSE_XML));
    check("count(distinct-ordered-nodes((json-to-xml('{}'), json-to-xml('{}'))))", 2,
        exists(JSON_TO_XML));
    check("count(distinct-ordered-nodes((csv-to-xml('a'), csv-to-xml('a'))))", 2,
        exists(CSV_TO_XML));
  }

  /** Switch expression: static and dynamic cases. */
  @Test public void gh1919() {
    query("switch('x') case" + wrap("x") + "return 1 case 'x' return 2 default return 3", 1);
  }

  /** Switch expression, merge branches. */
  @Test public void gh1920() {
    check("switch(<_/>) case 'a' return 1 case 'b' return 1 case 'c' return 2 default return 3", 3,
        root(Switch.class), count(SwitchGroup.class, 3));
    check("switch(<_/>) case 'a' return 1 case 'b' return 2 case 'c' return 2 default return 3", 3,
        root(Switch.class), count(SwitchGroup.class, 3));
    check("switch(<_/>) case 'a' return 1 case 'b' return 2 case 'c' return 3 default return 3", 3,
        root(Switch.class), count(SwitchGroup.class, 3));

    check("switch(" + wrap("a") + ") case 'a' return 1 case 'b' return 1 default return 2", 1,
        root(If.class));
    check("switch(" + wrap("a") + ") case 'a' return 1 case 'b' return 2 default return 2", 1,
        root(If.class));
    check("switch(<_/>) case 'a' return 1 case 'b' return 1 case 'c' return 1 default return 2", 2,
        root(If.class));

    check("switch(" + wrap("a") + ") case 'a' return 1 default return 1", 1,
        root(Itr.class));
    check("switch(" + wrap("a") + ") case 'a' return 1 case 'b' return 1 default return 1", 1,
        root(Itr.class));
    check("switch(<_/>) case 'a' return 1 case 'b' return 1 case 'c' return 1 default return 1", 1,
        root(Itr.class));
  }

  /** Rewrite integer lists to range sequences. */
  @Test public void gh1924() {
    check("1, 2", "1\n2", root(RangeSeq.class));
    check("-1, 0, 1", "-1\n0\n1", root(RangeSeq.class));
    check("1, 2 to 3", "1\n2\n3", root(RangeSeq.class));
    check("5, 6 to 7, 8", "5\n6\n7\n8", root(RangeSeq.class));
    check("5 to 6, 7 to 8", "5\n6\n7\n8", root(RangeSeq.class));
    check("5 to 6, 8", "5\n6\n8", root(BytSeq.class));
    check("1, 3 to 4", "1\n3\n4", root(BytSeq.class));

    // partial rewrites
    check("<a/>, 0 to 1", "<a/>\n0\n1", exists(RangeSeq.class));
    check("0 to 1, <a/>", "0\n1\n<a/>", exists(RangeSeq.class));
    check("0 to 1, <a/>, 2 to 3", "0\n1\n<a/>\n2\n3", count(RangeSeq.class, 2));
    check("0, 1, <a/>, 2, 3", "0\n1\n<a/>\n2\n3", count(RangeSeq.class, 2));
    check("0, 1 to 2, <a/>, 2 to 3, 4", "0\n1\n2\n<a/>\n2\n3\n4",
        count(RangeSeq.class, 2), empty(Itr.class));
    check("0 to 1, 2 to 3, <a/>", "0\n1\n2\n3\n<a/>", count(RangeSeq.class, 1));
    check("0, reverse(1 to 2), <a/>", "0\n2\n1\n<a/>", count(RangeSeq.class, 1), exists(Itr.class));
    check("xs:byte(0), 1, 2, <a/>", "0\n1\n2\n<a/>", exists(RangeSeq.class));
    check("1 to 2, 1 to 2, 3, <a/>", "1\n2\n1\n2\n3\n<a/>", count(RangeSeq.class, 2));
  }

  /** DDO property of recursive function. */
  @Test public void gh1927() {
    query("declare function local:a($a) as xs:boolean {"
        + "if ($a) then local:a(text { '' }) "
        + "else if ($a) then local:a($a) "
        + "else false() }; "
        + "local:a(()) ! text { . }", false);
    query("declare function local:a($a) as xs:boolean {"
        + "if ($a) then local:a(text { '' }) "
        + "else if ($a) then local:a($a) "
        + "else false() }; "
        + "let $c := local:a(()) return text { $c }", false);
  }

  /** Pre-evaluate lookup expressions. */
  @Test public void gh1928() {
    // pre-evaluate lookup with zero or single input items
    check("()?1", "", empty());
    check("()?*", "", empty());
    check("{ 1: 2 }?*", 2, root(Itr.class));
    check("[ 1 ]?*", 1, root(Itr.class));
    check("(({ 1: 'A', 'x': 'B' }) treat as function(xs:anyAtomicType) as xs:string?)?1",
        "A", root(Str.class));

    // do not pre-evaluate lookups with multiple input items
    check("([ 1 ], { 2: 3 })?*", "1\n3", root(Lookup.class));
  }

  /** Rewrite distinct sequence checks. */
  @Test public void gh1930() {
    check("(1 to 2)[. = (5, 4, 3, 1, 2, 5)]", "1\n2", exists(RangeSeq.class));
    check("distinct-values((5, 3, 4, 2, 1, 6, 1))", "5\n3\n4\n2\n1\n6", root(BytSeq.class));
  }

  /** Rewrite group by to distinct-values(). */
  @Test public void gh1932() {
    check("for $a in 1 to 2 group by $a return $a", "1\n2", root(RangeSeq.class));
    check("for $a in 1 to 2 group by $b := $a return $b", "1\n2", root(RangeSeq.class));
    check("for $a in 1 to 2 group by $b := data($a) return $b", "1\n2", root(RangeSeq.class));

    check("for $a in (1, 2) group by $a return $a", "1\n2", root(RangeSeq.class));
    check("for $a in (1, 3) group by $a return $a", "1\n3", root(BytSeq.class));
    check("for $a in (1, 'a', 1) group by $a return $a", "1\na", root(ItemSeq.class));

    check("for $p in (1 to 2)[. >= 0] group by $q := string($p) return $q",
        "1\n2", root(DISTINCT_VALUES), exists(DualMap.class));
    check("for $a in (1 to 2)[. >= 0] group by $a return $a coerce as xs:double",
        "1\n2", root(DualMap.class));

    check("for $a in (1 to 2)[. >= 0] group by $b := string($a) return $b || 'x'",
        "1x\n2x", count(DualMap.class, 2));

    // do not rewrite group by clauses if value is not a single atomic item
    check("for $a in (1 to 6) group by $g := [ $a mod 1 ] return $g", 0, root(Itr.class));
    check("for $a allowing empty in () group by $a return $a", "", root(GFLWOR.class));
    check("for $a in (1 to 6) group by $g := [] return $g", "", root(GFLWOR.class));
    check("for $a as xs:byte in (1 to 2)[. >= 0] group by $a return $a", "1\n2",
        root(DISTINCT_VALUES), exists(GFLWOR.class));
    check("for $a in (1 to 2)[. >= 0] group by $a as xs:byte := $a return $a", "1\n2",
        root(GFLWOR.class));

    error("for $a as xs:byte in (127 to 128)[. >= 0] group by $a return $a", INVTYPE_X);
    error("for $a in (127 to 128)[. >= 0] group by $a as xs:byte := $a return $a", INVTYPE_X);
  }

  /** Rewrite expression range to replicate. */
  @Test public void gh1934() {
    check("for $i in (1 to 2)[. >= 0] return (1 to $i) ! $i", "1\n2\n2",
        root(DualIterMap.class), exists(REPLICATE));
    check("for $i in (1 to 2)[. >= 0] for $j in 1 to $i return $i", "1\n2\n2",
        root(DualIterMap.class), exists(REPLICATE));
  }

  /** Iterative path traversal, positional access. */
  @Test public void gh1935() {
    query("declare variable $x := <x><a><_/></a></x>; $x/a ! (_[$x/_ ! 1], .)", "<a><_/></a>");
  }

  /** Positional checks. */
  @Test public void gh1937() {
    check("1[position()]", 1, root(Itr.class));
    check("(1, 3)[position()]", "1\n3", root(BytSeq.class));
    check("('a', 'b')[position()[position() ! .]]", "a\nb", root(StrSeq.class));

    check("(1, 3, 5)[last() - 2]", 1, root(Itr.class));
    check("(1, 3, 5)[position() = last() - 1]", 3, root(Itr.class));
    check("(1, 3, 5, 7)[position() = last() idiv 2]", 3, root(Itr.class));
    check("(1, 3, 5, 7)[position() = last() div 2]", 3, root(Itr.class));

    check("(1, 3, 5)[not(position() = 2)]", "1\n5", root(SmallSeq.class));
    check("(1, 3, 5)[not(position() > 2)]", "1\n3", root(SubSeq.class));
    check("(1, 3, 5)[not(position() < 2)]", "3\n5", root(SubSeq.class));
    check("(1, <_/>[data()])[not(position() = 2)]", 1, root(REMOVE));

    check("for $i in (1 to 2)[. >= 0] return (3 to 4)[not(position() = $i)]",
        "4\n3", exists(REMOVE));
    check("for $i in (1 to 2)[. >= 0] return (3 to 4)[not(position() > $i)]",
        "3\n3\n4", exists(_UTIL_RANGE));
    check("for $i in (1 to 2)[. >= 0] return (3 to 4)[not(position() < $i)]",
        "3\n4\n4", exists(_UTIL_RANGE));
  }

  /** Simple map, context value. */
  @Test public void gh1941() {
    query("<a/> ! <b>{ (<c>{ . }</c>, .) ! name()[. = 'a'] }</b>", "<b>a</b>");
  }

  /** If expression, boolean/not. */
  @Test public void gh1942() {
    check("for $a in (false(), true()) for $b in (false(), true()) return "
        + "if($a) then $b else not($b)", "true\nfalse\nfalse\ntrue", empty(If.class));
    check("for $a in (false(), true()) for $b in (false(), true()) return "
        + "if($a) then not($b) else $b", "false\ntrue\ntrue\nfalse", empty(If.class));

    check("for $a in (false(), true()) for $b in (0, 1) return "
        + "if($a) then not($b) else boolean($b)", "false\ntrue\ntrue\nfalse", empty(If.class));
    check("for $a in (false(), true()) for $b in (0, 1) return "
        + "if($a) then boolean($b) else not($b)", "true\nfalse\nfalse\ntrue", empty(If.class));

    check("for $a in (1, 2) for $b in (false(), true()) return "
        + "if($a) then $b else not($b)", "false\ntrue\nfalse\ntrue", empty(If.class));
    check("for $a in (1, 2) for $b in (false(), true()) return "
        + "if($a) then not($b) else $b", "true\nfalse\ntrue\nfalse", empty(If.class));

    check("let $a := <a/>[. = ''] for $b in (false(), true()) return "
        + "if($b) then exists($a) else empty($a)", "false\ntrue", empty(If.class));
    check("let $a := <a/>[. = ''] for $b in (false(), true()) return "
        + "if($b) then empty($a) else exists($a)", "true\nfalse", empty(If.class));

    check("let $a := <a/> for $b in (false(), true()) return "
        + "if($b) then $a = '' else $a != ''", "false\ntrue", empty(If.class));
    check("let $a := <a/> for $b in (false(), true()) return "
        + "if($b) then $a != '' else $a = ''", "true\nfalse", empty(If.class));
  }

  /** Inline arguments of replicated items and singleton sequences. */
  @Test public void gh1963() {
    check(REPLICATE.args("x", 2) + " ! (. = 'x')", "true\ntrue", root(SingletonSeq.class));
    check(REPLICATE.args(" <a/>", 2) + " ! (. = 'x')", "false\nfalse", root(REPLICATE));

    check("(10, 10) ! .[. = 5]", "", empty());
    check("(10 to 15) ! .[. = 5]", "", root(IterFilter.class));
    check(REPLICATE.args(" <a/>", 2) + " ! .[data()]", "", root(REPLICATE));
  }

  /** Inlining context item expression. */
  @Test public void gh1964() {
    query("let $a := <a/> return <b/>[. ! ./$a]", "<b/>");
    query("let $a := <a/> return <b/>[. ! data()[. = $a]]", "");
  }

  /** Faster fn:count operations. */
  @Test public void gh1965() {
    check("(1 to 2)[. = 1] => sort() => count()", 1, empty(SORT));
    check("(1 to 2)[. = 1] => reverse() => count()", 1, empty(REVERSE));
    check("(for $i in (1 to 2)[. = 1] order by $i return $i ) => count()", 1, empty(OrderBy.class));
    check("4 = (for $a in (1 to 2)[. >= 0] for $b in (3 to 4)[. >= 0] "
        + "order by $b - $a return $a * $b)", true, empty(OrderBy.class));
  }

  /** Rewrite order by to fn:sort. */
  @Test public void gh1966() {
    check("for $i in (1 to 2)[. >= 0] order by 1 return $i", "1\n2",
        empty(OrderBy.class), root(IterFilter.class));
    check("for $i in (1 to 2)[. >= 0] order by 1 descending return $i", "1\n2",
        empty(OrderBy.class), root(IterFilter.class));

    check("for $i in (1 to 2)[. >= 0] order by $i return $i", "1\n2",
        empty(OrderBy.class), root(SORT));
    check("for $i in (1 to 2)[. >= 0] order by $i descending return $i", "2\n1",
        empty(OrderBy.class), root(SORT_BY));
    check("for $i in (1 to 2)[. >= 0] order by $i return $i * 2", "2\n4",
        empty(OrderBy.class), root(DualMap.class));
    check("let $_ :=" + wrap(1) +
        "for $i in (1 to 2)[. >= 0] " +
        "order by $i " +
        "return $i + $_", "2\n3",
        empty(OrderBy.class), root(GFLWOR.class));

    check("for $i in (1 to 2)[. >= 0] order by $i empty greatest return $i", "1\n2",
        exists(OrderBy.class));
    check("for $i in (1 to 2)[. >= 0] order by $i collation '?lang=de' return $i", "1\n2",
        exists(OrderBy.class));
    check("for $i in ([ 1 ], [ 2 ]) order by $i return $i?*", "1\n2",
        exists(OrderBy.class));
    check("for $a in (1 to 2)[. >= 0] for $b in 3 to 4 order by $a return $a", "1\n1\n2\n2",
        exists(OrderBy.class));
    check("for $i in (1 to 2)[. >= 0] order by $i, 1 return $i", "1\n2",
        exists(OrderBy.class));
    check("for $i in (1 to 2)[. >= 0] order by -$i return $i", "2\n1",
        empty(OrderBy.class), root(SORT));
    check("let $_ :=" + wrap(1) + "for $i in (1 to 2)[. >= 0] order by $i - $_ return $i",
        "1\n2", exists(OrderBy.class));
  }

  /** distinct-values: simplify arguments. */
  @Test public void gh1967() {
    java.util.function.BiConsumer<String, Integer> check = (query, result) ->
      check("count(distinct-values((" + query + ")))", result, root(Itr.class));

    // values will not be pre-evaluated as range is larger than CompileContext#MAX_PREEVAL
    check.accept("1 to 300000, 1 to 300000", 300000);
    check.accept("1 to 300000, 1", 300000);
    check.accept("1, 1 to 300000", 300000);
    check.accept("0, 1 to 300000", 300001);
    check.accept("1 to 300000, 300001", 300001);
    check.accept("0, 1 to 300000, 300001", 300002);
    check.accept("1 to 50, 51 to 300000, 300001 to 300006", 300006);

    check = (query, result) ->
      check("count(distinct-values((" + query + ")))", result, root(FnCount.class));
    check.accept("1 to 300000, 0", 300001);
    check.accept("300001, 1 to 300000", 300001);
    check.accept("300001, 1 to 300000, 0", 300002);
    check.accept("1 to 300000, 1, 0, 300000, 100, 10 to 10000, 300001", 300002);

    check("count(distinct-values((1 to 300000, 300002)))", 300001, root(COUNT));
    check("count(distinct-values((0, 2 to 300000)))", 300000, root(COUNT));
  }

  /** Existence checks, filter expressions. */
  @Test public void gh1971() {
    check("for $i in (1 to 2)[. >= 0] return exists($i[. = 1])", "true\nfalse",
        root(DualMap.class), exists(CmpSimpleG.class));
  }

  /** Parallel execution. */
  @Test public void gh1329() {
    query(_XQUERY_FORK_JOIN.args(REPLICATE.args(" function() { <x/>[@a] }", 10000)), "");
    query("1 ! fn:last#0()", 1);
  }

  /** Range and arithmetic expression. */
  @Test public void gh1972() {
    check("(1 to 2) ! (. + 1)", "2\n3", root(RangeSeq.class));
    check("reverse(1 to 2) ! (. - 1)", "1\n0", root(RangeSeq.class));
    check("reverse((1 to 2) ! (. - 1))", "1\n0", root(RangeSeq.class));
  }

  /** Count optimizations. */
  @Test public void gh1973() {
    check("count((<a/>, <b/>)[self::a])", 1, exists(DualMap.class));
  }

  /** EBV tests, count → exists. */
  @Test public void gh1974() {
    check("boolean(count(tokenize(" + wrap("a b") + ")))", true, root(EXISTS));
    check("boolean(count(tokenize(" + wrap("") + ")))", false, root(EXISTS));

    check("boolean(string-length(<_/>))", false, root(EXISTS), exists(IterPath.class));
    check("boolean(string-length(" + wrap("A") + "))", true, exists(STRING));
  }

  /** Faster data/string checks. */
  @Test public void gh1975() {
    final String checkSteps = count(IterStep.class, 2);

    String input = "<x><a>A</a></x>", output = "<a>A</a>";
    check(input + "/*[string-length() > 0]", output, checkSteps);
    check(input + "/*[string-length(.) > 0]", output, checkSteps);
    check(input + "/*[string()]", output, checkSteps);
    check(input + "/*[string(.)]", output, checkSteps);
    check(input + "/*[data()]", output, checkSteps);
    check(input + "/*[data(.)]", output, checkSteps);
    check(input + "/*[normalize-space()]", output, checkSteps, exists(NORMALIZE_SPACE));
    check(input + "/*[normalize-space(.)]", output, checkSteps, exists(NORMALIZE_SPACE));

    input = "<x><a>{ ' ' }</a></x>";
    output = "<a> </a>";
    check(input + "/*[string-length() > 0]", output, checkSteps);
    check(input + "/*[string-length(.) > 0]", output, checkSteps);
    check(input + "/*[string()]", output, checkSteps);
    check(input + "/*[string(.)]", output, checkSteps);
    check(input + "/*[data()]", output, checkSteps);
    check(input + "/*[data(.)]", output, checkSteps);
    check(input + "/*[normalize-space()]", "", checkSteps, exists(NORMALIZE_SPACE));
    check(input + "/*[normalize-space(.)]", "", checkSteps, exists(NORMALIZE_SPACE));
  }

  /** Lookup operator, iterative evaluation. */
  @Test public void gh1984() {
    query("head(([ 2 ], 3) ?1)", 2);
    query("[ {}, {} ] ?* [ ?* ]", "");
  }

  /** Simple maps, group by: Context check. */
  @Test public void gh1987() {
    query("function($m) { function() { $m?* } ! (" +
        "for $b in $m?0 let $c := .() group by $d := () return $c" +
        ")}({ 0: 1 })", 1);
  }

  /** Casts, cardinality tests. */
  @Test public void gh1998() {
    check("zero-or-one((1 to 2)[. = 2]) cast as xs:decimal?", 2, empty(ZERO_OR_ONE));
    check("exactly-one((1 to 2)[. = 2]) cast as xs:decimal", 2, empty(EXACTLY_ONE));
    check("zero-or-one((1 to 2)[. = 2]) cast as xs:decimal", 2, empty(ZERO_OR_ONE));
    check("one-or-more((1 to 2)[. = 2]) cast as xs:decimal", 2, empty(ONE_OR_MORE));

    // the cardinality must still be checked if the item type is known
    final String func = "declare %basex:inline(0) function local:f($x as xs:double*) ";
    final String call = "; local:f((1e0, 2e0)[. != 0])";
    error(func + "{ exactly-one($x) cast as xs:double }" + call, INVTYPE_X);
    error(func + "{ zero-or-one($x) cast as xs:double? }" + call, INVTYPE_X);
    error(func + "as xs:double { exactly-one($x) }" + call, INVTYPE_X);

    check("xs:decimal(exactly-one((1 to 2)[. = 2]))", 2, exists(EXACTLY_ONE));
    check("xs:decimal(one-or-more((1 to 2)[. = 2]))", 2, exists(ONE_OR_MORE));

    check("zero-or-one((1 to 2)[. = 3]) coerce as empty-sequence()", "", empty(ZERO_OR_ONE));
    check("zero-or-one((1 to 2)[. = 2]) coerce as xs:decimal" , 2, empty(ZERO_OR_ONE));
    check("zero-or-one((1 to 2)[. = 2]) coerce as xs:decimal?", 2, empty(ZERO_OR_ONE));
    check("zero-or-one((1 to 2)[. = 2]) coerce as xs:decimal+", 2, empty(ZERO_OR_ONE));
    check("zero-or-one((1 to 2)[. = 2]) coerce as xs:decimal*", 2, exists(ZERO_OR_ONE));

    check("exactly-one((1 to 2)[. = 2]) coerce as xs:decimal" , 2, empty(EXACTLY_ONE));
    check("exactly-one((1 to 2)[. = 2]) coerce as xs:decimal?", 2, exists(EXACTLY_ONE));
    check("exactly-one((1 to 2)[. = 2]) coerce as xs:decimal+", 2, exists(EXACTLY_ONE));
    check("exactly-one((1 to 2)[. = 2]) coerce as xs:decimal*", 2, exists(EXACTLY_ONE));

    check("one-or-more((1 to 2)[. = 2]) coerce as xs:decimal" , 2, empty(ONE_OR_MORE));
    check("one-or-more((1 to 2)[. = 2]) coerce as xs:decimal?", 2, empty(ONE_OR_MORE));
    check("one-or-more((1 to 2)[. = 2]) coerce as xs:decimal+", 2, empty(ONE_OR_MORE));
    check("one-or-more((1 to 2)[. = 2]) coerce as xs:decimal*", 2, exists(ONE_OR_MORE));
  }

  /** Inline transform-with expression. */
  @Test public void gh2000() {
    inline(true);
    check("function() { <a/> update { delete node b } }()", "<a/>", root(TransformWith.class));
  }

  /** Dynamic unroll limit.. */
  @Test public void gh2001() {
    check("(1, 3) ! (. * 2)", "2\n6", exists(Arith.class));
    // mod: no linear arithmetic, which would allow sum(E ! (. * 2)) → sum(E) * 2
    check("sum((1, 3) ! (. mod 2))", 2, exists(Arith.class));
    check("sum((# db:unrolllimit 6 #) { (1 to 6) ! (. * 2) })", 42, empty(Arith.class));
    check("(1, 2)[. = 1]", 1, root(IterFilter.class));

    unroll(true);
    check("(1, 3) ! (. * 2)", "2\n6", empty(Arith.class));
    check("sum((# db:unrolllimit 0 #) { (1, 3) ! (. mod 2) })", 2, exists(Arith.class));
    check("(1, 2)[. = 1]", 1, root(Itr.class));
  }

  /** Accessing iterators with known result size. */
  @Test public void gh2029() {
    check("((1 to 1000000000000) ! string())[last()]", 1000000000000L,
        root(Str.class));
    check("((1 to 1000000000000) ! string())[position() = 999999999999]", 999999999999L,
        root(Str.class));
    check("((1 to 1000000000000) ! string())[position() = last() - 999999999999]", 1,
        root(Str.class));

    check(REPLICATE.args(" <x/>", " <c>200000000000</c>") + "[last()]", "<x/>",
        root(FOOT));
    check(REPLICATE.args(" <x/>", " <c>200000000000</c>", true) + "[last()]", "<x/>",
        root(FOOT));

    check("for-each-pair((1 to 10000000000), (1 to 9999999999), "
        + "function($a, $b) { $a = $b })[last()]", true,
        root(FOOT));
  }

  /** Element constructors: Text concatenation. */
  @Test public void gh2031() {
    check("<a>{}</a>", "<a/>", empty(Empty.class));
    check("<a>{ () }</a>", "<a/>", empty(Empty.class));

    check("<a>{ 'Jack' }</a>", "<a>Jack</a>",
        count(Str.class, 1));
    check("<a>Hi { 'Jack' }123</a>", "<a>Hi Jack123</a>",
        count(Str.class, 1), empty(Itr.class));
    check("<a>Hi { text { 'Jack' } }123</a>", "<a>Hi Jack123</a>",
        count(Str.class, 1), empty(CTxt.class), empty(Itr.class));
    check("<a>{ 'Hi', 'Jack', 123 }</a>", "<a>Hi Jack 123</a>",
        count(Str.class, 1), empty(CTxt.class), empty(Itr.class));
    check("<a>{ 'Hi ', text { 'Jack' }, '123' }</a>", "<a>Hi Jack123</a>",
        count(Str.class, 1), empty(CTxt.class), empty(Itr.class));
    check("<a>{ 'Hi ', (text { 'Jack' }, (), '123') }</a>", "<a>Hi Jack123</a>",
        count(Str.class, 1), empty(CTxt.class), empty(Itr.class), empty(Empty.class));
    check("<a>{ 'Hi ', (), text { 'Jack' }, '123' }</a>", "<a>Hi Jack123</a>",
        count(Str.class, 1), empty(CTxt.class), empty(Itr.class), empty(Empty.class));
  }

  /** Access to values in node constructors. */
  @Test public void gh2032() {
    check("declare variable $CONSTANTS := "
        + "<xml><value>a</value><value>b</value><value>c</value></xml>/value;"
        + "('a', 'b', 'c', 'd', 'e', 'f')[. = $CONSTANTS]",
        "a\nb\nc", empty(FElem.class), empty(SmallSeq.class));

    check("for $a in (1 to 7) ! string() return <_>{ $a }</_> = '4'",
        "false\nfalse\nfalse\ntrue\nfalse\nfalse\nfalse",
        empty(CElem.class), exists(Str.class));

    check("declare variable $x :=" + REPLICATE.args(" <a>a</a>", 2) +
        "; data($x)", "a\na", exists(SingletonSeq.class), exists(Atm.class));
    check("declare variable $x :=" + REPLICATE.args(" <a>a</a>", 2) +
        "; distinct-values($x)", "a", root(Atm.class));
  }

  /** Merge redundant casts. */
  @Test public void gh2036() {
    // conversions of single strings and untyped items are removed
    final String nodes = "<_><a>1</a><a>2</a></_>/a ! ", strings = nodes + "string() ! ";
    check(nodes + "number(string())", "1\n2", empty(STRING));
    check(nodes + "xs:int(string(.))", "1\n2", empty(STRING));
    check(nodes + "number(xs:untypedAtomic(.))", "1\n2", empty(Cast.class));
    check(strings + "xs:int(xs:string(.))", "1\n2", count(Cast.class, 1));
    check(strings + "(xs:untypedAtomic(.) castable as xs:int)", "true\ntrue", empty(Cast.class));

    // other conversions are preserved: number(string(1.5)) ≠ number(1.5)
    final String loop = "(1 to 6) ! ", ints = "1\n2\n3\n4\n5\n6";
    check(loop + "number(string())", ints, exists(STRING));
    check(loop + "xs:int(string())", ints, exists(STRING));
    check(loop + "xs:int(xs:double(.))", ints, count(Cast.class, 2));
  }

  /** Attribute constructor. */
  @Test public void gh2054() {
    query("<x attr=\"a{}\"/>", "<x attr=\"a\"/>");
    query("<x>a{}</x>", "<x>a</x>");
  }

  /** Rewrite let/where to for. */
  @Test public void gh2058() {
    check("let $a := <a/>[data()] where $a return $a", "", root(IterFilter.class));
    check("let $a := <a/>[data()] where $a return string($a)", "", root(DualMap.class));
  }

  /** Rewrite fn:not, comparisons (related to GH-1775). */
  @Test public void gh2061() {
    check("(1 to 6) ! boolean(.)[. = not(.)]", "", empty());
    check("(1 to 6) ! boolean(.)[not(.) = .]", "", empty());

    check("(1 to 6) ! boolean(.) ! (. = not(.))",
        "false\nfalse\nfalse\nfalse\nfalse\nfalse", root(SingletonSeq.class));
    check("(1 to 6) ! boolean(.) ! (not(.) = .)",
        "false\nfalse\nfalse\nfalse\nfalse\nfalse", root(SingletonSeq.class));

    query("count((0 to 5)[boolean(.)  = true()])", 5);
    query("count((0 to 5)[boolean(.) != true()])", 1);
    query("count((0 to 5)[boolean(.) >= true()])", 5);
    query("count((0 to 5)[boolean(.) <= true()])", 6);
    query("count((0 to 5)[boolean(.) >  true()])", 0);
    query("count((0 to 5)[boolean(.) <  true()])", 1);

    query("count((0 to 5)[boolean(.)  = false()])", 1);
    query("count((0 to 5)[boolean(.) != false()])", 5);
    query("count((0 to 5)[boolean(.) >= false()])", 6);
    query("count((0 to 5)[boolean(.) <= false()])", 1);
    query("count((0 to 5)[boolean(.) >  false()])", 5);
    query("count((0 to 5)[boolean(.) <  false()])", 0);

    query("string-join("
        + "for $a in (false(), true())"
        + "for $b in (false(), true())"
        + "for $c in ($a = $b, $a != $b, $a >= $b, $a > $b, $a <= $b, $a <  $b)"
        + "return if($c) then 1 else 0)",
        "101010010011011100101010");
  }

  /** Unnest predicate with value comparison. */
  @Test public void gh2059() {
    check("<a/>[b[@c eq '']]", "", empty(CmpV.class));
    check("<a><b c=''/></a>[b[@c eq '']] => count()", 1, empty(CmpV.class));

    check("boolean(" + opaque("<a b=''/>") + "[@b eq ''])", true, empty(CmpV.class),
        root(CmpSimpleG.class));
  }

  /** Comparisons with boolean lists. */
  @Test public void gh2060() {
    check("for $a in 1 to 6 "
        + "let $b := boolean($a mod 2) "
        + "let $c := boolean($a mod 3) "
        + "return every $d in ($b, $c) satisfies $d",
        "true\nfalse\nfalse\nfalse\ntrue\nfalse",
        root(DualMap.class), exists(And.class));

    unroll(true);
    final String e = opaque("<_/>");
    check("some $i in 1 to 2 satisfies contains(" + e + "/*, string($i))", false, exists(Or.class));
    check("every $i in 1 to 2 satisfies contains(" + e + "/*, string($i))", false,
        exists(And.class));

    check("let $a := <a><b>1</b><c>2</c></a> "
        + "where every $b in (1, 2) satisfies $a/* = $b "
        + "return $a/b/text()",
        1, empty(NOT), empty(And.class), count(CmpG.class, 2));
  }

  /** XQuery, simple map and filter expressions: Unroll lists. */
  @Test public void gh2067() {
    unroll(true);

    // unroll simple maps
    check("(<a/>, <b/>) ! self::a", "<a/>", root(CElem.class));
    check("(<a/>[data()], <b/>[data()]) ! self::c", "", empty());

    // unroll filters
    check("(<a/>, <b/>)[. = 'x']",
        "", root(List.class), count(IterFilter.class, 2));
    check("(<a/>[data()], <b/>[data()])[. = 'x']",
        "", root(List.class), count(IterFilter.class, 2));
  }

  /** UnionTest, Path index. */
  @Test public void gh2068() {
    execute(new CreateDB(NAME, FILE));

    // count
    check("/html/(head, body) => count()", 2, root(Itr.class));
    check("//(title, li) => count()", 3, root(Itr.class));

    // distinct-values
    check("//(title, li) => distinct-values() => count()", 3, root(Itr.class));

    // empty paths
    check("/html/(ul, li, unknown, div, title)", "", empty());
  }

  /** Comparisons with range expressions. */
  @Test public void gh2070() {
    // rewrite to integer comparison
    check("<x a='1'/>/@a = 1 to 3", true, exists(CmpIR.class));

    check("xs:integer(<x>1</x>/text()) >= (1 to 3)", true , exists(CmpIR.class));
    check("xs:integer(<x>1</x>/text()) >  (1 to 3)", false, exists(CmpIR.class));
    check("xs:integer(<x>3</x>/text()) <= (1 to 3)", true , exists(CmpIR.class));
    check("xs:integer(<x>3</x>/text()) <  (1 to 3)", false, exists(CmpIR.class));

    check("xs:integer(<x>1</x>/text()) >= 1", true , exists(CmpIR.class));
    check("xs:integer(<x>1</x>/text()) >  1", false, exists(CmpIR.class));
    check("xs:integer(<x>3</x>/text()) <= 3", true , exists(CmpIR.class));
    check("xs:integer(<x>3</x>/text()) <  3", false, exists(CmpIR.class));

    check("<x a='2'/>/@a >= 1 to 3", true, exists(CmpR.class));
    check("<x a='2'/>/@a >  1 to 3", true, exists(CmpR.class));
    check("<x a='2'/>/@a <= 1 to 3", true, exists(CmpR.class));
    check("<x a='2'/>/@a <  1 to 3", true, exists(CmpR.class));

    check("<x a='2'/>/@a             >  1e0", true , exists(CmpR.class));
    check("xs:integer(<x a='2'/>/@a) >  1e0", true , exists(CmpR.class));
    check("<x a='1'/>/@a             >  1e0", false, exists(CmpR.class));
    check("xs:integer(<x a='1'/>/@a) >  1e0", false, exists(CmpR.class));
    check("<x a='1'/>/@a             >= 1e0", true , exists(CmpR.class));
    check("xs:integer(<x a='1'/>/@a) >= 1e0", true , exists(CmpR.class));

    check("<x a='2'/>/@a >  1.0", true , exists(CmpR.class));
    check("<x a='1'/>/@a >  1.0", false, exists(CmpR.class));
    check("<x a='1'/>/@a >= 1.0", true , exists(CmpR.class));

    check("<x a='2'/>/@a >  11111111111111111", false, exists(CmpR.class));
    check("<x a='2'/>/@a < -11111111111111111", false, exists(CmpR.class));

    // no rewrite
    check("<x a='2'/>/@a != 1 to 3", true, empty(CmpR.class));
    // untyped values are cast to xs:float
    check("<x a='0.1'/>/@a >= xs:float('0.1')", true, empty(CmpR.class));
    check("<x a='0.1'/>/@a <= xs:float('0.1')", true, empty(CmpR.class));
    check("<x a='2'/>/@a =  2"     , true, empty(CmpR.class));
    check("trace(2) = 1 to 3", true , empty(CmpR.class));
    check("xs:decimal(<x>1</x>/text()) >= 1.0", true , empty(CmpR.class));
    check("(1.0000000000000001, xs:double(<?_ 1?>)) > 1.0", true, empty(CmpR.class));

    check("xs:integer(<x a='2'/>/@a) != 2  ", false, empty(CmpR.class));
    check("xs:integer(<x a='2'/>/@a) >  1.0", true , empty(CmpR.class));
    check("xs:integer(<x a='1'/>/@a) >  1.0", false, empty(CmpR.class));
    check("xs:integer(<x a='1'/>/@a) >= 1.0", true , empty(CmpR.class));

    check("xs:integer(<x a='2'/>/@a) >  11111111111111111", false, empty(CmpR.class));
    check("xs:integer(<x a='2'/>/@a) < -11111111111111111", false, empty(CmpR.class));

    error("<x/> = 1", FUNCCAST_X_X);
    error("<x/> = 1 to 2", FUNCCAST_X_X);
    error("<?_ 1?> = 1 to 2", CMPTYPES_X_X_X_X);
  }

  /** Database statistics: min, max, sum, avg. */
  @Test public void gh2071() {
    // single value
    execute(new CreateDB(NAME, "<xml><a>1</a></xml>"));
    check("//a => count()", 1, root(Itr.class));
    check("//a => min()", 1, root(Dbl.class));
    check("//a => max()", 1, root(Dbl.class));
    check("//a => sum()", 1, root(Dbl.class));
    check("//a => avg()", 1, root(Dbl.class));
    // access text nodes
    check("//a/text() => count()", 1, root(Itr.class));
    check("//a/text() => min()", 1, root(Dbl.class));
    check("//a/text() => max()", 1, root(Dbl.class));
    check("//a/text() => sum()", 1, root(Dbl.class));
    check("//a/text() => avg()", 1, root(Dbl.class));

    // access attributes
    execute(new CreateDB(NAME, "<xml><a b='1'/></xml>"));
    check("//@b => count()", 1, root(Itr.class));
    check("//@b => min()", 1, root(Dbl.class));
    check("//@b => max()", 1, root(Dbl.class));
    check("//@b => sum()", 1, root(Dbl.class));
    check("//@b => avg()", 1, root(Dbl.class));

    // double values
    execute(new CreateDB(NAME, "<xml><a>1.5</a><a>3.5</a></xml>"));
    check("//a => count()", 2, root(Itr.class));
    check("//a => min()", 1.5, root(Dbl.class));
    check("//a => max()", 3.5, root(Dbl.class));
    check("//a => sum()", 5  , root(Dbl.class));
    check("//a => avg()", 2.5, root(Dbl.class));

    // negative and positive values
    execute(new CreateDB(NAME, "<xml><a>-1</a><a>0</a><a>1</a></xml>"));
    check("//a => count()", 3, root(Itr.class));
    check("//a => min()", -1, root(Dbl.class));
    check("//a => max()",  1, root(Dbl.class));
    check("//a => sum()",  0, root(Dbl.class));
    check("//a => avg()",  0, root(Dbl.class));

    // empty value must yield an error
    execute(new CreateDB(NAME, "<xml><a>-1</a><a>1</a><a/></xml>"));
    check("//a/text() => count()", 2, root(Itr.class));
    check("//a => count()", 3, root(Itr.class));
    error("//a => min()", FUNCCAST_X_X);
    error("//a => max()", FUNCCAST_X_X);
    error("//a => sum()", FUNCCAST_X_X);
    error("//a => avg()", FUNCCAST_X_X);

    // queries across multiple elements
    execute(new CreateDB(NAME, "<xml><a>1</a><b>3</b><c>5</c></xml>"));
    check("//(b, c, d) => count()", 2, root(Itr.class));
    check("//(b, c, d) => min()", 3, root(Dbl.class));
    check("//(b, c, d) => max()", 5, root(Dbl.class));
    check("//(b, c, d) => sum()", 8, root(Dbl.class));
    check("//(b, c, d) => avg()", 4, root(Dbl.class));

    // inexact floating-point sums: no pre-evaluation
    execute(new CreateDB(NAME, "<xml>" + "<a>0.1</a>".repeat(10) + "</xml>"));
    check("//a => sum()", "0.9999999999999999", root(SUM));
    check("//a => avg()", "0.09999999999999999", root(AVG));
    execute(new CreateDB(NAME, "<xml><a>1e300</a><a>1</a><a>-1e300</a></xml>"));
    check("//a => sum()", 0, root(SUM));
    execute(new CreateDB(NAME, "<xml><a>-0</a><a>-0</a></xml>"));
    check("//a => sum()", "-0", root(Dbl.class));
    execute(new Close());

    // whitespace will be preserved in categories, but numbers will still be detected
    query(_DB_CREATE.args(NAME, " <a><b>1</b><b>3 </b><b> 5</b></a>", NAME));
    final String query = _DB_GET.args(NAME) + "//b => ";
    check(query + "count()", 3, root(Itr.class));
    check(query + "min()", 1, root(Dbl.class));
    check(query + "max()", 5, root(Dbl.class));
    check(query + "sum()", 9, root(Dbl.class));
    check(query + "avg()", 3, root(Dbl.class));

    // check default MAXCATS limit
    query(_DB_CREATE.args(NAME, " <a>{ (1 to 100) ! <b>{ . }</b> }</a>", NAME));
    check(query + "count()", 100, root(Itr.class));
    check(query + "min()", 1, root(Dbl.class));
    check(query + "max()", 100, root(Dbl.class));
    check(query + "sum()", 5050, root(Dbl.class));
    check(query + "avg()", 50.5, root(Dbl.class));

    // exceed MAXCATS limit
    query(_DB_CREATE.args(NAME, " <a>{ (1 to 1000) ! <b>{ . }</b> }</a>", NAME));
    check(query + "count()", 1000, root(Itr.class));
    check(query + "min()", 1, root(Dbl.class));
    check(query + "max()", 1000, root(Dbl.class));
    check(query + "sum()", 500500, root(SUM), type(SUM, "xs:double"));
    check(query + "avg()", 500.5, root(AVG));

    // lower MAXCATS limit
    query(_DB_CREATE.args(NAME, " <a>{ (1 to 1000) ! <b>{ . }</b> }</a>", NAME,
        " { 'maxcats': 0 }"));
    check(query + "count()", 1000, root(Itr.class));
    check(query + "min()", 1, root(Dbl.class));
    check(query + "max()", 1000, root(Dbl.class));
    check(query + "sum()", 500500, root(SUM));
    check(query + "avg()", 500.5, root(AVG));
  }

  /** Dynamic function calls, check updates. */
  @Test public void gh2073() {
    error("let $f := if(<a/>/text()) then db:create#3 else db:add#3 "
        + "return $f('db', <a/>, 'a.xml')", FUNCUP_X);
  }

  /** Rewrite index-of to comparison. */
  @Test public void gh2077() {
    check("let $a := (1 to 100000) ! string() "
        + "let $b := (100000 to 200001) ! string() "
        + "return $a[exists(index-of($b, .))]", 100000,
        exists(CmpHashG.class));
    check("let $a := (1 to 100001) ! string() "
        + "let $b := (1 to 100000) ! string() "
        + "return $a[empty(index-of($b, .))]", 100001,
        exists(CmpHashG.class));

    check("for $a in (1 to 6) "
        + "return <a/>[exists(($a[. = 1], $a[. = 1]))]", "<a/>",
        count(CmpSimpleG.class, 1));
  }

  /** Simple maps and comparisons. */
  @Test public void gh2078() {
    final String c = opaque("<_ c='1'/>");
    check(c + "/(every $c in @c satisfies contains($c, '1'))", true, root(NOT));
    check(c + "/(some $c in @c satisfies contains($c, '1'))", true, root(BOOLEAN));
    check(c + "/((@c ! contains(., '1')) = true())", true, root(BOOLEAN));
    check(c + "/(@c ! contains(., '1')) = true()", true, root(BOOLEAN));
    check("(" + c + "/@c ! contains(., '1')) = true()", true, root(BOOLEAN));

    check("<xml>Ukraine</xml>[some $text in text() satisfies $text = 'Ukraine']",
        "<xml>Ukraine</xml>", count(CmpG.class, 1), empty(GFLWOR.class));
    check("<xml>Ukraine</xml>[every $text in text() satisfies $text = 'Ukraine']",
        "<xml>Ukraine</xml>", count(CmpG.class, 1), empty(GFLWOR.class));

    check("(1 to 1000) ! (. >= 1)  = true() ", true, root(Bln.class));
    check("(1 to 1000) ! (. >= 1) != false()", true, root(Bln.class));

    check("<_><a>0</a><a>1</a></_>/(a ! (.  =  1 )  = true() )", true, count(CmpG.class, 1));
    check("<_><a>0</a><a>1</a></_>/(a ! (.  =  1 )  = false())", true, count(CmpG.class, 1));
    check("<_><a>0</a><a>1</a></_>/(a ! (. >=  1 )  = true() )", true, root(CmpR.class));
    check("<_><a>0</a><a>1</a></_>/(a ! (. >=  1 ) != false())", true, root(CmpR.class));
    check("<_><a>0</a><a>1</a></_>/(a ! (. >= '1')  = true() )", true, root(CmpSR.class));
    check("<_><a>0</a><a>1</a></_>/(a ! (. >= '1') != false())", true, root(CmpSR.class));

    // must not be rewritten
    check("(1 to 1000) ! (. >= 1) != true() ", false, root(CmpG.class));
    check("(1 to 1000) ! (. >= 1)  = false()", false, root(CmpG.class));

    check("<_><a>0</a><a>1</a></_>/(a ! (.  = (0, 2)) != true() )", true, count(CmpG.class, 2));
    check("<_><a>0</a><a>1</a></_>/(a ! (.  = (0, 2))  = false())", true, count(CmpG.class, 2));
    check("<_><a>0</a><a>1</a></_>/(a ! (. >=  1    )  = false())", true, root(CmpG.class));
    check("<_><a>0</a><a>1</a></_>/(a ! (. >=  1    ) != true() )", true, root(CmpG.class));
    check("<_><a>0</a><a>1</a></_>/(a ! (. >= '1'   )  = false())", true, root(CmpG.class));
    check("<_><a>0</a><a>1</a></_>/(a ! (. >= '1'   ) != true() )", true, root(CmpG.class));

    check("let $seq := (1 to 1000000000) ! string() return"
        + "  some $a in $seq satisfies (some $b in $seq satisfies $a = $b)",
        true, root(Bln.class));
    check("let $seq := (1 to 1000000000) ! string() return"
        + "  some $a in $seq satisfies (some $b in $seq satisfies $b = $a)",
        true, root(Bln.class));

    // GH-2216: Bug on map operation of empty sequence
    query("<x><y/></x>/y[(@a ! (. >= 0)) = false()]", "");
    query("<x><y/></x>/y[(@a ! (. >= 0)) = true()]", "");
    check("<_ c='1'/>/(every $c in @d satisfies contains($c, '1'))", true, root(NOT));
  }

  /** where false(). */
  @Test public void gh2080() {
    check("let $_ := void(1) where false() return ()", "", root(VOID));
    check("let $_ := void(1) where false() return void(2)", "", root(VOID));
  }

  /** Rewrite value to general comparison. */
  @Test public void gh2082() {
    final String a = opaque("<a/>"), e = opaque("<e a=''/>");
    check(a + "/@a eq ''", "", exists(CmpV.class));
    check("boolean(" + a + "/@a eq '')", false, exists(CmpSimpleG.class));
    check(e + "[@a eq ''] ! name()", "e", exists(CmpSimpleG.class));
    check(e + "[@a ne ''] ! name()", "", exists(CmpSimpleG.class));

    execute(new CreateDB(NAME, "<e a='a'/>"));
    check("/e[@a eq 'a'] ! name()", "e", exists(ValueAccess.class));
  }

  /** Predicates: further optimize rewritings of 'if' expressions. */
  @Test public void gh2096() {
    check("<x/>[if(" + _RANDOM_DOUBLE.args() + " + 1) then . = '1' else ()]", "",
        empty(If.class), empty(And.class));
    check("<x>1</x>[if(. castable as xs:integer) then . = 1 else false()]", "<x>1</x>",
        empty(If.class), empty(And.class));
  }

  /** Embed positional function calls in arguments. */
  @Test public void gh2104() {
    check("head((1 to 10) ! <_>{ . }</_>)", "<_>1</_>", root(CElem.class));
    check("tail((1 to 3) ! (. * 10))", "20\n30", root(DualMap.class));
    check("reverse((1 to 2) ! <_>{ . }</_>)", "<_>2</_>\n<_>1</_>", root(DualMap.class));
    check("subsequence((1 to 6) ! (. * 2), 2, 2)", "4\n6", root(DualMap.class));

    check(TRUNK.args(" (1 to 10)[. > 7] ! (. * .)"), "64\n81", root(DualMap.class));
    check(ITEMS_AT.args(" (1 to 10)[. > 6] ! (. * .)", 2), 64, root(DualMap.class));
    check(FOOT.args(" (1 to 10)[. > 5] ! (. * .)"), 100, root(DualMap.class));
  }

  /** Full-text search, enforceindex enabled, AIOOB. */
  @Test public void gh2110() {
    query(_DB_CREATE.args(NAME, "<_>a</_>", "_.xml", " { 'ftindex': true() }"));

    query("declare option db:enforceindex 'true';"
        + "let $db := '" + NAME + "' "
        + "let $rs := " + _DB_GET.args(" $db") + "/descendant::text()[. contains text 'A'] "
        + "return $rs", "a");
    query("let $db := '" + NAME + "' "
        + "let $rs := (# db:enforceindex #) { "
        + _DB_GET.args(" $db") + "//text()[. contains text 'A'] "
        + "} "
        + "return $rs", "a");
  }

  /** Context item declaration, unknown function. */
  @Test public void gh2122() {
    error("declare context item external := local:f(); ()", WHICHFUNC_X);
  }

  /** XQFT: distances. */
  @Test public void gh2123() {
    query("'5 28 x x 5 28' contains text '5 28' all words distance at most 1 words", true);

    query("'A B A' contains text 'A B' all words distance exactly 0 words", true);
    query("'A B A' contains text 'B A' all words distance exactly 0 words", true);
    query("'A B A B' contains text 'A B' all words distance exactly 0 words", true);
    query("'A B A B' contains text 'B A' all words distance exactly 0 words", true);

    query("'A B A' contains text 'A B' all words distance exactly 1 words", false);
    query("'A B A' contains text 'B A' all words distance exactly 1 words", false);
    query("'A B A B' contains text 'A B' all words distance exactly 2 words", true);
    query("'A B A B' contains text 'B A' all words distance exactly 2 words", true);

    query("'C B A B C' contains text 'A B C' all words distance exactly 0 words", true);
    query("'C B A B C' contains text 'A C B' all words distance exactly 0 words", true);
    query("'C B A B C' contains text 'B A C' all words distance exactly 0 words", true);
    query("'C B A B C' contains text 'B C A' all words distance exactly 0 words", true);
    query("'C B A B C' contains text 'C A B' all words distance exactly 0 words", true);
    query("'C B A B C' contains text 'C B A' all words distance exactly 0 words", true);

    query("'C B A B C' contains text 'A' ftand 'B' ftand 'C' distance exactly 0 words", true);
    query("'C B A B C' contains text 'A' ftand 'C' ftand 'B' distance exactly 0 words", true);
    query("'C B A B C' contains text 'B' ftand 'A' ftand 'C' distance exactly 0 words", true);
    query("'C B A B C' contains text 'B' ftand 'C' ftand 'A' distance exactly 0 words", true);
    query("'C B A B C' contains text 'C' ftand 'A' ftand 'B' distance exactly 0 words", true);
    query("'C B A B C' contains text 'C' ftand 'B' ftand 'A' distance exactly 0 words", true);

    query("'A B C D' contains text 'A B' ftand 'C D' distance exactly 0 words", true);
    query("'A B C D' contains text 'C D' ftand 'A B' distance exactly 0 words", true);
  }

  /** Optimizations for grouping single values. */
  @Test public void gh2125() {
    check("for $b in ('a-1') group by $c := substring-before($b, '-') return $c",
        "a", root(Str.class));
    check("for $b in <?_ a-1?> group by $c := substring-before($b, '-') return $c",
        "a", root(SUBSTRING_BEFORE));
    check("for $b in <?_ a-1?> group by $c := substring-before($b, '-') " +
        "return ($c, string-length($c))",
        "a\n1", root(Pipeline.class));
  }

  /** Inlined type check. */
  @Test public void gh2142() {
    inline(true);
    check("function() { let $s := function() as xs:string { <_>1</_>/text() }() "
        + "return ($s, number($s)) }()", "1\n1");
  }

  /** Path existence checks. */
  @Test public void gh2145() {
    check("name(<a><b/></a>[(b, b)])",
        "a", empty(List.class), empty(IterMap.class), count(SingleIterPath.class, 1));

    check("name(<a><b><c/></b></a>[b ! (c, d)])",
        "a", empty(List.class), empty(IterMap.class), exists(IterPath.class));
    check("name(<a><b><c/></b></a>[b ! (c, d, c)])",
        "a", empty(List.class), empty(IterMap.class), exists(IterPath.class));

    check("<_>A</_>[text() ! string(.)]", "<_>A</_>", exists(STRING));
    check("<_>A</_>[text() ! string()]", "<_>A</_>", exists(STRING));
    check("<_>A</_>[string()]", "<_>A</_>", exists(SingleIterPath.class));

    // GH-2182: EBV tests, rewriting to descendant::text()
    check("boolean(<a><b>x</b></a>/*[@nr = 0] ! string())", false, exists(CmpSimpleG.class));
    check("<a><b/></a>/*[self::c[empty(node())]]", "",
        exists(IterPath.class), exists(SingleIterPath.class));

    // GH-2215: Unexpected exception, mapping double attributes
    check("boolean((" + opaque("<a/>") + " ! (a, b)))", false, exists(IterPath.class));
    check("boolean(count(<T/>//*[@id = '1'] ! (@a, @b)))", false, exists(IterPath.class));
  }

  /** Simplified if expression yields errors. */
  @Test public void gh2161() {
    check("let $s := ('1', '2') where ($s ! (if(.) then <a/> else ())) return ()", "");
  }

  /** Invert logical arguments of fn:not. */
  @Test public void gh2164() {
    check("(1 to 6)[not(boolean(.))]", "", empty(BOOLEAN), exists(NOT));
    check("(1 to 6)[not(not(.))]", "1\n2\n3\n4\n5\n6", exists(BOOLEAN), empty(NOT));
    check("(1 to 6)[not(. != 1)]", 1, empty(NOT), "//@op = '='");
    check("(1 to 6)[not(position() != 3)]", 3, root(Itr.class));
    check("(1 to 6)[not(. = 3 or (. != 1 and . != 4))]", "1\n4", empty(NOT));

    final String e1 = " tokenize(" + wrap("a b") + ')', e2 = " tokenize(" + wrap("") + ')';
    check(NOT.args(EMPTY.args(e1)  + " and " + EMPTY.args(e2)),  true , root(EXISTS));
    check(NOT.args(EXISTS.args(e1) + " or "  + EXISTS.args(e2)), false,  root(EMPTY));
    check(NOT.args(EMPTY.args(e1)  + " or "  + EMPTY.args(e2)),  false,  root(And.class));
    check(NOT.args(EXISTS.args(e1) + " and " + EXISTS.args(e2)), true , root(Or.class));
  }

  /** Function Arity of Partial Function Applications. */
  @Test public void gh2166() {
    query("declare function local:a() { function($a) { $a(1) }(local:b(2, ?)) };"
        + "declare function local:b($b, $c) {};"
        + "local:a()", "");
  }

  /** Simple map, if expressions. */
  @Test public void gh2175() {
    final String a = opaque("<a>A</a>"), b = opaque("<b>B</b>");
    check(a + " ! (if(" + b + "/text()) then 1 else ())",
        1, root(If.class));
    check(a + " ! (if(text()) then 1 else ())",
        1, root(If.class));
    check(a + " ! (if(" + b + "/text()) then . else ())",
        "<a>A</a>", root(If.class));
    check(a + " ! (if(text()) then . else ())",
        "<a>A</a>", root(IterFilter.class), empty(If.class));
    check(a + " ! (if(text()) then data() else ())",
        "A", root(DATA), empty(If.class));
    check(a + " ! (if(text()) then string() else ())",
        "A", root(DualMap.class), empty(If.class));
  }

  /** Compare untyped atomics with QNames. */
  @Test public void gh2183() {
    error("xs:QName('x') = <x/>", FUNCCAST_X_X_X);
    error("<x/> = xs:QName('x')", FUNCCAST_X_X_X);
    query("<x> x </x> = xs:QName('x')", true);

    error("xs:QName('x') = xs:untypedAtomic('')", FUNCCAST_X_X_X);
    error("xs:untypedAtomic('') = xs:QName('x')", FUNCCAST_X_X_X);
    query("xs:untypedAtomic(' x ') = xs:QName('x')", true);

    query("<x xmlns:p='urn:p'>{ xs:untypedAtomic('p:a') = QName('urn:p', 'a') }</x>",
        "<x xmlns:p=\"urn:p\">true</x>");
    query("<x xmlns:p='urn:p'>{ QName('urn:p', 'a') = <a>p:a</a> }</x>",
        "<x xmlns:p=\"urn:p\">true</x>");
    query("data(<x xmlns:p='urn:p'>{ QName('urn:p', 'a') = <a>p:a</a> }</x>)", true);
    query("let $s := 'p:a' return "
        + "<x xmlns:p='urn:p'>{ namespace-uri-from-QName(xs:QName($s)) }</x>",
        "<x xmlns:p=\"urn:p\">urn:p</x>");
    query("let $n := 'p:b' return <x xmlns:p='urn:p'>{ element { $n } {} }</x>",
        "<x xmlns:p=\"urn:p\"><p:b/></x>");
  }

  /** Bug of operation on non-existing attribute. */
  @Test public void gh2190() {
    // untyped values: no merge (NaN satisfies neither comparison)
    check("<x/>[@a >= 0 or @a <= 0]", "", empty(EXISTS));
    query("<x a='NaN'/>[@a >= 0 or @a <= 0]", "");
    check("<x/>[xs:integer(@a) >= 0 or xs:integer(@a) <= 0]", "", empty(Or.class), exists(EXISTS));

    check("<x/>[position() >= 0 or position() <= 0]", "<x/>", root(CElem.class));
  }

  /** Bug on node selection with last(). */
  @Test public void gh2191() {
    query("<a><b/><b/></a> ! head(*/last())", 2);
    query("head(<a><b/><b/></a>/* ! last())", 2);
  }

  /** Merge exact and range comparisons. */
  @Test public void gh2195() {
    // string ranges
    check("<_>X</_>[. <= 'W'][.  = 'X']", "", empty());
    check("<_>X</_>[. <  'X'][.  = 'X']", "", empty());
    check("<_>X</_>[.  = 'W'][. >= 'X']", "", empty());
    check("<_>X</_>[. <= 'X'][.  = 'X']", "<_>X</_>", empty(CmpSR.class));
    check("<_>X</_>[.  = 'X'][. >= 'X']", "<_>X</_>", empty(CmpSR.class));

    // numeric ranges
    check("<_>5</_>[. <= 4][.  = 5]", "", empty());
    check("<_>5</_>[. <  5][.  = 5]", "", empty());
    check("<_>5</_>[.  = 4][. >= 5]", "", empty());
    check("<_>5</_>[. <= 5][.  = 5]", "<_>5</_>", empty(CmpSimpleG.class));
    check("<_>5</_>[.  = 5][. >= 5]", "<_>5</_>", empty(CmpSimpleG.class));

    // integer ranges
    check("(1 to 9)[. <= 4][.  = 5]", "", empty());
    check("(1 to 9)[. <  5][.  = 5]", "", empty());
    check("(1 to 9)[.  = 4][. >= 5]", "", empty());
    check("(1 to 9)[. <= 5][.  = 5]", 5, empty(CmpSimpleG.class));
    check("(1 to 9)[.  = 5][. >= 5]", 5, empty(CmpSimpleG.class));
  }

  /** Speed up substring operations. */
  @Test public void gh2196() {
    query("count("
        + "  let $input := string-join("
        + "    for $i in 1 to 10000"
        + "    for $i in 32 to 127"
        + "    return codepoints-to-string($i)"
        + "  )"
        + "  return (1 to string-length($input)) ! substring($input, ., 1)"
        + ")", 960000);
    query("count("
        + "  let $input := string-join((32 to 55000) ! codepoints-to-string(.))"
        + "  return (1 to string-length($input)) ! substring($input, ., 1)"
        + ")", 54969);
  }

  /** EBV, string(). */
  @Test public void gh2201() {
    query("boolean(data(<_>x</_>/text()))", true);
    query("boolean(string(<_>x</_>/text()))", true);

    query("boolean(<_>x</_>/text() ! data())", true);
    query("boolean(<_>x</_>/text() ! string())", true);

    query("boolean(<_>x</_> ! text() ! data())", true);
    query("boolean(<_>x</_> ! text() ! string())", true);
  }

  /** Internal crash on has-children() result comparison. */
  @Test public void gh2213() {
    query("<x/>/* ! has-children() = false()", false);
    query("<x/>/* ! has-children() = true()", false);
    query("<x/>/* ! nilled() = false()", false);
    query("<x/>/* ! nilled() = true()", false);
  }

  /** Bug on consecutive map with distinct-values. */
  @Test public void gh2217() {
    query("<F/>[(distinct-values((true(), (. = ''))) ! 1 castable as xs:boolean)]",
        "<F/>");
    query("<F/>[(distinct-values(. ! (boolean(.), . = <A/>)) ! count(.)) castable as xs:boolean]",
        "<F/>");
  }

  /** Refine parameter types to arguments types of function call. */
  @Test public void gh2259() {
    check("declare function local:t($a) { if($a instance of xs:integer) then 1 else 's' };" +
        "local:t('x')", "s", empty(If.class));
  }

  /** if/then/else = else. */
  @Test public void gh2261() {
    query("(if ((1 to 6)[. = 1]) then 1 else 1.0) = 1", true);
    query("(if ((1 to 6)[. = 1]) then 1.0 else 1) = 1", true);
    query("(if ((1 to 6)[. = 1]) then 1 else 2.0) = 1", true);
    query("(if ((1 to 6)[. = 1]) then 1.0 else 2) = 1", true);
    query("(if ((1 to 6)[. = 1]) then 2 else 1.0) = 1", false);
    query("(if ((1 to 6)[. = 1]) then 2.0 else 1) = 1", false);

    query("(if ((1 to 6)[. = 0]) then 1 else 1.0) = 1", true);
    query("(if ((1 to 6)[. = 0]) then 1.0 else 1) = 1", true);
    query("(if ((1 to 6)[. = 0]) then 1 else 2.0) = 1", false);
    query("(if ((1 to 6)[. = 0]) then 1.0 else 2) = 1", false);
    query("(if ((1 to 6)[. = 0]) then 2 else 1.0) = 1", true);
    query("(if ((1 to 6)[. = 0]) then 2.0 else 1) = 1", true);

    query("(if ((1 to 6)[. = 0]) then 1 else xs:int(<?_ 1?>)) = 1", true);
    query("(if ((1 to 6)[. = 0]) then xs:int(<?_ 1?>) else 1) = 1", true);
    query("(if ((1 to 6)[. = 0]) then 2 else xs:int(<?_ 1?>)) = 1", true);
    query("(if ((1 to 6)[. = 0]) then xs:int(<?_ 2?>) else 1) = 1", true);
    query("(if ((1 to 6)[. = 0]) then 1 else xs:int(<?_ 2?>)) = 1", false);
    query("(if ((1 to 6)[. = 0]) then xs:int(<?_ 1?>) else 2) = 1", false);

    query("<d>1</d> ! ((if (text()) then xs:integer(.) else 1) = 1)", true);
    query("<d>1</d> ! ((if (not(text())) then 1 else xs:integer(.)) = 1)", true);
  }

  /** Function call with function(*) parameter type. */
  @Test public void gh2263() {
    query("let $f := fn($f as function(*)) { fold-left(1, (), $f) } return $f(true#0)", true);
    query("(fn($f as function(*)) { fold-left(1, (), $f) })(true#0)", true);
  }

  /** Boolean comparisons in simple maps. */
  @Test public void gh2271() {
    check(opaque("<a/>") + "/@* ! true() = true()", false, root(EXISTS));
    final String a = opaque("<a b='x'/>");
    check(a + "/@* ! true() = true()", true, root(EXISTS));
    check(a + "/@* ! true() != false()", true, root(EXISTS));

    check(a + "/@* ! true() = false()", false, root(Bln.class));
    check(a + "/@* ! true() != true()", false, root(Bln.class));
    check(a + "/@* ! false() = true()", false, root(Bln.class));
    check(a + "/@* ! false() != false()", false, root(Bln.class));
  }

  /** Database optimization: Enabling UPDINDEX. */
  @Test public void gh2272() {
    query("db:create('test')");
    query("db:put('test', <a/>, 'a.xml'), db:optimize('test', true(), { 'updindex': true() })");
  }

  /** Faster EBV checks. */
  @Test public void gh2326() {
    query("let $b := <a><b/></a> return <a/>[* union $b/b]", "<a/>");
    check("let $b := <a><b/></a> return <a/>[* union <b/>]", "<a/>", root(CElem.class));
  }

  /** for clause: coercion. */
  @Test public void gh2334() {
    query("for $a as xs:integer in ([ 1 ], [ 2 ]) return $a", "1\n2");
    query("for $a as xs:integer* at $p in ([ 1, 2 ], [ 3 ]) return $p || ':' || count($a)",
        "1:2\n2:1");
    error("for $a as xs:integer in [ 1, 2 ] return $a", INVTYPE_X);
    error("for $a as xs:integer in [] return $a", INVTYPE_X);
  }

  /** Typing: Filters, instance of. */
  @Test public void gh2345() {
    check("(1 to 10000000000000, 'x')[. instance of xs:integer] instance of xs:integer*",
        true, root(Bln.class));
    check("(1 to 10, 'x')[. instance of xs:byte] instance of xs:byte*",
        true, root(Bln.class));
    check("(1 to 10, 'x')[. instance of array(*)] instance of fn(*)*",
        true, root(Bln.class));
    check("(1 to 10000000000000, 'x')[. instance of xs:integer][. instance of xs:string]",
        "", empty());

    // GH-2460
    check("<a><b/>x</a>/node()[. instance of element()]", "<b/>", type(IterPath.class,
        "element()+"));
  }

  /** Include data reference in equality check. */
  @Test public void gh2373() {
    execute(new CreateDB(NAME + 1));
    execute(new Add("1.xml", "<a/>"));
    execute(new Add("2.xml", "<b/>"));
    execute(new CreateDB(NAME + 2));
    execute(new Add("3.xml", "<c/>"));
    execute(new Add("4.xml", "<d/>"));
    query("db:get('" + NAME + "1'), db:get('" + NAME + "2')", "<a/>\n<b/>\n<c/>\n<d/>");
  }

  /** Recursive function items: Typing. */
  @Test public void gh2314() {
    query("declare function local:f($p) as xs:integer {"
        + " if($p < 100000) then local:f($p + 1) else $p"
        + "};"
        + "local:f(1)", 100000);
     query("let $f := fn($p, $self) as xs:integer {"
        + " if($p < 100000) then $self($p + 1, $self) else $p"
        + "}"
        + "return $f(1, $f)", 100000);
  }

  /** Repeated evaluation of nondeterministic code. */
  @Test public void gh2395() {
    query("count(distinct-values((1 to 5) ! prof:track((1 to 1000000)[. = 0])?time)) > 1",
        true);
  }

  /** Erroneous rewrite to pipeline operator. */
  @Test public void gh2415() {
    query("let $a := 'x' let $b := if($a) then (<a/>, <b/>) else error() return $b/name()",
        "a\nb");
  }

  /** Array constructors are discarded in atomizing contexts. */
  @Test public void arrayConstructor() {
    check("data([ (1, " + wrap(2) + "), 3 ])", "1\n2\n3",
        empty(CArray.class), root(FnData.class));
  }

  /** Atomization of arrays may yield any number of items. */
  @Test public void dataArray() {
    final String array = "declare function local:f($a as array(*)) ";
    query(array + "{ count(data($a)) }; local:f([ 'a', 'b' ])", 2);
    query(array + "{ string-join(data($a), '|') }; local:f([ 'a', 'b' ])", "a|b");
    final String item = "declare function local:f($a as item()) ";
    query(item + "{ count(data($a)) }; local:f([ 'a', 'b' ])", 2);
    query(item + "{ count(data($a)) }; local:f('a')", 1);
  }

  /** Context functions are inlined into the left operand of a simple map. */
  @Test public void contextFunction() {
    check("<a>{ " + wrap(2) + " }</a> ! data(.)", 2, empty(SimpleMap.class), root(FnData.class));
  }

  /** A compile-time error in a closure body is deferred to the function call. */
  @Test public void closureError() {
    query("let $x := 'z' return exists(function() { xs:integer($x) })", true);
    error("let $x := 'z' return (function() { xs:integer($x) })()", FUNCCAST_X_X);
  }

  /** Boolean sequences are simplified in comparisons. */
  @Test public void booleanSequence() {
    inline(true);
    unroll(true);
    final String seq = "for-each((0, 1, 2), boolean#1)";
    // all values are equal: the sequence is replaced with a single item
    check("boolean(" + wrap(2) + ") = reverse(subsequence(" + seq + ", 2, 2))", true,
        empty(BlnSeq.class), root(FnBoolean.class));
    // mixed values: the sequence is replaced with a canonical two-item sequence
    check("boolean(" + wrap(2) + ") = reverse(" + seq + ")", true, count(BlnSeq.class, 1));
  }

  /** Mapped comparisons are only merged with boolean equality checks. */
  @Test public void mappedBooleanOrder() {
    final String f = "declare %basex:inline(0) function local:f($s as xs:integer*) { ";
    query(f + "($s ! (. = 2)) <= true() }; local:f(1)", true);
    query(f + "($s ! (. = 1)) > false() }; local:f(1)", true);
    query(f + "($s ! (. >= 2)) <= true() }; local:f(1)", true);
    check(f + "($s ! (. = 1)) = false() }; local:f(2)", true, exists("CmpSimpleG[@op = '!=']"));
  }

  /** Comparisons of optional booleans with boolean literals. */
  @Test public void optionalBooleanCmp() {
    final String e = "for $i in (0, 1) let $e := head((1 to $i) ! true()) return ";
    query(e + "$e <= true()", "false\ntrue");
    query(e + "$e < true()", "false\nfalse");
    query(e + "$e > false()", "false\ntrue");
    query(e + "$e >= true()", "false\ntrue");
    query(e + "$e != false()", "false\ntrue");
    query(e + "count($e eq true())", "0\n1");
    query(e + "count($e le true())", "0\n1");
    query(e + "count($e ne false())", "0\n1");
    check(e + "$e = true()", "false\ntrue", empty(CmpSimpleG.class));
  }

  /** A kind test is narrowed down to the node type of the step result. */
  @Test public void stepNodeTest() {
    execute(new CreateDB(NAME, "<root><a>t</a><!--c--></root>"));
    check("//node()[self::text()]", "t", exists("IterStep[@test = 'text()']"));
  }

  /** DualIterMap context value setting. */
  @Test public void gh2569() {
    check("let $node := <X><A/><B/><C/></X>\n"
        + "let $pos := $node/A ! position()\n"
        + "let $nodes := for $c at $i in $node/* where $i gt $pos return $c\n"
        + "let $flat := $nodes ! (if (*) then * else .)\n"
        + "return element Y {$flat except $flat[1]}",
        "<Y><C/></Y>", exists(DualIterMap.class));
    check("let $node := <X><A/><B/><C/></X>\n"
        + "return $node/A ! position()\n"
        + "  -> (for $c at $i in $node/* where $i gt . return $c) ! (* otherwise .)\n"
        + "  -> element Y {. except head(.)}",
        "<Y><C/></Y>", empty(DualIterMap.class));
  }

  /** Inlining errors into unevaluated operands of otherwise expressions. */
  @Test public void otherwiseInlineError() {
    query("let $x := 0 return " + wrap(1) + "[. = 1] otherwise xs:error($x)", 1);
    error("let $x := 0 return " + wrap(1) + "[. = 2] otherwise xs:error($x)", FUNCCAST_X_X);
  }

  /** Dropped positional predicates: the path may yield multiple results. */
  @Test public void droppedPositionalPredicate() {
    final String doc = "<o><i/><i x='1'/></o>";
    query("count(" + doc + "[i[not(@x)][1]])", 1);
    query("count(" + doc + "[i[not(@x)][last()]])", 1);
    query("count(" + doc + "[i[starts-with(@x, '1')][1]])", 1);
    query("count(" + doc + "[i[not(@x)][@x][1]])", 0);
  }

  /** Rewrites of arrays: atomization may yield no or multiple items. */
  @Test public void atomizedArrays() {
    final String empty = "array { " + wrap(1) + "[. = 0] }", two = "[ " + wrap(1) + ", 2 ]";
    error(two + " eq 1", INVTYPE_X);
    query("empty(" + empty + " eq 1)", true);
    query("concat(" + two + ")", 12);
    query(DUPLICATE_VALUES.args(" [ " + wrap(1) + ", " + wrap(1) + " ]"), 1);
    query("for $x in 1 group by $k := " + empty + " return empty($k)", true);
    error("for $x in 1 group by $k := " + two + " return $k", INVTYPE_X);
    error("data(xs:integer(" + two + "))", INVTYPE_X);

    final String same = "[ " + wrap(1) + ", " + wrap(1) + " ]";
    query("count(" + same + ") = count(distinct-values(" + same + "))", true);
    query("count(distinct-values(" + same + ")) = count(" + same + ")", true);
    query("count(distinct-values(" + two + ")) = 1", false);
  }

  /** Comparing huge lazy sequences when merging list operands. */
  @Test public void equalHugeSequences() {
    final String half = "0x3FFFFFFFFFFFFFFF", max = "0x7FFFFFFFFFFFFFFF";
    query("count(((1 to " + half + ") ! ('x' || .), (1 to " + half + ") ! ('y' || .)))",
        "9223372036854775806");
    error("count(((1 to " + max + ") ! ('x' || .), (1 to " + max + ") ! ('y' || .)))",
        MAX_SIZE_X_X);

    final String sub = SUBSEQUENCE.args(REPLICATE.args(" ('a', 'b')", " 0x1FFFFFFFFFFFFFFF"), 2);
    query("count((" + sub + ", " + sub + "))", "9223372036854775802");
  }

  /** Function items with different names or return types must not be merged. */
  @Test public void namedFunctionItems() {
    final String func = "declare function local:f($x) { $x + 1 }; ";
    query(func + "for $b in (true(), false()) "
        + "let $f := if($b) then local:f#1 else fn($x) { $x + 1 } "
        + "return exists(function-name($f))", "true\nfalse");
    query(func + DEEP_EQUAL.args(" local:f#1", " fn($x) { $x + 1 }"), true);

    query("for $b in (true(), false()) "
        + "let $f := if($b) then fn($x) as xs:string { string($x) } "
        + "else fn($x) as item()* { string($x) } "
        + "return $f instance of fn(item()*) as xs:string", "true\nfalse");
  }

  /** Hashed comparisons with types that are only known at runtime. */
  @Test public void hashCmpRuntimeTypes() {
    final String func = "declare function local:f($x, $list) { $x = $list }; ";
    check(func + "for $i in 1 to 4 return local:f($i, (2, 3))", "false\ntrue\ntrue\nfalse",
        exists(CmpHashG.class));
    check(func + "for $s in ('a', 'b', 'c') return local:f($s, ('b', 'c'))", "false\ntrue\ntrue",
        exists(CmpHashG.class));
    // items of different families: sequential comparison
    check(func + "for $s in (<a>x</a>, <a>01</a>) return local:f($s, ('x', 1))", "true\ntrue",
        exists(CmpHashG.class));
    check(func + "for $s in (<a>01</a>, <a>1</a>) return local:f($s, (1, 2))", "true\ntrue",
        empty(CmpHashG.class));
  }

  /** Equality filters on reused roots are evaluated via a hash index. */
  @Test public void hashFilter() {
    final String cs = "let $cs := (1 to 5) ! <c id='{ . mod 3 }' n='{ . }'/> ";
    check(cs + "for $o in ('0', '1', '2', '3') return string-join($cs[@id = $o]/@n, ',')",
        "3\n1,4\n2,5\n", exists(HashFilter.class));
    // several probe values: document order, no duplicates
    check(cs + "for $i in 1 to 3 "
        + "return string-join($cs[@id = ('2', '1', string($i mod 3))]/@n, ',')",
        "1,2,4,5\n1,2,4,5\n1,2,3,4,5", exists(HashFilter.class));
    // empty probe
    check(cs + "for $o in (<o/>, <o/>) return count($cs[@id = $o/@c])", "0\n0",
        exists(HashFilter.class));
    // several key values per item
    check("let $cs := (<c><k>a</k><k>b</k></c>, <c><k>b</k></c>) "
        + "for $o in ('a', 'b', 'b', 'c') return count($cs[k = $o])", "1\n2\n2\n0",
        exists(HashFilter.class));
    // numeric probe values: fallback to numeric comparison
    check("let $cs := (<c id='01'/>, <c id='1'/>) "
        + "for $o in (1, 1, '1', '1') return count($cs[@id = $o])", "2\n2\n1\n1",
        exists(HashFilter.class));
    // numeric keys
    check("let $cs := (1 to 5) ! { 'id': . mod 3 } "
        + "for $o in (0, 1, 2, 3) return count($cs[?id = $o])", "1\n2\n2\n0",
        exists(HashFilter.class));
    // keys of different families: sequential evaluation
    check("let $cs := ({ 'id': 1 }, { 'id': xs:untypedAtomic('1') }, { 'id': 2 }) "
        + "for $o in (1, 1, 2) return count($cs[?id = $o])", "2\n2\n1",
        exists(HashFilter.class));
    // collation
    check("declare default collation "
        + "'http://www.w3.org/2005/xpath-functions/collation/html-ascii-case-insensitive'; "
        + "let $cs := (<c id='A'/>, <c id='a'/>) "
        + "for $o in ('a', 'a') return count($cs[@id = $o])", "2\n2",
        empty(HashFilter.class));
    // key depends on a variable that changes between evaluations
    check(cs + "for $i in 1 to 4 return string-join($cs[number(@n) + $i = 5]/@n, ',')",
        "4\n3\n2\n1", empty(HashFilter.class));
    // several predicates: hash one, apply the others to the result
    check(cs + "for $o in ('0', '1', '2', '3') return string-join($cs[@id = $o][@n > 1]/@n, ',')",
        "3\n4\n2,5\n", exists(HashFilter.class), exists(IterFilter.class));
    check(cs + "for $o in ('0', '1', '2', '3') return string-join($cs[@n > 1][@id = $o]/@n, ',')",
        "3\n4\n2,5\n", exists(HashFilter.class), exists(IterFilter.class));
    // untyped keys, integer and decimal probes
    check("let $cs := ('1', '01', ' 1 ', '1.0', '1e0', '1e-1', '0.1', '-0', 'INF', 'NaN', '2') "
        + "! <c id='{ . }'/> for $i in (1, 0, 0.1, 1.0, 2, 3, 1, 0) "
        + "return string-join($cs[@id = $i]/@id, '|')",
        "1|01| 1 |1.0|1e0\n-0\n0.1\n1|01| 1 |1.0|1e0\n2\n\n1|01| 1 |1.0|1e0\n-0",
        exists(HashFilter.class));
    // untyped keys that cannot be cast to numbers
    query("let $cs := ('1', 'x') ! <c id='{ . }'/> for $i in (1, 2, 3) "
        + "return try { count($cs[@id = $i]) } catch * { string($err:code) }",
        "err:FORG0001\nerr:FORG0001\nerr:FORG0001");
    // positional predicates
    query(cs + "for $o in ('0', '1', '2', '3') return string-join($cs[@id = $o][1]/@n, ',')",
        "3\n1\n2\n");
    query(cs + "for $o in ('0', '1', '2', '3') "
        + "return string-join($cs[position() > 1][@id = $o]/@n, ',')", "3\n4\n2,5\n");
    // alternating roots
    check("let $m := map:build(1 to 2, value := fn($r) { "
        + "(1 to 5) ! <c id='{ . mod 3 }' n='{ $r }{ . }'/> }) for $o in ('1', '2', '1') "
        + "return string-join((1 to 2) ! $m(.)[@id = $o]/@n, ',')",
        "11,14,21,24\n12,15,22,25\n11,14,21,24", exists(HashFilter.class));
    // error in an item that is not requested
    check("let $cs := (<c id='1'/>, <c id='x'/>) for $o in (1, 1, 1) "
        + "return string(head($cs[xs:integer(@id) = $o])/@id)", "1\n1\n1",
        exists(HashFilter.class));
  }

  /** Predicates of the last step that reference outer variables are split from the path. */
  @Test public void splitPathFilter() {
    execute(new CreateDB(NAME, "<x><c id='1'/><c id='2'/><c id='2'/>"
        + "<o r='2'/><o r='1'/><o r='3'/></x>"));
    final String db = _DB_GET.args(NAME);
    // equality comparison: hash filter on the path
    check("for $o in " + db + "/x/o return count(" + db + "/x/c[lower-case(@id) = $o/@r])",
        "2\n1\n0", exists(HashFilter.class));
    // range comparison: filter on the path
    check("for $o in " + db + "/x/o return count(" + db + "/x/c[@id > $o/@r])",
        "0\n2\n0", exists(IterFilter.class));
    // positional predicate: no split
    check("for $o in " + db + "/x/o return string(" + db + "/x/c[number($o/@r)]/@id)",
        "2\n1\n2", empty(IterFilter.class));
    // index access: no split
    check("for $o in " + db + "/x/o return count(" + db + "/x/c[@id = $o/@r])",
        "2\n1\n0", exists(ValueAccess.class), empty(HashFilter.class));
  }

  /** Range filters on reused roots are evaluated via a sorted index. */
  @Test public void rangeFilter() {
    final String cs = "let $cs := (1 to 5) ! <c n='{ . }'/> ";
    check(cs + "for $o in (2.5e0, 0e0, 4e0) return string-join($cs[@n < $o]/@n, ',')",
        "1,2\n\n1,2,3", exists(RangeFilter.class));
    check(cs + "for $o in (2e0, 5e0, 2e0) return string-join($cs[@n <= $o]/@n, ',')",
        "1,2\n1,2,3,4,5\n1,2", exists(RangeFilter.class));
    check(cs + "for $o in (3e0, 5e0, 0e0) return string-join($cs[$o < @n]/@n, ',')",
        "4,5\n\n1,2,3,4,5", exists(RangeFilter.class));
    check(cs + "for $o in (3e0, 6e0, 3e0) return string-join($cs[@n >= $o]/@n, ',')",
        "3,4,5\n\n3,4,5", exists(RangeFilter.class));
    // double keys, untyped probes
    check(cs + "for $o in (<o v='2.5'/>, <o v='4'/>, <o v='1'/>) "
        + "return string-join($cs[@n * 1e0 < $o/@v]/@n, ',')", "1,2\n1,2,3\n",
        exists(RangeFilter.class));
    // several key values per item
    final String ks = "let $cs := (<c><k>1</k><k>9</k></c>, <c><k>5</k></c>) ";
    check(ks + "for $o in (2e0, 6e0, 0.5e0) return count($cs[k < $o])", "1\n2\n0",
        exists(RangeFilter.class));
    check(ks + "for $o in (6e0, 8e0, 9e0) return count($cs[k > $o])", "1\n1\n0",
        exists(RangeFilter.class));
    // several probe values
    check(cs + "for $i in 1 to 3 return string-join($cs[@n < ($i * 1e0, 2e0)]/@n, ',')",
        "1\n1\n1,2", exists(RangeFilter.class));
    check(cs + "for $i in 1 to 3 return string-join($cs[@n > ($i * 1e0, 4e0)]/@n, ',')",
        "2,3,4,5\n3,4,5\n4,5", exists(RangeFilter.class));
    // empty probe
    check(cs + "for $o in (<o/>, <o/>, <o/>) return count($cs[@n < xs:double($o/@x)])",
        "0\n0\n0", exists(RangeFilter.class));
    // NaN keys and probes
    check("let $cs := (<c n='1'/>, <c n='NaN'/>, <c n='2'/>) "
        + "for $o in (xs:double('NaN'), 3e0, xs:double('NaN'), 3e0) "
        + "return string-join($cs[@n < $o]/@n, ',')", "\n1,2\n\n1,2",
        exists(RangeFilter.class));
    // equal infinite keys
    check("let $items := (1 to 20) ! (if(. >= 9 and . <= 13) then xs:double('INF') "
        + "else xs:double(.)) for $p in (1 to 5) ! xs:double(.) "
        + "return count($items[. > $p])", "19\n18\n17\n16\n15", exists(RangeFilter.class));
    // decimal probes, untyped probes: sequential evaluation
    check(cs + "for $o in (2.5, 4.5, 1.5) return string-join($cs[@n < $o]/@n, ',')",
        "1,2\n1,2,3,4\n1", empty(RangeFilter.class));
    check(cs + "for $o in (<o v='2'/>, <o v='4'/>, <o v='10'/>) "
        + "return string-join($cs[@n < $o/@v]/@n, ',')", "1\n1,2,3\n1",
        empty(RangeFilter.class));
    // alternating roots
    check("let $m := map:build(1 to 2, value := fn($r) { (1 to 5) ! <c n='{ $r * . }'/> }) "
        + "for $o in (3e0, 5e0, 3e0) return string-join((1 to 2) ! $m(.)[@n < $o]/@n, ',')",
        "1,2,2\n1,2,3,4,2,4\n1,2,2", exists(RangeFilter.class));
    // keys that cannot be cast
    error("let $cs := (<c n='a'/>, <c n='1'/>) "
        + "for $o in (2e0, 2e0, 2e0) return count($cs[@n < $o])", FUNCCAST_X_X);
  }

  /** Comparisons with unions are only distributed if the other operand is a value. */
  @Test public void unionComparison() {
    check("(<a>1</a> | <b>2</b>) = (" + wrap(2) + ", " + wrap(3) + ')', true, empty(Or.class));
  }

  /** Functions reached after a deeper call chain are recompiled with refined parameter types. */
  @Test public void compileOrder() {
    check("declare function local:d1($n) { if($n > 0) then local:d1($n - 1) else local:d2($n) };"
        + "declare function local:d2($n) { $n };"
        + "declare variable $X := local:d1(1);"
        + "declare function local:g($s as xs:integer*) { local:h($s, 1) };"
        + "declare function local:h($s as xs:integer*, $i as xs:integer) {"
        + "  if($i > 3) then $i else local:h($s, $i + 1)"
        + "};"
        + "$X, local:g((1, 2))", "0\n4",
        empty("StaticFunc[@name = 'local:h']/Var[@as]"));
  }

  /** Function calls are typed by the compiled body, not the declared return type. */
  @Test public void refinedReturnType() {
    check("declare %basex:inline(0) function local:f() as item()* { random:integer(9) };"
        + "local:f() < 9", true,
        type(StaticFuncCall.class, "xs:integer"));
  }

  /** Successful type checks refine the type of a sequence. */
  @Test public void checkedType() {
    query("let $s := parse-xml('<x><a/><a/><a/><a/></x>')/x/* "
        + "let $f := fn($t as element(a)*) { inspect:type($t, { 'mode': 'value' }) } "
        + "return (inspect:type($s, { 'mode': 'value' }), $f($s), "
        + "inspect:type(tail(tail($s)), { 'mode': 'value' }))",
        "element()+\nelement(a)+\nelement(a)+");
    query("inspect:type(head(('a', 'b') treat as enum('a', 'b')+), { 'mode': 'value' })",
        "xs:string");
  }

  /** Paths whose order is irrelevant are evaluated without sorting. */
  @Test public void unorderedPath() {
    final String doc = "document { <r>{ (1 to 6) ! <a c='{ . mod 3 }'/> }</r> }";
    check(doc + "/r/a ! count(preceding-sibling::a)", "0\n1\n2\n3\n4\n5",
        exists(UnorderedPath.class));
    check(doc + "/r/a[not(@c = preceding-sibling::a/@c)] ! string(@c)", "1\n2\n0",
        exists(UnorderedPath.class));
    check(doc + "/r/a[preceding::a] => count()", 5, exists(UnorderedPath.class));
    check(doc + "/r/a[last()] ! exists(ancestor::*)", true, exists(UnorderedPath.class));

    // order or duplicates are relevant
    check(doc + "/r/a[last()]/preceding-sibling::a[1] ! string(@c)", 2,
        empty(UnorderedPath.class));
    check(doc + "/r/a ! count(preceding-sibling::a/..)", "0\n1\n1\n1\n1\n1",
        empty(UnorderedPath.class));
    check("count(" + doc + "/r/a/preceding-sibling::a)", 5, empty(UnorderedPath.class));
  }

  /** Rewritings must not assume that wrapped items are atomized to single items. */
  @Test public void wrappedAtomization() {
    query("for $a in ([ 1e0 ], [ 2e0 ]) return number($a)", "1\n2");
    query("for $a in ([], [ 1 ]) return count($a to $a)", "0\n1");
    query("for $m in ({ 1: 1 }, { 2: 2 }) "
        + "return try { map:contains($m, [ 'a', 'b' ]) } catch * { string($err:code) }",
        "err:XPTY0004\nerr:XPTY0004");
    query("for $a in ([ 'a', 'b' ], [ 'a', 'c' ]) for $s in (1, 2) "
        + "let $n := if($s = 1) then 'a' else ('a', 'b') return ($n ! (. = $a)) = false()",
        "false\nfalse\nfalse\ntrue");
    query("for $s in (1, 2) let $c := if($s = 1) then ([ 1, 2 ], [ 1 ]) else ([], [ 1 ]) "
        + "return ($c ! (. = 1)) = false()", "false\ntrue");
    query("for $a in ([ 1, 3 ], [ 1, 2 ]) return $a != 1 and $a != 2", "true\ntrue");
    query("for $a in ([ 'a', 'z' ], [ 'b' ]) return $a != 'a' and $a != 'z'", "true\ntrue");
    query("for $p in ([ 2, 3 ], [ 1, 4 ]) "
        + "return array:size(array:remove([ 5, 6, 7, 8 ], $p))", "2\n2");
    query("for $i in (1, 2) let $e := subsequence(([], [ 3 ]), 1, $i) "
        + "return try { let $x as xs:integer := exactly-one($e) return $x } "
        + "catch * { string($err:code) }", "err:XPTY0004\nerr:FORG0005");
    query("for $i in (1, 2) let $e := subsequence(([], [ 3 ]), 1, $i) "
        + "return try { zero-or-one($e) cast as xs:integer? } catch * { string($err:code) }",
        "err:FORG0003");
  }

  /** Effective boolean value of empty strings with derived types. */
  @Test public void emptyDerivedStringEbv() {
    query("boolean(xs:token(''))", false);
    query("boolean(xs:normalizedString(''))", false);
    query("boolean('' cast as enum('', 'a'))", false);
    query("if(xs:token(string-join(()))) then 'a' else 'b'", "b");
    query("(1, 2)[xs:token('')]", "");
  }

  /** Existential boolean maps, rewritten to filters. */
  @Test public void existentialMap() {
    final String doc = "<_><a k='1'>x</a><a k='2'>y</a><a/></_>";
    check(doc + "/(some $a in a satisfies $a/@k = 2)", true, empty(DualMap.class));
    check(doc + "/(some $a in a satisfies $a/@k = 3)", false, empty(DualMap.class));
    check(doc + "/(some $a in a satisfies contains($a, 'y'))", true, empty(DualMap.class));
    check(doc + "/((a ! (if(@k) then false() else ())) = true())", false,
        empty(DualMap.class));
    check(doc + "/((a ! (@k = 2)) != false())", true, empty(DualMap.class));
    check(doc + "/((a ! (position() = 2)) = true())", true, root(CmpG.class));
    check("for $i in (2, 3) let $d := " + doc + " return some $a in $d/a satisfies $a/@k = $i",
        "true\nfalse", exists(CmpHashG.class), empty(EXISTS));
  }

  /** Existence checks of paths with predicates, rewritten to comparisons. */
  @Test public void existencePathPredicate() {
    final String flwor = "for $i in (2, 3) let $d := <_><b k='1'/><b k='2'/></_> return ";
    check(flwor + "empty($d/b[@k = $i])", "false\ntrue", empty(EMPTY), exists(NOT));
    check(flwor + "exists($d/b[@k = $i])", "true\nfalse", empty(EXISTS));
    query(flwor + "empty($d/b[@k])", "false\nfalse");
    check(flwor + "empty($d/b[@k = $i][1])", "false\ntrue", empty(EMPTY));
  }

  /** Closures of the required type are inlined by higher-order functions. */
  @Test public void inlineClosure() {
    inline(true);
    check("for $a in (2, 4) return some((1, 2, 3), fn($b) { $b = $a })", "true\nfalse",
        empty(Closure.class), empty(DynFuncCall.class));
    check("for $a in (1, 4) return every((1, 2, 3), fn($b) { $b != $a })", "false\ntrue",
        empty(Closure.class), empty(DynFuncCall.class));
    // coercion required
    query("for $a in (2, 4) return some((1, 2, 3), fn($b as xs:integer) { $b = $a })",
        "true\nfalse");
    query("for $a in (2, 4) return try { some((1, 2, 3), fn($b) { $b + $a }) } "
        + "catch * { string($err:code) }", "err:XPTY0004\nerr:XPTY0004");
  }

  /** Branches with string sequences of different types must not be merged. */
  @Test public void stringSeqTypes() {
    query("(if(random:double() > 2) then ('a', 'b') "
        + "else (xs:untypedAtomic('a'), xs:untypedAtomic('b'))) ! (. instance of xs:untypedAtomic)",
        "true\ntrue");
  }

  /** Distributed predicates: operands without results are removed. */
  @Test public void distributeEmpty() {
    set(MainOptions.TEXTINDEX, false);
    try {
      execute(new CreateDB(NAME, "<r><a>1</a><b>v1</b><b>v2</b></r>"));
      final String db = _DB_GET.args(NAME);
      check("(" + db + "/r/a | " + db + "/r/b)[. = 'v1']", "<b>v1</b>", empty(Union.class));
      check("(" + db + "/r/a, " + db + "/r/b)[. = 'v1']", "<b>v1</b>", empty(List.class));
    } finally {
      set(MainOptions.TEXTINDEX, true);
    }
  }

  /** Flattened predicates: paths on items other than nodes must not be rewritten to paths. */
  @Test public void flattenEbvItems() {
    check("some $s in ('<a>B</a>', '<a>C</a>') satisfies parse-xml($s)//a = 'B'",
        true, root(CmpG.class), exists(SimpleMap.class));
    check("exists(('<a>B</a>', '<a>C</a>')[parse-xml(.)/a = 'B'])",
        true, root(CmpG.class), exists(SimpleMap.class));
  }

  /** Flattened predicates: predicates of filters must not be removed from the root path. */
  @Test public void flattenEbvPathRoot() {
    query("let $x := <a><b/></a> return empty(($x/b/(* except c))[c])", true);
    query("let $x := document { <a><b/></a> } return exists(($x//b/root())[a])", true);
  }

  /** Positional predicates: inlined variables may depend on the context. */
  @Test public void positionInlinedVariable() {
    final String s = "let $s := (5, 6, 7)[random:double() < 2] return $s";
    query(s + "[let $l := last() - 1 return position() = $l]", 6);
    query(s + "[let $l := last() - 1 return position() >= $l]", "6\n7");
    query(s + "[let $l := . - 4 return position() = $l]", "5\n6\n7");
    query(s + "[let $l := . - 4 return position() >= $l]", "5\n6\n7");
    query(s + "[let $l := . - 4 return position() < $l]", "");
    query(s + "[some $l in . - 4 satisfies position() = $l]", "5\n6\n7");
    query(s + "[let $l := (. - 4, 9) return position() = $l]", "5\n6\n7");
    query(s + "[let $l := . - 4, $m := last() return position() = $l to $m]", "5\n6\n7");
    query("<x><a n='1'/><a n='2'/><a n='2'/></x>/a[let $l := xs:integer(@n) "
        + "return position() = $l]/@n/data()", "1\n2");
  }

  /** Items at several positions of a single item. */
  @Test public void itemsAtSingleInput() {
    final String w = "declare %basex:inline(0) function local:w($x) { $x }; "
        + "let $a := local:w((1, 2)), $b := local:w(2) return ";
    query(w + "$b = sum(2[position() = $a])", true);
    query(w + "switch($b) case sum(2[position() = $a]) return 5 default return $b", 5);
    query("let $a := (1, 2)[random:double() < 2] return 2[position() = $a]", 2);
    query("let $a := (1, 1, 2)[random:double() < 2] return " + ITEMS_AT.args(2, " $a"), "2\n2");
  }

  /** Filters: predicates must be applied to the distinct values. */
  @Test public void filterDistinctValues() {
    final String w = "declare %basex:inline(0) function local:w($x as item()*) as item()* "
        + "{ $x[random:double() < 2] }; ";
    query(w + "max(distinct-values(local:w([ 1, 3 ]))[. = 1])", 1);
    query(w + "distinct-values(local:w((<x>1</x>, <x>2</x>)))"
        + "[. instance of xs:untypedAtomic] = '1'", true);
    query(w + "sort(distinct-values(local:w([ 1, 3 ])))[. = 1] = 3", false);
    query(w + "distinct-values(local:w((1e0, 1)))[. instance of xs:integer] = 1", false);
  }

  /** Nested coercions: values must be atomized before their number is checked. */
  @Test public void nestedCoercionEmpty() {
    query("let $x as xs:anyAtomicType* := [][random:double() < 2] "
        + "let $y as empty-sequence() := $x return count($y)", 0);
    error("let $x as xs:anyAtomicType* := [ 1 ][random:double() < 2] "
        + "let $y as empty-sequence() := $x return count($y)", INVTYPE_X);
  }

  /** Merged clauses: no rewriting if the second for clause allows empty sequences. */
  @Test public void mergeForAllowingEmpty() {
    query("for $a in <r><a><b>1</b></a><a/><a/></r>/a for $b allowing empty in $a/b "
        + "return count($b)", "1\n0\n0");
  }

  /** Distinct values: sort keys may assign different positions to equal values. */
  @Test public void distinctValuesSortKey() {
    query(DISTINCT_VALUES.args(SORT.args(" (2, 1, 1e0)", " ()",
        " fn($k) { if($k instance of xs:double) then 0 else 3 - $k }")), "1\n2");
    check(DISTINCT_VALUES.args(SORT.args(" (1 to 6) ! (. mod 3)")), "0\n1\n2", root(SORT));
  }

  /** Guarded predicates: the EBV of a variable must not be computed for an empty root. */
  @Test public void guardedFilterEbv() {
    final String f = "declare %basex:inline(0) function local:f($e as item()*, $v as ";
    query(f + "xs:string*) { $e[$v] }; local:f(1, 'a'), local:f((), ('a', 'b'))", 1);
    query(f + "xs:QName?) { $e[$v] }; local:f(1, ()), local:f((), xs:QName('a'))", "");
    query(f + "xs:date?) { $e[$v] }; local:f(1, ()), local:f((), xs:date('2001-01-01'))", "");
    // the EBV of these types cannot fail: rewrite to if expression
    check(f + "xs:string?) { $e[$v] }; local:f(1, 'a'), local:f((), ())", 1,
        exists(If.class));
  }

  /** Guarded predicates: positions must not be computed for an empty step. */
  @Test public void guardedStepPositions() {
    final String f = "declare %basex:inline(0) function local:f($x as element(a), $p as xs:string) "
        + "{ $x/b[xs:integer($p)] }; ";
    query(f + "local:f(<a><b/></a>, '1'), local:f(<a/>, 'a')", "<b/>");
    query(f + "local:f(<a><b/></a>, '1'), local:f(<a><c/></a>, 'a')", "<b/>");
  }

  /** Guarded logical operands: merged operands must not raise errors. */
  @Test public void guardedMergeEbv() {
    final String f = "declare %basex:inline(0) function local:f($x, $e) ";
    query(f + "{ $x = 1 or $x = 10 div $e }; local:f(1, 0)", true);
    query(f + "{ $x != 1 and $x != 10 div $e }; local:f(1, 0)", false);
    query(f + "{ $x/a or $e/b }; local:f(<x><a/></x>, 1)", true);
    check(f + "{ $x = 1 or $x = $e }; local:f(1, 2)", true, empty(Or.class));
    check("declare %basex:inline(0) function local:f($x as element(), $e as element()) "
        + "{ $x/a or $e/b }; local:f(<x><a/></x>, <x/>)", true, exists(Union.class));
  }

  /** Inverted positional checks: bounds must not be empty. */
  @Test public void invertPositionEmpty() {
    query("for $p in (1, 9) let $q := $p[. > 5] return [ (1, 2, 3)[not(position() <= $q)] ]",
        "[(1,2,3)]\n[()]");
    query("for $p in (1, 9) return (1, 2, 3)[not(position() <= $p)]", "2\n3");
  }

  /** Inverted comparisons: operands must not be NaN. */
  @Test public void invertNaN() {
    final String f = "declare %basex:inline(0) function local:f($d as xs:double, $e as xs:double) ";
    final String args = "local:f(xs:double('NaN'), 1)";
    query(f + "{ not($d < $e) }; " + args, true);
    query(f + "{ not($d lt $e) }; " + args, true);
    query(f + "{ $d < $e or not($d >= $e + 1) }; " + args, true);
    query(f + "{ $d < $e and $d < $e + 1 }; " + args, false);
    query(f + "{ count((1 to 5)[not(position() <= $d)]) }; " + args, 5);
    query(f + "{ count((1 to 5)[not(position() >= $d)]) }; " + args, 5);
  }

  /** Inlining of typed let clauses: the bound value may contain more than one item. */
  @Test public void gh2794() {
    inline(true);
    final String a = "let $a := [1, 2] let $s as xs:int* := $a ";
    query(a + "return sum(for $i in 1 to count($s) return $s[$i] ! $i)", 3);
    query(a + "return (count($s), count($s), $s)", "2\n2\n1\n2");
    query(a + "return count($s) + count($s[1])", 3);

    // nondeterministic bindings
    final String r = "let $s as xs:int* := [random:integer(1) + 1, 2] ";
    query(r + "return (count($s), count($s), $s)", "2\n2\n1\n2");
    query(r + "return $s[last()]", 2);
    query(r + "return if (count($s) = 2) then 'ok' else 'bad'", "ok");

    // function parameters
    query("declare function local:f($s as xs:string*) {"
        + "  string-join(for $i in 1 to count($s) let $v := $s[$i] return $v || $i || $v)"
        + "}; let $a := ['a', 'b'] return local:f($a?*)", "a1ab2b");
  }

  /** Inlined constructed nodes: equal structure must not imply identity. */
  @Test public void nodeIdentity() {
    final String f = "declare variable $a := <a/>; declare variable $b := <a/>; " +
        "declare %basex:inline(0) function local:f($c) { $c }; ";
    query(f + "count($a except $b)", 1);
    query(f + "count($a union $b)", 2);
    query(f + "count(($a, $b) except $a)", 1);
    query(f + "(if(local:f(false())) { $a } else { $b }) is $b", true);
  }

  /** Positional functions on conditional expressions: evaluate them in the branches. */
  @Test public void positionalBranches() {
    final String n = "let $n := random:integer(1) + 2 return ";
    check(n + "(if(random:integer(1) = 0) then sort((3, 1, 4)) else (5 to 9))[position() <= $n]",
        "1\n3", count(_UTIL_RANGE, 2), count(If.class, 1));
    check(n + "(switch(random:integer(1)) case 0 return (1 to 5) case 1 return (2 to 6) "
        + "default return ())[position() <= $n]", "1\n2",
        count(_UTIL_RANGE, 2), count(Switch.class, 1));
    check("(typeswitch(<a/>[random:integer(1) = 0]) case element(a) return (1 to 5) "
        + "case element(b) return 6 default return ()) => count()", 5,
        empty(COUNT), root(Typeswitch.class));
    check("head(if(random:integer(1) = 0) then (3 to 6) else error())", 3, root(If.class));
    check("count(if(random:integer(1) = 0) then sort((3, 1, 2)) else (1 to 5))", 3,
        empty(COUNT), empty(SORT), root(If.class));

    // top-k sorting: the range is moved into the simple map
    check(n + "(if(random:integer(1) = 0) then sort-by((5, 2, 7, 1) ! { 'v': . }, { 'key': "
        + "fn { ?v } }) ! ?v else (8, 9))[position() <= $n]", "1\n2",
        count(_UTIL_RANGE, 2), exists("If/DualMap/UtilRange/FnSort"));

    // expensive arguments are not duplicated
    check("subsequence(if(random:integer(1) = 0) then (1 to 5) else (6 to 9), "
        + "random:integer(1) + 2)", "2\n3\n4\n5", root(SUBSEQUENCE));
  }

  /** Simplified operands: refresh the static type of the parent. */
  @Test public void simplifyInPlace() {
    query("declare %basex:inline(0) function local:f($e) { "
        + "{ 'a': (let $f := random:double() return $e[$f < 2] ! string()) otherwise 'z', "
        + "'b': 1 }?a }; serialize(local:f(<x>A</x>), { 'method': 'adaptive' })", "\"A\"");
  }

  /** Concatenation with a single sequence operand. */
  @Test public void concatSingleSequence() {
    final String input = "let $s := (1 to 3)[. != random:integer(1) + 4] return ";
    check(input + "'' || $s", "123", exists(STRING_JOIN), empty(Concat.class));
    check(input + "concat($s)", "123", exists(STRING_JOIN), empty(Concat.class));
    check(input + "concat(head($s))", "1", exists(STRING), empty(Concat.class));
  }

  /** Switch and typeswitch rewrites. */
  @Test public void switches() {
    // nondeterministic cases are not merged with the default branch
    query("switch(string(random:integer(1) + 10)) case 'a' return 'A' case 'b' return 'C' "
        + "case string(random:integer(2)) return 'B' default return 'B'", "B");
    check("switch(<a/>) case string(random:integer(2)) return 'B' default return 'B'", "B",
        exists(_RANDOM_INTEGER));
    check("switch(random:integer(2)) case 5 return 'B' default return 'B'", "B",
        empty(Switch.class), exists(_RANDOM_INTEGER));
    // preceding groups may match a type that is not a subtype of a later group
    query("let $x := head((1, 2)[. = random:integer(1) + 1]) return typeswitch($x) "
        + "case xs:decimal+ return 'A' case xs:integer? return 'B' default return 'C'", "A");
    // simplified branches: refresh the static type
    final String input = "declare variable $n := <a>1</a>; string-join(";
    final String branches = " return string($n) case %s return string($n/..) "
        + "default return string($n/text())) instance of xs:string";
    query(input + "switch(substring('a', random:integer(1) + 1)) case 'a'"
        + String.format(branches, "'b'"), true);
    query(input + "typeswitch(('a', 1)[random:integer(1) + 1]) case xs:string"
        + String.format(branches, "xs:integer"), true);
  }

  /** Simple map: positional operands are only merged with the complete input. */
  @Test public void mapPositional() {
    final String input = "let $s := (1 to 2)[. != random:integer(1) + 4] "
        + "let $c := random:integer(1) = 0 return ";
    query(input + "$s ! $c ! (if(position() > 1) then . else ())", true);
    query(input + "$s ! (if(. > 0) then . else error()) ! last()", "2\n2");
    query(input + "$s ! (if(. > 0) then . else error()) ! position()", "1\n2");
    // first operand, or preceding operands with single items
    check(input + "$s ! (if(position() > 1) then . else ())", 2, empty(If.class));
    check(input + "head($s) ! $s ! (if(position() > 1) then . else ())", 2, empty(If.class));
  }

  /** List rewritten to union: the result size of the list must not be adopted. */
  @Test public void listToUnion() {
    query("let $x := <x/> return count(($x, $x) | ())", 1);
    query("let $x := parse-xml('<x/>') return count(distinct-ordered-nodes(($x, $x, $x)))", 1);
    query("let $j := jtree({ 'a': 1 }) let $x := parse-xml('<x/>') "
        + "return count(($j, $x, $j/a, $x) | ())", 3);
  }

  /** Attribute steps on constructors with flattened content must not be removed. */
  @Test public void flattenedAttributes() {
    query("let $a := <a b=''/>/@b return count(element e { [ $a ] }/@*)", 1);
    query("let $a := <a b=''/>/@b return count(element e { jtree([ $a ])/* }/@*)", 1);
    error("let $a := <a b=''/>/@b return count(document { [ $a ] }/node())", DOCATTS_X);
  }

  /** Static types of atomized arrays. */
  @Test public void atomizedArrayTypes() {
    final String input = "for $a in ([ 1 ], [ 2 ]) return ";
    check(input + "$a + 1", "2\n3", type(Arith.class, "xs:integer?"));
    check(input + "-$a", "-1\n-2", type(Unary.class, "xs:integer?"));
    check(input + "abs($a)", "1\n2", type(ABS, "xs:integer?"));
    check(input + "sum($a)", "1\n2", type(SUM, "xs:integer"));
    check(input + "avg($a)", "1\n2", type(AVG, "xs:decimal?"));
    check(input + "min($a)", "1\n2", type(MIN, "xs:integer?"));
    check(input + "$a coerce as xs:decimal*", "1\n2", type(TypeCheck.class, "xs:integer*"));

    // items of generic arrays and JNodes may not be comparable
    final String func = "declare function f($a as %1$s, $b as %1$s) { $a = $b }; "
        + "let $i := random:integer(1) return f(%2$s, %3$s)";
    error(String.format(func, "array(*)", "[ 10 + $i ]", "[ string(10 + $i) ]"),
        CMPTYPES_X_X_X_X);
    error(String.format(func, "jnode()", "jtree([ 10 + $i ])/1", "jtree([ string(10 + $i) ])/1"),
        CMPTYPES_X_X_X_X);

    // single arrays may atomize to multiple items
    final String arrays = "declare %%basex:inline(0) function f($a as array(xs:integer)) { %s }; "
        + "f([ 2, random:integer(1) + 5 ])";
    error(String.format(arrays, "$a + 1 = 3"), INVTYPE_X);
    error(String.format(arrays, "-$a = -2"), INVTYPE_X);
    error(String.format(arrays, "exists(($a, [ 3 ])[. eq $a])"), INVTYPE_X);

    // hash comparisons
    check("declare %basex:inline(0) function f($a as array(xs:string)*, $x as xs:string*) "
        + "{ $x = $a }; f(([ 'a' ], [ 'b', 'c' || random:integer(1) ]), ('x', 'c0', 'c1'))",
        true, exists(CmpHashG.class));

    // keyed filters
    check("declare %basex:inline(0) function f($a as array(xs:string)*, $x as xs:string*) "
        + "{ for $s in $x return count($a[. = $s]) }; "
        + "f(([ 'a', 'b' ], [ 'c' ], [ 'b' ]), ('b', 'c', 'd' || random:integer(1)))",
        "2\n1\n0", exists(HashFilter.class));
    check("declare %basex:inline(0) function f($a as array(xs:double)*, $x as xs:double*) "
        + "{ for $d in $x return count($a[. > $d]) }; "
        + "f(([ 1e0, 5e0 ], [ 3e0 ], []), (0e0, 2e0, 6e0 + random:integer(1)))",
        "2\n2\n0", exists(RangeFilter.class));

    // choice types
    final String choice = "declare %%basex:inline(0) function f("
        + "$x as (array(xs:integer)|xs:integer), $y as (element()|xs:untypedAtomic)) "
        + "{ %s }; f(random:integer(1), <a>1</a>), f([ random:integer(1) ], xs:untypedAtomic('1'))";
    check(String.format(choice, "data($x)"), "0\n0", type(DATA, "xs:integer*"));
    check(String.format(choice, "$x + 1"), "1\n1", type(Arith.class, "xs:integer?"));
    check(String.format(choice, "$y + 1"), "2\n2", type(Arith.class, "xs:double"));

    // integers divided by 1 must yield decimals
    final String numeric = "declare %%basex:inline(0) function f($x as %s) "
        + "{ ($x div 1) instance of xs:decimal and not(($x div 1) instance of xs:integer) }; f(1)";
    query(String.format(numeric, "xs:numeric"), true);
    query(String.format(numeric, "(xs:integer | xs:untypedAtomic)"), true);
    // xs:numeric operands keep their type only for integer literals
    query("declare %basex:inline(0) function f($x as xs:numeric) "
        + "{ ($x * xs:float(1)) instance of xs:float }; f(1)", true);
  }

  /** Simplifications must preserve order-dependent clauses and the emptiness of operands. */
  @Test public void simplifyFor() {
    // order by: order is observed by subsequent count, while and group-by clauses
    final String ints = "declare %%basex:inline(0) function f($n as xs:integer*) { %s }; "
        + "f((3, 1, 2, 4))";
    query(String.format(ints, "min(for $x in $n, $y in $n order by $x * 10 + $y "
        + "count $c where $c = 1 return $x * 10 + $y)"), 11);
    query(String.format(ints, "exists(for $x in $n, $y in $n order by $x * 10 + $y "
        + "count $c where $c = 1 and $x = 1 return $x)"), true);
    query(String.format(ints, "count(for $x in $n, $y in $n order by $x + $y "
        + "while $x + $y < 3 return $x)"), 1);
    query(String.format(ints, "min(for $x in $n, $y in $n "
        + "order by $x + $y descending group by $k := ($x + $y) mod 2 "
        + "return head($x) + head($y))"), 7);
    check(String.format(ints, "count(for $x in $n, $y in $n order by $x + $y return $x)"),
        16, empty(OrderBy.class));

    // otherwise: atomization of wrapped values may change emptiness
    final String otherwise = "declare %%basex:inline(0) function f($a as item()*, "
        + "$b as xs:boolean) { %s }; f(([], 'x'), true())";
    query(String.format(otherwise, "count(data(data($a[1]) otherwise 2))"), 1);
    query(String.format(otherwise, "string-join(data($a[1]) otherwise 3)"), 3);
    query(String.format(otherwise, "count(data((switch($b) case true() return [ $a[3] ] "
        + "default return ()) otherwise 1))"), 0);
    query(String.format(otherwise, "count(data((typeswitch($b) case xs:boolean return "
        + "[ $a[3] ] default return ()) otherwise 1))"), 0);
    query(String.format(otherwise, "count(data((try { error() } catch * { [ $a[3] ] }) "
        + "otherwise 1))"), 0);

    // value comparisons: untyped operands must not be cast to the type of the other operand
    error(String.format(ints, "(<a x='1'/>, <a x='2'/>)[@x eq $n[2]]"), CMPTYPES_X_X_X_X);
    error(String.format(ints, "if(<a x='1'/>/@x eq $n[2]) then 1 else 2"), CMPTYPES_X_X_X_X);
    error(String.format(ints, "xs:untypedAtomic('3') eq count($n)"), CMPTYPES_X_X_X_X);
    check(String.format(ints, "(<a x='1'/>, <a x='2'/>)[@x eq string($n[2])]"),
        "<a x=\"1\"/>", empty(CmpV.class));

    // positional predicates: division by zero must be raised
    error(String.format(ints, "$n[last() div 0]"), DIVZERO_X);

    // casts remove subtypes
    final String strings = "declare %%basex:inline(0) function f($s as item()?) as xs:string? "
        + "{ %s }; f(xs:normalizedString('a')) instance of xs:normalizedString";
    check(String.format(strings, "xs:string(string($s))"), false, exists(Cast.class));
    check(String.format(strings, "data(xs:string(string($s)))"), false, exists(Cast.class));
    check(String.format(strings, "{ 'a': xs:string(string($s)), 'b': 1 }?a"), false,
        exists(Cast.class));
    check(String.format(strings, "$s cast as (xs:string | xs:integer)"), false,
        exists(Cast.class));
  }

  /** Nested conversions and arithmetic must preserve results and errors. */
  @Test public void conversions() {
    final String items = "declare %%basex:inline(0) function f($x as item()*) as %s { $x }; %s";
    // number(), numeric casts
    query(String.format(items, "xs:boolean", "number(string(f(true())))"), "NaN");
    query(String.format(items, "xs:boolean", "number(xs:string(f(true())))"), "NaN");
    query(String.format(items, "xs:float", "number(string(f(xs:float(0.1))))"), 0.1);
    query(String.format(items, "xs:decimal", "number(string(f(1.5)))"), 1.5);
    error(String.format(items, "xs:double", "xs:int(string(f(1.5)))"), FUNCCAST_X_X);
    error(String.format(items, "xs:integer?", "xs:int(string(f(())))"), FUNCCAST_X_X);
    error(String.format(items, "xs:double", "xs:int(xs:untypedAtomic(f(1.5)))"),
        FUNCCAST_X_X);
    query(String.format(items, "xs:anyURI", "xs:int(string(f(xs:anyURI('1'))))"), 1);
    query(String.format(items, "xs:string", "xs:int(xs:double(f('1.5')))"), 1);
    query(String.format(items, "xs:string", "xs:short(xs:float(f('1e0')))"), 1);
    query(String.format(items, "xs:string", "xs:integer(xs:decimal(f('1.5')))"), 1);
    query(String.format(items, "xs:decimal", "xs:int(xs:double(f(0.99999999999999999999)))"), 1);

    // string-length accepts all atomic items: argument must be coerced
    error(String.format(items, "item()", "count(characters(f(12)))"), INVTYPE_X);
    check(String.format(items, "item()", "count(characters(f(<a>12</a>)))"), 2,
        exists(STRING_LENGTH));

    // string consumers: failing coercions must not be removed
    error(String.format(items, "xs:string", "string-length(f('a') coerce as xs:untypedAtomic)"),
        INVTYPE_X);

    // division by zero must be raised
    error(String.format(items, "xs:integer", "f(0) div f(0)"), DIVZERO_X);
    error(String.format(items, "xs:integer", "f(0) idiv f(0)"), DIVZERO_X);
    error(String.format(items, "xs:integer", "f(0) mod f(0)"), DIVZERO_X);
    error(String.format(items, "xs:integer", "f(5) * f(0) div f(0)"), DIVZERO_X);
    error(String.format(items, "xs:integer*", "sum(f(())) div count(f(()))"), DIVZERO_X);
    query(String.format(items, "array(*)*", "sum(f([ 1, 2 ])) div count(f([ 1, 2 ]))"), 3);
  }

  /** Branches are optimized with the operand type guaranteed by the condition. */
  @Test public void narrowBranch() {
    // xs:double has no subtypes: $x * 1 → $x
    final String items = "declare %%basex:inline(0) function f($x as item()) { %s }; "
        + "f(1e0), f('x'), f([ 2 ])";
    check(String.format(items, "if($x instance of xs:double) then $x * 1 else 'y'"),
        "1\ny\ny", empty(Arith.class));
    check(String.format(items, "if($x instance of array(*)) then $x?* else $x"),
        "1\nx\n2", empty(Lookup.class), exists(_ARRAY_ITEMS));
    check("(1e0, 'x', [ 2 ])[random:double() < 2] ! "
        + "(if(. instance of xs:double) then . * 1 else 'y')",
        "1\ny\ny", empty(Arith.class));
    check("(1e0, 'x', [ 2 ])[random:double() < 2] ! "
        + "(if(. instance of array(*)) then ?* else .)",
        "1\nx\n2", empty(Lookup.class), exists(_ARRAY_ITEMS));
    // arithmetic results may have subtypes: $int + 0 → $int
    check("(1, 'x')[random:double() < 2] ! (if(. instance of xs:integer) then . + 0 else 'y')",
        "1\ny", empty(Arith.class), empty(Cast.class));

    // non-empty operands
    final String dbls = "declare %%basex:inline(0) function f($x as xs:double?) { %s }; "
        + "f(1), f(())";
    check(String.format(dbls, "if(exists($x)) then $x * 1 else -1"), "1\n-1",
        empty(Arith.class), exists(Otherwise.class));
    check(String.format(dbls, "if($x) then $x * 1 else -1"), "1\n-1", empty(Arith.class));
    check(String.format(dbls, "if($x > 0) then $x * 1 else -1"), "1\n-1", empty(Arith.class));

    // combined conditions, else branches
    final String opt = "declare %%basex:inline(0) function f($x as xs:double?, "
        + "$n as element()?) { %s }; f(1, <a/>), f((), ())";
    check(String.format(opt, "if($x instance of xs:double and exists($n)) "
        + "then $x * 1 else -1"), "1\n-1", empty(Arith.class));
    check(String.format(opt, "if(exists($x)) then 0 else count($x)"), "0\n0", empty(COUNT));
    check(String.format(opt, "if(empty($n)) then 'none' else name($n)"), "a\nnone",
        type(Function.NAME, "xs:string"));
    check(String.format(opt, "if($n) then 'node' else string($n)"), "node\n", empty(STRING));
    check(String.format(opt, "if(not(exists($x) or exists($n))) then ($x, $n) else 1"),
        "1", type(If.class, "xs:integer?"));

    // typeswitch groups
    check(String.format(items, "typeswitch($x) case xs:double return $x * 1 "
        + "case array(*) return $x?* default return $x"), "1\nx\n2",
        empty(Arith.class), empty(Lookup.class), exists(_ARRAY_ITEMS));

    // clauses after where; grouped variables are rebound by group by
    final String seq = "declare %%basex:inline(0) function f($s as item()*) { %s }; "
        + "f((1e0, 'x', 2e0))";
    check(String.format(seq, "for $x in $s let $y := head(($x, $x)[random:double() < 2]) "
        + "where $y instance of xs:double return ($y * 1, $y * 1)"), "1\n1\n2\n2",
        exists(Where.class), empty(Arith.class));
    check(String.format(seq, "for $x in $s where $x instance of xs:double "
        + "group by $k := 1 return count($x)"), 2);
    // narrowed expressions with local variables must not be rewritten again and again
    query("declare %basex:inline(0) function f($s as xs:integer*) { "
        + "let $y := $s[random:double() < 2][1] where exists($y) "
        + "return (for $i in $s return $i + $y) }; f((1, 2))", "2\n3");

    // boolean conditions
    final String bool = "declare %%basex:inline(0) function f($b as xs:boolean) { %s }; "
        + "f(true()), f(false())";
    check(String.format(bool, "if($b) then (if($b) then 1 else 2) else "
        + "(if(not($b)) then 3 else 4)"), "1\n3", count(If.class, 1));
    check(String.format(bool, "if(not($b)) then 'n' else $b"), "true\nn", exists(Bln.class));

    // narrowed types must not leave the branch
    final String atomics = "(1e0, 'x', 2.5, xs:untypedAtomic('1'))[random:double() < 2] ! %s";
    check(String.format(atomics, "(if(. instance of xs:double) then . * 1 else .)"),
        "1\nx\n2.5\n1", empty(If.class));
    check(String.format(atomics, "((if(. instance of xs:double) then . * 1 else .) "
        + "instance of xs:double)"), "true\nfalse\nfalse\nfalse", empty(If.class));
    // comparisons with narrowed operands must not skip type checks outside the branch
    final String numbers = "(1e0, 2.5, xs:untypedAtomic('1'))[random:double() < 2] ! %s";
    check(String.format(numbers, "(if(. instance of xs:double) then (. * 1 = 1) "
        + "else not(. = 1))"), "true\ntrue\nfalse", empty(If.class));
    error(String.format(atomics, "(if(. instance of xs:double) then (. * 1 = 1) "
        + "else (. = 1))"), CMPTYPES_X_X_X_X);

    // equal branches are merged before they are narrowed
    check(String.format(dbls, "if(exists($x)) then sum($x) else sum($x)"), "1\n0",
        empty(If.class));

    // function items with captured focus: only values can be inlined into their bodies
    query("(1, 'x')[random:double() < 2] ! (if(. instance of xs:integer) "
        + "then [ string#0, . * 1 ] else [ string#0, 0 ]) ! [ ?1(), ?2 ]",
        "[\"1\",1]\n[\"x\",0]");

    // errors raised for narrowed copies of branches must be ignored
    query("declare %basex:inline(0) function f($x as xs:integer?) { if(exists($x)) then $x "
        + "else (let $y as xs:integer := $x return $y + 1) }; f(1)", 1);
  }

  /** Large node sequences: no coercion at compile time. */
  @Test public void largeNodeCoercion() {
    check("declare variable $n := (1 to 300000) ! <a>1</a>; "
        + "let $x as xs:string* := $n return count($x[. = '1'])", 300000,
        type(TypeCheck.class, "xs:string+"), exists(FElem.class));
    check("declare variable $n := (1 to 3) ! <a>1</a>; "
        + "let $x as xs:string* := $n return count($x[. = '1'])", 3, empty(TypeCheck.class));
  }
}
