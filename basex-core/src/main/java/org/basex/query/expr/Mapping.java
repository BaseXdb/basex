package org.basex.query.expr;

import static org.basex.query.QueryText.*;

import java.util.function.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;

/**
 * Mapping expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class Mapping extends Arr {
  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param seqType sequence type
   * @param exprs expressions
   */
  Mapping(final InputInfo info, final SeqType seqType, final Expr... exprs) {
    super(info, seqType, exprs);
  }

  @Override
  public final void checkUp() throws QueryException {
    final int el = exprs.length;
    for(int e = 0; e < el - 1; e++) checkNoUp(exprs[e]);
    exprs[el - 1].checkUp();
  }

  @Override
  public final Expr compile(final CompileContext cc) throws QueryException {
    final int el = exprs.length;
    final boolean items = items();
    for(int e = 0; e < el; e++) {
      final Expr expr = cc.compileOrError(exprs[e], e == 0);
      if(e == 0) cc.pushFocus(expr, items);
      else cc.updateFocus(expr, items);
      exprs[e] = expr;
    }
    cc.removeFocus();
    return optimize(cc);
  }

  /**
   * Indicates if the expression maps items or values.
   * @return result of check
   */
  abstract boolean items();

  @Override
  public final Expr simplifyFor(final Simplify mode, final CompileContext cc)
      throws QueryException {

    // do not simplify nondeterministic operands, in order to preserve side effects
    if(Checks.any(exprs, ex -> ex.has(Flag.NDT))) return this;

    return cc.simplify(this, () -> {
      final int el = exprs.length;
      final Expr last = exprs[el - 1];
      if(!mode.conditional()) {
        // distinct-values(@id ! data()) → distinct-values(@id)
        final boolean items = items();
        final Expr sx = cc.get(exprs[el - 2], items, () -> last.simplifyFor(mode, cc));
        if(sx != last) {
          final Expr[] ops = exprs.clone();
          ops[el - 1] = sx;
          final Expr expr = items ? SimpleMap.get(cc, info, ops) : Pipeline.get(cc, info, ops);
          if(expr != this) return expr;
        }
      }
      return simplifyEbv(mode, cc);
    }, mode);
  }

  /**
   * Simplifies the expression for EBV and predicate checks.
   * @param mode mode of simplification
   * @param cc compilation context
   * @return simplified or original expression
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  Expr simplifyEbv(final Simplify mode, final CompileContext cc) throws QueryException {
    return this;
  }

  @Override
  public final boolean has(final Flag... flags) {
    // Context dependency, positional access: only check first expression.
    // Examples: . ! abc, position() ! a
    return Flag.CTX.oneOf(flags) && exprs[0].has(Flag.CTX) ||
           Flag.POS.oneOf(flags) && exprs[0].has(Flag.POS) ||
           super.has(Flag.remove(flags, Flag.POS, Flag.CTX));
  }

  @Override
  public final boolean accept(final ASTVisitor visitor) {
    // first operand is evaluated in the outer focus
    if(!exprs[0].accept(visitor)) return false;
    visitor.enterFocus();
    boolean more = true;
    final int el = exprs.length;
    for(int e = 1; e < el && more; e++) more = exprs[e].accept(visitor);
    visitor.exitFocus();
    return more;
  }

  @Override
  public final VarUsage count(final Var var) {
    VarUsage uses = exprs[0].count(var);
    // variable reference: check remaining operands
    if(var != null) {
      final boolean items = items();
      final int el = exprs.length;
      for(int e = 1; e < el && uses != VarUsage.MORE_THAN_ONCE; e++) {
        // E -> ($a) ...single usage
        // E ! ($a)  ...multiple usages
        final VarUsage vu = exprs[e].count(var);
        if(vu != VarUsage.NEVER) uses = items ? VarUsage.MORE_THAN_ONCE : uses.plus(vu);
      }
    }
    return uses;
  }

  @Override
  public final boolean inlineable(final InlineContext ic) {
    final int el = exprs.length;
    for(int e = 1; e < el; e++) {
      if(!ic.focusInlineable(exprs[e])) return false;
    }
    return exprs[0].inlineable(ic);
  }

  @Override
  public final Expr inline(final InlineContext ic) throws QueryException {
    boolean changed = false, refined = false;
    final CompileContext cc = ic.cc;
    final int el = exprs.length;
    final boolean items = items();
    InlineContext focus = null;
    for(int e = 0; e < el; e++) {
      // context inlining: only consider first expression
      final boolean inline = e == 0 || ic.var != null;
      if(!inline && !refined) break;

      final Expr expr = exprs[e];
      final SeqType st = expr.seqType();
      Expr inlined = null;
      try {
        if(inline) inlined = expr.inline(ic);
        // refined focus type: re-optimize context references
        if(refined) {
          if(focus == null) focus = InlineContext.focus(info, cc);
          final Expr ex = focus.inlineOrNull(inlined != null ? inlined : expr);
          if(ex != null) inlined = ex;
        }
      } catch(final QueryException ex) {
        // replace original expression with error
        inlined = cc.error(expr, ex);
      }
      if(inlined != null) {
        exprs[e] = inlined;
        changed = true;
      } else {
        inlined = expr;
      }
      refined = ic.refocus(expr, st, inlined, items);
      if(e == 0) cc.pushFocus(inlined, items);
      else cc.updateFocus(inlined, items);
    }
    cc.removeFocus();

    return changed ? optimize(cc) : null;
  }

  @Override
  public final void markTailCalls(final CompileContext cc) {
    final int el = exprs.length - 1;
    if(items()) {
      for(int e = 0; e < el; e++) {
        if(!exprs[e].seqType().zeroOrOne()) return;
      }
    }
    exprs[el].markTailCalls(cc);
  }

  @Override
  public final boolean results(final Checks<Expr> test) {
    return test.ok(exprs[exprs.length - 1]);
  }

  /**
   * Merges adjacent operands.
   * @param cc compilation context
   * @return resulting expressions or {@code null}
   * @throws QueryException query exception
   */
  final Expr[] merge(final CompileContext cc) throws QueryException {
    // operands may be changed in place
    final String old = cc.string(this);
    final boolean items = items();
    return cc.nest(() -> {
      final int el = exprs.length;
      final ExprList list = new ExprList(el).add(exprs[0]);

      boolean pushed = false, single = true;
      try {
        for(int e = 1; e < el; e++) {
          // positional operands refer to the results of all preceding operands
          final Expr merged = !single && exprs[e].has(Flag.POS) ? null :
            merge(list.peek(), exprs[e], cc);
          if(merged != null) {
            list.set(list.size() - 1, merged);
          } else {
            single &= list.peek().seqType().zeroOrOne();
            list.add(exprs[e]);
          }
          if(list.size() > 1) {
            final Expr expr = list.get(list.size() - 2);
            if(pushed) {
              cc.updateFocus(expr, items);
            } else {
              cc.pushFocus(expr, items);
              pushed = true;
            }
          }
        }
      } finally {
        if(pushed) cc.removeFocus();
      }

      // remove context value references (ignore first expression): (1 to 10) ! . → (1 to 10)
      for(int n = list.size() - 1; n > 0; n--) {
        if(list.get(n) instanceof ContextValue) list.remove(n);
      }
      return list.size() == el ? null : list.finish();
    }, merged -> cc.info(info, OPTMERGE_X_X_X, (Supplier<?>) this::description, old,
      (Supplier<?>) () -> new QueryString().tokens(merged, items ? " ! " : " -> ",
        !items && merged.length > 1)));
  }

  /**
   * Inlines an expression into the next operand.
   * @param expr expression to inline
   * @param next target expression
   * @param cc compilation context
   * @return resulting expression or {@code null}
   */
  static Expr inline(final Expr expr, final Expr next, final CompileContext cc) {
    /* inline values:
     *   'a' ! (. = 'a') → 'a'  = 'a'
     *   map { } ! ?*    → map { }?*
     *   123 ! number()  → number(123)
     * inline context reference
     *   . ! number() = 2 → number() = 2
     * inline variable references
     *   $a ! (. + .) → $a + $a
     * inline any other expression
     *   ($a + $b) ! (. * 2) → ($a + $b) * 2
     *   ($n + 2) ! abs(.)   → abs($n + 2)
     * values
     *   (<X/>, <Y/>) -> count(.) → count((<X/>, <Y/>))
     * skip positional access and higher-order functions
     *   <X/> ! function-lookup#2(xs:QName('fn:name'), 0)()
     *   <X/> ! last#0()
     */
    if(!next.has(Flag.POS, Flag.HOF)) {
      final InlineContext ic = new InlineContext(null, expr, cc);
      if(ic.inlineable(next)) {
        try {
          return ic.inline(next);
        } catch(final QueryException ex) {
          // replace original expression with error
          return cc.error(next, ex);
        }
      }
    }
    return null;
  }

  /**
   * Tries to merge two adjacent map operands.
   * @param expr first operand
   * @param next second operand
   * @param cc compilation context
   * @return new expression or {@code null}
   * @throws QueryException query exception
   */
  abstract Expr merge(Expr expr, Expr next, CompileContext cc) throws QueryException;
}
