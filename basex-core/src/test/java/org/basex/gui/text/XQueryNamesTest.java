package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.basex.core.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for namespace-aware definition lookup.
 *
 * @author BaseX Team, BSD License
 */
public final class XQueryNamesTest {
  /** Prefixes with the same URI identify the same functions, variables and bindings. */
  @Test public void aliases() {
    final String ns = "declare namespace a = 'urn:test'; declare namespace b = 'urn:test'; ";
    target(ns + "declare function a:f($x) { $x }; b:|f(1)", "a:f");
    target(ns + "declare function a:f($x) { $x }; b:|f#1", "a:f");
    target(ns + "declare variable $a:v := 1; $b:|v", "a:v");
    target(ns + "declare function a:f($a:x) { $b:|x }; ()", "a:x");
    target(ns + "let $a:x := 1 let $b:x := 2 return $a:|x", "b:x :=");
    target("declare namespace b='urn:other'; declare function Q{urn:test}f() {}; b:|f()", null);
    target("declare namespace a='urn:test'; declare namespace b='urn:other'; " +
      "declare function a:f() {}; b:|f()", null);
    target("declare function missing:f() {}; missing:|f()", "missing:f");
  }

  /** Default namespaces, predefined prefixes and URI-qualified names retain their meanings. */
  @Test public void expanded() {
    target("declare namespace a='urn:test'; declare function a:f() {}; Q{urn:test}|f()", "a:f");
    target("declare namespace a='urn:test'; declare function Q{urn:test}f() {}; a:|f()",
      "Q{urn:test}f");
    target("declare namespace a='urn:test'; declare function Q{urn:test}ignored:f() {}; a:|f()",
      "Q{urn:test}ignored:f");
    target("declare default function namespace 'urn:test'; declare namespace a='urn:test'; " +
      "declare function f() {}; a:|f()", "f()");
    target("declare default function namespace 'urn:test'; " +
      "declare function Q{urn:test}f() {}; |f()",
      "Q{urn:test}f");
    target("declare default element namespace 'urn:other'; declare function Q{}f() {}; |f()",
      "Q{}f");
    target("declare default function namespace 'urn:test'; declare variable $v := 1; $Q{}|v",
      "v :=");
    target("declare function local:f() {}; Q{" + Token.string(QueryText.LOCAL_URI) + "}|f()",
      "local:f");
  }

  /** Record constructors use the default type namespace, independently of function defaults. */
  @Test public void records() {
    final String prolog = "declare default element namespace 'urn:type'; " +
      "declare default function namespace 'urn:function'; declare namespace a='urn:type'; ";
    target(prolog + "declare record r(value); a:|r(1)", "r(value)");
    target(prolog + "declare record r(); Q{urn:type}|r()", "r()");
    target(prolog + "declare record r(); |r()", null);
    target(prolog + "import module namespace f='urn:function' at 'module.xqm'; " +
      "declare record |r();", null);
    final String module = "module namespace m='urn:type'; " +
      "declare default element namespace 'urn:type'; declare record r(value);";
    final String query = "import module namespace a='urn:type' at 'module.xqm'; a:r(1)";
    final Definition definition = new SyntaxXQuery().definition(Token.token(query),
      query.lastIndexOf("a:r"));
    assertNotNull(new SyntaxXQuery().declaration(Token.token(module), definition.name(), true));
  }

  /** URI literals decode references, escaped quotes and whitespace without reading lookalikes. */
  @Test public void literals() {
    target("(: \u00e9\ud83d\ude00 :) declare namespace a=' urn:a&amp;b '; " +
      "declare namespace b='urn:a&#38;b'; declare function a:f() {}; b:|f()", "a:f");
    target("declare namespace a='urn:it''s'; declare function a:f() {}; Q{urn:it's}|f()",
      "a:f");
    target("declare namespace a=\"urn:it's\"; declare function a:f() {}; " +
      "<x xmlns:p='urn:it''s'>{ p:|f() }</x>", "a:f");
    target("declare namespace a='urn:a&amp;b'; declare function a:f() {}; Q{urn:a&#38;b}|f()",
      "a:f");
    target("declare namespace a='urn:a&amp;lt;'; declare namespace b='urn:a&amp;lt;'; " +
      "declare function a:f() {}; b:|f()", "a:f");
    target("(: declare namespace b='urn:test'; :) declare function Q{urn:test}f() {}; b:|f()",
      null);
    target("declare function Q{urn:test}f() {}; ('declare namespace b=\"urn:test\";', b:|f())",
      null);
  }

  /** Constructor bindings shadow the prolog only within their own scopes. */
  @Test public void scopes() {
    final String prolog = "declare namespace a='urn:outer'; " +
      "declare function a:f() {}; declare function Q{urn:inner}f() {}; ";
    target(prolog + "<x xmlns:a='urn:inner'>{ a:|f() }</x>", "Q{urn:inner}f");
    target(prolog + "(<x xmlns:a='urn:inner'/>, a:|f())", "a:f");
    target(prolog + "<x xmlns:a='urn:inner'><y xmlns:a='urn:outer'>{ a:|f() }</y></x>", "a:f");
    target(prolog + "<x xmlns:b='urn:inner' v='{ b:|f() }'/>", "Q{urn:inner}f");
    target(prolog + "<x v='{ b:|f() }' xmlns:b='urn:inner'/>", "Q{urn:inner}f");
    target(prolog + "<x xmlns:a='urn:inner'>{ a:|f(", "Q{urn:inner}f");
    target(prolog + "<x xmlns:a='urn:missing'>{ a:|f() }</x>", null);
    target("declare function f() {}; <x xmlns='urn:element'>{ |f() }</x>", "f()");
  }

  /** Indexed bindings distinguish nested elements, siblings and names outside the constructors. */
  @Test public void indexedScopes() {
    final StringBuilder input = new StringBuilder("(: \u00e9\ud83d\ude00 :) (");
    final ArrayList<Integer> positions = new ArrayList<>();
    final ArrayList<String> expected = new ArrayList<>();
    for(int e = 0; e < 100; e++) {
      input.append("<a xmlns:p='urn:outer").append(e).append("'>{ ");
      positions.add(input.length());
      expected.add("Q{urn:outer" + e + "}f");
      input.append("p:f(), <b xmlns:p='urn:inner").append(e).append("'>{ ");
      positions.add(input.length());
      expected.add("Q{urn:inner" + e + "}f");
      input.append("p:f() }</b>, ");
      positions.add(input.length());
      expected.add("Q{urn:outer" + e + "}f");
      input.append("p:f() }</a>, ");
    }
    positions.add(input.length());
    expected.add(null);
    input.append("p:f())");
    final String query = input.toString();
    final XQueryNames names = new XQueryNames(XQueryAnalysis.parse(Token.token(query),
      () -> false));
    for(int p = 0; p < positions.size(); p++) {
      final int pos = Token.token(query.substring(0, positions.get(p))).length;
      assertEquals(expected.get(p), names.name("p:f", pos), "byte " + pos);
    }
  }

  /** Computed constructor bindings shadow the prolog without claiming a known URI. */
  @Test public void computed() {
    final String prolog = "declare namespace a='urn:test'; declare function a:f() {}; ";
    target(prolog + "<x xmlns:a=\"{ 'urn:test' }\">{ a:|f() }</x>", null);
    target(prolog + "<x xmlns:a=\"{ 'urn:test' }\">" +
      "<y xmlns:a='urn:test'>{ a:|f() }</y></x>", "a:f");
    target(prolog + "<x xmlns:a=\"{ 'urn:test' }\" v='{ a:|f() }'/>", null);
    final String query = prolog + "<x xmlns:a=\"{ 'urn:test' }\">{ a:f() }</x>";
    final byte[] text = Token.token(query);
    final SyntaxXQuery syntax = new SyntaxXQuery();
    final Definition definition = syntax.definition(text, query.lastIndexOf("a:f"));
    assertNull(syntax.outline(text, definition, (uri, location) -> new ArrayList<>()));
  }

  /** Imported targets retain their URI when the destination contains identical local names. */
  @Test public void imports() {
    final String module = "module namespace m='urn:test'; declare namespace other='urn:other'; " +
      "declare %private function other:f() {}; declare function m:f($x) { $x }; " +
      "declare variable $m:v := 1;";
    for(final String call : new String[] { "b:f()", "Q{urn:test}f()", "$b:v", "$Q{urn:test}v" }) {
      final String query = "import module namespace a='urn:test' at 'module.xqm'; " +
        "declare namespace b='urn:test'; " + call;
      final Definition definition = new SyntaxXQuery().definition(Token.token(query),
        Token.token(query.substring(0, query.lastIndexOf(call))).length + 1);
      assertNotNull(definition, query);
      assertEquals("module.xqm", definition.location(), query);
      final Declaration declaration = new SyntaxXQuery().declaration(Token.token(module),
        definition.name(), true);
      assertNotNull(declaration, query);
      assertEquals(call.startsWith("$") ? "$m:v" : "m:f", declaration.name(), query);
    }
    final String query = "import module 'urn:test' at 'module.xqm'; Q{urn:test}f()";
    final Definition definition = new SyntaxXQuery().definition(Token.token(query),
      query.length() - 3);
    assertEquals("module.xqm", definition.location());
    assertEquals("Q{urn:test}f", definition.name());
    final String escaped = "import module namespace a='urn:a&amp;lt;' at 'module.xqm'; " +
      "declare namespace b='urn:a&amp;lt;'; b:f()";
    final Definition ref = new SyntaxXQuery().definition(Token.token(escaped),
      escaped.length() - 3);
    assertEquals("module.xqm", ref.location());
    assertEquals("Q{urn:a&amp;lt;}f", ref.name());
    assertNotNull(new SyntaxXQuery().declaration(Token.token(
      "module namespace m='urn:a&amp;lt;'; declare function m:f() {};"), ref.name(), true));
  }

  /**
   * Outlines use the same expanded target as navigation.
   * @throws IOException I/O exception
   */
  @Test public void outlines() throws IOException {
    final IOFile dir = Sandbox.sandbox(), file = new IOFile(dir, "names.xqm");
    dir.md();
    file.write("module namespace m='urn:test'; declare namespace other='urn:other'; " +
      "declare default element namespace 'urn:test'; declare record r(value); " +
      "declare %private function other:f($wrong) {}; declare function m:f($right) {}; " +
      "declare variable $m:v as xs:int := 1;");
    try {
      final String prolog = "import module namespace a='urn:test' at 'names.xqm'; " +
        "declare namespace b='urn:test'; ";
      for(final String call : new String[] { "b:f(1)", "$b:v", "b:r(1)" }) {
        final byte[] text = Token.token(prolog + call);
        final SyntaxXQuery syntax = new SyntaxXQuery();
        final Definition definition = syntax.definition(text, Token.token(prolog).length + 1);
        assertEquals(call.startsWith("$") ? "$m:v as xs:int" :
          call.startsWith("b:r") ? "b:r(value)" : "b:f(right)",
          syntax.outline(text, definition, (uri, location) -> new ArrayList<>(List.of(file))));
      }
      final String query = "declare namespace a='urn:test'; declare namespace b='urn:test'; " +
        "declare function a:f($right) {}; b:f(1)";
      final byte[] text = Token.token(query);
      final SyntaxXQuery syntax = new SyntaxXQuery();
      assertEquals("b:f(right)", syntax.outline(text, syntax.definition(text, text.length - 3),
        (uri, location) -> new ArrayList<>()));
    } finally {
      file.delete();
    }
  }

  /** Namespace edits and unfinished calls use current, rebased reduction facts. */
  @Test public void incremental() {
    final String prolog = "declare namespace b='urn:old'; declare function Q{urn:old}f() {}; " +
      "declare function Q{urn:new}f() {}; ";
    XQueryAnalysis previous = XQueryAnalysis.parse(Token.token(prolog + "b:f()"), () -> false);
    for(final String query : new String[] {
      prolog.replace("b='urn:old'", "b='urn:new'") + "b:f()",
      "(: \u00e9\ud83d\ude00 :) " + prolog + "b:f(",
      prolog + "<x xmlns:b='urn:new'>{ b:f("
    }) {
      final byte[] text = Token.token(query);
      final XQueryAnalysis updated = previous.update(text, 16384);
      // Opening a constructor around an unchanged suffix requires a fresh parse.
      if(query.contains("xmlns:")) assertNull(updated, query);
      else assertNotNull(updated, query);
      final int pos = Token.token(query.substring(0, query.lastIndexOf("b:f"))).length + 2;
      final SyntaxXQuery syntax = new SyntaxXQuery();
      syntax.analysis(updated != null ? updated : previous);
      final Definition definition = syntax.definition(text, pos);
      assertEquals(new SyntaxXQuery().definition(text, pos), definition);
      assertTrue(definition.found(), query);
      previous = syntax.analyze(text);
    }
  }

  /**
   * Checks the declaration reached from a marked name.
   * @param query query with a vertical bar marking the caret
   * @param target declaration substring, or {@code null} if unresolved
   */
  private static void target(final String query, final String target) {
    final int pos = Token.token(query.substring(0, query.indexOf('|'))).length;
    final String input = query.replace("|", "");
    final Definition definition = new SyntaxXQuery().definition(Token.token(input), pos);
    assertNotNull(definition, query);
    if(target == null) {
      assertFalse(definition.found(), query);
    } else {
      assertEquals(Token.token(input.substring(0, input.indexOf(target))).length,
        definition.pos(), query);
    }
  }
}
