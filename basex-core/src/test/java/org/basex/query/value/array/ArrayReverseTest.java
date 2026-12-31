package org.basex.query.value.array;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.core.jobs.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.junit.jupiter.api.*;

/**
 * Tests for {@link XQArray#reverse(Job)}.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class ArrayReverseTest extends ArrayTest {
  /** Traverses an array and its reverse from both ends. */
  @Test public void randomTest() {
    final Random rng = new Random(42);
    for(int n = 0; n < 1_000; n++) {
      XQArray array = XQArray.empty();
      for(int i = 0; i < n; i++) array = array.insertMember(rng.nextInt(i + 1), Itr.get(i), job);
      assertEquals(n, array.structSize());
      final XQArray rev = array.reverseArray(job);
      final Iterator<Value> af = array.members().iterator(), rf = rev.members().iterator();
      for(int i = n - 1; i >= 0; i--) {
        assertTrue(af.hasNext());
        assertTrue(rf.hasNext());
        assertEquals(((Itr) af.next()).itr(), ((Itr) rev.valueAt(i)).itr());
        assertEquals(((Itr) array.valueAt(i)).itr(), ((Itr) rf.next()).itr());
      }
      assertFalse(af.hasNext());
      assertFalse(rf.hasNext());
    }
  }
}
