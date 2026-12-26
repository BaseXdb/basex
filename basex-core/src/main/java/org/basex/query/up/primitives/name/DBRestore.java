package org.basex.query.up.primitives.name;

import static org.basex.query.QueryError.*;

import java.io.*;

import org.basex.core.cmd.*;
import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.up.primitives.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Update primitive for the {@link Function#_DB_RESTORE} function.
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
public final class DBRestore extends NameUpdate {
  /** Backup to restore. */
  private final String backup;

  /**
   * Constructor.
   * @param name name of database (empty string for general data)
   * @param backup backup file
   * @param qc query context
   * @param info input info (can be {@code null})
   */
  public DBRestore(final String name, final String backup, final QueryContext qc,
      final InputInfo info) {

    super(UpdateType.DBRESTORE, name, qc, info);
    this.backup = backup;
  }

  /**
   * Returns the name of the backup.
   * @return name
   */
  public String backup() {
    return backup;
  }

  @Override
  public void apply() throws QueryException {
    if(!name.isEmpty()) close();
    // restore backup
    try {
      Restore.restore(name, backup, qc.context.soptions, null);
    } catch(final IOException ex) {
      throw UPDBERROR_X.get(info, ex);
    }
  }

  @Override
  public StringList targets() {
    return new StringList(name);
  }

  @Override
  public String operation() {
    return "restored";
  }
}
