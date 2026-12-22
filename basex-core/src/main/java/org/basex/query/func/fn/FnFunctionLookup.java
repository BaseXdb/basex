package org.basex.query.func.fn;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FnFunctionLookup extends StandardFunc {
  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Expr expr = lookup(qc);
    return expr != null ? expr.item(qc, info) : Empty.VALUE;
  }

  @Override
  protected Expr opt(final CompileContext cc) throws QueryException {
    // templates: functions are looked up by each query
    cc.qc.checkGeneric();
    if(values(false, cc)) {
      // compile the referenced function, discard a lookup that yields no result
      // function-lookup(#fn:true, 0) → fn:true#0
      final Expr expr = lookup(cc.qc);
      return expr == null ? cc.emptySeq(this) : cc.dynamic ? expr : expr.compile(cc);
    }
    // function is unknown: make sure that all functions are compiled
    if(!cc.dynamic) cc.qc.funcs.compileAll(cc);
    return this;
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    // locked resources cannot be detected statically
    return visitor.unknownLocks() && visitor.lookup() && super.accept(visitor);
  }

  /**
   * Returns the requested function item.
   * @param qc query context
   * @return literal or {@code null}
   * @throws QueryException query exception
   */
  private Expr lookup(final QueryContext qc) throws QueryException {
    final QNm name = toQNm(toAtomItem(arg(0), qc), arg(0));
    final long arity = toLong(arg(1), qc);
    if(arity >= 0 && arity <= Integer.MAX_VALUE) {
      try {
        return Functions.item(name, (int) arity, true, info, qc);
      } catch(final QueryException ignore) {
        // function is not available
      }
    }
    return null;
  }
}
