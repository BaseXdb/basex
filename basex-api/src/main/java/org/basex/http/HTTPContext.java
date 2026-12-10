package org.basex.http;

import java.io.*;
import java.util.*;

import jakarta.servlet.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.io.*;
import org.basex.util.*;
import org.basex.util.options.*;

/**
 * Global HTTP context information.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class HTTPContext {
  /** Static options (can be {@code null}). */
  private StaticOptions soptions;
  /** Options assigned on the command line. */
  private Map<Option<?>, String> cli = Map.of();
  /** Database context (can be {@code null}). */
  private Context context;
  /** Initialization failure (can be {@code null}). */
  private IOException exception;
  /** Server instance (can be {@code null}). */
  private BaseXServer server;

  /** Singleton instance (can be {@code null}). */
  private static volatile HTTPContext instance;

  /** Private constructor. */
  private HTTPContext() { }

  /**
   * Returns the singleton instance.
   * @return instance
   */
  public static synchronized HTTPContext get() {
    if(instance == null) instance = new HTTPContext();
    return instance;
  }

  /**
   * Returns the database context.
   * @return database context, or {@code null}
   */
  public Context context() {
    return context;
  }

  /**
   * Initializes the HTTP context with static options.
   * @param sopts static options
   * @param options options assigned on the command line
   */
  public void init(final StaticOptions sopts, final Map<Option<?>, String> options) {
    soptions = sopts;
    cli = options;
  }

  /**
   * Initializes the HTTP context, based on the initial servlet context.
   * Parses all context parameters and passes them on to the database context.
   * @param sc servlet context
   * @throws IOException I/O exception
   */
  public synchronized void init(final ServletContext sc) throws IOException {
    // check if servlet context has already been initialized
    if(context != null) return;

    // containers that serve a web archive without unpacking it grant no file access
    final String webapp = sc.getRealPath("/");
    if(webapp == null) throw new BaseXException("Web application must be deployed unpacked.");

    // system property (requested in Prop#homePath)
    System.setProperty(Prop.PATH, webapp);
    // global option (will later be assigned to StaticOptions#WEBPATH)
    Prop.put(StaticOptions.WEBPATH, webapp);

    // set all parameters that start with "org.basex." as global options
    for(final String name : Collections.list(sc.getInitParameterNames())) {
      String value = sc.getInitParameter(name);
      if(name.startsWith(Prop.DBPREFIX) && name.endsWith("path") && !new File(value).isAbsolute()) {
        // prefix relative path with absolute servlet path
        Util.debugln(name.toUpperCase(Locale.ENGLISH) + ": " + value);
        value = new IOFile(webapp, value).path();
      }
      Prop.put(name, value);
    }
    // command-line options take precedence
    cli.forEach(Prop::put);

    // create context
    if(soptions == null) {
      // read existing options file, but never create one in the web application
      soptions = new StaticOptions(new IOFile(Prop.HOMEDIR, IO.BASEXSUFFIX).exists());
    } else {
      soptions.setSystem();
    }
    context = new Context(soptions);

    // start server instance
    if(!soptions.get(StaticOptions.HTTPLOCAL)) {
      try {
        server = new BaseXServer(context, "-D");
      } catch(final IOException ex) {
        exception = ex;
        throw ex;
      }
    }
    context.initServer();
  }

  /**
   * Returns an exception that was caught during the initialization of the database server.
   * @return exception (can be {@code null})
   */
  public synchronized IOException exception() {
    return exception;
  }

  /**
   * Closes the database context.
   */
  public synchronized void close() {
    if(server != null) {
      try {
        server.stop();
      } catch(final IOException ex) {
        Util.stack(ex);
      }
      server = null;
    }
    if(context != null) {
      context.close();
      context = null;
    }
  }
}
