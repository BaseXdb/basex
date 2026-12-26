package org.basex.query.debug;

import java.util.*;

import org.basex.core.*;

/**
 * Breakpoint.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param condition condition (empty: the query is always stopped)
 * @param hits number of the first hit at which the query is stopped
 * @param message expression whose result is output instead of stopping the query (can be empty)
 * @param enabled indicates if the query is stopped
 */
public record Breakpoint(String condition, int hits, String message, boolean enabled) {
  /**
   * Constructor for an enabled breakpoint.
   * @param condition condition (empty: the query is always stopped)
   */
  public Breakpoint(final String condition) {
    this(condition, 1, "", true);
  }

  /**
   * Returns an enabled or disabled breakpoint.
   * @param enable enabled flag
   * @return breakpoint
   */
  public Breakpoint enable(final boolean enable) {
    return new Breakpoint(condition, hits, message, enable);
  }

  /**
   * Indicates if the query is always stopped when the breakpoint is enabled.
   * @return result of check
   */
  public boolean plain() {
    return condition.isEmpty() && hits == 1 && message.isEmpty();
  }

  /**
   * Returns a description of the properties.
   * @return description (empty for plain breakpoints)
   */
  public String info() {
    final StringJoiner sj = new StringJoiner(Text.MIDDOT);
    if(!condition.isEmpty()) sj.add(condition);
    if(hits != 1) sj.add("\u2265 " + hits);
    if(!message.isEmpty()) sj.add("\u2192 " + message);
    return sj.toString();
  }

  /**
   * Returns the breakpoint that is effective if two ones are assigned to the same line.
   * @param other other breakpoint
   * @return enabled breakpoint, preferably one that always stops the query
   */
  public Breakpoint merge(final Breakpoint other) {
    return enabled && (!other.enabled || plain()) ? this : other;
  }
}
