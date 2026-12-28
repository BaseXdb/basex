package org.basex.query.value.type;

import static org.basex.query.QueryError.*;

import org.basex.query.*;
import org.basex.query.parse.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * Enumeration type, consisting of permitted string values.
 *
 * @author BaseX Team, BSD License
 * @author Gunther Rademacher
 */
public final class EnumType implements Type {
  /** Enumeration values (at least one). */
  private final TokenSet values;

  /** Sequence types. */
  private final SeqType[] seqTypes = SeqType.cache(this);

  /**
   * Constructor.
   * @param values enumeration values (at least one)
   */
  public EnumType(final TokenSet values) {
    this.values = values;
  }

  /**
   * Returns an enumeration type.
   * @param <T> type of enumeration values
   * @param values enumeration values (at least one)
   * @return enumeration type
   */
  @SafeVarargs
  public static <T> EnumType get(final T... values) {
    final TokenSet set = new TokenSet(values.length);
    for(final T value : values) set.add(value.toString());
    return new EnumType(set);
  }

  @Override
  public boolean instance(final Item item) {
    try {
      return item.type.instanceOf(BasicType.STRING) && values.contains(item.string(null));
    } catch(final QueryException ex) {
      throw Util.notExpected(ex);
    }
  }

  @Override
  public Value cast(final Item item, final QueryContext qc, final InputInfo info)
      throws QueryException {
    final byte[] string = item.string(info);
    if(!values.contains(string)) throw FUNCCAST_X_X.get(info, this, item);
    return item.type.eq(this) ? item : Str.get(string, new EnumType(new TokenSet(string)));
  }

  @Override
  public SeqType seqType(final Occ occ) {
    return SeqType.get(seqTypes, this, occ);
  }

  @Override
  public boolean eq(final Type type) {
    return this == type || type instanceof final EnumType et &&
        values.size() == et.values.size() && instanceOf(et);
  }

  @Override
  public boolean instanceOf(final Type type) {
    if(type == this) return true;
    if(type instanceof final ChoiceItemType cit) return cit.hasInstance(this);
    if(BasicType.STRING.instanceOf(type)) return true;
    if(!(type instanceof final EnumType et)) return false;
    for(final byte[] value : values) {
      if(!et.values.contains(value)) return false;
    }
    return true;
  }

  @Override
  public Type unionOther(final Type type) {
    if(type instanceof final EnumType et) {
      final TokenSet ts = new TokenSet();
      for(final byte[] value : values) ts.add(value);
      for(final byte[] value : et.values) ts.add(value);
      return new EnumType(ts);
    }
    return BasicType.STRING.union(type);
  }

  @Override
  public Type intersectOther(final Type type) {
    if(type instanceof final EnumType et) {
      final TokenSet ts = new TokenSet();
      final TokenSet tv = et.values;
      for(final byte[] value : values) {
        if(tv.contains(value)) ts.add(value);
      }
      if(!ts.isEmpty()) return new EnumType(ts);
    }
    return null;
  }

  @Override
  public boolean attachable() {
    return false;
  }

  @Override
  public boolean isStringOrUntyped() {
    return true;
  }

  @Override
  public BasicType atomic() {
    return BasicType.STRING;
  }

  @Override
  public ID id() {
    return ID.ENM;
  }

  @Override
  public String name() {
    return Keyword.ENUM.string;
  }

  @Override
  public String toString() {
    final TokenList list = new TokenList();
    for(final byte[] v : values) list.add(QueryString.toLiteral(v, false));
    return toString(", ", (Object[]) list.finish());
  }
}
