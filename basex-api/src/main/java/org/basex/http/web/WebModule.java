package org.basex.http.web;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.*;

import org.basex.core.*;
import org.basex.http.restxq.*;
import org.basex.http.ws.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.scope.*;
import org.basex.query.util.hash.*;
import org.basex.util.*;
import org.basex.util.log.*;

/**
 * This class caches information on a single XQuery module with relevant annotations.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class WebModule {
  /** Supported methods. */
  private volatile ArrayList<RestXqFunction> functions = new ArrayList<>();
  /** Supported WebSocket methods. */
  private volatile ArrayList<WsFunction> wsFunctions = new ArrayList<>();
  /** Real paths of the module file and its imports (replaced whenever modules are checked). */
  private volatile Map<String, String> realPaths = new ConcurrentHashMap<>();
  /** Option declarations of the module. */
  private volatile QNmMap<String> options = new QNmMap<>();
  /** Files the web functions are based on ({@code null} before parsing). */
  private volatile ModuleFiles parsedFiles;
  /** Files the template is based on ({@code null} if the module has not been compiled yet). */
  private volatile ModuleFiles compiledFiles;
  /** File reference. */
  private final IO file;
  /** Web archive the module is stored in (can be {@code null}). */
  private final WebArchive archive;

  /** File content. */
  private String content;
  /** Error that occurred while parsing the module (can be {@code null}). */
  private volatile QueryException error;
  /** Query with the parsed code of a future template (can be {@code null}). */
  private QueryContext parsed;
  /** Template whose code is copied for each request (can be {@code null}). */
  private volatile QueryTemplate template;
  /** Indicates if the module has been closed. */
  private boolean closed;

  /**
   * Constructor.
   * @param file xquery file
   * @param archive web archive (can be {@code null})
   */
  WebModule(final IO file, final WebArchive archive) {
    this.file = file;
    this.archive = archive;
  }

  /**
   * Checks the module for relevant annotations.
   * @param ctx database context
   * @param shared shared library modules
   * @throws IOException I/O exception
   */
  void parse(final Context ctx, final SharedModules shared) throws IOException {
    // detect changed symbolic links and capitalizations
    realPaths = new ConcurrentHashMap<>();
    // modified archives are reloaded as a whole
    if(parsedFiles != null && parsedFiles.stable() && parsedFiles.current()) return;

    final ModuleFiles mf = new ModuleFiles(ctx.queryCache);
    mf.add(file);
    content = file.readString();

    QueryContext code = null;
    final QueryContext qc = new QueryContext(ctx.parseContext());
    try {
      // new lists are assigned: requests may still iterate the old ones
      final ArrayList<RestXqFunction> funcs = new ArrayList<>();
      final ArrayList<WsFunction> wsFuncs = new ArrayList<>();
      // the parsed code is only copied: libraries can be shared
      qc.modules.shared = shared;
      final AModule module = parse(qc, mf);
      for(final StaticFunc sf : module.funcs) {
        if(sf.expr != null) {
          // do not keep the function body
          final StaticFunc decl = sf.copyDecl(new CompileContext(qc, false));
          final RestXqFunction rxf = new RestXqFunction(decl, this, qc, 0);
          if(rxf.parseAnnotations(null)) {
            funcs.add(rxf);
            // register an additional instance for each further path annotation
            for(int p = 1; p < rxf.paths(); p++) {
              final RestXqFunction func = new RestXqFunction(decl, this, qc, p);
              func.parseAnnotations(null);
              funcs.add(func);
            }
          }
          final WsFunction wxq = new WsFunction(decl, this, qc);
          if(wxq.parseAnnotations(null)) wsFuncs.add(wxq);
        }
      }
      functions = funcs;
      wsFunctions = wsFuncs;
      options = module.options;
      error = null;
      // keep the code until the module is called for the first time
      if(!(funcs.isEmpty() && wsFuncs.isEmpty()) && QueryTemplate.deferrable(qc)) code = qc;
    } catch(final QueryException ex) {
      // skip modules that cannot be parsed; all other modules stay available
      functions = new ArrayList<>();
      wsFunctions = new ArrayList<>();
      options = new QNmMap<>();
      error = ex;
      ctx.log.writeServer(LogType.ERROR, Util.message(ex));
    } finally {
      // do not keep the libraries of other modules
      qc.modules.shared = null;
      if(code == null) qc.close();
      // the module will be compiled by the next request
      synchronized(this) {
        parsedFiles = mf;
        compiledFiles = null;
        assign(code, null);
      }
      // the code is closed when the query cache is cleared
      if(code != null) ctx.queryCache.register(code, mf);
    }
  }

  /**
   * Closes the module, its parsed code and its template.
   */
  synchronized void close() {
    closed = true;
    assign(null, null);
  }

  /**
   * Replaces the parsed code and the template, and closes the old ones.
   * @param code query with the parsed code (can be {@code null})
   * @param tmpl template (can be {@code null})
   */
  private void assign(final QueryContext code, final QueryTemplate tmpl) {
    final QueryContext oldCode = parsed;
    final QueryTemplate oldTmpl = template;
    parsed = code;
    template = tmpl;
    if(oldCode != null) oldCode.close();
    if(oldTmpl != null) oldTmpl.close();
  }

  /**
   * Returns the template, which is created if it does not exist or is outdated.
   * @param ctx database context
   * @return template, or {@code null} if the module must be parsed for each request
   * @throws QueryException query exception
   */
  private QueryTemplate template(final Context ctx) throws QueryException {
    if(!ctx.queryCache.enabled()) return null;
    // changes of the repository and (if monitoring is enabled) imported modules take effect at once
    final boolean monitor = ctx.soptions.get(StaticOptions.PARSERESTXQ) >= 0;
    if(current(monitor)) return template;
    synchronized(this) {
      // pending requests must not compile a closed module again
      if(closed) return null;
      if(current(monitor)) return template;

      QueryContext code = parsed;
      ModuleFiles mf = parsedFiles;
      QueryTemplate tmpl = null;
      try(QueryContext qc = new QueryContext(ctx.parseContext())) {
        // parse the module again if a file has been changed
        if(code == null || !(monitor ? mf.current(file) : mf.valid())) {
          // detect changed symbolic links
          realPaths = new ConcurrentHashMap<>();
          mf = new ModuleFiles(ctx.queryCache);
          code = qc;
          parse(qc, mf);
        }
        tmpl = QueryTemplate.create(code, qc, Stream.concat(functions.stream(),
            wsFunctions.stream()).map(func -> func.function).toList());
      } finally {
        assign(null, tmpl);
        compiledFiles = mf;
      }
      // templates are closed when the query cache is cleared
      if(tmpl != null) ctx.queryCache.register(tmpl, mf);
      return tmpl;
    }
  }

  /**
   * Indicates if the template, or the decision not to create one, is up-to-date.
   * @param monitor check imported modules for changes
   * @return result of check
   */
  private boolean current(final boolean monitor) {
    final ModuleFiles mf = compiledFiles;
    if(mf == null) return false;
    // without template, files are always checked; the module file itself is not read again
    return monitor || template == null ? mf.current(file) : mf.valid();
  }

  /**
   * Returns the error that occurred while parsing the module.
   * @return error, or {@code null} if the module was parsed successfully
   */
  QueryException error() {
    return error;
  }

  /**
   * Returns all RESTXQ functions.
   * @return functions
   */
  public ArrayList<RestXqFunction> functions() {
    return functions;
  }

  /**
   * Returns all WebSocket functions.
   * @return functions
   */
  public ArrayList<WsFunction> wsFunctions() {
    return wsFunctions;
  }

  /**
   * Returns the option declarations of the module.
   * @return options
   */
  public QNmMap<String> options() {
    return options;
  }

  /**
   * Returns a query context with a copy of the template, or with a newly parsed module.
   * @param ctx database context
   * @param func function to be called
   * @return query context
   * @throws QueryException query exception
   */
  public QueryContext qc(final Context ctx, final StaticFunc func) throws QueryException {
    final QueryContext qc = new QueryContext(ctx);
    try {
      final QueryTemplate tmpl = template(ctx);
      if(tmpl == null || !tmpl.copyTo(qc, func)) parse(qc, null);
      return qc;
    } catch(final QueryException ex) {
      qc.close();
      throw ex;
    }
  }

  /**
   * Parses the module with the specified query context.
   * @param qc query context
   * @param mf module files to which the parsed files are added (can be {@code null})
   * @return parsed module
   * @throws QueryException query exception
   */
  private AModule parse(final QueryContext qc, final ModuleFiles mf) throws QueryException {
    qc.modules.files = mf;
    qc.modules.resolver = archive;
    // modules of the web application may access external resources
    qc.access = true;
    qc.modules.realPaths(realPaths);
    try {
      final SharedModules shared = qc.modules.shared;
      return shared != null ? shared.parse(file, content, qc) : qc.parse(content, file.path());
    } finally {
      qc.access = false;
      // record imported modules, even if parsing failed
      if(mf != null) mf.add(qc);
    }
  }
}
