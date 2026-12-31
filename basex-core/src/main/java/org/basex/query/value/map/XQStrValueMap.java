package org.basex.query.value.map;

import java.util.function.*;

import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Map with string or untyped atomic keys and arbitrary values.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XQStrValueMap extends XQTokenMap<TokenObjectMap<Value>> {
  /**
   * Constructor.
   * @param capacity initial capacity
   * @param keyType key type
   */
  XQStrValueMap(final int capacity, final Type keyType) {
    super(new TokenObjectMap<>(capacity), keyType, Types.ITEM_ZM);
  }

  @Override
  public Value valueAt(final long index) {
    return map.value((int) index + 1);
  }

  @Override
  void valueAt(final int index, final Value value) {
    map.value(index + 1, value);
  }

  @Override
  public boolean materialized(final Predicate<Data> test, final boolean funcs, final InputInfo ii)
      throws QueryException {
    return valuesMaterialized(test, funcs, ii);
  }

  @Override
  boolean add(final byte[] key, final Value value) {
    map.put(key, value);
    return true;
  }

  @Override
  public Item shrink(final QueryContext qc) throws QueryException {
    shrinkValues(qc);
    refineType();
    final MapType mt = (MapType) type;
    return compact(mt.keyType(), mt.valueType()) ? rebuild(qc) : this;
  }
}
