package org.basex.index.value;

import java.util.*;
import java.util.function.*;

import org.basex.data.*;
import org.basex.index.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * Caches values and IDs for update operations.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class ValueCache implements Iterable<byte[]> {
  /** IDs, indexed by keys. */
  private final TokenObjectMap<IntList> ids = new TokenObjectMap<>();

  /**
   * Caches all texts and IDs in the specified database range.
   * @param pre PRE value
   * @param size size value
   * @param type index type
   * @param data data reference
   */
  ValueCache(final int pre, final int size, final IndexType type, final Data data) {
    this(size, p -> pre + p, type, data);
  }

  /**
   * Caches texts of the specified PRE values.
   * @param pres PRE values
   * @param type index type
   * @param data data reference
   */
  ValueCache(final IntList pres, final IndexType type, final Data data) {
    this(pres.size(), pres::get, type, data);
  }

  /**
   * Caches texts of the PRE values returned by the specified function.
   * @param size number of PRE values
   * @param pres function returning the PRE value at a position
   * @param type index type
   * @param data data reference
   */
  private ValueCache(final int size, final IntUnaryOperator pres, final IndexType type,
      final Data data) {
    final IndexNames in = new IndexNames(type, data);
    for(int p = 0; p < size; p++) {
      final int pre = pres.applyAsInt(p);
      if(in.unit(pre)) {
        final int id = data.id(pre);
        ValueIndex.keys(data, type, pre,
            (key, pos) -> ids.computeIfAbsent(key, IntList::new).add(id));
      }
    }
  }

  /**
   * Returns an iterator with all keys, in sorted order.
   * @return keys iterator
   */
  @Override
  public Iterator<byte[]> iterator() {
    return new TokenList(ids).sort().iterator();
  }

  /**
   * Returns the ID list for the specified key.
   * @param key key
   * @return ID list
   */
  IntList ids(final byte[] key) {
    return ids.get(key);
  }
}
