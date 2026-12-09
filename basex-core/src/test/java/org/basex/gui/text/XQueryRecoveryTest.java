package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for completion of editing fragments without changing recovery choices.
 *
 * @author BaseX Team, BSD License
 */
public final class XQueryRecoveryTest {
  /** Delimiters, keyword suffixes and placeholder recipes retain their original ordering. */
  @Test public void suffixes() {
    for(final String[] example : new String[][] {
      { "map {'x': (1", "map {'x': (1)}" },
      { "[1", "[1]" }, { "(1", "(1)" },
      { "\"text", "\"text\"" }, { "'text", "'text'" },
      { "<a", "<a/>" }, { "<a>", "<a></_>" }, { "<a></", "<a></_>" },
      { "<!--text", "<!--text-->" },
      { "<a><![CDATA[text", "<a><![CDATA[text]]></_>" },
      { "<?pi text", "<?pi text?>" }, { "(# p text", "(# p text#){}" },
      { "`text", "`text`" }, { "``[text", "``[text]``" },
      { "declare variable $v := 1", "declare variable $v := 1;()" },
      { "if(1)", "if(1){}" }, { "if(1) then 2", "if(1) then 2" },
      { "for $x in 1", "for $x in 1 return ()" },
      { "for $x", "for $x in () return ()" },
      { "let $x := 1", "let $x := 1 return ()" },
      { "(: text", "(: text:)()" }, { "<a x=", "<a x=\"\"/>" },
      { "declare function Q{urn:test}f($x) {", "declare function Q{urn:test}f($x) {};()" }
    }) {
      final byte[] completed = XQueryRecovery.complete(Token.token(example[0]), () -> false);
      assertNotNull(completed, example[0]);
      assertEquals(example[1], Token.string(completed), example[0]);
      assertTrue(XQueryRecovery.accepts(completed), example[0]);
    }
    assertNull(XQueryRecovery.complete(Token.token("some $x"), () -> false));
  }
}
