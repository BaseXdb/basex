package org.basex.query;

import java.io.*;
import java.util.*;

import org.basex.core.*;
import org.basex.core.jobs.*;
import org.basex.query.func.*;
import org.basex.query.scope.*;
import org.basex.util.*;

/**
 * Compiled code of a parsed query, which is copied by the queries that evaluate it.
 * The code is compiled without bindings, and it is never evaluated itself.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class QueryTemplate implements Closeable {

  /** Query context with the code. */
  final QueryContext qc;

  /** Indicates if the template has been closed. */
  private boolean closed;

  /**
   * Constructor.
   * @param qc query context with the compiled code
   */
  private QueryTemplate(final QueryContext qc) {
    this.qc = qc;
  }

  /**
   * Indicates if the parsed query can be kept to create a template later.
   * @param parsed parsed query
   * @return result of check
   */
  public static boolean deferrable(final QueryContext parsed) {
    // changes of the code must be detectable
    final ModuleFiles files = parsed.modules.files;
    // record types are shared: their field initializers must not read bindings
    return parsed.context.queryCache.enabled() && (files == null || files.cacheable()) &&
        !parsed.modules.dependent && parsed.code.genericFields();
  }

  /**
   * Creates a template with the code that is reachable from the main module of a parsed query.
   * @param parsed parsed query
   * @param job job whose stop or timeout interrupts the compilation
   * @return template, or {@code null} if the code cannot be reused or compiled
   */
  static QueryTemplate create(final QueryContext parsed, final Job job) {
    return build(parsed, job, List.of(parsed.code.main));
  }

  /**
   * Creates a template with the code that is reachable from the specified functions.
   * @param parsed parsed query
   * @param job job whose stop or timeout interrupts the compilation
   * @param funcs functions to be called (may originate from an earlier parse of the same code)
   * @return template, or {@code null} if the code cannot be reused or compiled
   */
  public static QueryTemplate create(final QueryContext parsed, final Job job,
      final List<StaticFunc> funcs) {
    final List<Scope> roots = funcs.stream().<Scope>map(parsed.code::func).toList();
    return roots.isEmpty() || roots.contains(null) ? null : build(parsed, job, roots);
  }

  /**
   * Builds a template by copying and compiling code.
   * @param parsed parsed query
   * @param job job whose stop or timeout interrupts the compilation
   * @param roots functions or main module whose reachable code is included
   * @return template, or {@code null} if the code cannot be reused or compiled
   */
  private static QueryTemplate build(final QueryContext parsed, final Job job,
      final List<Scope> roots) {
    if(parsed.debug() != null || job.jc().debug != null) return null;

    // compile messages are collected if they are adopted by the queries
    final QueryContext qc = job.pushJob(parsed.parseContext(parsed.info.verbose));
    boolean success = false;
    try {
      if(!deferrable(parsed)) return null;
      qc.resources.adopt(parsed.resources);
      copy(parsed, qc, roots);
      compile(qc, roots);
      success = true;
      return new QueryTemplate(qc);
    } catch(final QueryException | StackOverflowError | ArraySizeException |
        CompileContext.Deferred ex) {
      // errors will be raised when the parsed code is compiled
      Util.debug(ex);
      return null;
    } finally {
      // the template must not reference the job and its context
      job.detachJob(qc);
      if(!success) qc.close();
    }
  }

  /**
   * Statically compiles the code without bindings.
   * @param qc query context with the copied code
   * @param roots functions or main module of the original code
   * @throws QueryException query exception
   */
  private static void compile(final QueryContext qc, final List<Scope> roots)
      throws QueryException {
    qc.checkStop();
    final QueryCode code = qc.code;
    final List<Scope> copies = roots.stream().<Scope>map(root ->
      root instanceof final StaticFunc sf ? code.func(sf) : code.main).toList();
    qc.info.runtime = false;
    qc.generic = true;
    try {
      qc.options.compile();
      // profiling: functions that are not called would be missing
      if(qc.option(MainOptions.PROFILE)) throw new CompileContext.Deferred();
      final CompileContext cc = new CompileContext(qc, false);
      QueryCompiler.compile(cc, copies);
      code.fields.compile(cc);
      // copies and reachable declarations are based on the original default expressions
      code.funcs.resetDefaults();
      code.resetBound();
    } finally {
      qc.generic = false;
      qc.info.runtime = true;
      qc.exprCaches.clear();
    }
  }

  /**
   * Copies the code that is required to evaluate the main module to a query.
   * @param target query without code
   * @return {@code false} if the template has been closed (the code must then be parsed)
   * @throws QueryException query exception
   */
  boolean copyTo(final QueryContext target) throws QueryException {
    return copyTo(target, List.of(qc.code.main));
  }

  /**
   * Copies the code that is required to call the specified function to a query.
   * @param target query without code
   * @param func function to be called
   * @return {@code false} if the template cannot be used (the code must then be parsed)
   * @throws QueryException query exception
   */
  public boolean copyTo(final QueryContext target, final StaticFunc func)
      throws QueryException {
    final StaticFunc root = qc.code.func(func);
    return root != null && sameResolver(target) && copyTo(target, List.of(root));
  }

  /**
   * Copies the code that is reachable from the specified roots to a query.
   * @param target query without code
   * @param roots functions or main module of the template
   * @return {@code false} if the template has been closed (the code must then be parsed)
   * @throws QueryException query exception
   */
  private boolean copyTo(final QueryContext target, final List<Scope> roots)
      throws QueryException {
    // retain class loaders before another thread can close the template and release them
    synchronized(this) {
      if(closed) return false;
      target.resources.adopt(qc.resources);
    }
    return target.run(target.info.parsing, () -> {
      copy(qc, target, roots);
      return true;
    });
  }

  /**
   * Copies the code that is reachable from the specified roots.
   * @param source query with the code
   * @param target query without code
   * @param roots functions or main module of the source
   */
  private static void copy(final QueryContext source, final QueryContext target,
      final List<Scope> roots) {
    source.code.copy(target, roots);
    target.options.adopt(source.options);
    target.updating = source.updating;
    if(target.parent == null) {
      target.info.query = source.info.query;
      target.info.adopt(source.info);
    }
  }

  /**
   * Checks if a query resolves URIs with the same access rights.
   * @param target query
   * @return result of check
   */
  private boolean sameResolver(final QueryContext target) {
    final MainOptions mo1 = qc.context.options, mo2 = target.context.options;
    return mo1.resolver().custom() == mo2.resolver().custom() &&
        (mo1.allowExternal() == mo2.allowExternal() || mo1.get(MainOptions.CATALOG).isEmpty());
  }

  @Override
  public synchronized void close() {
    closed = true;
    qc.close();
  }
}
