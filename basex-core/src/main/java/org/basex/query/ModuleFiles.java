package org.basex.query;

import java.util.*;

import org.basex.io.*;
import org.basex.util.*;

/**
 * Module files read by a parsed query, with the timestamps they had before they were read.
 * If a timestamp is not older than the start of parsing, the file is considered to have been
 * modified while parsing.
 * The system timezone is checked as well, as compiled code may contain results that depend on it.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ModuleFiles {
  /** Timestamps, indexed by file. */
  private final HashMap<IOFile, Long> files = new HashMap<>();
  /** Normalized paths, indexed by the original file paths (only if both differ). */
  private final HashMap<String, String> links = new HashMap<>();
  /** Indicates if all recorded modules are local. */
  private boolean local = true;
  /** Indicates if different timestamps have been recorded for a file. */
  private boolean modified;
  /** Limit for timestamps of files that have not been modified while parsing. */
  private long limit = IOFile.timeLimit();
  /** Offset of the system timezone when parsing started. */
  private final int zone = DateTime.offset(System.currentTimeMillis());
  /** Latest timestamp of all recorded files. */
  private long latest;
  /** Query cache. */
  private final QueryCache cache;
  /** Generation of the query cache before parsing started. */
  private int generation;

  /**
   * Constructor.
   * @param cache query cache, which is cleared if the repository changes
   */
  public ModuleFiles(final QueryCache cache) {
    this.cache = cache;
    generation = cache.generation();
  }

  /**
   * Records a module file.
   * @param io file
   */
  public void add(final IO io) {
    if(io instanceof final IOFile file) {
      final long ts = file.timeStamp();
      files.putIfAbsent(file, ts);
      latest = Math.max(latest, ts);
    } else if(io instanceof IOUrl) {
      local = false;
    }
  }

  /**
   * Indicates if changes of all recorded modules can be detected.
   * @return result of check
   */
  public boolean cacheable() {
    return local && stable();
  }

  /**
   * Indicates if no recorded file has been modified while parsing.
   * @return result of check
   */
  public boolean stable() {
    return !modified && latest < limit;
  }

  /**
   * Records the module files read by a query.
   * @param qc query context
   */
  public void add(final QueryContext qc) {
    for(final byte[] path : qc.modules.paths()) add(IO.get(Token.string(path)));
    for(final IOFile jar : qc.resources.jars()) {
      add(jar);
      // the timestamp of the directory changes if libraries are added
      add(jar.parent());
    }
    qc.modules.realPaths().forEach((path, real) -> {
      // the paths may be shared with other queries
      if(!path.equals(real) && qc.modules.uri(Token.token(real)) != null)
        links.putIfAbsent(path, real);
    });
  }

  /**
   * Adds the module files of a library that was parsed earlier.
   * @param library module files of the library
   */
  void adopt(final ModuleFiles library) {
    // files may have been modified since the library was parsed
    modified |= library.modified;
    library.files.forEach((file, ts) -> {
      final Long old = files.putIfAbsent(file, ts);
      if(old != null && !old.equals(ts)) modified = true;
    });
    library.links.forEach(links::putIfAbsent);
    latest = Math.max(latest, library.latest);
    limit = Math.min(limit, library.limit);
    generation = Math.min(generation, library.generation);
    local &= library.local;
  }

  /**
   * Indicates if the query cache has been cleared since parsing started.
   * @return result of check
   */
  boolean cleared() {
    return generation != cache.generation();
  }

  /**
   * Indicates if code is still valid, provided that no recorded file has been changed.
   * @return result of check
   */
  public boolean valid() {
    return !cleared() && zone == DateTime.offset(System.currentTimeMillis());
  }

  /**
   * Indicates if code that is based on the recorded files is still up-to-date.
   * @return result of check
   */
  public boolean current() {
    return current(null);
  }

  /**
   * Indicates if code that is based on the recorded files, except for one, is still up-to-date.
   * @param ignore file to be ignored (can be {@code null})
   * @return result of check
   */
  public boolean current(final IO ignore) {
    // files modified while parsing are checked again, unless their timestamps are in the future
    return valid() && !modified && (stable() || latest > System.currentTimeMillis()) &&
      Checks.all(files.entrySet(), entry -> entry.getKey().equals(ignore) ||
        entry.getKey().timeStamp() == entry.getValue()) &&
      Checks.all(links.entrySet(),
        entry -> new IOFile(entry.getKey()).normalize().path().equals(entry.getValue()));
  }
}
