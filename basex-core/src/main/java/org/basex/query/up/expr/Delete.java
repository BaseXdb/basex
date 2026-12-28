package org.basex.query.up.expr;

import static org.basex.query.QueryError.*;
import static org.basex.query.parse.Keyword.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.iter.*;
import org.basex.query.up.*;
import org.basex.query.up.primitives.node.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Delete expression.
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
public final class Delete extends Update {
  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param trg target expression
   */
  public Delete(final InputInfo info, final Expr trg) {
    super(info, trg);
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Iter iter = arg(0).unwrappedIter(qc);
    for(Item item; (item = qc.next(iter)) != null;) {
      if(!(item instanceof final XNode node)) throw UPTRGDELEMPT_X.get(info, item);
      // nodes without parents and namespace nodes are ignored
      if(node.parent() == null || node.kind() == Kind.NAMESPACE) continue;
      final Updates updates = qc.updates();
      final DBNode dbnode = updates.determineDataRef(node, qc);
      checkWrite(dbnode, qc);
      updates.add(new DeleteNode(dbnode.pre(), dbnode.data(), info), qc);
    }
    return Empty.VALUE;
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new Delete(info, arg(0).copy(cc, vm)));
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof Delete && super.equals(obj);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.open().token(DELETE).token(NODES).token(arg(0)).close();
  }
}
