package org.basex.query;

import java.io.*;
import java.util.*;

import org.basex.core.*;
import org.basex.io.*;
import org.basex.query.parse.*;
import org.basex.query.scope.*;
import org.basex.util.*;

/**
 * Library modules that are shared by the modules that import them. The class loaders of Java
 * modules are released when the instance is closed.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SharedModules implements Closeable {
  /**
   * Result of a check.
   * @param path path of the module (base URI)
   * @param errors all unresolved names and the first other error
   * @param modules normalized paths of all imported modules, including those of missing files
   * @param library library module that can be shared (can be {@code null})
   * @param qc context with the code of the library module (can be {@code null})
   */
  public record Check(String path, ArrayList<QueryException> errors, TreeSet<String> modules,
      LibraryModule library, QueryContext qc) { }

  /** Database context. */
  private final Context context;
  /** Results, indexed by normalized paths ({@code null}: module is currently being checked). */
  private final HashMap<String, Check> checks = new HashMap<>();
  /** Registry with the normalized module paths of all queries. */
  private final ModuleRegistry registry = new ModuleRegistry(null);

  /**
   * Constructor.
   * @param context database context
   */
  public SharedModules(final Context context) {
    this.context = context;
  }

  /**
   * Checks a module.
   * @param file file
   * @return result
   * @throws IOException I/O exception
   */
  public Check check(final IOFile file) throws IOException {
    final Check check = get(file, null);
    if(check.path.equals(file.path())) return check;
    // files with different paths have their own errors
    try(SharedModules shared = new SharedModules(context)) {
      return shared.get(file, null);
    }
  }

  /**
   * Parses a module, or adopts its code if it is a library module that can be shared.
   * @param io module reference
   * @param query query string
   * @param target query context
   * @return module
   * @throws QueryException query exception
   */
  public AModule parse(final IO io, final String query, final QueryContext target)
      throws QueryException {
    try {
      final LibraryModule library = QueryParser.isLibrary(Token.token(query)) ?
        library(io, target) : null;
      if(library == null) return target.parse(query, io.path());
      target.modules.uri(registry.path(io), library.sc.module.uri());
      target.info.query = query;
      return library;
    } catch(final IOException ex) {
      throw QueryError.WHICHMODFILE_X.get(null, io).cause(ex);
    }
  }

  /**
   * Adds the declarations of a library module and its imported modules to the specified query.
   * @param io module reference
   * @param target context of the importing query
   * @return library module, or {@code null} if it cannot be shared or is currently being checked
   * @throws IOException I/O exception
   * @throws QueryException query exception
   */
  LibraryModule library(final IO io, final QueryContext target) throws IOException, QueryException {
    final Check check = get(io, target);
    // the base URI is different if the file is imported via another path
    if(check == null || check.library == null || !check.path.equals(io.path())) return null;

    // files are also required if the code cannot be adopted
    if(target.modules.files != null) target.modules.files.adopt(check.qc.modules.files);
    target.resources.adopt(check.qc.resources);
    target.code.adopt(check.library, check.qc.code);
    target.options.adopt(check.qc.options);
    return check.library;
  }

  @Override
  public void close() {
    for(final Check check : checks.values()) {
      if(check != null && check.qc != null) check.qc.close();
    }
  }

  /**
   * Returns the result of a check.
   * @param io module reference
   * @param target context of the importing query (can be {@code null})
   * @return result, or {@code null} if the module is currently being checked (cyclic imports)
   * @throws IOException I/O exception
   */
  private Check get(final IO io, final QueryContext target) throws IOException {
    final String key = Token.string(registry.path(io));
    if(checks.containsKey(key)) return checks.get(key);

    final ModuleFiles files = target != null && target.modules.files != null ?
      new ModuleFiles(context.queryCache) : null;
    if(files != null) files.add(io);
    final String query = io.readString();
    checks.put(key, null);
    final ArrayList<QueryException> errors = new ArrayList<>();
    final QueryContext qc = target != null ? target.parseContext(false) : new QueryContext(context);
    LibraryModule library = null;
    try {
      qc.modules.shared = this;
      qc.modules.files = files;
      qc.modules.realPaths(registry.realPaths());
      final AModule module = qc.check(query, io.path(), errors);
      if(files != null) files.add(qc);
      final TreeSet<String> modules = new TreeSet<>(IO.COMPARATOR);
      for(final byte[] pth : qc.modules.paths()) modules.add(Token.string(pth).intern());
      if(module instanceof final LibraryModule lm && !qc.modules.dependent) library = lm;
      final Check check = new Check(io.path(), errors, modules, library,
          library != null ? qc : null);
      checks.put(key, check);
      return check;
    } finally {
      // importing modules may refer to the Java classes of a library
      if(library == null) qc.close();
    }
  }
}
