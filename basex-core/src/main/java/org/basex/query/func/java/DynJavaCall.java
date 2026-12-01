package org.basex.query.func.java;

import static org.basex.query.QueryError.*;

import java.lang.reflect.*;
import java.util.*;

import org.basex.core.users.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.util.*;
import org.basex.query.util.pkg.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * Dynamic invocation of a Java constructor, field or method.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
abstract class DynJavaCall extends JavaCall {
  /** Java class. */
  final Class<?> clazz;
  /** Types provided in the query (can be {@code null}). */
  final String[] types;

  /**
   * Constructor.
   * @param clazz Java class
   * @param types types provided in the parsed expression string (can be {@code null})
   * @param args arguments
   * @param info input info (can be {@code null})
   */
  DynJavaCall(final Class<?> clazz, final String[] types, final Expr[] args, final InputInfo info) {
    super(args, Perm.ADMIN, false, info);
    this.clazz = clazz;
    this.types = types;
  }

  /**
   * Returns the candidate whose parameters match the arguments most closely.
   * @param values argument values
   * @param signatures signatures of all constructors or methods
   * @param instance indicates if the first argument is an instance of the class
   * @return candidate
   * @throws QueryException query exception
   */
  final JavaCandidate candidate(final Value[] values, final ArrayList<JavaSignature> signatures,
      final boolean instance) throws QueryException {

    final int sl = signatures.size();
    if(sl == 1) {
      // single signature: convert the arguments
      final JavaSignature sig = signatures.getFirst();
      final JavaCandidate jc = sig.stat || instance ? sig.candidate(values, null) : null;
      if(jc != null) return jc;
    } else {
      // rank the signatures by their argument types
      final int[] matches = new int[sl];
      int max = -1;
      for(int s = 0; s < sl; s++) {
        final JavaSignature sig = signatures.get(s);
        matches[s] = sig.stat || instance ? sig.match(values) : -1;
        max = Math.max(max, matches[s]);
      }
      // convert the arguments of the closest matches, continue with weaker matches if none fits
      final ArrayList<JavaCandidate> candidates = new ArrayList<>(1);
      final Object[] java = new Object[values.length];
      Arrays.fill(java, JavaParam.INVALID);
      for(int m = max; m >= 0 && candidates.isEmpty(); m--) {
        for(int s = 0; s < sl; s++) {
          if(matches[s] != m) continue;
          final JavaCandidate jc = signatures.get(s).candidate(values, java);
          if(jc != null) candidates.add(jc);
        }
      }
      final int cl = candidates.size();
      if(cl == 1) return candidates.getFirst();
      if(cl > 1) throw ambiguous(name(), candidates.getFirst().signature().executable, info);
    }

    // raise error
    if(!instance && Checks.any(signatures, sig -> !sig.stat)) throw instanceExpected(values[0]);

    final JavaSignature single = sl == 1 ? signatures.getFirst() : null;
    final int al = values.length;
    final int a = single != null && !single.stat || al > 0 && values[0] instanceof XQJava ? 1 : 0;
    final String args = argTypes(Arrays.copyOfRange(values, a, al));
    throw single != null ?
      JAVAARGS_X_X_X.get(info, name(), paramTypes(single.executable), args) :
      JAVANONE_X_X_X.get(info, name(), args, paramTypes(signatures.stream().
          map(sig -> sig.executable).toArray(Executable[]::new)));
  }

  /**
   * Returns an error for field/method invocations in which first argument is no class instance.
   * @param value value of the first argument
   * @return exception
   */
  final QueryException instanceExpected(final Value value) {
    return JAVANOINSTANCE_X_X.get(info, Util.className(clazz), argType(value));
  }

  @Override
  public final boolean transferable() {
    return ModuleLoader.global(clazz);
  }

  @Override
  public final boolean has(final Flag... flags) {
    return Flag.NDT.oneOf(flags) || super.has(flags);
  }

  /**
   * {@inheritDoc}
   * Must be overridden by implementing class.
   */
  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final DynJavaCall java && clazz.equals(java.clazz) &&
        Arrays.equals(types, java.types) && super.equals(obj);
  }
}
