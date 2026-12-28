package org.basex.query.func.unit;

import static org.basex.query.QueryError.*;
import static org.basex.query.ann.Annotation.*;
import static org.basex.query.func.unit.Constants.*;
import static org.basex.util.Token.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.stream.*;

import org.basex.core.*;
import org.basex.core.jobs.*;
import org.basex.data.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.QueryInfo.*;
import org.basex.query.ann.*;
import org.basex.query.func.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * XQUnit tests: Testing single modules.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class Unit {
  /** Database context. */
  private final Context ctx;
  /** File. */
  private final IOFile file;
  /** Parent job. */
  private final Job job;
  /** Query info, shared by all evaluated functions. */
  private final QueryInfo qi;

  /** Query string. */
  private String input;
  /** Template whose code is copied for each evaluated function (can be {@code null}). */
  private QueryTemplate template;
  /** Files the template is based on. */
  private ModuleFiles files;
  /** Currently processed function (can be {@code null}). */
  private StaticFunc current;

  /** Failures. */
  int failures;
  /** Errors. */
  int errors;
  /** Skipped. */
  int skipped;
  /** Tests. */
  int tests;
  /** Results of the tests. */
  final ArrayList<Remark> remarks = new ArrayList<>();
  /** Differences between expected and returned values. */
  final ArrayList<Difference> differences = new ArrayList<>();

  /**
   * Constructor.
   * @param file file
   * @param ctx database context
   * @param job job
   * @param qi query info, shared by all evaluated functions
   */
  Unit(final IOFile file, final Context ctx, final Job job, final QueryInfo qi) {
    this.file = file;
    this.ctx = ctx;
    this.job = job;
    this.qi = qi;
  }

  /**
   * Runs all tests.
   * @param suites root element
   * @param shared shared library modules (can be {@code null})
   * @throws IOException I/O exception
   */
  public void test(final FBuilder suites, final SharedModules shared) throws IOException {
    final FBuilder suite = FElem.build(Q_TESTSUITE).attr(Q_NAME, file.url());
    final ArrayList<StaticFunc> beforeModule = new ArrayList<>(0);
    final ArrayList<StaticFunc> afterModule = new ArrayList<>(0);
    final ArrayList<StaticFunc> before = new ArrayList<>(0);
    final ArrayList<StaticFunc> after = new ArrayList<>(0);
    final ArrayList<QNm> beforeFilter = new ArrayList<>();
    final ArrayList<QNm> afterFilter = new ArrayList<>();
    final ArrayList<StaticFunc> test = new ArrayList<>(0);
    final Performance perf = new Performance();

    input = file.readString();
    try(QueryContext qc = parse(shared)) {
      // functions are also reported if no tests are run
      if(qc.option(MainOptions.PROFILE)) qc.funcs.profile(qi.profile);

      // loop through all functions
      for(final StaticFunc sf : qc.funcs) {
        // find Unit annotations
        final AnnList anns = sf.anns;
        boolean unit = false;
        for(final Ann ann : anns) {
          final Annotation ad = ann.definition;
          unit = unit || ad != null && eq(ad.name.uri(), QueryText.UNIT_URI);
        }
        if(!unit) continue;

        // Unit function:
        if(anns.contains(PRIVATE)) throw UNIT_PRIVATE_X.get(null, sf.name.local());
        if(sf.arity() > 0) throw UNIT_NOARGS_X.get(null, sf.name.local());

        if(anns.contains(_UNIT_BEFORE_MODULE)) beforeModule.add(sf);
        if(anns.contains(_UNIT_AFTER_MODULE)) afterModule.add(sf);
        final Ann b = anns.get(_UNIT_BEFORE);
        if(b != null) {
          before.add(sf);
          beforeFilter.add(name(sf, b));
        }
        final Ann a = anns.get(_UNIT_AFTER);
        if(a != null) {
          after.add(sf);
          afterFilter.add(name(sf, a));
        }
        if(anns.contains(_UNIT_TEST)) test.add(sf);
      }

      // the code is compiled once for all unit functions
      template = QueryTemplate.create(qc, job, Stream.of(beforeModule, afterModule, before, after,
          test).flatMap(List::stream).toList());

      // call initializing functions before first test
      for(final StaticFunc sf : beforeModule) eval(sf, 0);

      for(final StaticFunc sf : test) {
        // check arguments
        final AnnList anns = sf.anns;
        final Ann ann = anns.get(_UNIT_TEST);
        final Value value = ann.value();
        final long vs = value.size();

        // expected error codes
        QNm[] codes = null;
        if(vs >= 2 && eq(Q_EXPECTED.string(), value.itemAt(0).string(null))) {
          codes = new QNm[(int) vs - 1];
          for(int c = 1; c < vs; c++) {
            codes[c - 1] = QNm.parse(value.itemAt(c).string(null), QueryText.ERROR_URI, sf.info);
          }
        } else if(vs != 0) {
          throw BASEX_ANN2_X_X.get(ann.info, ann, arity(arguments(vs), 0));
        }

        // optional timeout (annotated in seconds, converted to milliseconds)
        final Ann to = anns.get(_UNIT_TIMEOUT);
        final double seconds = to == null ? 0 : ((ANum) to.value().itemAt(0)).dbl();
        final long timeout = seconds > 0 ? (long) (seconds * 1000) : 0;

        final FBuilder testcase = FElem.build(Q_TESTCASE).attr(Q_NAME, sf.name.local());
        tests++;

        final Performance perf2 = new Performance();
        final Ann ignore = anns.get(_UNIT_IGNORE);
        if(ignore == null) {
          try {
            // call functions marked with "before"
            int l = before.size();
            for(int i = 0; i < l; i++) {
              final QNm name = beforeFilter.get(i);
              if(name == null || name.eq(sf.name)) eval(before.get(i), 0);
            }
            // call function
            eval(sf, timeout);
            // call functions marked with "after"
            l = after.size();
            for(int i = 0; i < l; i++) {
              final QNm name = afterFilter.get(i);
              if(name == null || name.eq(sf.name)) eval(after.get(i), 0);
            }

            if(codes != null) {
              failures++;
              final TokenBuilder tb = new TokenBuilder();
              for(final QNm code : codes) tb.add(tb.isEmpty() ? "" : ", ").add(code.prefixId());
              final byte[] expected = tb.finish();
              testcase.node(FElem.build(Q_FAILURE).node(FElem.build(Q_EXPECTED).text(expected)));
              remark(sf.info, string(expected) + " expected.", Severity.ERROR);
            } else {
              remark(sf.info, Text.OK, Severity.OK);
            }
          } catch(final QueryException ex) {
            final boolean error = !expected(codes, ex.qname());
            if(error) addError(ex, testcase);
            if(error && ex instanceof final UnitException ue)
              differences.add(new Difference(string(sf.name.prefixString()), ue));
            final String message = error ? ex.getLocalizedMessage() : Text.OK;
            remark(sf.info, message, error ? Severity.ERROR : Severity.OK);
            if(error && !sf.info.equals(ex.info())) remark(ex.info(), message, Severity.ERROR);
          }
        } else {
          // skip test
          final Value ignored = ignore.value();
          testcase.attr(Q_SKIPPED, ignored.isEmpty() ? EMPTY : ignored.itemAt(0).string(null));
          skipped++;
        }
        suite.node(testcase.attr(Q_TIME, time(perf2)));
      }

      // run finalizing tests
      for(final StaticFunc sf : afterModule) eval(sf, 0);
    } catch(final QueryException ex) {
      remark(ex.info(), ex.getLocalizedMessage(), Severity.ERROR);
      if(current == null) {
        // handle errors caused by parsing or compilation
        addError(ex, suite);
      } else {
        // handle errors caused by initializing or finalizing unit functions
        final FBuilder init = FElem.build(Q_TESTINIT).attr(Q_NAME, current.name.local()).
            attr(Q_TIME, time(perf));
        addError(ex, init);
        suite.node(init);
      }
    } finally {
      if(template != null) template.close();
    }

    if(!suite.isEmpty()) {
      suites.node(suite.attr(Q_TIME, time(perf)).attr(Q_TESTS, tests).attr(Q_FAILURES, failures).
        attr(Q_ERRORS, errors).attr(Q_SKIPPED, skipped));
    }
  }

  /**
   * Parses the module, whose code is only copied, but neither compiled nor evaluated.
   * @param shared shared library modules (can be {@code null})
   * @return query context
   * @throws QueryException query exception
   */
  private QueryContext parse(final SharedModules shared) throws QueryException {
    files = new ModuleFiles(ctx.queryCache);
    final QueryContext qc = new QueryContext(ctx, null, qi);
    boolean success = false;
    try {
      qc.modules.files = files;
      qc.modules.shared = shared;
      qc.parse(input, file.path());
      files.add(qc);
      // shared modules may have been changed by a unit function
      success = !qc.code.shared || QueryTemplate.deferrable(qc) && files.current(file);
    } catch(final QueryException ex) {
      if(!qc.code.shared) throw ex;
      Util.debug(ex);
    } finally {
      if(!success) qc.close();
    }
    return success ? qc : parse(null);
  }

  /**
   * Adds the result of a test.
   * @param info position in the code (can be {@code null})
   * @param message message
   * @param severity severity
   */
  private void remark(final InputInfo info, final String message, final Severity severity) {
    if(info != null) remarks.add(new Remark(info, message, severity));
  }

  /**
   * Returns an annotation argument as QName.
   * @param sf static function
   * @param ann annotation
   * @return QName or {@code null}
   * @throws QueryException query exception
   */
  private static QNm name(final StaticFunc sf, final Ann ann) throws QueryException {
    final Value value = ann.value();
    if(!value.isEmpty()) {
      final byte[] name = value.itemAt(0).string(null);
      if(name.length != 0) return QNm.parse(name, sf.name.uri(), sf.info);
    }
    return null;
  }

  /**
   * Adds an error element to the specified test case.
   * @param ex exception
   * @param testcase testcase element
   */
  private void addError(final QueryException ex, final FBuilder testcase) {
    final QNm name = ex.qname();
    final FBuilder error;
    final boolean fail = UNIT_FAIL.eq(name);
    if(fail) {
      failures++;
      error = FElem.build(Q_FAILURE);
    } else {
      errors++;
      error = FElem.build(Q_ERROR);
    }
    error.attr(Q_LINE, ex.line()).attr(Q_COLUMN, ex.column());
    final String url = IO.get(ex.path()).url();
    if(!file.url().equals(url)) error.attr(Q_URI, url);

    if(ex instanceof final UnitException ue) {
      // unit exception: add expected and returned values
      error.node(element(ue.returned, ue.returnedType, Q_RETURNED, ue.count));
      error.node(element(ue.expected, ue.expectedType, Q_EXPECTED, ue.count));
    } else if(!fail) {
      // exception other than failure: add type
      error.attr(Q_TYPE, name.prefixId(QueryText.ERROR_URI));
    }

    // add info
    final Value value = ex.value();
    if(value != null && value.size() == 1) {
      error.node(element((Item) value, null, Q_INFO, -1));
    } else {
      // otherwise, add error message
      error.node(FElem.build(Q_INFO).text(ex.getLocalizedMessage()));
    }
    testcase.node(error);
  }

  /**
   * Checks if a raised error matches one of the expected error codes.
   * @param codes expected error codes (can be {@code null})
   * @param name raised error code
   * @return result of check
   */
  private static boolean expected(final QNm[] codes, final QNm name) {
    if(codes == null) return false;
    for(final QNm code : codes) {
      if(code.eq(name)) return true;
    }
    return false;
  }

  /**
   * Creates a new element.
   * @param item item, returned by {@link #report} (can be {@code null})
   * @param type type of the original item (can be {@code null})
   * @param name name (expected/returned)
   * @param count item count (ignored if {@code -1})
   * @return element
   */
  private static FBuilder element(final Item item, final Type type, final QNm name,
      final int count) {
    final FBuilder elem = FElem.build(name);
    if(item != null) {
      if(item instanceof final XNode node) {
        elem.node(node);
      } else {
        elem.text(text(item));
      }
      if(count != -1) elem.attr(Q_ITEM, count).attr(Q_TYPE, type);
    }
    return elem;
  }

  /**
   * Returns a node copy or the string representation of an item for the test report.
   * @param item item
   * @param test test for nodes that can be shared
   * @param qc query context
   * @return node or string
   * @throws QueryException query exception
   */
  static Item report(final Item item, final Predicate<Data> test, final QueryContext qc)
      throws QueryException {
    return item instanceof final XNode node ? node.materialize(test, null, qc) :
      Str.get(text(item));
  }

  /**
   * Returns the string value or, if it does not exist, the string representation of an item.
   * @param item item
   * @return string
   */
  private static byte[] text(final Item item) {
    try {
      return item.string(null);
    } catch(final QueryException ex) {
      Util.debug(ex);
      return token(item.toErrorString());
    }
  }

  /**
   * Evaluates a function.
   * @param func function to evaluate
   * @param timeout timeout in milliseconds (ignored if not positive)
   * @throws QueryException query exception
   */
  private void eval(final StaticFunc func, final long timeout) throws QueryException {
    current = func;

    ScheduledFuture<?> timer = null;
    try(QueryContext qc = job.pushJob(new QueryContext(ctx, null, qi))) {
      if(timeout > 0) timer = ctx.jobs.schedule(qc::timeout, timeout);
      try {
        // imported modules may have been changed by a unit function
        if(template == null || !files.current(file) || !template.copyTo(qc, func))
          qc.parse(input, file.path());
        qc.assign(func);
        // ignore results
        for(final Iter iter = qc.iter(); qc.next(iter) != null;);
      } catch(final JobException ex) {
        // convert timeout interruption into a regular query error
        if(qc.state != JobState.TIMEOUT) throw ex;
        Thread.interrupted();
        throw UNIT_TIMEOUT_X.get(func.info, timeout / 1000.0);
      } catch(final QueryException ex) {
        // convert values to reportable items before the opened databases are closed
        final Predicate<Data> test = TransferVisitor.unshared(qc.context);
        if(ex instanceof final UnitException ue) ue.report(test, qc);
        final Value value = ex.value();
        if(value != null) ex.value(value.size() == 1 ? report((Item) value, test, qc) : null);
        throw ex;
      }
    } finally {
      if(timer != null) timer.cancel(false);
      job.popJob();
    }
  }

  /**
   * Returns a token representation of the measured time.
   * @param p performance
   * @return time
   */
  static byte[] time(final Performance p) {
    return DTDur.get(p.nanoRuntime() / 1000000).string(null);
  }
}
