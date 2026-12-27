package org.basex.query.util.parse;

import java.util.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.util.hash.*;
import org.basex.query.value.item.*;
import org.basex.query.var.*;
import org.basex.util.*;

/**
 * Organizes local variables.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class LocalVars {
  /** Stack of variable contexts. */
  private final ArrayList<VarContext> vars = new ArrayList<>();
  /** Query context. */
  private final QueryContext qc;
  /** Static context. */
  private final StaticContext sc;
  /** Names of undeclared static variables for which the local names have been recorded. */
  private final QNmSet recorded = new QNmSet();

  /**
   * Constructor.
   * @param qc query context
   * @param sc static context
   */
  public LocalVars(final QueryContext qc, final StaticContext sc) {
    this.qc = qc;
    this.sc = sc;
  }

  /**
   * Creates and registers a new local variable in the current scope.
   * @param var variable to be added (can be {@code null})
   * @return variable
   */
  public Var add(final Var var) {
    if(var != null) vars.getLast().add(var);
    return var;
  }

  /**
   * Creates and registers local variables in the current scope.
   * @param vrs variables to be added (can be {@code null})
   */
  public void add(final Var... vrs) {
    for(final Var var : vrs) add(var);
  }

  /**
   * Tries to resolve a local variable reference.
   * @param name variable name
   * @param info input info (can be {@code null})
   * @return variable reference or {@code null}
   */
  public VarRef resolveLocal(final QNm name, final InputInfo info) {
    int l = vars.size();
    Var var = null;

    // look up through the scopes until we find the declaring scope
    while(--l >= 0) {
      var = vars.get(l).get(name);
      if(var != null) break;
    }

    // looked through all scopes, must be a static variable
    if(var == null) return null;

    // go down through the scopes and add bindings to their closures
    final int ls = vars.size();
    while(++l < ls) {
      final VarContext vctx = vars.get(l);
      final Var local = new Var(var.name, var.seqType(), qc, info);
      vctx.add(local);
      vctx.bindings.put(local, new VarRef(info, var));
      var = local;
    }

    // return the properly propagated variable reference
    return new VarRef(info, var);
  }

  /**
   * Resolves the referenced variable as a local or static variable and returns a reference to it.
   * @param name variable name
   * @param info input info (can be {@code null})
   * @return referenced variable
   */
  public ParseExpr resolve(final QNm name, final InputInfo info) {
    // local variable
    final VarRef ref = resolveLocal(name, info);
    if(ref != null) return ref;
    // unless all errors are collected, only the first reference to an undeclared static variable
    // requires the in-scope snapshot
    final Variables vr = qc.vars;
    return vr.newRef(name, info, sc.imports, vr.declared(name) ||
        !recorded.add(name) && !qc.collecting() ? null : inScopeNames());
  }

  /**
   * Returns the names of all local variables currently in scope, or {@code null} if none.
   * Innermost bindings come first, so they are preferred when several candidates have the same
   * Levenshtein distance to an unresolved reference.
   * @return variable names or {@code null}
   */
  private QNm[] inScopeNames() {
    int n = 0;
    for(final VarContext vc : vars) n += vc.size();
    if(n == 0) return null;
    final QNm[] names = new QNm[n];
    int i = 0;
    for(int v = vars.size() - 1; v >= 0; v--) {
      final VarContext vc = vars.get(v);
      for(int s = vc.size() - 1; s >= 0; s--) names[i++] = vc.get(s).name;
    }
    return names;
  }

  /**
   * Returns the visible variables of the current context, including those that are captured so far.
   * @return variables
   */
  public Var[] visible() {
    final VarStack list = new VarStack();
    final VarContext vc = vars.getLast();
    final int vs = vc.size();
    for(int v = 0; v < vs; v++) {
      final Var var = vc.get(v);
      // skip shadowed variables and values that are bound to a pattern: $( $a, $b )
      if(vc.get(var.name) == var && XMLToken.isNCName(var.name.local())) {
        list.add(var);
      }
    }
    return list.finish();
  }

  /**
   * Pushes a new variable context onto the stack.
   * @param global create global mapping for non-local variables
   * @return global map or {@code null}
   */
  public HashMap<Var, Expr> pushContext(final boolean global) {
    final HashMap<Var, Expr> map = global ? new LinkedHashMap<>() : null;
    vars.add(new VarContext(map));
    return map;
  }

  /**
   * Pops one variable context from the stack.
   * @return removed context's variable scope
   */
  public VarScope popContext() {
    return vars.removeLast().vs;
  }

  /**
   * Opens a new sub-scope inside the current one. The returned marker has to be supplied to the
   * corresponding call to {@link #closeScope(int)} in order to mark the variables as inaccessible.
   * @return marker for the current bindings
   */
  public int openScope() {
    return vars.getLast().size();
  }

  /**
   * Closes the sub-scope and marks all contained variables as inaccessible.
   * @param marker marker for the start of the sub-scope
   */
  public void closeScope(final int marker) {
    vars.getLast().size(marker);
  }
}
