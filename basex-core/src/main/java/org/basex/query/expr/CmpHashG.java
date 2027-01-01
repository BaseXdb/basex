package org.basex.query.expr;

import org.basex.query.*;
import org.basex.query.iter.*;
import org.basex.query.util.hash.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * General hash-based comparison.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CmpHashG extends CmpG {
  /**
   * Constructor.
   * @param expr1 first expression
   * @param expr2 second expression
   * @param op operator
   * @param info input info (can be {@code null})
   */
  CmpHashG(final Expr expr1, final Expr expr2, final CmpOp op, final InputInfo info) {
    super(info, expr1, expr2, op);
  }

  /**
   * Returns the family of values of the specified type that can be compared via hashing.
   * @param type type
   * @return {@link BasicType#STRING}, {@link BasicType#NUMERIC}, {@link BasicType#BOOLEAN},
   *   {@link BasicType#ITEM} if the family is only known at runtime, or {@code null}
   */
  static Type family(final Type type) {
    return type.isStringOrUntyped() ? BasicType.STRING : type.isNumber() ? BasicType.NUMERIC :
      type == BasicType.BOOLEAN ? BasicType.BOOLEAN :
      type.oneOf(BasicType.ITEM, BasicType.ANY_ATOMIC_TYPE) ? BasicType.ITEM : null;
  }

  /**
   * Returns the family of a sequence of items after adding another item.
   * @param family family of the previous items ({@code null} if there were none)
   * @param item item to add
   * @return family, or {@link BasicType#ITEM} if the items cannot be compared via hashing
   */
  static Type family(final Type family, final Item item) {
    final Type fam = family(item.type);
    return fam == null || family != null && fam != family ? BasicType.ITEM : fam;
  }

  /**
   * Checks if values of the specified types may be compared via hashing.
   * @param keys type of the hashed values
   * @param probes type of the probed values
   * @return result of check
   */
  static boolean hashable(final Type keys, final Type probes) {
    final Type f1 = family(keys), f2 = family(probes);
    return f1 != null && f2 != null && (f1 == f2 || f1 == BasicType.ITEM || f2 == BasicType.ITEM) ||
      keys.isUntyped() && probes.instanceOf(BasicType.DECIMAL);
  }

  /**
   * Checks if an item can be probed against keys of the specified family, cast to numbers.
   * @param family family of the keys
   * @param probe probed item
   * @return result of check
   */
  static boolean numeric(final Type family, final Item probe) {
    return family == BasicType.STRING && probe instanceof final ANum num && !num.floating();
  }

  /**
   * Casts an untyped key to a number (see {@link ANum#decimal(Item, InputInfo)}).
   * @param key key
   * @param info input info (can be {@code null})
   * @return number, or {@code null} if the key is no untyped value or cannot be cast
   */
  static ANum number(final Item key, final InputInfo info) {
    if(!key.type.isUntyped()) return null;
    try {
      return ANum.decimal(key, info);
    } catch(final QueryException ex) {
      // the error will be raised by the sequential evaluation
      Util.debug(ex);
      return null;
    }
  }

  @Override
  protected boolean ebv(final QueryContext qc) throws QueryException {
    final Iter iter1 = exprs[0].atomIter(qc, info);
    final long size1 = iter1.size();
    if(size1 == 0) return false;

    // same variable bindings: probe against the cached operand without re-evaluating expr2
    final Expr expr2 = exprs[1];
    final CmpCache cache = qc.exprCaches.get(this, () -> new CmpCache(expr2));
    final boolean same = cache.same(qc);
    if(same && cache.operand != null) return probe(iter1, cache.operand, qc);

    // evaluate operand (materialized if bindings are unchanged), consult cache, fall back
    // check the node iterator, as atomizing iterators are not based on values
    final Iter iter = same ? expr2.value(qc).iter() : expr2.iter(qc);
    final Value value2 = iter.eagerValue();
    // check if iterator is based on value with more than one item
    final boolean hash = value2 != null && value2.size() > 1 && !(value2 instanceof RangeSeq);
    cache.assign(hash ? value2 : null, info, qc);
    if(hash) return probe(iter1, cache.operand, qc);

    final Iter iter2 = (value2 != null ? value2 : expr2).toAtomIter(iter, qc, info);
    final long size2 = iter2.size();
    return size2 != 0 && super.compare(iter1, iter2, size1, size2, qc);
  }

  /**
   * Probes items of the left-hand operand against the right-hand operand.
   * @param iter1 left-hand iterator
   * @param operand right-hand operand
   * @param qc query context
   * @return {@code true} on first hit, {@code false} if no item matches
   * @throws QueryException query exception
   */
  private boolean probe(final Iter iter1, final CmpCache.Operand operand, final QueryContext qc)
      throws QueryException {
    // several items: operand will be reused
    operand.used |= iter1.size() > 1;
    while(operand.family != BasicType.ITEM) {
      final Item item1 = qc.next(iter1);
      if(item1 == null) return false;
      if(operand.active(qc) ? find(item1, operand, qc) : compare(item1, operand, qc)) return true;
    }
    // operand cannot be hashed: compare remaining items at once
    final Iter iter2 = operand.value.atomIter(qc, info);
    return compare(iter1, iter2, iter1.size(), iter2.size(), qc);
  }

  /**
   * Looks up an item in the cached hash set, lazily extending the set on misses.
   * @param item1 item of the left-hand operand
   * @param operand right-hand operand with active hash set
   * @param qc query context
   * @return result of check
   * @throws QueryException query exception
   */
  private boolean find(final Item item1, final CmpCache.Operand operand, final QueryContext qc)
      throws QueryException {
    final Type family = family(item1.type);
    // cache items on demand (stop after first hit)
    do {
      if(operand.family != null && family != operand.family) return findNumber(item1, operand, qc);
      if(operand.set.contains(item1)) return true;
    } while(operand.next(qc));
    // operand cannot be hashed: compare sequentially
    return operand.set == null && compare(item1, operand, qc);
  }

  /**
   * Looks up an integer or decimal item in the cached untyped items, cast to numbers.
   * @param item1 item of the left-hand operand
   * @param operand right-hand operand with active hash set
   * @param qc query context
   * @return result of check
   * @throws QueryException query exception
   */
  private boolean findNumber(final Item item1, final CmpCache.Operand operand,
      final QueryContext qc) throws QueryException {
    if(numeric(operand.family, item1)) {
      final HashItemSet numbers = operand.numbers(qc);
      if(numbers != null) return numbers.contains(item1);
    }
    return compare(item1, operand, qc);
  }

  /**
   * Compares an item sequentially with the items of the right-hand operand.
   * @param item1 item of the left-hand operand
   * @param operand right-hand operand
   * @param qc query context
   * @return result of check
   * @throws QueryException query exception
   */
  private boolean compare(final Item item1, final CmpCache.Operand operand, final QueryContext qc)
      throws QueryException {
    return compare(item1.iter(), operand.value.atomIter(qc, info), 1, operand.value.size(), qc);
  }

  @Override
  public CmpG copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new CmpHashG(exprs[0].copy(cc, vm), exprs[1].copy(cc, vm), op, info));
  }
}
