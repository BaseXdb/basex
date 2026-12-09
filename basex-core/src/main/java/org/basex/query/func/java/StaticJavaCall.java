package org.basex.query.func.java;

import static org.basex.query.QueryError.*;

import java.lang.reflect.*;

import org.basex.core.MainOptions.*;
import org.basex.core.users.*;
import org.basex.query.*;
import org.basex.query.QueryModule.*;
import org.basex.query.expr.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Static invocation of a function in an imported Java class instance.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class StaticJavaCall extends JavaCall {
  /** Java module class. */
  private final Class<?> module;
  /** Method to be called. */
  private final Method method;
  /** Method signature. */
  private final JavaSignature signature;

  /**
   * Constructor.
   * @param module Java module class
   * @param signature signature of the method
   * @param args arguments
   * @param perm required permission
   * @param updating updating flag
   * @param info input info (can be {@code null})
   */
  StaticJavaCall(final Class<?> module, final JavaSignature signature, final Expr[] args,
      final Perm perm, final boolean updating, final InputInfo info) {

    super(args, perm, updating, info);
    this.module = module;
    this.signature = signature;
    method = (Method) signature.executable;
  }

  @Override
  public boolean vacuous() {
    return method.getReturnType() == Void.TYPE;
  }

  @Override
  protected Value eval(final QueryContext qc, final WrapOptions wrap) throws QueryException {
    // arguments could not be matched: raise error
    final Value[] values = values(qc);
    final JavaCandidate jc = signature.candidate(values, null);
    if(jc == null) throw JAVAARGS_X_X_X.get(info, name(), paramTypes(method), argTypes(values));

    // assign query context if module is inheriting the {@link QueryModule} interface
    final Object instance = qc.resources.modules().module(module, info);
    if(instance instanceof final QueryModule qm) {
      qm.staticContext = sc();
      qm.queryContext = qc;
    }

    // invoke found method
    try {
      final Object result = method.invoke(instance, jc.arguments());
      if(wrap == WrapOptions.INSTANCE) return new XQJava(instance);
      if(wrap == WrapOptions.VOID) return Empty.VALUE;
      return toValue(result, qc, info, wrap);
    } catch(final Throwable th) {
      throw executionError(th, method);
    }
  }

  @Override
  public StaticJavaCall copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new StaticJavaCall(module, signature, copyAll(cc, vm, exprs), perm, updating,
        info));
  }

  @Override
  public boolean has(final Flag... flags) {
    return Flag.UPD.oneOf(flags) && method.getAnnotation(Updating.class) != null ||
           Flag.NDT.oneOf(flags) && method.getAnnotation(Deterministic.class) == null ||
           (Flag.CTX.oneOf(flags) || Flag.POS.oneOf(flags)) &&
             method.getAnnotation(FocusDependent.class) != null ||
           super.has(flags);
  }

  @Override
  public boolean inlineable(final InlineContext ic) {
    return (ic.var != null || method.getAnnotation(FocusDependent.class) == null) &&
        super.inlineable(ic);
  }

  @Override
  String desc() {
    return name();
  }

  @Override
  String name() {
    return Util.className(module) + ':' + method.getName();
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final StaticJavaCall java && module.equals(java.module) &&
        method.equals(java.method) && super.equals(obj);
  }
}
