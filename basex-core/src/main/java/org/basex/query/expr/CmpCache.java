package org.basex.query.expr;

import org.basex.query.*;
import org.basex.query.iter.*;
import org.basex.query.util.hash.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;

/**
 * Hash caches for {@link CmpHashG} general comparisons. Items of a right-hand operand are added
 * to a hash set on demand and reused across evaluations of the same expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class CmpCache extends ValueCaches<CmpCache.Operand> {
  /** Values of the free variables of the right-hand operand (can be {@code null}). */
  private final VarBindings bindings;
  /** Right-hand operand for the recorded bindings (can be {@code null}). */
  Operand operand;

  /**
   * Constructor.
   * @param expr right-hand operand
   */
  CmpCache(final Expr expr) {
    final Var[] vars = expr.isSimple() ? expr.freeVars() : null;
    bindings = vars != null ? new VarBindings(vars) : null;
  }

  /**
   * Checks if the right-hand operand is evaluated with unchanged bindings.
   * @param qc query context
   * @return result of check
   */
  boolean same(final QueryContext qc) {
    return bindings != null && bindings.same(qc);
  }

  /**
   * Assigns the right-hand operand for the current bindings.
   * @param value right-hand operand ({@code null} if it cannot be cached)
   * @param info input info (can be {@code null})
   * @param qc query context
   */
  void assign(final Value value, final InputInfo info, final QueryContext qc) {
    if(bindings != null) bindings.record(qc);
    operand = get(value);
    if(operand == null && value != null) {
      operand = new Operand(value, info);
      add(value, operand);
    }
  }

  /**
   * Right-hand operand and its hash set.
   */
  static final class Operand {
    /** Value of the operand. */
    final Value value;
    /** Input info (can be {@code null}). */
    private final InputInfo info;
    /** Hash set with items of the operand ({@code null} if it is not active). */
    HashItemSet set;
    /** Lazy iterator over the operand ({@code null} if it is not active or exhausted). */
    private Iter iter;
    /** Family of the cached items ({@code null} if none, {@link BasicType#ITEM} if dismissed). */
    Type family;
    /** Hash set with untyped items, cast to numbers (built on demand). */
    private HashItemSet numbers;
    /** Indicates if the cached items cannot be cast to numbers. */
    private boolean noNumbers;
    /** Indicates if the hash set is created by the next comparison. */
    boolean used;

    /**
     * Constructor.
     * @param value value of the operand
     * @param info input info (can be {@code null})
     */
    Operand(final Value value, final InputInfo info) {
      this.value = value;
      this.info = info;
    }

    /**
     * Activates the hash set if the operand is reused.
     * @param qc query context
     * @return {@code false} if the next item is to be compared sequentially
     * @throws QueryException query exception
     */
    boolean active(final QueryContext qc) throws QueryException {
      // skip first comparison: hashing only pays off if the operand is reused
      if(set == null && used && family != BasicType.ITEM) {
        iter = value.atomIter(qc, info);
        set = new HashItemSet(ItemSet.Mode.EQUAL, info);
      }
      used = true;
      return set != null;
    }

    /**
     * Adds the next item of the operand to the hash set.
     * @param qc query context
     * @return {@code false} if all items have been added, or if the hash set was dismissed (items
     *   of different or unsupported families, or items that cannot be atomized)
     */
    boolean next(final QueryContext qc) {
      if(iter == null) return false;
      try {
        final Item item = qc.next(iter);
        if(item == null) {
          iter = null;
          return false;
        }
        family = CmpHashG.family(family, item);
        if(family != BasicType.ITEM) {
          set.add(item);
          return true;
        }
      } catch(final QueryException ex) {
        // the sequential evaluation decides if the error is raised
        Util.debug(ex);
        family = BasicType.ITEM;
      }
      set = null;
      iter = null;
      return false;
    }

    /**
     * Returns a hash set with all items of the operand, cast to numbers
     * (see {@link ANum#decimal(Item, InputInfo)}).
     * @param qc query context
     * @return hash set, or {@code null} if an item is no untyped value or cannot be cast
     * @throws QueryException query exception
     */
    HashItemSet numbers(final QueryContext qc) throws QueryException {
      if(numbers == null && !noNumbers) {
        while(next(qc));
        if(set == null) return null;
        numbers = cast();
        noNumbers = numbers == null;
      }
      return numbers;
    }

    /**
     * Casts the cached items to numbers.
     * @return hash set, or {@code null} if an item is no untyped value or cannot be cast
     * @throws QueryException query exception
     */
    private HashItemSet cast() throws QueryException {
      final HashItemSet nums = new HashItemSet(ItemSet.Mode.EQUAL, info, set.size());
      for(final Item item : set) {
        final ANum num = CmpHashG.number(item, info);
        if(num == null) return null;
        nums.add(num);
      }
      return nums;
    }
  }
}
