package org.basex.query.up.primitives;

import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.util.*;

/**
 * Abstract class for update operations.
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
public abstract class Update {
  /** Type of update primitive. */
  public final UpdateType type;
  /** Input info (can be {@code null}). */
  protected final InputInfo info;

  /**
   * Constructor.
   * @param type update primitive
   * @param info input info (can be {@code null})
   */
  protected Update(final UpdateType type, final InputInfo info) {
    this.type = type;
    this.info = info;
  }

  /**
   * Merges two update operations pointing to the same target.
   * @param update operation to merge with
   * @throws QueryException query exception
   */
  public abstract void merge(Update update) throws QueryException;

  /**
   * Returns the number of update operations.
   * @return number of updates
   */
  public abstract int size();

  /**
   * Returns the target of this operation.
   * @return node, file paths, or name of a database or user
   */
  public abstract Value target();

  /**
   * Input info.
   * @return input info (can be {@code null})
   */
  public final InputInfo info() {
    return info;
  }
}
