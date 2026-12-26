package org.basex.query.expr.gflwor;

import java.util.*;
import java.util.function.*;

import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.*;
import org.basex.query.expr.path.*;
import org.basex.query.func.DynFuncCall;
import org.basex.query.func.Function;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * General FLWOR expression.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class GFLWOR extends ParseExpr {
  /** FLWOR clauses. */
  private final ArrayList<Clause> clauses;
  /** Return expression. */
  private Expr rtrn;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param clauses FLWOR clauses
   * @param rtrn return expression
   */
  public GFLWOR(final InputInfo info, final ArrayList<Clause> clauses, final Expr rtrn) {
    super(info, Types.ITEM_ZM);
    this.clauses = clauses;
    this.rtrn = rtrn;
  }

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param clause single clause
   * @param rtrn return expression
   */
  public GFLWOR(final InputInfo info, final Clause clause, final Expr rtrn) {
    this(info, new ArrayList<>(), rtrn);
    clauses.add(clause);
  }

  /**
   * Returns a copy of this expression in which the values bound by the let clauses are
   * materialized.
   * @param test test for data references that can be shared
   * @param copies set to which the materialized values are added
   * @param ii input info (can be {@code null})
   * @param qc query context
   * @return this expression, or a copy
   * @throws QueryException query exception
   */
  public GFLWOR materialize(final Predicate<Data> test, final Set<Value> copies,
      final InputInfo ii, final QueryContext qc) throws QueryException {
    final ArrayList<Clause> list = new ArrayList<>();
    boolean copied = false;
    for(final Clause clause : clauses) {
      if(!(clause instanceof final Let let) || !(let.expr instanceof final Value value)) {
        return this;
      }
      final Value mat = value.materialize(test, true, ii, qc);
      if(mat != value) {
        copies.add(mat);
        copied = true;
      }
      list.add(mat == value ? let : new Let(let.var, mat, let.scoring));
    }
    return copied ? new GFLWOR(info, list, rtrn) : this;
  }

  /**
   * Compares this expression with another one, comparing the values bound by let clauses
   * (the captured values of a closure) with the {@link DeepEqual} algorithm.
   * @param ex expression to compare with
   * @param deep deep equality comparison
   * @return result of check
   * @throws QueryException query exception
   */
  public boolean deepEqual(final Expr ex, final DeepEqual deep) throws QueryException {
    if(!(ex instanceof final GFLWOR gflwor) || clauses.size() != gflwor.clauses.size()) {
      return false;
    }
    final int cs = clauses.size();
    for(int c = 0; c < cs; c++) {
      final Clause clause = clauses.get(c), clause2 = gflwor.clauses.get(c);
      if(clause instanceof final Let let1 && let1.expr instanceof final Value value1 &&
          clause2 instanceof final Let let2 && let2.expr instanceof final Value value2) {
        if(!deep.equal(value1, value2)) return false;
      } else if(!clause.equals(clause2)) {
        return false;
      }
    }
    return rtrn.equals(gflwor.rtrn);
  }

  /**
   * Creates a new evaluator for this FLWOR expression that yields at least the specified number
   * of leading results.
   * @param limit number of required results
   * @return evaluator
   */
  private Eval newEval(final int limit) {
    // last order by clause, followed by let clauses and a return expression with single items
    OrderBy top = null;
    if(limit <= TopK.MAX && rtrn.seqType().one()) {
      Clause last = null;
      for(final Clause clause : clauses) {
        if(!(clause instanceof Let)) last = clause;
      }
      if(last instanceof final OrderBy ob) top = ob;
    }

    Eval eval = new StartEval();
    for(final Clause clause : clauses) {
      eval = clause == top ? top.eval(eval, limit) : clause.eval(eval);
    }
    return eval;
  }

  @Override
  public boolean navigational() {
    return rtrn.navigational();
  }

  @Override
  public Iter iter(final QueryContext qc) {
    return iter(Integer.MAX_VALUE, qc);
  }

  /**
   * Returns an iterator that yields at least the specified number of leading results.
   * @param limit number of required results
   * @param qc query context
   * @return iterator
   */
  public Iter iter(final int limit, final QueryContext qc) {
    return new Iter() {
      private final Eval eval = newEval(limit);
      private Iter iter = Empty.ITER;

      @Override
      public Item next() throws QueryException {
        while(true) {
          final Item item = qc.next(iter);
          if(item != null) return item;
          if(!eval.next(qc)) {
            iter = null;
            return null;
          }
          iter = rtrn.iter(qc);
        }
      }
    };
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    // shortcut for expressions with let clauses only: bind variables, evaluate return expression
    if(lets()) {
      for(final Clause clause : clauses) ((Let) clause).bind(qc);
      return rtrn.value(qc);
    }
    final Eval eval = newEval(Integer.MAX_VALUE);
    final ValueBuilder vb = new ValueBuilder(qc, size());
    while(eval.next(qc)) vb.add(rtrn.value(qc));
    return vb.value(this);
  }

  @Override
  public Expr compile(final CompileContext cc) throws QueryException {
    final ListIterator<Clause> iter = clauses.listIterator();
    try {
      while(iter.hasNext()) iter.next().compile(cc);
    } catch(final QueryException ex) {
      iter.previous();
      clauseError(ex, iter, cc);
    }
    try {
      rtrn = rtrn.compile(cc);
    } catch(final QueryException ex) {
      clauseError(ex, iter, cc);
    }
    return optimize(cc);
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    final String old = cc.string(this);
    final Expr expr = cc.nest(() -> {
      flattenAnd();

      // apply all optimizations in a row until nothing changes anymore
      optimizeClauses(cc);
      // narrow types after where clauses once (repetitions are not guaranteed to terminate)
      if(narrowWheres(cc)) optimizeClauses(cc);

      mergeWheres(cc, true);
      mergeWheres(cc, false);

      return rewrite(cc);
    }, ex -> cc.info(info, QueryText.OPTSIMPLE_X_X_X, (Supplier<?>) this::description, old, ex));
    if(expr != null) return expr;

    exprType.assign(rtrn, calcSize(true));
    return this;
  }

  /**
   * Applies all clause optimizations until nothing changes anymore.
   * @param cc compilation context
   * @throws QueryException query exception
   */
  private void optimizeClauses(final CompileContext cc) throws QueryException {
    while(flattenReturn(cc) | flattenFor(cc) | unnestFLWR(cc) | unnestLets(cc) | ifToWhere(cc) |
        forToLet(cc) | slideLetsOut(cc) | inlineForLet(cc) | unusedClauses(cc) | unusedVars(cc) |
        cleanDeadVars() | optimizeCond(cc, true) | optimizeCond(cc, false) | posToPred(cc) |
        optimizeOrderBy(cc) | windowToSubsequence(cc) | countToWhile(cc));
  }

  @Override
  public Expr simplifyFor(final Simplify mode, final CompileContext cc) throws QueryException {
    if(mode.conditional()) return simplify(mode, cc);

    return cc.simplify(this, () -> {
      // if order is irrelevant: drop order-by clauses not observed by later clauses or return
      // count(for $x in E order by $x/@id return $x) → count(for $x in E return $x)
      ArrayList<Clause> cls = clauses;
      final int first = mode.unordered() ? Checks.index(clauses, OrderBy.class::isInstance) : -1;
      if(first != -1 && !rtrn.has(Flag.NDT)) {
        for(int c = clauses.size() - 1; c >= first; c--) {
          final Clause clause = clauses.get(c);
          if(clause instanceof Count || clause instanceof While || clause instanceof GroupBy ||
              clause.has(Flag.NDT)) break;
          if(clause instanceof OrderBy) {
            if(cls == clauses) cls = new ArrayList<>(clauses);
            cls.remove(c);
          }
        }
      }

      // data(for $x in $s return <a>{ $x }</a>) → data(for $x in $s return xs:untypedAtomic($x))
      final Expr rt = rtrn.simplifyFor(mode, cc);
      return cls == clauses && rt == rtrn ? this : new GFLWOR(info, cls, rt).optimize(cc);
    }, mode);
  }

  /**
   * Rewrites the FLWOR expression.
   * @param cc compilation context
   * @return optimized expression or {@code null}
   * @throws QueryException query exception
   */
  private Expr rewrite(final CompileContext cc) throws QueryException {
    // replace with expression of 'return' clause if all clauses were removed: return R → R
    final int cs = clauses.size();
    if(cs == 0) return rtrn;

    // replace with 'if' expression if FLWOR starts with 'where'
    //   where W return R             → if(W) then R else ()
    //   where W for $f in F return R → if(W) then (for $f in F return R) else ()
    final Expr first = clauses.getFirst();
    if(first instanceof final Where where) {
      clauses.removeFirst();
      return new If(info, where.expr, cs == 1 ? rtrn : this).optimize(cc);
    }

    // replace allowing empty with empty sequence: for $_ allowing empty in () return $_ → ()
    if(cs == 1 && first instanceof final For fr && fr.size() == 0 && !fr.has(Flag.NDT) &&
        rtrn instanceof final VarRef vr && vr.var == fr.var) return Empty.VALUE;

    // rewrite group by to distinct-values
    //   for $e in E let $l := L where W group by $g := G ... return R
    //  → for $g in distinct-values(for $e in E let $l := L where W return G) ... return R
    int g = 0;
    while(g < cs && (clauses.get(g) instanceof For || clauses.get(g) instanceof Let ||
        clauses.get(g) instanceof Where)) g++;
    if(g > 0 && g < cs && clauses.get(g) instanceof final GroupBy group) {
      final GroupSpec spec = group.group();
      // the rewritten fn:distinct-values call uses the default collation
      if(spec != null && spec.coll == spec.defaultCollation()) {
        final ArrayList<Clause> prefix = new ArrayList<>(clauses.subList(0, g));
        clauses.subList(0, g).clear();
        final Expr flwor = new GFLWOR(info, prefix, spec.expr).optimize(cc);
        final Expr expr = cc.function(Function.DISTINCT_VALUES, info, flwor);
        clauses.set(0, new For(spec.var, expr).optimize(cc));
        return optimize(cc);
      }
    }

    // rewrite single group
    //   group by $g := G return R
    //  → for $g in G return R
    if(first instanceof final GroupBy group && cs == 1) {
      final GroupSpec spec = group.group();
      if(spec != null) {
        final Expr expr = cc.function(Function.DATA, info, spec.expr);
        clauses.set(0, new For(spec.var, expr).optimize(cc));
        return optimize(cc);
      }
    }

    // checks if the return expression references the variable of a clause
    final Checks<Clause> varrefs = clause -> {
      for(final Var var : clause.vars()) {
        if(rtrn.count(var) != VarUsage.NEVER) return true;
      }
      return false;
    };

    // calculate exact number of iterated items
    final long[] minMax = calcSize(false);
    final long min = minMax[0], max = minMax[1];
    if(min == max) {
      if(min == 0) {
        // zero iterations, no side effects: for $_ in () return <x/> → ()
        if(!has(Flag.NDT)) return Empty.VALUE;
      } else if(!Checks.any(clauses, varrefs) && Checks.all(clauses, Clause::discardable)) {
        // no referenced variables in return clause
        //   let $_ := 1 return <x/> → <x/>
        //   for $_ in 1 to 2 return 3 → replicate(3, 2)
        return min == 1 ? rtrn : cc.replicate(rtrn, Itr.get(min), info);
      }
    }

    // for $_ in 1 to 2 return () → ()
    return rtrn == Empty.VALUE && Checks.all(clauses, Clause::discardable) ? rtrn : null;
  }

  /**
   * Computes the number of results of this FLWOR expression.
   * @param ret include return clause
   * @return min/max values (min: 0 or more, max: -1 or more)
   */
  private long[] calcSize(final boolean ret) {
    final long[] minMax = { 1, 1 };
    for(final Clause clause : clauses) {
      if(minMax[1] != 0) clause.calcSize(minMax);
    }
    if(ret && minMax[1] != 0) {
      long min = rtrn.size(), max = min;
      if(min < 0) {
        final SeqType st = rtrn.seqType();
        min = st.occ.min;
        max = st.zeroOrOne() ? 1 : -1;
      }
      minMax[0] *= min;
      if(minMax[1] > 0) minMax[1] = max >= 0 ? minMax[1] * max : -1;
      else if(max == 0) minMax[1] = 0;
    }
    return minMax;
  }

  /**
   * Rewrites and expressions in where clauses to single where clauses.
   */
  private void flattenAnd() {
    // rewrite 'and' in 'where' to single clauses: where A and B → where A where B
    final ListIterator<Clause> iter = clauses.listIterator();
    while(iter.hasNext()) {
      final Clause clause = iter.next();
      if(clause instanceof final Where where && where.expr instanceof And) {
        iter.remove();
        for(final Expr expr : where.expr.args()) iter.add(new Where(expr, where.info()));
      }
    }
  }

  /**
   * Tries to convert 'for' clauses that iterate over a single item into 'let' bindings.
   * @param cc compilation context
   * @return change flag
   * @throws QueryException query exception
   */
  private boolean forToLet(final CompileContext cc) throws QueryException {
    boolean changed = false;
    for(final ListIterator<Clause> iter = clauses.listIterator(); iter.hasNext();) {
      final Clause clause = iter.next();
      if(clause instanceof final For fr) changed |= cc.nest(() -> fr.asLet(iter, cc), let -> {
        if(let) cc.info(info, QueryText.OPTTO_X_X_X, QueryText.FOR, QueryText.LET, clause);
      });
    }
    return changed;
  }

  /**
   * Rewrites sliding windows with a fixed size to loops over subsequences.
   * @param cc compilation context
   * @return change flag
   * @throws QueryException query exception
   */
  private boolean windowToSubsequence(final CompileContext cc) throws QueryException {
    boolean changed = false;
    for(final ListIterator<Clause> iter = clauses.listIterator(); iter.hasNext();) {
      final Clause clause = iter.next();
      final int next = iter.nextIndex();
      if(clause instanceof final Window window) changed |= cc.nest(() ->
        window.toSubsequence(iter, var -> count(var, next) == VarUsage.NEVER, cc), sub -> {
          if(sub) cc.info(info, QueryText.OPTTO_X_X_X, (Supplier<?>) window::description,
            QueryText.FOR, window);
        });
    }
    return changed;
  }

  /**
   * Removes unused variables or simplifies their expressions.
   * @param cc compilation context
   * @return change flag
   */
  private boolean unusedVars(final CompileContext cc) {
    boolean changed = false;
    // loop backwards (removed clauses may contain references to variables of outer clauses)
    for(int pos = clauses.size(); --pos >= 0;) {
      final Clause clause = clauses.get(pos);
      if(clause instanceof final Let lt) {
        // let $_ := 1 for $i in E → for $i in E
        if(count(lt.var, pos + 1) == VarUsage.NEVER && lt.discardable()) {
          cc.info(lt.var.info, QueryText.OPTVAR_X, lt.var);
          clauses.remove(pos);
          changed = true;
        }
      } else if(clause instanceof final For fr) {
        final long fs = fr.expr.size();
        if(fs > 1 && fr.var.declType == null && !(fr.expr instanceof SingletonSeq) &&
            !fr.has(Flag.NDT) && count(fr.var, pos + 1) == VarUsage.NEVER) {
          if(fr.pos != null && count(fr.pos, pos) != VarUsage.NEVER) {
            // replace with positional variable
            //   for $i at $p in ('a', 'b') return $p → for $p in 1 to 2 return $p
            fr.expr = cc.replaceWith(fr.expr, RangeSeq.get(1, fs, true));
            fr.exprType.assign(BasicType.INTEGER);
            fr.var = fr.pos;
            fr.remove(cc, fr.pos);
          } else {
            // replace with singleton sequence (will never be accessed)
            //   for $i in 1 to 3 return <a/> → for $i in replicate('', 3) return <a/>
            fr.expr = cc.replaceWith(fr.expr, SingletonSeq.get(Str.EMPTY, fs));
            fr.exprType.assign(BasicType.STRING);
          }
          changed = true;
        }
        // remove scoring variable (include current iteration in count):
        //   for $i score $s in $nodes return $i → for $i in $nodes return $i
        // number of iterations is considered
        //   for $i score $s in () return $s → for $i in () return $s → ()
        if(fr.score != null && count(fr.score, pos) == VarUsage.NEVER) {
          fr.remove(cc, fr.score);
          changed = true;
        }
        // remove positional variable
        //   for $i at $p in E return $i → for $i in E return $i
        // number of iterations is considered
        //   for $i at $p in () return $p → for $i in () return $p → ()
        if(fr.pos != null && count(fr.pos, pos) == VarUsage.NEVER) {
          fr.remove(cc, fr.pos);
          changed = true;
        }
      } else if(clause instanceof final Count cnt && count(cnt.var, pos + 1) == VarUsage.NEVER) {
        // for $i in E count $c → for $i in E
        cc.info(cnt.var.info, QueryText.OPTVAR_X, cnt.var);
        clauses.remove(pos);
        changed = true;
      }
    }
    return changed;
  }

  /**
   * Removes clauses that will never be executed.
   * @param cc compilation context
   * @return change flag
   */
  private boolean unusedClauses(final CompileContext cc) {
    // for $_ in () return 1 → return ()
    boolean changed = false;
    for(int c = clauses.size(); --c >= 0;) {
      final Clause clause = clauses.get(c);
      if(clause instanceof final For fr && fr.expr.size() == 0 && !fr.empty) {
        final String old = cc.string(this);
        clauses.subList(c, clauses.size()).clear();
        rtrn = fr.expr;
        cc.changed(QueryText.OPTSIMPLE_X_X_X, this, old);
        changed = true;
      }
    }
    return changed;
  }

  /**
   * Inlines for/let expressions.
   * @param cc compilation context
   * @return change flag
   * @throws QueryException query exception
   */
  private boolean inlineForLet(final CompileContext cc) throws QueryException {
    boolean changed = false;
    for(int c = clauses.size(); --c >= 0;) {
      final int pos = c;
      final Clause clause = clauses.get(c);
      if(!(clause instanceof final ForLet fl)) continue;
      // preserve required cardinality checks of unused variables
      if(!fl.discardable() && !fl.has(Flag.NDT) && count(fl.var, c + 1) == VarUsage.NEVER) continue;

      final String old = cc.string(fl);
      if(cc.nest(() -> inline(fl, pos, cc), inlined -> {
        if(inlined) cc.info(fl.info(info), QueryText.OPTINLINE_X, old);
      })) {
        clauses.remove(c);
        changed = true;
      }
    }

    return changed;
  }

  /**
   * Tries to inline the expression of a for/let clause.
   * @param fl for/let clause
   * @param c index of the clause
   * @param cc compilation context
   * @return success flag
   * @throws QueryException query exception
   */
  private boolean inline(final ForLet fl, final int c, final CompileContext cc)
      throws QueryException {

    final Expr inline = fl.inlineExpr(cc);
    if(inline == null) return false;

    // let $a := 123 return $a → return 123
    final int cs = clauses.size();
    if(fl instanceof Let && !fl.has(Flag.NDT)) {
      final InlineContext ic = new InlineContext(fl.var, inline, cc);
      final ExprList exprs = new ExprList(cs - c);
      for(final Clause cl : clauses.subList(c + 1, cs)) exprs.add(cl);
      if(ic.inlineable(exprs.add(rtrn).finish())) {
        inline(ic, clauses.listIterator(c));
        return true;
      }
    }

    // merge for/let expression with subsequent expression
    if(c + 1 == cs) {
      // merge with return expression unless a nondeterministic function is referenced
      //   for $c in 1 to 3 return $c → 1 to 3
      final Expr expr = referencesNdtFunction(rtrn, c) ? null : inline(inline, rtrn, fl, cc);
      if(expr == null) return false;
      rtrn = expr;
      return true;
    }

    // rewrite for/let combinations to a single for clause
    //   for $a in $seq for $b in $a → for $b in $seq
    //   for $a in $seq for $b in 1 to $a → for $b in $seq ! (1 to .)
    // check next clause: skip let clause with sequences, positional or empty for clause
    //   for $a in (1, 2) let $i := (3, $a)
    //   for $a in $seq for $b at $pos in $a
    //   for $a in $seq for $b allowing empty in $a
    if(!(clauses.get(c + 1) instanceof ForLet next) || count(fl.var, c + 2) != VarUsage.NEVER)
      return false;
    final boolean let = fl instanceof Let;
    if(!let && !(next instanceof final For fr ? fr.pos == null && !fr.empty : next.size() == 1))
      return false;
    final Expr expr = inline(inline, next.expr, fl, cc);
    if(expr == null) return false;

    next.expr = expr;
    if(!let && next instanceof final Let lt) {
      // for $a in $seq let $b := $a → for $b in $seq
      cc.info(lt.info(info), QueryText.OPTTO_X_X_X, QueryText.LET, QueryText.FOR, lt);
      next = lt.toFor(cc);
      clauses.set(c + 1, next);
    }
    next.optimize(cc);
    return true;
  }

  /**
   * Checks if an expression references the variable of a preceding let clause that is bound to a
   * nondeterministic function item or closure.
   * @param expr expression
   * @param max index of the first clause that is not considered
   * @return result of check
   */
  private boolean referencesNdtFunction(final Expr expr, final int max) {
    for(final Clause clause : clauses.subList(0, max)) {
      if(clause instanceof final Let lt && expr.count(lt.var) != VarUsage.NEVER &&
          DynFuncCall.containsNdtFunction(lt.expr)) return true;
    }
    return false;
  }

  /**
   * Tries to inline an expression.
   * @param inline expression to inline
   * @param expr target expression
   * @param fl for/let clause
   * @param cc compilation context
   * @return inlined expression or {@code null}
   * @throws QueryException query exception
   */
  private Expr inline(final Expr inline, final Expr expr, final ForLet fl,
      final CompileContext cc) throws QueryException {

    // replace return clause with expression
    //   for $c in (1, 2) return $c → (1, 2)
    //   let $c := <a/> return $c → <a/>
    if(expr instanceof final VarRef vr && vr.var == fl.var) return inline;

    // rewrite let clause with unused variable
    //   let $_ := file:write(...) return () → file:write(...)
    //   let $_ := void(1) return 2 → void(1), 2
    final boolean let = fl instanceof Let, item = (let ? inline : fl).size() == 1;
    if(let && expr.count(fl.var) == VarUsage.NEVER) return cc.voidAndReturn(inline, expr, info);

    // rewrite for/let clause to simple map
    //   for $c in (1, 2, 3) return ($c + $c) → (1, 2, 3) ! (. + .)
    //   let $c := <_/> return (name($c), $c) → <_/> ! (name(.), .)
    //   let $c := (<a/>, <b/>) return count($c) → (<a/>, <b/>) -> count(.)
    // skip expressions with context reference
    //   <_/>[for $c in (1, 2) return (., $c)]
    if((let || item) && !expr.has(Flag.CTX)) {
      final InlineContext ic = new InlineContext(fl.var, new ContextValue(info), cc);
      final Expr inlined = cc.get(inline, item, () -> ic.inlineable(expr) ? ic.inline(expr) : null);
      if(inlined != null) {
        return let ? Pipeline.get(cc, info, inline, inlined) :
          SimpleMap.get(cc, info, inline, inlined);
      }
    }

    return null;
  }

  /**
   * Unnests basic FLWR expressions in 'for' or 'let' clauses.
   * @param cc compilation context
   * @return change flag
   * @throws QueryException query exception
   */
  private boolean unnestFLWR(final CompileContext cc) throws QueryException {
    boolean changed = false, thisRound;
    do {
      thisRound = false;
      final ListIterator<Clause> iter = clauses.listIterator();
      while(iter.hasNext()) {
        final Clause clause = iter.next();
        // for $x in (for $y in A (...) return B) → for $y in A (...) for $x in B
        if(clause instanceof final For fr && !fr.empty && fr.pos == null &&
            fr.expr instanceof final GFLWOR fl && fl.isFLW()) {
          cc.info(fr.var.info, QueryText.OPTFLAT_X_X, (Supplier<?>) this::description, fr.var);
          iter.remove();
          for(final Clause cls : fl.clauses) iter.add(cls);
          fr.expr = fl.rtrn;
          iter.add(fr);
          thisRound = changed = true;
        }

        // let $x := (let $y := E return F) → let $y := E let $x := F
        if(!thisRound && clause instanceof final ForLet flt &&
            flt.expr instanceof final GFLWOR fl && fl.clauses.getFirst() instanceof Let) {
          cc.info(flt.var.info, QueryText.OPTFLAT_X_X, (Supplier<?>) this::description, flt.var);
          // remove the binding from the outer clauses
          iter.remove();

          // propagate all leading 'let' bindings into outer clauses
          for(final Clause cls : fl.removeLets()) iter.add(cls);

          // re-add the binding with new, reduced expression at the end
          flt.expr = fl.clauses.isEmpty() ? fl.rtrn : fl.optimize(cc);
          iter.add(clause);
          thisRound = changed = true;
        }
      }
    } while(thisRound);
    return changed;
  }

  /**
   * Cleans dead entries from the tuples that {@link GroupBy} and {@link OrderBy} handle.
   * @return change flag
   */
  private boolean cleanDeadVars() {
    // only group by and order by clauses maintain tuple entries
    if(!Checks.any(clauses, clause -> clause instanceof GroupBy || clause instanceof OrderBy))
      return false;

    final IntObjectMap<Var> decl = new IntObjectMap<>();
    for(final Clause clause : clauses) {
      for(final Var var : clause.vars()) decl.put(var.id, var);
    }

    final BitSet used = new BitSet();
    final ASTVisitor marker = new ASTVisitor() {
      @Override
      public boolean used(final VarRef ref) {
        final int id = ref.var.id;
        if(decl.get(id) != null) used.set(id);
        return true;
      }
    };

    rtrn.accept(marker);
    boolean changed = false;
    for(int c = clauses.size(); --c >= 0;) {
      final Clause clause = clauses.get(c);
      changed |= clause.clean(decl, used);
      clause.accept(marker);
      for(final Var var : clause.vars()) used.clear(var.id);
    }
    return changed;
  }

  /**
   * Tries to slide 'let' expressions out of loops.
   * Care is taken that no unnecessary relocations are done.
   * @param cc compilation context
   * @return {@code true} if there were relocations, {@code false} otherwise
   */
  private boolean slideLetsOut(final CompileContext cc) {
    // position of the first 'for' clause (no 'let' clause can be moved above other clauses)
    final int cs = clauses.size();
    int first = 0;
    while(first < cs && !(clauses.get(first) instanceof For)) first++;

    boolean changed = false;
    for(int c = first + 1; c < cs; c++) {
      final Clause clause = clauses.get(c);
      // do not move node constructors: for $x in 1 to 2 let $a := <x/> return $a
      if(!(clause instanceof final Let let) || clause.has(Flag.NDT, Flag.CNS)) continue;

      // find insertion position
      int insert = -1;
      for(int d = c; --d >= first;) {
        final Clause curr = clauses.get(d);
        if(!curr.skippable(let)) break;
        // insert directly above the highest skippable 'for' clause
        // this guarantees that no unnecessary swaps occur
        if(curr instanceof For) insert = d;
      }

      // for $i in E let $x := F → let $x := F for $i in E
      if(insert >= 0) {
        cc.info(let.info(info), QueryText.OPTLET_X, let);
        clauses.add(insert, clauses.remove(c));
        if(insert == first) first++;
        changed = true;
        // it's safe to go on because clauses below the current one are never touched
      }
    }
    return changed;
  }

  /**
   * Removes the leading 'let' clauses.
   * @return removed clauses
   */
  private ArrayList<Clause> removeLets() {
    final int cs = clauses.size();
    int l = 0;
    while(l < cs && clauses.get(l) instanceof Let) l++;
    final ArrayList<Clause> removed = new ArrayList<>(clauses.subList(0, l));
    clauses.subList(0, l).clear();
    return removed;
  }

  /**
   * Returns the condition of a where or while clause.
   * @param clause clause
   * @param where where/while flag
   * @return condition, or {@code null} if the clause is no clause of the requested kind
   */
  private static Expr cond(final Clause clause, final boolean where) {
    return clause instanceof final FilterClause fc && fc instanceof Where == where ? fc.expr : null;
  }

  /**
   * Slides where/while clauses upwards and removes those that do not filter anything.
   * @param cc compilation context
   * @param where where/while flag
   * @return change flag
   * @throws QueryException query exception
   */
  private boolean optimizeCond(final CompileContext cc, final boolean where) throws QueryException {
    boolean changed = false;
    final HashSet<ForLet> optimized = new HashSet<>();
    for(int c = 0; c < clauses.size(); c++) {
      final Clause clause = clauses.get(c);
      final Expr expr = cond(clause, where);
      if(expr instanceof Bln) {
        changed = true;
        if(expr == Bln.TRUE) {
          // for $i in E while true() → for $i in E
          cc.info(info, QueryText.OPTREMOVE_X_X, clause, (Supplier<?>) this::description);
          clauses.remove(c--);
        } else {
          // for $i in E where false() return R → for $i in E return ()
          final String old = cc.string(this);
          clauses.subList(c, clauses.size()).clear();
          rtrn = Empty.VALUE;
          cc.changed(QueryText.OPTSIMPLE_X_X_X, this, old);
        }
      } else if(expr != null && !expr.has(Flag.NDT)) {
        // find insertion position
        int insert = -1;
        for(int j = c; --j >= 0;) {
          final Clause curr = clauses.get(j);
          if(curr.has(Flag.NDT) || !curr.skippable(clause)) break;
          insert = j;
        }
        // for $a in A for $b in B where $a → for $a in A where $a for $b in B
        if(insert == -1) {
          insert = c;
        } else {
          clauses.add(insert, clauses.remove(c));
          cc.info(clause.info(info), QueryText.OPTMOVE_X_X,
              where ? QueryText.WHERE : QueryText.WHILE, expr);
          changed = true;
          // it's safe to go on because clauses below the current one are never touched
        }

        // rewrite clause (preceding where clauses are guards and must be rewritten as well)
        int start = insert;
        while(start > 0 && cond(clauses.get(start - 1), where) != null) start--;
        if(start > 0 && clauses.get(start - 1) instanceof final ForLet fl &&
            clauses.subList(start, insert + 1).stream().noneMatch(cl -> cl.has(Flag.CTX))) {
          final Predicate<Expr> varRef = e -> e instanceof final VarRef vr && vr.var == fl.var;
          final boolean let = fl instanceof Let;
          if(let && fl.seqType().instanceOf(Types.XNODE_ZO) && varRef.test(expr)) {
            // let $n := ZERO-OR-ONE-NODE where $n → for $n in ZERO-OR-ONE-NODE
            // let $a := <a/>[text()] while $a → for $a in <a/>[text()]
            cc.info(fl.info(info), QueryText.OPTTO_X_X_X, QueryText.LET, QueryText.FOR, fl);
            clauses.set(start - 1, ((Let) fl).toFor(cc).optimize(cc));
            clauses.remove(insert);
            changed = true;
            c--;
          } else if(where && (!let || c + 1 == clauses.size() && (
            varRef.test(rtrn) ||
            rtrn instanceof final Filter filter && varRef.test(filter.root) ||
            rtrn instanceof final Path path && varRef.test(path.root)
          ))) {
            // for $b in /a/b where $b/c → for $b in /a/b[c]
            // let $a := 1 to 3 where $a > 1 return $a → let $a := (1 to 3)[. > 1] ...
            // let $a := <a/> where $a = '' return $a/self::a → let $a := <a/>[. = ''] ...
            // let $a := A where B where C return $a → let $a := A[B and C] return $a
            final int size = insert - start + 1;
            final ExprList list = new ExprList(size);
            for(int i = start; i <= insert; i++) list.add(cond(clauses.get(i), true));
            final Expr pred = size == 1 ? expr : new And(clause.info(), list.finish()).optimize(cc);
            if(fl.toPredicate(cc, pred)) {
              optimized.add(fl);
              clauses.subList(start, insert + 1).clear();
              changed = true;
              c -= size;
            }
          }
        }
      }
    }
    // optimize on rewritten expressions (only once per clause)
    for(final ForLet fl : optimized) fl.expr = fl.expr.optimize(cc);
    return changed;
  }

  /**
   * Optimizes the clauses after ‘where’ clauses with the operand types guaranteed by them.
   * @param cc compilation context
   * @return change flag
   */
  private boolean narrowWheres(final CompileContext cc) {
    // let $x := E where $x instance of xs:integer return $x + 0 → ... return $x
    boolean changed = false;
    Narrowing nr = null;
    for(final Clause clause : clauses) {
      if(clause instanceof GroupBy) {
        // the grouped variables are rebound
        nr = null;
      } else if(clause instanceof final SingleClause sc) {
        if(nr != null) {
          final Expr ex = nr.apply(sc.expr, info, cc);
          changed |= ex != sc.expr;
          sc.expr = ex;
        }
        if(sc instanceof Where) {
          if(nr == null) nr = new Narrowing();
          nr.add(sc.expr, true);
        }
      }
    }
    if(nr != null) {
      final Expr ex = nr.apply(rtrn, info, cc);
      changed |= ex != rtrn;
      rtrn = ex;
    }
    return changed;
  }

  /**
   * Rewrites positional variables to predicates.
   * @param cc compilation context
   * @return change flag
   * @throws QueryException query exception
   */
  private boolean posToPred(final CompileContext cc) throws QueryException {
    boolean changed = false;
    for(int c = 0; c < clauses.size(); c++) {
      final Clause clause = clauses.get(c);
      if(!(clause instanceof final For pos) || pos.pos == null || pos.empty) continue;

      // while clauses stop all iterations: only rewrite them if no outer clause iterates
      final boolean outer = !Checks.all(clauses.subList(0, c),
          cl -> cl instanceof Let || cl instanceof Where);

      // find where/while clause ($c = 1)
      for(int d = c + 1; d < clauses.size(); d++) {
        final Clause cl = clauses.get(d);
        if(!(cl instanceof final FilterClause fc)) {
          // stop if the clause is no 'for' or 'let' expression or nondeterministic
          if(!(cl instanceof For || cl instanceof Let) || cl.has(Flag.NDT)) break;
          continue;
        }

        final boolean where = fc instanceof Where;
        final CmpIR cmp = range(fc.expr, pos.pos, cc);
        // skip non-matching where clauses, stop at non-matching while clauses
        if(cmp == null || !where && (outer || cmp.min > 1)) {
          // for $e at $p in E where P($e, $p) ... → for $e in E[P(., position())] ...
          if(where && d == c + 1 && count(pos.pos, d + 1) == VarUsage.NEVER &&
              pos.toPosPredicate(cc, fc.expr)) {
            clauses.remove(d);
            changed = true;
            break;
          }
          if(where) continue;
          break;
        }
        // for $e at $p in E where $p = P ... → for $e at $p in E[position() = P] ...
        // for $e at $p in E while $p <= P ... → for $e at $p in E[position() <= P] ...
        cc.info(fc.info(info), QueryText.OPTPRED_X_X, where ? QueryText.WHERE : QueryText.WHILE,
            cmp);
        clauses.remove(d);
        final Expr pred = IntPos.get(cmp.min, cmp.max, cmp.info());
        if(cmp.min <= 1 || count(pos.pos, c) == VarUsage.NEVER) {
          pos.addPredicate(cc, pred);
        } else {
          // positions are shifted: ... → for $e at $q in E[position() >= M] let $p := $q + M - 1
          final InputInfo ii = pos.info();
          final Var p = cc.var(pos.pos.name, null, ii);
          final For fr = new For(pos.var, p, pos.score, pos.expr, false);
          fr.addPredicate(cc, pred);
          final Expr add = new Arith(ii, VarRef.get(ii, p), Itr.get(cmp.min - 1),
              Calc.ADD).optimize(cc);
          clauses.set(c, fr.optimize(cc));
          clauses.add(c + 1, new Let(pos.pos, add).optimize(cc));
        }
        changed = true;
        break;
      }
    }
    return changed;
  }

  /**
   * Returns an integer range comparison of the specified variable.
   * @param expr expression
   * @param var variable
   * @param cc compilation context
   * @return range comparison or {@code null}
   * @throws QueryException query exception
   */
  private static CmpIR range(final Expr expr, final Var var, final CompileContext cc)
      throws QueryException {
    final Expr ex = expr instanceof final CmpG cmp ? CmpIR.get(cc, cmp, true) : expr;
    return ex instanceof final CmpIR cmp && cmp.expr instanceof final VarRef vr &&
        vr.var == var ? cmp : null;
  }

  /**
   * Rewrites where clauses with upper bounds of count variables to while clauses.
   * @param cc compilation context
   * @return change flag
   * @throws QueryException query exception
   */
  private boolean countToWhile(final CompileContext cc) throws QueryException {
    boolean changed = false;
    for(int c = 0; c < clauses.size(); c++) {
      if(!(clauses.get(c) instanceof final Count count)) continue;

      // count variables increase monotonically unless tuples are reordered
      for(int d = c + 1; d < clauses.size(); d++) {
        final Clause cl = clauses.get(d);
        if(!(cl instanceof For || cl instanceof Let || cl instanceof FilterClause ||
            cl instanceof Count) || cl.has(Flag.NDT)) break;
        if(!(cl instanceof final Where where)) continue;

        final CmpIR cmp = range(where.expr, count.var, cc);
        if(cmp == null || cmp.max == Long.MAX_VALUE) continue;

        // count $c where $c <= N → count $c while $c <= N
        // count $c where $c = M to N → count $c while $c <= N where $c >= M
        final InputInfo ii = where.info();
        cc.info(ii, QueryText.OPTTO_X_X_X, QueryText.WHERE, QueryText.WHILE, where);
        final Expr le = CmpIR.get(cc, ii, cmp.expr, Long.MIN_VALUE, cmp.max);
        clauses.set(d, new While(le, ii));
        if(cmp.min > 1) {
          final Expr ge = CmpIR.get(cc, ii, VarRef.get(ii, count.var), cmp.min, Long.MAX_VALUE);
          clauses.add(d + 1, new Where(ge, ii));
        }
        changed = true;
        break;
      }
    }
    return changed;
  }

  /**
   * Simplify order by clauses.
   * @param cc compilation context
   * @return change flag
   * @throws QueryException query exception
   */
  private boolean optimizeOrderBy(final CompileContext cc) throws QueryException {
    final ListIterator<Clause> iter = clauses.listIterator();
    For fr = null;
    while(fr == null && iter.hasNext()) {
      final Clause clause = iter.next();
      // window clauses may yield multiple tuples
      if(clause instanceof Window) return false;
      if(clause instanceof final For frr) fr = frr;
    }
    if(fr != null && fr.vars.length == 1 && iter.hasNext()) {
      final Clause clause = iter.next();
      // for $i in E order by $i → for $i in sort(E)
      final For first = fr;
      if(clause instanceof final OrderBy order && cc.nest(() -> order.merge(first, cc), merged -> {
        if(merged) cc.info(info, QueryText.OPTREMOVE_X_X, order, (Supplier<?>) this::description);
      })) {
        iter.remove();
        return true;
      }
    }
    return false;
  }

  /**
   * Rewrites if expressions to where clauses.
   * @param cc compilation context
   * @return change flag
   * @throws QueryException query exception
   */
  private boolean ifToWhere(final CompileContext cc) throws QueryException {
    final QueryFunction<Expr, If> rewritableIf = expr -> {
      if(expr instanceof final If iff) {
        // if(C) then () else E → if(not(C)) then E else ()
        if(iff.exprs[0] == Empty.VALUE) {
          iff.cond = cc.function(Function.NOT, info, iff.cond);
          iff.swap();
        }
        if(iff.exprs[1] == Empty.VALUE) return iff;
      }
      return null;
    };

    boolean changed = false;
    for(final ListIterator<Clause> iter = clauses.listIterator(clauses.size());
        iter.hasPrevious();) {
      if(iter.previous() instanceof final For fr) {
        final If iff = rewritableIf.apply(fr.expr);
        // for $x in (if(C) then E else ()) → where C for $x in E
        if(iff != null && !fr.empty) {
          cc.info(iff.info(info), QueryText.OPTTO_X_X_X, QueryText.IF, QueryText.WHERE, iff);
          fr.expr = iff.exprs[0];
          iter.add(new Where(iff.cond, iff.info()));
          changed = true;
        }
      }
    }

    final If iff = rewritableIf.apply(rtrn);
    // return if(C) then R else () → where C return R
    if(iff != null) {
      cc.info(iff.info(info), QueryText.OPTTO_X_X_X, QueryText.IF, QueryText.WHERE, iff);
      clauses.add(new Where(iff.cond, iff.info()));
      rtrn = iff.exprs[0];
      changed = true;
    }
    return changed;
  }

  /**
   * Flatten FLWOR expressions in 'for' clauses.
   * @param cc compilation context
   * @return change flag
   * @throws QueryException query exception
   */
  private boolean flattenFor(final CompileContext cc) throws QueryException {
    if(!clauses.isEmpty() && clauses.getFirst() instanceof final For fst && !fst.empty) {
      // flat nested FLWOR expressions
      if(fst.expr instanceof final GFLWOR sub) {
        //   for $a in (for $b in B return $b + 1) return $a
        //  → for $b in B for $a in $b + 1 return $a
        cc.info(fst.var.info, QueryText.OPTFLAT_X_X, (Supplier<?>) this::description, fst.var);
        clauses.set(0, new For(fst.var, null, fst.score, sub.rtrn, false));
        if(fst.pos != null) clauses.add(1, new Count(fst.pos));
        clauses.addAll(0, sub.clauses);
        return true;
      }
      if(clauses.size() > 1 && clauses.get(1) instanceof final Count cnt) {
        cc.info(cnt.info(info), QueryText.OPTTO_X_X_X, QueryText.COUNT,
            fst.pos != null ? QueryText.LET : QueryText.AT, cnt);
        if(fst.pos != null) {
          // for $a at $p in E count $c → for $a at $p in E let $c := $p
          final Expr ref = VarRef.get(cnt.info(), fst.pos);
          clauses.set(1, new Let(cnt.var, ref).optimize(cc));
        } else {
          // for $a in E count $c → for $a at $c in E
          clauses.set(0, new For(fst.var, cnt.var, fst.score, fst.expr, false).optimize(cc));
          clauses.remove(1);
        }
        return true;
      }
    }
    return false;
  }

  /**
   * Flatten FLWOR expressions in 'return' clauses.
   * @param cc compilation context
   * @return change flag
   */
  private boolean flattenReturn(final CompileContext cc) {
    if(!clauses.isEmpty() && rtrn instanceof final GFLWOR sub && sub.isFLW()) {
      // flatten nested FLWOR expressions
      //   for $a in A return (let $b := B return R)
      //  → for $a in A let $b := B return R
      final Clause clause = sub.clauses.getFirst();
      cc.info(clause.info(info), QueryText.OPTFLAT_X_X, (Supplier<?>) this::description,
          clause instanceof final ForLet fl ? fl.var : clause);
      clauses.addAll(sub.clauses);
      rtrn = sub.rtrn;
      return true;
    }
    return false;
  }

  /**
   * Moves leading 'let' clauses of a nested FLWOR return expression into this expression.
   * @param cc compilation context
   * @return {@code true} if there were relocations, {@code false} otherwise
   * @throws QueryException query exception
   */
  private boolean unnestLets(final CompileContext cc) throws QueryException {
    if(!clauses.isEmpty()) {
      final TypeCheck tc = rtrn instanceof final TypeCheck check ? check : null;
      if(rtrn instanceof GFLWOR || tc != null && tc.expr instanceof GFLWOR) {
        final GFLWOR sub = (GFLWOR) (tc == null ? rtrn : tc.expr);
        final Clause clause = sub.clauses.getFirst();
        if(clause instanceof final Let let) {
          //   let $a := A return (let $b := B where $b return R) coerce as T
          //  → let $a := A let $b := B return (where $b return R) coerce as T
          cc.info(let.var.info, QueryText.OPTFLAT_X_X, (Supplier<?>) this::description, let.var);

          // propagate all leading 'let' bindings into outer clauses
          clauses.addAll(sub.removeLets());
          if(tc != null) tc.expr = sub.optimize(cc);
          rtrn = rtrn.optimize(cc);
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Merges consecutive {@code where}/{@code while} clauses.
   * @param cc compilation context
   * @param where merge where/while
   * @throws QueryException query exception
   */
  private void mergeWheres(final CompileContext cc, final boolean where) throws QueryException {
    final ExprList list = new ExprList();
    final QueryConsumer<Integer> merge = c -> {
      final int ls = list.size();
      final Clause clause = clauses.get(c - ls);
      clauses.subList(c - ls + 1, c).clear();
      final InputInfo ii = clause.info();
      // where A where B → where A and B
      final Expr and = new And(ii, list.next()).optimize(cc);
      clauses.set(c - ls, (where ? new Where(and, ii) : new While(and, ii)).optimize(cc));
    };
    for(int c = 0; c < clauses.size(); c++) {
      final Clause clause = clauses.get(c);
      final int ls = list.size();
      final Expr expr = cond(clause, where);
      if(expr != null) {
        list.add(expr);
      } else if(ls > 1) {
        merge.accept(c);
        c -= ls + 1;
      } else {
        list.reset();
      }
    }
    if(list.size() > 1) merge.accept(clauses.size());
  }

  @Override
  public boolean vacuous() {
    return rtrn.vacuous();
  }

  @Override
  public boolean has(final Flag... flags) {
    for(final Clause clause : clauses) {
      if(clause.has(flags)) return true;
    }
    return rtrn.has(flags);
  }

  @Override
  public boolean inlineable(final InlineContext ic) {
    for(final Clause clause : clauses) {
      if(!clause.inlineable(ic)) return false;
    }
    return rtrn.inlineable(ic);
  }

  @Override
  public VarUsage count(final Var var) {
    return count(var, 0);
  }

  /**
   * Counts the number of usages of the given variable starting from the given clause.
   * @param var variable
   * @param index start position
   * @return usage count
   */
  private VarUsage count(final Var var, final int index) {
    final long[] minMax = { 1, 1 };
    VarUsage uses = VarUsage.NEVER;
    for(final Clause clause : clauses.subList(index, clauses.size())) {
      uses = uses.plus(clause.count(var).times(minMax[1]));
      if(uses == VarUsage.MORE_THAN_ONCE) return uses;
      clause.calcSize(minMax);
    }
    return uses.plus(rtrn.count(var).times(minMax[1]));
  }

  @Override
  public Expr inline(final InlineContext ic) throws QueryException {
    return inline(ic, clauses.listIterator()) ? optimize(ic.cc) : null;
  }

  /**
   * Inlines an expression bound to a given variable, starting at a specified clause.
   * @param ic inlining context
   * @param iter iterator at the position of the first clause to inline into
   * @return if changes occurred
   * @throws QueryException query exception
   */
  private boolean inline(final InlineContext ic, final ListIterator<Clause> iter)
      throws QueryException {

    boolean changed = false;
    final ArrayList<Var> refined = new ArrayList<>(0);
    while(iter.hasNext()) {
      final Clause clause = iter.next();
      // positional and score variables have fixed types
      final Var var = clause.vars.length != 0 ? clause.vars[0] : null;
      final SeqType st = var != null ? var.seqType() : null;
      try {
        final Expr inlined = ic.inlineOrNull(clause);
        if(inlined != null) {
          iter.set((Clause) inlined);
          changed = true;
          if(var != null && !var.seqType().eq(st)) refined.add(var);
        }
      } catch(final QueryException ex) {
        iter.previous();
        return clauseError(ex, iter, ic.cc);
      }
    }

    try {
      final Expr inlined = ic.inlineOrNull(rtrn);
      if(inlined != null) {
        rtrn = inlined;
        changed = true;
      }
    } catch(final QueryException ex) {
      return clauseError(ex, iter, ic.cc);
    }

    // re-optimize the references to variables with refined types
    for(final Var var : refined) {
      final int c = Checks.index(clauses, clause -> clause.declares(var));
      if(c != -1) inline(InlineContext.refine(var, info, ic.cc), clauses.listIterator(c + 1));
    }
    return changed;
  }

  /**
   * Tries to recover from a compile-time exception inside a FLWOR clause.
   * @param ex thrown exception
   * @param iter iterator positioned where the failing clause was before
   * @param cc compilation context
   * @return {@code true} if the GFLWOR expression has to stay
   * @throws QueryException query exception
   */
  private boolean clauseError(final QueryException ex, final ListIterator<Clause> iter,
      final CompileContext cc) throws QueryException {
    // check if an outer clause can prevent the error
    while(iter.hasPrevious()) {
      final Clause before = iter.previous();
      if(before instanceof For || before instanceof Window || before instanceof FilterClause) {
        clauses.subList(iter.nextIndex() + 1, clauses.size()).clear();
        // for $x in E let $y := 1 idiv 0 return $y → for $x in E return error(...)
        rtrn = cc.error(rtrn, ex);
        return true;
      }
    }

    // error will always be thrown
    throw ex;
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    final ArrayList<Clause> cls = new ArrayList<>();
    for(final Clause clause : clauses) cls.add(clause.copy(cc, vm));
    return copyType(new GFLWOR(info, cls, rtrn.copy(cc, vm)));
  }

  /**
   * Checks if this FLWOR expression has only 'for', 'let', and 'where' clauses.
   * @return result of check
   */
  private boolean isFLW() {
    return Checks.all(clauses, clause -> clause instanceof For || clause instanceof Let ||
        clause instanceof Where);
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    return Checks.all(clauses, clause -> clause.accept(visitor)) && rtrn.accept(visitor);
  }

  @Override
  public void checkUp() throws QueryException {
    for(final Clause clause : clauses) clause.checkUp();
    rtrn.checkUp();
  }

  @Override
  public void markTailCalls(final CompileContext cc) {
    if(singleTuple()) rtrn.markTailCalls(cc);
  }

  @Override
  public Expr unfold(final Unfolding uf, final CompileContext cc) throws QueryException {
    if(!singleTuple()) return uf.base(this, cc);
    rtrn = rtrn.unfold(uf, cc);
    final Expr expr = optimize(cc);
    if(expr instanceof final GFLWOR gflwor && gflwor.rtrn instanceof final Recur recur &&
        gflwor.lets()) {
      final Expr absorbed = recur.absorb(gflwor::binds,
          ex -> new GFLWOR(info, gflwor.clauses, ex).optimize(cc), cc);
      if(absorbed != null) return absorbed;
    }
    return expr;
  }

  /**
   * Returns the return expression as conditional step, with the lets moved into its branches.
   * @param cc compilation context
   * @return conditional expression (can be {@code null})
   * @throws QueryException query exception
   */
  public If branches(final CompileContext cc) throws QueryException {
    return lets() ? Unfold.distribute(rtrn, this::binds,
        ex -> new GFLWOR(info, clauses, ex), cc) : null;
  }

  /**
   * Checks if all clauses are let clauses.
   * @return result of check
   */
  private boolean lets() {
    return Checks.all(clauses, Let.class::isInstance);
  }

  /**
   * Checks if an expression references a variable declared by the clauses.
   * @param expr expression
   * @return result of check
   */
  private boolean binds(final Expr expr) {
    return Checks.any(clauses, clause -> Checks.any(clause.vars, expr::uses));
  }

  /**
   * Checks if the clauses yield at most one tuple.
   * @return result of check
   */
  private boolean singleTuple() {
    final long[] minMax = { 1, 1 };
    for(final Clause clause : clauses) {
      clause.calcSize(minMax);
      if(minMax[1] < 0 || minMax[1] > 1) return false;
    }
    return true;
  }

  @Override
  public void skipCopy() {
    rtrn.skipCopy();
  }

  @Override
  public int exprSize() {
    int size = 1;
    for(final Clause clause : clauses) size += clause.exprSize();
    return rtrn.exprSize() + size;
  }

  @Override
  public Expr inlineTypeCheck(final TypeCheck tc, final CompileContext cc) throws QueryException {
    // (for $x in E return R) coerce as T* → for $x in E return (R coerce as T*)
    // (let $x := E return R) coerce as T → let $x := E return (R coerce as T)
    if(tc.seqType().occ != Occ.ZERO_OR_MORE) {
      final long[] minMax = calcSize(false);
      if(minMax[0] != 1 || minMax[1] != 1) return null;
    }
    final Expr r = tc.check(rtrn, cc);
    if(r == null) return this;
    rtrn = r;
    return optimize(cc);
  }

  @Override
  protected Expr mapResults(final QueryFunction<Expr, Expr> func, final boolean positional,
      final CompileContext cc) throws QueryException {
    // positional functions: at most one tuple must be generated
    if(positional) {
      final long max = calcSize(false)[1];
      if(max == -1 || max > 1) return null;
    }
    // (for $x in E return R) ! F → for $x in E return R ! F
    return new GFLWOR(info, new ArrayList<>(clauses), func.apply(rtrn)).optimize(cc);
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final GFLWOR gflwor && clauses.equals(gflwor.clauses) &&
        rtrn.equals(gflwor.rtrn);
  }

  @Override
  public String description() {
    return "FLWOR expression";
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this), clauses.toArray(Clause[]::new), rtrn);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.open().tokens(clauses.toArray()).token(QueryText.RETURN).single(rtrn).close();
  }

  /** Start evaluator, doing nothing, once. */
  private static final class StartEval extends Eval {
    /** First-evaluation flag. */
    private boolean more;

    @Override
    public boolean next(final QueryContext qc) {
      if(more) return false;
      more = true;
      return true;
    }
  }
}
