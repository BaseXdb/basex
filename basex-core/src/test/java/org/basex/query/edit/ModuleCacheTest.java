package org.basex.query.edit;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.charset.*;
import java.util.*;

import org.basex.*;
import org.basex.io.*;
import org.basex.query.parse.SyntaxName.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the declarations of XQuery files ({@link ModuleCache}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ModuleCacheTest extends SandboxTest {
  /** Test file. */
  private static final IOFile FILE = new IOFile(sandbox(), "cache.xqm");

  /** Changed and deleted files. */
  @Test public void changes() {
    write("module namespace m = 'm'; declare function m:a($a) { 1 };", 1000);
    declarations("m:a 1");
    final ArrayList<Declaration> declarations = ModuleCache.declarations(FILE);
    assertSame(declarations, ModuleCache.declarations(new IOFile(FILE.path())));

    write("module namespace m = 'm'; declare variable $m:b := 1; declare function m:c() { 1 };",
      2000);
    declarations("$m:b -1", "m:c 0");
    // older timestamp: file was restored
    write("declare function local:d($a, $b := 1) { 1 }; 1", 1000);
    declarations("local:d 2");

    assertTrue(FILE.delete());
    declarations();
    write("declare function local:e() { 1 }; 1", 3000);
    declarations("local:e 0");
  }

  /** Files with errors, and other contents. */
  @Test public void errors() {
    write("module namespace m = 'm'; declare function m:a() { 1 + }; declare function m:b() { 1 };",
      4000);
    declarations("m:a 0", "m:b 0");
    write("", 5000);
    declarations();
    write("<xml/> \0", 6000);
    declarations();
  }

  /**
   * Files with other encodings and line endings.
   * @throws IOException I/O exception
   */
  @Test public void encodings() throws IOException {
    // invalid UTF-8
    FILE.write("declare function local:a() { 1 }; //menü\n".getBytes(StandardCharsets.ISO_8859_1));
    assertTrue(FILE.file().setLastModified(7000));
    declarations("local:a 0");
    write("\uFEFFdeclare function local:b() { 1 }; 1", 8000);
    declarations("local:b 0");
    // positions refer to normalized line endings
    write("(::)\r\ndeclare function local:c() { 1 }; 1", 9000);
    assertEquals(22, ModuleCache.declarations(FILE).getFirst().pos());
    // outline of an imported variable
    write("module namespace m = 'm';\r\n\r\n\r\ndeclare variable $m:x as xs:int := 1;\r\n", 11000);
    final String query = "import module namespace m = 'm' at 'cache.xqm'; $m:x";
    final XQueryCode code = new XQueryCode(Token.token(query));
    assertEquals("$m:x as xs:int", code.outline(code.name(query.indexOf('$') + 1),
      (uri, location) -> new ArrayList<>(List.of(FILE))));
  }

  /**
   * Files that cannot be read temporarily.
   * @throws IOException I/O exception
   */
  @Test public void locked() throws IOException {
    write("declare function local:a() { 1 }; 1", 10000);
    // the lock prevents read access on Windows
    try(RandomAccessFile raf = new RandomAccessFile(FILE.file(), "rw")) {
      raf.getChannel().lock();
      ModuleCache.declarations(FILE);
    }
    assertTrue(FILE.file().setLastModified(10000));
    declarations("local:a 0");
  }

  /** Finds the file of a declaration. */
  @Test public void find() {
    final IOFile file1 = new IOFile(sandbox(), "find1.xqm");
    final IOFile file2 = new IOFile(sandbox(), "find2.xqm");
    write(file1, "module namespace m = 'm'; declare function m:a() { 1 };");
    write(file2, "module namespace m = 'm'; declare function m:a($a) { 1 }; " +
      "declare variable $m:b := 1;");
    final ArrayList<IOFile> files = new ArrayList<>(List.of(file1, file2));
    assertSame(file1, ModuleCache.find(files, Kind.FUNCTION, "a", 0));
    assertSame(file2, ModuleCache.find(files, Kind.FUNCTION, "a", 1));
    assertSame(file1, ModuleCache.find(files, Kind.FUNCTION, "a", 2));
    assertSame(file2, ModuleCache.find(files, Kind.VARIABLE, "b", -1));
    assertNull(ModuleCache.find(files, Kind.FUNCTION, "b", 0));
  }

  /**
   * Concurrent access.
   * @throws Exception exception
   */
  @Test public void concurrent() throws Exception {
    final ArrayList<IOFile> files = new ArrayList<>();
    for(int f = 0; f < 50; f++) {
      final IOFile file = new IOFile(sandbox(), "cache" + f + ".xqm");
      file.write("declare function local:f" + f + "() { 1 }; 1");
      files.add(file);
    }
    parallel(20, () -> {
      for(int f = 0; f < 50; f++) {
        assertEquals("[local:f" + f + ']', ModuleCache.declarations(files.get(f)).toString());
      }
      return null;
    });
  }

  /**
   * Writes the test file.
   * @param content content
   * @param time timestamp
   */
  private static void write(final String content, final long time) {
    write(FILE, content);
    assertTrue(FILE.file().setLastModified(time));
  }

  /**
   * Compares the declarations of the test file with the expected ones.
   * @param expected expected names and arities
   */
  private static void declarations(final String... expected) {
    final StringList list = new StringList();
    for(final Declaration declaration : ModuleCache.declarations(FILE)) {
      list.add(declaration.name() + ' ' + declaration.arity());
    }
    assertArrayEquals(expected, list.finish());
  }
}
