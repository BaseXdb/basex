package org.basex.query.up.expr;

import static org.basex.query.QueryError.*;
import static org.basex.query.parse.Keyword.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.iter.*;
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
 * Replace expression.
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
public final class Replace extends Update {
  /** 'Value of' flag. */
  private final boolean value;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param trg target expression
   * @param src source expression
   * @param value replace value of
   */
  public Replace(final InputInfo info, final Expr trg, final Expr src, final boolean value) {
    super(info, trg, src);
    this.value = value;
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Iter iter = arg(0).unwrappedIter(qc);
    FBuilder builder = null;
    byte[] text = null;

    for(Item item; (item = qc.next(iter)) != null;) {
      if(!(item instanceof final XNode targ) || targ.kind().oneOf(Kind.DOCUMENT, Kind.NAMESPACE))
        throw UPTRGNODE_X.get(info, item);

      final Updates updates = qc.updates();
      final DBNode dbnode = updates.determineDataRef(targ, qc);
      checkWrite(dbnode, qc);

      final Kind kind = targ.kind();
      if(value) {
        // replace value of node: source is a text constructor
        if(text == null) text = toZeroToken(arg(1), qc);

        // check validity of future comments or PIs
        if(kind == Kind.COMMENT) FComm.parse(text, info);
        if(kind == Kind.PROCESSING_INSTRUCTION) FPI.parse(text, info);

        updates.add(new ReplaceValue(dbnode.pre(), dbnode.data(), info, text), qc);
      } else {
        // replace node
        final XNode parent = targ.parent();
        if(parent == null) throw UPNOPAR_X.get(info, targ);

        if(builder == null) {
          builder = builder(arg(1), kind == Kind.ATTRIBUTE ? UPWRATTR_X : UPWRELM_X, qc);
        }
        final GNodeList list;
        final Atts ns = builder.namespaces;
        if(kind == Kind.ATTRIBUTE) {
          // replace attribute node
          if(builder.children != null) throw UPWRATTR_X.get(info, builder.children.get(0));
          if(ns != null) throw UPWRATTR_X.get(info, new FNSpace(ns.name(0), ns.value(0)));
          list = builder.attributes != null ? checkNS(builder.attributes, parent, qc) :
            new GNodeList();
        } else {
          // replace non-attribute node
          if(builder.attributes != null) throw UPWRELM_X.get(info, targ);
          if(ns != null) throw UPWRELMNS_X.get(info, targ);
          list = builder.children != null ? builder.children : new GNodeList();
        }
        // conforms to specification: insertion sequence may be empty
        updates.add(new ReplaceNode(dbnode.pre(), dbnode.data(), info, list), qc);
      }
    }
    return Empty.VALUE;
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new Replace(info, arg(0).copy(cc, vm), arg(1).copy(cc, vm), value));
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final Replace rplc && value == rplc.value &&
        super.equals(obj);
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this, VALUE, value ? true : null), exprs);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.open().token(REPLACE);
    if(value) qs.token(VALUE).token(OF);
    qs.token(NODE).token(arg(0)).token(WITH).token(arg(1)).close();
  }
}
