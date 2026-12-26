package org.basex.query.up.primitives.db;

import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.up.primitives.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * Update that operates on a database but is not an update primitive. This task is carried out
 * after all updates on the database have been made effective in the order of the
 * {@link UpdateType}. Hence, changes made during a snapshot will be reflected by this task.
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
public abstract class DBUpdate extends DataUpdate implements Comparable<DBUpdate> {
  /**
   * Constructor.
   * @param type type of this operation
   * @param data target data reference
   * @param info input info (can be {@code null})
   */
  DBUpdate(final UpdateType type, final Data data, final InputInfo info) {
    super(type, data, info);
  }

  @Override
  public final int compareTo(final DBUpdate o) {
    return type.compareTo(o.type);
  }

  @Override
  public Value target() {
    return Str.get(data.meta.name);
  }

  /**
   * Applies this operation.
   * @throws QueryException query exception
   */
  public abstract void apply() throws QueryException;

  /**
   * Prepares this operation.
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  public void prepare() throws QueryException { }
}
