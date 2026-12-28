package org.basex.query.var;

import java.util.*;
import java.util.concurrent.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.scope.*;
import org.basex.query.util.list.*;

/**
 * Variables with the initializing expressions and constraints of record fields.
 * Record types are shared by queries and always refer to the variables that were declared when the
 * types were parsed. Each query replaces the declared variables with variables of its own.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FieldVars implements Iterable<StaticVar> {
  /** Field variables of the parent query (can be {@code null}). */
  private final FieldVars parent;
  /** Variables of this query, indexed by the declared variables. */
  private final LinkedHashMap<StaticVar, StaticVar> vars = new LinkedHashMap<>();
  /** Copies of variables of other queries, indexed by the declared variables. */
  private final IdentityHashMap<StaticVar, StaticVar> adopted = new IdentityHashMap<>();
  /** Evaluated variables of nested queries, indexed by the declared variables (shared). */
  private final ConcurrentHashMap<StaticVar, StaticVar> evaluated;

  /**
   * Constructor.
   * @param parent field variables of the parent query (can be {@code null})
   */
  public FieldVars(final FieldVars parent) {
    this.parent = parent;
    evaluated = parent != null ? parent.evaluated : new ConcurrentHashMap<>();
  }

  /**
   * Declares a variable.
   * @param var variable
   * @param expr initializing expression or constraint
   * @param vs variable scope
   * @return reference to the variable
   */
  public Expr declare(final Var var, final Expr expr, final VarScope vs) {
    final StaticVar sv = new StaticVar(var, expr, AnnList.EMPTY, false, vs, "", true);
    vars.put(sv, sv);
    final StaticVarRef ref = new StaticVarRef(var.info, var.name);
    ref.init(sv);
    return ref;
  }

  /**
   * Adds the variables of a shared library module.
   * @param fields variables of the library module
   */
  public void adopt(final FieldVars fields) {
    vars.putAll(fields.vars);
  }

  /**
   * Indicates if no variables have been declared.
   * @return result of check
   */
  public boolean isEmpty() {
    return vars.isEmpty();
  }

  /**
   * Returns the variable of this query that replaces a declared variable, or the variable itself.
   * @param var variable
   * @return replacing or supplied variable
   */
  public StaticVar mapped(final StaticVar var) {
    final StaticVar sv = own(var);
    return sv != null ? sv : var;
  }

  /**
   * Returns the variable of this query or its parent queries that replaces a declared variable.
   * @param var variable
   * @return replacing variable (can be {@code null})
   */
  StaticVar find(final StaticVar var) {
    for(FieldVars fields = this; fields != null; fields = fields.parent) {
      final StaticVar sv = fields.own(var);
      if(sv != null) return sv;
    }
    return null;
  }

  /**
   * Returns the compiled variable that replaces a declared variable.
   * @param var variable
   * @param qc query context
   * @return replacing variable
   * @throws QueryException query exception
   */
  StaticVar compiled(final StaticVar var, final QueryContext qc) throws QueryException {
    StaticVar sv = find(var);
    if(sv != null) {
      // functions with this type may be returned to the parent query
      if(parent != null && sv != var) evaluated.put(var, sv);
      return sv;
    }
    // variable has already been compiled by another query
    if(var.compiled()) return var;
    sv = evaluated.get(var);
    if(sv != null) return sv;

    // record type of another query: register copy before compilation, as it may refer to itself
    sv = QueryCode.copy(var, qc);
    adopted.put(var, sv);
    try {
      sv.compile(new CompileContext(qc, true));
    } catch(final QueryException | RuntimeException | Error ex) {
      // permissions may have been denied: incompletely compiled code must not be evaluated
      adopted.remove(var);
      throw ex;
    }
    final StaticVar old = evaluated.putIfAbsent(var, sv);
    if(old == null) return sv;
    adopted.put(var, old);
    return old;
  }

  /**
   * Compiles all variables.
   * @param cc compilation context
   * @throws QueryException query exception
   */
  public void compile(final CompileContext cc) throws QueryException {
    for(final StaticVar var : this) var.compile(cc);
  }

  /**
   * Ensures that none of the variable expressions is updating.
   * @throws QueryException query exception
   */
  public void checkUp() throws QueryException {
    for(final StaticVar var : this) var.checkUp();
  }

  /**
   * Adds the copies of all variables to the specified target.
   * @param target target variables
   * @param cc compilation context
   */
  public void copy(final FieldVars target, final CompileContext cc) {
    vars.forEach((declared, sv) -> target.vars.put(declared, cc.decl(sv)));
  }

  /**
   * Indexes the copies of all variables by the declared variables.
   * @param decls map with copied declarations
   */
  public void map(final Map<StaticDecl, StaticDecl> decls) {
    vars.forEach((declared, sv) -> decls.put(declared, decls.get(sv)));
  }

  @Override
  public Iterator<StaticVar> iterator() {
    return vars.values().iterator();
  }

  /**
   * Returns the variable of this query that replaces a declared variable.
   * @param var variable
   * @return replacing variable (can be {@code null})
   */
  private StaticVar own(final StaticVar var) {
    if(!var.field) return null;
    final StaticVar sv = vars.get(var);
    return sv != null ? sv : adopted.get(var);
  }
}
