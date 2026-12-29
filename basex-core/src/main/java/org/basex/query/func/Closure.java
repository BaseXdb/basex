package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;
import static org.basex.query.parse.Keyword.*;

import java.util.*;
import java.util.Map.*;
import java.util.function.*;

import org.basex.core.*;
import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.ann.*;
import org.basex.query.expr.*;
import org.basex.query.func.fn.*;
import org.basex.query.scope.*;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.util.parse.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Inline function.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class Closure extends Single implements Scope, XQFunctionExpr {
  /** Function name, {@code null} if not specified. */
  private final QNm name;
  /** Parameters. */
  private final Var[] params;
  /** Value type, {@code null} if not specified. */
  private SeqType declType;
  /** Annotations. */
  private AnnList anns;
  /** Updating flag. */
  private boolean updating;
  /** Indicates if the query focus is captured. */
  private boolean focus;

  /** Cached function properties. */
  private final FlagCache props;
  /** Function body for which {@link #simple} was computed (can be {@code null}). */
  private volatile Expr simpleExpr;
  /** Indicates if the function body neither accesses nor modifies the query focus. */
  private boolean simple;
  /** Compilation flag. */
  private boolean compiled;
  /** Indicates if code is currently being compiled or evaluated. */
  private boolean dontEnter;

  /** Local variables in the scope of this function. */
  private final VarScope vs;
  /** Non-local variable bindings. */
  private final Map<Var, Expr> global;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param expr function body
   * @param params parameters
   * @param anns annotations
   * @param vs scope
   * @param global bindings for non-local variables
   */
  public Closure(final InputInfo info, final Expr expr, final Params params, final AnnList anns,
      final VarScope vs, final Map<Var, Expr> global) {
    this(info, expr, params.vars(), anns, vs, global, params.seqType(), null, false);
  }

  /**
   * Package-private constructor allowing a name.
   * @param info input info (can be {@code null})
   * @param expr function expression
   * @param params parameters
   * @param anns annotations
   * @param vs variable scope
   * @param global bindings for non-local variables (can be {@code null})
   * @param declType declared type (can be {@code null})
   * @param name function name (can be {@code null})
   * @param focus flag for capturing the query focus
   */
  Closure(final InputInfo info, final Expr expr, final Var[] params, final AnnList anns,
      final VarScope vs, final Map<Var, Expr> global, final SeqType declType, final QNm name,
      final boolean focus) {
    super(info, expr, Types.FUNCTION_O);
    this.params = params;
    this.anns = anns;
    this.vs = vs;
    this.global = global == null ? new LinkedHashMap<>() : new LinkedHashMap<>(global);
    props = new FlagCache(flag -> {
      for(final Expr ex : this.global.values()) {
        if(ex.has(flag)) return true;
      }
      return this.expr.has(flag);
    });
    this.declType = declType == null || declType.eq(Types.ITEM_ZM) ? null : declType;
    this.name = name;
    this.focus = focus;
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
  public QNm paramName(final int pos) {
    return params[pos].name;
  }

  @Override
  public String paramString() {
    return XQFunctionExpr.paramString(this, a -> false);
  }

  @Override
  public FuncType funcType() {
    // before optimization, the sequence type is still the generic function type
    final FuncType ft = super.funcType();
    return ft.argTypes != null ? ft : FuncType.get(anns, declType, params);
  }

  @Override
  public AnnList annotations() {
    return anns;
  }

  @Override
  public void reset() {
    compiled = false;
  }

  @Override
  public Expr compile(final CompileContext cc) throws QueryException {
    if(compiled) return this;
    focus();
    compiled = true;

    checkUpdating();

    // compile closure
    for(final Entry<Var, Expr> entry : global.entrySet()) {
      final Expr bound = entry.getValue().compile(cc);
      entry.setValue(bound);
      entry.getKey().refineType(bound.seqType(), cc);
    }

    pushScope(cc);
    try {
      expr = cc.compileOrError(expr, false);
      // debugger: errors of the type check are raised in the function
      if(declType != null && expr instanceof Checkpoint) {
        expr = TypeCheck.get(info, expr, declType, name, cc);
      }
    } finally {
      // the variable scope will be cleaned up by the optimization
      cc.removeScope(anns);
      if(!focus) cc.removeFocus();
    }
    expr.markTailCalls(cc);

    return optimize(cc);
  }

  @Override
  public Expr optimize(final CompileContext cc) {
    pushScope(cc);
    try {
      // inline all values in the closure
      final Iterator<Entry<Var, Expr>> iter = global.entrySet().iterator();
      Map<Var, Expr> add = null;
      final int limit = cc.qc.option(MainOptions.INLINELIMIT);
      while(iter.hasNext()) {
        final Entry<Var, Expr> entry = iter.next();
        final Var var = entry.getKey();
        final Expr ex = entry.getValue();

        Expr inline = null;
        // let $a := 1 return fn() { $a } → fn() { 1 }
        if(ex instanceof final Value value && cc.evaluable(value, var.declType)) {
          inline = var.checkType(value, cc.qc, cc);
          cc.info(info, OPTINLINE_X_X, var, inline);
        } else if(ex instanceof final Closure cl) {
          // nested closures are inlined if their size and number of closed-over variables is small,
          // and if they do not capture the focus at creation time
          // let $f := fn($x) { $x } return fn() { $f(1) } → fn() { fn($x) { $x }(1) }
          if(!cl.has(Flag.NDT) && !(cl.focus() && cl.has(Flag.CTX)) && cl.global.size() < 5
              && expr.count(var) != VarUsage.MORE_THAN_ONCE && cl.exprSize() < limit) {
            cc.info(info, OPTINLINE_X_X, var, cl);
            for(final Entry<Var, Expr> expr2 : cl.global.entrySet()) {
              final Var var2 = cc.copy(expr2.getKey(), null);
              if(add == null) add = new LinkedHashMap<>();
              add.put(var2, expr2.getValue());
              expr2.setValue(VarRef.get(cl.info, var2));
            }
            inline = cl;
          }
        }
        if(inline != null) {
          expr = new InlineContext(var, inline, cc).inline(expr);
          iter.remove();
        }
      }
      // add all newly added bindings
      if(add != null) global.putAll(add);
    } catch(final QueryException ex) {
      expr = cc.error(expr, ex);
    } finally {
      removeScope(cc);
    }

    // declared type for instance-of/coercion (item()* if none), body type as refined return type
    exprType.assign(FuncType.get(anns, declType, params).withRefinedType(expr.seqType()));

    // only evaluate if:
    // - the dynamic pass is reached (function item bodies are not recompiled)
    // - no query focus needs to be captured
    // - the closure is empty, so we don't lose variables
    // - the result size is not too large
    return cc.dynamic && !(focus && expr.has(Flag.CTX)) && global.isEmpty() &&
        !cc.largeResult(expr) ? cc.preEval(this) : this;
  }

  @Override
  public VarUsage count(final Var var) {
    // captured focus: the context value is bound to the function body
    VarUsage all = focus && var == null ? expr.count(null) : VarUsage.NEVER;
    for(final Expr ex : global.values()) {
      if((all = all.plus(ex.count(var))) == VarUsage.MORE_THAN_ONCE) break;
    }
    return all;
  }

  @Override
  public Expr refineFunc(final CompileContext cc, final SeqType... argTypes) throws QueryException {
    // skip refinement if argument types are missing, or if no type can be narrowed
    return Var.narrows(params, argTypes) ? refine(cc, argTypes).optimize(cc) : this;
  }

  /**
   * Coerces the closure to the specified function type.
   * @param ft function type
   * @param cc compilation context
   * @return closure with the signature of the function type, or refined closure
   * @throws QueryException query exception
   */
  public Expr coerceFunc(final FuncType ft, final CompileContext cc) throws QueryException {
    final int arity = arity();
    if(name != null || anns.contains(Annotation.UPDATING) || !ft.anns.isEmpty() ||
        ft.argTypes.length != arity || funcType().instanceOf(ft)) {
      return refineFunc(cc, ft.argTypes);
    }
    // parameter types of refined closures are not declared, but narrowed
    for(int a = 0; a < arity; a++) {
      if(!ft.argTypes[a].instanceOf(params[a].seqType())) return refineFunc(cc, ft.argTypes);
    }

    // fn($x) { $x + 1 } coerce as fn(xs:int) as xs:int → fn($x as xs:int) as xs:int { $x + 1 }
    final Closure copy = refine(cc, ft.argTypes);
    for(int a = 0; a < arity; a++) copy.params[a].adoptCheck(ft.argTypes[a]);
    if(declType != null) {
      copy.pushScope(cc);
      try {
        copy.expr = TypeCheck.get(info, copy.expr, declType, null, cc);
      } finally {
        copy.removeScope(cc);
      }
    }
    copy.declType = ft.declType.eq(Types.ITEM_ZM) ? null : ft.declType;
    return copy.optimize(cc);
  }

  /**
   * Returns a copy of this closure with parameters narrowed to the specified types.
   * @param cc compilation context
   * @param argTypes argument types
   * @return copy
   * @throws QueryException query exception
   */
  private Closure refine(final CompileContext cc, final SeqType... argTypes)
      throws QueryException {
    final int arity = arity();
    final Closure copy = (Closure) copy(cc, new IntObjectMap<>());
    for(int a = 0; a < arity; a++) {
      final Var param = copy.params[a];
      final SeqType before = param.seqType();
      param.refineType(argTypes[a], cc);
      // propagate a narrowed parameter type into the body
      if(!param.seqType().eq(before)) {
        final InlineContext ic = new InlineContext(param, VarRef.get(info, param), cc);
        if(ic.inlineable(copy.expr)) {
          copy.pushScope(cc);
          try {
            copy.expr = ic.inline(copy.expr);
          } catch(final QueryException ex) {
            // the function may never be called: raise the error at runtime
            copy.expr = cc.error(copy.expr, ex);
          } finally {
            copy.removeScope(cc);
          }
        }
      }
    }
    return copy;
  }

  @Override
  public Expr simplifyFunc(final Simplify mode, final CompileContext cc) throws QueryException {
    pushScope(cc);
    try {
      final Expr ex = expr.simplifyFor(mode, cc);
      if(ex == expr) return this;
      expr = ex;
    } finally {
      removeScope(cc);
    }
    return optimize(cc);
  }

  /**
   * Pushes the variable scope and, unless it is captured, an absent focus to the stack.
   * @param cc compilation context
   */
  private void pushScope(final CompileContext cc) {
    if(!focus()) cc.pushFocus(null, false);
    cc.pushScope(vs, anns);
  }

  /**
   * Removes the variable scope and the absent focus from the stack.
   * @param cc compilation context
   */
  private void removeScope(final CompileContext cc) {
    cc.removeScope(anns).cleanUp(this);
    if(!focus) cc.removeFocus();
  }

  @Override
  public Expr inline(final InlineContext ic) throws QueryException {
    boolean changed = false;
    for(final Entry<Var, Expr> entry : global.entrySet()) {
      final Expr inlined = entry.getValue().inline(ic);
      if(inlined != null) {
        changed = true;
        entry.setValue(inlined);
      }
    }

    // captured focus: the context value is bound to the function body
    if(focus && ic.var == null && expr.count(null) != VarUsage.NEVER) {
      // non-values are bound to a closure variable
      Var var = null;
      boolean bound = false;
      ic.cc.pushScope(vs, anns);
      try {
        InlineContext ctx = ic;
        if(!(ic.expr instanceof Value || ic.expr instanceof ContextValue)) {
          var = ic.cc.var(CONTEXT.string, info);
          var.refineType(ic.expr.seqType(), ic.cc);
          ctx = new InlineContext(null, VarRef.get(info, var), ic.cc);
        }
        final Expr inlined = expr.inline(ctx);
        if(inlined != null) {
          // declare the binding before the scope is cleaned up
          if(var != null) global.put(var, ic.expr);
          bound = var != null;
          expr = inlined;
          changed = true;
        }
      } finally {
        ic.cc.removeScope(anns).cleanUp(this);
      }
      // the binding is evaluated in the outer scope: copy it there (unless it was cleaned up)
      if(bound && global.containsKey(var)) global.put(var, ic.copy());
    }
    if(!changed) return null;

    // invalidate cached flags, optimize closure
    props.clear();
    return optimize(ic.cc);
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    final VarScope scope = new VarScope();

    final HashMap<Var, Expr> outer = new LinkedHashMap<>();
    global.forEach((key, value) -> outer.put(key, value.copy(cc, vm)));

    cc.pushScope(scope);
    try {
      final IntObjectMap<Var> innerVars = new IntObjectMap<>(vs.stackSize());
      vs.copy(cc, innerVars);

      final HashMap<Var, Expr> bindings = new LinkedHashMap<>();
      outer.forEach((key, value) -> bindings.put(innerVars.get(key.id), value));

      final Var[] prms = params.clone();
      final int pl = prms.length;
      for(int p = 0; p < pl; p++) prms[p] = innerVars.get(prms[p].id);

      final Expr ex = expr.copy(cc, innerVars);
      ex.markTailCalls(null);
      return copyType(new Closure(info, ex, prms, anns, cc.vs(), bindings, declType, name, focus));
    } finally {
      cc.removeScope();
    }
  }

  @Override
  public Expr inline(final Expr[] exprs, final boolean unlimited, final CompileContext cc)
      throws QueryException {
    if(!cc.inlineable(anns, expr, unlimited) || expr.has(Flag.CTX)) return null;

    // fn($x) { $x + 1 }(E) → let $x := E return $x + 1
    final String old = cc.string(this);
    return cc.nest(() -> cc.inline(params, exprs, global, expr, declType, info), ex ->
      cc.info(info, OPTINLINE_X, old));
  }

  @Override
  public FuncItem value(final QueryContext qc) throws QueryException {
    final Expr body;
    if(global.isEmpty()) {
      body = expr;
    } else {
      // collect closure
      final Value[] values = new Value[global.size()];
      int v = 0;
      for(final Expr ex : global.values()) values[v++] = ex.value(qc);
      body = new ClosureBody(info, global.keySet().toArray(Var[]::new), values, expr);
    }

    // captured values do not change the type of the function body
    final SeqType argType = expr.seqType();
    Expr checked;
    if(declType == null || argType.instanceOf(declType)) {
      // return type is already correct
      checked = body;
    } else if(body instanceof final Value value) {
      // we can type check immediately; errors are raised when the function is called
      try {
        checked = declType.coerce(value, qc, info, name, null);
      } catch(final QueryException ex) {
        checked = FnError.get(ex);
      }
    } else {
      checked = new TypeCheck(info, body, declType, name);
    }

    return new FuncItem(info, checked, params, anns, funcType(), vs.stackSize(), name,
        focus() ? qc.focus.copy() : null, simple());
  }

  /**
   * Indicates if the query focus is captured, and sets the flag for function references whose
   * default values depend on the focus.
   * @return result of check
   */
  public boolean focus() {
    // function references: the default values of the called function are only known after parsing
    if(!focus && !compiled) {
      focus = name != null && expr instanceof StaticFuncCall && expr.has(Flag.CTX);
    }
    return focus;
  }

  /**
   * Indicates if the function body neither accesses nor modifies the query focus.
   * @return result of check
   */
  private boolean simple() {
    final Expr ex = expr;
    if(simpleExpr != ex) {
      simple = !ex.has(Flag.CTX);
      simpleExpr = ex;
    }
    return simple;
  }

  @Override
  public boolean has(final Flag... flags) {
    // closure does not perform any updates
    final Flag[] flgs = Flag.remove(flags, Flag.UPD);
    return flgs.length != 0 && props.has(flgs);
  }

  @Override
  public boolean inlineable(final InlineContext ic) {
    if(focus && ic.var == null && !expr.inlineable(ic)) return false;
    for(final Expr ex : global.values()) {
      if(!ex.inlineable(ic)) return false;
    }
    return true;
  }

  @Override
  public boolean visit(final ASTVisitor visitor) {
    for(final Entry<Var, Expr> entry : global.entrySet()) {
      if(!(entry.getValue().accept(visitor) && visitor.declared(entry.getKey()))) return false;
    }
    return visitor.declared(params) && visitor.declared(declType) && expr.accept(visitor);
  }

  @Override
  public void checkUp() throws QueryException {
    checkUpdating();
    if(updating) {
      expr.checkUp();
      if(declType != null && !declType.zero()) throw UUPFUNCTYPE.get(info);
    }
  }

  @Override
  public boolean vacuousBody() {
    return (declType != null && declType.itemless() || expr.seqType().itemless()) &&
        !expr.has(Flag.UPD);
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    // templates may be visited in parallel: recursive visits are detected by the visitor
    if(!visitor.enter(this)) return false;
    try {
      for(final Expr ex : global.values()) {
        if(!ex.accept(visitor)) return false;
      }
      return visitor.subScope(this);
    } finally {
      visitor.exit();
    }
  }

  @Override
  public int exprSize() {
    return dontEnter ? 1 : (int) enter(() -> {
      int size = 1;
      for(final Expr ex : global.values()) size += ex.exprSize();
      return size + expr.exprSize();
    });
  }

  /**
   * Returns an iterator over the non-local bindings of this closure.
   * @return iterator
   */
  public Iterator<Entry<Var, Expr>> globalBindings() {
    return global.entrySet().iterator();
  }

  /**
   * Annotates the function for evaluation in another query.
   */
  void eval() {
    if(!anns.contains(Annotation._BASEX_EVAL)) {
      anns = anns.attach(new Ann(info, Annotation._BASEX_EVAL, Empty.VALUE));
    }
  }

  /**
   * Assigns the updating flag.
   * @throws QueryException query exception
   */
  private void checkUpdating() throws QueryException {
    // derive updating flag from function body
    updating = expr.has(Flag.UPD);
    final boolean upd = anns.contains(Annotation.UPDATING);
    if(updating != upd) {
      if(!upd) anns = anns.attach(new Ann(info, Annotation.UPDATING, Empty.VALUE));
      else if(!expr.vacuous()) throw UPEXPECTF.get(info);
    }
  }

  /**
   * Runs code and avoids recursive executions of the same code.
   * @param code code to be executed
   * @return result
   */
  private Object enter(final Supplier<Object> code) {
    dontEnter = true;
    try {
      return code.get();
    } finally {
      dontEnter = false;
    }
  }

  @Override
  public boolean equals(final Object obj) {
    if(this == obj) return true;
    if(!(obj instanceof final Closure cls) || !Objects.equals(name, cls.name) ||
        !Var.equalTypes(params, cls.params) || !Objects.equals(declType, cls.declType) ||
        focus != cls.focus || !anns.equals(cls.anns) ||
        global.size() != cls.global.size()) return false;

    // non-local variables must be bound to equal expressions
    if(!global.isEmpty()) {
      final IntObjectMap<Expr> bindings = new IntObjectMap<>();
      cls.global.forEach((var, ex) -> bindings.put(var.slot(), ex));
      for(final Entry<Var, Expr> entry : global.entrySet()) {
        if(!entry.getValue().equals(bindings.get(entry.getKey().slot()))) return false;
      }
    }
    return super.equals(obj);
  }

  @Override
  public void toXml(final QueryPlan plan) {
    if(dontEnter) return;

    enter(() -> {
      final ArrayList<Object> list = new ArrayList<>();
      list.add(params);
      global.forEach((key, value) -> {
        list.add(key);
        list.add(value);
      });
      list.add(expr);
      plan.add(plan.create(this, NAME, name == null ? null : name.prefixId()), list.toArray());
      return null;
    });
  }

  @Override
  public String description() {
    return "inline function";
  }

  @Override
  public void toString(final QueryString qs) {
    if(dontEnter) {
      qs.token(DOTS);
    } else {
      enter(() -> {
        final boolean inlined = !global.isEmpty();
        if(inlined) {
          qs.token("((: closure :) ");
          global.forEach((k, v) -> qs.token(LET).token(k).token(":=").single(v));
          qs.token(RETURN);
        }
        // a named reference captures the query focus: it is not equivalent to an inline function
        if(name != null) qs.concat("(: ", funcLabel(), " :)");
        qs.token(FN).params(params).token(AS).token(funcType().refinedType).brace(expr);
        if(inlined) qs.token(')');
        return null;
      });
    }
  }
}
