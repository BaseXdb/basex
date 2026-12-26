package org.basex.query.expr;

import static org.basex.query.QueryText.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * List of expressions that have been separated by commas.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class List extends Arr {
  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param exprs expressions
   */
  public List(final InputInfo info, final Expr... exprs) {
    super(info, Types.ITEM_ZM, exprs);
  }

  /**
   * Creates a new, optimized list expression.
   * @param cc compilation context
   * @param info input info (can be {@code null})
   * @param exprs expressions
   * @return list, single expression or empty sequence
   * @throws QueryException query exception
   */
  public static Expr get(final CompileContext cc, final InputInfo info, final Expr... exprs)
      throws QueryException {
    final int el = exprs.length;
    return el > 1 ? new List(info, exprs).optimize(cc) : el > 0 ? exprs[0] : Empty.VALUE;
  }

  @Override
  public boolean navigational() {
    return Checks.all(exprs, Expr::navigational);
  }

  @Override
  public void checkUp() throws QueryException {
    checkAllUp(exprs);
  }

  @Override
  public void skipCopy() {
    for(final Expr expr : exprs) expr.skipCopy();
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    flatten(cc);
    removeEmpty(cc);
    toRange(cc);
    toReplicate(cc);

    final int el = exprs.length;
    if(el == 0) return cc.emptySeq(this);
    // ((), $x) → $x
    if(el == 1) return cc.replaceWith(this, exprs[0]);

    // determine result type, compute number of results, set expression type
    final SeqType st = SeqType.union(exprs, false);
    Occ occ = Occ.ZERO;
    long size = 0;
    for(final Expr expr : exprs) {
      size = Seq.size(size, expr.size());
      occ = occ.add(expr.seqType().occ);
    }
    exprType.assign(st != null ? st : Types.EMPTY_SEQUENCE_Z, occ, size).data(exprs);

    // pre-evaluate list; skip expressions with large result sizes
    if(!values(true, cc)) return this;
    final Expr expr = cc.preEval(this);
    return expr instanceof final Value value ? value.shrink(cc.qc) : expr;
  }

  /**
   * Tries to rewrite identical expressions to replicate.
   * @param cc compilation context
   * @throws QueryException query exception
   */
  private void toReplicate(final CompileContext cc) throws QueryException {
    final int el = exprs.length;
    int i = 1;
    while(i < el && !exprs[i].equals(exprs[i - 1])) i++;
    if(i >= el) return;

    cc.nest(this, () -> {
      final ExprList list = new ExprList(el);
      int s = 0, e = 0;
      while(++e <= el) {
        if(e == el || !exprs[e].equals(exprs[s])) {
          if(e - s > 1) {
            // ($x, $x, $x) → replicate($x, 3)
            list.add(cc.replicate(exprs[s], Itr.get(e - s), info));
          } else {
            while(s < e) list.add(exprs[s++]);
          }
          s = e;
        }
      }
      exprs = list.finish();
      return this;
    }, list -> cc.changed(OPTMERGE_X_X_X, list));
  }

  /**
   * Tries to rewrite consecutive integers to range sequences.
   * @param cc compilation context
   */
  private void toRange(final CompileContext cc) {
    if(!Checks.any(exprs, expr -> expr instanceof Itr || expr instanceof RangeSeq)) return;

    long min = Long.MIN_VALUE, max = 0;
    final int el = exprs.length;
    final ExprList list = new ExprList(el);
    for(int e = 0; e <= el; e++) {
      final Expr expr = e < el ? exprs[e] : null;
      long mn = Long.MIN_VALUE, mx = 0;
      if(expr instanceof final Itr itr && itr.type == BasicType.INTEGER) {
        mn = itr.itr();
        mx = mn;
      } else if(expr instanceof final RangeSeq rs && rs.ascending()) {
        mn = rs.min();
        mx = rs.max();
      }
      boolean add = mn == Long.MIN_VALUE;
      if(!add) {
        if(min == Long.MIN_VALUE) {
          // start new range: 1 - 2
          min = mn;
          max = mx;
        } else if(mn == max + 1 && !Range.tooLarge(min, mx)) {
          // extend range: 1 - 2, 3 - 4 → 1 - 4
          max = mx;
        } else {
          // finalize existing range
          add = true;
        }
      }
      if(add) {
        if(min != Long.MIN_VALUE) {
          list.add(RangeSeq.get(min, max - min + 1, true));
          min = mn;
          max = mx;
        }
        if(min == Long.MIN_VALUE && expr != null) list.add(expr);
      }
    }
    final boolean merged = list.size() != el;
    final String old = merged ? cc.string(this) : null;
    exprs = list.finish();
    if(merged) cc.changed(OPTMERGE_X_X_X, this, old);
  }

  @Override
  public Iter iter(final QueryContext qc) {
    return new Iter() {
      private final int el = exprs.length;
      private final Iter[] iters = new Iter[el];
      private long[] offsets;
      private long size;
      private int e;

      @Override
      public Item next() throws QueryException {
        while(e < el) {
          final Item item = qc.next(iter(e));
          if(item != null) return item;
          e++;
        }
        return null;
      }

      @Override
      public Item get(final long i) throws QueryException {
        int o = 0;
        while(o < el - 1 && offsets[o + 1] <= i) o++;
        return iter(o).get(i - offsets[o]);
      }

      @Override
      public long size() throws QueryException {
        if(offsets == null) {
          // first call: sum up sizes
          offsets = new long[el];
          for(int o = 0; o < el && size != -1; o++) {
            // cache offsets for direct access
            offsets[o] = size;
            size = Seq.size(size, iter(o).size(), info);
          }
        }
        return size;
      }

      private Iter iter(final int i) throws QueryException {
        Iter iter = iters[i];
        if(iter == null) {
          iter = exprs[i].iter(qc);
          iters[i] = iter;
        }
        return iter;
      }
    };
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Expr[] ex = exprs;
    Value value = Empty.VALUE;
    final int el = ex.length;
    for(int e = 0; e < el;) {
      value = ex[e++].value(qc);
      if(value == Empty.VALUE) continue;
      while(e < el) {
        final Value value2 = ex[e++].value(qc);
        if(value2 == Empty.VALUE) continue;
        while(e < el) {
          final Value value3 = ex[e++].value(qc);
          if(value3 == Empty.VALUE) continue;
          final long size = size();
          final ValueBuilder vb = new ValueBuilder(qc, size);
          if(size == -1) vb.tree(value.size() + value2.size() + value3.size() >=
              Array.INITIAL_CAPACITY ? 1 : Array.INITIAL_CAPACITY);
          vb.add(value).add(value2).add(value3);
          while(e < el) vb.add(ex[e++].value(qc));
          return vb.value(this);
        }
        return value.append(value2, qc);
      }
    }
    return value;
  }

  @Override
  public Expr simplifyFor(final Simplify mode, final CompileContext cc) throws QueryException {
    return cc.simplify(this, () -> {
      // E[A, B] → E[A | B]
      if(mode.conditional()) return toUnion(cc);

      if(mode.deduplicating()) {
        // (A, B) = 'X' → (A | B) = 'X'
        final Expr expr = mode == Simplify.SET ? toUnion(cc) : this;
        if(expr != this) return expr;

        final Expr[] ops = simplifyAll(mode, cc);
        final ExprList list = new ExprList(ops.length);
        for(final Expr op : ops) {
          // do not drop duplicate nondeterministic operands, as this would discard side effects
          if(op.has(Flag.NDT)) list.add(op);
          else list.addUnique(op);
        }
        // merge numbers and ranges
        return ops != exprs || list.size() != ops.length ? List.get(cc, info, list.finish()) :
          seqType().type == BasicType.INTEGER ? toRange() : this;
      }

      final Expr[] ex = simplifyAll(mode, cc);
      // exists((A, B)) → exists(A | B)
      return ex != exprs ? List.get(cc, info, ex) :
        mode == Simplify.EXISTENCE ? toUnion(cc) : this;
    }, mode);
  }

  /**
   * If possible, rewrites the list to a union expression.
   * @param cc compilation context
   * @return union or original expression
   * @throws QueryException query exception
   */
  public Expr toUnion(final CompileContext cc) throws QueryException {
    return seqType().type instanceof NodeType ?
      cc.replaceWith(this, new Union(info, exprs), false).optimize(cc) : this;
  }

  /**
   * If possible, rewrites the list to a range sequence.
   * @return range or original expression
   */
  private Expr toRange() {
    long start = Long.MAX_VALUE, end = Long.MIN_VALUE, s, e;
    for(final Expr expr : exprs) {
      if(expr instanceof final Itr itr) {
        s = itr.itr();
        e = s;
      } else if(expr instanceof final RangeSeq rs && rs.ascending()) {
        s = rs.min();
        e = rs.max();
      } else {
        return this;
      }
      if(start > end) {
        start = s;
        end = e;
      } else {
        // (1, 2, 0)  or  (1, 2, 4)
        if(s < start || s > end + 1) return this;
        if(e > end) end = e;
      }
    }
    // (1 to 3, 3, 4) → 1 to 4
    return Range.tooLarge(start, end) ? this : RangeSeq.get(start, end - start + 1, true);
  }

  @Override
  public Expr unfold(final Unfolding uf, final CompileContext cc) throws QueryException {
    return uf.step(this, Unfolding.Op.LIST, cc);
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new List(info, copyAll(cc, vm, exprs)));
  }

  @Override
  public boolean vacuous() {
    return Checks.all(exprs, Expr::vacuous);
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof List && super.equals(obj);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.params(exprs);
  }
}
