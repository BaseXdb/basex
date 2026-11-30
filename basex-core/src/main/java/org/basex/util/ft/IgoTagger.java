package org.basex.util.ft;

import java.io.*;
import java.util.*;

import net.reduls.igo.*;

/**
 * Japanese morphological analysis via Igo.
 * Separate class: refers to an optional external library (see {@link org.basex.util.ExternalLib}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class IgoTagger {
  /** Igo tagger. */
  private final Tagger tagger;

  /**
   * Constructor.
   * @param path path to the dictionary
   * @throws IOException I/O exception
   */
  IgoTagger(final String path) throws IOException {
    tagger = new Tagger(path);
  }

  /**
   * Parses a text.
   * @param text text
   * @return morphemes
   */
  ArrayList<Token> parse(final String text) {
    final ArrayList<Token> tokens = new ArrayList<>();
    for(final Morpheme m : tagger.parse(text)) tokens.add(new Token(m.surface, m.feature, m.start));
    return tokens;
  }

  /**
   * Morpheme returned by the tagger.
   * @param surface surface
   * @param feature feature
   * @param start start offset
   */
  record Token(String surface, String feature, int start) { }
}
