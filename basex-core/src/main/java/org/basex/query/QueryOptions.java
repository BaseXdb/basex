package org.basex.query;

import static org.basex.query.QueryError.*;

import java.util.*;
import java.util.concurrent.*;

import org.basex.core.*;
import org.basex.core.users.*;
import org.basex.util.*;
import org.basex.util.options.*;

/**
 * Query-specific database options.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class QueryOptions {
  /** Query context. */
  private final QueryContext qc;
  /** Options supplied by option declarations, and their input infos. */
  private final LinkedHashMap<Option<?>, InputInfo> declared = new LinkedHashMap<>();
  /** Options that are assigned by pragmas. */
  private final HashSet<Option<?>> pragmas = new HashSet<>();
  /** Current state. */
  private State state = new State(null, null);

  /** Option state. */
  public static final class State {
    /** Query-local options: declarations and active pragmas (can be {@code null}). */
    private final MainOptions queryOpts;
    /** Sealed effective options (can be {@code null}). */
    private final MainOptions effective;
    /** States derived by pragmas. */
    private final Map<Key, Derived> derived = new ConcurrentHashMap<>();

    /**
     * Constructor.
     * @param queryOpts query-local options (can be {@code null})
     * @param effective sealed effective options (can be {@code null})
     */
    private State(final MainOptions queryOpts, final MainOptions effective) {
      this.queryOpts = queryOpts;
      this.effective = effective;
    }
  }

  /**
   * State derived by a pragma.
   * @param base effective options the pragma was applied to
   * @param state derived state
   */
  private record Derived(MainOptions base, State state) { }

  /**
   * Key of a state derived by a pragma.
   * @param option option
   * @param value value
   */
  private record Key(Option<?> option, String value) { }

  /**
   * Constructor.
   * @param qc query context
   */
  QueryOptions(final QueryContext qc) {
    this.qc = qc;
  }

  /**
   * Returns the current state.
   * @return state
   */
  State state() {
    return state;
  }

  /**
   * Assigns a state.
   * @param st state
   */
  void state(final State st) {
    state = st;
  }

  /**
   * Adopts the effective options of another query, without its query-local options.
   * @param source options of the other query
   */
  void inherit(final QueryOptions source) {
    state = new State(null, source.state.effective);
  }

  /**
   * Adopts the option declarations of another query.
   * @param source options of the other query
   */
  void adopt(final QueryOptions source) {
    pragmas.addAll(source.pragmas);
    if(source.declared.isEmpty()) return;
    final MainOptions qopts = queryOpts();
    for(final Option<?> option : source.declared.keySet()) {
      qopts.put(option, source.state.queryOpts.get(option));
    }
    declared.putAll(source.declared);
    state = new State(qopts, state.effective);
  }

  /**
   * Returns the effective options.
   * @return options
   */
  MainOptions get() {
    return state.effective != null ? state.effective : qc.context.options;
  }

  /**
   * Remembers an option that is assigned by a pragma.
   * @param option option
   */
  void pragma(final Option<?> option) {
    pragmas.add(option);
  }

  /**
   * Returns the effective options for determining locks.
   * @return options
   */
  MainOptions lockOptions() {
    MainOptions mopts = get();
    // database access may be enabled by a pragma
    for(final BooleanOption option : List.of(MainOptions.WITHDB, MainOptions.DEFAULTDB)) {
      if(pragmas.contains(option) && !mopts.get(option)) {
        mopts = new MainOptions(mopts);
        mopts.put(option, true);
      }
    }
    return mopts;
  }

  /**
   * Remembers a parsed database option.
   * @param name name of option
   * @param value value of option
   * @param parser query parser
   * @throws QueryException query exception
   */
  void add(final String name, final String value, final QueryParser parser) throws QueryException {
    final String key = name.toUpperCase(Locale.ENGLISH);
    final InputInfo info = parser.info();
    final MainOptions options = get();
    final Option<?> option = options.option(key);
    if(option == null) throw BASEX_OPTIONS_X.get(info, options.similar(name));

    final MainOptions qopts = queryOpts();
    assign(qopts, key, value, info);
    state = new State(qopts, state.effective);
    declared.putIfAbsent(option, info);
  }

  /**
   * Compiles all options.
   * @throws QueryException query exception
   */
  void compile() throws QueryException {
    if(declared.isEmpty()) return;
    final MainOptions mopts = new MainOptions(get());
    for(final Map.Entry<Option<?>, InputInfo> entry : declared.entrySet()) {
      final Option<?> option = entry.getKey();
      final InputInfo info = entry.getValue();
      // options that access files are checked for the user who runs the query
      if(MainOptions.admin(option)) qc.checkPerm(Perm.ADMIN, null, option.name(), info);
      mopts.put(option, state.queryOpts.get(option));
    }
    state = new State(state.queryOpts, mopts.seal());
  }

  /**
   * Assigns a pragma value to the effective and query-local options.
   * @param option option
   * @param value value
   * @param info input info (can be {@code null})
   * @return previous state
   * @throws QueryException query exception
   */
  State assign(final Option<?> option, final String value, final InputInfo info)
      throws QueryException {

    final State old = state;
    final MainOptions base = get();
    final Key key = new Key(option, value);
    Derived derived = old.derived.get(key);
    if(derived == null || derived.base != base) {
      final MainOptions mopts = new MainOptions(base), qopts = queryOpts();
      assign(mopts, option.name(), value, info);
      qopts.put(option, mopts.get(option));
      derived = new Derived(base, new State(qopts.seal(), mopts.seal()));
      old.derived.put(key, derived);
    }
    state = derived.state;
    return old;
  }

  /**
   * Assigns an option value.
   * @param options main options
   * @param name name of option
   * @param value value of option
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  private static void assign(final MainOptions options, final String name, final String value,
      final InputInfo info) throws QueryException {
    try {
      options.assign(name, value);
    } catch(final BaseXException ex) {
      throw BASEX_OPTIONS_X_X.get(info, name, value).cause(ex);
    }
  }

  /**
   * Returns new main options with the query-local and default options.
   * @return main options
   */
  MainOptions dbOptions() {
    return queryOpts().adoptAccess(get());
  }

  /**
   * Returns a copy of the query-local options.
   * @return query-local options
   */
  private MainOptions queryOpts() {
    return state.queryOpts != null ? new MainOptions(state.queryOpts) : new MainOptions();
  }
}
