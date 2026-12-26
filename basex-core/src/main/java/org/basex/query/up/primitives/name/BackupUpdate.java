package org.basex.query.up.primitives.name;

import static org.basex.query.QueryError.*;

import org.basex.query.*;
import org.basex.query.up.primitives.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Update operation that references backups by their name.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
abstract class BackupUpdate extends NameUpdate {
  /**
   * Constructor.
   * @param type type of this operation
   * @param name name of backup or database (empty string for general data)
   * @param qc query context
   * @param info input info (can be {@code null})
   */
  BackupUpdate(final UpdateType type, final String name, final QueryContext qc,
      final InputInfo info) {
    super(type, name, qc, info);
  }

  @Override
  public final void databases(final StringList db) {
    // databases are not modified
  }

  @Override
  public final void merge(final Update update) throws QueryException {
    throw DB_CONFLICT2_X_X.get(info, name, operation());
  }
}
