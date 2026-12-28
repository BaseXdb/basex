package org.basex.query;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.*;

import org.basex.core.*;
import org.basex.core.MainOptions.*;
import org.basex.core.jobs.*;
import org.basex.core.users.*;
import org.basex.query.util.*;
import org.basex.util.*;

/**
 * Bounded cache of query templates, shared by all contexts of a database context.
 * Templates of RESTXQ modules are managed by the modules; the cache only closes them when it is
 * cleared.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class QueryCache {
  /** Maximum number of cached queries. */
  private static final int MAX_QUERIES = 256;
  /** Maximum number of expressions of all cached queries (exceeded by single, larger queries). */
  private static final int MAX_EXPRS = 500_000;
  /** Maximum number of remembered queries that have been requested once. */
  private static final int MAX_SEEN = 1024;
  /** Maximum length of cached queries. */
  private static final int MAX_LENGTH = 1 << 16;

  /**
   * Inputs that determine the result of parsing a query.
   * @param query query string
   * @param uri static base URI
   * @param path module path reported in errors (can be {@code null})
   * @param maxPerm maximum permission of the code
   * @param admin admin permission of the user
   * @param resources parsed code may access static resources without ADMIN permission
   * @param external external resources may be accessed (catalog resolver)
   * @param resolver custom URI resolver (can be {@code null})
   * @param xmlResolver custom XML resolver (can be {@code null})
   * @param verbose compile messages are collected
   * @param options values of the options that are read by the parser and compiler
   */
  private record Key(String query, String uri, String path, Perm maxPerm, boolean admin,
      boolean resources, boolean external, UriResolver resolver, Object xmlResolver,
      boolean verbose, List<Object> options) {
    @Override
    public int hashCode() {
      // faster at startup than the generated method
      return Objects.hash(query, uri, path, maxPerm, admin, resources, external, resolver,
          xmlResolver, verbose, options);
    }
  }

  /**
   * Cached query.
   * @param template template ({@code null} if the query must be parsed by the caller)
   * @param files module files read by the query
   * @param exprs number of expressions
   */
  private record Entry(QueryTemplate template, ModuleFiles files, long exprs) {
    /**
     * Closes the template.
     */
    void close() {
      if(template != null) template.close();
    }
  }

  /** Indicates if all queries are cached, starting from the first request (for testing). */
  public boolean forced;

  /** Static options. */
  private final StaticOptions soptions;
  /** Cached queries, least recently used first. */
  private final LinkedHashMap<Key, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);
  /** Keys of queries whose templates are currently created. */
  private final Set<Key> pending = ConcurrentHashMap.newKeySet();
  /** Number of times the cache has been cleared. */
  private volatile int generation;
  /** Templates and parsed queries whose lifetime is managed by their owners (RESTXQ modules). */
  private final Set<Closeable> registered = Collections.newSetFromMap(new WeakHashMap<>());
  /** Hash codes of the keys of queries that have been requested once, least recently used first. */
  private final LinkedHashMap<Integer, Boolean> seen = new LinkedHashMap<>(16, 0.75f, true) {
    @Override
    protected boolean removeEldestEntry(final Map.Entry<Integer, Boolean> eldest) {
      return size() > MAX_SEEN;
    }
  };

  /**
   * Constructor.
   * @param soptions static options
   */
  public QueryCache(final StaticOptions soptions) {
    this.soptions = soptions;
  }

  /**
   * Indicates if templates are created.
   * @return result of check
   */
  public boolean enabled() {
    return soptions.get(StaticOptions.CACHEQUERIES);
  }

  /**
   * Returns the template of a main module, which is created and cached if it is not available.
   * @param qc query context with the parse inputs
   * @param query query string
   * @param ctx static context with the base URI and module path
   * @return template, or {@code null} if the query must be parsed by the caller
   * @throws QueryException query exception
   */
  QueryTemplate get(final QueryContext qc, final String query, final StaticContext ctx)
      throws QueryException {

    // a query plan of the parsed code cannot be created from a template, which is compiled;
    // templates have no checkpoints and no details on optimizations
    final MainOptions options = qc.options();
    if(!enabled() || query.length() > MAX_LENGTH || options.planStage() == PlanStage.PARSED ||
        qc.debug() != null || qc.info.detailed) return null;
    // external declarations are not part of the key
    if(ctx.hasDecls() || qc.modules.hasDecls()) return null;
    final String uri = Token.string(ctx.baseURI().string()), path = ctx.modulePath;
    // nested queries do not output compile messages
    final boolean verbose = qc.parent == null && qc.info.verbose;
    final Key key = new Key(query, uri, path, qc.maxPerm, qc.user().has(Perm.ADMIN),
        qc.access, options.allowExternal(), qc.modules.resolver,
        options.resolver().custom(), verbose,
        Stream.of(MainOptions.COMPILING).map(options::get).toList());
    // the query string is hashed outside the lock
    final int hash = key.hashCode();
    final Entry entry;
    synchronized(this) {
      entry = entries.get(key);
      // queries are only cached when they are requested again
      if(entry == null && seen.put(hash, Boolean.TRUE) == null && !forced) return null;
    }
    // file timestamps are checked outside the lock
    if(entry != null && entry.files.current()) return entry.template;
    synchronized(this) {
      // parallel requests do not wait for the template, or create it again
      if(entries.get(key) != entry || !pending.add(key)) return null;
      if(entries.remove(key) != null) entry.close();
    }

    final ModuleFiles files = new ModuleFiles(this);
    try(QueryContext parsed = qc.parseContext(verbose)) {
      final StaticContext sc = new StaticContext(parsed);
      sc.baseURI(uri, true);
      sc.modulePath = path;
      parsed.modules.files = files;
      parsed.parseMain(query, null, sc);
      files.add(parsed);
      // no template is created if code changes cannot be detected; this decision is cached, too
      final QueryTemplate template = QueryTemplate.create(parsed, qc);
      add(key, template, files);
      return template;
    } catch(final JobException ex) {
      // job limits were exceeded: do not try to create the template again
      if(qc.outcome() != JobState.STOPPED) add(key, null, files);
      throw ex;
    } finally {
      pending.remove(key);
    }
  }

  /**
   * Caches a query.
   * @param key key
   * @param template template ({@code null} if the query must be parsed by the caller)
   * @param files module files read by the query
   */
  private void add(final Key key, final QueryTemplate template, final ModuleFiles files) {
    // expressions are counted outside the lock
    final Entry entry = new Entry(template, files, template != null ? template.qc.code.exprs() : 0);
    synchronized(this) {
      // the cache was cleared in the meantime
      if(files.cleared()) {
        entry.close();
        return;
      }
      entries.put(key, entry);
      // once evicted, a query must be requested twice to be cached again
      seen.remove(key.hashCode());
      evict();
    }
  }

  /**
   * Closes and removes the least recently used queries until the limits are met.
   */
  private void evict() {
    long exprs = 0;
    for(final Entry entry : entries.values()) exprs += entry.exprs;
    final Iterator<Entry> iter = entries.values().iterator();
    while(entries.size() > MAX_QUERIES || exprs > MAX_EXPRS && entries.size() > 1) {
      final Entry entry = iter.next();
      iter.remove();
      entry.close();
      exprs -= entry.exprs;
    }
  }

  /**
   * Registers a template or a parsed query whose lifetime is managed by its owner.
   * @param code template or parsed query
   * @param files module files read by the code
   */
  public synchronized void register(final Closeable code, final ModuleFiles files) {
    if(files.cleared()) close(code);
    else registered.add(code);
  }

  /**
   * Closes a template or a parsed query.
   * @param code template or parsed query
   */
  private static void close(final Closeable code) {
    try {
      code.close();
    } catch(final IOException ex) {
      throw Util.notExpected(ex);
    }
  }

  /**
   * Returns the generation of the cache, which changes whenever it is cleared.
   * @return generation
   */
  int generation() {
    return generation;
  }

  /**
   * Closes and removes all templates and registered queries.
   */
  public synchronized void clear() {
    generation++;
    for(final Entry entry : entries.values()) entry.close();
    for(final Closeable code : registered) close(code);
    entries.clear();
    registered.clear();
    seen.clear();
  }
}
