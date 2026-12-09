package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import org.basex.gui.text.SyntaxJS.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the Javascript syntax highlighter ({@link SyntaxJS}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxJSTest extends SyntaxTest {
  /** Regular expressions. */
  @Test public void regex() {
    // quotes in a character class do not open a string literal
    check("if (/[\\'\\\"]/.test(ch)) { return \"x\"; }",
          "KK..SSSSSSSS.............KKKKKK.SSS...");
    // the delimiter may occur in a character class
    check("/[/]/.test(x)", "SSSSS........");
    // an escaped delimiter does not end the expression
    check("/a\\/b/", "SSSSSS");
    // flags follow the expression
    check("/a/gi", "SSS..");
  }

  /** A slash that follows an operand is a division. */
  @Test public void division() {
    check("a / b", ".....");
    check("1 / 2", "N...N");
    check("f(x) / 2", ".......N");
    check("this / 2", "KKKK...N");
    // a keyword that expects an operand is followed by a regular expression
    check("return /a/", "KKKKKK.SSS");
    // block comments do not end an operand
    check("return /* c */ /a/", "KKKKKK.CCCCCCC.SSS");
    check("1 /**/ / 2", "N.CCCC...N");
  }

  /** Strings, comments and template literals. */
  @Test public void basics() {
    check("// c", "CCCC");
    check("/* c */1", "CCCCCCCN");
    check("'a\\'b'", "SSSSSS");
    check("`a${1}b`", "SSS.N.SS");
    check("var x = 1;", "KKK.....N.");
  }

  /** Java: keywords, no regular expressions. */
  @Test public void java() {
    check("final int x = a / b;", "KKKKK.KKK...........", Language.JAVA);
    check("record R(int a) {}", "KKKKKK...KKK......", Language.JAVA);
    check("return /a/", "KKKKKK....", Language.JAVA);
    // Java keywords are no Javascript keywords
    check("final int x", "...........");
  }

  /** TypeScript: keywords of type declarations, regular expressions. */
  @Test public void typescript() {
    check("type A = readonly string[];", "KKKK.....KKKKKKKK..........", Language.TYPESCRIPT);
    check("return /a/", "KKKKKK.SSS", Language.TYPESCRIPT);
    // contextual keywords may be identifiers
    check("a.type / 2", "..KKKK...N", Language.TYPESCRIPT);
    // TypeScript keywords are no Javascript keywords
    check("type x", "......");
  }

  /**
   * Compares the colors that are assigned to a script with the expected legend.
   * @param js script
   * @param expected expected legend
   */
  private static void check(final String js, final String expected) {
    check(js, expected, Language.JAVASCRIPT);
  }

  /**
   * Compares the colors that are assigned to a script with the expected legend.
   * @param js script
   * @param expected expected legend
   * @param language language
   */
  private static void check(final String js, final String expected, final Language language) {
    assertEquals(expected, legend(new SyntaxJS(language), js, "KVNCSR"), js);
  }
}
