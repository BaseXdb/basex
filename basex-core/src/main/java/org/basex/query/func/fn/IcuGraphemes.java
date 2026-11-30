package org.basex.query.func.fn;

import org.basex.util.list.*;

import com.ibm.icu.text.*;

/**
 * Grapheme splitting with ICU.
 * Separate class: refers to an optional external library (see {@link org.basex.util.ExternalLib}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class IcuGraphemes {
  /** Private constructor. */
  private IcuGraphemes() { }

  /**
   * Splits a string into graphemes.
   * @param list tokens
   * @param string string
   */
  static void split(final TokenList list, final String string) {
    final BreakIterator bi = BreakIterator.getCharacterInstance();
    bi.setText(string);
    for(int s = bi.first(), e = bi.next(); e != BreakIterator.DONE; s = e, e = bi.next()) {
      list.add(string.substring(s, e));
    }
  }
}
