package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.query.parse.gen.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for parser-derived declarations and unfinished declaration headers.
 *
 * @author BaseX Team, BSD License
 */
public final class XQueryDeclarationsTest {
  /** A function named declare cannot turn later expression completion into prolog completion. */
  @Test public void declareFunctionCall() {
    final String prolog = "declare default function namespace 'urn:test'; " +
      "declare function declare() { () }; ";
    XQueryAnalysis previous = XQueryAnalysis.parse(Token.token(prolog + "fn:co"), () -> false);
    for(final String body : new String[] {
      "declare(), fn:count(1), fn:co", "declare(), fn:co", "declare( fn:co", "declare#0, fn:co"
    }) {
      final byte[] text = Token.token(prolog + body);
      final ArrayList<Completion> completions = candidates(new SyntaxXQuery(), text, text.length);
      assertTrue(completions.stream().anyMatch(candidate ->
        candidate != null && candidate.match().equals("fn:count")), body);
      final XQueryAnalysis updated = previous.update(text, 16384);
      assertNotNull(updated, body);
      final SyntaxXQuery syntax = new SyntaxXQuery();
      syntax.analysis(updated);
      assertEquals(completions, candidates(syntax, text, text.length), body);
      previous = updated;
    }
  }

  /** Complete reductions identify names and direct parameters despite nested types and values. */
  @Test public void completeReductions() {
    final String query = "declare %ann('function', 'record') function Q{urn:test}outer(" +
      "$callback as function($inside as xs:int) as xs:int, " +
      "$value as map(*) := function($shadow) { $shadow }, $plain (: comment :)) " +
      "{ let $body := 1 return $body }; " +
      "declare variable $Q{urn:test}value as xs:int := let $nested := 1 return $nested; " +
      "declare type Q{urn:test}type as record(field as xs:string); " +
      "declare record base(id as xs:int); " +
      "declare %ann('type') record child extends base(%fixed required as xs:int := 1, " +
      "items as array(*) := [1, 2], data as record(key as xs:string)); ()";
    final byte[] text = Token.token(query);
    final XQueryAnalysis analysis = XQueryColors.analyze(text, () -> false);
    assertTrue(analysis.complete);
    final XQueryDeclarations declarations = new XQueryDeclarations(analysis);
    assertEquals(List.of("Q{urn:test}outer", "$Q{urn:test}value", "base", "child"),
      declarations.values.stream().map(Declaration::name).toList());
    assertEquals("(callback, value?, plain)", declarations.values.getFirst().args());
    assertEquals("(required?, items?, data)", declarations.values.getLast().args());
    assertTrue(declarations.types.contains(Token.token("Q{urn:test}type")));
    assertTrue(declarations.fields.contains(Token.token("required")));
    assertFalse(declarations.fields.contains(Token.token("field")));
    assertFalse(declarations.fields.contains(Token.token("key")));
  }

  /** A finished header remains useful when the body has no complete declaration reduction. */
  @Test public void unreducedBodies() {
    for(final String body : new String[] { "{", "{ 1 + ) }; ()" }) {
      final String query = "declare %private function Q{urn:test}f(" +
        "$first as function($nested as item()) as item(), $second := [1, 2]) " + body;
      final byte[] text = Token.token(query);
      final XQueryAnalysis analysis = XQueryAnalysis.parse(text, () -> false);
      assertTrue(Arrays.stream(analysis.constructs).noneMatch(
        node -> node.sym() == Sym.FunctionDecl));
      final XQueryDeclarations declarations = new XQueryDeclarations(analysis);
      assertEquals("Q{urn:test}f", declarations.values.getFirst().name());
      assertEquals("(first, second?)", declarations.values.getFirst().args());
    }
  }

  /**
   * Recovery before a complete variable declaration cannot supply its name from an earlier token.
   */
  @Test public void reducedVariableAfterError() {
    for(final String body : new String[] { "{$Q{urn:test}x$};", "{$Q{urn:test}x}$;" }) {
      final String query = "declare function Q{urn:test}f($Q{urn:test}x) " + body +
        " declare variable $Q{urn:test}v := 1; Q{urn:test}f(";
      final ArrayList<Declaration> declarations = declarations(query);
      assertEquals(List.of("Q{urn:test}f", "$Q{urn:test}v"),
        declarations.stream().map(Declaration::name).toList());
    }
  }

  /** Nested defaults, annotations and sequence types do not introduce extra parameters. */
  @Test public void signatures() {
    final String query = "declare %rest:query-param('p', '{$p}', 1) function Q{urn:test}f(" +
      "$first := function($hidden as item()) { $hidden }, " +
      "$second as map(*), $third := map { 'key': [1, 2] }) external; " +
      "declare variable $Q{urn:test}value as item()* external;";
    final ArrayList<Declaration> declarations = declarations(query);
    assertEquals(2, declarations.size());
    assertEquals("Q{urn:test}f", declarations.getFirst().name());
    assertEquals("(first?, second, third?)", declarations.getFirst().args());
    assertEquals("$Q{urn:test}value", declarations.getLast().name());
    assertEquals("", declarations.getLast().args());
  }

  /** Record fields and their defaults are derived from field reductions. */
  @Test public void records() {
    final String query = "declare record base(id as xs:integer); " +
      "declare %private record child extends base(name, " +
      "%fixed flag as xs:boolean := true(), items := [1, 2]); ";
    final ArrayList<Declaration> declarations = declarations(query);
    assertEquals(List.of("base", "child"), declarations.stream().map(Declaration::name).toList());
    assertEquals("(name, flag?, items?)", declarations.getLast().args());
    assertTrue(proposed(query + "$r?", "items"));
    assertTrue(proposed(query + "declare variable $v as ", "child"));
  }

  /** Completed signatures survive errors in bodies, and later declarations remain available. */
  @Test public void recovery() {
    final String query = "declare function broken($first, $second := [1, 2]) { 1 + ) }; " +
      "declare function good($third) { <a>declare function fake() {}</a> }; good(";
    final ArrayList<Declaration> declarations = declarations(query);
    assertEquals(List.of("broken", "good"),
      declarations.stream().map(Declaration::name).toList());
    assertEquals("(first, second?)", declarations.getFirst().args());
    assertEquals("(third)", declarations.getLast().args());
    assertTrue(proposed(query, "third := "));
  }

  /** The header fallback keeps names, bindings and snippets available while typing. */
  @Test public void unfinished() {
    final String query = "declare %private function f($first, $second := [1, 2]) {";
    assertEquals("(first, second?)", declarations(query).getFirst().args());
    assertTrue(proposed(query + " $", "$first"));
    assertTrue(proposed(query + " $", "$second"));
    assertTrue(proposed("declare function f($first as xs:", "$first"));
    assertTrue(proposed("declare function f($first, $", "$first"));
    assertTrue(proposed("declare (: c :) %private ", "function |() {};"));
    assertTrue(proposed("declare %private f", "function |() {};"));
    assertTrue(proposed("declare default ", "function namespace '|';"));
    assertFalse(proposed("declare %private function ", "count(|)"));
    assertEquals(List.of("f", "g"), declarations(
      "declare function f($first, ; declare function g($second) {};").stream().
      map(Declaration::name).toList());
  }

  /** Partial signatures retain bindings but do not expose incomplete record types or fields. */
  @Test public void partialSignatureFacts() {
    final String function = "declare function f($first, $second as xs:";
    assertTrue(proposed(function, "$first"));
    assertTrue(proposed(function, "$second"));
    final byte[] text = Token.token("declare record partial(first, second := [1, 2]");
    final XQueryDeclarations declarations = new XQueryDeclarations(
      XQueryAnalysis.parse(text, () -> false));
    assertEquals("()", declarations.values.getFirst().args());
    assertTrue(declarations.types.isEmpty());
    assertTrue(declarations.fields.isEmpty());
    assertTrue(proposed("declare record empty(); declare variable $v as ", "empty"));
  }

  /** Version declarations and comments do not hide the library namespace prefix. */
  @Test public void modulePrefix() {
    assertTrue(proposed("(: leading :) xquery version '4.0'; " +
      "(: module :) module namespace mod = 'urn:test'; declare %private ",
      "function mod:|() {};"));
  }

  /** Completion stays suppressed throughout a URI-qualified declaration name. */
  @Test public void qualifiedNames() {
    for(final String query : new String[] {
      "declare function Q{urn:test}f|",
      "declare variable $Q{urn:test}v|",
      "declare function Q{urn:test}f|oo($value) { $value };",
      "declare variable $Q{urn:test}v|alue := 1;",
      "declare %private function Q{urn:\u00e9\ud83d\ude00}pr\u00e9:f|",
      "declare %private variable $Q{urn:\u00e9\ud83d\ude00}pr\u00e9:v|",
      "declare function local:f|",
      "declare variable $local:v|"
    }) {
      final int caret = Token.token(query.substring(0, query.indexOf('|'))).length;
      final byte[] text = Token.token(query.replace("|", ""));
      assertTrue(candidates(new SyntaxXQuery(), text, caret).isEmpty(), query);
    }
    for(final String query : new String[] {
      "declare function Q{urn:test}f() { cou| }",
      "declare variable $Q{urn:test}v := cou|"
    }) {
      final int caret = Token.token(query.substring(0, query.indexOf('|'))).length;
      final byte[] text = Token.token(query.replace("|", ""));
      assertTrue(candidates(new SyntaxXQuery(), text, caret).stream().anyMatch(
        candidate -> candidate != null && candidate.value().equals("count(|)")), query);
    }
  }

  /** Incremental analysis preserves name suppression after edits to qualified names. */
  @Test public void qualifiedNamesAfterEdit() {
    final String original = "declare function Q{urn:\u00e9\ud83d\ude00}old() {}; " +
      "declare variable $Q{urn:\u00e9\ud83d\ude00}value := 1;";
    final XQueryAnalysis before = XQueryAnalysis.parse(Token.token(original), () -> false);
    for(final String name : new String[] { "f", "v" }) {
      final boolean function = name.equals("f");
      final String changed = function ? original.replace("old", name) :
        original.replace("value", name);
      final byte[] text = Token.token(changed);
      final XQueryAnalysis updated = before.update(text, 16384);
      assertNotNull(updated);
      final SyntaxXQuery syntax = new SyntaxXQuery();
      syntax.analysis(updated);
      final int end = changed.indexOf('}', changed.indexOf(function ? "function" : "variable")) +
        1 + name.length();
      assertTrue(candidates(syntax, text, Token.token(changed.substring(0, end)).length).isEmpty(),
        changed);
    }
  }

  /** Incremental edits retain signatures and rebase UTF-8 positions and line numbers. */
  @Test public void incremental() {
    final StringBuilder module = new StringBuilder("module namespace m = 'urn:test';\n");
    for(int f = 0; f < 350; f++) {
      module.append("declare function m:f").append(f).append("($value) { $value };\n");
    }
    module.append("declare function m:last($first, $second := 2) { $first };");
    final String original = module.toString();
    final XQueryAnalysis before = XQueryAnalysis.parse(Token.token(original), () -> false);
    for(final String changed : new String[] {
      original.replace("declare function m:f100($value)",
        "(: \u00e9\ud83d\ude00 :)\ndeclare function m:caf\u00e9($renamed := map { 'x': [1, 2] })"),
      original.replace("m:last($first, $second := 2) { $first };", "m:last($first, $")
    }) {
      final byte[] text = Token.token(changed);
      final XQueryAnalysis updated = before.update(text, 16384);
      assertNotNull(updated);
      final SyntaxXQuery syntax = new SyntaxXQuery();
      syntax.analysis(updated);
      assertEquals(new SyntaxXQuery().declarations(text), syntax.declarations(text));
    }
    final String changed = original.replace("m:f100($value)", "m:caf\u00e9($renamed := [1, 2])");
    final Declaration renamed = declarations(changed).stream().filter(
      declaration -> declaration.name().equals("m:caf\u00e9")).findFirst().orElseThrow();
    assertEquals("(renamed?)", renamed.args());
    assertEquals(Token.token(changed.substring(0, changed.indexOf("m:caf\u00e9"))).length,
      renamed.pos());
  }

  /**
   * Repeated edits switch between reduced declarations and recovered headers without stale facts.
   */
  @Test public void reductionTransitions() {
    final StringBuilder module = new StringBuilder("module namespace m = 'urn:test';\n");
    for(int f = 0; f < 350; f++) {
      module.append("declare function m:f").append(f).append("($value) { $value };\n");
    }
    final String prefix = module.toString();
    XQueryAnalysis previous = XQueryAnalysis.parse(Token.token(prefix +
      "declare function Q{urn:test}tail($first, $second := [1, 2]) { $first };"), () -> false);
    for(final String tail : new String[] {
      "declare function Q{urn:test}tail($first, $second := [1, 2]) { $fi",
      "(: \u00e9\ud83d\ude00 :)\ndeclare function Q{urn:test}caf\u00e9(" +
        "$renamed as function($nested as xs:int) as xs:int, $more := map { 'k': [1, 2] }) " +
        "{ $renamed };",
      "declare function Q{urn:test}caf\u00e9($renamed as xs:int, $more as xs:"
    }) {
      final String query = prefix + tail;
      final byte[] text = Token.token(query);
      final XQueryAnalysis updated = previous.update(text, 16384);
      assertNotNull(updated);
      final SyntaxXQuery syntax = new SyntaxXQuery();
      syntax.analysis(updated);
      assertEquals(new SyntaxXQuery().declarations(text), syntax.declarations(text));
      if(tail.endsWith("$fi")) {
        assertTrue(candidates(syntax, text, text.length).stream().anyMatch(
          candidate -> candidate != null && candidate.value().equals("$first")));
      }
      previous = updated;
    }
  }

  /**
   * Returns declarations from current editor text.
   * @param query query
   * @return declarations
   */
  private static ArrayList<Declaration> declarations(final String query) {
    return new SyntaxXQuery().declarations(Token.token(query));
  }

  /**
   * Returns candidates using the same completion boundary and filtering as the editor.
   * @param syntax syntax
   * @param text text
   * @param caret caret position
   * @return candidates
   */
  private static ArrayList<Completion> candidates(final SyntaxXQuery syntax, final byte[] text,
      final int caret) {
    final TextEditor editor = new TextEditor(EditorOptions.DEFAULTS);
    editor.text(text);
    editor.pos(caret);
    final int start = editor.completionStart();
    assertTrue(syntax.completable(text, caret), Token.string(text));
    return Completions.candidates(Token.string(text, start, caret - start),
      syntax.completions(text, start, (uri, location) -> new ArrayList<>()));
  }

  /**
   * Checks if an insertion is offered at the end of unfinished input.
   * @param query query
   * @param value insertion
   * @return result
   */
  private static boolean proposed(final String query, final String value) {
    final byte[] text = Token.token(query);
    return new SyntaxXQuery().completions(text, text.length, (uri, location) -> new ArrayList<>()).
      stream().flatMap(Collection::stream).anyMatch(candidate -> candidate.value().equals(value));
  }
}
