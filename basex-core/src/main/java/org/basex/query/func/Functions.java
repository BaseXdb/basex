package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import java.lang.reflect.*;
import java.util.*;
import java.util.function.*;

import org.basex.query.*;
import org.basex.query.ann.*;
import org.basex.query.expr.*;
import org.basex.query.func.java.*;
import org.basex.query.util.*;
import org.basex.query.util.hash.*;
import org.basex.query.util.list.*;
import org.basex.query.util.parse.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.value.type.Type;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;
import org.basex.util.similarity.*;

/**
 * This class provides access to built-in and user-defined functions.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Functions {
  /** Definitions of built-in functions. */
  public static final QNmMap<FuncDefinition> BUILT_IN = new QNmMap<>();
  /** Hidden built-in functions, which are callable, but invisible to users. */
  public static final QNmSet HIDDEN = new QNmSet();

  /** URIs of built-in functions. */
  private static final TokenSet URIS = new TokenSet();
  /** Cast parameter. */
  private static final QNm[] CAST_PARAM = { new QNm("value") };

  /** Private constructor. */
  private Functions() { }

  // initializes built-in XQuery functions
  static {
    // add built-in functions
    final ArrayList<FuncDefinition> list = new ArrayList<>();
    Function.init(list);
    // add built-in API functions if available
    final Class<?> clz = Reflect.find("org.basex.query.func.ApiFunction");
    final Method mth = Reflect.method(clz, "init", ArrayList.class);
    if(mth != null) Reflect.invoke(mth, null, list);

    for(final FuncDefinition fd : list) {
      final QNm name = fd.name;
      if(BUILT_IN.put(name, fd) != null) throw Util.notExpected("Function % defined twice.", name);
      URIS.add(name.uri());
    }
  }

  /**
   * Checks if the specified URI is statically available.
   * @param uri URI to check
   * @return result of check
   */
  public static boolean staticURI(final byte[] uri) {
    return URIS.contains(uri);
  }

  /**
   * Creates a function call or a function item expression.
   * @param qnm function name
   * @param fb function arguments
   * @param qc query context
   * @return function call
   * @throws QueryException query exception
   */
  public static Expr get(final QNm qnm, final FuncBuilder fb, final QueryContext qc)
      throws QueryException {

    // partial function call?
    if(fb.placeholders > 0) {
      return dynamic(item(qnm, fb.arity, fb, false, fb.info, qc), fb, true);
    }

    final QNm name = funcName(qnm, fb.arity, fb.info, qc);

    // constructor function
    if(eq(name.uri(), XS_URI)) {
      return constructorCall(constructorType(name, fb.info), name, fb, false);
    }

    // built-in function
    final FuncDefinition fd = builtIn(name);
    if(fd != null) {
      final int min = fd.minMax[0], max = fd.minMax[1];
      final Expr[] prepared = prepareArgs(fb, fd.params, min, max, fd.visible, false, fd);
      final StandardFunc sf = fd.get(fb.info, prepared);
      if(sf.hasUPD()) qc.updating();
      return sf;
    }

    // constructor function for a named item type: cast with the static context of the call
    final StaticFunc sf = qc.functions.get(fb.info.sc(), name, fb.arity, fb.runtime);
    if(sf != null && sf.castType != null) return constructorCall(sf.castType, name, fb, false);

    // user-defined function
    return staticCall(name, fb.args(), fb, qc);
  }

  /**
   * Creates a dynamic function call or a partial function expression.
   * @param expr function expression
   * @param fb function arguments
   * @return function call
   * @throws QueryException query exception
   */
  public static Expr dynamic(final Expr expr, final FuncBuilder fb) throws QueryException {
    return dynamic(expr, fb, false);
  }

  /**
   * Creates a dynamic function call or a partial function expression.
   * @param expr function expression
   * @param fb function arguments
   * @param named static partial function application
   * @return function call
   * @throws QueryException query exception
   */
  private static Expr dynamic(final Expr expr, final FuncBuilder fb, final boolean named)
      throws QueryException {
    final int ph = fb.placeholders;
    final Expr[] args;
    int[] phPerm = null;

    if(fb.keywords == null) {
      args = fb.args();
    } else {
      final XQFunctionExpr fe = (XQFunctionExpr) expr;
      final int arity = fe.arity();
      final QNm[] names = new QNm[arity];
      for(int a = 0; a < arity; a++) names[a] = fe.paramName(a);
      args = prepareArgs(fb, names, arity, expr);
      if(ph > 0) phPerm = preparePlaceholders(fb, names, args);
    }

    // no placeholders: create dynamic function call
    // otherwise, create partially applied function with optional placeholder permutation
    return ph == 0 ? new DynFuncCall(fb.info, expr, args) :
           new PartFunc(fb.info, ExprList.concat(args, expr), ph, phPerm, named);
  }

  /**
   * Creates a function item expression.
   * @param qnm function name
   * @param arity number of arguments
   * @param runtime {@code true} if this method is called at runtime
   * @param info input info
   * @param qc query context
   * @return literal if found, {@code null} otherwise
   * @throws QueryException query exception
   */
  public static Expr item(final QNm qnm, final int arity, final boolean runtime,
      final InputInfo info, final QueryContext qc) throws QueryException {
    return item(qnm, arity, null, runtime, info, qc);
  }

  /**
   * Creates a function item expression for the parameters supplied by a function call.
   * @param qnm function name
   * @param arity number of arguments
   * @param call function call with placeholders (can be {@code null})
   * @param runtime {@code true} if this method is called at runtime
   * @param info input info
   * @param qc query context
   * @return literal if found, {@code null} otherwise
   * @throws QueryException query exception
   */
  private static Expr item(final QNm qnm, final int arity, final FuncBuilder call,
      final boolean runtime, final InputInfo info, final QueryContext qc) throws QueryException {

    final FuncBuilder fb = new FuncBuilder(info, arity, runtime);
    final QNm name = funcName(qnm, arity, info, qc);

    // constructor function
    if(eq(name.uri(), XS_URI)) return constructorItem(constructorType(name, info), name, fb, qc);

    // built-in function
    final FuncDefinition fd = builtIn(name);
    if(fd != null) {
      final IntList arts = checkArity(arity, fd.minMax[0], fd.minMax[1], fd.visible);
      if(arts != null) throw wrongArity(fd, arity, arts, true, info);

      final QNm[] names = fd.paramNames(Math.max(arity, fd.params.length));
      final SeqType[] types = fd.type(names.length, fb.anns).argTypes;
      final int min = fd.minMax[0];
      final Expr[] args = params(fb, call, names, types, a -> a < min, fd, qc);
      final FuncType ft = FuncType.get(fb.anns, fd.seqType, fb.params);
      final StandardFunc sf = fd.get(info, args);
      // function items created at runtime are not compiled: check permissions here
      if(runtime) sf.checkPerm(qc);
      final boolean updating = sf.hasUPD();
      if(updating) {
        fb.anns = fb.anns.attach(new Ann(info, Annotation.UPDATING, Empty.VALUE));
        qc.updating();
      }
      return item(sf, fb, ft, name, updating, sf.has(Flag.CTX));
    }

    // user-defined function
    final StaticFunc sf = qc.functions.get(info.sc(), name, arity, runtime);
    if(sf != null) {
      // function lookup: no function item is returned if a required parameter follows the arity
      if(runtime && call == null && arity < sf.minItemArity()) return null;
      final Expr func = item(sf, call, fb, qc);
      if(sf.updating) qc.updating();
      return func;
    }

    for(int a = 0; a < arity; a++) fb.add(new QNm(ARG + (a + 1), ""), null, qc);

    // Java function
    final JavaCall java = JavaCall.get(name, fb.args(), qc, info);
    if(java != null) {
      return new Closure(info, java, fb.params, fb.anns, fb.vs, null, null, name, true);
    }
    if(runtime) return null;

    throw qc.functions.unknownFunctionError(name, arity, true, info);
  }

  /**
   * Returns the actual function name of a function call or named function reference. An
   * unprefixed name refers to an explicitly declared default function namespace; otherwise,
   * matching functions with no namespace are given preference.
   * @param name function name
   * @param arity number of arguments
   * @param info input info
   * @param qc query context
   * @return function name
   */
  private static QNm funcName(final QNm name, final int arity, final InputInfo info,
      final QueryContext qc) {

    final StaticContext sc = info.sc();
    if(name.hasURI()) return name;
    // explicitly declared default function namespace: no search for no-namespace functions
    final byte[] ns = sc.funcNS;
    if(ns != null) return ns.length == 0 ? name : new QNm(name.local(), ns);
    if(qc.functions.get(sc, name, arity, false) != null) return name;
    final QNm dflt = new QNm(name.local(), FN_URI);
    return builtIn(dflt) == null && qc.functions.exists(sc, name) ? name : dflt;
  }

  /**
   * Returns the definition of a built-in function with the specified name.
   * @param name function name
   * @return function definition if found, {@code null} otherwise
   */
  public static FuncDefinition builtIn(final QNm name) {
    return BUILT_IN.get(name);
  }

  /**
   * Incorporates keywords in the argument list.
   * @param fb function arguments
   * @param names parameter names
   * @param visible number of parameter names to be reported
   * @param function function (for error messages)
   * @return arguments
   * @throws QueryException query exception
   */
  static Expr[] prepareArgs(final FuncBuilder fb, final QNm[] names, final int visible,
      final Object function) throws QueryException {

    final ExprList list = new ExprList(fb.args());
    final int nl = names.length;
    for(final QNm qnm : fb.keywords) {
      int n = nl;
      while(--n >= 0 && !qnm.eq(names[n]));
      if(n == -1) {
        final QNm similar = Levenshtein.similarOrPrefix(qnm.local(),
            Arrays.copyOf(names, visible), QNm::local);
        throw PARAMUNKNOWN_X_X.get(fb.info, function, QueryError.similar(qnm.prefixString(),
            similar, QNm::prefixString));
      }
      if(list.get(n) != null) throw PARAMTWICE_X_X.get(fb.info, function, qnm.prefixString());
      list.set(n, fb.keywords.get(qnm));
    }
    return list.finish();
  }

  /**
   * Returns the target type of a constructor function in the XML Schema namespace.
   * @param name function name
   * @param info input info
   * @return target type
   * @throws QueryException query exception
   */
  private static SeqType constructorType(final QNm name, final InputInfo info)
      throws QueryException {
    Type type = ListType.get(name);
    if(type == null) type = BasicType.get(name, false);
    if(type == null) throw WHICHFUNC_X.get(info, BasicType.similar(name));
    if(type.oneOf(BasicType.NOTATION, BasicType.ANY_ATOMIC_TYPE))
      throw ABSTRACTFUNC_X.get(info, name.prefixId());
    return type.seqType(Occ.ZERO_OR_ONE);
  }

  /**
   * Returns a function item for a constructor function.
   * @param st target type
   * @param name function name
   * @param fb function arguments
   * @param qc query context
   * @return function item
   * @throws QueryException query exception
   */
  private static Expr constructorItem(final SeqType st, final QNm name, final FuncBuilder fb,
      final QueryContext qc) throws QueryException {
    final boolean context = fb.params.length == 0;
    if(!context) fb.add(CAST_PARAM[0], Types.ANY_ATOMIC_TYPE_ZO, qc);
    final Cast expr = constructorCall(st, name, fb, true);
    return item(expr, fb, FuncType.get(fb.anns, expr.castType(), fb.params), name, false, context);
  }

  /**
   * Returns a constructor call.
   * @param st target type
   * @param name function name
   * @param fb function arguments
   * @param literal literal flag
   * @return cast expression
   * @throws QueryException query exception
   */
  private static Cast constructorCall(final SeqType st, final QNm name, final FuncBuilder fb,
      final boolean literal) throws QueryException {
    final Expr[] prepared = prepareArgs(fb, CAST_PARAM, 0, 1, 1, literal,
        Strings.concat(name.prefixString(), "(value?)"));
    return new Cast(fb.info, prepared.length != 0 ? prepared[0] :
      new ContextValue(fb.info), st);
  }

  /**
   * Creates a cached function call.
   * @param name function name
   * @param args positional arguments
   * @param fb function arguments
   * @param qc query context
   * @return function call
   * @throws QueryException query exception
   */
  private static StaticFuncCall staticCall(final QNm name, final Expr[] args,
      final FuncBuilder fb, final QueryContext qc) throws QueryException {

    if(NSGlobal.reserved(name.uri())) throw qc.functions.similarError(name, fb.info);

    final StaticFuncCall call = new StaticFuncCall(name, args, fb.keywords, fb.info);
    qc.functions.setFunc(call, fb.runtime, qc);
    return call;
  }

  /**
   * Creates a function item expression for a user-defined function.
   * @param sf static function
   * @param fb function arguments
   * @param qc query context
   * @return function item
   * @throws QueryException query exception
   */
  public static Expr item(final StaticFunc sf, final FuncBuilder fb, final QueryContext qc)
      throws QueryException {
    return item(sf, null, fb, qc);
  }

  /**
   * Creates a function item expression for the parameters of a user-defined function.
   * @param sf static function
   * @param call function call with placeholders (can be {@code null})
   * @param fb function arguments
   * @param qc query context
   * @return function item
   * @throws QueryException query exception
   */
  private static Expr item(final StaticFunc sf, final FuncBuilder call, final FuncBuilder fb,
      final QueryContext qc) throws QueryException {

    // constructor function for a named item type: cast with the static context of the reference
    if(sf.castType != null) {
      fb.anns = sf.anns;
      return constructorItem(sf.castType, sf.name, fb, qc);
    }

    final FuncType sft = sf.funcType();
    final Expr[] args = params(fb, call, sf.paramNames(), sft.argTypes,
        a -> sf.defaults[a] == null, (Supplier<String>) sf::paramString, qc);
    final FuncType ft = FuncType.get(fb.anns, sft.declType, fb.params);

    final StaticFuncCall sfc = staticCall(sf.name, args, fb, qc);
    if(sfc.func != null) fb.anns = sfc.func.anns;
    // default values are evaluated with the focus of the function reference
    return item(sfc, fb, ft, sf.name, sf.updating, sfc.has(Flag.CTX));
  }

  /**
   * Adds the supplied parameters and returns the arguments for the function body.
   * @param fb function arguments
   * @param call function call with placeholders (can be {@code null})
   * @param names parameter names
   * @param types parameter types
   * @param required indicates if the parameter at a given position is required
   * @param function function (for error messages)
   * @param qc query context
   * @return arguments ({@link Empty#UNDEFINED} for parameters with default values)
   * @throws QueryException query exception
   */
  private static Expr[] params(final FuncBuilder fb, final FuncBuilder call, final QNm[] names,
      final SeqType[] types, final IntPredicate required, final Object function,
      final QueryContext qc) throws QueryException {

    // parameters skipped by keyword arguments are assigned their default values
    final Expr[] supplied = call != null && call.keywords != null ?
      prepareArgs(call, names, names.length, function) : null;
    final int al = supplied != null ? supplied.length : fb.params.length;
    final Expr[] args = new Expr[al];
    for(int a = 0; a < al; a++) {
      if(supplied == null || supplied[a] != null) {
        args[a] = fb.add(names[a], types[a], qc);
      } else if(required.test(a)) {
        throw PARAMMISSING_X_X.get(fb.info, function, names[a].prefixString());
      } else {
        args[a] = Empty.UNDEFINED;
      }
    }
    return args;
  }

  /**
   * Checks if the specified number of arguments matches the allowed min/max range.
   * If not, returns an array with the allowed numbers of parameters.
   * @param nargs number of supplied arguments
   * @param min minimum number of allowed arguments
   * @param max maximum number of allowed arguments
   * @return arities or {@code null}
   */
  public static IntList checkArity(final long nargs, final int min, final int max) {
    return checkArity(nargs, min, max, max);
  }

  /**
   * Checks if the specified number of arguments matches the allowed min/max range.
   * If not, returns an array with the allowed numbers of parameters.
   * @param nargs number of supplied arguments
   * @param min minimum number of allowed arguments
   * @param max maximum number of allowed arguments
   * @param visible maximum number of arguments to be reported
   * @return arities or {@code null}
   */
  public static IntList checkArity(final long nargs, final int min, final int max,
      final int visible) {
    if(nargs >= min && nargs <= max) return null;

    final IntList arities = new IntList();
    if(max != Integer.MAX_VALUE) {
      for(int m = min; m <= visible; m++) arities.add(m);
    } else {
      arities.add(-min);
    }
    return arities;
  }

  /**
   * Creates a function item expression ({@link Closure} or {@link FuncItem}).
   * At parse and compile time, a closure is generated to enable inlining and compilation.
   * At runtime, we directly generate a function item.
   * @param expr function body
   * @param fb function arguments
   * @param ft function type
   * @param name function name
   * @param updating flag for updating functions
   * @param context context-dependent flag
   * @return function expression
   */
  private static Expr item(final Expr expr, final FuncBuilder fb, final FuncType ft,
      final QNm name, final boolean updating, final boolean context) {

    final Var[] params = fb.params;
    final AnnList anns = fb.anns;
    final VarScope vs = fb.vs;

    // runtime: create function item (context access is bound to the current focus)
    if(fb.runtime && !context) {
      return new FuncItem(fb.info, expr, params, anns, ft, vs.stackSize(), name);
    }
    // otherwise: create closure; context access must be bound to the original focus
    // example: let $f := last#0 return (1, 2)[$f()]
    final SeqType declType = updating ? Types.EMPTY_SEQUENCE_Z : ft.declType;
    return new Closure(fb.info, expr, params, anns, vs, null, declType, name, context);
  }

  /**
   * Incorporates keywords in the argument list and checks the arity.
   * @param fb function arguments
   * @param names parameter names
   * @param min minimum number of allowed arguments
   * @param max maximum number of allowed arguments
   * @param visible number of parameters that are not hidden
   * @param literal literal flag
   * @param function function (for error messages)
   * @return arguments
   * @throws QueryException query exception
   */
  private static Expr[] prepareArgs(final FuncBuilder fb, final QNm[] names, final int min,
      final int max, final int visible, final boolean literal, final Object function)
      throws QueryException {

    final Expr[] args = fb.keywords != null ? prepareArgs(fb, names, visible, function) :
      fb.args();
    final int arity = args.length;
    for(int a = arity - 1; a >= 0; a--) {
      if(args[a] == null) {
        if(a < min) throw PARAMMISSING_X_X.get(fb.info, function, names[a].prefixString());
        args[a] = Empty.UNDEFINED;
      }
    }
    if(!literal && arity < min) {
      throw PARAMMISSING_X_X.get(fb.info, function, names[arity].prefixString());
    }
    final IntList arities = checkArity(arity, min, max, visible);
    if(arities != null) throw wrongArity(function, arity, arities, literal, fb.info);
    return args;
  }

  /**
   * Calculates the permutation of argument placeholder ordinals, that will map from the order of
   * placeholders in the target function's argument list to the parameter positions in the parameter
   * list of a partially evaluated function.
   * @param fb function arguments
   * @param names parameter names
   * @param args arguments with optional placeholders
   * @return integer array, where the value at index i indicates the index in the parameter list
   *         of the partially evaluated function of the i-th placeholder in the (positional) target
   *         function argument list, or {@code null} for the identity (can be {@code null})
   */
  private static int[] preparePlaceholders(final FuncBuilder fb, final QNm[] names,
      final Expr[] args) {
    final int[] phPerm = new int[fb.placeholders];
    final int posArgs = fb.arity - fb.keywords.size();
    int p = 0;
    for(int a = 0; a < posArgs; a++) {
      if(PartFunc.placeholder(args[a])) {
        phPerm[p] = p;
        ++p;
      }
    }
    final int nonKwPh = p;
    for(int a = posArgs; a < fb.arity; a++) {
      if(PartFunc.placeholder(args[a])) {
        final QNm name = names[a];
        int i = nonKwPh;
        for(final QNm qnm : fb.keywords) {
          if(qnm.eq(name)) break;
          if(PartFunc.placeholder(fb.keywords.get(qnm))) ++i;
        }
        phPerm[p++] = i;
      }
    }
    for(int i = 0; i < phPerm.length; i++) {
      if(phPerm[i] != i) return phPerm;
    }
    return null;
  }
}
