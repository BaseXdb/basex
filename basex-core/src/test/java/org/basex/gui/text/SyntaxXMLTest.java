package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import org.basex.gui.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the XML syntax highlighter ({@link SyntaxXML}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxXMLTest extends SyntaxTest {
  /** Elements, attributes and text. */
  @Test public void elements() {
    check("<a>x</a>", "KKK.KKKK");
    check("<a b=\"1\">x</a>", "KK.NKSSSK.KKKK");
    check("<a b='1' c='2'/>", "KK.NKSSS.NKSSSKK");
    check("<a:b x:y=\"1\"/>", "KKKK.NNNKSSSKK");
    // text is no code: reserved words and quotes are plain
    check("<a>for don't</a>", "KKK.........KKKK");
  }

  /** Entity and character references. */
  @Test public void entities() {
    check("<a>&amp;</a>", "KKKNNNNNKKKK");
    check("<a b=\"&#65;\">", "KK.NKSNNNNNSK");
  }

  /** Comments, CDATA sections, processing instructions and doctype declarations. */
  @Test public void sections() {
    check("<!-- c --><a/>", "CCCCCCCCCCKKKK");
    check("<a><![CDATA[<b>]]></a>", "KKKCCCCCCCCCCCCCCCKKKK");
    check("<?xml version=\"1.0\"?><a/>", "CCCCCCCCCCCCCCCCCCCCCKKKK");
    check("<!DOCTYPE html><a/>", "CCCCCCCCCCCCCCCKKKK");
    // internal subsets are highlighted as DTD
    check("<!DOCTYPE a [<!ELEMENT a ANY>]><a/>", "CCCCCCCCCCCCCKKKKKKKKK...KKKKCCKKKK");
    check("<!DOCTYPE a [<!ENTITY e ']>'>]><a/>", "CCCCCCCCCCCCCKKKKKKKK...SSSSKCCKKKK");
  }

  /** Scripts and stylesheets are highlighted by nested highlighters. */
  @Test public void embedded() {
    check("<style>a{x:y}</style>", "KKKKKKKK.N...KKKKKKKK");
    check("<script>if (a<b) x;</script>", "KKKKKKKKKK.........KKKKKKKKK");
    check("<SCRIPT>var</SCRIPT>", "KKKKKKKKKKKKKKKKKKKK");
    check("<script>x</script><a>var</a>", "KKKKKKKK.KKKKKKKKKKKK...KKKK");
    check("<script/><a>var</a>", "KKKKKKKKKKKK...KKKK");
    check("<a b=\"<script\">x</a>", "KK.NKSSSSSSSSSK.KKKK");
    // the delimiters of CDATA sections are no code
    check("<style><![CDATA[a{x:y}]]></style>", "KKKKKKKCCCCCCCCCK.N...CCCKKKKKKKK");
  }

  /** The state of a nested highlighter is restored. */
  @Test public void nestedState() {
    final byte[] text = Token.token("<script>/* a b */</script>");
    final Syntax syntax = new SyntaxXML();
    syntax.init(PLAIN);
    // highlighting is interrupted in the comment, and resumed by a new highlighter
    for(int p = 0; p < 10; p++) syntax.color(text, p, p + 1);
    final Syntax resumed = new SyntaxXML();
    resumed.init(PLAIN);
    resumed.state(syntax.state());
    assertEquals(GUIConstants.cyan, resumed.color(text, 10, 11));
    assertEquals(GUIConstants.cyan, resumed.color(text, 11, 12));
  }

  /** The state of an internal subset is restored. */
  @Test public void subsetState() {
    final byte[] text = Token.token("<!DOCTYPE a [\n<!ENTITY e ']>'>\n]><a/>");
    final Syntax syntax = new SyntaxXML();
    syntax.init(PLAIN);
    // highlighting is interrupted in the entity value, and resumed by a new highlighter
    for(int p = 0; p < 26; p++) syntax.color(text, p, p + 1);
    final Syntax resumed = new SyntaxXML();
    resumed.init(PLAIN);
    resumed.state(syntax.state());
    assertEquals(GUIConstants.middleGray, resumed.color(text, 26, 27));
    assertEquals(GUIConstants.middleGray, resumed.color(text, 27, 28));
    for(int p = 28; p < 31; p++) resumed.color(text, p, p + 1);
    assertEquals(GUIConstants.cyan, resumed.color(text, 31, 32));
    assertEquals(GUIConstants.cyan, resumed.color(text, 32, 33));
    resumed.color(text, 33, 34);
    assertEquals(GUIConstants.blue, resumed.color(text, 34, 35));
  }

  /**
   * Compares the colors that are assigned to a document with the expected legend.
   * @param xml XML string
   * @param expected expected legend
   */
  private static void check(final String xml, final String expected) {
    assertEquals(expected, legend(new SyntaxXML(), xml, "KVNCSR"), xml);
  }
}
