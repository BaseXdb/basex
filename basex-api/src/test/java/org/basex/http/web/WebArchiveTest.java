package org.basex.http.web;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;
import java.util.zip.*;

import org.basex.core.*;
import org.basex.http.*;
import org.basex.io.*;
import org.basex.query.util.pkg.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * This class tests web applications that are deployed as archives.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class WebArchiveTest extends HTTPTest {
  /** Contents of the test archive: entry names and contents. */
  private static final String[] ENTRIES = {
    "basex-web.xml", "<webapp name='demo' version='1.2'/>",
    "modules/main.xqm",
      "module namespace m = 'http://basex.org/demo';" +
      "import module namespace u = 'http://basex.org/demo/util' at '../lib/util.xqm';" +
      "declare %rest:path('/hello') %rest:GET function m:hello() {" +
      "  u:name() || ' ' || unparsed-text('../data/text.txt') };" +
      "declare %rest:path('/absolute') %rest:GET function m:absolute() {" +
      "  resolve-uri('../data/text.txt', static-base-uri()) => unparsed-text() };",
    "root.xqm",
      "module namespace r = 'http://basex.org/demo/root';" +
      "declare %rest:path('/root') %rest:GET function r:root() {" +
      "  resolve-uri('data/text.txt', static-base-uri()) => unparsed-text() };",
    "lib/util.xqm",
      "module namespace u = 'http://basex.org/demo/util';" +
      "import module namespace n = 'http://basex.org/demo/name' at 'name.xqm';" +
      "declare function u:name() { n:name() };",
    "lib/name.xqm",
      "module namespace n = 'http://basex.org/demo/name';" +
      "declare function n:name() { 'hello' };",
    "data/text.txt", "from-the-archive"
  };

  /**
   * Starts the server and deploys the test application.
   * @throws Exception exception
   */
  @BeforeAll public static void start() throws Exception {
    init(HTTP_ROOT, true);
    archive().write(archive(ENTRIES));
    WebModules.get(HTTPContext.get().context()).init(false);
  }

  /**
   * Removes the test application.
   */
  @AfterAll public static void undeploy() {
    archive().delete();
  }

  /**
   * Resolves relative module imports and URIs inside the archive.
   * @throws IOException I/O exception
   */
  @Test public void resolve() throws IOException {
    get("hello from-the-archive", "hello");
  }

  /**
   * Resolves absolute URIs that point into the archive.
   * @throws IOException I/O exception
   */
  @Test public void absolute() throws IOException {
    get("from-the-archive", "absolute");
    get("from-the-archive", "root");
  }

  /**
   * Resolves URIs of the calling archive in a library that is shared with other applications.
   * @throws IOException I/O exception
   */
  @Test public void shared() throws IOException {
    final IOFile path = archive().parent();
    final IOFile lib = new IOFile(path, "shared.xqm"), main = new IOFile(path, "main.xqm");
    final String[] names = { "shared1", "shared2" };
    final String imprt = "import module namespace s = 'shared' at ";
    try {
      lib.write("module namespace s = 'shared';" +
        "declare function s:text($uri) { unparsed-text($uri) };");
      // modules that have just been modified are not shared
      assertTrue(lib.file().setLastModified(System.currentTimeMillis() - 60000));
      main.write("module namespace m = 'main';" + imprt + "'shared.xqm';" +
        "declare %rest:path('/main') %rest:GET function m:f() { s:text('shared.xqm') };");
      for(final String name : names) {
        new IOFile(path, name + IO.ZIPSUFFIX).write(archive(
          "basex-web.xml", "<webapp name='" + name + "' version='1.0'/>",
          "main.xqm", "module namespace m = '" + name + "';" + imprt + "'../shared.xqm';" +
            "declare %rest:path('/" + name + "') %rest:GET function m:f() {" +
            "  s:text(resolve-uri('data.txt', static-base-uri())) };",
          "data.txt", name));
      }
      WebModules.get(HTTPContext.get().context()).init(false);
      for(final String name : names) get(name, name);
    } finally {
      lib.delete();
      main.delete();
      for(final String name : names) new IOFile(path, name + IO.ZIPSUFFIX).delete();
      WebModules.get(HTTPContext.get().context()).init(false);
    }
  }

  /**
   * Never exposes archive contents over HTTP.
   * @throws IOException I/O exception
   */
  @Test public void hidden() throws IOException {
    get(404, "data/text.txt");
    get(404, "modules/main.xqm");
  }

  /**
   * Lists and deletes the application via the repository.
   * @throws Exception exception
   */
  @Test public void repository() throws Exception {
    // identity is adopted from the descriptor, not from the versioned file name
    final RepoManager repo = new RepoManager(HTTPContext.get().context());
    final Pkg pkg = web(repo).get(0);
    assertEquals("demo", pkg.name());
    assertEquals("1.2", pkg.version());

    // the absolute path reported by repo:list() can be fed back to repo:delete()
    repo.delete(repo.path(pkg).path());
    assertFalse(repo.ids().contains("demo"));

    // reinstall under a different file name; the old archive must not survive
    install(repo, "demo-1.3" + IO.ZIPSUFFIX);
    install(repo, "demo-1.3" + IO.ZIPSUFFIX);
    assertEquals(1, web(repo).size());

    // restore the original file name for the remaining tests
    repo.delete("demo");
    archive().write(archive(ENTRIES));
  }

  /**
   * Installs an application that is packaged as JAR file.
   * @throws Exception exception
   */
  @Test public void jar() throws Exception {
    final RepoManager repo = new RepoManager(HTTPContext.get().context());
    install(repo, "modules-demo-1.3" + IO.JARSUFFIX);
    // the archive replaces the existing application and is stored with the archive suffix
    final List<Pkg> web = web(repo);
    assertEquals(1, web.size());
    assertEquals("demo" + IO.ZIPSUFFIX, repo.path(web.get(0)).name());

    // restore the original file name for the remaining tests
    repo.delete("demo");
    archive().write(archive(ENTRIES));
  }

  /**
   * Installs the test application from a temporary file.
   * @param repo repository manager
   * @param name file name
   * @throws Exception exception
   */
  private static void install(final RepoManager repo, final String name) throws Exception {
    final IOFile source = new IOFile(Prop.TEMPDIR, name);
    source.write(archive(ENTRIES));
    try {
      repo.install(source.path());
    } finally {
      source.delete();
    }
  }

  /**
   * Returns the installed web applications.
   * @param repo repository manager
   * @return packages
   */
  private static List<Pkg> web(final RepoManager repo) {
    return repo.packages().stream().filter(p -> p.type() == PkgType.WEB).toList();
  }

  /**
   * Returns the archive file in the RESTXQ directory.
   * @return file
   */
  private static IOFile archive() {
    final StaticOptions sopts = HTTPContext.get().context().soptions;
    return new IOFile(sopts.get(StaticOptions.WEBPATH), "demo-1.2" + IO.ZIPSUFFIX);
  }

  /**
   * Returns a ZIP archive with the specified entry names and contents.
   * @param entries entry names and contents
   * @return archive
   * @throws IOException I/O exception
   */
  static byte[] archive(final String... entries) throws IOException {
    final ByteArrayOutputStream bos = new ByteArrayOutputStream();
    try(ZipOutputStream zos = new ZipOutputStream(bos)) {
      final int el = entries.length;
      for(int e = 0; e < el; e += 2) {
        zos.putNextEntry(new ZipEntry(entries[e]));
        zos.write(Token.token(entries[e + 1]));
        zos.closeEntry();
      }
    }
    return bos.toByteArray();
  }
}
