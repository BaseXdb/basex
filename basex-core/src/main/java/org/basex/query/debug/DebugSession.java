package org.basex.query.debug;

import static org.basex.query.QueryError.*;

import java.io.*;
import java.util.*;
import java.util.List;

import org.basex.core.jobs.*;
import org.basex.core.locks.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.debug.QueryDebugger.*;
import org.basex.query.expr.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.util.hash.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.var.*;
import org.basex.util.*;

/**
 * Debug session of a job: decides at which checkpoints a query is stopped.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DebugSession {
  /** Comparator for file paths, which can be {@code null}. */
  public static final Comparator<String> PATHS = Comparator.nullsFirst(IO.COMPARATOR);
  /** Maximum number of calls that are passed on to the debugger. */
  private static final int MAX_FRAMES = 1000;

  /** Debugger. */
  private final QueryDebugger debugger;
  /** First position of each line at which the debugger can stop, grouped by path. */
  private final Map<String, TreeMap<Integer, DebugPosition>> positions = new TreeMap<>(PATHS);
  /** Texts of the parsed files, indexed by their paths. */
  private final TreeMap<String, byte[]> sources = new TreeMap<>(PATHS);
  /** Lines and breakpoints, grouped by path. */
  private final Map<String, Map<Integer, Breakpoint>> breakpoints = new TreeMap<>(PATHS);
  /** Target of the next command (can be {@code null}). */
  private InputInfo target;
  /** Position of the target (can be {@code null}). */
  private volatile DebugPosition targetPos;
  /** Indicates if the query is to be stopped at the next checkpoint. */
  private volatile boolean pause;

  /** Active calls. */
  private final ArrayList<Call> calls = new ArrayList<>();
  /** Thread of the query (can be {@code null}). */
  private Thread thread;
  /** Current command (can be {@code null}). */
  private Command command;
  /** Number of active calls at the last stop. */
  private int depth;
  /** Active try clauses. */
  private final ArrayList<Checkpoint> tries = new ArrayList<>();
  /** Last reported error (can be {@code null}). */
  private QueryException error;
  /** Last function that has returned since the last stop, and its result (can be {@code null}). */
  private Variable returned;
  /** Number of active calls after the last function has returned. */
  private int returnedDepth;
  /** Indicates if an expression is evaluated for the debugger. */
  private boolean evaluating;

  /**
   * Active call with the state of the last checkpoint.
   * @param label function or variable (can be empty)
   * @param checkpoint checkpoint
   * @param qc query context
   * @param fp frame pointer
   * @param focus copy of the query focus
   */
  private record Call(String label, Checkpoint checkpoint, QueryContext qc, int fp,
      QueryFocus focus) { }

  /**
   * Constructor.
   * @param debugger debugger
   * @param command initial command ({@code null}: stop at the first expression, unless breakpoints
   *   or a target have been assigned to the evaluated code)
   */
  public DebugSession(final QueryDebugger debugger, final Command command) {
    this.debugger = debugger;
    this.command = command;
  }

  // CONTROL ======================================================================================

  /**
   * Assigns the breakpoints of a file, and moves them to the next lines with checkpoints.
   * @param path path
   * @param lines lines in ascending order and breakpoints
   */
  public synchronized void breakpoints(final String path, final Map<Integer, Breakpoint> lines) {
    breakpoints.put(path, lines);
    assign(path);
  }

  /**
   * Assigns a line at which the query is stopped once.
   * @param path path
   * @param line line
   */
  public synchronized void target(final String path, final int line) {
    target = new InputInfo(path, line, 1);
    assign(path);
  }

  /**
   * Stops the query at the next checkpoint.
   */
  public void pause() {
    pause = true;
  }

  /**
   * Returns the lines of a file at which the query can be stopped.
   * @param path path
   * @return line numbers (can be {@code null})
   */
  public synchronized TreeSet<Integer> lines(final String path) {
    final TreeMap<Integer, DebugPosition> map = positions.get(path);
    return map != null ? new TreeSet<>(map.keySet()) : null;
  }

  /**
   * Indicates if an error is the last one that was reported to the debugger.
   * @param ex error (can be {@code null})
   * @return result of check
   */
  public boolean reported(final Throwable ex) {
    return ex != null && Util.rootException(ex) == error;
  }

  // PARSING ======================================================================================

  /**
   * Registers the text to which the positions of a file refer, unless it is already known.
   * @param path path (can be {@code null})
   * @param text text (UTF-8, normalized line endings)
   */
  public synchronized void source(final String path, final byte[] text) {
    // nested queries may have the base URI of a file
    sources.putIfAbsent(path, text);
  }

  /**
   * Returns the text to which the positions of a file refer.
   * @param path path
   * @return text (can be {@code null})
   */
  public synchronized byte[] source(final String path) {
    return sources.get(path);
  }

  /**
   * Registers the position of a checkpoint.
   * @param info start of the expression
   * @param start start offset
   * @param end end offset
   * @param into indicates if {@link Command#INTO} stops at this position
   * @param over indicates if the other steps stop at this position
   * @return position
   */
  public synchronized DebugPosition position(final InputInfo info, final int start, final int end,
      final boolean into, final boolean over) {
    // nested queries that are passed as strings have an empty path
    final String path = info.path();
    final boolean file = path == null || !path.isEmpty();
    final DebugPosition pos = new DebugPosition(info, start, end, file && into, file && over);
    if(!pos.silent()) {
      final TreeMap<Integer, DebugPosition> map =
          positions.computeIfAbsent(path, k -> new TreeMap<>());
      final DebugPosition old = map.get(info.line());
      // file has been parsed again
      if(old != null && start == old.start && end == old.end && into == old.into &&
          over == old.over) return old;
      // positions at which all steps stop are preferred
      if(old == null || (over == old.over ? start <= old.start : over)) {
        if(old != null) old.breakpoint = null;
        map.put(info.line(), pos);
      }
    }
    return pos;
  }

  /**
   * Assigns the breakpoints of a file to the positions.
   * @param path path (can be {@code null})
   */
  public synchronized void assign(final String path) {
    final TreeMap<Integer, DebugPosition> map = positions.get(path);
    if(map == null) return;
    final HashMap<DebugPosition, Breakpoint> assigned = new HashMap<>();
    breakpoints.getOrDefault(path, Map.of()).forEach((line, breakpoint) -> {
      final DebugPosition pos = breakpoint.enabled() ? position(map, line) : null;
      if(pos != null) assigned.merge(pos, breakpoint, Breakpoint::merge);
    });
    for(final DebugPosition pos : map.values()) {
      final Breakpoint breakpoint = assigned.get(pos);
      // hits are counted from the start if a breakpoint is changed
      if(!Objects.equals(breakpoint, pos.breakpoint)) pos.hits = 0;
      pos.breakpoint = breakpoint;
    }
    if(target != null && PATHS.compare(target.path(), path) == 0) {
      targetPos = position(map, target.line());
    }
  }

  /**
   * Returns the first position at or after the specified line.
   * @param map positions
   * @param line line
   * @return position (can be {@code null})
   */
  private static DebugPosition position(final TreeMap<Integer, DebugPosition> map,
      final int line) {
    final Map.Entry<Integer, DebugPosition> entry = map.ceilingEntry(line);
    return entry != null ? entry.getValue() : null;
  }

  // EVALUATION ===================================================================================

  /**
   * Indicates if the current thread is debugged.
   * @return result of check
   */
  public boolean active() {
    final Thread current = Thread.currentThread();
    if(thread == null) thread = current;
    return thread == current && !evaluating;
  }

  /**
   * Indicates if the current thread evaluates an expression for the debugger.
   * @return result of check
   */
  public boolean evaluating() {
    return evaluating && thread == Thread.currentThread();
  }

  /**
   * Evaluates an expression in the query thread with the variables and the context value of a call.
   * @param query expression
   * @param index index of the call (0: innermost call)
   * @return value
   * @throws QueryException query exception
   */
  public Value evaluate(final String query, final int index) throws QueryException {
    final Call call = calls.get(calls.size() - 1 - index);
    // local variables hide global ones
    final QNmMap<Value> values = locals(call);
    for(final Variable var : globals(call.qc)) values.computeIfAbsent(var.qname(), var::value);

    evaluating = true;
    try(QueryContext qc = new QueryContext(call.qc)) {
      qc.parseExpr(query, call.checkpoint.position.info.sc(), values, context(call));
      if(qc.updating) throw XQUERY_NOUPDATES.get(null);
      qc.compile();
      final Locks locks = qc.locks();
      if(!qc.jc().locks.covers(locks)) {
        throw BASEX_ERROR_X.get(null, "Databases are not locked by the query. " + locks);
      }
      final Value value = qc.value();
      value.cache(false, null);
      return value;
    } catch(final StackOverflowError ex) {
      throw XQUERY_UNEXPECTED_X.get(null, ex);
    } finally {
      evaluating = false;
    }
  }

  /**
   * Evaluates a checkpoint.
   * @param <T> result type
   * @param cp checkpoint
   * @param qc query context
   * @param code code for evaluating the operand
   * @return result
   * @throws QueryException query exception
   */
  public <T> T evaluate(final Checkpoint cp, final QueryContext qc, final QuerySupplier<T> code)
      throws QueryException {
    try {
      final T result = run(call(cp, qc), true, code);
      // do not keep results alive if the query is resumed
      if(cp.kind == Checkpoint.Kind.FUNCTION && command != Command.RESUME &&
          result instanceof final Value value) {
        returned = new Variable(cp.label, value, null);
        returnedDepth = calls.size();
      }
      return result;
    } finally {
      // drop results of functions that were called by the finished call
      if(returnedDepth > calls.size()) returned = null;
    }
  }

  /**
   * Evaluates a checkpoint whose result is iterated.
   * @param cp checkpoint
   * @param qc query context
   * @return iterator that activates the call of the checkpoint whenever it is accessed
   * @throws QueryException query exception
   */
  public Iter iterate(final Checkpoint cp, final QueryContext qc) throws QueryException {
    final Call call = call(cp, qc);
    final Iter iter = run(call, true, () -> cp.expr.iter(qc));
    if(iter.eagerValue() != null) return iter;

    return new Iter() {
      @Override
      public Item next() throws QueryException {
        return run(call, false, iter::next);
      }
      @Override
      public Item get(final long i) throws QueryException {
        return run(call, false, () -> iter.get(i));
      }
      @Override
      public long size() throws QueryException {
        return run(call, false, iter::size);
      }
      @Override
      public Value value(final QueryContext q, final Expr expr) throws QueryException {
        return run(call, false, () -> iter.value(q, expr));
      }
    };
  }

  /**
   * Stops an evaluated query before its updates are applied, unless it has been resumed.
   * @param qc query context
   * @throws QueryException query exception
   */
  public void finish(final QueryContext qc) throws QueryException {
    final boolean step = command != null && command != Command.RESUME;
    if(!step && !pause || !(qc.code.main.expr instanceof final Checkpoint cp) ||
        qc.updates().isEmpty() && qc.updates().output(false, qc).isEmpty()) return;

    run(call(cp, qc), false, () -> {
      stop(pause ? Reason.PAUSE : Reason.STEP, null, qc);
      return null;
    });
  }

  /**
   * Creates a call for a checkpoint.
   * @param cp checkpoint
   * @param qc query context
   * @return call
   */
  private Call call(final Checkpoint cp, final QueryContext qc) {
    return new Call(cp.call() || calls.isEmpty() ? cp.label : calls.getLast().label, cp, qc,
        qc.stack.frame(), qc.focus.copy());
  }

  /**
   * Runs code of a call, which is added to the active calls or temporarily replaces the last one.
   * @param <T> result type
   * @param call call
   * @param enter indicates if the checkpoint is entered
   * @param code code
   * @return result
   * @throws QueryException query exception
   */
  private <T> T run(final Call call, final boolean enter, final QuerySupplier<T> code)
      throws QueryException {
    final Checkpoint cp = call.checkpoint;
    final int cs = calls.size(), ts = tries.size();
    final Call old = cp.call() || cs == 0 ? null : calls.getLast();
    try {
      if(old != null) calls.set(cs - 1, call);
      else calls.add(call);
      if(cp.kind == Checkpoint.Kind.TRY) tries.add(cp);
      if(enter) enter(call);
      return code.get();
    } catch(final QueryException ex) {
      // stop if the error has not been reported yet and will not be caught
      if((cp.call() || !cp.position.silent()) && ex != error &&
          !Checks.any(tries, tr -> tr.catches(ex))) {
        error = ex;
        stop(Reason.ERROR, ex, call.qc);
      }
      throw ex;
    } finally {
      // the stack may have overflowed before or after the call was added
      while(tries.size() > ts) tries.removeLast();
      while(calls.size() > cs) calls.removeLast();
      if(old != null) calls.set(cs - 1, old);
    }
  }

  /**
   * Stops the query at a new checkpoint if required.
   * @param call current call
   */
  private void enter(final Call call) {
    final QueryContext qc = call.qc;
    final DebugPosition pos = call.checkpoint.position, func = pos.function;
    final boolean reached = pos == targetPos || func != null && func == targetPos;
    if(pos.silent() && !reached && (func == null || func.breakpoint == null)) return;
    if(command == null) command = assigned() ? Command.RESUME : Command.INTO;
    final int size = calls.size();
    final boolean step = switch(command) {
      case INTO -> pos.into;
      case OVER -> pos.over && size <= depth;
      case OUT -> pos.over && size < depth;
      case RESUME -> false;
    };
    boolean hit = true;
    QueryException ex = null;
    try {
      // the hits of both breakpoints are counted
      hit = hit(func, qc) | hit(pos, qc);
    } catch(final QueryException qe) {
      // the query is also stopped if an expression of the breakpoint is invalid
      ex = qe;
    }
    if(hit) stop(Reason.BREAKPOINT, ex, qc);
    else if(pause && !pos.silent()) stop(Reason.PAUSE, null, qc);
    else if(step || reached) stop(Reason.STEP, null, qc);
  }

  /**
   * Evaluates the breakpoint of a position.
   * @param pos position (can be {@code null})
   * @param qc query context
   * @return {@code true} if the query is to be stopped
   * @throws QueryException query exception
   */
  private boolean hit(final DebugPosition pos, final QueryContext qc) throws QueryException {
    final Breakpoint breakpoint = pos != null ? pos.breakpoint : null;
    if(breakpoint == null) return false;
    final String condition = breakpoint.condition(), message = breakpoint.message();
    if(!condition.isEmpty() && !evaluate(condition, 0).ebv(qc, null) ||
        ++pos.hits < breakpoint.hits()) return false;
    if(message.isEmpty()) return true;
    qc.trace(message, evaluate(message, 0));
    return false;
  }

  /**
   * Indicates if a breakpoint or target is assigned to a position.
   * @return result of check
   */
  private synchronized boolean assigned() {
    return targetPos != null || Checks.any(positions.values(),
      map -> Checks.any(map.values(), pos -> pos.breakpoint != null));
  }

  /**
   * Stops the query and waits for the next command.
   * @param reason reason
   * @param ex error (can be {@code null})
   * @param qc query context
   */
  private void stop(final Reason reason, final QueryException ex, final QueryContext qc) {
    final ArrayList<Frame> frames = new ArrayList<>();
    final HashMap<QueryContext, List<Variable>> globals = new HashMap<>();
    for(int c = calls.size() - 1; c >= 0 && frames.size() < MAX_FRAMES; c--) {
      final Call call = calls.get(c);
      frames.add(new Frame(call.label, call.checkpoint.position, variables(call),
          globals.computeIfAbsent(call.qc, DebugSession::globals)));
    }

    pause = false;
    synchronized(this) {
      target = null;
      targetPos = null;
    }
    final Stop stop = new Stop(reason, frames, returnedDepth == calls.size() ? returned : null, ex,
        qc.updates().pending(), qc.updates().output(false, qc), qc.resources.databases(),
        qc.jc().locks);
    returned = null;
    try {
      command = Job.run(() -> debugger.stop(stop));
    } catch(final InterruptedException | IOException ex2) {
      Util.debug(ex2);
      qc.checkStop();
      command = Command.RESUME;
    }
    depth = calls.size();
  }

  /**
   * Returns the evaluated global variables of a query.
   * @param qc query context
   * @return variables
   */
  private static List<Variable> globals(final QueryContext qc) {
    final ArrayList<Variable> list = new ArrayList<>();
    for(final StaticVar var : qc.vars) {
      final Value value = qc.globals.evaluated(var);
      if(value != null) list.add(new Variable(var.name, value));
    }
    return list;
  }

  /**
   * Returns the context value and the visible variables of a call.
   * @param call call
   * @return variables
   */
  private static ArrayList<Variable> variables(final Call call) {
    final ArrayList<Variable> list = new ArrayList<>();
    final Value context = context(call);
    if(context != null) {
      list.add(new Variable(".", context, null));
      if(call.checkpoint.expr.has(Flag.POS)) {
        list.add(new Variable("position()", Itr.get(call.focus.pos), null));
      }
    }
    final QNmMap<Value> locals = locals(call);
    for(final QNm name : locals) list.add(new Variable(name, locals.get(name)));
    return list;
  }

  /**
   * Returns the context value of a call.
   * @param call call
   * @return context value (can be {@code null})
   */
  private static Value context(final Call call) {
    return call.checkpoint.focus ? call.focus.value : null;
  }

  /**
   * Returns the values of the visible local variables of a call.
   * @param call call
   * @return values
   */
  private static QNmMap<Value> locals(final Call call) {
    final QNmMap<Value> values = new QNmMap<>();
    final Checkpoint cp = call.checkpoint;
    final QueryContext qc = call.qc;
    final QueryFocus focus = qc.focus;
    // references are evaluated with the stack frame and focus of the call
    final int fp = qc.stack.frame();
    qc.stack.frame(call.fp);
    qc.focus = call.focus;
    try {
      final int rl = cp.refs.length;
      for(int r = 0; r < rl; r++) {
        try {
          final Value value = cp.refs[r].value(qc);
          if(value != Empty.UNDEFINED) values.put(cp.vars[r].name, value);
        } catch(final QueryException ex) {
          // the variable is not available
          Util.debug(ex);
        }
      }
    } finally {
      qc.stack.frame(fp);
      qc.focus = focus;
    }
    return values;
  }
}
