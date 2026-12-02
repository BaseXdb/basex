package org.basex.query.func.fn;

import static org.basex.query.func.Function.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.iter.*;
import org.basex.query.util.collation.*;
import org.basex.query.util.hash.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FnAllDifferent extends StandardFunc {
  @Override
  public Bln value(final QueryContext qc) throws QueryException {
    return Bln.get(ebv(qc));
  }

  @Override
  protected boolean ebv(final QueryContext qc) throws QueryException {
    final Iter values = arg(0).atomIter(qc, info);
    final Collation collation = toCollation(arg(1), qc);

    final ItemSet set = ItemSet.get(collation, info);
    for(Item item; (item = qc.next(values)) != null;) {
      if(!set.add(item)) return false;
    }
    return true;
  }

  @Override
  protected Expr opt(final CompileContext cc) throws QueryException {
    final Expr values = arg(0);
    if(validCollation(1, cc)) {
      final SeqType st = values.seqType();
      final BasicType type = st.type.atomic();
      // all-different(()) → true(), all-different($string) → true()
      if(st.zero() || st.atomOcc().max <= 1 && type != null)
        return cc.voidAndReturn(values, Bln.TRUE, info);
      // all-different(1 to 10) → true()
      if(values instanceof RangeSeq) return Bln.TRUE;
    }
    // all-different(reverse($data)) → all-different($data)
    final Expr reordered = reordered(values);
    if(reordered != null) {
      final Expr[] args = exprs.clone();
      args[0] = reordered;
      return cc.function(ALL_DIFFERENT, info, args);
    }
    return this;
  }
}
