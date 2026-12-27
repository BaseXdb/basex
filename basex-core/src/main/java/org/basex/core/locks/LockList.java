package org.basex.core.locks;

import java.util.*;
import java.util.concurrent.*;

import org.basex.io.*;

/**
 * Sorted list with strings that serve as lock keys. As the keys can be names of databases, they are
 * compared like file names. The list can be read by other threads while it is being modified.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class LockList implements Iterable<String> {
  /** Local locks. */
  private final Set<String> list = new ConcurrentSkipListSet<>(IO.COMPARATOR);
  /** Global locking flag. */
  private boolean global;

  /**
   * Adds a local lock if no global lock has been added.
   * @param lock lock to be added
   * @return self reference
   */
  public LockList add(final String lock) {
    if(!global) list.add(lock);
    return this;
  }

  /**
   * Indicates if local locks exist.
   * @return result of check
   */
  public boolean local() {
    return !list.isEmpty();
  }

  /**
   * Sets a global lock. All existing and following local locks will be ignored.
   */
  public void addGlobal() {
    global = true;
    list.clear();
  }

  /**
   * Resets the lock list.
   */
  public void reset() {
    global = false;
    list.clear();
  }

  /**
   * Indicates if a global lock exists.
   * @return result of check
   */
  public boolean global() {
    return global;
  }

  /**
   * Indicates if any lock exists.
   * @return result of check
   */
  public boolean locking() {
    return global() || local();
  }

  /**
   * Adds another lock list. A global lock will be adopted.
   * @param locks lock list
   */
  public void add(final LockList locks) {
    if(!global) {
      if(locks.global) addGlobal();
      else list.addAll(locks.list);
    }
  }

  /**
   * Removes all locks from the specified list.
   * @param locks lock list
   */
  public void remove(final LockList locks) {
    list.removeAll(locks.list);
  }

  /**
   * Checks if the specified lock is found in the list.
   * @param lock lock to be found
   * @return result of check
   */
  public boolean contains(final String lock) {
    return list.contains(lock);
  }

  /**
   * Checks if the specified lock is covered by a local or global lock.
   * @param lock lock to be found
   * @return result of check
   */
  public boolean covers(final String lock) {
    return global || contains(lock);
  }

  /**
   * Finishes the lock list.
   * Locks of type {@link Locking#COLLECTION} and {@link Locking#CONTEXT} will be replaced with the
   * name of the current database, if it exists, or deleted otherwise.
   * @param name name of currently opened database (can be {@code null})
   */
  public void finish(final String name) {
    if(list.removeAll(List.of(Locking.COLLECTION, Locking.CONTEXT)) && name != null) list.add(name);
  }

  @Override
  public Iterator<String> iterator() {
    return list.iterator();
  }

  @Override
  public String toString() {
    return global ? "(global)" : list.isEmpty() ? "(none)" : String.join(",", list);
  }
}
