package org.basex.query.value.map;

import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.util.hash.*;

/**
 * Map with string or untyped atomic keys and double values.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XQStrDblMap extends XQTokenMap<TokenDblMap> {
  /**
   * Constructor.
   * @param capacity initial capacity
   * @param keyType key type
   */
  XQStrDblMap(final int capacity, final Type keyType) {
    super(new TokenDblMap(capacity), keyType, Types.DOUBLE_O);
  }

  @Override
  public Value items(final QueryContext qc) {
    final int ls = (int) structSize();
    final double[] list = new double[ls];
    for(int l = 0; l < ls; l++) list[l] = map.value(l + 1);
    return DblSeq.get(list);
  }

  @Override
  public Dbl valueAt(final long index) {
    return Dbl.get(map.value((int) index + 1));
  }

  @Override
  boolean add(final byte[] key, final Value value) {
    final Dbl v = toDbl(value);
    if(v != null) map.put(key, v.dbl());
    return v != null;
  }
}
