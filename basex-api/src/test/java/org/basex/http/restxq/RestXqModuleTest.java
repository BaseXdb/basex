package org.basex.http.restxq;

import static org.junit.jupiter.api.Assertions.*;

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
    final String path = context.soptions.get(StaticOptions.WEBPATH);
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
    final IOFile lib = new IOFile(context.soptions.get(StaticOptions.WEBPATH), "lib.xqm");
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
      final IOFile path = new IOFile(context.soptions.get(StaticOptions.WEBPATH));
      final long ts = System.currentTimeMillis() - 60000;
      assertTrue(path.children()[0].file().setLastModified(ts));
      final IOFile lib = new IOFile(path, "lib.xqm");
      lib.write("module namespace lib = 'lib'; declare function lib:f() { 'x' };");
      assertTrue(lib.file().setLastModified(ts));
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
    final IOFile module = new IOFile(context.soptions.get(StaticOptions.WEBPATH)).children()[0];
    assertTrue(module.file().setLastModified(System.currentTimeMillis() - 60000));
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
    final IOFile lib = new IOFile(context.soptions.get(StaticOptions.WEBPATH), "lib.xqm");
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
    final String path = context.soptions.get(StaticOptions.WEBPATH);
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
   * Modules are parsed again if an imported module was modified while being parsed.
   * @throws Exception exception
   */
  @Test public void modifiedWhileParsing() throws Exception {
    register("import module namespace lib = 'lib' at 'lib.xqm';" +
      "declare %R:path('imported') function m:f() { lib:f() };");
    final IOFile lib = new IOFile(context.soptions.get(StaticOptions.WEBPATH), "lib.xqm");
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
    final String path = context.soptions.get(StaticOptions.WEBPATH);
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
    final String path = context.soptions.get(StaticOptions.WEBPATH);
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
    final IOFile dir = new IOFile(context.soptions.get(StaticOptions.WEBPATH), "sub/");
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
