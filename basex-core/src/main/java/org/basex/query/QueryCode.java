package org.basex.query;

import java.util.*;
import java.util.concurrent.*;

import org.basex.core.locks.*;
import org.basex.query.expr.CmpG;
import org.basex.query.expr.Expr;
import org.basex.query.expr.path.*;
import org.basex.query.func.*;
import org.basex.query.scope.*;
import org.basex.query.util.*;
import org.basex.query.util.index.*;
import org.basex.query.util.parse.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;

/**
 * Code of a query: declarations, modules, main module, context declaration, locks and output
 * declarations.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class QueryCode {
  /**
   * Declarations that are reachable from functions or the main module.
   * @param decls declarations
   * @param lookups indicates if declarations may be looked up at runtime (all are included then)
   */
  private record Reachable(List<StaticDecl> decls, boolean lookups) { }

  /** Static variables. */
  public final Variables vars = new Variables();
  /** Record field variables. */
  public final FieldVars fields;
  /** Functions. */
  public final StaticFuncs funcs = new StaticFuncs();
  /** Parsed and pre-declared modules. */
  final ModuleRegistry modules;
  /** User-defined locks. */
  public final LockList locks = new LockList();
  /** Output declarations: values and input infos, indexed by parameter names. */
  final LinkedHashMap<String, Object[]> outputs = new LinkedHashMap<>();
  /** Reachable declarations, indexed by their roots (functions or main module). */
  private final Map<List<Scope>, Reachable> reachable = new ConcurrentHashMap<>();

  /** Main module (root expression, can be {@code null}). */
  public MainModule main;
  /** Context value type (can be {@code null}). */
  SeqType ctxType;
  /** Input info of the context value declaration (can be {@code null}). */
  InputInfo ctxInfo;
  /** Context scope (can be {@code null}). */
  public ContextScope ctxValue;
  /** Indicates if context scope exists and is final. */
  boolean finalCtx;
  /** Indicates if the code was copied and must be specialized before dynamic compilation. */
  boolean copied;
  /** Indicates if the code includes shared library modules. */
  public boolean shared;
  /** Indicates if the parsed main expression is vacuous. */
  public boolean vacuous;
  /** Cached result of {@link #genericFields()} (can be {@code null}). */
  private Boolean generic;

  /**
   * Constructor.
   * @param parent code of the parent query (can be {@code null})
   */
  QueryCode(final QueryCode parent) {
    fields = new FieldVars(parent != null ? parent.fields : null);
    modules = new ModuleRegistry(parent != null ? parent.modules : null);
  }

  /**
   * Assigns a final context value.
   * @param value context value
   * @param sc static context
   */
  public void bindCtx(final Value value, final StaticContext sc) {
    ctxValue = new ContextScope(value, ctxType, new VarScope(), sc, ctxInfo, null);
    finalCtx = true;
  }

  /**
   * Copies this code to a query.
   * @param target query without code
   * @param roots functions or main module whose reachable declarations will be copied
   */
  void copy(final QueryContext target, final List<Scope> roots) {
    final CompileContext cc = new CompileContext(target, false);
    final Reachable reached = reachable.computeIfAbsent(roots, this::reachable);
    copy(reached.decls, fields, cc);

    final QueryCode code = target.code;
    funcs.copy(code.funcs, cc);
    vars.copy(code.vars, cc);
    fields.copy(code.fields, cc);
    modules.copy(code.modules, cc);
    code.locks.add(locks);
    code.outputs.putAll(outputs);
    if(main != null && roots.contains(main)) code.main = main.copy(cc);
    code.ctxType = ctxType;
    code.ctxInfo = ctxInfo;
    if(ctxValue != null) code.ctxValue = ctxValue.copy(cc);
    code.finalCtx = finalCtx;
    // functions may be looked up: all code is compiled by the query
    if(reached.lookups) code.reset();
    code.copied = !reached.lookups;
    code.vacuous = vacuous;
  }

  /**
   * Adds the declarations of a shared library module and its imported modules to this code.
   * @param library library module
   * @param code code of the library module
   * @throws QueryException query exception
   */
  void adopt(final LibraryModule library, final QueryCode code) throws QueryException {
    shared = true;
    // imported modules are declared first
    final ArrayList<LibraryModule> libraries = modules.adopt(code.modules);
    libraries.add(library);
    for(final LibraryModule lib : libraries) {
      for(final TypeDecl type : lib.sc.types.values()) modules.type(type);
      for(final StaticVar var : lib.vars) vars.declare(var);
      for(final StaticFunc func : lib.funcs) funcs.declare(func);
    }
    fields.adopt(code.fields);
    locks.add(code.locks);
  }

  /**
   * Copies declarations and assigns the copies to the compilation context.
   * @param originals declarations
   * @param fields variables that replace declared field variables (can be {@code null})
   * @param cc compilation context
   */
  private static void copy(final Collection<StaticDecl> originals, final FieldVars fields,
      final CompileContext cc) {
    final IdentityHashMap<StaticDecl, StaticDecl> decls = new IdentityHashMap<>(originals.size());
    cc.decls = decls;
    // create declarations first, as expressions may reference any of them
    for(final StaticDecl decl : originals) decls.put(decl, decl.copyDecl(cc));
    if(fields != null) fields.map(decls);
    for(final StaticDecl decl : originals) decl.copyExprs(decls.get(decl), cc);
  }

  /**
   * Copies a record field variable of another query and all declarations it depends on.
   * @param var uncompiled variable
   * @param qc query context
   * @return copy
   */
  public static StaticVar copy(final StaticVar var, final QueryContext qc) {
    final Set<StaticDecl> decls = new HashSet<>();
    // functions that are looked up at runtime are those of the evaluating query
    collect(List.of(var), decls, null, true);
    final CompileContext cc = new CompileContext(qc, false);
    copy(decls, null, cc);
    return cc.decl(var);
  }

  /**
   * Prepares copied code for dynamic compilation.
   * @param cc compilation context (static compilation)
   * @throws QueryException query exception
   */
  void specialize(final CompileContext cc) throws QueryException {
    // enforce a new compilation, as permissions have not been checked for this query yet
    reset();
    // field initializers may be evaluated without being reachable from the main module
    fields.compile(cc);
  }

  /**
   * Resets all declarations and compiled default expressions.
   */
  private void reset() {
    for(final StaticDecl decl : decls()) decl.reset();
    funcs.resetDefaults();
  }

  /**
   * Returns all functions and variables, including those of record fields.
   * @return declarations
   */
  List<StaticDecl> decls() {
    final List<StaticDecl> decls = new ArrayList<>();
    funcs.forEach(decls::add);
    vars.forEach(decls::add);
    fields.forEach(decls::add);
    return decls;
  }

  /**
   * Resets declarations that depend on external variables, the context value, users or defaults.
   */
  void resetBound() {
    // left to each query: bound values may raise errors or be names of databases to be locked
    final ASTVisitor visitor = new ASTVisitor() {
      @Override
      public boolean staticVar(final StaticVar var) {
        // external variables are not compiled in templates
        return fields.mapped(var).compiled();
      }

      @Override
      public boolean staticFunc(final StaticFunc func) {
        return func == null || func.compiled();
      }

      @Override
      public boolean defaultValue(final StaticFunc func) {
        return false;
      }

      @Override
      public boolean lock(final String lock, final boolean write) {
        // the current user is resolved by each query
        return !Locking.USER.equals(lock);
      }

      @Override
      public boolean subScope(final Scope scope) {
        return scope.visit(this);
      }
    };
    // repeated until no more declarations depend on those that have been reset
    final List<StaticDecl> decls = decls();
    boolean reset;
    do {
      reset = false;
      for(final StaticDecl decl : decls) {
        if(decl.compiled() && (decl instanceof final StaticVar sv && sv.has(Flag.CTX) ||
            !decl.visit(visitor))) {
          decl.reset();
          reset = true;
        }
      }
    } while(reset);
  }

  /**
   * Returns the number of expressions of the main module and all declarations.
   * @return number of expressions
   */
  long exprs() {
    long exprs = main != null ? main.expr.exprSize() : 0;
    for(final StaticDecl decl : decls()) {
      if(decl.expr != null) exprs += decl.expr.exprSize();
    }
    return exprs;
  }

  /**
   * Returns the function that is declared at the location of the specified function.
   * @param func function (may originate from an earlier parse of the same code)
   * @return function (can be {@code null})
   */
  StaticFunc func(final StaticFunc func) {
    for(final StaticFunc sf : funcs) {
      // references cannot be compared, as the function may originate from an earlier parse
      if(sf.info.equals(func.info) && sf.name.eq(func.name) && sf.arity() == func.arity()) {
        return sf;
      }
    }
    return null;
  }

  /**
   * Returns the declarations that are reachable from the specified roots.
   * @param roots functions or main module
   * @return reachable declarations
   */
  private Reachable reachable(final List<Scope> roots) {
    final List<Scope> scopes = new ArrayList<>(roots);
    if(ctxValue != null) scopes.add(ctxValue);
    // always include record field variables, and external variables (checked when bound)
    fields.forEach(scopes::add);
    for(final StaticVar sv : vars) {
      if(sv.external) scopes.add(sv);
    }
    final Set<StaticDecl> decls = new HashSet<>();
    final boolean lkps = !collect(scopes, decls, fields, false);
    if(lkps) decls.addAll(decls());
    return new Reachable(List.copyOf(decls), lkps);
  }

  /**
   * Indicates if field initializers are independent of external variables and the context value.
   * @return result of check
   */
  boolean genericFields() {
    // properties of shared code must not be computed in parallel
    if(generic == null) {
      final List<Scope> scopes = new ArrayList<>();
      fields.forEach(scopes::add);
      final Set<StaticDecl> decls = new HashSet<>();
      generic = collect(scopes, decls, null, false) && Checks.all(decls, decl ->
        !(decl instanceof final StaticVar sv && (sv.external || sv.has(Flag.CTX))));
    }
    return generic;
  }

  /**
   * Reports why paths in the main module and reachable declarations do not access an index.
   * @param cc compilation context
   */
  void explain(final CompileContext cc) {
    final Set<Scope> scopes = new LinkedHashSet<>();
    scopes.add(main);
    if(ctxValue != null) scopes.add(ctxValue);
    // references to variables may have been replaced by their values
    for(final StaticVar sv : vars) {
      if(sv.compiled()) scopes.add(sv);
    }
    final Set<StaticDecl> decls = new LinkedHashSet<>();
    collect(List.copyOf(scopes), decls, fields, true);
    scopes.addAll(decls);
    final Set<FuncItem> visited = new HashSet<>();
    final ASTVisitor visitor = new ASTVisitor() {
      @Override
      public void path(final Path path, final Expr[] preds) {
        IndexRewrite.explain(path, preds, null, cc);
      }

      @Override
      public void comparison(final CmpG cmp) {
        IndexRewrite.explain(cmp, cc);
      }

      @Override
      public boolean subScope(final Scope scope) {
        return scope.visit(this);
      }

      @Override
      public boolean funcItem(final FuncItem func) {
        if(visited.add(func)) func.visit(this);
        return true;
      }

      @Override
      public boolean value(final Value value) {
        funcItems(value);
        return true;
      }
    };
    for(final Scope scope : scopes) scope.visit(visitor);
  }

  /**
   * Collects the declarations that are reachable from the specified roots.
   * @param roots declarations and other scopes
   * @param decls collected declarations, including the specified ones
   * @param fields variables that replace declared field variables (can be {@code null})
   * @param lookups accept runtime lookups
   * @return {@code false} if the declarations cannot be determined
   */
  private static boolean collect(final List<Scope> roots, final Set<StaticDecl> decls,
      final FieldVars fields, final boolean lookups) {
    final ArrayDeque<Scope> scopes = new ArrayDeque<>(roots);
    for(final Scope root : roots) {
      if(root instanceof final StaticDecl decl) decls.add(decl);
    }
    final ASTVisitor visitor = new ASTVisitor() {
      @Override
      public boolean staticVar(final StaticVar var) {
        final StaticVar sv = fields != null ? fields.mapped(var) : var;
        if(decls.add(sv)) scopes.add(sv);
        return true;
      }

      @Override
      public boolean staticFunc(final StaticFunc func) {
        if(func != null && decls.add(func)) scopes.add(func);
        return true;
      }

      @Override
      public boolean subScope(final Scope scope) {
        return scope.visit(this);
      }

      @Override
      public boolean lookup() {
        return lookups;
      }
    };
    while(!scopes.isEmpty()) {
      if(!scopes.poll().visit(visitor)) return false;
    }
    return true;
  }
}
