package org.basex.query.util.regex;

/**
 * Wildcard for any character ({@code .}).
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class Wildcard extends RegExp {
  /** If the {@code \n} character is matched. */
  private final boolean nl;

  /**
   * Constructor.
   * @param nl match-all flag
   */
  public Wildcard(final boolean nl) {
    this.nl = nl;
  }

  @Override
  int minLength() {
    return 1;
  }

  @Override
  void toRegEx(final StringBuilder sb) {
    sb.append(nl ? "." : "[^\r\n]");
  }
}
