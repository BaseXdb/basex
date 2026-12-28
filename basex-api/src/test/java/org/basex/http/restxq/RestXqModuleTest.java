package org.basex.http.restxq;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;

import org.basex.core.*;
import org.basex.http.*;
import org.basex.http.web.*;
import org.basex.http.ws.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.util.pkg.*;
import org.junit.jupiter.api.*;

/**
 * This test contains RESTXQ modules that cannot be parsed.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class RestXqModuleTest extends RestXqTest {
  /** Web directory. */
  private final IOFile path = new IOFile(context.soptions.get(StaticOptions.WEBPATH));

  /**
   * Endpoints of intact modules are still served.
   * @throws Exception exception
   */
  @Test public void brokenModule() throws Exception {
    register("declare %R:path('ok') function m:f() { 'x' };");
    add("declare %R:path('broken') function m:g($unbound) { $unbound };");

    assertEquals("x", get(200, "ok"));
    // the parse error is reported for requests that match no function
    assertContains(get(500, "broken"), "No binding defined for $unbound.");
    assertContains(get(500, "unknown"), "No binding defined for $unbound.");
  }

  /**
   * Modules are parsed again if an imported module has been changed.
   * @throws Exception exception
   */
  @Test public void importedModule() throws Exception {
    register("import module namespace lib = 'lib' at 'lib.xqm';" +
      "declare %R:path('imported') function m:f() { lib:f() };");
    assertContains(get(500, "imported"), "lib.xqm");

    // create imported module; simulate cache update after idle time
    new IOFile(path, "lib.xqm").write("module namespace lib = 'lib';" +
      "declare function lib:f() { 'x' };");
    WebModules.get(context).init(true);
    assertEquals("x", get(200, "imported"));
  }

  /**
   * Changes of imported modules take effect immediately.
   * @throws Exception exception
   */
  @Test public void changedImport() throws Exception {
    final IOFile lib = new IOFile(path, "lib.xqm");
    register("import module namespace lib = 'lib' at 'lib.xqm';" +
      "declare %R:path('imported') function m:f() { lib:f() };");
    // requests that follow a change use the template again
    for(int i = 0; i < 6; i++) {
      final String result = "x" + i / 2;
      if(i % 2 == 0) {
        lib.write("module namespace lib = 'lib'; declare function lib:f() { '" + result + "' };");
        assertTrue(lib.file().setLastModified(System.currentTimeMillis() - 60000 + i * 5000));
      }
      assertEquals(result, get(200, "imported"));
    }
  }

  /**
   * Imported modules are not checked if monitoring is disabled.
   * @throws Exception exception
   */
  @Test public void unmonitoredImport() throws Exception {
    final StaticOptions sopts = HTTPContext.get().context().soptions;
    final int seconds = sopts.get(StaticOptions.PARSERESTXQ);
    sopts.set(StaticOptions.PARSERESTXQ, -1);
    try {
      register("import module namespace lib = 'lib' at 'lib.xqm';" +
        "declare %R:path('imported') function m:f() { lib:f() };");
      // modules that have just been modified are not compiled
      final IOFile lib = new IOFile(path, "lib.xqm");
      lib.write("module namespace lib = 'lib'; declare function lib:f() { 'x' };");
      backdate(60000);
      WebModules.get(context).init(false);
      assertEquals("x", get(200, "imported"));

      assertTrue(lib.delete());
      assertEquals("x", get(200, "imported"));
      WebModules.get(context).init(false);
      assertContains(get(500, "imported"), "lib.xqm");
    } finally {
      sopts.set(StaticOptions.PARSERESTXQ, seconds);
    }
  }

  /**
   * Closed modules are not compiled again by pending requests.
   * @throws Exception exception
   */
  @Test public void closedModule() throws Exception {
    register("declare %ws:connect('/discarded') function m:f() { () };" +
      "declare function m:unused() { () };");
    // modules that have just been modified are not compiled
    backdate(60000);
    WebModules.get(context).init(false);

    final WsFunction func = WebModules.get(context).websocket("/discarded", context);
    // templates only contain reachable functions
    assertEquals(1, functions(func));

    context.queryCache.clear();
    WebModules.get(context).init(false);
    assertEquals(2, functions(func));
  }

  /**
   * Returns the number of functions that are available to a request.
   * @param func function to be called
   * @return number of functions
   * @throws Exception exception
   */
  private static int functions(final WsFunction func) throws Exception {
    try(QueryContext qc = func.module.qc(context, func.function)) {
      int count = 0;
      for(final StaticFunc sf : qc.funcs) {
        if(sf.expr != null) count++;
      }
      return count;
    }
  }

  /**
   * Parameter types are updated if an imported type has been changed.
   * @throws Exception exception
   */
  @Test public void changedType() throws Exception {
    final IOFile lib = new IOFile(path, "lib.xqm");
    final String type = "module namespace lib = 'lib'; declare type lib:id as ";
    register("import module namespace lib = 'lib' at 'lib.xqm';" +
      "declare %R:path('type') %R:query-param('id', '{$id}') function m:f($id as lib:id) { $id };");
    lib.write(type + "xs:integer;");
    assertTrue(lib.file().setLastModified(System.currentTimeMillis() - 60000));
    assertContains(get(400, "type?id=1.5"), "1.5");
    assertEquals("1", get(200, "type?id=1"));

    lib.write(type + "xs:decimal;");
    assertTrue(lib.file().setLastModified(System.currentTimeMillis() - 30000));
    // the request compiles the module again; simulate cache update after idle time
    assertEquals("1", get(200, "type?id=1"));
    WebModules.get(context).init(true);
    assertEquals("1.5", get(200, "type?id=1.5"));
  }

  /**
   * Modules are parsed again if a transitively imported module has been changed.
   * @throws Exception exception
   */
  @Test public void transitiveImport() throws Exception {
    register("import module namespace lib = 'lib' at 'lib.xqm';" +
      "declare %R:path('imported') function m:f() { lib:f() };");
    new IOFile(path, "lib.xqm").write("module namespace lib = 'lib';" +
      "import module namespace lib2 = 'lib2' at 'lib2.xqm';" +
      "declare function lib:f() { lib2:f() };");
    final IOFile lib2 = new IOFile(path, "lib2.xqm");
    lib2.write("module namespace lib2 = 'lib2'; declare function lib2:f() { $unbound };");
    WebModules.get(context).init(true);
    assertContains(get(500, "imported"), "$unbound");

    // fix inner module; simulate cache update after idle time
    lib2.write("module namespace lib2 = 'lib2'; declare function lib2:f() { 'x' };");
    assertTrue(lib2.file().setLastModified(System.currentTimeMillis() - 60000));
    WebModules.get(context).init(true);
    assertEquals("x", get(200, "imported"));
  }

  /**
   * Modules that share a library are parsed again if a transitively imported type has been changed.
   * @throws Exception exception
   */
  @Test public void sharedImport() throws Exception {
    final IOFile lib = new IOFile(path, "lib.xqm"), lib2 = new IOFile(path, "lib2.xqm");
    final String type = "module namespace lib2 = 'lib2'; declare type lib2:id as ";
    final String imports = "import module namespace lib = 'lib' at 'lib.xqm';" +
      "import module namespace lib2 = 'lib2' at 'lib2.xqm';";
    register(imports + "declare %R:path('a') %R:query-param('id', '{$id}') " +
      "function m:a($id as lib2:id) { lib:f($id) };");
    add(imports + "declare %R:path('b') %R:query-param('id', '{$id}') " +
      "function m:b($id as lib2:id) { lib:f($id) };");
    lib.write("module namespace lib = 'lib'; import module namespace lib2 = 'lib2' at 'lib2.xqm';" +
      "declare record lib:r(id as lib2:id); declare function lib:f($id) { lib:r($id)?id };");
    lib2.write(type + "xs:integer;");
    // modules that have just been modified are always parsed again
    backdate(60000);
    WebModules.get(context).init(true);
    for(final String name : new String[] { "a", "b" }) {
      assertContains(get(400, name + "?id=1.5"), "1.5");
      assertEquals("1", get(200, name + "?id=1"));
    }

    lib2.write(type + "xs:decimal;");
    assertTrue(lib2.file().setLastModified(System.currentTimeMillis() - 30000));
    // simulate cache update after idle time
    WebModules.get(context).init(true);
    for(final String name : new String[] { "a", "b" }) {
      assertEquals("1.5", get(200, name + "?id=1.5"));
    }
  }

  /**
   * Modules are only parsed once if no file is changed before the first call.
   * @throws Exception exception
   */
  @Test public void parsedOnce() throws Exception {
    final IOFile lib = new IOFile(path, "lib.xqm");
    final String prolog = "module namespace lib = 'lib'; declare function lib:f() { ";
    register("import module namespace lib = 'lib' at 'lib.xqm';" +
      "declare %R:path('imported') function m:f() { lib:f() };");
    lib.write(prolog + "'x' };");
    backdate(60000);
    WebModules.get(context).init(true);
    get(404, "unknown");

    // the change is not detected, as the timestamp is preserved
    final long ts = lib.timeStamp();
    lib.write(prolog + "'y' };");
    assertTrue(lib.file().setLastModified(ts));
    assertEquals("x", get(200, "imported"));
    // change between discovery and first call
    WebModules.get(context).init(false);
    get(404, "unknown");
    lib.write(prolog + "'z' };");
    backdate(30000);
    assertEquals("z", get(200, "imported"));
  }

  /**
   * Records, defaults, variables, pragmas and locks of a library that is shared by two modules.
   * @throws Exception exception
   */
  @Test public void sharedCode() throws Exception {
    final String imports = "import module namespace lib = 'lib' at 'lib.xqm';";
    register(imports + "declare %R:path('a') function m:a() { lib:r()?y, lib:f(), $lib:v };");
    add(imports + "declare record m:s extends lib:r(z := lib:g(3));" +
      "declare %R:path('b') function m:b() { m:s()?*, m:s(5)?*, lib:f(1) };" +
      "declare %R:path('c') function m:c() { try { lib:p(-1) } catch * { 'error' }, lib:p(1)?n };");
    new IOFile(path, "lib.xqm").write("module namespace lib = 'lib';" +
      "import module namespace lib2 = 'lib2' at 'lib2.xqm';" +
      "declare option basex:lock 'shared';" +
      "declare variable $lib:v := lib:g(7);" +
      "declare record lib:r(x := lib:g(1), y := lib2:r(2)?n);" +
      "declare record lib:p(n) where ?n > 0;" +
      "declare function lib:g($n) { (# db:copynode false #) { $n } };" +
      "declare function lib:f($a := lib:r()?x) { $a + 10 };");
    new IOFile(path, "lib2.xqm").write("module namespace lib2 = 'lib2';" +
      "declare record lib2:r(n, m := $lib2:m); declare variable $lib2:m := 4;");
    backdate(60000);
    WebModules.get(context).init(true);
    for(int i = 0; i < 3; i++) {
      assertEquals("2 11 7", get(200, "a").replaceAll("\\s+", " "));
      assertEquals("1 2 3 5 2 3 11", get(200, "b").replaceAll("\\s+", " "));
      assertEquals("error 1", get(200, "c").replaceAll("\\s+", " "));
    }
  }

  /**
   * Modules that share a library are called for the first time in parallel.
   * @throws Exception exception
   */
  @Test public void sharedParallel() throws Exception {
    final int modules = 8, funcs = 100;
    for(int m = 0; m < modules; m++) {
      final String function = "import module namespace lib = 'lib' at 'lib.xqm';" +
        "declare %R:path('p" + m + "') function m:f() { " +
        "lib:f" + funcs + "(" + m + "), lib:r()?y };";
      if(m == 0) register(function);
      else add(function);
    }
    final StringBuilder lib = new StringBuilder("module namespace lib = 'lib';" +
      "declare variable $lib:v := lib:g(7);" +
      "declare record lib:r(x := lib:g(1), y := $lib:v);" +
      "declare function lib:g($n) { $n };" +
      "declare function lib:f0($n) { $n };");
    for(int f = 1; f <= funcs; f++) {
      lib.append("declare function lib:f" + f + "($n, $r := lib:r()) { lib:f" + (f - 1) +
        "($n + $r?x) };");
    }
    new IOFile(path, "lib.xqm").write(lib.toString());
    backdate(60000);

    for(int i = 0; i < 10; i++) {
      // discard templates, parse modules
      WebModules.get(context).init(false);
      get(404, "unknown");
      final CyclicBarrier barrier = new CyclicBarrier(modules);
      final ArrayList<Callable<?>> tasks = new ArrayList<>();
      for(int m = 0; m < modules; m++) {
        final String request = "p" + m, expected = m + funcs + " 7";
        tasks.add(() -> {
          barrier.await();
          assertEquals(expected, get(200, request).replaceAll("\\s+", " "));
          return null;
        });
      }
      parallel(tasks);
    }
  }

  /**
   * Global variables of a library are evaluated once if it is imported via different paths.
   * @throws Exception exception
   */
  @Test public void sharedVariable() throws Exception {
    final String lib = "module namespace lib = 'lib'; declare variable $lib:v := random:uuid();";
    final String a = "module namespace a = 'a'; import module namespace lib = 'lib' at ";
    final String b = "module namespace b = 'b'; import module namespace lib = 'lib' at ";
    final String func = "declare function ";
    register("import module namespace a = 'a' at 'a.xqm';" +
      "import module namespace b = 'b' at 'b.xqm';" +
      "declare %R:path('same') function m:f() { a:v() = b:v() };");

    // different spellings (identical on case-insensitive file systems)
    new IOFile(path, "lib.xqm").write(lib);
    final String other = new IOFile(path, "LIB.xqm").exists() ? "LIB.xqm" : "lib.xqm";
    new IOFile(path, "a.xqm").write(a + "'lib.xqm';" + func + "a:v() { $lib:v };");
    new IOFile(path, "b.xqm").write(b + "'" + other + "';" + func + "b:v() { $lib:v };");
    backdate(60000);
    WebModules.get(context).init(true);
    for(int i = 0; i < 3; i++) assertEquals("true", get(200, "same"));

    // cyclic imports
    new IOFile(path, "lib.xqm").write("module namespace lib = 'lib';" +
      "import module namespace b = 'b' at 'b.xqm'; declare variable $lib:v := random:uuid();" +
      func + "lib:b() { b:v() };");
    new IOFile(path, "a.xqm").write(a + "'lib.xqm';" + func + "a:v() { $lib:v[. = lib:b()] };");
    new IOFile(path, "b.xqm").write(b + "'lib.xqm';" + func + "b:v() { $lib:v };");
    backdate(30000);
    WebModules.get(context).init(true);
    for(int i = 0; i < 3; i++) assertEquals("true", get(200, "same"));
  }

  /**
   * Changes the timestamps of all files of the web directory.
   * @param ms age in milliseconds
   */
  private void backdate(final int ms) {
    final long ts = System.currentTimeMillis() - ms;
    for(final IOFile file : path.children()) {
      if(!file.isDir()) assertTrue(file.file().setLastModified(ts));
    }
  }

  /**
   * Backdates the installed jar file and its directory.
   * @param ctx database context
   */
  private static void backdateJar(final Context ctx) {
    // code that is based on files that have just been modified is not kept
    final IOFile modules = new IOFile(ctx.soptions.repoPath(), "org/basex/modules");
    for(final IOFile file : new IOFile[] { new IOFile(modules, "Hello.jar"), modules }) {
      assertTrue(file.file().setLastModified(System.currentTimeMillis() - 60000));
    }
  }

  /**
   * Modules are parsed again if an imported module was modified while being parsed.
   * @throws Exception exception
   */
  @Test public void modifiedWhileParsing() throws Exception {
    register("import module namespace lib = 'lib' at 'lib.xqm';" +
      "declare %R:path('imported') function m:f() { lib:f() };");
    final IOFile lib = new IOFile(path, "lib.xqm");
    final long ts = System.currentTimeMillis() + 60000;
    lib.write("module namespace lib = 'lib'; declare function lib:f() { lib:g() };");
    assertTrue(lib.file().setLastModified(ts));
    assertContains(get(500, "imported"), "lib:g");

    // fixed module has the timestamp of the broken one
    lib.write("module namespace lib = 'lib'; declare function lib:f() { 'x' };");
    assertTrue(lib.file().setLastModified(ts));
    WebModules.get(context).init(true);
    assertEquals("x", get(200, "imported"));
  }

  /**
   * New functions are registered after a syntax error in an imported module has been fixed.
   * @throws Exception exception
   */
  @Test public void newRouteAfterSyntaxError() throws Exception {
    final String header = "module namespace m = 'm';" +
      "import module namespace lib = 'lib' at 'lib/lib.xqm';" +
      "declare %rest:path('/{$p=.+}') function m:all($p) { 'all' };";
    final String ok = "module namespace lib = 'lib'; declare function lib:f() { 'x' };";
    final IOFile lib = new IOFile(path, "lib/lib.xqm"), mod = new IOFile(path, "m.xqm");
    // clear web directory
    register("declare %R:path('dummy') function m:dummy() { 'x' };");
    // backdate files: rewrites within the file system's timestamp granularity are not detected
    final long ts = System.currentTimeMillis();
    lib.write(ok);
    mod.write(header);
    assertTrue(lib.file().setLastModified(ts - 120000));
    assertTrue(mod.file().setLastModified(ts - 120000));
    assertEquals("all", get(200, "new/1"));

    // add function, break library
    mod.write(header + "declare %rest:path('/new/{$id}') function m:new($id) { lib:f() };");
    lib.write("module namespace lib = 'lib'; declare function lib:f() { 'x' ");
    assertTrue(lib.file().setLastModified(ts - 60000));
    WebModules.get(context).init(true);
    assertContains(get(500, "new/1"), "lib.xqm");

    // fix library
    lib.write(ok);
    WebModules.get(context).init(true);
    assertEquals("x", get(200, "new/1"));
  }

  /**
   * Functions of an imported module with the same file name are registered only once.
   * @throws Exception exception
   */
  @Test public void sameFileName() throws Exception {
    // clear web directory
    register("declare %R:path('dummy') function m:dummy() { 'x' };");
    new IOFile(path, "lib/m.xqm").write("module namespace lib = 'lib';" +
      "declare %rest:path('lib') function lib:f() { 'x' };");
    new IOFile(path, "m.xqm").write("module namespace m = 'm';" +
      "import module namespace lib = 'lib' at 'lib/m.xqm';");
    assertEquals("x", get(200, "lib"));
  }

  /**
   * Directories with an ignore file are skipped.
   * @throws Exception exception
   */
  @Test public void ignoredDirectory() throws Exception {
    register("declare %R:path('ok') function m:f() { 'x' };");
    final IOFile dir = new IOFile(path, "sub/");
    new IOFile(dir, "sub.xqm").write("module namespace sub = 'sub';" +
      "declare %rest:path('sub') function sub:f() { 'y' };");
    final IOFile ignore = new IOFile(dir, IO.IGNORESUFFIX);
    ignore.write("");

    WebModules.get(context).init(false);
    assertEquals("x", get(200, "ok"));
    get(404, "sub");

    assertTrue(ignore.delete());
    WebModules.get(context).init(false);
    assertEquals("y", get(200, "sub"));
  }

  /**
   * Compiled modules do not keep the jar files of the repository open.
   * @throws Exception exception
   */
  @Test public void repoJar() throws Exception {
    final Context ctx = HTTPContext.get().context();
    final RepoManager repo = new RepoManager(ctx);
    final String source = "../basex-core/src/test/resources/repo/hello.jar";
    final String id = "org.basex.modules.hello";
    final IOFile jar = new IOFile(ctx.soptions.get(StaticOptions.REPOPATH),
        "org/basex/modules/Hello.jar");

    repo.install(source);
    register("import module namespace h = 'http://basex.org/modules/hello';"
        + "declare %R:path('hello') function m:f() { h:hello('Universe') };");
    assertEquals("Hello Universe", get(200, "hello"));
    repo.delete(id);
    assertFalse(jar.exists());

    // closed modules are compiled again
    repo.install(source);
    assertEquals("Hello Universe", get(200, "hello"));
    assertEquals("Hello Universe", get(200, "hello"));
    repo.delete(id);
    assertFalse(jar.exists());
  }

  /**
   * Shared libraries can call functions of jar files, and do not keep the files open.
   * @throws Exception exception
   */
  @Test public void sharedJar() throws Exception {
    final Context ctx = HTTPContext.get().context();
    final RepoManager repo = new RepoManager(ctx);
    repo.install("../basex-core/src/test/resources/repo/hello.jar");
    final String imports = "import module namespace lib = 'lib' at 'lib.xqm';";
    register(imports + "declare %R:path('a') function m:a() { lib:f('A') };");
    add(imports + "declare %R:path('b') function m:b() { lib:f('B') };");
    new IOFile(path, "lib.xqm").write("module namespace lib = 'lib';" +
      "import module namespace h = 'http://basex.org/modules/hello';" +
      "declare function lib:f($n) { h:hello($n) };");
    backdateJar(ctx);
    backdate(60000);
    WebModules.get(context).init(true);
    for(int i = 0; i < 2; i++) {
      assertEquals("Hello A", get(200, "a"));
      assertEquals("Hello B", get(200, "b"));
    }

    // the library is only parsed once: the change is not detected, as the timestamp is preserved
    final IOFile lib = new IOFile(path, "lib.xqm");
    WebModules.get(context).init(false);
    get(404, "unknown");
    final long ts = lib.timeStamp();
    lib.write(lib.readString().replace("h:hello($n)", "'x'"));
    assertTrue(lib.file().setLastModified(ts));
    assertEquals("Hello A", get(200, "a"));
    // the package is replaced before the first call
    repo.delete("org.basex.modules.hello");
    repo.install("../basex-core/src/test/resources/repo/hello.jar");
    assertEquals("x", get(200, "b"));
    repo.delete("org.basex.modules.hello");
    assertFalse(new IOFile(ctx.soptions.repoPath(), "org/basex/modules/Hello.jar").exists());
  }

  /**
   * Modules that have not been called yet release their class loaders if a package is deleted.
   * @throws Exception exception
   */
  @Test public void uncalledJar() throws Exception {
    final Context ctx = HTTPContext.get().context();
    final RepoManager repo = new RepoManager(ctx);
    repo.install("../basex-core/src/test/resources/repo/hello.jar");
    register("import module namespace h = 'http://basex.org/modules/hello';" +
      "declare %R:path('hello') function m:f() { h:hello('Universe') };");
    backdateJar(ctx);
    backdate(60000);
    WebModules.get(context).init(false);
    get(404, "unknown");

    // private copy of the class loader, which is shared by all queries
    final ModuleLoader loader = new ModuleLoader(ctx);
    loader.addImport("java:org.basex.modules.Hello", null, null);
    final IO jar = IO.get(loader.findClass("org.basex.modules.Hello").getProtectionDomain().
      getCodeSource().getLocation().toString());
    loader.close();
    assertTrue(jar.exists());
    repo.delete("org.basex.modules.hello");
    assertFalse(jar.exists());
  }

  /**
   * Parse errors are hidden if {@link StaticOptions#RESTXQERRORS} is disabled.
   * @throws Exception exception
   */
  @Test public void hiddenErrors() throws Exception {
    register("declare %R:path('ok') function m:f() { 'x' };");
    add("declare %R:path('broken') function m:g($unbound) { $unbound };");

    final StaticOptions sopts = HTTPContext.get().context().soptions;
    sopts.set(StaticOptions.RESTXQERRORS, false);
    try {
      assertEquals("x", get(200, "ok"));
      assertEquals("Service not found.", get(404, "broken"));
    } finally {
      sopts.set(StaticOptions.RESTXQERRORS, true);
    }
  }
}
