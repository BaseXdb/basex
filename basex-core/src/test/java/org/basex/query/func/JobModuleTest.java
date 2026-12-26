package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.jobs.*;
import org.basex.core.users.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.expr.index.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * This class tests the functions of the Job Module.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class JobModuleTest extends SandboxTest {
  /** Very slow query. */
  private static final String VERY_SLOW_QUERY = "(1 to 10000000000)[.=1]";
  /** Query that waits until it is stopped. */
  private static final String IDLE_QUERY = "prof:sleep(100000)";
  /** Slow query. */
  private static final String SLOW_QUERY = "(1 to 10000000)[.=1]";
  /** Query that allocates a limited amount of memory and keeps it referenced. The variable is
   * accessed twice, so that the sequence is cached and stays reachable while the query runs. */
  private static final String BOUNDED_QUERY = "let $x := (1 to 3000000) ! string() return " +
      "(count($x[. = 'zzz']), (1 to 200000000)[. = -1], count($x[. = 'yyy']))";

  /** Wait until all queries have been processed. */
  @AfterEach public void clean() {
    // wait for running jobs
    query(_JOB_LIST.args() + "[. != " + _JOB_CURRENT.args() + "] ! " + _JOB_WAIT.args(" ."));
    // consume cached results
    query("for $id in " + _JOB_LIST_DETAILS.args() + "[@state = 'cached']/@id " +
        " return try { " + _JOB_RESULT.args(" $id") + " } catch * {}");
  }

  /** Test method. */
  @Test public void bindings() {
    final Function func = _JOB_BINDINGS;

    final int ms = 500;
    final String id = awaitActive(query(_JOB_EVAL.args("declare variable $ms external;"
        + "prof:sleep($ms)", " { 'ms': " + ms + " }")));
    query(func.args(id) + "?ms", ms);
  }

  /** Test method. */
  @Test public void eval1() {
    final Function func = _JOB_EVAL;
    query(func.args("1"));
    query(func.args(".", " { '': '1' }"));
    query(func.args(".", " { '': <a/> }"));
    query(func.args("declare variable $a external;$a", " { 'a': <a/> }"));
    query(func.args("static-base-uri()", " { 'base-uri': 'abc.xq' }"));
    query(func.args("1", " ()", " { 'id': '123' }"));
    query(func.args("1", " ()", " { 'id': 'jobs.xq' }"));
    // JNode arguments are unwrapped
    query(func.args(" " + JTREE.args(" { 'q': '1' }") + "/q"));
  }

  /** Test method. */
  @Test public void eval2() {
    // database creation
    final Function func = _JOB_EVAL;
    error(_DB_GET.args("db"), DB_GET2_X);
    query(VOID.args(func.args("db:get('db')")) + ',' + _DB_CREATE.args("db"));
    query(func.args("db:drop('db')") + ',' + VOID.args(_DB_GET.args("db")));
    query(func.args("delete node <a/>"));
  }

  /** Test method. */
  @Test public void eval3() {
    // errors (will not be raised before runtime)
    final Function func = _JOB_EVAL;
    query(func.args("db:get('db')"));
    query(func.args("1+"));
    query(func.args("1, delete node <a/>"));

    // error in List implementation
    query("trace(true()) and (" + VOID.args(
        func.args("prof:sleep(100)", " ()", " { 'id': 'eval4' }"))  + ", true())",
        "true");
  }

  /** Test method. */
  @Test public void evalError() {
    // errors
    final Function func = _JOB_EVAL;
    error(func.args("1", " ()", " { 'start': 'abc' }"), DATEFORMAT_X_X_X);
    error(func.args("1", " ()",
        " { 'start': '2030-01-01T01:01:01', 'end': '2029-01-01T01:01:01' }"), JOBS_RANGE_X);
    error(func.args("1", " ()", " { 'interval': '12345' }"), DATEFORMAT_X_X_X);
    error(func.args("1", " ()", " { 'interval': '-PT1S' }"), JOBS_RANGE_X);
    error(func.args("1", " ()", " { 'id': 'job123' }"), JOBS_ID_INVALID_X);
    error(func.args("1", " ()", " { 'id': 'job0' }"), JOBS_ID_INVALID_X);
    error("(1, 2) ! " + func.args(SLOW_QUERY, " ()", " { 'id': 'abc', 'cache': true() }"),
        JOBS_ID_EXISTS_X);
    error(func.args("1", " ()", " { 'cron': '* * *' }"), JOBS_CRON_X_X);
    error(func.args("1", " ()", " { 'cron': '0 0 30 2 *' }"), JOBS_CRON_X_X);
    error(func.args("1", " ()", " { 'cron': '* * * * *', 'interval': 'PT1S' }"), JOBS_OPTIONS_X_X);
    error(func.args("1", " ()", " { 'cron': '* * * * *', 'start': 'PT1S' }"), JOBS_OPTIONS_X_X);
    error(func.args("1", " ()", " { 'cron': '* * * * *', 'cache': true() }"), JOBS_OPTIONS_X_X);
  }

  /** Test method. */
  @Test public void evalMemory() {
    final Function func = _JOB_EVAL;
    final String id = query(func.args("(1 to 10000000000000) ! <a/>", " ()",
        " { 'cache': true(), 'memory': 10 }"));
    query(_JOB_WAIT.args(id));
    error(_JOB_RESULT.args(id), XQUERY_MEMORY);
  }

  /** Test method. */
  @Test public void evalBaseUri() {
    final Function func = _JOB_EVAL;
    // relative URIs are resolved against the static base URI of the caller
    for(final String[] test : new String[][] { { "b.xq", "http://x.x/a/b.xq" },
        { "urn:x", "urn:x" } }) {
      final String id = query("declare base-uri 'http://x.x/a/'; " + func.args("static-base-uri()",
          " ()", " { 'cache': true(), 'base-uri': '" + test[0] + "' }"));
      query(_JOB_WAIT.args(id));
      query(_JOB_RESULT.args(id), test[1]);
    }
  }

  /** Test method. */
  @Test public void evalOptions() {
    final String option = " \"" + _DB_OPTION.args(" string(<_>intparse</_>)") + "\"";
    // jobs adopt the options of the caller
    final String id = query("declare option db:intparse 'true'; " +
        _JOB_EVAL.args(option, " ()", " { 'cache': true() }"));
    query(_JOB_WAIT.args(id));
    query(_JOB_RESULT.args(id), true);
    query("(# db:intparse true #) { " + _JOB_EXECUTE.args(option) + " }", true);
    query(_JOB_EXECUTE.args(option), false);
  }

  /** Test method. */
  @Test public void evalTimeout() {
    final Function func = _JOB_EVAL;
    final String id = query(func.args(IDLE_QUERY, " ()",
        " { 'cache': true(), 'timeout': 0.1 }"));
    query(_JOB_WAIT.args(id));
    error(_JOB_RESULT.args(id), XQUERY_TIMEOUT);
  }

  /** Test method. */
  @Test public void evalPermission() {
    final Function func = _JOB_EVAL;
    query(_DB_CREATE.args(NAME));
    final String id = query(func.args(_DB_GET.args(NAME).trim(), " ()",
        " { 'cache': true(), 'permission': 'none' }"));
    query(_JOB_WAIT.args(id));
    error(_JOB_RESULT.args(id), BASEX_PERMISSION_X_X);
  }

  /** Test method: a job that allocates a limited amount of memory is stopped as well. */
  @Test public void evalMemoryBounded() {
    final Function func = _JOB_EVAL;
    final String id = query(func.args(BOUNDED_QUERY, " ()",
        " { 'cache': true(), 'memory': 1 }"));
    query(_JOB_WAIT.args(id));
    error(_JOB_RESULT.args(id), XQUERY_MEMORY);
  }

  /** Test method: of two jobs with a memory limit, only the greedy one is stopped. */
  @Test public void evalMemoryVictim() {
    final Function func = _JOB_EVAL;
    final String options = " { 'cache': true(), 'memory': 10 }";
    // job that allocates nothing, but whose limit is exceeded by the heap usage of the other job;
    // it runs until the result of the other job has been cached (at most 2000 iterations)
    final String greedy = UUID.randomUUID().toString();
    final String idle = awaitActive(query(func.args(" \"while-do(0, fn($i) { $i < 2000 and " +
        "not(job:list-details('" + greedy + "')/@state = 'cached') }, " +
        "fn($i) { prof:sleep(10), $i + 1 })\"", " ()", options)));
    query(func.args("(1 to 10000000000000) ! <a/>", " ()",
        " { 'id': '" + greedy + "', 'cache': true(), 'memory': 10 }"));

    // the idle job was still running when the greedy one was stopped, and it survived
    query(_JOB_WAIT.args(idle));
    query(_JOB_RESULT.args(idle) + " < 2000", true);
    error(_JOB_RESULT.args(greedy), XQUERY_MEMORY);
  }

  /** Test method. */
  @Test public void next() {
    final Function func = _JOB_NEXT;
    // a single date is returned by default
    query("count(" + func.args("* * * * *") + ')', 1);
    query("count(" + func.args("0 0 * * *", 5) + ')', 5);
    query("count(" + func.args("* * * * *", 0) + ')', 0);
    // all dates lie in the future and are returned in ascending order
    query("every $d in " + func.args("* * * * *", 3) + " satisfies $d > current-dateTime()", true);
    query("let $d := " + func.args("*/15 * * * *", 5) + " return deep-equal($d, sort($d))", true);
    // a daily job is triggered at midnight, on five different days
    query("every $d in " + func.args("0 0 * * *", 5) +
        " satisfies hours-from-dateTime($d) = 0 and minutes-from-dateTime($d) = 0", true);
    query("count(distinct-values(" + func.args("0 0 * * *", 5) + " ! xs:date(.)))", 5);
    // times are honored, weekends are skipped
    query("every $d in " + func.args("0 8 * * MON-FRI", 10) +
        " satisfies hours-from-dateTime($d) = 8", true);
    query("distinct-values(" + func.args("0 8 * * MON-FRI", 10) +
        " ! format-dateTime(., '[FNn]')) => sort()",
        "Friday\nMonday\nThursday\nTuesday\nWednesday");
    // expression that never matches
    query("count(" + func.args("0 0 30 2 *", 3) + ')', 0);
    // the query clock is used: repeated calls yield the same results
    query("let $a := " + func.args("* * * * * *") + " return (" +
        VOID.args(" prof:sleep(1100)") + ", $a eq " + func.args("* * * * * *") + ')', true);

    // errors
    error(func.args("* * *"), JOBS_CRON_X_X);
    error(func.args("* * * * 8"), JOBS_CRON_X_X);
    error(func.args("* * * * *", -1), JOBS_RANGE_X);
  }

  /** Test method. */
  @Test public void evalAnchor() {
    // a start time in the past anchors the phase of the interval: 30 seconds past the minute
    final Function func = _JOB_EVAL;
    final String id = query(func.args("1", " ()",
        " { 'start': '2020-01-01T00:00:30', 'interval': 'PT1M' }"));
    // the scheduled start may drift by some milliseconds
    final String seconds = query("floor(seconds-from-dateTime(xs:dateTime(" +
        _JOB_LIST_DETAILS.args(id) + "/@start)))");
    // remove before asserting: a repeating job that survives makes clean() wait forever
    query(_JOB_REMOVE.args(id));
    assertEquals("30", seconds);
  }

  /** Daily jobs keep their time of day across daylight saving changes. */
  @Test public void evalAnchorDst() {
    final TimeZone zone = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"));
    try {
      for(final String start : new String[] { "2020-01-01T12:00:00", "2020-07-01T12:00:00" }) {
        final String id = query(_JOB_EVAL.args("1", " ()",
            " { 'start': '" + start + "', 'interval': 'P1D' }"));
        final QueryJobTask task = context.jobs.tasks.get(id);
        query(_JOB_REMOVE.args(id));
        // the removed job is not executed anymore, but its start times are still computed
        for(int d = 0; d < 366; d++) {
          // the scheduled start may drift by some milliseconds
          final LocalDateTime time = LocalDateTime.ofInstant(Instant.ofEpochMilli(task.start + 500),
              ZoneId.systemDefault());
          assertEquals(LocalTime.NOON, time.toLocalTime().withNano(0), time.toString());
          task.run();
        }
      }
    } finally {
      TimeZone.setDefault(zone);
    }
  }

  /** Test method. */
  @Test public void evalCron() {
    // run every second, and check that the job is registered and repeated
    final Function func = _JOB_EVAL;
    final String id = UUID.randomUUID().toString();
    query(func.args("prof:sleep(100)", " ()",
        " { 'id': '" + id + "', 'log': '" + id + "', 'cron': '* * * * * *', 'end': 'PT3S' }"));
    query(_JOB_LIST_DETAILS.args(id) + "/@cron/string()", "* * * * * *");
    // job is removed after the end time has been exceeded
    waitUntil(unlisted(id));
    query("count(" + logs(id) + "[@type = 'REQUEST']) >= 2", true);
  }

  /** Test method. */
  @Test public void evalStart() {
    // delayed execution
    final Function func = _JOB_EVAL;
    final String id = query(func.args(" 'prof:sleep(200)'", " ()", " { 'start': 'PT0.5S' }"));
    // the query is not started yet, then started, then finished
    query(_JOB_FINISHED.args(id), true);
    waitUntil("not(" + _JOB_FINISHED.args(id) + ')');
    waitUntil(_JOB_FINISHED.args(id));
    // the query is not scheduled again
    waitUntil(unlisted(id));
  }

  /** Test method. */
  @Test public void evalInterval() {
    // scheduled execution
    final Function func = _JOB_EVAL;
    final String id = query(func.args("prof:sleep(400)", " ()", " { 'interval': 'PT1S' }"));
    final String running = "not(" + _JOB_FINISHED.args(id) + ')';
    // query is running, then scheduled, then running again
    waitUntil(running);
    waitUntil(_JOB_FINISHED.args(id));
    waitUntil(running);
    // stop query, ensure that query is not scheduled again
    query(_JOB_REMOVE.args(id));
    waitUntil(unlisted(id));
  }

  /** Queries of jobs that run once are cached when they are requested again. */
  @Test public void cachedQuery() {
    assumeUncached();
    for(int r = 0; r < 3; r++) {
      final String id = query(_JOB_EVAL.args("'cachedQuery'", " ()",
          " { 'cache': true(), 'info': true() }"));
      query(_JOB_WAIT.args(id));
      final String result = _MAP_GET.args(' ' + _JOB_INFO.args(id), "result");
      query(_MAP_GET.args(' ' + result, "cached"), r > 0);
      query(_JOB_RESULT.args(id), "cachedQuery");
    }
  }

  /** Repeated job: an edited module is parsed again. */
  @Test public void evalIntervalModule() {
    final IOFile lib = new IOFile(sandbox(), "lib.xqm"), out = new IOFile(sandbox(), "out.txt");
    final String module = "module namespace lib = 'lib'; declare function lib:f() { '%' };";
    write(lib, module.replace("%", "a"));
    final String id = query(_JOB_EVAL.args("import module namespace lib = 'lib' at '"
        + lib.path() + "'; " + _FILE_APPEND_TEXT.args(out.path(), " lib:f()"), " ()",
        " { 'interval': 'PT1S' }"));
    final String read = "(" + _FILE_EXISTS.args(out.path()) + " and contains("
        + _FILE_READ_TEXT.args(out.path()) + ", '%'))";
    try {
      waitUntil(read.replace("%", "aa"));
      write(lib, module.replace("%", "b"));
      waitUntil(read.replace("%", "b"));
    } finally {
      query(_JOB_REMOVE.args(id));
      waitUntil(unlisted(id));
    }
  }

  /** Test method. */
  @Test public void evalEnd() {
    // job is completed if it is still running when the end time is exceeded, and not repeated
    final Function func = _JOB_EVAL;
    final String slow = UUID.randomUUID().toString();
    query(func.args("prof:sleep(1000)", " ()", " { 'id': '" + slow + "', 'log': '" + slow +
        "', 'interval': 'PT1S', 'end': 'PT0.5S' }"));
    awaitActive(slow);
    waitUntil(unlisted(slow));
    query("string-join(" + logs(slow) + "/@type, ' ')", "REQUEST OK");

    // error
    error(func.args("1", " ()",
      " { 'start': 'PT2S', 'interval': 'PT1S', 'end': 'PT1S' }"),
      JOBS_RANGE_X);
  }

  /** Test method. */
  @Test public void evalService() {
    final Function func = _JOB_EVAL;
    query(func.args("1", " ()", " { 'id': 'ID', 'service': true() }"));
    query(_FILE_EXISTS.args(_DB_OPTION.args("dbpath") + "|| '/jobs.xml'"), true);
    query("exists(" + _JOB_SERVICES.args() + "[@id = 'ID'])", true);
    query(_JOB_REMOVE.args("id"));
    query("exists(" + _JOB_SERVICES.args() + "[@id = 'ID'])", true);
    query(_JOB_REMOVE.args("ID", " { 'service': true() }"));
    query("exists(" + _JOB_SERVICES.args() + "[@id = 'ID'])", false);
  }

  /** Rejects services without id. */
  @Test public void evalServiceId() {
    final Function func = _JOB_EVAL;
    error(func.args("1", " ()", " { 'service': true() }"), JOBS_SERVICE_ID);
    error(func.args("1", " ()", " { 'id': '', 'service': true() }"), JOBS_SERVICE_ID);
  }

  /** Rejects runtime restrictions for services. */
  @Test public void evalServiceOptions() {
    final Function func = _JOB_EVAL;
    error(func.args("1", " ()", " { 'id': 'OPT', 'timeout': 10, 'service': true() }"),
        JOBS_SERVICE_X);
    error(func.args("1", " ()", " { 'id': 'OPT', 'permission': 'none', 'service': true() }"),
        JOBS_SERVICE_X);
    error(func.args("1", " ()", " { 'id': 'OPT', 'timeout': 0, 'service': true() }"),
        JOBS_SERVICE_X);
    error(func.args("1", " ()", " { 'id': 'OPT', 'memory': 100, 'service': true() }"),
        JOBS_SERVICE_X);
    // serialization parameters are not persisted
    error(func.args("1", " ()", " { 'id': 'OPT', 'serializer': {}, 'service': true() }"),
        JOBS_SERVICE_X);
  }

  /** Persists the assigned options of a service, but not the default ones. */
  @Test public void evalServiceDefaults() {
    final Function func = _JOB_EVAL;
    query(func.args("1", " ()", " { 'id': 'DEF', 'start': 'P1D', 'service': true() }"));
    try {
      query("count(" + _JOB_SERVICES.args() + "[@id = 'DEF']/(@memory, @permission, @timeout))", 0);
      query(_JOB_SERVICES.args() + "[@id = 'DEF']/@start/string()", "P1D");
      query(_JOB_LIST_DETAILS.args("DEF") + "/@type/string()", JobsText.SERVICE);
    } finally {
      query(_JOB_REMOVE.args("DEF", " { 'service': true() }"));
    }
  }

  /** Rejects a second service with the same id. */
  @Test public void evalServiceDuplicate() {
    final Function func = _JOB_EVAL;
    final String options = " { 'id': 'DUP', 'start': 'PT1H', 'service': true() }";
    query(func.args("1", " ()", options));
    // drop the scheduled job; the service entry stays behind
    query(_JOB_REMOVE.args("DUP"));
    try {
      error(func.args("2", " ()", options), JOBS_SERVICE_WRITE_X);
      // the job that was started for the rejected service is dropped as well
      query("exists(" + _JOB_LIST_DETAILS.args("DUP") + ')', false);
    } finally {
      query(_JOB_REMOVE.args("DUP", " { 'service': true() }"));
    }
  }

  /**
   * Test method.
   */
  @Test public void evalServiceCron() {
    // register a cron service: the expression is persisted
    final Function func = _JOB_EVAL;
    query(func.args("1", " ()",
        " { 'id': 'CRON', 'cron': '0 6 * * MON-FRI', 'service': true() }"));
    final String persisted = query(_JOB_SERVICES.args() + "[@id = 'CRON']/@cron/string()");

    // drop the scheduled job, keep the service, and re-register it as a restart would
    query(_JOB_REMOVE.args("CRON"));
    final String dropped = query("exists(" + _JOB_LIST_DETAILS.args("CRON") + ')');
    context.services.init(context);
    final String restored = query(_JOB_LIST_DETAILS.args("CRON") + "/@cron/string()");

    // remove job and service before asserting: a surviving cron job would stall clean()
    query(_JOB_REMOVE.args("CRON", " { 'service': true() }"));
    final String removed = query("exists(" + _JOB_SERVICES.args() + "[@id = 'CRON'])");

    assertEquals("0 6 * * MON-FRI", persisted);
    assertEquals("false", dropped);
    assertEquals("0 6 * * MON-FRI", restored);
    assertEquals("false", removed);
  }

  /**
   * Test method.
   * @throws Exception exception
   */
  @Test public void evalServiceConcurrent() throws Exception {
    // register services in parallel: no registration must get lost
    final int count = 8;
    final CountDownLatch latch = new CountDownLatch(1);
    final ArrayList<Thread> threads = new ArrayList<>();
    for(int c = 0; c < count; c++) {
      final JobOptions options = new JobOptions();
      options.set(JobOptions.ID, "SERVICE" + c);
      options.set(JobOptions.START, "PT1H");
      final QueryJobSpec spec = new QueryJobSpec(options, new HashMap<>(),
          new IOContent("1"), null, null);
      final Thread thread = new Thread(() -> {
        try {
          latch.await();
          context.services.register(spec);
        } catch(final IOException | InterruptedException ex) {
          Util.stack(ex);
        }
      });
      threads.add(thread);
      thread.start();
    }
    latch.countDown();
    for(final Thread thread : threads) thread.join();

    final String services = "count(" + _JOB_SERVICES.args() + "[starts-with(@id, 'SERVICE')])";
    try {
      query(services, count);
    } finally {
      for(int c = 0; c < count; c++) context.services.unregister("SERVICE" + c);
    }
    query(services, 0);
  }

  /**
   * Test method: a service is executed after a restart.
   */
  @Test public void evalServiceRestart() {
    query(_JOB_EVAL.args("1", " ()", " { 'id': 'RESTART', 'start': 'PT0.5S', 'service': true() }"));
    // drop the scheduled job, keep the service
    query(_JOB_REMOVE.args("RESTART"));
    // restart: reschedule all services
    context.services.init(context);
    try {
      query("exists(" + _JOB_LIST_DETAILS.args("RESTART") + ')', true);
      // the task is listed as finished as soon as it has been executed
      waitUntil(_JOB_LIST_DETAILS.args("RESTART") + "/@state = 'finished'");
    } finally {
      query(_JOB_REMOVE.args("RESTART", " { 'service': true() }"));
    }
  }

  /** Test method. */
  @Test public void evalSleep() {
    final Function func = _JOB_EVAL;
    query(func.args("1", " ()", " { 'cache': true() }") + " ! (" +
        _JOB_WAIT.args(" .") + ", " + _PROF_SLEEP.args(500) + ", " +
        _JOB_LIST_DETAILS.args(" .") + "/@duration = 'PT0S'"
    + ")", true);
  }

  /** Test method. */
  @Test public void evalUri() {
    final Function func = _JOB_EVAL;
    final String uri = " xs:anyURI('src/test/resources/input.xq')";
    query("starts-with(" + func.args(uri) + ", 'job')", true);
    error(func.args(" xs:anyURI('src/test/resources/xxx.xq')"), RESWHICH_X);
  }

  /** Test method. */
  @Test public void evalLog() {
    final Function func = _JOB_EVAL;

    // write UUID into logs
    final String uuid = UUID.randomUUID().toString();
    final String id = query(func.args("1", " ()", " { 'log': '" + uuid + "' }"));
    query(_JOB_WAIT.args(id));
    // find log entry
    final String date = DateTime.DATE.format(LocalDate.now());
    query(_ADMIN_LOGS.args(date) + " = '" + uuid + "'", true);
  }

  /** The concluding log entry includes the evaluation time. */
  @Test public void evalLogRuntime() {
    final String id = UUID.randomUUID().toString();
    query(_JOB_EVAL.args("prof:sleep(200)", " ()",
        " { 'id': '" + id + "', 'log': '" + id + "' }"));
    query(_JOB_WAIT.args(id));
    query("xs:double(" + logs(id) + "[@type = 'OK']/@ms) >= 200", true);
  }

  /** Errors of uncached jobs are logged without the log option. */
  @Test public void evalLogError() {
    final String id = UUID.randomUUID().toString();
    query(_JOB_EVAL.args("error(xs:QName('zz'), '" + id + "')", " ()", " { 'id': '" + id + "' }"));
    query(_JOB_WAIT.args(id));
    final String entries = logs(id);
    query("string-join(" + entries + "/@type, ' ')", "ERROR");
    query("contains(" + entries + ", '" + id + "')", true);

    // cached errors are not logged
    final String cid = UUID.randomUUID().toString();
    query(_JOB_EVAL.args("error()", " ()", " { 'id': '" + cid + "', 'cache': true() }"));
    query(_JOB_WAIT.args(cid));
    query("count(" + logs(cid) + ')', 0);
    error(_JOB_RESULT.args(cid), FUNERR1);
  }

  /** Stopped jobs are logged as errors. */
  @Test public void evalLogStopped() {
    assertEquals("REQUEST ERROR", logTypes(IDLE_QUERY, true));

    // jobs that are removed before they have been started are logged as well
    final String id = UUID.randomUUID().toString();
    query(_JOB_EVAL.args("1", " ()",
        " { 'id': '" + id + "', 'log': '" + id + "', 'start': 'PT10S' }"));
    query(_JOB_REMOVE.args(id));
    query("string-join(" + logs(id) + "/@type, ' ')", "REQUEST ERROR");
    query(unlisted(id), true);
  }

  /** Discarded results are not materialized, but their lazy items are loaded. */
  @Test public void evalDiscarded() {
    // a function item would be rejected when the result is materialized
    assertEquals("REQUEST OK", logTypes("true#0", false));
    // errors raised by lazy items are reported
    final String path = query(_FILE_CREATE_TEMP_FILE.args("lazy", ".txt"));
    try {
      query(_FILE_WRITE_BINARY.args(path, " xs:hexBinary('FF')"));
      assertEquals("REQUEST ERROR", logTypes("file:read-text('" + path + "')", false));
    } finally {
      query(_FILE_DELETE.args(path));
    }
  }

  /**
   * Evaluates a query whose result is discarded, and returns the types of its log entries.
   * @param query query
   * @param stop  stop the job after it has been started
   * @return log entry types
   */
  private static String logTypes(final String query, final boolean stop) {
    final String id = UUID.randomUUID().toString();
    query(_JOB_EVAL.args(query, " ()", " { 'id': '" + id + "', 'log': '" + id + "' }"));
    // stop the job while it is running
    if(stop) query(_JOB_REMOVE.args(awaitActive(id)));
    // the concluding entry is written before job:wait returns
    query(_JOB_WAIT.args(id));
    return query("string-join(" + logs(id) + "/@type, ' ')");
  }

  /**
   * Returns a query for the log entries of a job.
   * @param id job ID
   * @return query
   */
  private static String logs(final String id) {
    return _ADMIN_LOGS.args(DateTime.DATE.format(LocalDate.now())) +
        "[@address = 'JOB:" + id + "']";
  }

  /** Executes a job. */
  @Test public void execute() {
    final Function func = _JOB_EXECUTE;

    query(func.args("()"), "");
    query(func.args("1 + 2"), 3);
    query(func.args("(1 to 1000)[. = 0]"), "");
    query(func.args("(1 to 1000)[. = 1]"), 1);
    error(func.args("1 + ''"), CALCTYPE_X_X_X_X_X);
    // constructed nodes are passed on unchanged, updatable main-memory nodes are copied
    query("let $n := <a/> return " +
        func.args("declare variable $n external; $n", " { 'n': $n }") + " is $n", true);
    query("let $n := parse-xml('<a/>') return " +
        func.args("declare variable $n external; $n", " { 'n': $n }") + " is $n", false);
    query("let $n := parse-xml('<a/>') return " +
        func.args(" fn($x) { $x }", " [ $n ]") + " is $n", false);
    // main-memory nodes created by the job are returned unchanged
    query("let $r := " + func.args("let $d := parse-xml('<a><b/></a>') return ($d, $d//b)") +
        " return $r[2]/root() is $r[1]", true);
  }

  /** Invokes function items instead of query strings. */
  @Test public void executeFunction() {
    final Function func = _JOB_EXECUTE;

    query(func.args(" fn() { 1 + 1 }"), 2);
    query(func.args(" fn() { () }"), "");
    query(func.args(" fn($a) { $a * 2 }", " [ 21 ]"), 42);
    query(func.args(" fn($a, $b) { $a || $b }", " [ 'x', 'y' ]"), "xy");
    query(func.args(" fn($a) { $a }", " [ (1, 2, 3) ]"), "1\n2\n3");

    // partial application and function literals
    query(func.args(" concat('a', ?)", " [ 'b' ]"), "ab");
    query(func.args(" count#1", " [ (1, 2) ]"), 2);

    // closures over materialized values
    query("let $a := 40 return " + func.args(" fn() { $a + 2 }"), 42);
    query("let $n := <a>1</a> return " + func.args(" fn() { $n/text() }"), 1);
    // closures over database nodes, which are copied
    query("let $n := parse-xml('<a>1</a>') return " + func.args(" fn() { $n/a/text() }"), 1);
    query("let $n := parse-xml('<a/>') return " + func.args(" fn() { $n }") + " is $n", false);
    query("let $n := <a/> update { insert node <b>2</b> into . } return " +
        func.args(" fn() { $n/b/text() }"), 2);
    // partial applications and coercions over database nodes, which are copied
    // (the random predicate defers evaluation to runtime)
    final String rt = "[random:double() < 2]";
    final String n = "let $n := parse-xml('<a>1</a>')" + rt + ' ';
    query(n + "let $f := (fn($d, $x) { $d/a/text() }, 0)" + rt + "[1] return " +
        func.args(" $f($n, ?)", " [ 0 ]"), 1);
    query(n + "let $c := fn($g as fn(xs:string) as xs:string) { $g } return " +
        func.args(" $c({ 'a': $n })", " [ 'a' ]"), 1);

    // function items as arguments
    query(func.args(" fn($f) { $f() }", " [ fn() { 7 } ]"), 7);
    query(func.args(" fn($f) { $f(3) }", " [ fn($n) { $n * 3 } ]"), 9);

    // in-memory nodes are shared, so closure and argument stay the same node
    query("let $n := <a/> return " + func.args(" fn($x) { $x is $n }", " [ $n ]"), true);

    // calls of user-defined functions
    query("declare function local:f() { 5 }; " + func.args(" fn() { local:f() }"), 5);
    query("declare function local:g($n) { if($n) then local:g($n - 1) else 'done' }; " +
        func.args(" fn() { local:g(3) }"), "done");

    // database access in a closure of an inlined function
    query(_DB_CREATE.args(NAME));
    query("declare %basex:inline function local:f($k) { " +
        "let $p := count(" + _DB_GET.args(NAME) + ") || $k " +
        "return " + func.args(" fn() { " + _DB_EXISTS.args(NAME, " $p") + ", count(" +
        _DB_GET.args(NAME, " $p") + ") }") + " }; local:f('x')", "false\n0");

    // the function keeps the static context of the query that created it
    query("declare default element namespace 'x'; " +
        func.args(" fn() { namespace-uri(<a/>) }"), "x");
  }

  /** Invokes function items with pre-evaluated enumeration values. */
  @Test public void executeFunctionEnum() {
    inline(true);
    query(_JOB_EXECUTE.args(" fn() { 'a' cast as enum('a', 'b') }"), "a");
  }

  /** Rejects function items that depend on the calling query. */
  @Test public void executeFunctionErrors() {
    final Function func = _JOB_EXECUTE;

    // arity mismatches
    error(func.args(" fn($a) { $a }"), APPLY_X_X);
    error(func.args(" fn($a) { $a }", " [ 1, 2 ]"), APPLY_X_X);
    error(func.args(" fn() { 1 }", " [ 1 ]"), APPLY_X_X);

    // arguments must be supplied as array
    error(func.args(" fn($a) { $a }", " { 'a': 1 }"), INVTYPE_X);
    // maps and arrays are neither queries nor invocable functions
    error(func.args(" { 'a': 1 }"), INVTYPE_X);
    error(func.args(" [ 1 ]"), INVTYPE_X);

    // dependencies on the calling query
    error(func.args(" fn() { . }"), BASEX_EVAL_X_X);
    error(func.args(" fn() { position() }"), BASEX_EVAL_X_X);
    final String module =
        "import module namespace qm = 'java:org.basex.query.func.QueryModuleTest'; ";
    error(module + "declare variable $v := qm:functionNS(); " + func.args(" fn() { $v }"),
        BASEX_EVAL_X_X);
    error(module + func.args(" fn() { qm:functionNS() }"), BASEX_EVAL_X_X);
    // deterministic calls are pre-evaluated
    query(module + "declare variable $v := qm:convenient(1); " + func.args(" fn() { $v }"),
        "Banana");
    // Java classes of shared class loaders can be called
    query(func.args(" fn() { Q{java:java.lang.Math}abs(-1) }"), 1);
    // dependency in a function supplied as argument
    error(func.args(" fn($f) { $f() }", " [ fn() { . } ]"), BASEX_EVAL_X_X);
    // main-memory node in an evaluated static variable
    error("declare variable $v := parse-xml('<a/>'); let $c := count($v) return " +
        func.args(" fn() { $v }"), BASEX_EVAL_X_X);
    // captured nodes of a persistent database
    query(_DB_CREATE.args(NAME, "<a/>", "a.xml"));
    error("let $n := " + _DB_GET.args(NAME) + " return " + func.args(" fn() { $n }"),
        BASEX_EVAL_X_X);
    query(_DB_DROP.args(NAME));

    // errors of the invoked function are passed on
    error(func.args(" fn() { 1 + '' }"), CALCTYPE_X_X_X_X_X);
  }

  /** Limits of compiling closures that may be passed on to jobs. */
  @Test public void executeFunctionLimits() {
    final Function func = _JOB_EXECUTE;
    query(_DB_CREATE.args(NAME, " <r><x>a</x></r>", "doc.xml"));

    // closure bodies are optimized with databases if the function is called locally
    final String path = _DB_GET.args(NAME) + "//x[text() = $p]";
    check("declare %basex:inline function local:f() { " +
        "let $p := string(" + _DB_GET.args(NAME) + ") " +
        "let $f := fn() { " + path + " } " +
        "return $f() }; local:f()", "<x>a</x>", exists(ValueAccess.class));
    // ...but not if they are annotated for evaluation in another query
    check("declare %basex:inline function local:f() { " +
        "let $p := string(" + _DB_GET.args(NAME) + ") " +
        "let $f := %basex:eval fn() { " + path + " } " +
        "return $f() }; local:f()", "<x>a</x>", empty(ValueAccess.class));

    // closures that reach the job via a function call must be annotated
    final String run = "declare %basex:inline(0) function local:run($f) { " +
        func.args(" $f") + " }; ";
    error(run + "declare %basex:inline function local:f() { " +
        "let $p := string(" + _DB_GET.args(NAME) + ") " +
        "return local:run(fn() { " + path + " }) }; local:f()", BASEX_EVAL_X_X);
    query(run + "declare %basex:inline function local:f() { " +
        "let $p := string(" + _DB_GET.args(NAME) + ") " +
        "return local:run(%basex:eval fn() { " + path + " }) }; local:f()", "<x>a</x>");

    // inline functions in the bindings are annotated as well
    query("let $p := string(" + _DB_GET.args(NAME) + ") " +
        "return " + func.args(" fn($f) { $f() }", " [ fn() { " + path + " } ]"), "<x>a</x>");
    // captured functions must be annotated
    query("let $p := string(" + _DB_GET.args(NAME) + ") " +
        "let $f := %basex:eval fn() { " + path + " } " +
        "return " + func.args(" fn() { $f() }"), "<x>a</x>");

    // modules loaded at runtime are only compiled once, with databases
    query("let $module := load-xquery-module('m', { 'trusted': true(), 'content': " +
        "'module namespace m = \"m\"; declare function m:f() { " +
        "let $p := string(" + _DB_GET.args(NAME) + ") " +
        "return " + func.args(" fn() { " + path + " }") + " };' }) " +
        "return $module?functions?(QName('m', 'f'))?0()", "<x>a</x>");

    // named functions: references share the body with direct calls
    final String named = "function local:f() { " + _DB_GET.args(NAME) + "//x[text() = 'a'] }; " +
        "local:f(), " + func.args(" local:f#0");
    error("declare %basex:inline(0) " + named, BASEX_EVAL_X_X);
    query("declare %basex:inline(0) %basex:eval " + named, "<x>a</x>\n<x>a</x>");

    // static variables with persistent values are not copied
    error("declare variable $v := " + _DB_GET.args(NAME) + "; " +
        func.args(" fn() { count($v//x) }"), BASEX_EVAL_X_X);

    // dynamic context: a job returns its own time
    query("declare %basex:inline function local:f() { " +
        "let $p := string(" + _DB_GET.args(NAME) + ") " +
        "return " + func.args(" fn() { $p, current-dateTime() }") + "[2] }; " +
        "let $t := current-dateTime() return (" + _PROF_SLEEP.args(10) + ", local:f() = $t)",
        false);
    query("let $t := current-dateTime() return (" + _PROF_SLEEP.args(10) + ", " +
        func.args(" fn() { current-dateTime() }") + " = $t)", false);
  }

  /** Runs function items as asynchronous jobs. */
  @Test public void evalFunction() {
    final Function func = _JOB_EVAL;

    final String id1 = query(func.args(" fn() { 1 + 1 }", " ()", " { 'cache': true() }"));
    query(_JOB_WAIT.args(id1));
    query(_JOB_RESULT.args(id1), 2);

    final String id2 = query(func.args(" fn($a) { $a }", " [ 'x' ]", " { 'cache': true() }"));
    query(_JOB_WAIT.args(id2));
    query(_JOB_RESULT.args(id2), "x");

    // arguments are returned as bindings, using the parameter names of the function
    final String id3 = query(func.args(" fn($a, $b) { $a + $b }", " [ 1, 2 ]",
        " { 'cache': true() }"));
    query(_JOB_WAIT.args(id3));
    query("map:keys(" + _JOB_BINDINGS.args(id3) + ") => sort()", "a\nb");
    query(_JOB_BINDINGS.args(id3) + "?b", 2);
  }

  /** Copies database nodes in the error value of a failed job. */
  @Test public void evalErrorValue() {
    query(_DB_CREATE.args("db", "<a/>", "a.xml"));
    try {
      final String id = query(_JOB_EVAL.args("error((), '', db:get('db')/a)", " ()",
          " { 'cache': true() }"));
      query(_JOB_WAIT.args(id));
      query("try { " + _JOB_RESULT.args(id) + " } catch * { " +
          "try { db:name($err:value) } catch * { 'copied' } }", "copied");
    } finally {
      query(_DB_DROP.args("db"));
    }
  }

  /** Rejects function items for services and scheduled jobs. */
  @Test public void evalFunctionScheduled() {
    final Function func = _JOB_EVAL;

    error(func.args(" fn() { 1 }", " ()", " { 'service': true() }"), JOBS_FUNCTION);
    error(func.args(" fn() { 1 }", " ()", " { 'start': 'PT1S' }"), JOBS_FUNCTION);
    error(func.args(" fn() { 1 }", " ()", " { 'interval': 'PT1S' }"), JOBS_FUNCTION);
    error(func.args(" fn() { 1 }", " ()", " { 'cron': '* * * * *' }"), JOBS_FUNCTION);
  }

  /** Computes database locks for jobs that invoke a function item. */
  @Test public void evalFunctionLocks() {
    final Function func = _JOB_EVAL;
    query(_DB_CREATE.args("db"));
    try {
      // a function job locks the same databases as the equivalent query
      final String body = "db:get('db'), " + IDLE_QUERY;
      final String fn = awaitActive(query(func.args(" fn() { " + body + " }")));
      final String str = awaitActive(query(func.args(body)));
      try {
        query(_JOB_LIST_DETAILS.args(fn) + "/@reads/string()", "db");
        query(_JOB_LIST_DETAILS.args(str) + "/@reads/string()", "db");
      } finally {
        query(_JOB_REMOVE.args(fn));
        query(_JOB_REMOVE.args(str));
        query(_JOB_WAIT.args(fn));
        query(_JOB_WAIT.args(str));
      }

      // the database is opened in the job's own context
      query(_JOB_EXECUTE.args(" fn() { count(db:get('db')) }"), 0);
    } finally {
      query(_DB_DROP.args("db"));
    }
  }

  /** Computes database locks for record initializers that are evaluated by function jobs. */
  @Test public void evalFunctionRecordLocks() {
    query(_DB_CREATE.args("db"));
    try {
      final String record = "declare record local:r(a := db:get('db')); ";
      final String reads = _JOB_LIST_DETAILS.args(" job:current()") + "/@reads/string()";
      // the map is coerced or cast at runtime
      for(final String coerce : new String[] {
        "$m[random:double() >= 0] coerce as local:r",
        "$m[random:double() >= 0] cast as local:r",
        "let $r as local:r := $m[random:double() >= 0] return $r",
        "fn($r as local:r) { $r }($m[random:double() >= 0])",
        "[ $m[random:double() >= 0] ] coerce as array(local:r)"
      }) {
        query(record + _JOB_EXECUTE.args(" fn($m) { " + reads + ", count(" + coerce + ") }",
            " [ {} ]"), "db\n1");
      }
    } finally {
      query(_DB_DROP.args("db"));
    }
  }

  /** Rejects jobs whose execution would deadlock the calling query. */
  @Test public void deadlock() {
    final Function func = _JOB_EXECUTE;
    query(_DB_CREATE.args("db"));
    query(_DB_CREATE.args("db2", " <a/>", "a.xml"));
    try {
      // caller holds no locks: job may lock freely
      query(func.args("db:optimize('db')"), "");
      // job only reads what the caller reads: no deadlock
      query(_DB_GET.args("db") + ", " + func.args("count(db:get('db'))"));
      query(_DB_GET.args("db") + ", " + func.args("count(db:get(string(<a>db</a>)))"));
      // bound nodes are copied to main memory: no locks
      final String bound = "declare variable $n external; $n";
      query(_DB_GET.args("db") + ", " + func.args(bound, " { 'n': <a/> update { } }"), "<a/>");
      query(func.args(bound, " { 'n': " + _DB_GET.args("db2", "a.xml") + "/a }"), "<a/>");
      query(_DB_GET.args("db") + ", " + func.args(" fn($n) { $n }", " [ <a/> update { } ]"),
          "<a/>");
      // caller holds a global read lock: job may read any database
      query(_DB_GET.args(" db:list()[1]") + ", " + func.args("count(db:get('db2'))"));
      // job writes: deadlock
      error(_DB_GET.args("db") + ", " + func.args("db:optimize('db')"), JOBS_DEADLOCK_X);
      error(_DB_GET.args("db") + ", " + func.args("db:optimize('db2')"), JOBS_DEADLOCK_X);
      error(_DB_GET.args("db") + ", " + func.args("db:optimize(db:list()[1])"),
          JOBS_DEADLOCK_X);
      error(_DB_GET.args("db") + ", " + func.args(
          "declare variable $d external; db:optimize($d)", " { 'd': 'db2' }"), JOBS_DEADLOCK_X);
      // job reads a database that is not read-locked by the caller: deadlock
      error(_DB_GET.args("db") + ", " + func.args("count(db:get('db2'))"), JOBS_DEADLOCK_X);
      error(_DB_GET.args("db") + ", " + func.args("count(db:get(db:list()[1]))"),
          JOBS_DEADLOCK_X);
      // job:eval does not wait for the result and is therefore not guarded
      query(_DB_GET.args("db") + ", " + VOID.args(_JOB_EVAL.args("db:optimize('db')")));
      // the read locks of all blocked callers are considered
      query(_DB_GET.args("db") + ", " + func.args("job:execute(\"count(db:get('db'))\")"));
      error(_DB_GET.args("db") + ", " + func.args("job:execute(\"count(db:get('db2'))\")"),
          JOBS_DEADLOCK_X);
      // job is called from a parallel branch
      query(_DB_GET.args("db") + ", " + _XQUERY_FORK_JOIN.args(
          " fn() { " + func.args("count(db:get('db'))") + " }"));
      error(_DB_GET.args("db") + ", " + _XQUERY_FORK_JOIN.args(
          " fn() { " + func.args("db:optimize('db')") + " }"), JOBS_DEADLOCK_X);
      // caller reads globally and writes locally: job must not read globally or the written data
      for(final String job : new String[] { "count(db:get(db:list()[1]))",
          "count(db:get('db'))" }) {
        error("let $id := " + _JOB_EVAL.args("let $g := db:get(db:list()[1]) "
            + "let $r := job:execute(\"" + job + "\") "
            + "return db:add('db', <a>{ count($g), $r }</a>, 'a.xml')", " ()",
            " { 'cache': true(), 'timeout': 5 }") + " return (" + _JOB_WAIT.args(" $id") + ", "
            + _JOB_RESULT.args(" $id") + ')', JOBS_DEADLOCK_X);
      }
    } finally {
      query(_DB_DROP.args("db"));
      query(_DB_DROP.args("db2"));
    }
  }

  /**
   * Shares the read locks of a blocked caller with its job, even if a writer is queued.
   * @throws InterruptedException interrupted exception
   */
  @Test public void deadlockQueuedWriter() throws InterruptedException {
    query(_DB_CREATE.args("db"));
    try {
      // local and global write lock
      for(final String writer : new String[] { "db:add('db', <a/>, 'a.xml')",
          "db:optimize(db:list()[. = 'db'])" }) {
        final Thread thread = new Thread(() -> query(
            _JOB_EVAL.args(writer, " ()", " { 'start': 'PT0.2S' }") + ", " +
            _DB_GET.args("db") + ", " + _PROF_SLEEP.args(600) + ", " +
            _JOB_EXECUTE.args("count(db:get('db'))")));
        thread.setDaemon(true);
        thread.start();
        thread.join(10000);
        final boolean alive = thread.isAlive();
        // remove blocked jobs before asserting: clean() would wait forever
        if(alive) query(_JOB_LIST.args() + "[. != " + _JOB_CURRENT.args() + "] ! " +
            _JOB_REMOVE.args(" ."));
        assertFalse(alive, "Job of blocked caller waits for queued writer: " + writer);
      }
    } finally {
      query(_DB_DROP.args("db"));
    }
  }

  /** Test method. */
  @Test public void finished() {
    final String id = idleJob();
    try {
      query(_JOB_FINISHED.args(id), false);
    } finally {
      query(_JOB_REMOVE.args(id));
    }
    query(_JOB_WAIT.args(id));
    query(_JOB_FINISHED.args("12345"), true);
  }

  /** Test method. */
  @Test public void info() {
    final Function func = _JOB_INFO;

    // no information is collected by default
    String id = query(_JOB_EVAL.args("1", " ()", " { 'cache': true() }"));
    query(_JOB_WAIT.args(id));
    query(func.args(id), "");
    query(_JOB_RESULT.args(id), 1);

    // information is cached with the result, and dropped with it
    id = query(_JOB_EVAL.args("1 + 2", " ()", " { 'cache': true(), 'info': true() }"));
    query(_JOB_WAIT.args(id));
    final String info = ' ' + func.args(id);
    query(_MAP_GET.args(info, "query"), "1 + 2");
    query(_MAP_GET.args(info, "optimized-query"), 3);
    query(_MAP_GET.args(' ' + _MAP_GET.args(info, "result"), "items"), 1);
    query("starts-with(" + _MAP_GET.args(info, "plan") + ", '<QueryPlan')", true);
    query(_MAP_SIZE.args(' ' + _MAP_GET.args(info, "timing")), 5);
    // the entries of a phase are an array, whether there is one or several
    query(_ARRAY_SIZE.args(' ' + _MAP_GET.args(info, "compilation")), 1);
    query(_JOB_RESULT.args(id), 3);
    query(func.args(id), "");

    // profiled function calls
    id = query(_JOB_EVAL.args("declare option db:profile 'true'; " +
      "declare function local:f($n) { $n }; (1 to 2) ! local:f(.)", " ()",
      " { 'cache': true(), 'info': true() }"));
    query(_JOB_WAIT.args(id));
    query("let $p := " + _MAP_GET.args(" " + func.args(id), "profiling") +
      " return (array:size($p), $p?1?function, $p?1?calls, $p?1?total >= $p?1?self, " +
      "$p?1?self instance of xs:decimal)", "1\nlocal:f#1\n2\ntrue\ntrue");
    query(_JOB_RESULT.args(id), "1\n2");

    // an empty result is kept as long as information is attached to it
    id = query(_JOB_EVAL.args("()", " ()", " { 'cache': true(), 'info': true() }"));
    query(_JOB_WAIT.args(id));
    query("exists(" + func.args(id) + ')', true);
    query(_JOB_RESULT.args(id), "");

    // a query that failed has information as well
    id = query(_JOB_EVAL.args("db:get('db')", " ()", " { 'cache': true(), 'info': true() }"));
    query(_JOB_WAIT.args(id));
    query("exists(" + func.args(id) + ')', true);
    error(_JOB_RESULT.args(id), DB_GET2_X);

    // a query that timed out has information as well
    id = query(_JOB_EVAL.args(VERY_SLOW_QUERY, " ()",
        " { 'cache': true(), 'info': true(), 'timeout': 0.1 }"));
    query(_JOB_WAIT.args(id));
    query(_ARRAY_SIZE.args(' ' + _MAP_GET.args(' ' + func.args(id), "compilation")) + " > 0", true);
    error(_JOB_RESULT.args(id), XQUERY_TIMEOUT);

    // unknown job
    query(func.args("12345"), "");
  }

  /** Test method. */
  @Test public void list() {
    final String id = idleJob();
    try {
      query(_JOB_LIST.args() + " = '" + id + '\'', true);
    } finally {
      query(_JOB_REMOVE.args(id));
    }
  }

  /** Test method. */
  @Test public void listDetails() {
    final String id = idleJob();
    try {
      final String list = query(_JOB_LIST_DETAILS.args() + "[@id = '" + id + "']");
      query(list + "/@user/string()", UserText.ADMIN);
      query(list + "/@type/string()", JobsText.JOB);
      query(list + "/@state/string() = ('running', 'queued')", true);
      query(list + "/@duration/string() castable as xs:dayTimeDuration", true);
    } finally {
      query(_JOB_REMOVE.args(id));
    }
  }

  /** The duration of a running job is not reset by nested queries. */
  @Test public void listDetailsDuration() {
    final String id = query(_JOB_EVAL.args("prof:sleep(200), xquery:eval('1'), " +
        "xs:dayTimeDuration(job:list-details(job:current())/@duration) >= " +
        "xs:dayTimeDuration('PT0.2S')", " ()", " { 'cache': true() }"));
    query(_JOB_WAIT.args(id));
    query(_JOB_RESULT.args(id), "1\ntrue");
  }

  /** Test method. */
  @Test public void listDetailsCommands() {
    execute(new org.basex.core.cmd.XQuery("'listed-command'"));
    query(_JOB_LIST_DETAILS.args() + "[@state = 'finished'][contains(., 'listed-command')]" +
        "/@type/string()", "XQuery");
  }

  /** Test method. */
  @Test public void listDetailsFinished() {
    final String finished = "/@state = 'finished'";

    // jobs without cached result are listed for a while, but are no longer registered
    String id = query(_JOB_EVAL.args("1"));
    waitUntil(_JOB_LIST_DETAILS.args(id) + finished);
    query(_JOB_LIST_DETAILS.args() + "[@id = '" + id + "']" + finished, true);
    query(_JOB_LIST_DETAILS.args(id) + "/@duration/string() castable as xs:dayTimeDuration",
        true);
    // the finished job is unregistered after it has been listed
    waitUntil(unlisted(id));
    query(_JOB_LIST_DETAILS.args(id) + finished, true);
    query(_JOB_REMOVE.args(id));
    query(_JOB_LIST_DETAILS.args(id), "");

    // failed jobs, timeouts
    id = query(_JOB_EVAL.args("error()"));
    waitUntil(_JOB_LIST_DETAILS.args(id) + finished);
    id = query(_JOB_EVAL.args(IDLE_QUERY, " ()", " { 'timeout': 0.1 }"));
    waitUntil(_JOB_LIST_DETAILS.args(id) + "/@state = 'timeout'");
    query("xs:dayTimeDuration(" + _JOB_LIST_DETAILS.args(id) + "/@duration) >= " +
        "xs:dayTimeDuration('PT0.1S')", true);

    // stopped jobs are dropped
    id = idleJob();
    query(_JOB_REMOVE.args(id));
    query(_JOB_WAIT.args(id));
    query(_JOB_LIST_DETAILS.args(id), "");

    // a reused ID replaces the finished job
    query(_JOB_EVAL.args("1", " ()", " { 'id': 'FINISHED' }"));
    waitUntil(_JOB_LIST_DETAILS.args("FINISHED") + finished);
    query(_JOB_EVAL.args("1", " ()", " { 'id': 'FINISHED', 'cache': true() }"));
    query(_JOB_WAIT.args("FINISHED"));
    query(_JOB_RESULT.args("FINISHED"), 1);
    query(_JOB_LIST_DETAILS.args("FINISHED"), "");
  }

  /**
   * Test method.
   * @throws Exception exception */
  @Test public void remove() throws Exception {
    final Function func = _JOB_REMOVE;

    final String id = idleJob();
    try {
      eval(_JOB_RESULT.args(id));
    } catch(final QueryException ex) {
      // query is still running: check error code
      assertSame(JOBS_RUNNING_X, ex.error());
    }

    query(func.args(id));
    query(_JOB_WAIT.args(id));

    // check if query was successfully stopped
    assertEquals("", eval(_JOB_RESULT.args(id)));
  }

  /** Test method. */
  @Test public void result() {
    // receive result of asynchronous execution
    final Function func = _JOB_RESULT;
    query("let $q := " + _JOB_EVAL.args(SLOW_QUERY, " ()", " { 'cache': true() }") +
      " return (" + _JOB_WAIT.args(" $q") + ", " + func.args(" $q") + ")", 1);

    // ensure that the result will not be cached
    String id = query(_JOB_EVAL.args(SLOW_QUERY));
    assertEquals("", query(func.args(id)));

    // receive cached result
    id = query(_JOB_EVAL.args(SLOW_QUERY, " ()", " { 'cache': true() }"));
    query(_JOB_WAIT.args(id));
    query(func.args(id), 1);

    // errors: an inherited base URI is not reported as module
    query("declare base-uri 'http://x.x/a/'; let $q := " +
        _JOB_EVAL.args("error()", " ()", " { 'cache': true() }") + " return (" +
        _JOB_WAIT.args(" $q") + ", try { " + func.args(" $q") + " } catch * { $err:module })", "");
    query("declare base-uri 'http://x.x/a/'; let $q := " +
        _JOB_EVAL.args("error()", " ()", " { 'cache': true(), 'base-uri': 'b.xq' }") +
        " return (" + _JOB_WAIT.args(" $q") + ", try { " + func.args(" $q") +
        " } catch * { $err:module })", "http://x.x/a/b.xq");
  }

  /** Test method. */
  @Test public void resultSerialized() {
    final Function func = _JOB_RESULT;

    // the result is serialized by the job
    String id = query(_JOB_EVAL.args("<a>é</a>", " ()",
        " { 'cache': true(), 'serializer': { 'encoding': 'US-ASCII' } }"));
    query(_JOB_WAIT.args(id));
    query(func.args(id) + " ! (. instance of xs:string, .)", "true\n<a>&#xE9;</a>");

    // function items are not materialized
    id = query(_JOB_EVAL.args("true#0", " ()",
        " { 'cache': true(), 'serializer': { 'method': 'adaptive' } }"));
    query(_JOB_WAIT.args(id));
    query(func.args(id), "fn:true#0");

    // binary results are returned as binary items
    id = query(_JOB_EVAL.args("xs:base64Binary('QUI=')", " ()",
        " { 'cache': true(), 'serializer': {} }"));
    query(_JOB_WAIT.args(id));
    query(func.args(id) + " instance of xs:base64Binary", true);
    // binary results that are serialized as text are returned as string
    id = query(_JOB_EVAL.args("xs:base64Binary('QUI=')", " ()",
        " { 'cache': true(), 'serializer': { 'method': 'xml' } }"));
    query(_JOB_WAIT.args(id));
    query(func.args(id) + " ! (. instance of xs:string, .)", "true\nQUI=");

    // the information refers to the unserialized result
    id = query(_JOB_EVAL.args("1 to 3", " ()",
        " { 'cache': true(), 'info': true(), 'serializer': { 'item-separator': ' ' } }"));
    query(_JOB_WAIT.args(id));
    query(_JOB_INFO.args(id) + "?result?items", 3);
    query(func.args(id), "1 2 3");

    // serialization errors are reported as job errors
    id = query(_JOB_EVAL.args("true#0", " ()",
        " { 'cache': true(), 'serializer': { 'method': 'xml' } }"));
    query(_JOB_WAIT.args(id));
    error(func.args(id), SERFUNC_X);
  }

  /** Test method. */
  @Test public void resultEmpty() {
    final Function func = _JOB_RESULT;
    final String id = query(_JOB_EVAL.args("()", " ()", " { 'cache': true() }"));
    query(_JOB_WAIT.args(id));
    waitUntil(_JOB_LIST_DETAILS.args(id) + "/@state = 'finished'");
    query(func.args(id), "");
  }

  /** Test method. */
  @Test public void resultRemove() {
    final Function func = _JOB_RESULT;
    final String id = query(_JOB_EVAL.args("1", " ()", " { 'cache': true() }"));
    query(_JOB_WAIT.args(id));
    query("exists(" + _JOB_LIST_DETAILS.args(id) + ')', true);
    query(func.args(id, " { 'keep': true () }"), 1);
    query("exists(" + _JOB_LIST_DETAILS.args(id) + ')', true);
    query(func.args(id, " { 'keep': true () }"), 1);
    query("exists(" + _JOB_LIST_DETAILS.args(id) + ')', true);

    query(func.args(id, " { 'keep': false() }"), 1);
    query("exists(" + _JOB_LIST_DETAILS.args(id) + ')', false);
    query(func.args(id, " { 'keep': false() }"), "");
    query("exists(" + _JOB_LIST_DETAILS.args(id) + ')', false);
  }

  /** Test method. */
  @Test public void resultErrorStack() {
    final Function func = _JOB_RESULT;
    final String id = query(_JOB_EVAL.args("error()", " ()", " { 'cache': true() }"));
    query(_JOB_WAIT.args(id));
    // repeated errors do not share their stack
    query("declare namespace x = 'x'; declare %basex:inline(0) function x:f() { "
        + func.args(id, " { 'keep': true() }") + " }; count(distinct-values("
        + "for $i in 1 to 3 return try { x:f() } catch * { $err:stack-trace }))", 1);
    query(_JOB_REMOVE.args(id));
  }

  /** Test method. */
  @Test public void resultError() {
    final Function func = _JOB_RESULT;
    final String id = query(_JOB_EVAL.args("db:get('db')", " ()", " { 'cache': true() }"));
    query(_JOB_WAIT.args(id));
    error(func.args(id), DB_GET2_X);
  }

  /** Test method. */
  @Test public void waitFor() {
    final Function func = _JOB_WAIT;
    query(func.args(_JOB_EVAL.args("1", " ()", " { 'start': 'PT0.1S' }")));
    error(func.args(_JOB_CURRENT.args()), JOBS_SELF_X);
  }

  /** Schedules jobs after the job pool has been closed. */
  @Test public void closed() {
    final Context ctx = new Context(false);
    ctx.close();
    try(QueryProcessor qp = new QueryProcessor(_JOB_EVAL.args("1"), ctx)) {
      qp.value();
      fail("Error expected.");
    } catch(final QueryException ex) {
      assertEquals(JOBS_CLOSED, ex.error());
    }
  }

  /**
   * Starts a job that waits until it is stopped, and waits until it has been registered.
   * @return query ID
   */
  private static String idleJob() {
    return awaitActive(query(_JOB_EVAL.args(IDLE_QUERY)));
  }

  /**
   * Returns a query that checks if a job is neither scheduled nor running.
   * @param id job ID
   * @return query
   */
  private static String unlisted(final String id) {
    return "not(" + _JOB_LIST.args() + " = '" + id + "')";
  }
}
