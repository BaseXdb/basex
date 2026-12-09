package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;

/**
 * Tests for the JSON syntax highlighter ({@link SyntaxJSON}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxJSONTest extends SyntaxTest {
  /** Numbers are tokenized into several parts and must be highlighted as a whole. */
  @Test public void numbers() {
    check("{\"a\":-1.5e-3}", "CSSSCNNNNNNNC");
    check("[0,1]", "CNCNC");
    check("[-0.5e-10,1E+3,10]", "CNNNNNNNNCNNNNCNNC");
    // invalid numbers are flagged as a whole
    check("[.5,+1,01,1e,1x,1.,1.e3,-,-a]", "CRRCRRCRRCRRCRRCRRCRRRRCRCRRC");
  }

  /** Strings, keywords and invalid characters. */
  @Test public void values() {
    check("[true,null]", "CKKKKCKKKKC");
    // escaped quotes do not end a string
    check("[\"a\\\"b\"]", "CSSSSSSC");
    // invalid characters are flagged
    check("[x]", "CRC");
  }

  /**
   * Compares the colors that are assigned to a document with the expected legend.
   * @param json JSON string
   * @param expected expected legend
   */
  private static void check(final String json, final String expected) {
    assertEquals(expected, legend(new SyntaxJSON(), json, "KVNCSR"), json);
  }
}
