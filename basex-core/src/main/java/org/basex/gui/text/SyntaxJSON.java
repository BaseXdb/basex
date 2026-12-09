package org.basex.gui.text;

import static org.basex.gui.GUIConstants.*;
import static org.basex.util.Token.*;

import java.awt.*;
import java.util.regex.*;

import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * This class defines syntax highlighting for JSON files.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class SyntaxJSON extends Syntax {
  /** Keywords. */
  private static final TokenSet KEYWORDS = new TokenSet("false", "true", "null");
  /** Valid number. */
  private static final Pattern VALID = Pattern.compile("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?");

  /** Mode: value. */
  private static final int VALUE = 0;
  /** Mode: string. */
  private static final int STRING = 1;
  /** Mode: remaining characters of a number. */
  private static final int NUMBER = 2;
  /** Mode: remaining characters of an invalid number. */
  private static final int INVALID = 3;

  @Override
  boolean code(final int mode) {
    return mode != STRING;
  }

  @Override
  String separators() {
    return ",:";
  }

  @Override
  String lists() {
    return "{[";
  }

  @Override
  Color color(final int mode) {
    return switch(mode) {
      case STRING -> middleGray;
      case NUMBER -> purple;
      case INVALID -> error();
      default -> plain;
    };
  }

  @Override
  Color mode(final byte[] text, final int pos, final int end, final int ch, final int mode) {
    if(mode == VALUE) {
      if(ch == '"') {
        enter(STRING, 0);
        return middleGray;
      }
      if("{}[]:,".indexOf(ch) != -1) return cyan;
      if(ws(ch)) return plain;
      if(KEYWORDS.contains(substring(text, pos, end))) return blue;
      if(!digit(ch) && ch != '-' && ch != '+' && ch != '.') return error();

      // numbers are tokenized into several parts: '-', '1', '.', '5e', '-', '3'
      // extent: letters, digits, dots, and signs at the start or after an exponent
      final int tl = text.length;
      int e = pos;
      while(e < tl) {
        final int c = cp(text, e);
        if(!FTToken.lod(c) && c != '.' &&
          (c != '-' && c != '+' || e != pos && lc(text[e - 1]) != 'e')) break;
        e += cl(text, e);
      }
      final int number = VALID.matcher(string(text, pos, e - pos)).matches() ? NUMBER : INVALID;
      // skip the remaining parts of the number
      if(e > end) {
        state[MODE] = number;
        state[SKIP] = e - end;
        state[PENDING] = VALUE + 1;
      }
      return color(number);
    }
    if(ch == '\\') state[SKIP] = 1;
    else if(ch == '"') close(0);
    return middleGray;
  }
}
