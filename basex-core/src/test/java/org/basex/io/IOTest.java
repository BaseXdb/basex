package org.basex.io;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import java.util.stream.*;

import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Test class for IO methods.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class IOTest {
  /** Name of test files. */
  private static final String NAME = Util.className(IOTest.class);

  /** URL to file conversions. */
  @Test public void urlToFile() {
    if(Prop.WIN) {
      assertEquals("C:/x y", IO.get("file:/c:/x%20y").path());
      assertEquals("D:/x+y", IO.get("file:///D:/x%2By").path());
      assertEquals("G:/X", IO.get("file:///G:/X").path());
      assertEquals("G:/X/", IO.get("file:///G:/X/").path());
      // server names
      assertEquals("//server/share/x y", IO.get("file://server/share/x%20y").path());
      assertEquals("//server/share/x y", IO.get("file:////server/share/x%20y").path());
      assertEquals("C:/x", IO.get("file://localhost/C:/x").path());
    } else {
      assertEquals("/x y", IO.get("file:///x%20y").path());
      assertEquals("/x y/", IO.get("file:///x%20y/").path());
    }
  }

  /** Opaque URIs are no file paths, on any platform. */
  @Test public void opaqueUri() {
    assertInstanceOf(IOContent.class, IO.get("urn:x"));
    assertInstanceOf(IOContent.class, IO.get("mailto:a@b.c"));
    assertInstanceOf(IOUrl.class, IO.get("http://a/b"));
    assertInstanceOf(IOFile.class, IO.get("file:///a/b"));
    assertInstanceOf(IOUrl.class, IO.get("cat1:/a.xqm"));
    assertInstanceOf(IOUrl.class, IO.get("c0at:/a.xqm"));
    assertInstanceOf(IOUrl.class, IO.get("CAT1:/a.xqm"));
    assertInstanceOf(IOFile.class, IO.get("FILE:///a/b"));
    assertInstanceOf(IOFile.class, IO.get("File:/a/b"));
  }

  /** File to URL conversions. */
  @Test public void fileToURL() {
    final String url = new IOFile("X Y").url();
    assertTrue(url.startsWith("file:/"));
    assertTrue(url.endsWith("X%20Y"));
  }

  /** Path normalization must preserve non-BMP characters (surrogate pairs). */
  @Test public void surrogatePairPath() {
    final IOFile io = new IOFile("/x/🐾.txt");
    assertEquals("🐾.txt", io.name());
    assertTrue(io.path().endsWith("/x/🐾.txt"), "path: " + io.path());
    assertTrue(io.url().endsWith("/x/🐾.txt"), "url: " + io.url());
  }

  /** Database names, derived from file names. */
  @Test public void dbName() {
    assertEquals("x", new IOFile("x.xml").dbName());
    // dots are invalid at the first and last position
    assertEquals("x", new IOFile("x..xml").dbName());
    // characters that denote multiple letters are expanded, all others are reduced
    assertEquals("Strasse", new IOFile("Straße.xml").dbName());
    assertEquals("Thor", new IOFile("Þor.xml").dbName());
    assertEquals("Malmo", new IOFile("Malmö.xml").dbName());
  }

  /** URL construction. */
  @Test public void ioURL() {
    assertEquals("http:/"                   , new IOUrl("http:/").toString());
    assertEquals("http://a"                 , new IOUrl("http://a").toString());
    assertEquals("http://a/b"               , new IOUrl("http://a/b").toString());
    assertEquals("http://a/b/"              , new IOUrl("http://a/b/").toString());
    assertEquals("http://."                 , new IOUrl("http://.").toString());
    assertEquals("http://./a"               , new IOUrl("http://./a").toString());
    assertEquals("http://./a/"              , new IOUrl("http://./a/").toString());
    assertEquals("http://a/.."              , new IOUrl("http://a/..").toString());
    assertEquals("http://a"                 , new IOUrl("http://a/.").toString());
    assertEquals("http://a/"                , new IOUrl("http://a/./").toString());
    assertEquals("http://a/b/c"             , new IOUrl("http://a/b/./c").toString());
    assertEquals("http://a/b/c/"            , new IOUrl("http://a/b/./c/").toString());
    assertEquals("http://a/"                , new IOUrl("http://a/b/../").toString());
    assertEquals("http://a/c"               , new IOUrl("http://a/b/../c").toString());
    assertEquals("http://a/c/"              , new IOUrl("http://a/b/../c/").toString());
    assertEquals("http://a/x/"              , new IOUrl("http://a/b/c/../../x/").toString());
    assertEquals("http://A/?a=a/./c"        , new IOUrl("http://A/?a=a/./c").toString());
    assertEquals("http://A/#a=a/./c"        , new IOUrl("http://A/#a=a/./c").toString());
    assertEquals("http://A/?a=a/./c#a=a/./c", new IOUrl("http://A/?a=a/./c#a=a/./c").toString());
  }

  /** Internationalized domain names: host is converted to Punycode. */
  @Test public void ioURLIdn() {
    assertEquals("https://www.xn--luft-bei-dir-gcb.de/",
        new IOUrl("https://www.läuft-bei-dir.de/").toString());
    assertEquals("https://xn--bcher-kva.example/path",
        new IOUrl("https://bücher.example/path").toString());
    assertEquals("https://user@xn--bcher-kva.example:8080/p",
        new IOUrl("https://user@bücher.example:8080/p").toString());
    // ASCII hosts and IPv6 are left unchanged
    assertEquals("http://a", new IOUrl("http://a").toString());
    assertEquals("http://[::1]:8080/", new IOUrl("http://[::1]:8080/").toString());
  }

  /** IDN encoding helper used by IOUrl and the HTTP client. */
  @Test public void toAscii() {
    // ASCII URLs pass through unchanged
    assertEquals("http://a/b", IOUrl.toAscii("http://a/b"));
    assertEquals("http://[::1]:8080/", IOUrl.toAscii("http://[::1]:8080/"));
    assertEquals("not-a-url", IOUrl.toAscii("not-a-url"));
    // Non-ASCII hosts are Punycode-encoded; path/query/fragment are preserved verbatim
    assertEquals("https://xn--bcher-kva.example/",
        IOUrl.toAscii("https://bücher.example/"));
    assertEquals("https://xn--bcher-kva.example",
        IOUrl.toAscii("https://bücher.example"));
    assertEquals("https://xn--bcher-kva.example/p?q=ä",
        IOUrl.toAscii("https://bücher.example/p?q=ä"));
    assertEquals("https://xn--bcher-kva.example#frag",
        IOUrl.toAscii("https://bücher.example#frag"));
    assertEquals("https://user@xn--bcher-kva.example:8080/p",
        IOUrl.toAscii("https://user@bücher.example:8080/p"));
  }

  /**
   * Opened files can be replaced and deleted.
   * @throws IOException I/O exception
   */
  @Test public void replaceOpened() throws IOException {
    final IOFile file = new IOFile(File.createTempFile(NAME, ".txt"));
    file.write("old");
    try(InputStream in = file.inputStream()) {
      file.writeAtomic(Token.token("new"));
      assertEquals("old", Token.string(in.readAllBytes()));
    }
    assertEquals("new", file.readString());
    try(InputStream in = file.inputStream()) {
      assertTrue(file.delete());
      assertEquals("new", Token.string(in.readAllBytes()));
    }
    assertFalse(file.exists());
  }

  /**
   * Atomic writes preserve symbolic links.
   * @throws IOException I/O exception
   */
  @Test public void writeAtomicLink() throws IOException {
    final IOFile target = new IOFile(File.createTempFile(NAME, "-target.txt"));
    final IOFile link = target.tmp();
    target.write("old");
    try {
      Files.createSymbolicLink(link.file().toPath(), target.file().toPath());
    } catch(final IOException | UnsupportedOperationException ex) {
      // Windows: symbolic links require privileges
      target.delete();
      Assumptions.abort(ex.getMessage());
    }
    try {
      link.writeAtomic(Token.token("new"));
      assertTrue(Files.isSymbolicLink(link.file().toPath()));
      assertEquals("new", target.readString());
    } finally {
      link.delete();
      target.delete();
    }
  }

  /**
   * Parent steps that follow a file.
   * @throws IOException I/O exception
   */
  @Test public void parentStep() throws IOException {
    final IOFile file = new IOFile(File.createTempFile(NAME, ".txt"));
    file.write("content");
    try {
      final IOFile io = new IOFile(file.path() + "/../" + file.name());
      assertEquals(file.path(), io.path());
      assertTrue(io.exists());
      assertEquals(file.length(), io.length());
      assertEquals(file.timeStamp(), io.timeStamp());
      assertEquals("content", io.readString());
    } finally {
      file.delete();
    }
    assertTrue(new IOFile("/a/..").exists());
  }

  /**
   * Timestamps of cached files: only recent ones are rejected.
   * @throws IOException I/O exception
   */
  @Test public void cacheStamp() throws IOException {
    final IOFile file = new IOFile(File.createTempFile(NAME, ".txt"));
    try {
      for(final int offset : new int[] { -60000, 60000 }) {
        assertTrue(file.file().setLastModified(System.currentTimeMillis() + offset));
        assertEquals(file.timeStamp(), file.cacheStamp());
      }
      // repeated, as a single check may take too long
      assertTrue(IntStream.range(0, 100).anyMatch(i ->
        file.file().setLastModified(System.currentTimeMillis()) && file.cacheStamp() == -1));
    } finally {
      file.delete();
    }
  }

  /** JAR URL merges. */
  @Test public void jarMerge() {
    assertEquals("jar:file:/a/b.jar!/x/z.xq",
        IO.get("jar:file:/a/b.jar!/x/y.xq").merge("z.xq").path());
    assertEquals("jar:file:/a/b.jar!/z.xq",
        IO.get("jar:file:/a/b.jar!/x/y.xq").merge("../z.xq").path());
    assertEquals("jar:fatjar:WEB-INF/lib/rr.jar!/de/bottlecaps/railroad/xq/cst-to-ast.xq",
        IO.get("jar:fatjar:WEB-INF/lib/rr.jar!/de/bottlecaps/railroad/xq/basic-interface.xq").
            merge("cst-to-ast.xq").path());
  }
}
