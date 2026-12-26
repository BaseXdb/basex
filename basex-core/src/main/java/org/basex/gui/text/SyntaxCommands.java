package org.basex.gui.text;

import static org.basex.gui.GUIConstants.*;
import static org.basex.util.Token.*;

import java.awt.*;
import java.util.*;

import org.basex.core.parse.*;
import org.basex.core.parse.CommandParser.*;
import org.basex.util.list.*;

/**
 * This class defines syntax highlighting for command scripts in string syntax.
 * Each line is analyzed by the command parser; queries are highlighted by a nested XQuery
 * highlighter.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class SyntaxCommands extends Syntax {
  /** Mode: commands. */
  private static final int COMMANDS = 0;
  /** Mode: query. */
  private static final int QUERY = 1;

  /** Highlighter for queries. */
  private final SyntaxXQuery query = new SyntaxXQuery();
  /** Text of the highlighted query (can be {@code null}). */
  private byte[] queryText;
  /** Start of the highlighted query. */
  private int queryStart;
  /** Text of the parsed line (can be {@code null}). */
  private byte[] parsed;
  /** Start of the parsed line. */
  private int lineStart;
  /** Kinds of the line bytes, including the line break (entries can be {@code null}). */
  private Kind[] kinds;

  @Override
  void reset() {
    super.reset();
    query.init(plain);
  }

  @Override
  boolean code(final int mode) {
    return mode == QUERY && query.code();
  }

  @Override
  Color mode(final byte[] text, final int pos, final int end, final int ch, final int mode) {
    if(text != parsed || pos < lineStart || pos >= lineStart + kinds.length) parse(text, pos);

    final Kind kind = kinds[pos - lineStart];
    if(kind == Kind.QUERY) {
      state[MODE] = QUERY;
      if(queryText == null || pos < queryStart || pos >= queryStart + queryText.length)
        query(text, pos);
      return query.color(queryText, pos - queryStart, end - queryStart);
    }
    state[MODE] = COMMANDS;
    return kind == null ? plain : switch(kind) {
      case COMMAND, KEYWORD -> blue;
      case OPTION -> purple;
      case COMMENT -> cyan;
      default -> error();
    };
  }

  /**
   * Assigns the query at the specified position.
   * @param text text
   * @param pos position
   */
  private void query(final byte[] text, final int pos) {
    int s = pos - lineStart, e = s;
    while(s > 0 && kinds[s - 1] == Kind.QUERY) s--;
    while(e < kinds.length && kinds[e] == Kind.QUERY) e++;
    queryStart = lineStart + s;
    queryText = substring(text, queryStart, lineStart + e);
  }

  /**
   * Parses the line at the specified position.
   * @param text text
   * @param pos position
   */
  private void parse(final byte[] text, final int pos) {
    final int s = TextEditor.bol(text, pos), e = TextEditor.eol(text, pos);
    parsed = text;
    queryText = null;
    lineStart = s;
    kinds = new Kind[e - s + 1];

    // the ranges refer to code points, the highlighter to bytes
    final IntList offsets = new IntList();
    for(int p = s; p < e; p += cl(text, p)) offsets.add(p - s);
    offsets.add(e - s);
    for(final Range range : CommandParser.ranges(string(text, s, e - s))) {
      Arrays.fill(kinds, offsets.get(range.start()), offsets.get(range.end()), range.kind());
    }
  }
}
