package org.basex.query.value.seq;

import java.util.*;
import java.util.function.*;

import org.basex.core.jobs.*;
import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * Flat item sequence.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ItemSeq extends Seq {
  /** Items. */
  private final Item[] items;

  /**
   * Constructor.
   * @param items items
   * @param size number of items
   * @param type item type
   */
  private ItemSeq(final Item[] items, final int size, final Type type) {
    super(size, type);
    this.items = items;
  }

  @Override
  public Item itemAt(final long index) {
    return items[(int) index];
  }

  @Override
  public boolean materialized(final Predicate<Data> test, final boolean funcs, final InputInfo ii)
      throws QueryException {
    final int sz = (int) size;
    for(int i = 0; i < sz; i++) {
      if(!items[i].materialized(test, funcs, ii)) return false;
    }
    return true;
  }

  @Override
  public Value reverse(final Job job) {
    final int sz = (int) size;
    final Item[] tmp = new Item[sz];
    for(int i = 0; i < sz; i++) tmp[sz - i - 1] = items[i];
    return new ItemSeq(tmp, sz, type);
  }

  @Override
  public Value shrink(final QueryContext qc) throws QueryException {
    for(int i = 0; i < size; i++) items[i] = items[i].shrink(qc);
    refineType();
    // see ValueBuilder#add for types with compact representation
    if(type.oneOf(BasicType.STRING, BasicType.UNTYPED_ATOMIC, BasicType.INTEGER,
        BasicType.DOUBLE, BasicType.BOOLEAN)) return rebuild(qc);
    // discard unused entries of the array, which may have been supplied by a builder
    final int sz = (int) size;
    return items.length == sz ? this :
      new ItemSeq(Arrays.copyOf(items, sz, Item[].class), sz, type);
  }

  // STATIC METHODS ===============================================================================

  /**
   * Creates a typed sequence with the items of the specified values.
   * @param items items
   * @param size size of resulting sequence
   * @param type type (can be {@code null}; only considered if a new sequence is created)
   * @return value
   */
  public static Value get(final Item[] items, final int size, final Type type) {
    return size == 0 ? Empty.VALUE : size == 1 ? items[0] :
      new ItemSeq(items, size, type != null ? type : BasicType.ITEM);
  }
}
