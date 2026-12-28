package org.basex.query.func;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.cmd.Close;
import org.basex.core.cmd.CreateDB;
import org.basex.io.*;
import org.basex.io.out.*;
import org.basex.query.*;
import org.basex.query.func.unit.*;
import org.basex.query.util.pkg.*;
import org.basex.util.list.*;
import org.junit.jupiter.api.*;

/**
 * Integration tests for the XQUnit test runner: annotations, lifecycle hooks and the
 * structure of the generated test report.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class UnitSuiteTest extends SandboxTest {
  /** Reports every kind of test outcome. */
  @Test public void report() {
    final String doc = run("report",
        "declare %unit:test function _:ok() { unit:assert(true()) };"
      + "declare %unit:test function _:assert-fail() { unit:assert(false(), 'info') };"
      + "declare %unit:test function _:equals() { unit:assert-equals(1, 2) };"
      + "declare %unit:test function _:err() { 1 + <a/> };"
      + "declare %unit:test function _:fail() { unit:fail('boom') };"
      + "declare %unit:test('expected', 'FORG0001') function _:expected() { 1 + <a/> };"
      + "declare %unit:test('expected', 'FOAR0001', 'FORG0001') function _:multi() { 1 + <a/> };"
      + "declare %unit:test('expected', 'FORG0001') function _:not-raised() { () };"
      + "declare %unit:test %unit:ignore('skip') function _:skipped() { () };"
      + "declare %unit:test %unit:timeout(0.1) function _:timeout() { prof:sleep(2000) };");

    // aggregated counts
    query(doc + "/testsuites/testsuite/@tests/data()", 10);
    query(doc + "//testsuite/@failures/data()", 4);
    query(doc + "//testsuite/@errors/data()", 2);
    query(doc + "//testsuite/@skipped/data()", 1);
    query("count(" + doc + "//testcase)", 10);

    // passed tests carry neither failure nor error
    query("count(" + doc + "//testcase[@name = ('ok', 'expected', 'multi')]/(failure | error))", 0);

    // assertion failures and unit:fail are reported as failures, with their info
    query("count(" + doc + "//testcase[@name = ('assert-fail', 'fail', 'not-raised')]/failure)", 3);
    query(doc + "//testcase[@name = 'assert-fail']/failure/info/data()", "info");
    query(doc + "//testcase[@name = 'not-raised']/failure/expected/data()", "err:FORG0001");

    // assert-equals reports the returned and expected items
    query("exists(" + doc + "//testcase[@name = 'equals']/failure/returned)", true);
    query("exists(" + doc + "//testcase[@name = 'equals']/failure/expected)", true);

    // uncaught errors and timeouts are reported as errors
    query(doc + "//testcase[@name = 'err']/error/@type/data()", "FORG0001");
    query(doc + "//testcase[@name = 'timeout']/error/@type/data()", "unit:timeout");

    // skipped tests carry the ignore message
    query(doc + "//testcase[@name = 'skipped']/@skipped/data()", "skip");
  }

  /** Results with positions. */
  @Test public void remarks() {
    final IOFile file = new IOFile(sandbox(), "remarks.xqm");
    write(file, "module namespace _ = '_';\n" +
      "declare %unit:test function _:ok() { () };\n" +
      "declare %unit:test function _:equals() {\n" +
      "  unit:assert-equals(1, 2) };\n" +
      "declare %unit:test('expected', 'FORG0001') function _:none() { () };\n" +
      "declare %unit:test('expected', 'FORG0001') function _:code() { 1 + <a/> };\n" +
      "declare %unit:test %unit:ignore function _:ignore() { 1 + <a/> };");
    final org.basex.core.cmd.Test test = new org.basex.core.cmd.Test(file.path());
    // repeated runs return the same results
    for(int r = 0; r < 2; r++) {
      test.run(context, new ArrayOutput());
      final StringBuilder sb = new StringBuilder();
      for(final QueryInfo.Remark remark : test.suite.remarks) {
        assertEquals(file.path(), remark.info().path());
        sb.append(remark.info().line()).append(remark.severity() == Severity.ERROR ? " ! " : " ").
          append(remark.message()).append('\n');
      }
      assertEquals("2 OK\n3 ! Item 1: 2 expected, 1 found.\n4 ! Item 1: 2 expected, 1 found.\n" +
        "5 ! err:FORG0001 expected.\n6 OK\n", sb.toString());
    }
    // syntax errors
    write(file, "module namespace _ = '_';\ndeclare %unit:test function _:x() { + };");
    test.run(context, new ArrayOutput());
    assertEquals(1, test.suite.remarks.size());
    assertEquals(2, test.suite.remarks.getFirst().info().line());
  }

  /** Profiled function calls of several test modules. */
  @Test public void profile() {
    final IOFile dir = new IOFile(sandbox(), "profile");
    assertTrue(dir.md());
    write(new IOFile(dir, "lib.xqm"), "module namespace lib = 'lib';\n" +
      "declare function lib:used() { 1 };\n" +
      "declare function lib:unused() { 1 };");
    for(final String name : new String[] { "a", "b" }) {
      write(new IOFile(dir, name + ".xqm"), "module namespace _ = '_';\n" +
        "import module namespace lib = 'lib' at 'lib.xqm';\n" +
        "declare %unit:test function _:t1() { lib:used() };\n" +
        "declare %unit:test function _:t2() { lib:used() };\n" +
        "declare %unit:test %unit:ignore function _:t3() { lib:unused() };");
    }
    final org.basex.core.cmd.Test test = new org.basex.core.cmd.Test(dir.path());
    set(MainOptions.PROFILE, true);
    try {
      test.run(context, new ArrayOutput());
    } finally {
      set(MainOptions.PROFILE, false);
    }
    final TreeSet<String> remarks = new TreeSet<>();
    for(final QueryInfo.Remark remark : test.suite.remarks) {
      remarks.add(new IOFile(remark.info().path()).name() + '/' + remark.info().line() + ": " +
        remark.message().replaceAll(", .*", ""));
    }
    assertEquals("[a.xqm/3: 1 call, a.xqm/3: OK, a.xqm/4: 1 call, a.xqm/4: OK, " +
      "a.xqm/5: Not called, b.xqm/3: 1 call, b.xqm/3: OK, b.xqm/4: 1 call, b.xqm/4: OK, " +
      "b.xqm/5: Not called, lib.xqm/2: 4 calls, lib.xqm/3: Not called]", remarks.toString());

    // no profiling
    test.run(context, new ArrayOutput());
    assertEquals(4, test.suite.remarks.size());
  }

  /** Differences between expected and returned values. */
  @Test public void differences() {
    // different start, middle, end
    difference("'abc'", "'xbc'", "\"", "xbc\"", "abc\"");
    difference("'abc'", "'axc'", "\"a", "xc\"", "bc\"");
    difference("'abc'", "'ab'", "\"ab", "\"", "c\"");
    // long values
    final String a50 = "a".repeat(50), b100 = "b".repeat(100);
    difference("'" + a50 + "1" + b100 + "'", "'" + a50 + "2'",
      Text.DOTS + a50.substring(10), "2\"", "1" + b100.substring(21) + Text.DOTS);
    // values are not shortened before they are compared
    difference("map:build(1 to 1000)", "map:put(map:build(1 to 1000), 1000, 0)",
      Text.DOTS + "95,996:996,997:997,998:998,999:999,1000:", "0}", "1000}");
    // characters outside the BMP, whitespace
    difference("'&#x1F600;&#x1F601;'", "'&#x1F600;&#x1F602;'", "\"\uD83D\uDE00",
      "\uD83D\uDE02\"", "\uD83D\uDE01\"");
    difference("'a&#xa;&#x9;b'", "'a&#xa;&#x9;c'", "\"a&#xA;&#x9;", "c\"", "b\"");
    difference("<a>&#xa;1</a>", "<a>&#xa;2</a>", "<a>&#xA;", "2</a>", "1</a>");
    difference("'&#xd;1'", "'&#xd;2'", "\"&#xD;", "2\"", "1\"");
    difference("<a>&#xd;1</a>", "<a>&#xd;2</a>", "<a>&#xD;", "2</a>", "1</a>");
    // nodes, different types, missing values
    difference("<a><b>1</b></a>", "<a><b>2</b></a>", "<a><b>", "2</b></a>", "1</b></a>");
    difference("1", "'1'", "", "\"1\"", "1");
    difference("xs:untypedAtomic('1')", "xs:anyURI('2')", "\"", "2\"", "1\"");
    difference("(1, 2)", "1", "", "()", "2");
    difference("()", "1", "", "1", "()");
    // identical representations
    difference("<a/>", "document { <a/> }", "<a/>", " (document-node())", " (element())");

    // several tests, other failures
    final IOFile file = new IOFile(sandbox(), "differences.xqm");
    write(file, "module namespace _ = '_';\n" +
      "declare %unit:test function _:a() { unit:assert-equals(1, 2) };\n" +
      "declare %unit:test function _:b() { unit:assert(false()) };\n" +
      "declare %unit:test function _:c() { error() };\n" +
      "declare %unit:test function _:d() { unit:assert-equals(1, 1) };\n" +
      "declare %unit:test('expected', 'unit:fail') function _:e() { unit:assert-equals(1, 2) };\n" +
      "declare %unit:test function _:f() { unit:assert-equals(3, 4) };");
    final org.basex.core.cmd.Test cmd = new org.basex.core.cmd.Test(file.path());
    cmd.run(context);
    final StringBuilder sb = new StringBuilder();
    for(final Difference diff : cmd.suite.differences) {
      sb.append(diff.name).append(' ').append(diff.info.line()).append(' ');
    }
    assertEquals("_:a 2 _:f 7 ", sb.toString());
  }

  /**
   * Checks the difference between two values.
   * @param returned returned value
   * @param expected expected value
   * @param start common characters
   * @param exp expected characters
   * @param ret returned characters
   */
  private static void difference(final String returned, final String expected, final String start,
      final String exp, final String ret) {
    final IOFile file = new IOFile(sandbox(), "difference.xqm");
    write(file, "module namespace _ = '_'; declare %unit:test function _:t() { " +
      "unit:assert-equals(" + returned + ", " + expected + ") };");
    final org.basex.core.cmd.Test cmd = new org.basex.core.cmd.Test(file.path());
    cmd.run(context);
    assertEquals(1, cmd.suite.differences.size(), cmd.info());
    final Difference diff = cmd.suite.differences.getFirst();
    assertEquals(start, diff.start);
    assertEquals(exp, diff.expected);
    assertEquals(ret, diff.returned);
  }

  /** Runs tests declared in a main module, which are not reachable from its main expression. */
  @Test public void mainModule() {
    final IOFile main = new IOFile(sandbox(), "main.xq");
    write(main, "declare %unit:test function local:t() { unit:assert(true()) }; ()");
    final ArrayOutput ao = new ArrayOutput();
    new org.basex.core.cmd.Test(main.path()).run(context, ao);
    final IOFile report = new IOFile(sandbox(), "main.xml");
    write(report, ao.toString());
    final String doc = "doc('" + report.url() + "')";
    query(doc + "//testsuite/@tests/data()", 1);
    query("count(" + doc + "//testcase/(failure | error))", 0);
  }

  /** Lifecycle hooks fire, and in the correct order. */
  @Test public void lifecycle() {
    final String doc = run("lifecycle",
        "declare %unit:before-module function _:bm() { store:put('log', 'M') };"
      + "declare %unit:before function _:b() { store:put('log', store:get('log') || 'B') };"
      + "declare %unit:test function _:t() { unit:assert(store:get('log') = 'MB') };"
      + "declare %unit:after function _:a() { store:put('log', store:get('log') || 'A') };"
      + "declare %unit:after-module function _:am() "
      + "  { store:put('log', store:get('log') || 'X') };");

    // the test passed: before-module and before ran, in order, before the test
    query("count(" + doc + "//testcase/(failure | error))", 0);
    // full order, including after and after-module (inspected after the run)
    query("store:get('log')", "MBAX");
  }

  /** Errors in initializing functions are reported as test-init errors. */
  @Test public void initError() {
    final String doc = run("init",
        "declare %unit:before-module function _:init() { 1 + <a/> };"
      + "declare %unit:test function _:t() { unit:assert(true()) };");

    // no test was run; a testinit error was reported instead
    query(doc + "//testsuite/@tests/data()", 0);
    query(doc + "//testsuite/@errors/data()", 1);
    query(doc + "//testinit/@name/data()", "init");
    query(doc + "//testinit/error/@type/data()", "FORG0001");
  }

  /** Reports database nodes after the database has been closed. */
  @Test public void dbNodes() {
    execute(new CreateDB(NAME, "<x><a>A</a><b>B</b></x>"));
    execute(new Close());
    final String db = "db:get('" + NAME + "')";
    final String doc = run("dbnodes",
        "declare %unit:test function _:equals() { unit:assert-equals(" + db + "//a, ()) };"
      + "declare %unit:test function _:fail() { unit:fail(" + db + "//b) };");

    query(doc + "//testcase[@name = 'equals']/failure/returned/a/data()", "A");
    query(doc + "//testcase[@name = 'fail']/failure/info/b/data()", "B");
  }

  /** Reports errors and failures with function items and JNodes. */
  @Test public void items() {
    final String doc = run("items",
        "declare %unit:test function _:err() { error(xs:QName('_:e'), 'x', fn() { 1 }) };"
      + "declare %unit:test function _:equals() { "
      + "  unit:assert-equals({ 'a': true#0 }, { 'a': false#0 }) };"
      + "declare %unit:test function _:focus() { 1 ! unit:assert-equals(fn() { . }, 2) };"
      + "declare %unit:test function _:jnode() { "
      + "  unit:assert-equals(jtree({ 'a': (1, 2) })/a, 3) };"
      + "declare %unit:test function _:inline() { unit:assert-equals(fn($x) { $x }, 1) };");

    query(doc + "//testcase[@name = 'err']/error/@type/data()", "Q{_}e");
    query("exists(" + doc + "//testcase[@name = 'equals']/failure)", true);
    query("exists(" + doc + "//testcase[@name = 'focus']/failure)", true);
    query(doc + "//testcase[@name = 'jnode']/failure/returned/@type/data()", "jnode()");
    query(doc + "//testcase[@name = 'jnode']/failure/returned/data()", "jtree(\"a\": (1 to 2))");
    query("contains(" + doc + "//testcase[@name = 'inline']/failure/returned, '$x_')", false);
  }

  /** Imported modules that are changed by a function are parsed again. */
  @Test public void changedModule() {
    final IOFile lib = new IOFile(sandbox(), "changed-lib.xqm");
    final String code = "module namespace lib = 'lib'; declare function lib:f() { 1 };";
    write(lib, code);
    assertTrue(lib.file().setLastModified(1000000));
    final String doc = run("changed", "import module namespace lib = 'lib' at '" + lib.name() + "';"
      + "declare %unit:before-module function _:init() { "
      + Function._FILE_WRITE_TEXT.args(lib.path(), code.replace("1", "2")) + " };"
      + "declare %unit:test function _:t() { unit:assert-equals(lib:f(), 2) };");

    query("count(" + doc + "//testcase)", 1);
    query("count(" + doc + "//testcase/(failure | error))", 0);
  }

  /** Modules imported by several test modules. */
  @Test public void sharedModules() {
    final String imprt = "import module namespace lib = 'lib' at '../lib.xqm';";
    final String test1 = imprt + "declare %unit:test function _:t1() { "
      + "unit:assert-equals(lib:f(), 1) };", test2 = test1.replace("t1", "t2");
    final String code = "declare variable $lib:v := 1; declare function lib:f() { $lib:v };";
    suite("shared", 2, 0, "module namespace lib = 'lib';" + code, test1, test2);
    // cyclic imports: the first module is also imported by the second one
    suite("cyclic", 3, 0, "module namespace lib = 'lib';"
      + "import module namespace _ = '_' at 'tests/a.xqm';" + code, test1, test2);
    // errors in imported module
    suite("errors", 0, 2, "module namespace lib = 'lib'; declare function lib:f() { + };",
      test1, test2);
  }

  /**
   * Modules that import a library with a JAR file.
   * @throws QueryException query exception
   */
  @Test public void sharedJar() throws QueryException {
    final RepoManager repo = new RepoManager(context);
    repo.install("src/test/resources/repo/hello.jar");
    final String test = "import module namespace lib = 'lib' at '../lib.xqm';"
      + "declare %unit:test function _:t() { unit:assert-equals(lib:f(), 'Hello A') };";
    suite("shared-jar", 2, 0, "module namespace lib = 'lib';"
      + "import module namespace h = 'http://basex.org/modules/hello';"
      + "declare function lib:f() { h:hello('A') };", test, test);
    // the file can only be deleted if its class loaders have been closed
    repo.delete("org.basex.modules.hello");
    assertFalse(new IOFile(context.soptions.repoPath(), "org/basex/modules/Hello.jar").exists());
  }

  /** Modules that import a library with a Java module. */
  @Test public void sharedJava() {
    final String test = "import module namespace lib = 'lib' at '../lib.xqm';"
      + "declare %unit:test function _:t() { unit:assert-equals(lib:f(), 1) };";
    suite("shared-java", 2, 0, "module namespace lib = 'lib';"
      + "import module namespace qm = 'java:org.basex.query.func.QueryModuleTest';"
      + "declare function lib:f() { count(function-lookup(xs:QName('qm:fast'), 1)) };",
      test, test);
  }

  /** Global variables of a library are evaluated once if the library cannot be shared. */
  @Test public void sharedVariable() {
    final IOFile root = new IOFile(sandbox(), "shared-variable");
    // unknown function: declared by another module with the same URI
    write(new IOFile(root, "b.xqm"), "module namespace b = 'b';"
      + "import module namespace a = 'a' at 'a.xqm';"
      + "declare variable $b:v := random:uuid(); declare function b:f() { a:k() };");
    write(new IOFile(root, "a.xqm"), "module namespace a = 'a';");
    write(new IOFile(root, "k.xqm"), "module namespace a = 'a'; declare function a:k() { 1 };");
    for(final IOFile file : root.children()) assertTrue(file.file().setLastModified(1000000));

    final String test = "import module namespace b = 'b' at '../b.xqm';"
      + "import module namespace a = 'a' at '../k.xqm';"
      + "import module namespace lib = 'lib' at '../lib.xqm';"
      + "declare %unit:test function _:t() { unit:assert-equals(lib:v(), $b:v) };";
    suite("shared-variable", 2, 0, "module namespace lib = 'lib';"
      + "import module namespace b = 'b' at 'b.xqm'; import module namespace a = 'a' at 'k.xqm';"
      + "declare function lib:v() { $b:v };", test, test);
  }

  /** Shared modules that are changed by a function are parsed again. */
  @Test public void changedSharedModule() {
    final String imprt = "import module namespace lib = 'lib' at '../lib.xqm';";
    final String code = "module namespace lib = 'lib'; declare function lib:f() { 1 };";
    final String changed = code.replace("function lib:f() { 1", "%unit:test function lib:g() { 2");
    final IOFile lib = new IOFile(sandbox(), "changed-shared/lib.xqm");
    // the moved file is newer or older than the original library
    for(final int ts : new int[] { 2000000, 500000 }) {
      final IOFile file = new IOFile(sandbox(), "changed.xqm");
      write(file, changed);
      assertTrue(file.file().setLastModified(ts));
      // second module: calls a function that does not exist in the original library
      // third module: can be parsed with the original library, which contains no tests
      suite("changed-shared", 5, 0, code,
        imprt + "declare %unit:test function _:t() { unit:assert-equals(lib:f(), 1) };"
        + "declare %unit:after-module function _:am() { "
        + Function._FILE_MOVE.args(file.path(), lib.path()) + " };",
        imprt + "declare %unit:test function _:t() { unit:assert-equals(lib:g(), 2) };",
        imprt + "declare %unit:test function _:t() { () };");
    }
  }

  /** Base URIs of a library that is imported via different paths. */
  @Test public void sharedPaths() {
    // different spellings (identical on case-insensitive file systems)
    final IOFile root = new IOFile(sandbox(), "shared-paths");
    write(new IOFile(root, "lib.xqm"), "");
    final String other = new IOFile(root, "LIB.xqm").exists() ? "LIB.xqm" : "lib.xqm";
    final StringList tests = new StringList();
    for(final String name : new String[] { "lib.xqm", other, "lib.xqm" }) {
      tests.add("import module namespace lib = 'lib' at '../" + name + "';"
        + "declare %unit:test function _:t() { "
        + "unit:assert-equals(file:name(lib:uri()), '" + name + "') };");
    }
    suite("shared-paths", 3, 0, "module namespace lib = 'lib';"
      + "declare function lib:uri() { static-base-uri() };", tests.finish());
  }

  /**
   * Runs test modules that import the same library.
   * @param name name of directory
   * @param tests expected number of tests
   * @param errors expected number of errors
   * @param lib library module
   * @param modules bodies of the test modules (without namespace declaration)
   */
  private static void suite(final String name, final int tests, final int errors, final String lib,
      final String... modules) {
    final IOFile root = new IOFile(sandbox(), name), dir = new IOFile(root, "tests");
    final IOFile library = new IOFile(root, "lib.xqm");
    write(library, lib);
    assertTrue(library.file().setLastModified(1000000));
    char file = 'a';
    for(final String body : modules) {
      final IOFile module = new IOFile(dir, file++ + ".xqm");
      write(module, "module namespace _ = '_'; " + body);
      assertTrue(module.file().setLastModified(1000000));
    }
    final org.basex.core.cmd.Test cmd = new org.basex.core.cmd.Test(dir.path());
    cmd.run(context, new ArrayOutput());
    final String remarks = cmd.suite.remarks.toString();
    assertEquals(0, cmd.suite.failures, remarks);
    assertEquals(errors, cmd.suite.errors, remarks);
    assertEquals(tests, cmd.suite.tests, remarks);
  }

  /**
   * Runs a unit test module and returns a {@code doc(...)} accessor for its serialized report.
   * @param name base file name
   * @param module module body (without namespace declaration)
   * @return doc() expression addressing the report
   */
  private static String run(final String name, final String module) {
    final IOFile mod = new IOFile(sandbox(), name + ".xqm");
    write(mod, "module namespace _ = '_'; " + module);
    // templates are not created for files that may still be modified
    assertTrue(mod.file().setLastModified(1000000));
    final ArrayOutput ao = new ArrayOutput();
    new org.basex.core.cmd.Test(mod.path()).run(context, ao);
    final IOFile report = new IOFile(sandbox(), name + ".xml");
    write(report, ao.toString());
    return "doc('" + report.url() + "')";
  }
}
