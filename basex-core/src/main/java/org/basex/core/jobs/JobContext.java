package org.basex.core.jobs;

import java.util.concurrent.atomic.*;
import java.util.regex.*;

import org.basex.core.*;
import org.basex.core.locks.*;
import org.basex.query.*;
import org.basex.query.debug.*;
import org.basex.util.*;

/**
 * Job context.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class JobContext {
  /** Prints trace output to standard error. */
  private static final QueryTracer TRACER = new QueryTracer() {
    @Override
    public void printTrace(final String message) {
      Util.errln(message);
    }

    @Override
    public boolean cacheTrace() {
      return false;
    }
  };

  /** Job prefix. */
  static final String PREFIX = "job";
  /** Pattern for generated job IDs. */
  private static final Pattern GENERATED = Pattern.compile(PREFIX + "\\d+");
  /** Query ID. */
  private static final AtomicLong JOBID = new AtomicLong(-1);

  /** Registered locks. */
  public final Locks locks = new Locks();
  /** Time of creation. */
  public final long time = System.currentTimeMillis();

  /** Performance measurements. */
  public Performance performance;
  /** Debug session (can be {@code null}). */
  public DebugSession debug;
  /** Database context (can be {@code null}). */
  public Context context;
  /** Indicates if the root job is listed for a while after it has finished. */
  public boolean listed;
  /** Root job. */
  private final Job job;
  /** Job ID. Will be set while job is registered (can be {@code null}). */
  private String id;
  /** Job name (can be {@code null}). */
  private String tp;
  /** Job description (can be {@code null}). */
  private String desc;

  /**
   * Constructor.
   * @param job job
   */
  JobContext(final Job job) {
    this.job = job;
  }

  /**
   * Indicates if the specified ID has the format of a generated job ID.
   * @param id ID
   * @return result of check
   */
  static boolean generated(final String id) {
    return GENERATED.matcher(id).matches();
  }

  /**
   * Sets a custom ID.
   * @param string custom ID string
   */
  public void id(final String string) {
    id = string;
  }

  /**
   * Returns the ID of the root job.
   * @return ID
   */
  public String id() {
    if(id == null) id = PREFIX + JOBID.updateAndGet(i -> Math.max(0, i + 1));
    return id;
  }

  /**
   * Sets a job type.
   * @param type type
   */
  public void type(final String type) {
    tp = type;
  }

  /**
   * Sets a job description.
   * @param description description
   */
  public void description(final String description) {
    desc = description;
  }

  /**
   * Returns the job type.
   * @return type
   */
  public String type() {
    return tp != null ? tp : Util.className(job);
  }

  /**
   * Returns the query tracer.
   * @return query tracer
   */
  public QueryTracer tracer() {
    if(context != null) {
      final QueryTracer qt = (QueryTracer) context.getExternal(QueryTracer.class);
      if(qt != null) return qt;
    }
    return TRACER;
  }

  @Override
  public String toString() {
    return desc != null ? desc : job.toString();
  }
}
