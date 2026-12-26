package org.basex.query;

import org.basex.core.locks.*;
import org.basex.query.scope.*;

/**
 * Computes the locks of a query.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class QueryLocking {
  /** Private constructor. */
  private QueryLocking() { }

  /**
   * Adds the locks of a query.
   * @param qc query context
   * @param jobLocks locks to be extended
   */
  static void add(final QueryContext qc, final Locks jobLocks) {
    final LockVisitor visitor = new LockVisitor(jobLocks, qc);

    // locks in main module (can be null if parsing failed)
    boolean local = qc.code.main == null || qc.code.main.visit(visitor);
    // thesaurus databases of the full-text options in the prologs
    if(local && qc.code.main != null) local = qc.code.main.sc.acceptFTOpt(visitor);
    for(final LibraryModule lib : qc.modules.libraries()) {
      if(local) local = lib.sc.acceptFTOpt(visitor);
    }
    // locks in context expression
    if(local && qc.code.ctxValue != null) {
      // check if scope may still be overwritten by dynamic context
      if(!qc.code.finalCtx) jobLocks.reads.add(Locking.CONTEXT);
      visitor.resetFocus();
      local = qc.code.ctxValue.visit(visitor);
    }
    // custom locks of the query
    final LockList list = qc.updating ? jobLocks.writes : jobLocks.reads;
    if(local) {
      list.add(qc.code.locks);
    } else {
      // global locking, referenced databases cannot be determined statically
      list.addGlobal();
    }
    visitor.finish();
  }

  /**
   * Returns the locks of a query.
   * @param qc query context
   * @return locks
   */
  static Locks get(final QueryContext qc) {
    final Locks locks = new Locks();
    add(qc, locks);
    return locks.finish(qc.context);
  }
}
