package org.basex.query.scope;

import java.util.*;
import java.util.function.*;

import org.basex.core.*;
import org.basex.core.locks.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.var.*;

/**
 * Lock visitor.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class LockVisitor extends ASTVisitor {
  /** Visited scopes. */
  private final IdentityHashMap<Scope, Object> scopes = new IdentityHashMap<>();
  /** Reference to the read and write locks. */
  private final Locks locks;
  /** Query context. */
  private final QueryContext qc;
  /** Effective options of the query. */
  private final MainOptions options;
  /** Focus level of global variables. */
  private int global;
  /** Focus level. */
  private int level;
  /** Nesting level of modify clauses. */
  private int modify;
  /** Indicates if the target of an update could not be resolved statically. */
  private boolean unresolved;

  /**
   * Constructor.
   * @param locks read and write locks
   * @param qc    query context
   */
  public LockVisitor(final Locks locks, final QueryContext qc) {
    this.locks = locks;
    this.qc = qc;
    options = qc.lockOptions();
    global = qc.code.ctxValue == null ? 0 : 1;
    level = global;
  }

  @Override
  public boolean lock(final String lock, final boolean write) {
    final LockList list = write ? locks.writes : locks.reads;
    if(lock == null) {
      // name of database cannot be resolved statically: lock all databases
      list.addGlobal();
    } else if(lock != Locking.CONTEXT || level == 0) {
      // if context value is found on top level, it will refer to currently opened database
      list.add(lock);
    }
    return true;
  }

  @Override
  public boolean lock(final java.util.function.Function<MainOptions, ArrayList<String>> list,
      final boolean write) {
    for(final String lock : list.apply(options)) lock(lock, write);
    return true;
  }

  @Override
  public boolean unknownLocks() {
    return false;
  }

  @Override
  public void queryLock(final Supplier<ArrayList<String>> list) {
    final LockList ll = qc.updating ? locks.writes : locks.reads;
    for(final String lock : list.get()) ll.add(lock);
  }

  @Override
  public void unresolvedTarget() {
    // updates in modify clauses are restricted to copied nodes
    if(modify == 0) unresolved = true;
  }

  @Override
  public void enterModify() {
    modify++;
  }

  @Override
  public void exitModify() {
    modify--;
  }

  @Override
  public void enterFocus() {
    level++;
  }

  @Override
  public void exitFocus() {
    level--;
  }

  @Override
  public boolean staticVar(final StaticVar var) {
    final StaticVar sv = qc.code.fields.mapped(var);
    if(cached(sv)) return true;
    // the initializer is evaluated with the global focus
    final int tmp = level;
    level = global;
    final boolean more = visit(sv, false);
    level = tmp;
    return more;
  }

  @Override
  public boolean staticFunc(final StaticFunc func) {
    return func == null || cached(func) || visit(func, true);
  }

  @Override
  public boolean staticFuncs() {
    for(final StaticFunc func : qc.funcs) {
      if(!cached(func) && !visit(func, true)) return false;
    }
    return true;
  }

  @Override
  public boolean subScope(final Scope scope) {
    // function references may capture the current focus
    return visit(scope, !(scope instanceof final Closure closure && closure.focus()));
  }

  @Override
  public boolean funcItem(final FuncItem func) {
    return cached(func) || visit(func, true);
  }

  @Override
  public boolean value(final Value value) {
    // large structures are not traversed; all databases are locked instead
    return funcItems(value);
  }

  @Override
  public boolean transferred(final Expr expr) {
    // a function item is invoked by another query, which registers its own locks
    if(expr instanceof FuncItem) return true;
    // only the non-local bindings and the captured focus are evaluated by the calling query
    if(expr instanceof final Closure closure) {
      if(closure.focus() && closure.has(Flag.CTX)) lock(Locking.CONTEXT, false);
      for(final Iterator<Map.Entry<Var, Expr>> iter = closure.globalBindings(); iter.hasNext();) {
        if(!iter.next().getValue().accept(this)) return false;
      }
      return true;
    }
    return expr.accept(this);
  }

  /**
   * Resets the focus level before the context expression is visited.
   */
  public void resetFocus() {
    global = 0;
    level = global;
  }

  /**
   * Promotes all database read locks to write locks if an update target could not be resolved
   * statically.
   */
  public void finish() {
    // sound as all databases that can be reached by the query have been read-locked
    if(!unresolved) return;
    final LockList reads = locks.reads, writes = locks.writes;
    if(reads.global()) {
      writes.addGlobal();
    } else {
      // users, repositories and backups are never the target of a node update
      for(final String lock : reads) {
        if(Locking.database(lock)) writes.add(lock);
      }
    }
  }

  /**
   * Caches a scope.
   * @param scope scope (ignored if {@code null})
   * @return if scope has already been cached
   */
  private boolean cached(final Scope scope) {
    if(scopes.containsKey(scope)) return true;
    scopes.put(scope, null);
    return false;
  }

  /**
   * Visits a scope outside the modify clauses of the current expression.
   * @param scope scope
   * @param focus enter a new focus
   * @return if more expressions should be visited
   */
  private boolean visit(final Scope scope, final boolean focus) {
    if(focus) enterFocus();
    final int tmp = modify;
    modify = 0;
    final boolean more = scope.visit(this);
    modify = tmp;
    if(focus) exitFocus();
    return more;
  }
}
