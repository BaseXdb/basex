package org.basex.query.util.regex;

/**
 * Line start ({@code ^}) or line end ({@code $}).
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class LineBorder extends RegExp {
  /** Start flag. */
  private final boolean start;
  /** Multi-line flag. */
  private final boolean multi;

  /**
   * Constructor.
   * @param start {@code ^} if {@code true}, {@code $} otherwise
   * @param multi multi-line flag
   */
  public LineBorder(final boolean start, final boolean multi) {
    this.start = start;
    this.multi = multi;
  }

  @Override
  void toRegEx(final StringBuilder sb) {
    // multi-line mode: start of string, or after a newline that is not the last character;
    // before a newline, or at the end of a string that does not end with a newline
    sb.append(!multi ? start ? "^" : "\\z" :
      start ? "(?:\\A|^)" : "(?:(?=\\n)|\\z(?<!\\n))");
  }
}
