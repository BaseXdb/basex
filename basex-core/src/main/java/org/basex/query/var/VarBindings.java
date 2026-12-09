package org.basex.query.var;

import org.basex.query.*;
import org.basex.query.value.*;

/**
 * Recorded values of variables, compared by identity.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class VarBindings {
  /** Variables. */
  private final Var[] vars;
  /** Recorded values of the variables ({@code null} if nothing has been recorded yet). */
  private Value[] values;

  /**
   * Constructor.
   * @param vars variables
   */
  public VarBindings(final Var[] vars) {
    this.vars = vars;
  }

  /**
   * Checks if values have been recorded and the variables are still bound to them.
   * @param qc query context
   * @return result of check
   */
  public boolean same(final QueryContext qc) {
    if(values == null) return false;
    final int vl = vars.length;
    for(int v = 0; v < vl; v++) {
      if(qc.get(vars[v]) != values[v]) return false;
    }
    return true;
  }

  /**
   * Records the current values of the variables.
   * @param qc query context
   */
  public void record(final QueryContext qc) {
    final int vl = vars.length;
    if(values == null) values = new Value[vl];
    for(int v = 0; v < vl; v++) values[v] = qc.get(vars[v]);
  }
}
