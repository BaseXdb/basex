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
  private final SyntaxXQuery query = new SyntaxXQuery(true);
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
  Syntax nested(final int mode) {
    return mode == QUERY ? query : null;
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
      if(mode != QUERY) {
        query.reset();
        state[MODE] = QUERY;
      }
      return query.color(text, pos, end);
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
   * Parses the line at the specified position.
   * @param text text
   * @param pos position
   */
  private void parse(final byte[] text, final int pos) {
    int s = pos, e = pos;
    while(s > 0 && text[s - 1] != '\n') s--;
    while(e < text.length && text[e] != '\n') e++;
    parsed = text;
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
