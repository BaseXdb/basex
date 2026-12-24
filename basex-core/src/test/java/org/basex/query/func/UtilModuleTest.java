package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;

import org.basex.*;
import org.basex.query.expr.*;
import org.basex.query.expr.gflwor.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.junit.jupiter.api.*;

/**
 * This class tests the functions of the Utility Module.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class UtilModuleTest extends SandboxTest {
  /** Test method. */
  @Test public void arrayMember() {
    final Function func = _UTIL_ARRAY_MEMBER;

    query(func.args(" ()"), "[()]");
    query(func.args(" 1"), "[1]");
    query(func.args(" (1, 2)"), "[(1,2)]");
    query(func.args(" [1]"), "[[1]]");
    query(func.args(" [1, 2]"), "[[1,2]]");
    query(func.args(" [ (1, 2) ]"), "[[(1,2)]]");

    check("array { <_>x</_> }", "[<_>x</_>]", root(func));
    check("[ <_>x</_> ]", "[<_>x</_>]", root(func));
    check("[ (<_>x</_>, <_>y</_>) ]", "[(<_>x</_>,<_>y</_>)]", root(func));
    check("array { <_>x</_>, <_>y</_> }", "[<_>x</_>,<_>y</_>]", empty(func));
    check("array { <_>x</_>, <_>y</_> }", "[<_>x</_>,<_>y</_>]", empty(func));
  }

  /** Test method. */
  @Test public void countWithin() {
    final Function func = _UTIL_COUNT_WITHIN;

    // input yields at most one item: the result is known statically
    final String one = " head(tokenize(" + wrap("a b") + "))";
    check(func.args(one, 0, 1), true, root(Bln.class));
    check(func.args(one, 2), false, root(Bln.class));
    check(func.args(one, -2, -1), false, root(Bln.class));

    // merge with subsequence functions
    final String toks = " tokenize(" + wrap("a b c d e") + ")";
    check(func.args(TAIL.args(toks), 2), true, empty(TAIL), root(func));
    check(func.args(TRUNK.args(toks), 5), false, empty(TRUNK), root(func));
    check(func.args(SUBSEQUENCE.args(toks, 2, 3), 3, 3), true, empty(SUBSEQUENCE), root(func));
    check(func.args(SUBSEQUENCE.args(toks, 4, 3), 3), false, empty(SUBSEQUENCE), root(func));
    check(func.args(SUBSEQUENCE.args(toks, 3, 2), 3), false, root(Bln.class));
    check("count(" + TRUNK.args(toks) + ") = 4", true, empty(TRUNK), root(func));

    // minimum
    query(func.args(" ()", -1), true);
    query(func.args(" ()", 0), true);
    query(func.args(" ()", 1), false);

    query(func.args(9, -1), true);
    query(func.args(9, 0), true);
    query(func.args(9, 1), true);
    query(func.args(9, 2), false);

    query(func.args(" <a/>", -1), true);
    query(func.args(" <a/>", 0), true);
    query(func.args(" <a/>", 1), true);
    query(func.args(" <a/>", 2), false);

    query(func.args(" trace(1)", 1), true);

    query(func.args(" (8, 9)", 1), true);
    query(func.args(" (8, 9)", 2), true);
    query(func.args(" (8, 9)", 3), false);

    check(func.args(" (8, 9, 9)[. = 9]", 0), true, root(Bln.class));
    check(func.args(" (8, 9, 9)[. = 9]", 1), true, root(Bln.class));
    query(func.args(" (8, 9, 9)[. = 9]", 2), true);
    query(func.args(" (8, 9, 9)[. = 9]", 3), false);
    query(func.args(" (8, 9, 9)[. = 9]", wrap(1)), true);
    query(func.args(" (8, 9, 9)[. = 9]", wrap(2)), true);
    query(func.args(" (8, 9, 9)[. = 9]", wrap(3)), false);

    // minimum and maximum
    query(func.args(" ()", 0, 0), true);
    query(func.args(" ()", 0, 1), true);
    query(func.args(" ()", 1, 0), false);

    query(func.args(9, 0, 0), false);
    query(func.args(9, 0, 1), true);
    query(func.args(9, 0, 1), true);
    query(func.args(9, 1, 2), true);
    query(func.args(9, 2, 1), false);

    query(func.args(" <a/>", 0, 0), false);
    query(func.args(" <a/>", 0, 1), true);
    query(func.args(" <a/>", 0, 1), true);
    query(func.args(" <a/>", 1, 2), true);
    query(func.args(" <a/>", 2, 1), false);

    query(func.args(" trace(1)", 1, 2), true);

    query(func.args(" (8, 9)", 1, 1), false);
    query(func.args(" (8, 9)", 1, 2), true);
    query(func.args(" (8, 9)", 2, 2), true);
    query(func.args(" (8, 9)", 2, 3), true);
    query(func.args(" (8, 9)", 3, 2), false);

    check(func.args(" (8, 9, 9)[. = 9]", 0, 0), false, root(Bln.class));
    query(func.args(" (8, 9, 9)[. = 9]", 1, 1), false);
    query(func.args(" (8, 9, 9)[. = 9]", 1, 2), true);
    query(func.args(" (8, 9, 9)[. = 9]", 2, 2), true);
    query(func.args(" (8, 9, 9)[. = 9]", 2, 3), true);
    check(func.args(" (8, 9, 9)[. = 9]", 3, 2), false, root(Bln.class));

    query(func.args(" (8, 9, 9)[. = 9]", 0, wrap(0)), false);
    query(func.args(" (8, 9, 9)[. = 9]", 1, wrap(1)), false);
    query(func.args(" (8, 9, 9)[. = 9]", 1, wrap(2)), true);
    query(func.args(" (8, 9, 9)[. = 9]", 2, wrap(2)), true);
    query(func.args(" (8, 9, 9)[. = 9]", 2, wrap(3)), true);
    query(func.args(" (8, 9, 9)[. = 9]", 3, wrap(2)), false);

    query(func.args(" (8, 9, 9)[. = 9]", wrap(0), 0), false);
    query(func.args(" (8, 9, 9)[. = 9]", wrap(1), 1), false);
    query(func.args(" (8, 9, 9)[. = 9]", wrap(1), 2), true);
    query(func.args(" (8, 9, 9)[. = 9]", wrap(2), 2), true);
    query(func.args(" (8, 9, 9)[. = 9]", wrap(2), 3), true);
    query(func.args(" (8, 9, 9)[. = 9]", wrap(3), 2), false);

    query(func.args(" (8, 9, 9)[. = 9]", wrap(0), wrap(0)), false);
    query(func.args(" (8, 9, 9)[. = 9]", wrap(1), wrap(1)), false);
    query(func.args(" (8, 9, 9)[. = 9]", wrap(1), wrap(2)), true);
    query(func.args(" (8, 9, 9)[. = 9]", wrap(2), wrap(2)), true);
    query(func.args(" (8, 9, 9)[. = 9]", wrap(2), wrap(3)), true);
    query(func.args(" (8, 9, 9)[. = 9]", wrap(3), wrap(2)), false);

    // simplified arguments
    check(func.args(" sort(<_/>)", wrap(0)), true, empty(SORT));
    check(func.args(" reverse(<_/>)", wrap(0)), true, empty(REVERSE));
    check(func.args(" for $i in 1 to 2 order by $i return $i", wrap(0)),
        true, empty(GFLWOR.class));

    // rewritings
    check("count((8, 9, 9)[. >= 9]) < 3", true, root(func));
    check("count((8, 9, 9)[. >= 9]) < 2.1", true, root(func));
    check("count((8, 9, 9)[. >= 9]) < 2", false, root(func));

    check("count((8, 9, 9)[. >= 9]) <= 2.1", true, root(func));
    check("count((8, 9, 9)[. >= 9]) <= 2", true, root(func));
    check("count((8, 9, 9)[. >= 9]) <= 1.9", false, root(func));

    check("count((8, 9, 9)[. >= 9]) > 1", true, root(func));
    check("count((8, 9, 9)[. >= 9]) > 1.1", true, root(func));
    check("count((8, 9, 9)[. >= 9]) > 1.9", true, root(func));
    check("count((8, 9, 9)[. >= 9]) > 2", false, root(func));
    check("count((8, 9, 9)[. >= 9]) > 2.1", false, root(func));

    check("count((8, 9, 9)[. >= 9]) >= 1.9", true, root(func));
    check("count((8, 9, 9)[. >= 9]) >= 2", true, root(func));
    check("count((8, 9, 9)[. >= 9]) >= 2.1", false, root(func));

    check("count((8, 9, 9)[. >= 9]) = 1", false, root(func));
    check("count((8, 9, 9)[. >= 9]) = 2", true, root(func));
    check("count((8, 9, 9)[. >= 9]) = 3", false, root(func));

    check("count((1 to 10)[. < 5]) = 1 to 3", false, root(func));
    check("count((1 to 10)[. < 5]) = 3 to 5", true, root(func));
    check("count((1 to 10)[. < 5]) = 5 to 7", false, root(func));

    check("(1 to 2) ! (count((1 to 10)[. < 5]) = .)", "false\nfalse", exists(func));

    // merge multiple counts (the input must not be rewritten to a comparison)
    final String let = "let $s := tokenize(" + wrap("a b c d") + ") return ";
    check(let + "empty($s) or count($s) < 5", true,
        root(func), count(Itr.class, 2), empty(EMPTY));
    check(let + "exists($s) and count($s) < 5", true,
        root(func), count(Itr.class, 2), empty(EXISTS));

    check(let + "count($s) > 0 and count($s) < 5", true,
        root(func), count(Itr.class, 2), empty(COUNT));
    check(let + "count($s) >= 0 and count($s) < 5", true,
        root(func), count(Itr.class, 2), empty(COUNT));
    check(let + "count($s) > 1 and count($s) > 2", true,
        root(func), count(Itr.class, 1), empty(COUNT));
    check(let + "count($s) > 1 or count($s) > 2", true,
        root(func), count(Itr.class, 1), empty(COUNT));

    check(let + "count($s) < 5 or count($s) > 5", true,
        count(_UTIL_COUNT_WITHIN, 2), empty(COUNT));

    check(let + "count($s) > 0 or count($s) < 5", true,
        root(Bln.class), empty(COUNT));
    check(let + "count($s) > 0 or count($s) > 2", true,
        root(EXISTS), empty(COUNT));
    check(let + "empty($s) and count($s) < 5", false,
        root(EMPTY), empty(COUNT));

    check(_UTIL_COUNT_WITHIN.args(" (1 to 100)[. > 90] ! <_>{ . }</_>", 8, 10), true,
        empty(SimpleMap.class));
  }

  /** Test method. */
  @Test public void iff() {
    final Function func = _UTIL_IF;

    // util:if($cond, $then, $else) → if($cond) then $then else $else
    check(func.args(" (1, 2)[. = 1]", 1, 2), 1, empty(func), exists(If.class));
    check(func.args(" (1, 2)[. = 3]", 1, 2), 2, empty(func), exists(If.class));
    check(func.args(" (1, 2)[. = 3]", 1), "", empty(func));
  }

  /** Test method. */
  @Test public void range() {
    final Function func = _UTIL_RANGE;
    query(func.args(" ()", 1, 2), "");
    query(func.args(1, 1, 2), 1);
    query(func.args(1, 0, 2), 1);
    query(func.args(1, 2, 2), "");
    query(func.args(" 1 to 2", 2, 2), 2);
    query(func.args(" 1 to 2", 3, 2), "");
    query(func.args(" 1 to 2", 0, 2), "1\n2");
    query(func.args(" 1 to 2", -1, 2), "1\n2");
    query(func.args(" 1 to 2", 1.5, 2), 2);

    query("for $i in 1 to 2 return " + func.args(" $i", 1, 2), "1\n2");
    query(func.args(" (<a/>, <b/>)", 0, 2), "<a/>\n<b/>");
    query(func.args(" (<a/>, <b/>)", 1, 2), "<a/>\n<b/>");
    query(func.args(" (<a/>, <b/>)", 2.5, 3.5), "");
    query(func.args(" (<a/>, <b/>)", 3, 4), "");

    query(func.args(" (<a/>, <b/>)[name()]", 1, 9223372036854775807L), "<a/>\n<b/>");

    // decimals are rounded without loss of precision
    query(func.args(" 1 to 5", " 2.0000000000000000001", 5), "3\n4\n5");
    query(func.args(" 1 to 5", 1, " 2.9999999999999999999"), "1\n2");

    // large positions (no integer overflow)
    query(func.args(" 1 to 3", " -9223372036854775808", 9223372036854775807L), "1\n2\n3");
    query(func.args(" 1 to 3", " -1e19", " 18446744073709551616.0"), "1\n2\n3");
    query(func.args(" 1 to 3", 2, " xs:double('INF')"), "2\n3");
    query(func.args(" 1 to 3", " xs:double('-INF')", " xs:double('NaN')"), "");
    query(func.args(" 1 to 3", 9223372036854775807L, 9223372036854775807L), "");
  }

  /** Test method. */
  @Test public void stripNamespaces() {
    final Function func = _UTIL_STRIP_NAMESPACES;

    // nodes are constructed anew for each evaluation
    query("count(distinct-values(for $i in 1 to 2 return " +
        GENERATE_ID.args(" " + func.args(" <x/>")) + "))", 2);

    query(func.args(" <x/>"), "<x/>");
    query(func.args(" <x/>", " ()"), "<x/>");
    query(func.args(" <x/>", " ('')"), "<x/>");

    query(func.args(" document {}"), "");
    query(func.args(" text { 'T' }"), "T");
    query(func.args(" comment { 'C' }"), "<!--C-->");
    query(func.args(" attribute N { 'V' }"), "N=\"V\"");
    query(func.args(" processing-instruction N { 'V' }"), "<?N V?>");

    query(func.args(" <x xmlns='G'/>"), "<x/>");
    query(func.args(" <x xmlns='G'/>", " ()"), "<x/>");
    query(func.args(" <x xmlns='G'/>", ""), "<x/>");

    query(func.args(" <l:x xmlns:l='L'/>"), "<x/>");
    query(func.args(" <l:x xmlns:l='L'/>", " ()"), "<x/>");
    query(func.args(" <l:x xmlns:l='L'/>", "l"), "<x/>");
    query(func.args(" <l:x xmlns:l='L'/>", "l") + " => in-scope-prefixes()", "xml");
    query(func.args(" <l:x xmlns:l='L'/>", "") + " => in-scope-prefixes()", "l\nxml");

    query(func.args(" <l:x xmlns:l='L' l:a=''/>", "l"), "<x a=\"\"/>");
    query(func.args(" <l:x xmlns:l='L' l:a='' l:b=''/>", "l"), "<x a=\"\" b=\"\"/>");

    query(func.args(" <l:x xmlns='G' xmlns:l='L'/>"), "<x/>");
    query(func.args(" <l:x xmlns='G' xmlns:l='L'/>", "l"), "<x/>");

    query(func.args(" <x xmlns=''><y xmlns=''/></x>", ""), "<x><y/></x>");
    query(func.args(" <x xmlns=''><l:y xmlns:l='L'/></x>", ""), "<x><l:y xmlns:l=\"L\"/></x>");
    query(func.args(" <x xmlns:x='L' x:a=''><y x:a=''/></x>") + "/y", "<y a=\"\"/>");

    // declarations of other prefixes are retained
    query(func.args(" <p:x xmlns:p='P' xmlns:q='Q' q:a=''><q:y/></p:x>", "p"),
        "<x xmlns:q=\"Q\" q:a=\"\"><q:y/></x>");
    query(func.args(" <p:x xmlns:p='P' xmlns:q='Q'/>", "p") + " => in-scope-prefixes()",
        "q\nxml");
    query(func.args(" <x xmlns='P' xmlns:q='Q'/>", "") + " => in-scope-prefixes()", "q\nxml");
    query(func.args(" <x xmlns='P'><p:y xmlns:p='P'/></x>", ""),
        "<x><p:y xmlns:p=\"P\"/></x>");
    query(func.args(" <x xmlns:p='P' xmlns:r='P'><p:y/></x>", "p"), "<x xmlns:r=\"P\"><y/></x>");

    // stripped elements undeclare the default namespace, which is retained by child elements
    query(func.args(" <l:x xmlns='G' xmlns:l='L'><y/></l:x>", "l"), "<x><y xmlns=\"G\"/></x>");
    query(func.args(" <l:x xmlns='G' xmlns:l='L'><y/></l:x>", "l") + "/*:y => in-scope-prefixes()",
        "\nxml");
    query(func.args(" <x xmlns='K'><p:y xmlns:p='P'><z/></p:y></x>", "p"),
        "<x xmlns=\"K\"><y xmlns=\"\"><z xmlns=\"K\"/></y></x>");
    query(func.args(" <x xmlns='K'><p:y xmlns:p='P'/></x>", "p") + "/*:y => in-scope-prefixes()",
        "xml");

    error(func.args(" <_ xmlns:l='L' l:a='' a=''/>"), BASEX_STRIP_X);
    error(func.args(" <_ xmlns:l='L' a='' l:a=''/>"), BASEX_STRIP_X);
  }

  /** Test method. */
  @Test public void valuesExcept() {
    final Function func = _UTIL_VALUES_EXCEPT;
    query(func.args(" ()", " ()"), "");
    query(func.args(1, " ()"), 1);
    query(func.args(1, 1), "");
    query(func.args(" (1.0, 1.00000000000000000001)", 1), "1.00000000000000000001");
    query(func.args("a", ""), "a");
    query(func.args("a", "a"), "");

    query(func.args(" (1, 2)", " ()"), "1\n2");
    query(func.args(" (1, 2)", " (1)"), 2);
    query(func.args(" (1, 2)", " (1, 2)"), "");
    query(func.args(" (1, 2)", " (1e0)"), 2);
    query(func.args(" (1, 2)", " (1.0)"), 2);
    query(func.args(" (1, 2)", " (1.1)"), "1\n2");
    query(func.args(" (1, 2)", " (3)"), "1\n2");
    query(func.args(" (1, 2)", " (3.1)"), "1\n2");

    query(func.args(" (1)", " (1 to 5)"), "");
    query(func.args(" (1e0)", " (1 to 5)"), "");
    query(func.args(" (1.0)", " (1 to 5)"), "");
    query(func.args(" (1.1)", " (1 to 5)"), "1.1");

    query(func.args(" (1 to 1000000)", " (1 to 1000000)"), "");
    query(func.args(" (1 to 1000000)", " (1 to 999999)"), 1000000);
    query(func.args(" (1 to 1000000)", " (2 to 1000000)"), 1);

    query(func.args(" (1 to 6) ! string()", " (1 to 6)"), "1\n2\n3\n4\n5\n6");
    query(func.args(" (5,4, 3, 2, 1, true#0)[not(. instance of fn(*))]", 1), "5\n4\n3\n2");

    check(func.args(" (1 to 6)", " ()"), "1\n2\n3\n4\n5\n6", empty(func), root(RangeSeq.class));
    check(func.args(" (1 to 6) ! string()", " ()"), "1\n2\n3\n4\n5\n6", empty(func));
    check(func.args(" (1 to 6) ! data(attribute _ { . })", " ()"), "1\n2\n3\n4\n5\n6",
        empty(func), exists(DATA));

    final String c = "http://www.w3.org/2005/xpath-functions/collation/html-ascii-case-insensitive";
    query(func.args("a", "A"), "a");
    query(func.args("a", "A", c), "");
    query(func.args("A", "a", c), "");
  }
}
