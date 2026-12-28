package org.basex.query.edit;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.query.parse.SyntaxName.*;
import org.basex.util.*;

/**
 * Cache for the declarations of XQuery files. It is filled by the editor and by the background
 * parser of the project view.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ModuleCache {
  /** Modules, indexed by their paths. */
  private static final ConcurrentHashMap<String, Module> MODULES = new ConcurrentHashMap<>();

  /** Hidden constructor. */
  private ModuleCache() { }

  /**
   * Returns the declarations of a file, which are cached until the file is changed.
   * @param file file
   * @return declarations (must not be modified)
   */
  public static ArrayList<Declaration> declarations(final IOFile file) {
    final String path = file.path();
    final Module cached = MODULES.get(path);
    if(cached != null && cached.time == file.timeStamp()) return cached.declarations;

    final long time = file.cacheStamp();
    try {
      final XQueryCode code = new XQueryCode(new NewlineInput(file).content());
      final String[] namespace = code.namespace();
      final Module module = new Module(time, namespace[0], namespace[1], code.declarations());
      MODULES.put(path, module);
      return module.declarations;
    } catch(final IOException ex) {
      // file may have been deleted, or may be locked: try again with the next request
      Util.debug(ex);
      return new ArrayList<>();
    }
  }

  /**
   * Returns the module of a file if it has already been cached.
   * @param path file path
   * @return module (can be {@code null})
   */
  public static Module cached(final String path) {
    return MODULES.get(path);
  }

  /**
   * Returns the file that declares a function or variable.
   * @param files files
   * @param kind kind of the name
   * @param local local name
   * @param arity number of arguments of a function ({@code -1}: unknown)
   * @return file (can be {@code null})
   */
  public static IOFile find(final ArrayList<IOFile> files, final Kind kind, final String local,
      final int arity) {
    // functions with a matching number of parameters are preferred
    IOFile found = null;
    for(final IOFile file : files) {
      final Declaration declaration = Declaration.find(declarations(file), kind, local, arity);
      if(declaration == null) continue;
      if(declaration.accepts(arity)) return file;
      if(found == null) found = file;
    }
    return found;
  }

  /**
   * Cached module.
   * @param time timestamp of the file (see {@link IOFile#cacheStamp()})
   * @param prefix namespace prefix of a library module (can be {@code null})
   * @param uri namespace URI of a library module (can be {@code null})
   * @param declarations declarations
   */
  public record Module(long time, String prefix, String uri,
    ArrayList<Declaration> declarations) { }
}
