package org.basex.query.func.java;

import static org.basex.query.QueryText.*;

import java.lang.reflect.*;
import java.util.*;

import org.basex.core.MainOptions.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * Dynamic invocation of a Java field or method.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class DynJavaFunc extends DynJavaCall {
  /** Name of Java field/method. */
  private final String name;
  /** Signatures of the method candidates. */
  private ArrayList<JavaSignature> methods;
  /** Indicates if one of the field and method candidates is not static. */
  private boolean instances;
  /** Converter for the class instance (can be {@code null}). */
  private JavaParam converter;
  /** Field candidate (can be {@code null}). */
  private Field field;

  /**
   * Constructor.
   * @param clazz Java class
   * @param name name of Java field/method
   * @param types types provided in the parsed expression string (can be {@code null})
   * @param args arguments
   * @param info input info (can be {@code null})
   */
  DynJavaFunc(final Class<?> clazz, final String name, final String[] types, final Expr[] args,
      final InputInfo info) {
    super(clazz, types, args, info);
    this.name = name;
  }

  /**
   * Initializes the dynamic call (happens at parse time).
   * @param enforce enforce checks
   * @return success flag
   * @throws QueryException query exception
   */
  public boolean init(final boolean enforce) throws QueryException {
    final IntList arities = new IntList();
    final int arity = exprs.length;

    // field candidate (parameter types can only refer to methods)
    if(types == null) {
      try {
        final Field f = clazz.getField(name);
        final boolean stat = isStatic(f);
        final int al = stat ? 0 : 1;
        if(arity == al) {
          field = f;
          instances = !stat;
        } else {
          arities.add(al);
        }
      } catch(final NoSuchFieldException ignore) {
        // field not found
      }
    }

    // method candidates
    final HashMap<String, ArrayList<Method>> allMethods = methods(clazz, info);
    methods = new ArrayList<>(1);
    for(final Method method : candidates(allMethods, name, types, arity, arities, false)) {
      final boolean stat = isStatic(method);
      methods.add(new JavaSignature(method, stat));
      instances |= !stat;
    }
    // convert first argument to a class instance if it cannot be the argument of a static method
    if(instances && !Checks.any(methods, sig -> sig.stat)) converter = new JavaParam(clazz);

    if(field != null || !methods.isEmpty()) return true;
    if(!enforce) return false;

    final TokenList names = new TokenList(allMethods.keySet());
    for(final Field fld : clazz.getFields()) names.add(fld.getName());
    throw noMember(name, types, arity, arities, names.finish(), info, name());
  }

  @Override
  protected Value eval(final QueryContext qc, final WrapOptions wrap) throws QueryException {
    final Value[] values = values(qc);
    final Object receiver = instances ? receiver(values) : null;
    // instance field: prefer methods if the first argument is no class instance
    final boolean fld = field != null && (!instances || receiver != null || methods.isEmpty());
    final Object[] array = fld ? field(values, receiver) : method(values, receiver, qc);
    if(wrap == WrapOptions.INSTANCE && array[1] != null) return new XQJava(array[1]);
    if(wrap == WrapOptions.VOID) return Empty.VALUE;
    return toValue(array[0], qc, info, wrap);
  }

  /**
   * Returns the value of a field.
   * @param values argument values
   * @param receiver class instance (can be {@code null})
   * @return result and class instance (instance can be {@code null})
   * @throws QueryException query exception
   */
  private Object[] field(final Value[] values, final Object receiver) throws QueryException {
    if(receiver == null && !isStatic(field)) throw instanceExpected(values[0]);
    try {
      return new Object[] { field.get(receiver), receiver };
    } catch(final Throwable th) {
      throw executionError(th, null);
    }
  }

  /**
   * Returns the result of a method invocation.
   * @param values argument values
   * @param receiver class instance (can be {@code null})
   * @param qc query context
   * @return result and class instance (instance can be {@code null})
   * @throws QueryException query exception
   */
  private Object[] method(final Value[] values, final Object receiver, final QueryContext qc)
      throws QueryException {
    final JavaCandidate jc = candidate(values, methods, receiver != null);

    final Method method = (Method) jc.signature().executable;
    final Object instance = jc.signature().stat ? null : receiver;
    assign(instance, qc);

    // invoke found method
    try {
      return new Object[] { method.invoke(instance, jc.arguments()), instance };
    } catch(final Throwable th) {
      throw executionError(th, method);
    }
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    final DynJavaFunc f = new DynJavaFunc(clazz, name, types, copyAll(cc, vm, exprs), info);
    f.field = field;
    f.methods = methods;
    f.instances = instances;
    f.converter = converter;
    return copyType(f);
  }

  /**
   * Returns the first argument as instance of the class.
   * @param values argument values
   * @return class instance (can be {@code null})
   * @throws QueryException query exception
   */
  private Object receiver(final Value[] values) throws QueryException {
    final Value value = values[0];
    final Object object = converter == null || value instanceof XQJava ? value.toJava() :
      converter.convert(value, null, 0, true);
    return clazz.isInstance(object) ? object : null;
  }

  @Override
  String desc() {
    return QNm.eqName(JAVA_PREFIX_COLON + shortPath(clazz), name);
  }

  @Override
  String name() {
    return Util.className(clazz) + ':' + name;
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final DynJavaFunc djf && name.equals(djf.name) &&
        super.equals(obj);
  }
}
