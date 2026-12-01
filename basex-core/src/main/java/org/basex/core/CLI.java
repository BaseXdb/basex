package org.basex.core;

import static org.basex.core.Text.*;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.AbstractMap.*;
import java.util.Map.*;

import org.basex.api.client.*;
import org.basex.core.cmd.*;
import org.basex.core.parse.*;
import org.basex.io.*;
import org.basex.io.out.*;
import org.basex.query.*;
import org.basex.util.*;

/**
 * This is the abstract main class for the starter classes.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class CLI extends Main {
  /** Database context. */
  public Context context;

  /** Cached initial commands. */
  protected final ArrayList<Entry<String, String>> commands = new ArrayList<>();
  /** Output stream. */
  protected PrintOutput out = PrintOutput.get(System.out);
  /** Output is written to a file. */
  protected boolean fileOutput;
  /** Verbose mode. */
  protected boolean verbose;

  /** Session (can be {@code null}). */
  private Session session;

  /**
   * Constructor, assigning the specified context.
   * @param ctx database context (if {@code null}, must be assigned later on)
   * @param args command-line arguments
   * @throws IOException I/O exception
   */
  protected CLI(final Context ctx, final String... args) throws IOException {
    super(args);
    context = ctx;
    parseArgs();
    // guarantee correct shutdown of database context
    if(context != null) Runtime.getRuntime().addShutdownHook(new Thread(context::close));
  }

  /**
   * Parses and executes the input string.
   * @param command base URI (name) and command string (value)
   * @return {@code false} if the exit command was sent
   * @throws IOException I/O exception
   */
  protected final boolean execute(final Entry<String, String> command) throws IOException {
    final CommandParser cp = CommandParser.get(command.getValue(), context);
    return execute(cp.path(command.getKey()).pwReader(ConsoleReader.STDIN_PASSWORD));
  }

  /**
   * Execute the commands from the given command parser.
   * @param parser command parser
   * @return {@code false} if the exit command was sent
   * @throws IOException I/O exception
   */
  protected final boolean execute(final CommandParser parser) throws IOException {
    try {
      for(final Command cmd : parser.parse()) {
        if(cmd instanceof Exit) return false;
        execute(cmd, verbose);
      }
    } catch(final QueryException ex) {
      throw new BaseXException(ex);
    }
    return true;
  }

  /**
   * Executes the specified command and optionally prints some information.
   * @param cmd command to be run
   * @param info verbose flag
   * @throws IOException I/O exception
   */
  protected final void execute(final Command cmd, final boolean info) throws IOException {
    final Session ss = session();
    final long size = out.size();
    try {
      ss.execute(cmd);
    } finally {
      // non-empty query result, no file output, no query info: attach newline
      if(cmd instanceof AQuery && out.size() != size && !fileOutput && !info) out.print(Prop.NL);
      out.flush();
    }
    if(info) Util.print(ss.info());
  }

  /**
   * Returns the session.
   * @return session
   * @throws IOException I/O exception
   */
  protected final Session session() throws IOException {
    if(session == null) session = init();
    session.setOutputStream(out);
    return session;
  }

  /**
   * Initializes and returns a session.
   * @return session instance
   * @throws IOException I/O exception
   */
  private Session init() throws IOException {
    if(local()) return new LocalSession(context, out);

    // user/password input
    String username = context.soptions.get(StaticOptions.USER);
    String password = context.soptions.get(StaticOptions.PASSWORD);
    while(username.isEmpty()) {
      Util.print(USERNAME + COLS);
      final String input = Util.input();
      if(input == null) throw new BaseXException(COMMAND_CANCELED);
      username = input.trim();
    }
    while(password.isEmpty()) {
      Util.print(PASSWORD + COLS);
      final String input = Util.password();
      if(input == null) throw new BaseXException(COMMAND_CANCELED);
      password = input;
    }

    final String host = context.soptions.get(StaticOptions.HOST);
    final int port = context.soptions.get(StaticOptions.PORT);
    try {
      return new ClientSession(host, port, username, password, out);
    } catch(final ConnectException ex) {
      throw new BaseXException(CONNECTION_ERROR_X, port, ex);
    }
  }

  /**
   * Returns the base URI and the command string for the specified command input.
   * @param input command string or command script reference
   * @return base URI and command string
   * @throws IOException I/O exception
   */
  protected static Entry<String, String> commands(final String input) throws IOException {
    return isFile(input) ? script(input) : new SimpleEntry<>("", input);
  }

  /**
   * Returns the base URI and the contents for the specified command script.
   * @param input input
   * @return input path and content
   * @throws IOException I/O exception
   */
  protected static Entry<String, String> script(final String input) throws IOException {
    final IO io = IO.get(input);
    return new SimpleEntry<>(io.path(), io.readString());
  }

  /**
   * Indicates if the specified string points to an existing file.
   * @param input string
   * @return result of check
   */
  protected static boolean isFile(final String input) {
    final IO io = IO.get(input);
    return !(io instanceof IOContent) && io.exists() && !io.isDir();
  }

  /**
   * Indicates if this is a local client.
   * @return local mode
   */
  protected boolean local() {
    return true;
  }
}
