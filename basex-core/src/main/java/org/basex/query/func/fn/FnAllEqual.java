package org.basex.query.func.fn;

import static org.basex.query.func.Function.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.util.collation.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FnAllEqual extends StandardFunc {
  @Override
  public Bln value(final QueryContext qc) throws QueryException {
    return Bln.get(ebv(qc));
  }

  @Override
  protected boolean ebv(final QueryContext qc) throws QueryException {
    final Iter values = arg(0).atomIter(qc, info);
    final Collation collation = toCollation(arg(1), qc);

    final DeepEqual deep = new DeepEqual(info, collation, qc);
    final Item first = values.next();
    if(first != null) {
      for(Item item; (item = qc.next(values)) != null;) {
        if(!deep.equal(item, first)) return false;
      }
    }
    return true;
  }

  @Override
  protected Expr opt(final CompileContext cc) throws QueryException {
    final Expr values = arg(0);
    if(validCollation(1, cc)) {
      final SeqType st = values.seqType();
      final BasicType type = st.type.atomic();
      // all-equal(()) → true(), all-equal($string) → true()
      if(st.zero() || st.atomOcc().max <= 1 && type != null)
        return cc.voidAndReturn(values, Bln.TRUE, info);
      // all-equal(1 to 10) → false()
      if(values instanceof RangeSeq) return Bln.FALSE;
    }
    // all-equal(reverse($data)) → all-equal($data)
    Expr input = reordered(values);
    // all-equal(replicate($data, 2)) → all-equal($data)
    if(input == null && REPLICATE.is(values) && values.arg(1) instanceof Itr &&
        ((FnReplicate) values).singleEval(false)) input = values.arg(0);
    if(input != null) {
      final Expr[] args = exprs.clone();
      args[0] = input;
      return cc.function(ALL_EQUAL, info, args);
    }
    return this;
  }
}
