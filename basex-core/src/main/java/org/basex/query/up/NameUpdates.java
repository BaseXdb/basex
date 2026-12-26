package org.basex.query.up;

import static org.basex.query.QueryError.*;

import java.util.*;

import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.up.primitives.*;
import org.basex.query.up.primitives.name.*;
import org.basex.util.list.*;

/**
 * This class 'caches' all update operations that use a database name as reference.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class NameUpdates {
  /** Update operations, grouped by the names of the databases. */
  private final TreeMap<String, ArrayList<NameUpdate>> names = new TreeMap<>(IO.COMPARATOR);
  /** Update operations, sorted by type (assigned by {@link #prepare()}). */
  private final ArrayList<NameUpdate> sorted = new ArrayList<>();

  /**
   * Adds an update to the list.
   * @param up update primitive
   * @throws QueryException query exception
   */
  void add(final NameUpdate up) throws QueryException {
    final boolean alter = up.type == UpdateType.DBALTER;
    final boolean drop = up.type == UpdateType.DBDROP;
    boolean merged = false;
    final ArrayList<NameUpdate> updates = names.computeIfAbsent(up.name(), n -> new ArrayList<>());
    for(final NameUpdate o : updates) {
      if(o.type == up.type) {
        o.merge(up);
        merged = true;
      }
      if(drop && o.type == UpdateType.DBALTER || alter && o.type == UpdateType.DBDROP) {
        throw DB_CONFLICT3_X.get(o.info(), o.name());
      }
    }
    if(!merged) updates.add(up);
  }

  /**
   * Adds the update primitives of another list.
   * @param updates updates to be added
   * @throws QueryException query exception
   */
  void add(final NameUpdates updates) throws QueryException {
    for(final ArrayList<NameUpdate> list : updates.names.values()) {
      for(final NameUpdate up : list) add(up);
    }
  }

  /**
   * Adds all update primitives to the specified list.
   * @param list list
   */
  void pending(final List<Update> list) {
    for(final ArrayList<NameUpdate> updates : names.values()) list.addAll(updates);
  }

  /**
   * Prepares updates for execution.
   * @throws QueryException query exception
   */
  void prepare() throws QueryException {
    if(names.isEmpty()) return;
    for(final ArrayList<NameUpdate> list : names.values()) sorted.addAll(list);
    Collections.sort(sorted);
    checkTargets();
    for(final NameUpdate up : sorted) up.checkPinned();
    for(final NameUpdate up : sorted) up.prepare();
  }

  /**
   * Checks if databases are the targets of conflicting updates.
   * @throws QueryException query exception
   */
  private void checkTargets() throws QueryException {
    final TreeSet<String> targets = new TreeSet<>(IO.COMPARATOR);
    for(final NameUpdate up : sorted) {
      for(final String target : up.targets()) {
        boolean conflict = !targets.add(target);
        // targets must not be the sources of simultaneous or later updates
        for(final NameUpdate o : names.getOrDefault(target, new ArrayList<>(0))) {
          conflict |= o != up && o.compareTo(up) >= 0 && o.type != UpdateType.BACKUPDROP;
        }
        // backups are renamed before databases are restored
        if(up instanceof final DBRestore restore) {
          for(final NameUpdate o : names.getOrDefault(restore.backup(), new ArrayList<>(0))) {
            conflict |= o.type == UpdateType.BACKUPALTER;
          }
        }
        if(conflict) throw DB_CONFLICT6_X.get(up.info(), target);
      }
    }
  }

  /**
   * Applies all updates.
   * @param before run updates specified before or after node updates
   * @throws QueryException query exception
   */
  void apply(final boolean before) throws QueryException {
    final int pos = UpdateType._NODE_UPDATES_.ordinal();
    for(final NameUpdate up : sorted) {
      final int ord = up.type.ordinal();
      if(before ? ord < pos : ord > pos) {
        up.apply();
      }
    }
  }

  /**
   * Indicates if no updates have been added.
   * @return result of check
   */
  boolean isEmpty() {
    return names.isEmpty();
  }

  /**
   * Returns the number of performed updates. Called after the preparation.
   * @return number of updates
   */
  int size() {
    return sorted.size();
  }

  /**
   * Adds databases to be updated to the specified list. Called after the preparation.
   * @param db databases
   */
  void databases(final StringList db) {
    for(final NameUpdate up : sorted) up.databases(db);
  }
}
