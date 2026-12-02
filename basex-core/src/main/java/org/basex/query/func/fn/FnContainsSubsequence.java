package org.basex.query.func.fn;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class FnContainsSubsequence extends StandardFunc {
  @Override
  public final Bln value(final QueryContext qc) throws QueryException {
    return Bln.get(ebv(qc));
  }

  @Override
  protected final boolean ebv(final QueryContext qc) throws QueryException {
    final Value subsequence = arg(1).value(qc);
    final Value input = input(subsequence.size(), qc);
    final FItem compare = toFunctionOrNull(arg(2), 2, qc);

    final QueryBiFunction<Item, Item, Boolean> cmp;
    if(compare != null) {
      // the invoked function checks for interruptions
      final HofArgs args = new HofArgs(2);
      cmp = (item1, item2) -> test(compare, args.set(0, item1).set(1, item2), qc);
    } else {
      // the comparison of single items must be interruptible (quadratic worst case)
      final DeepEqual deep = new DeepEqual(info, defaultCollation(), qc);
      cmp = (item1, item2) -> {
        qc.checkStop();
        return deep.equal(item1, item2);
      };
    }
    return match(input, subsequence, cmp);
  }

  /**
   * Returns the input sequence.
   * @param size size of the subsequence
   * @param qc query context
   * @return input
   * @throws QueryException query exception
   */
  Value input(@SuppressWarnings("unused") final long size, final QueryContext qc)
      throws QueryException {
    return arg(0).value(qc);
  }

  /**
   * Checks if the input matches the subsequence.
   * @param input input sequence
   * @param subsequence subsequence
   * @param cmp comparison function
   * @return result of comparison
   * @throws QueryException query exception
   */
  boolean match(final Value input, final Value subsequence,
      final QueryBiFunction<Item, Item, Boolean> cmp) throws QueryException {

    final long ps = input.size() - subsequence.size();
    for(long p = 0; p <= ps; p++) {
      if(matchAt(input, subsequence, p, cmp)) return true;
    }
    return false;
  }

  /**
   * Checks if the input matches the subsequence at the specified position.
   * @param input input sequence
   * @param subsequence subsequence
   * @param pos start position in the input
   * @param cmp comparison function
   * @return result of check
   * @throws QueryException query exception
   */
  static boolean matchAt(final Value input, final Value subsequence, final long pos,
      final QueryBiFunction<Item, Item, Boolean> cmp) throws QueryException {
    final long ss = subsequence.size();
    if(pos < 0 || pos + ss > input.size()) return false;
    for(long s = 0; s < ss; s++) {
      if(!cmp.apply(input.itemAt(pos + s), subsequence.itemAt(s))) return false;
    }
    return true;
  }

  @Override
  protected final Expr opt(final CompileContext cc) throws QueryException {
    final Expr input = arg(0), subsequence = arg(1);
    final SeqType ist = input.seqType(), sst = subsequence.seqType();
    final long is = input.size(), ss = subsequence.size();
    // contains-subsequence($seq, ()) → true(), contains-subsequence($seq, $seq) → true()
    // contains-subsequence((), $seq) → false(), contains-subsequence($seq1, $seq2) → false()
    final Bln result = sst.zero() ||
      !defined(2) && !input.has(Flag.NDT) && input.equals(subsequence) ? Bln.TRUE :
      ist.zero() && sst.oneOrMore() || is != -1 && ss != -1 && is < ss ? Bln.FALSE : null;
    if(result != null) {
      return cc.voidAndReturn(List.get(cc, info, input, subsequence), result, info);
    }

    if(defined(2)) {
      arg(2, arg -> arg.refineFunc(cc, ist.with(Occ.EXACTLY_ONE), sst.with(Occ.EXACTLY_ONE)));
    }
    return this;
  }
}
