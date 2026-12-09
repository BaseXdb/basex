package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import org.basex.core.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the key/value syntax highlighter ({@link SyntaxProperties}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxPropertiesTest extends SyntaxTest {
  /** Keys, values, sections and comments. */
  @Test public void lines() {
    check("# c\nKEY = v\n[s]\nk:v", "CCC.KKK...G.PPP.K.G");
    check("; c\n! d", "CCC.CCC");
    check("a b=c", "K.K.G");
    check("  k=v # x", "..K.G.G.G");
    check("[s] ; c", "PPP.CCC");
  }

  /** A trailing backslash continues the value. */
  @Test public void continuation() {
    check("a=b\\\nc\nd=e", "K.GGGG.K.G");
  }

  /** Invalid lines: keys without separator, unclosed section headers, trailing text. */
  @Test public void invalid() {
    check("FOO\n[s\n[t] x\n=v", "RRR.RR.PPP.R.RR");
    // trailing whitespace is not underlined
    check("FOO bar  ", "RRRRRRR..");
  }

  /** BaseX option files: only equal signs, hash comments, no sections or continued values. */
  @Test public void options() {
    check("DBPATH = F:/x", "KKKKKK...GGGG", true);
    // the error starts where the equal sign is expected
    check("DBPATH F:/basex/data", "KKKKKK.RRRRRRRRRRRRR", true);
    check("DBPATH:F", "KKKKKKRR", true);
    check("FOO\nBAR", "RRR.RRR", true);
    check("# c\n; c\n[s]", "CCC.RRR.RRR", true);
    check("DBPATH=b\\\nc", "KKKKKK.GG.R", true);
  }

  /** Names of unknown options are flagged; numeric suffixes are ignored. */
  @Test public void unknown() {
    check("dbpath = x", "RRRRRR...G", true);
    check("DBPAHT = x", "RRRRRR...G", true);
    check("DBPATH1 = x", "KKKKKKK...G", true);
    check("SERVERPORT = 1", "KKKKKKKKKK...G", true);
  }

  /**
   * Compares the colors that are assigned to a file with the expected legend.
   * @param input input
   * @param expected expected legend
   */
  private static void check(final String input, final String expected) {
    check(input, expected, false);
  }

  /**
   * Compares the colors that are assigned to a file with the expected legend.
   * @param input input
   * @param expected expected legend
   * @param options BaseX option file
   */
  private static void check(final String input, final String expected, final boolean options) {
    final Syntax syntax = options ? new SyntaxProperties(StaticOptions.class, MainOptions.class) :
      new SyntaxProperties();
    assertEquals(expected, legend(syntax, input, "K.PCGR"), input);
  }
}
