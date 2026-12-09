package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;

import org.basex.io.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.*;

/**
 * Tests for occurrence-based definition lookup.
 *
 * @author BaseX Team, BSD License
 */
public final class XQueryOccurrencesTest {
  /** Overloads prefer exact arity, then defaults, then a lone declaration. */
  @Test public void arities() {
    final String prolog = "declare function local:f($one) {}; " +
      "declare function local:f($two, $other := 2) {}; ";
    target(prolog + "local:|f(1)", "local:f($one)");
    target(prolog + "local:|f(1, 2)", "local:f($two");
    target(prolog + "1 => local:|f(2)", "local:f($two");
    target(prolog + "local:|f#2", "local:f($two");
    target(prolog + "local:|f(two := 1, other := 2)", "local:f($two");
    target(prolog + "local:|f()", null);
    target("declare function local:f($x, $y := 2) {}; local:|f(1)", "local:f($x");
    target("declare function local:f($x) {}; local:|f(1, 2)", "local:f($x");
    target("declare function count($x, $y) {}; |count(1)", null);
    target("declare default function namespace 'urn:test'; " +
      "declare function count($x, $y) {}; |count(1)", "count($x");
    target("declare function local:f($Q{urn:a,b}x) {}; " +
      "declare function local:f($x, $y) {}; local:|f(1)", "local:f($Q{");
  }

  /** A variable is visible only in its enclosing scope and after its binding expression. */
  @Test public void variables() {
    target("let $x := 1 return (let $x := $|x return $x)", "x := 1");
    target("let $x := $|x return $x", null);
    target("(let $x := 1 return $x), $|x", null);
    target("let $x := 1 return ((let $x := 2 return $x), $|x)", "x := 1");
    target("let $x := 1 return (function($x) { $x }, $|x)", "x := 1");
    target("declare function local:f($x) { $|x }; ()", "x)");
    target("declare function local:f($x) { $x }; $|x", null);
    target("let $x := 1, $y := $|x return $y", "x := 1");
    target("some $x in 1, $y in $|x satisfies $y", "x in 1");
    target("(some $x in 1 satisfies $x), $|x", null);
    target("declare variable $v := $w; declare variable $w := 1; $|w", "w := 1");
    target("copy $x := <x/>, $y := $|x modify () return $y", "x := <x/>");
    target("copy $x := $|x modify () return $x", null);
    target("(copy $x := <x/> modify () return $x), $|x", null);
    target("typeswitch(1) case $x as xs:integer return $|x default return 0", "x as");
    target("typeswitch(1) case $x as xs:integer return 1 default return $|x", null);
    target("typeswitch(1) case xs:string return '' default $x return $|x", "x return");
    target("for tumbling window $w in (1, 2) start when true() end when true() return $|w",
      "w in");
  }

  /** Recovery retains completed headers, URI-qualified names and open-call arities. */
  @Test public void incomplete() {
    final String prolog = "declare function Q{urn:test}f($x) {}; " +
      "declare function Q{urn:test}f($x, $y) {}; ";
    target(prolog + "Q{urn:test}|f(", "Q{urn:test}f($x)");
    target(prolog + "Q{urn:test}|f(1, ", "Q{urn:test}f($x, $y)");
    target(prolog + "Q{urn:test}|f(<e>{ 1, 2 }</e>, ", "Q{urn:test}f($x, $y)");
    target(prolog + "1 => Q{urn:test}|f(", "Q{urn:test}f($x, $y)");
    target("declare function local:f($x) { local:|f(", "local:f($x)");
    target("let $x := 1 return $|x +", "x := 1");
    target("declare function local:f($x) { $|x +", "x)");
    target("declare function local:f() {}; <e>{ local:|f(", "local:f()");
  }

  /** Record constructors include inherited fields and exclude fixed fields. */
  @Test public void records() {
    final String prolog = "declare record local:base(a); " +
      "declare record local:r extends local:base(%fixed b := 2, c := 3); " +
      "declare function local:r($x, $y, $z) {}; ";
    target(prolog + "local:|r(1, 2)", "local:r extends");
    target(prolog + "local:|r(1, 2, 3)", "local:r($x");
    target("declare type local:t as xs:integer; 1 instance of local:|t", "local:t as");
    target("declare default element namespace 'urn:test'; declare type t as xs:integer; " +
      "<e xmlns='urn:test'>{ 1 instance of |t }</e>", "t as");
  }

  /**
   * Import selection searches all hints and keeps arity when opening the destination.
   * @param dir directory
   * @throws IOException I/O exception
   */
  @Test public void imports(@TempDir final Path dir) throws IOException {
    final IOFile first = new IOFile(dir.resolve("first.xqm").toString());
    final IOFile second = new IOFile(dir.resolve("second.xqm").toString());
    first.write("module namespace m='urn:test'; declare function m:f($x) {}; " +
      "declare variable $m:v := 1; declare function m:g($m:local) { $m:local }; " +
      "declare type m:t as xs:integer; declare function m:t($x, $y) {};");
    second.write("module namespace m='urn:test'; declare function m:f($x, $y) {}; " +
      "declare function m:f($x, $y, $z := 3) {};");
    final String prolog = "import module namespace a='urn:test' at 'first.xqm', 'second.xqm'; " +
      "declare namespace b='urn:test'; ";
    final BiFunction<String, String, ArrayList<IOFile>> modules = (uri, location) ->
      new ArrayList<>(List.of(location.endsWith("first.xqm") ? first : second));
    final byte[] text = Token.token(prolog + "b:f(1, 2)");
    final SyntaxXQuery syntax = new SyntaxXQuery();
    final Definition definition = syntax.definition(text, text.length - 7, modules);
    assertNotNull(definition);
    assertEquals(second.path(), definition.location());
    assertEquals(2, definition.arity());
    assertEquals("Q{urn:test}f", definition.name());
    final Declaration target = syntax.declaration(second.read(), definition.name(),
      definition.arity());
    assertEquals("(x, y)", target.args());
    assertEquals("b:f(x, y)", syntax.outline(text, definition, modules));
    final byte[] variable = Token.token(prolog + "$b:v");
    assertEquals(first.path(),
      syntax.definition(variable, variable.length - 1, modules).location());
    final byte[] local = Token.token(prolog + "$b:local");
    assertFalse(syntax.definition(local, local.length - 1, modules).found());
    final byte[] type = Token.token(prolog + "1 instance of b:t");
    final Definition typed = syntax.definition(type, type.length - 1, modules);
    assertEquals(first.path(), typed.location());
    assertTrue(typed.type());
    assertEquals("Q{urn:test}t", typed.name());
    assertEquals(Token.string(first.read()).indexOf("m:t as"),
      syntax.declaration(first.read(), typed.name(), typed.arity(), typed.type()).pos());
    final byte[] missing = Token.token(prolog + "b:absent()");
    assertFalse(syntax.definition(missing, missing.length - 3, modules).found());
  }

  /**
   * Repository imports and base URIs use the same resolver as editor module loading.
   * @param dir directory
   * @throws IOException I/O exception
   */
  @Test public void locations(@TempDir final Path dir) throws IOException {
    final IOFile file = new IOFile(dir.resolve("module.xqm").toString());
    file.write("module namespace m='urn:test'; declare function m:f() {};");
    for(final String base : new String[] { "", "declare base-uri 'sub/'; ",
      "declare base-uri 'sub/query.xq'; ", "declare base-uri 'file:/modules/'; " }) {
      final String query = base + "import module namespace a='urn:test' at 'module.xqm'; a:f()";
      final String expected = base.isEmpty() ? "module.xqm" : base.contains("file:") ?
        "file:/modules/module.xqm" : "sub/module.xqm";
      final byte[] text = Token.token(query);
      assertEquals(file.path(), new SyntaxXQuery().definition(text, text.length - 3,
        (uri, location) -> {
          assertEquals("urn:test", uri);
          assertEquals(expected, location);
          return new ArrayList<>(List.of(file));
        }).location());
    }
    final byte[] text = Token.token("import module namespace a='urn:test'; a:f()");
    assertEquals(file.path(), new SyntaxXQuery().definition(text, text.length - 3,
      (uri, location) -> {
        assertEquals("urn:test", uri);
        assertNull(location);
        return new ArrayList<>(List.of(file));
      }).location());
  }

  /**
   * Relative, encoded and native hints resolve to the same module file.
   * @param dir directory
   * @throws IOException I/O exception
   */
  @Test public void files(@TempDir final Path dir) throws IOException {
    final IOFile source = new IOFile(dir.resolve("query #1.xq"));
    final IOFile sub = new IOFile(dir.resolve("sub folder"));
    sub.md();
    final IOFile file = new IOFile(sub, "mod ule.xqm");
    file.write("module namespace m='urn:test'; declare function m:f() {};");
    final String[] bases = { "sub folder/", "sub%20folder/", sub.path() + '/',
      sub.file().toURI().toString() };
    for(final String base : bases) {
      final byte[] text = Token.token("declare base-uri '" + base.replace("'", "''") + "'; " +
        "import module namespace a='urn:test' at 'mod%20ule.xqm'; a:f()");
      final Definition definition = new SyntaxXQuery().definition(text, text.length - 3,
        (uri, location) -> {
          final IOFile module = TextPanel.resolve(source, location);
          return module == null ? new ArrayList<>() : new ArrayList<>(List.of(module));
        });
      assertEquals(file.path(), definition.location(), base);
    }
  }

  /** Incremental scope and arity facts agree with a fresh parse after UTF-8 edits. */
  @Test public void incremental() {
    final String prolog = "declare function local:f($x) {}; " +
      "declare function local:f($x, $y) {}; ";
    XQueryAnalysis previous = XQueryAnalysis.parse(Token.token(prolog + "local:f(1)"), () -> false);
    for(final String query : new String[] { prolog + "local:f(1, 2)",
      "(: \u00e9\ud83d\ude00 :) " + prolog + "let $x := 1 return (local:f(1), $x)",
      "(: \u00e9\ud83d\ude00 :) " + prolog + "(let $x := 1 return local:f(1)), $x",
      prolog + "let $x := 1 return local:f($x, ",
      prolog.replace("($x, $y)", "($x, $y, $z := 3)") + "local:f(1, 2)" }) {
      final byte[] text = Token.token(query);
      final XQueryAnalysis fresh = XQueryAnalysis.parse(text, () -> false);
      final XQueryAnalysis updated = previous.update(text, 16384);
      assertNotNull(updated, query);
      assertArrayEquals(fresh.occurrences, updated.occurrences, query);
      final SyntaxXQuery syntax = new SyntaxXQuery();
      syntax.analysis(updated);
      for(final XQueryOccurrences.Occurrence use : fresh.occurrences) {
        assertEquals(new SyntaxXQuery().definition(text, use.start()),
          syntax.definition(text, use.start()), query + " at " + use.start());
      }
      previous = updated;
    }
  }

  /**
   * Checks the destination of a marked occurrence.
   * @param marked query with a vertical bar marking the caret
   * @param target destination substring, or {@code null}
   */
  private static void target(final String marked, final String target) {
    final int pos = Token.token(marked.substring(0, marked.indexOf('|'))).length;
    final String query = marked.replace("|", "");
    final Definition definition = new SyntaxXQuery().definition(Token.token(query), pos);
    assertNotNull(definition, marked);
    if(target == null) assertFalse(definition.found(), marked);
    else assertEquals(Token.token(query.substring(0, query.indexOf(target))).length,
      definition.pos(), marked);
  }
}
