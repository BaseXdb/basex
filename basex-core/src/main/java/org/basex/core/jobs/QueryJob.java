package org.basex.core.jobs;

import static org.basex.query.QueryError.*;
import static org.basex.util.Token.*;

import java.math.*;
import java.time.*;
import java.time.temporal.*;
import java.util.*;
import java.util.Map.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

import org.basex.core.*;
import org.basex.core.locks.*;
import org.basex.core.users.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.log.*;

/**
 * Scheduled XQuery job.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class QueryJob extends Job implements Runnable {
  /** Result. */
  private final QueryJobResult result = new QueryJobResult(this);
  /** Job specification. */
  private final QueryJobSpec job;
  /** Notify function (can be {@code null}). */
  private final Consumer<QueryJobResult> notify;
  /** Input info of the calling expression (for error reporting). */
  private final InputInfo info;

  /** Permissions granted to the query. */
  private final Perm perm;

  /** Query processor (can be {@code null}). */
  private QueryProcessor qp;
  /** Remove flag. */
  private volatile boolean remove;
  /** Running flag. */
  private final AtomicBoolean running = new AtomicBoolean();
  /** Indicates if the job has been started at least once. */
  private volatile boolean started;

  /**
   * Constructor, which creates and registers the specified job.
   * @param job job info
   * @param type job type
   * @param context database context
   * @param info input info (can be {@code null})
   * @param notify notify function (ignored if {@code null})
   * @param callerLocks locks held by a caller that waits for this job (can be {@code null})
   * @throws QueryException query exception
   */
  public QueryJob(final QueryJobSpec job, final String type, final Context context,
      final InputInfo info, final Consumer<QueryJobResult> notify, final Locks callerLocks)
      throws QueryException {

    this.job = job;
    this.notify = notify;
    this.info = info;
    jc().type(type);
    jc().context = context;
    jc().locks.caller(callerLocks);

    // permissions must not be escalated
    final JobOptions opts = job.options;
    perm = opts.get(JobOptions.PERMISSION);
    if(!context.user().has(perm)) throw JOBS_PERM_X.get(info, perm);

    // check when job is to be started
    final Item start = toTime(opts.get(JobOptions.START), info);
    long delay = start == null ? 0 : toDelay(start, 0, info);

    // check when job is to be repeated
    long interval = 0;
    Cron cron = null;
    LocalDateTime first = null;
    final boolean cache = opts.get(JobOptions.CACHE) == Boolean.TRUE;
    final String cr = opts.get(JobOptions.CRON), inter = opts.get(JobOptions.INTERVAL);
    final boolean repeat = inter != null && !inter.isEmpty();
    if(cr != null && !cr.isEmpty()) {
      final String cn = JobOptions.CRON.name();
      if(repeat) throw JOBS_OPTIONS_X_X.get(info, cn, JobOptions.INTERVAL.name());
      if(start != null) throw JOBS_OPTIONS_X_X.get(info, cn, JobOptions.START.name());
      if(cache) throw JOBS_OPTIONS_X_X.get(info, cn, JobOptions.CACHE.name());
      cron = toCron(cr, info);
      final ZoneId zone = ZoneId.systemDefault();
      final Instant now = Instant.now();
      first = cron.next(LocalDateTime.ofInstant(now, zone));
      if(first == null) throw JOBS_CRON_X_X.get(info, cron, "will never match a date");
      delay = Duration.between(now, first.atZone(zone).toInstant()).toMillis();
    } else if(repeat) {
      final String in = JobOptions.INTERVAL.name();
      if(cache) throw JOBS_OPTIONS_X_X.get(info, in, JobOptions.CACHE.name());
      interval = new DTDur(token(inter), info).ms(info);
      if(interval < 1000) throw JOBS_RANGE_X.get(info, inter);
      if(interval % 86400000 == 0) {
        // whole days: keep the time of day across daylight saving changes
        final ZoneId zone = ZoneId.systemDefault();
        final Instant now = Instant.now();
        first = LocalDateTime.ofInstant(now.plusMillis(delay), zone);
        if(delay < 0) {
          final long days = interval / 86400000;
          final LocalDateTime current = LocalDateTime.ofInstant(now, zone);
          first = first.plusDays(ChronoUnit.DAYS.between(first, current) / days * days);
          while(first.atZone(zone).toInstant().isBefore(now)) first = first.plusDays(days);
          delay = Duration.between(now, first.atZone(zone).toInstant()).toMillis();
        }
      } else if(delay < 0) {
        // shift a start time in the past forward to the first future repetition
        delay = Math.floorMod(delay, interval);
      }
    }
    if(delay < 0) throw JOBS_RANGE_X.get(info, start);

    // check when job is to be stopped
    final Item end = toTime(opts.get(JobOptions.END), info);
    final long duration = end == null ? Long.MAX_VALUE : toDelay(end, delay, info);
    if(duration <= delay) throw JOBS_RANGE_X.get(info, end);

    // number of scheduled and active tasks must not exceed limit
    final JobPool jobs = context.jobs;
    if(jobs.tasks.size() + jobs.active.size() >= JobPool.MAX_REGISTERED)
      throw JOBS_OVERFLOW1_X.get(info, JobPool.MAX_REGISTERED);

    synchronized(jobs.tasks) {
      // custom job ID: check if it is invalid or has already been assigned
      String id = opts.get(JobOptions.ID);
      if(id != null) {
        if(JobContext.generated(id)) throw JOBS_ID_INVALID_X.get(info, id);
        if(jobs.tasks.containsKey(id) || jobs.active.containsKey(id) ||
           jobs.results.containsKey(id)) throw JOBS_ID_EXISTS_X.get(info, id);
        jobs.unfinish(id);
        jc().id(id);
      } else {
        id = jc().id();
      }
      if(cache) {
        // check if too many query results are cached
        if(jobs.results.size() >= JobPool.MAX_CACHED) {
          throw JOBS_OVERFLOW2_X.get(info, JobPool.MAX_CACHED);
        }
        jobs.results.put(id, result);
      }

      // create and schedule job task
      final QueryJobTask qjt = new QueryJobTask(this, jobs, delay, interval, cron, first, duration);
      jobs.tasks.put(id, qjt);
      if(!qjt.schedule()) {
        // a job that was never scheduled must leave no trace of its ID
        jobs.tasks.remove(id);
        jobs.removeResult(id);
        throw JOBS_CLOSED.get(info);
      }
    }
  }

  /**
   * Converts the specified start/end time to an item.
   * @param string start (integer, dayTimeDuration, dateTime, time); can be {@code null}
   * @param info input info (can be {@code null})
   * @return item or {@code null}
   * @throws QueryException query exception
   */
  public static Item toTime(final String string, final InputInfo info) throws QueryException {
    // undefined
    if(string == null || string.isEmpty()) return null;
    // integer
    if(string.matches("^\\d+$")) return Itr.get(Itr.parse(token(string), info));
    // dayTimeDuration
    if(string.startsWith("P") || string.startsWith("-P")) return new DTDur(token(string), info);
    // time (a dateTime starts with a year of four or more digits)
    if(string.length() > 2 && string.charAt(2) == ':') return new Tim(token(string), info);
    // dateTime
    return new Dtm(token(string), BasicType.DATE_TIME, info);
  }

  /**
   * Parses a cron expression.
   * @param string cron expression
   * @param info input info (can be {@code null})
   * @return cron expression
   * @throws QueryException query exception
   */
  public static Cron toCron(final String string, final InputInfo info) throws QueryException {
    try {
      return new Cron(string);
    } catch(final BaseXException ex) {
      throw JOBS_CRON_X_X.get(info, string, ex.getLocalizedMessage()).cause(ex);
    }
  }

  /**
   * Returns the bindings for a query.
   * @return bindings
   */
  public HashMap<String, Value> bindings() {
    return job.bindings;
  }

  /**
   * Returns a delay.
   * @param start start (integer, dayTimeDuration, dateTime, time)
   * @param min minimum time
   * @param info input info (can be {@code null})
   * @return milliseconds to wait
   * @throws QueryException query exception
   */
  private static long toDelay(final Item start, final long min, final InputInfo info)
      throws QueryException {

    final QueryDateTime qdt = new QueryDateTime();
    // time (minutes past the hour)
    if(start instanceof final Itr itr) {
      long ms = itr.itr() * 60000;
      ms -= qdt.time.daySeconds(qdt.zone).multiply(Dec.BD_1000).longValue();
      while(ms <= min) ms += 3600000;
      return ms;
    }
    // dayTimeDuration: relative offset from now, i.e. a real-time delay
    if(start instanceof final DTDur dur) return dur.ms(info);
    // absolute wall-clock target: reproject the delta through the time zone so DST is respected
    long ms;
    if(start instanceof final Dtm dtm) {
      ms = new DTDur(dtm, qdt.datm, null, info).ms(info);
    } else {
      ms = new DTDur((Tim) start, qdt.time, null, info).ms(info);
      while(ms <= min) ms += 86400000;
    }
    final ZoneId zone = ZoneId.systemDefault();
    final Instant now = Instant.now();
    final LocalDateTime target = LocalDateTime.ofInstant(now, zone).plus(Duration.ofMillis(ms));
    return Duration.between(now, target.atZone(zone).toInstant()).toMillis();
  }

  /**
   * Removes the job from the task list as soon as it has been activated.
   */
  void remove() {
    remove = true;
  }

  /**
   * Starts the job if it is not currently running.
   */
  void startIfNotRunning() {
    if(running.compareAndSet(false, true)) jc().context.jobs.execute(this);
  }

  /**
   * Discards a stopped job and logs it if it was never started.
   * @return {@code true} if the job is not running and can be dropped from the task list
   */
  boolean discard() {
    // a pending run concludes the job and removes it from the task list
    remove = true;
    if(!running.compareAndSet(false, true)) return false;
    final String log = started ? null : log();
    if(log != null) {
      final Context ctx = jc().context;
      ctx.log.write(LogType.REQUEST, log, null, address(), ctx);
      ctx.log.write(LogType.ERROR, Text.INTERRUPTED, null, address(), ctx);
    }
    return true;
  }

  /**
   * Returns the log string.
   * @return log string (can be {@code null})
   */
  private String log() {
    final String log = job.options.get(JobOptions.LOG);
    return log == null || log.isEmpty() ? null : log;
  }

  /**
   * Returns the address of the job's log entries.
   * @return address
   */
  private String address() {
    return "JOB:" + jc().id();
  }

  @Override
  public void run() {
    started = true;
    // clear a possibly stale interrupt status
    Thread.interrupted();
    final JobContext jc = jc();
    final String id = jc.id();
    final Context ctx = jc.context;
    try {
      result.init();

      final JobOptions opts = job.options;
      final boolean cache = opts.get(JobOptions.CACHE) == Boolean.TRUE;

      final String log = log();
      if(log != null) ctx.log.write(LogType.REQUEST, log, null, address(), ctx);

      final Performance perf = new Performance();
      final QueryInfo qi = opts.get(JobOptions.INFO) ? new QueryInfo(ctx, true) : null;
      qp = new QueryProcessor(job.query, null, ctx, qi, perm, job.queryOptions);
      // the base URI was resolved when the job was created
      final String uri = opts.get(JobOptions.BASE_URI);
      qp.sc.baseURI(uri != null && uri.isEmpty() ? "./" : uri, true);
      qp.sc.modulePath = job.path;
      // modules of the calling application are resolved as they were for the caller.
      // only unscheduled jobs have a resolver; they run once, so it can be released
      if(job.resolver != null) {
        qp.uriResolver(job.resolver);
        job.resolver = null;
      }
      boolean registered = false;
      long items = 0;
      try {
        // the job may have been stopped before its execution started
        checkStop();
        // parse, push and register query. order is important!
        if(job.function != null) {
          qp.assign(job.function, job.args);
          // a function job is not repeated: release the compiled body and its arguments
          job.function = null;
          job.args = null;
        } else {
          for(final Entry<String, Value> binding : job.bindings.entrySet()) {
            final String key = binding.getKey();
            final Value value = binding.getValue();
            if(key.isEmpty()) qp.context(value);
            else qp.variable(key, value);
          }
          qp.parse();
        }
        updating = qp.updating;
        qp.compile();
        result.time = perf.nanoRuntime();

        // fail if the job needs locks that are not read-locked by the callers waiting for it
        if(jc.locks.inherited()) {
          qp.addLocks();
          final Locks required = qp.jc().locks.finish(ctx);
          if(jc.locks.deadlocks(required)) throw JOBS_DEADLOCK_X.get(info, required);
        }

        // register job
        pushJob(qp);
        registered = true;
        register(ctx);
        // reset timer
        perf.nanoRuntime();
        // limit memory consumption
        final long mb = opts.get(JobOptions.MEMORY);
        if(mb != 0) ctx.jobs.watchMemory(this, mb);
        // limit execution time
        final long ms = ((ANum) opts.get(JobOptions.TIMEOUT)).dec(info).
            multiply(BigDecimal.valueOf(1000)).longValue();
        if(ms > 0) startTimeout(ctx, ms);
        if(remove) ctx.jobs.tasks.remove(id);

        // retrieve result; if it is passed on, serialize it or copy nodes of updatable databases
        final Value value = qp.value();
        items = value.size();
        if(!cache && notify == null) {
          // the result is discarded: load lazy items to raise their errors, then release it
          value.cache(false, null);
          result.value = Empty.VALUE;
        } else if(opts.get(JobOptions.SERIALIZER) instanceof final SerializerOptions sopts) {
          final byte[] bytes = Serializer.serialize(value.iter(), sopts, SERPARAM_X, null, qp.qc);
          // binary items are output as raw bytes by the BaseX method
          final boolean raw = value instanceof Bin && sopts.yes(SerializerOptions.BINARY) &&
              sopts.get(SerializerOptions.METHOD) == SerialMethod.BASEX;
          result.value = raw ? B64.get(bytes) : Str.get(bytes);
        } else {
          result.value = value.materialize(TransferVisitor.unshared(ctx), null, qp.qc);
        }
      } catch(final JobException ex) {
        // query was interrupted: report exceeded limits, discard result of a stopped query
        Util.debug(ex);
        final QueryError error = state == JobState.TIMEOUT ? XQUERY_TIMEOUT :
          state == JobState.MEMORY ? XQUERY_MEMORY : null;
        if(error != null) result.exception = error.get(info);
        else ctx.jobs.removeResult(id);
      } catch(final QueryException ex) {
        // if the error is passed on, copy nodes of updatable databases in its value
        result.exception = cache || notify != null ?
          ex.materialize(TransferVisitor.unshared(ctx), qp.qc) : ex;
      } catch(final Throwable ex) {
        result.exception = XQUERY_UNEXPECTED_X.get(null, ex);
      } finally {
        // stop watching before the state is updated, so that a finished job is never stopped
        ctx.jobs.unwatchMemory(this);

        // collect query information before the job is marked as finished
        if(qi != null && qp != null) {
          try {
            result.info = qi.toMap(qp, items, jc.locks);
          } catch(final QueryException | RuntimeException ex) {
            // the information is dropped; it must not replace the outcome or skip the release
            Util.debug(ex);
          }
        }

        // the state is reset below, as the job may be repeated
        final JobState outcome = outcome();
        // no measurement if the job failed to start
        if(registered) result.time += perf.nanoRuntime();
        // an empty result is dropped, unless query information is attached to it
        if(result.value != null && result.value.isEmpty() && result.info == null)
          ctx.jobs.removeResult(id);
        // a last run is listed for a while; before unregistering, so that no removal is undone
        if(remove && outcome != JobState.STOPPED && !ctx.jobs.results.containsKey(id)) {
          ctx.jobs.finish(JobSnapshot.get(jc, outcome, result.time / 1000000));
        }
        try {
          // close and invalidate query after result has been assigned. order is important!
          if(cache) {
            ctx.jobs.scheduleResult(id);
            state(JobState.CACHED);
          } else {
            state(JobState.SCHEDULED);
          }

          // log before unregistering, so that the entry exists when job:wait returns;
          // errors that cannot be retrieved are always logged
          final QueryException ex = result.exception;
          if(log != null || ex != null && !cache && notify == null) {
            final String error = ex != null ? ex.getMessage() :
              outcome == JobState.STOPPED ? Text.INTERRUPTED : null;
            final LogType type = error != null ? LogType.ERROR : LogType.OK;
            if(registered) ctx.log.write(type, error, result.time, address(), ctx);
            else ctx.log.write(type, error, perf, address(), ctx);
          }

          if(qp != null) {
            qp.close();
            if(registered) {
              unregister(ctx);
              popJob();
            }
            qp = null;
          }
        } finally {
          // invalidate performance measurements
          jc.performance = null;

          ctx.jobs.notifyChange();
          if(notify != null) notify.accept(result);
        }
      }
    } finally {
      running.set(false);
      // the final tick may have been rejected while the job was still running
      if(remove && ctx.jobs.tasks.remove(id) != null) ctx.jobs.notifyChange();
    }
  }

  @Override
  public void addLocks() {
    qp.addLocks();
  }

  @Override
  public String toString() {
    return job.simple ? job.query : job.options.get(JobOptions.BASE_URI);
  }
}
