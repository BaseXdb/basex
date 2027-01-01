package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;
import static org.basex.query.parse.Keyword.*;

import java.util.*;
import java.util.function.*;

import org.basex.core.locks.*;
import org.basex.query.*;
import org.basex.query.ann.*;
import org.basex.query.expr.*;
import org.basex.query.scope.*;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * A static user-defined function.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class StaticFunc extends StaticDecl implements XQFunction {
  /** Parameters. */
  public final Var[] params;
  /** Default expressions (entries can be {@code null} references). */
  final Expr[] defaults;
  /** Minimum number of arguments. */
  final int min;
  /** Updating flag. */
  final boolean updating;
  /** Memoization flag. */
  private final boolean memo;
  /** Target type of a constructor function for a named item type (can be {@code null}). */
  final SeqType castType;

  /** Indicates if the function body neither accesses nor modifies the query focus. */
  private boolean simple;
  /** Indicates if the function body enforces the declared return type. */
  private boolean checked;
  /** Indicates if constructors can adopt the returned nodes (can be {@code null}). */
  private Boolean fresh;
  /** Indicates if calls can be profiled (external and implicit constructor functions: false). */
  boolean profiled;

  /** Compiled default expressions (entries can be {@code null}). */
  private final CompiledDefault[] dflts;
  /** Cached properties of the default expressions (entries can be {@code null}). */
  private final FlagCache[] dprops;

  /**
   * Default expression with a variable scope of its own.
   * @param expr expression
   * @param scope variable scope
   * @param global global variable for an expression without focus (can be {@code null})
   */
  private record CompiledDefault(Expr expr, VarScope scope, StaticVar global) { }

  /**
   * Function constructor.
   * @param name function name
   * @param declType declared return type (can be {@code null})
   * @param params parameters
   * @param defaults default expressions (entries can be {@code null})
   * @param expr function body (can be {@code null})
   * @param anns annotations
   * @param vs variable scope
   * @param info input info (can be {@code null})
   * @param doc xqdoc string (can be {@code null})
   * @param castType target type of a constructor function for a named item type
   *   (can be {@code null})
   */
  public StaticFunc(final QNm name, final SeqType declType, final Var[] params,
      final Expr[] defaults, final Expr expr, final AnnList anns, final VarScope vs,
      final InputInfo info, final String doc, final SeqType castType) {
    super(name, declType, anns, vs, info, doc);
    this.castType = castType;

    this.params = params;
    this.defaults = defaults;
    this.expr = expr;
    updating = anns.contains(Annotation.UPDATING);
    memo = anns.contains(Annotation._BASEX_MEMO);
    profiled = expr != null && castType == null && !(expr instanceof ShapeConstructor);

    final int dl = defaults.length;
    int mn = dl;
    dflts = new CompiledDefault[dl];
    dprops = new FlagCache[dl];
    for(int d = 0; d < dl; d++) {
      if(defaults[d] != null) {
        final int i = d;
        dprops[d] = new FlagCache(flag -> dflt(i).has(flag));
        mn--;
      }
    }
    min = mn;
  }

  @Override
  public StaticFunc copyDecl(final CompileContext cc) {
    final VarScope vsc = new VarScope();
    cc.pushScope(vsc);
    try {
      final int pl = params.length;
      final Var[] prms = new Var[pl];
      for(int p = 0; p < pl; p++) prms[p] = cc.copy(params[p], null);
      // default expressions are replaced by copyExprs
      final StaticFunc sf = new StaticFunc(name, declType, prms, defaults.clone(), null, anns,
          vsc, info, null, castType);
      sf.doc = doc;
      return sf;
    } finally {
      cc.removeScope();
    }
  }

  @Override
  public void copyExprs(final StaticDecl copy, final CompileContext cc) {
    final StaticFunc sf = (StaticFunc) copy;
    final IntObjectMap<Var> vm = new IntObjectMap<>();
    final int pl = params.length;
    for(int p = 0; p < pl; p++) vm.put(params[p].id, sf.params[p]);
    cc.pushScope(sf.vs);
    try {
      if(expr != null) {
        sf.expr = expr.copy(cc, vm);
        if(compiled) sf.expr.markTailCalls(null);
      }
      for(int d = 0; d < pl; d++) {
        if(defaults[d] != null) sf.defaults[d] = defaults[d].copy(cc, vm);
      }
    } finally {
      cc.removeScope();
    }
    sf.compiled = compiled;
    sf.simple = simple;
    sf.checked = checked;
    sf.profiled = profiled;
  }

  /**
   * Returns a default expression, compiled if available.
   * @param index parameter index
   * @return default expression
   */
  private Expr dflt(final int index) {
    final CompiledDefault cd = dflts[index];
    return cd != null ? cd.expr : defaults[index];
  }

  /**
   * Resets all compiled default expressions.
   */
  void resetDefaults() {
    final int dl = dflts.length;
    for(int d = 0; d < dl; d++) {
      dflts[d] = null;
      if(dprops[d] != null) dprops[d].clear();
    }
  }

  /**
   * Compiles a default expression without knowing the focus of the caller.
   * @param index parameter index
   * @param cc compilation context
   * @return compiled expression
   * @throws QueryException query exception
   */
  Expr compileDefault(final int index, final CompileContext cc) throws QueryException {
    final Expr dflt = defaults[index];
    // recursive references: the default expression is compiled at the outermost call
    if(dflts[index] == null && cc.defaults.add(dflt)) {
      final VarScope scope = new VarScope();
      cc.pushFocus(null, false);
      cc.pushScope(scope);
      try {
        // only assigned if compilation succeeds: code with denied permissions must not be evaluated
        final Expr ex = dflt.copy(cc, new IntObjectMap<>()).compile(cc);
        // defaults without focus are evaluated once, like global variables
        final StaticVar global = ex.has(Flag.CTX) ? null : new StaticVar(new Var(params[index].name,
            null, cc.qc, params[index].info), ex, AnnList.EMPTY, false, scope, "", false);
        synchronized(this) {
          if(dflts[index] == null) {
            dflts[index] = new CompiledDefault(ex, scope, global);
          }
        }
        dprops[index].clear();
      } finally {
        cc.removeScope();
        cc.removeFocus();
        cc.defaults.remove(dflt);
      }
    }
    return dflt(index);
  }

  /**
   * Evaluates a default expression with the focus of the caller.
   * @param index parameter index
   * @param qc query context
   * @return value
   * @throws QueryException query exception
   */
  Value defaultValue(final int index, final QueryContext qc) throws QueryException {
    // not compiled yet if the function was looked up at runtime
    if(dflts[index] == null) compileDefault(index, new CompileContext(qc, true));
    final CompiledDefault cd = dflts[index];
    if(cd.global != null) return cd.global.value(qc);

    final int fp = cd.scope.enter(qc);
    try {
      return cd.expr.value(qc);
    } finally {
      cd.scope.exit(fp, qc);
    }
  }

  /**
   * Indicates if a default expression has one of the specified compiler properties.
   * @param index parameter index
   * @param flags flags
   * @return result of check
   */
  boolean defaultHas(final int index, final Flag... flags) {
    return dprops[index].has(flags);
  }

  @Override
  public Expr compile(final CompileContext cc) {
    if(!compiled && expr != null) {
      compiled = true;
      simple = !expr.has(Flag.CTX);

      // dynamic compilation: refine parameter types to argument types of function call
      final SeqType[] callTypes = cc.dynamic ? cc.qc.funcs.seqTypes(this, cc) : null;
      final int pl = params.length;
      if(callTypes != null) {
        boolean refined = false;
        for(int p = 0; p < pl; p++) {
          final Var param = params[p];
          final SeqType cst = callTypes[p], pst = param.seqType();
          if(!cst.eq(pst) && cst.instanceOf(pst)) {
            param.declType = cst;
            refined = true;
          }
        }
        if(refined) {
          cc.info(info, OPTREFINED_X_X, (Supplier<?>) this::funcLabel,
              (Supplier<?>) () -> new QueryString().params(params));
        }
      }

      // compile function body, handle return type
      cc.pushFocus(null, false);
      cc.pushScope(vs, anns);
      try {
        cc.enter(this, () -> {
          expr = expr.compile(cc);
          expr = unfold(cc);
          if(declType != null && !checked) expr = new TypeCheck(info, expr, declType).optimize(cc);
          return null;
        });
      } catch(final QueryException ex) {
        expr = cc.error(expr, ex);
      } finally {
        cc.removeScope(anns).cleanUp(this);
        cc.removeFocus();
      }
      checked = true;
      // convert all function calls in tail position to proper tail calls
      expr.markTailCalls(cc);

      // dynamic compilation: remove redundant type declarations
      if(callTypes != null) {
        for(int p = 0; p < pl; p++) {
          final Var param = params[p];
          if(callTypes[p].instanceOf(param.seqType())) param.declType = null;
        }
      }
    }
    return null;
  }

  /**
   * Rewrites a body with non-tail recursive calls to an iterative expression.
   * @param cc compilation context
   * @return rewritten or original body
   * @throws QueryException query exception
   */
  private Expr unfold(final CompileContext cc) throws QueryException {
    if(memo || updating) return expr;
    final Expr rewritten = cc.nest(() -> RecursiveUnfolding.unfold(this, declType, cc), ex ->
      cc.info(info, OPTREWRITE_X_X_X, (Supplier<?>) this::funcLabel, expr, ex));
    return rewritten != null ? rewritten : expr;
  }

  @Override
  public SeqType seqType() {
    return checked ? expr.seqType() : super.seqType();
  }

  /**
   * Returns the minimum arity of function items that can be created from this function.
   * @return minimum arity
   */
  public int minItemArity() {
    // parameters after the arity of a function item must be optional
    int a = defaults.length;
    while(a > 0 && defaults[a - 1] != null) a--;
    return a;
  }

  /**
   * Returns the maximum arity.
   */
  @Override
  public int arity() {
    return params.length;
  }

  @Override
  public QNm funcName() {
    return name;
  }

  @Override
  public QNm paramName(final int pos) {
    return params[pos].name;
  }

  /**
   * Returns the names of all parameters.
   * @return parameter names
   */
  public QNm[] paramNames() {
    final int pl = params.length;
    final QNm[] names = new QNm[pl];
    for(int p = 0; p < pl; p++) names[p] = params[p].name;
    return names;
  }

  @Override
  public String paramString() {
    return XQFunctionExpr.paramString(this, a -> defaults[a] != null);
  }

  @Override
  public FuncType funcType() {
    // refined return type: the body type (via seqType), consistent with call-result typing
    return FuncType.get(anns, declType, params).withRefinedType(seqType());
  }

  @Override
  public int stackFrameSize() {
    return vs.stackSize();
  }

  @Override
  public AnnList annotations() {
    return anns;
  }

  @Override
  public Value invokeInternal(final QueryContext qc, final InputInfo ii, final Value[] args)
      throws QueryException {
    final FuncProfile profile = profiled ? qc.profile : null;
    final FuncProfile.Call call = profile != null ? profile.start(this) : null;
    try {
      if(!memo) return qc.invoke(params, args, true, expr, simple, null);

      // coerce arguments before computing the key
      final int pl = params.length;
      final Value[] values = new Value[pl];
      for(int p = 0; p < pl; p++) values[p] = params[p].checkType(args[p], qc, null);
      final MemoKey key = new MemoKey(this, values);
      Value value = qc.globalCaches.memoized(key);
      if(value == null) {
        value = qc.invoke(params, values, false, expr, simple, null);
        // skip placeholders of deferred tail calls
        if(!qc.stack.tailCall()) qc.globalCaches.memoize(key, value);
      }
      return value;
    } finally {
      if(profile != null) profile.finish(call);
    }
  }

  /**
   * Checks if the function can be memoized.
   * @throws QueryException query exception
   */
  void checkMemo() throws QueryException {
    final Ann ann = anns.get(Annotation._BASEX_MEMO);
    if(ann == null || expr == null) return;
    // constructed nodes must not be returned, as cached nodes would have the same identity
    final boolean atomic = declType != null &&
        (declType.zero() || declType.type.instanceOf(BasicType.ANY_ATOMIC_TYPE));
    final String reason = has(Flag.NDT) ? "Function is nondeterministic" :
      !atomic && has(Flag.CNS) ? "Function constructs nodes, atomic return type expected" : null;
    if(reason != null) throw BASEX_ANN2_X_X.get(ann.info, ann, reason);
  }

  /**
   * Checks if the updating semantics are satisfied.
   * @throws QueryException query exception
   */
  void checkUp() throws QueryException {
    // skip already compiled and external functions
    if(compiled || expr == null) return;

    final boolean exprUpdating = expr.has(Flag.UPD);
    if(exprUpdating) expr.checkUp();
    final InputInfo ii = expr.info(info);
    if(updating) {
      // updating function
      if(!(exprUpdating || expr.vacuous())) throw UPEXPECTF.get(ii);
      if(declType != null && !declType.zero()) throw UUPFUNCTYPE.get(ii);
    } else if(exprUpdating) {
      // uses updates, but is not declared as such
      throw UPNOT_X.get(ii, description());
    }
  }

  @Override
  public boolean vacuousBody() {
    return declType != null && declType.itemless();
  }

  /**
   * Indicates if a node constructor can adopt the nodes returned by this function.
   * @param funcs functions that are currently checked (can be {@code null})
   * @return result of check
   * @see Expr#fresh(HashSet)
   */
  boolean fresh(final HashSet<StaticFunc> funcs) {
    // memoized results are referenced by the cache
    if(memo || expr == null) return false;
    if(fresh != null) return fresh;
    // recursive call: the result depends on the remaining branches
    final HashSet<StaticFunc> set = funcs != null ? funcs : new HashSet<>();
    if(!set.add(this)) return true;
    final boolean result = expr.fresh(set);
    // only the outermost result does not depend on assumptions about recursive calls
    if(funcs == null && checked) fresh = result;
    return result;
  }

  @Override
  public boolean has(final Flag... flags) {
    // function itself does not perform any updates
    final Flag[] flgs = Flag.remove(flags, Flag.UPD);
    return flgs.length != 0 && super.has(flgs);
  }

  /**
   * Checks if the function body is updating.
   * @return result of check
   * @see Expr#has(Flag...)
   */
  public boolean updating() {
    return updating;
  }

  @Override
  public boolean visit(final ASTVisitor visitor) {
    visitor.queryLock(() -> {
      final ArrayList<String> list = new ArrayList<>(1);
      for(final Ann ann : anns) {
        if(ann.definition == Annotation._BASEX_LOCK) {
          for(final Item arg : ann.value()) {
            Collections.addAll(list, Locking.queryLocks(((Str) arg).string()));
          }
        }
      }
      return list;
    });

    for(int d = 0; d < defaults.length; d++) {
      if(defaults[d] != null && !dflt(d).accept(visitor)) return false;
    }
    return visitor.declared(params) && visitor.declared(declType) &&
        (expr == null || expr.accept(visitor));
  }

  /**
   * Only called by {@link StaticFuncCall#compile(CompileContext)}.
   * {@inheritDoc}
   */
  @Override
  public Expr inline(final Expr[] exprs, final boolean unlimited, final CompileContext cc)
      throws QueryException {
    // the calls of profiled functions must be preserved
    if(memo || profiled && cc.qc.profile != null ||
        !cc.inlineable(anns, expr, unlimited) || has(Flag.CTX)) return null;
    // local:inc(E) → let $x := E return $x + 1  (with local:inc($x) { $x + 1 })
    return cc.nest(() -> cc.inline(params, exprs, null, expr, null, info), ex ->
      cc.info(info, OPTINLINE_X_X, (Supplier<?>) this::funcLabel, expr));
  }

  @Override
  public String description() {
    return "function declaration";
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this, NAME, name.prefixString()), params, expr);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.token(DECLARE).token(anns).token(FUNCTION).token(name.prefixId()).params(params);
    if(declType != null && !checked) qs.token(AS).token(declType);
    if(expr != null) qs.brace(expr);
    else qs.token(EXTERNAL);
    qs.token(';');
  }
}
