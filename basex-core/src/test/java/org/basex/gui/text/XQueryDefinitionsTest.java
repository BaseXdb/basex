package org.basex.gui.text;

import static org.basex.query.parse.gen.Sym.*;
import static org.basex.util.Token.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.basex.build.json.*;
import org.basex.io.*;
import org.basex.io.parse.json.*;
import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.junit.jupiter.api.*;

/**
 * Definition fixtures shared with basex-lsp.
 *
 * @author BaseX Team, BSD License
 */
public final class XQueryDefinitionsTest {
  /**
   * Runs each shared fixture as a named test.
   * @return tests
   * @throws IOException I/O exception
   * @throws QueryException query exception
   */
  @TestFactory public Collection<DynamicTest> definitions() throws IOException, QueryException {
    final ArrayList<DynamicTest> tests = new ArrayList<>();
    final JsonParserOptions options = new JsonParserOptions();
    options.set(JsonOptions.FORMAT, JsonOptions.JsonFormat.W3);
    try(InputStream input = getClass().getResourceAsStream("definitions.json")) {
      assertNotNull(input, "Missing shared definition fixtures");
      final XQArray cases = (XQArray) JsonConverter.get(options).
        convert(new IOContent(input.readAllBytes()));
      for(final Value value : cases.members()) {
        final XQMap row = (XQMap) value;
        final String name = string(row.get(Str.get("name")).itemAt(0).string(null));
        final String query = string(row.get(Str.get("query")).itemAt(0).string(null));
        tests.add(DynamicTest.dynamicTest(name, () -> definition(query)));
      }
    }
    assertFalse(tests.isEmpty(), "Empty shared definition fixtures");
    return tests;
  }

  /** Unfinished header and a complete overload: the call goes to the complete one. */
  @Test public void unfinishedWithComplete() {
    definition("declare function \u2039local:f\u203a($a) { () };\n" +
      "declare function local:g() { local:|f(1, 2) };\n" +
      "declare function local:f(");
  }

  /** Partly typed unfinished header and a complete overload. */
  @Test public void unfinishedPartlyTyped() {
    definition("declare function \u2039local:f\u203a($a) { () };\n" +
      "declare function local:g() { local:|f(1, 2) };\n" +
      "declare function local:f($a, $b");
  }

  /** Only an unfinished declaration exists: the call goes to it. */
  @Test public void unfinishedOnly() {
    definition("declare function local:g() { local:|f(1) };\n" +
      "declare function \u2039local:f\u203a(");
  }

  /** Two complete overloads and an unfinished one: the exact arity wins. */
  @Test public void unfinishedExactArity() {
    definition("declare function local:f($a) { () };\n" +
      "declare function \u2039local:f\u203a($a, $b) { () };\n" +
      "declare function local:g() { local:|f(1, 2) };\n" +
      "declare function local:f(");
  }

  /**
   * Compares a marked definition with the GUI result in UTF-16 offsets.
   * @param query marked query
   */
  private static void definition(final String query) {
    final StringBuilder text = new StringBuilder();
    int cursor = -1, start = -1, end = -1;
    for(int p = 0; p < query.length(); p++) {
      final char ch = query.charAt(p);
      switch(ch) {
        case '|' -> {
          assertEquals(-1, cursor, "Duplicate cursor marker");
          cursor = text.length();
        }
        case '\u2039' -> {
          assertEquals(-1, start, "Duplicate declaration marker");
          start = text.length();
        }
        case '\u203a' -> {
          assertTrue(start >= 0 && end == -1, "Unpaired declaration marker");
          end = text.length();
        }
        default -> text.append(ch);
      }
    }
    assertTrue(cursor >= 0, "Missing cursor marker");
    assertEquals(start < 0, end < 0, "Unpaired declaration marker");
    final String source = text.toString();
    final byte[] bytes = token(source);
    final SyntaxXQuery syntax = new SyntaxXQuery();
    final Definition definition =
      syntax.definition(bytes, token(source.substring(0, cursor)).length);
    assertNotNull(definition, query);
    if(start < 0) {
      assertFalse(definition.found(), query);
    } else {
      assertTrue(definition.found(), query);
      assertNull(definition.location(), query);
      final XQueryAnalysis data = syntax.analyze(bytes);
      final XQueryAnalysis.Token name = data.at(definition.pos());
      assertNotNull(name, query);
      int from = name.start();
      final XQueryAnalysis.Token before = data.previous(from);
      // The GUI positions the caret after '$'; shared variable extents include it.
      if(before != null && before.sym() == DOLLAR) from = before.start();
      assertArrayEquals(new int[] { start, end }, new int[] {
        string(bytes, 0, from).length(), string(bytes, 0, name.end()).length()
      }, query);
    }
  }
}
