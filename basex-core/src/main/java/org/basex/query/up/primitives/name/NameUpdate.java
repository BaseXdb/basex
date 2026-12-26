package org.basex.query.up.primitives.name;

import static org.basex.query.QueryError.*;

import org.basex.query.*;
import org.basex.query.up.primitives.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Update operation that references databases by their name.
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
public abstract class NameUpdate extends Update implements Comparable<NameUpdate> {
  /** Name of the database (empty string for general data). */
  final String name;
  /** Query context. */
  final QueryContext qc;

  /**
   * Constructor.
   * @param type type of this operation
   * @param name name of database (empty string for general data)
   * @param qc query context
   * @param info input info (can be {@code null})
   */
  NameUpdate(final UpdateType type, final String name, final QueryContext qc,
      final InputInfo info) {

    super(type, info);
    this.name = name;
    this.qc = qc;
  }

  /**
   * Prepares this operation.
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  public void prepare() throws QueryException { }

  /**
   * Applies this operation.
   * @throws QueryException query exception
   */
  public abstract void apply() throws QueryException;

  /**
   * Returns an info string.
   * @return info string
   */
  protected abstract String operation();

  @Override
  public void merge(final Update update) throws QueryException {
    throw DB_CONFLICT1_X_X.get(info, name, operation());
  }

  /**
   * Adds all databases to be updated to the specified list.
   * @param db databases
   */
  public void databases(final StringList db) {
    db.add(name);
  }

  /**
   * Returns the names of databases that are created or replaced.
   * @return names
   */
  public StringList targets() {
    return new StringList(0);
  }

  /**
   * Returns the name of the database.
   * @return name
   */
  public String name() {
    return name;
  }

  @Override
  public final int size() {
    return 1;
  }

  @Override
  public final Value target() {
    return Str.get(name);
  }

  @Override
  public final int compareTo(final NameUpdate o) {
    return type.compareTo(o.type);
  }

  /**
   * Checks if a database to be updated is pinned by another process.
   * @throws QueryException query exception
   */
  public final void checkPinned() throws QueryException {
    final StringList dbs = new StringList();
    databases(dbs);
    for(final String db : dbs) {
      if(qc.resources.pinned(db, qc)) throw DB_LOCK1_X.get(info, db);
    }
  }

  /**
   * Closes an existing database.
   * @throws QueryException query exception
   */
  final void close() throws QueryException {
    close(name, qc, info);
  }

  /**
   * Closes an existing database.
   * @param name name of database
   * @param qc query context
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  static void close(final String name, final QueryContext qc, final InputInfo info)
      throws QueryException {

    // close data instance in query processor
    qc.resources.remove(name, qc);
    // check if database is still pinned by another process
    if(qc.context.pinned(name)) throw DB_LOCK1_X.get(info, name);
  }
}
