package org.basex.query.util.regex;

/**
 * Word-boundary ({@code \b}) or non-word-boundary ({@code \B}) assertion.
 *
 * @author BaseX Team, BSD License
 * @author Gunther Rademacher
 */
public final class WordBoundary extends RegExp {
  /** Word-boundary flag. */
  private final boolean positive;

  /**
   * Constructor.
   * @param positive true for word-boundary, false for non-word-boundary
   */
  public WordBoundary(final boolean positive) {
    this.positive = positive;
  }

  @Override
  void toRegEx(final StringBuilder sb) {
    // boundaries are defined by the start and end of the string, not of lines
    if(positive) {
      sb.append("(?:(?<="  + Escape.WORD     + ")(?:(?=" + Escape.NOT_WORD + ")|\\z)"
          +   "|(?<=\\A|" + Escape.NOT_WORD + ")(?="    + Escape.WORD     + "))");
    } else {
      sb.append("(?:(?<="  + Escape.WORD     + ")(?="     + Escape.WORD     + ")"
          +   "|(?<=\\A|" + Escape.NOT_WORD + ")(?:(?=" + Escape.NOT_WORD + ")|\\z))");
    }
  }
}
