package org.basex.io.random;

import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.*;
import org.basex.core.cmd.*;
import org.basex.io.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;

/**
 * Tests for the shared page cache.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class PageCacheTest extends SandboxTest {
  /** Original budget. */
  private static final long BUDGET = PageCache.budget;

  /** Restores the budget. */
  @AfterEach public void restore() {
    PageCache.budget = BUDGET;
  }

  /** Pages are copied, and replaced by pages with the same index. */
  @Test public void pages() {
    final PageCache cache = new PageCache(4);
    final byte[] data = page(1), target = new byte[IO.BLOCKSIZE];
    assertFalse(cache.get(0, target));
    cache.put(0, data);
    data[0] = 2;
    assertTrue(cache.get(0, target));
    assertArrayEquals(page(1), target);
    target[0] = 3;
    assertTrue(cache.get(0, target));
    assertArrayEquals(page(1), target);

    cache.put(4, page(5));
    assertFalse(cache.get(0, target));
    assertTrue(cache.get(4, target));
    assertArrayEquals(page(5), target);
    cache.close();
  }

  /** The budget is shared by all caches, and returned if a cache is closed. */
  @Test public void budget() {
    final byte[] data = page(1), target = new byte[IO.BLOCKSIZE];
    final PageCache cache1 = new PageCache(4), cache2 = new PageCache(4);
    // allow one more page
    PageCache.budget = PageCache.TOTAL.get() + 1;
    cache1.put(0, data);
    // cached pages can be replaced
    cache1.put(4, page(5));
    assertTrue(cache1.get(4, target));
    cache2.put(0, data);
    assertFalse(cache2.get(0, target));
    cache1.close();
    cache2.put(0, data);
    assertTrue(cache2.get(0, target));
    cache2.close();
  }

  /** Closed caches accept no pages. */
  @Test public void closed() {
    final PageCache cache = new PageCache(1);
    cache.close();
    cache.put(0, page(1));
    assertFalse(cache.get(0, new byte[IO.BLOCKSIZE]));
  }

  /** Random access returns the current values after updates. */
  @Test public void updates() {
    final String text = "abcdefghij".repeat(3);
    execute(new CreateDB(NAME, "<x>" + ("<t>" + text + "</t>").repeat(20000) + "</x>"));

    // access pages in random order
    final String count = "let $ts := " + _DB_GET.args(NAME) + "/x/t return count(for $i in 1 to " +
      "20000 let $t := $ts[$i * 7919 mod 20000 + 1] where ends-with($t, '%') return $t)";
    for(char ch = 'j'; ch < 'm'; ch++) {
      for(int i = 0; i < 2; i++) query(count.replace('%', ch), 20000);
      query("for $t in " + _DB_GET.args(NAME) + "/x/t return replace value of node $t with '" +
        text + (char) (ch + 1) + '\'');
    }
    query("delete node " + _DB_GET.args(NAME) + "/x/t[position() mod 2 = 0]");
    query("count(" + _DB_GET.args(NAME) + "/x/t[ends-with(., 'm')])", 10000);
  }

  /**
   * Creates a page.
   * @param value value of all bytes
   * @return page data
   */
  private static byte[] page(final int value) {
    final byte[] data = new byte[IO.BLOCKSIZE];
    Arrays.fill(data, (byte) value);
    return data;
  }
}
