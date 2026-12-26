package org.basex.query.up;

import static org.basex.query.QueryError.*;

import java.io.*;
import java.util.*;
import java.util.Map.Entry;

import org.basex.data.*;
import org.basex.index.resource.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.util.*;

/**
 * Collects the files of binary and value resources that are created by the updates of a database.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FilePaths {
  /** Target database. */
  private final Data data;
  /** Files to be stored. */
  private final TreeMap<String, InputInfo> stored = new TreeMap<>(IO.COMPARATOR);
  /** Files to be renamed. */
  private final TreeSet<String> sources = new TreeSet<>(IO.COMPARATOR);
  /** Targets of files to be renamed. */
  private final TreeMap<String, InputInfo> targets = new TreeMap<>(IO.COMPARATOR);
  /** Temporary files, and their targets in the database. */
  private final HashMap<IOFile, IOFile> temporary = new HashMap<>();

  /**
   * Constructor.
   * @param data target database
   */
  public FilePaths(final Data data) {
    this.data = data;
  }

  /**
   * Adds a file to be stored.
   * @param file file
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  public void store(final IOFile file, final InputInfo info) throws QueryException {
    final String path = file.path();
    if(stored.containsKey(path))
      throw DB_CONFLICT5_X.get(info, path(file));
    if(file.isDir()) throw DB_PATH_DIR_X.get(info, path(file));
    stored.put(path, info);
  }

  /**
   * Adds a temporary file to be moved to the database.
   * @param source temporary file
   * @param target target file
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  public void move(final IOFile source, final IOFile target, final InputInfo info)
      throws QueryException {
    store(target, info);
    temporary.put(source, target);
  }

  /**
   * Adds a file to be renamed.
   * @param source path to source file
   * @param target path to target file
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  public void rename(final String source, final String target, final InputInfo info)
      throws QueryException {
    if(targets.containsKey(target))
      throw DB_CONFLICT5_X.get(info, path(new IOFile(target)));
    sources.add(source);
    targets.put(target, info);
  }

  /**
   * Checks if files are stored twice, or located below other files.
   * @throws QueryException query exception
   */
  public void check() throws QueryException {
    for(final Entry<String, InputInfo> entry : targets.entrySet()) {
      final String path = entry.getKey();
      final IOFile file = new IOFile(path);
      if(stored.containsKey(path) && !sources.contains(path))
        throw DB_CONFLICT5_X.get(entry.getValue(), path(file));
      // values would be hidden by directories with remaining files
      if(value(file)) {
        final IOFile dir = new IOFile(ResourceType.VALUE.dbPath(path));
        for(final String child : dir.descendants()) {
          if(!sources.contains(new IOFile(dir, child).path()))
            throw DB_PATH_DIR_X.get(entry.getValue(), path(file));
        }
      }
    }
    // checks for renamed files are less strict, and thus done last
    final HashSet<String> dirs = new HashSet<>();
    check(stored, false, dirs);
    check(targets, true, dirs);
  }

  /**
   * Moves all temporary files to the database.
   * @throws QueryException query exception
   */
  void move() throws QueryException {
    for(final Entry<IOFile, IOFile> entry : temporary.entrySet()) {
      final IOFile target = entry.getValue();
      try {
        entry.getKey().moveTo(target, true);
      } catch(final IOException ex) {
        throw UPDBPUT_X.get(stored.get(target.path()), path(target)).cause(ex);
      }
    }
  }

  /**
   * Checks if files are located below other files.
   * @param files files to be created
   * @param rename files are targets of files to be renamed
   * @param dirs directories that have already been checked
   * @throws QueryException query exception
   */
  private void check(final TreeMap<String, InputInfo> files, final boolean rename,
      final HashSet<String> dirs) throws QueryException {

    for(final Entry<String, InputInfo> entry : files.entrySet()) {
      final IOFile file = new IOFile(entry.getKey());
      final boolean value = value(file);
      String path = parent(entry.getKey());
      while(dirs.add(path)) {
        final boolean dir = new IOFile(path).isDir();
        // values would be hidden by directories with the same path
        final String hidden = path + IO.BASEXSUFFIX;
        if(file(path, rename) ||
            value && (dir ? targets.containsKey(hidden) : file(hidden, rename)))
          throw DB_PATH_X.get(entry.getValue(), path(file));
        if(dir) break;
        path = parent(path);
      }
    }
  }

  /**
   * Checks if a path refers to an existing file, or to a file to be created.
   * @param path path
   * @param rename ignore files to be renamed, as these are moved before targets are created
   * @return result of check
   */
  private boolean file(final String path, final boolean rename) {
    if(targets.containsKey(path)) return true;
    if(rename && sources.contains(path)) return false;
    if(stored.containsKey(path)) return true;
    final IOFile file = new IOFile(path);
    return file.exists() && !file.isDir();
  }

  /**
   * Checks if a file is a value resource.
   * @param file file
   * @return result of check
   */
  private boolean value(final IOFile file) {
    return data.meta.dir(ResourceType.VALUE).contains(file);
  }

  /**
   * Returns the database path of a binary or value resource.
   * @param file file of the resource
   * @return database path
   */
  private String path(final IOFile file) {
    final String string = file.path();
    for(final ResourceType type : Resources.BINARIES) {
      final IOFile dir = data.meta.dir(type);
      if(dir == null || !string.startsWith(dir.path())) continue;
      final String relative = string.substring(dir.path().length()).replaceAll("^/", "");
      return file.isDir() ? relative : type.dbPath(relative);
    }
    return string;
  }

  /**
   * Returns the parent of a path.
   * @param path path
   * @return parent path
   */
  private static String parent(final String path) {
    return path.substring(0, path.lastIndexOf('/'));
  }
}
