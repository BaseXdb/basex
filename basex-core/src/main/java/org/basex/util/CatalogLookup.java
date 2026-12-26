package org.basex.util;

import java.net.*;

import org.xmlresolver.*;

/**
 * Catalog lookups with Norman Walsh’s enhanced XML resolver (version 6 or later).
 * In contrast to its URI resolver, the resolved resources are not opened.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class CatalogLookup {
  /** Resolver. */
  private final org.xmlresolver.XMLResolver resolver;

  /**
   * Constructor.
   * @param config resolver configuration
   */
  CatalogLookup(final Object config) {
    resolver = new org.xmlresolver.XMLResolver((ResolverConfiguration) config);
  }

  /**
   * Looks up a URI in the catalog.
   * @param uri URI
   * @param base base URI (can be {@code null})
   * @return resolved URI, or {@code null} if the catalog has no matching entry
   */
  String resolve(final String uri, final String base) {
    final ResourceRequest request = resolver.getRequest(uri, base);
    // ignore URIs without catalog entry
    request.setAlwaysResolve(false);
    final URI resolved = resolver.lookup(request).getResolvedURI();
    return resolved != null ? resolved.toString() : null;
  }
}
