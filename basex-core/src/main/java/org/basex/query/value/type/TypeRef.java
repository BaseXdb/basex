package org.basex.query.value.type;

import java.io.*;
import java.util.*;

import org.basex.io.in.DataInput;
import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * Type reference to a named item type, which is resolved in place.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class TypeRef implements Type {
  /** Referenced type name. */
  private final QNm name;
  /** Positions, absent once this reference has been resolved (can be {@code null}). */
  private ArrayList<InputInfo> infos = new ArrayList<>(1);
  /** Referenced type (initially {@code item()}, may itself be a {@code TypeRef}). */
  private Type type = BasicType.ITEM;
  /** Sequence types. */
  private final SeqType[] seqTypes = SeqType.cache(this);

  /**
   * Constructor.
   * @param name referenced type name
   * @param info input info
   */
  public TypeRef(final QNm name, final InputInfo info) {
    this.name = name;
    infos.add(info);
  }

  /**
   * Adds the position of another use of this reference.
   * @param info input info
   */
  public void add(final InputInfo info) {
    if(infos != null) infos.add(info);
  }

  /**
   * Resolves this reference to the specified type (in place).
   * @param tp referenced type
   */
  public void resolve(final Type tp) {
    type = tp;
    infos = null;
  }

  /**
   * Indicates if this reference has been resolved.
   * @return result of check
   */
  public boolean resolved() {
    return infos == null;
  }

  /**
   * Checks if the specified type is an unresolved type reference.
   * @param type type to check
   * @return result of check
   */
  public static boolean unresolved(final Type type) {
    return type instanceof final TypeRef ref && !ref.resolved();
  }

  /**
   * Checks if two types are equal, treating unresolved references as distinct placeholders.
   * @param type1 first type
   * @param type2 second type
   * @return result of check
   */
  public static boolean eq(final Type type1, final Type type2) {
    return unresolved(type1) || unresolved(type2) ? type1 == type2 :
      type1.deref().eq(type2.deref());
  }

  /**
   * Checks if the specified type, its chained references or its choice alternatives contain an
   * unresolved type reference.
   * @param type type to check
   * @return result of check
   */
  public static boolean incomplete(final Type type) {
    Type tp = type;
    while(tp instanceof final TypeRef ref) {
      if(!ref.resolved()) return true;
      tp = ref.type;
    }
    return tp instanceof final ChoiceItemType cit && Checks.any(cit.types, TypeRef::incomplete);
  }

  /**
   * Returns the input info if this reference is unresolved.
   * @return input info (can be {@code null})
   */
  public InputInfo info() {
    return infos == null ? null : infos.getFirst();
  }

  /**
   * Returns the positions of all uses if this reference is unresolved.
   * @return input infos (can be {@code null})
   */
  public List<InputInfo> infos() {
    return infos;
  }

  @Override
  public Type deref() {
    return type.deref();
  }

  @Override
  public boolean attachable() {
    return deref().attachable();
  }

  @Override
  public Type toAttachable() {
    return deref().toAttachable();
  }

  @Override
  public Value cast(final Item item, final QueryContext qc, final InputInfo ii)
      throws QueryException {
    return deref().cast(item, qc, ii);
  }

  @Override
  public Value cast(final Object value, final QueryContext qc, final InputInfo ii)
      throws QueryException {
    return deref().cast(value, qc, ii);
  }

  @Override
  public Item read(final DataInput in, final QueryContext qc) throws IOException, QueryException {
    return deref().read(in, qc);
  }

  @Override
  public SeqType seqType(final Occ occ) {
    // wrap this placeholder, so that in-place resolution propagates to all use sites
    return SeqType.get(seqTypes, this, occ);
  }

  @Override
  public boolean eq(final Type tp) {
    return eq(this, tp);
  }

  @Override
  public boolean instance(final Item item) {
    return deref().instance(item);
  }

  @Override
  public boolean instanceOf(final Type tp) {
    return deref().instanceOf(tp.deref());
  }

  @Override
  public Type union(final Type tp) {
    return deref().union(tp.deref());
  }

  @Override
  public Type intersect(final Type tp) {
    return deref().intersect(tp.deref());
  }

  @Override
  public boolean isNumber() {
    return deref().isNumber();
  }

  @Override
  public boolean isUntyped() {
    return deref().isUntyped();
  }

  @Override
  public boolean mayBeUntyped() {
    return deref().mayBeUntyped();
  }

  @Override
  public boolean isNumberOrUntyped() {
    return deref().isNumberOrUntyped();
  }

  @Override
  public boolean isStringOrUntyped() {
    return deref().isStringOrUntyped();
  }

  @Override
  public boolean refinable() {
    return deref().refinable();
  }

  @Override
  public BasicType atomic() {
    return deref().atomic();
  }

  @Override
  public ID id() {
    return deref().id();
  }

  @Override
  public FuncType funcType() {
    return deref().funcType();
  }

  @Override
  public Kind kind() {
    return deref().kind();
  }

  @Override
  public QNm name() {
    return name;
  }

  @Override
  public String toString() {
    return name != null ? Token.string(name.prefixString()) : deref().toString();
  }
}
