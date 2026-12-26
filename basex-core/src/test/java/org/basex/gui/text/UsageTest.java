package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.query.edit.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for finding the usages of names in XQuery files.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class UsageTest {
  /** Lines and positions. */
  @Test public void lines() {
    final String query = "declare namespace m = 'm';\ndeclare  function m:f() {\n  'ä', 1\n};\n" +
      "(m:f(),\n\n  m:f())";
    final ArrayList<Usage> usages = Usage.find(Token.token(query), symbol("m:f()"));
    assertEquals("[2: declare function m:f() {, 5: (m:f(),, 7: m:f())]", usages.toString());
    // positions are byte offsets
    final byte[] text = Token.token(query);
    for(final Usage usage : usages) assertEquals("m:f", Token.string(text, usage.pos(), 3));

    // long lines are shortened
    final String string = "declare namespace m = 'm'; " + "m:f(), ".repeat(50) + 1;
    final String code = Usage.find(Token.token(string), symbol("m:f()")).getFirst().code();
    assertTrue(code.length() < 110 && code.endsWith("…"), code);
  }

  /** Texts with other prefixes. */
  @Test public void prefixes() {
    final byte[] text = Token.token("module namespace x = 'm';\n" +
      "declare function x:f() { 1 };\ndeclare function x:g() { x:f(), x:f#0 };");
    assertEquals("[2: declare function x:f() { 1 };, 3: declare function x:g() { " +
      "x:f(), x:f#0 };, 3: declare function x:g() { x:f(), x:f#0 };]",
      Usage.find(text, symbol("m:f()")).toString());
    // other names, arities and namespaces
    assertTrue(Usage.find(text, symbol("m:h()")).isEmpty());
    assertTrue(Usage.find(text, symbol("Q{n}f()")).isEmpty());
    // no contents
    assertTrue(Usage.find(Token.EMPTY, symbol("m:f()")).isEmpty());
  }

  /**
   * Returns the symbol at the beginning of an expression.
   * @param expr expression
   * @return symbol
   */
  private static Declaration symbol(final String expr) {
    final String prolog = "declare namespace m = 'm'; ";
    return new XQueryCode(Token.token(prolog + expr)).symbol(
      prolog.length() + expr.indexOf('(') - 1, (uri, location) -> new ArrayList<>());
  }
}
