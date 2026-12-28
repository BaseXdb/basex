package org.basex.query.expr.gflwor;

import static org.basex.query.QueryText.*;
import static org.basex.query.func.Function.*;
import static org.basex.query.parse.Keyword.*;

import java.util.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.iter.*;
import org.basex.query.parse.*;
import org.basex.query.util.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.hash.*;

/**
 * FLWOR {@code for} clause, iterating over a sequence.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class For extends ForLet {
  /** Position variable (can be {@code null}). */
  Var pos;
  /** Score variable (can be {@code null}). */
  Var score;
  /** {@code allowing empty} flag. */
  boolean empty;

  /**
   * Constructor.
   * @param var item variable
   * @param expr bound expression
   */
  public For(final Var var, final Expr expr) {
    this(var, null, null, expr, false);
  }

  /**
   * Constructor.
   * @param var item variable
   * @param pos position variable or {@code null}
   * @param score score variable or {@code null}
   * @param expr bound expression
   * @param empty {@code allowing empty} flag
   */
  public For(final Var var, final Var pos, final Var score, final Expr expr, final boolean empty) {
    super(var.info, Types.ITEM_ZO, var, expr, score != null, vars(var, pos, score));
    this.pos = pos;
    this.score = score;
    this.empty = empty;
  }

  @Override
  Eval eval(final Eval sub) {
    return new Eval() {
      /** Expression iterator. */
      private Iter iter;
      /** Current position. */
      private long p;

      @Override
      public boolean next(final QueryContext qc) throws QueryException {
        while(true) {
          // next iteration, reset iterator and counter
          Item item = null;
          if(iter != null) {
            if(scoring) {
              final boolean s = qc.ft.scoring;
              try {
                qc.ft.scoring = true;
                item = qc.next(iter);
              } finally {
                qc.ft.scoring = s;
              }
            } else {
              item = qc.next(iter);
            }
          }
          if(item != null) {
            // there's another item to serve
            ++p;
            qc.set(var, item);
            if(pos != null) qc.set(pos, Itr.get(p));
            if(score != null) qc.set(score, Dbl.get(item.score()));
            return true;
          }
          if(empty && iter != null && p == 0) {
            // expression yields no items, bind the empty sequence instead
            qc.set(var, Empty.VALUE);
            if(pos != null) qc.set(pos, Itr.get(p));
            if(score != null) qc.set(score, Dbl.ZERO);
            iter = null;
            return true;
          }
          // no more iterations from above, we're done here
          if(!sub.next(qc)) return false;

          // next iteration, reset iterator and counter
          if(scoring) {
            final boolean s = qc.ft.scoring;
            try {
              qc.ft.scoring = true;
              iter = expr.iter(qc);
            } finally {
              qc.ft.scoring = s;
            }
          } else {
            iter = expr.iter(qc);
          }
          p = 0;
        }
      }
    };
  }

  @Override
  public For optimize(final CompileContext cc) throws QueryException {
    // remove empty flag if expression is never empty; assign type to clause and variable
    final SeqType st = expr.seqType();
    if(st.oneOrMore()) empty = false;
    exprType.assign(st.with(empty ? st.zero() ? Occ.ZERO : Occ.ZERO_OR_ONE : Occ.EXACTLY_ONE));

    var.refineType(seqType(), size(), cc);
    var.expr(expr);
    if(pos != null) {
      pos.refineType(Types.INTEGER_O, 1, cc);
      pos.expr(Itr.ZERO);
    }
    if(score != null) {
      score.refineType(Types.DOUBLE_O, 1, cc);
      score.expr(Dbl.ZERO);
    }
    return this;
  }

  @Override
  public For copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new For(cc.copy(var, vm), cc.copy(pos, vm), cc.copy(score, vm),
        expr.copy(cc, vm), empty));
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    return expr.accept(visitor) && visitor.declared(var)
        && (pos == null || visitor.declared(pos))
        && (score == null || visitor.declared(score));
  }

  /**
   * Gathers all non-{@code null} variables.
   * @param var var
   * @param pos pos (can be {@code null})
   * @param scope score (can be {@code null})
   * @return non-{@code null} variables
   */
  private static Var[] vars(final Var var, final Var pos, final Var scope) {
    return pos == null ? scope == null ? new Var[] { var } : new Var[] { var, scope } :
      scope == null ? new Var[] { var, pos } : new Var[] { var, pos, scope };
  }

  /**
   * Tries to convert this for loop into a let binding.
   * @param iter iterator over the FLWOR clauses, positioned after this clause
   * @param cc compilation context
   * @return {@code true} if the clause was converted, {@code false} otherwise
   * @throws QueryException query exception
   */
  boolean asLet(final ListIterator<Clause> iter, final CompileContext cc)
      throws QueryException {

    final SeqType st = expr.seqType();
    // for $x allowing empty in head(E) → let $x := head(E)
    if(empty && st.zeroOrOne() && pos == null && score == null && var.declType == null) {
      iter.set(new Let(var, expr).optimize(cc));
      return true;
    }
    if(!st.one()) return false;
    // for $x at $p in E → let $x := E let $p := 1  (E yields a single item)
    iter.set(new Let(var, expr).optimize(cc));
    if(pos != null) {
      iter.add(new Let(pos, Itr.ONE).optimize(cc));
    }
    if(score != null) {
      iter.add(new Let(score, VarRef.get(info(), var), true).optimize(cc));
    }
    return true;
  }

  /**
   * Tries to add an expression that references the positional variable as a predicate.
   * @param cc compilation context
   * @param ex expression to add as predicate
   * @return success flag
   * @throws QueryException query exception
   */
  boolean toPosPredicate(final CompileContext cc, final Expr ex) throws QueryException {
    if(pos == null || empty || scoring || var.declType != null || !ex.uses(pos) ||
        ex.has(Flag.CTX, Flag.POS)) return false;

    // for $x at $p in E where $p > 2 → for $x in E[position() > 2]
    final Expr pred = cc.get(expr, true, () -> {
      final InlineContext icPos = new InlineContext(pos, cc.function(POSITION, info), cc);
      final InlineContext icVar = new InlineContext(var, new ContextValue(info), cc);
      if(!icPos.inlineable(ex) || !icVar.inlineable(ex)) return null;
      cc.info(ex.info(info), OPTPRED_X_X, WHERE, ex);
      return icPos.inline(icVar.inline(ex));
    });
    if(pred == null) return false;

    // numeric predicates would be evaluated as positional tests
    addPredicate(cc, pred.seqType().mayBeNumber() ? cc.function(BOOLEAN, info, pred) : pred);
    return true;
  }

  /**
   * Removes a variable reference.
   * @param cc compilation context
   * @param vr variable to be removed
   */
  void remove(final CompileContext cc, final Var vr) {
    cc.info(vr.info, OPTVAR_X, vr);
    if(vr == score) {
      score = null;
      scoring = false;
    } else {
      pos = null;
    }
    vars = vars(var, pos, score);
  }

  @Override
  public void calcSize(final long[] minMax) {
    final long size = expr.size(), factor = size > 0 ? size :
      empty || expr.seqType().oneOrMore() ? 1 : 0;
    minMax[0] *= factor;
    final long max = minMax[1];
    if(max > 0) minMax[1] = size >= 0 ? max * factor : -1;
  }

  @Override
  Expr inlineExpr(final CompileContext cc) {
    return empty || vars.length > 1 || var.declType != null ? null : expr;
  }

  @Override
  public boolean equals(final Object obj) {
    return obj instanceof final For f && Objects.equals(pos, f.pos) &&
        Objects.equals(score, f.score) && empty == f.empty && super.equals(obj);
  }

  @Override
  public void toXml(final QueryPlan plan) {
    final FBuilder elem = plan.attachVariable(plan.create(this), var, false);
    if(empty) plan.addAttribute(elem, Keyword.EMPTY, true);
    if(pos != null) elem.node(plan.create(AT, pos));
    if(score != null) elem.node(plan.create(SCORE, score));
    plan.add(elem, expr);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.token(FOR).token(var);
    if(empty) qs.token(ALLOWING).token(Keyword.EMPTY);
    if(pos != null) qs.token(AT).token(pos);
    if(score != null) qs.token(SCORE).token(score);
    qs.token(IN).single(expr);
  }
}
