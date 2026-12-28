package org.basex.data;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.junit.jupiter.api.*;

/**
 * ID -> PRE mapping test.
 *
 * @author BaseX Team, BSD License
 * @author Dimitar Popov
 */
public final class IdPreMapBulkTest extends IdPreMapBulkTestBase {
  /** Random number generator. */
  private static final Random RANDOM = new Random();
  /** Maximal number of bulk inserted/deleted records. */
  private static final int BULK = 50;
  /** Number of times to repeat each test. */
  private static final int ITER = 20;

  /** Set-up method. */
  @BeforeEach @Override
  public void setUp() {
    baseid = 200;
    opcount = 100;
    super.setUp();
  }

  /**
   * Bulk insert correctness: insert random number of values at random
   * positions.
   */
  @Test public void bulkInsertCorrectness() {
    for(int k = 0; k < ITER; k++) {
      setUp();
      for(int c, id = baseid + 1, i = 0; i < opcount; i += c) {
        c = RANDOM.nextInt(BULK) + 1;
        insert(RANDOM.nextInt(id), id, c);
        check();
        id += c;
      }
    }
  }

  /** Delete correctness: delete values at random positions. */
  @Test public void bulkDeleteCorrectness() {
    for(int k = 0; k < ITER; k++) {
      setUp();
      for(int id = baseid; id > 0;) {
        final int deleteid = RANDOM.nextInt(id);
        // we don't want to delete more records than already exist:
        final int c = -Math.min(id - deleteid, RANDOM.nextInt(BULK) + 1);
        delete(deleteid, c);
        check();
        id += c;
      }
    }
  }

  /** Delete correctness: delete values at random positions. */
  @Test public void bulkDeleteCorrectness2() {
    for(int k = 0; k < ITER; k++) {
      setUp();
      int n = baseid + 1;
      for(int i = 0; i < opcount; i++) {
        final int c = RANDOM.nextInt(BULK) + 1;
        insert(RANDOM.nextInt(n), n, c);
        check();
        n += c;
      }
      check();

      while(n > 0) {
        final int pre = RANDOM.nextInt(n);
        // we don't want to delete more records than already exist:
        final int c = -Math.min(n - pre, RANDOM.nextInt(BULK) + 1);
        try {
          delete(pre, c);
          check();
        } catch(final ArrayIndexOutOfBoundsException ex) {
          dump();
          throw ex;
        }
        n += c;
      }
    }
  }

  /** Correctness: randomly insert/delete value at random positions. */
  @Test public void bulkInsertDeleteCorrectness() {
    for(int k = 0; k < ITER; k++) {
      setUp();
      for(int i = 0, n = baseid, id = baseid + 1; i < opcount; i++) {
        final int pre = RANDOM.nextInt(n + 1);
        final int c;
        // can't delete if all records have been deleted:
        if(RANDOM.nextBoolean() || n == 0) {
          c = RANDOM.nextInt(BULK) + 1;
          insert(pre, id, c);
          id += c;
        } else {
          c = -Math.min(n - pre, RANDOM.nextInt(BULK) + 1);
          if(c != 0) delete(pre, c);
        }
        check();
        n += c;
      }
    }
  }

  /** Repeated replacements at the same position do not increase the size of the map. */
  @Test public void repeatedReplace() {
    for(final int pre : new int[] { 0, baseid / 2, baseid - BULK }) {
      setUp();
      int c = RANDOM.nextInt(BULK) + 1;
      for(int id = baseid + 1, i = 0; i < opcount; i++) {
        delete(pre, -c);
        check();
        c = RANDOM.nextInt(BULK) + 1;
        insert(pre, id, c);
        check();
        id += c;
      }
      assertTrue(testedmap.size() <= 2, testedmap.toString());
    }
  }

  /** Deletions of neighboring records in descending order are represented by a single tuple. */
  @Test public void descendingDelete() {
    for(int pre = baseid - 1; pre > 0; pre--) {
      delete(pre, -1);
      check();
      assertEquals(1, testedmap.size(), testedmap.toString());
    }
  }

  /** Correctness: insert/delete values in ascending and descending order. */
  @Test public void orderedCorrectness() {
    for(int k = 0; k < ITER; k++) {
      setUp();
      int n = baseid + 1, id = n;
      for(int pass = 0; pass < 6; pass++) {
        final boolean desc = RANDOM.nextBoolean();
        for(int pre = desc ? n : 0; pre >= 0 && pre <= n;) {
          final int c;
          if(RANDOM.nextBoolean() || pre == n) {
            c = RANDOM.nextInt(5) + 1;
            insert(pre, id, c);
            id += c;
          } else {
            c = -Math.min(n - pre, RANDOM.nextInt(5) + 1);
            delete(pre, c);
          }
          check();
          n += c;
          final int step = RANDOM.nextInt(10);
          pre += desc ? -step : step;
        }
      }
    }
  }
}
