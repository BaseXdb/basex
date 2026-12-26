package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;

import java.util.*;
import java.util.function.*;

import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.*;
import org.basex.query.expr.List;
import org.basex.query.iter.*;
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
 * Dynamic function call.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class DynFuncCall extends FuncCall {
  /** Updating flag. */
  private final boolean updating;
  /** Nondeterministic flag. */
  private boolean ndt;

  /**
   * Function constructor.
   * @param info input info (can be {@code null})
   * @param expr function expression
   * @param args arguments
   */
  public DynFuncCall(final InputInfo info, final Expr expr, final Expr... args) {
    this(info, false, false, expr, args);
  }

  /**
   * Function constructor.
   * @param info input info (can be {@code null})
   * @param updating updating flag
   * @param ndt nondeterministic flag
   * @param expr function expression
   * @param args arguments
   */
  public DynFuncCall(final InputInfo info, final boolean updating, final boolean ndt,
      final Expr expr, final Expr... args) {

    super(info, ExprList.concat(args, expr));
    this.updating = updating;
    this.ndt = ndt;
  }

  @Override
  public Expr compile(final CompileContext cc) throws QueryException {
    // templates: operands may become deterministic once they are compiled by a query
    if(!cc.qc.generic && body().has(Flag.NDT)) ndt = true;
    return super.compile(cc);
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    return optimize(false, cc);
  }

  /**
   * Optimizes the function call.
   * @param unlimited ignore the size limit of enabled inlining
   * @param cc compilation context
   * @return optimized expression
   * @throws QueryException query exception
   */
  public Expr optimize(final boolean unlimited, final CompileContext cc) throws QueryException {
    final Expr func = body();
    final Type ftype = func.seqType().type;
    final boolean struct = lookup(ftype);
    // nondeterministic if the invoked function is; values: check contained function items
    if(!cc.qc.generic && func.has(Flag.NDT) ||
        func instanceof Value && !struct && containsNdtFunction(func)) {
      ndt = true;
    }

    // ()() → ()
    if(func.seqType().zero()) return cc.replaceWith(this, func, false);

    // (true#0, false#0)() → true#0(), false#0()
    final ExprList unroll = cc.unroll(func, false, info);
    if(unroll != null) {
      final ExprList results = new ExprList(unroll.size());
      for(final Expr ex : unroll) {
        results.add(new DynFuncCall(info, ex, Arrays.copyOf(exprs, exprs.length - 1)).optimize(cc));
      }
      return List.get(cc, info, results.finish());
    }

    // assign function type
    final int nargs = exprs.length - 1;
    final FuncType ft = func.funcType();
    if(ft != null) {
      if(ft.argTypes != null) {
        final int arity = ft.argTypes.length;
        if(nargs != arity) throw arityError(func, nargs, arity, false, info);
        // keys of maps and arrays are atomized and checked by the lookup itself;
        // the static type of other expressions may be a supertype with narrower parameter types
        if(!struct && func instanceof final XQFunctionExpr fe) {
          for(int a = 0; a < arity; a++) {
            exprs[a] = new TypeCheck(info, exprs[a], ft.argTypes[a], fe.paramName(a)).compile(cc);
          }
        }
      }
      if(!updating && ft.updating()) {
        throw FUNCUP_X.get(info, func);
      }
      // each function item is invoked: (abs#1, round#1)(1) → (1, 1)
      final SeqType rt = ft.refinedType;
      exprType.assign(rt.with(func.seqType().occ.multiply(rt.occ)));
    }

    if(struct) {
      // lookup key must be atomic
      arg(0, arg -> arg.simplifyFor(Simplify.DATA, cc));
      // pre-evaluation is safe as maps and arrays contain values
      if(values(false, cc)) return cc.preEval(this);
      if(arg(0).seqType().atomOcc() == Occ.EXACTLY_ONE && func.seqType().one()) {
        // $array(POSITION) → array:get($array, POSITION)
        if(ftype instanceof ArrayType) {
          return cc.replaceWith(this, () ->
            cc.function(Function._ARRAY_GET, info, func, arg(0)), false);
        }
        // $map(KEY) → map:get($map, KEY)  (unless a strict record may lack the key)
        if(ftype instanceof final MapType mt && !Lookup.mayLackField(mt, arg(0))) {
          return cc.replaceWith(this, () ->
            cc.function(Function._MAP_GET, info, func, arg(0)), false);
        }
      }
    }

    // try to inline the function; avoid recursive inlining
    // fn($x) { $x + 1 }(E) → let $x := E return $x + 1
    if(func instanceof final XQFunctionExpr fe) {
      final Expr inlined = cc.enter(fe, () -> {
        checkUp(fe, updating);
        return fe.inline(Arrays.copyOf(exprs, nargs), unlimited, cc);
      });
      if(inlined != null) return inlined;
    }
    return this;
  }

  /**
   * Checks if the properties of the invoked function cannot be determined statically.
   * @param func function expression
   * @return result of check
   */
  private static boolean unknown(final Expr func) {
    if(lookup(func.seqType().type)) return false;
    // coercion adopts the properties of the coerced function
    if(func instanceof final TypeCheck check) return unknown(check.arg(0));
    // values and inline functions expose the properties of the invoked function
    return !(func instanceof Value || func instanceof XQFunctionExpr);
  }

  /**
   * Checks if a function type denotes maps or arrays, which are looked up without side effects.
   * @param type function type
   * @return result of check
   */
  private static boolean lookup(final Type type) {
    return type instanceof MapType || type instanceof ArrayType;
  }

  /**
   * Checks if an expression contains a nondeterministic function item or closure.
   * @param expr expression
   * @return result of check
   */
  public static boolean containsNdtFunction(final Expr expr) {
    return !expr.accept(new ASTVisitor() {
      @Override
      public boolean funcItem(final FuncItem func) {
        return !func.expr.has(Flag.NDT);
      }
      @Override
      public boolean subScope(final Scope scope) {
        return !(scope instanceof final Closure cl && cl.has(Flag.NDT));
      }
      @Override
      public boolean value(final Value value) {
        // large values are not traversed and may contain nondeterministic functions
        return funcItems(value);
      }
    });
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Value funcs = body().unwrappedValue(qc);
    return funcs instanceof final FItem func ? eval(func, qc, tco) :
      iterate(funcs.iter(), qc).value(qc, this);
  }

  @Override
  public Iter iter(final QueryContext qc) throws QueryException {
    final Value funcs = body().unwrappedValue(qc);
    return funcs instanceof final FItem func ? eval(func, qc, tco).iter() :
      iterate(funcs.iter(), qc);
  }

  /**
   * Evaluates a single function item.
   * @param func function item
   * @param qc query context
   * @param tail eliminate tail call
   * @return value
   * @throws QueryException query exception
   */
  private Value eval(final FItem func, final QueryContext qc, final boolean tail)
      throws QueryException {
    checkUp(func, updating);
    final int nargs = exprs.length - 1, arity = func.arity();
    if(nargs != arity) throw arityError(func, nargs, arity, false, info);
    return evalFunc(func, qc, tail);
  }

  /**
   * Evaluates multiple function items.
   * @param iter function items
   * @param qc query context
   * @return iterator
   */
  private Iter iterate(final Iter iter, final QueryContext qc) {
    return new Iter() {
      Iter value;

      @Override
      public Item next() throws QueryException {
        while(true) {
          if(value == null) {
            final Item item = iter.next();
            if(item == null) return null;
            // a tail call would discard all other results: only allowed for a single function item
            if(item instanceof final FItem fi) {
              value = eval(fi, qc, false).iter();
            } else {
              throw INVFUNCITEM_X_X.get(info, item.seqType(), item);
            }
          }
          final Item item = value.next();
          if(item != null) return item;
          value = null;
        }
      }
    };
  }

  @Override
  public void checkUp() throws QueryException {
    checkNoUp(Arrays.copyOf(exprs, exprs.length - 1));
    body().checkUp();
  }

  /**
   * Returns the function body expression.
   * @return body
   */
  private Expr body() {
    return exprs[exprs.length - 1];
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copy(copyAll(cc, vm, exprs));
  }

  /**
   * Returns a copy of this expression with the specified operands.
   * @param ops arguments, followed by the function
   * @return copy
   */
  private DynFuncCall copy(final Expr[] ops) {
    final int last = ops.length - 1;
    return copyType(new DynFuncCall(info, updating, ndt, ops[last], Arrays.copyOf(ops, last)));
  }

  /**
   * Returns a copy of this expression in which the function and argument values are materialized.
   * @param test test for data references that can be shared
   * @param copies set to which the materialized values are added
   * @param ii input info (can be {@code null})
   * @param qc query context
   * @return this expression, or a copy
   * @throws QueryException query exception
   */
  public DynFuncCall materialize(final Predicate<Data> test, final Set<Value> copies,
      final InputInfo ii, final QueryContext qc) throws QueryException {
    Expr[] mat = null;
    final int el = exprs.length;
    for(int e = 0; e < el; e++) {
      if(exprs[e] instanceof final Value value) {
        final Value m = value.materialize(test, true, ii, qc);
        if(m != value) {
          copies.add(m);
          if(mat == null) mat = exprs.clone();
          mat[e] = m;
        }
      }
    }
    if(mat == null) return this;
    final DynFuncCall call = copy(mat);
    call.tco = tco;
    return call;
  }

  @Override
  public boolean has(final Flag... flags) {
    final Expr func = body();
    return Flag.UPD.oneOf(flags) && updating ||
        Flag.NDT.oneOf(flags) && (ndt || updating || unknown(func)) ||
        // values report no flags, and sequences of function items are not traversed
        Flag.DYN.oneOf(flags) && (func instanceof final FuncItem fi ? fi.expr.has(Flag.DYN) :
          func instanceof Value && !lookup(func.seqType().type)) ||
        super.has(Flag.remove(flags, Flag.UPD));
  }

  @Override
  public boolean vacuous() {
    final FuncType ft = updating ? null : body().funcType();
    return ft != null && ft.declType.itemless() && !ft.updating();
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final DynFuncCall dfc && updating == dfc.updating &&
        super.equals(obj);
  }

  @Override
  public String description() {
    return body().description() + "(...)";
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this, TAILCALL, tco), exprs);
  }

  @Override
  public void toString(final QueryString qs) {
    final int el = exprs.length - 1;
    qs.token(exprs[el]).params(Arrays.copyOf(exprs, el));
  }
}
