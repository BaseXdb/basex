package org.basex.core;

import java.util.*;

import org.basex.core.users.*;
import org.basex.io.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.basex.util.options.*;

/**
 * This class defines options which are used all around the project.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class StaticOptions extends Options {
  /** Debug mode. */
  public static final BooleanOption DEBUG = new BooleanOption("DEBUG", false);
  /** Database path. */
  public static final StringOption DBPATH = new StringOption("DBPATH", Prop.HOMEDIR + "data");
  /** Log path (relative to database path). */
  public static final StringOption LOGPATH = new StringOption("LOGPATH", ".logs");
  /** Package repository path. */
  public static final StringOption REPOPATH = new StringOption("REPOPATH", Prop.HOMEDIR + "repo");
  /** Language name. */
  public static final StringOption LANG = new StringOption("LANG", Prop.language);
  /** Timeout (seconds) for remembering result of jobs. */
  public static final NumberOption CACHETIMEOUT = new NumberOption("CACHETIMEOUT", 3600);
  /** Write store at shutdown. */
  public static final BooleanOption WRITESTORE = new BooleanOption("WRITESTORE", true);
  /** Maximum number of cache entries. */
  public static final NumberOption CACHEMAX = new NumberOption("CACHEMAX", 65536);
  /** Lifetime (seconds) of cache entries. */
  public static final NumberOption CACHETTL = new NumberOption("CACHETTL", 86400);
  /** Cache the compiled code of repeated queries. */
  public static final BooleanOption CACHEQUERIES = new BooleanOption("CACHEQUERIES", true);

  /** Server: host, used for connecting new clients. */
  public static final StringOption HOST = new StringOption("HOST", Text.S_LOCALHOST);
  /** Server: port, used for connecting new clients. */
  public static final NumberOption PORT = new NumberOption("PORT", 1984);
  /** Server: port, used for binding the server. */
  public static final NumberOption SERVERPORT = new NumberOption("SERVERPORT", 1984);
  /** Default user. */
  public static final StringOption USER = new StringOption("USER", "");
  /** Default password. */
  public static final StringOption PASSWORD = new StringOption("PASSWORD", "");
  /** Server: host, used for binding the server. Empty string for wildcard. */
  public static final StringOption SERVERHOST = new StringOption("SERVERHOST", "");
  /** Server: proxy host (default: ignored). */
  public static final StringOption PROXYHOST = new StringOption("PROXYHOST", "");
  /** Server: proxy port (default: ignored). */
  public static final NumberOption PROXYPORT = new NumberOption("PROXYPORT", 0);
  /** Server: non-proxy host. */
  public static final StringOption NONPROXYHOSTS = new StringOption("NONPROXYHOSTS", "");
  /** Ignore missing certificates. */
  public static final BooleanOption IGNORECERT = new BooleanOption("IGNORECERT", false);

  /** Timeout (seconds) for processing client requests; deactivated if set to 0. */
  public static final NumberOption TIMEOUT = new NumberOption("TIMEOUT", 30);
  /** Keep alive time (seconds) for clients; deactivated if set to 0. */
  public static final NumberOption KEEPALIVE = new NumberOption("KEEPALIVE", 600);
  /** Server: time (seconds) for keeping repeatedly used databases open; deactivated if set to 0. */
  public static final NumberOption KEEPOPEN = new NumberOption("KEEPOPEN", 5);
  /** Defines the number of parallel readers. */
  public static final NumberOption PARALLEL = new NumberOption("PARALLEL", 32);
  /** Logging flag. */
  public static final StringOption LOG = new StringOption("LOG", "data");
  /** Log filter. */
  public static final StringOption LOGEXCLUDE = new StringOption("LOGEXCLUDE", "");
  /** Log remove pattern. */
  public static final StringOption LOGCUT = new StringOption("LOGCUT", "");
  /** Log message cut-off. */
  public static final NumberOption LOGMSGMAXLEN = new NumberOption("LOGMSGMAXLEN", 5000);
  /** Write trace output to the logs. */
  public static final BooleanOption LOGTRACE = new BooleanOption("LOGTRACE", true);
  /** Mask IP address in the logs. */
  public static final BooleanOption LOGMASKIP = new BooleanOption("LOGMASKIP", false);

  /** Web path (cannot be specified in web.xml). */
  public static final StringOption WEBPATH = new StringOption("WEBPATH", Prop.HOMEDIR + "webapp");
  /** Enable GZIP support (cannot be specified in web.xml). */
  public static final BooleanOption GZIP = new BooleanOption("GZIP", false);

  /** REST path (relative to web path). */
  public static final StringOption RESTPATH = new StringOption("RESTPATH", "");
  /** RESTXQ path (relative to web path). */
  public static final StringOption RESTXQPATH = new StringOption("RESTXQPATH", "");
  /** Minimum timeout for parsing RESTXQ files. */
  public static final NumberOption PARSERESTXQ = new NumberOption("PARSERESTXQ", 3);
  /** Show errors in RESTXQ directory. */
  public static final BooleanOption RESTXQERRORS = new BooleanOption("RESTXQERRORS", true);
  /** Local (embedded) mode. */
  public static final BooleanOption HTTPLOCAL = new BooleanOption("HTTPLOCAL", true);
  /** Host name or IP address the web server is bound to (empty: all interfaces). */
  public static final StringOption HTTPHOST = new StringOption("HTTPHOST", "");
  /** Port of the web server (cannot be specified in web.xml). */
  public static final NumberOption HTTPPORT = new NumberOption("HTTPPORT", 8080);
  /** Port for stopping the web server. */
  public static final NumberOption STOPPORT = new NumberOption("STOPPORT", 8081);
  /** Default authentication method. */
  public static final EnumOption<AuthMethod> AUTHMETHOD =
      new EnumOption<>("AUTHMETHOD", AuthMethod.BASIC);
  /** Password algorithms (comma-separated, in order of priority). */
  public static final StringOption AUTHALGORITHMS =
      new StringOption("AUTHALGORITHMS", "salted-sha256");

  /** Authorization method. */
  public enum AuthMethod {
    /** Basic.  */ BASIC,
    /** Custom. */ CUSTOM;

    @Override
    public String toString() {
      final String name = name();
      return name.charAt(0) + name.substring(1).toLowerCase(Locale.ENGLISH);
    }
  }

  /**
   * Constructor, adopting system properties starting with "org.basex.".
   * @param file if {@code true}, options will be read from disk
   */
  public StaticOptions(final boolean file) {
    super(file ? new IOFile(Prop.HOMEDIR, IO.BASEXSUFFIX) : null);
    setSystem();
  }

  @Override
  public synchronized void setSystem() {
    super.setSystem();

    // assigns static variables and system properties
    Prop.language = get(LANG);
    Prop.debug = get(DEBUG);
    final String ph = get(PROXYHOST);
    if(!ph.isEmpty()) {
      Prop.setSystem("http.proxyHost", ph);
      Prop.setSystem("https.proxyHost", ph);
    }
    final String pp = Integer.toString(get(PROXYPORT));
    if(!pp.equals("0")) {
      Prop.setSystem("http.proxyPort", pp);
      Prop.setSystem("https.proxyPort", pp);
    }
    final String nph = get(NONPROXYHOSTS);
    if(!nph.isEmpty()) {
      Prop.setSystem("http.nonProxyHosts", nph);
    }
    if(get(IGNORECERT)) IOUrl.ignoreCertificates();
  }

  @Override
  protected String[] fileHeader() {
    return new String[] {
      "# " + Prop.NAME + " configuration: " + Text.DOCS_URL + "/main/Options",
      "# Run SHOW OPTIONS to list all options and their current values."
    };
  }

  @Override
  protected boolean assignOther(final String name, final String value) {
    // ignore removed options that were written to the file by default
    if(Strings.eq(name, "FAIRLOCK", "LANGKEYS") ||
        name.equals("IGNOREHOSTNAME") && Strings.isFalse(value)) return true;
    // cache local options as global options
    final Option<?> option = new MainOptions().option(name);
    if(option == null) return false;
    Prop.put(option, value);
    return true;
  }

  /**
   * Returns the enabled password algorithms, in order of priority. Unknown entries are ignored;
   * if none remain, salted SHA-256 is used.
   * @return algorithms
   */
  public Algorithm[] authAlgorithms() {
    final ArrayList<Algorithm> list = new ArrayList<>();
    for(final String entry : Strings.split(get(AUTHALGORITHMS), ',')) {
      final String name = entry.trim();
      if(name.isEmpty()) continue;
      final Algorithm algorithm = Enums.get(Algorithm.class, name);
      if(algorithm == null) {
        Util.errln("Ignoring unknown authentication algorithm: '%'.", name);
      } else if(!list.contains(algorithm)) {
        list.add(algorithm);
      }
    }
    if(list.isEmpty()) list.add(Algorithm.SALTED_SHA256);
    return list.toArray(Algorithm[]::new);
  }

  /**
   * Creates a temporary database directory and returns its name.
   * @param name name of the original database
   * @return name of random database
   */
  public synchronized String createTempDb(final String name) {
    for(int c = 0;; c++) {
      final String db = name + '.' + c;
      final IOFile io = dbPath(db);
      if(!io.exists()) {
        io.md();
        return db;
      }
    }
  }

  /**
   * Returns the path to the directory that contains all databases.
   * @return database path
   */
  public IOFile dbPath() {
    return new IOFile(get(DBPATH));
  }

  /**
   * Returns the path to the package repository.
   * @return repository path
   */
  public IOFile repoPath() {
    return new IOFile(get(REPOPATH));
  }

  /**
   * Returns the path to the directory that contains all RESTXQ applications.
   * @return RESTXQ path
   */
  public IOFile restxqPath() {
    return resolve(WEBPATH, RESTXQPATH);
  }

  /**
   * Returns the path to the directory that contains all REST files.
   * @return REST path
   */
  public IOFile restPath() {
    return resolve(WEBPATH, RESTPATH);
  }

  /**
   * Returns the path to the directory that contains all log files.
   * @return log path
   */
  public IOFile logPath() {
    return resolve(DBPATH, LOGPATH);
  }

  /**
   * Resolves a path against a directory, which need not exist yet.
   * @param dir option with the directory
   * @param path option with the absolute or relative path
   * @return resolved path
   */
  private IOFile resolve(final StringOption dir, final StringOption path) {
    final String pth = get(path);
    final IOFile file = new IOFile(pth);
    return file.isAbsolute() ? file : new IOFile(get(dir), pth);
  }

  /**
   * Returns a reference to a file or database in the database directory.
   * @param name name of the file or database (empty string for general data)
   * @return database path
   */
  public IOFile dbPath(final String name) {
    return name.isEmpty() ? dbPath() : new IOFile(get(DBPATH), name);
  }

  /**
   * Checks if the specified database exists.
   * @param db name of the database
   * @return result of check
   */
  public boolean dbExists(final String db) {
    return !db.isEmpty() && dbPath(db).exists();
  }

  /**
   * Returns relative paths to database files.
   * @param db name of the database (empty string for general data)
   * @return paths
   */
  public StringList dbFiles(final String db) {
    if(db.isEmpty()) {
      final StringList list = new StringList();
      final String pattern = ".*(\\" + IO.XMLSUFFIX + "|\\" + IO.BASEXSUFFIX + ")$";
      for(final IOFile file : dbPath().children(pattern)) list.add(file.name());
      return list;
    }
    return dbPath(db).descendants();
  }
}
