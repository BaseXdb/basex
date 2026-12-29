package org.basex.query.value.item;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;

import java.util.*;
import java.util.function.*;

import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.ann.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.parse.*;
import org.basex.query.scope.*;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Function item.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class FuncItem extends FItem implements Scope {
  /** Function expression. */
  public final Expr expr;

  /** Parameters. */
  private final Var[] params;
  /** Annotations. */
  private final AnnList anns;
  /** Size of the stack frame needed for this function. */
  private final int stackSize;
  /** Input information (can be {@code null}). */
  private final InputInfo info;
  /** Function name (can be {@code null}). */
  private final QNm name;
  /** Query focus (can be {@code null}). */
  private final QueryFocus focus;
  /** Indicates if the query focus is neither accessed nor modified. */
  private final boolean simple;
  /** Updating flag, computed on demand (0: unknown, 1: no, 2: yes). */
  private byte updating;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param expr function body
   * @param params parameters
   * @param anns function annotations
   * @param type function type
   * @param stackSize stack-frame size
   * @param name function name (can be {@code null})
   */
  public FuncItem(final InputInfo info, final Expr expr, final Var[] params, final AnnList anns,
      final FuncType type, final int stackSize, final QNm name) {
    this(info, expr, params, anns, type, stackSize, name, null);
  }

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param expr function body
   * @param params parameters
   * @param anns function annotations
   * @param type function type
   * @param stackSize stack-frame size
   * @param name function name (can be {@code null})
   * @param focus query focus (can be {@code null})
   */
  public FuncItem(final InputInfo info, final Expr expr, final Var[] params, final AnnList anns,
      final FuncType type, final int stackSize, final QNm name, final QueryFocus focus) {
    this(info, expr, params, anns, type, stackSize, name, focus, !expr.has(Flag.CTX));
  }

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param expr function body
   * @param params parameters
   * @param anns function annotations
   * @param type function type
   * @param stackSize stack-frame size
   * @param name function name (can be {@code null})
   * @param focus query focus (can be {@code null})
   * @param simple indicates if the query focus is neither accessed nor modified by the body
   */
  public FuncItem(final InputInfo info, final Expr expr, final Var[] params, final AnnList anns,
      final FuncType type, final int stackSize, final QNm name, final QueryFocus focus,
      final boolean simple) {
    super(type);
    this.info = info;
    this.expr = expr;
    this.params = params;
    this.anns = anns;
    this.stackSize = stackSize;
    this.name = name;
    this.focus = simple ? null : focus;
    this.simple = simple;
  }

  @Override
  public Value copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    // templates have no function items, as their bodies may refer to declarations
    if(cc.decls != null) throw Util.notExpected(this);
    return this;
  }

  @Override
  public int arity() {
    return params.length;
  }

  @Override
  public QNm funcName() {
    return name;
  }

  @Override
  public QNm paramName(final int ps) {
    return params[ps].name;
  }

  @Override
  public String paramString() {
    return XQFunctionExpr.paramString(this, a -> false);
  }

  @Override
  public String funcIdentity() {
    final QNm qnm = funcName();
    final TokenBuilder tb = new TokenBuilder();
    tb.add(qnm != null ? qnm.prefixId() : Keyword.FN).add('#').addInt(arity());
    if(focus != null || qnm == null) tb.add('-').addInt(hashCode());
    return tb.toString();
  }

  @Override
  public AnnList annotations() {
    return anns;
  }

  @Override
  public FuncItem materialize(final Predicate<Data> test, final boolean funcs, final InputInfo ii,
      final QueryContext qc) throws QueryException {
    if(!funcs) throw BASEX_FUNCTION_X.get(info(ii), this);
    final Set<Value> copies = Collections.newSetFromMap(new IdentityHashMap<>());
    final FuncItem func = closure(test, copies, ii, qc);
    TransferVisitor.check(func, test, copies, info(ii));
    return func;
  }

  /**
   * Returns a function item in which the captured values and the captured query focus are
   * materialized.
   * @param test test for data references that can be shared
   * @param copies set to which the materialized values are added
   * @param ii input info (can be {@code null})
   * @param qc query context
   * @return function item, or this item if nothing needed to be rewritten
   * @throws QueryException query exception
   */
  private FuncItem closure(final Predicate<Data> test, final Set<Value> copies,
      final InputInfo ii, final QueryContext qc) throws QueryException {

    final TypeCheck check = expr instanceof final TypeCheck tc ? tc : null;
    final Expr body = check != null ? check.expr : expr;
    // captured values: closures, call operands (coercions, partial applications)
    final Expr mat = switch(body) {
      case final ClosureBody closure -> closure.materialize(test, copies, ii, qc);
      case final DynFuncCall call -> call.materialize(test, copies, ii, qc);
      default -> body;
    };
    final Expr copy = mat == body ? expr :
      check != null ? new TypeCheck(info, mat, check.seqType()) : mat;

    QueryFocus qf = null;
    if(!simple && focus != null && focus.value != null) {
      final Value value = focus.value.materialize(test, true, ii, qc);
      if(value != focus.value) {
        copies.add(value);
        qf = focus.copy();
        qf.value = value;
      }
    }

    if(copy == expr && qf == null) return this;
    return new FuncItem(info, copy, params, anns, funcType(), stackSize, name,
        qf != null ? qf : focus, simple);
  }

  /**
   * Returns the query focus that was captured when this function item was created.
   * @return query focus (can be {@code null})
   */
  public QueryFocus focus() {
    return focus;
  }

  @Override
  public void refineType(final Expr exp) {
    final Type tp = funcType().intersect(exp.seqType().type);
    if(tp instanceof FuncType) type = tp;
  }

  @Override
  public Value invokeInternal(final QueryContext qc, final InputInfo ii, final Value[] args)
      throws QueryException {
    return qc.invoke(params, args, true, expr, simple, focus);
  }

  @Override
  public int stackFrameSize() {
    return stackSize;
  }

  @Override
  boolean updating() {
    if(updating == 0) {
      updating = (byte) (anns.contains(Annotation.UPDATING) || expr.has(Flag.UPD) ? 2 : 1);
    }
    return updating == 2;
  }

  /**
   * Indicates if the query focus is left untouched by the function body.
   * @return result of check
   */
  public boolean simple() {
    return simple;
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    return visitor.funcItem(this);
  }

  @Override
  public boolean visit(final ASTVisitor visitor) {
    return visitor.declared(params) && expr.accept(visitor);
  }

  @Override
  public Object toJava() {
    return this;
  }

  @Override
  public Expr inline(final Expr[] exprs, final boolean unlimited, final CompileContext cc)
      throws QueryException {
    if(!cc.inlineable(anns, expr, unlimited) || expr.has(Flag.CTX)) return null;
    // fn($x) { $x * 2 }(E) → let $x := E return $x * 2
    return cc.nest(() -> cc.inline(params, exprs, null, expr, null, info), ex ->
      cc.info(info, QueryText.OPTINLINE_X, this));
  }

  @Override
  public Value atomValue(final QueryContext qc, final InputInfo ii) throws QueryException {
    throw atomizeError(this, null, info);
  }

  @Override
  public Item atomItem(final QueryContext qc, final InputInfo ii) throws QueryException {
    throw atomizeError(this, null, info);
  }

  @Override
  public byte[] string(final InputInfo ii) throws QueryException {
    throw atomizeError(this, null, info);
  }

  @Override
  public boolean deepEqual(final Item item, final DeepEqual deep) throws QueryException {
    if(this == item) return true;
    if(!(item instanceof final FuncItem func) || !Var.equalTypes(params, func.params) ||
        deep == null && (!Objects.equals(name, func.name) ||
        !Objects.equals(funcType().declType, func.funcType().declType))) return false;
    // same body, and same captured focus if either body accesses the context
    final Expr body = body(), fbody = func.body();
    return bodyEqual(body, fbody, deep) && (simple && func.simple || focusEqual(func, body, deep));
  }

  /**
   * Checks if the bodies of two function items are equal.
   * @param body first function body
   * @param fbody second function body
   * @param deep comparator (can be {@code null})
   * @return result of check
   * @throws QueryException query exception
   */
  private static boolean bodyEqual(final Expr body, final Expr fbody, final DeepEqual deep)
      throws QueryException {
    if(deep != null) {
      // captured values are compared with deep equality: bound in a closure, or inlined
      if(body instanceof final ClosureBody closure) return closure.deepEqual(fbody, deep);
      if(body instanceof final Value value && fbody instanceof final Value fvalue)
        return deep.equal(value, fvalue);
    }
    return body.equals(fbody);
  }

  /**
   * Checks if the focus components that are accessed by the body of two function items are
   * deep-equal.
   * @param func second function item
   * @param body function body
   * @param deep comparator (can be {@code null})
   * @return result of check
   * @throws QueryException query exception
   */
  private boolean focusEqual(final FuncItem func, final Expr body, final DeepEqual deep)
      throws QueryException {
    final QueryFocus qf1 = focus, qf2 = func.focus;
    if(qf1 == null || qf2 == null) return qf1 == qf2;
    // fn:last and fn:position require a context value, but access only its size or position
    final boolean lst = LAST.is(body);
    if(lst || POSITION.is(body)) return (qf1.value == null) == (qf2.value == null) &&
        (lst ? qf1.size == qf2.size : qf1.pos == qf2.pos);
    // position and size are relevant if the body performs positional access
    if(body.has(Flag.POS) && (qf1.pos != qf2.pos || qf1.size != qf2.size)) return false;
    final Value v1 = qf1.value, v2 = qf2.value;
    return v1 == null || v2 == null ? v1 == v2 : deep != null ? deep.equal(v1, v2) : v1.equals(v2);
  }

  /**
   * Returns the function body: if this item is a function reference that has not been inlined,
   * the body of the referenced function is returned.
   * @return function body
   */
  public Expr body() {
    if(expr instanceof final StaticFuncCall call) {
      final StaticFunc sf = call.func();
      final int pl = params.length;
      if(sf != null && sf.expr != null && call.exprs.length == pl) {
        int p = pl;
        while(--p >= 0 && call.exprs[p] instanceof final VarRef ref && ref.var == params[p]);
        if(p == -1) return sf.expr;
      }
    }
    return expr;
  }

  /**
   * Returns the position of the parameter that is returned unchanged by this function.
   * @param argTypes argument types
   * @return position (starting with 0), or {@code -1} if arguments are coerced or processed
   */
  public int returnedParam(final SeqType... argTypes) {
    if(!(expr instanceof final VarRef ref) || params.length > argTypes.length) return -1;
    for(int p = params.length; --p >= 0;) {
      if(!argTypes[p].instanceOf(params[p].declaredType())) return -1;
    }
    return Arrays.asList(params).indexOf(ref.var);
  }

  /**
   * Returns a function for the values of map entries that are returned with unchanged keys.
   * @param kt key type
   * @return function item, or {@code null} if other results are returned or if keys are coerced
   */
  public FuncItem entryValue(final SeqType kt) {
    final Expr body = expr instanceof final ClosureBody closure ? closure.expr : expr;
    return _MAP_ENTRY.is(body) && body.arg(0) instanceof final VarRef ref &&
        Arrays.asList(params).indexOf(ref.var) == 0 &&
        kt.instanceOf(params[0].declaredType()) ? with(body.arg(1)) : null;
  }

  /**
   * Returns a function item with the same parameters and captured values, but another body.
   * @param body function body
   * @return function item
   */
  private FuncItem with(final Expr body) {
    return new FuncItem(info, expr instanceof final ClosureBody closure ? closure.with(body) : body,
        params, anns, funcType(), stackSize, null, focus);
  }

  @Override
  public boolean vacuousBody() {
    final SeqType st = expr.seqType();
    return st != null && st.itemless() && !expr.has(Flag.UPD);
  }

  /**
   * Returns the result of a fold if it does not depend on the iteration.
   * @param input input sequence
   * @param init initial expression
   * @param left indicates if this is a left/right fold
   * @param array indicates if an array is processed
   * @param cc compilation context
   * @return result, or {@code null}
   * @throws QueryException query exception
   */
  public Expr foldResult(final Expr input, final Expr init, final boolean left,
      final boolean array, final CompileContext cc) throws QueryException {

    // fold-left(INPUT, INIT, fn($result, $value) { $result }) → INIT
    final int param = expr instanceof final VarRef vr ? Arrays.asList(params).indexOf(vr.var) : -1;
    if(param == (left ? 0 : 1)) return init;

    if(input.seqType().oneOrMore()) {
      // fold-left(INPUT, INIT, fn($result, $value) { VALUE }) → VALUE
      if(!array && expr instanceof Value) return expr;
      // fold-left(INPUT, INIT, fn($result, $value) { $value }) → foot($value)
      if(param == (left ? 1 : 0)) return cc.function(
          left ? array ? _ARRAY_FOOT : FOOT : array ? _ARRAY_HEAD : HEAD, info, input);
    }
    return null;
  }

  /**
   * Returns a condition that indicates if an unchanged fold result will not change anymore.
   * @param r index of the result parameter
   * @return function item with the exit condition, or {@code null}
   */
  public FuncItem foldExit(final int r) {
    if(r >= params.length) return null;

    final Var result = params[r];
    final Predicate<Expr> isResult = ex -> ex instanceof final VarRef vr &&
        vr.var.equals(result);

    final Expr body = expr instanceof final ClosureBody closure ? closure.expr : expr;
    Expr exit = null;
    if(body instanceof final If iff && !iff.cond.has(Flag.NDT) &&
        !Checks.any(params, param -> param != result && iff.cond.uses(param))) {
      // checks if a branch returns the unchanged result
      final BiPredicate<Expr, CmpOp> keeps = (branch, op) -> {
        if(isResult.test(branch)) return true;
        if(!(iff.cond instanceof final CmpG cmp) || cmp.cmpOp() != op) return false;
        final Expr op1 = cmp.arg(0), op2 = cmp.arg(1);
        final SeqType st1 = op1.seqType();
        // strings: restrict to codepoint collation (value equality must imply identity)
        return isResult.test(op1) && op2 instanceof Item && op2.equals(branch) &&
            st1.eq(op2.seqType()) && (st1.instanceOf(Types.DECIMAL_O) ||
            st1.instanceOf(Types.STRING_O) && cmp.defaultCollation() == null);
      };
      if(keeps.test(iff.arg(0), CmpOp.EQ)) {
        // if(COND) then $result else ACTION → exit on COND
        // if($result = ITEM) then ITEM else ACTION → exit on COND
        exit = iff.cond;
      } else if(keeps.test(iff.arg(1), CmpOp.NE)) {
        // if(COND) then ACTION else $result → exit on not(COND)
        // if($result != ITEM) then ACTION else ITEM → exit on not(COND)
        exit = NOT.get(info, iff.cond);
      }
    } else if(body instanceof final Logical logical && !logical.has(Flag.NDT)) {
      // $result or  ACTION → exit on $result
      // $result and ACTION → exit on not($result)
      if(Checks.any(logical.exprs, isResult::test)) {
        final VarRef ref = new VarRef(info, result);
        exit = logical instanceof Or ? ref : NOT.get(info, ref);
      }
    } else if(body instanceof final Otherwise otherwise && isResult.test(otherwise.exprs[0])) {
      // $result otherwise ACTION → exit on exists($result)
      exit = EXISTS.get(info, otherwise.exprs[0]);
    }
    return exit != null ? with(exit) : null;
  }

  /**
   * Checks if a fold result will not change anymore once it is empty.
   * @param r index of the result parameter
   * @param cc compilation context
   * @return result of check
   */
  public boolean foldExitOnEmpty(final int r, final CompileContext cc) {
    if(r >= params.length || params[r].seqType().oneOrMore() ||
        expr.has(Flag.NDT, Flag.UPD, Flag.CTX)) return false;

    // ACTION yields () for $result := ()
    final InlineContext ic = new InlineContext(params[r], Empty.VALUE, cc);
    final Expr copy = expr.copy(cc, new IntObjectMap<>());
    try {
      return ic.inlineable(copy) && ic.inline(copy) == Empty.VALUE;
    } catch(final QueryException ignore) {
      // ACTION raises an error for $result := ()
      return false;
    }
  }

  @Override
  public FuncItem refineFunc(final CompileContext cc, final SeqType... argTypes)
      throws QueryException {
    // skip refinement if argument types are missing, or if no type can be narrowed
    if(!Var.narrows(params, argTypes)) return this;
    final int arity = arity();

    // select more specific types arguments and return types
    final FuncType oldType = funcType();
    final SeqType[] oldArgTypes = oldType.argTypes, newArgTypes = new SeqType[arity];
    for(int a = 0; a < arity; a++) {
      final SeqType at = argTypes[a], oat = oldArgTypes[a];
      newArgTypes[a] = at.instanceOf(oat) ? at : oat;
    }
    final FuncType newType = FuncType.get(oldType.declType, newArgTypes);
    // coerce to refined function type
    final FuncItem fitem = (FuncItem) coerceTo(newType, cc.qc, cc, info);
    if(fitem == this) return this;

    // drop redundant type checks, adopt the refined types
    final Var[] vars = fitem.params;
    for(int a = 0; a < arity; a++) {
      final SeqType vt = vars[a].declType;
      if(vt != null && argTypes[a].instanceOf(vt)) vars[a].refineType(argTypes[a], cc);
    }
    return fitem;
  }

  @Override
  public InputInfo info() {
    return info;
  }

  @Override
  public String description() {
    return Keyword.FUNCTION + " " + Keyword.ITEM;
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this, QueryText.NAME, name == null ? null : name.prefixId()),
        params, expr);
  }

  @Override
  public void toString(final QueryString qs) {
    if(qs.error() && name != null) {
      qs.token(funcLabel());
    } else {
      if(name != null) qs.concat("(: ", funcLabel(), " :)");
      qs.token(anns).token(Keyword.FN).params(params);
      qs.token(Keyword.AS).token(funcType().refinedType).brace(expr);
    }
  }
}
