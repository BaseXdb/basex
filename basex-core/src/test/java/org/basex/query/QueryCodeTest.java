package org.basex.query;

import static org.basex.query.QueryError.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.*;

import javax.xml.transform.*;
import javax.xml.transform.sax.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.core.jobs.*;
import org.basex.core.users.*;
import org.basex.io.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.func.fn.*;
import org.basex.query.util.*;
import org.basex.query.util.format.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.util.*;
import org.basex.util.options.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;
import org.w3c.dom.ls.*;
import org.xml.sax.*;

/**
 * Tests for copying compiled code into queries.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class QueryCodeTest extends SandboxTest {
  /** Query with declarations that are copied. */
  private static final String QUERY =
      "declare variable $n as xs:integer external;"
      + "declare variable $base := $n * 10;"
      + "declare variable $const := 10;"
      + "declare record point(x as xs:integer, y as xs:integer := $const) where ?x >= 0;"
      + "declare function f($p as point) { $p?x + $p?y };"
      + "declare function g($i) { if($i = 0) then 0 else $i + g($i - 1) };"
      + "declare function h($i) { $i * $n };"
      + "declare record fixed(%fixed z := g(4));"
      + "$base + f(point($n)) + g($n) + "
      + "sum(for $i in 1 to $n return f({ 'x': $i })) + h(5) + fixed()?z";
  /** Number of distinct bindings. */
  private static final int BINDINGS = 20;
  /** Number of parallel queries. */
  private static final int THREADS = 8;
  /** Number of runs per thread. */
  private static final int RUNS = 50;

  /**
   * Instantiates a template in parallel queries with different bindings.
   * @throws Exception exception
   */
  @Test @Timeout(60) public void parallel() throws Exception {
    final String[] expected = new String[BINDINGS];
    for(int b = 0; b < BINDINGS; b++) expected[b] = eval(null, b);

    try(QueryTemplate template = template(QUERY, context)) {
      final AtomicInteger counter = new AtomicInteger();
      parallel(THREADS, () -> {
        for(int r = 0; r < RUNS; r++) {
          final int b = counter.getAndIncrement() % BINDINGS;
          assertEquals(expected[b], eval(template, b));
        }
        return null;
      });
    }
  }

  /** Options and the user cannot be read while templates are compiled. */
  @Test public void guards() {
    try(QueryContext qc = new QueryContext(context)) {
      qc.generic = true;
      for(final Option<?> option : MainOptions.COMPILING) qc.option(option);
      assertThrows(CompileContext.Deferred.class, () -> qc.option(MainOptions.COPYNODE));
      assertThrows(CompileContext.Deferred.class, qc::options);
      assertThrows(CompileContext.Deferred.class, qc::user);
      qc.generic = false;
      assertEquals(true, qc.option(MainOptions.COPYNODE));
      assertSame(context.user(), qc.user());
    }
  }

  /** Parameter types are not refined if functions are called by separately compiled code. */
  @Test public void separateCalls() {
    final String g = "declare %basex:inline(0) function local:g";
    final String type = g + "($a) { $a instance of xs:integer };";
    final String cast = g + "($a as xs:string) { $a };";
    for(final String[] test : new String[][] {
      // default values
      { cast + "declare %basex:inline(0) function local:f($x := local:g(<a>1</a>)) { $x }; "
        + "local:f(), local:f#0()", "1\n1" },
      // default values of inlined functions
      { type + "declare function local:f($x := local:g('x')) { $x }; local:g(1), local:f()",
        "true\nfalse" },
      { type + "declare function local:f($x := local:g('x')) { $x }; "
        + "declare function local:h($x := local:f()) { $x }; local:g(1), local:h()",
        "true\nfalse" },
      { type + "declare function local:f($x := local:g('x')) { $x }; "
        + "declare %basex:inline(0) function local:h() { local:f() }; local:g(1), local:h()",
        "true\nfalse" },
      // context value
      { type + "declare context item := local:g('x'); ., local:g(1)", "false\ntrue" },
      { cast + "declare context item := local:g(<a>1</a>); ., local:g('x')", "1\nx" },
      { type + "declare variable $local:v := local:g('x'); declare context item := $local:v; "
        + "., local:g(1)", "false\ntrue" },
      { type + "declare context item := local:g#1; local:g(1), .('x')", "true\nfalse" },
      { type + "declare context item := { 'f': local:g#1 }; local:g(1), ?f('x')", "true\nfalse" },
      // record fields
      { type + "declare record local:r(x := local:g('x')); local:g(1), local:r()?x",
        "true\nfalse" }
    }) {
      query(Function._XQUERY_EVAL.args(test[0]), test[1]);
    }
  }

  /** Errors of variables are raised by all queries, unless an external variable is unused. */
  @Test public void errors() {
    final String var = "declare variable $v as xs:integer := 'x'; ";
    for(final String query : new String[] { var + "count($v)", var + "if(false()) then $v else 1",
        var + "declare function local:f($a := $v) { 1 }; local:f()",
        // values of external variables are evaluated before the query
        "declare variable $x as xs:integer external := string-join((1 to 2) ! 'a'); "
          + "try { $x } catch * { 'caught' }" }) {
      for(int r = 0; r < 3; r++) {
        error(Function._XQUERY_EVAL.args(query), QueryError.INVTYPE_X);
      }
    }
    for(int r = 0; r < 3; r++) {
      query(Function._XQUERY_EVAL.args(
          "declare variable $x as xs:integer external := 'a'; 1"), 1);
    }
  }

  /** Errors of invalid dates are preserved in templates. */
  @Test public void invalidDate() {
    for(int r = 0; r < 3; r++) error("count(xs:date('a'))", DATEFORMAT_X_X_X);
  }

  /** Templates are renewed if the implicit timezone changes. */
  @Test public void timezone() {
    final String query = "xs:dateTime('2026-01-01T00:00:00') = xs:dateTime('2026-01-01T00:00:00Z')";
    final String distinct = "count(distinct-values((xs:dateTime('2026-01-01T00:00:00'), "
        + "xs:dateTime('2026-01-01T00:00:00Z'))))";
    final TimeZone tz = TimeZone.getDefault();
    try {
      for(int r = 0; r < 2; r++) {
        TimeZone.setDefault(TimeZone.getTimeZone("GMT"));
        query(query, true);
        query(distinct, 1);
        TimeZone.setDefault(TimeZone.getTimeZone("GMT+05:00"));
        query(query, false);
        query(distinct, 2);
      }
    } finally {
      TimeZone.setDefault(tz);
    }
  }

  /**
   * Templates do not adopt types and sizes of default values or previously bound values.
   * @throws Exception exception
   */
  @Test public void rebinding() throws Exception {
    final String var = "declare variable $x external := 1; ";
    final String func = var + "declare %basex:inline(0) function local:f";
    final Value[] values = { Itr.get(1), Str.get("a"), RangeSeq.get(1, 2, true) };
    for(final String[] test : new String[][] {
      { var + "declare variable $c := count($x); if($c = 1) then 'one' else 'many'",
        "one", "one", "many" },
      { func + "($a) { typeswitch($a) case xs:integer return 'i' case xs:string return 's' "
        + "default return 'd' }; local:f($x)", "i", "s", "d" },
      { func + "($a := $x) { count($a[. instance of xs:integer]) }; local:f()", "1", "0", "2" },
      { func + "() { string-join(for $i in $x order by $i descending return $i) }; local:f()",
        "1", "a", "21" },
      { func + "() { try { sum($x ! xs:integer(.)) } catch * { 'error' } }; local:f()",
        "1", "error", "3" },
      { var + "$x instance of xs:integer", "true", "false", "false" },
      { func + "() { $x instance of xs:integer }; local:f()", "true", "false", "false" },
      { var + "declare function local:g() { $x }; "
        + "declare function local:f($a := local:g()) { $a }; string-join(local:f())",
        "1", "a", "12" },
      { "declare variable $x external; declare %basex:inline function local:f($a := $x) { $a }; "
        + "string-join(local:f())", "1", "a", "12" }
    }) {
      for(int r = 0; r < 3; r++) {
        for(int v = 0; v < values.length; v++) {
          try(QueryProcessor qp = new QueryProcessor(test[0], context)) {
            qp.variable("x", values[v]);
            assertEquals(test[v + 1], qp.value().serialize().toString(), test[0]);
          }
        }
      }
    }
  }

  /**
   * Parallel requests of a query do not wait for its template, and do not create another one.
   * @throws Exception exception
   */
  @Test public void pendingTemplate() throws Exception {
    final String query = "import module namespace m = 'm' at 'm.xqm'; m:f()";
    final UriResolver resolver = new UriResolver() {
      @Override
      public IO resolve(final String path, final String uri, final Uri base)
          throws QueryException {
        // the module is imported while the template is created
        assertNull(cached(query, 1, this));
        return new IOContent("module namespace m = 'm'; declare function m:f() { 1 };", path);
      }
    };
    final QueryTemplate template = cached(query, 2, resolver);
    assertNotNull(template);
    assertSame(template, cached(query, 1, resolver));
  }

  /**
   * Outdated templates are closed, even if the changed module cannot be parsed.
   * @throws Exception exception
   */
  @Test public void outdatedTemplate() throws Exception {
    final IOFile file = new IOFile(sandbox(), "outdated.xqm");
    write(file, "module namespace m = 'm'; declare function m:f() { 1 };");
    assertTrue(file.file().setLastModified(1000000));
    final String query = "import module namespace m = 'm' at '" + file.path() + "'; m:f()";
    final QueryTemplate template = cached(query, 2);
    assertNotNull(template);
    write(file, "module namespace m = 'm'; (");
    assertThrows(QueryException.class, () -> cached(query, 1));
    try(QueryContext qc = new QueryContext(context)) {
      assertFalse(template.copyTo(qc));
    }
  }

  /**
   * Templates are renewed if a module was replaced by an older file after it had been read.
   * @throws Exception exception
   */
  @Test public void replacedModule() throws Exception {
    assumeUncached();
    final IOFile file = new IOFile(sandbox(), "replaced.xqm");
    write(file, "module namespace m = 'm'; declare function m:f() { 1 };");
    assertTrue(file.file().setLastModified(1000000));
    final UriResolver resolver = (path, uri, base) -> {
      if("m".equals(uri)) return file;
      // the second module is imported after the first one has been read
      write(file, "module namespace m = 'm'; declare function m:f() { 2 };");
      assertTrue(file.file().setLastModified(2000000));
      return new IOContent("module namespace n = 'n';", path);
    };
    final String query = "import module namespace m = 'm' at 'm.xqm';"
        + "import module namespace n = 'n' at 'n.xqm'; m:f()";
    final QueryTemplate template = cached(query, 2, resolver);
    assertNotNull(template);
    final QueryTemplate renewed = cached(query, 1, resolver);
    assertNotSame(template, renewed);
    assertSame(renewed, cached(query, 1, resolver));
  }

  /** Code with field initializers is only cached if they are independent of bindings. */
  @Test public void recordInitializers() {
    assumeUncached();
    final String eval = "xquery:eval('declare variable $f external; $f({})', "
        + "{ 'f': fn($p as r) { string($p?x) } })";
    final String n = "declare variable $n external; ";
    final String[][] tests = {
      // looked up functions may depend on bindings
      { "declare record r(x := exists(function-lookup(#xs:integer, 1))); " + eval,
          "true", "false" },
      { "declare variable $b := 10; declare record r(x := $b * 2); " + eval, "20", "true" },
      { "declare record r(x := current-date() - current-date()); " + eval, "PT0S", "true" },
      { n + "declare record r(x := $n); " + eval, "5", "false" },
      { n + "declare variable $b := xs:integer($n) * 2; declare record r(x := $b); " + eval,
          "10", "false" },
      { n + "declare record r(x) where ?x <= xs:integer($n); "
          + eval.replace("{}", "{ \"x\": 3 }"), "3", "false" },
      { "declare record r(x := Q{java.lang.Math}abs(-7)); " + eval, "7", "true" },
      { "declare record r(x := Q{java.lang.Math}abs(-7)); let $id := job:eval("
          + "'declare variable $f external; $f({})', { 'f': fn($p as r) { $p?x } }, "
          + "{ 'cache': true() }) return (job:wait($id), job:result($id))", "7", "true" },
      { "declare record r(x := random:uuid()); let $f := fn($p as r) { $p?x } return $f({}) = "
          + "xquery:eval('declare variable $f external; $f({})', { 'f': $f })",
          "true", "true" },
      { n + "declare function f() { $n }; declare record r(x := f()); " + eval, "5", "false" }
    };
    for(final String[] test : tests) {
      for(int r = 0; r < 3; r++) {
        final XQuery xq = new XQuery(test[0]).bind("n", "5");
        assertEquals(test[1], execute(xq));
        checkCached(xq, r > 0 && Boolean.parseBoolean(test[2]));
      }
    }
  }

  /** Replicated values are copied only once. */
  @Test @Timeout(60) public void replicated() {
    for(final String item : new String[] { "{}", "true#0" }) {
      final String query = "declare variable $i external := 2; "
          + "exists(subsequence(replicate(" + item + ", 100000000000), $i, 1))";
      for(int r = 0; r < 3; r++) query(query, true);
    }
  }

  /** Functions that depend on the query context can be memoized. */
  @Test public void memoized() {
    for(final String expr : new String[] { "user:current()", "environment-variable('PATH')",
        "available-environment-variables()" }) {
      final String query = "declare %basex:memo function local:f() as xs:string* { " + expr
          + " }; deep-equal(local:f() ! string(), " + expr + " ! string())";
      for(int r = 0; r < 3; r++) query(query, true);
    }
  }

  /**
   * Values that depend on the query context are not evaluated in templates.
   * @throws Exception exception
   */
  @Test public void currentUser() throws Exception {
    final String query = "declare function local:f() { upper-case(user:current()) }; local:f()";
    try(QueryTemplate template = template(query, context)) {
      for(final String name : new String[] { "jack", "jill" }) {
        final Context ctx = new Context(context);
        ctx.user(new User(name));
        try(QueryContext qc = new QueryContext(ctx)) {
          assertTrue(template.copyTo(qc));
          assertEquals(name.toUpperCase(Locale.ENGLISH), qc.value().serialize().toString());
        }
      }
    }
  }

  /**
   * Closures of templates can be visited in parallel.
   * @throws Exception exception
   */
  @Test @Timeout(60) public void parallelVisits() throws Exception {
    final String query = "declare record r(x) where every $i in 1 to 100 satisfies ?x > -$i; "
        + "fn($p as r) { $p?x }";
    try(QueryProcessor qp = new QueryProcessor(query, context)) {
      final Value function = qp.value();
      parallel(THREADS, () -> {
        for(int r = 0; r < RUNS * 100; r++) {
          assertNull(TransferVisitor.dependency(function, TransferVisitor.SHAREABLE));
        }
        return null;
      });
    }
  }

  /** Function items are created by each query. */
  @Test public void functionItems() {
    final String f = "declare %basex:inline(0) function local:f() { ", g = " }; local:f()";
    for(final String[] test : new String[][] {
      // order by clauses, rewritten to fn:sort-by
      { "for $a in (<a b='2'/>, <a b='1'/>) order by $a/@b return string($a/@b)", "1\n2" },
      // maps and arrays, coerced to functions
      { "let $f as fn(xs:integer) as xs:string? := { 1: 'A' } return $f(1)", "A" },
      { "filter(1 to 2, { 2: true() })", "2" },
      { "sort((2, 1), (), [ 4, 3 ])", "2\n1" },
      // partially applied maps and arrays
      { "for-each(('a', 'b'), { 'a': 1, 'b': 2 }(?))", "1\n2" },
      { "for-each((2, 1), [ 3, 4 ](?))", "4\n3" },
      { "partial-apply({ 'a': 1 }, { 1: 'a' })()", "1" },
      // results of pre-evaluated functions
      { "op('+')(1, 2)", "3" },
      { "{ 'f': op('+') }?f(1, 2)", "3" },
      { "function-lookup(xs:QName('fn:abs'), 1)(-1)", "1" },
      { "function-lookup(xs:QName('local:g'), 0)()", "5" }
    }) {
      final String decl = "declare function local:g() { 5 }; ";
      for(int r = 0; r < 3; r++) {
        query(Function._XQUERY_EVAL.args(decl + test[0]), test[1]);
        query(Function._XQUERY_EVAL.args(decl + f + test[0] + g), test[1]);
      }
    }
  }

  /** Looked up updating functions do not turn cached queries into updating ones. */
  @Test public void updatingLookup() {
    for(final String query : new String[] {
      "exists(function-lookup(xs:QName('update:output'), 1))",
      "declare %updating function local:u() { delete node <a/> }; "
        + "exists(function-lookup(xs:QName('local:u'), 0))"
    }) {
      for(int r = 0; r < 4; r++) {
        query(Function._XQUERY_EVAL.args(query), true);
        query(query, true);
      }
    }
  }

  /**
   * Module files and templates are discarded if the cache is cleared while templates are created.
   * @throws Exception exception
   */
  @Test public void cleared() throws Exception {
    final ModuleFiles files = new ModuleFiles(context.queryCache);
    assertTrue(files.current());
    context.queryCache.clear();
    assertFalse(files.current());

    final QueryTemplate registered = template("1", context);
    context.queryCache.register(registered, files);
    final UriResolver resolver = (path, uri, base) -> {
      context.queryCache.clear();
      return new IOContent("module namespace m = 'm';", path);
    };
    final QueryTemplate cached = cached("import module namespace m = 'm' at 'm.xqm'; 1",
        2, resolver);
    for(final QueryTemplate template : new QueryTemplate[] { registered, cached }) {
      try(QueryContext qc = new QueryContext(context)) {
        assertFalse(template.copyTo(qc));
      }
    }
  }

  /**
   * The number of expressions of cached queries is limited.
   * @throws Exception exception
   */
  @Test public void limit() throws Exception {
    context.queryCache.clear();
    // inlined code: two queries comply with the limit, three queries exceed it
    final String query = "declare %basex:inline function local:g($a) { [ $a"
        + ", $a, 1".repeat(200) + " ] };"
        + "declare %basex:inline(0) function local:f($a) { [ local:g($a)"
        + ", 1, local:g($a)".repeat(450) + " ] }; local:f(1), ";
    final QueryTemplate first = cached(query + 1, 2), second = cached(query + 2, 2);
    assertNotNull(first);
    assertNotNull(second);
    assertSame(first, cached(query + 1, 1));
    // the least recently used query is removed
    assertNotNull(cached(query + 3, 2));
    assertSame(first, cached(query + 1, 1));
    assertNotSame(second, cached(query + 2, 1));
  }

  /**
   * Requests the template of a query.
   * @param query query
   * @param requests number of requests
   * @return template returned by the last request (can be {@code null})
   * @throws QueryException query exception
   */
  private static QueryTemplate cached(final String query, final int requests)
      throws QueryException {
    return cached(query, requests, null);
  }

  /**
   * Requests the template of a query with a URI resolver.
   * @param query query
   * @param requests number of requests
   * @param resolver URI resolver (can be {@code null})
   * @return template returned by the last request (can be {@code null})
   * @throws QueryException query exception
   */
  private static QueryTemplate cached(final String query, final int requests,
      final UriResolver resolver) throws QueryException {
    QueryTemplate template = null;
    for(int r = 0; r < requests; r++) {
      try(QueryContext qc = new QueryContext(context)) {
        qc.modules.resolver = resolver;
        template = context.queryCache.get(qc, query, new StaticContext(qc));
      }
    }
    return template;
  }

  /** Only files modified before parsing are cacheable; only files modified later are rechecked. */
  @Test public void futureTimestamp() {
    final IOFile file = new IOFile(sandbox(), "future.xqm");
    write(file, "");
    for(final int offset : new int[] { -60000, 0, 60000 }) {
      final ModuleFiles files = new ModuleFiles(context.queryCache);
      assertTrue(file.file().setLastModified(System.currentTimeMillis() + offset));
      files.add(file);
      assertEquals(offset < 0, files.cacheable());
      assertEquals(offset != 0, files.current());
    }
  }

  /** Filtered variables in templates may be empty. */
  @Test public void filteredVariable() {
    for(int r = 0; r < 3; r++) {
      query("declare variable $g external := 3; "
          + "declare function local:f() { array:fold-left([ 1, 1 ], 1, fn($a, $b) { 1 }) }; "
          + "fold-right(filter(local:f(), fn($a) { $a = $g })[position() < 4], 1, "
          + "fn($c, $y) { 5 })", 1);
    }
  }

  /** Type errors of bindings and arguments are not discarded or moved in templates. */
  @Test public void bindingErrors() {
    final String e = "declare variable $e external := 'a'; ", catches = " catch * { 'inner' }";
    for(final String type : new String[] { "xs:date", "xs:integer", "fn(item()) as item()" }) {
      for(final String body : new String[] { "'unused'", "try { $x }" + catches }) {
        final String func = e + "declare function local:f($x as " + type + ") { " + body + " }; ";
        for(int r = 0; r < 3; r++) {
          error(func + "local:f('a')", INVTYPE_X);
          error(func + "local:f($e)", INVTYPE_X);
          error(e + "let $x as " + type + " := $e return " + body, INVTYPE_X);
          error(e + "declare variable $v := $e; let $x as " + type + " := $v return " + body,
              INVTYPE_X);
          query(func + "try { local:f('a') } catch * { 'outer' }", "outer");
        }
      }
    }
    for(int r = 0; r < 3; r++) {
      error("let $x := xs:date('a') return try { $x }" + catches, DATEFORMAT_X_X_X);
      error(e + "let $x := xs:integer($e) return try { $x }" + catches, FUNCCAST_X_X);
      // discarded function calls are not evaluated
      query("let $u := (let $f := %basex:inline(0) fn($x) { 1 idiv $x } return $f)(0) return 5", 5);
      query("let $u := (let $f as fn(xs:integer) as xs:integer := %basex:inline(0) " +
        "fn($x) { 1 idiv $x } return $f)(0) return 5", 5);
      // enclosing expressions and other clauses
      final String let = "let $x as xs:date := 'a' ";
      error("count(" + let + "return 1)", INVTYPE_X);
      error(let + "for tumbling window $w in () start when true() return 1", INVTYPE_X);
      error("declare variable $b external := false(); " + let + "where $b return $x", INVTYPE_X);
    }
  }

  /**
   * Stack overflows are not stored in templates.
   * @throws Exception exception
   */
  @Test public void stackOverflow() throws Exception {
    // code that is too deep to be copied
    try(QueryContext qc = new QueryContext(context)) {
      qc.parse("1" + " => abs()".repeat(50000), null);
      assertNull(QueryTemplate.create(qc, qc));
    }
    // evaluation is deferred
    final String matches = "matches('" + "a".repeat(100000) + "', '^(a|b)*$')";
    for(final String query : new String[] { matches, "try { " + matches + " } catch * { 'x' }" }) {
      try(QueryTemplate template = template(query, context)) {
        final Expr expr = template.qc.code.main.expr;
        assertFalse(expr instanceof Value || expr instanceof FnError, expr::toString);
      }
    }
  }

  /** Functions with field initializers are returned by cached queries. */
  @Test public void returnedInitializers() {
    final String[][] tests = {
      { "Q{java.lang.Math}abs(-7)", "$f({})", "7" },
      { "g()", "$f({})", "3" },
      { "random:uuid()", "$f({}) = $f({})", "true" }
    };
    for(final String[] test : tests) {
      final String query = "declare %basex:inline(0) function g() { count((1, 2, 3)) }; "
          + "declare record r(x := " + test[0] + "); fn($p as r) { $p?x }";
      for(int r = 0; r < 4; r++) {
        query("let $f := " + Function._XQUERY_EVAL.args(query) + " return " + test[1], test[2]);
        // function is returned by several nested queries
        query("let $f := " + Function._XQUERY_EVAL.args(Function._XQUERY_EVAL.args(query).trim()) +
            " return " + test[1], test[2]);
      }
    }
    // function is passed on to nested queries: field is evaluated once
    final String eval = Function._XQUERY_EVAL.args("declare variable $f external; "
        + Function._XQUERY_EVAL.args("declare variable $f external; $f({})", " { 'f': $f }"),
        " { 'f': $f }");
    for(int r = 0; r < 4; r++) {
      query("declare record r(x := random:uuid()); let $f := fn($p as r) { $p?x } return "
          + eval + " = $f({})", true);
    }
    // context value of the nested query
    for(int r = 0; r < 4; r++) {
      query(Function._XQUERY_EVAL.args("declare variable $c := .; declare record r(x := $c); "
          + "fn($p as r) { $p?x }", " { '': 5 }") + "({})", 5);
    }
    // permissions are checked by the evaluating query
    final String query = "declare record r(x := file:exists('x')); fn($p as r) { $p?x }";
    for(int r = 0; r < 4; r++) {
      error(Function._XQUERY_EVAL.args(query, " {}", " { 'permission': 'read' }") + "({})",
          QueryError.XQUERY_PERM_X);
    }
  }

  /**
   * Custom XML resolver, which resolves all URIs to a single file.
   * @param path path to the file
   */
  private record Resolver(String path) implements EntityResolver, LSResourceResolver, URIResolver {
    @Override
    public InputSource resolveEntity(final String publicId, final String systemId) {
      return null;
    }
    @Override
    public LSInput resolveResource(final String type, final String uri, final String publicId,
        final String systemId, final String base) {
      return null;
    }
    @Override
    public Source resolve(final String href, final String base) {
      return new SAXSource(new InputSource(path));
    }
  }

  /**
   * Queries with different XML resolvers do not share cached code.
   * @throws Exception exception
   */
  @Test public void resolver() throws Exception {
    final IOFile sandbox = new IOFile(sandbox(), "resolver");
    try {
      for(int r = 0; r < 8; r++) {
        final String name = Integer.toString(r / 2 % 2);
        final IOFile lib = new IOFile(sandbox, name + IO.XQMSUFFIX);
        if(!lib.exists()) lib.write("module namespace l = 'l'; "
            + "declare function l:f() { " + name + " };");
        context.options.setResolver(new Resolver(lib.url()));
        query("import module namespace l = 'l' at 'lib.xqm'; l:f()", name);
      }
    } finally {
      context.options.setResolver(new MainOptions());
    }
  }

  /**
   * Templates are stopped with the calling job, and created by the next request.
   * @throws Exception exception
   */
  @Test public void stopped() throws Exception {
    final String query = "'stopped'";
    try(QueryContext job = new QueryContext(context); QueryContext qc = new QueryContext(context)) {
      final QueryCache cache = context.queryCache;
      if(!cache.forced) assertNull(cache.get(qc, query, new StaticContext(qc)));
      job.stop();
      assertThrows(JobException.class, () -> cache.get(job, query, new StaticContext(job)));
      assertNotNull(cache.get(qc, query, new StaticContext(qc)));
    }
  }

  /**
   * Templates are independent of the permissions of the user.
   * @throws Exception exception
   */
  @Test public void permissions() throws Exception {
    final String sessions = "declare function local:f() { admin:sessions() }; local:f()";
    final Map<String, QueryError> tests = Map.of(
      sessions, QueryError.BASEX_PERMISSION_X_X,
      "xsd-validator({ 'schema-location': 'unknown.xsd' })", QueryError.BASEX_PERMISSION_X_X,
      "xsd-validator({ 'use-xsi-schema-location': true(), 'trust-external': true() })",
      QueryError.EXTERNALRESOURCE_X);
    final Context reader = new Context(context);
    reader.user(new User(context.user(), Perm.READ));
    try {
      for(final Context ctx : new Context[] { reader, context }) {
        for(final Map.Entry<String, QueryError> test : tests.entrySet()) {
          try(QueryTemplate template = template(test.getKey(), ctx);
              QueryContext qc = new QueryContext(reader)) {
            assertTrue(template.copyTo(qc));
            error(test.getKey(), assertThrows(QueryException.class, qc::value), test.getValue());
          }
        }
        try(QueryTemplate template = template(sessions, ctx);
            QueryContext qc = new QueryContext(context)) {
          assertTrue(template.copyTo(qc));
          qc.value();
        }
      }
    } finally {
      reader.close();
    }
  }

  /**
   * Only the declarations reachable from an entry function are copied.
   * @throws Exception exception
   */
  @Test public void reachable() throws Exception {
    final String module = "module namespace m = 'm';"
        + "declare variable $m:v := m:g() + random:integer(1);"
        + "declare function m:f() { m:g() + $m:v };"
        + "declare %basex:inline(0) function m:g() { 1 };"
        + "declare function m:h() { 2 };"
        + "declare function m:lookup() {"
        + "  function-lookup(xs:QName('m:h' || string-join(1 to random:integer(1))), 0)()"
        + "};";
    try(QueryContext parsed = new QueryContext(context)) {
      parsed.parse(module, null);
      final Map<String, StaticFunc> funcs = new HashMap<>();
      for(final StaticFunc sf : parsed.funcs) {
        funcs.put(Token.string(sf.funcName().local()), sf);
      }
      try(QueryTemplate template = QueryTemplate.create(parsed, parsed,
          List.copyOf(funcs.values()))) {
        assertNotNull(template);
        // entry function, number of copied declarations, result
        for(final Object[] test : new Object[][] {
          { "f", 3, "2" }, { "h", 1, "2" }, { "lookup", 5, "2" }
        }) {
          final StaticFunc entry = funcs.get(test[0].toString());
          try(QueryContext qc = new QueryContext(context)) {
            assertTrue(template.copyTo(qc, entry));
            assertEquals(test[1], qc.code.decls().size(), test[0].toString());
            qc.assign(entry);
            assertEquals(test[2], qc.value().serialize().toString());
          }
        }
      }

      // templates of selected functions: number of copied declarations
      final StaticFunc f = funcs.get("f"), h = funcs.get("h"), lookup = funcs.get("lookup");
      try(QueryTemplate template = QueryTemplate.create(parsed, parsed, List.of(h));
          QueryTemplate several = QueryTemplate.create(parsed, parsed, List.of(f, h));
          QueryTemplate all = QueryTemplate.create(parsed, parsed, List.of(h, lookup));
          QueryContext qc = new QueryContext(context);
          QueryContext missing = new QueryContext(context)) {
        assertEquals(1, template.qc.code.decls().size());
        assertEquals(4, several.qc.code.decls().size());
        assertEquals(5, all.qc.code.decls().size());
        assertFalse(template.copyTo(missing, f));
        assertTrue(several.copyTo(qc, f));
        qc.assign(f);
        assertEquals("2", qc.value().serialize().toString());
      }
    }

    // main module: external variables are always copied
    final String main = "declare variable $v external := 1;"
        + "declare %basex:inline(0) function f() { g() };"
        + "declare %basex:inline(0) function g() { 1 };"
        + "declare function h() { 2 };"
        + "f() + $v";
    try(QueryTemplate template = template(main, context);
        QueryContext qc = new QueryContext(context)) {
      assertTrue(template.copyTo(qc));
      assertEquals(3, qc.code.decls().size());
      assertEquals("2", qc.value().serialize().toString());
    }
  }

  /**
   * Functions with record types stay compiled if the record fields do not depend on bindings.
   * @throws Exception exception
   */
  @Test public void compiledFields() throws Exception {
    final String query = "declare record r(x := g());"
        + "declare %basex:inline(0) function g() { 1 };"
        + "declare %basex:inline(0) function f($p as r) { $p?x };"
        + "f({})";
    try(QueryTemplate template = template(query, context)) {
      for(final StaticFunc func : template.qc.funcs) {
        assertTrue(func.compiled(), func.name.toString());
      }
    }
  }

  /** Permissions are checked by each query, no matter how the code is reached. */
  @Test public void repeatedPermissions() {
    final IOFile file = new IOFile(sandbox(), "perm.txt");
    write(file, "secret");
    final String read = "upper-case(file:read-text('" + file.path() + "'))";
    final String g = "declare function local:g() { " + read + " }; ";
    final String ni = "declare %basex:inline(0) function ";
    final String name = "xs:QName('local:' || string-join(('g', (1 to random:integer(1)) ! 'x')))";
    for(final String query : new String[] {
      g + "local:g()",
      "declare record local:r(x := " + read + "); local:r()?x",
      g + "declare record local:r(x := local:g()); local:r()?x",
      ni + "local:g() { " + read + " }; declare record local:r(x := local:g()); local:r()?x",
      g + "declare function local:f($a := local:g()) { $a }; local:f()",
      g + ni + "local:f($a := local:g()) { $a }; " + ni + "local:h() { local:f() }; local:h()",
      g + "function-lookup(" + name + ", 0)()",
      "declare variable $v := " + read + "; declare function local:g() { $v }; " +
        "function-lookup(" + name + ", 0)()",
      g + "inspect:functions()[function-arity(.) = random:integer(1)] ! .()",
      "declare %basex:lazy variable $v := " + read + "; " + ni + "local:h() { $v }; local:h()",
      "declare variable $v := { 'a': fn() { " + read + " } }; $v?a()"
    }) {
      for(int r = 0; r < 3; r++) {
        assertEquals("SECRET", query(query), query);
        error(Function._XQUERY_EVAL.args(query, " {}", " { 'permission': 'read' }"),
            QueryError.XQUERY_PERM_X);
      }
    }
  }

  /**
   * Repeated queries of a processor are cached, unless namespaces or decimal formats are declared.
   * @throws Exception exception
   */
  @Test public void processor() throws Exception {
    final String query = "format-number(1.5, '0.0')";
    for(int r = 0; r < 3; r++) {
      try(QueryProcessor qp = new QueryProcessor(query, context)) {
        assertEquals("1.5", qp.value().serialize().toString());
        if(r > 0) assertNotSame(qp.sc, qp.mainSc());
      }
      try(QueryProcessor qp = new QueryProcessor(query, context)) {
        final DecFormatOptions options = new DecFormatOptions();
        options.set(DecFormatOptions.DECIMAL_SEPARATOR, "!");
        qp.sc.decFormats.put(QNm.EMPTY.unique(), new DecFormatter(options, null));
        error(query, assertThrows(QueryException.class, qp::value), PICNUM_X);
      }
      try(QueryProcessor qp = new QueryProcessor(query, context)) {
        qp.namespace("p", "v").parse();
        assertSame(qp.sc, qp.mainSc());
      }
    }
  }

  /**
   * No templates are created if the cache is disabled.
   * @throws Exception exception
   */
  @Test public void disabled() throws Exception {
    context.soptions.set(StaticOptions.CACHEQUERIES, false);
    try {
      final XQuery query = new XQuery("'disabled'");
      for(int r = 0; r < 3; r++) {
        assertEquals("disabled", execute(query));
        checkCached(query, false);
      }
      try(QueryProcessor parsed = new QueryProcessor("1", context)) {
        parsed.parse();
        assertNull(QueryTemplate.create(parsed.qc, parsed.qc));
      }
    } finally {
      context.soptions.set(StaticOptions.CACHEQUERIES, true);
    }
  }

  /** Tail calls are preserved in functions of cached queries. */
  @Test public void tailCalls() {
    final String query = "declare variable $n external; "
        + "declare %basex:inline(0) function f($i) { if($i = 0) then 0 else g($i - 1) }; "
        + "declare %basex:inline(0) function g($i) { if($i = 0) then 0 else f($i - 1) }; "
        + "f($n)";
    for(int r = 0; r < 3; r++) {
      assertEquals("0", execute(new XQuery(query).bind("n", 100000)));
    }
  }

  /** Options of the caller are considered by cached queries. */
  @Test public void callerOptions() {
    final String json = Function._XQUERY_EVAL.args("declare variable $v := "
        + "xml-to-json(json-to-xml('[1,2]')); $v");
    for(int r = 0; r < 3; r++) query(json, "[1,2]");
    query("contains((# db:serializer indent=yes #) { " + json + " }, '\n')", true);

    final String nodes = Function._XQUERY_EVAL.args("declare variable $v := "
        + "(let $b := <b/> return <a>{ $b }</a>/b is $b); $v");
    for(int r = 0; r < 3; r++) query(nodes, false);
    query("(# db:copynode false #) { " + nodes + " }", true);
  }

  /**
   * Variables with prefixes that are declared in the prolog can be bound after parsing.
   * @throws Exception exception
   */
  @Test public void bindPrefixed() throws Exception {
    for(int r = 0; r < 3; r++) {
      try(QueryProcessor qp = new QueryProcessor("declare namespace p = 'p'; "
          + "declare variable $p:x external; $p:x", context)) {
        qp.parse();
        assertEquals(Itr.get(r), qp.variable("p:x", Itr.get(r)).value());
      }
    }
  }

  /**
   * Creates a template of a query.
   * @param query query
   * @param ctx database context
   * @return template
   * @throws QueryException query exception
   */
  private static QueryTemplate template(final String query, final Context ctx)
      throws QueryException {
    try(QueryProcessor parsed = new QueryProcessor(query, ctx)) {
      parsed.parse();
      final QueryTemplate template = QueryTemplate.create(parsed.qc, parsed.qc);
      assertNotNull(template);
      return template;
    }
  }

  /**
   * Evaluates the query.
   * @param template template (can be {@code null})
   * @param n value of the external variable
   * @return result
   * @throws QueryException query exception
   * @throws IOException I/O exception
   */
  private static String eval(final QueryTemplate template, final int n)
      throws QueryException, IOException {
    try(QueryContext qc = new QueryContext(context)) {
      final StaticContext sc = new StaticContext(qc);
      qc.bind("n", n, null, sc);
      if(template == null) qc.parseMain(QUERY, null, sc);
      else assertTrue(template.copyTo(qc));
      return qc.value().serialize().toString();
    }
  }
}
