package org.basex.query.func.map;

import static org.basex.query.QueryError.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.iter.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.map.XQMap.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.options.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class MapMerge extends MapFn {
  /** Duplicate handling. */
  public enum Duplicates {
    /** Reject.    */ REJECT,
    /** Use first. */ USE_FIRST,
    /** Use last.  */ USE_LAST,
    /** Use any.   */ USE_ANY,
    /** Combine.   */ COMBINE;

    @Override
    public String toString() {
      return Enums.string(this);
    }
  }

  /** Enumeration of the supported duplicate handlers. */
  private static final EnumType DUPLICATES_ENUM = EnumType.get(Duplicates.values());

  /** Merge options. */
  public static final class MergeOptions extends Options {
    /** Required type: enumeration value, or merge function (arity is checked by the caller). */
    private static final SeqType DUPLICATES_TYPE =
        ChoiceItemType.get(DUPLICATES_ENUM, Types.FUNCTION).seqType(Occ.ZERO_OR_ONE);

    /** Duplicates handling. */
    public static final ValueOption DUPLICATES = new ValueOption("duplicates", DUPLICATES_TYPE);
  }

  /** Cached value merger instance (can be {@code null}). */
  MapDuplicates md;

  @Override
  public XQMap value(final QueryContext qc) throws QueryException {
    final MapDuplicates dups = duplicates(qc, Duplicates.USE_FIRST);

    // E ! map:entry(K, V): add entries without creating single maps
    if(arg(0) instanceof final DualMap map && map.exprs[1] instanceof final MapEntry entry) {
      final MapBuilder mb = new MapBuilder(map.size());
      final Iter iter = map.exprs[0].iter(qc);
      final QueryFocus qf = qc.focus;
      final Value qv = qf.value;
      for(Item item; (item = qc.next(iter)) != null;) {
        qf.value = item;
        try {
          final Item key = toAtomItem(entry.arg(0), qc);
          final Value old = mb.get(key), value = entry.arg(1).value(qc);
          final Value merged = dups.merge(key, old, value, qc);
          if(merged != null) mb.put(key, merged);
        } finally {
          qf.value = qv;
        }
      }
      return mb.map(this);
    }

    // map:for-each(E, fn($k, $v) { map:entry($k, V) }): retrieve single map with new values
    final Iter maps = arg(0) instanceof final MapForEach each && !each.seqType().mayBeJNode() ?
      each.iter(true, qc) : arg(0).unwrappedIter(qc);
    // empty input: return empty map
    final Item first = qc.next(maps);
    if(first == null) return XQMap.empty();

    XQMap mp = toMap(first, arg(0));
    MapBuilder mb = null;
    final long size = mp.structSize();
    long added = 0;
    for(Item current = qc.next(maps), next; current != null; current = next) {
      next = qc.next(maps);
      final XQMap map = toMap(current, arg(0));
      added += map.structSize();
      // use builder if many entries or several maps are added (small updates preserve the shape)
      if(mb == null && (next != null && size <= 64 ||
          added > Math.max(size, ShapeType.MAX_GENERATED_SIZE))) {
        mb = new MapBuilder(Math.max(arg(0).size(), size + added));
        mp.forEach(mb::put);
      }
      for(final Entry entry : map.entries()) {
        final Item key = entry.key();
        final Value old = mb != null ? mb.get(key) : mp.getOrNull(key), value = entry.value();
        final Value merged = dups.merge(key, old, value, qc);
        if(merged == null) continue;
        if(mb != null) mb.put(key, merged);
        else mp = mp.put(key, merged);
      }
    }
    return mb != null ? mb.map(this) : mp.unannotated();
  }

  @Override
  protected Expr opt(final CompileContext cc) throws QueryException {
    prepareMerge(Duplicates.USE_FIRST, cc);

    if(arg(0).seqType().type instanceof MapType) {
      // map:merge(({}, $map, {})) → map:merge($map)
      if(arg(0) instanceof List &&
          Checks.any(arg(0).args(), arg -> arg == XQMap.empty())) {
        final ExprList list = new ExprList();
        for(final Expr arg : arg(0).args()) {
          if(arg != XQMap.empty()) list.add(arg);
        }
        arg(0, arg -> List.get(cc, info, list.finish()));
      }
      // return simple arguments: map:merge({ 1: 2 }) → { 1: 2 }
      final SeqType st = arg(0).seqType();
      if(st.one()) {
        if(noRecords(arg(0))) return arg(0);
        // exact (simple) shapes are kept
        final ShapeType sh = arg(0).exactShape();
        if(sh != null) {
          exprType.assign(cc.qc.shared.shape(sh));
          return this;
        }
      }
      final MapType mt = (MapType) st.type;
      assignType(mt.keyType(), mt.valueType(), cc);
    }
    return this;
  }

  /**
   * Optimizes merge operations.
   * @param dflt default duplicate operation
   * @param cc compilation context
   * @throws QueryException query exception
   */
  final void prepareMerge(final Duplicates dflt, final CompileContext cc) throws QueryException {
    // reuse fixed mergers; refinement fixpoint must start from the supplied function
    if(staticOptions() != null && (md == null || md instanceof Invoke)) {
      md = merger(cc.qc, dflt);
    }
  }

  /**
   * Returns the static or a new merger for duplicate values.
   * @param qc query context
   * @param dflt default duplicate operation
   * @return merger
   * @throws QueryException query exception
   */
  final MapDuplicates duplicates(final QueryContext qc, final Duplicates dflt)
      throws QueryException {
    return md != null ? md : merger(qc, dflt);
  }

  /**
   * Creates a merger for duplicate values.
   * @param qc query context
   * @param dflt default duplicate operation
   * @return merger
   * @throws QueryException query exception
   */
  private MapDuplicates merger(final QueryContext qc, final Duplicates dflt) throws QueryException {
    // function
    final MergeOptions options = toOptions(qc);
    final Value duplicates = options.get(MergeOptions.DUPLICATES);
    if(duplicates instanceof FItem) return new Invoke(toFunction(duplicates, 2, qc));
    // fixed option
    final String string = duplicates.isEmpty() ? dflt.toString() : toString(duplicates, qc);
    final Duplicates value = Enums.get(Duplicates.class, string);
    if(value == null) throw typeError(duplicates, DUPLICATES_ENUM, info);

    return switch(value) {
      case REJECT -> new Reject();
      case COMBINE -> new Combine();
      case USE_FIRST -> new UseFirst();
      default -> new UseLast();
    };
  }

  /**
   * Refines the merger and assigns a map type for this expression.
   * @param kt key type
   * @param vt value type
   * @param cc compilation context
   * @throws QueryException query exception
   */
  final void assignType(final Type kt, final SeqType vt, final CompileContext cc)
      throws QueryException {
    if(md != null) md = md.refine(vt, cc);
    exprType.assign(MapType.get(kt, md != null ? md.type(vt) : Types.ITEM_ZM));
  }

  @Override
  public int hofOffsets() {
    return functionOption(1) ? Integer.MAX_VALUE : 0;
  }

  @Override
  public StandardFunc copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    final MapMerge sf = (MapMerge) super.copy(cc, vm);
    sf.md = md;
    return sf;
  }

  /**
   * Return {@code null} to indicate that insertion can be skipped.
   */
  static final class UseFirst extends MapDuplicates {
    @Override
    Value get(final Item key, final Value old, final Value value, final QueryContext qc) {
      return null;
    }
  }

  /**
   * Return new value.
   */
  static final class UseLast extends MapDuplicates {
    @Override
    Value get(final Item key, final Value old, final Value value, final QueryContext qc) {
      return value;
    }
  }

  /**
   * Concatenate values.
   */
  static final class Combine extends MapDuplicates {
    @Override
    Value get(final Item key, final Value old, final Value value, final QueryContext qc) {
      return old.append(value, qc);
    }

    @Override
    SeqType type(final SeqType st) {
      return st.union(st.occ.add(st.occ));
    }
  }

  /**
   * Reject merge.
   */
  final class Reject extends MapDuplicates {
    @Override
    Value get(final Item key, final Value old, final Value value, final QueryContext qc)
        throws QueryException {
      throw MERGE_DUPLICATE_X.get(info, key);
    }
  }

  /**
   * Invoke function to combine values.
   */
  final class Invoke extends MapDuplicates {
    /** Combiner function. */
    private final FItem function;

    /**
     * Constructor.
     * @param function combiner function
     */
    Invoke(final FItem function) {
      this.function = function;
    }

    @Override
    MapDuplicates refine(final SeqType st, final CompileContext cc) throws QueryException {
      // widen the type of merged values until it is stable
      SeqType mt = st, omt;
      FItem refined;
      do {
        refined = (FItem) function.refineFunc(cc, mt, st);
        omt = mt;
        mt = mt.union(refined.funcType().refinedType);
      } while(!mt.eq(omt));
      return refined == function ? this : new Invoke(refined);
    }

    @Override
    Value get(final Item key, final Value old, final Value value, final QueryContext qc)
        throws QueryException {
      return function.invoke(qc, info, old, value);
    }

    @Override
    SeqType type(final SeqType st) {
      return st.union(function.funcType().refinedType);
    }
  }
}
