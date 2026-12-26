package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.gui.dialog.DialogJump.*;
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
    final byte[] text = Token.token(query);
    final ArrayList<Target> usages = usages(text, "m:f()");
    assertEquals("[2: declare function m:f() {, 5: (m:f(),, 7: m:f())]", usages.toString());
    // positions are byte offsets
    for(final Target usage : usages) assertEquals("m:f", Token.string(text, usage.pos(), 3));

    // long lines are shortened
    final String string = "declare namespace m = 'm'; " + "m:f(), ".repeat(50) + 1;
    final String name = usages(Token.token(string), "m:f()").getFirst().name();
    assertTrue(name.length() < 110 && name.endsWith("…"), name);
  }

  /** Texts with other prefixes. */
  @Test public void prefixes() {
    final byte[] text = Token.token("module namespace x = 'm';\n" +
      "declare function x:f() { 1 };\ndeclare function x:g() { x:f(), x:f#0 };");
    assertEquals("[2: declare function x:f() { 1 };, 3: declare function x:g() { " +
      "x:f(), x:f#0 };, 3: declare function x:g() { x:f(), x:f#0 };]",
      usages(text, "m:f()").toString());
    // other names, arities and namespaces
    assertTrue(usages(text, "m:h()").isEmpty());
    assertTrue(usages(text, "Q{n}f()").isEmpty());
    // no contents
    assertTrue(usages(Token.EMPTY, "m:f()").isEmpty());
  }

  /**
   * Returns the usages of the symbol at the beginning of an expression.
   * @param text text
   * @param expr expression
   * @return usages
   */
  private static ArrayList<Target> usages(final byte[] text, final String expr) {
    final String prolog = "declare namespace m = 'm'; ";
    return Target.get(null, text, new XQueryCode(Token.token(prolog + expr)).symbol(
      prolog.length() + expr.indexOf('(') - 1, (uri, location) -> new ArrayList<>()).usages(text));
  }
}
