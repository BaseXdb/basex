package org.basex.query.func.unit;

import static org.basex.query.func.unit.Constants.*;

import java.io.*;
import java.util.*;

import org.basex.core.*;
import org.basex.core.jobs.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.QueryInfo.*;
import org.basex.query.value.node.*;
import org.basex.util.*;

/**
 * XQUnit tests: Testing multiple modules.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Suite {
  /** Failures. */
  public int failures;
  /** Errors. */
  public int errors;
  /** Skipped. */
  public int skipped;
  /** Tests. */
  public int tests;
  /** Results of the tests and profiled function calls. */
  public final ArrayList<Remark> remarks = new ArrayList<>();
  /** Differences between expected and returned values. */
  public final ArrayList<Difference> differences = new ArrayList<>();

  /**
   * Tests all test functions in the specified path.
   * @param root path to test modules
   * @param ctx database context
   * @param job calling job
   * @return resulting value
   * @throws IOException I/O exception
   */
  public FNode test(final IOFile root, final Context ctx, final Job job) throws IOException {
    final ArrayList<IOFile> files = new ArrayList<>();

    final Performance perf = new Performance();
    final FBuilder suites = FElem.build(Q_TESTSUITES);
    final QueryInfo qi = new QueryInfo(ctx, false);
    if(root.isDir()) {
      for(final String path : root.descendants().sort()) {
        final IOFile file = new IOFile(root, path);
        if(file.hasSuffix(IO.XQSUFFIXES)) files.add(file);
      }
    } else {
      files.add(root);
    }

    // imported modules are shared by all files
    try(SharedModules shared = files.size() > 1 && ctx.queryCache.enabled() ?
      new SharedModules(ctx) : null) {
      for(final IOFile file : files) {
        final Unit unit = new Unit(file, ctx, job, qi);
        unit.test(suites, shared);
        errors += unit.errors;
        failures += unit.failures;
        skipped += unit.skipped;
        tests += unit.tests;
        remarks.addAll(unit.remarks);
        differences.addAll(unit.differences);
      }
    }
    remarks.addAll(qi.profile.remarks());
    return suites.attr(Q_TIME, Unit.time(perf)).finish();
  }
}
