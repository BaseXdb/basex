package org.basex.gui.text;

import java.util.*;

/**
 * Candidate for the code completion of a text.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param match string to be matched with the input (lower case)
 * @param label string to be displayed
 * @param value string to be inserted, in which a vertical bar indicates the new cursor position
 * @param alias alternative spelling of another candidate, only matched by its full name
 * @param imprt module import that is required by the inserted string (can be {@code null})
 * @param info additional information to be displayed after the label
 */
record Completion(String match, String label, String value, boolean alias, String imprt,
    String info) {
  /**
   * Constructor for candidates without import.
   * @param match string to be matched with the input (lower case)
   * @param label string to be displayed
   * @param value string to be inserted
   * @param alias alternative spelling of another candidate
   */
  Completion(final String match, final String label, final String value, final boolean alias) {
    this(match, label, value, alias, null, "");
  }

  /**
   * Returns a candidate that is displayed and inserted as it is.
   * @param string string to be displayed and inserted
   * @return candidate
   */
  static Completion get(final String string) {
    return new Completion(string.toLowerCase(Locale.ENGLISH), string, string, false);
  }
}
