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

  /** Resets the options. */
  @AfterAll public static void stop() {
    set(MainOptions.QUERYINFO, false);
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
        remarks(unknown.replace("true", "false"));
        // no index access
        remarks(db + "//y[text() >= 'a' and 1 = position()]");
        remarks("1 +");
      }
    } finally {
      set(MainOptions.QUERYINFO, true);
    }
  }

  /**
   * Compares the remarks of a query with the expected ones.
   * @param query query
   * @param expected line numbers and messages
   */
  private static void remarks(final String query, final String... expected) {
    final XQuery xq = new XQuery(query);
    xq.run(context);
    final StringList list = new StringList();
    for(final Remark remark : xq.remarks()) {
      list.add(remark.info().line() + ": " + remark.message());
    }
    assertArrayEquals(expected, list.finish(), query);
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
