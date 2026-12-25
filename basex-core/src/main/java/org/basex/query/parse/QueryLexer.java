package org.basex.query.parse;

import org.basex.util.*;

/**
 * Lexer for XQuery. Tokens are created on demand. Whitespace and comments are no tokens: they are
 * the gaps between two tokens. Tokens that depend on the grammatical context (direct constructors,
 * string templates, pragmas, wildcards) are recognized by the parser.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class QueryLexer {
  /** Maximum number of tokens to look ahead. */
  private static final int AHEAD = 4;
  /** ASCII characters: start of a name. */
  private static final byte START = 1;
  /** ASCII characters: part of a name. */
  private static final byte PART = 2;
  /** Classes of ASCII characters. */
  private static final byte[] CLASSES = new byte[128];

  static {
    for(int c = 0; c < 128; c++) {
      if(XMLToken.isNCStartChar(c)) CLASSES[c] = START | PART;
      else if(XMLToken.isNCChar(c)) CLASSES[c] = PART;
    }
  }

  /** Current token. */
  Lexeme token = new Lexeme();

  /** Input. */
  private final byte[] input;
  /** Length of the input. */
  private final int length;
  /** Strings that are not closed end with the line. */
  private final boolean lines;
  /** Tokens following the current one. */
  private final Lexeme[] ahead = new Lexeme[AHEAD];
  /** Number of tokens following the current one. */
  private int count;

  /**
   * Constructor.
   * @param input UTF-8 input with normalized line endings
   * @param lines strings that are not closed end with the line
   */
  QueryLexer(final byte[] input, final boolean lines) {
    this.input = input;
    this.lines = lines;
    length = input.length;
    for(int a = 0; a < AHEAD; a++) ahead[a] = new Lexeme();
  }

  /**
   * Moves to the next token.
   */
  void next() {
    final Lexeme old = token;
    if(count == 0) {
      scan(old, old.end);
    } else {
      token = ahead[0];
      count--;
      for(int a = 0; a < count; a++) ahead[a] = ahead[a + 1];
      ahead[count] = old;
    }
  }

  /**
   * Moves to the first token at or after an offset.
   * @param offset offset
   */
  void seek(final int offset) {
    count = 0;
    scan(token, offset);
  }

  /**
   * Changes the current token.
   * @param kind new kind
   * @param end new end offset
   */
  void extend(final SyntaxKind kind, final int end) {
    count = 0;
    token.kind = kind;
    token.end = end;
    token.keyword = null;
  }

  /**
   * Returns a token that follows the current one.
   * @param index index ({@code 0}: next token)
   * @return token
   */
  Lexeme peek(final int index) {
    while(count <= index) {
      scan(ahead[count], count == 0 ? token.end : ahead[count - 1].end);
      count++;
    }
    return ahead[index];
  }

  /**
   * Scans a token.
   * @param lexeme token to be assigned
   * @param offset offset
   */
  private void scan(final Lexeme lexeme, final int offset) {
    lexeme.keyword = null;
    lexeme.incomplete = false;
    lexeme.unclosed = false;

    // skip whitespace and comments
    final byte[] in = input;
    final int l = length;
    int p = offset;
    while(p < l) {
      final byte b = in[p];
      if(b >= 0 && b <= ' ') {
        p++;
      } else if(b == '(' && p + 1 < l && in[p + 1] == ':') {
        final int e = comment(in, p);
        if(e == -1) {
          lexeme.unclosed = true;
          p = l;
        } else {
          p = e;
        }
      } else {
        break;
      }
    }

    lexeme.start = p;
    if(p == l) {
      lexeme.kind = SyntaxKind.EOF;
      lexeme.end = p;
      return;
    }
    final int b = in[p];
    if(b < 0) other(lexeme, p);
    else if((CLASSES[b] & START) != 0) name(lexeme, p);
    else if(Token.digit(b)) number(lexeme, p);
    else symbol(lexeme, p, b);
  }

  /**
   * Skips a comment.
   * @param in input
   * @param offset offset of the comment
   * @return offset after the comment, or {@code -1} if it is not closed
   */
  static int comment(final byte[] in, final int offset) {
    int depth = 1, p = offset + 2;
    while(p + 1 < in.length) {
      final byte b = in[p];
      if(b == ':' && in[p + 1] == ')') {
        p += 2;
        if(--depth == 0) return p;
      } else if(b == '(' && in[p + 1] == ':') {
        p += 2;
        depth++;
      } else {
        p++;
      }
    }
    return -1;
  }

  /**
   * Scans a name.
   * @param lexeme token to be assigned
   * @param offset offset
   */
  private void name(final Lexeme lexeme, final int offset) {
    final byte[] in = input;
    final int l = length;
    int p = offset, h = 0;
    while(p < l) {
      final byte b = in[p];
      if(b < 0 || (CLASSES[b] & PART) == 0) break;
      h = Keyword.hash(h, b);
      p++;
    }
    final boolean ascii = p == l || in[p] >= 0;
    if(!ascii) p = ncName(p);

    lexeme.kind = SyntaxKind.NAME;
    if(p + 1 < l && in[p] == ':' && isStart(p + 1)) {
      // prefixed name
      p = ncName(p + 1);
    } else if(p == offset + 1 && in[offset] == 'Q' && p < l && in[p] == '{') {
      uriName(lexeme, p + 1);
      return;
    } else if(ascii && p - offset <= Keyword.MAX) {
      lexeme.keyword = Keyword.get(in, offset, p - offset, h);
    }
    lexeme.end = p;
  }

  /**
   * Scans a name with a braced URI.
   * @param lexeme token to be assigned
   * @param offset offset after the opening brace
   */
  private void uriName(final Lexeme lexeme, final int offset) {
    int p = offset;
    while(p < length && input[p] != '}' && input[p] != '{') p++;
    if(p == length || input[p] == '{') {
      lexeme.kind = SyntaxKind.URI_NAME;
      lexeme.incomplete = true;
      lexeme.end = p;
    } else if(++p < length && input[p] == '*') {
      lexeme.kind = SyntaxKind.URI_WILDCARD;
      lexeme.end = p + 1;
    } else if(isStart(p)) {
      lexeme.kind = SyntaxKind.URI_NAME;
      lexeme.end = qName(p);
    } else {
      // no local name: 'Q' is a name
      lexeme.end = offset - 1;
    }
  }

  /**
   * Scans a number.
   * @param lexeme token to be assigned
   * @param offset offset
   */
  private void number(final Lexeme lexeme, final int offset) {
    int p = offset;
    if(input[p] == '0' && p + 1 < length) {
      final int c = input[p + 1] | 0x20;
      if(c == 'x' || c == 'b') {
        lexeme.kind = c == 'x' ? SyntaxKind.HEX_INTEGER : SyntaxKind.BINARY_INTEGER;
        p += 2;
        final int s = p;
        while(p < length && (input[p] == '_' || (c == 'x' ? Token.dec(input[p]) != -1 :
          input[p] == '0' || input[p] == '1'))) p++;
        lexeme.end = p;
        lexeme.incomplete = p == s || input[s] == '_' || input[p - 1] == '_' ||
          isStart(p) || p < length && Token.digit(input[p]);
        return;
      }
    }

    lexeme.kind = SyntaxKind.INTEGER;
    if(input[p] != '.') p = digits(p);
    boolean incomplete = p > offset && input[p - 1] == '_';
    if(!incomplete && p < length && input[p] == '.') {
      lexeme.kind = SyntaxKind.DECIMAL;
      p = digits(p + 1);
      incomplete = input[p - 1] == '_';
    }
    if(!incomplete && isStart(p)) {
      if((input[p] | 0x20) == 'e') {
        lexeme.kind = SyntaxKind.DOUBLE;
        p++;
        if(p < length && (input[p] == '+' || input[p] == '-')) p++;
        final int s = p;
        p = digits(p);
        incomplete = p == s || input[p - 1] == '_' || isStart(p);
      } else {
        incomplete = true;
      }
    }
    lexeme.incomplete = incomplete;
    lexeme.end = p;
  }

  /**
   * Skips digits and separators.
   * @param offset offset
   * @return offset after the digits
   */
  private int digits(final int offset) {
    int p = offset;
    if(p < length && input[p] == '_') return p;
    while(p < length && (Token.digit(input[p]) || input[p] == '_')) p++;
    return p;
  }

  /**
   * Scans a string literal.
   * @param lexeme token to be assigned
   * @param offset offset of the opening quote
   */
  private void string(final Lexeme lexeme, final int offset) {
    final byte[] in = input;
    final int l = length;
    final byte quote = in[offset];
    int p = offset + 1;
    lexeme.kind = SyntaxKind.STRING;
    while(true) {
      while(p < l && in[p] != quote) p++;
      if(p == l) {
        lexeme.incomplete = true;
        if(lines) {
          p = offset + 1;
          while(p < l && in[p] != '\n') p++;
        }
        break;
      }
      if(++p == l || in[p] != quote) break;
      p++;
    }
    lexeme.end = p;
  }

  /**
   * Scans a token that starts with a character outside the ASCII range.
   * @param lexeme token to be assigned
   * @param offset offset
   */
  private void other(final Lexeme lexeme, final int offset) {
    final int cp = Token.cp(input, offset);
    if(XMLToken.isNCStartChar(cp)) {
      name(lexeme, offset);
    } else {
      lexeme.kind = cp == '×' ? SyntaxKind.TIMES : cp == '÷' ? SyntaxKind.DIVIDE :
        SyntaxKind.INVALID;
      lexeme.end = offset + Token.cl(input, offset);
    }
  }

  /**
   * Scans a symbol.
   * @param lexeme token to be assigned
   * @param offset offset
   * @param b first byte
   */
  private void symbol(final Lexeme lexeme, final int offset, final int b) {
    final int n = offset + 1 < length ? input[offset + 1] : 0;
    int l = 1;
    SyntaxKind kind = SyntaxKind.INVALID;
    switch(b) {
      case '"', '\'' -> {
        string(lexeme, offset);
        return;
      }
      case '.' -> {
        if(Token.digit(n)) {
          number(lexeme, offset);
          return;
        }
        if(n == '.') {
          kind = SyntaxKind.DOTDOT;
          l = 2;
        } else {
          kind = SyntaxKind.DOT;
        }
      }
      case '(' -> kind = SyntaxKind.LPAREN;
      case ')' -> kind = SyntaxKind.RPAREN;
      case '[' -> kind = SyntaxKind.LBRACKET;
      case ']' -> kind = SyntaxKind.RBRACKET;
      case '{' -> kind = SyntaxKind.LBRACE;
      case '}' -> kind = SyntaxKind.RBRACE;
      case ',' -> kind = SyntaxKind.COMMA;
      case ';' -> kind = SyntaxKind.SEMICOLON;
      case '$' -> kind = SyntaxKind.DOLLAR;
      case '#' -> kind = SyntaxKind.HASH;
      case '%' -> kind = SyntaxKind.PERCENT;
      case '@' -> kind = SyntaxKind.AT;
      case '?' -> kind = SyntaxKind.QUESTION;
      case '`' -> kind = SyntaxKind.BACKTICK;
      case '*' -> kind = SyntaxKind.STAR;
      case '+' -> kind = SyntaxKind.PLUS;
      case ':' -> {
        kind = n == ':' ? SyntaxKind.COLONS : n == '=' ? SyntaxKind.ASSIGN : SyntaxKind.COLON;
        if(kind != SyntaxKind.COLON) l = 2;
      }
      case '/' -> {
        kind = n == '/' ? SyntaxKind.SLASHES : SyntaxKind.SLASH;
        if(n == '/') l = 2;
      }
      case '-' -> {
        kind = n == '>' ? SyntaxKind.THIN_ARROW : SyntaxKind.MINUS;
        if(n == '>') l = 2;
      }
      case '|' -> {
        kind = n == '|' ? SyntaxKind.PIPES : SyntaxKind.PIPE;
        if(n == '|') l = 2;
      }
      case '!' -> {
        kind = n == '=' ? SyntaxKind.NOT_EQUAL : SyntaxKind.BANG;
        if(n == '=') l = 2;
      }
      case '<' -> {
        kind = n == '=' ? SyntaxKind.LESS_EQUAL : n == '<' ? SyntaxKind.PRECEDES : SyntaxKind.LESS;
        if(kind != SyntaxKind.LESS) l = 2;
      }
      case '>' -> {
        kind = n == '=' ? SyntaxKind.GREATER_EQUAL : n == '>' ? SyntaxKind.FOLLOWS :
          SyntaxKind.GREATER;
        if(kind != SyntaxKind.GREATER) l = 2;
      }
      case '=' -> {
        kind = SyntaxKind.EQUAL;
        if(n == '>') {
          kind = SyntaxKind.FAT_ARROW;
          l = 2;
        } else if((n == '!' || n == '?') && offset + 2 < length && input[offset + 2] == '>') {
          kind = n == '!' ? SyntaxKind.MAPPING_ARROW : SyntaxKind.METHOD_ARROW;
          l = 3;
        }
      }
      default -> { }
    }
    lexeme.kind = kind;
    lexeme.end = offset + l;
  }

  /**
   * Checks if a name starts at an offset.
   * @param offset offset
   * @return result of check
   */
  boolean isStart(final int offset) {
    if(offset >= length) return false;
    final byte b = input[offset];
    return b >= 0 ? (CLASSES[b] & START) != 0 : XMLToken.isNCStartChar(Token.cp(input, offset));
  }

  /**
   * Checks if the character at an offset can be part of a name.
   * @param offset offset
   * @return result of check
   */
  private boolean isPart(final int offset) {
    if(offset >= length) return false;
    final byte b = input[offset];
    return b >= 0 ? (CLASSES[b] & PART) != 0 : XMLToken.isNCChar(Token.cp(input, offset));
  }

  /**
   * Skips the characters of an NCName.
   * @param offset offset
   * @return offset after the name
   */
  int ncName(final int offset) {
    int p = offset;
    while(isPart(p)) p += input[p] >= 0 ? 1 : Token.cl(input, p);
    return p;
  }

  /**
   * Skips a QName.
   * @param offset offset
   * @return offset after the name (same offset if no name was found)
   */
  int qName(final int offset) {
    if(!isStart(offset)) return offset;
    final int p = ncName(offset);
    return p + 1 < length && input[p] == ':' && isStart(p + 1) ? ncName(p + 1) : p;
  }
}
