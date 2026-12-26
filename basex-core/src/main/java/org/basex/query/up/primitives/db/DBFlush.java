package org.basex.query.up.primitives.db;

import static org.basex.query.QueryError.*;

import java.io.*;

import org.basex.core.*;
import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.up.primitives.*;
import org.basex.util.*;

/**
 * Update primitive for the {@link Function#_DB_FLUSH} function.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DBFlush extends DBUpdate {
  /** Autoflush option. */
  private final boolean autoflush;

  /**
   * Constructor.
   * @param data data
   * @param qc query context
   * @param info input info (can be {@code null})
   */
  public DBFlush(final Data data, final QueryContext qc, final InputInfo info) {
    super(UpdateType.DBFLUSH, data, info);
    autoflush = qc.options().get(MainOptions.AUTOFLUSH);
  }

  @Override
  public void apply() throws QueryException {
    try {
      if(!autoflush) data.flush(true);
    } catch(final IOException ex) {
      throw UPDBERROR_X.get(info, ex);
    }
  }

  @Override
  public void merge(final Update update) {
  }

  @Override
  public int size() {
    return 1;
  }
}
