package org.basex.query.util;

import java.util.*;
import java.util.function.*;

import org.basex.core.*;
import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.expr.path.*;
import org.basex.query.func.*;
import org.basex.query.func.java.*;
import org.basex.query.scope.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;

/**
 * A visitor for all sub-expressions in an {@link Expr}. All methods return a
 * {@code boolean} which signals if the tree walk should be continued.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
@SuppressWarnings("unused")
public abstract class ASTVisitor {
  /** Closures that are currently visited (can be {@code null}). */
  private ArrayList<Closure> closures;

  /**
   * Enters a closure.
   * @param closure closure
   * @return {@code false} if the closure is already being visited
   */
  public final boolean enter(final Closure closure) {
    if(closures == null) closures = new ArrayList<>(1);
    if(Checks.any(closures, cl -> cl == closure)) return false;
    closures.add(closure);
    return true;
  }

  /**
   * Leaves the closure that was entered last.
   */
  public final void exit() {
    closures.removeLast();
  }

  /**
   * Notifies the visitor of a variable declaration and visits its declared type.
   * @param var declared variable
   * @return if more expressions should be visited
   */
  public final boolean declared(final Var var) {
    return declared(var.declType) && variable(var);
  }

  /**
   * Visits the initializing expressions of record fields that may be evaluated by coercions and
   * casts to a declared type.
   * @param st declared type (can be {@code null})
   * @return if more expressions should be visited
   */
  public final boolean declared(final SeqType st) {
    if(st != null) {
      for(final Expr init : RecordType.inits(st.type)) {
        if(!init.accept(this)) return false;
      }
    }
    return true;
  }

  /**
   * Notifies the visitor of a variable declaration.
   * @param var declared variable
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean variable(final Var var) {
    return true;
  }

  /**
   * Notifies the visitor of a list of variable declarations.
   * @param vars declared variables
   * @return if more expressions should be visited
   */
  public final boolean declared(final Var[] vars) {
    for(final Var var : vars) {
      if(!declared(var)) return false;
    }
    return true;
  }

  /**
   * Notifies the visitor of a variable reference.
   * @param ref used variable
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean used(final VarRef ref) {
    return true;
  }

  /**
   * Notifies the visitor of a reference to a static variable.
   * @param var static variable
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean staticVar(final StaticVar var) {
    return true;
  }

  /**
   * Notifies the visitor of a sub-scope.
   * @param scope sub scope
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean subScope(final Scope scope) {
    return true;
  }

  /**
   * Notifies the visitor of a static function call.
   * @param call function call
   * @return if more expressions should be visited (by default, the result of {@link #staticFunc})
   */
  public boolean staticFuncCall(final StaticFuncCall call) {
    return staticFunc(call.func());
  }

  /**
   * Notifies the visitor of a referenced static function.
   * @param func function (can be {@code null})
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean staticFunc(final StaticFunc func) {
    return true;
  }

  /**
   * Notifies the visitor of a default value that is computed when a static function is called.
   * @param func function
   * @return if more expressions should be visited (by default, the result of {@link #staticFunc})
   */
  public boolean defaultValue(final StaticFunc func) {
    return staticFunc(func);
  }

  /**
   * Notifies the visitor that all static functions may be invoked without a static call.
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean staticFuncs() {
    return true;
  }

  /**
   * Notifies the visitor that static functions and variables may be looked up by name.
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean lookup() {
    return true;
  }

  /**
   * Notifies the visitor of a function item.
   * @param func function item
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean funcItem(final FuncItem func) {
    return true;
  }

  /**
   * Notifies the visitor of an expression that is passed on to another query context.
   * @param expr expression
   * @return if more expressions should be visited (visits the expression by default)
   */
  public boolean transferred(final Expr expr) {
    return expr.accept(this);
  }

  /**
   * Notifies the visitor of a value.
   * @param value value
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean value(final Value value) {
    return true;
  }

  /**
   * Visits the function items in a sequence, map or array, which are invisible to the tree walk.
   * @param value value
   * @return {@code false} if the value is too large to be traversed or the walk was stopped
   */
  protected final boolean funcItems(final Value value) {
    if(value.seqType().mayBeFunction()) {
      if(value.size() > CompileContext.MAX_PREEVAL) return false;
      for(final Item item : value) {
        if(item instanceof final FuncItem func) {
          if(!funcItem(func)) return false;
        } else if(item instanceof final XQStruct struct &&
            struct.funcType().declType.mayBeFunction()) {
          final long size = struct.structSize();
          if(size > CompileContext.MAX_PREEVAL) return false;
          for(long s = 0; s < size; s++) {
            if(!funcItems(struct.valueAt(s))) return false;
          }
        }
      }
    }
    return true;
  }

  /**
   * Notifies the visitor of an expression that is bound to an opened database.
   * @param data data reference
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean database(final Data data) {
    return true;
  }

  /**
   * Notifies the visitor of a call to Java code.
   * @param call Java call
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean javaCall(final JavaCall call) {
    return true;
  }

  /**
   * Notifies the visitor of a path, or of a filter with a path as root.
   * @param path path
   * @param preds predicates of the filter (can be {@code null})
   */
  public void path(final Path path, final Expr[] preds) { }

  /**
   * Notifies the visitor of a general comparison.
   * @param cmp comparison
   */
  public void comparison(final CmpG cmp) { }

  /**
   * Notifies the visitor of an expression entering a modify clause.
   */
  public void enterModify() { }

  /**
   * Notifies the visitor of an expression leaving a modify clause.
   */
  public void exitModify() { }

  /**
   * Notifies the visitor of an expression entering a focus.
   */
  public void enterFocus() { }

  /**
   * Notifies the visitor of an expression leaving a focus.
   */
  public void exitFocus() { }

  /**
   * Notifies the visitor of database locks.
   * @param list function supplying lock strings for the effective options of the query
   * @param write write access
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean lock(final java.util.function.Function<MainOptions, ArrayList<String>> list,
      final boolean write) {
    return true;
  }

  /**
   * Notifies the visitor of a database lock.
   * @param lock lock string ({@code null} if all databases need to be locked)
   * @param write write access
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean lock(final String lock, final boolean write) {
    return true;
  }

  /**
   * Notifies the visitor of locks whose names and access type cannot be resolved statically.
   * @return if more expressions should be visited ({@code true} by default)
   */
  public boolean unknownLocks() {
    return true;
  }

  /**
   * Notifies the visitor of custom query locks.
   * @param list function supplying lock strings
   */
  public void queryLock(final Supplier<ArrayList<String>> list) { }

  /**
   * Notifies the visitor of an update whose target database cannot be resolved statically.
   */
  public void unresolvedTarget() { }
}
