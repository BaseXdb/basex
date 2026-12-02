package org.basex.query.func.fn;

import static org.basex.query.func.Function.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.value.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FnSort extends FnSortBy {
  @Override
  protected Expr opt(final CompileContext cc) throws QueryException {
    // optimize sort on sequences
    final Expr input = arg(0);
    final SeqType st = input.seqType();
    final boolean coll = validCollation(1, cc);
    if(st.zero() && coll) return input;

    if(defined(2)) {
      arg(2, arg -> arg.refineFunc(cc, st.with(Occ.EXACTLY_ONE)));
    } else if(coll && st.zeroOrOne() && st.type.atomic() != null) {
      // sort($sortable) → $sortable  (at most one sortable item)
      return input;
    } else if(coll && REPLICATE.is(input) && ((FnReplicate) input).singleEval(false)) {
      // sort(replicate(10, 5)) → replicate(10, 5)
      final SeqType rst = input.arg(0).seqType();
      if(rst.zeroOrOne() && rst.type.atomic() != null) return input;
    } else if(!defined(1)) {
      if(input instanceof final Value value) {
        final Value quick = quickValue(value);
        if(quick != null) return quick;
      } else if(SORT.is(input) && input.args().length == 1) {
        // sort(sort(E)) → sort(E)
        return cc.function(SORT, info, input.arg(0));
      } else if(_DB_NODE_PRE.is(input) && input.arg(0).ddo()) {
        // sort(db:node-pre(db:text(...))) → db:node-pre(db:text(...))
        return input;
      }
    }
    return adoptType(input);
  }

  @Override
  Value quickValue(final Value input) {
    if(exprs.length == 1) {
      // range values
      if(input instanceof final RangeSeq rs) return rs.ascending() ? rs : rs.reverse(null);
      // native values
      if(input instanceof final NativeSeq ns && defaultCollation() == null) return ns.sort();
      // sortable single or singleton values
      final SeqType st = input.seqType();
      if(st.type.atomic() != null && (st.one() || input instanceof final SingletonSeq ss &&
          ss.singleItem())) return input;
    }
    return null;
  }

  @Override
  public Expr extreme(final boolean first, final CompileContext cc) throws QueryException {
    return lowestOrHighest(first, args(), cc);
  }

  @Override
  protected Keys keys(final QueryContext qc) throws QueryException {
    return sortKeys(qc);
  }
}
