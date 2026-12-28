package org.basex.query.up.primitives.db;

import static org.basex.query.QueryError.*;

import java.io.*;
import java.util.*;

import org.basex.data.*;
import org.basex.io.*;
import org.basex.io.out.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.up.primitives.*;
import org.basex.query.value.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Fn:put operation primitive.
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
public final class Put extends DBUpdate {
  /** Target paths. The same node can be stored in multiple locations. */
  private final StringList paths = new StringList(1);
  /** Serializer options. */
  private final ArrayList<SerializerOptions> options = new ArrayList<>();
  /** Node ID of the target node. Target nodes are identified via their ID, as structural
   *  changes (delete/insert) during the snapshot lead to PRE value shifts on disk.
   *  In addition, deleted/replaced nodes will not be serialized by fn:put as the
   *  identity of these nodes is gone - which is easier to track operating on IDs. */
  public final int id;

  /**
   * Constructor.
   * @param pre target node PRE value
   * @param data target data reference
   * @param path target path
   * @param sopts serializer options
   * @param info input info (can be {@code null})
   */
  public Put(final int pre, final Data data, final String path, final SerializerOptions sopts,
      final InputInfo info) {
    super(UpdateType.FNPUT, data, info);
    id = data.id(pre);
    paths.add(path);
    options.add(sopts);
  }

  /**
   * Returns the target paths.
   * @return paths
   */
  public StringList paths() {
    return paths;
  }

  @Override
  public void apply() throws QueryException {
    final int pre = data.pre(id);
    if(pre == -1) return;

    final int pl = paths.size();
    for(int p = 0; p < pl; p++) {
      final IOFile path = new IOFile(paths.get(p));
      final DBNode node = new DBNode(data, pre);
      try(PrintOutput po = new PrintOutput(path)) {
        try(Serializer ser = Serializer.get(po, options.get(p))) {
          ser.serialize(node);
        }
      } catch(final IOException ex) {
        throw UPPUTERR_X.get(info, path).cause(ex);
      }
    }
  }

  @Override
  public void merge(final Update update) {
    final Put put = (Put) update;
    paths.add(put.paths);
    options.addAll(put.options);
  }

  @Override
  public int size() {
    return paths.size();
  }

  @Override
  public Value target() {
    return StrSeq.get(Token.tokens(paths.toArray()));
  }

  @Override
  public String toString() {
    return Util.className(this) + '[' + id + ", " + paths.get(0) + ']';
  }
}
