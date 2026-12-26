package org.basex.query.up.primitives.node;

import static org.basex.query.QueryError.*;

import org.basex.core.*;
import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.up.*;
import org.basex.query.up.atomic.*;
import org.basex.query.up.primitives.*;
import org.basex.util.*;
import org.basex.util.options.*;

/**
 * Replace document primitive.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ReplaceDoc extends NodeUpdate {
  /** Container for new documents. */
  private final DBNew newDocs;

  /**
   * Constructor.
   * @param pre target node PRE value
   * @param data target data instance
   * @param input new document
   * @param qopts query options
   * @param qc query context
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  public ReplaceDoc(final int pre, final Data data, final NewInput input,
      final Options qopts, final QueryContext qc, final InputInfo info)
      throws QueryException {

    super(UpdateType.REPLACENODE, pre, data, info);
    final DBOptions dbopts = new DBOptions(qopts, qc, info);
    final MainOptions mopts = dbopts.mainOptions();
    newDocs = new DBNew(qc, mopts, info, input);
  }

  @Override
  public void prepare(final MemData memData, final QueryContext qc) throws QueryException {
    newDocs.prepare(data.meta.name, data);
  }

  @Override
  public void limits(final NameLimits limits) {
    limits.add(newDocs.clip);
  }

  @Override
  public void paths(final FilePaths paths) throws QueryException {
    newDocs.paths(data, paths, path -> true);
  }

  @Override
  public void merge(final Update update) throws QueryException {
    throw UPMULTDOC_X_X.get(info, data.meta.name, newDocs.inputs.getFirst().path);
  }

  @Override
  public void update(final NamePool pool) {
    throw Util.notExpected();
  }

  @Override
  public void addAtomics(final AtomicUpdateCache auc) {
    auc.addReplace(pre, newDocs.clip);
  }

  @Override
  public int size() {
    return 1;
  }
}
