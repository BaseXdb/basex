package org.basex.query.value.type;

import static org.basex.query.QueryError.*;
import static org.basex.query.value.type.Types.*;

import java.util.*;

import org.basex.query.*;
import org.basex.query.ann.*;
import org.basex.query.util.list.*;
import org.basex.query.value.item.*;
import org.basex.query.var.*;
import org.basex.util.*;

/**
 * XDM function types.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class FuncType extends FType {
  /** Annotations. */
  public final AnnList anns;
  /** Declared return type (used by instance-of, coercion, subtyping). */
  public final SeqType declType;
  /** Refined return type for result typing (a subtype of {@link #declType}). */
  public final SeqType refinedType;
  /** Argument types, unspecified for wildcard function types (can be {@code null}). */
  public final SeqType[] argTypes;

  /**
   * Constructor.
   * @param declType declared return type (can be {@code null})
   * @param argTypes argument types (can be {@code null})
   */
  FuncType(final SeqType declType, final SeqType... argTypes) {
    this(AnnList.EMPTY, declType, null, argTypes);
  }

  /**
   * Constructor.
   * @param anns annotations
   * @param declType declared return type (can be {@code null})
   * @param refinedType refined return type, defaults to the declared type (can be {@code null})
   * @param argTypes argument types (can be {@code null})
   */
  private FuncType(final AnnList anns, final SeqType declType, final SeqType refinedType,
      final SeqType[] argTypes) {
    this.anns = anns;
    this.declType = declType == null ? ITEM_ZM : declType;
    // the refined type must be a subtype of the declared type; otherwise it adds no refinement
    this.refinedType = refinedType == null || !refinedType.instanceOf(this.declType) ? this.declType
                                                                                     : refinedType;
    this.argTypes = argTypes;
  }

  /**
   * Returns a copy of this function type with a refined (more specific) return type.
   * @param rt refined return type
   * @return function type
   */
  public FuncType withRefinedType(final SeqType rt) {
    return rt.eq(refinedType) ? this : new FuncType(anns, declType, rt, argTypes);
  }

  /**
   * Returns a function type.
   * @param anns annotations
   * @param declType declared return type
   * @param args argument types
   * @return function type
   */
  public static FuncType get(final AnnList anns, final SeqType declType, final SeqType... args) {
    return new FuncType(anns, declType, null, args);
  }

  /**
   * Returns a function type without annotations.
   * @param declType declared return type
   * @param args argument types
   * @return function type
   */
  public static FuncType get(final SeqType declType, final SeqType... args) {
    return get(AnnList.EMPTY, declType, args);
  }

  /**
   * Returns the function type for the specified parameters.
   * @param anns annotations
   * @param declType declared return type (can be {@code null})
   * @param params parameters (can contain {@code null} references)
   * @return function type
   */
  public static FuncType get(final AnnList anns, final SeqType declType, final Var[] params) {
    final int pl = params.length;
    final SeqType[] argTypes = new SeqType[pl];
    for(int p = 0; p < pl; p++) {
      argTypes[p] = params[p] == null ? ITEM_ZM : params[p].declaredType();
    }
    return new FuncType(anns, declType, null, argTypes);
  }

  /**
   * Returns the wildcard function, map, record or array type with the specified name.
   * @param name name of type
   * @return type (can be {@code null})
   */
  public static Type get(final QNm name) {
    if(name.uri().length != 0) return null;
    return switch(Token.string(name.local())) {
      case QueryText.FUNCTION, QueryText.FN -> FUNCTION;
      case QueryText.MAP    -> MAP;
      case QueryText.RECORD -> RECORD;
      case QueryText.ARRAY  -> ARRAY;
      default -> null;
    };
  }

  @Override
  public FuncType funcType() {
    return this;
  }

  @Override
  public FItem cast(final Item item, final QueryContext qc, final InputInfo info)
      throws QueryException {
    if(item instanceof final FItem func) return func.coerceTo(this, qc, null, info);
    throw typeError(item, this, info);
  }

  @Override
  public boolean instance(final Item item, final boolean coerce) {
    if(anns.isEmpty()) return item.instanceOf(this, coerce);
    // function assertions are checked against the annotations of the function item
    return item instanceof final FItem func && satisfiedBy(func.annotations()) &&
      item.instanceOf(argTypes == null ? FUNCTION : get(declType, argTypes), coerce);
  }

  /**
   * Checks if the annotations of a function item satisfy the function assertions of this type.
   * @param list annotations of the function item
   * @return result of check
   */
  public boolean satisfiedBy(final AnnList list) {
    for(final Ann ann : anns) {
      if(ann.definition == Annotation.PUBLIC ? list.contains(Annotation.PRIVATE) :
        !list.contains(ann)) return false;
    }
    return true;
  }

  /**
   * Checks if maps or arrays with the given argument and return type are instances of this type.
   * @param arg argument type
   * @param ret return type
   * @return result of check
   */
  boolean accepts(final SeqType arg, final SeqType ret) {
    return argTypes == null ? unannotated() : ret.instanceOf(declType) && unary(arg);
  }

  /**
   * Checks if functions without annotations, such as maps and arrays, satisfy the assertions.
   * @return result of check
   */
  private boolean unannotated() {
    return satisfiedBy(AnnList.EMPTY);
  }

  @Override
  public boolean eq(final Type type) {
    if(this == type) return true;
    if(!(type instanceof final FuncType ft)) return false;
    if(argTypes == null || ft.argTypes == null) {
      return argTypes == ft.argTypes && anns.equals(ft.anns);
    }

    final int arity = argTypes.length, nargs = ft.argTypes.length;
    if(arity != nargs) return false;
    for(int a = 0; a < arity; a++) {
      if(!argTypes[a].eq(ft.argTypes[a])) return false;
    }
    return declType.eq(ft.declType) && refinedType.eq(ft.refinedType) && anns.equals(ft.anns);
  }

  @Override
  public boolean instanceOf(final Type type) {
    if(this == type || type.oneOf(FUNCTION, BasicType.ITEM)) return true;
    if(type instanceof final ChoiceItemType cit) return cit.hasInstance(this);
    if(!(type instanceof final FuncType ft)) return false;
    for(final Ann ann : ft.anns) {
      if(!anns.contains(ann)) return false;
    }
    if(ft.argTypes == null) return true;
    if(argTypes == null) return false;

    final int arity = argTypes.length, nargs = ft.argTypes.length;
    if(arity != nargs) return false;
    for(int a = 0; a < arity; a++) {
      if(!ft.argTypes[a].instanceOf(argTypes[a])) return false;
    }
    return declType.instanceOf(ft.declType);
  }

  @Override
  public Type union(final Type type) {
    if(this == type) return this;
    if(type instanceof ChoiceItemType) return type.union(this);
    final FuncType ft = type.funcType();

    // typed function types of equal arity: covering operand (including the refined type), or
    // structural union
    if(argTypes != null && ft != null && ft.argTypes != null &&
        argTypes.length == ft.argTypes.length) {
      if(ft.instanceOf(this) && ft.refinedType.instanceOf(refinedType)) return this;
      if(instanceOf(ft) && refinedType.instanceOf(ft.refinedType)) return ft;
      final int arity = argTypes.length;
      final SeqType[] arg = new SeqType[arity];
      for(int a = 0; a < arity; a++) {
        arg[a] = argTypes[a].intersect(ft.argTypes[a]);
        if(arg[a] == null) return wildcard(ft);
      }
      return new FuncType(anns.union(ft.anns), declType.union(ft.declType),
          refinedType.union(ft.refinedType), arg);
    }

    if(type.instanceOf(this)) return this;
    return ft == null ? BasicType.ITEM : wildcard(ft);
  }

  /**
   * Returns the wildcard function type that is shared by this and the specified type.
   * @param ft function type
   * @return wildcard function type
   */
  private FuncType wildcard(final FuncType ft) {
    return updating() && ft.updating() ? UPDATING_FUNCTION : FUNCTION;
  }

  @Override
  public Type intersect(final Type type) {
    if(type instanceof ChoiceItemType) return type.intersect(this);

    // subtype: the intersection is that operand, but still meet its refined type with the other's
    if(instanceOf(type)) {
      if(type instanceof final FuncType ft) {
        final SeqType rf = refinedType.intersect(ft.refinedType);
        return rf == null ? this : withRefinedType(rf);
      }
      return this;
    }
    if(type.instanceOf(this)) {
      if(type instanceof final FuncType ft) {
        final SeqType rf = refinedType.intersect(ft.refinedType);
        return rf == null ? type : ft.withRefinedType(rf);
      }
      return type;
    }

    if(type instanceof MapType || type instanceof ArrayType) return type.intersect(this);

    final FuncType ft = type.funcType();
    if(ft == null) return null;

    final AnnList an = anns.intersect(ft.anns);
    if(an == null) return null;
    // wildcard: keep the signature of the other operand
    if(argTypes == null || ft.argTypes == null) {
      final FuncType typed = argTypes == null ? ft : this;
      return new FuncType(an, typed.declType, typed.refinedType, typed.argTypes);
    }

    final int arity = argTypes.length, nargs = ft.argTypes.length;
    if(arity != nargs) return null;

    final SeqType dt = declType.intersect(ft.declType);
    if(dt == null) return null;
    final SeqType rf = refinedType.intersect(ft.refinedType);

    final SeqType[] arg = new SeqType[arity];
    for(int a = 0; a < arity; a++) arg[a] = argTypes[a].union(ft.argTypes[a]);
    return new FuncType(an, dt, rf, arg);
  }

  @Override
  public Coercion coercion() {
    return typedArgs() ? Coercion.WRAP : declType.type.coercion();
  }

  /**
   * Checks if functions of this type must be updating.
   * @return result of check
   */
  public boolean updating() {
    return anns.contains(Annotation.UPDATING);
  }

  /**
   * Checks if one of the parameters is typed.
   * @return result of check
   */
  private boolean typedArgs() {
    return argTypes != null && Checks.any(argTypes, st -> !st.eq(ITEM_ZM));
  }

  /**
   * Checks if this type has a single argument of the given type and accepts unannotated functions.
   * @param arg argument type
   * @return result of check
   */
  public boolean unary(final SeqType arg) {
    return argTypes != null && argTypes.length == 1 && argTypes[0].instanceOf(arg) &&
      unannotated();
  }

  /**
   * Returns a function type with the argument types truncated to the specified arity.
   * @param arity arity of the target type
   * @return function type
   */
  public FuncType with(final int arity) {
    return new FuncType(anns, declType, refinedType, Arrays.copyOf(argTypes, arity));
  }

  @Override
  public BasicType atomic() {
    return null;
  }

  @Override
  public ID id() {
    return Type.ID.FUN;
  }

  @Override
  public String name() {
    return QueryText.FN;
  }

  @Override
  public String toString() {
    final QueryString qs = new QueryString().token(anns);
    qs.token(toString(", ", argTypes == null ? WILDCARD : argTypes));
    if(argTypes != null) qs.token(QueryText.AS).token(declType);
    return qs.toString();
  }
}
