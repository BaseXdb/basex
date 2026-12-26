package org.basex.query;

import java.io.*;
import java.util.*;
import java.util.function.*;

import org.basex.core.*;
import org.basex.query.ann.*;
import org.basex.query.expr.*;
import org.basex.query.expr.List;
import org.basex.query.expr.constr.*;
import org.basex.query.expr.gflwor.*;
import org.basex.query.expr.path.*;
import org.basex.query.func.*;
import org.basex.query.func.Function;
import org.basex.query.func.fn.*;
import org.basex.query.QueryInfo.*;
import org.basex.query.scope.*;
import org.basex.query.util.*;
import org.basex.query.util.hash.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.ft.*;
import org.basex.util.hash.*;

/**
 * Compilation context.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CompileContext {
  /**
   * Compile-time simplifications.
   * Common rule: a parent requests, for each operand, the mode that matches the context in which it
   * consumes that operand's value (see the {@code Requested by} lists); operands that are passed on
   * unchanged are left untouched. This is why some expressions simplify all operands (e.g.
   * {@link Arith}), only a name ({@link CElem}), or only a single argument ({@link Lookup}).
   * An operand that can benefit from the requested context rewrites itself ({@code Evaluated by}).
   * @see Expr#simplifyFor(Simplify, CompileContext)
   */
  public enum Simplify {
    /**
     * EBV checks.
     * Requested by {@link If}, {@link Logical}, {@link Preds}, {@link Condition}, {@link Where},
     * {@link FnBoolean}, {@link FnNot}.
     * Evaluated by {@link Expr}, {@link Filter}, {@link List}, {@link SimpleMap}, {@link Path}
     * and others.
     */
    EBV,
    /**
     * Atomizations.
     * Requested by {@link FnData}, {@link FnDistinctValues}, {@link GroupSpec}, {@link OrderKey},
     * {@link Lookup}, {@link TypeCheck}, {@link CmpG}, {@link Range} and others.
     * Evaluated by {@link Cast}, {@link TypeCheck}, {@link CNode}, {@link FnData}.
     */
    DATA,
    /**
     * String arguments: atomized values that are converted to strings.
     * Requested by {@link Cast}, {@link CmpG}, {@link StandardFunc} and others.
     * Evaluated by {@link Cast}, {@link TypeCheck}, {@link CNode}, {@link FnData},
     * {@link FnString}, {@link FnReplicate}, {@link Seq}.
     */
    STRING,
    /**
     * String values of items, which are not atomized (arrays and maps have no string value).
     * Requested by {@link FnString}.
     * Evaluated by {@link Cast}, {@link TypeCheck}, {@link CNode}, {@link FnData},
     * {@link FnString}, {@link Seq} and others.
     */
    STRING_VALUE,
    /**
     * Double arguments: atomized values that are converted to doubles.
     * Requested by {@link Arith}, {@link Unary}, {@link FnSum}, {@link StandardFunc} and others.
     * Evaluated by {@link Cast}, {@link TypeCheck}, {@link CNode}, {@link FnData},
     * {@link FnReplicate}.
     */
    NUMBER,
    /**
     * Predicate checks.
     * Requested by {@link Preds}.
     * Evaluated by {@link Expr}, {@link FnData}, {@link Cast}, {@link TypeCheck},
     * {@link SimpleMap}, {@link FnReplicate}.
     */
    PREDICATE,
    /**
     * Distinct values: duplicates are irrelevant, the order of the results is relevant.
     * Requested by {@link FnDistinctValues}.
     * Evaluated by {@link Filter}, {@link List}, {@link SimpleMap} and others.
     */
    DISTINCT,
    /**
     * Sets: duplicates and the order of the results are irrelevant.
     * Requested by {@link CmpG}, {@link FnMin}, {@link Pos} and others.
     * Evaluated by {@link Filter}, {@link List}, {@link FnReverse}, {@link FnSortBy}
     * and others.
     */
    SET,
    /**
     * Identical items: only duplicates of the same item are irrelevant.
     * Requested by {@link Filter}.
     * Evaluated by {@link List}, {@link FnReplicate}, {@link Seq} and others.
     */
    IDENTICAL,
    /**
     * Counts: only the number of results is relevant.
     * Requested by {@link FnCount} and others.
     * Evaluated by {@link Filter}, {@link GFLWOR}, {@link FnReverse} and others.
     */
    COUNT,
    /**
     * Existence checks: only the presence of results is relevant.
     * Requested by {@link FnEmpty} and {@link FnExists}.
     * Evaluated by {@link Filter}, {@link GFLWOR}, {@link FnDistinctValues} and others.
     */
    EXISTENCE;

    /**
     * Checks if this is one of the specified candidates.
     * @param candidates candidates
     * @return result of check
     */
    public boolean oneOf(final Simplify... candidates) {
      return Enums.oneOf(this, candidates);
    }

    /**
     * Returns the mode for operands that are converted to the preferred numeric type.
     * @param sc static context
     * @return {@link #NUMBER} or {@link #DATA}
     */
    public static Simplify numeric(final StaticContext sc) {
      return sc.numericType() == BasicType.DOUBLE ? NUMBER : DATA;
    }

    /**
     * Indicates if the value is interpreted as a condition.
     * @return result of check
     */
    public boolean conditional() {
      return oneOf(EBV, PREDICATE);
    }

    /**
     * Indicates if the value is atomized.
     * @return result of check
     */
    public boolean atomizing() {
      return oneOf(DATA, STRING, NUMBER);
    }

    /**
     * Indicates if items are replaced by their atomized or string values.
     * @return result of check
     */
    public boolean itemValues() {
      return atomizing() || stringifying();
    }

    /**
     * Indicates if the value is converted to a string.
     * @return result of check
     */
    public boolean stringifying() {
      return oneOf(STRING, STRING_VALUE);
    }

    /**
     * Indicates if duplicates are irrelevant.
     * @return result of check
     */
    public boolean deduplicating() {
      return oneOf(DISTINCT, SET, IDENTICAL);
    }

    /**
     * Indicates if the order of the results is irrelevant.
     * @return result of check
     */
    public boolean unordered() {
      return oneOf(SET, COUNT, EXISTENCE);
    }
  }

  /** Limit for the size of sequences that are pre-evaluated. */
  public static final int MAX_PREEVAL = 1 << 18;
  /** Visitor that rejects values with function items. */
  private static final ASTVisitor NO_FUNCITEMS = new ASTVisitor() {
    @Override
    public boolean value(final Value value) {
      return funcItems(value);
    }

    @Override
    public boolean funcItem(final FuncItem func) {
      return false;
    }
  };
  /** Visitor that rejects references to global variables and functions. */
  private static final ASTVisitor LOCAL = new ASTVisitor() {
    @Override
    public boolean staticVar(final StaticVar var) {
      return false;
    }

    @Override
    public boolean staticFunc(final StaticFunc func) {
      return false;
    }
  };

  /** Query context. */
  public final QueryContext qc;
  /** Dynamic compilation. */
  public final boolean dynamic;
  /** Functions whose bodies are currently compiled or inlined. */
  private final ArrayDeque<XQFunctionExpr> entered = new ArrayDeque<>();
  /** Number of function bodies for evaluation in other queries that are currently compiled. */
  private int evals;
  /** Function calls in the query tree, grouped by function (can be {@code null}). */
  Map<StaticFunc, ArrayList<StaticFuncCall>> calls;
  /** Full-text options of the currently compiled full-text selection (can be {@code null}). */
  public FTOpt ftOpt;
  /** Copies of static declarations, indexed by their originals (can be {@code null}). */
  public Map<StaticDecl, StaticDecl> decls;
  /** Default expressions that are currently compiled. */
  public final Set<Expr> defaults = Collections.newSetFromMap(new IdentityHashMap<>());
  /** Number of optimizations while an expression is narrowed ({@code -1}: none is narrowed). */
  private int narrowed = -1;
  /** Messages on the steps of the current optimization (can be {@code null}). */
  private ArrayList<Message> messages;
  /** Messages that will be nested below the next one (can be {@code null}). */
  private ArrayList<Message> nested;
  /** Original state of an expression that will be replaced (can be {@code null}). */
  private Original original;

  /** Variable scope list. */
  private final ArrayDeque<VarScope> scopes = new ArrayDeque<>();
  /** Query focus list. */
  private final ArrayDeque<QueryFocus> focuses = new ArrayDeque<>();

  /**
   * Constructor.
   * @param qc query context
   * @param dynamic dynamic compilation
   */
  public CompileContext(final QueryContext qc, final boolean dynamic) {
    this.qc = qc;
    this.dynamic = dynamic;
  }

  /**
   * Returns the copy of a static declaration, or the declaration itself if it was not copied.
   * @param <T> declaration type
   * @param decl static declaration (can be {@code null})
   * @return declaration (can be {@code null})
   */
  @SuppressWarnings("unchecked")
  public <T extends StaticDecl> T decl(final T decl) {
    // if no code is copied, declared field variables are replaced by those of the query
    final StaticDecl copy = decls != null ? decls.get(decl) :
      decl instanceof final StaticVar sv ? qc.code.fields.mapped(sv) : null;
    return copy != null ? (T) copy : decl;
  }

  /**
   * Returns a list with the copies of static declarations, skipping declarations without copy.
   * @param <T> declaration type
   * @param list static declarations
   * @return new list
   */
  @SuppressWarnings("unchecked")
  public <T extends StaticDecl> ArrayList<T> decls(final ArrayList<T> list) {
    final ArrayList<T> copy = new ArrayList<>(list.size());
    for(final T decl : list) {
      // declarations that are not reachable have no copy
      final StaticDecl dc = decls.get(decl);
      if(dc != null) copy.add((T) dc);
    }
    return copy;
  }

  /**
   * Adds the copies of static declarations, grouped by module URI and name, to a target map.
   * @param <T> declaration type
   * @param source declarations
   * @param target target map
   */
  public <T extends StaticDecl> void decls(final TokenObjectMap<QNmMap<ArrayList<T>>> source,
      final TokenObjectMap<QNmMap<ArrayList<T>>> target) {
    for(final byte[] uri : source) {
      final QNmMap<ArrayList<T>> byName = source.get(uri), copies = new QNmMap<>();
      for(final ArrayList<T> originals : byName.values()) {
        final ArrayList<T> list = decls(originals);
        if(!list.isEmpty()) copies.put(list.getFirst().name, list);
      }
      target.put(uri, copies);
    }
  }

  /**
   * Returns the calls of a function in the query tree.
   * @param func function
   * @return calls, or {@code null} if they are unknown
   */
  public ArrayList<StaticFuncCall> calls(final StaticFunc func) {
    return calls != null ? calls.get(func) : null;
  }

  /**
   * Adds some compilation info for a position in the code.
   * @param info input info (can be {@code null})
   * @param string compilation info
   * @param ext text extensions
   */
  public void info(final InputInfo info, final String string, final Object... ext) {
    info(Severity.INFO, info, string, ext);
  }

  /**
   * Adds some compilation info with a severity, or counts it while an expression is narrowed.
   * @param severity severity
   * @param info input info (can be {@code null})
   * @param string compilation info
   * @param ext text extensions
   */
  public void info(final Severity severity, final InputInfo info, final String string,
      final Object... ext) {
    if(narrowed != -1) {
      narrowed++;
    } else if(qc.parent == null) {
      final Message message = qc.info.message(dynamic, severity, info, nested, string, ext);
      if(message != null) {
        // the steps are now part of the message
        if(nested != null) nested.clear();
        add(message);
      }
    }
  }

  /**
   * Adds a message to the current optimization or to the query info.
   * @param message message
   */
  private void add(final Message message) {
    if(messages == null) {
      qc.info.add(dynamic, message);
    } else if(messages.isEmpty() || !message.repeats(messages.getLast())) {
      messages.add(message);
    }
  }

  /**
   * Indicates if compilation info is collected.
   * @return result of check
   */
  private boolean active() {
    return narrowed == -1 && qc.parent == null && qc.info.active(dynamic);
  }

  /**
   * Runs code and nests its compilation info below the info that is reported for the result.
   * @param <T> result type
   * @param code code to be run
   * @param report function that adds compilation info for the result, unless it is {@code null}
   * @return result
   * @throws QueryException query exception
   */
  public <T> T nest(final QuerySupplier<T> code, final Consumer<T> report) throws QueryException {
    return nest(null, code, report);
  }

  /**
   * Runs code that may replace an expression, and nests its compilation info.
   * @param <T> result type
   * @param expr expression, reported in its original state (can be {@code null})
   * @param code code to be run
   * @param report function that adds compilation info for the result, unless it is {@code null}
   * @return result
   * @throws QueryException query exception
   */
  public <T> T nest(final Expr expr, final QuerySupplier<T> code, final Consumer<T> report)
      throws QueryException {

    if(!active()) {
      final T result = code.get();
      if(result != null) report.accept(result);
      return result;
    }

    final ArrayList<Message> outer = messages, inner = new ArrayList<>();
    final Original org = expr != null ? new Original(expr) : null;
    messages = inner;
    try {
      final T result = code.get();
      messages = outer;
      nested = inner;
      original = org;
      if(result != null) report.accept(result);
      return result;
    } finally {
      messages = outer;
      nested = null;
      original = null;
      // steps are left if nothing was reported, or if an error was raised
      inner.forEach(this::add);
    }
  }

  /**
   * Returns the string of an expression that is about to be modified.
   * @param expr expression
   * @return string, or {@code null} if no compilation info is collected
   */
  public String string(final Expr expr) {
    return active() ? expr.toString() : null;
  }

  /**
   * Adds some compilation info for an expression that has been modified.
   * @param string compilation info for the description, the old string and the expression
   * @param expr modified expression
   * @param old old string (see {@link #string(Expr)}, can be {@code null})
   */
  public void changed(final String string, final Expr expr, final String old) {
    info(expr.info(), string, (Supplier<?>) expr::description, old, expr);
  }

  /**
   * Adds some compilation info for an expression that has been modified by nested code.
   * @param string compilation info for the description, the old string and the expression
   * @param expr modified expression (see {@link #nest(Expr, QuerySupplier, Consumer)})
   */
  public void changed(final String string, final Expr expr) {
    info(expr.info(), string, (Supplier<?>) expr::description,
      original != null ? original.string : null, expr);
  }

  /**
   * Indicates if an expression is independent of the context, global variables and functions.
   * @param expr expression that has not been compiled yet
   * @return result of check
   */
  public static boolean local(final Expr expr) {
    return !expr.has(Flag.CTX) && expr.accept(LOCAL);
  }

  /**
   * Compiles a condition and reports it if its value is constant.
   * @param cond condition
   * @param info input info (can be {@code null})
   * @param compile function that compiles the condition
   * @return compiled condition
   * @throws QueryException query exception
   */
  public Expr condition(final Expr cond, final InputInfo info, final QuerySupplier<Expr> compile)
      throws QueryException {
    // literals, global variables and function calls may have been used on purpose,
    // and a different context value may be bound the next time
    final InputInfo ii = cond.info(info);
    final String string = !dynamic && cond.exprSize() > 1 && local(cond) ? cond.toString() : null;
    final Expr expr = compile.get();
    // paths without results have already been reported
    if(string != null && expr instanceof Value && expr != Empty.VALUE) {
      info(Severity.WARNING, ii, QueryText.OPTCOND_X_X,
        expr instanceof final Bln bln ? bln.bool(ii) : expr, string);
    }
    return expr;
  }

  /**
   * Returns the number of optimizations while an expression is narrowed.
   * @return number of optimizations ({@code -1}: no expression is narrowed)
   */
  public int narrowed() {
    return narrowed;
  }

  /**
   * Runs code that narrows an expression: optimizations are counted, but not reported.
   * @param <T> result type
   * @param code code to be run
   * @return result
   * @throws QueryException query exception
   */
  public <T> T narrow(final QuerySupplier<T> code) throws QueryException {
    final int n = narrowed;
    narrowed = 0;
    try {
      return code.get();
    } finally {
      narrowed = n;
    }
  }

  /**
   * Runs code on the body of a function, unless the body is already being compiled or inlined.
   * @param <T> result type
   * @param func function
   * @param code code to be run
   * @return result, or {@code null} if the body is already being compiled or inlined
   * @throws QueryException query exception
   */
  public <T> T enter(final XQFunctionExpr func, final QuerySupplier<T> code) throws QueryException {
    if(entered.contains(func)) return null;
    entered.push(func);
    try {
      return code.get();
    } finally {
      entered.pop();
    }
  }

  /**
   * Pushes a new variable scope to the stack.
   * @param vs variable scope
   */
  public void pushScope(final VarScope vs) {
    scopes.add(vs);
  }

  /**
   * Removes and returns the current variable scope.
   * @return removed element
   */
  public VarScope removeScope() {
    return scopes.removeLast();
  }

  /**
   * Prepares the variable scope for being compiled.
   * This method should be run after compiling a scope.
   * @param scope scope
   */
  public void removeScope(final Scope scope) {
    removeScope().cleanUp(scope);
  }

  /**
   * Pushes the variable scope of a function body to the stack.
   * @param vs variable scope
   * @param anns annotations of the function
   */
  public void pushScope(final VarScope vs, final AnnList anns) {
    pushScope(vs);
    if(anns.contains(Annotation._BASEX_EVAL)) evals++;
  }

  /**
   * Removes the variable scope of a function body from the stack.
   * @param scope scope
   * @param anns annotations of the function
   */
  public void removeScope(final Scope scope, final AnnList anns) {
    if(anns.contains(Annotation._BASEX_EVAL)) evals--;
    removeScope(scope);
  }

  /**
   * Indicates if the dynamic context (databases, current time) can be accessed at compile time.
   * @return result of check
   */
  public boolean dynamicContext() {
    // functions annotated with %basex:eval are passed on to other queries (jobs)
    return dynamic && evals == 0;
  }

  /**
   * Indicates if a value can be coerced to the specified type at compile time.
   * @param value value
   * @param st type (can be {@code null})
   * @return result of check
   */
  public boolean evaluable(final Value value, final SeqType st) {
    return st == null || (!largeResult(value) || value.seqType().instanceOf(st)) && evaluable(st);
  }

  /**
   * Indicates if values of the specified type can be built at compile time.
   * @param st type (can be {@code null})
   * @return result of check
   */
  public boolean evaluable(final SeqType st) {
    if(st == null) return true;
    // templates: function items are created by each query
    if(qc.generic && hasFuncs(st.type, Collections.newSetFromMap(new IdentityHashMap<>())))
      return false;
    if(qc.code.fields.isEmpty() || dynamicContext()) return true;
    // record initializers and constraints may access databases, which are not locked yet
    for(final Expr init : RecordType.inits(st.type)) {
      if(!(init instanceof final StaticVarRef ref && ref.constant(qc))) return false;
    }
    return true;
  }

  /**
   * Indicates if the specified type is or contains a function type.
   * @param type type
   * @param visited visited record types
   * @return result of check
   */
  private static boolean hasFuncs(final Type type, final Set<Type> visited) {
    final Type tp = type.deref();
    return switch(tp) {
      case final ChoiceItemType cit -> Checks.any(cit.types, t -> hasFuncs(t, visited));
      // record types may be recursive
      case final ShapeType st -> visited.add(st) &&
        Checks.any(st.fields().values(), f -> hasFuncs(f.seqType().type, visited));
      case final MapType mt -> hasFuncs(mt.valueType().type, visited);
      case final ArrayType at -> hasFuncs(at.memberType().type, visited);
      default -> tp instanceof FuncType;
    };
  }

  /**
   * Pushes the current query focus onto the stack and, if possible, assigns a new dummy item.
   * @param expr focus expression (can be {@code null})
   * @param item focus single item
   */
  public void pushFocus(final Expr expr, final boolean item) {
    focuses.add(qc.focus);
    final QueryFocus qf = new QueryFocus();
    if(expr != null) qf.value = new Dummy(expr, item);
    qc.focus = qf;
  }

  /**
   * Assigns a new dummy item to the query focus.
   * @param expr focus expression
   * @param item focus single item
   */
  public void updateFocus(final Expr expr, final boolean item) {
    qc.focus.value = new Dummy(expr, item);
  }

  /**
   * Assigns a new context size to the query focus.
   * @param size context size
   */
  public void updateFocus(final long size) {
    qc.focus.size = size;
  }

  /**
   * Evaluates a function within the focus of the supplied expression.
   * @param expr focus expression (can be {@code null})
   * @param item focus single item
   * @param func function to evaluate
   * @param <T> result type
   * @return result of the function
   * @throws QueryException query exception
   */
  public <T> T get(final Expr expr, final boolean item, final QuerySupplier<T> func)
      throws QueryException {
    pushFocus(expr, item);
    try {
      return func.get();
    } finally {
      removeFocus();
    }
  }

  /**
   * Removes the current query focus from the stack.
   */
  public void removeFocus() {
    qc.focus = focuses.pollLast();
  }

  /**
   * Returns the specified expression or, if it is absent, the current focus value.
   * @param expr expression (can be {@code null})
   * @return expression or focus value (can be {@code null})
   */
  public Expr focusOr(final Expr expr) {
    return expr != null ? expr : qc.focus.value;
  }

  /**
   * Returns the current variable scope.
   * @return variable scope
   */
  public VarScope vs() {
    return scopes.getLast();
  }

  /**
   * Creates a new untyped variable in the current scope.
   * @param name name of the variable
   * @param info input info
   * @return variable
   */
  public Var var(final String name, final InputInfo info) {
    return var(new QNm(name), null, info);
  }

  /**
   * Creates a new variable in the current scope.
   * @param name name of the variable
   * @param type declared type (can be {@code null})
   * @param info input info
   * @return variable
   */
  public Var var(final QNm name, final SeqType type, final InputInfo info) {
    return vs().addNew(name, type, qc, info);
  }

  /**
   * Creates a new copy of the given variable in this scope.
   * @param var variable to copy (can be {@code null})
   * @param vm variable mapping (can be {@code null})
   * @return new variable, or {@code null} if the supplied variable is {@code null}
   */
  public Var copy(final Var var, final IntObjectMap<Var> vm) {
    if(var == null) return null;
    final VarScope vs = vs();
    final Var vr = vs.add(new Var(var, qc));
    if(vm != null) vm.put(var.id, vr);
    return vr;
  }

  /**
   * Pre-evaluates the specified expression.
   * @param expr expression
   * @return value, or {@code fn:error} instance if evaluation fails
   */
  public Expr preEval(final Expr expr) {
    if(!evaluable(expr.seqType())) return expr;
    // dynamic errors are only raised if the expression is evaluated at runtime
    Expr result;
    try {
      result = expr.value(qc);
      // templates: bodies of function items may refer to declarations, which will be copied
      if(qc.generic && !result.accept(NO_FUNCITEMS)) result = expr;
    } catch(final QueryException ex) {
      result = FnError.get(ex);
    } catch(final StackOverflowError | ArraySizeException | UncheckedIOException ex) {
      // templates: the available stack size depends on the query
      result = qc.generic ? expr : FnError.get(QueryError.limitError(ex, expr.info()));
    } catch(final Deferred ignore) {
      result = expr;
    } finally {
      // discard caches of the evaluated expression
      qc.exprCaches.remove(expr);
    }
    return replaceWith(expr, result, result instanceof Value);
  }

  /** Raised if an expression of a template cannot be pre-evaluated, but only by each query. */
  public static final class Deferred extends RuntimeException {
    /** Constructor. */
    Deferred() {
      super(null, null, false, false);
    }
  }

  /**
   * Replaces the specified expression with an empty sequence.
   * @param expr original expression
   * @return optimized expression
   */
  public Expr emptySeq(final Expr expr) {
    return replaceWith(expr, Empty.VALUE, false);
  }

  /**
   * Replaces an expression with a simplified one and simplifies the result expression.
   * As the simplified expression may have a different type, no type refinement is performed.
   * @param expr original expression
   * @param result resulting expression
   * @param mode mode of simplification
   * @return simplified or original expression
   * @throws QueryException query exception
   */
  public Expr simplify(final Expr expr, final Expr result, final Simplify mode)
      throws QueryException {
    return result != expr ?
      replace(expr, result, false, QueryText.OPTSIMPLIFY).simplifyFor(mode, this) :
      result.simplify(mode, this);
  }

  /**
   * Replaces an expression with a simplified one.
   * @param expr original expression
   * @param code code that returns the resulting or original expression (can be {@code null})
   * @return result of the code (can be {@code null})
   * @throws QueryException query exception
   */
  public Expr simplify(final Expr expr, final QuerySupplier<Expr> code) throws QueryException {
    // the original expression is not modified: its string is only created if it is reported
    return nest(code, result -> replace(expr, result, false, QueryText.OPTSIMPLIFY));
  }

  /**
   * Replaces an expression with a simplified one and simplifies the result expression.
   * @param expr original expression
   * @param code code that returns the resulting or original expression
   * @param mode mode of simplification
   * @return simplified or original expression
   * @throws QueryException query exception
   */
  public Expr simplify(final Expr expr, final QuerySupplier<Expr> code, final Simplify mode)
      throws QueryException {
    final Expr result = simplify(expr, code);
    return result != expr ? result.simplifyFor(mode, this) : result.simplify(mode, this);
  }

  /**
   * Replaces an expression with the specified one.
   * @param expr original expression
   * @param result resulting expression
   * @return optimized expression
   */
  public Expr replaceWith(final Expr expr, final Expr result) {
    return replaceWith(expr, result, true);
  }

  /**
   * Replaces an expression with the specified one.
   * @param expr original expression
   * @param result resulting expression
   * @param refine refine type
   * @return optimized expression
   */
  public Expr replaceWith(final Expr expr, final Expr result, final boolean refine) {
    final boolean eval = !(expr instanceof Value) && result instanceof Value;
    return replace(expr, result, refine, eval ? QueryText.OPTEVALUATE : QueryText.OPTREWRITE);
  }

  /**
   * Replaces an expression with the result of the specified code.
   * @param expr original expression
   * @param code code that returns the resulting or original expression (can be {@code null})
   * @return result of the code (can be {@code null})
   * @throws QueryException query exception
   */
  public Expr replaceWith(final Expr expr, final QuerySupplier<Expr> code) throws QueryException {
    return replaceWith(expr, code, true);
  }

  /**
   * Replaces an expression with the result of the specified code.
   * @param expr original expression
   * @param code code that returns the resulting or original expression (can be {@code null})
   * @param refine refine type
   * @return result of the code (can be {@code null})
   * @throws QueryException query exception
   */
  public Expr replaceWith(final Expr expr, final QuerySupplier<Expr> code, final boolean refine)
      throws QueryException {
    return nest(expr, code, result -> replaceWith(expr, result, refine));
  }

  /**
   * Replaces an expression with the specified one.
   * @param expr original expression
   * @param result resulting expression
   * @param refine refine type
   * @param verb type of the replacement
   * @return optimized expression
   */
  private Expr replace(final Expr expr, final Expr result, final boolean refine,
      final String verb) {
    if(result != expr) {
      info(expr.info(result.info()), "%", (Supplier<String>) () -> {
        final Original org = original != null && original.expr == expr ? original :
          new Original(expr);
        return org.replace(result, verb);
      });
      if(refine) result.refineType(expr);
    }
    return result;
  }

  /**
   * Original state of an expression that will be replaced.
   * @param expr expression
   * @param desc description
   * @param string string representation ({@code null} if the replacement is not reported)
   */
  private record Original(Expr expr, String desc, byte[] string) {
    /**
     * Constructor.
     * @param expr expression
     */
    private Original(final Expr expr) {
      // skip lists with a single operand: (E) → E
      this(expr, expr.description(), expr instanceof List && expr.args().length == 1 ? null :
        QueryError.normalize(expr, null));
    }

    /**
     * Returns the compilation info for the replacement of the expression.
     * @param result resulting expression
     * @param verb type of the replacement
     * @return info string (can be empty)
     */
    private String replace(final Expr result, final String verb) {
      if(string == null) return "";

      final String resDesc = result.description();
      final byte[] resString = QueryError.normalize(result, null);
      final boolean eqDesc = desc.equals(resDesc), eqString = Token.eq(string, resString);
      // skip literals and changes of the implementation (chopped strings may be different)
      final byte[] dots = Token.token(QueryText.DOTS);
      if(eqString && (result instanceof Value || eqDesc && !Token.endsWith(string, dots)))
        return "";

      final TokenBuilder tb = new TokenBuilder().add(verb).add(' ').add(desc);
      if(eqString && !eqDesc) tb.add(" to ").add(resDesc);
      tb.add(": ").add(string);
      if(!eqString) tb.add(" -> ").add(resString);
      return tb.toString();
    }
  }

  /**
   * Compiles an expression or creates an error.
   * @param expr expression
   * @param error return error instead of {@code fn:error} instance
   * @return compiled expression or error
   * @throws QueryException query exception
   */
  public Expr compileOrError(final Expr expr, final boolean error) throws QueryException {
    try {
      return expr.compile(this);
    } catch(final QueryException ex) {
      if(error) throw ex;
      return error(expr, ex);
    } catch(final StackOverflowError | ArraySizeException | UncheckedIOException ex) {
      qc.checkGeneric();
      final QueryException qe = QueryError.limitError(ex, expr.info());
      if(error) throw qe;
      return FnError.get(qe);
    }
  }

  /**
   * Replaces an expression with an error that will be raised at runtime.
   * @param expr original expression
   * @param ex exception
   * @return {@code fn:error} instance
   */
  public Expr error(final Expr expr, final QueryException ex) {
    final Expr error = FnError.get(ex);
    // errors are not counted as optimizations while an expression is narrowed
    return narrowed == -1 ? replaceWith(expr, error, false) : error;
  }

  /**
   * Creates and returns an optimized instance of the specified function.
   * @param function function
   * @param info input info (can be {@code null})
   * @param exprs expressions
   * @return function
   * @throws QueryException query exception
   */
  public Expr function(final AFunction function, final InputInfo info, final Expr... exprs)
      throws QueryException {
    return function.get(info, exprs).optimize(this);
  }

  /**
   * Creates a list with an expression to be absorbed and the actual result expression.
   * @param expr expression to be absorbed
   * @param result result expression
   * @param info input info (can be {@code null})
   * @return function
   * @throws QueryException query exception
   */
  public Expr voidAndReturn(final Expr expr, final Expr result, final InputInfo info)
      throws QueryException {
    // void(E, true()), R → R
    if(!expr.has(Flag.NDT)) return result;
    // an expression may be nondeterministic during compilation, deterministic during optimization:
    // let $x := E return 1 → void(E, true()), 1 → 1
    return List.get(this, info, function(Function.VOID, info, expr, Bln.TRUE), result);
  }

  /**
   * Replicates an expression.
   * @param expr expression
   * @param count count expression
   * @param info input info (can be {@code null})
   * @return function
   * @throws QueryException query exception
   */
  public Expr replicate(final Expr expr, final Expr count, final InputInfo info)
      throws QueryException {
    final ExprList args = new ExprList().add(expr).add(count);
    // force repeated evaluation for side-effecting input
    if(expr.has(Flag.NDT, Flag.CNS)) args.add(Bln.TRUE);
    return function(Function.REPLICATE, info, args.finish());
  }

  /**
   * Returns an unrolled expression list.
   * @param expr expression to analyze
   * @param single unroll expressions and medium-size lists that yield single items
   * @param info input info (can be {@code null})
   * @return expression list or {@code null}
   */
  public ExprList unroll(final Expr expr, final boolean single, final InputInfo info) {
    final Consumer<ExprList> add;
    final long size = expr.size(), limit = qc.option(MainOptions.UNROLLLIMIT);
    if(single && size == 1) {
      // expression yielding single item: <a/>
      add = exprs -> exprs.add(expr);
    } else if(expr instanceof final Seq seq && size <= limit) {
      // sequence: 'a', 'b', 'c'
      add = exprs -> { for(final Item item : seq) exprs.add(item); };
    } else if(expr instanceof List && (single ?
        size <= limit && Checks.all(expr.args(), ex -> ex.seqType().one()) :
        expr.args().length <= limit)) {
      // list: <a/>, <b/>
      add = exprs -> { for(final Expr ex : expr.args()) exprs.add(ex); };
    } else {
      return null;
    }

    info(expr.info(info), QueryText.OPTUNROLL_X, expr);
    final ExprList exprs = new ExprList();
    add.accept(exprs);
    return exprs;
  }

  /**
   * Checks if all specified expressions are values (possibly of small size).
   * @param limit check if result size of any expression exceeds {@link #MAX_PREEVAL}
   * @param exprs expressions
   * @return result of check
   */
  public boolean values(final boolean limit, final Expr... exprs) {
    for(final Expr expr : exprs) {
      if(!(expr instanceof Value) || limit && largeResult(expr)) return false;
    }
    return true;
  }

  /**
   * Checks if an expression yields a large result.
   * @param expr expression
   * @return result of check
   */
  public boolean largeResult(final Expr expr) {
    return expr.size() > MAX_PREEVAL;
  }

  /**
   * Checks if the conditions are given for inlining a function body.
   * @param anns annotations
   * @param expr expression (function body)
   * @param unlimited ignore the size limit of enabled inlining
   * @return result of check
   */
  public boolean inlineable(final AnnList anns, final Expr expr, final boolean unlimited) {
    // the calls of debugged functions must be preserved
    if(qc.debug() != null) return false;
    final Ann inline = anns.get(Annotation._BASEX_INLINE);
    final long limit;
    if(inline != null) {
      final Value value = inline.value();
      limit = value.isEmpty() ? Long.MAX_VALUE : ((ANum) value.itemAt(0)).itr();
    } else if(anns.contains(Annotation._BASEX_LOCK)) {
      limit = 0;
    } else {
      limit = qc.option(MainOptions.INLINELIMIT);
      if(unlimited && limit > 0) return true;
    }
    return limit > 0 && expr.exprSize() < limit;
  }

  /**
   * Inlines a function body: binds the arguments to the parameters of the function.
   * @param params function parameters
   * @param exprs arguments
   * @param bindings bindings for non-local variables (can be {@code null})
   * @param body function body
   * @param declType declared return type (can be {@code null})
   * @param info input info (can be {@code null})
   * @return inlined expression
   * @throws QueryException query exception
   */
  public Expr inline(final Var[] params, final Expr[] exprs, final Map<Var, Expr> bindings,
      final Expr body, final SeqType declType, final InputInfo info) throws QueryException {

    // create let bindings for all parameters and non-local variables
    final ArrayList<Clause> clauses = new ArrayList<>();
    final IntObjectMap<Var> vm = new IntObjectMap<>();
    final int pl = params.length;
    for(int p = 0; p < pl; p++) {
      clauses.add(new Let(copy(params[p], vm), exprs[p]).optimize(this));
    }
    if(bindings != null) {
      for(final Map.Entry<Var, Expr> entry : bindings.entrySet()) {
        clauses.add(new Let(copy(entry.getKey(), vm), entry.getValue()).optimize(this));
      }
    }

    // create the return clause; re-optimize references to parameters with refined types
    Expr expr = body.copy(this, vm);
    for(int p = 0; p < pl; p++) {
      // values will be inlined anyway
      final Var var = clauses.get(p).vars()[0];
      if(!(exprs[p] instanceof Value) && !var.seqType().eq(params[p].seqType())) {
        expr = InlineContext.refine(var, info, this).inline(expr);
      }
    }
    expr = expr.optimize(this);
    final Expr rtrn = declType == null ? expr : new TypeCheck(info, expr, declType).optimize(this);
    // declare function f($x) { $x + 1 }; f(E) → let $x := E return $x + 1
    return clauses.isEmpty() ? rtrn : new GFLWOR(info, clauses, rtrn).optimize(this);
  }
}
