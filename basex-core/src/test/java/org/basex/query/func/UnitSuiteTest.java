package org.basex.query.func;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;

import org.basex.*;
import org.basex.core.cmd.Close;
import org.basex.core.cmd.CreateDB;
import org.basex.io.*;
import org.basex.io.out.*;
import org.basex.query.*;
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

  /**
   * Results with positions.
   * @throws IOException I/O exception
   */
  @Test public void remarks() throws IOException {
    final IOFile file = new IOFile(sandbox(), "remarks.xqm");
    file.write("module namespace _ = '_';\n" +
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
      for(final QueryInfo.Remark remark : test.remarks()) {
        assertEquals(file.path(), remark.info().path());
        sb.append(remark.info().line()).append(remark.error() ? " ! " : " ").
          append(remark.message()).append('\n');
      }
      assertEquals("2 OK\n3 ! Item 1: 2 expected, 1 found.\n4 ! Item 1: 2 expected, 1 found.\n" +
        "5 ! err:FORG0001 expected.\n6 OK\n", sb.toString());
    }
    // syntax errors
    file.write("module namespace _ = '_';\ndeclare %unit:test function _:x() { + };");
    test.run(context, new ArrayOutput());
    assertEquals(1, test.remarks().size());
    assertEquals(2, test.remarks().getFirst().info().line());
  }

  /**
   * Runs tests declared in a main module, which are not reachable from its main expression.
   * @throws IOException I/O exception
   */
  @Test public void mainModule() throws IOException {
    final IOFile main = new IOFile(sandbox(), "main.xq");
    main.write("declare %unit:test function local:t() { unit:assert(true()) }; ()");
    final ArrayOutput ao = new ArrayOutput();
    new org.basex.core.cmd.Test(main.path()).run(context, ao);
    final IOFile report = new IOFile(sandbox(), "main.xml");
    report.write(ao.finish());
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

  /**
   * Imported modules that are changed by a function are parsed again.
   * @throws IOException I/O exception
   */
  @Test public void changedModule() throws IOException {
    final IOFile lib = new IOFile(sandbox(), "changed-lib.xqm");
    final String code = "module namespace lib = 'lib'; declare function lib:f() { 1 };";
    lib.write(code);
    assertTrue(lib.file().setLastModified(1000000));
    final String doc = run("changed", "import module namespace lib = 'lib' at '" + lib.name() + "';"
      + "declare %unit:before-module function _:init() { "
      + Function._FILE_WRITE_TEXT.args(lib.path(), code.replace("1", "2")) + " };"
      + "declare %unit:test function _:t() { unit:assert-equals(lib:f(), 2) };");

    query("count(" + doc + "//testcase)", 1);
    query("count(" + doc + "//testcase/(failure | error))", 0);
  }

  /**
   * Runs a unit test module and returns a {@code doc(...)} accessor for its serialized report.
   * @param name base file name
   * @param module module body (without namespace declaration)
   * @return doc() expression addressing the report
   */
  private static String run(final String name, final String module) {
    try {
      final IOFile mod = new IOFile(sandbox(), name + ".xqm");
      mod.write("module namespace _ = '_'; " + module);
      // templates are not created for files that may still be modified
      assertTrue(mod.file().setLastModified(1000000));
      final ArrayOutput ao = new ArrayOutput();
      new org.basex.core.cmd.Test(mod.path()).run(context, ao);
      final IOFile report = new IOFile(sandbox(), name + ".xml");
      report.write(ao.finish());
      return "doc('" + report.url() + "')";
    } catch(final IOException ex) {
      throw new RuntimeException(ex);
    }
  }
}
