package org.basex.query.var;

import static org.basex.query.QueryError.*;

import java.util.*;
import java.util.concurrent.*;

import org.basex.core.*;
import org.basex.core.jobs.*;
import org.basex.query.*;
import org.basex.query.value.*;

/**
 * Values and evaluation state of the static variables of a query, shared by all of its contexts.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class GlobalValues {
  /**
   * State of a single static variable: it is either evaluated by a context, or it has a result.
   * @param context context that evaluates the variable (can be {@code null})
   * @param result value of the variable, or raised error (can be {@code null})
   */
  private record Global(QueryContext context, Object result) { }

  /** State of a variable that is not being evaluated and has no result. */
  private static final Global FREE = new Global(null, null);

  /** States of the variables that have been requested. */
  private final ConcurrentHashMap<StaticVar, Global> globals = new ConcurrentHashMap<>();
  /** Evaluated record field variables of nested queries, indexed by the declared variables. */
  final ConcurrentHashMap<StaticVar, StaticVar> fields = new ConcurrentHashMap<>();
  /** Variables that contexts are waiting for. */
  private final IdentityHashMap<QueryContext, StaticVar> waiting = new IdentityHashMap<>();

  /**
   * Returns the value of a static variable and evaluates it if it has not been evaluated yet.
   * @param var static variable
   * @param qc query context
   * @return value
   * @throws QueryException query exception
   */
  Value value(final StaticVar var, final QueryContext qc) throws QueryException {
    // evaluated variables are returned without locking
    final Global global = globals.get(var);
    if(global != null && global.result != null) return result(global.result);

    final Value cached = acquire(var, qc);
    if(cached != null) return cached;

    try {
      final Value value = var.compute(qc, null);
      release(var, value);
      return value;
    } catch(final QueryException | RuntimeException | Error ex) {
      release(var, ex);
      throw ex;
    }
  }

  /**
   * Returns the value of a static variable if it has already been evaluated.
   * @param var static variable
   * @return value (can be {@code null})
   */
  public Value evaluated(final StaticVar var) {
    if(var.value != null) return var.value;
    final Global global = globals.get(var);
    return global != null && global.result instanceof final Value value ? value : null;
  }

  /**
   * Acquires the right to evaluate a variable, or returns its value.
   * @param var static variable
   * @param qc query context
   * @return value, or {@code null} if the caller must evaluate the variable
   * @throws QueryException query exception
   */
  private synchronized Value acquire(final StaticVar var, final QueryContext qc)
      throws QueryException {
    while(true) {
      final Global global = globals.getOrDefault(var, FREE);
      if(global.result != null) return result(global.result);
      if(global.context == null) {
        // variable is not being evaluated: take ownership
        globals.put(var, new Global(qc, null));
        return null;
      }
      // another context is evaluating this variable: check for circular dependencies, wait
      if(circular(var, qc)) throw CIRCVAR_X.get(var.info, var.name());
      waiting.put(qc, var);
      try {
        // bounded wait: a stopped job must not wait for a variable that is never released
        wait(1000);
      } catch(final InterruptedException ex) {
        Thread.currentThread().interrupt();
        throw new JobException(Text.INTERRUPTED, ex);
      } finally {
        waiting.remove(qc);
      }
      qc.checkStop();
    }
  }

  /**
   * Caches the result of an evaluation, releases the evaluation right and wakes waiting contexts.
   * @param var static variable
   * @param result value, or raised error
   */
  private synchronized void release(final StaticVar var, final Object result) {
    globals.put(var, new Global(null, result));
    notifyAll();
  }

  /**
   * Returns the result of a finished evaluation, or rethrows the error that was raised.
   * @param result value, or raised error
   * @return value
   * @throws QueryException query exception
   */
  private static Value result(final Object result) throws QueryException {
    return switch(result) {
      case final Value value -> value;
      case final RuntimeException ex -> throw ex;
      case final Error ex -> throw ex;
      default -> throw ((QueryException) result).copy();
    };
  }

  /**
   * Checks if waiting for a variable would introduce a circular dependency, that is, if the
   * blocked evaluations lead back to the current context or one of its ancestors.
   * @param var static variable
   * @param qc current query context
   * @return result of check
   */
  private boolean circular(final StaticVar var, final QueryContext qc) {
    final ArrayDeque<StaticVar> todo = new ArrayDeque<>();
    final Set<QueryContext> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    todo.add(var);
    while(!todo.isEmpty()) {
      final QueryContext context = evaluating(todo.poll());
      if(context == null || !visited.add(context)) continue;
      if(nested(qc, context)) return true;
      // follow all contexts that are nested in the evaluating context and waiting for a variable
      for(final Map.Entry<QueryContext, StaticVar> entry : waiting.entrySet()) {
        if(nested(entry.getKey(), context)) todo.add(entry.getValue());
      }
    }
    return false;
  }

  /**
   * Returns the context that is currently evaluating a variable.
   * @param var static variable
   * @return context, or {@code null} if the variable is not being evaluated
   */
  private QueryContext evaluating(final StaticVar var) {
    return globals.getOrDefault(var, FREE).context;
  }

  /**
   * Checks if a context is identical to another one or nested in it.
   * @param qc query context
   * @param ancestor potential ancestor
   * @return result of check
   */
  private static boolean nested(final QueryContext qc, final QueryContext ancestor) {
    for(QueryContext context = qc; context != null; context = context.parent) {
      if(context == ancestor) return true;
    }
    return false;
  }
}
