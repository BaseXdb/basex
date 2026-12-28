package org.basex.query.expr.constr;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.basex.query.parse.Keyword.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.iter.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Map constructor.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class CMap extends Arr {
  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param expr key and value expression, interleaved
   */
  public CMap(final InputInfo info, final Expr[] expr) {
    super(info, Types.MAP_O, expr);
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    // flatten nested maps: { 1: 2, { 3: 4, 5: 6 }, () } → { 1: 2, 3: 4, 5: 6 }
    int el = exprs.length;
    if(Checks.any(exprs, expr -> expr == Empty.UNDEFINED)) {
      final ExprList list = new ExprList();
      for(int e = 0; e < el; e += 2) {
        final Expr expr = exprs[e];
        if(!(nested(e) && entries(expr, list))) list.add(expr).add(exprs[e + 1]);
      }
      exprs = list.finish();
      el = exprs.length;
    }

    // atomize keys: { <_>A</_>: 1 } → { 'A': 1 }
    for(int e = 0; e < el; e += 2) {
      if(!nested(e)) {
        exprs[e] = exprs[e].simplifyFor(Simplify.DATA, cc);
      }
    }

    // empty map?
    if(el == 0) return XQMap.empty();
    if(el == 2) {
      // { $a: $b } → map:entry($a, $b)
      if(!nested(0)) return cc.replaceWith(this, () -> cc.function(_MAP_ENTRY, info, exprs), false);
      // { $map } → map:merge($map)
      if(exprs[0].seqType().instanceOf(Types.MAP_O)) {
        return cc.replaceWith(this, () -> cc.function(_MAP_MERGE, info, exprs[0]), false);
      }
    }

    // not too large, only strings as keys? replace with record constructor
    boolean record = el / 2 <= ShapeType.MAX_GENERATED_SIZE;
    for(int e = 0; e < el && record; e += 2) {
      if(nested(e) || !(exprs[e] instanceof AStr && exprs[e].seqType().eq(Types.STRING_O))) {
        record = false;
      }
    }
    if(record) {
      final TokenObjectMap<ShapeField> fields = new TokenObjectMap<>(el / 2);
      final ExprList args = new ExprList(el / 2);
      for(int e = 0; e < el; e += 2) {
        final Expr key = exprs[e], value = exprs[e + 1];
        if(fields.put(((AStr) key).string(info), new ShapeField(value.seqType())) != null) {
          throw MAPDUPLKEY_X.get(info, key);
        }
        args.add(value);
      }
      final ShapeType sh = cc.qc.shared.shape(new ShapeType(fields));
      return ShapeConstructor.get(info, sh, args.finish()).optimize(cc);
    }

    // determine static types
    Type kt = null;
    SeqType vt = null;
    for(int e = 0; e < el; e += 2) {
      Type ekt = BasicType.ANY_ATOMIC_TYPE;
      SeqType evt = Types.ITEM_ZM;
      if(nested(e)) {
        if(exprs[e].seqType().type instanceof final MapType mt) {
          ekt = mt.keyType().deref();
          evt = mt.valueType();
        }
      } else {
        ekt = exprs[e].seqType().type.atomicOrAny();
        evt = exprs[e + 1].seqType();
      }
      kt = e == 0 ? ekt : kt.union(ekt);
      vt = e == 0 ? evt : vt.union(evt);
    }
    exprType.assign(MapType.get(kt, vt));

    return values(true, cc) ? cc.preEval(this) : this;
  }

  /**
   * Adds the key and value expressions of a map-building expression to the specified list.
   * @param expr expression
   * @param list list of key and value expressions
   * @return {@code true} if the entries of the expression were added
   * @throws QueryException query exception
   */
  public static boolean entries(final Expr expr, final ExprList list) throws QueryException {
    if(expr == Empty.VALUE) {
      // ignore empty values
    } else if(expr instanceof CMap) {
      // { 1: <a/> }
      list.add(expr.args());
    } else if(expr instanceof ShapeConstructor) {
      // { 'a': <a/> }
      final ShapeType sh = (ShapeType) expr.seqType().type;
      final TokenObjectMap<ShapeField> fields = sh.fields();
      final int fs = fields.size();
      for(int f = 1; f <= fs; f++) list.add(Str.get(fields.key(f))).add(expr.arg(f - 1));
    } else if(Function._MAP_ENTRY.is(expr)) {
      // map:entry('a', 'b')
      list.add(expr.arg(0)).add(expr.arg(1));
    } else if(expr instanceof final Value value && value.type instanceof MapType) {
      // { 'a': 'b' }
      for(final Item item : value) {
        ((XQMap) item).forEach((k, v) -> list.add(k).add(v));
      }
    } else {
      return false;
    }
    return true;
  }

  @Override
  public XQMap value(final QueryContext qc) throws QueryException {
    final int el = exprs.length;
    final MapBuilder mb = new MapBuilder(el / 2);
    final QueryBiConsumer<Item, Value> add = (key, value) -> {
      if(mb.contains(key)) throw MAPDUPLKEY_X.get(info, key);
      mb.put(key, value);
    };
    for(int e = 0; e < el; e += 2) {
      if(exprs[e + 1] != Empty.UNDEFINED) {
        add.accept(toAtomItem(exprs[e], qc), exprs[e + 1].value(qc));
      } else {
        final Iter iter = exprs[e].iter(qc);
        for(Item item; (item = qc.next(iter)) != null;) {
          // root JNode: sequence of maps; other JNodes: single entry
          if(!(item instanceof final JNode jnode)) {
            toMap(item).forEach(add);
          } else if(jnode.isRoot()) {
            for(final Item it : jnode.value) toMap(it).forEach(add);
          } else {
            add.accept(jnode.key, jnode.value);
          }
        }
      }
    }
    return mb.map(this);
  }

  @Override
  public long structSize() {
    // unknown if a key may be invalid (duplicate keys are not considered)
    final int el = exprs.length;
    for(int e = 0; e < el; e += 2) {
      if(nested(e) || exprs[e].atomSize() != 1) return -1;
    }
    return el / 2;
  }

  /**
   * Returns if the specified expression refers to a nested map.
   * @param e offset to key/value pair
   * @return result of check
   */
  private boolean nested(final int e) {
    return exprs[e + 1] == Empty.UNDEFINED;
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new CMap(info, copyAll(cc, vm, exprs)));
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof CMap && super.equals(obj);
  }

  @Override
  public String description() {
    return MAP + " constructor";
  }

  @Override
  public void toString(final QueryString qs) {
    qs.token("{");
    final int el = exprs.length;
    for(int e = 0; e < el; e += 2) {
      if(e != 0) qs.token(',');
      qs.token(exprs[e]);
      if(exprs[e + 1] != Empty.UNDEFINED) qs.token(':').token(exprs[e + 1]);
    }
    qs.token("}");
  }
}
