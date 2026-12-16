package org.basex.util.list;

import static org.basex.util.Token.*;

import java.util.*;

import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Resizable-array implementation for tokens (byte arrays).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class TokenList extends ObjectList<byte[], TokenList> {
  /**
   * Default constructor.
   */
  public TokenList() {
    this(-1);
  }

  /**
   * Constructor with initial capacity.
   * @param capacity array capacity
   */
  public TokenList(final long capacity) {
    super(new byte[Array.initialCapacity(capacity)][]);
  }

  /**
   * Constructor, specifying a resize factor. Smaller values are more memory-saving,
   * while larger will provide better performance.
   * @param factor resize factor
   */
  public TokenList(final double factor) {
    this.factor = (byte) Math.max(10, (byte) (factor * 10));
  }

  /**
   * Constructor, adopting the elements from the specified set.
   * @param set set to be added
   */
  public TokenList(final TokenSet set) {
    this(set.size());
    for(final byte[] e : set) add(e);
  }

  /**
   * Constructor, adding the specified strings as tokens.
   * @param strings strings to be added
   */
  public TokenList(final Collection<String> strings) {
    this(strings.size());
    for(final String string : strings) add(string);
  }

  /**
   * Lightweight constructor, assigning the specified array.
   * @param elements initial array
   */
  public TokenList(final byte[]... elements) {
    super(elements);
    size = elements.length;
  }

  /**
   * Adds a long value.
   * @param element element to be added
   * @return self reference
   */
  public TokenList add(final long element) {
    add(token(element));
    return this;
  }

  /**
   * Adds a string.
   * @param element element to be added
   * @return self reference
   */
  public TokenList add(final String element) {
    add(token(element));
    return this;
  }

  @Override
  public boolean equals(final byte[] element1, final byte[] element2) {
    return eq(element1, element2);
  }

  /**
   * Sorts the elements.
   * @return self reference
   */
  public TokenList sort() {
    return sort(true);
  }

  /**
   * Sorts the elements.
   * @param cs respect case-sensitivity
   * @return self reference
   */
  public TokenList sort(final boolean cs) {
    return sort(cs, true);
  }

  /**
   * Sorts the elements.
   * @param cs respect case-sensitivity
   * @param ascending ascending/descending order
   * @return self reference
   */
  public TokenList sort(final boolean cs, final boolean ascending) {
    return sort(cs ? COMPARATOR : LC_COMPARATOR, ascending);
  }

  @Override
  protected byte[][] newArray(final int s) {
    return new byte[s][];
  }

  @Override
  public boolean equals(final Object obj) {
    return obj == this || obj instanceof final TokenList l &&
        Arrays.equals(list, 0, size, l.list, 0, l.size, Arrays::compare);
  }

  @Override
  public String toString() {
    final TokenBuilder tb = new TokenBuilder().add('[');
    for(final byte[] token : this) {
      if(tb.size() > 1) tb.add(", ");
      tb.add(token);
    }
    return tb.add(']').toString();
  }
}
