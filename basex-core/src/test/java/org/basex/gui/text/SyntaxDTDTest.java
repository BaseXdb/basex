package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;

/**
 * Tests for the DTD syntax highlighter ({@link SyntaxDTD}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxDTDTest extends SyntaxTest {
  /** Markup declarations. */
  @Test public void declarations() {
    check("<!ELEMENT a (#PCDATA)>", "KKKKKKKKK....KKKKKKK.K");
    check("<!ATTLIST a b CDATA #IMPLIED>", "KKKKKKKKK.....KKKKK.KKKKKKKKK");
    check("<!ENTITY % e 'x'>%e;", "KKKKKKKK.....SSSKNNN");
    check("<!ENTITY a \">\">&a;", "KKKKKKKK...SSSKNNN");
  }

  /** Comments, processing instructions and conditional sections. */
  @Test public void sections() {
    check("<!-- <!ELEMENT --><?pi x?>", "CCCCCCCCCCCCCCCCCCCCCCCCCC");
    check("<!-- c --><![IGNORE[<!ELEMENT a ANY>]]>", "CCCCCCCCCCKKKKKKKKKKKKKKKKKKK...KKKKKKK");
  }

  /**
   * Compares the colors that are assigned to a DTD with the expected legend.
   * @param dtd DTD
   * @param expected expected legend
   */
  private static void check(final String dtd, final String expected) {
    assertEquals(expected, legend(new SyntaxDTD(), dtd, "KVNCSR"), dtd);
  }
}
