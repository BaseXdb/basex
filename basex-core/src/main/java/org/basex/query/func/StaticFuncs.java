package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;

import java.util.*;
import java.util.List;

import org.basex.query.*;
import org.basex.query.ann.*;
import org.basex.query.expr.*;
import org.basex.query.func.java.*;
import org.basex.query.util.*;
import org.basex.query.util.hash.*;
import org.basex.query.util.list.*;
import org.basex.query.util.parse.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;
import org.basex.util.similarity.*;

/**
 * Container for user-defined functions.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class StaticFuncs extends ExprInfo implements Iterable<StaticFunc> {
  /**
   * Default value of a function parameter.
   * @param func function
   * @param index parameter index
   */
  private record Default(StaticFunc func, int index) { }

  /** Functions grouped by declaring module, then by QName, with lists of overloads. */
  private final TokenObjectMap<QNmMap<ArrayList<StaticFunc>>> funcsByModule =
      new TokenObjectMap<>();
  /** Unresolved function references. */
  private final ArrayList<Unresolved> unresolvedRefs = new ArrayList<>();
  /** Function calls with unassigned default values. */
  private final ArrayList<StaticFuncCall> unassignedCalls = new ArrayList<>();
  /** Indicates if functions may be invoked by calls outside the query tree. */
  private boolean exposed;

  /**
   * Declares a new user-defined function.
   * @param sc static context
   * @param name function name
   * @param params parameters with variables and optional default values
   * @param expr function body (can be {@code null})
   * @param anns annotations
   * @param doc xqdoc string
   * @param vs variable scope
   * @param info input info (can be {@code null})
   * @param castType target type of a constructor function for a named item type
   *   (can be {@code null})
   * @return static function reference
   * @throws QueryException query exception
   */
  public StaticFunc declare(final StaticContext sc, final QNm name, final Params params,
      final Expr expr, final AnnList anns, final String doc, final VarScope vs,
      final InputInfo info, final SeqType castType) throws QueryException {

    final StaticFunc sf = new StaticFunc(name, params.seqType(), params.vars(), params.defaults(),
        expr, anns, vs, info, doc, castType);
    final StaticFunc dupl = get(sc, name, sf.min, sf.arity(), false);
    // a private function only clashes with public functions of other modules if they are imported
    if(dupl != null && (dupl.sc == sc || !anns.contains(Annotation.PRIVATE) ||
        sc.imports.contains(name.uri()))) {
      final boolean cnstr = sf.expr instanceof ShapeConstructor ||
          dupl.expr instanceof ShapeConstructor;
      final byte[] nm = name.prefixString();
      throw DUPLFUNC_X.get(info, cnstr ? Token.concat(nm, " (record constructor)") : nm);
    }

    funcsByModule.computeIfAbsent(moduleUri(sc, name.uri()), QNmMap::new).
      computeIfAbsent(name, ArrayList::new).add(sf);
    return sf;
  }

  /**
   * Creates a new unresolved function reference.
   * @param resolve function to resolve the reference
   * @return unresolved function reference
   */
  public Expr newRef(final QuerySupplier<Expr> resolve) {
    final FuncRef fr = new FuncRef();
    unresolvedRefs.add(new Unresolved(fr, resolve));
    return fr;
  }

  /**
   * Assigns a function to a static function call.
   * @param call function call
   * @param dynamic {@code true} if function lookup should include the dynamic context
   * @param qc query context
   * @throws QueryException query exception
   */
  void setFunc(final StaticFuncCall call, final boolean dynamic, final QueryContext qc)
      throws QueryException {
    final InputInfo info = call.info();
    final QNm name = call.name;
    final int arity = call.arity();
    final StaticFunc func = get(info.sc(), name, arity, dynamic);
    if(func != null) {
      if(func.expr == null) throw FUNCNOIMPL_X.get(func.info, func.name.prefixString());
      call.setFunc(func);
      // default values can only be assigned once all function calls have been resolved
      if(Checks.any(call.exprs, expr -> expr == Empty.UNDEFINED)) {
        if(dynamic) call.assignDefaults();
        else unassignedCalls.add(call);
      }
      if(func.updating) qc.updating();
    } else {
      final JavaCall java = JavaCall.get(name, call.exprs, qc, info);
      if(java == null) throw unknownFunctionError(name, arity, false, info);
      call.external = java;
      if(java.updating) qc.updating();
    }
  }

  /**
   * Resolves all function calls.
   * @param qc query context
   * @throws QueryException query exception
   */
  public void resolve(final QueryContext qc) throws QueryException {
    boolean resolved = true;
    for(final Unresolved ur : unresolvedRefs) {
      try {
        ur.ref.expr = ur.resolve.get();
      } catch(final QueryException ex) {
        qc.unresolved(ex);
        ur.ref.expr = Empty.VALUE;
        resolved = false;
      }
    }
    unresolvedRefs.clear();
    if(!resolved) return;

    // reject circular default values before assigning them
    final Cycles<Default> cycles = new Cycles<>() {
      @Override
      protected Iterable<Default> next(final Default dflt) {
        // inspect function calls; function items are skipped, as they are invoked at runtime
        final ArrayList<Default> list = new ArrayList<>();
        dflt.func.defaults[dflt.index].accept(new ASTVisitor() {
          @Override
          public boolean staticFuncCall(final StaticFuncCall call) {
            if(call.func() != null) add(call, list);
            return true;
          }
        });
        return list;
      }

      @Override
      protected QueryException error(final Default dflt) {
        final StaticFunc func = dflt.func;
        return CIRCDFLT_X_X.get(func.defaults[dflt.index].info(func.info), func.name.prefixId(),
            func.paramName(dflt.index).prefixString());
      }
    };
    final ArrayList<Default> list = new ArrayList<>();
    for(final StaticFuncCall call : unassignedCalls) add(call, list);
    for(final Default dflt : list) cycles.visit(dflt);
    for(final StaticFuncCall call : unassignedCalls) call.assignDefaults();
    unassignedCalls.clear();
  }

  /**
   * Adds the default values that will be assigned to a function call.
   * @param call function call
   * @param list list of default values
   */
  private static void add(final StaticFuncCall call, final ArrayList<Default> list) {
    final StaticFunc func = call.func();
    final int arity = func.arity();
    for(int a = 0; a < arity; a++) {
      if(call.arg(a) == Empty.UNDEFINED) list.add(new Default(func, a));
    }
  }

  /**
   * Checks if the updating semantics are satisfied.
   * @throws QueryException query exception
   */
  public void checkUp() throws QueryException {
    for(final StaticFunc func : this) func.checkUp();
  }

  /**
   * Checks if the functions annotated with %basex:memo can be memoized.
   * @throws QueryException query exception
   */
  public void checkMemo() throws QueryException {
    for(final StaticFunc func : this) func.checkMemo();
  }

  /**
   * Resets the compiled default expressions of all functions.
   */
  public void resetDefaults() {
    for(final StaticFunc func : this) func.resetDefaults();
  }

  /**
   * Registers all functions to be profiled.
   * @param profile function profile
   */
  public void profile(final FuncProfile profile) {
    for(final StaticFunc func : this) {
      if(func.profiled) profile.add(func);
    }
  }

  /**
   * Compiles all functions.
   * @param cc compilation context
   */
  public void compileAll(final CompileContext cc) {
    exposed = true;
    for(final StaticFunc func : this) func.compile(cc);
  }

  /**
   * Returns the function with the given name and arity.
   * @param sc static context
   * @param qname function name
   * @param arity function arity
   * @param dynamic {@code true} if function lookup should include the dynamic context
   * @return function if found, {@code null} otherwise
   */
  public StaticFunc get(final StaticContext sc, final QNm qname, final int arity,
      final boolean dynamic) {
    return get(sc, qname, arity, arity, dynamic);
  }

  /**
   * Indicates if a visible function with the given name exists at any arity.
   * @param sc static context
   * @param qname function name
   * @return {@code true} if a matching function exists
   */
  public boolean exists(final StaticContext sc, final QNm qname) {
    return get(sc, qname, 0, Integer.MAX_VALUE, false) != null;
  }

  /**
   * Returns a visible function with the given name and arity range.
   * @param sc static context
   * @param qname function name
   * @param min minimum function arity
   * @param max maximum function arity
   * @param dynamic {@code true} if function lookup should include the dynamic context
   * @return function if found, {@code null} otherwise
   */
  private StaticFunc get(final StaticContext sc, final QNm qname, final int min, final int max,
      final boolean dynamic) {
    final byte[] funcUri = qname.uri();
    final StaticFunc func = get(sc, moduleUri(sc, funcUri), qname, min, max);
    return func == null && (dynamic || sc.imports.contains(funcUri)) ?
      get(sc, funcUri, qname, min, max) : func;
  }

  /**
   * Returns a function with the given name, and arity in the given range, from the specified
   * module, preferring the function declared in the given static context.
   * @param sc static context ({@code null} to also return functions that are not visible)
   * @param modUri module URI
   * @param qname function name
   * @param min minimum arity
   * @param max maximum arity
   * @return function if found, {@code null} otherwise
   */
  private StaticFunc get(final StaticContext sc, final byte[] modUri, final QNm qname,
      final int min, final int max) {
    StaticFunc func = null;
    for(final StaticFunc sf : funcs(modUri, qname)) {
      if(min <= sf.arity() && max >= sf.min && (sc == null || sf.visible(sc))) {
        if(sf.sc == sc) return sf;
        if(func == null) func = sf;
      }
    }
    return func;
  }

  /**
   * Returns the functions with the given name from the specified module.
   * @param modUri module URI
   * @param qname function name
   * @return functions
   */
  private List<StaticFunc> funcs(final byte[] modUri, final QNm qname) {
    final QNmMap<ArrayList<StaticFunc>> funcsByName = funcsByModule.get(modUri);
    final ArrayList<StaticFunc> funcs = funcsByName != null ? funcsByName.get(qname) : null;
    return funcs != null ? funcs : Collections.emptyList();
  }

  /**
   * Returns the URI of the module in which a function is declared or looked up first.
   * @param sc static context
   * @param funcUri function URI
   * @return module URI
   */
  private static byte[] moduleUri(final StaticContext sc, final byte[] funcUri) {
    return Token.eq(funcUri, FN_URI) ? FN_URI : QNm.uri(sc.module);
  }

  /**
   * Returns the unions of the sequence types for function calls of the specified function.
   * @param func function
   * @param cc compilation context
   * @return sequence types, or {@code null} if not all calls of the function are known
   */
  SeqType[] seqTypes(final StaticFunc func, final CompileContext cc) {
    final ArrayList<StaticFuncCall> calls = cc.calls(func);
    final int sl = func.arity();
    if(exposed || calls == null || sl == 0) return null;

    final SeqType[] seqTypes = new SeqType[sl];
    for(final StaticFuncCall call : calls) {
      for(int s = 0; s < sl; s++) {
        final SeqType st = call.argType(s), stOld = seqTypes[s];
        seqTypes[s] = stOld == null ? st : stOld.union(st);
      }
    }
    return seqTypes;
  }

  /**
   * Creates an exception for an unknown function.
   * @param name function name
   * @param arity function arity
   * @param literal literal flag
   * @param info input info
   * @return query exception
   */
  QueryException unknownFunctionError(final QNm name, final int arity, final boolean literal,
      final InputInfo info) {

    final byte[] funcUri = name.uri();
    final StaticFunc sf = get(null, funcUri, name, arity, arity);
    if(sf != null) return sf.anns.contains(Annotation.PRIVATE) ? FUNCPRIVATE_X.get(info, name)
                                                               : INVISIBLEFUNC_X.get(info, name);
    final StaticContext sc = info.sc();
    final byte[] modUri = moduleUri(sc, funcUri);
    final ArrayList<StaticFunc> candidates = new ArrayList<>(funcs(modUri, name));
    if(!Token.eq(funcUri, modUri) && sc.imports.contains(funcUri)) {
      candidates.addAll(funcs(funcUri, name));
    }
    candidates.removeIf(func -> !func.visible(sc));
    final IntList arities = new IntList();
    for(final StaticFunc func : candidates) {
      for(int a = func.min; a <= func.arity(); a++) arities.add(a);
    }
    if(arities.isEmpty()) return similarError(name, info);

    final StaticFunc merged = merge(candidates);
    if(merged == null) return wrongArity(name.prefixString(), arity, arities, literal, info);
    // required parameters: smallest accepted arity that is not below the supplied one
    final int i = arities.ddo().sortedIndexOf(arity), p = i >= 0 ? i : -i - 1;
    final int min = arities.get(p < arities.size() ? p : 0);
    final String label = candidates.size() == 1 ? merged.paramString() :
      XQFunctionExpr.paramString(merged, a -> a >= min);
    if(literal || arity >= min) return wrongArity(label, arity, arities, literal, info);
    // first required parameter without argument
    int m = arity;
    while(merged.defaults[m] != null) m++;
    return PARAMMISSING_X_X.get(info, label, merged.paramName(m).prefixString());
  }

  /**
   * Returns the candidate with the most parameters if all candidates share its parameter names.
   * @param candidates candidate functions with the same name
   * @return candidate with the most parameters, or {@code null} if the candidates cannot be merged
   */
  private static StaticFunc merge(final ArrayList<StaticFunc> candidates) {
    StaticFunc longest = candidates.getFirst();
    for(final StaticFunc func : candidates) {
      if(func.arity() > longest.arity()) longest = func;
    }
    for(final StaticFunc func : candidates) {
      for(int a = 0; a < func.arity(); a++) {
        if(!func.paramName(a).eq(longest.paramName(a))) return null;
      }
    }
    return longest;
  }

  /**
   * Throws an exception if the name of a function is similar to the specified function name.
   * @param qname function name
   * @param info input info (can be {@code null})
   * @return exception
   */
  QueryException similarError(final QNm qname, final InputInfo info) {
    // name as written: keep a supplied prefix
    final byte[] name = qname.hasPrefix() ? qname.string() : qname.prefixString(FN_URI);
    final String removed = Removed.function(Token.string(qname.prefixId()));
    if(removed != null) return WHICHFUNC_X.get(info, Util.info("% (%)", name, removed));
    final byte[] local = Token.lc(qname.local()), uri = qname.uri();
    // built-in function in the same URI (Levenshtein with prefix fallback)
    QNm similar = Levenshtein.similarOrPrefix(qname.local(), Functions.BUILT_IN.keys(),
        o -> Token.eq(uri, o.uri()) && !Functions.HIDDEN.contains(o) ? o.local() : null);
    // fall back to visible local user-defined function
    if(similar == null && info != null) {
      final QNmSet names = new QNmSet();
      for(final StaticFunc func : this) {
        if(func.expr != null && func.visible(info.sc())) {
          names.add(func.name);
        }
      }
      similar = Levenshtein.similarOrPrefix(qname.local(), names.keys(), QNm::local);
    }
    // fall back to identical local name in a different URI (namespace hint)
    if(similar == null) {
      for(final QNm qnm : Functions.BUILT_IN) {
        if(Token.eq(Token.lc(qnm.local()), local) && !Functions.HIDDEN.contains(qnm)) {
          similar = qnm;
          break;
        }
      }
    }
    // suggestion in the same namespace: reuse the supplied prefix
    return WHICHFUNC_X.get(info, Strings.similar(name, similar, qnm ->
      qname.hasPrefix() && Token.eq(qnm.uri(), uri) ? qname.withLocal(qnm.local()) :
      qnm.prefixString(FN_URI)));
  }

  /**
   * Adds the copies of all functions to the specified target.
   * @param target target functions
   * @param cc compilation context
   */
  public void copy(final StaticFuncs target, final CompileContext cc) {
    cc.decls(funcsByModule, target.funcsByModule);
  }

  @Override
  public Iterator<StaticFunc> iterator() {
    return list().iterator();
  }

  /**
   * Returns all functions.
   * @return functions
   */
  private ArrayList<StaticFunc> list() {
    final ArrayList<StaticFunc> list = new ArrayList<>();
    for(final QNmMap<ArrayList<StaticFunc>> funcsByName : funcsByModule.values()) {
      for(final ArrayList<StaticFunc> funcs : funcsByName.values()) list.addAll(funcs);
    }
    return list;
  }

  @Override
  public void toXml(final QueryPlan plan) {
    if(!funcsByModule.isEmpty()) plan.add(plan.create(this), list().toArray(StaticFunc[]::new));
  }

  @Override
  public void toString(final QueryString qs) {
    for(final StaticFunc func : this) if(func.compiled()) qs.token(func).newline();
  }

  /**
   * An unresolved function reference and the function that resolves it.
   * @param ref function reference
   * @param resolve function to resolve the reference
   */
  private record Unresolved(FuncRef ref, QuerySupplier<Expr> resolve) { }

  /**
   * A reference to an initially unresolved function call or named function item, to be resolved
   * after parsing, when all user-defined function declarations have been processed.
   */
  private static final class FuncRef extends Single {
    /**
     * Constructor.
     */
    FuncRef() {
      super(null, null, Types.ITEM_ZM);
    }

    @Override
    public void checkUp() throws QueryException {
      expr.checkUp();
    }

    @Override
    public boolean vacuous() {
      return expr.vacuous();
    }

    @Override
    public Expr compile(final CompileContext cc) throws QueryException {
      return expr.compile(cc);
    }

    @Override
    public Value value(final QueryContext qc) throws QueryException {
      // defaults assigned at runtime are not compiled
      return expr.value(qc);
    }

    @Override
    public boolean accept(final ASTVisitor visitor) {
      return expr != null && super.accept(visitor);
    }

    @Override
    public int exprSize() {
      return expr.exprSize();
    }

    @Override
    public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
      return expr.copy(cc, vm);
    }

    @Override
    public void toString(final QueryString qs) {
      expr.toString(qs);
    }
  }
}
