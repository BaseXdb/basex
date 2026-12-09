package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import org.basex.gui.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the command script syntax highlighter ({@link SyntaxCommands}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxCommandsTest extends SyntaxTest {
  /** Commands and keywords. */
  @Test public void commands() {
    check("CLOSE", "BBBBB");
    check("open db", "BBBB...");
    check("INFO DB;LIST", "BBBB.BB.BBBB");
    check("GRANT READ ON db TO u", "BBBBB.BBBB.BB....BB..");
    check("SET RUNS 10", "BBB.PPPP...");
    // unknown commands and keywords are flagged
    check("FOO x", "RRR..");
    check("CREATE FOO x", "BBBBBB.RRR..");
  }

  /** The last argument of some commands extends to the end of the line. */
  @Test public void remaining() {
    check("CREATE DB x <a/>;LIST", "BBBBBB.BB............");
    check("ADD TO x <a>TO</a>;LIST", "BBB.BB.................");
    check("BINARY PUT x;LIST\nLIST", "BBBBBB.BBB........BBBB");
    check("DROP DB x;LIST", "BBBB.BB...BBBB");
  }

  /** Comments. */
  @Test public void comments() {
    check("# c\nCLOSE", "CCC.BBBBB");
    check("  # c", "..CCC");
    check("CLOSE;# c", "BBBBB.R..");
  }

  /** Queries are highlighted by the XQuery highlighter. */
  @Test public void query() {
    check("XQUERY 'a;b'\nCLOSE", "BBBBBB.OOOOO.BBBBB");
    // positions of supplementary characters
    check("XQUERY '😀'\nCLOSE", "BBBBBB.OOOOOO.BBBBB");
  }

  /** The state of the query highlighter is restored. */
  @Test public void state() {
    final String script = "XQUERY 'a b c'\nCLOSE";
    final byte[] text = Token.token(script);
    final Syntax syntax = new SyntaxCommands();
    syntax.init(PLAIN);
    // highlighting is interrupted in the string, and resumed by a new highlighter
    syntax.color(text, 0, 6);
    syntax.color(text, 6, 7);
    syntax.color(text, 7, 8);
    final Syntax resumed = new SyntaxCommands();
    resumed.init(PLAIN);
    resumed.state(syntax.state());
    assertEquals(GUIConstants.middleGray, resumed.color(text, 8, 9));
    assertEquals(GUIConstants.middleGray, resumed.color(text, 9, 10));
  }

  /**
   * Compares the colors that are assigned to a script with the expected legend.
   * @param script script
   * @param expected expected legend
   */
  private static void check(final String script, final String expected) {
    assertEquals(expected, legend(new SyntaxCommands(), script, "BGPCOR"), script);
  }
}
