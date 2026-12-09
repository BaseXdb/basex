package org.basex.core.parse;

import static org.basex.core.Text.*;
import static org.basex.util.Token.*;

import java.util.*;

import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.core.cmd.Check;
import org.basex.core.cmd.List;
import org.basex.core.cmd.Set;
import org.basex.core.parse.Commands.*;
import org.basex.query.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.basex.util.similarity.*;

/**
 * This is a parser for command strings, creating {@link Command} instances.
 * Several commands can be formulated in one string and separated by semicolons.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class StringParser extends CommandParser {
  /** Current parser. */
  private InputParser parser;
  /** Code point offset of the current line in the input. */
  private int offset;

  /**
   * Constructor.
   * @param input input
   * @param context database context
   */
  StringParser(final String input, final Context context) {
    super(input, context);
  }

  @Override
  protected void parse(final ArrayList<Command> cmds) throws QueryException {
    final int il = input.length();
    for(int s = 0, e; s < il; s = e + (input.startsWith("\r\n", e) ? 2 : 1)) {
      e = s;
      while(e < il && (single || input.charAt(e) != '\r' && input.charAt(e) != '\n')) e++;
      final String line = input.substring(s, e).trim();
      if(line.isEmpty()) continue;
      if(ranges != null) offset = input.codePointCount(0, input.indexOf(line, s));
      parser = new InputParser(line);
      parser.path = path;
      if(Strings.startsWith(line, '#')) {
        parser.pos = parser.length;
        mark(0, Kind.COMMENT, null);
        continue;
      }
      while(parser.more()) {
        final Cmd cmd = consume(Cmd.class, null);
        if(cmd != null) cmds.add(parse(cmd).baseURI(path));
        if(parser.more() && !parser.consume(';')) throw help(null, cmd);
      }
    }
  }

  /**
   * Parses a command.
   * @param cmd command definition
   * @return resulting command
   * @throws QueryException query exception
   */
  private Command parse(final Cmd cmd) throws QueryException {
    return switch(cmd) {
      case CREATE -> switch(consume(CmdCreate.class, cmd)) {
        case BACKUP -> new CreateBackup(glob(null), string(null));
        case DATABASE, DB -> new CreateDB(name(cmd), remaining(null, true));
        case INDEX -> new CreateIndex(consume(CmdIndex.class, cmd));
        case USER -> new CreateUser(name(cmd), password());
      };
      case COPY -> new Copy(name(cmd), name(cmd));
      case ALTER -> switch(consume(CmdAlter.class, cmd)) {
        case BACKUP -> new AlterBackup(name(cmd), name(cmd));
        case DATABASE, DB -> new AlterDB(name(cmd), name(cmd));
        case PASSWORD -> new AlterPassword(name(cmd), password());
        case USER -> new AlterUser(name(cmd), name(cmd));
      };
      case OPEN -> new Open(name(cmd));
      case CHECK -> new Check(string(cmd));
      case ADD -> {
        final String aa = key(S_TO, null) ? string(cmd) : null;
        yield new Add(aa, remaining(cmd, true));
      }
      case GET -> new Get(string(cmd));
      case BINARY -> switch(consume(CmdBinary.class, cmd)) {
        case GET -> new BinaryGet(string(cmd));
        case PUT -> new BinaryPut(key(S_TO, null) ? string(cmd) : null, remaining(cmd, true));
      };
      case DELETE -> new Delete(string(cmd));
      case RENAME -> new Rename(string(cmd), string(cmd));
      case PUT -> new Put(string(cmd), remaining(cmd, true));
      case INFO -> switch(consume(CmdInfo.class, cmd)) {
        case NULL -> new Info();
        case DATABASE, DB -> new InfoDB();
        case INDEX -> new InfoIndex(consume(CmdIndexInfo.class, null));
        case STORAGE -> {
          final String arg1 = number();
          yield new InfoStorage(arg1, arg1 != null ? number() : null);
        }
      };
      case INSPECT -> new Inspect(name(null));
      case CLOSE -> new Close();
      case LIST -> new List(name(null), string(null));
      case DIR -> new Dir(string(null));
      case DROP -> switch(consume(CmdDrop.class, cmd)) {
        case DATABASE, DB -> new DropDB(glob(cmd));
        case INDEX -> new DropIndex(consume(CmdIndex.class, cmd));
        case USER -> new DropUser(glob(cmd), key(ON, null) ? glob(cmd) : null);
        case BACKUP -> new DropBackup(glob(null));
      };
      case OPTIMIZE -> switch(consume(CmdOptimize.class, cmd)) {
        case NULL -> new Optimize();
        case ALL -> new OptimizeAll();
      };
      case EXPORT -> new Export(string(cmd));
      case XQUERY -> new XQuery(mark(start(), Kind.QUERY, remaining(cmd, false)));
      case RUN -> new Run(string(cmd));
      case TEST -> new Test(string(cmd));
      case EXECUTE -> new Execute(remaining(cmd, true));
      case FIND -> new Find(remaining(cmd, true));
      case SET -> new Set(mark(start(), Kind.OPTION, name(cmd)), remaining(null, true));
      case PASSWORD -> new Password(password());
      case HELP -> new Help(name(null));
      case EXIT, QUIT -> new Exit();
      case FLUSH -> new Flush();
      case KILL -> new Kill(string(cmd));
      case RESTORE -> new Restore(name(null));
      case SHOW -> switch(consume(CmdShow.class, cmd)) {
        case SESSIONS -> new ShowSessions();
        case USERS -> new ShowUsers(key(ON, null) ? name(cmd) : null);
        case BACKUPS -> new ShowBackups();
        case OPTIONS -> new ShowOptions(name(null));
      };
      case GRANT -> {
        final CmdPerm perm = consume(CmdPerm.class, cmd);
        final String db = key(ON, null) ? glob(cmd) : null;
        key(S_TO, cmd);
        yield new Grant(perm, glob(cmd), db);
      }
      case REPO -> switch(consume(CmdRepo.class, cmd)) {
        case INSTALL -> new RepoInstall(string(cmd), parser.info());
        case DELETE -> new RepoDelete(string(cmd), parser.info());
        case LIST -> new RepoList();
      };
    };
  }

  /**
   * Parses and returns a string, delimited by a semicolon or a space.
   * The input can be wrapped with quotes.
   * @param cmd referring command (can be {@code null}); if specified, the result must not be empty
   * @return string or {@code null}
   * @throws QueryException query exception
   */
  private String string(final Cmd cmd) throws QueryException {
    final TokenBuilder tb = new TokenBuilder();
    consumeWS();
    boolean more = true, quoted = false;
    while(more && parser.more()) {
      final int cp = parser.current();
      if(quoted) {
        if(cp == '"') more = false;
      } else if(cp <= ' ' || eoc()) {
        break;
      } else if(cp == '"' && tb.isEmpty()) {
        quoted = true;
      }
      tb.add(parser.consume());
    }
    return finish(tb.toString().replaceAll("^\"|\"$", ""), cmd);
  }

  /**
   * Parses and returns the remaining string.
   * @param cmd referring command (can be {@code null}); if specified, the result must not be empty
   * @param quotes strip leading and trailing quotes
   * @return remaining string or {@code null}
   * @throws QueryException query exception
   */
  private String remaining(final Cmd cmd, final boolean quotes) throws QueryException {
    consumeWS();
    final TokenBuilder tb = new TokenBuilder();
    while(parser.more()) tb.add(parser.consume());
    final String str = tb.toString();
    return finish(quotes ? str.replaceAll("^\"|\"$", "") : str, cmd);
  }

  /**
   * Parses and returns a command. A command is limited to letters.
   * @return command or {@code null}
   * @throws QueryException query exception
   */
  private String command() throws QueryException {
    consumeWS();
    final TokenBuilder tb = new TokenBuilder();
    while(!eoc() && !ws(parser.current())) tb.add(parser.consume());
    return finish(tb.toString(), null);
  }

  /**
   * Parses and returns a name. A name may contain letters, numbers and some special
   * characters (see {@link Databases#DBCHARS}).
   * @param cmd referring command (can be {@code null}); if specified, the result must not be empty
   * @return name
   * @throws QueryException query exception
   */
  private String name(final Cmd cmd) throws QueryException {
    return name(cmd, false);
  }

  /**
   * Parses and returns a password string.
   * @return password string
   * @throws QueryException query exception
   */
  private String password() throws QueryException {
    final String pw = string(null);
    return pw != null ? pw : pwReader == null ? "" : pwReader.password();
  }

  /**
   * Parses and returns a glob expression, which extends {@link #name(Cmd)} function
   * with asterisks, question marks and commas.
   * @param cmd referring command (can be {@code null}); if specified, the result must not be empty
   * @return glob expression
   * @throws QueryException query exception
   */
  private String glob(final Cmd cmd) throws QueryException {
    return name(cmd, true);
  }

  /**
   * Parses and returns a name, or a glob string that extends a {@link #name(Cmd)}
   * with asterisks, question marks and commas.
   * @param cmd referring command (can be {@code null}); if specified, the result must not be empty
   * @param glob allow glob syntax
   * @return glob expression
   * @throws QueryException query exception
   */
  private String name(final Cmd cmd, final boolean glob) throws QueryException {
    consumeWS();
    final TokenBuilder tb = new TokenBuilder();
    int last = 0;
    while(true) {
      final int cp = parser.current();
      if(!Databases.validChar(cp, tb.isEmpty()) &&
          (!glob || cp != '*' && cp != '?' && cp != ',')) {
        return finish((eoc() || ws(cp)) && last != '.' ? tb.toString() : null, cmd);
      }
      tb.add(parser.consume());
      last = cp;
    }
  }

  /**
   * Parses and returns the specified keyword.
   * @param key token to be parsed
   * @param cmd referring command (can be {@code null}); if specified, the keyword is mandatory
   * @return result of check
   * @throws QueryException query exception
   */
  private boolean key(final String key, final Cmd cmd) throws QueryException {
    consumeWS();
    final int p = parser.pos;
    final boolean ok = (parser.consume(key) || parser.consume(
        key.toLowerCase(Locale.ENGLISH))) && (eoc() || ws(parser.current()));
    if(ok) return mark(p, Kind.KEYWORD, true);
    parser.pos = p;
    if(cmd != null) throw help(null, cmd);
    return false;
  }

  /**
   * Parses and returns a string result.
   * @param string input string (can be {@code null} if invalid)
   * @param cmd referring command (can be {@code null}); if specified, the result must not be empty
   * @return string result or {@code null}
   * @throws QueryException query exception
   */
  private String finish(final CharSequence string, final Cmd cmd) throws QueryException {
    if(string != null && !string.isEmpty()) return string.toString();
    if(cmd != null) throw help(null, cmd);
    return null;
  }

  /**
   * Parses and returns a number.
   * @return number
   * @throws QueryException query exception
   */
  private String number() throws QueryException {
    consumeWS();
    final TokenBuilder tb = new TokenBuilder();
    if(parser.current() == '-') tb.add(parser.consume());
    while(digit(parser.current())) tb.add(parser.consume());
    return finish(eoc() || ws(parser.current()) ? tb.toString() : null, null);
  }

  /**
   * Skips whitespace and returns the start position of the next token.
   * @return position
   */
  private int start() {
    consumeWS();
    return parser.pos;
  }

  /**
   * Adds a range that ends at the current position if ranges are requested.
   * @param <T> type of the result
   * @param start start position in the line
   * @param kind kind of the range
   * @param result result of the parsed range (can be {@code null})
   * @return result (can be {@code null})
   */
  private <T> T mark(final int start, final Kind kind, final T result) {
    final int end = parser.pos;
    if(ranges != null && end > start) ranges.add(new Range(offset + start, offset + end, kind));
    return result;
  }

  /**
   * Consumes all whitespace characters from the beginning of the remaining query.
   */
  private void consumeWS() {
    final int pl = parser.length;
    while(parser.pos < pl && parser.input[parser.pos] <= ' ') ++parser.pos;
    parser.mark = parser.pos - 1;
  }

  /**
   * Returns the found command or throws an exception.
   * @param complete possible completions
   * @param parent parent command (can be {@code null})
   * @param <E> token type
   * @return command, or {@code null} if nothing can be consumed and if no parent was specified
   * @throws QueryException query exception
   */
  private <E extends Enum<E>> E consume(final Class<E> complete, final Cmd parent)
      throws QueryException {

    final int start = start();
    final String token = command();
    if(!suggest || token == null || !token.isEmpty()) {
      try {
        // return command reference; allow empty strings as input ("NULL")
        return mark(start, parent == null ? Kind.COMMAND : Kind.KEYWORD, Enum.valueOf(complete,
            token == null ? "NULL" : token.toUpperCase(Locale.ENGLISH)));
      } catch(final IllegalArgumentException ignore) {
        // alternatives are suggested
      }
    }
    mark(start, Kind.ERROR, null);

    final Enum<?>[] alt = startWith(complete, token);
    // handle empty input
    if(token == null) {
      if(parent != null) throw help(alt, parent);
      if(suggest) throw error(alt, EXPECTING_CMD);
      return null;
    }

    // include similar command in error message
    if(token.matches("^\\w+$")) {
      final byte[] name = uc(token(token));
      final Enum<?> similar = Levenshtein.similar(name, startWith(complete, null), Enum::name);
      if(similar != null) throw error(alt, UNKNOWN_SIMILAR_X_X, name, similar);
    }

    // show unknown command error or available command extensions
    throw parent == null ? error(alt, UNKNOWN_TRY_X, token) : help(alt, parent);
  }

  /**
   * Returns help output as query exception instance.
   * Prints some command info.
   * @param alt input alternatives
   * @param cmd referring command
   * @return query exception
   */
  private QueryException help(final Enum<?>[] alt, final Cmd cmd) {
    return error(alt, SYNTAX + COLS + cmd.help(true));
  }

  /**
   * Returns all commands that start with the specified user input.
   * @param <T> token type
   * @param en available commands
   * @param prefix user input (can be {@code null})
   * @return completions
   */
  private static <T extends Enum<T>> Enum<?>[] startWith(final Class<T> en, final String prefix) {
    final String t = prefix == null ? "" : prefix.toUpperCase(Locale.ENGLISH);
    return Arrays.stream(en.getEnumConstants()).filter(e -> e.name().startsWith(t)).
      toArray(Enum<?>[]::new);
  }

  /**
   * Checks if the end of a command has been reached.
   * @return true if command has ended
   */
  private boolean eoc() {
    return !parser.more() || parser.current() == ';';
  }

  /**
   * Returns a query exception instance.
   * @param complete input completions (can be {@code null})
   * @param msg message
   * @param ext extension
   * @return query exception
   */
  private QueryException error(final Enum<?>[] complete, final String msg, final Object... ext) {
    completions = complete;
    return new QueryException(parser.info(), QNm.EMPTY, msg, ext).suggest(parser);
  }
}
