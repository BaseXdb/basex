package org.basex.query;

import static org.basex.query.QueryText.*;

import java.math.*;
import java.util.*;
import java.util.stream.*;

import org.basex.query.QueryInfo.*;
import org.basex.query.func.*;
import org.basex.query.util.list.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.util.*;

/**
 * Calls and runtime of user-defined functions.
 * Calls are recorded by a single thread; the results of several profiles can be merged.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FuncProfile {
  /** Results of a function. */
  static final class Result {
    /** Name and arity of the function. */
    private final String name;
    /** Number of calls. */
    private long calls;
    /** Runtime (nanoseconds). */
    private long total;
    /** Runtime without the time of called functions (nanoseconds). */
    private long self;
    /** Number of active calls. */
    private int active;

    /**
     * Constructor.
     * @param name name and arity of the function
     */
    private Result(final String name) {
      this.name = name;
    }

    @Override
    public String toString() {
      return calls == 0 ? PROFUNCALLED : Util.info(PROFCALLS_X_X_X,
        String.format(Locale.ENGLISH, "%,d %s", calls, Strings.plural("call", calls)),
        Performance.formatTime(total / 1e9), Performance.formatTime(self / 1e9));
    }
  }

  /**
   * Active function call.
   * @param result results of the function
   * @param nested time of the functions called so far by the caller (nanoseconds)
   * @param start start time (nanoseconds)
   */
  public record Call(Result result, long nested, long start) { }

  /** Results, indexed by the positions of the functions. */
  private final Map<InputInfo, Result> results = new LinkedHashMap<>();
  /** Time of the functions called by the current function (nanoseconds). */
  private long nested;

  /**
   * Registers a function.
   * @param func function
   */
  public synchronized void add(final StaticFunc func) {
    result(func);
  }

  /**
   * Adds the results of another profile.
   * @param profile profile
   */
  synchronized void add(final FuncProfile profile) {
    profile.results.forEach((info, result) -> {
      final Result target = results.computeIfAbsent(info, ii -> new Result(result.name));
      target.calls += result.calls;
      target.total += result.total;
      target.self += result.self;
    });
  }

  /**
   * Starts a function call.
   * @param func function
   * @return function call
   */
  public Call start(final StaticFunc func) {
    final Result result = result(func);
    result.calls++;
    result.active++;
    final long outer = nested;
    nested = 0;
    return new Call(result, outer, System.nanoTime());
  }

  /**
   * Finishes a function call.
   * @param call function call
   */
  public void finish(final Call call) {
    final long time = System.nanoTime() - call.start;
    final Result result = call.result;
    result.self += time - nested;
    // recursive calls are included in the time of the outermost call
    if(--result.active == 0) result.total += time;
    nested = call.nested + time;
  }

  /**
   * Discards all results.
   */
  synchronized void reset() {
    results.clear();
  }

  /**
   * Returns the results as remarks.
   * @return remarks
   */
  public synchronized ArrayList<Remark> remarks() {
    final ArrayList<Remark> remarks = new ArrayList<>(results.size());
    results.forEach((info, result) -> remarks.add(new Remark(info, result.toString(),
      result.calls == 0 ? Severity.WARNING : Severity.INFO)));
    return remarks;
  }

  /**
   * Returns the results of all called functions, with the most expensive functions first.
   * @return entries
   */
  synchronized List<Entry> entries() {
    if(results.isEmpty()) return List.of();
    return called().map(result -> new Entry(null, result.name + ": " + result)).toList();
  }

  /**
   * Returns the results of all called functions as maps, with the most expensive functions first.
   * @return array with maps
   * @throws QueryException query exception
   */
  synchronized XQArray toArray() throws QueryException {
    final ItemList list = new ItemList(results.size());
    for(final Result result : called().toList()) {
      list.add(new MapBuilder().put("function", result.name).put("calls", Itr.get(result.calls)).
        put("total", millis(result.total)).put("self", millis(result.self)).map());
    }
    return XQArray.items(list.value());
  }

  /**
   * Returns the results of all called functions, with the most expensive functions first.
   * @return results
   */
  private Stream<Result> called() {
    return results.values().stream().filter(result -> result.calls != 0).
      sorted(Comparator.comparingLong(result -> -result.self));
  }

  /**
   * Converts a runtime to milliseconds.
   * @param nano runtime (nanoseconds)
   * @return milliseconds
   */
  private static Dec millis(final long nano) {
    return Dec.get(BigDecimal.valueOf(nano, 6));
  }

  /**
   * Returns the results of a function.
   * @param func function
   * @return results
   */
  private Result result(final StaticFunc func) {
    Result result = results.get(func.info);
    if(result == null) {
      result = new Result(Strings.concat(func.name.prefixString(), '#', func.arity()));
      results.put(func.info, result);
    }
    return result;
  }
}
