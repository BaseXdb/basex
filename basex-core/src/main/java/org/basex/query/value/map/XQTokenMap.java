package org.basex.query.value.map;

import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.util.hash.*;

/**
 * Map with string or untyped atomic keys.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 *
 * @param <M> type of hash map
 */
abstract class XQTokenMap<M extends TokenSet> extends XQHashMap {
  /** Hash map. */
  final M map;
  /** Key type (string or untyped atomic). */
  private final Type keyType;

  /**
   * Constructor.
   * @param map hash map
   * @param keyType key type (string or untyped atomic)
   * @param valueType value type
   */
  XQTokenMap(final M map, final Type keyType, final SeqType valueType) {
    super(MapType.get(keyType, valueType));
    this.map = map;
    this.keyType = keyType;
  }

  @Override
  public final long structSize() {
    return map.size();
  }

  @Override
  public final int index(final Item key) throws QueryException {
    return key.type.isStringOrUntyped() ? map.index(key.string(null)) - 1 : -1;
  }

  @Override
  public final Value keys() {
    return StrSeq.get(map.keys(), keyType);
  }

  @Override
  public final Item keyAt(final long index) {
    final byte[] key = map.key((int) index + 1);
    return keyType == BasicType.STRING ? Str.get(key) : Atm.get(key);
  }

  @Override
  final XQHashMap build(final Item key, final Value value) throws QueryException {
    final boolean token = key.type == keyType;
    if(token && add(key.string(null), value)) return this;
    final int c = map.capacity() - 2;
    return (token ? new XQStrValueMap(c, keyType) : new XQItemValueMap(c)).build(this).
      build(key, value);
  }

  /**
   * Adds an entry if the value is supported by this map.
   * @param key key
   * @param value value
   * @return success flag
   * @throws QueryException query exception
   */
  abstract boolean add(byte[] key, Value value) throws QueryException;
}
