package org.basex.query.util;

import java.util.function.*;

import org.basex.query.*;
import org.basex.query.iter.*;
import org.basex.query.util.collation.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Utility class for comparing XQuery values.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DeepEqual {
  /** Default options. */
  private static final DeepEqualOptions DEFAULTS = new DeepEqualOptions().seal();

  /** Input info (can be {@code null}). */
  public final InputInfo info;
  /** Query context (can be {@code null}). */
  public final QueryContext qc;
  /** Collation (can be {@code null}). */
  public final Collation coll;
  /** Options. */
  public final DeepEqualOptions options;
  /** Unicode normalization form for strings (can be {@code null}). */
  private final NormalizationForm normalization;
  /** Whitespace normalization for strings. */
  private final boolean whitespace;
  /** Compare type annotations of atomic items. */
  private final boolean typeAnnotations;

  /** Comparison function (can be {@code null}; requires {@link #qc} to be assigned). */
  public FItem itemsEqual;
  /** Description of the first difference that was found (diagnostics, can be {@code null}). */
  private String difference;

  /**
   * Constructor.
   */
  public DeepEqual() {
    this(null);
  }

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   */
  public DeepEqual(final InputInfo info) {
    this(info, null, null);
  }

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param coll collation (can be {@code null})
   * @param qc query context (to interrupt process, can be {@code null})
   */
  public DeepEqual(final InputInfo info, final Collation coll, final QueryContext qc) {
    this(info, coll, qc, null);
  }

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param coll collation (can be {@code null})
   * @param qc query context (can be {@code null})
   * @param options options (can be {@code null})
   */
  public DeepEqual(final InputInfo info, final Collation coll, final QueryContext qc,
      final DeepEqualOptions options) {
    this.info = info;
    this.coll = coll;
    this.qc = qc;
    this.options = options != null ? options : DEFAULTS;
    normalization = this.options.get(DeepEqualOptions.NORMALIZATION_FORM);
    whitespace = this.options.get(DeepEqualOptions.WHITESPACE) ==
        DeepEqualOptions.Whitespace.NORMALIZE;
    typeAnnotations = this.options.get(DeepEqualOptions.TYPE_ANNOTATIONS);
  }

  /**
   * Checks values for deep equality.
   * @param value1 first value
   * @param value2 second value
   * @return result of check
   * @throws QueryException query exception
   */
  public boolean equal(final Value value1, final Value value2) throws QueryException {
    if(value1 == value2) return true;
    final long size1 = value1.size(), size2 = value2.size();
    if(size1 != size2) return different(size1, size2);
    if(size1 != 1) return equal(value1.iter(), value2.iter());
    final Item item1 = (Item) value1, item2 = (Item) value2;
    return equal(item1, item2) || different(item1, item2);
  }

  /**
   * Checks iterated values for deep equality.
   * @param iter1 first iterator
   * @param iter2 second iterator
   * @return result of check
   * @throws QueryException query exception
   */
  public boolean equal(final Iter iter1, final Iter iter2) throws QueryException {
    // identical values or ranges
    final Value value1 = iter1.eagerValue(), value2 = iter2.eagerValue();
    if(itemsEqual == null && value1 != null && (value1 == value2 || value1 instanceof RangeSeq &&
        value2 instanceof RangeSeq && value1.equals(value2))) return true;

    if(options.get(DeepEqualOptions.ORDERED)) {
      final long size1 = iter1.size(), size2 = iter2.size();
      if(size1 != -1 && size2 != -1 && size1 != size2) return different(size1, size2);
      while(true) {
        if(qc != null) qc.checkStop();
        final Item item1 = iter1.next(), item2 = iter2.next();
        if(item1 == null || item2 == null) return item1 == item2 ||
          different(item1 != null ? item1 : item2, null);
        if(!equal(item1, item2)) return different(item1, item2);
      }
    }

    // unordered comparison: unmatched items of the second input, grouped by hash values
    final IntObjectMap<ItemList> hashed = new IntObjectMap<>();
    int unmatched = 0;
    OUTER: for(Item item1; (item1 = iter1.next()) != null;) {
      if(qc != null) qc.checkStop();
      final ItemList items2 = unmatched == 0 ? null : hashed.get(hash(item1));
      if(items2 != null) {
        for(int i = items2.size(); --i >= 0;) {
          if(equal(item1, items2.get(i))) {
            items2.remove(i);
            unmatched--;
            continue OUTER;
          }
        }
      }
      for(Item item2; (item2 = iter2.next()) != null;) {
        if(qc != null) qc.checkStop();
        if(equal(item1, item2)) continue OUTER;
        hashed.computeIfAbsent(hash(item2), ItemList::new).add(item2);
        unmatched++;
      }
      return different(item1, null);
    }
    final Item item2 = iter2.next();
    if(item2 != null) return different(item2, null);
    for(final ItemList items2 : hashed.values()) {
      if(!items2.isEmpty()) return different(items2.get(0), null);
    }
    return true;
  }

  /**
   * Returns a hash value of an item that is consistent with deep equality and the current options.
   * @param item item
   * @return hash value, or {@code 0} if the item cannot be hashed
   * @throws QueryException query exception
   */
  private int hash(final Item item) throws QueryException {
    if(itemsEqual != null || coll != null || normalization != null) return 0;

    int h = 0;
    if(item instanceof final XNode node) {
      // child order may be irrelevant
      if(!options.get(DeepEqualOptions.UNORDERED_ELEMENTS).isEmpty()) return 0;
      for(final GNode attr : node.attributeIter()) h += hash(attr);
      final QNm name = node.qname();
      if(name != null) h = h * 31 + name.hashCode();
    } else if(!whitespace || !item.type.isStringOrUntyped()) {
      return hash(item, qc);
    }
    // whitespace may be irrelevant
    for(final byte b : item.string(info)) {
      if(!Token.ws(b)) h = h * 31 + b;
    }
    return h;
  }

  /**
   * Returns a hash value of an item that is consistent with deep equality with default options.
   * @param item item
   * @param implicit implicit timezone in minutes
   * @return hash value
   */
  public static int hash(final Item item, final int implicit) {
    // non-atomic items (nodes, functions) are not hashed
    return item instanceof AStr || item instanceof ANum || item instanceof Atm ||
      item instanceof Bln || item instanceof Bin || item instanceof Dur || item instanceof QNm ?
      item.hashCode() : item instanceof final ADate date ? date.hash(implicit) : 0;
  }

  /**
   * Returns a hash value of an item that is consistent with deep equality with default options.
   * @param item item
   * @param qc query context (can be {@code null})
   * @return hash value
   * @throws QueryException query exception
   */
  public static int hash(final Item item, final QueryContext qc) throws QueryException {
    return item instanceof final ADate date ? date.hash(date.implicitOffset(qc)) : hash(item, 0);
  }

  /**
   * Checks items for deep equality.
   * @param item1 first item
   * @param item2 second item
   * @return result of check
   * @throws QueryException query exception
   */
  public boolean equal(final Item item1, final Item item2) throws QueryException {
    final Bln eq = itemsEqual(item1, item2);
    if(eq != null) return eq.bool(info);
    if(item1 == item2) return true;
    if(item1 instanceof XNode != item2 instanceof XNode) return false;
    if(typeAnnotations && item1.type instanceof BasicType && item1.type != item2.type) return false;
    return item1.deepEqual(item2, this);
  }

  /**
   * Checks strings for deep equality.
   * @param string1 first string
   * @param string2 second string
   * @return result of check
   */
  public boolean equal(final byte[] string1, final byte[] string2) {
    byte[] s1 = string1, s2 = string2;
    if(normalization != null) {
      s1 = normalization.normalize(s1);
      s2 = normalization.normalize(s2);
    }
    if(whitespace) {
      s1 = Token.normalize(s1);
      s2 = Token.normalize(s2);
    }
    return coll != null ? coll.compare(s1, s2) == 0 : Token.eq(s1, s2);
  }

  /**
   * Remembers the first items that were found to be different. As nested comparisons record
   * their result first, the most specific difference is retained.
   * @param item1 first item
   * @param item2 second item (can be {@code null} if no counterpart exists)
   * @return {@code false}
   */
  public boolean different(final Item item1, final Item item2) {
    return different(() -> item2 == null ? "No counterpart: " + item1.toErrorString() :
      "Items differ: " + item1.toErrorString() + " vs. " + item2.toErrorString());
  }

  /**
   * Remembers differing sequence lengths.
   * @param size1 length of the first sequence
   * @param size2 length of the second sequence
   * @return {@code false}
   */
  public boolean different(final long size1, final long size2) {
    return different(() -> "Different number of items: " + size1 + ", " + size2);
  }

  /**
   * Remembers the first difference that was found.
   * @param message description of the difference
   * @return {@code false}
   */
  private boolean different(final Supplier<String> message) {
    if(difference == null && options.get(DeepEqualOptions.DEBUG)) difference = message.get();
    return false;
  }

  /**
   * Outputs diagnostics on the items that were found to be different.
   * Called if the 'debug' option is enabled and if the comparison was not successful.
   */
  public void debug() {
    if(difference != null && qc != null) qc.trace(null, () -> difference);
  }

  /**
   * Checks items for deep equality.
   * @param item1 first item
   * @param item2 second item
   * @return result of check, or {@code null} if the default comparison must be applied
   * @throws QueryException query exception
   */
  public Bln itemsEqual(final Item item1, final Item item2) throws QueryException {
    if(itemsEqual != null) {
      final Value value = itemsEqual.invoke(qc, info, item1, item2);
      final Value test = Types.BOOLEAN_ZO.coerce(value, qc, info);
      if(test != Empty.VALUE) return (Bln) test;
    }
    return null;
  }
}
