package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Timeout.ThreadMode.*;

import java.io.*;
import java.nio.file.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.cmd.CreateDB;
import org.basex.core.cmd.DropDB;
import org.basex.core.users.*;
import org.basex.io.*;
import org.basex.query.expr.*;
import org.basex.query.value.item.*;
import org.junit.jupiter.api.*;

/**
 * This class tests the functions of the XQuery Module.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XQueryModuleTest extends SandboxTest {
  /** Path to test file. */
  private static final String PATH = "src/test/resources/input.xml";
  /** Function that raises an error with a cause (FORG0010, caused by FORG0001). */
  private static final String IETF = "fn() { parse-ietf-date('Wed, 00 Aug 2014 19:36:01 GMT') }";

  /** Invokes function items instead of query strings. */
  @Test public void evalFunction() {
    final Function func = _XQUERY_EVAL;

    query(func.args(" fn() { 1 + 1 }"), 2);
    query(func.args(" fn() { () }"), "");
    query(func.args(" fn($a) { $a * 2 }", " [ 21 ]"), 42);
    query(func.args(" fn($a, $b) { $a || $b }", " [ 'x', 'y' ]"), "xy");
    query(func.args(" concat('a', ?)", " [ 'b' ]"), "ab");
    query("let $a := 40 return " + func.args(" fn() { $a + 2 }"), 42);
    query("declare function local:f() { 5 }; " + func.args(" fn() { local:f() }"), 5);
    query("declare variable $v := random:integer(); " + func.args(" fn() { count($v) }"), 1);

    // the function keeps the static context of the query that created it
    query("declare default element namespace 'x'; " +
        func.args(" fn() { namespace-uri(<a/>) }"), "x");

    // options that do not depend on the query text are honored
    query(func.args(" fn() { 1 }", " ()", " { 'timeout': 10 }"), 1);

    // arity mismatches
    error(func.args(" fn($a) { $a }"), APPLY_X_X);
    error(func.args(" fn($a) { $a }", " [ 1, 2 ]"), APPLY_X_X);
    // arguments must be supplied as array
    error(func.args(" fn($a) { $a }", " { 'a': 1 }"), INVTYPE_X);
    // maps and arrays are neither queries nor invocable functions
    error(func.args(" { 'a': 1 }"), INVTYPE_X);
    error(func.args(" [ 1 ]"), INVTYPE_X);
    // errors are raised while the function is evaluated
    error(func.args(" fn() { . }"), NOCTX_X);
    query("declare variable $v := Q{java:java.lang.Math}abs(-1); " + func.args(" fn() { $v }"),
        1);
    query(func.args(" fn() { Q{java:java.lang.Math}abs(-1) }"), 1);
    error(func.args(" fn() { Q{java:java.lang.Math}abs(-1) }", " ()",
        " { 'permission': 'none' }"), XQUERY_PERM_X);
    // updating functions
    error(func.args(" %updating fn() { delete node <a/> }"), XQUERY_NOUPDATES);
  }

  /** Invokes function items that capture nodes of a persistent database. */
  @Test public void evalFunctionNode() {
    final Function func = _XQUERY_EVAL;
    final String let = "let $n := db:get('" + NAME + "')/* return ";
    execute(new CreateDB(NAME, "<a><b/><c/></a>"));
    try {
      query(let + func.args(" fn() { name($n) }"), "a");
      query(let + func.args(" fn($s) { $n/name() || $s }", " [ '!' ]"), "a!");
      // the child context shares the databases of the query: the node is not copied
      query(let + func.args(" fn() { $n }") + " is $n", true);
      query(let + func.args(" fn($a) { $a }", " [ $n ]") + " is $n", true);
      query("db:get('" + NAME + "')/*/* ! " + func.args(" name#0"), "b\nc");

      // function bodies may access the database
      final String i = "let $i := random:integer(1) + 1 ";
      final String f = " fn() { count(db:get('" + NAME + "')//b) + $i }";
      query(i + "let $f :=" + f + " return $f() + " + func.args(" $f"), 4);
      query(i + "return " + func.args(f), 2);
      query("declare %basex:inline(0) function local:f() { db:get('" + NAME + "')//c }; " +
          func.args(" fn() { name(local:f()) }"), "c");
      query("declare variable $v := db:get('" + NAME + "')//b; " +
          func.args(" fn() { name($v) }"), "b");
    } finally {
      execute(new DropDB(NAME));
    }
  }

  /** Evaluates function items with reduced permissions. */
  @Test public void evalFunctionPermission() {
    final Function func = _XQUERY_EVAL;

    // the option constrains code that is compiled in the nested context, not supplied code
    query(func.args(" fn() { 1 }", " ()", " { 'permission': 'none' }"), 1);
    query(func.args(" fn($a) { $a }", " [ 2 ]", " { 'permission': 'read' }"), 2);
    query(func.args(" fn() { 1 }", " ()", " { 'permission': 'admin' }"), 1);
    // query strings are compiled with the reduced permissions
    query(func.args("1", " ()", " { 'permission': 'none' }"), 1);
    error(func.args("admin:sessions()", " ()", " { 'permission': 'none' }"), XQUERY_PERM_X);
    // returned function items keep the reduced permissions
    query(func.args("fn() { admin:sessions() }") + "() => count() >= 0", true);
    error(func.args("fn() { admin:sessions() }", " ()", " { 'permission': 'write' }") + "()",
        BASEX_PERMISSION_X_X);
    error(func.args("fn() { file:list('.') }", " ()", " { 'permission': 'write' }") + "()",
        BASEX_PERMISSION_X_X);
  }

  /** Checks runtime permissions of returned function items. */
  @Test public void evalFunctionRuntimePermission() {
    final Function func = _XQUERY_EVAL;
    final String none = " { 'permission': 'none' }", read = " { 'permission': 'read' }";

    // function lookups: functions without permission are not available
    query(func.args("fn($n) { function-lookup(xs:QName($n), 1) }", " ()", none)
        + "('file:list') => empty()", true);
    query(func.args("for $n in ('file:list', 'file:list') where random:double() >= 0 "
        + "return function-lookup(xs:QName($n), 1)", " ()", none) + " => empty()", true);
    query(func.args("fn($n) { function-lookup(xs:QName($n), 1) }") + "('file:list') => exists()",
        true);
    // default values that are only reached by the lookup
    for(final String call : new String[] { "()", " => apply([])" }) {
      final String lookup = "declare function local:f($a := file:list('.')) { count($a) }; "
          + "function-lookup(<_>local:f</_> ! xs:QName(string()), 0)" + call;
      error(func.args(lookup, " ()", none), XQUERY_PERM_X);
      query(func.args(lookup) + " > 0", true);
      // the denied default value is not evaluated by a second attempt
      error(func.args("declare function local:f($a := file:list('.')) { count($a) }; "
          + "let $f := function-lookup(<_>local:f</_> ! xs:QName(string()), 0) "
          + "return try { $f" + call + " } catch * { $f" + call + " }", " ()", none),
          XQUERY_PERM_X);
    }

    execute(new CreateDB(NAME, "<a/>"));
    try {
      // database access
      final String get = "fn() { db:get('" + NAME + "') }";
      query(func.args(get, " ()", read) + "()", "<a/>");
      error(func.args(get, " ()", none) + "()", BASEX_PERMISSION_X_X);
      error(func.args("fn() { doc('" + NAME + "') }", " ()", none) + "()",
          BASEX_PERMISSION_X_X);
      query(func.args("fn() { db:list() }", " ()", read) + "() = '" + NAME + "'", true);
      query(func.args("fn() { db:list() }", " ()", none) + "()", "");
      // globally opened database
      set(MainOptions.DEFAULTDB, true);
      try {
        error(func.args("fn() { collection('') }", " ()", none) + "()", BASEX_PERMISSION_X_X);
      } finally {
        set(MainOptions.DEFAULTDB, false);
      }
      // database updates
      error("let $f := " + func.args("%updating fn() { db:add('" + NAME + "', <b/>, 'b.xml') }",
          " ()", read) + " return updating $f()", BASEX_PERMISSION_X_X);
    } finally {
      execute(new DropDB(NAME));
    }
  }

  /** Ensures that code with reduced permissions cannot access privileged information. */
  @Test public void evalPrivileged() {
    final Function func = _XQUERY_EVAL;
    final String none = " { 'permission': 'none' }";

    // users
    query(func.args(_USER_LIST.args().trim(), " ()", none), "");
    query(func.args(_USER_LIST_DETAILS.args().trim(), " ()", none), "");
    query(func.args(_USER_CURRENT.args().trim(), " ()", none), "admin");
    error(func.args(_USER_LIST_DETAILS.args("admin").trim(), " ()", none), XQUERY_PERM_X);
    error(func.args(_USER_INFO.args().trim(), " ()", none), XQUERY_PERM_X);
    error(func.args(_USER_INFO.args("admin").trim(), " ()", none), XQUERY_PERM_X);
    error(func.args(_USER_CHECK.args("admin", "").trim(), " ()", none), XQUERY_PERM_X);
    error(_XQUERY_EVAL_UPDATE.args(_USER_PASSWORD.args("admin", "").trim(), " ()", none),
        XQUERY_PERM_X);
    error(_XQUERY_EVAL_UPDATE.args(_USER_UPDATE_INFO.args(" <info/>").trim(), " ()", none),
        XQUERY_PERM_X);
    error(_XQUERY_EVAL_UPDATE.args(_USER_UPDATE_INFO.args(" <info/>", "admin").trim(), " ()",
        none), XQUERY_PERM_X);
    // returned function items keep the reduced permissions
    error(func.args("fn() { " + _USER_LIST_DETAILS.args("admin") + " }", " ()", none) + "()",
        EXTERNALRESOURCE_X);
    query(func.args("fn() { " + _USER_LIST.args() + " }", " ()", none) + "()", "");

    // global options and system information
    query(func.args((_DB_OPTION_MAP.args() + "?dbpath").trim(), " ()", none), "");
    error(func.args(_DB_OPTION.args("dbpath").trim(), " ()", none), DB_OPTION_X);
    query(func.args((_DB_SYSTEM.args() + "//dbpath").trim(), " ()", none), "");
    query(func.args(_DB_OPTION.args("stripns").trim(), " ()", none), false);

    // compilation of parsed queries
    error(func.args(_XQUERY_PARSE.args("unparsed-text('x')",
        " { 'compile': true() }").trim(), " ()", " { 'permission': 'write' }"),
        XQUERY_PERM_X);

    // file system paths
    error(func.args(_FILE_PARENT.args("x").trim(), " ()", none), XQUERY_PERM_X);
    error(func.args(_FILE_PATH_TO_URI.args("x").trim(), " ()", none), XQUERY_PERM_X);

    // jobs: the permission limits the code and local permissions
    final String id = query(_JOB_EVAL.args("doc('" + PATH + "')", " ()",
        " { 'cache': true(), 'permission': 'read' }"));
    query(_JOB_WAIT.args(id));
    error(_JOB_RESULT.args(id), EXTERNALRESOURCE_X);
    final User user = new User(NAME).permission(Perm.WRITE, NAME);
    assertFalse(new User(user, Perm.READ).has(Perm.WRITE, NAME));
    assertTrue(user.has(Perm.WRITE, NAME));

    // full permissions
    query(_USER_LIST.args(), "admin");
    query(_USER_LIST_DETAILS.args("admin") + "/@name/string()", "admin");
    query(_DB_OPTION.args("dbpath") + " => exists()", true);
    query(_FILE_PARENT.args("x") + " => exists()", true);
  }

  /** Invokes updating function items. */
  @Test public void evalUpdateFunction() {
    final Function func = _XQUERY_EVAL_UPDATE;

    query(func.args(" %updating fn() { delete node <a/> }"), "");
    query(func.args(" %updating fn($n) { delete node $n }", " [ <a/> ]"), "");
    error(func.args(" fn() { 1 }"), XQUERY_UPDATEEXPECTED);
  }

  /** Test method. */
  @Test public void eval() {
    final Function func = _XQUERY_EVAL;
    // queries
    query(func.args("1"), 1);
    query(func.args("1 + 2"), 3);
    error(func.args("1+"), EXPECTAFTER_X_X);
    error("declare variable $a := 1;" + func.args("$a"), VARUNDEF_X);
    error("for $a in (1, 2) return" + func.args("$a"), VARUNDEF_X);

    // JNode arguments are unwrapped
    query(func.args(" " + JTREE.args(" { 'q': '1 + 1' }") + "/q"), 2);
    query(func.args(" function($a) { $a * 2 }",
        " " + JTREE.args(" { 'args': [ 21 ] }") + "/args"), 42);

    // check updating expressions
    error(func.args("delete node ()"), XQUERY_NOUPDATES);
    error(func.args("declare %updating function local:x() {()}; local:x()"), XQUERY_NOUPDATES);
    query(func.args("declare %updating function local:x() {()}; 1"));
    query(func.args(DOC.args(PATH).trim()));

    // GH-2332
    query("try {" + func.args("declare function local:f() { local:f() }; local:f()") +
        "} catch xquery:error { 'STOP' }", "STOP");

    // GH-2640
    query("element e { attribute { QName('', 'a') } {}, " + func.args("true()") + " }",
        "<e a=\"\">true</e>");
    query("""
<e xmlns:p='p'
   p:a='{
     map:keys(in-scope-namespaces(<x/>))
   }'
   p:b='{xquery:eval('
     map:keys(in-scope-namespaces(<x/>))
   ')}'/>""", "<e xmlns:p=\"p\" p:a=\"p xml\" p:b=\"xml\"/>");
  }

  /** Test method. */
  @Test public void evalBaseUri() {
    final Function func = _XQUERY_EVAL;
    // queries
    query(func.args("static-base-uri()", " {}", " { 'base-uri': 'http://x.x/' }"),
        "http://x.x/");
    // relative URIs are resolved against the static base URI of the caller
    query("declare base-uri 'http://x.x/a/'; " +
        func.args("static-base-uri()", " {}", " { 'base-uri': 'b.xq' }"), "http://x.x/a/b.xq");
    query("declare base-uri 'http://x.x/a/'; " +
        func.args("static-base-uri()", " {}", " { 'base-uri': 'urn:x' }"), "urn:x");

    // errors: an inherited base URI is not reported as module
    query("declare base-uri 'http://x.x/a/'; try {" + func.args("error()", " {}",
        " { 'pass': true() }") + "} catch * { $err:module }", "");
    query("declare base-uri 'http://x.x/a/'; try {" + func.args("error()", " {}",
        " { 'base-uri': 'b.xq', 'pass': true() }") + "} catch * { $err:module }",
        "http://x.x/a/b.xq");
  }

  /** Cached queries: an edited module is parsed again. */
  @Test public void evalCachedModule() {
    final IOFile lib = new IOFile(sandbox(), "lib.xqm");
    final String module = "module namespace lib = 'lib'; declare function lib:f() { '%' };";
    final String eval = _XQUERY_EVAL.args("import module namespace lib = 'lib' at '"
        + lib.path() + "'; lib:f()");
    write(lib, module.replace("%", "a"));
    query(eval, "a");
    query(eval, "a");
    write(lib, module.replace("%", "b"));
    query(eval, "b");
  }

  /** Cached queries: identical query strings with different base URIs. */
  @Test public void evalCachedBaseUri() {
    for(final String dir : new String[] { "a", "b" }) {
      write(new IOFile(sandbox(), dir + "/lib.xqm"),
          "module namespace lib = 'lib'; declare function lib:f() { '" + dir + "' };");
    }
    final String query = "import module namespace lib = 'lib' at 'lib.xqm'; lib:f()";
    for(final String dir : new String[] { "a", "b", "a" }) {
      final String uri = new IOFile(sandbox(), dir + "/x.xq").url();
      query(_XQUERY_EVAL.args(query, " {}", " { 'base-uri': '" + uri + "' }"), dir);
    }
  }

  /**
   * Cached queries are parsed again if a symbolic link in a module path points to a new target.
   * @throws IOException I/O exception
   */
  @Test public void evalCachedLink() throws IOException {
    final Path link = Path.of(sandbox().path(), "current");
    for(final String dir : new String[] { "r1", "r2" }) {
      final IOFile file = new IOFile(sandbox(), dir + "/lib.xqm");
      write(file, "module namespace lib = 'lib'; declare function lib:f() { '" + dir + "' };");
      assertTrue(file.file().setLastModified(1_000_000_000_000L));
    }
    final String query = _XQUERY_EVAL.args("import module namespace lib = 'lib' at '" +
        new IOFile(link + "/lib.xqm").url() + "'; lib:f()");
    try {
      for(final String dir : new String[] { "r1", "r1", "r2" }) {
        Files.deleteIfExists(link);
        try {
          Files.createSymbolicLink(link, Path.of(sandbox().path(), dir));
        } catch(final IOException | UnsupportedOperationException ex) {
          Assumptions.abort("Symbolic links cannot be created: " + ex);
        }
        query(query, dir);
      }
    } finally {
      Files.deleteIfExists(link);
    }
  }

  /** Field initializers requested by the calling query use the bindings of the call. */
  @Test public void evalInitializer() {
    final String query = "\"declare variable $n external := 1;"
        + "declare record r(a as xs:integer := $n * 10);"
        + "let $f := fn($x as r) { $x?a } return ($f({}), $f)\"";
    query("let $r := " + _XQUERY_EVAL.args(" " + query, " { 'n': 7 }")
        + " return ($r[1], $r[2]({}))", "70\n70");
  }

  /** Query-local options of a calling query are not passed on by cached queries. */
  @Test public void evalCachedOptions() {
    final String create = _XQUERY_EVAL_UPDATE.args(
        " \"db:create('" + NAME + "', '<a> <b/> </a>', 'a.xml')\"");
    final String count = "count(" + _DB_GET.args(NAME) + "/a/text())";
    query("declare option db:stripws 'true'; " + create);
    query("declare option db:stripws 'true'; " + create);
    query(count, 0);
    query(create);
    query(count, 2);
  }

  /** Test method. */
  @Test public void evalPermission() {
    final Function func = _XQUERY_EVAL;
    // queries
    query(_DB_CREATE.args(NAME));
    error(func.args(DOC.args(NAME).trim(), " {}", " { 'permission': 'none' }"),
        XQUERY_PERM_X);
    error(func.args(_DB_GET.args(NAME).trim(), " {}", " { 'permission': 'none' }"),
        XQUERY_PERM_X);
    error(func.args(_FILE_EXISTS.args("x").trim(), " {}", " { 'permission': 'none' }"),
        XQUERY_PERM_X);
  }

  /** Test method. */
  @Test public void evalMemory() {
    final Function func = _XQUERY_EVAL;
    // queries
    error(func.args("(1 to 10000000000000) ! <a/>", " {}", " { 'memory': 10 }"),
        XQUERY_MEMORY);
    error(func.args("let $x := (1 to 3000000) ! string() return " +
        "(count($x[. = 'zzz']), (1 to 200000000)[. = -1], count($x[. = 'yyy']))",
        " {}", " { 'memory': 1 }"), XQUERY_MEMORY);
  }

  /** Test method. */
  @Test public void evalTimeout() {
    final Function func = _XQUERY_EVAL;
    // queries
    query("try { " + func.args("(1 to 10000000000000)[. = 0]", " {}", " { 'timeout': .2 }") +
        " } catch * { () }", "");
    error(func.args("(1 to 10000000000000)[. = 0]", " {}", " { 'timeout': .2 }"),
        XQUERY_TIMEOUT);
    error(func.args("(1 to 10000000000000)[. = 0]", " {}", " { 'timeout': .1 }"),
        XQUERY_TIMEOUT);
  }

  /** Test method. */
  @Test public void evalBindings() {
    final Function func = _XQUERY_EVAL;
    // queries
    query(func.args("declare variable $a external; $a", " { '$a': 'b' }"), "b");
    query(func.args("declare variable $a external; $a", " { 'a': 'b' }"), "b");
    query(func.args("declare variable $a external; $a", " { 'a': (1, 2) }"), "1\n2");
    query(func.args("declare variable $local:a external; $local:a",
      " { xs:QName('local:a'): 1 }"), 1);
    query(func.args(".", " { '': 1 }"), 1);

    // ensure that global bindings will not overwrite local bindings
    set(MainOptions.BINDINGS, "a=X");
    try {
      error(func.args("declare variable $a external; $a", " ()"), VAREMPTY_X);
      query(func.args("declare variable $a external; $a", " { '$a': 'b' }"), "b");
    } finally {
      set(MainOptions.BINDINGS, "");
    }
  }

  /** Test method. */
  @Test public void evalUpdate() {
    final Function func = _XQUERY_EVAL_UPDATE;
    // queries
    query(func.args("delete node <a/>"));
    query(func.args("update:output(1)"), 1);
    query(func.args("()"));
    error(func.args("1"), XQUERY_UPDATEEXPECTED);
    // cached code: vacuity is checked before compilation
    for(int r = 0; r < 3; r++) {
      error(func.args("if(1 = 2) then 'x' else ()"), XQUERY_UPDATEEXPECTED);
    }
  }

  /** Test method. */
  @Test public void evalUpdateUri() {
    final Function func = _XQUERY_EVAL_UPDATE;
    // queries
    error(func.args(" xs:anyURI('src/test/resources/input.xq')"), XQUERY_UPDATEEXPECTED);
    error(func.args(" xs:anyURI('src/test/resources/xxx.xq')"), RESWHICH_X);
  }

  /** Test method. */
  @Test public void evalUri() {
    final Function func = _XQUERY_EVAL;
    // queries
    query(func.args(" xs:anyURI('src/test/resources/input.xq')"), "XML");
    error(func.args(" xs:anyURI('src/test/resources/xxx.xq')"), RESWHICH_X);
  }

  /** Test method. */
  @Test public void forkJoin() {
    final Function func = _XQUERY_FORK_JOIN;
    // pass on one or more functions
    query(func.args(" true#0"), true);
    query(func.args(" (false#0, true#0)"), "false\ntrue");
    query(func.args(" function() { 123 }"), 123);
    query("count(" + func.args(" (1 to 100) ! false#0") + ')', 100);
    query(func.args(VOID.args(1)), "");
    query(func.args(" (true#0," + VOID.args(1) + ')'), true);
    query(func.args(" true#0[" + wrap(1) + " = '1']"), true);
    query(func.args(" true#0[" + wrap(1) + " = '']"), "");

    // run slow and fast query and check that results are returned in the correct order
    query(func.args(" (function() { (1 to 1000000)[. = 1] }, true#0)"), "1\ntrue");
    query(func.args(" (true#0, function() { (1 to 1000000)[. = 1] })"), "true\n1");
    query(func.args(" ()"), "");

    // options
    query(func.args(" (1 to 2) ! function() { 1 }", " { 'results': false() }"), "");
    query(func.args(" (error#0, true#0)", " { 'errors': false() }"), true);
    // static type: failed functions contribute no results
    query("let $r := " + func.args(
        " (1 to 2) ! fn() as xs:boolean { random:double() < 2 and error() }",
        " { 'errors': false() }") + " return exists($r)", false);
    query(func.args(" (true#0, false#0)", " { 'parallel': -1 }"), "true\nfalse");
    query(func.args(" (true#0, false#0)", " { 'parallel': 100 }"), "true\nfalse");
    query(func.args(" (true#0, false#0)", " { 'parallel': 1000000000 }"), "true\nfalse");
    query(func.args(" (true#0, false#0)", " { 'parallel': <_>1</_> }"), "true\nfalse");

    // MapMerge mutable instance variables
    query("""
xquery:fork-join(
  for $t in 1 to 100
  return fn() {
    for $i in 1 to 10
    return map:build(($i, $i), (), (), { 'duplicates': op('*') })($i)
  }
) => count()
        """, 1000);
    // namespaces of direct element constructors
    query("""
(for $i in 1 to 100
 return fn() {
   (1 to $i)
   ! <e xmlns:a='a' xmlns:b='b' xmlns:c='c' xmlns:d='d' xmlns:e='e'>{
     ('a', 'b', 'c', 'd', 'e') ! fn:namespace-uri-for-prefix(., <e/>)
   }</e>
   => distinct-values()
 }()
) => distinct-values()
        """, "a b c d e");
    // GH-2640: fork-join branches see the namespaces of enclosing direct element constructors
    query("""
<e xmlns:p='p' p:a='{
  xquery:fork-join(
   (1 to 100) ! fn() { map:keys(in-scope-namespaces(<x/>)) }
 )[. = 'p'] => count()
}'/>
        """, "<e xmlns:p=\"p\" p:a=\"100\"/>");
    // UCA collator of the static context is shared by all branches
    query("""
declare default collation 'http://www.w3.org/2013/collation/UCA?lang=de;strength=primary';
let $words := (1 to 20000) ! `Ѿἀληθεία{ . }ḁ̈ǅ漢字ﬁ{ . * 7 }`
return xquery:fork-join(
  (1 to 8) ! fn() { count($words[compare(., upper-case(.)) != 0]) }
) => sum()
        """, 0);

    // optimizations
    check(func.args(" ()"), "", empty());
    check(func.args(" false#0"), false, root(DynFuncCall.class));

    // errors
    final String updating = " %updating function() { delete node <a/> }";
    error(func.args(updating), FUNCUP_X);
    error(func.args(" (" + updating + ", " + updating + ')'), FUNCUP_X);
    error(func.args(" (" + updating + ", " + updating + ")[number(<_>1</_>)]"), FUNCUP_X);
    error(func.args(" (" + updating + ", " + updating + ")[" + wrap(1) + ']'), FUNCUP_X);

    error(func.args(" count#1"), INVARITY_X_X);
    error(func.args(" 123"), INVTYPE_X);
    error(func.args(" (count#1, count#1)"), INVARITY_X_X);
    error(func.args(" (123, 123)"), INVTYPE_X);
    error(func.args(" error#0"), FUNERR1);
    error(func.args(" replicate(error#0, 100)"), FUNERR1);
    // raised error, not its cause
    error(func.args(" " + IETF), IETF_INV_X);
    error(func.args(" " + IETF, " { 'timeout': 10 }"), IETF_INV_X);
  }

  /** Test method. */
  @Test public void forkJoinReport() {
    final Function func = _XQUERY_FORK_JOIN;
    final String report = " { 'report': true() }";
    // successful results are wrapped in records
    query(func.args(" (true#0, false#0)", report) + " ! ?value", "true\nfalse");
    // errors are captured, not raised (single function: option bypasses the direct-call rewrite)
    query("exists(" + func.args(" error#0", report) + "?error)", true);
    query(func.args(" error#0", report) + "?error?code => local-name-from-QName()", "FOER0000");
    // mixed outcomes: count successes and failures (key existence)
    query("let $r := " + func.args(" (true#0, error#0, false#0)", report) +
        " return (count($r[exists(?value)]), count($r[exists(?error)]))", "2\n1");
    // the reported error is the canonical catch map ($err:map), with no self-referential 'map' key
    query("let $a := " + func.args(" fn() { 1 div 0 }", report) + "?error" +
        " let $b := try { 1 div 0 } catch * { $err:map }" +
        " return (deep-equal(sort(map:keys($a)), sort(map:keys($b))), " +
        "not(map:contains($a, 'map')))",
        "true\ntrue");
    // report overrides the 'results' and 'errors' options
    query(func.args(" (true#0, error#0)", " { 'report': true(), 'results': false() }") +
        " => count()", 2);
    // static type: report records, not the function results
    query(func.args(" (true#0, false#0)", report) + " instance of xs:boolean+", false);
    query(func.args(" (true#0, false#0)", " { 'report': true(), 'results': false() }") +
        " => empty()", false);
  }

  /** Test method. */
  @Test @Timeout(60) public void forkJoinTimeout() {
    final Function func = _XQUERY_FORK_JOIN;
    // long-running branches are canceled once the timeout is exceeded
    error(func.args(" (1 to 4) ! fn() { prof:sleep(30000) }", " { 'timeout': 0.1 }"),
        XQUERY_TIMEOUT);
    // a timeout that is not reached returns the results
    query(func.args(" (fn() { 1 }, fn() { 2 })", " { 'timeout': 60 }") + " => count()", 2);
    // a non-positive timeout is treated as "no timeout"
    query(func.args(" (fn() { 1 }, fn() { 2 })", " { 'timeout': -1 }") + " => count()", 2);
    // an error is raised after the remaining branches have finished
    query("prof:track(try { " + func.args(" (fn() { Q{java:java.lang.Thread}sleep(xs:long(100)), " +
        "error() }, fn() { Q{java:java.lang.Thread}sleep(xs:long(500)) })") +
        " } catch * { })?time >= 500", true);
  }

  /** Test method. */
  @Test @Timeout(60) public void forkJoinNested() {
    final Function func = _XQUERY_FORK_JOIN;
    final String thread = "Q{java:java.lang.Thread}currentThread() "
        + "=> Q{java:java.lang.Thread}getName()";

    // nested calls stay in the pool of the caller
    query(func.args(" (1 to 50) ! fn() { " + func.args(" fn() { " + thread + " }",
        " { 'timeout': 10 }") + " }", " { 'parallel': 2 }") + "[contains(., 'commonPool')]", "");
    query(func.args(" (1 to 20) ! fn() { " + _XQUERY_FORK_ANY.args(" (fn() { 1 }, fn() { 2 })") +
        " }", " { 'parallel': 1 }") + " => count()", 20);
    query(func.args(" (1 to 20) ! fn() { " + func.args(" (fn() { 1 }, fn() { 2 })") + " }",
        " { 'parallel': 1 }") + " => count()", 40);

    // nested calls with their own pool: waiting branches do not start further branches
    final String inner = func.args(" (1 to 2) ! fn() { prof:sleep(10) }", " { 'parallel': 2 }");
    query("let $spans := " + func.args(" (1 to 20) ! fn() { let $s := prof:current-ns() return (" +
        inner + ", [ $s, prof:current-ns() ]) }", " { 'parallel': 2 }") +
        " return max(for $s in $spans return count($spans[?1 <= $s?1 and ?2 > $s?1])) <= 2", true);
  }

  /** Test method. */
  @Test @Timeout(60) public void forkJoinOptions() {
    final Function func = _XQUERY_FORK_JOIN;
    final String option = _DB_OPTION.args(" string(<_>intparse</_>)");

    // options of the caller are inherited
    query("(# db:intparse true #) { " + func.args(" fn() { " + option + " }") + " }", true);
    // options assigned in a branch are invisible to other branches and the caller
    query(func.args(" (fn() { (# db:intparse true #) { prof:sleep(200), " + option + " } }, " +
        "fn() { prof:sleep(100), " + option + " })"), "true\nfalse");
    query(func.args(" (fn() { " + _XQUERY_EVAL.args(" \"declare option db:intparse 'true'; " +
        "prof:sleep(200)\"") + " }, fn() { prof:sleep(100), " + option + " })"), false);
    query(option, false);
  }

  /** Test method. */
  @Test @Timeout(value = 60, threadMode = SEPARATE_THREAD) public void gh2678() {
    final Function func = _XQUERY_FORK_JOIN;

    // GH-2678: concurrent access to module-level static variable caused XQDY0054
    // ("static variable depends on itself")
    query("declare variable $V := (1 to 100000) ! math:sqrt(.); "
        + func.args(" (1 to 16) ! fn() { sum($V) }"));

    final IOFile x = new IOFile(sandbox(), "x.xqm");
    write(x, "module namespace x = 'x'; declare variable $x:V := (1 to 100000) ! math:sqrt(.);");
    query("import module namespace x = 'x' at \"" + x.path() + "\"; "
        + func.args(" (1 to 16) ! fn() { sum($x:V) }"));

    query("declare %basex:lazy variable $V := (prof:sleep(50), random:double());\n"
        + "count(distinct-values(xquery:fork-join((1 to 16) ! fn() { $V })))", 1);

    final IOFile f = new IOFile(sandbox(), "f.txt");
    query("declare %basex:lazy variable $V :=\n"
        + "  (prof:sleep(50), file:append-text('" + f.path() + "', 'x'), random:double());\n"
        + "count(distinct-values(xquery:fork-join((1 to 16) ! fn() { $V }))),\n"
        + "file:size('" + f.path() + "')", "1\n1");

    // all waiting threads must see the same error value and location as the evaluating thread
    query("declare %basex:lazy variable $v := (prof:sleep(50), error(xs:QName('err:FOER0000'), 'd'"
        + ", 7));\nxquery:fork-join((1 to 8) ! fn() { $v }, { 'report': true() })?error?value[. = 7"
        + "] => count()", 8);
    query("declare %basex:lazy variable $V := (prof:sleep(200), error());\n"
        + "let $errors := xquery:fork-join((1 to 4) ! fn() { $V }, { 'report': true() })?error\n"
        + "return (count(distinct-values($errors?line-number)) eq 1, "
        + "$errors[1]?line-number gt 0)",
        "true\ntrue");
    // the non-catchable error is not caught by waiting threads, either (each branch fails)
    query("declare %basex:lazy variable $V := (prof:sleep(200), error());\n"
        + "xquery:fork-join((1 to 8) ! fn() { try { $V } catch * { 'caught' } }, "
        + "{ 'report': true() })?error => count()", 8);

    // circular detection works across threads without deadlocks
    error("declare %basex:lazy variable $a := (prof:sleep(200), $b);\n"
        + "declare %basex:lazy variable $b := (prof:sleep(200), $a);\n"
        + func.args(" (fn() { $a }, fn() { $b })"), CIRCVAR_X);
    query("""
declare %basex:lazy variable $A := (prof:sleep(200), $B);
declare %basex:lazy variable $B := (prof:sleep(200), $C);
declare %basex:lazy variable $C := (prof:sleep(200), $D);
declare %basex:lazy variable $D := (prof:sleep(200), $E);
declare %basex:lazy variable $E := (prof:sleep(200), $F);
declare %basex:lazy variable $F := (prof:sleep(200), $A);
let $errors := xquery:fork-join((
  fn() { $A },
  fn() { $B },
  fn() { $C },
  fn() { $D },
  fn() { $E },
  fn() { $F }
), { 'report': true() })?error?code
return count($errors[local-name-from-QName(.) = 'XQDY0054'])
        """, 6);
    error("declare %basex:lazy variable $V := xquery:fork-join((1 to 2) ! fn() { $V }, "
        + "{ 'parallel': 2 }); $V", CIRCVAR_X);
  }

  /** Test method. */
  @Test public void forEach() {
    final Function func = _XQUERY_FOR_EACH;
    // apply the action to each item in parallel, results in input order
    query(func.args(" 1 to 5", " fn($n) { $n * $n }"), "1\n4\n9\n16\n25");
    query(func.args(" 1 to 100", " data#1") + " => sum()", 5050);
    // positional parameter
    query(func.args(" ('a', 'b', 'c')", " fn($v, $p) { $p || $v }"), "1a\n2b\n3c");
    // an action without parameters is run once per item
    query(func.args(" (1, 2, 3)", " fn() { 'x' }"), "x\nx\nx");
    // results of varying size are concatenated in input order
    query(func.args(" (1, 2, 3)", " fn($n) { 1 to $n }"), "1\n1\n2\n1\n2\n3");
    // options
    query(func.args(" 1 to 3", " fn($n) { $n }", " { 'results': false() }"), "");
    query("count(" + func.args(" 1 to 100", " fn($n) { (1, 2) }", " { 'parallel': 4 }") + ')', 200);
    query(func.args(" (1, 2)", " fn($n) { error() }", " { 'errors': false() }"), "");
    // report mode
    query(func.args(" (1, 2)", " fn($n) { $n }", " { 'report': true() }") + " ! ?value", "1\n2");
    query("exists(" + func.args(" 1", " fn($n) { error() }", " { 'report': true() }") + "?error)",
        true);
    // static type: options are considered
    check(func.args(" (1, 2)", " fn($n) { $n }", " { 'report': true() }"),
        "{\"value\":1}\n{\"value\":2}", type(_XQUERY_FOR_EACH, "map(*)+"));
    check(func.args(" (1, 2)", " fn($n) as xs:integer { $n }", " { 'errors': false() }"),
        "1\n2", type(_XQUERY_FOR_EACH, "xs:integer*"));
    // optimizations
    check(func.args(" ()", " fn($n) { $n }"), "", empty());
    check(func.args(" 1 to " + wrap(2), " fn($n) { $n instance of xs:integer }"), "true\ntrue",
        empty(Instance.class));
    // errors
    error(func.args(" 1", " fn($a, $b, $c) { $a }"), INVARITY_X_X);
    error(func.args(" 1", " 123"), INVTYPE_X);
    error(func.args(" (1, 2)", " fn($n) { error() }"), FUNERR1);
    error(func.args(" 1", " %updating fn($n) { delete node <a/> }"), FUNCUP_X);
  }

  /** Test method. */
  @Test @Timeout(60) public void forkAny() {
    final Function func = _XQUERY_FORK_ANY;
    // single function and empty input
    query(func.args(" true#0"), true);
    query(func.args(" ()"), "");
    // the first function to finish successfully wins
    query(func.args(" (fn() { prof:sleep(30000), 1 }, fn() { 2 })"), 2);
    // a failing branch is ignored if another one succeeds
    query(func.args(" (error#0, fn() { 42 })"), 42);
    // a successful empty sequence is a valid winner
    query(func.args(" (error#0, fn() { () })"), "");
    // all branches fail: an error is raised
    error(func.args(" (error#0, error#0)"), FUNERR1);
    // raised error, not its cause
    error(func.args(" (" + IETF + ", " + IETF + ')'), IETF_INV_X);
    // long-running branches are canceled once the timeout is exceeded
    error(func.args(" (1 to 4) ! fn() { prof:sleep(30000) }", " { 'timeout': 0.1 }"),
        XQUERY_TIMEOUT);
    // a single function with a timeout is canceled, too (no direct-invoke shortcut)
    error(func.args(" fn() { prof:sleep(30000) }", " { 'timeout': 0.1 }"), XQUERY_TIMEOUT);
    // the result is returned after the losing branches have finished
    query("prof:track(" + func.args(" (fn() { Q{java:java.lang.Thread}sleep(xs:long(100)), 1 }, " +
        "fn() { Q{java:java.lang.Thread}sleep(xs:long(500)) })") + ")?time >= 500", true);
    // errors
    error(func.args(" error#0"), FUNERR1);
    error(func.args(" count#1"), INVARITY_X_X);
    error(func.args(" 123"), INVTYPE_X);
    error(func.args(" (%updating fn() { delete node <a/> }, true#0)"), FUNCUP_X);
  }

  /** Test method. */
  @Test @Timeout(60) public void reduce() {
    final Function func = _XQUERY_REDUCE;
    // parallel sum
    query(func.args(" 1 to 100", " 0", " op('+')", " op('+')"), 5050);
    query(func.args(" 1 to 1000", " 0", " op('+')", " op('+')", " { 'parallel': 8 }"), 500500);
    // empty input returns the seed
    query(func.args(" ()", " 42", " op('+')", " op('+')"), 42);
    // single item: the action is applied once to the seed
    query(func.args(" 5", " 0", " op('+')", " op('+')"), 5);
    // a dedicated single-threaded pool yields the same result
    query(func.args(" 1 to 100", " 0", " op('+')", " op('+')", " { 'parallel': 1 }"), 5050);
    // associative string concatenation
    query(func.args(" 1 to 5", " ''", " fn($a, $b) { $a || $b }", " fn($a, $b) { $a || $b }"),
        12345);
    // accumulating a sequence, with the empty sequence as identity
    query(func.args(" 1 to 5", " ()", " fn($a, $b) { ($a, $b) }", " fn($a, $b) { ($a, $b) }"),
        "1\n2\n3\n4\n5");
    // count (per-chunk count, combined by addition)
    query(func.args(" 1 to 1000", " 0", " fn($a, $b) { $a + 1 }", " op('+')"), 1000);
    // optimizations: non-empty input never returns the seed
    check("exists(" + func.args(" (" + wrap(1) + ", " + wrap(2) + ")", " ()",
        " fn($a, $b) { $a, string($b) }", " fn($a, $b) { $a, $b }") + ')', true, root(Bln.class));
    // errors
    error(func.args(" 1 to 10", " 0", " fn($a, $b) { error() }", " op('+')"), FUNERR1);
    error(func.args(" 1 to 4", " 0", " op('+')", " fn($a, $b, $c) { $a }"), INVARITY_X_X);
    error(func.args(" 1 to 4", " 0", " %updating fn($a, $b) { delete node <a/> }", " op('+')"),
        FUNCUP_X);
    // long-running aggregation is cancelled once the timeout is exceeded
    error(func.args(" 1 to 4", " 0", " fn($a, $b) { prof:sleep(30000) }", " op('+')",
        " { 'timeout': 0.1 }"), XQUERY_TIMEOUT);
  }

  /** Test method. */
  @Test public void parse() {
    final Function func = _XQUERY_PARSE;
    // queries
    query(func.args("1") + "/name()", "MainModule");
    query(func.args("1") + "/@updating/string()", false);
    query(func.args("1") + "/QueryPlan/@compiled/string()", false);

    query(func.args("1", " { 'compile': true() }") + "/QueryPlan/@compiled/string()", true);
    query(func.args("1", " { 'plan': false() }") + "/QueryPlan", "");

    final String lib = "module namespace x='x'; declare function x:x() { 1 + 2 };";
    query(func.args(lib) + "/name()", "LibraryModule");
    query(func.args(lib, " { 'compile': true() }") + "/name()", "LibraryModule");
    query(func.args(lib, " { 'optimize': true() }") + "/name()", "LibraryModule");

    // optimization: databases are opened, index rewrites are applied
    execute(new CreateDB(NAME, "<x><a id='i'/></x>"));
    try {
      final String path = "db:get('" + NAME + "')//a[@id = 'i']";
      query("exists(" + func.args(path, " { 'compile': true() }") + "//ValueAccess)", false);
      query("exists(" + func.args(path, " { 'optimize': true() }") + "//ValueAccess)", true);
      query(func.args(path, " { 'optimize': true() }") + "/QueryPlan/@compiled/string()", true);
    } finally {
      execute(new DropDB(NAME));
    }

    // external variables without value
    final String ext = "declare variable $x as xs:integer external; $x + 1";
    query("exists(" + func.args(ext, " { 'compile': true() }") + "//StaticVarRef)", true);
    query("exists(" + func.args(ext, " { 'optimize': true() }") + "//StaticVarRef)", true);
    // global bindings are ignored
    set(MainOptions.BINDINGS, "x=1");
    try {
      query("exists(" + func.args(ext, " { 'compile': true() }") + "//StaticVarRef)", true);
      query("exists(" + func.args(lib, " { 'compile': true() }") + ")", true);
    } finally {
      set(MainOptions.BINDINGS, "");
    }

    // names of static variables and functions
    query(func.args("declare variable $Q{m}v := 1; declare function Q{m}f() { $Q{m}v }; Q{m}f()") +
        "//(StaticVar, StaticVarRef, StaticFunc, StaticFuncCall)/`{ name() } { @name }`",
        "StaticVar $Q{m}v\nStaticFunc Q{m}f\nStaticVarRef $Q{m}v\nStaticFuncCall Q{m}f");
    query(func.args("sort((1, 2), key := fn { . })") + "//FnSort/@arg/string()", "$input, $key");

    query(func.args("delete node <a/>") + "/name()", "MainModule");
    query(func.args("delete node <a/>") + "/@updating/string()", true);

    error(func.args("1+"), EXPECTAFTER_X_X);
    query("\n\ntry {" + func.args("1 +",
        " { 'pass': true() }") + "} catch * { $err:line-number }", 1);

    query("contains(try {" + func.args("1 +",
        " { 'base-uri': 'XXXX', 'pass': true() }") + "} catch * { $err:module }, 'XXXX')",
        true);
    query("declare base-uri 'http://x.x/a/'; try {" + func.args("1 +",
        " { 'base-uri': 'b.xq', 'pass': true() }") + "} catch * { $err:module }",
        "http://x.x/a/b.xq");
    // an inherited base URI is not reported as module
    query("declare base-uri 'http://x.x/a/'; try {" + func.args("1 +",
        " { 'pass': true() }") + "} catch * { $err:module }", "");

    // queries
    query(func.args(" xs:anyURI('src/test/resources/input.xq')") + "/name()", "MainModule");
    query(func.args(" xs:anyURI('src/test/resources/input.xq')") + "/@updating/string()", false);
    error(func.args(" xs:anyURI('src/test/resources/xxx.xq')"), RESWHICH_X);
  }
}
