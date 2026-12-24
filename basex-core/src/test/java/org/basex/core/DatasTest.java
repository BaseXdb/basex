package org.basex.core;

import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

import org.basex.*;
import org.basex.core.cmd.*;
import org.basex.data.*;
import org.basex.io.random.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;

/**
 * This class tests if unused databases are kept open and closed in server instances.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DatasTest extends SandboxTest {
  /** Second database. */
  private static final String NAME2 = NAME + '2';

  /** Creates the databases. */
  @BeforeEach public void before() {
    execute(new CreateDB(NAME, "<a/>"));
    execute(new CreateDB(NAME2, "<b/>"));
    execute(new Close());
    context.soptions.set(StaticOptions.KEEPOPEN, 60);
    context.datas.init(context);
  }

  /** Drops the databases. */
  @AfterEach public void after() {
    execute(new Close());
    execute(new DropDB(NAME));
    execute(new DropDB(NAME2));
    context.datas.init(null);
    context.soptions.set(StaticOptions.KEEPOPEN, StaticOptions.KEEPOPEN.value());
  }

  /**
   * Reuses an unused database.
   * @throws IOException I/O exception
   */
  @Test public void reuse() throws IOException {
    final Data data = keep(NAME);
    assertFalse(data.closed());
    assertEquals(0, context.datas.pins(NAME));
    assertFalse(context.datas.pinned(data));
    // queries and commands
    query(_DB_GET.args(NAME), "<a/>");
    execute(new Open(NAME));
    assertSame(data, context.data());
    assertTrue(context.datas.pinned(data));
    query(_DB_GET.args(NAME), "<a/>");
    execute(new Close());
    assertSame(data, use(NAME));
    assertFalse(data.closed());
  }

  /**
   * Closes databases immediately.
   * @throws IOException I/O exception
   */
  @Test public void immediate() throws IOException {
    // option is disabled
    context.soptions.set(StaticOptions.KEEPOPEN, 0);
    assertTrue(keep(NAME).closed());
    context.soptions.set(StaticOptions.KEEPOPEN, 60);
    // no server instance
    context.datas.init(null);
    assertTrue(keep(NAME).closed());
  }

  /**
   * Closes a database after the delay, but not while it is used again.
   * @throws IOException I/O exception
   */
  @Test public void delay() throws IOException {
    context.soptions.set(StaticOptions.KEEPOPEN, 1);
    final Data data = keep(NAME);
    assertSame(data, open(NAME));
    Performance.sleep(1500);
    assertFalse(data.closed());
    // the last use is too long ago
    Close.close(data, context);
    assertTrue(data.closed());
    // closed by the timer
    final Data data2 = use(NAME);
    assertFalse(data2.closed());
    waitUntil(() -> !TableDiskAccess.locked(NAME, context));
    assertTrue(data2.closed());
  }

  /**
   * Keeps databases open if they are used repeatedly.
   * @throws IOException I/O exception
   */
  @Test public void repeated() throws IOException {
    context.soptions.set(StaticOptions.KEEPOPEN, 1);
    // uses of previous tests are too long ago
    Performance.sleep(1500);
    assertTrue(use(NAME).closed());
    assertTrue(use(NAME2).closed());
    assertFalse(use(NAME).closed());
  }

  /**
   * Reuses and compacts updated databases.
   * @throws IOException I/O exception
   */
  @Test public void update() throws IOException {
    execute(new CreateDB(NAME, "<a>x</a>"));
    execute(new Close());
    final Data data = keep(NAME);
    try {
      for(final boolean flush : new boolean[] { true, false }) {
        set(MainOptions.AUTOFLUSH, flush);
        query("insert node <c>" + flush + "</c> as first into " + _DB_GET.args(NAME) + "/a");
        assertSame(data, use(NAME));
        assertFalse(data.closed());
        // pending data has been written and compacted
        assertFalse(data.meta.dirty);
        assertEquals(0, data.meta.idplog);
        final long time = data.meta.dbFile(DataText.DATAINF).timeStamp();
        assertFalse(data.meta.dbFile("txtb").exists());
        assertSame(data, use(NAME));
        assertEquals(time, data.meta.dbFile(DataText.DATAINF).timeStamp());
        query(_DB_TEXT.args(NAME, Boolean.toString(flush)) + "/string()", flush);
        query(_DB_TEXT.args(NAME, "x") + "/string()", "x");
      }
    } finally {
      set(MainOptions.AUTOFLUSH, true);
    }
    assertFalse(context.pinned(NAME));
    assertTrue(data.closed());
    // read database from disk
    final Data data2 = use(NAME);
    assertNotSame(data, data2);
    query(_DB_GET.args(NAME), "<a><c>false</c><c>true</c>x</a>");
  }

  /**
   * Replaces an unused database by a main-memory database with the same name.
   * @throws IOException I/O exception
   */
  @Test public void mainmem() throws IOException {
    final Data data = keep(NAME);
    set(MainOptions.MAINMEM, true);
    try {
      execute(new CreateDB(NAME, "<m/>"));
      assertTrue(data.closed());
      query(_DB_GET.args(NAME), "<m/>");
      execute(new Close());
    } finally {
      set(MainOptions.MAINMEM, false);
    }
    query(_DB_GET.args(NAME), "<a/>");
  }

  /**
   * Closes a database if an update was not finished.
   * @throws IOException I/O exception
   */
  @Test public void unfinished() throws IOException {
    keep(NAME);
    final Data data = open(NAME);
    data.startUpdate(context.options);
    Close.close(data, context);
    assertTrue(data.closed());
    assertTrue(data.meta.updateFile().delete());
  }

  /**
   * Drops, replaces and renames unused databases.
   * @throws IOException I/O exception
   */
  @Test public void replace() throws IOException {
    Data data = keep(NAME);
    query(_DB_OPTIMIZE.args(NAME, true));
    assertTrue(data.closed());

    data = keep(NAME);
    query(_DB_CREATE.args(NAME, " <c/>", "c.xml"));
    assertTrue(data.closed());
    query(_DB_GET.args(NAME), "<c/>");

    data = keep(NAME);
    execute(new CreateDB(NAME, "<d/>"));
    execute(new Close());
    assertTrue(data.closed());
    query(_DB_GET.args(NAME), "<d/>");

    data = keep(NAME);
    final Data data2 = keep(NAME2);
    query(_DB_COPY.args(NAME, NAME2));
    assertTrue(data2.closed());
    query(_DB_GET.args(NAME2), "<d/>");

    execute(new CreateBackup(NAME));
    data = keep(NAME);
    execute(new Restore(NAME));
    assertTrue(data.closed());
    execute(new DropBackup(NAME));

    execute(new DropDB(NAME2));
    execute(new Open(NAME));
    data = context.data();
    execute(new AlterDB(NAME, NAME2));
    assertTrue(data.closed());
    execute(new Close());
    query(_DB_GET.args(NAME2), "<d/>");
    query(_DB_EXISTS.args(NAME), false);

    data = keep(NAME2);
    query(_DB_DROP.args(NAME2));
    assertTrue(data.closed());
    query(_DB_EXISTS.args(NAME2), false);
  }

  /**
   * Opens a database anew if its files have been changed.
   * @throws IOException I/O exception
   */
  @Test public void changed() throws IOException {
    final Data data = keep(NAME);
    assertFalse(data.closed());
    final File file = data.meta.dbFile(DataText.DATAINF).file();
    assertTrue(file.setLastModified(file.lastModified() - 10000));
    assertNotSame(data, use(NAME));
    assertTrue(data.closed());
  }

  /**
   * Preserves the order of nodes from different databases.
   * @throws IOException I/O exception
   */
  @Test public void order() throws IOException {
    keep(NAME);
    keep(NAME2);
    query(_DB_GET.args(NAME) + " | " + _DB_GET.args(NAME2), "<a/>\n<b/>");
    query(_DB_GET.args(NAME2) + " | " + _DB_GET.args(NAME), "<b/>\n<a/>");
  }

  /**
   * Reuses a database in many threads that remain alive.
   * @throws Exception exception
   */
  @Test public void threads() throws Exception {
    final Data data = keep(NAME);
    final int threads = 40;
    final CyclicBarrier barrier = new CyclicBarrier(threads);
    try(ExecutorService pool = Executors.newFixedThreadPool(threads)) {
      // the barrier ensures that each task is run by a different thread
      final ArrayList<Future<Integer>> tasks = new ArrayList<>();
      for(int t = 0; t < threads; t++) {
        tasks.add(pool.submit(() -> {
          barrier.await();
          int size = 0;
          for(int i = 0; i < 100; i++) {
            final Data dt = open(NAME);
            try {
              size += dt.size(0, dt.kind(0));
            } finally {
              Close.close(dt, context);
            }
          }
          return size;
        }));
      }
      for(final Future<Integer> task : tasks) assertEquals(200, task.get());
    }
    assertSame(data, use(NAME));
  }

  /**
   * Limits the number of unused databases.
   * @throws IOException I/O exception
   */
  @Test public void unused() throws IOException {
    final Data data = keep(NAME), data2 = keep(NAME2);
    // the second database is the least recently used one
    assertSame(data, use(NAME));
    for(int i = 1; i < Datas.MAX_UNUSED; i++) {
      final String name = NAME + "-" + i;
      execute(new CreateDB(name));
      execute(new Close());
      assertFalse(data2.closed());
      keep(name);
    }
    assertTrue(data2.closed());
    assertFalse(data.closed());
    execute(new DropDB(NAME + "-*"));
  }

  /**
   * Opens a database.
   * @param name name of database
   * @return data reference
   * @throws IOException I/O exception
   */
  private static Data open(final String name) throws IOException {
    return Open.open(name, context, context.options, true, true);
  }

  /**
   * Opens and closes a database.
   * @param name name of database
   * @return data reference
   * @throws IOException I/O exception
   */
  private static Data use(final String name) throws IOException {
    final Data data = open(name);
    Close.close(data, context);
    return data;
  }

  /**
   * Uses a database repeatedly.
   * @param name name of database
   * @return data reference of the last use
   * @throws IOException I/O exception
   */
  private static Data keep(final String name) throws IOException {
    use(name);
    return use(name);
  }
}
