package org.basex.query.func.fn;

import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * Evaluation of a fold.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Fold {
  /** Fold function. */
  private final FnFoldLeft func;
  /** Action. */
  private final FItem action;
  /** Arguments of the action. */
  private final HofArgs args;
  /** Index of the result argument. */
  private final int r;

  /** Exit condition (can be {@code null}). */
  private FuncItem cond;
  /** Indicates if the exit condition may still be derived from the evaluated action. */
  private boolean derive;
  /** Indicates if the exit condition was already checked for the current result. */
  private boolean checked;

  /**
   * Constructor.
   * @param func fold function
   * @param action action
   * @param qc query context
   * @throws QueryException query exception
   */
  Fold(final FnFoldLeft func, final FItem action, final QueryContext qc) throws QueryException {
    this.func = func;
    this.action = action;
    r = func.left() ? 0 : 1;
    cond = func.exit;
    derive = func.skip && cond == null;
    args = new HofArgs(3, action).set(r, func.arg(1).value(qc));
  }

  /**
   * Processes the next value.
   * @param value value
   * @param qc query context
   * @return {@code false} if the remaining values can be skipped
   * @throws QueryException query exception
   */
  public boolean add(final Value value, final QueryContext qc) throws QueryException {
    final InputInfo info = func.info();
    final Value result = action.invoke(qc, info, args.set(1 - r, value).inc().get());
    if(result != args.get(r)) {
      args.set(r, result);
      checked = false;
      return true;
    }
    if(checked) return true;
    checked = true;
    if(func.exitOnEmpty && result.isEmpty()) return false;
    if(derive) {
      derive = false;
      if(action instanceof final FuncItem fi) cond = fi.foldExit(r);
    }
    return cond == null || !cond.invoke(qc, info, args.get()).ebv(qc, info);
  }

  /**
   * Returns the current result.
   * @return result
   */
  public Value result() {
    return args.get(r);
  }
}
