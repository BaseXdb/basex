package org.basex.query;

import static org.basex.query.QueryError.*;

import java.util.*;
import java.util.concurrent.*;

import org.basex.io.*;
import org.basex.query.ann.*;
import org.basex.query.scope.*;
import org.basex.query.util.*;
import org.basex.query.util.hash.*;
import org.basex.query.util.parse.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * Registry of parsed and pre-declared modules.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ModuleRegistry {
  /** URIs of parsed modules, indexed by module path. */
  private final TokenObjectMap<byte[]> parsed = new TokenObjectMap<>();
  /** Library modules, indexed by module path. */
  private final TokenObjectMap<LibraryModule> libraries = new TokenObjectMap<>();
  /** Type declarations of all parsed modules. */
  private final ArrayList<TypeDecl> types = new ArrayList<>();
  /** Public type declarations of library modules, indexed by type name. */
  private final QNmMap<TypeDecl> publicTypes = new QNmMap<>();
  /** Pre-declared module files, indexed by module URI. */
  private final TokenObjectMap<TokenList> declared = new TokenObjectMap<>();
  /** Normalized module paths, indexed by file path. */
  private Map<String, String> realPaths;

  /** Custom URI resolver for parsed modules (can be {@code null}). */
  public UriResolver resolver;
  /** Module files, which are recorded before they are read (can be {@code null}). */
  public ModuleFiles files;
  /** Shared library modules (can be {@code null}). */
  public SharedModules shared;
  /** Indicates if the code depends on different copies of a library. */
  boolean dependent;
  /** Indicates if the root library module is supplied as string, without location. */
  public boolean inlineModule;

  /**
   * Constructor.
   * @param parent modules of the parent context (can be {@code null})
   */
  ModuleRegistry(final ModuleRegistry parent) {
    realPaths = parent != null ? parent.realPaths : new ConcurrentHashMap<>();
    resolver = parent != null ? parent.resolver : null;
  }

  /**
   * Returns the path that identifies a module, resolving capitalization and symbolic links.
   * @param io module reference (can be {@code null})
   * @return path
   */
  public byte[] path(final IO io) {
    return Token.token(io instanceof final IOFile file ?
      realPaths.computeIfAbsent(file.path(), p -> file.normalize().path()) :
      io == null ? "" : io.path());
  }

  /**
   * Assigns an external cache for normalized module paths.
   * @param paths normalized module paths, indexed by file path
   */
  public void realPaths(final Map<String, String> paths) {
    realPaths = paths;
  }

  /**
   * Returns the normalized module paths.
   * @return normalized module paths, indexed by file path
   */
  Map<String, String> realPaths() {
    return realPaths;
  }

  /**
   * Registers a parsed module.
   * @param path module path
   * @param uri module URI
   */
  public void uri(final byte[] path, final byte[] uri) {
    parsed.put(path, uri);
  }

  /**
   * Returns the URI of a parsed module.
   * @param path module path
   * @return module URI (can be {@code null})
   */
  public byte[] uri(final byte[] path) {
    return parsed.get(path);
  }

  /**
   * Returns the URI of the parsed module with the specified index.
   * @param index index of the module (starts with {@code 1})
   * @return module URI
   */
  public byte[] uri(final int index) {
    return parsed.value(index);
  }

  /**
   * Returns the number of parsed modules.
   * @return number of modules
   */
  public int size() {
    return parsed.size();
  }

  /**
   * Returns the paths of all parsed modules.
   * @return module paths
   */
  public Iterable<byte[]> paths() {
    return parsed;
  }

  /**
   * Registers a library module.
   * @param path module path
   * @param library library module
   */
  public void library(final byte[] path, final LibraryModule library) {
    libraries.put(path, library);
  }

  /**
   * Returns a library module.
   * @param path module path
   * @return library module (can be {@code null})
   */
  public LibraryModule library(final byte[] path) {
    return libraries.get(path);
  }

  /**
   * Returns all library modules.
   * @return library modules
   */
  public Iterable<LibraryModule> libraries() {
    return libraries.values();
  }

  /**
   * Registers a type declaration.
   * @param type type declaration
   * @throws QueryException query exception
   */
  void type(final TypeDecl type) throws QueryException {
    types.add(type);
    final QNm module = type.info.sc().module;
    if(!type.anns.contains(Annotation.PRIVATE) && module != null) {
      if(!type.name.eqUri(module)) throw MODULENS_X.get(type.info, type.name.prefixString());
      // modules with the same URI must not declare the same type
      if(publicTypes.put(type.name, type) != null) {
        throw DUPLTYPE_X.get(type.info, type.name.prefixString());
      }
    }
  }

  /**
   * Returns the type declarations of all parsed modules.
   * @return type declarations
   */
  Iterable<TypeDecl> types() {
    return types;
  }

  /**
   * Returns the public type declarations of all library modules.
   * @return type declarations, indexed by type name
   */
  QNmMap<TypeDecl> publicTypes() {
    return publicTypes;
  }

  /**
   * Pre-declares a module file.
   * @param uri module URI
   * @param file file path
   */
  public void declare(final byte[] uri, final byte[] file) {
    declared.computeIfAbsent(uri, TokenList::new).add(file);
  }

  /**
   * Indicates if module files have been pre-declared.
   * @return result of check
   */
  boolean hasDecls() {
    return !declared.isEmpty();
  }

  /**
   * Adopts the pre-declared module files of other modules.
   * @param modules modules
   */
  public void declare(final ModuleRegistry modules) {
    for(final byte[] uri : modules.declared) declared.put(uri, modules.declared.get(uri));
  }

  /**
   * Returns the pre-declared files of a module.
   * @param uri module URI
   * @return file paths (can be {@code null})
   */
  public TokenList declared(final byte[] uri) {
    return declared.get(uri);
  }

  /**
   * Registers the library modules of another registry that have not been registered yet.
   * @param modules modules
   * @return new library modules
   */
  ArrayList<LibraryModule> adopt(final ModuleRegistry modules) {
    final ArrayList<LibraryModule> list = new ArrayList<>();
    for(final byte[] path : modules.libraries) {
      final LibraryModule library = modules.libraries.get(path);
      if(!parsed.contains(path)) {
        parsed.put(path, modules.parsed.get(path));
        libraries.put(path, library);
        list.add(library);
      } else if(libraries.get(path) != library) {
        // the adopted code refers to another copy of the library (cyclic imports, errors, links)
        dependent = true;
      }
    }
    return list;
  }

  /**
   * Adds the entries of this registry and copies of its libraries to the specified target.
   * @param target target registry
   * @param cc compilation context
   */
  void copy(final ModuleRegistry target, final CompileContext cc) {
    for(final byte[] path : parsed) target.parsed.put(path, parsed.get(path));
    for(final byte[] path : libraries) target.libraries.put(path, libraries.get(path).copy(cc));
    target.types.addAll(types);
    for(final TypeDecl type : publicTypes.values()) target.publicTypes.put(type.name, type);
    target.resolver = resolver;
  }
}
