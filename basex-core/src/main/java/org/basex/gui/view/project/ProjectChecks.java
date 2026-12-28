package org.basex.gui.view.project;

import static org.basex.query.QueryError.*;

import java.io.*;
import java.util.*;
import java.util.function.*;

import org.basex.core.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.edit.*;
import org.basex.util.*;

/**
 * Results of checking the XQuery files of a project. The results are not modified once they have
 * been created.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class ProjectChecks {
  /** Errors, indexed by file paths. */
  final TreeMap<String, ArrayList<QueryException>> errors = new TreeMap<>(IO.COMPARATOR);
  /** Normalized paths of all imported modules, indexed by file paths. */
  private final TreeMap<String, TreeSet<String>> modules = new TreeMap<>(IO.COMPARATOR);
  /** Timestamps of all checked files and imported modules, indexed by file paths. */
  private final TreeMap<String, Long> times = new TreeMap<>(IO.COMPARATOR);
  /** Paths of files that must be checked by the next update. */
  private final TreeSet<String> pending = new TreeSet<>(IO.COMPARATOR);

  /**
   * Constructor.
   * @param files paths of files that must be checked by the next update
   */
  ProjectChecks(final Collection<String> files) {
    pending.addAll(files);
  }

  /**
   * Checks files, pending files and all other files that were modified or import modified modules.
   * @param files paths of the files to be checked first
   * @param ctx database context
   * @param stopped indicates if the check has been superseded (remaining files will be pending)
   * @return new results, including those of the remaining files
   */
  ProjectChecks update(final Collection<String> files, final Context ctx,
      final BooleanSupplier stopped) {

    final TreeSet<String> paths = new TreeSet<>(pending);
    final HashSet<String> modified = new HashSet<>();
    // timestamps of saved files may be unchanged
    for(final String path : files) modified.add(new IOFile(path).normalize().path());
    times.forEach((path, time) -> {
      final IOFile file = new IOFile(path);
      if(file.timeStamp() == time) return;
      modified.add(file.normalize().path());
      if(modules.containsKey(path)) paths.add(path);
    });
    modules.forEach((path, imported) -> {
      if(Checks.any(modified, imported::contains)) paths.add(path);
    });
    for(final String path : files) paths.remove(path);
    final ArrayList<String> list = new ArrayList<>(files);
    list.addAll(paths);

    final ProjectChecks result = new ProjectChecks(List.of());
    result.errors.putAll(errors);
    result.modules.putAll(modules);
    result.times.putAll(times);
    // timestamps are requested before the files are read
    for(final String path : modified) result.times.remove(path);
    for(final String path : list) result.times.put(path, new IOFile(path).timeStamp());

    try(SharedModules shared = new SharedModules(ctx)) {
      // file timestamps may lag behind the system clock (Linux: up to 10 ms)
      final long start = System.currentTimeMillis() - 20;
      for(final String path : list) {
        if(stopped.getAsBoolean()) result.pending.add(path);
        else result.check(path, shared, start);
      }
    }
    return result;
  }

  /**
   * Checks a single file.
   * @param path file path
   * @param shared shared library modules
   * @param start start time of the update
   */
  private void check(final String path, final SharedModules shared, final long start) {
    errors.remove(path);
    modules.remove(path);
    try {
      final IOFile file = new IOFile(path);
      ModuleCache.declarations(file);
      final SharedModules.Check check = shared.check(file);
      final ArrayList<QueryException> list = check.errors();
      for(final QueryException ex : list) {
        // do not reference the static context
        final InputInfo ii = ex.info();
        if(ii != null) ex.info(new InputInfo(ii.path(), ii.line(), ii.column()));
        // modules may be added, or they may be locked
        if(Enums.oneOf(ex.error(), WHICHMOD_X, WHICHMODCLASS_X, WHICHMODFILE_X)) pending.add(path);
      }
      if(!list.isEmpty()) errors.put(path, list);

      modules.put(path, check.modules());
      for(final String module : check.modules()) {
        // modules may have been modified after they were read
        if(times.computeIfAbsent(module, m -> new IOFile(m).timeStamp()) >= start)
          pending.add(path);
      }
    } catch(final IOException ex) {
      // file may be missing or locked
      Util.debug(ex);
      pending.add(path);
    }
  }
}
