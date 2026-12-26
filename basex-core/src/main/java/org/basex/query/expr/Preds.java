package org.basex.query.expr;

import static org.basex.query.QueryText.*;

import java.util.*;
import java.util.function.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.ft.*;
import org.basex.query.expr.path.*;
import org.basex.query.func.Function;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * Abstract predicate expression, implemented by {@link Filter} and {@link Step}.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class Preds extends Arr {
  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param seqType sequence type
   * @param preds predicates
   */
  protected Preds(final InputInfo info, final SeqType seqType, final Expr... preds) {
    super(info, seqType, preds);
  }

  @Override
  public Expr compile(final CompileContext cc) throws QueryException {
    // called at an early stage as it affects the optimization of predicates
    final Expr root = assignType(cc.qc.focus.value);
    final int el = exprs.length;
    if(el != 0) cc.get(this, true, () -> {
      if(root != null) {
        final long size = root.size();
        if(size != -1) cc.updateFocus(size);
      }
      for(int e = 0; e < el; e++) {
        exprs[e] = cc.compileOrError(exprs[e], false);
        cc.updateFocus(1);
      }
      return null;
    });
    return optimize(cc);
  }

  /**
   * Assigns the expression type.
   * @param expr root expression available by the caller (can be {@code null})
   * @return actual root expression (can be {@code null})
   */
  protected abstract Expr assignType(Expr expr);

  /**
   * Checks if the specified item matches the predicates.
   * @param item item to be checked
   * @param qc query context
   * @return result of check
   * @throws QueryException query exception
   */
  protected final boolean test(final Item item, final QueryContext qc) throws QueryException {
    final QueryFocus qf = qc.focus;
    final Value qv = qf.value;
    qf.value = item;
    try {
      final long pos = qf.pos;
      for(final Expr expr : exprs) {
        if(!expr.predicate(qc, info, pos)) return false;
      }
      return true;
    } finally {
      qf.value = qv;
    }
  }

  /**
   * Optimizes all predicates.
   * @param cc compilation context
   * @param root root expression
   * @return whether the evaluation can be skipped
   * @throws QueryException query exception
   */
  protected final boolean optimize(final CompileContext cc, final Expr root) throws QueryException {
    return cc.get(root, true, () -> {
      final ExprList list = new ExprList(exprs.length);
      for(final Expr expr : exprs) optimize(expr, list, root, cc);
      exprs = list.finish();
      return optimizeEbv(false, true, cc);
    }) || optimizeType(root);
  }

  /**
   * Optimizes a predicate.
   * @param pred predicate
   * @param list resulting predicates
   * @param root root expression
   * @param cc compilation context
   * @throws QueryException query exception
   */
  private void optimize(final Expr pred, final ExprList list, final Expr root,
      final CompileContext cc) throws QueryException {

    // E[exists($nodes)] → E[$nodes]
    // E[count($nodes)]  will not be rewritten
    Expr expr = pred.simplifyFor(Simplify.PREDICATE, cc);

    // map operator: E[. ! ...] → E[...], E[E ! ...] → E[...]
    final SeqType rst = root.seqType();
    final Predicate<Expr> first = f -> f instanceof ContextValue ||
        root.equals(f) && root.isSimple() && rst.one();
    if(expr instanceof final SimpleMap sm && first.test(expr.arg(0)) &&
        !expr.arg(1).has(Flag.POS)) {
      expr = sm.remove(cc, 0);
    }

    // paths: E[./...] → E[...], E[E/...] → E[...]
    if(expr instanceof final Path path && rst.type instanceof NodeType &&
        first.test(path.root) && !path.steps[0].has(Flag.POS)) {
      expr = Path.get(cc, expr.info(info), null, path.steps);
    }

    // inline root item (ignore nodes): 1[. = 1] → 1[1 = 1]
    Expr input = pred;
    if(root instanceof Item && !(rst.type instanceof NodeType)) {
      try {
        expr = new InlineContext(null, root, cc).inline(expr);
      } catch(final QueryException ex) {
        // replace original expression with error
        expr = cc.error(expr, ex);
      }
      // the inlining changes the predicate in place and logs its own info
      input = expr;
    }

    // merge node tests with steps; remove redundant node tests: child::node()[self::*] → child::*
    if(expr instanceof final SingleIterPath path) {
      final Step predStep = (Step) path.steps[0];
      if(predStep.axis == Axis.SELF && predStep.selector == null && !predStep.mayBePositional() &&
          root instanceof final Step rootStep && !mayBePositional()) {
        final Test test = rootStep.test.intersect(predStep.test);
        // an intersection may be less specific than the merged tests (e.g., for records)
        if(test != null && test.instanceOf(rootStep.test) && test.instanceOf(predStep.test)) {
          final String old = cc.string(rootStep);
          rootStep.test = test;
          rootStep.assignType(null);
          cc.info(info, OPTMERGE_X_X_X, (Supplier<?>) rootStep::description,
              (Supplier<?>) () -> old + '[' + predStep + ']', rootStep);
          list.add(predStep.exprs);
          return;
        }
      }
    }

    // positional tests: x[1] → x[pos: 1]
    if(expr.seqType().type.instanceOf(BasicType.NUMERIC)) {
      final Expr ex = Pos.get(expr, CmpOp.EQ, info, cc, null);
      if(ex != null) expr = ex;
    }

    // <a/>/.[pos: 1] → <a/>/.[true()]
    // $child/..[pos: 2, 5] → $child/..[false()]
    if(root instanceof final Step step && step.axis.oneOf(Axis.SELF, Axis.PARENT) &&
        expr instanceof final IntPos pos) {
      expr = Bln.get(pos.min == 1);
    }

    // recursive optimization of AND expressions: E[A and [B and C]] → E[A][B][C]
    if(expr instanceof And && !expr.has(Flag.POS)) {
      cc.info(info, OPTSPLIT_X, expr);
      for(final Expr arg : expr.args()) {
        final boolean numeric = arg.seqType().mayBeNumber();
        optimize(numeric ? cc.function(Function.BOOLEAN, info, arg) : arg, list, root, cc);
      }
      return;
    }

    // add predicate to list, ignore predicates that are always true
    if(expr != Bln.TRUE) list.add(cc.simplify(input, expr, Simplify.PREDICATE));
    else cc.info(info, OPTREMOVE_X_X, pred, (Supplier<?>) this::description);
  }

  /**
   * Assigns the sequence type and result size.
   * @param root root expression
   * @return whether the evaluation can be skipped
   */
  private boolean optimizeType(final Expr root) {
    final long size = root.size();
    final long max = maxSize(size == -1 ? Long.MAX_VALUE : size);
    // predicates will return no results (keep empty input: may raise a type error)
    if(size != 0 && max == 0) return true;
    // no predicates: adopt type of root
    if(exprs.length == 0) {
      exprType.assign(root.seqType(), size);
      return false;
    }
    // resulting size will be unknown for any non-positional filter
    final boolean exact = size != -1 && positional();

    // (1, 'x')[. instance of xs:integer] → xs:integer*
    SeqType st = root.seqType();
    for(final Expr expr : exprs) {
      if(expr instanceof final Instance inst && inst.arg(0) instanceof ContextValue) {
        st = st.intersect(inst.seqType.matched().with(st.occ));
        // E[. instance of xs:integer][. instance of xs:string] → ()
        if(st == null || st.zero()) return true;
      }
    }
    exprType.assign(max == 1 ? st.with(Occ.ZERO_OR_ONE) : st.union(Occ.ZERO), exact ? max : -1);
    return false;
  }

  /**
   * Returns the result size for the specified input size.
   * @param size input size
   * @return result size, or {@code -1} if it is unknown
   */
  protected final long size(final long size) {
    final long max = maxSize(size);
    return max == 0 || positional() ? max : -1;
  }

  /**
   * Returns the maximum result size for the specified input size.
   * @param size input size ({@link Long#MAX_VALUE} if unknown)
   * @return maximum result size ({@link Long#MAX_VALUE} if unknown)
   */
  private long maxSize(final long size) {
    long max = size;
    for(final Expr expr : exprs) {
      if(last(expr)) {
        // use minimum of old value and 1
        max = Math.min(max, 1);
      } else if(expr instanceof final IntPos pos) {
        // subtract start position: (1, 2, 3)[position() >= 2] → 2 items
        if(max != Long.MAX_VALUE) max = Math.max(0, max - pos.min + 1);
        // use minimum of old value and range: E[position() = 2 to 4] → at most 3 items
        max = Math.min(max, pos.max - pos.min + 1);
      }
    }
    return max;
  }

  /**
   * Checks if all predicates are positional and have a statically known result size.
   * @return result of check
   */
  private boolean positional() {
    return Checks.all(exprs, pred -> last(pred) || pred instanceof IntPos);
  }

  /**
   * Checks if the specified predicate selects the last item.
   * @param pred predicate
   * @return result of check
   */
  private static boolean last(final Expr pred) {
    return pred instanceof final Pos pos && Function.LAST.is(pos.expr) ||
      pred instanceof final SimplePos ss && ss.exact() && Function.LAST.is(ss.arg(0));
  }

  /**
   * Flattens predicates for boolean evaluation.
   * Drops solitary context values, flattens nested predicates.
   * @param root root expression
   * @param ebv EBV check
   * @param cc compilation context
   * @return optimized or original expression
   * @throws QueryException query exception
   */
  public final Expr flattenEbv(final Expr root, final boolean ebv, final CompileContext cc)
      throws QueryException {

    // only single predicate can be rewritten; root must yield nodes; no positional predicates
    final SeqType rst = root.seqType();
    final int el = exprs.length;
    if(el == 0 || mayBePositional()) return this;

    // databases are still unknown: preserve predicates that may be rewritten for index access
    // db:get('db')//a[b contains text 'x'], doc('db')[contains-token(@b, 'x')]
    final Expr last = exprs[el - 1];
    if(!cc.dynamic && (last instanceof FTContains || Function.CONTAINS_TOKEN.is(last) ||
        last instanceof final CmpG cmp && Function.TOKENIZE.is(cmp.exprs[0]))) return this;

    final QuerySupplier<Expr> createRoot = () ->
      this instanceof Step ? ((Path) root).removePredicate(cc) :
      el > 1 ? Filter.get(cc, info, root, Arrays.copyOfRange(exprs, 0, el - 1)) : root;
    final QueryFunction<Expr, Expr> createSimpleMap = rhs ->
      SimpleMap.get(cc, info, createRoot.get(), rhs);
    final boolean nodes = rst.type instanceof NodeType;
    final QueryBiFunction<Expr, Boolean, Expr> createExpr = (rhs, compare) ->
      rhs instanceof ContextValue  ? createRoot.get() :
      rhs instanceof Path && nodes ? Path.get(cc, info, createRoot.get(), rhs) :
      compare                      ? createSimpleMap.apply(rhs) : this;

    if(nodes) {
      // rewrite to path: root[path] → root/path
      final Expr expr = createExpr.apply(last, false);
      if(expr != this) return expr;
    } else if(ebv) {
      return this;
    }

    // rewrite to general comparison
    // a[. = 'x']          → a = 'x'
    // a[@id eq 'id1']     → a/@id = 'id1'
    // a[text() = data(.)] → skip: right operand must not depend on context
    // a[b eq ('a', 'b')]  → skip: an error must be raised as right operand yields a sequence
    if(last instanceof final Cmp cmp) {
      final Expr op1 = cmp.exprs[0], op2 = cmp.exprs[1];
      final SeqType st1 = op1.seqType(), st2 = op2.seqType();
      final Type type1 = st1.atomType(), type2 = st2.atomType();
      if((cmp instanceof CmpG || cmp instanceof CmpV &&
          st1.atomOcc().max <= 1 && st2.atomOcc().max <= 1 && (
        type1 == type2 && type1.atomic() == type1 && type1 != BasicType.ANY_ATOMIC_TYPE ||
        type1.isStringOrUntyped() && type2.isStringOrUntyped()
      )) && !op2.has(Flag.CTX)) {
        final Expr expr = createExpr.apply(op1, true);
        if(expr != this) return new CmpG(cmp.info, expr, op2, cmp.cmpOp()).optimize(cc);
      }
    }

    // rewrite to range comparison (general comparisons may already have been rewritten)
    // a[. > 5]      → a > 5
    // a[text() > 5] → a/text() > 5
    if(last instanceof final CmpRange cmp) {
      final Expr expr = createExpr.apply(cmp.expr, true);
      if(expr != this) return cmp.with(expr, cc);
    }

    // rewrite to contains text expression (right operand must not depend on context):
    // a[. contains text 'x'] → a contains text 'x'
    // a[text() contains text 'x'] → a/text() contains text 'x'
    if(last instanceof final FTContains cmp) {
      final FTExpr ftexpr = cmp.ftexpr;
      if(!ftexpr.has(Flag.CTX)) {
        final Expr expr = createExpr.apply(cmp.expr, true);
        if(expr != this) return new FTContains(expr, ftexpr, cmp.info).optimize(cc);
      }
    }

    // rewrite to simple map: $node[string()] → $node ! string()
    if(rst.zeroOrOne()) return createSimpleMap.apply(last);

    return this;
  }

  /**
   * Checks if the last predicate always yields a result for a non-empty input sequence.
   * @return result of check
   */
  public final boolean keepsResults() {
    final int el = exprs.length;
    if(el == 0) return false;
    final Expr last = exprs[el - 1];
    // E[1], E[position() <= 2]
    if(last instanceof final IntPos pos) return pos.min == 1;
    // E[last()]
    return last instanceof final Pos pos && Function.LAST.is(pos.expr);
  }

  /**
   * Checks if at least one of the predicates may be positional.
   * @return result of check
   */
  public final boolean mayBePositional() {
    return Checks.any(exprs, Arr::mayBePositional);
  }

  @Override
  public boolean inlineable(final InlineContext ic) {
    return Checks.all(exprs, ic::focusInlineable);
  }

  /**
   * Adds a string representation of the root part of the expression.
   * @param qs query string builder
   */
  protected abstract void rootToString(QueryString qs);

  @Override
  public final void toString(final QueryString qs) {
    rootToString(qs);
    for(final Expr expr : exprs) qs.braced("[", expr, "]");
  }
}
