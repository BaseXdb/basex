package org.basex.gui.text;

import static org.basex.query.parse.gen.Sym.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;

/**
 * Tests for literal grammar spellings used by completion and recovery.
 *
 * @author BaseX Team, BSD License
 */
public final class XQuerySymbolsTest {
  /** Grammar spellings preserve all former closer strings, including quoted delimiters. */
  @Test public void closers() {
    final int[] symbols = { RBRACE, RBRACKET, RPAREN, QUOT, APOS, EMPTY_TAG_CLOSE, END_TAG_OPEN,
      XML_COMMENT_CLOSE, CDATA_CLOSE, PI_CLOSE, PRAGMA_CLOSE, BACKTICK, STRING_CONSTRUCTOR_CLOSE,
      SEMICOLON };
    final String[] spellings = { "}", "]", ")", "\"", "'", "/>", "</", "-->", "]]>", "?>", "#)",
      "`", "]``", ";" };
    for(int s = 0; s < symbols.length; s++) {
      assertEquals(spellings[s], XQuerySymbols.spelling(symbols[s]));
    }
  }

  /** Nonliteral symbols must not turn into recovery text. */
  @Test public void nonliterals() {
    assertThrows(IllegalArgumentException.class, () -> XQuerySymbols.spelling(FunctionDecl));
    assertThrows(IllegalArgumentException.class, () -> XQuerySymbols.spelling(STRING_LITERAL));
  }
}
