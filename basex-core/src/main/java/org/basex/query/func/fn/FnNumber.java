package org.basex.query.func.fn;

import static org.basex.query.value.type.BasicType.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FnNumber extends ContextFn {
  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Item value = atomItem(contextArg(qc), qc);
    if(value.isEmpty()) return Dbl.NAN;
    // invalid input: NaN is returned
    final Item cast = (Item) Types.DOUBLE_O.cast(value, false, qc, info);
    return cast != null ? cast : Dbl.NAN;
  }

  @Override
  protected Expr opt(final CompileContext cc) throws QueryException {
    final Expr value = contextArg(cc);
    final Type type = argType(cc);

    // number(1e1) → 1e1
    // $double[number() = 1] → $double[. = 1]
    if(type == DOUBLE) return contextExpr(value, cc);

    // number(string(E)), number(xs:untypedAtomic(E)) → number(E)
    if(type != null) {
      final Expr arg = stringInput(value, cc);
      if(arg != null) return cc.function(Function.NUMBER, info, arg);
    }
    return this;
  }

  /**
   * Returns the atomic argument type.
   * @param cc compilation context
   * @return argument type or {@code null}
   */
  private Type argType(final CompileContext cc) {
    final Expr value = contextArg(cc);
    if(value != null) {
      final SeqType st = value.seqType();
      if(st.atomOcc() == Occ.EXACTLY_ONE) return st.type.atomic();
    }
    return null;
  }

  /**
   * Returns the input of a conversion to a string or untyped item.
   * @param arg argument
   * @param cc compilation context
   * @return input or {@code null}
   */
  public static Expr stringInput(final Expr arg, final CompileContext cc) {
    // string(E), xs:string(E), xs:untypedAtomic(E)
    final Type type = arg.seqType().type;
    Expr expr = null;
    if(Function.STRING.is(arg)) {
      expr = ((FnString) arg).usesContext() ? ContextValue.get(cc, arg.info()) : arg.arg(0);
    } else if(arg instanceof final Cast cast && (type == STRING || type.isUntyped())) {
      expr = cast.expr;
    } else {
      return null;
    }

    // E must yield a single string or untyped item: number(string(1.5)), xs:int(string(()))
    final SeqType st = expr.seqType();
    final Type at = st.type.atomic();
    return st.one() && at != null && (at.instanceOf(STRING) || at.isUntyped()) ? expr : null;
  }
}
