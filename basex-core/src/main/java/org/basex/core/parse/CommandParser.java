package org.basex.core.parse;

import java.util.*;

import org.basex.core.*;
import org.basex.query.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * This is a parser for command strings, creating {@link Command} instances.
 * Several commands can be formulated in one string and separated by semicolons.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class CommandParser {
  /** Kinds of input ranges. */
  public enum Kind {
    /** Command name. */
    COMMAND,
    /** Keyword. */
    KEYWORD,
    /** Option name. */
    OPTION,
    /** Query. */
    QUERY,
    /** Comment. */
    COMMENT,
    /** Invalid input. */
    ERROR
  }

  /**
   * Range of the input.
   * @param start start position (code point index)
   * @param end end position (code point index, exclusive)
   * @param kind kind of the range
   */
  public record Range(int start, int end, Kind kind) { }

  /** Input string. */
  final String input;
  /** Context. */
  final Context ctx;

  /** Password reader. */
  PasswordReader pwReader;
  /** Possible completions (can be {@code null}). */
  Enum<?>[] completions;
  /** Input path. */
  String path = "";
  /** Parse single command. */
  boolean single;
  /** XQuery suggestions. */
  boolean suggest;
  /** Parsed input ranges (can be {@code null}). */
  ArrayList<Range> ranges;

  /**
   * Constructor.
   * @param input input string
   * @param ctx database context
   */
  CommandParser(final String input, final Context ctx) {
    this.ctx = ctx;
    this.input = input;
  }

  /**
   * Returns a parser for the specified input.
   * @param input input
   * @param ctx context
   * @return command parser
   */
  public static CommandParser get(final String input, final Context ctx) {
    return Strings.startsWith(input, '<') ? new XMLParser(input, ctx) :
      new StringParser(input, ctx);
  }

  /**
   * Attaches a password reader.
   * @param pr password reader
   * @return self reference
   */
  public final CommandParser pwReader(final PasswordReader pr) {
    pwReader = pr;
    return this;
  }

  /**
   * Attaches an input path.
   * @param pth input path
   * @return self reference
   */
  public final CommandParser path(final String pth) {
    path = pth;
    return this;
  }

  /**
   * Command suggestions.
   * @return list of suggestions, followed by valid input string
   */
  public final StringList suggest() {
    suggest = true;
    final StringList list = new StringList();
    String valid = "";
    try {
      parse();
    } catch(final QueryException ex) {
      if(completions != null) {
        for(final Enum<?> cmp : completions) list.add(cmp.name().toLowerCase(Locale.ENGLISH));
      }
      final int marked = ex.markedColumn() + 1;
      if(marked <= input.length()) valid = input.substring(0, marked);
    }
    return list.add(valid);
  }

  /**
   * Parses commands in string syntax and returns the ranges of their components.
   * @param input input string
   * @return ranges, up to the first invalid input
   */
  public static ArrayList<Range> ranges(final String input) {
    final StringParser parser = new StringParser(input, null);
    parser.ranges = new ArrayList<>();
    try {
      parser.parse();
    } catch(final QueryException ex) {
      Util.debug(ex);
    }
    return parser.ranges;
  }

  /**
   * Restricts parsing to a single command.
   * @return command
   * @throws QueryException query exception
   */
  public final Command parseSingle() throws QueryException {
    single = true;
    return parse()[0];
  }

  /**
   * Parses the input and returns a command list.
   * @return commands
   * @throws QueryException query exception
   */
  public final Command[] parse() throws QueryException {
    final ArrayList<Command> cmds = new ArrayList<>();
    parse(cmds);
    if(!single || cmds.size() == 1) return cmds.toArray(Command[]::new);
    throw new QueryException(null, QNm.EMPTY, Text.SINGLE_CMD);
  }

  /**
   * Parses the input and fills the command list.
   * @param cmds container for created commands
   * @throws QueryException query exception
   */
  protected abstract void parse(ArrayList<Command> cmds) throws QueryException;
}
