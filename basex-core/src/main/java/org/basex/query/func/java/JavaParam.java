package org.basex.query.func.java;

import java.lang.reflect.Array;
import java.math.*;
import java.net.*;
import java.util.*;
import java.util.function.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.value.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * Parameter of a Java constructor or method, with type information computed once for all calls.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class JavaParam {
  /** Placeholder for invalid Java arguments. */
  static final Object INVALID = new Object();

  /** Parameter type. */
  private final Class<?> type;
  /** Indicates if the parameter expects XQuery values. */
  private final boolean xquery;
  /** Atomic XQuery type (can be {@code null}). */
  private final Type atomic;
  /** XQuery type (can be {@code null}). */
  private final Type xqType;
  /** Component of an array parameter (can be {@code null}). */
  private final JavaParam component;
  /** Factory for collections created from sequences or arrays (can be {@code null}). */
  private final IntFunction<Collection<Object>> collection;
  /** Enum constants, indexed by their names (can be {@code null}). */
  private final Map<String, Object> constants;
  /** Indicates if the parameter is a date, time or duration. */
  private final boolean temporal;

  /**
   * Constructor.
   * @param type parameter type
   */
  JavaParam(final Class<?> type) {
    this.type = type;
    xquery = Value.class.isAssignableFrom(type);
    atomic = JavaMapping.type(type, true);
    xqType = JavaMapping.type(type, false);
    final Class<?> ct = type.getComponentType();
    component = ct != null ? new JavaParam(ct) : null;
    final boolean iterable = Iterable.class.isAssignableFrom(type);
    collection = iterable && type.isAssignableFrom(ArrayList.class) ? ArrayList::new :
      iterable && type.isAssignableFrom(LinkedHashSet.class) ? LinkedHashSet::newLinkedHashSet :
      null;
    if(type.isEnum()) {
      constants = new HashMap<>();
      for(final Object constant : type.getEnumConstants()) {
        constants.put(((Enum<?>) constant).name(), constant);
      }
    } else {
      constants = null;
    }
    temporal = JavaMapping.temporal(type);
  }

  /**
   * Returns how closely the argument type matches: exact (3), array components (2), other (1),
   * collection or enum conversion (0).
   * @param arg argument
   * @return match level
   */
  int match(final Value arg) {
    if(type == byte[].class && arg instanceof Bin) return 3;
    if((collection != null || constants != null) && !(arg instanceof XQJava)) return 0;
    final Type tp = arg.seqType().type;
    return xqType == tp ? 3 : component != null && component.xqType == tp ? 2 : 1;
  }

  /**
   * Converts an XQuery value to a Java value.
   * @param arg argument
   * @param cache Java values of the arguments, supplied for overloads (can be {@code null})
   * @param index index of the argument in the cache
   * @param narrow indicates if numbers can be converted to other numeric types
   * @return value or {@link #INVALID} (can be {@code null})
   * @throws QueryException query exception
   */
  Object convert(final Value arg, final Object[] cache, final int index, final boolean narrow)
      throws QueryException {
    // XQuery expression: value must not be converted
    if(type == Expr.class) return arg;

    // integer to long, big integer or decimal
    if(arg instanceof final Itr itr) {
      if(type == long.class || type == Long.class) return itr.itr();
      if(type == BigInteger.class) return BigInteger.valueOf(itr.itr());
      if(type == BigDecimal.class) return BigDecimal.valueOf(itr.itr());
    }
    // convert number to the target type
    final boolean mapped = atomic != null && arg instanceof Item && arg.type.instanceOf(atomic);
    if((mapped || narrow) && arg instanceof final ANum num) {
      final double d = num.dbl();
      if(type == double.class || type == Double.class)                       return d;
      if((type == float.class || type == Float.class)     &&
        Float.isInfinite((float) d) == Double.isInfinite(d))                 return (float)  d;
      // the double value may be rounded
      final long l = num.integral() ? num.itr() : Long.MIN_VALUE;
      if((type == byte.class  || type == Byte.class)      && (byte)  l == l) return (byte)   l;
      if((type == short.class || type == Short.class)     && (short) l == l) return (short)  l;
      if((type == char.class  || type == Character.class) && (char)  l == l) return (char)   l;
      if((type == int.class   || type == Integer.class)   && (int)   l == l) return (int)    l;
    }
    // single item to a Java object if a mapping entry exists
    if(mapped) {
      final Object value = java(arg, cache, index);
      return type == URL.class ? url((URI) value) : value;
    }
    // convert date, time or duration
    if(temporal && arg instanceof final Item item) {
      final Object value = JavaMapping.java(item, type);
      if(value != null) return value;
    }
    // convert items or array members to a collection
    if(collection != null && !(arg instanceof XQJava)) {
      return arg.isEmpty() ? null : toCollection(arg);
    }

    // convert to Java object
    // - if argument is a Java object wrapper, or
    // - if function parameter is not a {@link Value} instance
    final Object value = arg instanceof XQJava || !xquery ? java(arg, cache, index) : arg;

    // return value
    // - if argument is an instance of the function parameter, or
    // - if value is null and parameter is not primitive
    if(type.isInstance(value) || value == null && !type.isPrimitive()) return value;

    // convert to typed array (overloads: numbers are not narrowed), strings to enums, or give up
    if(component != null) return component.array(arg, narrow && cache == null);
    if(constants != null && value instanceof final String name) {
      return constants.getOrDefault(name, INVALID);
    }
    return INVALID;
  }

  /**
   * Converts the items of a sequence or the members of an XQuery array to a list or set.
   * @param arg argument
   * @return collection
   * @throws QueryException query exception
   */
  private Collection<Object> toCollection(final Value arg) throws QueryException {
    final Collection<Object> coll = collection.apply(
      (int) (arg instanceof final XQArray a ? a.structSize() : arg.size()));
    for(final Value value : arg instanceof final XQArray a ? a.members() : arg) {
      coll.add(value.toJava());
    }
    return coll;
  }

  /**
   * Converts the items of a sequence or the members of an XQuery array to a Java array.
   * @param arg argument
   * @param narrow indicates if numbers can be converted to other numeric types
   * @return array or {@link #INVALID}
   * @throws QueryException query exception
   */
  private Object array(final Value arg, final boolean narrow) throws QueryException {
    final Object array = Array.newInstance(type,
      (int) (arg instanceof final XQArray a ? a.structSize() : arg.size()));
    int i = 0;
    for(final Value value : arg instanceof final XQArray a ? a.members() : arg) {
      final Object object = convert(value, null, 0, narrow);
      if(object == INVALID) return INVALID;
      Array.set(array, i++, object);
    }
    return array;
  }

  /**
   * Converts a URI to a URL.
   * @param uri URI
   * @return URL or {@link #INVALID}
   */
  private static Object url(final URI uri) {
    try {
      return uri.toURL();
    } catch(final MalformedURLException | IllegalArgumentException ex) {
      Util.debug(ex);
      return INVALID;
    }
  }

  /**
   * Returns the Java value of an argument, using the cache if available.
   * @param arg argument
   * @param cache Java values of the arguments (can be {@code null})
   * @param index index of the argument in the cache
   * @return Java value (can be {@code null})
   * @throws QueryException query exception
   */
  private static Object java(final Value arg, final Object[] cache, final int index)
      throws QueryException {
    if(cache == null) return arg.toJava();
    if(cache[index] == INVALID) cache[index] = arg.toJava();
    return cache[index];
  }
}
