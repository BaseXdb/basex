package org.basex.query.util;

import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import org.basex.query.*;
import org.basex.query.value.node.*;
import org.basex.util.*;

/**
 * Statically known namespaces at a position of a query.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class NSScope {
  /** Static context. */
  public final StaticContext sc;
  /** Namespaces declared by enclosing direct element constructors (can be {@code null}). */
  private final Atts ns;
  /** Default namespace declared by enclosing direct element constructors (can be {@code null}). */
  private final byte[] dflt;

  /**
   * Constructor for the scope of a module.
   * @param sc static context
   */
  public NSScope(final StaticContext sc) {
    this(sc, null);
  }

  /**
   * Constructor.
   * @param sc static context
   * @param ns namespaces declared by enclosing direct element constructors (can be {@code null})
   */
  private NSScope(final StaticContext sc, final Atts ns) {
    this.sc = sc;
    this.ns = ns;
    dflt = ns != null ? ns.value(EMPTY) : null;
  }

  /**
   * Returns a scope that is extended by the namespaces of a direct element constructor.
   * @param declared declared namespaces
   * @return new scope, or this scope if no namespaces are declared
   */
  public NSScope add(final Atts declared) {
    return declared.isEmpty() ? this :
      new NSScope(sc, ns == null ? declared : new Atts(declared).addMissing(ns));
  }

  /**
   * Returns the URI of a namespace prefix.
   * @param prefix prefix (empty for the default element namespace)
   * @return URI (can be {@code null})
   */
  public byte[] uri(final byte[] prefix) {
    if(prefix.length == 0) return elemNS();
    final byte[] uri = ns != null ? ns.value(prefix) : null;
    return uri != null ? uri : sc.ns.resolveStatic(prefix);
  }

  /**
   * Returns the default element namespace.
   * @return URI (can be {@code null})
   */
  public byte[] elemNS() {
    return sc.elemNsFixed ? sc.elemNS : dirNS();
  }

  /**
   * Returns the default namespace for the names of direct element constructors.
   * @return URI (can be {@code null})
   */
  public byte[] dirNS() {
    return dflt == null ? sc.elemNS : dflt.length == 0 ? null : dflt;
  }

  /**
   * Returns the default namespace for type names.
   * @return URI (can be {@code null})
   */
  public byte[] typeNS() {
    return sc.elemNsAny ? XS_URI : elemNS();
  }

  /**
   * Returns the namespaces declared by enclosing direct element constructors.
   * @return namespaces
   */
  public Atts inherited() {
    return ns != null ? ns : FBuilder.NO_NAMESPACES;
  }
}
