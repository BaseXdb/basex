package org.basex.query.util;

import java.util.*;
import java.util.function.*;

import org.basex.query.expr.*;

/**
 * Cached compiler properties of a declaration that may reference itself.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FlagCache {
  /** Invalidations of false properties that were computed within an enclosing computation. */
  private static final ThreadLocal<ArrayList<Runnable>> NESTED = new ThreadLocal<>();

  /** Computes a property. */
  private final Predicate<Flag> compute;
  /** Cached properties (bit mask, indexed by flag ordinals). */
  private int cached;
  /** Values of the cached properties (bit mask, indexed by flag ordinals). */
  private int values;

  /**
   * Constructor.
   * @param compute computes a property
   */
  public FlagCache(final Predicate<Flag> compute) {
    this.compute = compute;
  }

  /**
   * Checks if one of the specified properties applies, and computes missing properties.
   * @param flags flags
   * @return result of check
   * @see Expr#has(Flag...)
   */
  public boolean has(final Flag... flags) {
    boolean missing = false;
    for(final Flag flag : flags) {
      final int bit = 1 << flag.ordinal();
      if((cached & bit) == 0) missing = true;
      else if((values & bit) != 0) return true;
    }
    if(!missing) return false;

    for(final Flag flag : flags) {
      if(has(flag)) return true;
    }
    return false;
  }

  /**
   * Checks if the specified property applies, and computes it if it is missing.
   * @param flag flag
   * @return result of check
   */
  private boolean has(final Flag flag) {
    final int bit = 1 << flag.ordinal();
    if((cached & bit) != 0) return (values & bit) != 0;
    // recursive references: properties that are currently computed are assumed to be false
    cached |= bit;

    ArrayList<Runnable> nested = NESTED.get();
    final boolean outermost = nested == null;
    if(outermost) NESTED.set(nested = new ArrayList<>());
    final boolean prop;
    try {
      prop = compute.test(flag);
    } finally {
      if(outermost) NESTED.remove();
    }
    if(prop) values |= bit;
    if(outermost) {
      // nested results may rely on assumptions that turned out to be wrong
      if(prop) nested.forEach(Runnable::run);
    } else if(!prop) {
      nested.add(() -> cached &= ~bit);
    }
    return prop;
  }

  /**
   * Invalidates all cached properties.
   */
  public void clear() {
    cached = 0;
    values = 0;
  }
}
