package org.basex.query.util.pkg;

import org.basex.query.*;
import org.basex.util.*;

/**
 * Parses the modules that are found by the module loader.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public interface ModuleImporter {
  /**
   * Parses the specified module, checking function and variable references at the end.
   * @param path input path
   * @param uri base URI of module
   * @param info input info
   * @throws QueryException query exception
   */
  void module(String path, String uri, InputInfo info) throws QueryException;

  /**
   * Checks if the current user is allowed to access external resources.
   * @param location location of the resource
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  void checkExternal(String location, InputInfo info) throws QueryException;
}
