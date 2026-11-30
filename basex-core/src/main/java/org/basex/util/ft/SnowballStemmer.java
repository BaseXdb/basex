package org.basex.util.ft;

import static org.basex.util.Token.*;

import java.util.*;

import org.basex.util.*;

/**
 * Stemmer implementation using the Snowball stemmer.
 * The Snowball stemmers were written by Dr Martin Porter and Richard Boulton
 * and is based on the BSD License: {@code http://snowball.tartarus.org/}.
 * Refers to an optional external library (see {@link org.basex.util.ExternalLib}).
 *
 * @author BaseX Team, BSD License
 * @author Dimitar Popov
 */
final class SnowballStemmer extends ExternalStemmer<SnowballStemmer.StemmerClass> {
  /** Name of the package with all Snowball stemmers. */
  private static final String PATTERN = "org.tartarus.snowball.ext.%Stemmer";
  /** Stemmer classes which the Snowball library provides. */
  private static final HashMap<Language, StemmerClass> CLASSES = new HashMap<>();

  static {
    if(ExternalLib.SNOWBALL.available()) {
      for(final Language l : Language.ALL.values()) {
        final Class<?> clz = Reflect.find(PATTERN, l);
        if(clz == null) continue;
        if(SnowballPrograms.stemmer(clz)) {
          CLASSES.put(l, new StemmerClass(clz));
        } else {
          Util.debugln("Could not initialize \"%\" Snowball stemmer.", l);
        }
      }
    }
  }

  /**
   * Checks if the library is available.
   * @return result of check
   */
  static boolean available() {
    return !CLASSES.isEmpty();
  }

  /** Empty constructor. */
  SnowballStemmer() {
  }

  /**
   * Constructs a Snowball stemmer. Call {@link #available()} first to
   * check if the library is available.
   * @param lang language of the text to stem
   * @param fti full-text iterator
   */
  private SnowballStemmer(final Language lang, final FTIterator fti) {
    super(lang, fti);
  }

  @Override
  Stemmer get(final Language lang, final FTIterator fti) {
    return new SnowballStemmer(lang, fti);
  }

  @Override
  Map<Language, StemmerClass> classes() {
    return CLASSES;
  }

  @Override
  protected byte prec() {
    return 2;
  }

  @Override
  protected byte[] stem(final byte[] word) {
    final String s = SnowballPrograms.stem(stemmer, string(word));
    return s == null ? word : token(s);
  }

  /**
   * Snowball stemmer class.
   * @param clz class implementing the stemmer
   */
  record StemmerClass(Class<?> clz) implements ExternalStemmer.StemmerClass { }
}
