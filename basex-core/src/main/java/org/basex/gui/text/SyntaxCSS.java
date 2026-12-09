package org.basex.gui.text;

import static org.basex.gui.GUIConstants.*;

import java.awt.*;

import org.basex.util.*;

/**
 * This class defines syntax highlighting for CSS files.
 * Rules may be nested: a statement in a block is a rule if a brace precedes the next semicolon.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class SyntaxCSS extends Syntax {
  /** Mode: top level of the stylesheet. */
  private static final int TOP = 0;
  /** Mode: block of a rule. */
  private static final int BLOCK = 1;
  /** Mode: selector. */
  private static final int SELECTOR = 2;
  /** Mode: at-rule. */
  private static final int AT = 3;
  /** Mode: property name of a declaration. */
  private static final int PROPERTY = 4;
  /** Mode: value of a declaration. */
  private static final int VALUE = 5;
  /** Mode: double-quoted string. */
  private static final int STRING_D = 6;
  /** Mode: single-quoted string. */
  private static final int STRING_S = 7;
  /** Mode: comment. */
  private static final int COMMENT = 8;

  @Override
  boolean code(final int mode) {
    return mode < STRING_D;
  }

  @Override
  Color color(final int mode) {
    return switch(mode) {
      case SELECTOR -> blue;
      case AT -> green;
      case PROPERTY -> purple;
      case STRING_D, STRING_S -> middleGray;
      case COMMENT -> cyan;
      default -> plain;
    };
  }

  @Override
  Color mode(final byte[] text, final int pos, final int end, final int ch, final int mode) {
    return switch(mode) {
      case COMMENT -> {
        close(text, pos, "*/");
        yield cyan;
      }
      case STRING_D, STRING_S -> {
        if(ch == '\\') state[SKIP] = 1;
        else if(ch == (mode == STRING_D ? '"' : '\'') || ch == '\n') close(0);
        yield middleGray;
      }
      default -> {
        if(ch == '/' && cp(text, pos + 1) == '*') {
          enter(COMMENT, 1);
          yield cyan;
        }
        if(ch == '"' || ch == '\'') {
          enter(ch == '"' ? STRING_D : STRING_S, 0);
          yield middleGray;
        }
        yield code(text, pos, ch, mode);
      }
    };
  }

  /**
   * Determines the color of a code token and advances the state.
   * @param text text
   * @param pos start position of the token
   * @param ch current character
   * @param mode current mode
   * @return color
   */
  private Color code(final byte[] text, final int pos, final int ch, final int mode) {
    if(Token.ws(ch)) return plain;
    if(mode == TOP || mode == BLOCK) {
      if(ch == '}') close(0);
      if(ch == '}' || ch == ';') return plain;
      // statement: at-rule, nested rule, or declaration
      enter(ch == '@' ? AT : mode == TOP || rule(text, pos) ? SELECTOR : PROPERTY, 0);
      return code(text, pos, ch, state[MODE]);
    }
    if(ch == '{') {
      // the statement is replaced by the block of the rule
      state[MODE] = BLOCK;
      return plain;
    }
    if(ch == ';' || ch == '}') {
      close(0);
      // closing brace of the enclosing block
      if(ch == '}') close(0);
      return plain;
    }
    if(mode == PROPERTY && ch == ':') {
      state[MODE] = VALUE;
      return plain;
    }
    return switch(mode) {
      // at-keyword: '@font-face'
      case AT -> ch == '@' || XMLToken.isNCChar(ch) && prev(text, nameStart(text, pos)) == '@' ?
        green : plain;
      case SELECTOR, PROPERTY -> ".#:-_*[]=>+~()&".indexOf(ch) != -1 ||
        XMLToken.isNCChar(ch) ? color(mode) : plain;
      default -> plain;
    };
  }

  /**
   * Checks if a statement in a block is a nested rule.
   * @param text text
   * @param pos start position of the statement
   * @return result of check
   */
  private static boolean rule(final byte[] text, final int pos) {
    final int tl = text.length;
    for(int p = pos; p < tl; p++) {
      final byte b = text[p];
      if(b == '{') return true;
      if(b == ';' || b == '}') return false;
      // skip strings and comments
      if(b == '"' || b == '\'') {
        for(p++; p < tl && text[p] != b && text[p] != '\n'; p++) {
          if(text[p] == '\\') p++;
        }
      } else if(b == '/' && p + 1 < tl && text[p + 1] == '*') {
        for(p += 2; p + 1 < tl && !(text[p] == '*' && text[p + 1] == '/'); p++);
        p++;
      }
    }
    return false;
  }

  @Override
  public byte[] commentOpen() {
    return XMLToken.JSCOMM_O;
  }

  @Override
  public byte[] commentEnd() {
    return XMLToken.JSCOMM_C;
  }
}
