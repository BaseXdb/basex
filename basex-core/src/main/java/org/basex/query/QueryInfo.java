package org.basex.query;

import static org.basex.core.Text.*;
import static org.basex.util.Token.*;

import java.util.*;
import java.util.concurrent.atomic.*;

import org.basex.core.*;
import org.basex.core.locks.*;
import org.basex.io.*;
import org.basex.io.serial.*;
import org.basex.query.parse.*;
import org.basex.query.value.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.seq.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * This class remembers descriptive query information sent back to the client.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class QueryInfo {
  /** Maximum byte size for compilation and evaluation output. */
  private static final int MAX = 1 << 20;
  /** Maximum byte size for compilation and evaluation output per line. */
  private static final int MAX_LINE = 1 << 14;

  /** Section key. */
  public static final String TIMING = "timing";
  /** Section key. */
  public static final String EVALUATION = "evaluation";
  /** Section key. */
  public static final String PROFILING = "profiling";
  /** Section key. */
  public static final String RESULT = "result";
  /** Section key. */
  public static final String OPTIMIZED_QUERY = "optimized-query";
  /** Section key. */
  public static final String OPTIMIZATION = "optimization";
  /** Section key. */
  public static final String COMPILATION = "compilation";
  /** Section key. */
  public static final String QUERY = "query";
  /** Section key: the error message of a failed query. */
  public static final String ERROR = "error";
  /** Section key. */
  public static final String PLAN = "plan";
  /** Entry key of the total time. */
  public static final String TOTAL = "total";

  /** Parsing time (nanoseconds). */
  public final AtomicLong parsing = new AtomicLong();
  /** Compilation time (nanoseconds). */
  public final AtomicLong compiling = new AtomicLong();
  /** Optimization time (nanoseconds). */
  public final AtomicLong optimizing = new AtomicLong();
  /** Evaluation time (nanoseconds). */
  public final AtomicLong evaluating = new AtomicLong();
  /** Serialization time (nanoseconds). */
  public final AtomicLong serializing = new AtomicLong();

  /** Compilation info. */
  private final Infos compile = new Infos(true);
  /** Optimization info. */
  private final Infos optimize = new Infos(true);
  /** Evaluation info. */
  private final Infos evaluate = new Infos(false);
  /** Remarks of the optimizer without duplicates. */
  private final Remarks remarks = new Remarks();
  /** Profiled function calls. */
  public final FuncProfile profile = new FuncProfile();

  /** Verbose info. */
  final boolean verbose;
  /** Report reasons for missing index access. */
  public boolean explain;
  /** Collect remarks on all optimizations. */
  public boolean detailed;
  /** Number of runs. */
  private final int runs;

  /** Runtime flag. */
  boolean runtime;
  /** Indicates if the code was copied from a cached template. */
  private boolean cached;
  /** Query string (can be {@code null}). */
  String query;
  /** Serialized query plan (can be {@code null}). */
  private String queryPlan;

  /**
   * Constructor.
   * @param context database context
   */
  public QueryInfo(final Context context) {
    this(context, context.options.get(MainOptions.QUERYINFO));
  }

  /**
   * Constructor with a custom verbosity.
   * @param context database context
   * @param verbose collect verbose query information
   */
  public QueryInfo(final Context context, final boolean verbose) {
    this.verbose = verbose;
    explain = verbose;
    runs = Math.max(1, context.options.get(MainOptions.RUNS));
  }

  /**
   * Resets the info of a previous execution.
   */
  public void reset() {
    cached = false;
    compile.reset();
    optimize.reset();
    evaluate.reset();
    synchronized(remarks) {
      remarks.map.clear();
    }
    profile.reset();
  }

  /**
   * Adopts the compilation info of another query.
   * @param source query info of the other query
   */
  void adopt(final QueryInfo source) {
    cached = true;
    if(verbose) compile.adopt(source.compile);
    // cached code has no details, and thus no nested remarks
    synchronized(remarks) {
      for(final Remark remark : source.remarks()) remarks.add(remark);
    }
  }

  /**
   * Indicates if info on optimizations is still collected.
   * @param dynamic dynamic compilation
   * @return result of check
   */
  boolean active(final boolean dynamic) {
    return verbose && !(dynamic ? optimize : compile).full() || detailed;
  }

  /**
   * Creates a message with some compilation info and a remark for a position in the code.
   * @param dynamic dynamic compilation
   * @param severity severity of the remark
   * @param info input info (can be {@code null})
   * @param nested messages on the steps of the optimization (can be {@code null})
   * @param string compilation info
   * @param ext text extensions
   * @return message, or {@code null} if nothing is collected or if the info string is empty
   */
  Message message(final boolean dynamic, final Severity severity, final InputInfo info,
      final List<Message> nested, final String string, final Object... ext) {

    final Infos infos = dynamic ? optimize : compile;
    // details are only collected on request
    final InputInfo ii = severity != Severity.INFO || detailed ? info : null;
    // if the limit is exceeded, messages are still added to steps that have already been collected
    final boolean text = verbose && (!infos.full() ||
      nested != null && Checks.any(nested, message -> message.line != null));
    if(!text && ii == null) return null;

    final String message = info(string, ext);
    if(message.isEmpty()) return null;
    String line = null;
    if(text) {
      line = runtime ? "RUNTIME: " + message : message;
      if(runtime && Prop.debug) Util.stack(line);
      infos.reserve(line);
    }

    // a step with the same info string is replaced by its own steps
    final Remark remark = ii != null ? new Remark(ii, message, severity) : null;
    final List<Message> steps = new ArrayList<>();
    if(nested != null) {
      for(final Message step : nested) {
        if(line != null ? line.equals(step.line) : remark.equals(step.remark))
          steps.addAll(step.nested);
        else steps.add(step);
      }
    }
    return new Message(line, remark, steps);
  }

  /**
   * Adds a message and its steps.
   * @param dynamic dynamic compilation
   * @param message message
   */
  void add(final boolean dynamic, final Message message) {
    final List<Entry> entries = new ArrayList<>();
    synchronized(remarks) {
      add(message, 0, entries, remarks);
    }
    if(!entries.isEmpty()) (dynamic ? optimize : compile).add(entries);
  }

  /**
   * Adds the remark of a message and its steps, and collects the info strings.
   * @param message message
   * @param level nesting level
   * @param entries entries
   * @param target target for the remark
   */
  private void add(final Message message, final int level, final List<Entry> entries,
      final Remarks target) {
    if(message.line != null) entries.add(new Entry(null, message.line, level));
    // only details are nested: other remarks precede them
    final Remark remark = message.remark;
    final Remarks steps = remark == null ? target :
      (remark.severity == Severity.INFO ? target : remarks).add(remark);
    for(final Message step : message.nested) add(step, level + 1, entries, steps);
  }

  /**
   * Creates an info string.
   * @param string compilation info
   * @param ext text extensions
   * @return info string
   */
  private static String info(final String string, final Object... ext) {
    final TokenList list = new TokenList(ext.length);
    for(final Object e : ext) list.add(QueryError.normalize(e, null));
    return Util.info(string, (Object[]) list.finish());
  }

  /**
   * Returns the remarks of the optimizer.
   * @return remarks, followed by details
   */
  public ArrayList<Remark> remarks() {
    final ArrayList<Remark> list = new ArrayList<>();
    synchronized(remarks) {
      remarks.collect(new ArrayList<>(), list);
    }
    list.sort(Comparator.comparing(remark -> remark.severity == Severity.INFO));
    return list;
  }

  /**
   * Adds some evaluation info.
   * @param string evaluation info
   */
  void evalInfo(final String string) {
    if(verbose && !evaluate.full()) {
      final String line = string(chop(token(string), MAX_LINE));
      evaluate.reserve(line);
      evaluate.add(List.of(new Entry(null, line)));
    }
  }

  /**
   * Returns detailed query information.
   * @param qp query processor
   * @param sections sections
   * @param success success flag
   * @return query information
   */
  public String toString(final QueryProcessor qp, final Sections sections, final boolean success) {
    final TokenBuilder tb = new TokenBuilder();
    // the command line has an order of its own: it follows the phases of a query
    for(final String key : verbose ? new String[] { QUERY, COMPILATION, OPTIMIZATION,
        OPTIMIZED_QUERY, EVALUATION, PROFILING, TIMING, RESULT } : new String[] { PROFILING }) {
      final Section section = sections.sections().get(key);
      if(section == null) continue;
      // an empty line precedes a section: the last one is not followed by one
      tb.add(NL).add(Strings.titleCase(key)).add(COL).add(NL);
      for(final String line : lines(section)) tb.add(line).add(NL);
    }
    if(success) {
      // name query files, but not directories (the default for query strings)
      final StaticContext sc = qp.mainSc();
      final IO baseIO = sc.baseIO();
      final String name = baseIO == null || endsWith(sc.baseURI().string(), '/') ? "" :
        " \"" + baseIO.name() + '"';
      tb.add(NL).addExt(QUERY_EXECUTED_X_X, name, Performance.formatNano(total(), runs));
    }
    return tb.toString();
  }

  /**
   * Returns structured query information.
   * @param qp query processor
   * @param hits number of returned hits
   * @param locks read and write locks (can be {@code null})
   * @return query information
   * @throws QueryException query exception
   */
  public XQMap toMap(final QueryProcessor qp, final long hits, final Locks locks)
      throws QueryException {

    // the query plan is part of the information
    plan(qp);
    final MapBuilder mb = new MapBuilder();
    for(final Map.Entry<String, Section> section :
        toSections(qp, -1, hits, locks).sections().entrySet()) {
      final String key = section.getKey();
      mb.put(key, key.equals(PROFILING) ? profile.toArray() : value(section.getValue()));
    }
    return mb.map();
  }

  /**
   * Returns the value of a section: a string for a block of text, a map for labeled entries,
   * and an array for a plain list.
   * @param section section
   * @return value
   * @throws QueryException query exception
   */
  private static Value value(final Section section) throws QueryException {
    final List<Entry> entries = section.entries();
    if(section.text()) return Str.get(entries.getFirst().value());
    if(entries.getFirst().key() != null) {
      final MapBuilder mb = new MapBuilder();
      for(final Entry entry : entries) mb.put(entry.key(), entry.value());
      return mb.map();
    }
    final TokenList list = new TokenList(entries.size());
    for(final Entry entry : entries) list.add(indent(entry.level()) + entry.value());
    return XQArray.items(StrSeq.get(list));
  }

  /**
   * Returns the query information, section by section; every output chooses its own order.
   * @param qp query processor
   * @param printed printed bytes; if negative, the result was not serialized
   * @param hits number of returned hits
   * @param locks read and write locks (can be {@code null})
   * @return sections
   */
  public Sections toSections(final QueryProcessor qp, final long printed, final long hits,
      final Locks locks) {

    final SequencedMap<String, Section> map = new LinkedHashMap<>();
    final List<Entry> timing = new ArrayList<>(6);
    final LongList times = new LongList(6);
    time("parsing", parsing.get(), timing, times);
    time("compiling", compiling.get(), timing, times);
    time("optimizing", optimizing.get(), timing, times);
    time("evaluating", evaluating.get(), timing, times);
    // the result of a job is serialized by its caller: there is nothing to report
    if(printed >= 0) time("serializing", serializing.get(), timing, times);
    time(TOTAL, total(), timing, times);
    map.put(TIMING, new Section(false, timing));

    if(!evaluate.isEmpty()) map.put(EVALUATION, new Section(false, evaluate.entries()));

    final List<Entry> functions = profile.entries();
    if(!functions.isEmpty()) map.put(PROFILING, new Section(false, functions));

    final List<Entry> result = new ArrayList<>(6);
    result.add(new Entry("items", String.valueOf(hits)));
    result.add(new Entry("updates", String.valueOf(qp.updates())));
    if(printed >= 0) result.add(new Entry("bytes", Performance.formatHuman(printed)));
    result.add(new Entry("cached", String.valueOf(cached)));
    if(locks != null) {
      result.add(new Entry("reads", locks.reads.toString()));
      result.add(new Entry("writes", locks.writes.toString()));
    }
    map.put(RESULT, new Section(false, result));

    // without main module (e.g. if parsing failed), type declarations may be unresolved
    if(verbose) map.put(OPTIMIZED_QUERY, text(qp.qc.code.main != null ? qp.qc.toString() :
      qp.qc.funcs.toString()));
    if(!optimize.isEmpty()) map.put(OPTIMIZATION, new Section(false, optimize.entries()));
    if(!compile.isEmpty()) map.put(COMPILATION, new Section(false, compile.entries()));
    if(verbose && query != null) {
      map.put(QUERY, text(removeComments(query, Integer.MAX_VALUE)));
    }
    // the plan is included if it was serialized while the query was compiled
    if(queryPlan != null) map.put(PLAN, text(queryPlan));

    return new Sections(map, times);
  }

  /**
   * Removes comments from the specified string and returns the first characters of a query.
   * @param query query string
   * @param max maximum length of string to return
   * @return result
   */
  public static String removeComments(final String query, final int max) {
    final SyntaxTree tree = QueryParser.parse(SyntaxTree.input(query));
    return string(chop(normalize(tree.withoutComments()), max));
  }

  /**
   * Returns the lines with which a section is displayed.
   * @param section section
   * @return lines
   */
  public static StringList lines(final Section section) {
    final StringList sl = new StringList();
    final List<Entry> entries = section.entries();
    if(section.text()) {
      for(final String line : entries.getFirst().value().split("\r?\n", -1)) sl.add(line);
    } else {
      for(final Entry entry : entries) {
        sl.add(indent(entry.level()) + LI +
            (entry.key() != null ? Strings.titleCase(entry.key()) + COLS : "") + entry.value());
      }
    }
    return sl;
  }

  /**
   * Returns the indentation of a nested message.
   * @param level nesting level
   * @return string
   */
  static String indent(final int level) {
    return "  ".repeat(level);
  }

  /**
   * Adds the time of a query phase.
   * @param key key
   * @param nano time (nanoseconds)
   * @param timing timing entries
   * @param times times (nanoseconds)
   */
  private void time(final String key, final long nano, final List<Entry> timing,
      final LongList times) {
    timing.add(new Entry(key, Performance.formatNano(nano, runs)));
    times.add(nano);
  }

  /**
   * Returns a section with a single block of text.
   * @param text text
   * @return section
   */
  private static Section text(final String text) {
    return new Section(true, List.of(new Entry(null, text)));
  }

  /**
   * Returns the query plan, preceded by its heading.
   * @param qp query processor
   * @return heading and plan; empty if the plan cannot be serialized
   */
  public String planInfo(final QueryProcessor qp) {
    final String xml = plan(qp);
    return xml == null ? "" : NL + Strings.titleCase(PLAN) + COL + NL + xml;
  }

  /**
   * Returns the query plan, and serializes it if this has not happened yet.
   * @param qp query processor
   * @return query plan, or {@code null} if it cannot be serialized
   */
  public String plan(final QueryProcessor qp) {
    if(queryPlan == null) {
      try {
        // the serializer breaks lines as the platform does; a string value uses linefeeds
        queryPlan = qp.toXml().serialize(SerializerMode.INDENT.get()).toString().
            replace("\r\n", "\n");
      } catch(final QueryIOException ex) {
        Util.debug(ex);
      }
    }
    return queryPlan;
  }

  /**
   * Returns the total evaluation time.
   * @return time (nanoseconds)
   */
  private long total() {
    return parsing.get() + compiling.get() + optimizing.get() + evaluating.get() +
        serializing.get();
  }

  /**
   * Remark on a position in the code.
   * @param info position in the code
   * @param message message
   * @param severity severity
   * @param level nesting level, relative to the preceding remarks on the same line
   */
  public record Remark(InputInfo info, String message, Severity severity, int level) {
    /**
     * Constructor for a remark that is not nested.
     * @param info position in the code
     * @param message message
     * @param severity severity
     */
    public Remark(final InputInfo info, final String message, final Severity severity) {
      this(info, message, severity, 0);
    }

    /**
     * Checks if this remark refers to the same line as another one.
     * @param remark other remark
     * @return result of check
     */
    private boolean sameLine(final Remark remark) {
      return info.line() == remark.info.line() && Objects.equals(info.path(), remark.info.path());
    }

    /**
     * Merges two remarks on the same line.
     * @param remark remark to be appended
     * @return merged remark with the higher severity
     */
    public Remark merge(final Remark remark) {
      return new Remark(info, message + '\n' + remark.message,
        severity.compareTo(remark.severity) < 0 ? remark.severity : severity);
    }
  }

  /**
   * Message on an optimization.
   * @param line info string ({@code null} if it is not collected)
   * @param remark remark ({@code null} if it is not collected)
   * @param nested messages on the steps of the optimization
   */
  record Message(String line, Remark remark, List<Message> nested) {
    /**
     * Checks if this message has no steps and repeats another one.
     * @param message other message
     * @return result of check
     */
    boolean repeats(final Message message) {
      return nested.isEmpty() && Objects.equals(line, message.line) &&
          Objects.equals(remark, message.remark);
    }
  }

  /**
   * Entry of a section.
   * @param key key ({@code null} if the entry has no label)
   * @param value value
   * @param level nesting level
   */
  public record Entry(String key, String value, int level) {
    /**
     * Constructor for an entry that is not nested.
     * @param key key ({@code null} if the entry has no label)
     * @param value value
     */
    public Entry(final String key, final String value) {
      this(key, value, 0);
    }
  }

  /**
   * Section of the query information.
   * @param text entries form a block of text, not a list
   * @param entries entries
   */
  public record Section(boolean text, List<Entry> entries) { }

  /**
   * Structured query information.
   * @param sections sections, keyed by their name
   * @param times times of the query phases (nanoseconds)
   */
  public record Sections(SequencedMap<String, Section> sections, LongList times) { }

  /**
   * Remarks without duplicates, and their steps.
   */
  private static final class Remarks {
    /** Remarks with their steps. */
    private final Map<Remark, Remarks> map = new LinkedHashMap<>();

    /**
     * Adds a remark.
     * @param remark remark
     * @return steps of the remark
     */
    private Remarks add(final Remark remark) {
      return map.computeIfAbsent(remark, r -> new Remarks());
    }

    /**
     * Collects all remarks and assigns their nesting levels.
     * @param parents parent remarks
     * @param list resulting list
     */
    private void collect(final ArrayList<Remark> parents, final List<Remark> list) {
      map.forEach((remark, steps) -> {
        final int level = (int) parents.stream().filter(remark::sameLine).count();
        list.add(new Remark(remark.info, remark.message, remark.severity, level));
        parents.add(remark);
        steps.collect(parents, list);
        parents.removeLast();
      });
    }
  }

  /**
   * Info strings of a single query phase, bounded by a maximum size.
   */
  private static final class Infos {
    /** Entries with info strings. */
    private final List<Entry> list = new ArrayList<>();
    /** Added entries, used to skip duplicates (can be {@code null}). */
    private final Set<List<Entry>> unique;
    /** Size of the collected strings, including those that have not been added yet. */
    private int size;

    /**
     * Constructor.
     * @param distinct skip duplicates
     */
    private Infos(final boolean distinct) {
      unique = distinct ? new HashSet<>() : null;
    }

    /**
     * Increases the size before an info string is added.
     * @param info info string
     */
    private synchronized void reserve(final String info) {
      size += token(info).length;
    }

    /**
     * Adds an info string and its steps.
     * @param entries entries
     */
    private synchronized void add(final List<Entry> entries) {
      if(unique != null) {
        if(!unique.add(entries)) {
          for(final Entry entry : entries) size -= token(entry.value()).length;
          return;
        }
        // the info string will be skipped if it is repeated without steps
        if(entries.size() > 1) unique.add(List.of(entries.getFirst()));
      }
      list.addAll(entries);
    }

    /**
     * Adopts the entries of another instance.
     * @param infos other instance
     */
    private synchronized void adopt(final Infos infos) {
      list.addAll(infos.list);
      unique.addAll(infos.unique);
      size += infos.size;
    }

    /**
     * Returns the info strings as the entries of a section.
     * @return entries
     */
    private synchronized List<Entry> entries() {
      final List<Entry> entries = new ArrayList<>(list);
      if(size >= MAX) entries.add(new Entry(null, DOTS));
      return entries;
    }

    /**
     * Indicates if no info has been collected.
     * @return result of check
     */
    private synchronized boolean isEmpty() {
      return list.isEmpty();
    }

    /**
     * Indicates if the maximum size has been reached.
     * @return result of check
     */
    private synchronized boolean full() {
      return size >= MAX;
    }

    /**
     * Discards all info strings.
     */
    private synchronized void reset() {
      list.clear();
      if(unique != null) unique.clear();
      size = 0;
    }
  }
}
