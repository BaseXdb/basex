package org.basex.query.expr;

import java.lang.ref.*;
import java.util.*;

import org.basex.query.value.*;

/**
 * Caches for the last values an expression was evaluated with. Released if memory gets scarce.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param <C> cache type
 */
class ValueCaches<C> {
  /** Maximum number of entries. */
  private static final int MAX = 4;
  /** Entries, ordered by their last use. */
  private final ArrayList<SoftReference<Entry<C>>> entries = new ArrayList<>(1);

  /**
   * Returns the cache of a value.
   * @param value value (can be {@code null})
   * @return cache (can be {@code null})
   */
  final C get(final Value value) {
    final int es = entries.size();
    for(int e = 0; e < es; e++) {
      final Entry<C> entry = entries.get(e).get();
      if(entry != null && entry.value == value) {
        if(e > 0) entries.addFirst(entries.remove(e));
        return entry.cache;
      }
    }
    return null;
  }

  /**
   * Adds the cache of a new value, replacing the least recently used one if the list is full.
   * @param value value
   * @param cache cache
   */
  final void add(final Value value, final C cache) {
    if(entries.size() == MAX) entries.removeLast();
    entries.addFirst(new SoftReference<>(new Entry<>(value, cache)));
  }

  /**
   * Value and its cache.
   * @param <C> cache type
   * @param value value (compared by identity)
   * @param cache cache
   */
  private record Entry<C>(Value value, C cache) { }
}
