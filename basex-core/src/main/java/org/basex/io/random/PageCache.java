package org.basex.io.random;

import java.util.concurrent.atomic.*;

import org.basex.io.*;
import org.basex.util.*;

/**
 * Pages of a file that were fetched by random access, shared by its additional readers.
 * The memory of all caches is limited by a common budget, which is returned if a cache is closed.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class PageCache {
  /** Maximum number of cached pages of a file. */
  private static final int MAX_PAGES = 1 << 16;
  /** Number of cached pages of all files. */
  static final AtomicLong TOTAL = new AtomicLong();
  /** Maximum number of cached pages of all files (lowered by tests). */
  static long budget = Runtime.getRuntime().maxMemory() / 8 >> IO.BLOCKPOWER;

  /**
   * Cached page.
   * @param number page number
   * @param data page data (never modified)
   */
  private record Page(long number, byte[] data) { }

  /** Cached pages, indexed by the page number modulo the array length. */
  private final AtomicReferenceArray<Page> pages;
  /** Number of cached pages. */
  private int size;
  /** Indicates if the cache was closed. */
  private boolean closed;

  /**
   * Constructor.
   * @param count number of pages of the file
   */
  PageCache(final long count) {
    pages = new AtomicReferenceArray<>(Math.clamp(Math.min(count, budget), 1, MAX_PAGES));
  }

  /**
   * Copies the data of a cached page.
   * @param number page number
   * @param target target array
   * @return {@code true} if the page was found
   */
  boolean get(final long number, final byte[] target) {
    final Page page = pages.get(index(number));
    if(page == null || page.number != number) return false;
    Array.copy(page.data, IO.BLOCKSIZE, target);
    return true;
  }

  /**
   * Caches a copy of the page data, unless the budget is exhausted or the cache was closed.
   * @param number page number
   * @param data page data
   */
  synchronized void put(final long number, final byte[] data) {
    if(closed) return;
    final int index = index(number);
    if(pages.get(index) == null) {
      if(TOTAL.incrementAndGet() > budget) {
        TOTAL.decrementAndGet();
        return;
      }
      size++;
    }
    pages.set(index, new Page(number, data.clone()));
  }

  /**
   * Closes the cache and returns its budget.
   */
  synchronized void close() {
    closed = true;
    TOTAL.addAndGet(-size);
  }

  /**
   * Returns the array index of a page.
   * @param number page number
   * @return index
   */
  private int index(final long number) {
    return (int) (number % pages.length());
  }
}
