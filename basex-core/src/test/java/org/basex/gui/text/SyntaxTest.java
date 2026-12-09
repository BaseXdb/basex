package org.basex.gui.text;

import java.awt.*;
import java.util.List;

import org.basex.gui.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Base class for the tests of syntax highlighters.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
abstract class SyntaxTest {
  /** Default color. */
  static final Color PLAIN = new Color(1, 0, 0);

  /** Assigns distinctive highlighting colors. */
  @BeforeAll public static void beforeAll() {
    GUIConstants.blue = new Color(2, 0, 0);
    GUIConstants.green = new Color(3, 0, 0);
    GUIConstants.purple = new Color(4, 0, 0);
    GUIConstants.cyan = new Color(5, 0, 0);
    GUIConstants.middleGray = new Color(6, 0, 0);
  }

  /**
   * Returns a legend with one character for each byte of the highlighted text.
   * @param syntax syntax highlighter
   * @param text text
   * @param chars characters for blue, green, purple, cyan, middle gray and erroneous tokens
   * @return legend
   */
  static String legend(final Syntax syntax, final String text, final String chars) {
    final TextEditor editor = new TextEditor(EditorOptions.DEFAULTS);
    editor.text(Token.token(text));
    final TextIterator iter = new TextIterator(editor);
    syntax.init(PLAIN);

    final List<Color> colors = List.of(GUIConstants.blue, GUIConstants.green,
        GUIConstants.purple, GUIConstants.cyan, GUIConstants.middleGray);
    final StringBuilder sb = new StringBuilder();
    while(iter.moreStrings(1000)) {
      final Color color = syntax.getColor(iter);
      final int c = syntax.erroneous() ? colors.size() : colors.indexOf(color);
      final char ch = c == -1 ? '.' : chars.charAt(c);
      for(int p = iter.pos(); p < iter.posEnd(); p++) sb.append(ch);
    }
    return sb.toString();
  }
}
