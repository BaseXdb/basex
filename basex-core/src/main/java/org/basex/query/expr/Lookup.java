package org.basex.query.expr;

import static org.basex.query.QueryError.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.gflwor.*;
import org.basex.query.expr.path.*;
import org.basex.query.func.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Lookup expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Lookup extends Arr {
  /** Indicates if the keys can be evaluated once for all input items. */
  private boolean cacheKeys;
  /** Indicates if the input yields at most one item. */
  private boolean single;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param expr context expression and key specifier
   */
  public Lookup(final InputInfo info, final Expr... expr) {
    super(info, Types.ITEM_ZM, expr);
  }

  @Override
  public Expr compile(final CompileContext cc) throws QueryException {
    // the key specifier is guarded by the existence of an input item
    exprs[0] = exprs[0].compile(cc);
    exprs[1] = cc.compileOrError(exprs[1], false);
    return optimize(cc);
  }

  /**
   * Checks if a map of the specified type may be a strict record that lacks the requested key.
   * @param mt map type
   * @param key key expression
   * @return result of check
   * @throws QueryException query exception
   */
  public static boolean mayLackField(final MapType mt, final Expr key) throws QueryException {
    if(!(mt instanceof final ShapeType sh)) return mt.keyType().intersect(BasicType.STRING) != null;
    // any shape may be matched by records: only declared fields are safe
    if(!(key instanceof final Value keys) || keys.size() > sh.fields().size()) return true;
    for(final Item item : keys) {
      if(sh.index(item) == 0) return true;
    }
    return false;
  }

  @Override
  public boolean navigational() {
    final Expr inputs = exprs[0];
    return (inputs instanceof Path || inputs instanceof Lookup) && inputs.navigational();
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    exprs[1] = exprs[1].simplifyFor(Simplify.DATA, cc);

    final Expr inputs = exprs[0], keys = exprs[1];
    cacheKeys = !keys.has(Flag.NDT);
    single = inputs.seqType().zeroOrOne();
    final long is = inputs.size();
    // ()?key → ()
    if(is == 0) return cc.replaceWith(this, inputs);

    // skip rewrites if input may yield items other than maps or arrays
    final Type tp = inputs.seqType().type;
    final boolean map = tp instanceof MapType;
    if(map || tp instanceof ArrayType) {
      // pre-evaluate a lookup with a single input and a single key, or with a map and few keys
      if(is == 1 && inputs instanceof Value &&
          (keys instanceof Item || map && cc.values(true, keys))) return cc.preEval(this);

      final Expr expr = cc.replaceWith(this, () -> opt(tp, cc));
      if(expr != this) return expr;
    }

    // derive type from input; keep it if only undeclared fields are requested (may raise errors)
    final SeqType st = valueType(tp, keys, Types.EMPTY_SEQUENCE_Z);
    if(st == null || st.zero()) return this;
    // key is wildcard, or expressions yield no single item
    final boolean multiple = is != 1 || keys == Str.WILDCARD ||
        keys.seqType().atomOcc() != Occ.EXACTLY_ONE;
    exprType.assign(st.type, multiple ? st.occ.union(Occ.ZERO_OR_MORE) : st.occ);
    return this;
  }

  /**
   * Returns the type of the values that are looked up in an item of the specified type.
   * @param type item type
   * @param keys keys
   * @param missing type of the result for missing keys
   * @return value type (can be {@code null})
   * @throws QueryException query exception
   */
  public static SeqType valueType(final Type type, final Expr keys, final SeqType missing)
      throws QueryException {
    final Type tp = type.deref();
    if(tp instanceof final ChoiceItemType ct) {
      SeqType st = null;
      for(final Type alt : ct.types) {
        // lookups on atomic items raise errors
        if(alt.instanceOf(BasicType.ANY_ATOMIC_TYPE)) continue;
        final SeqType vt = valueType(alt, keys, missing);
        if(vt == null) return null;
        st = st == null ? vt : st.union(vt);
      }
      return st;
    }
    if(tp instanceof final ShapeType sh && !sh.any() && keys instanceof final Value values &&
        values != Str.WILDCARD && values.size() <= sh.fields().size()) {
      // undeclared fields are missing (or raise errors)
      SeqType st = null;
      for(final Item key : values) {
        final int i = sh.index(key);
        final SeqType ft = i == 0 ? missing : sh.fields().value(i).seqType();
        st = st == null ? ft : st.union(ft);
      }
      return st;
    }
    // map lookup may yield no result
    return tp instanceof final MapType mt ? mt.valueType().union(missing) :
      tp instanceof final ArrayType at ? at.memberType() : null;
  }

  /**
   * Rewrites the lookup to another expression.
   * @param type type of the input (map or array type)
   * @param cc compilation context
   * @return optimized or original expression
   * @throws QueryException query exception
   */
  private Expr opt(final Type type, final CompileContext cc) throws QueryException {
    final Expr inputs = exprs[0], keys = exprs[1];
    final long is = inputs.size();
    final long ks = keys.has(Flag.NDT) ? -1 : keys.atomSize();
    // $map?(()) → ()
    if(ks == 0) return keys;

    // keep the lookup if a runtime value could be a strict record that lacks a requested key
    if(keys != Str.WILDCARD && type instanceof final MapType mt && mayLackField(mt, keys)) {
      return this;
    }

    /* REWRITE LOOKUP:
     *  MAP?*     → map:items(MAP)
     *  ARRAY?*   → array:items(ARRAY)
     *  MAP?KEY   → map:get(INPUT, KEY)
     *  ARRAY?KEY → array:get(INPUT, KEY) */
    final boolean map = type instanceof MapType;
    final QueryBiFunction<Expr, Expr, Expr> rewrite = (in, arg) -> keys == Str.WILDCARD ?
      cc.function(map ? Function._MAP_ITEMS : Function._ARRAY_ITEMS, info, in) :
      cc.function(map ? Function._MAP_GET : Function._ARRAY_GET, info, in, arg);

    // single key
    if(ks == 1) {
      // single input:  INPUT?KEY → REWRITE(INPUT, KEY)
      if(is == 1) return rewrite.apply(inputs, keys);
      // focus-dependent key:  INPUTS?KEY → for $item in INPUTS return REWRITE($item, KEY)
      if(keys.has(Flag.CTX)) {
        final FLWORBuilder flwor = new FLWORBuilder(inputs, 1, cc, info);
        return flwor.finish(null, rewrite.apply(flwor.item(), keys));
      }
      // multiple inputs:  INPUTS?KEY → INPUTS ! REWRITE(., KEY)
      return SimpleMap.get(cc, info, inputs,
          cc.get(inputs, true, () -> rewrite.apply(ContextValue.get(cc, info), keys)));
    }

    // multiple deterministic keys, input can be duplicated and is focus-independent
    if(ks != -1 && inputs.duplicable() && !inputs.has(Flag.CTX)) {
      // single input:  INPUT?KEYS → KEYS ! REWRITE(INPUT, .)
      if(is == 1) return SimpleMap.get(cc, info, keys,
          cc.get(keys, true, () -> rewrite.apply(inputs, ContextValue.get(cc, info))));
      // multiple inputs:  INPUT?KEYS → for $item in INPUT return KEYS ! REWRITE($item, .)
      final FLWORBuilder flwor = new FLWORBuilder(inputs, 1, cc, info);
      final Expr next = cc.get(keys, true, () ->
        rewrite.apply(flwor.item(), ContextValue.get(cc, info)));
      final Expr rtrn = SimpleMap.get(cc, info, keys, next);
      return flwor.finish(null, rtrn);
    }
    return this;
  }

  @Override
  public Iter iter(final QueryContext qc) throws QueryException {
    if(single) return value(qc).iter();

    return new Iter() {
      final Iter inputs = exprs[0].iter(qc);
      Iter results = Empty.ITER;
      Value keys;

      @Override
      public Item next() throws QueryException {
        while(true) {
          final Item result = qc.next(results);
          if(result != null) return result;
          final Item input = qc.next(inputs);
          if(input == null) return null;
          if(keys == null || !cacheKeys) keys = exprs[1].atomValue(qc, info);
          results = lookup(input, keys, qc).iter();
        }
      }
    };
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    if(single) {
      final Item input = exprs[0].item(qc, info);
      return input.isEmpty() ? Empty.VALUE : lookup(input, exprs[1].atomValue(qc, info), qc);
    }
    final Iter inputs = exprs[0].iter(qc);
    final ValueBuilder vb = new ValueBuilder(qc);
    Value keys = null;
    for(Item input; (input = qc.next(inputs)) != null;) {
      if(keys == null || !cacheKeys) keys = exprs[1].atomValue(qc, info);
      vb.add(lookup(input, keys, qc));
    }
    return vb.value(this);
  }

  /**
   * Looks up the specified keys in an input item.
   * @param input input item
   * @param keys keys
   * @param qc query context
   * @return resulting value
   * @throws QueryException query exception
   */
  private Value lookup(final Item input, final Value keys, final QueryContext qc)
      throws QueryException {
    if(input instanceof final JNode jnode) {
      final ValueBuilder vb = new ValueBuilder(qc);
      for(final Item item : jnode.value) vb.add(lookup(item, keys, qc));
      return vb.value(this);
    }
    if(!(input instanceof final XQStruct struct)) throw LOOKUP_X.get(info, input);
    if(exprs[1] == Str.WILDCARD) return struct.items(qc);
    final long ks = keys.size();
    if(ks == 0) return Empty.VALUE;
    if(ks == 1) return struct.invoke(qc, info, keys.itemAt(0));

    final ValueBuilder vb = new ValueBuilder(qc);
    for(final Item key : keys) vb.add(struct.invoke(qc, info, key));
    return vb.value(this);
  }

  @Override
  public Lookup copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    final Lookup lookup = copyType(new Lookup(info, copyAll(cc, vm, exprs)));
    lookup.single = single;
    lookup.cacheKeys = cacheKeys;
    return lookup;
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final Lookup lookup &&
      (exprs[1] == Str.WILDCARD) == (lookup.exprs[1] == Str.WILDCARD) && super.equals(obj);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.token(exprs[0]).token('?');

    final Expr keys = exprs[1];
    final byte[] key = keys == Str.WILDCARD ? Str.WILDCARD.string() :
      keys instanceof final Str str && XMLToken.isNCName(str.string()) ? str.string() :
      keys instanceof final Itr itr && itr.itr() >= 0 ? Token.token(itr.itr()) : null;
    if(key != null) qs.value(key);
    else qs.paren(keys);
  }
}
