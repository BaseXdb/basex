package org.basex.query.func;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.*;
import org.basex.io.*;
import org.basex.query.func.inspect.*;
import org.basex.query.func.inspect.CodeCheck.*;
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
    // names that are also declared by the query with the checks
    check("a.xq", "key(<a/>), keyx(<a/>), similar('a', 'b')",
      "1/1 error Unknown function: key#1", "1/12 error Unknown function: keyx#1",
      "1/24 error Unknown function: similar#2");
    check("a.xq", "counts(1), fetch:xml(1), local:f()",
      "1/1 error Unknown function: counts#1", "1/12 error Unknown function: fetch:xml#1",
      "1/26 error Unknown function: local:f#0");
    check("a.xq", "declare function local:abc() { 1 }; local:abd()",
      "1/37 error Unknown function: local:abd#0 (maybe: abc)");
    check("a.xq", "count(1, 2, 3)", "1/1 error count: 3 arguments supplied, 1 expected");
    check("a.xq", "x:f(), $x:v", "1/1 error Unknown namespace prefix: x:f",
      "1/9 error Unknown namespace prefix: $x:v");
  }

  /** Number of arguments. */
  @Test public void arguments() {
    check("a.xq", "declare function local:f($a, $b := 1) { 1 }; " +
      "local:f(1), local:f(1, 2), local:f(b := 1, a := 2)");
    check("a.xq", "declare function local:f($a) { 1 }; local:f()",
      "1/37 error local:f: 0 arguments supplied, 1 expected");
    check("a.xq", "declare record r(a, b := 1); declare type t as r; r(1), r(1, 2), t(), t(1)");
    check("a.xq", "declare record r(a); r(1, 2)", "1/22 error r: 2 arguments supplied, 1 expected");
    check("a.xq", "declare record r(a); declare record s extends r(b); s(1, 2)");
  }

  /** Variables. */
  @Test public void variables() {
    check("a.xq", "declare variable $a := 1; let $b := $a return ($b, fn($c) { $c }), " +
      "try { 1 } catch * { $err:code }");
    check("a.xq", "declare variable $abc := 1; $abd, $abc",
      "1/30 error Unknown variable: $abd (maybe: abc)");
  }

  /** Imported modules. */
  @Test public void imports() {
    file("dir/m.xqm", "module namespace m = 'm'; declare function m:f() { m:g() };\n" +
      "declare %private function m:g() { 1 }; declare variable $m:v := 1;");
    final String imprt = "import module namespace m = 'm' at 'dir/m.xqm'; ";
    check("a.xq", imprt + "m:f(), $m:v");
    check("a.xq", imprt + "m:f(), m:g(), $m:w, m:h()", "1/56 error m:g is private",
      "1/64 error Unknown variable: $m:w",
      "1/69 error Unknown function: m:h#0");
    // module is not imported
    check("a.xq", "declare namespace m = 'm'; m:f(), $m:v", "1/28 error Missing import: m:f",
      "1/36 error Unknown variable or missing import: $m:v");
    // unknown files
    check("a.xq", "import module namespace m = 'm' at 'unknown.xqm'; m:f(1, 2, 3)",
      "1/1 error File does not exist: unknown.xqm");
    check("a.xq", "import module namespace x = 'x'; x:f(), $x:v");
  }

  /** Circular imports, unused functions. */
  @Test public void hints() {
    file("a.xqm", "module namespace a = 'a'; import module namespace b = 'b' at 'b.xqm'; " +
      "declare function a:f() { b:f() };");
    check("b.xqm", "module namespace b = 'b'; import module namespace a = 'a' at 'a.xqm'; " +
      "declare function b:f() { 1 }; declare %rest:path('') function b:g() { 1 };",
      "1/27 info Circular import: a.xqm");
    paths.clear();
    check("c.xqm", "module namespace c = 'c'; declare function c:f() { 1 };",
      "1/44 info Function is not used: c:f#0");
    check("c.xqm", "module namespace c = 'c'; declare updating function c:f() { () }; " +
      "declare %updating function c:g() { () };", "1/53 info Function is not used: c:f#0",
      "1/94 info Function is not used: c:g#0");
  }

  /** Errors, additional checks. */
  @Test public void additional() {
    check("a.xq", "1 +", "1/4 error Expecting expression after '+'.");
    // the project is the context value
    file("a.xq", "declare function local:f() { 1 }; local:f()");
    file("docs.check.xq", "for $f in .//function[not(description)] return " +
      "<problem path='{ $f/../@path }' line='{ $f/@line }' column='{ $f/@column }' " +
      "level='warning'>No documentation: { data($f/@name) }</problem>");
    assertEquals("[1/18 warning No documentation: local:f]", problems("a.xq").toString());
    // queries that cannot be evaluated
    check("docs.check.xq", "1 + <a/>", "1/3 error Cannot convert to xs:double: \"\".");
    // errors in imported modules
    file("lib.xqm", "module namespace l = 'l';\n\ndeclare function l:f() { 1 + <a/> };");
    file("docs.check.xq", "import module namespace l = 'l' at 'lib.xqm'; l:f()");
    assertEquals("[3/28 error Cannot convert to xs:double: \"\".]", problems("lib.xqm").toString());
    assertEquals("[]", problems("docs.check.xq").toString());
    // errors without position
    file("docs.check.xq", "declare function local:f($n) { 1 + local:f($n) }; local:f(1)");
    assertEquals(1, problems("docs.check.xq").size());
    // queries with an unexpected result
    check("docs.check.xq", "'oops'", "1/1 error Query must return 'problem' elements.");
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
    try {
      return CodeCheck.check(paths, context).stream().filter(p -> p.path().equals(path)).
        map(CodeCheckTest::string).toList();
    } catch(final Exception ex) {
      throw new AssertionError(ex);
    }
  }

  /**
   * Returns a string representation of a problem.
   * @param problem problem
   * @return string
   */
  private static String string(final Problem problem) {
    return problem.line() + "/" + problem.column() + ' ' + problem.level() + ' ' +
      problem.message();
  }
}
