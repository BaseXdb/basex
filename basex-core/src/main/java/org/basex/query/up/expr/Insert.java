package org.basex.query.up.expr;

import static org.basex.query.QueryError.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.iter.*;
import org.basex.query.parse.*;
import org.basex.query.up.*;
import org.basex.query.up.primitives.node.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Insert expression.
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
public final class Insert extends Update {
  /** Insertion type. */
  public enum Mode {
    /** Into.   */ INTO,
    /** First.  */ FIRST,
    /** Last.   */ LAST,
    /** Before. */ BEFORE,
    /** After.  */ AFTER
  }

  /** Insertion mode. */
  private final Mode mode;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param src source expression
   * @param mode insertion mode
   * @param trg target expression
   */
  public Insert(final InputInfo info, final Expr src, final Mode mode, final Expr trg) {
    super(info, trg, src);
    this.mode = mode;
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Iter iter = arg(0).unwrappedIter(qc);
    final boolean sibling = mode == Mode.BEFORE || mode == Mode.AFTER;
    FBuilder builder = null;

    for(Item item; (item = qc.next(iter)) != null;) {
      if(!(item instanceof final XNode node))
        throw (sibling ? UPTRGTYP2_X : UPTRGTYP_X).get(info, item);

      final XNode parent = node.parent();
      final Kind kind = node.kind();
      if(sibling) {
        if(kind.oneOf(Kind.ATTRIBUTE, Kind.DOCUMENT, Kind.NAMESPACE))
          throw UPTRGTYP2_X.get(info, node);
        if(parent == null) throw UPPAREMPTY_X.get(info, node);
      } else {
        if(!kind.oneOf(Kind.ELEMENT, Kind.DOCUMENT)) throw UPTRGTYP_X.get(info, node);
      }

      if(builder == null) builder = builder(arg(1), UPNOATTRPER_X, qc);
      final Updates updates = qc.updates();

      // no update primitive is created if node list is empty
      GNodeList list = builder.attributes;
      if(list != null) {
        final XNode target = sibling ? parent : node;
        if(target.kind() != Kind.ELEMENT)
          throw (sibling ? UPATTELM_X : UPATTELM2_X).get(info, target);

        final DBNode dbnode = updates.determineDataRef(target, qc);
        checkWrite(dbnode, qc);
        final NodeUpdate up = new InsertAttribute(dbnode.pre(), dbnode.data(), info,
            checkNS(list, target, qc));
        updates.add(up, qc);
      }

      // no update primitive is created if node list is empty
      list = builder.children;
      if(list != null) {
        final DBNode dbnode = updates.determineDataRef(node, qc);
        checkWrite(dbnode, qc);
        final NodeUpdate up = switch(mode) {
          case BEFORE -> new InsertBefore(dbnode.pre(), dbnode.data(), info, list);
          case AFTER -> new InsertAfter(dbnode.pre(), dbnode.data(), info, list);
          case FIRST -> new InsertIntoAsFirst(dbnode.pre(), dbnode.data(), info, list);
          case LAST -> new InsertIntoAsLast(dbnode.pre(), dbnode.data(), info, list);
          default -> new InsertInto(dbnode.pre(), dbnode.data(), info, list);
        };
        updates.add(up, qc);
      }
    }
    return Empty.VALUE;
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new Insert(info, arg(1).copy(cc, vm), mode, arg(0).copy(cc, vm)));
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final Insert ins && mode == ins.mode && super.equals(obj);
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this, QueryText.MODE, Enums.string(mode)), exprs);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.open().token(Keyword.INSERT).token(Keyword.NODES).token(arg(1));
    switch(mode) {
      case BEFORE -> qs.token(Keyword.BEFORE);
      case AFTER -> qs.token(Keyword.AFTER);
      case FIRST -> qs.token(Keyword.AS).token(Keyword.FIRST).token(Keyword.INTO);
      case LAST -> qs.token(Keyword.AS).token(Keyword.LAST).token(Keyword.INTO);
      default -> qs.token(Keyword.INTO);
    }
    qs.token(arg(0)).close();
  }
}
