package org.basex.core.locks;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Locking tests.
 *
 * @author BaseX Team, BSD License
 * @author Jens Erat
 */
@Timeout(30)
public final class LockingTest extends SandboxTest {
  /** Number of test repetitions. */
  private static final int REPEAT = 1;
  /** How many milliseconds to wait for threads to finish. */
  private static final long WAIT = 100L;
  /** How many milliseconds to wait for a lock that must not be granted. */
  private static final long NO_LOCK = 40L;
  /** Number of threads used in fuzzing test. */
  private static final int FUZZING_THREADS = 5;
  /** Repeated locking events each thread should trigger. */
  private static final int FUZZING_REPEATS = 10;
  /** How long each lock should be held before releasing it and fetching the next. */
  private static final int HOLD_TIME = 10;

  /** Locking instance used for testing. */
  private final Locking locking = new Locking(context.soptions);
  /** Objects used for locking. */
  private final String[] objects = { "0", "1", "2", "3", "4" };
  /** Empty string array for convenience. */
  private static final String[] NONE = { };

  /**
   * An acquisition that is interrupted must leave no trace: the thread must not be marked as
   * holding locks it never received, or its next job fails with "Thread holds locks".
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void interruptedAcquisition() throws InterruptedException {
    // a global reader, held until released explicitly
    final CountDownLatch held = new CountDownLatch(1);
    final LockTester reader = new LockTester(null, null, NONE, held);
    reader.start();
    assertTrue(held.await(WAIT, TimeUnit.MILLISECONDS), "Reader should hold its lock.");

    // a local writer waits for the global reader; an interrupt flag that is already set makes
    // that wait throw at once, as RestXqSingleton leaves one behind before a query is registered
    final Locks locks = new Locks();
    locks.writes.add(objects[0]);
    locks.finish(context);
    Thread.currentThread().interrupt();
    try {
      locking.acquire(locks);
      fail("Acquisition should have been interrupted.");
    } catch(final InterruptedException ex) {
      Util.debug(ex);
    } finally {
      Thread.interrupted();
      reader.release();
    }
    assertNull(locking.held(), "No locks were acquired, so none must be recorded.");
  }

  /**
   * Single thread acquires both global read lock and a single write lock.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void singleThreadGlobalReadLocalWriteTest() throws InterruptedException {
    final CountDownLatch test = new CountDownLatch(1);
    final LockTester th1 = new LockTester(null, null, objects, test);

    th1.start();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread should be able to acquire lock.");
    th1.release();
  }

  /**
   * Several jobs that hold a global read lock and a local write lock at the same time must not
   * deadlock when a pure local writer runs concurrently.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void globalReadLocalWriteDeadlockTest() throws InterruptedException {
    // pure local writer; held until released explicitly
    final CountDownLatch held = new CountDownLatch(1);
    final LockTester writer = new LockTester(null, NONE, new String[] { "w" }, held);
    // two jobs with global read and local write locks; release themselves after acquiring
    final CountDownLatch done = new CountDownLatch(2);
    final LockTester gw1 = new LockTester(null, null, new String[] { "a" }, done, false);
    final LockTester gw2 = new LockTester(null, null, new String[] { "b" }, done, false);

    writer.start();
    assertTrue(held.await(WAIT, TimeUnit.MILLISECONDS), "Writer should acquire lock.");
    gw1.start();
    gw2.start();
    // wait until both jobs are blocked in the global-read/local-write monitor
    waitUntil(() -> waiting(gw1) && waiting(gw2));
    writer.release();
    assertTrue(done.await(5000, TimeUnit.MILLISECONDS),
      "Both jobs should be able to acquire their locks (deadlock otherwise).");
  }

  /**
   * Non-locking jobs (no read or write locks) must not consume the budget of concurrent locking
   * jobs limited by {@link StaticOptions#PARALLEL}.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void parallelBudgetTest() throws InterruptedException {
    // occupy all parallel slots with held non-locking jobs
    final int parallel = context.soptions.get(StaticOptions.PARALLEL);
    final CountDownLatch held = new CountDownLatch(parallel);
    final LockTester[] idle = new LockTester[parallel];
    for(int i = 0; i < parallel; i++) {
      idle[i] = new LockTester(null, NONE, NONE, held);
      idle[i].start();
    }
    assertTrue(held.await(WAIT * parallel, TimeUnit.MILLISECONDS),
      "Non-locking jobs should start.");

    // an unrelated locking job must still be able to acquire its lock
    final CountDownLatch test = new CountDownLatch(1);
    final LockTester locker = new LockTester(null, objects, NONE, test, false);
    locker.start();
    final boolean acquired = test.await(WAIT, TimeUnit.MILLISECONDS);
    for(final LockTester job : idle) job.release();
    assertTrue(acquired, "Locking job must not be blocked by non-locking jobs.");
  }

  /**
   * Test for concurrent writes.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void writeWriteTest() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test = new CountDownLatch(1);
    final LockTester th1 = new LockTester(null, NONE, objects, sync);
    final LockTester th2 = new LockTester(sync, NONE, objects, test);

    th1.start();
    th2.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 2 shouldn't be able to acquire lock yet.");
    th1.release();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock now.");
    th2.release();
  }

  /**
   * Names that only differ in case refer to the same database, depending on the operating system.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void caseTest() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test = new CountDownLatch(1);
    final LockTester th1 = new LockTester(null, NONE, new String[] { "db" }, sync);
    final LockTester th2 = new LockTester(sync, new String[] { "DB", "a" }, new String[] { "Db" },
      test);

    th1.start();
    th2.start();
    assertEquals(Prop.CASE, test.await(NO_LOCK, TimeUnit.MILLISECONDS));
    th1.release();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock now.");
    th2.release();
  }

  /**
   * Fetch write lock, then read lock.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void writeReadTest() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test = new CountDownLatch(1);
    final LockTester th1 = new LockTester(null, NONE, objects, sync);
    final LockTester th2 = new LockTester(sync, objects, NONE, test);

    th1.start();
    th2.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 2 shouldn't be able to acquire lock yet.");
    th1.release();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock now.");
    th2.release();
  }

  /**
   * Fetch read lock, then write lock.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void readWriteTest() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test = new CountDownLatch(1);
    final LockTester th1 = new LockTester(null, objects, NONE, sync);
    final LockTester th2 = new LockTester(sync, NONE, objects, test);

    th1.start();
    th2.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 2 shouldn't be able to acquire lock yet.");
    th1.release();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock now.");
    th2.release();
  }

  /**
   * Fetch two read locks.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void readReadTest() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test = new CountDownLatch(1);
    final LockTester th1 = new LockTester(null, objects, NONE, sync);
    final LockTester th2 = new LockTester(sync, objects, NONE, test);

    th1.start();
    th2.start();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock.");
    th1.release();
    th2.release();
  }

  /**
   * Test parallel transaction limit.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void parallelTransactionLimitTest() throws InterruptedException {
    final CountDownLatch latch =
        new CountDownLatch(Math.max(context.soptions.get(StaticOptions.PARALLEL), 1));
    // Container for(maximum number allowed transactions) + 1 testers
    final int tl = (int) latch.getCount() + 1;
    final LockTester[] testers = new LockTester[tl];

    // Start maximum number of allowed transactions
    for(int t = 0; t < tl - 1; t++) {
      testers[t] = new LockTester(null, objects, NONE, latch);
      testers[t].start();
    }
    assertTrue(latch.await(WAIT, TimeUnit.MILLISECONDS),
      "Couldn't start maximum allowed number of parallel transactions!");

    // Start one more transaction
    final CountDownLatch latch2 = new CountDownLatch(1);
    testers[tl - 1] = new LockTester(null, objects, NONE, latch2);
    testers[tl - 1].start();
    assertFalse(latch2.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Shouldn't be able to start another parallel transaction yet!");

    // Stop first transaction
    testers[0].release();
    assertTrue(latch2.await(WAIT, TimeUnit.MILLISECONDS),
      "New transaction should have started!");

    // Stop all other transactions
    for(int t = 1; t < tl; t++) testers[t].release();
  }

  /**
   * Global locking test.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void globalWriteLocalWriteLockingTest() throws InterruptedException {
    final CountDownLatch sync1 = new CountDownLatch(1), sync2 = new CountDownLatch(1),
        test = new CountDownLatch(1);
    final LockTester th1 = new LockTester(null, NONE, objects, sync1);
    final LockTester th2 = new LockTester(sync1, NONE, null, sync2);
    final LockTester th3 = new LockTester(sync2, NONE, objects, test);

    th1.start();
    th2.start();
    assertFalse(sync2.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 2 shouldn't be able to acquire lock yet.");
    th1.release();
    assertTrue(sync2.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock now.");
    th3.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 3 shouldn't be able to acquire lock yet.");
    th2.release();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 3 should be able to acquire lock now.");
    th3.release();
  }

  /**
   * Global locking test.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void globalWriteLocalReadLockingTest() throws InterruptedException {
    final CountDownLatch sync1 = new CountDownLatch(1), sync2 = new CountDownLatch(1),
        test = new CountDownLatch(1);
    final LockTester th1 = new LockTester(null, objects, NONE, sync1);
    final LockTester th2 = new LockTester(sync1, NONE, null, sync2);
    final LockTester th3 = new LockTester(sync2, objects, NONE, test);

    th1.start();
    th2.start();
    assertFalse(sync2.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 2 shouldn't be able to acquire lock yet.");
    th1.release();
    assertTrue(sync2.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock now.");
    th3.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 3 shouldn't be able to acquire lock yet.");
    th2.release();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 3 should be able to acquire lock now.");
    th3.release();
  }

  /**
   * Global locking test.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void globalReadLocalWriteLockingTest() throws InterruptedException {
    final CountDownLatch sync1 = new CountDownLatch(1), sync2 = new CountDownLatch(1),
        test = new CountDownLatch(1);
    final LockTester th1 = new LockTester(null, NONE, objects, sync1);
    final LockTester th2 = new LockTester(sync1, null, NONE, sync2);
    final LockTester th3 = new LockTester(sync2, NONE, objects, test);

    th1.start();
    th2.start();
    assertFalse(sync2.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 2 shouldn't be able to acquire lock yet.");
    th1.release();
    assertTrue(sync2.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock now.");
    th3.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 3 shouldn't be able to acquire lock yet.");
    th2.release();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 3 should be able to acquire lock now.");
    th3.release();
  }

  /**
   * Global locking test.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void globalReadLocalReadLockingTest() throws InterruptedException {
    final CountDownLatch sync1 = new CountDownLatch(1), sync2 = new CountDownLatch(1),
        test = new CountDownLatch(1);
    final LockTester th1 = new LockTester(null, objects, NONE, sync1);
    final LockTester th2 = new LockTester(sync1, null, NONE, sync2);
    final LockTester th3 = new LockTester(sync2, objects, NONE, test);

    th1.start();
    th2.start();
    assertTrue(sync2.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock.");
    th3.start();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 3 should be able to acquire lock.");
    th1.release();
    th2.release();
    th3.release();
  }

  /**
   * Simultaneous read/write lock test.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void simultaneousReadWriteTest() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test = new CountDownLatch(1);
    final LockTester th1 = new LockTester(null, objects, objects, sync);
    final LockTester th2 = new LockTester(sync, objects, NONE, test);
    final LockTester th3 = new LockTester(sync, NONE, objects, test);

    th1.start();
    th2.start();
    th3.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Threads 2 & 3 shouldn't be able to acquire lock yet.");
    th1.release();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Threads 2 & 3 should be able to acquire lock now.");
    th2.release();
    th3.release();
  }

  /**
   * Another simultaneous read/write lock test.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void simultaneousReadWriteTestSingleReadFirst() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test = new CountDownLatch(1);
    final LockTester th1 = new LockTester(null, objects, NONE, sync);
    final LockTester th2 = new LockTester(sync, objects, objects, test);

    th1.start();
    th2.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 2 shouldn't be able to acquire lock yet.");
    th1.release();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock now.");
    th2.release();
  }

  /**
   * Another simultaneous read/write lock test.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void simultaneousReadWriteTestSingleWriteFirst() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test = new CountDownLatch(1);
    final LockTester th1 = new LockTester(null, NONE, objects, sync);
    final LockTester th2 = new LockTester(sync, objects, objects, test);

    th1.start();
    th2.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 2 shouldn't be able to acquire lock yet.");
    th1.release();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock now.");
    th2.release();
  }

  /**
   * Locks downgrading, the other thread is reader.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void downgradeOtherReadTest() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test = new CountDownLatch(1);

    assertTrue(objects.length > 1, "Increase {@code objects.length}!");
    final String[] release = Arrays.copyOf(objects, 1);

    final LockTester th1 = new LockTester(null, NONE, objects, sync);
    final LockTester th2 = new LockTester(sync, release, NONE, test);

    th1.start();
    th2.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 2 shouldn't be able to acquire lock yet.");
    th1.release();
    th2.release();
  }

  /**
   * Locks downgrading, the other thread is writer.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void downgradeOtherWriteTest() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test = new CountDownLatch(1);

    assertTrue(objects.length > 1, "Increase {@code objects.length}!");
    final String[] release = Arrays.copyOf(objects, 1);

    final LockTester th1 = new LockTester(null, NONE, objects, sync);
    final LockTester th2 = new LockTester(sync, NONE, release, test);

    th1.start();
    th2.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 2 shouldn't be able to acquire lock yet.");
    th1.release();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock now.");
    th2.release();
  }

  /**
   * Downgrades from global write lock, other fetches local writes locks.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void downgradeGlobalWriteLockTest() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test = new CountDownLatch(1);

    final LockTester th1 = new LockTester(null, NONE, null, sync);
    final LockTester th2 = new LockTester(sync, NONE, objects, test);

    th1.start();
    th2.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 2 shouldn't be able to acquire lock yet.");
    th1.release();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock now.");
    th2.release();
  }

  /**
   * Downgrades from global write lock, other fetches local writes locks.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void downgradeToNoWriteLocksTest() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test = new CountDownLatch(1);

    final LockTester th1 = new LockTester(null, NONE, objects, sync);
    final LockTester th2 = new LockTester(sync, null, NONE, test);

    th1.start();
    th2.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 2 shouldn't be able to acquire lock yet.");
    th1.release();
    th2.release();
  }

  /**
   * Locks downgrading holding read locks.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void downgradeHoldingReadLocksTest() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test = new CountDownLatch(1);

    assertTrue(objects.length > 1, "Increase {@code objects.length}!");
    final String[] release = Arrays.copyOf(objects, 1);
    final String[] keep = Arrays.copyOfRange(objects, 1, objects.length);

    final LockTester th1 = new LockTester(null, objects, release, sync);
    final LockTester th2 = new LockTester(sync, NONE, keep, test);

    th1.start();
    th2.start();
    assertFalse(test.await(NO_LOCK, TimeUnit.MILLISECONDS),
      "Thread 2 shouldn't be able to acquire lock yet.");
    th1.release();
    assertTrue(test.await(WAIT, TimeUnit.MILLISECONDS),
      "Thread 2 should be able to acquire lock now.");
    th2.release();
  }

  /**
   * Forces a deadlock.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void deadlockTest() throws InterruptedException {
    final CountDownLatch sync = new CountDownLatch(1), test2 = new CountDownLatch(1),
        test3 = new CountDownLatch(1);

    final LockTester th1 = new LockTester(null, NONE, new String[] { "3" }, sync);
    final LockTester th2 = new LockTester(
        sync, new String[] { "2" }, new String[] { "1", "3" }, test2);
    final LockTester th3 = new LockTester(
        sync, new String[] { "1" }, new String[] { "2", "3" }, test3);

    th1.start();
    // make sure thread 1 has wl(3)
    assertTrue(sync.await(5000, TimeUnit.MILLISECONDS), "Thread 1 should acquire lock.");
    th2.start();
    th3.start();
    th1.release();
    assertTrue(test2.await(WAIT, TimeUnit.MILLISECONDS)
        || test3.await(WAIT, TimeUnit.MILLISECONDS),
      "One of the threads should be able to acquire its locks now.");
    boolean which = false;
    if(test2.getCount() == 0) {
      th2.release();
      which = true;
    } else th3.release();
    assertTrue(test2.await(WAIT, TimeUnit.MILLISECONDS)
        && test3.await(WAIT, TimeUnit.MILLISECONDS),
      "The other thread should be able to acquire its locks now.");
    if(which) th3.release();
    else th2.release();
  }

  /**
   * Fuzzing test, watch for deadlocks. Uses multiple threads in parallel which all fetch
   * random locks, hold them for a while, release them and fetch the next one.
   * @throws InterruptedException interrupted exception
   */
  @RepeatedTest(REPEAT)
  public void fuzzingTest() throws InterruptedException {
    assertTrue(objects.length > 1, "Increase {@code objects.length}!");

    final Thread[] threads = new Thread[FUZZING_THREADS];
    final CountDownLatch allDone = new CountDownLatch(FUZZING_THREADS * FUZZING_REPEATS);
    for(int i = 0; i < FUZZING_THREADS; i++) {
      threads[i] = new Thread() {
        private static String[] randomSubset(final String[] set, final boolean nullAllowed) {
          if(nullAllowed && Math.random() * set.length == 0) return null;

          final int start = (int) (Math.random() * set.length);
          final int end = (int) (Math.random() * (set.length - start)) + start;
          return Arrays.copyOfRange(set, start, end);
        }

        @Override
        public void run() {
          for(int j = 0; j < FUZZING_REPEATS; j++) {
            final CountDownLatch latch = new CountDownLatch(1);
            final String[] read = randomSubset(objects, true);
            final String[] write = randomSubset(objects, true);
            final LockTester th = new LockTester(null, read, write, latch);
            th.start();
            try {
              sleep(HOLD_TIME);
              if(!latch.await(FUZZING_THREADS * HOLD_TIME + WAIT, TimeUnit.MILLISECONDS))
                throw new RuntimeException("Looks like thread is stuck in a deadlock.");
            } catch(final InterruptedException ex) {
              throw new RuntimeException(ex);
            }
            th.release();
            allDone.countDown();
          }
        }
      };
      threads[i].start();
    }
    assertTrue(
      allDone.await(FUZZING_THREADS * FUZZING_REPEATS * HOLD_TIME, TimeUnit.MILLISECONDS),
      "Looks like thread is stuck in a deadlock.");
  }

  /**
   * Checks if a thread is blocked or waiting.
   * @param thread thread
   * @return result of check
   */
  private static boolean waiting(final Thread thread) {
    final Thread.State state = thread.getState();
    return state == Thread.State.BLOCKED || state == Thread.State.WAITING ||
        state == Thread.State.TIMED_WAITING;
  }

  /**
   * Default implementation for setting locks and latches.
   */
  private class LockTester extends Thread {
    /** Latch to await before locking. */
    private final CountDownLatch await;
    /** Latch to count down after locking. */
    private final CountDownLatch countDown;
    /** Array of objects to put read locks onto (can be {@code null}). */
    private final Locks locks = new Locks();
    /** Flag indicating to keep the locks until being notified to release them. */
    private final boolean hold;
    /** Flag indicating to release locks after being notified. */
    private volatile boolean requestRelease;

    /**
     * Setup locking thread. Call {@code start} to lock, notify the thread to unlock.
     * @param await latch to await (can be {@code null})
     * @param reads strings to put read lock on (can be {@code null})
     * @param writes strings to put write lock on (can be {@code null})
     * @param countDown latch to count down after receiving locks
     */
    LockTester(final CountDownLatch await, final String[] reads, final String[] writes,
        final CountDownLatch countDown) {
      this(await, reads, writes, countDown, true);
    }

    /**
     * Setup locking thread. Call {@code start} to lock, notify the thread to unlock.
     * @param await latch to await (can be {@code null})
     * @param reads strings to put read lock on (can be {@code null})
     * @param writes strings to put write lock on (can be {@code null})
     * @param countDown latch to count down after receiving locks
     * @param hold keep locks until released explicitly ({@code true}) or release immediately
     */
    LockTester(final CountDownLatch await, final String[] reads, final String[] writes,
        final CountDownLatch countDown, final boolean hold) {

      this.await = await;
      this.countDown = countDown;
      this.hold = hold;
      if(reads == null) {
        locks.reads.addGlobal();
      } else {
        for(final String read : reads) locks.reads.add(read);
      }
      if(writes == null) {
        locks.writes.addGlobal();
      } else {
        for(final String write : writes) locks.writes.add(write);
      }
      locks.finish(context);
    }

    @Override
    public void run() {
      // await latch if set
      if(await != null) {
        try {
          if(!await.await(WAIT, TimeUnit.MILLISECONDS)) fail("Latch timed out.");
        } catch(final InterruptedException ex) {
          throw new RuntimeException("Unexpectedly interrupted" + ex);
        }
      }

      // fetch lock if objects are set
      try {
        locking.acquire(locks);

        // we hold the lock, count down
        if(countDown != null) countDown.countDown();

        // wait until we're asked to release the lock
        if(hold) {
          synchronized(this) {
            while(!requestRelease) wait();
          }
        }

        locking.release();
      } catch(final InterruptedException ex) {
        throw new RuntimeException("Unexpectedly interrupted" + ex);
      }
    }

    /**
     * Releases all locks tester owns. {@code release} gets called by other threads, so it
     * cannot release locks directly (the thread holding the lock must do this). Set flag
     * in object that lock should be released and wake up all threads.
     */
    public synchronized void release() {
      requestRelease = true;
      notifyAll();
    }
  }
}
