package org.basex.query.up;

import static org.basex.query.QueryError.*;

import java.util.*;

import org.basex.query.*;
import org.basex.query.up.primitives.*;

/**
 * This class 'caches' all update operations that use a username as reference.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class UserUpdates {
  /** List of update operations. */
  private final List<UserUpdate> userUpdates = new ArrayList<>();

  /**
   * Adds an update to the list.
   * @param up update primitive
   * @throws QueryException query exception
   */
  void add(final UserUpdate up) throws QueryException {
    final boolean alter = up.type == UpdateType.USERALTER;
    final boolean drop = up.type == UpdateType.USERDROP;
    for(final UserUpdate o : userUpdates) {
      if(o.type == up.type) o.merge(up);
      if(drop && o.type == UpdateType.USERALTER || alter && o.type == UpdateType.USERDROP) {
        throw USER_CONFLICT_X.get(o.info(), o.name());
      }
    }
    userUpdates.add(up);
  }

  /**
   * Adds the update primitives of another list.
   * @param updates updates to be added
   * @throws QueryException query exception
   */
  void add(final UserUpdates updates) throws QueryException {
    for(final UserUpdate up : updates.userUpdates) add(up);
  }

  /**
   * Adds all update primitives to the specified list.
   * @param list list
   */
  void pending(final List<Update> list) {
    list.addAll(userUpdates);
  }

  /**
   * Applies all updates.
   */
  void apply() {
    for(final UserUpdate up : userUpdates) up.apply();
  }

  /**
   * Returns the number of performed updates.
   * @return number of updates
   */
  int size() {
    int size = 0;
    for(final UserUpdate up : userUpdates) size += up.size();
    return size;
  }
}
