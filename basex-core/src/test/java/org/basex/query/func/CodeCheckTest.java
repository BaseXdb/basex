package org.basex.query.func;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.*;
import org.basex.io.*;
import org.basex.query.QueryInfo.*;
import org.basex.query.func.inspect.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for checking the XQuery files of a project.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CodeCheckTest extends SandboxTest {
  /** Paths of the created files. */
  private final TreeSet<String> paths = new TreeSet<>();

  /** Unknown and known functions. */
  @Test public void functions() {
    check("a.xq", "count(1), map:size({}), xs:integer('1'), Q{java.lang.Math}abs(1), (1 => abs())");
    check("a.xq", "coun(1), fetch:xml(1), local:f()",
      "1/1 error Unknown function: coun (maybe: count).",
      "1/10 error Unknown function: fetch:xml.", "1/24 error Unknown function: local:f.");
    check("a.xq", "declare function local:abcd() { 1 }; local:abce()",
      "1/38 error Unknown function: local:abce (maybe: local:abcd).");
    check("a.xq", "count(1, 2, 3)",
      "1/1 error fn:count(input): 3 arguments supplied, 1 expected.");
    check("a.xq", "xs:integer(1, 2)",
      "1/1 error xs:integer(value?): 2 arguments supplied, 0 or 1 expected.");
    check("a.xq", "concat(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)");
    check("a.xq", "count#0_1");
    check("a.xq", "count#99999999999", "1/7 error Value out of range: 99999999999.");
    check("a.xq", "x:f()", "1/1 error Namespace prefix not declared: x.");
  }

  /** Number of arguments. */
  @Test public void arguments() {
    check("a.xq", "declare function local:f($a, $b := 1) { 1 }; " +
      "local:f(1), local:f(1, 2), local:f(b := 1, a := 2)");
    check("a.xq", "declare function local:f($a) { 1 }; local:f()",
      "1/37 error local:f(a): No argument supplied for parameter a.");
    check("a.xq", "declare record r(a, b := 1); declare type t as xs:integer; r(1), r(1, 2), t(1)");
    check("a.xq", "declare record r(a); declare type t as r; t(1)",
      "1/43 error Unknown function: t.");
    check("a.xq", "declare record r(a); r(1, 2)",
      "1/22 error r(a): 2 arguments supplied, 1 expected.");
    check("a.xq", "declare record r(a); declare record s extends r(b); s(1, 2)");
  }

  /** Variables. */
  @Test public void variables() {
    check("a.xq", "declare variable $a := 1; let $b := $a return ($b, fn($c) { $c }), " +
      "try { 1 } catch * { $err:code }");
    check("a.xq", "declare variable $abcd := 1; $abce, $abcd",
      "1/30 error Undeclared variable: $abce (maybe: $abcd).");
  }

  /** Types. */
  @Test public void types() {
    check("a.xq", "1 instance of xs:foo, coun(1)", "1/15 error Unknown type: xs:foo.",
      "1/23 error Unknown function: coun (maybe: count).");
  }

  /** Imported modules. */
  @Test public void imports() {
    file("dir/m.xqm", "module namespace m = 'm'; declare function m:f() { m:g() };\n" +
      "declare %private function m:g() { 1 }; declare variable $m:v := 1;");
    final String imprt = "import module namespace m = 'm' at 'dir/m.xqm'; ";
    check("a.xq", imprt + "m:f(), $m:v");
    check("a.xq", imprt + "m:f(), m:g(), $m:w, m:h()", "1/56 error Function not visible: m:g.",
      "1/63 error Undeclared variable: $m:w.", "1/69 error Unknown function: m:h.");
    // module is not imported
    check("a.xq", "declare namespace m = 'm'; m:f(), $m:v",
      "1/28 error Unknown function: m:f.", "1/35 error Undeclared variable: $m:v.");
    // unknown files
    check("a.xq", "import module namespace m = 'm' at 'unknown.xqm'; m:f(1, 2, 3)",
      "1/29 error Cannot retrieve module: " + new IOFile(sandbox(), "unknown.xqm").path() + '.');
    check("a.xq", "import module namespace x = 'x'; x:f(), $x:v",
      "1/29 error Module not found: x.");
  }

  /** Errors of imported modules are reported once. */
  @Test public void importedErrors() {
    for(final String body : new String[] { "1 +", "m:g()" }) {
      file("m.xqm", "module namespace m = 'm'; declare function m:f() { " + body + " };");
      final String imprt = "import module namespace m = 'm' at 'm.xqm'; m:f()";
      check("a.xq", imprt);
      check("b.xq", Prop.CASE ? imprt : imprt.replace("m.xqm", "M.xqm"));
      assertEquals(1, problems("m.xqm").size(), body);
      // modules that are not part of the project
      paths.remove(new IOFile(sandbox(), "m.xqm").path());
      assertEquals(1, problems("m.xqm").size(), body);
    }
  }

  /** Messages for a module that depend on the other modules of the importing file. */
  @Test public void missingImport() {
    file("x.xqm", "module namespace x = 'x'; declare function x:g() { 1 };");
    file("m.xqm", "module namespace m = 'm'; declare namespace x = 'x'; " +
      "declare function m:f() { x:g() };");
    check("a.xq", "import module namespace x = 'x' at 'x.xqm'; " +
      "import module namespace m = 'm' at 'm.xqm'; m:f()");
    assertEquals(1, problems("m.xqm").size());
  }

  /** Imported modules, declared base URI. */
  @Test public void baseUri() {
    file("lib/m.xqm", "module namespace m = 'm'; declare function m:f() { 1 };");
    file("n.xqm", "module namespace n = 'n'; declare function n:f() { 1 };");
    final String m = "import module namespace m = 'm' at 'm.xqm'; ";
    for(final String uri : new String[] { "lib/", "lib/x.xq", "lib/." }) {
      final String base = "declare base-uri '" + uri + "'; ";
      check("a.xq", base + m + "m:f()");
      check("a.xq", base + "import module namespace n = 'n' at '../n.xqm'; n:f()");
    }
    check("a.xq", "declare base-uri 'lib/'; " + m + "m:g()",
      "1/70 error Unknown function: m:g.");
    check("a.xq", "declare base-uri 'lib/'; import module namespace n = 'n' at 'n.xqm'; n:f()",
      "1/54 error Cannot retrieve module: " + new IOFile(sandbox(), "lib/n.xqm").path() + '.');
  }

  /** Circular imports, unused functions. */
  @Test public void hints() {
    file("a.xqm", "module namespace a = 'a'; import module namespace b = 'b' at 'b.xqm'; " +
      "declare function a:f() { b:f() };");
    check("b.xqm", "module namespace b = 'b'; import module namespace a = 'a' at 'a.xqm'; " +
      "declare function b:f() { 1 }; declare %rest:path('') function b:g() { 1 };",
      "1/27 info Circular import: a");
    paths.clear();
    check("c.xqm", "module namespace c = 'c'; declare function c:f() { 1 };",
      "1/44 info Function is not used: c:f");
    check("c.xqm", "module namespace c = 'c'; declare updating function c:f() { () }; " +
      "declare %updating function c:g() { () };", "1/53 info Function is not used: c:f",
      "1/94 info Function is not used: c:g");
  }

  /** Syntax errors. */
  @Test public void errors() {
    check("a.xq", "1 +", "1/4 error Expecting expression after '+'.");
    // all errors are reported
    file("a.xq", "let $a := return 1, let $b := return coun(1)");
    assertEquals(2, problems("a.xq").size());
    // file that does not exist
    paths.add(new IOFile(sandbox(), "missing.xq").path());
    assertEquals(1, problems("missing.xq").size());
  }

  /**
   * Creates and checks a file.
   * @param name file name
   * @param query query
   * @param problems expected problems
   */
  private void check(final String name, final String query, final String... problems) {
    file(name, query);
    assertEquals(List.of(problems), problems(name), query);
  }

  /**
   * Creates a file.
   * @param name file name
   * @param query query
   */
  private void file(final String name, final String query) {
    final IOFile file = new IOFile(sandbox(), name);
    write(file, query);
    paths.add(file.path());
  }

  /**
   * Checks all files and returns the problems of a single file.
   * @param name file name
   * @return problems
   */
  private List<String> problems(final String name) {
    final String path = new IOFile(sandbox(), name).path();
    return CodeCheck.check(paths, context).stream().filter(p -> IO.equals(p.info().path(), path)).
      map(CodeCheckTest::string).toList();
  }

  /**
   * Returns a string representation of a problem.
   * @param problem problem
   * @return string
   */
  private static String string(final Remark problem) {
    return problem.info().line() + "/" + problem.info().column() + ' ' +
      Enums.string(problem.severity()) + ' ' + problem.message();
  }
}
