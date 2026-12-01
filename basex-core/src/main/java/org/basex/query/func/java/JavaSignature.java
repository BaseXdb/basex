package org.basex.query.func.java;

import java.lang.reflect.*;

import org.basex.query.*;
import org.basex.query.value.*;

/**
 * Signature of a Java constructor or method, computed once for all calls.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class JavaSignature {
  /** Constructor or method. */
  final Executable executable;
  /** Indicates if no class instance is expected as first argument. */
  final boolean stat;
  /** Parameters. */
  private final JavaParam[] params;

  /**
   * Constructor.
   * @param executable constructor or method
   * @param stat indicates if no class instance is expected as first argument
   */
  JavaSignature(final Executable executable, final boolean stat) {
    this.executable = executable;
    this.stat = stat;
    final Class<?>[] types = executable.getParameterTypes();
    final int pl = types.length;
    params = new JavaParam[pl];
    for(int p = 0; p < pl; p++) params[p] = new JavaParam(types[p]);
  }

  /**
   * Returns how closely the argument types match the parameters.
   * @param args arguments (number must match the parameters)
   * @return weakest match of all parameters (see {@link JavaParam#match})
   */
  int match(final Value[] args) {
    // start with second argument if function is not static
    final int s = stat ? 0 : 1, pl = params.length;
    int match = 3;
    for(int p = 0; p < pl && match > 0; p++) match = Math.min(match, params[p].match(args[p + s]));
    return match;
  }

  /**
   * Returns a candidate with Java arguments if the XQuery arguments can be converted.
   * @param args arguments (number must match the parameters)
   * @param java Java values of the arguments, filled on demand (can be {@code null})
   * @return candidate or {@code null}
   * @throws QueryException query exception
   */
  JavaCandidate candidate(final Value[] args, final Object[] java) throws QueryException {
    final int s = stat ? 0 : 1, pl = params.length;
    final Object[] arguments = new Object[pl];
    for(int p = 0; p < pl; p++) {
      final Object value = params[p].convert(args[p + s], java, p + s, true);
      if(value == JavaParam.INVALID) return null;
      arguments[p] = value;
    }
    return new JavaCandidate(this, arguments);
  }
}
