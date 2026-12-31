package org.basex.query.func.fn;

import static org.basex.query.func.Function.*;

import java.util.function.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.func.file.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FnItemsAt extends StandardFunc {
  @Override
  public Iter iter(final QueryContext qc) throws QueryException {
    return single() ? evalItem(qc).iter() : evalIter(qc);
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    return single() ? evalItem(qc) : evalIter(qc).value(qc, this);
  }

  @Override
  public boolean eager() {
    return single();
  }

  /**
   * Checks if at most one position is supplied.
   * @return result of check
   */
  private boolean single() {
    return arg(1).seqType().atomOcc().max <= 1;
  }

  /**
   * Evaluates the function for a single position.
   * @param qc query context
   * @return item or empty value
   * @throws QueryException query exception
   */
  private Item evalItem(final QueryContext qc) throws QueryException {
    final Expr at = arg(1);
    final Item pos = guarded(() -> atomItem(at, qc), Empty.VALUE, qc);
    if(pos.isEmpty()) return Empty.VALUE;
    final long l = Pos.position(toNumber(pos, at)) - 1;
    return l < 0 ? Empty.VALUE : item(arg(0), l, qc, info);
  }

  /**
   * Returns the item at the specified position of the input.
   * @param input input expression
   * @param pos position (starting from 0)
   * @param qc query context
   * @param info input info (can be {@code null})
   * @return item or empty value
   * @throws QueryException query exception
   */
  static Item item(final Expr input, final long pos, final QueryContext qc, final InputInfo info)
      throws QueryException {
    // single item: skip evaluation for positions beyond the first
    if(input.seqType().zeroOrOne()) return pos == 0 ? input.item(qc, info) : Empty.VALUE;

    // direct access, no iterator required
    final Value value = input.eagerValue(qc);
    if(value != null) return pos < value.size() ? value.itemAt(pos) : Empty.VALUE;

    // fast route if the result size is known (pointless for the first item)
    final Iter iter = FnSubsequence.iter(input, pos + 1, qc);
    if(pos > 0) {
      final long size = iter.size();
      if(size >= 0) return pos < size ? iter.get(pos) : Empty.VALUE;
    }

    // iterate until specified item is found
    long p = pos;
    for(Item item; (item = qc.next(iter)) != null;) {
      if(p-- == 0) return item;
    }
    return Empty.VALUE;
  }

  /**
   * Evaluates the function for multiple positions.
   * @param qc query context
   * @return iterator
   * @throws QueryException query exception
   */
  private Iter evalIter(final QueryContext qc) throws QueryException {
    final Expr at = arg(1);
    Value value = arg(0).eagerValue(qc);
    if(value != null && value.isEmpty()) return Empty.ITER;
    final Iter iter = value != null ? at.atomIter(qc, info) :
      guarded(() -> atomValue(at, qc), Empty.VALUE, qc).iter();
    final Value positions = iter.eagerValue();
    // range sequence: return subsequence
    if(positions instanceof final RangeSeq rs) {
      if(rs.max() < 1) return Empty.ITER;
      final Value sub = FnSubsequence.value(value != null ? value : arg(0),
          new SeqRange(Math.max(rs.min(), 1) - 1, rs.max()), qc);
      return (rs.ascending() ? sub : sub.reverse(qc)).iter();
    }
    if(value == null) {
      // only retrieve the input items up to the largest position (the input may be unbounded)
      final long max = guarded(() -> {
        long m = 0;
        for(final Item item : positions) m = Math.max(m, Pos.position(toNumber(item, at)));
        return m;
      }, 0L, qc);
      value = FnSubsequence.prefix(arg(0), max, qc);
      if(value.isEmpty()) return Empty.ITER;
    }
    // hidden option, indicates whether the positions are sorted
    final boolean sorted = toBooleanOrFalse(arg(2), qc);

    final Value input = value;
    return new Iter() {
      final long size = input.size();

      @Override
      public Item next() throws QueryException {
        for(Item item; (item = qc.next(iter)) != null;) {
          final long l = Pos.position(toNumber(item, at)) - 1;
          if(l < size) {
            if(l >= 0) return input.itemAt(l);
          } else if(sorted) {
            break;
          }
        }
        return null;
      }
    };
  }

  @Override
  protected Expr opt(final CompileContext cc) throws QueryException {
    final Expr input = arg(0), at = arg(1);
    final SeqType ist = input.seqType(), ast = at.seqType();
    if(ist.zero()) return input;
    if(ast.zero()) return cc.voidAndReturn(input, Empty.VALUE, info);

    Occ occ = single() ? Occ.ZERO_OR_ONE : Occ.ZERO_OR_MORE;
    if(!ast.mayBeWrapped()) {
      if(at instanceof final Item item) {
        // check for fractional or negative number
        final long l = Pos.position(toNumber(item, at)) - 1;
        // items-at(E, 0) → ()
        if(l < 0) return Empty.VALUE;
        // single expression with static position: items-at($x, 1) → $x, items-at($x, 2) → ()
        if(ist.zeroOrOne()) return l == 0 ? input : Empty.VALUE;

        final long size = input.size();
        if(size != -1) {
          // items-at(E, last) → foot(E)
          if(l + 1 == size) return cc.function(FOOT, info, input);
          // items-at(E, too-large) → ()
          if(l + 1 > size) return Empty.VALUE;
          // items-at(reverse(E), pos) → items-at(E, size - pos)
          if(REVERSE.is(input))
            return cc.function(ITEMS_AT, info, input.arg(0), Itr.get(size - l));
          occ = Occ.EXACTLY_ONE;
        }
        // items-at(E, 1) → head(E)
        if(l == 0) return cc.function(HEAD, info, input);

        // items-at(tail(E), pos) → items-at(E, pos + 1)
        // items-at(subsequence(E, 3, 5), 2) → items-at(E, 4)
        final SeqRange range = new SeqRange(l, l + 1), r = SeqRange.get(input, cc);
        if(r != null) return r.sub(range).function(input.arg(0), info, cc);
        // items-at(replicate(I, count), pos) → I
        if(REPLICATE.is(input)) {
          // static integer will always be greater than 1
          final Expr[] args = input.args();
          if(args[0].size() == 1 && args[1] instanceof Itr) return args[0];
        }
        // items-at(file:read-text-lines(E), pos) → file:read-text-lines(E, pos, 1)
        if(_FILE_READ_TEXT_LINES.is(input))
          return FileReadTextLines.merge(this, l, 1, cc);

        // items-at((I1, I2, I3), 2) → I2
        // items-at((I, E), 2) → head(E)
        // items-at((I, E1, E2), 3) → items-at((E1, E2), 2)
        if(input instanceof final List list) {
          final Expr expr = range.list(list, info, cc);
          if(expr != null) return expr;
        }
      }
    }

    final long diff = countInputDiff(arg(0), arg(1));
    if(diff != Long.MIN_VALUE) {
      // items-at(E, count(E)) → foot(E)
      if(diff == 0) return cc.function(FOOT, info, input);
      // items-at(E, count(E) + 1) → ()
      if(diff > 0) return Empty.VALUE;
    }

    // items-at(E, start to end) → util:range(E, start, end)
    if(at instanceof final RangeSeq rs) {
      Expr expr = cc.function(_UTIL_RANGE, info, input, Itr.get(rs.min()), Itr.get(rs.max()));
      if(!rs.ascending()) expr = cc.function(REVERSE, info, expr);
      return expr;
    }
    // items-at(E, S to E) → util:range(E, S, E)
    if(at instanceof final Range range && range.integers()) {
      return cc.function(_UTIL_RANGE, info, input, range.arg(0), range.arg(1));
    }
    // items-at(E, reverse(P)) → reverse(items-at(E, P))
    if(REVERSE.is(at))
      return cc.function(REVERSE, info, cc.function(ITEMS_AT, info, input, at.arg(0)));

    exprType.assign(ist.with(occ)).data(input);

    // ignore standard limitation for large values to speed up evaluation of result
    return values(false, cc) ? value(cc.qc) : embed(cc, false);
  }

  /**
   * Returns the difference to the input length in an argument that counts the length
   * of an input expression.
   * @param input input expression
   * @param end end expression (can be {@code Empty#UNDEFINED})
   * @return length, or {@code Long#MIN_VALUE} if the value cannot be statically retrieved
   */
  static long countInputDiff(final Expr input, final Expr end) {
    if(end != Empty.UNDEFINED) {
      final Predicate<Expr> countInput = e ->
        COUNT.is(e) && e.arg(0).equals(input) && !e.has(Flag.NDT);
      // function(E, count(E)) → 0
      if(countInput.test(end)) return 0;
      // function(E, count(E) - 1) → -1
      if(end instanceof final Arith arith && countInput.test(end.arg(0)) &&
          end.arg(1) instanceof final Itr itr) {
        final Calc calc = arith.calc;
        final long sum = itr.itr();
        if(calc == Calc.ADD) return sum;
        if(calc == Calc.SUBTRACT) return -sum;
      }
    }
    return Long.MIN_VALUE;
  }
}
