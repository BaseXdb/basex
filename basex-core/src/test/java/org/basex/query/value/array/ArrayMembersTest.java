package org.basex.query.value.array;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.junit.jupiter.api.*;

/**
 * Tests for {@link XQArray#members()} and {@link XQArray#valueAt(long)}.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class ArrayMembersTest extends ArrayTest {
  /** Traverses arrays that are created via random insertions. */
  @Test public void randomTest() {
    for(int n = 0; n < 300; n++) test(n);
    test(20_000);
  }

  /**
   * Creates and traverses an array.
   * @param n number of members
   */
  private void test(final int n) {
    final Random rng = new Random(1337 + n);
    XQArray array = XQArray.empty();
    final ArrayList<Integer> list = new ArrayList<>(n);
    for(int i = 0; i < n; i++) {
      final int insPos = rng.nextInt(i + 1);
      array = array.insertMember(insPos, Itr.get(i), job);
      list.add(insPos, i);
    }

    final Iterator<Value> iter = array.members().iterator();
    for(int i = 0; i < n; i++) {
      assertTrue(iter.hasNext());
      final long exp = list.get(i);
      assertEquals(exp, ((Itr) iter.next()).itr());
      assertEquals(exp, ((Itr) array.valueAt(i)).itr());
    }
    assertFalse(iter.hasNext());
  }
}
