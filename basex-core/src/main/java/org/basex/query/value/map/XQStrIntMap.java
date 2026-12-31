package org.basex.query.value.map;

import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.util.hash.*;

/**
 * Map with string or untyped atomic keys and integer values.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XQStrIntMap extends XQTokenMap<TokenIntMap> {
  /**
   * Constructor.
   * @param capacity initial capacity
   * @param keyType key type
   */
  XQStrIntMap(final int capacity, final Type keyType) {
    super(new TokenIntMap(capacity), keyType, Types.INTEGER_O);
  }

  @Override
  public Value items(final QueryContext qc) {
    final int ls = (int) structSize();
    final int[] list = new int[ls];
    for(int l = 0; l < ls; l++) list[l] = map.value(l + 1);
    return IntSeq.get(list);
  }

  @Override
  public Itr valueAt(final long index) {
    return Itr.get(map.value((int) index + 1));
  }

  @Override
  boolean add(final byte[] key, final Value value) {
    final int v = toInt(value);
    if(v != Integer.MIN_VALUE) map.put(key, v);
    return v != Integer.MIN_VALUE;
  }
}
