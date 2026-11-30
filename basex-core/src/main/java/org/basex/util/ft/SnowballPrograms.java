package org.basex.util.ft;

import org.tartarus.snowball.*;

/**
 * Access to the Snowball stemmers.
 * Separate class: refers to an optional external library (see {@link org.basex.util.ExternalLib}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class SnowballPrograms {
  /** Private constructor. */
  private SnowballPrograms() { }

  /**
   * Checks if a class is a Snowball stemmer.
   * @param clz class
   * @return result of check
   */
  static boolean stemmer(final Class<?> clz) {
    return SnowballProgram.class.isAssignableFrom(clz);
  }

  /**
   * Stems a word.
   * @param stemmer stemmer instance
   * @param word word
   * @return stemmed word (can be {@code null})
   */
  static String stem(final Object stemmer, final String word) {
    final SnowballProgram program = (SnowballProgram) stemmer;
    program.setCurrent(word);
    program.stem();
    return program.getCurrent();
  }
}
