package org.basex.query.expr;

import static org.basex.query.func.Function.*;

import java.util.*;

import org.basex.query.*;
import org.basex.query.parse.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Optimizes expressions with the operand types that are guaranteed by the result of a condition.
 * The operands (variable or context references) are temporarily replaced with references to
 * variables with narrowed types; afterwards, the original operands are reinserted, so that no
 * narrowed type can leave the guarded expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Narrowing {
  /** Guaranteed facts. */
  private final ArrayList<Fact> facts = new ArrayList<>();

  /**
   * Operand with a guaranteed type or value.
   * @param op operand (variable or context reference)
   * @param type guaranteed type (can be {@code null})
   * @param value guaranteed value (can be {@code null})
   */
  private record Fact(Expr op, SeqType type, Value value) { }

  /**
   * Constructor.
   */
  public Narrowing() { }

  /**
   * Constructor.
   * @param cond condition
   * @param result result of the condition
   */
  public Narrowing(final Expr cond, final boolean result) {
    add(cond, result);
  }

  /**
   * Constructor.
   * @param op operand
   * @param type guaranteed type (can be {@code null})
   */
  public Narrowing(final Expr op, final SeqType type) {
    add(op, type, null);
  }

  /**
   * Adds the facts that are guaranteed by the specified result of a condition.
   * @param cond condition
   * @param result result of the condition
   */
  public void add(final Expr cond, final boolean result) {
    if(NOT.is(cond)) {
      // not(A): facts of the inverted result
      add(cond.arg(0), !result);
    } else if(result ? cond instanceof And : cond instanceof Or) {
      // A and B, not(A or B): facts of all operands
      for(final Expr arg : cond.args()) add(arg, result);
    } else if(cond instanceof final Instance inst) {
      // $x instance of T
      if(result) add(inst.expr, inst.seqType.matched(), null);
    } else if(EXISTS.is(cond)) {
      // exists($x), not(exists(($x, $y)))
      final Expr arg = cond.arg(0);
      if(!result && arg instanceof List) {
        for(final Expr ex : arg.args()) exists(ex, false);
      } else {
        exists(arg, result);
      }
    } else if(cond instanceof Cmp || cond instanceof CmpRange) {
      // successful comparisons: $x = 1, $x > 0, $a is $b
      if(result) {
        for(final Expr arg : cond.args()) exists(arg, true);
      }
    } else if(cond.seqType().eq(Types.BOOLEAN_O)) {
      // boolean operand: if($b)
      add(cond, null, Bln.get(result));
    } else if(result || cond.seqType().type instanceof NodeType) {
      // effective boolean value: if($x), if($nodes)
      exists(cond, result);
    }
  }

  /**
   * Optimizes an expression with the guaranteed operand types.
   * @param expr expression
   * @param info input info (can be {@code null})
   * @param cc compilation context
   * @return optimized or original expression
   */
  public Expr apply(final Expr expr, final InputInfo info, final CompileContext cc) {
    // skip nested narrowings: their results would be widened again
    if(cc.narrowed() != -1) return expr;

    // skip operands that are not referenced, and types that are not narrower
    final ArrayList<Fact> list = new ArrayList<>(facts.size());
    for(final Fact fact : facts) {
      final Expr op = fact.op();
      final SeqType st = fact.type();
      if(expr.count(var(op)) != VarUsage.NEVER && (st == null || !op.seqType().instanceOf(st))) {
        list.add(fact);
      }
    }
    if(list.isEmpty()) return expr;

    final Expr result;
    try {
      result = cc.narrow(() -> narrow(expr, list, info, cc));
    } catch(final QueryException ex) {
      // errors raised for the copy are left to the evaluation of the original expression
      Util.debug(ex);
      return expr;
    }
    if(result != expr) {
      for(final Fact fact : list) {
        final SeqType st = fact.type();
        cc.info(expr.info(), QueryText.OPTNARROW_X_X, fact.op(), st != null ? st : fact.value());
      }
    }
    return result;
  }

  /**
   * Adds an operand that is non-empty or empty.
   * @param op operand
   * @param exists operand is non-empty
   */
  private void exists(final Expr op, final boolean exists) {
    final SeqType st = op.seqType();
    final Occ occ = st.occ.intersect(exists ? Occ.ONE_OR_MORE : Occ.ZERO);
    if(occ == Occ.ZERO) add(op, null, Empty.VALUE);
    else if(occ != null) add(op, st.with(occ), null);
  }

  /**
   * Adds an operand with a guaranteed type or value.
   * @param op operand
   * @param type guaranteed type (can be {@code null})
   * @param value guaranteed value (can be {@code null})
   */
  private void add(final Expr op, final SeqType type, final Value value) {
    if(!(op instanceof VarRef || op instanceof ContextValue)) return;

    // intersect with the operand type and existing facts: $x instance of xs:integer and exists($x)
    SeqType st = type != null ? op.seqType().intersect(type) : null;
    final int fs = facts.size();
    int f = 0;
    while(f < fs && !facts.get(f).op().equals(op)) f++;
    if(f < fs) {
      final Fact fact = facts.get(f);
      if(fact.value() != null && value == null) return;
      if(st != null && fact.type() != null) st = st.intersect(fact.type());
    }
    if(st == null && value == null) return;
    final Fact fact = new Fact(op, value != null ? null : st, value);
    if(f < fs) facts.set(f, fact);
    else facts.add(fact);
  }

  /**
   * Narrows and widens a copy of an expression.
   * @param expr expression
   * @param list applicable facts
   * @param info input info (can be {@code null})
   * @param cc compilation context
   * @return optimized or original expression
   * @throws QueryException query exception
   */
  private static Expr narrow(final Expr expr, final ArrayList<Fact> list, final InputInfo info,
      final CompileContext cc) throws QueryException {
    // narrow: replace operands with values or with variables with the narrowed types
    final ArrayList<InlineContext> widen = new ArrayList<>();
    Expr ex = expr.copy(cc, new IntObjectMap<>());
    for(final Fact fact : list) {
      final Expr op = fact.op();
      final Var var = var(op);
      Expr repl = fact.value();
      if(repl == null) {
        // register variable in the scope: references are compared by their slots
        final Var nv = cc.var(var != null ? var.name : new QNm(Keyword.CONTEXT.string), null, info);
        nv.refineType(fact.type(), cc);
        repl = new VarRef(info, nv);
        widen.add(new InlineContext(nv, op, cc));
      }
      ex = inline(new InlineContext(var, repl, cc), ex);
      if(ex == null) return expr;
    }
    // skip the result if no values were inserted and nothing was optimized
    if(widen.size() == list.size() && cc.narrowed() == 0) return expr;

    // widen: replace temporary variables with the original operands
    for(final InlineContext ic : widen) {
      ex = inline(ic, ex);
      if(ex == null) return expr;
    }
    return ex;
  }

  /**
   * Inlines an expression.
   * @param ic inline context
   * @param expr target expression
   * @return resulting expression (can be {@code null})
   * @throws QueryException query exception
   */
  private static Expr inline(final InlineContext ic, final Expr expr) throws QueryException {
    return ic.inlineable(expr) ? ic.inline(expr) : null;
  }

  /**
   * Returns the variable of an operand.
   * @param op operand
   * @return variable (can be {@code null})
   */
  private static Var var(final Expr op) {
    return op instanceof final VarRef ref ? ref.var : null;
  }
}
