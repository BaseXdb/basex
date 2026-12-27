package org.basex.query.edit;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.charset.*;
import java.util.*;

import org.basex.*;
import org.basex.io.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for renaming names in several XQuery files.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class RenamingTest extends SandboxTest {
  /** Paths of the created files. */
  private final TreeSet<String> paths = new TreeSet<>();

  /** Functions. */
  @Test public void functions() {
    write("m.xqm", "module namespace m = 'm';\ndeclare function m:f($a) { m:f#1, m:f(1, 2), " +
      "'m:f' };\ndeclare function m:f($a, $b) { m:g() }; declare function m:g() { 1 };");
    write("a.xq", "import module namespace x = 'm' at 'm.xqm'; " +
      "x:f(1), x:f(1, 2), Q{m}f(3), 4 => x:f()");
    write("b.xq", "import module namespace m = 'm'; m:f(1)");
    // other files with the same namespace
    write("copy/m.xqm", "module namespace m = 'm'; declare function m:f($a) { 1 };");
    write("copy/a.xq", "import module namespace m = 'm' at 'm.xqm'; m:f(1)");
    write("c.xq", "declare namespace m = 'm'; declare function m:f($a) { 1 }; m:f(1)");

    final Map<String, String> expected = Map.of(
      "m.xqm", "module namespace m = 'm';\ndeclare function m:h($a) { m:h#1, m:f(1, 2), " +
        "'m:f' };\ndeclare function m:f($a, $b) { m:g() }; declare function m:g() { 1 };",
      "a.xq", "import module namespace x = 'm' at 'm.xqm'; x:h(1), x:f(1, 2), Q{m}h(3), 4 => x:h()",
      "b.xq", "import module namespace m = 'm'; m:h(1)");
    // the result does not depend on the file in which the name is chosen
    rename("m.xqm", "m:f($", "h", expected);
    rename("m.xqm", "m:f#1", "h", expected);
    rename("a.xq", "x:f(1)", "h", expected);
    rename("a.xq", "x:f()", "h", expected);
    // the name is only used with another number of arguments
    rename("m.xqm", "m:g() {", "f", Map.of("m.xqm",
      "module namespace m = 'm';\ndeclare function m:f($a) { m:f#1, m:f(1, 2), 'm:f' };\n" +
      "declare function m:f($a, $b) { m:f() }; declare function m:f() { 1 };"));
  }

  /** Conflicts with other names. */
  @Test public void conflicts() {
    write("m.xqm", "module namespace m = 'm'; declare function m:f($a) { 1 }; " +
      "declare function m:g($a) { 1 };");
    write("n.xqm", "module namespace m = 'm'; import module namespace n = 'm' at 'm.xqm'; " +
      "declare function m:h($a) { 1 };");
    write("a.xq", "import module namespace m = 'm' at 'm.xqm'; m:f(1)");
    for(final String name : new String[] { "g", "h", "", "a:b", "1" }) {
      rename("a.xq", "m:f", name, null);
    }
  }

  /** Global variables. */
  @Test public void variables() {
    write("m.xqm", "module namespace m = 'm'; declare variable $m:x := 1; " +
      "declare variable $m:y := $m:x;");
    write("a.xq", "import module namespace x = 'm' at 'm.xqm'; let $x := $x:x return $x");
    final Map<String, String> expected = Map.of(
      "m.xqm", "module namespace m = 'm'; declare variable $m:z := 1; " +
        "declare variable $m:y := $m:z;",
      "a.xq", "import module namespace x = 'm' at 'm.xqm'; let $x := $x:z return $x");
    rename("m.xqm", "m:x :=", "z", expected);
    rename("a.xq", "x:x", "z", expected);
    rename("a.xq", "x:x", "y", null);
  }

  /** Different notations of module URIs. */
  @Test public void uris() {
    write("m.xqm", "module namespace m = 'a&amp;b''  c'; declare function m:f() { 1 };");
    write("a.xq", "import module namespace m = \"a&#38;b' c\" at 'm.xqm'; m:f()");
    write("b.xq", "import module namespace m = 'a&amp;b&apos; c' at 'm.xqm'; m:f()");
    rename("m.xqm", "m:f", "g", Map.of(
      "m.xqm", "module namespace m = 'a&amp;b''  c'; declare function m:g() { 1 };",
      "a.xq", "import module namespace m = \"a&#38;b' c\" at 'm.xqm'; m:g()",
      "b.xq", "import module namespace m = 'a&amp;b&apos; c' at 'm.xqm'; m:g()"));
  }

  /** Locations that are relative to a static base URI. */
  @Test public void baseUri() {
    write("lib/m.xqm", "module namespace m = 'm'; declare function m:f() { 1 };");
    write("m.xqm", "module namespace m = 'm'; declare function m:f() { 2 };");
    // the position of the declaration is irrelevant
    final String query = "import module namespace m = 'm' at 'm.xqm'; " +
      "declare base-uri 'lib/'; m:f()";
    write("a.xq", query);
    final Map<String, String> expected = Map.of(
      "lib/m.xqm", "module namespace m = 'm'; declare function m:g() { 1 };",
      "a.xq", query.replace("m:f", "m:g"));
    rename("lib/m.xqm", "m:f", "g", expected);
    rename("a.xq", "m:f", "g", expected);
    rename("m.xqm", "m:f", "g", Map.of(
      "m.xqm", "module namespace m = 'm'; declare function m:g() { 2 };"));
  }

  /** Annotations with the local name of a standard annotation. */
  @Test public void annotations() {
    write("m.xqm", "module namespace m = 'm'; declare namespace x = 'x'; " +
      "declare %x:private function m:f() { 1 };");
    write("a.xq", "import module namespace m = 'm' at 'm.xqm'; m:f()");
    rename("m.xqm", "m:f", "g", Map.of(
      "m.xqm", "module namespace m = 'm'; declare namespace x = 'x'; " +
        "declare %x:private function m:g() { 1 };",
      "a.xq", "import module namespace m = 'm' at 'm.xqm'; m:g()"));
  }

  /** Large files. */
  @Test public void large() {
    final String imprt = "import module namespace m = 'm' at 'm.xqm'; '" +
      "x".repeat(1 << 21) + "', ";
    write("m.xqm", "module namespace m = 'm'; declare function m:f() { 1 };");
    write("a.xq", imprt + "m:f()");
    rename("m.xqm", "m:f", "g", Map.of(
      "m.xqm", "module namespace m = 'm'; declare function m:g() { 1 };",
      "a.xq", imprt + "m:g()"));
  }

  /** Records and types. */
  @Test public void types() {
    write("m.xqm", "module namespace m = 'm'; declare record m:r(a, b := 1); " +
      "declare type m:t as m:r;");
    write("a.xq", "import module namespace m = 'm' at 'm.xqm'; m:r(1) instance of m:r, " +
      "fn($r as m:t) { $r }");
    final Map<String, String> expected = Map.of(
      "m.xqm", "module namespace m = 'm'; declare record m:s(a, b := 1); declare type m:t as m:s;",
      "a.xq", "import module namespace m = 'm' at 'm.xqm'; m:s(1) instance of m:s, " +
        "fn($r as m:t) { $r }");
    rename("m.xqm", "m:r(", "s", expected);
    rename("a.xq", "m:r(", "s", expected);
    rename("a.xq", "m:r,", "s", expected);
    rename("a.xq", "m:r,", "t", null);
    rename("a.xq", "m:t", "u", Map.of(
      "m.xqm", "module namespace m = 'm'; declare record m:r(a, b := 1); declare type m:u as m:r;",
      "a.xq", "import module namespace m = 'm' at 'm.xqm'; m:r(1) instance of m:r, " +
        "fn($r as m:u) { $r }"));
  }

  /** Parameters and keyword arguments. */
  @Test public void parameters() {
    write("m.xqm", "module namespace m = 'm'; (:~ @param $a A :) " +
      "declare function m:f($a, $b := 1) { $a }; declare function m:g($a) { m:f(a := $a) };");
    write("a.xq", "import module namespace x = 'm' at 'm.xqm'; let $a := 1 return " +
      "(x:f(a := $a), x:f(b := 2, a := $a), x:g(a := $a))");
    final Map<String, String> expected = Map.of(
      "m.xqm", "module namespace m = 'm'; (:~ @param $c A :) declare function m:f($c, $b := 1) " +
      "{ $c }; declare function m:g($a) { m:f(c := $a) };",
      "a.xq", "import module namespace x = 'm' at 'm.xqm'; let $a := 1 return " +
      "(x:f(c := $a), x:f(b := 2, c := $a), x:g(a := $a))");
    rename("m.xqm", "a, $b", "c", expected);
    rename("m.xqm", "a }", "c", expected);
    rename("m.xqm", "a, $b", "b", null);
  }

  /** Names that cannot be used in other files. */
  @Test public void local() {
    write("m.xqm", "module namespace m = 'm'; declare %private function m:f($a) { let $b := $a " +
      "return local:g($b) }; declare %m:x function m:h() { count(m:f(1)) }; " +
      "declare %private variable $m:v := 1;");
    for(final String name : new String[] { "m:f($", "a)", "b :=", "m:x", "count", "m:f(1)",
        "m:v" }) {
      assertNull(renaming("m.xqm", name), name);
    }
    write("a.xq", "declare function local:f($a) { $a }; local:f(1), undeclared:f(1), $undeclared");
    for(final String name : new String[] { "local:f($", "a)", "local:f(1)", "undeclared:f",
        "undeclared" }) {
      assertNull(renaming("a.xq", name), name);
    }
  }

  /**
   * Line endings, encodings and syntax errors.
   * @throws IOException I/O exception
   */
  @Test public void contents() throws IOException {
    write("m.xqm", "module namespace m = 'm';\r\n\r\ndeclare function m:f() { 'ä' };\r\n");
    final String query = "import module namespace m = 'm' at 'm.xqm';\r\n'ö',\r" +
      "m:f(),\n\r\nm:f()\r\n";
    write("a.xq", "\uFEFF" + query);
    rename("m.xqm", "m:f()", "long", Map.of(
      "m.xqm", "module namespace m = 'm';\r\n\r\ndeclare function m:long() { 'ä' };\r\n",
      "a.xq", "\uFEFF" + query.replace("m:f", "m:long")));

    // contents that cannot be restored are rejected
    final IOFile file = new IOFile(sandbox(), "b.xq");
    for(final Charset charset : new Charset[] { StandardCharsets.ISO_8859_1,
        StandardCharsets.UTF_16 }) {
      final byte[] contents = query.getBytes(charset);
      file.write(contents);
      paths.add(file.path());
      assertEquals(file.path(), renaming("m.xqm", "m:f()").find(paths));
      assertArrayEquals(contents, file.read());
    }
    // syntax errors
    write("b.xq", query + "+");
    assertEquals(file.path(), renaming("m.xqm", "m:f()").find(paths));
    // files without references are ignored
    write("b.xq", query.replace("m:f", "m:g") + "+");
    assertNull(renaming("m.xqm", "m:f()").find(paths));
    file.write("import module namespace m = 'm' at 'm.xqm'; 'ö'".getBytes(
      StandardCharsets.ISO_8859_1));
    assertNull(renaming("m.xqm", "m:f()").find(paths));
  }

  /**
   * Writes a file.
   * @param name file name
   * @param contents contents
   */
  private void write(final String name, final String contents) {
    final IOFile file = new IOFile(sandbox(), name);
    write(file, contents);
    paths.add(file.path());
  }

  /**
   * Returns the renaming for a name in a file.
   * @param name file name
   * @param string string that starts with the name
   * @return renaming (can be {@code null})
   */
  private static Renaming renaming(final String name, final String string) {
    final IOFile file = new IOFile(sandbox(), name);
    try {
      final byte[] text = Token.token(Token.string(file.read()).replace("\r\n", "\n"));
      final int pos = Token.indexOf(text, Token.token(string));
      assertTrue(pos != -1, string);
      return new XQueryRename(new XQueryCode(text)).renaming(pos, new ModuleResolver() {
        @Override
        public ArrayList<IOFile> apply(final String uri, final String location) {
          final ArrayList<IOFile> files = new ArrayList<>();
          if(location != null) files.add((IOFile) file.merge(location));
          return files;
        }

        @Override
        public IOFile file() {
          return file;
        }
      });
    } catch(final IOException ex) {
      throw Util.notExpected(ex);
    }
  }

  /**
   * Renames a name in all files.
   * @param name file name
   * @param string string that starts with the name
   * @param to new name
   * @param expected changed files with their new contents ({@code null}: conflict)
   */
  private void rename(final String name, final String string, final String to,
      final Map<String, String> expected) {
    final Renaming renaming = renaming(name, string);
    assertNotNull(renaming, string);
    try {
      assertNull(renaming.find(paths));
    } catch(final IOException ex) {
      throw Util.notExpected(ex);
    }
    assertEquals(expected != null, renaming.valid(Token.token(to)), string + " -> " + to);
    if(expected == null) return;

    final TreeMap<String, String> results = new TreeMap<>(), paths2 = new TreeMap<>();
    renaming.apply(Token.token(to)).forEach((path, change) ->
      results.put(path, Token.string(change.after())));
    expected.forEach((path, text) -> paths2.put(new IOFile(sandbox(), path).path(), text));
    assertEquals(paths2, results);
  }
}
