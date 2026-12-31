package org.basex.query.value.seq;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.*;
import org.basex.core.jobs.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.junit.jupiter.api.*;

/**
 * Tests for generic item sequences.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ItemSeqTest extends SandboxTest {
  /** Equality ignores unused entries of the backing arrays. */
  @Test public void equality() {
    final Item a = Str.get("a"), b = Itr.get(1), c = Str.get("c");
    final Item[] exact = { a, b }, spare = { a, b, null, null }, longer = { a, b, c };
    assertEquals(ItemSeq.get(exact, 2, null), ItemSeq.get(spare, 2, null));
    assertNotEquals(ItemSeq.get(longer, 2, null), ItemSeq.get(longer.clone(), 3, null));
  }

  /** Iterators can be advanced without checking for more items, and checked repeatedly. */
  @Test public void iterator() {
    final Job job = new Job() { };
    Value value = Empty.VALUE;
    for(int size = 0; size < 100; size++) {
      final Iterator<Item> checked = value.iterator(), unchecked = value.iterator();
      for(int i = 0; i < size; i++) {
        assertTrue(checked.hasNext());
        assertTrue(checked.hasNext());
        assertEquals(value.itemAt(i), checked.next());
        assertEquals(value.itemAt(i), unchecked.next());
      }
      assertFalse(checked.hasNext());
      assertThrows(NoSuchElementException.class, unchecked::next);
      value = value.insert(size / 2, size % 2 == 0 ? Itr.get(size) : Str.get("x"), job);
    }
  }
}
