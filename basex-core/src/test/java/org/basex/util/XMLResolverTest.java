package org.basex.util;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import javax.xml.transform.*;

import org.basex.*;
import org.junit.jupiter.api.*;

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
   * Resolves URIs in parallel.
   * @throws Exception exception
   */
  @Test @Timeout(60) public void parallel() throws Exception {
    final Map<String, String> uris = Map.of("CAT1:/doc.xml", DIR + "catalog/doc.xml",
        "CAT2:/hello.xq", DIR + "hello.xq");
    for(final URIResolver resolver : new URIResolver[] {
      XMLResolver.jdkResolver(CATALOG), new XMLResolver(CATALOG).uriResolver()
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
