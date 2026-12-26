package org.basex.query.debug;

import org.basex.io.*;
import org.basex.util.*;

/**
 * Position of a checkpoint in the source code.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DebugPosition {
  /** Start of the expression. */
  public final InputInfo info;
  /** Start offset (UTF-8, normalized line endings). */
  public final int start;
  /** End offset (UTF-8, normalized line endings). */
  public final int end;
  /** Indicates if {@link QueryDebugger.Command#INTO} stops at this position. */
  final boolean into;
  /** Indicates if the other steps stop at this position. */
  final boolean over;
  /** Assigned breakpoint (can be {@code null}). */
  volatile Breakpoint breakpoint;
  /** Number of hits of the assigned breakpoint. */
  int hits;
  /** Position of the name of the function whose body starts here (can be {@code null}). */
  public DebugPosition function;

  /**
   * Constructor.
   * @param info start of the expression
   * @param start start offset
   * @param end end offset
   * @param into indicates if {@link QueryDebugger.Command#INTO} stops at this position
   * @param over indicates if the other steps stop at this position
   */
  DebugPosition(final InputInfo info, final int start, final int end, final boolean into,
      final boolean over) {
    this.info = info;
    this.start = start;
    this.end = end;
    this.into = into;
    this.over = over;
  }

  /**
   * Returns the file of this position.
   * @return file (can be {@code null})
   */
  public IOFile file() {
    // code of a nested query has no file
    final String path = info.path();
    return path == null || path.isEmpty() ? null : new IOFile(path);
  }

  /**
   * Indicates if the debugger never stops at this position.
   * @return result of check
   */
  boolean silent() {
    return !into && !over;
  }

  @Override
  public String toString() {
    return info + " (" + start + '-' + end + ')';
  }
}
