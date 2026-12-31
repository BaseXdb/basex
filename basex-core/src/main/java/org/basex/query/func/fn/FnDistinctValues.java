package org.basex.query.func.fn;

import static org.basex.query.func.Function.*;

import java.util.*;

import org.basex.index.stats.*;
import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.*;
import org.basex.query.expr.path.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.util.collation.*;
import org.basex.query.util.hash.*;
import org.basex.query.util.index.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FnDistinctValues extends FnDuplicateValues {
  @Override
  public Iter iter(final QueryContext qc) throws QueryException {
    final Iter values = arg(0).atomIter(qc, info);
    final Collation collation = toCollation(arg(1), qc);
    if(values.eagerValue() instanceof RangeSeq) return values;

    final ItemSet set = ItemSet.get(collation, info);
    return new Iter() {
      @Override
      public Item next() throws QueryException {
        for(Item item; (item = qc.next(values)) != null;) {
          if(set.add(item)) return item;
        }
        return null;
      }
    };
  }

  @Override
  protected void simplifyArgs(final CompileContext cc) throws QueryException {
    super.simplifyArgs(cc);
    // distinct-values(replicate($seq, 2)) → distinct-values($seq)
    if(!defined(1)) arg(0, arg -> arg.simplifyFor(Simplify.DISTINCT, cc));
  }

  @Override
  protected Expr opt(final CompileContext cc) throws QueryException {
    final Expr values = arg(0);
    final SeqType st = values.seqType();
    // distinct-values(()) → ()
    final boolean coll = validCollation(1, cc);
    if(st.zero() && coll) return values;

    // X => sort() => distinct-values() → X => distinct-values() => sort()
    // skip rewriting if sort keys are supplied: equal values may have different keys
    if(SORT.is(values) && !values.has(Flag.NDT) && (values.args().length == 1 ||
        values.arg(2).seqType().zero() &&
        values.arg(0).seqType().type.instanceOf(BasicType.ANY_ATOMIC_TYPE))) {
      final Expr[] sortArgs = values.args().clone();
      sortArgs[0] = cc.function(DISTINCT_VALUES, info, defined(1) ?
        new Expr[] { values.arg(0), arg(1) } : new Expr[] { values.arg(0) });
      return cc.function(SORT, info, sortArgs);
    }
    // distinct-values(distinct-values($data)) → distinct-values($data)
    if(DISTINCT_VALUES.is(values) && arg(1).equals(values.arg(1))) return values;

    // distinct-values(db:get('db')//@lang) → ('de', 'en')
    final Expr opt = optStats(true, cc);
    if(opt != null) return opt;

    final BasicType type = st.type.atomic();
    if(type != null) {
      if(coll) {
        // distinct-values(1 to 10) → 1 to 10
        if(values instanceof Range || values instanceof RangeSeq) return values;
        // distinct-values($string) → $string
        // distinct-values($node) → data($node)
        if(st.atomOcc().max <= 1)
          return type == st.type ? values : cc.function(DATA, info, exprs);
      }
      // assign atomic type of argument; non-empty input yields a non-empty result
      exprType.assign(type, st.atomOcc().union(Occ.ONE_OR_MORE));
    }
    return this;
  }

  @Override
  public Expr simplifyFor(final Simplify mode, final CompileContext cc) throws QueryException {
    // min(distinct-values($values)) → min($values), exists(distinct-values($v)) → exists($v)
    // existence check: items must atomize to single items ([], { 'a': () }/a: empty sequence)
    final boolean drop = mode == Simplify.EXISTENCE && arg(0).seqType().atomizesToOne() ||
        mode.oneOf(Simplify.DISTINCT, Simplify.SET) && !defined(1);
    // count(distinct-values(db:get('db')//(a | b))) → 10
    final Expr opt = drop ? arg(0) : mode == Simplify.COUNT ? optStats(false, cc) : null;
    return cc.simplify(this, opt != null ? opt : this, mode);
  }

  /**
   * Rewrites the function call to a duplicate check.
   * @param op comparison operator
   * @param cc compilation context
   * @return new function or {@code null}
   * @throws QueryException query exception
   */
  public Expr duplicates(final CmpOp op, final CompileContext cc) throws QueryException {
    // count(E) < count(distinct-values(E)) → false()
    if(op == CmpOp.LT) return Bln.FALSE;
    // count(E) >= count(distinct-values(E)) → true()
    if(op == CmpOp.GE) return Bln.TRUE;

    // count(E) = count(distinct-values(E)) → empty(duplicate-values(E))
    final Expr dupl = cc.function(DUPLICATE_VALUES, info, exprs);
    return cc.function(op.oneOf(CmpOp.LE, CmpOp.EQ) ? EMPTY : EXISTS, info, dupl);
  }

  /**
   * Tries to evaluate distinct values based on the database statistics.
   * @param ordered order of values is relevant
   * @param cc compilation context
   * @return sequence of distinct values or {@code null}
   * @throws QueryException query exception
   */
  private Expr optStats(final boolean ordered, final CompileContext cc) throws QueryException {
    final Expr values = arg(0);
    if(!defined(1) && values instanceof final Path path) {
      final ArrayList<Stats> list = PathNodes.stats(path);
      // the order of values on different paths is unknown
      if(list != null && (!ordered || list.size() < 2)) {
        final ValueBuilder vb = new ValueBuilder(cc.qc);
        final ItemSet set = ItemSet.get(defaultCollation(), info);
        for(final Stats stats : list) {
          if(!StatsType.isCategory(stats.type)) return null;
          for(final byte[] value : stats.values) {
            // empty strings are not stored in the order of their occurrence, and have no text nodes
            if(value.length == 0) return null;
            final Atm item = Atm.get(value);
            if(set.add(item)) vb.add(item);
          }
        }
        return vb.value(this);
      }
    }
    return null;
  }
}
