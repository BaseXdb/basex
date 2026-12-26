package org.basex.query.up.primitives.db;

import static org.basex.query.QueryError.*;

import java.io.*;
import java.util.*;
import java.util.Map.Entry;

import org.basex.data.*;
import org.basex.index.resource.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.up.*;
import org.basex.query.up.primitives.*;
import org.basex.util.*;

/**
 * Update primitive for the {@link Function#_DB_RENAME} function.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DBRename extends DBUpdate {
  /** Source and target paths. */
  private final TreeMap<String, String> map = new TreeMap<>(IO.COMPARATOR);

  /**
   * Constructor.
   * @param data target data
   * @param src source path
   * @param trg target path
   * @param info input info (can be {@code null})
   */
  public DBRename(final Data data, final String src, final String trg, final InputInfo info) {
    super(UpdateType.DBRENAME, data, info);
    map.put(src, trg);
  }

  @Override
  public void paths(final FilePaths paths) throws QueryException {
    for(final Entry<String, String> entry : map.entrySet()) {
      paths.rename(entry.getKey(), entry.getValue(), info);
    }
  }

  @Override
  public void apply() throws QueryException {
    final TreeSet<String> targets = new TreeSet<>(IO.COMPARATOR);
    targets.addAll(map.values());

    // move sources with targets at or below their paths to intermediate paths
    final HashMap<IOFile, IOFile> files = new HashMap<>(), originals = new HashMap<>();
    final HashSet<IOFile> dirs = new HashSet<>();
    for(final Entry<String, String> entry : map.entrySet()) {
      final String path = entry.getKey(), below = targets.ceiling(path + '/');
      IOFile src = new IOFile(path);
      if(src.exists()) {
        dirs.add(src.parent());
        if(targets.contains(path) || below != null && src.contains(new IOFile(below))) {
          final IOFile tmp = new IOFile(src.parent(), UUID.randomUUID().toString());
          try {
            src.moveTo(tmp, false);
          } catch(final IOException ex) {
            // targets are still untouched: original paths can be restored
            throw move(originals, UPDBPUT_X.get(info, src).cause(ex));
          }
          originals.put(tmp, src);
          src = tmp;
        }
        files.put(src, new IOFile(entry.getValue()));
      }
    }
    final QueryException exc = move(files, null);
    // discard directories that have been emptied
    for(final ResourceType tp : Resources.BINARIES) {
      final IOFile root = data.meta.dir(tp);
      for(final IOFile dir : dirs) {
        if(root.contains(dir)) dir.deleteEmpty(root);
      }
    }
    if(exc != null) throw exc;
  }

  /**
   * Moves all files, replaces existing targets, and continues if a move fails.
   * @param files source and target files
   * @param exc previous exception (can be {@code null})
   * @return first exception (can be {@code null})
   */
  private QueryException move(final HashMap<IOFile, IOFile> files, final QueryException exc) {
    QueryException first = exc;
    for(final Entry<IOFile, IOFile> entry : files.entrySet()) {
      final IOFile trg = entry.getValue();
      try {
        entry.getKey().moveTo(trg, true);
      } catch(final IOException ex) {
        if(first != null) first.addSuppressed(ex);
        else first = UPDBPUT_X.get(info, trg).cause(ex);
      }
    }
    return first;
  }

  @Override
  public void merge(final Update update) throws QueryException {
    for(final Entry<String, String> e : ((DBRename) update).map.entrySet()) {
      final String src = e.getKey();
      if(map.containsKey(src)) throw UPPATHREN_X.get(info, src);
      map.put(src, e.getValue());
    }
  }

  @Override
  public int size() {
    return map.size();
  }
}
