package org.basex.query.util.regex.parse;

import static org.basex.query.util.regex.parse.RegExLexer.Kind.*;
import static org.basex.util.Token.*;

import java.util.regex.*;

import org.basex.query.util.regex.*;
import org.basex.util.*;

/**
 * A simple lexer for XML Schema regular expressions.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
final class RegExLexer {
  /** Token kinds. */
  enum Kind {
    /** End of input. */ EOF,
    /** Branch separator. */ OR,
    /** Question mark. */ Q_MARK,
    /** Star. */ STAR,
    /** Plus. */ PLUS,
    /** Opening quantifier brace. */ QUANT_OPEN,
    /** Closing quantifier brace. */ QUANT_CLOSE,
    /** Number in a quantifier. */ NUMBER,
    /** Comma in a quantifier. */ COMMA,
    /** Opening non-capturing group. */ NPAR_OPEN,
    /** Closing parenthesis. */ PAR_CLOSE,
    /** Opening capturing group. */ PAR_OPEN,
    /** Opening named capturing group. */ NAMED_PAR_OPEN,
    /** Character. */ CHAR,
    /** Back-reference. */ BACK_REF,
    /** Named back-reference. */ NAMED_BACK_REF,
    /** Wildcard. */ WILDCARD,
    /** Single-character escape. */ SINGLE_ESC,
    /** Multi-character escape. */ MULTI_ESC,
    /** Category escape. */ CAT_ESC,
    /** Opening bracket. */ BR_OPEN,
    /** Subtraction of a character class. */ TO,
    /** Closing bracket. */ BR_CLOSE,
    /** Start of line. */ LINE_START,
    /** End of line. */ LINE_END,
    /** Word boundary. */ WORD_BOUNDARY,
    /** Positive lookahead. */ POS_LOOKAHEAD,
    /** Negative lookahead. */ NEG_LOOKAHEAD,
    /** Positive lookbehind. */ POS_LOOKBEHIND,
    /** Negative lookbehind. */ NEG_LOOKBEHIND
  }

  /**
   * Lexed token.
   * @param kind kind
   * @param image image string
   */
  record Symbol(Kind kind, String image) { }

  /** The input string. */
  private final byte[] input;
  /** Input position. */
  private int pos;

  /** Number of nested character classes. */
  private int state;
  /** Token builder. */
  private final TokenBuilder tb = new TokenBuilder();
  /** Skip whitespace. */
  private final boolean skipWs;
  /** Skip comments. */
  private final boolean skipCmt;

  /**
   * Constructor.
   * @param input input string
   * @param strip strip whitespace
   * @param comments allow and strip comments
   */
  RegExLexer(final byte[] input, final boolean strip, final boolean comments) {
    this.input = input;
    skipWs = strip;
    skipCmt = comments;
  }

  /**
   * Consumes the next code point in the input sequence.
   * @param skipComments whether comments are allowed
   * @return the code point
   */
  private int next(final boolean skipComments) {
    final int il = input.length;
    int cp;
    for(;;) {
      if(pos >= il) return -1;
      cp = cp(input, pos);
      pos += cl(input, pos);
      if(state <= 0) {
        if(skipWs && ws(cp)) continue;
        if(skipComments && cp == '#') {
          do {
            if(pos >= il) return -1;
            cp = cp(input, pos);
            pos += cl(input, pos);
          } while(cp != '#');
          continue;
        }
      }
      break;
    }
    tb.add(cp);
    return cp;
  }

  /**
   * Default state.
   * @return token kind
   */
  private Kind normal() {
    final int curr = next(skipCmt);
    return switch(curr) {
      case -1 -> EOF;
      case '^' -> LINE_START;
      case '$' -> LINE_END;
      case '?' -> Q_MARK;
      case '*' -> STAR;
      case '+' -> PLUS;
      case '.' -> WILDCARD;
      case '|' -> OR;
      case '(' -> parenthesis();
      case ')' -> PAR_CLOSE;
      case '{' -> {
        state = -1;
        yield QUANT_OPEN;
      }
      case '\\' -> escape();
      case '[' -> {
        state++;
        yield BR_OPEN;
      }
      case ']', '}' -> throw error(curr);
      default -> CHAR;
    };
  }

  /**
   * Opening parenthesis of a group or an assertion.
   * @return token kind
   */
  private Kind parenthesis() {
    final int p = pos, ts = tb.size();
    final Kind kind = switch(next(skipCmt)) {
      case '?' -> switch(next(skipCmt)) {
        case ':' -> NPAR_OPEN;
        case '=' -> POS_LOOKAHEAD;
        case '!' -> NEG_LOOKAHEAD;
        case '<' -> {
          final int la = next(skipCmt);
          // named capturing group: (?<name>...)
          yield la == '=' ? POS_LOOKBEHIND : la == '!' ? NEG_LOOKBEHIND :
            asciiLetter(la) ? name(NAMED_PAR_OPEN) : null;
        }
        default -> null;
      };
      case '*' -> {
        final int pn = next(skipCmt);
        final boolean neg = pn == 'n';
        if(!(neg ? matches("egative_look") : pn == 'p' && matches("ositive_look"))) yield null;
        final int ab = next(skipCmt);
        yield ab == 'a' && matches("head:") ? neg ? NEG_LOOKAHEAD : POS_LOOKAHEAD :
              ab == 'b' && matches("ehind:") ? neg ? NEG_LOOKBEHIND : POS_LOOKBEHIND : null;
      }
      default -> null;
    };
    if(kind != null) return kind;
    pos = p;
    tb.size(ts);
    return PAR_OPEN;
  }

  /**
   * Scans the remaining characters of a group name, up to the closing angle bracket.
   * @param kind token kind to return
   * @return token kind
   */
  private Kind name(final Kind kind) {
    for(int cp = next(skipCmt); cp != '>'; cp = next(skipCmt)) {
      if(!asciiLetter(cp) && !digit(cp)) throw error(cp);
    }
    return kind;
  }

  /**
   * Checks if the specified character is an ASCII letter.
   * @param cp character
   * @return result of check
   */
  private static boolean asciiLetter(final int cp) {
    return cp >= 'a' && cp <= 'z' || cp >= 'A' && cp <= 'Z';
  }

  /**
   * Matches a string against the input.
   * @param string the string to be matched
   * @return true if the input matches the string
   */
  private boolean matches(final String string) {
    for(final char c : string.toCharArray()) if(c != next(skipCmt)) return false;
    return true;
  }

  /**
   * Escape sequence.
   * @return token kind
   */
  private Kind escape() {
    final int curr = next(false);
    return switch(curr) {
      case 'b', 'B' -> WORD_BOUNDARY;
      case 'n', 'r', 't', '\\', '|', '.', '?', '*', '+', '(', ')', '{', '}', '$', '-', '[', ']',
        '^', '#' -> SINGLE_ESC;
      case 's', 'S', 'i', 'I', 'c', 'C', 'd', 'D', 'w', 'W' -> MULTI_ESC;
      case 'k' -> {
        // named back-reference: \k<name> (not allowed in character classes)
        if(state > 0) throw error(curr);
        int nc = next(skipCmt);
        if(nc != '<') throw error(nc);
        nc = next(skipCmt);
        if(!asciiLetter(nc)) throw error(nc);
        yield name(NAMED_BACK_REF);
      }
      case 'p', 'P' -> {
        final int nxt = next(skipCmt);
        if(nxt != '{') throw error(nxt);
        for(int cp = next(skipCmt); cp != '}'; cp = next(skipCmt)) {
          if(cp == -1) throw error(cp);
        }
        final String image = tb.toString();
        if(!Escape.valid(image)) throw error("Invalid category: " + image);
        yield CAT_ESC;
      }
      default -> {
        if(!digit(curr)) throw error(curr);
        yield BACK_REF;
      }
    };
  }

  /**
   * Creates an error for an unexpected character of the current token.
   * @param curr current character ({@code -1} for the end of input)
   * @return error
   */
  private PatternSyntaxException error(final int curr) {
    String before = tb.toString();
    if(curr != -1) before = before.substring(0, before.length() - Character.charCount(curr));
    return error((curr == -1 ? "Unexpected end" : "Unexpected character '" +
        Character.toString(curr) + '\'') + (before.isEmpty() ? "" : " after '" + before + '\''));
  }

  /**
   * Creates an error at the current input position.
   * @param message error message
   * @return error
   */
  PatternSyntaxException error(final String message) {
    final int p = Math.min(pos, input.length);
    return new PatternSyntaxException(message, string(input), string(input, 0, p).length());
  }

  /**
   * Character-class state.
   * @return token kind
   */
  private Kind inClass() {
    return switch(next(skipCmt)) {
      case '\\' -> escape();
      case '[' -> {
        state++;
        yield BR_OPEN;
      }
      case ']' -> {
        state--;
        yield BR_CLOSE;
      }
      case '-' -> pos < input.length && input[pos] == '[' ? TO : CHAR;
      default -> CHAR;
    };
  }

  /**
   * Quantifier state.
   * @return token kind
   */
  private Kind inQuantifier() {
    final int curr = next(skipCmt);
    if(curr == ',') return COMMA;
    if(curr == '}') {
      state = 0;
      return QUANT_CLOSE;
    }
    if(!digit(curr)) throw error(curr);
    final int il = input.length;
    while(pos < il && digit(input[pos])) tb.add(input[pos++]);
    return NUMBER;
  }

  /**
   * Returns the next token.
   * @return token
   */
  Symbol token() {
    if(pos >= input.length) return new Symbol(EOF, "");
    final Kind kind = state > 0 ? inClass() : state < 0 ? inQuantifier() : normal();
    final Symbol symbol = new Symbol(kind, tb.toString());
    tb.size(0);
    return symbol;
  }
}
