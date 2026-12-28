package org.basex.query.expr;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.basex.query.parse.Keyword.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.value.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Cast expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Cast extends Convert {
  /**
   * Function constructor.
   * @param info input info (can be {@code null})
   * @param expr expression
   * @param seqType target sequence type
   */
  public Cast(final InputInfo info, final Expr expr, final SeqType seqType) {
    super(info, expr, seqType, Types.ITEM_ZM);
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    super.optimize(cc);
    // zero-or-one(E) cast as xs:string? → E cast as xs:string?
    if((ZERO_OR_ONE.is(expr) || EXACTLY_ONE.is(expr) || ONE_OR_MORE.is(expr)) &&
        seqType.occ.instanceOf(expr.seqType().occ) && expr.arg(0).seqType().atomizesToOne()) {
      // the argument must not adopt the cardinality, which is still to be checked
      expr = cc.replaceWith(expr, expr.arg(0), false);
    }

    final SeqType st = castType();
    exprType.assign(st);

    final Boolean test = castable(st);
    if(test == Boolean.FALSE) throw typeError(expr, seqType, info);
    // xs:int(E) cast as xs:int? → xs:int(E)
    // kept if E may yield a subtype: xs:integer($byte), $string cast as (xs:string | xs:int)
    final Type ct = st.type.deref();
    if(test == Boolean.TRUE && (!ct.refinable() || ct == BasicType.NUMERIC))
      return cc.replaceWith(this, expr);

    return expr instanceof Value ? cc.preEval(this) : this;
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    return seqType.cast(expr.value(qc), true, qc, info);
  }

  @Override
  public Expr simplifyFor(final Simplify mode, final CompileContext cc) throws QueryException {
    return simplifyForCast(mode, cc);
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new Cast(info, expr.copy(cc, vm), seqType));
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final Cast cst && seqType.eq(cst.seqType) &&
        super.equals(obj);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.open().token(expr).token(CAST).token(AS).token(seqType).close();
  }
}
