package org.basex.gui.text;

import static org.basex.gui.GUIConstants.*;

import java.awt.*;

import org.basex.util.*;
import org.basex.util.options.*;

/**
 * This class defines syntax highlighting for key/value files (options, properties, INI files).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class SyntaxProperties extends Syntax {
  /** Mode: start of a line. */
  private static final int LINE = 0;
  /** Mode: key. */
  private static final int KEY = 1;
  /** Mode: value. */
  private static final int VALUE = 2;
  /** Mode: section header. */
  private static final int SECTION = 3;
  /** Mode: rest of the line after a section header. */
  private static final int TRAIL = 4;
  /** Mode: comment. */
  private static final int COMMENT = 5;
  /** Mode: invalid line. */
  private static final int INVALID = 6;
  /** Mode: whitespace after the name of an option. */
  private static final int SEPARATOR = 7;
  /** Mode: name of an unknown option. */
  private static final int UNKNOWN = 8;

  /** Options classes of a BaseX option file (empty for other key/value files). */
  private final Class<? extends Options>[] options;
  /** BaseX option file: no sections and continued values, fewer separators and comments. */
  private final boolean basex;

  /**
   * Constructor.
   * @param options options classes of a BaseX option file (none for other key/value files)
   */
  @SafeVarargs
  SyntaxProperties(final Class<? extends Options>... options) {
    this.options = options;
    basex = options.length != 0;
  }

  @Override
  boolean code(final int mode) {
    return false;
  }

  @Override
  Color color(final int mode) {
    return switch(mode) {
      case KEY -> blue;
      case VALUE -> middleGray;
      case SECTION -> purple;
      case COMMENT -> cyan;
      case INVALID, UNKNOWN -> error();
      default -> plain;
    };
  }

  @Override
  Color mode(final byte[] text, final int pos, final int end, final int ch, final int mode) {
    if(ch == '\n') {
      state[MODE] = LINE;
      return plain;
    }
    if(Token.ws(ch)) {
      // invalid text is underlined without gaps, but without trailing whitespace
      if(mode == COMMENT) return cyan;
      if(mode == INVALID) return blank(text, pos) ? plain : error();
      // option names end with whitespace
      if(basex && (mode == KEY || mode == UNKNOWN)) state[MODE] = SEPARATOR;
      return plain;
    }
    switch(mode) {
      case LINE -> {
        // keys must be followed by a separator, section headers by a closing bracket
        state[MODE] = (basex ? "#" : "#;!").indexOf(ch) != -1 ? COMMENT :
          basex ? option(text, pos) : ch == '[' ? follows(text, pos, "]") ? SECTION : INVALID :
          ch != '=' && ch != ':' && follows(text, pos, "=:") ? KEY : INVALID;
      }
      case KEY, UNKNOWN, SEPARATOR -> {
        if(ch == '=' || ch == ':' && !basex) {
          state[MODE] = VALUE;
          return plain;
        }
        // the error of an option starts where the equal sign is expected
        if(basex && (mode == SEPARATOR || !Character.isLetterOrDigit(ch))) {
          state[MODE] = INVALID;
        }
      }
      case SECTION -> {
        if(ch == ']') {
          state[MODE] = TRAIL;
          return purple;
        }
      }
      case TRAIL -> state[MODE] = ch == '#' || ch == ';' ? COMMENT : INVALID;
      case VALUE -> {
        // a trailing backslash continues the value on the next line
        if(!basex && ch == '\\' && cp(text, pos + 1) == '\n') state[SKIP] = 1;
      }
      default -> { }
    }
    return color(state[MODE]);
  }

  /**
   * Returns the mode of a line in an option file.
   * @param text text
   * @param pos start of the line (first character that is no whitespace)
   * @return {@link #KEY} or {@link #UNKNOWN} if a name is followed by other characters,
   *   {@link #INVALID} otherwise
   */
  private int option(final byte[] text, final int pos) {
    final int tl = text.length;
    int p = pos;
    while(p < tl && Character.isLetterOrDigit(text[p])) p++;
    if(p == pos) return INVALID;
    final String name = Token.string(text, pos, p - pos);
    while(p < tl && text[p] != '\n' && Token.ws(text[p])) p++;
    return p == tl || text[p] == '\n' ? INVALID : Options.defined(name, options) ? KEY : UNKNOWN;
  }

  /**
   * Checks if one of the specified characters follows in the current line.
   * @param text text
   * @param pos position
   * @param chars characters
   * @return result of check
   */
  private static boolean follows(final byte[] text, final int pos, final String chars) {
    for(int p = pos, tl = text.length; p < tl && text[p] != '\n'; p++) {
      if(chars.indexOf(text[p]) != -1) return true;
    }
    return false;
  }
}
