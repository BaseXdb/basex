package org.basex.index;

import java.io.*;
import java.util.*;

import org.basex.io.*;
import org.basex.io.in.DataInput;
import org.basex.io.out.*;
import org.basex.io.out.DataOutput;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Updatable ID-PRE mapping.
 *
 * @author BaseX Team, BSD License
 * @author Dimitar Popov
 */
public class IdPreMap {
  /** Invalid ID value. */
  private static final int INV = -1;
  /** Logged operation: insert. */
  private static final int INSERT = 0;
  /** Logged operation: delete. */
  private static final int DELETE = 1;
  /** Logged operation: mark base IDs as deleted. */
  private static final int MARK = 2;
  /** Base ID value. */
  private int baseid;
  /** PRE values of the inserted/deleted IDs. */
  private int[] pres;
  /** Inserted first ID values. */
  private int[] fids;
  /** Inserted last ID values. */
  private int[] nids;
  /** Increments showing how the PRE values have been modified. */
  private int[] incs;
  /** ID values for the PRE, before inserting/deleting a record. */
  private int[] oids;
  /** Deleted base IDs. */
  private IdRanges deleted = new IdRanges(new int[0]);
  /** Indexes of the inserted ID intervals, ordered by first ID (can be {@code null}). */
  private int[] order;

  /** Number of records in the table. */
  private int rows;
  /** Number of tuples before the gap. */
  private int front;
  /** Value to be added to the PRE values and increments behind the gap. */
  private int shift;
  /** Operations since the last write, three arguments each ({@code null}: write completely). */
  private IntList changes;
  /** File size of the last complete write. */
  private long written;

  /**
   * Constructor.
   * @param id last inserted ID
   */
  public IdPreMap(final int id) {
    baseid = id;
    pres = new int[1];
    fids = new int[1];
    nids = new int[1];
    incs = new int[1];
    oids = new int[1];
  }

  /**
   * Constructs a map by reading it from a file.
   * @param f file to read from
   * @throws IOException I/O exception
   */
  public IdPreMap(final IOFile f) throws IOException {
    try(DataInput in = new DataInput(f)) {
      baseid = in.readNum();
      rows = in.readNum();
      pres = in.readNums();
      fids = in.readNums();
      nids = in.readNums();
      incs = in.readNums();
      oids = in.readNums();
      // trailing block; missing in files written by older versions
      deleted = new IdRanges(in.readNums());
    }
    front = rows;
    written = f.length();
    changes = new IntList();
  }

  /**
   * Replays the operations of a log.
   * @param log log file
   * @param length committed length of the log
   * @throws IOException I/O exception
   */
  public final void replay(final IOFile log, final long length) throws IOException {
    final byte[] bytes = log.exists() ? log.read() : Token.EMPTY;
    if(bytes.length < length) throw new IOException("ID/PRE log is incomplete: " + log);
    final IntList list = changes;
    changes = null;
    final int[] args = new int[4];
    for(int p = 0; p < length;) {
      for(int a = 0; a < 4; a++) {
        args[a] = Num.get(bytes, p);
        p += Num.length(bytes, p);
      }
      switch(args[0]) {
        case INSERT -> insert(args[1], args[2], args[3]);
        case DELETE -> delete(args[1], args[2], args[3]);
        case MARK   -> markDeleted(args[1], args[2]);
        default     -> throw new IOException("ID/PRE log is corrupt: " + log);
      }
    }
    changes = list;
  }

  /**
   * Persists the map by appending the operations since the last write to a log, or by
   * writing the complete map if enforced, if the log would exceed the map, or if appending fails.
   * @param file map file
   * @param log log file
   * @param length committed length of the log
   * @param complete enforce a complete write
   * @return new length of the log ({@code 0} if the map was written completely)
   * @throws IOException I/O exception
   */
  public final long write(final IOFile file, final IOFile log, final long length,
      final boolean complete) throws IOException {
    if(changes != null) {
      if(changes.isEmpty() && (length == 0 || !complete)) return length;
      if(!complete) {
        final ArrayOutput ao = new ArrayOutput();
        try(DataOutput out = new DataOutput(ao)) {
          final int cs = changes.size();
          for(int c = 0; c < cs; c++) out.writeNum(changes.get(c));
        }
        final byte[] bytes = ao.finish();
        final long ln = length + bytes.length;
        if(ln <= written) {
          try(RandomAccessFile raf = new RandomAccessFile(log.file(), "rw")) {
            raf.seek(length);
            raf.write(bytes);
            raf.setLength(ln);
            changes.reset();
            return ln;
          } catch(final IOException ex) {
            Util.debug(ex);
          }
        }
      }
    }
    write(file);
    written = file.length();
    changes = new IntList();
    return 0;
  }

  /**
   * Enforces a complete write of the map.
   */
  public final void enforceWrite() {
    changes = null;
  }

  /**
   * Records an operation.
   * @param op operation
   * @param a first argument
   * @param b second argument
   * @param c third argument
   */
  private void log(final int op, final int a, final int b, final int c) {
    if(changes != null) changes.add(op, a, b, c);
  }

  /**
   * Write the map to the specified file.
   * @param file file to write to
   * @throws IOException I/O exception
   */
  public final void write(final IOFile file) throws IOException {
    // close the gap
    move(Integer.MAX_VALUE, 0);
    try(DataOutput out = new DataOutput(file)) {
      out.writeNum(baseid);
      out.writeNum(rows);
      for(final int[] values : new int[][] { pres, fids, nids, incs, oids }) {
        out.writeNums(Arrays.copyOf(values, rows));
      }
      out.writeNums(deleted.toArray());
    }
  }

  /**
   * Finishes database creation.
   * @param base last ID
   */
  public final void finish(final int base) {
    baseid = base;
  }

  /**
   * Finds the PRE value of a given ID.
   * @param id ID
   * @return PRE, or -1 if the ID was deleted
   */
  public int pre(final int id) {
    // deleted base ID
    if(deleted.contains(id)) return -1;
    // no updates or ID is not affected by updates
    if(rows == 0 || id < pres[index(0)] + shift(index(0))) return id;

    if(id > baseid) {
      // ID was inserted by update: binary search in the intervals ordered by first ID
      final int[] ord = order();
      int low = 0, high = ord.length - 1;
      while(low <= high) {
        final int mid = low + high >>> 1, i = ord[mid];
        if(nids[i] < id) low = mid + 1;
        else if(fids[i] > id) high = mid - 1;
        else return pres[i] + shift(i) + id - fids[i];
      }
      return -1;
    }
    // ID is affected by updates: find last tuple with an original ID that is not larger
    int low = 0, high = rows - 1;
    while(low <= high) {
      final int mid = low + high >>> 1;
      if(oids[index(mid)] <= id) low = mid + 1;
      else high = mid - 1;
    }
    final int i = index(high);
    return id + incs[i] + shift(i);
  }

  /**
   * Returns the array index of a tuple.
   * @param r number of the tuple
   * @return index
   */
  private int index(final int r) {
    return r < front ? r : r + pres.length - rows;
  }

  /**
   * Returns the value to be added to the PRE value and the increment of a tuple.
   * @param i array index of the tuple
   * @return value
   */
  private int shift(final int i) {
    return i < front ? 0 : shift;
  }

  /**
   * Returns the indexes of the inserted ID intervals, ordered by first ID.
   * @return ordered indexes
   */
  private int[] order() {
    if(order == null) {
      final IntList indexes = new IntList(rows), keys = new IntList(rows);
      for(int r = 0; r < rows; r++) {
        final int i = index(r);
        if(fids[i] != INV) {
          indexes.add(i);
          keys.add(fids[i]);
        }
      }
      final int[] ord = keys.createOrder(true);
      final int ol = ord.length;
      for(int o = 0; o < ol; o++) ord[o] = indexes.get(ord[o]);
      order = ord;
    }
    return order;
  }

  /**
   * Inserts a new record.
   * @param pre record PRE
   * @param id record ID
   * @param c number of inserted records
   */
  public void insert(final int pre, final int id, final int c) {
    log(INSERT, pre, id, c);
    if(rows == 0 && pre == id && id == baseid + 1) {
      // no mapping, and we append at the end => nothing to do
      baseid += c;
      return;
    }

    move(pre, c);
    int inc = c;
    int oid = pre;

    if(front > 0) {
      final int prev = front - 1;
      final int prevcnt = nids[prev] - fids[prev] + 1;
      final int split = pre - pres[prev];

      if(split < prevcnt) {
        // split the ID interval: add the new interval between both parts
        final int fid = fids[prev] + split, nid = nids[prev], previnc = incs[prev];
        shrinkFromEnd(prev, pre, previnc - prevcnt + split);
        add(pre, id, id + c - 1, incs[prev] + c, oids[prev]);
        add(pre + c, fid, nid, previnc + c, oids[prev]);
        return;
      }

      // adopt the original ID of an interval that started at the same position
      final int next = index(front);
      oid = front < rows && pres[next] + shift == pre + c ? oids[next] : pre - incs[prev];
      inc += incs[prev];
    }

    // add the new interval
    add(pre, id, id + c - 1, inc, oid);
  }

  /**
   * Returns the base ID.
   * @return base ID
   */
  public final int baseid() {
    return baseid;
  }

  /**
   * Indicates if every ID equals its PRE value.
   * @return result of check
   */
  public final boolean isIdentity() {
    return rows == 0 && deleted.isEmpty();
  }

  /**
   * Marks a range of base IDs as deleted.
   * @param first first ID
   * @param last last ID
   */
  public final void markDeleted(final int first, final int last) {
    log(MARK, first, last, 0);
    final int l = Math.min(last, baseid);
    if(first <= l) deleted.add(first, l);
  }

  /**
   * Deletes records.
   * @param pre PRE of the first record
   * @param id ID of the first deleted record
   * @param c number of deleted records (negative)
   */
  public void delete(final int pre, final int id, final int c) {
    log(DELETE, pre, id, c);
    if(rows == 0 && pre == id && id - c == baseid + 1) {
      // no mapping, and we delete at the end => nothing to do
      baseid += c;
      return;
    }

    final int end = pre - c;
    move(end, c);
    int inc = c, oid = id, fid = INV, nid = INV;
    if(front > 0) {
      final int last = front - 1, max = pres[last] + nids[last] - fids[last];
      inc += incs[last];
      if(max >= pre) oid = oids[last];
      // only the last tuple can exceed the deleted records
      if(max >= end) {
        nid = nids[last];
        fid = nid - max + end;
      }
    }

    // drop all tuples that start in the range of the deleted records
    while(front > 0 && pres[front - 1] >= pre) {
      --front;
      --rows;
    }
    // shrink the previous tuple if it reaches the deleted records
    final int prev = front - 1;
    final boolean shrink = prev >= 0 && pres[prev] + nids[prev] - fids[prev] >= pre;
    if(shrink) shrinkFromEnd(prev, pre, inc);
    // add the remainder of the last tuple, or mark the deletion if no other tuple starts here
    if(fid != INV || !shrink && (front == rows || pres[index(front)] + shift != pre))
      add(pre, fid, nid, inc, oid);
  }

  /**
   * Shrinks the given tuple from the end.
   * @param i index of the tuple
   * @param pre pre-value
   * @param inc new inc-value
   */
  private void shrinkFromEnd(final int i, final int pre, final int inc) {
    nids[i] = fids[i] + pre - pres[i] - 1;
    incs[i] = inc;
  }

  /**
   * Moves the gap before all tuples with the given or a larger PRE value, and shifts these tuples.
   * @param pre PRE value
   * @param with increment value for the tuples behind the gap
   */
  private void move(final int pre, final int with) {
    order = null;
    final int pl = pres.length;
    int tail = index(front);
    while(front > 0 && pres[front - 1] >= pre) move(--front, --tail, -shift);
    while(tail < pl && pres[tail] + shift < pre) move(tail++, front++, shift);
    shift = tail < pl ? shift + with : 0;
  }

  /**
   * Moves a tuple.
   * @param from source index
   * @param to target index
   * @param with increment value
   */
  private void move(final int from, final int to, final int with) {
    pres[to] = pres[from] + with;
    fids[to] = fids[from];
    nids[to] = nids[from];
    incs[to] = incs[from] + with;
    oids[to] = oids[from];
  }

  /**
   * Resizes an array and preserves the gap.
   * @param array array
   * @param length number of values behind the gap
   * @param size new size
   * @return new array
   */
  static int[] resize(final int[] array, final int length, final int size) {
    final int[] tmp = Arrays.copyOf(array, size);
    Array.copy(array, array.length - length, length, tmp, size - length);
    return tmp;
  }

  /**
   * Returns the size of the map.
   * @return number of stored tuples
   */
  public int size() {
    return rows;
  }

  /**
   * Adds a tuple before the gap.
   * @param pre PRE value
   * @param fid first ID value
   * @param nid last ID value
   * @param inc increment value
   * @param oid original ID value
   */
  private void add(final int pre, final int fid, final int nid, final int inc, final int oid) {
    if(rows == pres.length) {
      final int l = rows - front, s = Array.newCapacity(rows);
      pres = resize(pres, l, s);
      fids = resize(fids, l, s);
      nids = resize(nids, l, s);
      incs = resize(incs, l, s);
      oids = resize(oids, l, s);
    }
    pres[front] = pre;
    fids[front] = fid;
    nids[front] = nid;
    incs[front] = inc;
    oids[front] = oid;
    ++front;
    ++rows;
  }

  @Override
  public String toString() {
    final Table t = new Table();
    t.header.add("PRE").add("FID").add("NID").add("INC").add("OID");
    for(int i = 0; i < 5; i++) t.align.add(true);
    for(int r = 0; r < rows; r++) {
      final int i = index(r), s = shift(i);
      final TokenList tl = new TokenList();
      tl.add(pres[i] + s).add(fids[i]).add(nids[i]).add(incs[i] + s).add(oids[i]);
      t.contents.add(tl);
    }
    return t + "\n- BaseID: " + baseid + "\n- Deleted: " + deleted + '\n';
  }
}
