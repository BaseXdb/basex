package org.basex.query.expr;

import static java.lang.Long.*;
import static org.basex.query.QueryText.*;
import static org.basex.query.parse.Keyword.*;

import java.math.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.func.*;
import org.basex.query.util.*;
import org.basex.query.util.index.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Integer range expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CmpIR extends CmpRange {
  /** Minimum. */
  public final long min;
  /** Maximum. */
  public final long max;

  /**
   * Constructor.
   * @param expr (compiled) expression
   * @param min minimum value
   * @param max maximum value
   * @param info input info (can be {@code null})
   */
  private CmpIR(final Expr expr, final long min, final long max, final InputInfo info) {
    super(expr, info);
    this.min = min;
    this.max = max;
  }

  /**
   * Tries to convert the specified expression into a range expression.
   * @param cc compilation context
   * @param info input info (can be {@code null})
   * @param expr expression to be compared
   * @param min minimum position
   * @param max maximum position (inclusive)
   * @return expression
   * @throws QueryException query exception
   */
  public static Expr get(final CompileContext cc, final InputInfo info, final Expr expr,
      final long min, final long max) throws QueryException {
    return min > max ? Bln.FALSE : min == MIN_VALUE && max == MAX_VALUE ?
      cc.function(Function.EXISTS, info, expr) :
      new CmpIR(expr, min, max, info).optimize(cc);
  }

  /**
   * Tries to convert the specified expression into a range expression.
   * @param cc compilation context
   * @param cmp expression to be converted
   * @param eq also rewrite equality comparisons of single integers
   * @return new or original expression
   * @throws QueryException query exception
   */
  public static Expr get(final CompileContext cc, final CmpG cmp, final boolean eq)
      throws QueryException {

    // only rewrite deterministic expressions
    final Expr expr1 = cmp.exprs[0], expr2 = cmp.exprs[1];
    if(cmp.has(Flag.NDT)) return cmp;

    // only rewrite integer or equality comparisons
    // allowed: $integer > 2, $value = 10 to 20; rejected: $double  > 2
    final Type type1 = expr1.seqType().type;
    final boolean cmpEq = cmp.op == CmpOp.EQ;
    if(!(type1.instanceOf(BasicType.INTEGER) || cmpEq && type1.isUntyped())) return cmp;

    long mn, mx;
    if(expr2 instanceof final RangeSeq rs) {
      mn = rs.min();
      mx = rs.max();
    } else if(expr2 instanceof final Itr itr && (eq || !cmpEq)) {
      mn = itr.itr();
      mx = mn;
    } else {
      return cmp;
    }

    // MIN_VALUE/MAX_VALUE indicate unbounded limits: skip rewrite if they are real bounds
    if(mn == MIN_VALUE && (cmp.op == CmpOp.EQ || cmp.op == CmpOp.GE) ||
       mx == MAX_VALUE && (cmp.op == CmpOp.EQ || cmp.op == CmpOp.LE)) return cmp;
    // $i > 2 → $i >= 3, $i < 2 → $i <= 1
    switch(cmp.op) {
      case GE -> mx = MAX_VALUE;
      case GT -> {
        if(mn == MAX_VALUE) return cmp;
        mn++;
        mx = MAX_VALUE;
      }
      case LE -> mn = MIN_VALUE;
      case LT -> {
        if(mx == MIN_VALUE) return cmp;
        mn = MIN_VALUE;
        mx--;
      }
      case EQ -> { }
      default -> { return cmp; }
    }
    return get(cc, cmp.info, expr1, mn, mx);
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    expr = expr.simplifyFor(Simplify.DATA, cc);

    single = expr.seqType().zeroOrOneUnwrapped();

    // position() = 1 to 2 → pos: 1, 2
    if(Function.POSITION.is(expr)) return cc.replaceWith(this, IntPos.get(min, max, info));

    return expr instanceof Value ? cc.preEval(this) : this;
  }

  @Override
  boolean inRange(final Item item) throws QueryException {
    // untyped values are cast to integers or decimals (or doubles, if this fails)
    final ANum num = ANum.decimal(item, info);
    if(num instanceof final Itr itr) {
      final long value = itr.itr();
      return value >= min && value <= max;
    }
    // other numbers: exact comparison
    final BigDecimal value = num.integer();
    if(value == null) return false;
    // values beyond the integer range: only included if bound is unbounded
    if(value.compareTo(Dec.BD_MAXLONG) > 0) return max == MAX_VALUE;
    if(value.compareTo(Dec.BD_MINLONG) < 0) return min == MIN_VALUE;
    final long l = value.longValue();
    return l >= min && l <= max;
  }

  @Override
  boolean inRange(final RangeSeq seq) {
    return seq.max() >= min && seq.min() <= max;
  }

  @Override
  Expr merge(final Expr ex, final boolean or, final CompileContext cc) throws QueryException {

    Long newMin = null, newMax = null;
    if(ex instanceof final CmpIR cmp) {
      newMin = cmp.min;
      newMax = cmp.max;
    } else if(ex instanceof final CmpG cmp && cmp.op == CmpOp.EQ &&
        ex.arg(1) instanceof final Itr itr) {
      newMin = itr.itr();
      newMax = newMin;
    }
    if(newMin == null || or && (max < newMin || min > newMax)) return null;

    // determine common minimum and maximum value
    // $i >= 1 and $i <= 5 → $i = 1 to 5, $i = 1 to 3 or $i = 2 to 5 → $i = 1 to 5
    newMin = or ? Math.min(min, newMin) : Math.max(min, newMin);
    newMax = or ? Math.max(max, newMax) : Math.min(max, newMax);
    return get(cc, info, expr, newMin, newMax);
  }

  @Override
  public boolean indexAccessible(final IndexInfo ii) throws QueryException {
    return ii.type(expr, null) != null && ii.create(min, max, info);
  }

  @Override
  Expr with(final Expr operand, final CompileContext cc) throws QueryException {
    return get(cc, info, operand, min, max);
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    final CmpIR cmp = new CmpIR(expr.copy(cc, vm), min, max, info);
    cmp.single = single;
    return copyType(cmp);
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final CmpIR cmp && min == cmp.min && max == cmp.max &&
        super.equals(obj);
  }

  @Override
  public String description() {
    return "integer range comparison";
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this, MIN, min, MAX, max, SINGLE, single), expr);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.open().token(expr);
    if(min == max) {
      qs.token("=").token(min);
    } else if(min != MIN_VALUE && max != MAX_VALUE) {
      qs.token("=").token(min).token(TO).token(max);
    } else if(min != MIN_VALUE) {
      qs.token(">=").token(min);
    } else {
      qs.token("<=").token(max);
    }
    qs.close();
  }
}
