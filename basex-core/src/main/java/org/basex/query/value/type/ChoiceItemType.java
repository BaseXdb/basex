package org.basex.query.value.type;

import static org.basex.query.QueryError.*;

import java.util.*;

import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * Choice item type, consisting of alternative item types.
 *
 * @author BaseX Team, BSD License
 * @author Gunther Rademacher
 */
public final class ChoiceItemType implements Type {
  /** Alternative item types. */
  public final List<Type> types;
  /** Union of the dereferenced alternatives. */
  private final Type union;

  /** Sequence types. */
  private final SeqType[] seqTypes = SeqType.cache(this);

  /**
   * Constructor.
   * @param types alternative item types
   */
  private ChoiceItemType(final List<Type> types) {
    this.types = types;
    Type ut = null;
    for(final Type tp : this.types) {
      final Type dt = tp.deref();
      ut = ut == null ? dt : ut.union(dt);
    }
    union = ut;
  }

  /**
   * Returns a choice item type, or the remaining item type if there is only one.
   * @param types alternative item types
   * @return item type
   */
  public static Type get(final Type... types) {
    final Builder builder = new Builder();
    for(final Type tp : types) builder.add(tp);
    return builder.build();
  }

  @Override
  public boolean attachable() {
    return false;
  }

  @Override
  public Type toAttachable() {
    // (xs:int | xs:string) → xs:anyAtomicType
    return union.toAttachable();
  }

  @Override
  public Value cast(final Item item, final QueryContext qc, final InputInfo info)
      throws QueryException {
    for(final Type tp : types) {
      final Value val = tp.seqType().cast(item, false, qc, info);
      if(val != null) return val;
    }
    throw FUNCCAST_X_X_X.get(info, item.type, this, item);
  }

  @Override
  public Value cast(final Object value, final QueryContext qc, final InputInfo info)
      throws QueryException {
    for(final Type tp : types) {
      try {
        return tp.cast(value, qc, info);
      } catch(final QueryException ignore) {
        // try next type
      }
    }
    throw FUNCCAST_X_X.get(info, this, value);
  }

  @Override
  public SeqType seqType(final Occ occ) {
    return SeqType.get(seqTypes, this, occ);
  }

  @Override
  public boolean eq(final Type type) {
    if(this == type) return true;
    if(!(type instanceof final ChoiceItemType cit)) return false;
    final int ts = types.size();
    if(ts != cit.types.size()) return false;
    for(int t = 0; t < ts; t++) {
      if(!TypeRef.eq(types.get(t), cit.types.get(t))) return false;
    }
    return true;
  }

  @Override
  public boolean instance(final Item item) {
    for(final Type tp : types) {
      if(tp.instance(item)) return true;
    }
    return false;
  }

  @Override
  public boolean instanceOf(final Type type) {
    final Type target = type.deref();
    if(target instanceof final ChoiceItemType ct) return Checks.all(types, ct::hasInstance);
    // shortcut: the union of all alternatives is an instance of the type
    return union.instanceOf(target) || Checks.all(types, tp -> tp.instanceOf(target));
  }

  /**
   * Checks if the specified type is a subtype of this choice item type.
   * @param type type to be checked
   * @return result of check
   */
  boolean hasInstance(final Type type) {
    final Type norm = expand(type);
    if(norm instanceof final ChoiceItemType ct) return ct.instanceOf(this);
    for(final Type tp : types) {
      if(norm.instanceOf(tp.deref())) return true;
    }
    return false;
  }

  /**
   * Dereferences the specified type and expands it as defined by the choice subtyping rules.
   * @param type type to expand
   * @return expanded type
   */
  private static Type expand(final Type type) {
    final Type tp = type.deref();
    if(tp == BasicType.NUMERIC) return Types.NUMERIC_EXPANSION;
    if(tp == BasicType.ANY_ATOMIC_TYPE) return Types.ANY_ATOMIC_TYPE_EXPANSION;
    if(tp == BasicType.ITEM) return Types.ITEM_EXPANSION;
    if(tp == NodeType.XNODE) return Types.XNODE_EXPANSION;
    if(tp == NodeType.NODE) return Types.NODE_EXPANSION;
    return tp;
  }

  @Override
  public Type union(final Type type) {
    final Type tp = type.deref();
    return tp.instanceOf(this) ? this : instanceOf(tp) ? tp : union.union(tp);
  }

  @Override
  public Type intersect(final Type type) {
    final Builder builder = new Builder();
    final Type target = type.deref();
    for(final Type tp : types) {
      final Type is = target.intersect(tp.deref());
      if(is != null) builder.add(is);
    }
    return builder.types.isEmpty() ? null : builder.build();
  }

  @Override
  public boolean isNumber() {
    return Checks.all(types, Type::isNumber);
  }

  @Override
  public boolean isUntyped() {
    return Checks.all(types, Type::isUntyped);
  }

  @Override
  public boolean mayBeUntyped() {
    return Checks.any(types, Type::mayBeUntyped);
  }

  @Override
  public boolean isNumberOrUntyped() {
    return Checks.all(types, Type::isNumberOrUntyped);
  }

  @Override
  public boolean isStringOrUntyped() {
    return Checks.all(types, Type::isStringOrUntyped);
  }

  @Override
  public boolean refinable() {
    return true;
  }

  @Override
  public BasicType atomic() {
    BasicType atomic = null;
    for(final Type tp : types) {
      final BasicType at = tp.atomic();
      if(at == null) return null;
      atomic = atomic == null ? at : (BasicType) atomic.union(at);
    }
    return atomic;
  }

  @Override
  public ID id() {
    return ID.CIT;
  }

  @Override
  public String name() {
    return "";
  }

  @Override
  public String toString() {
    return toString("|", (Object[]) types.toArray(Type[]::new));
  }

  /**
   * Builder for choice item types that flattens nested choices, drops duplicates and
   * {@code xs:error}, and merges enumeration types and node types.
   */
  public static final class Builder {
    /** Alternative item types. */
    private final ArrayList<Type> types = new ArrayList<>();

    /**
     * Returns the resulting choice item type, or the remaining item type if there is only one.
     * @return item type
     */
    public Type build() {
      if(types.size() != 1) types.remove(BasicType.ERROR);
      return switch(types.size()) {
        case 0 -> throw Util.notExpected();
        case 1 -> types.getFirst();
        default -> new ChoiceItemType(types);
      };
    }

    /**
     * Adds the specified type, merging it with a preceding enumeration type or a node type of the
     * same kind (document, element, attribute, processing instruction).
     * @param type type to be added
     * @return this builder
     */
    public Builder add(final Type type) {
      // flatten nested ChoiceItemTypes
      if(type instanceof final ChoiceItemType ct) {
        for(final Type tp : ct.types) add(tp);
        return this;
      }
      // ignore duplicates
      if(type instanceof final TypeRef ref && !ref.resolved()) {
        final QNm name = ref.name();
        for(final Type tp : types) {
          if(tp instanceof final TypeRef t && !t.resolved() && t.name().eq(name)) return this;
        }
      } else if(Checks.any(types, tp -> TypeRef.eq(tp, type))) {
        return this;
      }
      // non-mergeable types or first entry
      final Type.ID id = type.id();
      if(types.isEmpty()
          || !id.oneOf(Type.ID.ENM, Type.ID.DOC, Type.ID.ELM, Type.ID.ATT, Type.ID.PI)) {
        types.add(type);
        return this;
      }
      // enums: merge consecutive entries only, to preserve position of alternatives
      if(id == Type.ID.ENM) {
        final int last = types.size() - 1;
        final Type tp = types.get(last);
        if(tp.id() == Type.ID.ENM) {
          // remove and re-add, for duplicate removal
          types.remove(last);
          return add(tp.union(type.deref()));
        }
        // not consecutive: add as-is
        types.add(type);
        return this;
      }
      // nodes (DOC/ELM/ATT/PI): merge with existing alternative of same kind anywhere, in-place
      for(int i = 0; i < types.size(); i++) {
        final Type existing = types.get(i);
        if(existing.id() == id) {
          types.set(i, existing.union(type.deref()));
          return this;
        }
      }
      // no existing node kind found
      types.add(type);
      return this;
    }
  }
}
