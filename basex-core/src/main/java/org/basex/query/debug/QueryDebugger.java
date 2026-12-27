package org.basex.query.debug;

import java.util.*;

import org.basex.core.*;
import org.basex.core.locks.*;
import org.basex.data.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.up.primitives.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * Query debugger. Can be registered as external object of the database context, or assigned to a
 * job via a {@link DebugSession}.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public interface QueryDebugger {
  /** Commands. */
  enum Command {
    /** Stop at the next checkpoint, including operands, predicates and members of sequences. */
    INTO,
    /** Stop at the next checkpoint of the same function or its callers. */
    OVER,
    /** Stop at the next checkpoint of the callers. */
    OUT,
    /** Stop at the next breakpoint. */
    RESUME
  }

  /** Reasons for a stop. */
  enum Reason {
    /** Step. */
    STEP,
    /** Breakpoint. */
    BREAKPOINT,
    /** Pause. */
    PAUSE,
    /** Error. */
    ERROR
  }

  /**
   * Stop.
   * @param reason reason
   * @param frames call stack (innermost call first)
   * @param returned last function called by the current one and its result (can be {@code null})
   * @param error error of the query or the condition of a breakpoint (can be {@code null})
   * @param updates pending updates
   * @param output cached output of the updating query (can be empty)
   * @param databases opened databases
   * @param locks locks of the job
   */
  record Stop(Reason reason, List<Frame> frames, Variable returned, QueryException error,
      List<Update> updates, Value output, List<Data> databases, Locks locks) { }

  /**
   * Call of a function.
   * @param label function or variable (can be empty)
   * @param position current position
   * @param variables context value and visible variables
   * @param globals evaluated global variables of the query (shared by its calls)
   */
  record Frame(String label, DebugPosition position, List<Variable> variables,
      List<Variable> globals) {
    /**
     * Returns the file name and line of the current position.
     * @return location (can be empty)
     */
    public String location() {
      final IOFile file = position.file();
      return file == null ? "" : file.location(position.info.line());
    }

    @Override
    public String toString() {
      final String location = location();
      if(label.isEmpty()) return location.isEmpty() ? QueryText.DOTS : location;
      return location.isEmpty() ? label : label + Text.MIDDOT + location;
    }
  }

  /**
   * Variable.
   * @param name name with leading dollar sign, context reference, or function
   * @param value value
   * @param qname name of a variable (can be {@code null})
   */
  record Variable(String name, Value value, QNm qname) {
    /**
     * Constructor for a variable.
     * @param qname name
     * @param value value
     */
    Variable(final QNm qname, final Value value) {
      this(Token.string(qname.varString()), value, qname);
    }
  }

  /**
   * Processes a stop in the thread of the query, which is blocked until a command is returned.
   * @param stop stop
   * @return next command
   * @throws InterruptedException interrupted exception
   */
  Command stop(Stop stop) throws InterruptedException;
}
