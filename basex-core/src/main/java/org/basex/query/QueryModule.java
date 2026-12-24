package org.basex.query;

import java.lang.annotation.*;

import org.basex.query.func.java.*;
import org.basex.query.iter.*;

/**
 * <p>The XQuery {@code import module} statement can be used to import XQuery modules
 * as well as Java instances, which will be treated as modules. Any class with a public,
 * empty constructor can be imported as module.</p>
 *
 * <p>If a class extends the {@link QueryModule} class, it inherits the {@link #queryContext()}
 * and {@link #staticContext()} methods, which provide access to all properties of the
 * current query. E.g., they provide access to the current {@link QueryContext#next(Iter)
 * context value} or the {@link StaticContext#ns declared namespaces} of a query.</p>
 *
 * <p>The default properties of functions can be overwritten via annotations:</p>
 * <ul>
 *   <li>Java functions can only be executed by users with {@code ADMIN} permissions.
 *       You may annotate a function with {@link Requires}({@link Permission}) to
 *       also make it accessible to users with fewer privileges.</li>
 *   <li>Java code is treated as "nondeterministic", as its behavior cannot
 *       be predicted by the XQuery processor. You may annotate a function as
 *       {@link Deterministic} if you know that it will have no side effects and will
 *       always yield the same result.</li>
 *   <li>Java code is treated as "focus-independent". If a function accesses
 *       the current context value, position or size, it should be annotated as
 *       {@link FocusDependent}.</li>
 * </ul>
 *
 * If the {@link QueryResource} is implemented, its {@link QueryResource#close()} method will be
 * called after the query has been evaluated. It should always be implemented if a module opens
 * connections, resources, etc. that eventually need to be closed.
 *
 * <p>Please visit our documentation to find more details on
 * <a href="https://docs.basex.org/main/Repository#packaging">Packaging</a>,
 * <a href="https://docs.basex.org/main/Java_Bindings">Java Bindings</a> and
 * <a href="https://docs.basex.org/main/User_Management">User Management</a>.
 * The XQuery 3.0 specification gives more insight into
 * <a href="https://www.w3.org/TR/xpath-functions-30/#properties-of-functions">function
 * properties</a>.</p>
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class QueryModule {
  /**
   * Permission required to call a function.
   */
  public enum Permission {
    /** No permissions. */
    NONE,
    /** Read permissions. */
    READ,
    /** Write permissions. */
    WRITE,
    /** Admin permissions. */
    ADMIN
  }

  /**
   * Java functions can only be executed by users with {@code ADMIN} permissions.
   * You may annotate a function with {@link Requires}({@link Permission}) to
   * also make it accessible to other users with fewer permissions.
   */
  @Retention(RetentionPolicy.RUNTIME)
  @Target(ElementType.METHOD)
  public @interface Requires {
    /**
     * Permission.
     * @return value
     */
    Permission value();
  }

  /**
   * If a function is annotated as {@link Updating}, its function body will be treated as updating.
   */
  @Retention(RetentionPolicy.RUNTIME)
  @Target(ElementType.METHOD)
  public @interface Updating { }

  /**
   * Java code is treated as "nondeterministic", as its behavior cannot be predicted by
   * the XQuery processor. You may annotate a function as {@link Deterministic} if you
   * know that it will have no side effects and will always yield the same result.
   */
  @Retention(RetentionPolicy.RUNTIME)
  @Target(ElementType.METHOD)
  public @interface Deterministic { }

  /**
   * Java code is treated as "focus-independent". If a function accesses the current
   * context value, position or size, it should be annotated as {@link FocusDependent}.
   */
  @Retention(RetentionPolicy.RUNTIME)
  @Target(ElementType.METHOD)
  public @interface FocusDependent { }

  /**
   * Set additional locks to be fetched. These are useful if a module accesses external
   * resources which must be under concurrency control. These locks are in a "java module
   * namespace" and do not interfere with user locks or databases with the same name.
   */
  @Retention(RetentionPolicy.RUNTIME)
  @Target(ElementType.METHOD)
  public @interface Lock {
    /**
     * Lock.
     * @return read lock
     */
    String value();
  }

  /**
   * Global query context.
   * @deprecated not thread-safe, replaced by {@link #queryContext()}
   */
  @Deprecated
  public QueryContext queryContext;
  /**
   * Static context.
   * @deprecated not thread-safe, replaced by {@link #staticContext()}
   */
  @Deprecated
  public StaticContext staticContext;

  /**
   * Returns the query context of the current call.
   * @return query context
   */
  protected final QueryContext queryContext() {
    return JavaCall.context().qc();
  }

  /**
   * Returns the static context of the current call.
   * @return static context
   */
  protected final StaticContext staticContext() {
    return JavaCall.context().sc();
  }
}
