package org.basex.query.expr;

import static org.basex.query.QueryText.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.func.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Arithmetic expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Arith extends Arr {
  /** Calculation operator. */
  public final Calc calc;
  /** Optimized calculation (can be {@code null}). */
  private CalcOpt calcOpt;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param expr1 first expression
   * @param expr2 second expression
   * @param calc calculation operator
   */
  public Arith(final InputInfo info, final Expr expr1, final Expr expr2, final Calc calc) {
    super(info, Types.ANY_ATOMIC_TYPE_ZO, expr1, expr2);
    this.calc = calc;
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    exprs = simplifyAll(Simplify.numeric(sc()), cc);
    if(values(false, cc)) return cc.preEval(this);

    // move values to second position: 1 + position() → position() + 1
    final Expr first = exprs[0];
    if((calc == Calc.ADD || calc == Calc.MULTIPLY) && first instanceof Value &&
        first.seqType().type.isNumberOrUntyped() && !(exprs[1] instanceof Value)) {
      final String old = cc.string(this);
      exprs[0] = exprs[1];
      exprs[1] = first;
      cc.info(info, OPTSWAP_X_X, old, this);
    }

    final Expr expr1 = exprs[0], expr2 = exprs[1];
    final SeqType st1 = expr1.seqType(), st2 = expr2.seqType();
    final Type type1 = st1.atomType(), type2 = st2.atomType();
    final boolean numbers = type1.isNumberOrUntyped() && type2.isNumberOrUntyped();

    final BasicType preferred = sc().numericType();
    final Type type = calc.type(type1, type2, preferred);
    final Occ occ1 = st1.atomOcc(), occ2 = st2.atomOcc();
    final boolean oneOrMore = occ1.min >= 1 && occ2.min >= 1;
    exprType.assign(type, oneOrMore ? Occ.EXACTLY_ONE : Occ.ZERO_OR_ONE);

    final Expr expr = cc.replaceWith(this, () -> {
      final Expr empty = emptyExpr();
      if(empty != this) return empty;
      // 0 - $x → -$x; ignore floating numbers (0 - 0e0 → 0e0)
      if(expr1 == Itr.ZERO && calc == Calc.SUBTRACT && type2.instanceOf(BasicType.DECIMAL)) {
        return new Unary(info, expr2, true).optimize(cc);
      }
      // count($n/@*) + count($n/*) → count(($n/@*, $n/*))
      if(Function.COUNT.is(expr1) && calc == Calc.ADD && Function.COUNT.is(expr2)) {
        return cc.function(Function.COUNT, info, List.get(cc, info, expr1.arg(0), expr2.arg(0)));
      }
      // sum(E) div count(E) → avg(E), if E is non-empty and atomizes to as many items
      if(Function.SUM.is(expr1) && expr1.args().length == 1 &&
          calc == Calc.DIVIDE && Function.COUNT.is(expr2) && expr1.arg(0).equals(expr2.arg(0)) &&
          expr2.arg(0).seqType().oneOrMore() && !expr2.arg(0).seqType().mayBeWrapped() &&
          !has(Flag.NDT)) {
        return cc.function(Function.AVG, info, expr1.arg(0));
      }
      // nondeterministic operands must not be dropped, in order to preserve side effects
      if(!numbers || occ1 != Occ.EXACTLY_ONE || occ2 != Occ.EXACTLY_ONE || has(Flag.NDT))
        return this;

      // ($x + 1) + ($y - 1) → $x + $y
      Expr ex = Linear.normalize(this, cc);
      // number($a) + 0 → number($a)
      if(ex == null) ex = calc.optimize(expr1, expr2, preferred, info, cc);
      if(ex != null) return ex;

      if(expr1 instanceof final Arith arth1 && arth1.calc == Calc.MULTIPLY &&
          type1.instanceOf(BasicType.DECIMAL) && type2.instanceOf(BasicType.DECIMAL)) {
        // exact arithmetic only: no floating-point numbers
        final Expr arg1 = arth1.arg(0), arg2 = arth1.arg(1);
        if(calc == Calc.MULTIPLY && arg2 instanceof ANum && expr2 instanceof ANum &&
            !(arg2 instanceof final Itr i1 && expr2 instanceof final Itr i2 &&
            Util.multiply(i1.itr(), i2.itr()) == Long.MIN_VALUE)) {
          // E * 3 * 2 → E * (3 * 2), unless the integer product overflows
          return new Arith(info, arg1, new Arith(info, arg2, expr2, calc).optimize(cc),
              calc).optimize(cc);
        }
        if(calc == Calc.DIVIDE && expr2 instanceof final ANum num && num.dbl() != 0) {
          // NUMBER * E div NUMBER → E
          final Expr arg = arg2.equals(expr2) ? arg1 : arg1.equals(expr2) ? arg2 : null;
          final Expr cast = arg != null ? Calc.cast(arg, type, BasicType.DECIMAL, info, cc) : null;
          if(cast != null) return cast;
        }
      } else if(calc.oneOf(Calc.ADD, Calc.SUBTRACT) && expr2 instanceof final ANum num &&
          num.dbl() < 0 && !(num instanceof final Itr itr && itr.itr() == Long.MIN_VALUE)) {
        // E + -1 → E - 1
        // E - -1 → E + 1
        final Expr inv2 = new Unary(info, num, true).optimize(cc);
        return new Arith(info, expr1, inv2, calc.invert()).optimize(cc);
      }
      return this;
    });

    if(expr == this) calcOpt = CalcOpt.get(st1, st2, calc, preferred);
    return expr;
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    // optimized calculation: operands are numbers or untyped, no atomization required
    final boolean opt = calcOpt != null;
    final Item item1 = opt ? exprs[0].item(qc, info) : exprs[0].atomItem(qc, info);
    if(item1 == Empty.VALUE) return Empty.VALUE;
    final Item item2 = opt ? exprs[1].item(qc, info) : exprs[1].atomItem(qc, info);
    if(item2 == Empty.VALUE) return Empty.VALUE;
    return opt ? calcOpt.eval(item1, item2, info) :
      calc.eval(item1, item2, sc().numericType(), info);
  }

  @Override
  public Expr simplifyFor(final Simplify mode, final CompileContext cc) throws QueryException {
    Expr expr = this;
    if(mode == Simplify.PREDICATE && Function.LAST.is(exprs[0]) &&
        exprs[1] instanceof final ANum num) {
      // E[last() + 1] → E[false()]
      final double d = num.dbl();
      if(calc == Calc.ADD && d > 0 || calc == Calc.SUBTRACT && d < 0 ||
        calc == Calc.MULTIPLY && d > 1 || calc == Calc.DIVIDE && d < 1 && d != 0) {
        expr = Bln.FALSE;
      }
    }
    return cc.simplify(this, expr, mode);
  }

  @Override
  public Expr unfold(final Unfolding uf, final CompileContext cc) throws QueryException {
    return calc == Calc.ADD ? uf.step(this, Unfolding.Op.ADD, cc) :
      calc == Calc.MULTIPLY ? uf.step(this, Unfolding.Op.MULTIPLY, cc) : uf.base(this, cc);
  }

  @Override
  public Arith copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    final Arith arith = new Arith(info, exprs[0].copy(cc, vm), exprs[1].copy(cc, vm), calc);
    arith.calcOpt = calcOpt;
    return copyType(arith);
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final Arith arth && calc == arth.calc && super.equals(obj);
  }

  @Override
  public String description() {
    return '\'' + calc.name + "' calculation";
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this, OP, calc.name), exprs);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.operands(exprs, ' ' + calc.name + ' ');
  }
}
