package org.basex.server;

import static org.basex.core.Text.*;

import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.core.parse.*;
import org.basex.core.users.*;
import org.basex.io.in.*;
import org.basex.io.out.*;
import org.basex.query.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.basex.util.log.*;

/**
 * Server-side client session in the client-server architecture.
 *
 * @author BaseX Team, BSD License
 * @author Andreas Weiler
 * @author Christian Gruen
 */
public final class ClientListener extends Thread implements ClientInfo {
  /** Limits trace output. */
  private static final QueryTracer TRACER = new QueryTracer() {
    @Override
    public boolean moreTraces(final int count) {
      return count <= 10_000;
    }
  };
  /** Secret for deriving the salts of unknown users. */
  private static final String SECRET =
      Strings.sha256(Long.toString(new SecureRandom().nextLong()));
  /** Maximum length of login strings, in bytes. */
  private static final int LOGIN = 1 << 10;
  /** Password algorithm of the login handshake. */
  private static final Algorithm ALGORITHM = Algorithm.SALTED_SHA256;

  /** Timestamp of last interaction. */
  public long last;

  /** Active queries. */
  private final HashMap<String, ServerQuery> queries = new HashMap<>();
  /** Performance measurement. */
  private final Performance perf = new Performance();
  /** Database context. */
  private final Context context;
  /** Server reference. */
  private final BaseXServer server;
  /** Socket reference. */
  private final Socket socket;

  /** Input stream. */
  private BufferInput in;
  /** Output stream. */
  private PrintOutput out;
  /** Current command (can be {@code null}). */
  private volatile Command command;
  /** Monitor, notified when {@link #command} is cleared (see {@link #close()}). */
  private final Object monitor = new Object();
  /** Query ID counter. */
  private int id;
  /** Indicates if the server has been closed. */
  private boolean closed;

  /**
   * Constructor.
   * @param socket socket
   * @param context database context
   * @param server server reference
   */
  public ClientListener(final Socket socket, final Context context, final BaseXServer server) {
    this.context = new Context(context, this);
    this.context.setExternal(TRACER);
    this.socket = socket;
    this.server = server;
    last = System.currentTimeMillis();
    setDaemon(true);
  }

  @Override
  public void run() {
    try {
      if(!authenticate()) return;
      while(true) {
        command(null);
        String cmd = null;
        try {
          final int b = in.read();
          // end of stream: exit session
          if(b == -1) return;

          last = System.currentTimeMillis();
          perf.nanoRuntime();
          final ServerCmd sc = ServerCmd.get(b);
          switch(sc) {
            case CREATE -> execute(new CreateDB(in.readString()));
            case ADD -> execute(new Add(in.readString()));
            case PUT -> execute(new Put(in.readString()));
            case PUTBINARY -> execute(new BinaryPut(in.readString()));
            // database command
            case EXECUTE -> cmd = new ByteList().add(b).add(in.readBytes()).toString();
            default -> query(sc);
          }
        } catch(final IOException ex) {
          // this exception may be thrown if a session is stopped
          Util.debug(ex);
          return;
        }
        if(cmd == null) continue;

        // parse and execute command, send {RESULT}
        boolean ok = false;
        String info;
        try {
          command(CommandParser.get(cmd, context).parseSingle());
          log(LogType.REQUEST, command.toString(true));
          command.execute(context, new ServerOutput(out));
          info = command.info();
          ok = true;
        } catch(final QueryException ex) {
          // log invalid command
          log(LogType.REQUEST, cmd);
          info = ex.getMessage();
        } catch(final BaseXException ex) {
          Util.debug(ex);
          info = ex.getMessage();
        }
        // send 0 to mark end of result, send info
        out.write(0);
        info(info, ok);

        // stop console
        if(command instanceof Exit) return;
      }
    } catch(final IOException ex) {
      Util.debug(ex);
      log(LogType.ERROR, Util.message(ex));
    } finally {
      command(null);
      close();
    }
  }

  /**
   * Assigns the currently processed command and notifies {@link #close()} when it is cleared.
   * @param cmd command (can be {@code null})
   */
  private void command(final Command cmd) {
    command = cmd;
    if(cmd == null) {
      synchronized(monitor) {
        monitor.notifyAll();
      }
    }
  }

  /**
   * Initializes a session via challenge-response authentication.
   * @return success flag
   */
  private boolean authenticate() {
    boolean ok = false;
    try {
      final String nonce = Long.toString(System.nanoTime());

      // send {REALM:NONCE}0
      out = PrintOutput.get(socket.getOutputStream());
      out.print(Prop.NAME + ':' + nonce);
      send(true);

      // evaluate login data
      in = BufferInput.get(socket.getInputStream());
      // receive {USER}0
      final String name = in.readString(LOGIN);

      // loopback-only server shutdown request (see BaseXServer#stop)
      if(name.equals(BaseXServer.STOP)) {
        server.remove(this);
        final boolean local = Util.localHost(inetAddress());
        // shut the server down, then send the completion flag (0: stopped, 1: refused)
        if(local) server.close();
        send(local);
        return false;
      }

      // receive {}0 to request the salted handshake (the MD5 hash of clients < 13.0 is rejected)
      final User user = context.users.get(name);
      final String hash = in.readString(LOGIN).isEmpty() ? hash(user, name) : null;
      // delay users with wrong passwords
      ok = context.blocker.login(inetAddress(), name, () -> {
        final String stored = user != null && user.enabled() ? user.code(ALGORITHM, Code.HASH) :
          null;
        return hash != null && stored != null && Strings.sha256(stored + nonce).equals(hash);
      });
      if(ok) {
        // register the session before the pending login is released, unless it has timed out
        synchronized(this) {
          ok = !closed;
          if(ok) {
            context.user(user);
            context.sessions.add(this);
          }
        }
      } else if(!name.isEmpty()) {
        log(LogType.ERROR, Util.info(ACCESS_DENIED_X, name));
      }
      // release the pending login before the client receives the reply
      server.remove(this);
      send(ok);
    } catch(final IOException ex) {
      if(ok) {
        Util.stack(ex);
        log(LogType.ERROR, Util.message(ex));
        ok = false;
      }
    } finally {
      server.remove(this);
    }
    return ok;
  }

  /**
   * Sends the salt of a user and receives the hashed password.
   * @param user user (can be {@code null})
   * @param name username
   * @return hashed password
   * @throws IOException I/O exception
   */
  private String hash(final User user, final String name) throws IOException {
    // send {ALGORITHM:SALT}0; unknown users receive a pseudo-random salt
    String salt = user != null ? user.code(ALGORITHM, Code.SALT) : null;
    if(salt == null) salt = salt(name);
    out.print(ALGORITHM + ":" + salt);
    send(true);
    // receive {HASH}0
    return in.readString(LOGIN);
  }

  /**
   * Returns the salt of an unknown user.
   * @param name username
   * @return salt (hex string)
   */
  private static String salt(final String name) {
    return Strings.sha256(SECRET + name).substring(0, 32);
  }

  /**
   * Closes the session.
   */
  public synchronized void close() {
    if(closed) return;
    closed = true;

    // stop running command, wait until reference has been invalidated
    final Command c = command;
    if(c != null) {
      c.stop();
      synchronized(monitor) {
        while(command != null) {
          try {
            monitor.wait(1000);
          } catch(final InterruptedException ex) {
            Util.debug(ex);
            Thread.currentThread().interrupt();
            break;
          }
        }
      }
    }
    context.sessions.remove(this);

    try {
      if(context.user() != null) Close.close(context);
      socket.close();
    } catch(final Throwable ex) {
      log(LogType.ERROR, Util.message(ex));
      Util.stack(ex);
    }
  }

  /**
   * Returns the context of this session.
   * @return database context
   */
  public Context context() {
    return context;
  }

  @Override
  public String clientName() {
    final User user = context.user();
    return user != null ? user.name() : null;
  }

  @Override
  public String clientAddress() {
    return ClientInfo.address(inetAddress().getHostAddress(), socket.getPort());
  }

  /**
   * Returns the IP address of the client.
   * @return IP address
   */
  public InetAddress inetAddress() {
    return socket.getInetAddress();
  }

  @Override
  public String toString() {
    final StringBuilder sb = new StringBuilder(clientAddress());
    if(context.data() != null) sb.append(COLS).append(context.data().meta.name);
    return sb.toString();
  }

  // PRIVATE METHODS ==============================================================================

  /**
   * Returns user feedback.
   * @param info information string
   * @param ok success/error flag
   * @throws IOException I/O exception
   */
  private void info(final String info, final boolean ok) throws IOException {
    // write feedback to log file
    log(ok ? LogType.OK : LogType.ERROR, info);
    // send {MSG}0 and (0|1) as (success|error) flag
    out.print(info);
    out.write(0);
    send(ok);
  }

  /**
   * Executes a command with streamed input.
   * @param cmd command to be executed
   * @throws IOException I/O exception
   */
  private void execute(final Command cmd) throws IOException {
    log(LogType.REQUEST, cmd + " [...]");
    final ServerInput si = new ServerInput(in);
    String error = null;
    try {
      cmd.setInput(si);
      cmd.execute(context);
    } catch(final BaseXException ex) {
      error = ex.getMessage();
    }
    // skip input that has not been consumed by the command
    si.drain();
    info(error == null ? cmd.info() : error, error == null);
  }

  /**
   * Processes the query iterator.
   * @param sc server command
   * @throws IOException I/O exception
   */
  private void query(final ServerCmd sc) throws IOException {
    // iterator argument (query or identifier)
    String arg = in.readString();
    try {
      final ServerQuery qp;
      final StringBuilder info = new StringBuilder();
      if(sc == ServerCmd.QUERY) {
        qp = new ServerQuery(arg, context);
        info.append(arg);
        arg = Integer.toString(id++);
        queries.put(arg, qp);
        // send {ID}0
        out.print(arg);
        out.write(0);
      } else {
        // read all arguments before the query process is looked up
        final boolean bind = sc == ServerCmd.BIND, value = bind || sc == ServerCmd.CONTEXT;
        final String key = bind ? in.readString() : null;
        final String val = value ? in.readString() : null;
        final String typ = value ? in.readString() : null;
        qp = queries.get(arg);
        if(qp == null) {
          // ID has already been removed
          if(sc != ServerCmd.CLOSE) throw new IOException("Unknown Query ID: " + arg);
        } else {
          switch(sc) {
            case BIND -> qp.bind(key, val, typ);
            case CONTEXT -> qp.context(val, typ);
            case RESULTS -> qp.execute(out, true, true, false);
            case EXEC -> qp.execute(out, false, true, false);
            case FULL -> qp.execute(out, true, true, true);
            case INFO -> out.print(qp.info());
            case OPTIONS -> out.print(qp.parameters());
            case UPDATING -> out.print(Boolean.toString(qp.updating()));
            case CLOSE -> queries.remove(arg);
            default -> { }
          }
          if(value) {
            if(bind) info.append(key).append('=');
            info.append(val);
            if(!typ.isEmpty()) info.append(" as ").append(typ);
          }
        }
        // send 0 as end marker
        out.write(0);
      }
      // send 0 as success flag
      out.write(0);
      // write log file
      log(LogType.OK, sc.toString() + '[' + arg + "] " + info);
    } catch(final Throwable ex) {
      // log exception (static or runtime)
      Util.debug(ex);
      final String error = ex instanceof RuntimeException ? Util.bug(ex) : Util.message(ex);
      log(LogType.REQUEST, sc + "[" + arg + ']');
      log(LogType.ERROR, error);
      queries.remove(arg);
      // send 0 as end marker, 1 as error flag, and {MSG}0
      out.write(0);
      out.write(1);
      out.print(error);
      out.write(0);
    }
    out.flush();
  }

  /**
   * Sends a success flag to the client (0: true, 1: false).
   * @param ok success flag
   * @throws IOException I/O exception
   */
  private void send(final boolean ok) throws IOException {
    out.write(ok ? 0 : 1);
    out.flush();
  }

  /**
   * Writes a log message.
   * @param type log type
   * @param info message info
   */
  private void log(final LogType type, final String info) {
    context.log.write(type, info, perf, context);
  }
}
