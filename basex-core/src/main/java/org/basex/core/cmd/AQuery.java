package org.basex.core.cmd;

import static org.basex.core.Text.*;
import static org.basex.query.QueryError.*;

import java.io.*;
import java.util.*;
import java.util.Map.*;

import org.basex.core.*;
import org.basex.core.MainOptions.*;
import org.basex.core.jobs.*;
import org.basex.core.parse.*;
import org.basex.core.users.*;
import org.basex.io.out.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.iter.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * Abstract class for database queries.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class AQuery extends Command {
  /** External variable bindings. */
  protected final HashMap<String, Entry<Object, String>> bindings = new HashMap<>();

  /** Query string. */
  private final String query;
  /** Query processor (can be {@code null}). */
  private QueryProcessor qp;
  /** Query info (can be {@code null}). */
  private QueryInfo info;
  /** Sections of the query information (can be {@code null}). */
  private QueryInfo.Sections sections;
  /** Error message (can be {@code null}). */
  private String message;
  /** Stage at which the query plan is serialized ({@code NONE} once it has been serialized). */
  private PlanStage planStage = PlanStage.NONE;
  /** Maximum number of results (ignored if negative). */
  private int maxResults = -1;
  /** Report reasons for missing index access. */
  private boolean explain;
  /** Collect remarks on all optimizations. */
  private boolean detailed;
  /** Indicates if the query has performed updates. */
  private boolean updated;

  /**
   * Protected constructor.
   * @param openDB requires opened database
   * @param arg argument
   * @param query query string (can be identical to argument)
   */
  AQuery(final boolean openDB, final String arg, final String query) {
    super(Perm.NONE, openDB, arg);
    this.query = query;
  }

  @Override
  protected boolean run() {
    final boolean queryinfo = options.get(MainOptions.QUERYINFO);
    String error = null;
    // the output stream may be shared by several commands
    final long start = out.size();
    long hits = 0;
    if(exception != null) {
      error = Util.message(exception);
    } else {
      try {
        final boolean runquery = options.get(MainOptions.RUNQUERY);
        final boolean serialize = options.get(MainOptions.SERIALIZE);
        final int runs = Math.max(1, options.get(MainOptions.RUNS));
        for(int r = 0; r < runs; r++) {
          // reuse existing processor instance
          if(r != 0) {
            qp = null;
            popJob();
          }
          init(context);

          qp.optimize();
          queryPlan(PlanStage.OPTIMIZED);
          if(!runquery) continue;

          final PrintOutput po = r == 0 && serialize ? out : new NullOutput();
          try(Serializer ser = qp.serializer(po)) {
            if(maxResults >= 0) {
              qp.cache(this, maxResults);
              hits = result.size();
              result.serialize(ser);
              if(exception instanceof final QueryException ex) throw ex;
              if(exception instanceof final JobException ex) throw ex;
            } else {
              hits = 0;
              final Iter iter = new ResultIter(qp.iter());
              for(Item item; (item = iter.next()) != null;) {
                ser.serialize(item);
                ++hits;
                checkStop();
              }
            }
          }
          qp.close();
        }
      } catch(final QueryException | JobException | IOException ex) {
        exception = ex;
        error = Util.message(ex);
      } catch(final StackOverflowError ex) {
        Util.debug(ex);
        error = BASEX_OVERFLOW.message();
      } catch(final RuntimeException ex) {
        exception = ex;
      } finally {
        // close processor after exceptions
        if(qp != null) qp.close();
      }
    }
    // add query plan, if not done yet
    queryPlan(planStage);
    // the info string and the info view are based on the same sections
    sections = info.toSections(qp, out.size() - start, hits, jc().locks);
    info(info.toString(qp, sections, error == null));
    message = error != null ? error : exception != null ? Util.message(exception) : null;

    // release the processor: the commands of a script stay referenced until the script has finished
    if(qp != null) {
      updated = qp.updates() != 0;
      popJob(qp);
      qp = null;
    }

    // error
    if(error != null) return error(queryinfo ?
        info() + Strings.titleCase(QueryInfo.ERROR) + COL + NL + error : error);
    // critical error
    if(exception instanceof final RuntimeException ex) throw ex;
    // success
    return true;
  }

  /**
   * Enforces a maximum number of query results. This method is only required by the GUI.
   * @param max maximum number of results (ignored if negative)
   */
  public final void maxResults(final int max) {
    maxResults = max;
  }

  /**
   * Reports reasons for missing index access (only required by the GUI).
   * @param all collect remarks on all optimizations
   */
  public final void explain(final boolean all) {
    explain = true;
    detailed = all;
  }

  @Override
  public final Command copy(final Context ctx) {
    // the limit for the number of results is not adopted
    final AQuery copy = new XQuery(query);
    copy.bindings.putAll(bindings);
    return copy.baseURI(uri);
  }

  /**
   * Returns the serialization parameters.
   * @param ctx context
   * @return serialization parameters
   */
  public final String parameters(final Context ctx) {
    try {
      init(ctx);
      return qp.qc.parameters().toString();
    } catch(final QueryException ex) {
      error(ex);
    }
    return SerializerMode.DEFAULT.get().toString();
  }

  @Override
  public final boolean updating(final Context ctx) {
    try {
      init(ctx);
      return qp.updating;
    } catch(final QueryException | JobException ex) {
      qp.close();
      exception = ex;
      return false;
    } catch(final RuntimeException ex) {
      qp.close();
      exception = ex;
      throw ex;
    }
  }

  @Override
  public final boolean updated(final Context ctx) {
    return updated;
  }

  @Override
  public final void addLocks() {
    qp.addLocks();
  }

  @Override
  public final void build(final CmdBuilder cb) {
    cb.init().add(0);
  }

  @Override
  public final boolean stoppable() {
    return true;
  }

  /**
   * Returns the sections of the query information.
   * @return sections (can be {@code null})
   */
  public final QueryInfo.Sections sections() {
    return sections;
  }

  /**
   * Returns the remarks of the optimizer and the profiled function calls.
   * @return remarks
   */
  public final ArrayList<QueryInfo.Remark> remarks() {
    if(info == null) return new ArrayList<>();
    // details of the optimizer are returned last
    final ArrayList<QueryInfo.Remark> remarks = info.profile.remarks();
    remarks.addAll(info.remarks());
    return remarks;
  }

  /**
   * Returns the error message of a failed query.
   * @return message (can be {@code null})
   */
  public final String message() {
    return message;
  }

  /**
   * Initializes the query processor.
   * @param ctx database context
   * @throws QueryException query exception
   */
  private void init(final Context ctx) throws QueryException {
    if(qp != null) return;

    if(info == null) {
      info = new QueryInfo(ctx);
      planStage = ctx.options.planStage();
    } else {
      info.reset();
    }
    if(explain) info.explain = true;
    info.detailed = detailed;

    qp = pushJob(new QueryProcessor(query, uri, ctx, info));
    qp.qc.globalBindings = true;

    for(final Entry<String, Entry<Object, String>> entry : bindings.entrySet()) {
      final Entry<Object, String> value = entry.getValue();
      qp.variable(entry.getKey(), value.getKey(), value.getValue());
    }
    qp.parse();
    queryPlan(PlanStage.PARSED);
    qp.compile();
    queryPlan(PlanStage.COMPILED);
  }

  /**
   * Generates a query plan if the specified stage has been requested.
   * @param stage reached stage
   */
  private void queryPlan(final PlanStage stage) {
    if(planStage != PlanStage.NONE && stage == planStage) {
      final String xml = info.planInfo(qp);
      if(!xml.isEmpty()) {
        info(xml);
        planStage = PlanStage.NONE;
      }
    }
  }
}
