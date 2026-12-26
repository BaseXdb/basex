package org.basex.query.expr;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;

import java.util.*;
import java.util.function.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.util.index.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Value comparison.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CmpV extends Cmp {
  /** Comparator. */
  private CmpOp op;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param expr1 first expression
   * @param expr2 second expression
   * @param op operator
   */
  public CmpV(final InputInfo info, final Expr expr1, final Expr expr2, final CmpOp op) {
    super(info, expr1, expr2, Types.BOOLEAN_ZO);
    this.op = op;
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    exprs = simplifyAll(Simplify.STRING, cc);
    if(values(false, cc)) return cc.preEval(this);

    // 'a' eq $x → $x eq 'a'
    if(swap()) {
      final String old = cc.string(this);
      Collections.reverse(Arrays.asList(exprs));
      op = op.swap();
      cc.info(info, OPTSWAP_X_X, old, this);
    }

    final Expr expr = cc.replaceWith(this, () -> {
      Expr ex = emptyExpr();
      // count(E) eq 1 → count(E) = 1
      if(ex == this) ex = toGeneral(cc, true);
      return ex == this ? opt(cc) : ex;
    });
    if(expr == this) {
      // restrict type
      final SeqType st1 = exprs[0].seqType(), st2 = exprs[1].seqType();
      if(st1.atomOcc().min >= 1 && st2.atomOcc().min >= 1) {
        exprType.assign(Occ.EXACTLY_ONE);
      }
    }
    return expr;
  }

  @Override
  public Expr simplifyFor(final Simplify mode, final CompileContext cc) throws QueryException {
    // E[@x eq 'x'] → E[@x = 'x']  (enables further optimizations)
    return cc.simplify(this, () -> mode.conditional() ? toGeneral(cc, false) : this, mode);
  }

  @Override
  public boolean indexAccessible(final IndexInfo ii) {
    // comparisons with single items have already been rewritten to general comparisons
    return op == CmpOp.EQ && ii.type(exprs[0], null) != null && ii.reject(IDXVALUECMP);
  }

  /**
   * Tries to rewrite this expression to a general comparison.
   * @param cc compilation context
   * @param single operands must yield single values
   * @return general comparison or original expression
   * @throws QueryException query exception
   */
  private Expr toGeneral(final CompileContext cc, final boolean single) throws QueryException {
    final Expr expr1 = exprs[0], expr2 = exprs[1];
    final SeqType st1 = expr1.seqType(), st2 = expr2.seqType();
    final Occ occ = single ? Occ.EXACTLY_ONE : Occ.ZERO_OR_ONE;
    final Predicate<SeqType> p = st -> st.atomOcc().instanceOf(occ);
    if(!p.test(st1) || !p.test(st2)) return this;
    // untyped values are cast to strings, or to the type of the other operand: @x eq 1
    final Type t1 = st1.atomType(), t2 = st2.atomType();
    if(!(t1.isStringOrUntyped() && t2.isStringOrUntyped()) &&
        (t1.mayBeUntyped() || t2.mayBeUntyped())) return this;
    return new CmpG(info, expr1, expr2, op).optimize(cc);
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Item item1 = exprs[0].atomItem(qc, info);
    if(item1 == Empty.VALUE) return Empty.VALUE;
    final Item item2 = exprs[1].atomItem(qc, info);
    if(item2 == Empty.VALUE) return Empty.VALUE;
    return Bln.get(eval(item1, item2, qc));
  }

  @Override
  protected boolean ebv(final QueryContext qc) throws QueryException {
    final Item item1 = exprs[0].atomItem(qc, info);
    if(item1 == Empty.VALUE) return false;
    final Item item2 = exprs[1].atomItem(qc, info);
    if(item2 == Empty.VALUE) return false;
    return eval(item1, item2, qc);
  }

  /**
   * Evaluates the comparison.
   * @param item1 first item
   * @param item2 second item
   * @param qc query context
   * @return result of check
   * @throws QueryException query exception
   */
  private boolean eval(final Item item1, final Item item2, final QueryContext qc)
      throws QueryException {
    if(item1.comparable(item2)) {
      return op.eval(item1.compare(item2, defaultCollation(), false, qc, info));
    }
    throw compareError(item1, item2, info);
  }

  @Override
  public Expr invert() {
    return invertible() ? new CmpV(info, exprs[0], exprs[1], op.invert()) : null;
  }

  @Override
  public CmpOp cmpOp() {
    return op;
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new CmpV(info, exprs[0].copy(cc, vm), exprs[1].copy(cc, vm), op));
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final CmpV cmp && op == cmp.op && super.equals(obj);
  }

  @Override
  String operator() {
    return op.toValueString();
  }
}
