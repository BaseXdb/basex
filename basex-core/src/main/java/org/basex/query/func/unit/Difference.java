package org.basex.query.func.unit;

import static org.basex.core.Text.*;

import java.util.*;

import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * First difference between the expected and the returned value of a failed test.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Difference {
  /** Maximum number of characters shown before the difference. */
  private static final int BEFORE = 40;
  /** Maximum number of characters shown from the difference on. */
  private static final int AFTER = 80;

  /** Name of the test. */
  public final String name;
  /** Position of the assertion (can be {@code null}). */
  public final InputInfo info;
  /** Characters before the difference. */
  public final String start;
  /** Expected characters, or the expected type if the representations are identical. */
  public final String expected;
  /** Returned characters, or the returned type if the representations are identical. */
  public final String returned;

  /**
   * Constructor.
   * @param name name of the test
   * @param ex exception
   */
  Difference(final String name, final UnitException ex) {
    this.name = name;
    info = ex.info();

    final int[] exp = Token.cps(ex.expectedText), ret = Token.cps(ex.returnedText);
    final int diff = Arrays.mismatch(exp, ret), pos = diff == -1 ? exp.length : diff;
    final int first = Math.max(0, pos - BEFORE);
    start = (first > 0 ? DOTS : "") + string(exp, first, pos);
    // identical representations: show types
    expected = diff == -1 ? type(ex.expectedType) : rest(exp, pos);
    returned = diff == -1 ? type(ex.returnedType) : rest(ret, pos);
  }

  /**
   * Returns the characters from a difference on.
   * @param cps codepoints
   * @param pos position of the difference
   * @return string
   */
  private static String rest(final int[] cps, final int pos) {
    final int last = Math.min(cps.length, pos + AFTER);
    return string(cps, pos, last) + (last < cps.length ? DOTS : "");
  }

  /**
   * Returns the string representation of a type.
   * @param type type
   * @return string
   */
  private static String type(final Type type) {
    return " (" + type + ')';
  }

  /**
   * Returns characters in a single line.
   * @param cps codepoints
   * @param first first position
   * @param last last position (exclusive)
   * @return string
   */
  private static String string(final int[] cps, final int first, final int last) {
    return new String(cps, first, last - first).replace("\n", "&#xA;").
      replace("\t", "&#x9;");
  }
}
