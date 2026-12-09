package org.basex.query.func.job;

import org.basex.core.*;
import org.basex.core.jobs.*;
import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.seq.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class JobExecute extends JobEval {
  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final EvalOptions options = new EvalOptions();
    options.set(JobOptions.CACHE, true);

    final String id = eval(options, qc).toJava();

    // wait for result; stop process if child process is stopped
    final JobPool pool = qc.context.jobs;
    try {
      pool.await(qc, () -> {
        if(pool.tasks.containsKey(id)) return false;
        final Job job = pool.active.get(id);
        if(job != null && job.outcome() == JobState.STOPPED) {
          throw new JobException(Text.INTERRUPTED);
        }
        return job == null;
      });
    } catch(final JobException ex) {
      // stop child process if process is stopped
      pool.remove(id);
      throw ex;
    }

    final QueryJobResult result = pool.removeResult(id);
    return result != null ? result.get() : Empty.VALUE;
  }

  @Override
  boolean synchronous() {
    return true;
  }
}
