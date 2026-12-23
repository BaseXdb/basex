package org.basex.core.jobs;

import java.time.*;
import java.util.concurrent.*;

import org.basex.util.*;

/**
 * Scheduled job.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class QueryJobTask implements Runnable {
  /** Job. */
  public final QueryJob job;
  /** Interval (ms; no repetition: {@code 0}). */
  public final long interval;
  /** Cron expression (can be {@code null}). */
  public final Cron cron;
  /** End time ({@link Long#MAX_VALUE}: no end). */
  public final long end;

  /** Job pool (for rescheduling). */
  private final JobPool jobs;
  /** Time zone for wall-clock arithmetic. */
  private final ZoneId zone = ZoneId.systemDefault();

  /** Next start time (ms). */
  public long start;
  /** Next occurrence as local wall-clock time ({@code null} if starts are exact instants). */
  private LocalDateTime next;
  /** Handle for canceling the scheduled task (can be {@code null}). */
  private ScheduledFuture<?> future;
  /** Indicates that the task was canceled. */
  private boolean canceled;

  /**
   * Constructor.
   * @param job job
   * @param jobs job pool
   * @param delay delay (ms)
   * @param interval interval (ms; no repetition: {@code 0})
   * @param cron cron expression (can be {@code null})
   * @param first first wall-clock occurrence ({@code null} if starts are exact instants)
   * @param duration total duration (ms; no limit: {@link Long#MAX_VALUE})
   */
  public QueryJobTask(final QueryJob job, final JobPool jobs, final long delay, final long interval,
      final Cron cron, final LocalDateTime first, final long duration) {
    this.job = job;
    this.jobs = jobs;
    this.interval = interval;
    this.cron = cron;
    final long time = System.currentTimeMillis();
    end = duration == Long.MAX_VALUE ? duration : time + duration;
    // cron occurrences are wall-clock times, the first start of an interval is an exact instant
    next = first;
    start = cron != null ? millis(first) : time + delay;
  }

  @Override
  public synchronized void run() {
    final boolean repeat;
    if(next != null) {
      next = cron != null ? cron.next(next) : next.plus(Duration.ofMillis(interval));
      repeat = next != null;
      if(repeat) start = millis(next);
    } else {
      repeat = interval != 0;
      start += interval;
    }
    if(!repeat || start >= end) {
      job.remove();
      cancel();
    } else {
      schedule();
    }
    job.startIfNotRunning();
  }

  /**
   * Projects a local time onto the time zone and returns its milliseconds.
   * @param dt local date and time
   * @return milliseconds since 01/01/1970
   */
  private long millis(final LocalDateTime dt) {
    return dt.atZone(zone).toInstant().toEpochMilli();
  }

  /**
   * Schedules the next execution unless the task was canceled.
   * @return success flag ({@code false} if the application is closing)
   */
  synchronized boolean schedule() {
    if(!canceled) future = jobs.schedule(this, Math.max(0, start - System.currentTimeMillis()));
    return canceled || future != null;
  }

  /**
   * Cancels the scheduled task, stopping any further repetitions.
   */
  synchronized void cancel() {
    canceled = true;
    if(future != null) future.cancel(false);
  }

  @Override
  public String toString() {
    final StringBuilder sb = new StringBuilder(Util.className(this)).append('[').append(job);
    if(cron != null) sb.append(", cron:").append(cron);
    else sb.append(", interval:").append(interval);
    sb.append(", start:").append(start);
    if(end != Long.MAX_VALUE) sb.append(", end:").append(end);
    return sb.append(']').toString();
  }
}
