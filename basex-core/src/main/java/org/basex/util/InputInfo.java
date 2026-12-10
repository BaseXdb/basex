package org.basex.util;

import java.util.*;

import org.basex.query.*;
import org.basex.query.util.*;
import org.basex.query.value.type.*;

/**
 * This class contains information on the original query, which will be evaluated for
 * error feedback and debugging purposes.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class InputInfo {
  /** Origin of an input position. */
  static final class Origin {
    /** Input path (can be {@code null}). */
    final String path;
    /** Enclosing declaration (can be {@code null}). */
    final String decl;
    /** Statically known namespaces (can be {@code null}). */
    final NSScope ns;
    /** Input info with light-weight error handling (can be {@code null}). */
    private InputInfo internal;

    /**
     * Constructor.
     * @param path input path (can be {@code null})
     * @param decl enclosing declaration (can be {@code null})
     * @param ns statically known namespaces (can be {@code null})
     */
    Origin(final String path, final String decl, final NSScope ns) {
      this.path = path;
      this.decl = decl;
      this.ns = ns;
    }
  }

  /** Indicates if raised errors are only handled internally (light-weight errors). */
  private final boolean internal;
  /** Origin of the position. */
  private final Origin origin;
  /** Line number. */
  private final int line;
  /** Column number. */
  private final int column;

  /**
   * Constructor.
   * @param origin origin
   * @param line line
   * @param column column
   */
  InputInfo(final Origin origin, final int line, final int column) {
    this.origin = origin;
    this.line = line;
    this.column = column;
    internal = false;
  }

  /**
   * Constructor.
   * @param path input path
   * @param line line
   * @param col column
   */
  public InputInfo(final String path, final int line, final int col) {
    this(path, line, col, null);
  }

  /**
   * Constructor.
   * @param path input path
   * @param line line
   * @param col column
   * @param decl enclosing declaration (can be {@code null})
   */
  public InputInfo(final String path, final int line, final int col, final String decl) {
    this(new Origin(path, decl, null), line, col);
  }

  /**
   * Constructor for a copy with light-weight error handling.
   * @param info input info to copy
   */
  private InputInfo(final InputInfo info) {
    origin = info.origin;
    line = info.line;
    column = info.column;
    internal = true;
  }

  /**
   * Returns the input reference.
   * @return input reference
   */
  public String path() {
    return origin.path;
  }

  /**
   * Returns the line position.
   * @return line position
   */
  public int line() {
    return line;
  }

  /**
   * Returns the column position.
   * @return column position
   */
  public int column() {
    return column;
  }

  /**
   * Returns the static context.
   * @return static context (can be {@code null})
   */
  public StaticContext sc() {
    final NSScope ns = origin.ns;
    return ns != null ? ns.sc : null;
  }

  /**
   * Returns the statically known namespaces.
   * @return namespaces (can be {@code null})
   */
  public NSScope ns() {
    return origin.ns;
  }

  /**
   * Returns the declaration that encloses this position.
   * @return declaration (can be {@code null})
   */
  public String decl() {
    return origin.decl;
  }

  /**
   * Returns the check flag (invoked by {@link QueryError#get(InputInfo, Object...)}).
   * @return check flag
   */
  public boolean internal() {
    return internal;
  }

  /**
   * Returns a copy with light-weight error handling (invoked e.g. by {@link SeqType#cast(
   * org.basex.query.value.Value, boolean, QueryContext, InputInfo)}).
   * @return input info
   */
  public InputInfo internalCopy() {
    if(internal) return this;
    // positions of light-weight errors are never reported: one copy per origin suffices
    InputInfo ii = origin.internal;
    if(ii == null) origin.internal = ii = new InputInfo(this);
    return ii;
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final InputInfo ii &&
        Objects.equals(origin.path, ii.origin.path) && column == ii.column && line == ii.line;
  }

  @Override
  public int hashCode() {
    return Objects.hashCode(origin.path) + (column ^ line);
  }

  @Override
  public String toString() {
    final String path = origin.path;
    return Strings.concat(path == null ? "." : path, ", ", line, '/', column);
  }
}
