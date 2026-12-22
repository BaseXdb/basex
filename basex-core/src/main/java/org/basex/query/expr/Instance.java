package org.basex.query.expr;

import static org.basex.query.QueryText.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.path.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Instance test.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Instance extends Single {
  /** Sequence type to check for. */
  public final SeqType seqType;
  /** Check: 1: only check occurrence indicator, 2: only check item type. */
  private int check;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param expr expression
   * @param seqType sequence type to check for
   */
  public Instance(final InputInfo info, final Expr expr, final SeqType seqType) {
    super(info, expr, Types.BOOLEAN_O);
    this.seqType = seqType;
  }

  @Override
  public Expr optimize(final CompileContext cc) {
    // check value
    if(expr instanceof Value) return cc.preEval(this);

    // check static type
    final SeqType et = expr.seqType();
    if(!expr.has(Flag.NDT)) {
      // (1, 2)[. = 1] instance of xs:numeric*
      if(et.instanceOf(seqType)) return cc.replaceWith(this, Bln.TRUE);
      // (1, 2)[. = 1] instance of xs:string
      if(et.intersect(seqType) == null) return cc.replaceWith(this, Bln.FALSE);
    }

    // 1: only check occurrence indicator, 2: only check item type
    check = et.with(seqType.occ).instanceOf(seqType) ? 1 : et.occ.instanceOf(seqType.occ) ? 2 : 0;
    return this;
  }

  @Override
  public Bln value(final QueryContext qc) throws QueryException {
    return Bln.get(ebv(qc));
  }

  @Override
  protected boolean ebv(final QueryContext qc) throws QueryException {
    // check instance of value
    final Value input = expr.eagerValue(qc);
    if(input != null) return seqType.instance(input);

    final Iter iter = expr.iter(qc);
    final Value value = iter.eagerValue();
    if(value != null) return seqType.instance(value);

    // only check item type
    if(check == 2) {
      for(Item item; (item = qc.next(iter)) != null;) {
        if(!seqType.instance(item)) return false;
      }
      return true;
    }

    // only check occurrence indicator
    final long max = seqType.occ.max;
    if(check == 1) return iter.next() == null ? !seqType.oneOrMore() :
      max > 1 || max > 0 && iter.next() == null;

    // check both occurrence indicator and type
    long c = 0;
    for(Item item; (item = qc.next(iter)) != null;) {
      if(++c > max || !seqType.instance(item)) return false;
    }
    return c != 0 || !seqType.oneOrMore();
  }

  @Override
  public Expr simplifyFor(final Simplify mode, final CompileContext cc) throws QueryException {
    final Expr ex = mode.conditional() ? optPred(cc) : this;
    return cc.simplify(this, ex, mode);
  }

  /**
   * Optimizes this expression as predicate.
   * @param cc compilation context
   * @return resulting expression
   * @throws QueryException query exception
   */
  private Expr optPred(final CompileContext cc) throws QueryException {
    // a self step cannot express the check if the data model of the input is unknown:
    // (<a/>, jtree({})) [. instance of node()]
    if(expr instanceof ContextValue && expr.seqType().type instanceof final NodeType it &&
        it.kind() != Kind.NODE && seqType.type instanceof final NodeType nt) {
      // E[. instance of element(a)] → E[self::a]
      // tests of types are shared: steps may assign references to databases
      final Test test = nt.test != null ? nt.test.copy() : NodeTest.get(nt.kind());
      final Expr step = Step.self(cc, null, info, test);
      return step != Empty.VALUE ? Path.get(cc, info, null, step) : Bln.FALSE;
    }
    return this;
  }

  @Override
  public Instance copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    final Instance ex = copyType(new Instance(info, expr.copy(cc, vm), seqType));
    ex.check = check;
    return ex;
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final Instance inst && seqType.eq(inst.seqType) &&
        super.equals(obj);
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this, OF, seqType), expr);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.open().token(expr).token(INSTANCE).token(OF).token(seqType).close();
  }
}
