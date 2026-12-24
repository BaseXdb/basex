package org.basex.query.ast;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;

/**
 * Checks the optimization of code that depends on the dynamic context (see {@link Flag#DYN}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DynamicContextTest extends SandboxTest {
  /** Binds the database name to a variable that is unknown at compile time. */
  private static final String DB = "let $n := " + wrap(NAME) + " return ";

  /** Creates the test database. */
  @BeforeAll public static void createDB() {
    set(MainOptions.FTINDEX, true);
    execute(new CreateDB(NAME, "<a><b>1</b><b>2</b></a>"));
    set(MainOptions.FTINDEX, false);
  }

  /**
   * Calls are only evaluated once the databases are locked.
   * @throws Exception exception
   */
  @Test public void stages() throws Exception {
    for(final String query : new String[] { _DB_GET.args(NAME), CURRENT_DATE.args(),
        CURRENT_DATETIME.args(), CURRENT_TIME.args(), IMPLICIT_TIMEZONE.args() }) {
      try(QueryProcessor qp = new QueryProcessor(query, context)) {
        qp.compile();
        assertFalse(qp.qc.code.main.expr instanceof Value, query);
        qp.optimize();
        assertTrue(qp.qc.code.main.expr instanceof Value, query);
      }
    }
  }

  /** Identical calls are merged. */
  @Test public void merge() {
    check(DB + "count(db:get($n)/* | db:get($n)/a)", 1, empty(Union.class), count(_DB_GET, 1));
    check(DB + "count(db:get($n) intersect db:get($n))", 1, empty(Intersect.class));
    check(DB + "count(db:get($n) except db:get($n))", 0, empty(Except.class));
    check(DB + "string(db:get($n)) = string(db:get($n))", true, empty(_DB_GET));
    check(DB + "count(db:text($n, '1') | db:text($n, '1'))", 1, empty(Union.class));
    check(DB + "count(ft:search($n, '1') | ft:search($n, '1'))", 1, empty(Union.class));
    check(DB + "string(db:property($n, 'size')) = string(db:property($n, 'size'))", true,
        empty(_DB_PROPERTY));
  }

  /** Calls are evaluated once. */
  @Test public void replicate() {
    check(DB + "for $i in 1 to 3 return count(db:get($n)//b)", "2\n2\n2",
        exists(REPLICATE), empty(Bln.class));
    check(DB + "for $i in (1 to 3)[. > 1] let $d := db:get($n) return $d//b[. = $i]", "<b>2</b>",
        "//Let << //For");
    for(final String call : new String[] { "db:exists($n)", "exists(db:list($n))",
        "not(user:exists($n))", "user:list() = 'admin'", "ft:contains($n, $n)",
        "random-number-generator()?number < 1",
        "random-number-generator($n)?number < 1" }) {
      check(DB + "for $i in 1 to 3 return " + call, "true\ntrue\ntrue",
          exists(REPLICATE), empty(Bln.class));
    }
  }

  /** Unused calls are discarded. */
  @Test public void unused() {
    for(final Function func : new Function[] { _DB_GET, DOC, DOC_AVAILABLE, COLLECTION,
        URI_COLLECTION, _DB_BACKUPS, _DB_INFO, _DB_LIST, _DB_LIST_DETAILS, _DB_PROPERTY_MAP,
        _FT_TOKENS, _INDEX_ATTRIBUTE_NAMES, _INDEX_ATTRIBUTES, _INDEX_ELEMENT_NAMES, _INDEX_FACETS,
        _INDEX_TEXTS, _INDEX_TOKENS, _USER_EXISTS, _USER_LIST_DETAILS }) {
      check("let $d := " + func.args(wrap("unknown")) + " return 1", 1, root(Itr.class));
    }
    for(final Function func : new Function[] { _DB_ATTRIBUTE, _DB_CONTENT_TYPE, _DB_DIR,
        _DB_PROPERTY, _DB_TEXT, _DB_TOKEN, _DB_TYPE, _FT_SEARCH }) {
      check("let $d := " + func.args(wrap("unknown"), "x") + " return 1", 1, root(Itr.class));
    }
  }

  /** Existence checks guard the access to databases. */
  @Test public void guards() {
    final String unknown = "let $n := " + wrap("unknown") + " ";
    query(unknown + "for $i in 1 to 2 where db:exists($n) let $d := db:get($n) return $d", "");
    query(unknown + "let $d := db:get($n) where db:exists($n) return $d", "");
    query(unknown + "return if(db:exists($n)) then db:get($n) else 0", 0);
    query("for $n in ('unknown', '" + NAME + "') where db:exists($n) return count(db:get($n))", 1);
  }

  /** Nodes with information on databases and users are constructed by each call. */
  @Test public void infoNodes() {
    query(_DB_CREATE_BACKUP.args(NAME));
    for(final String call : new String[] { "db:info($n)", "db:list-details($n)[1]",
        "db:dir($n, '')[1]", "db:backups($n)", "index:facets($n)", "index:texts($n, '1')",
        "ft:tokens($n, '1')", "user:list-details('admin')" }) {
      query(DB + "count((for $i in 1 to 3 return " + call + ")/self::node())", 3);
      query(DB + "count(" + call + " | " + call + ")", 2);
    }
    query(_DB_DROP_BACKUP.args(NAME));
  }

  /** The inspected context may be extended by the query. */
  @Test public void inspectedContext() {
    final IOFile file = new IOFile(sandbox(), "module.xqm");
    write(file, "module namespace m = 'm'; declare function m:f() { 1 };");
    query("let $c := inspect:context() let $f := inspect:functions('" + file.path() + "') " +
        "return (count($c/function), count($f), count(inspect:context()/function))", "0\n1\n1");
  }

  /** Global variables are not evaluated eagerly, even if the call is hidden in a function item. */
  @Test public void globals() {
    final String get = "{ db:get($i || 'unknown') }", iff = "if(" + wrap("") + " = 'x') { $x }";
    query("declare variable $x := db:get(string(" + wrap("unknown") + ")); " + iff, "");
    query("declare variable $x := map:build((1, 2), value := fn($i) " + get + "); " + iff, "");
    query("declare variable $x := %basex:inline(0) fn($i) " + get + "(1); " + iff, "");
    query("declare variable $x := ((1 to 9) ! %basex:inline(0) fn($i) " + get + ")(1); " + iff, "");
  }

  /** Results of a function are cached. */
  @Test public void memo() {
    query("declare %basex:memo function local:f($n) as xs:integer { " +
        "count(db:get($n)//b) }; " + DB + "local:f($n) + local:f($n)", 4);
  }

  /** Nodes of stored values are constructed by each call. */
  @Test public void storedNodes() {
    query(_DB_PUT_VALUE.args(NAME, " <v/>", "v"));
    query(DB + "count((db:get-value($n, 'v'), db:get-value($n, 'v'))/self::node())", 2);
    query(DB + "count((for $i in 1 to 2 return db:get-value($n, 'v'))/self::node())", 2);
  }

  /** Jobs return their own time, no matter if the function is bound to a variable. */
  @Test public void jobs() {
    final String time = "let $t := current-dateTime() let $f := fn() { current-dateTime() } ";
    query(time + "return (" + _PROF_SLEEP.args(10) + ", " + _JOB_EXECUTE.args(" $f") + " = $t)",
        false);
  }

  /** Documents and collections are stable. */
  @Test public void documents() {
    final IOFile file = new IOFile(sandbox(), "doc.xml");
    write(file, "<a><b/></a>");
    final String path = "let $p := " + wrap(file.path()) + " return ";
    check(path + "count(doc($p)/* | doc($p)/a)", 1, empty(Union.class), count(DOC, 1));
    check(path + "for $i in 1 to 3 return count(collection($p))", "1\n1\n1",
        exists(REPLICATE), empty(Bln.class));
    check(path + "for $i in 1 to 3 return count(doc($p, { 'stable': true() })//b)", "1\n1\n1",
        exists(REPLICATE), empty(Bln.class));
    // guarded calls are not moved
    query(path + "for $i in (1 to 3)[. > 1] where file:exists($p || 'x') " +
        "let $d := doc($p || 'x') return ($i, $d/a, $d//b)", "");
  }

  /** Unstable documents are opened by each call, in the specified order. */
  @Test public void unstable() {
    final IOFile file = new IOFile(sandbox(), "doc.xml");
    final String path = "let $p := " + wrap(file.path()) + " ";
    for(final String doc : new String[] { "doc($p, { 'stable': false() })", "fetch:doc($p)",
        "doc($p, { 'stable': " + wrap("false") + " = 'true' })",
        "collection($p, { 'stable': false() })" }) {
      query(path + "for $i in (1 to 2)[. > 0] let $w := file:write($p, element { 'a' || $i } {}) " +
          "let $d := " + doc + " return name($d/*)", "a1\na2");
      query(path + "let $d := " + doc + " let $r := file:delete($p) return name($d/*)", "a2");
      error("let $p := " + wrap("unknown.xml") + " let $d := " + doc + " return 1", WHICHRES_X,
          RESWHICH_X);
    }
  }
}
