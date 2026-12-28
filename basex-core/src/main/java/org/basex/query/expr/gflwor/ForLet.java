package org.basex.query.expr.gflwor;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.expr.path.*;
import org.basex.query.func.*;
import org.basex.query.parse.*;
import org.basex.query.util.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;

/**
 * FLWOR {@code for}/{@code let} clause.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
abstract sealed class ForLet extends SingleClause permits For, Let {
  /** Item variable. */
  public Var var;
  /** Scoring flag. */
  boolean scoring;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param seqType sequence type
   * @param var variable
   * @param expr expression
   * @param scoring scoring flag
   * @param vars variables
   */
  ForLet(final InputInfo info, final SeqType seqType, final Var var, final Expr expr,
      final boolean scoring, final Var... vars) {
    super(info, seqType, expr, vars);
    this.var = var;
    this.scoring = scoring;
  }

  /**
   * Tries to return an expression that is appropriate for inlining.
   * @param cc compilation context
   * @return inlineable expression or {@code null}
   * @throws QueryException query exception
   */
  abstract Expr inlineExpr(CompileContext cc) throws QueryException;

  /**
   * Tries to add the given expression as a predicate.
   * Replaces variable references with a context expression
   * @param cc compilation context
   * @param ex expression to add as predicate
   * @return success flag
   * @throws QueryException query exception
   */
  final boolean toPredicate(final CompileContext cc, final Expr ex) throws QueryException {
    // do not rewrite:
    //   for $a at $p in (1,2) where $a = 2 return $p
    //   let score $s := <a/> where not($s) return $s
    //   let $a as element(a) := <a/> where $a instance of element(b) return $a
    //   let $a := (<a/>, <b/>) where $a/self::a return $a
    //   for $a allowing empty in 0 where $a return count($a)
    if(vars.length != 1 || scoring || var.declType != null || size() != 1 || !ex.uses(var))
      return false;
    // templates: preserved variables would retain the type of the unfiltered value
    if(this instanceof final Let let && let.deferred) return false;

    final InlineContext ic = new InlineContext(var, new ContextValue(info), cc);
    // reset context value (will not be accessible in predicate)
    Expr pred = cc.get(expr, true, () -> {
      if(!ic.inlineable(ex)) return null;
      cc.info(ex.info(info), QueryText.OPTPRED_X_X, Keyword.WHERE, ex);
      return ic.inline(ex);
    });
    if(pred == null) return false;

    // attach predicates to axis path or filter, or create a new filter
    // for $i in 1 where $i → for $i in 1[boolean(.)]
    if(pred.seqType().mayBeNumber()) pred = cc.function(Function.BOOLEAN, info, pred);

    addPredicate(cc, pred);
    return true;
  }

  /**
   * Adds a predicate to the looped expression.
   * @param cc compilation context
   * @param ex expression to add as predicate
   * @throws QueryException query exception
   */
  final void addPredicate(final CompileContext cc, final Expr ex) throws QueryException {
    if(expr instanceof final AxisPath path && !ex.has(Flag.POS)) {
      // add to last step of path, provided that predicate is not positional
      expr = path.addPredicates(cc, ex);
    } else if(expr instanceof final Filter filter) {
      // add to existing filter expression
      expr = filter.addPredicate(cc, ex);
    } else {
      // create new filter expression
      expr = Filter.get(cc, info, expr, ex);
    }
  }

  @Override
  public boolean equals(final Object obj) {
    return obj instanceof final ForLet fl && expr.equals(fl.expr) && var.equals(fl.var) &&
        scoring == fl.scoring;
  }
}
