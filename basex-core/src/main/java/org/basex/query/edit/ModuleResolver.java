package org.basex.query.edit;

import java.util.*;
import java.util.function.*;

import org.basex.io.*;

/**
 * Resolver for the modules of a text: returns the files for a module URI and an optional location.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public interface ModuleResolver extends BiFunction<String, String, ArrayList<IOFile>> {
  /**
   * Returns the file against which the locations of modules are resolved.
   * @return file (can be {@code null})
   */
  default IOFile file() {
    return null;
  }

  /**
   * Returns the paths of XQuery files whose declarations can be imported.
   * @return paths
   */
  default ArrayList<String> libraries() {
    return new ArrayList<>();
  }
}
