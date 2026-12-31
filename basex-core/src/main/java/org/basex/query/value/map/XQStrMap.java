package org.basex.query.value.map;

import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.util.hash.*;

/**
 * Map with string or untyped atomic keys and string values.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XQStrMap extends XQTokenMap<TokenObjectMap<byte[]>> {
  /**
   * Constructor.
   * @param capacity initial capacity
   * @param keyType key type
   */
  XQStrMap(final int capacity, final Type keyType) {
    super(new TokenObjectMap<>(capacity), keyType, Types.STRING_O);
  }

  @Override
  public Value items(final QueryContext qc) {
    final int ls = (int) structSize();
    final byte[][] list = new byte[ls][];
    for(int l = 0; l < ls; l++) list[l] = map.value(l + 1);
    return StrSeq.get(list);
  }

  @Override
  public Str valueAt(final long index) {
    return Str.get(map.value((int) index + 1));
  }

  @Override
  boolean add(final byte[] key, final Value value) throws QueryException {
    final byte[] v = toStr(value);
    if(v != null) map.put(key, v);
    return v != null;
  }
}
