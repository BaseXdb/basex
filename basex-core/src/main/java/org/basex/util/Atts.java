package org.basex.util;

import static org.basex.util.Token.*;

import java.util.*;

import org.basex.util.list.*;

/**
 * Resizable-array implementation for attributes (name/value pairs).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Atts extends ElementList {
  /** Name/value pairs. */
  private byte[][] list;
  /** DTD types of the attributes (bit flags; can be {@code null}). */
  private byte[] types;

  /**
   * Default constructor.
   */
  public Atts() {
    this(1);
  }

  /**
   * Constructor with initial capacity.
   * @param capacity array capacity
   */
  public Atts(final long capacity) {
    list = new byte[Array.initialCapacity(capacity * 2)][];
  }

  /**
   * Constructor.
   * @param atts object to copy
   */
  public Atts(final Atts atts) {
    list = atts.list.clone();
    if(atts.types != null) types = atts.types.clone();
    size = atts.size;
  }

  @Override
  public int size() {
    return size / 2;
  }

  @Override
  public void size(final int sz) {
    size = sz * 2;
  }

  /**
   * Adds the next name/value pair.
   * @param name name to be added (can be {@code null})
   * @param value value to be added (can be {@code null})
   * @return self reference
   */
  public Atts add(final byte[] name, final byte[] value) {
    byte[][] lst = list;
    final int s = size;
    if(s == lst.length) {
      lst = Arrays.copyOf(lst, Array.newCapacity(s / 2) * 2);
      list = lst;
    }
    lst[s] = name;
    lst[s + 1] = value;
    size = s + 2;
    if(types != null) type(s / 2, 0);
    return this;
  }

  /**
   * Adds the next name/value pair.
   * @param name name to be added (can be {@code null})
   * @param value value to be added (can be {@code null})
   * @param stripNS strip namespaces
   * @return self reference
   */
  public Atts add(final byte[] name, final byte[] value, final boolean stripNS) {
    if(!stripNS) return add(name, value);

    final byte[] local = local(name);
    byte[] an = local;
    int c = 0;
    while(contains(an)) an = concat(local, '_', token(++c));
    return add(an, value);
  }

  /**
   * Adds the name/value pairs whose names are not contained yet.
   * @param atts pairs to be added
   * @return self reference
   */
  public Atts addMissing(final Atts atts) {
    if(atts.size == 0) return this;
    // no pairs yet: copy all pairs at once (the names of the added pairs are unique)
    if(size == 0) {
      list = atts.list.clone();
      types = atts.types != null ? atts.types.clone() : null;
      size = atts.size;
      return this;
    }
    final int as = atts.size();
    for(int a = 0; a < as; a++) {
      final byte[] name = atts.name(a);
      if(!contains(name)) add(name, atts.value(a));
    }
    return this;
  }

  /**
   * Returns the namespace bindings without undeclared prefixes (XML 1.1).
   * @return self reference, or a copy without the undeclarations
   */
  public Atts declared() {
    Atts atts = this;
    for(int a = size() - 1; a >= 0; a--) {
      if(value(a).length == 0 && name(a).length != 0) {
        if(atts == this) atts = new Atts(this);
        atts.remove(a);
      }
    }
    return atts;
  }

  /**
   * Removes the element at the specified position.
   * @param index entry index
   * @return self reference
   */
  public Atts remove(final int index) {
    final byte[][] lst = list;
    final int s = size;
    Array.remove(lst, index * 2, 2, s);
    lst[s - 2] = null;
    lst[s - 1] = null;
    if(types != null && index < types.length) Array.remove(types, index, 1, types.length);
    size = s - 2;
    return this;
  }

  /**
   * Checks if the specified name is found.
   * @param name name to be found
   * @return result of check
   */
  public boolean contains(final byte[] name) {
    return get(name) != -1;
  }

  /**
   * Returns the offset to the specified name.
   * @param name name to be found
   * @return offset, or {@code -1}
   */
  public int get(final byte[] name) {
    final byte[][] lst = list;
    for(int p = 0; p < size; p += 2) {
      if(eq(lst[p], name)) return p / 2;
    }
    return -1;
  }

  /**
   * Returns the name at the specified index position.
   * @param index index
   * @return name
   */
  public byte[] name(final int index) {
    return list[index * 2];
  }

  /**
   * Returns the value at the specified index position.
   * @param index index
   * @return value
   */
  public byte[] value(final int index) {
    return list[index * 2 + 1];
  }

  /**
   * Sets the value at the specified index position.
   * @param index index
   * @param value value
   * @return self reference
   */
  public Atts value(final int index, final byte[] value) {
    list[index * 2 + 1] = value;
    return this;
  }

  /**
   * Returns the DTD type of the attribute at the specified index position.
   * @param index index
   * @return type flags
   */
  public int type(final int index) {
    final byte[] tps = types;
    return tps != null && index < tps.length ? tps[index] : 0;
  }

  /**
   * Sets the DTD type of the attribute at the specified index position.
   * @param index index
   * @param type type flags
   * @return self reference
   */
  public Atts type(final int index, final int type) {
    byte[] tps = types;
    if(tps == null || index >= tps.length) {
      if(type == 0) return this;
      final int n = list.length / 2;
      tps = tps == null ? new byte[n] : Arrays.copyOf(tps, n);
      types = tps;
    }
    tps[index] = (byte) type;
    return this;
  }

  /**
   * Returns the value for the specified name.
   * @param name name to be found
   * @return value, or {@code null}
   */
  public byte[] value(final byte[] name) {
    final int i = get(name);
    return i == -1 ? null : value(i);
  }

  /**
   * Returns the value of the last pair with the specified name.
   * @param name name to be found
   * @return value (can be {@code null})
   */
  public byte[] lastValue(final byte[] name) {
    final byte[][] lst = list;
    for(int p = size - 2; p >= 0; p -= 2) {
      if(eq(lst[p], name)) return lst[p + 1];
    }
    return null;
  }

  /**
   * Optimizes the attribute list.
   * @return self reference
   */
  public Atts optimize() {
    final byte[][] lst = list;
    if(size != lst.length) list = Arrays.copyOf(lst, size);
    return this;
  }

  @Override
  public boolean equals(final Object obj) {
    return obj == this || obj instanceof final Atts atts && equals(atts);
  }

  /**
   * Compares attributes.
   * @param atts attributes to be compared
   * @return result of check
   */
  public boolean equals(final Atts atts) {
    final int s1 = size, s2 = atts.size;
    if(s1 != s2) return false;
    final byte[][] lst1 = list, lst2 = atts.list;

    for(int p1 = 0; p1 < s1; p1 += 2) {
      for(int p2 = 0;; p2 += 2) {
        if(p2 == s1) return false;
        if(eq(lst1[p1], lst2[p2])) {
          if(eq(lst1[p1 + 1], lst2[p2 + 1])) break;
          return false;
        }
      }
    }
    return true;
  }

  @Override
  public String toString() {
    final TokenBuilder tb = new TokenBuilder().add(Util.className(this)).add('[');
    for(int p = 0; p < size; p += 2) {
      if(p > 0) tb.add(", ");
      tb.add(list[p]).add("=\"").add(list[p + 1]).add("\"");
    }
    return tb.add("]").toString();
  }
}
