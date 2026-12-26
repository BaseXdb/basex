package org.basex.query.up;

import java.util.*;

import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.up.atomic.*;
import org.basex.query.up.primitives.*;
import org.basex.query.up.primitives.node.*;
import org.basex.query.value.*;
import org.basex.query.value.node.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * <p>Implementation of the W3C XQUERY UPDATE FACILITY 1.0.</p>
 *
 * <p>Holds all update operations and primitives a snapshot contains, checks
 * constraints and finally executes the updates.</p>
 *
 * <p>Fragment updates are treated like database updates. An artificial data
 * instance is created for each fragment. Ultimately the updating process for
 * a fragment is the same as for a database node.</p>
 *
 * <p>The complete updating process is custom-tailored to the
 * sequential table encoding of BaseX. As a general rule, all updates are
 * collected and applied for each database from bottom to top, regarding the
 * PRE values of the corresponding target nodes. Updates on the highest PRE
 * values are applied first.</p>
 *
 * <p>Updates work like the following:</p>
 *
 * <ol>
 * <li> Each call of an updating expression creates a {@link NodeUpdate}.</li>
 * <li> All update primitives for a snapshot/query are collected here.</li>
 * <li> Primitives are kept separately for each database that is addressed. This
 *      way we can operate on PRE values instead of node IDs, skip mapping
 *      overhead and further optimize the process.
 *      {@link DataUpdates}</li>
 * <li> Primitives are further kept separately for each database node - each
 *      individual target PRE value. There's a specific container for this:
 *      {@link NodeUpdates}</li>
 * <li> Transform expressions are executed in an 'isolated' updating environment,
 *      see {@link TransformModifier}. All the other updates are executed by
 *      a {@link DatabaseModifier}.</li>
 * <li> After the query has been parsed and all update primitives have been added
 *      to the list, constraints, which cannot be taken care of on the fly, are
 *      checked. If no problems occur, updates are TO BE carried out.</li>
 * <li> Before applying the updates the {@link NodeUpdateComparator} helps to order
 *      {@link NodeUpdate} for execution. Each primitive then creates a sequence of
 *      {@link BasicUpdate} which are passed to the {@link Data} layer via an
 *      {@link AtomicUpdateCache}. This list takes care of optimization and also text node
 *      merging.</li>
 * </ol>
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
public final class Updates {
  /** Current context modifier. */
  private ContextModifier mod;

  /** Mapping between fragment IDs and the temporary data instances
   * to apply updates on the corresponding fragments. */
  private final IntObjectMap<MemData> fragmentIDs = new IntObjectMap<>();
  /** Temporary database instances that are dropped when the updates are finished. */
  private final List<DataClip> clips = new ArrayList<>();

  /**
   * Constructor.
   * @param transform transform flag
   */
  public Updates(final boolean transform) {
    mod = transform ? new TransformModifier() : new DatabaseModifier(null);
  }

  /**
   * Adds a data reference to list which keeps track of the nodes copied
   * within a transform expression.
   * @param data reference
   */
  public void addData(final Data data) {
    mod.addData(data);
  }

  /**
   * Adds an update primitive to the current context modifier.
   * @param up update primitive
   * @param qc query context
   * @throws QueryException query exception
   */
  public void add(final Update up, final QueryContext qc) throws QueryException {
    mod.add(up, qc);
  }

  /**
   * Starts a nested pending update list.
   */
  public synchronized void nest() {
    mod = mod.nest();
  }

  /**
   * Checks if the current pending update list creates conflicting namespace bindings.
   * @throws QueryException query exception
   */
  public synchronized void checkNamespaces() throws QueryException {
    mod.checkNamespaces();
  }

  /**
   * Finishes a nested pending update list.
   * @param adopt whether to adopt the nested updates
   * @throws QueryException query exception
   */
  public synchronized void unnest(final boolean adopt) throws QueryException {
    final ContextModifier nested = mod;
    mod = nested.outer;
    if(adopt) mod.add(nested);
  }

  /**
   * Adds output.
   * @param value value to be added
   * @param info input info (can be {@code null})
   * @param qc query context
   */
  public synchronized void addOutput(final Value value, final InputInfo info,
      final QueryContext qc) {
    mod.addOutput(value, info, qc);
  }

  /**
   * Returns the value to be output.
   * @param reset reset cache
   * @param qc query context
   * @return value
   */
  public synchronized Value output(final boolean reset, final QueryContext qc) {
    final ValueBuilder vb = new ValueBuilder(qc);
    mod.output(vb, reset);
    return vb.value();
  }

  /**
   * Determines the data reference and PRE value for an update primitive
   * which has a fragment as a target node. If an ancestor of the given target
   * node has already been added to the pending update list, the corresponding
   * data reference and the PRE value of the given target node within this
   * database table are calculated. Otherwise, a new data instance is created.
   * This function is called during query evaluation.
   *
   * @param target target fragment
   * @param qc query context
   * @return database node created from input fragment
   * @throws QueryException query exception
   */
  public DBNode determineDataRef(final XNode target, final QueryContext qc) throws QueryException {
    if(target instanceof final DBNode node) return node;

    // determine highest ancestor node
    final XNode root = target.root();

    // see if this ancestor has already been added to the pending update list
    // if data instance does not exist, create mapping between fragment ID and data reference
    MemData data;
    synchronized(fragmentIDs) {
      data = fragmentIDs.get(root.id);
      if(data == null) {
        data = (MemData) root.copy(qc).data();
        fragmentIDs.put(root.id, data);
      }
    }

    // determine the PRE value of the target node within its database
    final int pre = preSteps(root, target.id);
    return new DBNode(data, pre);
  }

  /**
   * Prepares update operations. Called after query evaluation.
   * @param qc query context
   * @return updated data references
   * @throws QueryException query exception
   */
  public HashSet<Data> prepare(final QueryContext qc) throws QueryException {
    final HashSet<Data> datas = new HashSet<>();
    mod.prepare(datas, qc);
    return datas;
  }

  /**
   * Executes all updates. Called after query evaluation.
   * @param qc query context
   * @throws QueryException query exception
   */
  public void apply(final QueryContext qc) throws QueryException {
    mod.apply(qc);
  }

  /**
   * Registers a temporary database instance that is dropped when the updates are finished.
   * @param clip data clip
   */
  public synchronized void register(final DataClip clip) {
    clips.add(clip);
  }

  /**
   * Drops the registered temporary database instances.
   */
  public synchronized void discard() {
    for(final DataClip clip : clips) clip.finish();
    clips.clear();
  }

  /**
   * Returns the names of all databases that will be updated. Called after query evaluation.
   * @return databases
   */
  public StringList databases() {
    final StringList sl = new StringList(1);
    mod.databases(sl);
    return sl;
  }

  /**
   * Returns the update primitives of the pending update list. Called during query evaluation.
   * @return update primitives
   */
  public synchronized List<Update> pending() {
    final List<Update> list = new ArrayList<>();
    mod.pending(list);
    return list;
  }

  /**
   * Indicates if the pending update list is empty.
   * @return result of check
   */
  public boolean isEmpty() {
    return mod.isEmpty();
  }

  /**
   * Number of updates on the pending update list.
   * @return #updates
   */
  public int size() {
    return mod.size();
  }

  /**
   * Recursively determines the PRE value for a given fragment node within the corresponding data
   * reference.
   * @param node current node
   * @param trgID ID of fragment for which we calculate the PRE value
   * @return PRE value
   */
  private static int preSteps(final XNode node, final int trgID) {
    if(node.id == trgID) return 0;

    int s = 1;
    for(final GNode nd : node.attributeIter()) {
      final int st = preSteps((XNode) nd, trgID);
      if(st == 0) return s;
      s += st;
    }
    for(final GNode nd : node.childIter()) {
      // n.id <= trgID: rewritten to catch ID overflow
      final XNode xnode = (XNode) nd;
      if(trgID - xnode.id < 0) break;
      s += preSteps(xnode, trgID);
    }
    return s;
  }
}
