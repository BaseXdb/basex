package org.basex.query.expr;

import static org.basex.query.func.Function.*;

import java.util.function.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.gflwor.*;
import org.basex.query.expr.index.*;
import org.basex.query.expr.path.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Abstract value filter expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class Filter extends Preds {
  /** Expression. */
  public Expr root;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param root root expression
   * @param preds predicate expressions
   */
  protected Filter(final InputInfo info, final Expr root, final Expr... preds) {
    super(info, Types.ITEM_ZM, preds);
    this.root = root;
  }

  /**
   * Creates a new, optimized filter expression, or the root expression if no predicates exist.
   * @param cc compilation context
   * @param info input info (can be {@code null})
   * @param root root expression
   * @param preds predicate expressions
   * @return filter root, path or filter expression
   * @throws QueryException query exception
   */
  public static Expr get(final CompileContext cc, final InputInfo info, final Expr root,
      final Expr... preds) throws QueryException {
    return preds.length == 0 ? root : new CachedFilter(info, root, preds).optimize(cc);
  }

  /**
   * Returns an iterator over the root items that match the predicates.
   * @param iter iterator of the root expression
   * @param qc query context
   * @return iterator
   */
  final Iter filterIter(final Iter iter, final QueryContext qc) {
    return new Iter() {
      @Override
      public Item next() throws QueryException {
        final QueryContext q = qc;
        final Iter ir = iter;
        for(Item item; (item = q.next(ir)) != null;) {
          if(test(item, q)) return item;
        }
        return null;
      }
    };
  }

  /**
   * Returns the root items that match the predicates.
   * @param iter iterator of the root expression
   * @param qc query context
   * @return matching items
   * @throws QueryException query exception
   */
  final Value filterValue(final Iter iter, final QueryContext qc) throws QueryException {
    final ValueBuilder vb = new ValueBuilder(qc);
    for(Item item; (item = qc.next(iter)) != null;) {
      if(test(item, qc)) vb.add(item);
    }
    return vb.value(this);
  }

  @Override
  public final boolean navigational() {
    return root.navigational();
  }

  @Override
  public final Expr compile(final CompileContext cc) throws QueryException {
    root = root.compile(cc);
    return super.compile(cc);
  }

  @Override
  public final Expr optimize(final CompileContext cc) throws QueryException {
    // ($seq[A])[B] → $seq[A][B]
    if(root instanceof final Filter filter) {
      cc.info(info, QueryText.OPTFLAT_X_X, (Supplier<?>) this::description, filter);
      root = filter.root;
      exprs = ExprList.concat(filter.exprs, exprs);
    }

    // ()[A] → ()
    if(root.seqType().zero()) return cc.replaceWith(this, root);

    // E[false()] → ()
    if(optimize(cc, root)) return cc.emptySeq(this);
    // E[true()] → E
    if(exprs.length == 0) return root;

    // independent deterministic single filter, rewritten to 'if' expression below
    // the predicate is guarded: if the root may be empty, it must not raise errors
    final boolean positional = mayBePositional();
    final Expr first = exprs[0];
    final SeqType fst = first.seqType();
    final boolean toIf = !positional && exprs.length == 1 && first.isSimple() &&
      (root.seqType().oneOrMore() || first instanceof VarRef && (fst.type instanceof NodeType ||
      fst.zeroOrOne() && (fst.type.isStringOrUntyped() || fst.type == BasicType.BOOLEAN)));

    // (let $x := E return R)[P] → let $x := E return R[P]
    // (if(C) then A else ())[P] → if(C) then A[P] else ()
    if(!toIf) {
      final Expr mapped = cc.replaceWith(this, () ->
        root.mapResults(ex -> get(cc, info, ex, exprs), positional, cc));
      if(mapped != null) return mapped;
    }

    // no positional access...
    if(!positional) {
      // convert to axis path: .[text()] → self::node()[text()]
      if(root instanceof ContextValue && root.seqType().type instanceof NodeType && root.ddo()) {
        return cc.replaceWith(this, () ->
          Path.get(cc, info, null, Step.self(cc, root, info, exprs)), false);
      }
      // convert to axis path: (//x)[text() = 'a'] → //x[text() = 'a']
      if(root instanceof final AxisPath path) {
        return cc.replaceWith(this, () -> path.addPredicates(cc, exprs), false);
      }

      // (//x | //y/z)[. = 'a'] → //x[. = 'a'] | //y/z[. = 'a']
      if(root instanceof final Union union) {
        final Expr expr = cc.replaceWith(this, () -> {
          final Expr[] operands = distribute(union.exprs, cc);
          return operands != null ? new Union(info, operands).optimize(cc) : null;
        });
        if(expr != null) return expr;
      }
      // (//x, //y/z)[. = 'a'] → (//x[. = 'a'], //y/z[. = 'a'])
      if(root instanceof final List list) {
        final Expr expr = cc.replaceWith(this, () -> {
          final Expr[] operands = distribute(list.exprs, cc);
          return operands != null ? List.get(cc, info, operands) : null;
        });
        if(expr != null) return expr;
      }

      // rewrite filter with document nodes to path to possibly enable index rewritings
      // example: db:get('db')[.//text() = 'x'] → db:get('db')/.[.//text() = 'x']
      if(root.seqType().type.kind() == Kind.DOCUMENT && root.ddo()) {
        return cc.replaceWith(this, () ->
          Path.get(cc, info, root, Step.self(cc, root, info, exprs)));
      }

      // (1 to 10)[$boolean] → if($boolean) then (1 to 10) else ()
      if(toIf) return cc.replaceWith(this, () -> new If(info, first, root).optimize(cc));

      // unroll filters with few items: (1, 2)[. = 1] → 1[. = 1], 2[. = 1]
      final ExprList unroll = cc.unroll(root, false, info);
      if(unroll != null) {
        final int us = unroll.size();
        final ExprList results = new ExprList(us);
        for(final Expr ex : unroll) {
          results.add(get(cc, info, ex, results.size() == us - 1 ? exprs :
            copyAll(cc, new IntObjectMap<>(), exprs)));
        }
        return List.get(cc, info, results.finish());
      }

      return iterative();
    }

    // rewrite loop-invariant predicates: for $i in (1, 'a') return $seq[$i]
    if(Checks.all(exprs, Expr::isSimple)) {
      return copyType(new HoistedFilter(info, root, exprs));
    }

    // return expression with rewritten predicates or fallback expression
    final Expr expr = cc.replaceWith(this, () -> rewritePreds(cc));
    return expr != null ? expr : copyType(new CachedFilter(info, root, exprs));
  }

  /**
   * Rewrites positional predicates.
   * @param cc compilation context
   * @return optimized expression, or {@code null} if no predicate can be rewritten
   * @throws QueryException query exception
   */
  private Expr rewritePreds(final CompileContext cc) throws QueryException {
    Expr expr = root;
    boolean opt = false;
    final ExprList preds = new ExprList(exprs.length);
    final QueryFunction<Expr, Expr> add = e -> preds.isEmpty() ? e : get(cc, info, e, preds.next());
    final Predicate<Expr> simpleInt = e -> e.seqType().eq(Types.INTEGER_O) && e.isSimple();
    for(final Expr pred : exprs) {
      Expr ex = null;
      if(pred instanceof final IntPos pos) {
        // E[pos: MIN, MAX] → util:range(E, MIN, MAX)
        ex = cc.function(_UTIL_RANGE, info, add.apply(expr), Itr.get(pos.min), Itr.get(pos.max));
      } else if(pred instanceof final SimplePos pos) {
        if(pos.exact()) {
          // E[pos: POS] → items-at(E, POS)
          ex = cc.function(ITEMS_AT, info, add.apply(expr), pred.arg(0));
        } else {
          // E[pos: MIN, MAX] → util:range(E, MIN, MAX)
          final Expr min = pred.arg(0), max = pred.arg(1);
          if(min.seqType().one() && max.seqType().one())
            ex = cc.function(_UTIL_RANGE, info, add.apply(expr), min, max);
        }
      } else if(pred instanceof final Pos pos) {
        final Expr posExpr = pos.expr;
        if(posExpr instanceof Range) {
          final Expr arg1 = posExpr.arg(0), arg2 = posExpr.arg(1);
          if(simpleInt.test(arg1) && LAST.is(arg2)) {
            // E[pos: INT to last()] → util:range(E, INT)
            ex = cc.function(_UTIL_RANGE, info, add.apply(expr), arg1);
          } else if(arg1 == Itr.ONE && arg2 instanceof final Arith arth2 && LAST.is(arth2.arg(0)) &&
              arth2.calc == Calc.SUBTRACT && arth2.arg(1) == Itr.ONE) {
            // E[pos: 1 to last() - 1] → trunk(E)
            ex = cc.function(TRUNK, info, add.apply(expr));
          } else if(arg1 instanceof final Arith arth1 && LAST.is(arth1.arg(0)) &&
              arth1.calc == Calc.SUBTRACT && simpleInt.test(arth1.arg(1)) && arg2 == Itr.MAX) {
            // E[pos: last() - INT to MAX] → reverse(subsequence(reverse(E), 1, INT + 1.0))
            ex = cc.function(REVERSE, info, cc.function(SUBSEQUENCE, info,
                cc.function(REVERSE, info, add.apply(expr)), Itr.ONE,
                new Arith(info, arg1.arg(1), Dec.ONE, Calc.ADD).optimize(cc)));
          }
        } else if(LAST.is(posExpr)) {
          // E[pos: last()] → foot(E)
          ex = cc.function(FOOT, info, add.apply(expr));
        } else if(posExpr instanceof final Arith arth && LAST.is(arth.arg(0)) &&
            arth.calc == Calc.SUBTRACT && simpleInt.test(arth.arg(1))) {
          // E[pos: last() - INT] → subsequence(reverse(E), INT + 1.0, 1)
          ex = cc.function(SUBSEQUENCE, info, cc.function(REVERSE, info, add.apply(expr)),
              new Arith(info, posExpr.arg(1), Dec.ONE, Calc.ADD).optimize(cc), Itr.ONE);
        }
      } else if(pred instanceof final MixedPos pos) {
        final Expr posExpr = pos.expr;
        // values (see Pos#get) and ranges are known to be sorted and duplicate-free
        final boolean sorted = posExpr instanceof Value || posExpr instanceof Range;
        // E[pos: INT1, INT2, ...] → items-at(E, INT1, INT2, ...)
        // E[pos: POSITIONS, ...] → items-at(E, sort(distinct-values(POSITIONS)))
        ex = cc.function(ITEMS_AT, info, add.apply(expr), sorted ? posExpr :
          cc.function(SORT, info, cc.function(DISTINCT_VALUES, info, posExpr)), Bln.get(sorted));
      } else if(pred instanceof final CmpG cmp) {
        final Expr op1 = pred.arg(0), op2 = pred.arg(1);
        if(POSITION.is(op1) && cmp.op == CmpOp.NE &&
            op2.isSimple() && op2.seqType().instanceOf(Types.INTEGER_O)) {
          // E[position() != pos] → remove(E, pos)
          ex = cc.function(REMOVE, info, add.apply(expr), op2);
        }
      }
      // replace temporary result expression or add predicate to temporary list
      if(ex != null) {
        expr = ex;
        opt = true;
      } else {
        preds.add(pred);
      }
    }
    return opt ? add.apply(expr) : null;
  }

  @Override
  public final String description() {
    return "filter";
  }

  /**
   * Creates a filter for predicates that have been split from the last step of a path.
   * @param cc compilation context
   * @param info input info (can be {@code null})
   * @param path path without the predicates
   * @param preds non-positional predicates
   * @return filter or empty sequence
   * @throws QueryException query exception
   */
  public static Expr split(final CompileContext cc, final InputInfo info, final AxisPath path,
      final Expr... preds) throws QueryException {
    // only the predicates are optimized: Filter.optimize(cc) would merge them into the path again
    final Filter filter = new CachedFilter(info, path, preds);
    return filter.optimize(cc, path) ? cc.emptySeq(filter) : filter.iterative();
  }

  /**
   * Returns a keyed filter or an iterative filter for non-positional predicates.
   * @return filter
   */
  private Expr iterative() {
    // equality predicate with a context-independent operand: hash filter
    // example: for $o in $orders return $customers[@id = $o/@customer]
    // $customers[@type = 'b'][@id = $o/@customer] → $customers[@id = $o/@customer][@type = 'b']
    final int el = exprs.length;
    for(int e = 0; e < el; e++) {
      final int key = HashFilter.key(root, exprs[e]);
      if(key != -1) return keyed(new HashFilter(info, root, exprs[e], key), e);
    }
    // numeric range predicate with a context-independent operand: range filter
    // example: for $p in $persons return $auctions[initial * 5000 < $p/@income]
    for(int e = 0; e < el; e++) {
      final int key = RangeFilter.key(root, exprs[e]);
      if(key != -1) return keyed(new RangeFilter(info, root, exprs[e], key), e);
    }
    // otherwise, return iterative filter
    return copyType(new IterFilter(info, root, exprs));
  }

  /**
   * Returns a keyed filter, followed by the remaining predicates.
   * @param filter keyed filter
   * @param e position of the indexed predicate
   * @return filter
   */
  private Expr keyed(final KeyedFilter<?> filter, final int e) {
    if(exprs.length == 1) return copyType(filter);
    filter.assignType(null);
    return copyType(new IterFilter(info, filter, Array.remove(exprs, e)));
  }

  @Override
  public final void checkUp() throws QueryException {
    checkNoUp(root);
    super.checkUp();
  }

  @Override
  public final boolean has(final Flag... flags) {
    return root.has(flags) || super.has(Flag.remove(flags, Flag.POS, Flag.CTX));
  }

  @Override
  public final boolean inlineable(final InlineContext ic) {
    return root.inlineable(ic) && super.inlineable(ic);
  }

  @Override
  public final VarUsage count(final Var var) {
    // context reference check: only consider root
    final VarUsage inRoot = root.count(var);
    if(var == null) return inRoot;

    final VarUsage inPreds = super.count(var);
    return inPreds == VarUsage.NEVER ? inRoot :
      root.seqType().zeroOrOne() ? inRoot.plus(inPreds) : VarUsage.MORE_THAN_ONCE;
  }

  @Override
  public final Expr inline(final InlineContext ic) throws QueryException {
    final SeqType st = root.seqType();
    final Expr inlined = root.inline(ic);
    boolean changed = inlined != null;
    final boolean refined = changed && ic.refocus(root, st, inlined, true);
    if(changed) root = inlined;

    // do not inline context reference in predicates; predicates are guarded by a non-empty root
    // refined root type: re-optimize context references
    final CompileContext cc = ic.cc;
    changed |= (ic.var != null || refined) && cc.get(root, true, () ->
        (ic.var != null && ic.inline(exprs, true)) |
        refined && InlineContext.focus(info, cc).inline(exprs, true));
    return changed ? optimize(cc) : null;
  }

  @Override
  public final boolean accept(final ASTVisitor visitor) {
    if(root instanceof final Path path) visitor.path(path, exprs);
    for(final Expr expr : exprs) {
      visitor.enterFocus();
      final boolean more = expr.accept(visitor);
      visitor.exitFocus();
      if(!more) return false;
    }
    return root.accept(visitor);
  }

  @Override
  protected final Expr assignType(final Expr expr) {
    exprType.assign(root.seqType().union(Occ.ZERO)).data(root);
    return root;
  }

  /**
   * Attaches the predicates to the specified operands.
   * @param operands operands of a list or union expression
   * @param cc compilation context
   * @return new operands, or {@code null} if no index is used and no operand is empty
   * @throws QueryException query exception
   */
  private Expr[] distribute(final Expr[] operands, final CompileContext cc) throws QueryException {
    // nondeterministic predicates would be evaluated twice for nodes in two operands
    if(Checks.any(exprs, expr -> expr.has(Flag.NDT))) return null;

    final ExprList list = new ExprList(operands.length);
    boolean applied = false;
    for(final Expr operand : operands) {
      // the operands are copied, as the rewrite will be discarded if no index can be applied
      final IntObjectMap<Var> vm = new IntObjectMap<>();
      final Expr filter = get(cc, info, operand.copy(cc, vm), Arr.copyAll(cc, vm, exprs));
      applied = applied || IndexAccess.applied(filter) || filter.seqType().zero();
      list.add(filter);
    }
    return applied ? list.finish() : null;
  }

  /**
   * Adds a predicate and returns the optimized expression.
   * This function is e.g. called by {@link For#addPredicate}.
   * @param cc compilation context
   * @param pred predicate to be added
   * @return new filter
   * @throws QueryException query exception
   */
  public final Expr addPredicate(final CompileContext cc, final Expr pred) throws QueryException {
    return copyType(get(cc, info, root, ExprList.concat(exprs, pred)));
  }

  @Override
  public final Expr simplifyFor(final Simplify mode, final CompileContext cc)
      throws QueryException {

    return cc.simplify(this, () -> {
      // E[a[. = 'x']] → E[a = 'x']
      if(mode.conditional()) return flattenEbv(root, true, cc);
      if(mode.deduplicating() && !mayBePositional()) {
        // max(distinct-values(E)[P]): atomic values must be preserved, as they are observed by P
        final Expr ex = root.simplifyFor(root.seqType().type instanceof NodeType ? mode :
          Simplify.IDENTICAL, cc);
        if(ex != root) return get(cc, info, ex, exprs);
      } else if(mode.oneOf(Simplify.COUNT, Simplify.EXISTENCE) && exprs.length == 1 &&
          exprs[0].seqType().instanceOf(Types.XNODE_ZO)) {
        // $nodes[@attr] → $nodes ! @attr
        return SimpleMap.get(cc, info, root, exprs[0]);
      }
      return this;
    }, mode);
  }

  @Override
  public final boolean ddo() {
    return root.ddo();
  }

  @Override
  public final int exprSize() {
    return root.exprSize() + super.exprSize();
  }

  @Override
  public final void toXml(final QueryPlan plan) {
    plan.add(plan.create(this), root, exprs);
  }

  @Override
  public final boolean equals(final Object obj) {
    return this == obj || obj instanceof final Filter fltr && root.equals(fltr.root) &&
        super.equals(obj);
  }

  @Override
  protected final void rootToString(final QueryString qs) {
    if(root instanceof Path) qs.paren(root);
    else qs.token(root);
  }
}
