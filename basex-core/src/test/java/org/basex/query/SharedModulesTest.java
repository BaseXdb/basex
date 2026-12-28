package org.basex.query;

import static org.basex.query.QueryError.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.basex.*;
import org.basex.io.*;
import org.basex.query.util.pkg.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;

/**
 * Tests for sharing library modules.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SharedModulesTest extends SandboxTest {
  /** Directory with modules. */
  private static final IOFile DIR = new IOFile(sandbox(), "checks");

  /** Deletes the directory. */
  @BeforeEach public void init() {
    assertTrue(DIR.delete());
  }

  /** Valid modules.
   * @throws IOException I/O exception */
  @Test public void valid() throws IOException {
    write("a.xqm", "module namespace a = 'a'; declare variable $a:v := 1; " +
      "declare function a:f($x := a:g()) { $x }; declare %private function a:g() { $a:v };");
    write("b.xqm", "module namespace b = 'b'; import module namespace a = 'a' at 'a.xqm'; " +
      "declare function b:f() { a:f() + $a:v };");
    write("c.xq", "import module namespace a = 'a' at 'a.xqm'; " +
      "import module namespace b = 'b' at 'b.xqm'; a:f(), a:f(2), b:f(), $a:v");
    write("d.xq", "import module namespace b = 'b' at 'b.xqm'; " +
      "import module namespace a = 'a' at 'a.xqm'; b:f(), a:f#0");
    checkModule("a.xqm");
    checkModule("b.xqm");
    checkModule("c.xq");
    checkModule("d.xq");
  }

  /** Unknown and invisible names of shared modules.
   * @throws IOException I/O exception */
  @Test public void names() throws IOException {
    write("a.xqm", "module namespace a = 'a'; declare %private variable $a:v := 1; " +
      "declare %private function a:p() { $a:v }; declare function a:f() { a:p() };");
    write("b.xqm", "module namespace b = 'b'; import module namespace a = 'a' at 'a.xqm'; " +
      "declare function b:f() { a:f() };");
    write("c.xq", "import module namespace a = 'a' at 'a.xqm'; a:p(), a:x(), a:f(1), $a:v, $a:x");
    write("d.xq", "declare namespace a = 'a'; import module namespace b = 'b' at 'b.xqm'; " +
      "b:f(), a:f()");
    checkModule("b.xqm");
    checkModule("c.xq", FUNCPRIVATE_X, WHICHFUNC_X, INVNARGS_X_X, VARPRIVATE_X, VARUNDEF_X);
    checkModule("d.xq", INVISIBLEFUNC_X);
  }

  /** Errors in imported modules.
   * @throws IOException I/O exception */
  @Test public void errors() throws IOException {
    write("a.xqm", "module namespace a = 'a'; declare function a:f() { a:x(), $a:y };");
    write("b.xqm", "module namespace b = 'b'; import module namespace a = 'a' at 'a.xqm'; " +
      "declare function b:f() { a:f() };");
    write("c.xq", "import module namespace b = 'b' at 'b.xqm'; b:f(), b:x()");
    write("d.xq", "import module namespace x = 'x' at 'a.xqm'; 1");
    write("e.xq", "import module namespace x = 'x' at 'x.xqm'; 1");
    checkModule("a.xqm", WHICHFUNC_X, VARUNDEF_X);
    checkModule("b.xqm", WHICHFUNC_X, VARUNDEF_X);
    checkModule("c.xq", WHICHFUNC_X, WHICHFUNC_X, VARUNDEF_X);
    checkModule("d.xq", WRONGMODULE_X_X_X);
    checkModule("e.xq", WHICHMODFILE_X);
  }

  /** Errors of modules that are imported repeatedly are reported once, and in document order.
   * @throws IOException I/O exception */
  @Test public void repeated() throws IOException {
    write("a.xqm", "module namespace a = 'a'; declare variable $a:v := $a:x; " +
      "declare function a:f($x := a:x()) { $x };");
    write("b.xqm", "module namespace b = 'b'; import module namespace a = 'a' at 'a.xqm'; " +
      "declare function b:f() { a:f(), b:x(), $b:x };");
    write("c.xqm", "module namespace c = 'c'; import module namespace a = 'a' at 'a.xqm'; " +
      "declare function c:f() { a:f(), $a:v, c:x() };");
    write("d.xq", "import module namespace c = 'c' at 'c.xqm'; " +
      "import module namespace b = 'b' at 'b.xqm'; b:f(), c:f(), d()");
    checkModule("a.xqm", WHICHFUNC_X, VARUNDEF_X);
    checkModule("b.xqm", WHICHFUNC_X, WHICHFUNC_X, VARUNDEF_X, VARUNDEF_X);
    checkModule("c.xqm", WHICHFUNC_X, WHICHFUNC_X, VARUNDEF_X);
    checkModule("d.xq", WHICHFUNC_X, WHICHFUNC_X, WHICHFUNC_X, WHICHFUNC_X, VARUNDEF_X, VARUNDEF_X);
  }

  /** Names that are unknown in a module, but resolved by another module with the same URI.
   * @throws IOException I/O exception */
  @Test public void context() throws IOException {
    write("a1.xqm", "module namespace a = 'a'; declare function a:f($x := 1) { $x };");
    write("b.xqm", "module namespace b = 'b'; import module namespace a = 'a' at 'a1.xqm'; " +
      "declare function b:f() { a:f(), a:k(), a:k#1, $a:v };");
    write("c.xqm", "module namespace c = 'c'; import module namespace a = 'a' at 'a1.xqm'; " +
      "declare function c:f() { a:f(), a:k() }; declare function c:g() { delete node <a/> };");
    write("k.xqm", "module namespace a = 'a'; declare variable $a:v := 1; " +
      "declare function a:k($x := 1) { $x };");
    write("b.xq", "import module namespace b = 'b' at 'b.xqm'; " +
      "import module namespace a = 'a' at 'k.xqm'; b:f(), a:k()");
    write("c.xq", "import module namespace c = 'c' at 'c.xqm'; " +
      "import module namespace a = 'a' at 'k.xqm'; c:f()");
    write("d.xq", "import module namespace b = 'b' at 'b.xqm'; b:f()");
    checkModule("b.xqm", WHICHFUNC_X, WHICHFUNC_X, VARUNDEF_X);
    checkModule("b.xq");
    checkModule("c.xqm", WHICHFUNC_X);
    checkModule("c.xq", UPNOT_X);
    checkModule("d.xq", WHICHFUNC_X, WHICHFUNC_X, VARUNDEF_X);
  }

  /** Imported modules with other errors.
   * @throws IOException I/O exception */
  @Test public void otherErrors() throws IOException {
    write("a.xqm", "module namespace a = 'a'; " +
      "declare function a:f() { a:x(), 1 instance of a:t };");
    write("b.xqm", "module namespace b = 'b'; declare function b:f() { b:x() }; <b>");
    write("c.xqm", "module namespace c = 'c'; declare function c:f() { delete node <a/> };");
    write("a.xq", "import module namespace a = 'a' at 'a.xqm'; a:f(), a:y()");
    write("b.xq", "import module namespace b = 'b' at 'b.xqm'; b:f(), b:y()");
    write("c.xq", "import module namespace c = 'c' at 'c.xqm'; c:f()");
    checkModule("a.xqm", TYPEUNKNOWN_X, WHICHFUNC_X);
    checkModule("a.xq", TYPEUNKNOWN_X, WHICHFUNC_X, WHICHFUNC_X);
    checkModule("b.xq", MODEXPR);
    checkModule("c.xqm", UPNOT_X);
    checkModule("c.xq", UPNOT_X);
  }

  /** Cyclic imports with errors.
   * @throws IOException I/O exception */
  @Test public void cyclicErrors() throws IOException {
    write("a.xqm", "module namespace a = 'a'; import module namespace b = 'b' at 'b.xqm'; " +
      "declare function a:f() { b:f(), a:x() };");
    write("b.xqm", "module namespace b = 'b'; import module namespace a = 'a' at 'a.xqm'; " +
      "declare function b:f() { a:f(), b:x() };");
    write("c.xqm", "module namespace c = 'c'; import module namespace a = 'a' at 'a.xqm'; " +
      "import module namespace b = 'b' at 'b.xqm'; declare function c:f() { a:f(), c:x() };");
    write("d.xq", "import module namespace b = 'b' at 'b.xqm'; " +
      "import module namespace c = 'c' at 'c.xqm'; b:f(), c:f()");
    checkModule("a.xqm", WHICHFUNC_X, WHICHFUNC_X);
    checkModule("b.xqm", WHICHFUNC_X, WHICHFUNC_X);
    checkModule("c.xqm", WHICHFUNC_X, WHICHFUNC_X, WHICHFUNC_X);
    checkModule("d.xq", WHICHFUNC_X, WHICHFUNC_X, WHICHFUNC_X);
  }

  /** Cyclic imports.
   * @throws IOException I/O exception */
  @Test public void cycles() throws IOException {
    write("a.xqm", "module namespace a = 'a'; import module namespace b = 'b' at 'b.xqm'; " +
      "declare record a:r(x); declare function a:f() { b:g() }; declare function a:g() { 1 };");
    write("b.xqm", "module namespace b = 'b'; import module namespace a = 'a' at 'a.xqm'; " +
      "declare function b:f() as a:r { a:r(a:g()) }; declare function b:g() { 1 };");
    write("c.xq", "import module namespace a = 'a' at 'a.xqm'; " +
      "import module namespace b = 'b' at 'b.xqm'; a:f(), b:f()");
    write("d.xqm", "module namespace d = 'd'; import module namespace d = 'd' at 'd.xqm'; " +
      "declare function d:f() { 1 };");
    checkModule("a.xqm");
    checkModule("b.xqm");
    checkModule("c.xq");
    checkModule("d.xqm");
  }

  /** Declarations of modules with the same URI.
   * @throws IOException I/O exception */
  @Test public void duplicates() throws IOException {
    write("a1.xqm", "module namespace a = 'a'; declare function a:f() { 1 }; " +
      "declare %private function a:p() { 1 };");
    write("a2.xqm", "module namespace a = 'a'; declare function a:f() { 1 };");
    write("a3.xqm", "module namespace a = 'a'; declare %private function a:p() { 1 };");
    write("t1.xqm", "module namespace t = 't'; declare type t:t as xs:string;");
    write("t2.xqm", "module namespace t = 't'; declare type t:t as xs:string;");
    write("v1.xqm", "module namespace v = 'v'; declare variable $v:v := 1;");
    write("v2.xqm", "module namespace v = 'v'; declare variable $v:v := 1;");
    write("a.xq", "import module namespace a = 'a' at 'a1.xqm', 'a2.xqm'; 1");
    write("b.xq", "import module namespace a = 'a' at 'a1.xqm', 'a3.xqm'; a:f()");
    write("t.xq", "import module namespace t = 't' at 't1.xqm', 't2.xqm'; 1");
    write("v.xq", "import module namespace v = 'v' at 'v1.xqm', 'v2.xqm'; 1");
    checkModule("a.xq", DUPLFUNC_X);
    checkModule("b.xq");
    checkModule("t.xq", DUPLTYPE_X);
    checkModule("v.xq", VARDUPL_X);
  }

  /** Types and updating functions of shared modules.
   * @throws IOException I/O exception */
  @Test public void types() throws IOException {
    write("a.xqm", "module namespace a = 'a'; declare type a:t as xs:string; " +
      "declare record a:r(x as a:t, y := a:t('y')); " +
      "declare %updating function a:u() { delete node <a/> };");
    write("b.xq", "import module namespace a = 'a' at 'a.xqm'; " +
      "declare record local:r extends a:r(z); a:t('x'), a:r('x'), local:r('x', 'y', 'z')");
    write("c.xq", "import module namespace a = 'a' at 'a.xqm'; a:u()");
    write("d.xq", "import module namespace a = 'a' at 'a.xqm'; 1 + a:u()");
    write("e.xq", "import module namespace a = 'a' at 'a.xqm'; 1 instance of a:x");
    checkModule("b.xq");
    checkModule("c.xq");
    checkModule("d.xq", UPNOT_X);
    checkModule("e.xq", TYPEUNKNOWN_X);
  }

  /** Java classes that are loaded by an imported library.
   * @throws Exception exception */
  @Test public void java() throws Exception {
    final RepoManager repo = new RepoManager(context);
    repo.install("src/test/resources/repo/hello.jar");
    try {
      write("a.xqm", "module namespace a = 'a'; " +
        "import module namespace h = 'http://basex.org/modules/hello'; " +
        "declare function a:f() { h:hello('A') };");
      write("b.xq", "import module namespace a = 'a' at 'a.xqm'; " +
        "a:f(), Q{java:org.basex.modules.Hello}new()");
      checkModule("b.xq");
    } finally {
      repo.delete("org.basex.modules.hello");
    }
  }

  /** Libraries with Java modules are shared, and their class loaders are released.
   * @throws Exception exception */
  @Test public void javaShared() throws Exception {
    write("a.xqm", "module namespace a = 'a'; " +
      "import module namespace h = 'http://basex.org/modules/hello'; " +
      "declare function a:f() { h:hello('A') };");
    write("b.xqm", "module namespace b = 'b'; import module namespace a = 'a' at 'a.xqm'; " +
      "declare function b:f() { a:f() };");
    final RepoManager repo = new RepoManager(context);
    repo.install("src/test/resources/repo/hello.jar");
    final File jar;
    try(SharedModules shared = new SharedModules(context)) {
      final SharedModules.Check b = shared.check(new IOFile(DIR, "b.xqm"));
      // private copy of the class loader
      jar = new File(b.qc().resources.modules().findClass("org.basex.modules.Hello").
        getProtectionDomain().getCodeSource().getLocation().toURI());
      // the library is identical to the imported one
      final SharedModules.Check a = shared.check(new IOFile(DIR, "a.xqm"));
      assertNotNull(a.library());
      assertSame(a.qc().funcs.iterator().next(), b.qc().funcs.iterator().next());
      // the class loader is still in use
      repo.delete("org.basex.modules.hello");
      assertTrue(jar.exists());
    }
    assertFalse(jar.exists());
  }

  /** Shared code must be copied before it is compiled.
   * @throws Exception exception */
  @Test public void compile() throws Exception {
    write("a.xqm", "module namespace a = 'a'; declare function a:f() { 1 };");
    write("b.xq", "import module namespace a = 'a' at 'a.xqm'; a:f()");
    final IOFile file = new IOFile(DIR, "b.xq");
    try(SharedModules shared = new SharedModules(context);
        QueryContext qc = new QueryContext(context)) {
      qc.modules.shared = shared;
      qc.parse(file.readString(), file.path());
      assertThrows(RuntimeException.class, qc::compile);
    }
  }

  /**
   * Compares the errors of a module, after all or no other modules have been checked.
   * @param name file name
   * @param errors expected errors
   * @throws IOException I/O exception
   */
  private static void checkModule(final String name, final QueryError... errors)
      throws IOException {
    final IOFile file = new IOFile(DIR, name);
    // reference: modules are not shared
    final List<String> expected;
    try(QueryContext qc = new QueryContext(context)) {
      final ArrayList<QueryException> list = qc.check(file.readString(), file.path());
      assertArrayEquals(errors, list.stream().map(QueryException::error).
        toArray(QueryError[]::new), list.toString());
      expected = messages(list);
    }
    try(SharedModules shared = new SharedModules(context)) {
      assertEquals(expected, messages(shared.check(file).errors()));
    }
    try(SharedModules shared = new SharedModules(context)) {
      for(final IOFile other : DIR.children()) shared.check(other);
      assertEquals(expected, messages(shared.check(file).errors()));
    }
  }

  /**
   * Returns the messages of errors.
   * @param errors errors
   * @return messages, including positions
   */
  private static List<String> messages(final ArrayList<QueryException> errors) {
    return errors.stream().map(QueryException::getMessage).toList();
  }

  /**
   * Writes a module.
   * @param name file name
   * @param query query string
   */
  private static void write(final String name, final String query) {
    write(new IOFile(DIR, name), query);
  }
}
