package org.basex.query.func.java;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import java.lang.reflect.*;
import java.lang.reflect.Array;
import java.math.*;
import java.util.*;
import java.util.stream.*;

import javax.xml.datatype.*;
import javax.xml.namespace.*;

import org.basex.core.*;
import org.basex.core.MainOptions.*;
import org.basex.core.locks.*;
import org.basex.core.users.*;
import org.basex.query.*;
import org.basex.query.QueryModule.*;
import org.basex.query.expr.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.util.pkg.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.value.type.Type;
import org.basex.util.*;
import org.basex.util.list.*;
import org.basex.util.similarity.*;
import org.w3c.dom.*;
import org.w3c.dom.Text;

/**
 * This class contains common methods for executing Java code and mapping
 * Java objects to XQuery values.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class JavaCall extends Arr {
  /**
   * Context of a Java call.
   * @param qc query context
   * @param sc static context
   */
  public record CallContext(QueryContext qc, StaticContext sc) { }

  /** Context of the call that is evaluated by the current thread. */
  private static final ThreadLocal<CallContext> CONTEXT = new ThreadLocal<>();
  /** Java default namespace. */
  private static final String JAVA_LANG_DOT = "java.lang.";

  /** Updating flag. */
  public final boolean updating;
  /** Permission. */
  final Perm perm;

  /**
   * Constructor.
   * @param args arguments
   * @param perm required permission to run the function
   * @param updating updating flag
   * @param info input info (can be {@code null})
   */
  JavaCall(final Expr[] args, final Perm perm, final boolean updating, final InputInfo info) {
    super(info, Types.ITEM_ZM, args);
    this.updating = updating;
    this.perm = perm;
  }

  @Override
  public final Value value(final QueryContext qc) throws QueryException {
    // check permission
    checkPerm(qc, perm);

    // calls can be nested: restore context of enclosing call
    final CallContext context = CONTEXT.get();
    final Value value;
    CONTEXT.set(new CallContext(qc, sc()));
    try {
      value = eval(qc, qc.options().get(MainOptions.WRAPJAVA));
    } finally {
      CONTEXT.set(context);
    }
    if(!updating) return value;

    // updating function: cache output
    qc.updates().addOutput(value, info, qc);
    return Empty.VALUE;
  }

  @Override
  public final boolean accept(final ASTVisitor visitor) {
    return visitor.javaCall(this) && super.accept(visitor);
  }

  /**
   * Indicates if this call can be evaluated by another query.
   * @return result of check
   */
  public boolean transferable() {
    return false;
  }

  /**
   * Returns the result of the evaluated Java function.
   * @param qc query context
   * @param wrap wrap options
   * @return result value
   * @throws QueryException query exception
   */
  protected abstract Value eval(QueryContext qc, WrapOptions wrap) throws QueryException;

  /**
   * Evaluates the arguments.
   * @param qc query context
   * @return arguments
   * @throws QueryException query exception
   */
  final Value[] values(final QueryContext qc) throws QueryException {
    final ValueList list = new ValueList(exprs.length);
    for(final Expr expr : exprs) list.add(expr.value(qc));
    return list.finish();
  }

  /**
   * Returns the context of the call that is evaluated by the current thread.
   * @return context (can be {@code null})
   */
  public static CallContext context() {
    return CONTEXT.get();
  }

  /**
   * Assigns the contexts to the fields of a query module.
   * @param instance class instance (can be {@code null})
   * @param qc query context
   */
  @SuppressWarnings("deprecation")
  final void assign(final Object instance, final QueryContext qc) {
    if(instance instanceof final QueryModule qm) {
      qm.staticContext = sc();
      qm.queryContext = qc;
    }
  }

  /**
   * Returns a Java execution error.
   * @param th throwable
   * @param exec invoked constructor or method (can be {@code null})
   * @return exception
   */
  final QueryException executionError(final Throwable th, final Executable exec) {
    // class of the invoked code could not be linked or initialized
    final Throwable thrown = th instanceof InvocationTargetException ? th.getCause() : th;
    if(thrown instanceof final LinkageError le) return linkageError(le, info);
    final Throwable root = Util.rootException(th);
    if(root instanceof final QueryException qe) return qe.info(info);

    // message first, followed by the exception type and the invoked code
    final String type = Util.className(root), code = exec != null ? name() + paramTypes(exec) :
      name(), message = Objects.toString(root.getMessage(), "").strip().replaceAll("\\.$", "");
    final boolean none = message.isEmpty();
    return JAVAEXEC_X_X.get(info, none ? type : message, none ? code : type + ", " + code).
        value(new XQJava(thrown));
  }

  /**
   * Returns an error for a class that could not be linked.
   * @param error linkage error
   * @param info input info (can be {@code null})
   * @return exception
   */
  static QueryException linkageError(final LinkageError error, final InputInfo info) {
    final String message = Objects.toString(error.getMessage(), String.valueOf(error.getCause()));
    return JAVAINIT_X_X.get(info, Util.className(error), message).cause(error);
  }

  // STATIC METHODS ===============================================================================

  /**
   * Converts the specified object to an XQuery value.
   * @param object result object
   * @param qc query context
   * @param info input info (can be {@code null})
   * @return value
   * @throws QueryException query exception
   */
  public static Value toValue(final Object object, final QueryContext qc, final InputInfo info)
      throws QueryException {
    return toValue(object, qc, info, qc.options().get(MainOptions.WRAPJAVA));
  }

  /**
   * Converts the specified object to an XQuery value.
   * @param object result object (can be {@code null})
   * @param qc query context
   * @param info input info (can be {@code null})
   * @param wrap wrap options
   * @return value
   * @throws QueryException query exception
   */
  public static Value toValue(final Object object, final QueryContext qc, final InputInfo info,
      final WrapOptions wrap) throws QueryException {

    // return XQuery types unchanged
    if(object instanceof final Value value) return value;
    if(object instanceof final Iter iter) return iter.value(qc, null);

    if(wrap != WrapOptions.ALL) {
      // null values
      if(object == null) return Empty.VALUE;

      // values with XQuery types
      final Type type = type(object);
      if(type != null) return type.cast(object, qc, null);

      // arrays
      if(object.getClass().isArray()) {
        // empty array
        final int s = Array.getLength(object);
        if(s == 0) return Empty.VALUE;

        // primitive arrays: copy values, as the original array may be modified by Java code
        if(object instanceof final boolean[] values) return BlnSeq.get(values.clone());
        if(object instanceof final byte[] values)    return BytSeq.get(values.clone());
        if(object instanceof final short[] values)   return ShrSeq.get(values.clone());
        if(object instanceof final int[] values)     return IntSeq.get(values.clone());
        if(object instanceof final float[] values)   return FltSeq.get(values.clone());
        if(object instanceof final double[] values)  return DblSeq.get(values.clone());
        // char array
        if(object instanceof final char[] values) {
          final IntList list = new IntList(values.length);
          for(final int value : values) list.add(value);
          return IntSeq.get(list.finish(), BasicType.UNSIGNED_SHORT);
        }
        // integer array
        if(object instanceof final long[] values) return LongSeq.get(values.clone());
        // typed arrays without null values
        if(object instanceof final BigDecimal[] values && !Checks.any(values, Objects::isNull)) {
          return DecSeq.get(values.clone());
        }
        if(object instanceof final String[] values && !Checks.any(values, Objects::isNull)) {
          final TokenList list = new TokenList(values.length);
          for(final String string : values) list.add(Str.token(string, info));
          return StrSeq.get(list);
        }
        // any other array (including nested ones and null values)
        final Object[] array = (Object[]) object;
        final ValueBuilder vb = new ValueBuilder(qc, array.length);
        for(final Object value : array) vb.add(toValue(value, qc, info, wrap));
        return vb.value();
      }

      // dates, times, enums and data structures
      if(wrap == WrapOptions.NONE || wrap == WrapOptions.SEQUENCE) {
        final Item temporal = JavaMapping.item(object, info);
        if(temporal != null) return temporal;
        if(object instanceof final Enum<?> constant) return Str.get(constant.name(), info);
        if(object instanceof final Optional<?> optional) {
          return toValue(optional.orElse(null), qc, info, wrap);
        }
        final Iterator<?> iter =
          object instanceof final Iterable<?> iterable ? iterable.iterator() :
          object instanceof final Iterator<?> iterator ? iterator :
          object instanceof final BaseStream<?, ?> stream ? stream.iterator() :
          object instanceof final Enumeration<?> enumeration ? enumeration.asIterator() : null;
        if(iter != null) {
          final ValueBuilder vb = new ValueBuilder(qc);
          while(iter.hasNext()) {
            qc.checkStop();
            vb.add(toValue(iter.next(), qc, info, wrap));
          }
          return vb.value();
        }
        if(wrap == WrapOptions.NONE) {
          if(object instanceof final Map<?, ?> map) {
            final MapBuilder mb = new MapBuilder();
            for(final Map.Entry<?, ?> entry : map.entrySet()) {
              qc.checkStop();
              final Item key = toValue(entry.getKey(), qc, info, wrap).item(qc, info);
              mb.put(key, toValue(entry.getValue(), qc, info, wrap));
            }
            return mb.map();
          }
          return Str.get(object.toString(), info);
        }
      }
    }
    // wrap Java object
    return new XQJava(object);
  }

  /**
   * Returns a new Java function instance.
   * @param qname function name
   * @param args arguments
   * @param qc query context
   * @param info input info (can be {@code null})
   * @return Java function or {@code null}
   * @throws QueryException query exception
   */
  public static JavaCall get(final QNm qname, final Expr[] args, final QueryContext qc,
      final InputInfo info) throws QueryException {

    // rewrite function name, extract argument types
    String name = Strings.camelCase(string(qname.local()));
    String[] types = null;
    final int n = name.indexOf('\u00b7');
    if(n != -1) {
      final StringList list = new StringList();
      for(final String type : Strings.split(name.substring(n + 1), '\u00b7')) {
        list.add(classPath(type.replace(DOTS, "[]")));
      }
      types = list.finish();
      name = name.substring(0, n);
    }
    final String uri = string(qname.uri());
    if(!uri.isEmpty()) {
      // check if URI starts with "java:" prefix. if yes, skip rewritings
      final boolean enforce = uri.startsWith(JAVA_PREFIX_COLON);
      final String className = classPath(enforce ? uri.substring(JAVA_PREFIX_COLON.length()) :
        Strings.uriToClasspath(Strings.uri2path(uri)));

      // function in Java module imported by the calling module
      final ModuleLoader modules = qc.resources.modules();
      final Class<?> module = modules.findModule(className);
      if(module != null && info.sc().imports.contains(qname.uri())) {
        final Method meth = moduleMethod(module, name, args.length, types, qname, qc, info);
        final Requires req = meth.getAnnotation(Requires.class);
        final Perm perm = req == null ? Perm.ADMIN :
          Enums.get(Perm.class, Enums.string(req.value()));
        final boolean updating = meth.getAnnotation(Updating.class) != null;
        if(updating) qc.updating();
        return new StaticJavaCall(module, new JavaSignature(meth, true), args, perm, updating,
            info);
      }

      /* skip Java class lookup if...
       * - no java prefix was supplied, and
       * - if URI equals namespace of library module or if it is globally declared
       *
       * examples:
       * - declare function local:f($i) { if($i) then local:f($i - 1) else () }
       * - module namespace _ = '_'; declare function _:_() { _:_() };
       * - fn:does-not-exist(), util:not-available()
       */
      if(enforce || (info.sc().module == null || !qname.eqUri(info.sc().module)) &&
          NSGlobal.prefix(qname.uri()).length == 0) {

        // Java constructor, function, or variable
        Class<?> clazz = null;
        try {
          clazz = modules.findClass(className);
        } catch(final ClassNotFoundException ignore) {
          // class not found
        } catch(final LinkageError ex) {
          throw linkageError(ex, info);
        }

        if(clazz == null) {
          // class not found, java prefix was specified
          if(enforce) throw JAVACLASS_X.get(info, className);
        } else {
          // constructor
          if(name.equals(JAVA_NEW)) {
            final DynJavaConstr djc = new DynJavaConstr(clazz, types, args, info);
            if(djc.init(enforce)) return djc;
          }
          // field or method
          final DynJavaFunc djf = new DynJavaFunc(clazz, name, types, args, info);
          if(djf.init(enforce)) return djf;
        }
      }
    }
    return null;
  }

  /**
   * Gets the specified method from a query module.
   * @param module query module class
   * @param name method name
   * @param arity number of arguments
   * @param types types provided in the query (can be {@code null})
   * @param qname original name
   * @param qc query context
   * @param info input info (can be {@code null})
   * @return method if found
   * @throws QueryException query exception
   */
  private static Method moduleMethod(final Class<?> module, final String name, final int arity,
      final String[] types, final QNm qname, final QueryContext qc, final InputInfo info)
      throws QueryException {

    // find method with identical name and arity
    final IntList arities = new IntList();
    final HashMap<String, ArrayList<Method>> allMethods = methods(module, info);
    final ArrayList<Method> candidates = candidates(allMethods, name, types, arity, arities, true);
    final int cs = candidates.size();
    if(cs == 0) {
      throw noMember(name, types, arity, arities, new TokenList(allMethods.keySet()).finish(),
          info, string(qname.prefixString()));
    }
    if(cs > 1) throw ambiguous(string(qname.prefixString()), candidates.getFirst(), info);

    // single method found: add module locks to query context
    final Method method = candidates.getFirst();
    final Lock lock = method.getAnnotation(Lock.class);
    if(lock != null) qc.code.locks.add(Locking.BASEX_PREFIX + lock.value());
    return method;
  }

  /**
   * Returns an error message (no field or method could be chosen for execution).
   * @param name name of field or method
   * @param types types (can be {@code null})
   * @param arity supplied arity
   * @param arities arities of found methods
   * @param names list of available names
   * @param info input info (can be {@code null})
   * @param member name of field or method (for error messages)
   * @return exception
   */
  static QueryException noMember(final String name, final String[] types, final int arity,
      final IntList arities, final byte[][] names, final InputInfo info, final String member) {
    // functions with different arities
    if(!arities.isEmpty()) return wrongArity(member, arity, arities, false, info);

    // find similar field/method names
    final byte[] nm = token(name);
    final byte[] similar = Levenshtein.similar(nm, names);
    if(similar != null && eq(nm, similar)) {
      // if name is equal, no function was chosen via exact type matching
      final StringJoiner sj = new StringJoiner(", ", "(", ")");
      for(final String type : types) sj.add(type.substring(type.lastIndexOf('.') + 1));
      return JAVAARGS_X_X.get(info, member, sj);
    }
    return JAVAMEMBER_X.get(info, Strings.similar(member, similar));
  }

  /**
   * Returns a map with all relevant methods for a class.
   * @param clazz class
   * @param info input info (can be {@code null})
   * @return methods
   * @throws QueryException query exception
   */
  static HashMap<String, ArrayList<Method>> methods(final Class<?> clazz, final InputInfo info)
      throws QueryException {
    final HashSet<String> names = new HashSet<>();
    final HashMap<String, ArrayList<Method>> list = new HashMap<>();
    try {
      for(final boolean bridge : new boolean[] { false, true }) {
        for(final Method method : clazz.getMethods()) {
          if(bridge == method.isBridge()) {
            final StringBuilder id = new StringBuilder(method.getName()).append('-');
            for(final Class<?> type : method.getParameterTypes()) {
              id.append(type.getName()).append('-');
            }
            if(names.add(id.toString())) {
              list.computeIfAbsent(method.getName(), n -> new ArrayList<>(1)).add(method);
            }
          }
        }
      }
    } catch(final LinkageError ex) {
      // referenced class could not be linked (e.g. temporarily unavailable during a rebuild)
      throw linkageError(ex, info);
    }
    return list;
  }

  /**
   * Returns the methods with the specified name.
   * @param methods methods
   * @param name name
   * @param types types
   * @param arity arity
   * @param arities arities
   * @param stat static calls
   * @return methods
   */
  static ArrayList<Method> candidates(final HashMap<String, ArrayList<Method>> methods,
      final String name, final String[] types, final int arity, final IntList arities,
      final boolean stat) {
    final ArrayList<Method> list = new ArrayList<>(1), mthds = methods.get(name);
    if(mthds != null) {
      for(final Method method : mthds) {
        final Class<?>[] params = method.getParameterTypes();
        final int al = params.length + (stat || isStatic(method) ? 0 : 1);
        if(al == arity) {
          if(typesMatch(params, types)) list.add(method);
        } else {
          arities.add(al);
        }
      }
    }
    return list;
  }

  /**
   * Returns a fully qualified class name.
   * @param name class string
   * @return normalized name
   */
  public static String classPath(final String name) {
    // prepend standard package if name starts with uppercase letter and has no dots
    //   String → java.lang.String
    //   char[] → char[]
    return name.replaceAll("^([A-Z][^.]+)$", JAVA_LANG_DOT + "$1");
  }

  /**
   * Returns an error for an ambiguous call, with the parameter types of a candidate as example.
   * @param name name of the called function
   * @param exec candidate (constructor, method)
   * @param info input info (can be {@code null})
   * @return exception
   */
  static QueryException ambiguous(final String name, final Executable exec, final InputInfo info) {
    final StringBuilder sb = new StringBuilder(name);
    for(final Class<?> param : exec.getParameterTypes()) {
      sb.append('·').append(shortPath(param).replace("[]", DOTS));
    }
    return JAVAMULTIPLE_X_X.get(info, name, sb);
  }

  /**
   * Returns the path to a class, without the path to the standard package.
   * @param clazz class
   * @return path
   */
  static String shortPath(final Class<?> clazz) {
    final String name = clazz.getCanonicalName();
    return name.startsWith(JAVA_LANG_DOT) ? name.substring(JAVA_LANG_DOT.length()) : name;
  }

  /**
   * Checks if the specified executable is static.
   * Constructor is treated as static, as no instance reference exists.
   * @param exec executable (constructor, method)
   * @return result of check
   */
  static boolean isStatic(final Executable exec) {
    return exec instanceof Constructor || Modifier.isStatic(exec.getModifiers());
  }

  /**
   * Checks if the specified field is static.
   * @param field field
   * @return result of check
   */
  static boolean isStatic(final Field field) {
    return Modifier.isStatic(field.getModifiers());
  }

  /**
   * Returns the Java parameter types of the specified executables.
   * @param execs executables
   * @return string
   */
  static String paramTypes(final Executable[] execs) {
    final StringJoiner sj = new StringJoiner(", ");
    for(final Executable exec : execs) sj.add(paramTypes(exec));
    return sj.toString();
  }

  /**
   * Returns the Java parameter types of the specified executable.
   * @param exec executable (constructor, method)
   * @return string
   */
  static String paramTypes(final Executable exec) {
    final StringJoiner sj = new StringJoiner(", ", "(", ")");
    for(final Class<?> param : exec.getParameterTypes()) sj.add(Util.className(param));
    return sj.toString();
  }

  /**
   * Returns the XQuery types of the specified arguments.
   * @param args arguments
   * @return string
   */
  static String argTypes(final Value[] args) {
    final StringJoiner sj = new StringJoiner(", ", "(", ")");
    for(final Value arg : args) sj.add(argType(arg));
    return sj.toString();
  }

  /**
   * Returns the XQuery type of the specified argument, or the class of a Java item.
   * @param arg argument
   * @return type string
   */
  static String argType(final Value arg) {
    if(arg instanceof final XQJava java) {
      final Object object = java.toJava();
      return object != null ? Util.className(object) : Util.info(null);
    }
    return arg.seqType().toString();
  }

  /**
   * Compares the types of method parameters with the specified types.
   * @param pTypes parameter types
   * @param qTypes query types (can be {@code null})
   * @return result of check
   */
  static boolean typesMatch(final Class<?>[] pTypes, final String[] qTypes) {
    // no query types: accept method
    if(qTypes == null) return true;
    // compare types
    final int pl = pTypes.length;
    if(pl != qTypes.length) return false;
    for(int p = 0; p < pl; p++) {
      if(!qTypes[p].equals(pTypes[p].getCanonicalName())) return false;
    }
    return true;
  }

  /**
   * Returns an appropriate XQuery type for the specified Java object.
   * @param object object
   * @return item type or {@code null} if no appropriate type was found
   */
  private static Type type(final Object object) {
    // big integers may be negative
    if(object instanceof BigInteger) return BasicType.INTEGER;
    final Type type = JavaMapping.type(object.getClass(), true);
    if(type != null) return type;

    if(object instanceof Element) return NodeType.ELEMENT;
    if(object instanceof Document || object instanceof DocumentFragment) return NodeType.DOCUMENT;
    if(object instanceof Attr) return NodeType.ATTRIBUTE;
    if(object instanceof Comment) return NodeType.COMMENT;
    if(object instanceof ProcessingInstruction) return NodeType.PROCESSING_INSTRUCTION;
    if(object instanceof Text) return NodeType.TEXT;

    if(object instanceof final Duration duration) {
      return !duration.isSet(DatatypeConstants.YEARS) && !duration.isSet(DatatypeConstants.MONTHS)
          ? BasicType.DAY_TIME_DURATION : !duration.isSet(DatatypeConstants.HOURS) &&
          !duration.isSet(DatatypeConstants.MINUTES) && !duration.isSet(DatatypeConstants.SECONDS)
          ? BasicType.YEAR_MONTH_DURATION : BasicType.DURATION;
    }

    if(object instanceof final XMLGregorianCalendar calendar) {
      final QName qnm = calendar.getXMLSchemaType();
      if(qnm == DatatypeConstants.DATE) return BasicType.DATE;
      if(qnm == DatatypeConstants.DATETIME) return BasicType.DATE_TIME;
      if(qnm == DatatypeConstants.TIME) return BasicType.TIME;
      if(qnm == DatatypeConstants.GYEARMONTH) return BasicType.G_YEAR_MONTH;
      if(qnm == DatatypeConstants.GMONTHDAY) return BasicType.G_MONTH_DAY;
      if(qnm == DatatypeConstants.GYEAR) return BasicType.G_YEAR;
      if(qnm == DatatypeConstants.GMONTH) return BasicType.G_MONTH;
      if(qnm == DatatypeConstants.GDAY) return BasicType.G_DAY;
    }
    return null;
  }

  /**
   * Returns an XQuery string representation of the Java entity of this expression.
   * @return string
   */
  abstract String desc();

  /**
   * Returns the name of the Java entity.
   * @return string
   */
  abstract String name();

  @Override
  public final String description() {
    return desc() + "(...)";
  }

  @Override
  public final void toXml(final QueryPlan plan) {
    plan.add(plan.create(this, NAME, name()), exprs);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.token(desc()).params(exprs);
  }
}
