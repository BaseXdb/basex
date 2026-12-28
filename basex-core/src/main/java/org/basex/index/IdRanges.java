package org.basex.index;

import java.util.*;

import org.basex.util.*;

/**
 * Sorted, disjoint ranges of IDs, with values stored in a gap buffer.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class IdRanges {
  /** First and last IDs of all ranges, interrupted by a gap. */
  private int[] ids;
  /** Start of the gap. */
  private int start;
  /** End of the gap. */
  private int end;

  /**
   * Constructor.
   * @param ids first and last IDs of all ranges
   */
  IdRanges(final int[] ids) {
    this.ids = ids;
    start = ids.length;
    end = start;
  }

  /**
   * Adds a range, and merges it with overlapping and adjacent ranges.
   * @param first first ID
   * @param last last ID
   */
  void add(final int first, final int last) {
    // move the gap behind all ranges that precede the new one
    while(start > 0 && ids[start - 1] >= first - 1) {
      ids[--end] = ids[--start];
      ids[--end] = ids[--start];
    }
    while(end < ids.length && ids[end + 1] < first - 1) {
      ids[start++] = ids[end++];
      ids[start++] = ids[end++];
    }
    int f = first, l = last;
    for(; end < ids.length && ids[end] <= l + 1; end += 2) {
      f = Math.min(f, ids[end]);
      l = Math.max(l, ids[end + 1]);
    }
    if(end - start < 2) {
      final int length = ids.length - end;
      ids = IdPreMap.resize(ids, length, Array.newCapacity(ids.length + 2));
      end = ids.length - length;
    }
    ids[start++] = f;
    ids[start++] = l;
  }

  /**
   * Checks if an ID is contained in one of the ranges.
   * @param id ID
   * @return result of check
   */
  boolean contains(final int id) {
    int low = 0, high = size() / 2 - 1;
    while(low <= high) {
      final int mid = low + high >>> 1, m = mid * 2, i = m < start ? m : m + end - start;
      if(ids[i + 1] < id) low = mid + 1;
      else if(ids[i] > id) high = mid - 1;
      else return true;
    }
    return false;
  }

  /**
   * Checks if no ranges exist.
   * @return result of check
   */
  boolean isEmpty() {
    return size() == 0;
  }

  /**
   * Returns the first and last IDs of all ranges.
   * @return IDs
   */
  int[] toArray() {
    final int[] array = Arrays.copyOf(ids, size());
    Array.copy(ids, end, ids.length - end, array, start);
    return array;
  }

  /**
   * Returns the number of values.
   * @return number of values
   */
  private int size() {
    return start + ids.length - end;
  }

  @Override
  public String toString() {
    return Arrays.toString(toArray());
  }
}
