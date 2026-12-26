package org.basex.util;

import java.io.*;
import java.net.*;
import java.util.*;

import javax.xml.catalog.*;
import javax.xml.transform.*;
import javax.xml.transform.sax.*;

import org.basex.core.*;
import org.basex.io.*;
import org.w3c.dom.ls.*;
import org.xml.sax.*;

/**
 * Class with convenience methods for retrieving resolver instances of the standard
 * JDK 11 implementation or Norman Walsh’s enhanced XML resolver.
 * Refers to an optional external library (see {@link org.basex.util.ExternalLib}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XMLResolver {
  /** Catalog string. */
  private final String catalog;
  /** Resolver data (can be {@code null}; catalog string or resolver instance). */
  private Object resolver;
  /** Catalog lookup of the enhanced XML resolver (can be {@code null}). */
  private CatalogLookup lookup;

  /**
   * Constructor.
   * @param resolver resolver instance (catalog string or resolver instance)
   * @throws BaseXException database exception
   */
  public XMLResolver(final Object resolver) throws BaseXException {
    final Class<?> rclzz = resolver.getClass();
    final Class<?>[] clzzs = { EntityResolver.class, LSResourceResolver.class, URIResolver.class };
    for(final Class<?> clzz : clzzs) {
      if(!clzz.isAssignableFrom(rclzz)) {
        throw new BaseXException("% does not implement the interface %", resolver, clzz);
      }
    }
    this.resolver = resolver;
    catalog = "";
  }

  /**
   * Constructor.
   * @param catalog catalog string
   */
  public XMLResolver(final String catalog) {
    this.catalog = catalog;
  }

  /**
   * Returns the catalog string.
   * @return catalog string
   */
  public String catalog() {
    return catalog;
  }

  /**
   * Returns the assigned resolver instance.
   * @return resolver instance (can be {@code null})
   */
  public Object custom() {
    return catalog.isEmpty() ? resolver : null;
  }

  /**
   * Indicates if this is a standard resolver.
   * @return result of check
   */
  public boolean standard() {
    return resolver == null && catalog.isEmpty();
  }

  /**
   * Returns an entity resolver.
   * @return entity resolver (can be {@code null})
   */
  public EntityResolver entityResolver() {
    return (EntityResolver) resolver();
  }

  /**
   * Returns a URI resolver.
   * @return URI resolver (can be {@code null})
   */
  public URIResolver uriResolver() {
    return (URIResolver) resolver();
  }

  /**
   * Returns a resource resolver.
   * @return resource resolver (can be {@code null})
   */
  public LSResourceResolver lsResourceResolver() {
    return (LSResourceResolver) resolver();
  }

  /**
   * Resolves a URI.
   * @param uri URI
   * @param base base URI (can be {@code null})
   * @return resolved URI (can be {@code null})
   */
  public String resolve(final String uri, final String base) {
    if(standard()) return null;
    final URIResolver ur = uriResolver();
    if(lookup != null) return lookup.resolve(uri, base);
    try {
      if(ur != null && ur.resolve(uri, base) instanceof final SAXSource ss &&
          ss.getInputSource() instanceof final InputSource is) {
        // only the system ID is required: close resource that was opened by the resolver
        try(InputStream stream = is.getByteStream()) {
          return is.getSystemId();
        }
      }
    } catch(final TransformerException | CatalogException | IOException ex) {
      Util.debug(ex);
    }
    return null;
  }

  /**
   * Returns a resolver.
   * @return catalog resolver (can be {@code null})
   */
  private synchronized Object resolver() {
    if(resolver == null) {
      if(!catalog.isEmpty()) {
        if(ExternalLib.XML_RESOLVER.available()) {
          // instance of Norm’s enhanced XML resolver
          try {
            final Class<?> cnfgrtn = Reflect.forName(ExternalLib.XML_RESOLVER.clazz(1));
            final Object cnf = cnfgrtn.getConstructor(String.class).newInstance(catalog);
            resolver = Reflect.forName(ExternalLib.XML_RESOLVER.clazz()).getConstructor(cnfgrtn).
                newInstance(cnf);
            // not supported by older versions
            lookup = new CatalogLookup(cnf);
          } catch(final Throwable th) {
            // catch resolver errors (e.g. NoClassDefFoundError for missing dependencies)
            Util.debug(th);
          }
        } else {
          resolver = jdkResolver(catalog);
        }
      }
    }
    return resolver;
  }

  /**
   * Returns a thread-safe instance of the JDK 11 resolver.
   * @param catalog catalog string
   * @return catalog resolver
   */
  static CatalogResolver jdkResolver(final String catalog) {
    final ArrayList<URI> uris = new ArrayList<>();
    for(final String cat : Strings.split(catalog, ';')) {
      uris.add(URI.create(IO.get(cat).url()));
    }
    final CatalogFeatures cf = CatalogFeatures.defaults();
    final Catalog cat = CatalogManager.catalog(cf, uris.toArray(URI[]::new));
    return new JdkResolver(CatalogManager.catalogResolver(cat));
  }

  /**
   * Synchronized JDK resolver, whose lookups store their state in the catalog.
   * @param resolver catalog resolver
   */
  private record JdkResolver(CatalogResolver resolver) implements CatalogResolver {
    @Override
    public synchronized InputSource resolveEntity(final String publicId, final String systemId) {
      return resolver.resolveEntity(publicId, systemId);
    }

    @Override
    public synchronized Source resolve(final String href, final String base) {
      return resolver.resolve(href, base);
    }

    @Override
    public synchronized InputStream resolveEntity(final String publicId, final String systemId,
        final String baseUri, final String namespace) {
      return resolver.resolveEntity(publicId, systemId, baseUri, namespace);
    }

    @Override
    public synchronized LSInput resolveResource(final String type, final String namespaceUri,
        final String publicId, final String systemId, final String baseUri) {
      return resolver.resolveResource(type, namespaceUri, publicId, systemId, baseUri);
    }
  }
}
