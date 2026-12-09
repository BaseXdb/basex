package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;

/**
 * Tests for the CSV syntax highlighter ({@link SyntaxCSV}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxCSVTest extends SyntaxTest {
  /** Columns are highlighted in alternating colors. */
  @Test public void columns() {
    check("a,b\nc,d", "B.P.B.P");
    check("a,,b", "B..C");
    // colors are repeated after five columns
    check("a,b,c,d,e,f\ng", "B.P.C.O.G.B.B");
  }

  /** The most frequent separator of the first line is chosen. */
  @Test public void separators() {
    check("a;b;c,d\ne", "B.P.CCC.B");
    check("a\tb\tc", "B.P.C");
    // separators in quoted fields are ignored; quotes in unquoted fields are plain characters
    check("\"a\"\"b;c\",d", "BBBBBBBB.P");
    check("a\"x;y\";b,c", "BBB.PP.CCC");
  }

  /** Quoted fields may contain separators, line breaks and escaped quotes. */
  @Test public void quoted() {
    check("\"a,b\",c", "BBBBB.P");
    check("\"a\"\"b\"", "BBBBBB");
    check("\"a\nb\",1", "BBBBB.P");
    check("a\"b,c", "BBB.P");
    // characters after the closing quote are flagged
    check("\"a\"b,c", "BBBR.P");
    check("\"a\" ,1", "BBBR.P");
  }

  /**
   * Compares the colors that are assigned to a document with the expected legend.
   * @param csv CSV string
   * @param expected expected legend
   */
  private static void check(final String csv, final String expected) {
    assertEquals(expected, legend(new SyntaxCSV(), csv, "BGPCOR"), csv);
  }
}
