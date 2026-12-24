package org.basex.core;

import static org.basex.data.DataText.*;

import java.util.*;
import java.util.Map.Entry;
import java.util.concurrent.*;

import org.basex.core.jobs.*;
import org.basex.data.*;
import org.basex.io.*;

/**
 * This class organizes currently opened databases.
 * In server instances, databases that are used repeatedly are closed after a delay (see
 * {@link StaticOptions#KEEPOPEN}), as they are likely to be requested again.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Datas {
  /** Maximum number of unused databases. */
  static final int MAX_UNUSED = 16;

  /** Opened databases, least recently used first. */
  private final LinkedHashMap<Data, Usage> list = new LinkedHashMap<>(16, 0.75f, true);
  /** Names of recently used databases, and the times at which they were last used. */
  private final HashMap<String, Long> recent = new HashMap<>();
  /** Context of a server instance (can be {@code null}). */
  private Context server;

  /**
   * Initializes a server instance.
   * @param context database context
   */
  synchronized void init(final Context context) {
    server = context;
  }

  /**
   * Pins and returns a database with the specified name.
   * @param name name of the database
   * @return data reference, or {@code null} if the database is not registered
   */
  public synchronized Data pin(final String name) {
    final Entry<Data, Usage> entry = get(name);
    if(entry == null) return null;

    final Data data = entry.getKey();
    final Usage usage = entry.getValue();
    if(usage.pins == 0) {
      // database files were replaced or deleted
      if(data.closed() || usage.time != timeStamp(data)) {
        close(data);
        return null;
      }
      usage.timer.cancel(false);
      data.renewId();
    }
    usage.pins++;
    return data;
  }

  /**
   * Pins a data reference.
   * @param data data reference
   */
  public synchronized void pin(final Data data) {
    // close an unused database with the same name
    if(!list.containsKey(data)) pinned(data.meta.name);
    list.computeIfAbsent(data, key -> new Usage()).pins++;
  }

  /**
   * Unpins a data reference and closes the database if no references exist anymore.
   * @param data data reference
   */
  public synchronized void unpin(final Data data) {
    // can be null (for main-memory data instances)
    final Usage usage = list.get(data);
    if(usage != null && --usage.pins == 0 && !keep(data, usage)) close(data);
  }

  /**
   * Checks if the database with the specified name is pinned, and closes it if it is unused.
   * @param name name of the database
   * @return result of check
   */
  synchronized boolean pinned(final String name) {
    final Entry<Data, Usage> entry = get(name);
    if(entry == null) return false;
    if(entry.getValue().pins > 0) return true;
    close(entry.getKey());
    return false;
  }

  /**
   * Checks if the specified data reference is pinned.
   * @param data data reference
   * @return result of check
   */
  public synchronized boolean pinned(final Data data) {
    final Usage usage = list.get(data);
    return usage != null && usage.pins > 0;
  }

  /**
   * Returns the number of pins for the database with the specified name,
   * or {@code 0} if the database is not opened.
   * @param name name of the database
   * @return number of references
   */
  public synchronized int pins(final String name) {
    final Entry<Data, Usage> entry = get(name);
    return entry == null ? 0 : entry.getValue().pins;
  }

  /**
   * Closes all data references.
   */
  synchronized void close() {
    for(final Data data : list.keySet()) data.close();
    list.clear();
  }

  /**
   * Schedules the closing of an unused database.
   * @param data data reference
   * @param usage usage of the database
   * @return {@code false} if the database is to be closed without delay
   */
  private boolean keep(final Data data, final Usage usage) {
    if(server == null || !(data instanceof final DiskData disk)) return false;

    final long delay = server.soptions.get(StaticOptions.KEEPOPEN) * 1000L;
    if(delay <= 0) return false;
    // single uses must not prevent other processes from updating the database
    final long now = System.currentTimeMillis();
    recent.values().removeIf(time -> now - time > delay);
    final boolean repeated = recent.put(data.meta.name, now) != null;
    if(!repeated || !disk.release()) return false;

    // files are closed outside the scheduler thread, as another database may just be opened
    final JobPool jobs = server.jobs;
    usage.timer = jobs.schedule(() -> jobs.execute(() -> close(data)), delay);
    if(usage.timer == null) return false;

    usage.time = timeStamp(data);
    final List<Data> unused = list.entrySet().stream().filter(entry -> entry.getValue().pins == 0).
        map(Entry::getKey).toList();
    if(unused.size() > MAX_UNUSED) close(unused.getFirst());
    return true;
  }

  /**
   * Closes and unregisters the specified database if it is unused.
   * @param data data reference
   */
  private synchronized void close(final Data data) {
    final Usage usage = list.get(data);
    if(usage == null || usage.pins > 0) return;

    list.remove(data);
    if(usage.timer != null) usage.timer.cancel(false);
    data.close();
  }

  /**
   * Returns the timestamp of the metadata file of a database.
   * @param data data reference
   * @return timestamp
   */
  private static long timeStamp(final Data data) {
    return data.meta.dbFile(DATAINF).timeStamp();
  }

  /**
   * Returns an entry for the database with the specified name.
   * @param name name of the database
   * @return entry, or {@code null} if the database is not registered
   */
  private Entry<Data, Usage> get(final String name) {
    for(final Entry<Data, Usage> entry : list.entrySet()) {
      if(IO.equals(entry.getKey().meta.name, name)) return entry;
    }
    return null;
  }

  /** Usage of an opened database. */
  private static final class Usage {
    /** Current number of pins. */
    private int pins;
    /** Timestamp of the metadata file, assigned when the database becomes unused. */
    private long time;
    /** Handle for canceling the delayed closing (can be {@code null}). */
    private ScheduledFuture<?> timer;
  }
}
