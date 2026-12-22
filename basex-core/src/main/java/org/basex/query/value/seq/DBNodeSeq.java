package org.basex.query.value.seq;

import static org.basex.query.QueryText.*;
import static org.basex.query.func.Function.*;

import java.util.*;
import java.util.function.*;

import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.*;
import org.basex.query.expr.path.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Sequence, containing at least two nodes in distinct document order (DDO).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class DBNodeSeq extends NativeSeq {
  /** Data reference. */
  protected final Data data;
  /** Pre values reference all documents of the database. */
  protected final boolean all;
  /** Pre values. */
  protected int[] pres;

  /**
   * Constructor.
   * @param pres PRE values
   * @param data data reference
   * @param type node type
   * @param all PRE values reference all documents of the database
   */
  protected DBNodeSeq(final int[] pres, final Data data, final Type type, final boolean all) {
    super(pres.length, type);
    this.pres = pres;
    this.data = data;
    this.all = all;
  }

  @Override
  public final Data data() {
    return data;
  }

  @Override
  public final boolean ddo() {
    return true;
  }

  @Override
  public DBNode itemAt(final long index) {
    return new DBNode(data, pres[(int) index]);
  }

  @Override
  public final Value atomValue(final QueryContext qc, final InputInfo ii) {
    final ValueBuilder vb = new ValueBuilder(qc, size);
    for(int i = 0; i < size; i++) vb.add(itemAt(i).atomValue(qc, ii));
    return vb.value(BasicType.ANY_ATOMIC_TYPE);
  }

  /**
   * Returns the internal PRE value array.
   * @return PRE values
   */
  public final int[] pres() {
    return pres;
  }

  /**
   * Returns the specified PRE value.
   * @param index index of PRE value
   * @return PRE value
   */
  public final int pre(final int index) {
    return pres[index];
  }

  /**
   * Evaluates self and parent steps without predicates on the PRE values.
   * @param steps steps
   * @param expr expression that is evaluated (used for typing)
   * @param qc query context
   * @return resulting nodes, or {@code null} if a test cannot be checked on the table
   */
  public final Value steps(final Step[] steps, final Expr expr, final QueryContext qc) {
    final int sl = steps.length;
    final DBFilter[] filters = new DBFilter[sl];
    for(int s = 0; s < sl; s++) {
      filters[s] = steps[s].test.filter(data);
      if(!filters[s].exact()) return null;
    }

    final int pl = pres.length;
    final IntList list = new IntList(pl);
    NODES: for(int i = 0; i < pl; i++) {
      if((i & 0xFFF) == 0) qc.checkStop();
      int pre = pres[i], kind = data.kind(pre);
      for(int s = 0; s < sl; s++) {
        if(steps[s].axis == Axis.PARENT) {
          pre = data.parent(pre, kind);
          if(pre == -1) continue NODES;
          kind = data.kind(pre);
        }
        if(!filters[s].mayMatch(data, pre, kind)) continue NODES;
      }
      // skip parents shared by consecutive nodes
      if(list.isEmpty() || list.peek() != pre) list.add(pre);
    }
    return get(list.ddo().finish(), data, expr);
  }

  /**
   * Indicates if PRE values reference all documents of the database.
   * @return flag
   */
  public final boolean all() {
    return all;
  }

  @Override
  public Value sort() {
    // nodes are sorted by their atomized values, not by document order
    return null;
  }

  @Override
  public final Expr simplifyFor(final Simplify mode, final CompileContext cc)
      throws QueryException {

    Expr expr = this;
    if(mode.stringifying()) {
      // string-join((<a>A</a>, <b>B</b>)) → string-join(('A', 'B'))
      final TokenList list = new TokenList(size);
      for(final Item item : this) list.add(item.string(null));
      expr = StrSeq.get(list);
    } else if(mode.oneOf(Simplify.DATA, Simplify.NUMBER)) {
      // data((<a>A</a>, <b>B</b>)) → data((xs:untypedAtomic('A'), xs:untypedAtomic('B')))
      expr = atomValue(cc.qc, null);
    }
    return cc.simplify(this, expr, mode);
  }

  @Override
  public final boolean materialized(final Predicate<Data> test, final boolean funcs,
      final InputInfo ii) {
    return test.test(data);
  }

  @Override
  public boolean refineType() {
    if(type.kind() == Kind.XNODE) {
      for(final Item item : this) {
        if(!item.type.eq(type)) return false;
      }
      type = itemAt(0).type;
    }
    return true;
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || (obj instanceof final DBNodeSeq ds ?
      data == ds.data && Arrays.equals(pres, ds.pres) : super.equals(obj));
  }

  @Override
  public final void toXml(final QueryPlan plan) {
    final int max = (int) Math.min(size, 5);
    final ExprList list = new ExprList(max);
    for(int p = 0; p < max; p++) {
      // assign type of sequence: the kind cannot be looked up if the database is already closed
      final DBNode node = new DBNode(data, pres[p], Data.DOC);
      node.type = type;
      list.add(node);
    }
    plan.add(plan.create(this), list.finish());
  }

  @Override
  public final void toString(final QueryString qs) {
    final TokenBuilder tb = new TokenBuilder().add('(');
    for(int p = 0; p < size; p++) {
      if(p > 0) tb.add(SEP);
      tb.add(_DB_GET_PRE.definition().args(qs.error(), data.meta.name, pres[p]).trim());
      if(tb.size() <= 16 || p + 1 == size) continue;
      // chop output to prevent too long error strings
      tb.add(SEP).add(DOTS);
      break;
    }
    qs.token(tb.add(')').finish());
  }

  // STATIC METHODS ===============================================================================

  /**
   * Creates a sequence with the specified values.
   * @param pres PRE values
   * @param data data reference
   * @param type node type (can be {@code null})
   * @param all PRE values reference all documents of the database
   * @return value
   */
  public static Value get(final int[] pres, final Data data, final Type type, final boolean all) {
    if(pres.length == 0) return Empty.VALUE;
    if(pres.length > 1) return new DBNodeSeq(pres, data, type == null ? NodeType.XNODE : type, all);
    // if the node kind is known, it does not need to be looked up in the database
    final int pre = pres[0];
    return type == NodeType.DOCUMENT ? new DBNode(data, pre, Data.DOC) : new DBNode(data, pre);
  }

  /**
   * Creates a sequence with the specified values.
   * @param pres PRE values
   * @param data data reference
   * @param expr expression (can be {@code null})
   * @return value
   */
  public static Value get(final int[] pres, final Data data, final Expr expr) {
    return get(pres, data, NodeType.XNODE.refine(expr), false);
  }

  /**
   * Creates a node sequence with the given data reference and PRE values.
   * @param pres PRE values
   * @param data data reference
   * @param docs all values reference document nodes
   * @param all PRE values reference all documents of the database
   * @return value
   */
  public static Value get(final IntList pres, final Data data, final boolean docs,
      final boolean all) {
    return get(pres.toArray(), data, docs ? NodeType.DOCUMENT : null, all);
  }
}
