package org.basex.query.up.primitives.node;

import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.up.*;
import org.basex.query.up.atomic.*;
import org.basex.query.up.primitives.*;
import org.basex.query.value.*;
import org.basex.query.value.node.*;
import org.basex.util.*;

/**
 * Base class for all update primitives that operate on a specific node.
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
public abstract class NodeUpdate extends DataUpdate {
  /** Pre value of target node. */
  public final int pre;

  /**
   * Constructor.
   * @param type update type
   * @param pre target node PRE value
   * @param data target data reference
   * @param info input info (can be {@code null})
   */
  NodeUpdate(final UpdateType type, final int pre, final Data data, final InputInfo info) {
    super(type, data, info);
    this.pre = pre;
  }

  /**
   * Creates a {@link DBNode} instance from the target node information.
   * @return new node instance
   */
  public final DBNode node() {
    return new DBNode(data, pre);
  }

  @Override
  public final Value target() {
    return node();
  }

  /**
   * Prepares this update primitive before execution. This includes e.g. the
   * preparation of insertion sequences.
   * @param memData temporary data instance
   * @param qc query context
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  public void prepare(final MemData memData, final QueryContext qc) throws QueryException { }

  /**
   * Updates the name pool, which is used to find duplicate attributes
   * and namespace conflicts.
   * @param pool name pool
   */
  @SuppressWarnings("unused")
  public void update(final NamePool pool) { }

  /**
   * Indicates if this update adds names to an element.
   * @return result of check
   */
  public boolean addsNames() {
    return false;
  }

  /**
   * Adds the atomic update operations for this update primitive to the given list.
   * @param auc list of atomic updates
   */
  public abstract void addAtomics(AtomicUpdateCache auc);

  /**
   * Substitutes the update primitive if necessary. For instance a 'Replace Value of' primitive
   * called on a target T with T being an element results in a 'Replace Element Content' primitive
   * with target T. As this is ugly to process it is substituted by delete primitives for every
   * child of T and an 'Insert into' primitive if the length of the (optional!) text node is greater
   * zero.
   *
   * When a primitive is substituted it is still added to the list itself to be able to throw
   * exceptions when necessary. I.e. for multiple replaces on the same target node. These update
   * primitives don't produce atomic updates; hence, this will not affect the database.
   *
   * @param tmp temporary mem data
   * @return array that contains the substituting primitives or this update primitive if no
   * substitution is necessary.
   */
  @SuppressWarnings("unused")
  public NodeUpdate[] substitute(final MemData tmp) {
    return new NodeUpdate[] { this };
  }
}
