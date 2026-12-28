package org.basex.core;

import static org.basex.core.Text.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.stream.*;

import org.basex.*;
import org.basex.api.client.*;
import org.basex.core.cmd.Set;
import org.basex.core.cmd.XQuery;
import org.basex.core.jobs.*;
import org.basex.core.users.*;
import org.basex.io.*;
import org.basex.io.out.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.debug.*;
import org.basex.query.func.*;
import org.basex.query.func.prof.ProfType.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.basex.util.options.*;
import org.junit.jupiter.api.Assumptions;

/**
 * If this class is extended, tests will be run in a sandbox.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class Sandbox {
  /** Flag for writing queries and results to STDERR; helpful for exporting test cases. */
  private static final boolean OUTPUT = false;

  /** Database port. */
  protected static final int DB_PORT = Integer.getInteger("org.basex.test.port", 9863);
  /** HTTP stop port. */
  protected static final int STOP_PORT = 9864;
  /** HTTP port. */
  protected static final int HTTP_PORT = 9865;
  /** Flag for running all queries with cached code. */
  private static final boolean CACHED = Boolean.getBoolean(Prop.DBPREFIX + "test.cached");
  /** Flag for debugging all queries (stops at all checkpoints, continues immediately). */
  private static final boolean DEBUG = Boolean.getBoolean(Prop.DBPREFIX + "test.debug");
  /** Concurrent client logins (the server limits the pending logins per address). */
  private static final Semaphore LOGINS = new Semaphore(BaseXServer.PENDING / 2);

  /** REST identifier. */
  protected static final String REST = "rest";
  /** Root path. */
  protected static final String HTTP_ROOT = "http://" + S_LOCALHOST + ':' + HTTP_PORT + '/';
  /** Root path. */
  protected static final String REST_ROOT = HTTP_ROOT + REST + '/';

  /** Default output stream. */
  protected static final PrintStream OUT = System.out;
  /** Default error stream. */
  protected static final PrintStream ERR = System.err;
  /** Test name. */
  protected static final String NAME = Util.className(Sandbox.class);
  /** Database context. */
  protected static Context context;

  /**
   * Executes a command and turns exceptions into assertion errors.
   * @param cmd command to be run
   * @return string result
   */
  protected static String execute(final Command cmd) {
    try {
      return cmd.execute(context);
    } catch(final BaseXException ex) {
      Util.stack(ex);
      return fail(ex);
    }
  }

  /**
   * Skips a test that examines uncached queries if all queries are run with cached code.
   */
  protected static void assumeUncached() {
    Assumptions.assumeFalse(CACHED, "queries are cached");
  }

  /**
   * Sets an option and turns exceptions into assertion errors.
   * @param option option to be set
   * @param value value to be assigned
   */
  protected static void set(final Option<?> option, final Object value) {
    execute(new Set(option.name(), value));
  }

  /**
   * Runs a query and turns exceptions into assertion errors.
   * @param query query to be evaluated
   * @return string result
   */
  protected static String query(final String query) {
    try {
      return eval(query);
    } catch(final JobException ex) {
      Util.debug(ex);
      return "";
    } catch(final QueryException | IOException ex) {
      Util.stack(ex);
      return fail("Query failed:\n" + query, ex);
    }
  }

  /**
   * Checks if a query yields the specified string.
   * @param query query string
   * @param expected expected result
   */
  protected static void query(final String query, final Object expected) {
    compare(query, query(query), expected, null);
  }

  /**
   * Checks that a path yields the same result on the sandbox database, where it may be rewritten
   * for index access, and on a copy of the database, where it is evaluated by a scan.
   * @param path path expression, starting with a slash
   */
  protected static void queryIndexScan(final String path) {
    final String serialize = " ! serialize(.) => string-join('\\n')";
    final String indexed = query(_DB_GET.args(NAME) + path + serialize);
    final String scanned = query("(for $doc in " + _DB_GET.args(NAME) + " return " +
      transform("$doc", "()", "$input" + path) + ')' + serialize);
    assertEquals(scanned, indexed, path);
  }

  /**
   * Checks that a query returns the specified database node {@code pre} values.
   * @param query query returning database nodes
   * @param pre expected pre values
   */
  protected static void pre(final String query, final int... pre) {
    query("db:node-pre(" + query + ")",
      IntStream.of(pre).mapToObj(Integer::toString).collect(Collectors.joining("\n")));
  }

  /**
   * Checks if a query yields the specified string.
   * @param query query string
   * @param result query result
   * @param expected expected result
   * @param plan query plan (can be {@code null})
   */
  protected static void compare(final String query, final String result, final Object expected,
      final XNode plan) {
    final String res = normNL(result), exp = expected.toString();
    if(OUTPUT) {
      Util.errln(query.strip());
      Util.errln(res.replace('\n', ','));
    }
    if(!exp.equals(res)) {
      fail("\n" + query + "\n[EXPECT] " + exp + "\n[RESULT] " + res +
          (plan == null ? "" : "\n" + serialize(plan)));
    }
  }

  /**
   * Returns a string representation of a query plan.
   * @param plan query plan (can be {@code null})
   * @return string
   */
  protected static String serialize(final XNode plan) {
    try {
      return plan != null ? "PLAN: " + plan.serialize(SerializerMode.INDENT.get()) : "";
    } catch(final QueryIOException ex) {
      return fail(ex);
    }
  }

  /**
   * Creates a transform expression from a given input, modification and return clause.
   * @param input input XML fragment, target of the updating expression
   * @param modify updating expression, make sure to address all target nodes via
   * the $input variable, i.e. delete node $input/a
   * @param rtrn return clause
   * @return query formulated with a transform expression
   */
  protected static String transform(final String input, final String modify, final String rtrn) {
    return
      "copy $input := " + input + ' ' +
      "modify (" + modify + ") " +
      "return (" + (rtrn.isEmpty() ? "$input" : rtrn) + ')';
  }

  /**
   * Creates a transform expression from a given input and modification clause.
   *
   * @param input input XML fragment, target of the updating expression
   * @param modification updating expression, make sure to address all target nodes via
   * the $input variable, i.e. delete node $input/a
   * @return query formulated with a transform expression
   */
  protected static String transform(final String input, final String modification) {
    return transform(input, modification, "");
  }

  /**
   * Checks if a query yields the specified result.
   * @param query query string
   * @param result query result
   */
  protected static void contains(final String query, final String result) {
    final String res = normNL(query(query));
    if(!res.contains(result)) fail("Result does not contain substring: " + result +
        "\n" + query + "\n[E] " + result + "\n[F] " + res);
  }

  /**
   * Checks if a query yields the specified error code.
   * @param query query string
   * @param error allowed errors
   */
  protected static void error(final String query, final QueryError... error) {
    if(OUTPUT) {
      Util.errln(query.strip());
      if(error.length > 0) Util.errln(error[0]);
    }
    try {
      final String res = eval(query);
      final TokenBuilder tb = new TokenBuilder().add("Query did not fail:\n");
      tb.add(query).add("\n[E] Error: ");
      for(final QueryError e : error) tb.add(' ').add(e.qname().prefixId());
      fail(tb.add("\n[F] ").add(res).toString());
    } catch(final QueryIOException ex) {
      error(query, ex.getCause(), error);
    } catch(final QueryException ex) {
      error(query, ex, error);
    } catch(final Exception ex) {
      Util.stack(ex);
      fail(ex);
    }
  }

  /**
   * Checks if an exception yields one of the specified error codes.
   * @param query query
   * @param ex resulting query exception
   * @param errors allowed errors
   */
  protected static void error(final String query, final QueryException ex,
      final QueryError... errors) {

    final QueryError err = ex.error();
    final String expected, result;
    if(err != null) {
      if(Arrays.asList(errors).contains(err)) return;
      Util.stack(ex);
      expected = Arrays.stream(errors).map(QueryError::name).collect(Collectors.joining("/"));
      result = err.name() + " (" + ex.getLocalizedMessage() + ')';
    } else {
      final QNm name = ex.qname();
      if(Arrays.stream(errors).anyMatch(e -> e.eq(name))) return;
      expected = Arrays.stream(errors).map(QueryError::toString).collect(Collectors.joining("/"));
      result = Token.string(name.string());
    }
    fail('\n' + (query != null ? "Query: " + query + '\n' : "") + "Error(s): " + expected +
      "\nResult: " + result);
  }

  /**
   * Runs a query.
   * @param query query string
   * @return result
   * @throws QueryException query exception
   * @throws IOException I/O exception
   */
  protected static String eval(final String query) throws QueryException, IOException {
    final ArrayOutput ao = new ArrayOutput();
    // capture the context once: a query must release locks on the same context it registered with,
    // even if the static field is reassigned (e.g. by another test class) while the query runs
    final Context ctx = context;
    try(QueryProcessor qp = new QueryProcessor(query, "", ctx, null)) {
      qp.compile();
      qp.register(ctx);
      try(Serializer ser = qp.serializer(ao)) {
        qp.value().serialize(ser);
      } finally {
        qp.close();
        qp.unregister(ctx);
      }
    }
    return ao.toString();
  }

  /**
   * Checks the query plan and the result.
   * @param query query
   * @param expected result or {@code null} for no comparison
   * @param tests queries on the query plan
   */
  protected static void check(final String query, final Object expected, final String... tests) {
    try(QueryProcessor qp = new QueryProcessor(query, context)) {
      qp.optimize();
      final FNode plan = qp.toXml();
      // compare result
      if(expected != null) {
        compare(query, qp.value().serialize().toString(), expected, plan);
      }
      // check syntax tree (checkpoints prevent optimizations)
      for(final String test : DEBUG ? new String[0] : tests) {
        final FNode doc = FDoc.build().node(plan).finish();
        try(QueryProcessor qp2 = new QueryProcessor(test, context).context(doc)) {
          if(qp2.value() != Bln.TRUE) fail(Prop.NL + "QUERY: " + query + Prop.NL +
              "OPTIMIZED: " + qp.qc.code.main + Prop.NL + "TEST: " + test + Prop.NL +
              serialize(plan));
        }
      }
    } catch(final QueryException | QueryIOException ex) {
      Util.stack(ex);
      fail(ex);
    }
  }

  /**
   * Checks types at runtime.
   * @param query query to run
   * @param expr type of expression
   */
  protected static void checkType(final String query, final TypeInfo expr) {
    checkType(query, expr.toString());
  }

  /**
   * Checks types at runtime.
   * @param query query to run
   * @param expr type of expression
   * @param result type info of result
   */
  protected static void checkType(final String query, final TypeInfo expr, final TypeInfo result) {
    checkType(query, expr + " -> " + result);
  }

  /**
   * Checks types at runtime.
   * @param query query to run
   * @param type expected type info string
   */
  private static void checkType(final String query, final String type) {
    try(ArrayOutput ao = new ArrayOutput()) {
      System.setErr(new PrintStream(ao));
      query(_PROF_TYPE.args(" " + query));
      final String returned = Token.string(ao.next()).trim();
      assertEquals(type, returned, "\nExpected: " + type + "\nReturned: " + returned);
    } finally {
      System.setErr(ERR);
    }
  }

  /**
   * Returns a test to check if the specified expression or path does not occur in the query plan.
   * @param expr expression
   * @return test string
   */
  protected static String empty(final String expr) {
    return "empty(//" + expr + ')';
  }

  /**
   * Returns a name test for a class in the query plan.
   * @param clazz expression class
   * @return name test
   */
  private static String planName(final Class<?> clazz) {
    if(!Modifier.isAbstract(clazz.getModifiers())) return Util.className(clazz);
    // query plans only contain concrete classes: expand sealed classes to their subclasses
    if(!clazz.isSealed()) throw Util.notExpected("Abstract class is not sealed: %", clazz);
    return Arrays.stream(clazz.getPermittedSubclasses()).map(Sandbox::planName).
        collect(Collectors.joining("|", "(", ")"));
  }

  /**
   * Returns a test to check if the specified expression does not occur in the query plan.
   * @param clazz name of expression
   * @return test string
   */
  protected static String empty(final Class<?> clazz) {
    return empty(planName(clazz));
  }

  /**
   * Returns a test to check if the specified function does not occur in the query plan.
   * @param func function
   * @return test string
   */
  protected static String empty(final Function func) {
    return empty(func.className());
  }

  /**
   * Returns a test to check if the specified expression or path occurs in the query plan.
   * @param expr expression
   * @return test string
   */
  protected static String exists(final String expr) {
    return "exists(//" + expr + ')';
  }

  /**
   * Returns a test to check if the specified expression occurs in the query plan.
   * @param clazz expression class
   * @return test string
   */
  protected static String exists(final Class<?> clazz) {
    return exists(planName(clazz));
  }

  /**
   * Returns a test to check if the specified function occurs in the query plan.
   * @param func function
   * @return test string
   */
  protected static String exists(final Function func) {
    return exists(func.className());
  }

  /**
   * Returns a test to check if the query plan is empty.
   * @return test string
   */
  protected static String empty() {
    return root(Empty.class);
  }

  /**
   * Returns a test to check if the root is an instance of the specified expression.
   * @param expr expression
   * @return test string
   */
  protected static String root(final String expr) {
    return "exists(QueryPlan/" + expr + ')';
  }

  /**
   * Returns a test to check if the root is an instance of the specified expression.
   * @param func function
   * @return test string
   */
  protected static String root(final Function func) {
    return root(func.className());
  }

  /**
   * Returns a test to check if the root is an instance of the specified expression.
   * @param clazz name of expression
   * @return test string
   */
  protected static String root(final Class<?> clazz) {
    return root(planName(clazz));
  }

  /**
   * Counts the number of results.
   * @param clazz expression class
   * @param count number of results
   * @return test string
   */
  protected static String count(final Class<?> clazz, final int count) {
    return count(planName(clazz), count);
  }

  /**
   * Counts the number of results.
   * @param func function
   * @param count number of results
   * @return test string
   */
  protected static String count(final Function func, final int count) {
    return count(func.className(), count);
  }

  /**
   * Counts the number of results.
   * @param expr expression
   * @param count number of results
   * @return test string
   */
  protected static String count(final String expr, final int count) {
    return "count(//" + expr + ") = " + count;
  }

  /**
   * Returns a test to check the expression type.
   * @param name name of expression
   * @param type type
   * @return test string
   */
  protected static String type(final String name, final String type) {
    return "string(//" + name + "/@type) = '" + type + "'";
  }

  /**
   * Returns a test to check the expression type.
   * @param clazz expression class
   * @param type type
   * @return test string
   */
  protected static String type(final Class<?> clazz, final String type) {
    return type(planName(clazz), type);
  }

  /**
   * Returns a test to check the function type.
   * @param func function
   * @param type type
   * @return test string
   */
  protected static String type(final Function func, final String type) {
    return type(func.className(), type);
  }

  /**
   * Returns a test to check the field names of an expression.
   * @param name name of expression
   * @param shape comma-separated field names
   * @return test string
   */
  protected static String shape(final String name, final String shape) {
    return "string(//" + name + "/@shape) = '" + shape + "'";
  }

  /**
   * Returns a test to check the field names of an expression.
   * @param clazz expression class
   * @param shape comma-separated field names
   * @return test string
   */
  protected static String shape(final Class<?> clazz, final String shape) {
    return shape(planName(clazz), shape);
  }

  /**
   * Returns a test to check the field names of a function.
   * @param func function
   * @param shape comma-separated field names
   * @return test string
   */
  protected static String shape(final Function func, final String shape) {
    return shape(func.className(), shape);
  }

  /**
   * Checks if the code of an executed query was copied from a cached template.
   * @param query executed query
   * @param cached expected result
   */
  protected static void checkCached(final XQuery query, final boolean cached) {
    final QueryInfo.Section result = query.sections().sections().get(QueryInfo.RESULT);
    assertTrue(result.entries().contains(new QueryInfo.Entry("cached", String.valueOf(cached))));
  }

  /**
   * Writes a test file.
   * @param file file
   * @param data data to write
   */
  protected static void write(final IOFile file, final String data) {
    try {
      file.write(data);
    } catch(final IOException ex) {
      Util.stack(ex);
      fail(ex);
    }
  }

  /**
   * Waits until a condition is met, and fails if it is not met within 20 seconds.
   * @param condition condition
   */
  protected static void waitUntil(final BooleanSupplier condition) {
    final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
    while(!condition.getAsBoolean()) {
      if(System.nanoTime() > end) fail("Condition was not met in time.");
      Performance.sleep(10);
    }
  }

  /**
   * Waits until code that is based on the files written so far can be cached.
   */
  protected static void awaitCacheable() {
    final long written = System.currentTimeMillis();
    waitUntil(() -> IOFile.timeLimit() > written);
  }

  /**
   * Waits until a query yields {@code true}, and fails if it does not within 20 seconds.
   * @param query query
   */
  protected static void waitUntil(final String query) {
    waitUntil(() -> query(query).equals("true"));
  }

  /**
   * Waits until a job has been registered.
   * @param id job ID
   * @return job ID
   */
  protected static String awaitActive(final String id) {
    waitUntil(() -> context.jobs.active.get(id) != null);
    return id;
  }

  /**
   * Creates the sandbox.
   */
  public static void initSandbox() {
    final IOFile sb = sandbox();
    // discard leftovers of a run that could not clean up after itself
    sb.delete();
    if(!sb.md()) fail("Sandbox could not be created.");

    final String path = sb.path();
    Prop.put(StaticOptions.DBPATH, path + "/data");
    Prop.put(StaticOptions.WEBPATH, path + "/webapp");
    Prop.put(StaticOptions.RESTXQPATH, path + "/webapp");
    Prop.put(StaticOptions.REPOPATH, path + "/repo");
    Prop.put(StaticOptions.SERVERPORT, Integer.toString(DB_PORT));
    context = new Context();
    context.queryCache.forced = CACHED;
    if(DEBUG) context.setExternal((QueryDebugger) stop -> QueryDebugger.Command.INTO);

    // disable loop unrolling and function inlining
    context.options.set(MainOptions.UNROLLLIMIT, 0);
    context.options.set(MainOptions.INLINELIMIT, 0);
  }

  /**
   * Removes test databases and closes the database context.
   */
  public static void finishSandbox() {
    context.close();
    Prop.clear();
    // cleanup: remove project specific system properties
    System.getProperties().keySet().removeIf(key -> key.toString().startsWith(Prop.DBPREFIX));
    if(!sandbox().delete()) fail("Sandbox could not be deleted.");
  }

  /**
   * Triggers function inlining.
   * @param enable flag
   */
  protected static void inline(final boolean enable) {
    context.options.set(MainOptions.INLINELIMIT, enable ? MainOptions.INLINELIMIT.value() : 0);
  }

  /**
   * Triggers loop unrolling.
   * @param enable flag
   */
  protected static void unroll(final boolean enable) {
    context.options.set(MainOptions.UNROLLLIMIT, enable ? MainOptions.UNROLLLIMIT.value() : 0);
  }

  /**
   * Creates a new, sandboxed server instance.
   * @param args additional arguments
   * @return server instance
   * @throws IOException I/O exception
   */
  public static BaseXServer createServer(final String... args) throws IOException {
    final StringList sl = new StringList("-p" + DB_PORT, "-z", "-c", "password " + NAME, "-q");
    final BaseXServer server = new BaseXServer(sl.add(args).finish());
    server.context.soptions.set(StaticOptions.DBPATH, sandbox().path());
    return server;
  }

  /**
   * Stops a server instance.
   * @param server server (can be {@code null})
   * @throws IOException I/O exception
   */
  public static void stopServer(final BaseXServer server) throws IOException {
    if(server != null) server.stop();
  }

  /**
   * Creates a client instance.
   * @param login optional login data
   * @return client instance
   * @throws IOException I/O exception
   */
  public static ClientSession createClient(final String... login) throws IOException {
    final String username = login.length > 0 ? login[0] : UserText.ADMIN;
    final String password = login.length > 1 ? login[1] : NAME;
    LOGINS.acquireUninterruptibly();
    try {
      return new ClientSession(S_LOCALHOST, DB_PORT, username, password);
    } finally {
      LOGINS.release();
    }
  }

  /**
   * Returns the sandbox database path.
   * @return database path
   */
  public static IOFile sandbox() {
    return new IOFile(Prop.TEMPDIR, NAME + '-' + ProcessHandle.current().pid() + '/');
  }

  /**
   * Normalizes newlines in a query result.
   * @param result input string
   * @return normalized string
   */
  public static String normNL(final String result) {
    return result.replaceAll("(\r?\n|\r)", "\n");
  }

  /**
   * Returns a context value reference string that will not be optimized at compile time.
   * @return container
   */
  public static String wrapContext() {
    return " data(attribute _ { . })";
  }

  /**
   * Returns a value string that will not be optimized at compile time.
   * @param value value to return
   * @return container
   */
  public static String wrap(final Object value) {
    return " data(attribute _ { '" + value + "' })";
  }

  /**
   * Returns a node copy string whose contents and parent are unknown at compile time.
   * @param node node constructor
   * @return query string
   */
  public static String opaque(final String node) {
    return " (" + node + " update {})";
  }

  /**
   * Runs a task concurrently in the specified number of threads and waits for all to finish.
   * The first error raised in any thread is propagated to the caller.
   * @param count number of parallel threads
   * @param task task to run in each thread
   * @throws Exception exception
   */
  protected static void parallel(final int count, final Callable<?> task) throws Exception {
    parallel(Collections.nCopies(count, task));
  }

  /**
   * Runs tasks concurrently (one thread per task) and waits for all to finish.
   * The first error raised in any thread is propagated to the caller.
   * @param tasks tasks to run in parallel
   * @throws Exception exception
   */
  protected static void parallel(final List<? extends Callable<?>> tasks) throws Exception {
    final int size = tasks.size();
    final ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, size));
    try {
      // results are consumed in completion order, so a hanging task cannot mask an error
      final CompletionService<Object> service = new ExecutorCompletionService<>(pool);
      final ArrayList<Future<?>> futures = new ArrayList<>(size);
      for(final Callable<?> task : tasks) futures.add(service.submit(task::call));
      for(int t = 0; t < size; t++) {
        try {
          service.take().get();
        } catch(final ExecutionException ex) {
          for(final Future<?> future : futures) future.cancel(true);
          throw ex;
        }
      }
    } finally {
      pool.shutdownNow();
    }
  }

  /** Client. */
  public static final class SandboxClient extends Thread {
    /** Start signal. */
    private final CountDownLatch startSignal;
    /** Stop signal. */
    private final CountDownLatch stopSignal;
    /** Client session. */
    private final ClientSession session;
    /** Command. */
    private final Command cmd;
    /** Fail flag. */
    public String error;

    /**
     * Client constructor.
     * @param c command to execute
     * @param start start signal
     * @param stop stop signal
     * @throws IOException I/O exception
     */
    public SandboxClient(final Command c, final CountDownLatch start, final CountDownLatch stop)
        throws IOException {

      session = createClient();
      cmd = c;
      startSignal = start;
      stopSignal = stop;
      start();
    }

    @Override
    public void run() {
      try(ClientSession cs = session) {
        if(startSignal != null) startSignal.await();
        cs.execute(cmd);
      } catch(final Throwable ex) {
        error = "\n" + cmd + '\n' + ex;
      } finally {
        if(stopSignal != null) stopSignal.countDown();
      }
    }
  }
}
