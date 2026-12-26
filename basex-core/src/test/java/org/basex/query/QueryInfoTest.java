package org.basex.query;

import static org.basex.core.Text.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.*;
import org.basex.api.client.*;
import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.core.cmd.Set;
import org.basex.io.out.*;
import org.basex.query.QueryInfo.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;

/**
 * This class tests the structured query information.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class QueryInfoTest extends SandboxTest {
  /** Enables the collection of query information. */
  @BeforeAll public static void start() {
    set(MainOptions.QUERYINFO, true);
  }

  /** Sections of a successful query. */
  @Test public void sections() {
    final XQuery query = new XQuery("1 + 2");
    execute(query);

    final SequencedMap<String, Section> map = query.sections().sections();
    assertEquals(Arrays.asList("timing", "result", "optimized-query", "compilation", "query"),
        new ArrayList<>(map.keySet()));
    assertEquals("3", value(map, "optimized-query"));
    assertEquals("1 + 2", value(map, "query"));

    // keys are lower case, and displayed with title case
    final Entry items = map.get("result").entries().getFirst();
    assertEquals("items", items.key());
    assertEquals("1", items.value());
    assertEquals(LI + "Items: 1", QueryInfo.lines(map.get("result")).get(0));
    assertEquals("Optimized Query", Strings.titleCase("optimized-query"));

    // one entry per phase, and the total time; the timing is the first section
    assertEquals(6, map.get("timing").entries().size());
    assertEquals(6, query.sections().times().size());
    assertEquals("total", map.get("timing").entries().getLast().key());
    assertEquals("parsing", map.firstEntry().getValue().entries().getFirst().key());
    assertNull(query.message());
  }

  /**
   * Printed bytes of queries that share an output stream.
   * @throws Exception exception
   */
  @Test public void bytes() throws Exception {
    final ArrayOutput out = new ArrayOutput();
    for(int r = 0; r < 3; r++) {
      final XQuery query = new XQuery("1");
      query.execute(context, out);
      assertTrue(query.sections().sections().get("result").entries().contains(
          new Entry("bytes", "1 B")));
      assertTrue(query.info().contains("Bytes: 1 B"), query.info());
    }
    try(LocalSession session = new LocalSession(context, out)) {
      for(int r = 0; r < 3; r++) {
        try(LocalQuery query = session.query("1")) {
          query.execute();
          assertTrue(query.info().contains("Bytes: 1 B"), query.info());
        }
      }
    }
    assertEquals("111111", out.toString());
  }

  /** Sections and message of a failing query. */
  @Test public void error() {
    final XQuery query = new XQuery("1 + 'x'");
    query.run(context);

    assertTrue(query.message().contains("XPTY0004"), query.message());
    assertTrue(query.sections().sections().containsKey("query"));
  }

  /** Parse error after a record declaration with an unresolved function reference. */
  @Test public void parseErrorRecord() {
    final XQuery query = new XQuery("declare record local:r(a := local:f()); "
        + "declare function local:f() { 1 }; if (1) { 2 } else 3");
    query.run(context);
    assertTrue(query.message().contains("XPST0003"), query.message());
  }

  /** Optimized query with an alias for a record type. */
  @Test public void recordAlias() {
    final XQuery query = new XQuery("declare type local:p as record(x); "
        + "{ 'x': 1 } instance of local:p");
    execute(query);
    final String optimized = value(query.sections().sections(), "optimized-query");
    assertTrue(optimized.contains("declare type local:p as record(x"), optimized);
  }

  /** Optimized query with initializing expressions of record fields. */
  @Test public void recordInits() {
    final XQuery query = new XQuery("declare record local:r(a := 1, %fixed b := 2); "
        + "local:r()");
    execute(query);
    final String optimized = value(query.sections().sections(), "optimized-query");
    assertTrue(optimized.contains("%fixed b := 2"), optimized);
    assertFalse(optimized.contains("declare variable"), optimized);
  }

  /** Functions that are only referenced by function items in maps are optimized. */
  @Test public void funcItemInMap() {
    execute(new CreateDB(NAME, "<x/>"));
    final XQuery query = new XQuery(
      "declare %basex:inline(0) function local:f($x) { db:get('" + NAME + "')[$x] }; "
      + "sort-by((1, 2)[random:double() < 2], { 'key': fn($x) { local:f($x) } })");
    execute(query);
    final String info = String.join("\n", QueryInfo.lines(query.sections().sections().
        get("optimization")));
    assertTrue(info.contains("db:get-pre"), info);
  }

  /** Subsequences of database nodes are output after the database was closed. */
  @Test public void closedDatabase() {
    final String docs = createDocs();
    for(final String input : new String[] { docs, "replicate(" + docs + ", 2)" }) {
      final XQuery query = new XQuery("count(subsequence(" + input + ", 2, 5)/x)");
      assertEquals("5", execute(query));
      final String optimized = value(query.sections().sections(), "optimized-query");
      assertTrue(optimized.contains("db:get-pre"), optimized);
    }
  }

  /**
   * Query plans with database nodes are created after the database was closed.
   * @throws Exception exception
   */
  @Test public void closedDatabasePlan() throws Exception {
    final String docs = createDocs();
    for(final String input : new String[] { docs, "subsequence(" + docs + ", 2, 5)",
        "subsequence(replicate(" + docs + ", 2), 2, 5)" }) {
      try(QueryProcessor qp = new QueryProcessor(input + "[random:integer(9) >= 0]", context)) {
        qp.optimize();
        qp.close();
        final String plan = qp.toXml().serialize().toString();
        assertTrue(plan.contains("<DBNode pre=\"2\" type=\"document-node()\" size=\"1\" " +
            "database=\"" + NAME + "\"/>"), plan);
      }
    }
  }

  /** Adding predicates to a path does not change the original path. */
  @Test public void pathPredicates() {
    final XQuery query = new XQuery("count(<a><b/></a>/b -> .[c])");
    execute(query);
    final String info = String.join("\n", QueryInfo.lines(query.sections().sections().
        get("compilation")));
    assertTrue(info.contains("merge: pipeline"), info);
    assertFalse(info.contains("/b[c]"), info);
  }

  /** Compile messages of cached queries are available if they are requested. */
  @Test public void cachedMessages() {
    try {
      for(final boolean info : new boolean[] { false, true, false }) {
        set(MainOptions.QUERYINFO, info);
        XQuery xq = null;
        // the third run is based on cached code
        for(int r = 0; r < 3; r++) {
          xq = new XQuery("1 + 2");
          execute(xq);
          for(final String key : new String[] { "compilation", "optimized-query", "query" }) {
            assertEquals(info, xq.sections().sections().containsKey(key), key);
          }
        }
        checkCached(xq, true);
      }
    } finally {
      set(MainOptions.QUERYINFO, true);
    }
  }

  /** Messages for flattened and internal expressions. */
  @Test public void internalExprs() {
    assumeUncached();
    final XQuery query = new XQuery("declare variable $n external := <a><b/><c/></a>; "
        + "declare variable $i external := random:integer(9); "
        + "declare variable $b external := random:integer(2) = 1; "
        + "($n/b | $n/c, $n/b/string(), $b or ($i = 1 or $i = 2))");
    execute(query);
    final String info = String.join("\n", QueryInfo.lines(query.sections().sections().
        get("compilation")));
    assertTrue(info.contains("flatten nested or: "), info);
    assertFalse(info.contains("instance of"), info);
    assertFalse(info.contains("true() or true()"), info);
  }

  /** Remarks on index accesses, which are independent of the query info. */
  @Test public void remarks() {
    // the statistics of an element are limited to 100 distinct values
    final StringBuilder sb = new StringBuilder();
    for(int v = 0; v < 200; v++) sb.append("<v>").append(v).append("</v>");
    execute(new CreateDB(NAME, "<x><y>a</y><y z='b'/>" + sb + "</x>"));
    try {
      for(final boolean info : new boolean[] { false, true }) {
        set(MainOptions.QUERYINFO, info);
        final String db = "db:get('" + NAME + "')";
        // the third run is based on cached code
        for(int r = 0; r < 3; r++) {
          remarks("(\n" + db + "//y[text() = 'a'],\n" + db + "//y\n  [@z = 'b'], 1)",
            "2: apply text index for \"a\"", "4: apply attribute index for \"b\"");
        }
        remarks(db + "//v[text() = 'c']", "1: no index results: descendant::v[text() = \"c\"]");
        // unknown database: no index access, unless it is enforced
        final String unknown = "for $n in ('" + NAME + "', '" + NAME + "')[random:double() < 2] " +
          "return\n(# db:enforceindex true #) { db:get($n)//y[text() = 'a'] }";
        remarks(unknown, "2: apply text index for \"a\"");
        final String reason = "2: no index access for (text() = \"a\"): " +
          "database is unknown at compile time";
        remarks(unknown.replace("true", "false"), info ? new String[] { reason } : new String[0]);
        // no index access
        remarks(db + "//y[text() >= 'a' and 1 = position()]");
        remarks("1 +");
      }
    } finally {
      set(MainOptions.QUERYINFO, true);
    }
  }

  /** Remarks on paths and steps without results. */
  @Test public void noResults() {
    execute(new CreateDB(NAME, "<r><p id='i'><name>N</name></p></r>"));
    final String db = "db:get('" + NAME + "')";
    remarks(db + "//nmae", "1: remove step without results: descendant::nmae");
    remarks(db + "\n/r/p\n/nmae/text()", "3: remove step without results: nmae");
    remarks(db + "//p[\nnmae = 'N']", "2: remove step without results: nmae");
    remarks(db + "//p/@di", "1: remove step without results: @di");
    remarks("for $p in " + db + "//p\nwhere $p/nmae = 'N'\nreturn $p",
      "2: remove step without results: nmae");
    remarks("declare default element namespace 'x';\n" + db + "//name",
      "2: remove step without results: descendant::Q{x}name");
    // impossible steps are independent of the data
    remarks("<a/>/text()/b", "1: remove step without results: text()");
    // existing names, unknown context
    remarks(db + "//name");
    remarks("declare %basex:inline(0) function local:f($p) { $p/nmae }; local:f(" + db + "//p)");
  }

  /** Remarks on conditions that are always true or false. */
  @Test public void conditions() {
    remarks("if(\n1 = 2) then 3 else 4", "2: condition is always false: (1 = 2)");
    remarks("declare function local:f($s as xs:string) { if(exists($s)) then 1 else 2 }; " +
      "local:f(string(random:double()))", "1: condition is always true: exists($s_0)");
    // a single message for paths without results
    remarks("if(<a/>/b) then 1 else 2", "1: remove step without results: b");
    // literals, global variables, function calls, unknown conditions
    remarks("if(true()) then 1 else 2");
    remarks("if(()) then 1 else 2");
    remarks("declare variable $debug := false(); if($debug) then 1 else 2");
    remarks("declare function local:f() { false() }; if(local:f()) then 1 else 2");
    remarks("if(random:double() < 2) then 1 else 2");
    // bound context value
    final XQuery query = new XQuery("if(. = 5) then 1 else 2");
    query.bind(null, Itr.get(5));
    assertEquals("1", execute(query));
    assertEquals(0, query.remarks().size());
  }

  /** Reasons for missing index access. */
  @Test public void noIndex() {
    final StringBuilder sb = new StringBuilder("<r n='1'>");
    for(int i = 0; i < 200; i++) {
      sb.append("<p id='i" + i + "' k='k" + i + "' class='a b" + i + "'><name>N" + i +
        "</name><note>x<b>y" + i + "</b></note><v>" + i + "</v><w>" + i % 5 + "</w></p>");
    }
    final String input = sb.append("</r>").toString();
    set(MainOptions.ATTRINCLUDE, "id,class");
    try {
      execute(new CreateDB(NAME, input));
      final String p = "db:get('" + NAME + "')//p";
      final String text = "1: apply text index for ";

      noIndex(p + "[@k = 'k1']", "(@k = \"k1\"): name is not included in attribute index");
      noIndex(p + "[contains-token(@class, 'b1')]",
        "contains-token(@class, \"b1\"): token index does not exist");
      noIndex(p + "[note = 'xy1']", "(note = \"xy1\"): elements may have child elements");
      remarks(p + "[note/b = 'y1']", text + "\"y1\"");
      noIndex(p + "[* = 'N1']", "(* = \"N1\"): elements are addressed by a wildcard");
      remarks(p + "[*/text() = 'N1']", text + "\"N1\"");
      noIndex(p + "[v = 1]", "(v = 1): too many distinct integers (see MAXCATS)");
      remarks(p + "[v = '1']", text + "\"1\"");
      remarks(p + "[w = 1]", text + "1");
      noIndex(p + "[name = 1]", "(name = 1): value is no string");
      noIndex(p + "[name = '']", "(name = \"\"): empty strings are not indexed");
      noIndex(p + "[name eq 'N1']",
        "(name eq \"N1\"): value comparison with possibly multiple items");
      noIndex(p + "[name = 'N1' or @k = 'k1']",
        "((name = \"N1\") or (@k = \"k1\")): name is not included in attribute index");
      noIndex(p + "[name = 'N1'][1]", "(name = \"N1\"): step has positional predicates");
      remarks("(" + p + "[name = 'N1'])[1]", text + "\"N1\"");
      noIndex("declare default collation 'http://www.w3.org/2005/xpath-functions/collation/" +
        "html-ascii-case-insensitive'; " + p + "[name = 'N1']",
        "(name = \"N1\"): collation is not supported");
      noIndex(p + "[name/text() contains text 'x']",
        "(name/text() contains text \"x\" ): fulltext index does not exist");

      noIndex(p + "[contains-token(name, 'N1')]",
        "contains-token(name, \"N1\"): token index does not support these nodes");
      noIndex(p + "[name = random:uuid()]",
        "(name = random:uuid()): value depends on context or is nondeterministic");

      // the number of compared nodes is relevant, not the number of addressed ones
      noIndex("db:get('" + NAME + "')/r[p/@k = 'k1']",
        "(p/@k = \"k1\"): name is not included in attribute index");
      // function items
      noIndex("sort-by((1, 2)[random:double() < 2], { 'key': fn($n) { " + p +
        "[@k = string($n)] } })",
        "(@k = string($n_0)): name is not included in attribute index");

      // comparisons outside predicates
      final String cmp = "no index access for (db:get-pre(\"" + NAME + "\", 0)/r/p/@k = \"k1\"): " +
        "name is not included in attribute index";
      remarks(p + "/@k = 'k1'", "1: " + cmp);
      remarks("if(\n" + p + "[@k = 'k1']) then 1 else 2", "2: " + cmp);
      remarks(p + "/name = 'N1'", text + "\"N1\"");
      remarks(p + "/@k != 'k1'");
      // values of global variables and the context value are computed at compile time
      noIndex("declare variable $v := " + p + "[@k = 'k1']; $v",
        "(@k = \"k1\"): name is not included in attribute index");
      execute(new Close());
      noIndex("declare context item := " + p + "[@k = 'k1']; @id",
        "(@k = \"k1\"): name is not included in attribute index");
      // variables and functions that are not used
      remarks("declare variable $v := " + p + "[@k = 'k1']; 1");
      remarks("declare function local:f() { " + p + "[@k = 'k1'] }; 1");

      // predicates are moved from the path to a filter
      final String func = "declare %basex:inline(0) function local:f($x) { " + p +
        "[name = $x] }; local:f((<a>N1</a>, 1)[random:double() < 2])";
      noIndex(func, "(name = $x_0): value may not be a string");
      remarks(func.replace(", 1", ""), text + "$x_0");

      // unsupported expressions, few nodes, main-memory and other documents, disabled info
      remarks(p + "[lower-case(name) = 'n1']");
      remarks(p + "[name != 'N1']");
      remarks(p + "[v > 5]");
      remarks(p + "[1][name = 'N1']");
      remarks("db:get('" + NAME + "')/r[@n = '1']");
      remarks("document { <a><b>c</b></a> }//a[b = 'c']");
      remarks("parse-xml(string(<a><b>c</b></a>))//a[b = 'c']");
      set(MainOptions.QUERYINFO, false);
      remarks(p + "[@k = 'k1']");
      set(MainOptions.QUERYINFO, true);

      // the query info contains the reasons
      final XQuery query = new XQuery(p + "[@k = 'k1']");
      execute(query);
      assertTrue(query.info().contains("no index access for (@k = \"k1\")"), query.info());

      // outdated statistics
      execute(new XQuery("rename node (db:get('" + NAME + "')//w)[1] as 'z'"));
      noIndex(p + "[name = 'N1']",
        "(name = \"N1\"): database is outdated and needs to be optimized");

      set(MainOptions.TEXTINDEX, false);
      set(MainOptions.FTINDEX, true);
      set(MainOptions.MAXLEN, 3);
      execute(new CreateDB(NAME, input));
      noIndex(p + "[name = 'N1']", "(name = \"N1\"): text index does not exist");
      noIndex(p + "[@id = 'i100']", "(@id = \"i100\"): string is too long");
      noIndex(p + "[name/text() contains text 'N1' using stemming]",
        "(name/text() contains text \"N1\" using stemming using language \"English\"): " +
        "match options differ from those of the index");
      noIndex(p + "[name/text() contains text 'N1'][1]",
        "(name/text() contains text \"N1\" ): step has positional predicates");
      // the index is not used without positional predicate either
      remarks(p + "[name/text() contains text '.*1' using wildcards][1]");
      remarks(p + "[name/text() contains text ftnot 'N1']");
      set(MainOptions.FTINDEX, false);
      execute(new CreateDB(NAME, input));
      remarks(p + "[name/text() contains text ftnot 'N1']");
    } finally {
      set(MainOptions.MAXLEN, 96);
      set(MainOptions.FTINDEX, false);
      set(MainOptions.QUERYINFO, true);
      set(MainOptions.TEXTINDEX, true);
      set(MainOptions.ATTRINCLUDE, "");
    }
  }

  /**
   * Checks the reason for missing index access.
   * @param query query
   * @param reason predicate and reason
   */
  private static void noIndex(final String query, final String reason) {
    remarks(query, "1: no index access for " + reason);
  }

  /**
   * Compares the remarks of a query with the expected ones.
   * @param query query
   * @param expected line numbers and messages without times
   */
  private static void remarks(final String query, final String... expected) {
    final XQuery xq = new XQuery(query);
    xq.run(context);
    final StringList list = new StringList();
    for(final Remark remark : xq.remarks()) {
      list.add(remark.info().line() + ": " + remark.message().replaceAll(", [^\"]*$", ""));
    }
    assertArrayEquals(expected, list.finish(), query);
  }

  /**
   * Profiled function calls.
   * @throws QueryException query exception
   */
  @Test public void profile() throws QueryException {
    // functions are inlined by default
    inline(true);
    set(MainOptions.PROFILE, true);
    try {
      final String f = "declare function local:f($n) { $n + 1 };\n";
      // repeated runs are not based on cached code
      for(int r = 0; r < 3; r++) {
        remarks(f + "declare function local:g() { 1 };\n(1 to 3) ! local:f(.)",
          "1: 3 calls", "2: Not called");
      }
      remarks(f.replace("function", "%basex:inline function") + "local:f(1)", "1: 1 call");
      remarks(f + "for-each(1 to 3, local:f#1)", "1: 3 calls");
      remarks(f + "xquery:eval(local:f#1, [ 1 ])", "1: 1 call");
      remarks(f + "xquery:fork-join(for $i in 1 to 3 return fn() { local:f($i) })", "1: 3 calls");
      remarks("declare %basex:memo function local:f($n) { $n + 1 };\n" +
        "for $i in 1 to 3 return local:f(<a>1</a>)", "1: 3 calls");
      // recursive functions, tail calls
      remarks("declare function local:f($n) {\n" +
        "  if($n < 2) then $n else local:f($n - 1) + local:f($n - 2)\n};\nlocal:f(<a>5</a>)",
        "1: 15 calls");
      remarks("declare function local:f($n) { if($n = 0) then 'X' else local:g($n - 1) };\n" +
        "declare function local:g($n) { if($n = 0) then 'Y' else local:f($n - 1) };\n" +
        "local:f(xs:integer(<a>19999</a>))", "1: 10,000 calls", "2: 10,000 calls");
      // a recursion that is rewritten to a loop is a single call
      remarks("declare function local:f($n) { if($n = 0) then 'X' else local:f($n - 1) };\n" +
        "local:f(xs:integer(<a>9</a>))", "1: 1 call");
      // calls of failing queries
      remarks(f + "declare function local:g() { error() };\nlocal:f(<a>1</a>), local:g()",
        "1: 1 call", "2: 1 call");
      // implicit constructor functions are ignored
      remarks("declare record local:r(a);\n1");
      remarks("declare record local:r(a);\nlocal:r(1)");
      // functions of a loaded module
      remarks("load-xquery-module('lib', { 'content': \"\n\n" +
        "module namespace lib = 'lib'; declare function lib:f() { 1 };\" })?variables",
        "3: Not called");
      // the remarks of the optimizer do not include functions
      try(QueryContext qc = new QueryContext(context)) {
        qc.parse(f + "1", null);
        qc.compile();
        assertEquals(0, qc.info.remarks().size());
      }

      // time of called functions, which may be called by nested queries
      for(final String call : new String[] { "local:g()", "xquery:eval(local:g#0)" }) {
        final XQuery xq = new XQuery("declare function local:g() { prof:sleep(20) };\n" +
          "declare function local:f($n) {\n  " + call +
          ", if($n) then (local:f($n - 1), 1) else ()\n};\nlocal:f(2)");
        xq.run(context);
        final ArrayList<Remark> list = xq.remarks();
        // no functions are called: total time and time of the function itself are identical
        final String same = ".*, (.*) \\(self: \\1\\)";
        assertTrue(list.get(0).message().matches(same), list.get(0).message());
        assertFalse(list.get(1).message().matches(same), list.get(1).message());
      }
    } finally {
      set(MainOptions.PROFILE, false);
      inline(false);
    }
    // local option
    final String query = "declare function local:f() { 1 };\nlocal:f()";
    remarks(query);
    for(int r = 0; r < 3; r++) {
      remarks("declare option db:profile 'true'; declare function local:g() { 1 };\n" + query,
        "1: Not called", "2: 1 call");
    }
  }

  /** Section with profiled function calls. */
  @Test public void profiling() {
    final String query = "declare namespace p = 'URI';\n" +
      "declare function local:unused() { 1 };\n" +
      "declare function p:fast($n) { $n };\n" +
      "declare function local:slow($n) { prof:sleep(20), p:fast($n) };\n" +
      "(1 to 2) ! (p:fast(.), local:slow(.))";
    XQuery xq = new XQuery(query);
    execute(xq);
    assertNull(xq.sections().sections().get("profiling"));

    set(MainOptions.PROFILE, true);
    try {
      xq = new XQuery(query);
      execute(xq);
      final String info = xq.info();
      // expensive functions first, no functions without calls
      final String lines = String.join("\n", QueryInfo.lines(xq.sections().sections().
        get("profiling"))).replaceAll(", .*", "");
      assertEquals(LI + "local:slow#1: 2 calls\n" + LI + "p:fast#1: 4 calls", lines);
      assertTrue(info.contains(NL + "Profiling:" + NL + LI + "local:slow#1: 2 calls"), info);
    } finally {
      set(MainOptions.PROFILE, false);
    }
  }

  /** Comments are removed from the query, but not from strings and constructors. */
  @Test public void comments() {
    for(final String query : new String[] { "\"(: a :)\", 1", "'x (: y'", "`(: { 1 } :)`",
        "``[(: `{ 1 }`]``", "<a b=\"(: { 1 } :)\" c='d'>(: x :)</a>", "<!--(: x :)-->",
        "<?a (: x :)?>", "<a><![CDATA[(:]]></a>", "(# a:b (: x :) #) { 1 }", "Q{(:}a" }) {
      assertEquals(query, QueryInfo.removeComments(query, Integer.MAX_VALUE));
    }
    final String[][] queries = {
      { "(: a :) 1(: b (: c :) :)+\n 2 (: d :)", "1 + 2" },
      { "<a>{ (: x :) '(:' }</a>", "<a>{ '(:' }</a>" },
      { "1 + (: a :)", "1 +" }, { "1 (: a", "1" }, { "(: a :)", "" }, { "", "" },
      { "module namespace a = '(:'; (: a :) declare variable $a:a := 1;",
        "module namespace a = '(:'; declare variable $a:a := 1;" }
    };
    for(final String[] query : queries) {
      assertEquals(query[1], QueryInfo.removeComments(query[0], Integer.MAX_VALUE));
    }
    assertEquals("1 + 2", QueryInfo.removeComments("1 + 2", 5));
    assertEquals("1 +" + DOTS, QueryInfo.removeComments("1 + 2", 3));
  }

  /** The query plan is only included if it was requested. */
  @Test public void plan() {
    final XQuery query = new XQuery("1");
    execute(query);
    assertFalse(query.sections().sections().containsKey("plan"));

    set(MainOptions.XMLPLAN, true);
    try {
      final XQuery xml = new XQuery("1");
      execute(xml);
      assertTrue(value(xml.sections().sections(), "plan").startsWith("<QueryPlan"));
    } finally {
      set(MainOptions.XMLPLAN, false);
    }
  }

  /** The query plan is generated at the requested stage. */
  @Test public void planStage() {
    final String query = "declare context value := 1; . + 2";
    try {
      set(MainOptions.XMLPLAN, "parsed");
      assertTrue(plan(query).contains("<ContextValue"));
      set(MainOptions.XMLPLAN, "compiled");
      assertTrue(plan(query).contains("<ContextValue"));
      set(MainOptions.XMLPLAN, "optimized");
      assertFalse(plan(query).contains("<ContextValue"));
      assertTrue(plan("1 + 2").contains(">3<"));
      set(MainOptions.XMLPLAN, "parsed");
      assertTrue(plan("1 + 2").contains("<Arith"));
      set(MainOptions.XMLPLAN, "compiled");
      assertTrue(plan("1 + 2").contains(">3<"));
      assertFalse(new Set(MainOptions.XMLPLAN, "foo").run(context));
      assertFalse(new Set(MainOptions.XMLPLAN, "parsed; XQUERY 1").run(context));
      assertEquals("compiled", context.options.get(MainOptions.XMLPLAN));
    } finally {
      set(MainOptions.XMLPLAN, false);
    }
  }

  /** Templates are compiled with the current options. */
  @Test public void cachedPlans() {
    final String query = "declare function local:f($i) { $i + 1 }; local:f(random:integer(1))";
    try {
      set(MainOptions.XMLPLAN, "optimized");
      for(int r = 0; r < 3; r++) {
        inline(false);
        assertTrue(plan(query).contains("<StaticFuncCall"));
        inline(true);
        assertFalse(plan(query).contains("<StaticFuncCall"));
      }
    } finally {
      set(MainOptions.XMLPLAN, false);
    }
  }

  /**
   * Creates a database with ten documents that is not opened.
   * @return query that returns the documents
   */
  private static String createDocs() {
    execute(new Close());
    query("db:create('" + NAME + "', (1 to 10) ! <x/>, (1 to 10) ! (. || '.xml'))");
    return "db:get('" + NAME + "')";
  }

  /**
   * Returns the query plan section of a query.
   * @param query query
   * @return plan
   */
  private static String plan(final String query) {
    final XQuery xq = new XQuery(query);
    execute(xq);
    return value(xq.sections().sections(), "plan");
  }

  /**
   * Returns the text of a section.
   * @param map sections
   * @param key key of the section
   * @return text
   */
  private static String value(final Map<String, Section> map, final String key) {
    final Section section = map.get(key);
    assertTrue(section.text(), key);
    return section.entries().getFirst().value();
  }
}
