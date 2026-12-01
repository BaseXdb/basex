package org.basex.query.util.regex;

/**
 * Character group.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class CharGroup extends RegExp {
  /** Sub-ranges. */
  private final RegExp[] subs;
  /** Negation flag. */
  final boolean negative;

  /**
   * Constructor.
   * @param subs sub-ranges
   * @param negative negation flag
   */
  public CharGroup(final RegExp[] subs, final boolean negative) {
    this.subs = subs;
    this.negative = negative;
  }

  @Override
  void toRegEx(final StringBuilder sb) {
    sb.append(negative ? "^" : "");
    for(final RegExp sub : subs) sub.toRegEx(sb);
  }
}
