package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Color;
import java.util.*;

import org.basex.*;
import org.basex.gui.layout.*;
import org.basex.io.*;
import org.basex.query.edit.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.junit.jupiter.api.*;

/**
 * Tests for module imports in XQuery texts.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XQueryImportsTest extends SandboxTest {
  /** Import to be added. */
  private static final String IMPORT = "import module namespace x = 'x' at 'x.xqm';";

  /** Position of a new import. */
  @Test public void add() {
    add("|1");
    add("(: comment :)\n\n|1");
    // the documentation belongs to the declaration
    add("|(:~ doc :)\ndeclare function local:f() { 1 }; 1");
    add("(: (: a :)\n\n b :)\n\n|(:~ doc :)\ndeclare function local:f() { 1 }; 1");
    // library modules
    add("module namespace m = 'm';\n\n|\n\ndeclare function m:f() { 1 };");
    add("xquery version '4.0';\n\n|\n1");
    add("xquery version '4.0';\nmodule namespace m = 'm';\n\n|\n");
    // existing imports
    add("import module namespace m = 'm';\n|\n1");
    add("import module namespace m = 'm'; (: m :)\n|\n1");
    add("module namespace m = 'm';\nimport module namespace a = 'a';\n" +
      "declare namespace b = 'b';\nimport module namespace c = 'c';\n|\n" +
      "declare variable $m:x := 1;");
  }

  /**
   * Adds an import to a text.
   * @param expected expected result: vertical bar for the position of the import
   */
  private static void add(final String expected) {
    final int i = expected.indexOf('|');
    final String before = expected.substring(0, i), after = expected.substring(i + 1);
    // whitespace that is added with the import
    final boolean first = i == 0 || before.endsWith(":)\n\n");
    final String string = first ? before + after : before.stripTrailing() + after;
    final byte[] text = Token.token(string);
    assertEquals(first ? before + IMPORT + "\n\n" + after : before + IMPORT + after, Token.string(
      Edit.apply(text, new XQueryImports(new XQueryCode(text).tree).add(IMPORT))), string);
  }

  /** Completions that require an import. */
  @Test public void completions() {
    write("lib/m.xqm", "module namespace m = 'http://m'; declare function m:func($a) { 1 }; " +
      "declare function m:func($a, $b) { 1 }; declare variable $m:var := 1; " +
      "declare %private function m:priv() { 1 }; declare record m:rec(a); " +
      "declare type m:type as xs:string;");
    write("n.xqm", "module namespace n = 'it''s &amp; //////'; " +
      "declare function n:func() { 1 };");
    write("main.xq", "declare function local:func() { 1 }; 1");

    final String m = "import module namespace m = 'http://m' at 'lib/m.xqm';";
    final String n = "import module namespace n = 'it''s &amp; //////' at 'n.xqm';";
    // the directories of a module are listed in reverse order
    final String dir = BaseXLayout.reversePath(new IOFile(sandbox(), "n.xqm"));
    final String mi = " · m.xqm · lib/" + dir + ' ' + m, ni = " · n.xqm · " + dir + ' ' + n;
    completions("func", "func", "n:func()" + ni, "m:func(a, b?)" + mi);
    completions("m:", "m:", "m:func(a, b?)" + mi, "m:rec(a)" + mi,
      "m:type(value?)" + mi);
    completions("$m:v", "$m:v", "$m:var" + mi);
    completions("m:priv", "m:priv");
    completions("1 instance of m:", "m:", "m:rec" + mi, "m:type" + mi);
    // prefix or module is already in use
    completions(m + " m:priv", "m:priv");
    completions("declare namespace n = 'n'; n:func", "n:func");
    completions("import module namespace o = 'http://m'; m:func", "m:func");
    completions("module namespace m = 'http://m'; declare function m:f() { m:rec", "m:rec");
    // locations are relative to the static base URI
    final String nl = ni.replace("at 'n.xqm'", "at '../n.xqm'");
    completions("declare base-uri 'lib/'; n:func", "n:func", "n:func()" + nl);
    completions("declare base-uri 'lib/x.xq'; n:func", "n:func", "n:func()" + nl);
    completions("declare base-uri 'lib/.'; n:func", "n:func", "n:func()" + nl);
    completions("declare base-uri 'lib/..'; n:func", "n:func", "n:func()" + ni);
  }

  /**
   * Compares the candidates that require an import with the expected ones.
   * @param query query string
   * @param word completed string
   * @param expected labels and imports
   */
  private static void completions(final String query, final String word, final String... expected) {
    final SyntaxXQuery syntax = new SyntaxXQuery();
    syntax.init(Color.BLACK);
    final StringList list = new StringList();
    for(final Completion completion : Completions.candidates(word, syntax.completions(
        Token.token(query), query.length() - word.length(), new Resolver(), null))) {
      if(completion != null && completion.imprt() != null)
        list.add(completion.label() + completion.info() + ' ' + completion.imprt());
    }
    assertArrayEquals(expected, list.finish(), query);
  }

  /** Missing imports. */
  @Test public void missing() {
    write("lib/m.xqm", "module namespace m = 'http://m'; declare function m:f($a) { 1 }; " +
      "declare variable $m:x := 1; declare %private function m:p() { 1 }; declare record m:r(a); " +
      "declare type m:t as xs:string;");
    write("n.xqm", "module namespace n = 'n'; declare function n:f() { 1 };");
    final String m = "import module namespace m = 'http://m' at 'lib/m.xqm';";
    final String n = "import module namespace n = 'n' at 'n.xqm';";
    for(final String expr : new String[] { "m:f(1)", "m:f#1", "1 => m:f()", "$m:x",
        "1 instance of m:r", "m:f($m:x)", "1 instance of m:t", "m:f(1), m:t('x')" }) {
      missing(expr, m + "\n\n" + expr);
    }
    missing("m:f(1), n:f()", m + '\n' + n + "\n\nm:f(1), n:f()");
    missing(n + "\nm:f(1), n:f()", n + '\n' + m + "\nm:f(1), n:f()");
    missing("declare base-uri 'lib/'; m:f(1)",
      m.replace("lib/", "") + "\n\ndeclare base-uri 'lib/'; m:f(1)");
    // unknown, private or bound names
    for(final String query : new String[] { "m:g(1)", "m:f()", "m:p()", "1 instance of m:u",
        "m:f(1), m:g(1)", "x:f()",
        "<m:a/>", "Q{m}f(1)", "declare namespace m = 'm'; m:f(1)", "let $m:x := 1 return $m:x",
        "import module namespace o = 'http://m'; m:f(1)" }) {
      missing(query, query);
    }
    // name at a position: known function, unknown function, wrong arity, bound prefix
    for(final String query : new String[] { "m:f(1)", "m:g(1)", "m:f()", "fn:f(1)" }) {
      final byte[] text = Token.token(query);
      assertEquals(query.equals("m:f(1)") ? m + "\n\n" + query : query, Token.string(
        Edit.apply(text, new XQueryCode(text).missing(0, new Resolver()))), query);
    }
    // several modules
    write("main.xq", "module namespace m = 'm2'; declare function m:f($a) { 1 }; " +
      "declare function m:g() { 1 };");
    missing("m:f(1)", "m:f(1)");
    missing("m:f(1), $m:x", m + "\n\nm:f(1), $m:x");
    missing("m:f(1), m:g()", "import module namespace m = 'm2' at 'main.xq';\n\nm:f(1), m:g()");
  }

  /**
   * Adds missing imports to a text.
   * @param text text
   * @param expected expected result
   */
  private static void missing(final String text, final String expected) {
    XQueryCleanupTest.clean(text, expected, cleanup -> cleanup.missing(new Resolver()));
  }

  /** Caret after a change of the imports. */
  @Test public void caret() {
    final TextEditor editor = new TextEditor(EditorOptions.DEFAULTS);
    editor.text(Token.token("ä:f()"));
    editor.pos(4);
    assertTrue(editor.apply(new XQueryImports(new XQueryCode(editor.text()).tree).
      add(IMPORT)));
    final int pos = IMPORT.length() + 6;
    assertEquals(pos, editor.pos());
    // caret in a removed import, and behind it
    for(final int[] p : new int[][] { { pos, 4 }, { 3, 0 } }) {
      editor.text(Token.token(IMPORT + "\n\nä:f()"));
      editor.pos(p[0]);
      assertTrue(editor.apply(organize(editor.text())));
      assertEquals("ä:f()", Token.string(editor.text()));
      assertEquals(p[1], editor.pos());
    }
    assertFalse(editor.apply(organize(editor.text())));
  }

  /** Removed and sorted imports. */
  @Test public void organize() {
    final String a = "import module namespace a = 'a';", b = "import module namespace b = 'b';",
      c = "import module namespace c = 'c' at 'c.xqm';", use = "a:f(), b:f(), c:f()";
    organize(a + '\n' + b + '\n' + c + '\n' + use, null);
    organize(a + ' ' + b + ' ' + c + ' ' + use, null);
    organize(c + '\n' + a + '\n' + b + '\n' + use, a + '\n' + b + '\n' + c + '\n' + use);
    // unused imports
    organize(c + '\n' + a + '\n' + b + "\n\nc:f(), a:f()", a + '\n' + c + "\n\nc:f(), a:f()");
    organize(c + '\n' + a + "\n\n1", "1");
    organize("module namespace m = 'm';\n\n" + a + "\n\ndeclare variable $m:x := 1;",
      "module namespace m = 'm';\n\ndeclare variable $m:x := 1;");
    organize("(:~ module :)\n" + a + "\n\ndeclare function local:f() { 1 }; 1",
      "(:~ module :)\n\ndeclare function local:f() { 1 }; 1");
    organize(a + "\nelement { $n } { }", null);
    organize("import module namespace a = 'a&amp;b';\nQ{ a&amp;b }f()", null);
    // groups
    organize(c + "\n\n" + b + '\n' + a + '\n' + use, a + '\n' + b + '\n' + c + '\n' + use);
    organize(a + "\n\n" + b + "\n \n\n" + c + "\n\n" + use, a + '\n' + b + '\n' + c + "\n\n" + use);
    organize(c + "\n\n(: b, a :)\n" + b + "\n\n" + a + '\n' + use,
      c + "\n\n(: b, a :)\n" + a + '\n' + b + '\n' + use);
    organize("(:\n\n:)\n" + a + "\n(:\n\n:)\n" + b + "\na:f(), b:f()", null);
    organize(b + "\ndeclare namespace d = 'd';\n" + a + '\n' + c + "\nb:f(), c:f()",
      b + "\ndeclare namespace d = 'd';\n" + c + "\nb:f(), c:f()");
    // comments
    organize("(: head :)\n" + b + " (: b :)\n(: a :)\n" + a + " (: a2 :)\n" + use,
      "(: head :)\n(: a :)\n" + a + " (: a2 :)\n" + b + " (: b :)\n" + use);
    organize(a + " (: a1 :) (: a2 :)\n" + b + " (: b :)\n\na:f()",
      a + " (: a1 :) (: a2 :)\n\na:f()");
    organize(b + '\n' + a + " (: a :) " + use, a + '\n' + b + " (: a :) " + use);
    organize(b + " (: b\n c :)\n" + a + '\n' + use, null);
    // no imports
    organize("1", null);
  }

  /**
   * Organizes the imports of a text.
   * @param text text
   * @param expected expected result ({@code null}: unchanged)
   */
  private static void organize(final String text, final String expected) {
    XQueryCleanupTest.clean(text, expected, XQueryCleanup::imports);
  }

  /**
   * Organizes the imports of a text.
   * @param text text
   * @return edits
   */
  private static List<Edit> organize(final byte[] text) {
    return new XQueryCleanup(new XQueryCode(text)).imports();
  }

  /**
   * Writes a file and caches its declarations.
   * @param name file name
   * @param contents contents
   */
  private static void write(final String name, final String contents) {
    final IOFile file = new IOFile(sandbox(), name);
    write(file, contents);
    ModuleCache.declarations(file);
  }

  /** Resolver for the files of this test. */
  private static final class Resolver implements ModuleResolver {
    @Override
    public ArrayList<IOFile> apply(final String uri, final String location) {
      return location == null ? new ArrayList<>() :
        new ArrayList<>(List.of(new IOFile(sandbox(), location)));
    }

    @Override
    public IOFile file() {
      return new IOFile(sandbox(), "new.xq");
    }

    @Override
    public ArrayList<String> libraries() {
      final ArrayList<String> paths = new ArrayList<>();
      for(final String name : new String[] { "lib/m.xqm", "n.xqm", "main.xq", "new.xq" }) {
        paths.add(new IOFile(sandbox(), name).path());
      }
      return paths;
    }
  }
}
