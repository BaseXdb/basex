package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;

/**
 * Tests for the CSS syntax highlighter ({@link SyntaxCSS}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxCSSTest extends SyntaxTest {
  /** Selectors and declarations. */
  @Test public void rules() {
    check("a { color: red; }", "B...PPPPP........");
    check("a.b, #c{x:y}", "BBB..BB.P...");
    check("a { x: y } b { z: 0 }", "B...P......B...P.....");
    // the last declaration may lack a semicolon
    check("a{x:y}b{}", "B.P...B..");
  }

  /** Nested rules are distinguished from declarations. */
  @Test public void nested() {
    check("a { b { c: d } }", "B...B...P.......");
    check("a { &:hover { c: d } }", "B...BBBBBBB...P.......");
    check("a { c: '{'; }", "B...P..OOO...");
  }

  /** At-rules. */
  @Test public void atRules() {
    check("@import url(x);a{}", "GGGGGGG........B..");
    check("@media print { a { b: c } }", "GGGGGG.........B...P.......");
    check("@font-face{}", "GGGGGGGGGG..");
  }

  /** Strings and comments. */
  @Test public void literals() {
    check("/* a{} */b{c:\"}\"}", "CCCCCCCCCB.P.OOO.");
    check("a { /* } */ b: c }", "B...CCCCCCC.P.....");
  }

  /**
   * Compares the colors that are assigned to a stylesheet with the expected legend.
   * @param css stylesheet
   * @param expected expected legend
   */
  private static void check(final String css, final String expected) {
    assertEquals(expected, legend(new SyntaxCSS(), css, "BGPCOR"), css);
  }
}
