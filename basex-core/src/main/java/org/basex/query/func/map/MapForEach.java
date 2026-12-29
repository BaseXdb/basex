package org.basex.query.func.map;

import static org.basex.query.func.Function.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.func.update.*;
import org.basex.query.iter.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public class MapForEach extends MapFn {
  @Override
  public Iter iter(final QueryContext qc) throws QueryException {
    return iter(false, qc);
  }

  /**
   * Returns an iterator over the results of the action.
   * @param merge return a single map if the results are entries with unchanged keys
   * @param qc query context
   * @return iterator
   * @throws QueryException query exception
   */
  final Iter iter(final boolean merge, final QueryContext qc) throws QueryException {
    final XQMap map = toMap(arg(0), qc);
    final FItem action = toFunction(arg(1), 3, this instanceof UpdateMapForEach, qc);

    final FuncItem func = merge && action instanceof final FuncItem fi ?
      fi.entryValue(((MapType) map.type).keyType().seqType()) : null;
    if(func != null) {
      final HofArgs args = new HofArgs(3, func);
      final MapBuilder mb = new MapBuilder(map.structSize());
      map.forEach((key, value) ->
        mb.put(key, invoke(func, args.set(0, key).set(1, value).inc(), qc)));
      return mb.map().iter();
    }

    return new Iter() {
      final long size = action.funcType().refinedType.one() ? map.structSize() : -1;
      final long entries = map.structSize();
      final HofArgs args = new HofArgs(3, action);
      Iter iter = Empty.ITER;
      long e;

      @Override
      public Item next() throws QueryException {
        while(true) {
          final Item item = iter.next();
          if(item != null) return item;
          if(e == entries) return null;
          final Item key = map.keyAt(e);
          iter = invoke(action, args.set(0, key).set(1, map.valueAt(e++)).inc(), qc).iter();
        }
      }

      @Override
      public Item get(final long i) throws QueryException {
        return invoke(action, args.set(0, map.keyAt(i)).set(1, map.valueAt(i)).pos(i + 1), qc).
            item(qc, info);
      }

      @Override
      public long size() {
        return size;
      }
    };
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final XQMap map = toMap(arg(0), qc);
    final FItem action = toFunction(arg(1), 3, this instanceof UpdateMapForEach, qc);

    final HofArgs args = new HofArgs(3, action);
    final ValueBuilder vb = new ValueBuilder(qc);
    map.forEach((key, value) -> vb.add(invoke(action, args.set(0, key).set(1, value).inc(), qc)));
    return vb.value(this);
  }

  @Override
  protected final Expr opt(final CompileContext cc) throws QueryException {
    final Expr map = arg(0);
    // map:for-each({}, $action) → ()
    if(map == XQMap.empty()) return Empty.VALUE;

    final MapType mt = map.seqType().type instanceof final MapType tp ? tp : Types.MAP;
    final SeqType[] types = { mt.keyType().seqType(), mt.valueType(), Types.INTEGER_O };
    arg(1, arg -> arg.refineFunc(cc, types));

    final Expr action = arg(1);
    if(!(this instanceof UpdateMapForEach)) {
      final int arity = arity(action);
      if(action instanceof final FuncItem fi && arity <= 3) {
        // map:for-each(E, fn($k, $v) { () }) → ()
        if(fi.expr == Empty.VALUE) return Empty.VALUE;
        // map:for-each(E, fn($k, $v) { $k }) → map:keys(E)
        // map:for-each(E, fn($k, $v) { $v }) → map:items(E)
        final int param = fi.returnedParam(types);
        if(param == 0 || param == 1)
          return cc.function(param == 0 ? _MAP_KEYS : _MAP_ITEMS, info, map);
      }
      // map:for-each(E, fn($k) { ... }) → for-each(map:keys(E), fn($k) { ... })
      if(arity == 0 || arity == 1)
        return cc.function(FOR_EACH, info, cc.function(_MAP_KEYS, info, map), action);
    }

    final FuncType ft = action.funcType();
    if(ft != null) {
      final SeqType st = ft.refinedType;
      exprType.assign(st.type.seqType(Occ.ZERO_OR_MORE), st.one() ? map.structSize() : -1);
    }
    return this;
  }
}
