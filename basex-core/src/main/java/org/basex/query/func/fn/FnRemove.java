package org.basex.query.func.fn;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.iter.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.util.list.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FnRemove extends StandardFunc {
  @Override
  public Iter iter(final QueryContext qc) throws QueryException {
    // value-based input: remove positions from value
    if(eager()) return value(qc).iter();

    final Iter iter = arg(0).iter(qc);
    final long[] runs = guarded(() -> runs(qc), null, qc);
    if(runs == null || runs.length == 0) return iter;

    // value-based iterator
    final Value value = iter.eagerValue();
    if(value != null) return value(value, runs, qc).iter();
    if(runs.length > 2 || runs[1] - runs[0] != 1) {
      // skip all runs
      final int rl = runs.length;
      return new Iter() {
        long c;
        int r;

        @Override
        public Item next() throws QueryException {
          for(Item item; (item = qc.next(iter)) != null;) {
            final long p = c++;
            while(r < rl && runs[r + 1] <= p) r += 2;
            if(r == rl || p < runs[r]) return item;
          }
          return null;
        }
      };
    }

    final long size = iter.size(), p = runs[0];
    if(p < 0 || size != -1 && p >= size) return iter;
    return new Iter() {
      long c;

      @Override
      public Item next() throws QueryException {
        return c++ != p || iter.next() != null ? iter.next() : null;
      }
      @Override
      public Item get(final long i) throws QueryException {
        return iter.get(i < p ? i : i + 1);
      }
      @Override
      public long size() {
        return Math.max(-1, size - 1);
      }
    };
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Value input = arg(0).value(qc);
    return input.isEmpty() ? input : value(input, runs(qc), qc);
  }

  @Override
  public boolean eager() {
    return arg(0).eager();
  }

  /**
   * Returns the result value.
   * @param value original value
   * @param runs zero-based start and end positions of the items to remove
   * @param qc query context
   * @return resulting value
   */
  private static Value value(final Value value, final long[] runs, final QueryContext qc) {
    Value val = value;
    for(int r = runs.length - 2; r >= 0; r -= 2) {
      final long size = val.size(), start = Math.max(runs[r], 0), end = Math.min(runs[r + 1], size);
      if(start < end) {
        val = end - start == 1 && start > 0 && end < size ? val.removeItem(start, qc) :
          val.subsequence(0, start, qc).append(val.subsequence(end, size - end, qc), qc);
      }
    }
    return val;
  }

  /**
   * Returns sorted runs of consecutive positions, each with a start and an exclusive end.
   * @param qc query context
   * @return zero-based start and end positions
   * @throws QueryException query exception
   */
  private long[] runs(final QueryContext qc) throws QueryException {
    final Expr positions = arg(1);
    final Iter iter = positions.atomIter(qc, info);
    if(iter.eagerValue() instanceof final RangeSeq rs) {
      return new long[] { Math.max(rs.min(), 1) - 1, rs.max() };
    }
    final LongList list = new LongList(), runs = new LongList();
    for(Item item; (item = qc.next(iter)) != null;) list.add(toLong(item, positions) - 1);
    final long[] pos = list.ddo().finish();
    final int pl = pos.length;
    for(int p = 0; p < pl; p++) {
      if(p == 0 || pos[p] != pos[p - 1] + 1) runs.add(pos[p]);
      if(p + 1 == pl || pos[p + 1] != pos[p] + 1) runs.add(pos[p] + 1);
    }
    return runs.finish();
  }

  @Override
  protected void simplifyArgs(final CompileContext cc) throws QueryException {
    super.simplifyArgs(cc);
    // remove($seq, replicate(1, 2)) → remove($seq, 1)
    arg(1, arg -> arg.simplifyFor(Simplify.SET, cc));
  }

  @Override
  protected Expr opt(final CompileContext cc) throws QueryException {
    final Expr input = arg(0), pos = arg(1);
    final SeqType st = input.seqType();
    if(st.zero()) return input;
    if(pos.seqType().zero()) return cc.voidAndReturn(pos, input, info);

    final long diff = FnItemsAt.countInputDiff(input, pos);
    // remove($seq, count($seq)) → trunk($seq)
    if(diff == 0) return cc.function(Function.TRUNK, info, input);
    // remove($seq, count($seq) + 1) → $seq
    if(diff > 0) return input;

    long sz = -1;
    if(pos instanceof Item && !pos.seqType().mayBeWrapped()) {
      // position is static...
      final long p = toLong(pos, cc.qc);
      // remove($seq, 0) → $seq
      final long size = input.size();
      if(p < 1 || size > 0 && p > size) return input;
      // skip first item: remove($seq, 1) → tail($seq)
      if(p == 1) return cc.function(Function.TAIL, info, input);
      // skip last item: remove($seq, count($seq)) → trunk($seq)
      if(p == size) return cc.function(Function.TRUNK, info, input);
      // decrement result size
      if(size != -1) sz = size - 1;
    }

    exprType.assign(st.union(Occ.ZERO), sz).data(input);
    return this;
  }

  @Override
  public Expr simplifyFor(final Simplify mode, final CompileContext cc) throws QueryException {
    // exists(remove($seq, 2)) → exists($seq) (the first item is retained)
    final Expr expr = mode == Simplify.EXISTENCE && arg(1) instanceof final Itr itr &&
      itr.itr() != 1 ? arg(0) : this;
    return cc.simplify(this, expr, mode);
  }

  @Override
  public boolean ddo() {
    return arg(0).ddo();
  }
}
