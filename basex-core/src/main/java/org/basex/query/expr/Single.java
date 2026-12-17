package org.basex.query.expr;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;

/**
 * Abstract single expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class Single extends ParseExpr {
  /** Expression (can be {@code null}). */
  public Expr expr;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param expr expression (can be {@code null})
   * @param seqType sequence type
   */
  protected Single(final InputInfo info, final Expr expr, final SeqType seqType) {
    super(info, seqType);
    this.expr = expr;
  }

  @Override
  public void checkUp() throws QueryException {
    checkNoUp(expr);
  }

  @Override
  public Expr compile(final CompileContext cc) throws QueryException {
    expr = expr.compile(cc);
    return optimize(cc);
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    return expr instanceof Value ? cc.preEval(this) : this;
  }

  @Override
  public boolean has(final Flag... flags) {
    return expr.has(flags);
  }

  @Override
  public boolean inlineable(final InlineContext ic) {
    return expr.inlineable(ic);
  }

  @Override
  public VarUsage count(final Var var) {
    return expr.count(var);
  }

  @Override
  public Expr inline(final InlineContext ic) throws QueryException {
    final Expr inlined = expr.inline(ic);
    if(inlined == null) return null;
    expr = inlined;
    return optimize(ic.cc);
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    return expr.accept(visitor);
  }

  @Override
  public Expr[] args() {
    return new Expr[] { expr };
  }

  @Override
  public Expr arg(final int a) {
    return a < 1 ? expr : Empty.UNDEFINED;
  }

  @Override
  public int exprSize() {
    return expr.exprSize() + 1;
  }

  /**
   * Simplify casts.
   * @param mode mode of simplification
   * @param cc compilation context
   * @return simplified expression
   * @throws QueryException query exception
   */
  final Expr simplifyForCast(final Simplify mode, final CompileContext cc) throws QueryException {
    Expr ex = this;
    final SeqType est = expr.seqType(), dst = seqType();
    if(est.occ.instanceOf(dst.occ) && est.atomizesToOne()) {
      final Type et = est.type, dt = dst.type;
      if(mode.stringifying() && et.isStringOrUntyped() && (dt == BasicType.STRING ||
           // ($string coerce as xs:untypedAtomic) must raise an error
           dt == BasicType.UNTYPED_ATOMIC && et.isUntyped()) ||
         mode == Simplify.NUMBER && (et.isUntyped() && dt == BasicType.DOUBLE ||
           et.instanceOf(BasicType.INT) && et.instanceOf(dt)) ||
         // data(xs:string($token)) must remove the subtype
         mode == Simplify.DATA && et.atomic() == dt && !dt.refinable()) {
        // string(xs:string($s)) → string($s)
        ex = expr;
      }
    }
    return cc.simplify(this, ex, mode);
  }

  /**
   * {@inheritDoc}
   * Must be overridden by implementing class.
   */
  @Override
  public boolean equals(final Object obj) {
    return obj instanceof final Single sngl && sc() == sngl.sc() && expr.equals(sngl.expr);
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this), expr);
  }
}
