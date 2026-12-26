package org.basex.util;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.lang.reflect.Proxy;
import java.util.*;

import javax.xml.catalog.*;
import javax.xml.transform.*;
import javax.xml.transform.sax.*;
import javax.xml.transform.stream.*;

import org.basex.*;
import org.junit.jupiter.api.*;
import org.xml.sax.*;

/**
 * Tests for XML resolvers.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XMLResolverTest extends SandboxTest {
  /** Test resources. */
  private static final String DIR = "src/test/resources/";
  /** Catalog file. */
  private static final String CATALOG = DIR + "catalog/catalog.xml";

  /**
   * Streams of resolved resources are closed.
   * @throws Exception exception
   */
  @Test public void closeStream() throws Exception {
    final InputStream stream = InputStream.nullInputStream();
    final InputSource source = new InputSource(stream);
    source.setSystemId("http://resolved.xml");
    final Object resolver = Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[] { CatalogResolver.class }, (proxy, method, args) -> new SAXSource(source));
    assertEquals(source.getSystemId(), new XMLResolver(resolver).resolve("http://x.xml", null));
    // closed streams cannot be read
    assertThrows(IOException.class, stream::read);
  }

  /**
   * Resolves URIs in parallel.
   * @throws Exception exception
   */
  @Test @Timeout(60) public void parallel() throws Exception {
    final Map<String, String> uris = Map.of("CAT1:/doc.xml", DIR + "catalog/doc.xml",
        "CAT2:/hello.xq", DIR + "hello.xq");
    final XMLResolver xr = new XMLResolver(CATALOG);
    for(final URIResolver resolver : new URIResolver[] {
      XMLResolver.jdkResolver(CATALOG), xr.uriResolver(),
      (href, base) -> new StreamSource(xr.resolve(href, base))
    }) {
      parallel(8, () -> {
        for(int r = 0; r < 5000; r++) {
          for(final Map.Entry<String, String> uri : uris.entrySet()) {
            final String id = resolver.resolve(uri.getKey(), null).getSystemId();
            assertTrue(id.endsWith(uri.getValue()), uri + ": " + id);
          }
        }
        return null;
      });
    }
  }
}
