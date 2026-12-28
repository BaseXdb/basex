package org.basex.query.expr;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;
import static org.basex.query.func.Function.*;
import static org.basex.query.parse.Keyword.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.func.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Checks the argument expression's result type.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class TypeCheck extends Single {
  /** Name of the checked variable (can be {@code null}). */
  private final QNm name;
  /** Cardinality check. */
  private boolean cardinality;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param expr expression to be promoted
   * @param seqType target type
   */
  public TypeCheck(final InputInfo info, final Expr expr, final SeqType seqType) {
    this(info, expr, seqType, null);
  }

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param expr expression to be promoted
   * @param seqType target type
   * @param name name of the checked variable (can be {@code null})
   */
  public TypeCheck(final InputInfo info, final Expr expr, final SeqType seqType, final QNm name) {
    super(info, expr, seqType);
    this.name = name;
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    // debugger: static errors are raised by the checkpoint as well
    if(expr instanceof Checkpoint) return expr.inlineTypeCheck(this, cc);

    SeqType st = seqType();
    final Type type = st.type;
    final boolean atomic = type.instanceOf(BasicType.ANY_ATOMIC_TYPE);

    if(atomic && !(expr instanceof Value && cc.largeResult(expr))) {
      // data(E) coerce as xs:int → E coerce as xs:int
      expr = expr.simplifyFor(Simplify.DATA, cc);
    }
    if((ZERO_OR_ONE.is(expr) || EXACTLY_ONE.is(expr) || ONE_OR_MORE.is(expr)) &&
        st.occ.instanceOf(expr.seqType().occ) &&
        expr.arg(0).seqType().coercedOcc(type) == Occ.EXACTLY_ONE) {
      // exactly-one(ITEM) coerce as item() → ITEM coerce as item()
      // the argument must not adopt the cardinality, which is still to be checked
      expr = cc.replaceWith(expr, expr.arg(0), false);
    }
    // coerced closure: adopt the target signature, or refine the parameter types
    //   fn($a) { $a + 1 } coerce as fn(xs:int) as item()* → $a is typed as xs:int in the body
    if(expr instanceof final Closure cl && type.deref() instanceof final FuncType ft &&
        ft.argTypes != null) {
      expr = cl.coerceFunc(ft, cc);
    }

    final SeqType et = expr.seqType();
    cardinality = et.with(st.occ).instanceOf(st);

    // refine type check (atomized input, or JNodes replaced with their values, may change the size)
    final Occ iocc = et.coercedOcc(type), occ = et.occ.multiply(iocc);
    final boolean one = iocc == Occ.EXACTLY_ONE;
    final SeqType it = atomic ? SeqType.get(et.type.atomicOrAny(), occ) :
      one ? et : SeqType.get(type, occ);
    // occurrence indicator:
    //   exactly-one/one-or-more → exactly-one
    final Occ nocc = it.occ.intersect(st.occ);
    // raise static error if no intersection is possible:
    //   () coerce as item()
    if(nocc == null) {
      // xs:error is a subtype of every type; its occurrence indicator must not trigger an error
      //   fn:error() coerce as empty-sequence()
      if(et.instanceOf(st)) {
        cc.info(info, OPTTYPE_X_X, st, expr);
        return expr;
      }
      throw typeError(expr, st, name, info);
    }
    // refine result type:
    //   INTEGERS coerce as item() → INTEGERS coerce as xs:integer
    //   ARRAY(xs:integer) coerce as xs:decimal* → ARRAY coerce as xs:integer*
    final SeqType rst = it.with(st.occ);
    if(rst.instanceOf(st)) st = rst;
    // adopt the refined return type of a coerced function:
    //   CLOSURE coerce as fn(item()*) as item()* → refined return type of CLOSURE
    else if(st.type.deref() instanceof final FuncType ft && ft.argTypes != null &&
        et.type instanceof final FuncType eft && eft.refinedType.instanceOf(ft.refinedType)) {
      st = SeqType.get(ft.withRefinedType(eft.refinedType), st.occ);
    }
    // adopt result size and data reference from input expression
    final Expr dataExpr = type.instanceOf(NodeType.XNODE) ? expr : null;
    final long size = one && it.occ == st.occ ? expr.size() : -1;
    // keep occurrence if non-empty input atomizes to empty (empty-sequence() would skip coercion)
    exprType.assign(st, nocc == Occ.ZERO && !et.zero() ? st.occ : nocc, size).data(dataExpr);

    final SeqType nst = st;

    // remove redundant type check
    if(expr instanceof final TypeCheck tc && st.instanceOf(et) && !st.zero()) {
      // (E coerce as xs:integer) coerce as xs:int → E coerce as xs:int
      // empty-sequence() must be preserved, as it does not atomize its input
      return cc.replaceWith(this, () -> new TypeCheck(info, tc.expr, nst, name).optimize(cc));
    }

    // skip check if return type is correct
    if(et.instanceOf(st)) {
      // (1, 3) coerce as xs:integer* → (1, 3)
      cc.info(info, OPTTYPE_X_X, st, expr);
      return expr;
    }

    // raise static error if a closure can never be coerced:
    //   fn() { 1 } coerce as xs:integer
    if(expr instanceof final Closure cl) checkClosure(cl);

    // pre-evaluate; embedded function items are coerced with the compilation context
    if(expr instanceof final Value value && cc.evaluable(value, st)) {
      return cc.replaceWith(this, () -> nst.coerce(value, cc.qc, info, name, cc));
    }

    // push type check inside expression
    final Expr checked = cc.nest(() -> expr.inlineTypeCheck(this, cc), ex ->
      cc.info(info, OPTTYPEMOVE_X_X, nst, ex));
    return checked != null ? checked : this;
  }

  /**
   * Raises an error if the specified closure can never be coerced to the target type.
   * @param cl closure
   * @throws QueryException query exception
   */
  private void checkClosure(final Closure cl) throws QueryException {
    final SeqType st = seqType();
    final Type type = st.type.deref();
    if(type.instanceOf(BasicType.ANY_ATOMIC_TYPE)) throw atomizeError(cl, name, info);
    if(type instanceof final FuncType ft) {
      final int arity = cl.arity();
      if(ft.argTypes != null && ft.argTypes.length < arity) {
        throw arityError(cl, arity, ft.argTypes.length, true, cl.info());
      }
    } else if(!(type instanceof ChoiceItemType)) {
      throw typeError(cl, st, name, info);
    }
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Value value = expr.value(qc);
    final SeqType st = seqType();

    // only check occurrence indicator
    if(cardinality) {
      if(!st.occ.check(value.size())) throw typeError(value, st, name, info);
      return value;
    }
    // ignore type of result returned by tail call function
    return qc.stack.tailCall() ? value : st.coerce(value, qc, info, name, null);
  }

  @Override
  public Expr simplifyFor(final Simplify mode, final CompileContext cc) throws QueryException {
    return simplifyForCast(mode, cc);
  }

  /**
   * Creates an expression that checks the given expression's return type.
   * @param ex expression to check
   * @param cc compilation context
   * @return resulting expression, or {@code null} if no type check is necessary
   */
  public Expr check(final Expr ex, final CompileContext cc) {
    return check(ex, seqType(), cc);
  }

  /**
   * Creates an expression that checks the given expression against the given type.
   * @param ex expression to check
   * @param st sequence type
   * @param cc compilation context
   * @return resulting expression, or {@code null} if no type check is necessary
   */
  public Expr check(final Expr ex, final SeqType st, final CompileContext cc) {
    return ex.seqType().instanceOf(st) ? null : get(info, ex, st, name, cc);
  }

  /**
   * Creates an optimized type check, or an error if the check is known to fail.
   * @param info input info (can be {@code null})
   * @param expr expression to check
   * @param st sequence type
   * @param name name of the checked variable (can be {@code null})
   * @param cc compilation context
   * @return resulting expression
   */
  public static Expr get(final InputInfo info, final Expr expr, final SeqType st, final QNm name,
      final CompileContext cc) {
    try {
      return new TypeCheck(info, expr, st, name).optimize(cc);
    } catch(final QueryException ex) {
      // the checked expression may never be evaluated: raise the error at runtime
      return cc.error(expr, ex);
    }
  }

  @Override
  public boolean results(final Checks<Expr> test) {
    return test.ok(expr);
  }

  @Override
  public boolean vacuous() {
    return false;
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    return super.accept(visitor) && visitor.declared(seqType());
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    final TypeCheck ex = copyType(new TypeCheck(info, expr.copy(cc, vm), seqType(), name));
    ex.cardinality = cardinality;
    return ex;
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final TypeCheck tc && seqType().eq(tc.seqType()) &&
        super.equals(obj);
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this, TO, seqType()), expr);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.open().token(expr).token(COERCE).token(AS).token(seqType()).close();
  }
}
