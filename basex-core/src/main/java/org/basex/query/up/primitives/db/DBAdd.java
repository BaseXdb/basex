package org.basex.query.up.primitives.db;

import static org.basex.query.QueryError.*;

import java.util.*;

import org.basex.core.*;
import org.basex.data.*;
import org.basex.index.resource.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.up.*;
import org.basex.query.up.primitives.*;
import org.basex.util.*;
import org.basex.util.options.*;

/**
 * Add primitive.
 *
 * @author BaseX Team, BSD License
 * @author Dimitar Popov
 */
public final class DBAdd extends DBUpdate {
  /** Container for new documents. */
  private final DBNew newDocs;
  /** Replace flag. */
  private final boolean replace;
  /** Target paths at which existing files can be replaced. */
  private final HashSet<String> replaced = new HashSet<>();
  /** Recorded resource types and target paths (XML: path + '/' + io-name when applicable). */
  private final TreeSet<String> targets = new TreeSet<>(IO.COMPARATOR);
  /** Size. */
  private int size;

  /**
   * Constructor.
   * @param data target database
   * @param qopts query options
   * @param replace replace flag
   * @param qc query context
   * @param info input info (can be {@code null})
   * @param inputs documents to add (IO or ANode instances)
   * @throws QueryException query exception
   */
  public DBAdd(final Data data, final Options qopts, final boolean replace,
      final QueryContext qc, final InputInfo info, final NewInput... inputs)
      throws QueryException {

    super(UpdateType.DBADD, data, info);
    this.replace = replace;

    final DBOptions dbopts = new DBOptions(qopts, qc, info);
    final MainOptions mopts = dbopts.mainOptions();
    newDocs = new DBNew(qc, mopts, info, inputs);
    for(final NewInput input : inputs) {
      if(input.type != ResourceType.XML && data.inMemory()) {
        throw DB_MAINMEM_X.get(info, data.meta.name);
      }
      targets.add(input.type + ":" + pathKey(input));
      if(replace && input.tree()) replaced.add(input.path);
    }
  }

  /**
   * Returns the path key recorded for the specified input.
   * For XML inputs originating from an IO reference, the file name is appended,
   * matching the behavior of the legacy nested-loop conflict check.
   * @param input new input
   * @return path key
   */
  private static String pathKey(final NewInput input) {
    return input.type == ResourceType.XML && input.io != null
        ? input.path + '/' + input.io.name() : input.path;
  }

  @Override
  public void prepare() throws QueryException {
    size = newDocs.inputs.size();
    newDocs.prepare(data.meta.name, data);
  }

  @Override
  public void limits(final NameLimits limits) {
    if(newDocs.clip != null) limits.add(newDocs.clip);
  }

  @Override
  public void paths(final FilePaths paths) throws QueryException {
    newDocs.paths(data, paths, path -> Checks.any(replaced, target -> target.isEmpty() ||
      (path + '/').startsWith(Strings.endsWith(target, '/') ? target : target + '/')));
  }

  @Override
  public void apply() {
    try {
      data.insert(data.nodes(), -1, newDocs.clip);
    } finally {
      newDocs.clip.finish();
    }
  }

  @Override
  public void merge(final Update update) throws QueryException {
    final DBAdd add = (DBAdd) update;
    for(final NewInput input : add.newDocs.inputs) {
      final String key = pathKey(input);
      final boolean xml = input.type == ResourceType.XML;
      if(!targets.add(input.type + ":" + key) && (!xml || replace || add.replace)) {
        throw xml ? UPMULTDOC_X_X.get(info, data.meta.name, key) : DB_CONFLICT5_X.get(info, key);
      }
    }
    newDocs.merge(add.newDocs);
    replaced.addAll(add.replaced);
  }

  @Override
  public int size() {
    return size;
  }

  @Override
  public String toString() {
    return Util.className(this) + '[' + newDocs.inputs + ']';
  }
}
