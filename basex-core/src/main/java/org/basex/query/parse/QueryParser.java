package org.basex.query.parse;

import static org.basex.query.QueryError.*;
import static org.basex.query.parse.Keyword.*;

import java.util.*;

import org.basex.query.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * Error-tolerant query parser.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class QueryParser {
  /** Suffix of error messages. */
  private static final String FOUND = ", found '%'";

  /** Signal for stopping at the first error. */
  private static final class Stop extends RuntimeException {
    /** Instance. */
    static final Stop SIGNAL = new Stop();

    /** Constructor. */
    private Stop() {
      super(null, null, false, false);
    }
  }

  /** Input. */
  private final byte[] input;
  /** Length of the input. */
  private final int length;
  /** Create tokens for punctuation, and continue after errors. */
  private final boolean full;
  /** Lexer. */
  private final QueryLexer lexer;
  /** Syntax errors. */
  private final ArrayList<SyntaxError> errors = new ArrayList<>();

  /** Current token. */
  private Lexeme token;
  /** End offset of the last consumed token. */
  private int lastEnd;
  /** Stack with nodes that have not been assigned to a parent yet. */
  private SyntaxNode[] stack = new SyntaxNode[64];
  /** Size of the stack. */
  private int top;
  /** Error hint for a keyword that was parsed as a name (can be {@code null}). */
  private SyntaxError hint;
  /** Errors are not reported (unexpected input is processed). */
  private boolean quiet;
  /** An 'else' after the current expression belongs to an outer conditional. */
  private boolean outerElse;
  /** Start and end offsets of the names of open elements. */
  private final IntList elements = new IntList();
  /** Offsets of the keyword 'updating' that introduce no updating function call. */
  private final IntSet updatingNames = new IntSet();
  /** Version string (can be {@code null}). */
  private SyntaxNode version;

  /**
   * Constructor.
   * @param input UTF-8 input with normalized line endings
   * @param full create a complete tree, and continue after errors
   */
  private QueryParser(final byte[] input, final boolean full) {
    this.input = input;
    this.full = full;
    length = input.length;
    lexer = new QueryLexer(input, full);
    token = lexer.token;
  }

  /**
   * Parses a main or library module and creates a complete tree.
   * @param input UTF-8 input
   * @return syntax tree
   */
  public static SyntaxTree parse(final byte[] input) {
    return parse(input, isLibrary(input), true);
  }

  /**
   * Parses a module.
   * @param input UTF-8 input with normalized line endings
   * @param library library or main module
   * @param full create a complete tree, and continue after errors
   * @return syntax tree
   */
  public static SyntaxTree parse(final byte[] input, final boolean library, final boolean full) {
    return new QueryParser(input, full).tree(library ? SyntaxKind.LIBRARY_MODULE :
      SyntaxKind.MAIN_MODULE);
  }

  /**
   * Checks if a query is a library module.
   * @param input UTF-8 input
   * @return result of check
   */
  public static boolean isLibrary(final byte[] input) {
    final QueryParser parser = new QueryParser(input, false);
    try {
      parser.seek(0);
      parser.versionDecl();
      return parser.token.keyword == MODULE && parser.lexer.peek(0).keyword == NAMESPACE;
    } catch(final Stop ex) {
      Util.debug(ex);
      return false;
    }
  }

  /**
   * Parses a sequence type.
   * @param input UTF-8 input with normalized line endings
   * @return syntax tree
   */
  public static SyntaxTree parseType(final byte[] input) {
    return new QueryParser(input, false).tree(SyntaxKind.SEQUENCE_TYPE);
  }

  /**
   * Creates the syntax tree.
   * @param kind main module, library module or sequence type
   * @return syntax tree
   */
  private SyntaxTree tree(final SyntaxKind kind) {
    SyntaxNode root = null;
    try {
      seek(0);
      if(kind == SyntaxKind.SEQUENCE_TYPE) {
        sequenceType();
        if(token.kind != SyntaxKind.EOF) unexpected();
      } else {
        module(kind == SyntaxKind.LIBRARY_MODULE);
      }
      root = stack[0];
    } catch(final Stop ex) {
      Util.debug(ex);
    } catch(final StackOverflowError ex) {
      // the editor continues with an empty tree
      if(!full) throw ex;
      Util.debug(ex);
      root = new SyntaxNode(SyntaxKind.MAIN_MODULE, 0, length, null, SyntaxNode.NONE);
      errors.clear();
      errors.add(new SyntaxError(BASEX_OVERFLOW, 0));
    }
    return new SyntaxTree(input, root, version, errors);
  }

  // TOKENS =======================================================================================

  /**
   * Moves to the next token.
   */
  private void next() {
    lastEnd = token.end;
    lexer.next();
    token = lexer.token;
    if(token.unclosed) raise(COMCLOSE, length);
  }

  /**
   * Moves to the first token at or after an offset.
   * @param offset offset
   */
  private void seek(final int offset) {
    lastEnd = offset;
    lexer.seek(offset);
    token = lexer.token;
    if(token.unclosed) raise(COMCLOSE, length);
  }

  /**
   * Returns the kind of the next token.
   * @return kind
   */
  private SyntaxKind peek() {
    return lexer.peek(0).kind;
  }

  /**
   * Adds the current token to the tree and moves to the next one.
   */
  private void add() {
    push(new SyntaxNode(token.kind, token.start, token.end, token.keyword, SyntaxNode.NONE));
    next();
  }

  /**
   * Adds the current token as leaf to the tree and moves to the next one.
   * @param kind kind of the leaf
   */
  private void add(final SyntaxKind kind) {
    leaf(kind, token.start, token.end);
    next();
  }

  /**
   * Consumes the current token: adds it to a complete tree and moves to the next one.
   */
  private void consume() {
    if(full) add();
    else next();
  }

  /**
   * Consumes a token.
   * @param kind expected kind
   * @return {@code true} if the token was found
   */
  private boolean consume(final SyntaxKind kind) {
    if(token.kind != kind) return false;
    consume();
    return true;
  }

  /**
   * Consumes a keyword.
   * @param keyword expected keyword
   * @return {@code true} if the keyword was found
   */
  private boolean consume(final Keyword keyword) {
    if(token.keyword != keyword) return false;
    consume();
    return true;
  }

  /**
   * Adds a keyword to the tree.
   * @param keywords expected keywords
   * @return {@code true} if one of the keywords was found
   */
  private boolean add(final Keyword... keywords) {
    if(token.keyword != null) {
      for(final Keyword keyword : keywords) {
        if(token.keyword == keyword) {
          add();
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Consumes a token, or raises an error.
   * @param kind expected kind
   * @return {@code true} if the token was found
   */
  private boolean check(final SyntaxKind kind) {
    if(consume(kind)) return true;
    error(WRONGCHAR_X_X, kind.string, found());
    if(kind != SyntaxKind.RPAREN && kind != SyntaxKind.RBRACKET && kind != SyntaxKind.RBRACE &&
        kind != SyntaxKind.SEMICOLON) return false;
    recover(kind);
    return consume(kind);
  }

  /**
   * Consumes a keyword, or raises an error.
   * @param keyword expected keyword
   */
  private void check(final Keyword keyword) {
    if(!consume(keyword)) error(WRONGCHAR_X_X, keyword, found());
  }

  /**
   * Adds a keyword to the tree, or raises an error.
   * @param keywords expected keywords (the last one is reported)
   */
  private void require(final Keyword... keywords) {
    if(!add(keywords)) error(WRONGCHAR_X_X, keywords[keywords.length - 1], found());
  }

  /**
   * Consumes a comma.
   * @return {@code true} if a comma was found
   */
  private boolean comma() {
    return consume(SyntaxKind.COMMA);
  }

  // NODES ========================================================================================

  /**
   * Adds a node to the stack.
   * @param node node
   */
  private void push(final SyntaxNode node) {
    if(top == stack.length) stack = Arrays.copyOf(stack, top << 1);
    stack[top++] = node;
  }

  /**
   * Adds a leaf to the stack.
   * @param kind kind
   * @param start start offset
   * @param end end offset
   */
  private void leaf(final SyntaxKind kind, final int start, final int end) {
    push(new SyntaxNode(kind, start, end, null, SyntaxNode.NONE));
  }

  /**
   * Replaces the topmost nodes of the stack with a parent node.
   * @param kind kind
   * @param mark number of nodes to preserve
   * @param start start offset
   */
  private void node(final SyntaxKind kind, final int mark, final int start) {
    final SyntaxNode[] nodes = top == mark ? SyntaxNode.NONE :
      Arrays.copyOfRange(stack, mark, top);
    top = mark;
    // missing nodes precede the whitespace in front of the current token
    final int first = nodes.length == 0 ? lastEnd : nodes[0].start;
    push(new SyntaxNode(kind, Math.min(start, first), lastEnd, null, nodes));
  }

  /**
   * Replaces an expression and all subsequent nodes of the stack with a parent node.
   * @param kind kind
   * @param mark position of the expression
   */
  private void wrap(final SyntaxKind kind, final int mark) {
    node(kind, mark, stack[mark].start);
  }

  // ERRORS =======================================================================================

  /**
   * Raises an error at the current token.
   * @param error error
   * @param args arguments
   */
  private void error(final QueryError error, final Object... args) {
    // the cause may be a keyword that was parsed as a name: preceding or current token
    if(hint != null && (hint.offset() == token.start || hint.offset() == lexer.peek(0).start)) {
      raise(hint.error(), hint.offset(), hint.args());
    } else {
      raise(error, token.start, args);
    }
  }

  /**
   * Raises an error.
   * @param error error
   * @param offset offset
   * @param args arguments
   */
  private void raise(final QueryError error, final int offset, final Object... args) {
    // suppress follow-up errors
    if(!quiet && (errors.isEmpty() || offset > errors.getLast().offset())) {
      errors.add(new SyntaxError(error, offset, args));
    }
    if(!full) throw Stop.SIGNAL;
  }

  /**
   * Processes unexpected input until a token is found.
   * @param kind expected closing bracket, or semicolon
   */
  private void recover(final SyntaxKind kind) {
    final int m = top, s = token.start;
    final boolean old = quiet;
    quiet = true;
    while(token.kind != kind && !recovered(kind)) {
      if(!expr()) add();
    }
    quiet = old;
    if(top > m) node(SyntaxKind.ERROR, m, s);
  }

  /**
   * Checks if unexpected input ends at the current token.
   * @param kind expected closing bracket, or semicolon
   * @return result of check
   */
  private boolean recovered(final SyntaxKind kind) {
    final boolean bracket = kind != SyntaxKind.SEMICOLON, list = bracket &&
      kind != SyntaxKind.RBRACE;
    return switch(token.kind) {
      case EOF, SEMICOLON -> true;
      case RBRACE -> bracket;
      case RPAREN, RBRACKET, LBRACE -> list;
      default -> token.keyword != null && (declaring() || bracket && switch(token.keyword) {
        case THEN, ELSE, RETURN, SATISFIES, CASE, DEFAULT -> true;
        default -> false;
      });
    };
  }

  /**
   * Raises an error if no expression was found.
   * @param found result of a parsing method
   * @param error error
   * @param args arguments
   */
  private void check(final boolean found, final QueryError error, final Object... args) {
    if(!found) missing(error, args);
  }

  /**
   * Raises an error and adds a node for a missing expression or token.
   * @param error error
   * @param args arguments
   */
  private void missing(final QueryError error, final Object... args) {
    error(error, args);
    leaf(SyntaxKind.MISSING, lastEnd, lastEnd);
  }

  /**
   * Raises an error if an operand is missing.
   * @param found result of a parsing method
   * @param operator operator
   */
  private void operand(final boolean found, final Object operator) {
    check(found, EXPECTAFTER_X_X, "expression", operator);
  }

  /**
   * Raises an error for unexpected input.
   */
  private void unexpected() {
    final TokenBuilder tb = new TokenBuilder();
    int p = token.start;
    for(int c = 0; c < 15 && p < length && input[p] != '\n'; c++) {
      tb.add(Token.cp(input, p));
      p += Token.cl(input, p);
    }
    if(skipWs(p) < length) tb.add(QueryText.DOTS);
    error(QUERYEND_X, tb);
  }

  /**
   * Registers a hint for a keyword that is parsed as a name if it is followed by an operand.
   * @param error error
   * @param args arguments
   */
  private void addHint(final QueryError error, final Object... args) {
    final int start = lexer.peek(0).start, b = at(start);
    if(lexer.isStart(start) || Token.digit(b) || b == '"' || b == '\'' || b == '$' || b == '{')
      hint = new SyntaxError(error, start, args);
  }

  /**
   * Returns a “found” string for the current token.
   * @return string (can be empty)
   */
  private byte[] found() {
    // show complete operators: '=>', ':='
    final boolean operator = token.kind.compareTo(SyntaxKind.LPAREN) >= 0 &&
      token.kind.compareTo(SyntaxKind.CHARS) < 0;
    return operator ? Util.inf(FOUND, Arrays.copyOfRange(input, token.start, token.end)) :
      found(token.start);
  }

  /**
   * Returns a “found” string with the name, number or character at an offset.
   * @param offset offset
   * @return string (can be empty)
   */
  private byte[] found(final int offset) {
    if(offset >= length) return Token.EMPTY;
    int e = offset;
    if(lexer.isStart(offset) || Token.digit(input[offset])) {
      e = lexer.ncName(offset);
      while(at(e) == ':' && lexer.isStart(e + 1)) e = lexer.ncName(e + 1);
    }
    final Object string = e > offset ? Arrays.copyOfRange(input, offset, e) :
      Strings.describe(Token.cp(input, offset));
    return Util.inf(FOUND, string);
  }

  /**
   * Returns the byte at an offset.
   * @param offset offset
   * @return byte, or {@code 0} at the end of the input
   */
  private int at(final int offset) {
    return offset < length ? input[offset] : 0;
  }

  /**
   * Checks if a string is found at an offset.
   * @param offset offset
   * @param string ASCII string
   * @return result of check
   */
  private boolean at(final int offset, final String string) {
    final int sl = string.length();
    if(offset + sl > length) return false;
    for(int s = 0; s < sl; s++) {
      if(input[offset + s] != string.charAt(s)) return false;
    }
    return true;
  }

  // NAMES AND LITERALS ===========================================================================

  /**
   * Checks if the current token is a name.
   * @return result of check
   */
  private boolean name() {
    return token.kind.eqName();
  }

  /**
   * Parses the "EQName" rule.
   * @param error error that is raised if no name is found
   */
  private void eqName(final QueryError error) {
    if(!name()) {
      missing(error, found());
      return;
    }
    if(token.kind == SyntaxKind.URI_NAME) checkUri();
    add(token.kind);
  }

  /**
   * Checks the URI of the current token.
   */
  private void checkUri() {
    entities(token.start + 2, token.end);
    if(token.incomplete) raise(WRONGCHAR_X_X, token.end, "}", found(token.end));
  }

  /**
   * Parses the "NCName" rule.
   * @param error error that is raised if no name is found
   */
  private void ncName(final QueryError error) {
    if(token.kind != SyntaxKind.NAME) {
      missing(error, found());
      return;
    }
    if(token.keyword == null && lexer.ncName(token.start) != token.end) {
      error(NONCNAME_X, Arrays.copyOfRange(input, token.start, token.end));
    }
    add(token.kind);
  }

  /**
   * Parses the "StringLiteral" rule.
   */
  private void stringLiteral() {
    if(token.kind != SyntaxKind.STRING) {
      missing(NOQUOTE_X, found());
      return;
    }
    entities(token.start + 1, token.end);
    if(token.incomplete) raise(NOQUOTE_X, length, found(length));
    add();
  }

  /**
   * Checks the entities in the specified range.
   * @param start start offset
   * @param end end offset
   */
  private void entities(final int start, final int end) {
    for(int p = start; p < end; p++) {
      if(input[p] == '&') p = entity(p) - 1;
    }
  }

  /**
   * Checks an entity or character reference.
   * @param offset offset
   * @return offset after the reference
   */
  private int entity(final int offset) {
    int p = offset + 1;
    if(at(p) == '#') {
      final boolean hex = at(++p) == 'x';
      if(hex) p++;
      final int s = p;
      while(hex ? Token.dec(at(p)) != -1 : Token.digit(at(p))) p++;
      if(p > s && at(p) == ';') return p + 1;
    } else {
      for(final String name : new String[] { "lt;", "gt;", "amp;", "quot;", "apos;" }) {
        if(at(p, name)) return p + name.length();
      }
    }
    final TokenBuilder tb = new TokenBuilder();
    int c = 0;
    for(p = offset; c < 20 && p < length; c++, p += Token.cl(input, p)) {
      final int cp = Token.cp(input, p);
      tb.add(cp);
      if(cp == ';') break;
    }
    if(c == 20 || p == length) tb.add(QueryText.DOTS);
    raise(INVENTITY_X, offset, tb);
    return offset + 1;
  }

  /**
   * Checks if a token is a number.
   * @param kind kind of the token
   * @return result of check
   */
  private static boolean isNumber(final SyntaxKind kind) {
    return switch(kind) {
      case INTEGER, HEX_INTEGER, BINARY_INTEGER, DECIMAL, DOUBLE -> true;
      default -> false;
    };
  }

  /**
   * Parses the "NumericLiteral" rule.
   */
  private void numericLiteral() {
    if(token.incomplete) {
      // show the characters that are glued to the number: '1a'
      final int s = token.start, e = token.end;
      raise(NUMBER_X, e, Arrays.copyOfRange(input, s, lexer.isStart(e) || Token.digit(at(e)) ?
        lexer.ncName(e) : e));
    }
    add();
  }

  /**
   * Parses the "QNameLiteral" rule.
   */
  private void qnameLiteral() {
    final int m = top, s = token.start;
    consume();
    eqName(QNAME_X);
    node(SyntaxKind.QNAME_LITERAL, m, s);
  }

  /**
   * Parses the "Constant" rule.
   * @return {@code true} if a constant was found ({@code false}: no token was consumed)
   */
  private boolean constant() {
    final int m = top, s = token.start;
    if(token.kind == SyntaxKind.STRING) {
      stringLiteral();
    } else if(token.kind == SyntaxKind.HASH) {
      qnameLiteral();
    } else if(token.kind == SyntaxKind.MINUS && isNumber(peek())) {
      consume();
      numericLiteral();
      node(SyntaxKind.NEGATIVE_LITERAL, m, s);
    } else if(isNumber(token.kind)) {
      numericLiteral();
    } else if((token.keyword == TRUE || token.keyword == FALSE) && peek() == SyntaxKind.LPAREN) {
      add();
      consume();
      check(SyntaxKind.RPAREN);
      node(SyntaxKind.BOOLEAN_LITERAL, m, s);
    } else {
      return false;
    }
    return true;
  }

  /**
   * Parses the "VarName" rule.
   */
  private void varName() {
    check(SyntaxKind.DOLLAR);
    eqName(NOVARNAME_X);
  }

  /**
   * Parses a variable.
   * @param type parse optional type declaration
   */
  private void variable(final boolean type) {
    final int m = top, s = token.start;
    varName();
    if(type) optAsType();
    node(SyntaxKind.VARIABLE, m, s);
  }

  /**
   * Parses the "TypeDeclaration" rule.
   * @return {@code true} if a type was found
   */
  private boolean optAsType() {
    if(!consume(AS)) return false;
    sequenceType();
    return true;
  }

  /**
   * Parses an optional type declaration and creates a node for it.
   */
  private void asType() {
    final int m = top, s = token.start;
    if(optAsType()) node(SyntaxKind.AS_TYPE, m, s);
  }

  // MODULES ======================================================================================

  /**
   * Parses the "Module" rule.
   * @param library library or main module
   */
  private void module(final boolean library) {
    if(length == 0) error(QUERYEMPTY);
    versionDecl();

    final boolean decl = token.keyword == MODULE && lexer.peek(0).keyword == NAMESPACE;
    if(library) {
      final int m = top, s = token.start;
      check(MODULE);
      check(NAMESPACE);
      ncName(NONAME_X);
      check(SyntaxKind.EQUAL);
      stringLiteral();
      node(SyntaxKind.MODULE_DECL, m, s);
      check(SyntaxKind.SEMICOLON);
    } else if(decl) {
      error(MAINMOD);
    }
    prolog();
    if(!library && !expr() && errors.isEmpty()) error(EXPREMPTY);
    if(token.kind != SyntaxKind.EOF) {
      if(library) error(MODEXPR);
      else if(token.kind == SyntaxKind.SEMICOLON) error(QUERYSEMI);
      else unexpected();
      // continue with the declarations that follow
      while(token.kind != SyntaxKind.EOF) {
        recover(SyntaxKind.SEMICOLON);
        consume(SyntaxKind.SEMICOLON);
        prolog();
      }
    }
    lastEnd = length;
    node(library ? SyntaxKind.LIBRARY_MODULE : SyntaxKind.MAIN_MODULE, 0, 0);
  }

  /**
   * Parses the "VersionDecl" rule.
   */
  private void versionDecl() {
    if(token.keyword != XQUERY) return;
    final Keyword kw = lexer.peek(0).keyword;
    if(kw != VERSION && kw != ENCODING) return;
    final int m = top, s = token.start;
    consume();
    if(add(VERSION)) {
      stringLiteral();
      // allows the builder to check the version before syntax errors are reported
      version = stack[top - 1];
    }
    if(add(ENCODING)) stringLiteral();
    node(SyntaxKind.VERSION_DECL, m, s);
    check(SyntaxKind.SEMICOLON);
  }

  /**
   * Parses the "Prolog" rule.
   */
  private void prolog() {
    boolean second = false;
    while(declaring()) {
      final boolean imprt = token.keyword == IMPORT, setter = first(lexer.peek(0).keyword);
      if(second && (imprt || setter)) error(PROLOGORDER);
      final int m = top, s = token.start;
      final SyntaxKind kind;
      consume();
      if(imprt) {
        kind = consume(MODULE) ? moduleImport() : schemaImport();
      } else if(setter) {
        kind = setter();
      } else {
        second = true;
        kind = declaration();
      }
      node(kind, m, s);
      check(SyntaxKind.SEMICOLON);
    }
  }

  /**
   * Checks if a declaration starts at the current token.
   * @return result of check
   */
  private boolean declaring() {
    if(token.keyword != DECLARE && token.keyword != IMPORT) return false;
    final Lexeme next = lexer.peek(0);
    final Keyword kw = next.keyword;
    if(token.keyword == IMPORT) return kw == MODULE || kw == SCHEMA;
    if(kw == DEFAULT) {
      // element name, followed by the default branch: 'case 1 return declare default return 2'
      final Lexeme lexeme = lexer.peek(1);
      return lexeme.keyword != RETURN && lexeme.kind != SyntaxKind.DOLLAR;
    }
    return first(kw) || second(next);
  }

  /**
   * Checks if a keyword introduces a declaration of the first part of the prolog.
   * @param keyword keyword (can be {@code null})
   * @return result of check
   */
  private static boolean first(final Keyword keyword) {
    return keyword != null && switch(keyword) {
      case FIXED, DEFAULT, BOUNDARY_SPACE, BASE_URI, CONSTRUCTION, ORDERING, REVALIDATION,
        COPY_NAMESPACES, DECIMAL_FORMAT, NAMESPACE, FT_OPTION -> true;
      default -> false;
    };
  }

  /**
   * Checks if a token introduces a declaration of the second part of the prolog.
   * @param lexeme token
   * @return result of check
   */
  private static boolean second(final Lexeme lexeme) {
    return lexeme.kind == SyntaxKind.PERCENT || lexeme.keyword != null && switch(lexeme.keyword) {
      case CONTEXT, OPTION, UPDATING, VARIABLE, FUNCTION, TYPE, RECORD -> true;
      default -> false;
    };
  }

  /**
   * Parses a declaration of the first part of the prolog, without the leading keyword.
   * @return kind of the declaration
   */
  private SyntaxKind setter() {
    final Keyword kw = token.keyword;
    if(kw == FIXED) add();
    else consume();
    switch(kw) {
      case FIXED, DEFAULT -> {
        if(kw == FIXED) check(DEFAULT);
        if(token.keyword == ELEMENT || token.keyword == FUNCTION) {
          add();
          check(NAMESPACE);
          stringLiteral();
          return SyntaxKind.DEFAULT_NAMESPACE_DECL;
        }
        if(kw == DEFAULT) {
          if(consume(COLLATION)) {
            stringLiteral();
            return SyntaxKind.COLLATION_DECL;
          }
          if(consume(ORDER)) {
            check(EMPTY);
            require(GREATEST, LEAST);
            return SyntaxKind.EMPTY_ORDER_DECL;
          }
          if(consume(DECIMAL_FORMAT)) return decimalFormatDecl();
        }
        error(DECLINCOMPLETE);
        return SyntaxKind.ERROR;
      }
      case BOUNDARY_SPACE -> {
        require(PRESERVE, STRIP);
        return SyntaxKind.BOUNDARY_SPACE_DECL;
      }
      case BASE_URI -> {
        stringLiteral();
        return SyntaxKind.BASE_URI_DECL;
      }
      case CONSTRUCTION -> {
        require(STRIP, PRESERVE);
        return SyntaxKind.CONSTRUCTION_DECL;
      }
      case ORDERING -> {
        require(ORDERED, UNORDERED);
        return SyntaxKind.ORDERING_DECL;
      }
      case REVALIDATION -> {
        require(STRICT, LAX, SKIP);
        return SyntaxKind.REVALIDATION_DECL;
      }
      case COPY_NAMESPACES -> {
        require(PRESERVE, NO_PRESERVE);
        check(SyntaxKind.COMMA);
        require(INHERIT, NO_INHERIT);
        return SyntaxKind.COPY_NAMESPACES_DECL;
      }
      case DECIMAL_FORMAT -> {
        eqName(QNAME_X);
        return decimalFormatDecl();
      }
      case FT_OPTION -> {
        if(token.keyword != USING) error(WRONGCHAR_X_X, USING, found());
        while(token.keyword == USING) ftMatchOption();
        return SyntaxKind.FT_OPTION_DECL;
      }
      default -> {
        ncName(NONAME_X);
        check(SyntaxKind.EQUAL);
        stringLiteral();
        return SyntaxKind.NAMESPACE_DECL;
      }
    }
  }

  /**
   * Parses the properties of a decimal format.
   * @return kind of the declaration
   */
  private SyntaxKind decimalFormatDecl() {
    while(token.kind == SyntaxKind.NAME) {
      final int m = top, s = token.start;
      ncName(NONAME_X);
      check(SyntaxKind.EQUAL);
      stringLiteral();
      node(SyntaxKind.DECIMAL_FORMAT_PROPERTY, m, s);
    }
    return SyntaxKind.DECIMAL_FORMAT_DECL;
  }

  /**
   * Parses the "SchemaImport" rule without the leading keyword.
   * @return kind of the declaration
   */
  private SyntaxKind schemaImport() {
    check(SCHEMA);
    if(consume(NAMESPACE)) {
      ncName(NONAME_X);
      check(SyntaxKind.EQUAL);
    } else if(token.keyword == FIXED || token.keyword == DEFAULT) {
      consume(FIXED);
      check(DEFAULT);
      check(ELEMENT);
      check(NAMESPACE);
    }
    stringLiteral();
    locations();
    return SyntaxKind.SCHEMA_IMPORT;
  }

  /**
   * Parses the "ModuleImport" rule without the leading keywords.
   * @return kind of the declaration
   */
  private SyntaxKind moduleImport() {
    if(consume(NAMESPACE)) {
      ncName(NONAME_X);
      check(SyntaxKind.EQUAL);
    }
    stringLiteral();
    locations();
    return SyntaxKind.MODULE_IMPORT;
  }

  /**
   * Parses optional locations.
   */
  private void locations() {
    if(!consume(AT)) return;
    do stringLiteral(); while(comma());
  }

  /**
   * Parses a declaration of the second part of the prolog, without the leading keyword.
   * @return kind of the declaration
   */
  private SyntaxKind declaration() {
    if(consume(CONTEXT)) return contextValueDecl();
    if(consume(OPTION)) {
      eqName(QNAME_X);
      stringLiteral();
      return SyntaxKind.OPTION_DECL;
    }
    while(token.kind == SyntaxKind.PERCENT || token.keyword == UPDATING) {
      if(!add(UPDATING)) annotation();
    }
    if(consume(VARIABLE)) return varDecl();
    if(consume(FUNCTION)) return functionDecl();
    if(consume(TYPE)) {
      eqName(TYPENAME_X);
      check(AS);
      itemType();
      return SyntaxKind.TYPE_DECL;
    }
    if(consume(RECORD)) return recordDecl();
    error(VARFUNC);
    return SyntaxKind.ERROR;
  }

  /**
   * Parses the "Annotation" rule.
   */
  private void annotation() {
    final int m = top, s = token.start;
    consume();
    eqName(QNAME_X);
    if(consume(SyntaxKind.LPAREN) && !consume(SyntaxKind.RPAREN)) {
      do {
        if(!constant()) missing(ANNVALUE_X, found());
      } while(comma());
      check(SyntaxKind.RPAREN);
    }
    node(SyntaxKind.ANNOTATION, m, s);
  }

  /**
   * Parses the "ContextValueDecl" rule without the leading keywords.
   * @return kind of the declaration
   */
  private SyntaxKind contextValueDecl() {
    final boolean item = token.keyword == ITEM;
    require(ITEM, VALUE);
    final int m = top, s = token.start;
    if(consume(AS)) {
      if(item) itemType();
      else sequenceType();
      node(SyntaxKind.AS_TYPE, m, s);
    }
    value();
    return SyntaxKind.CONTEXT_VALUE_DECL;
  }

  /**
   * Parses the "VarDecl" rule without the leading keywords.
   * @return kind of the declaration
   */
  private SyntaxKind varDecl() {
    variable(true);
    value();
    return SyntaxKind.VAR_DECL;
  }

  /**
   * Parses the value of a variable or context value declaration.
   */
  private void value() {
    final boolean external = external();
    if(consume(SyntaxKind.ASSIGN)) check(single(), NOEXPR);
    else if(!external) error(WRONGCHAR_X_X, ":=", found());
  }

  /**
   * Parses the keyword of an external declaration.
   * @return {@code true} if the keyword was found
   */
  private boolean external() {
    final int m = top, s = token.start;
    if(!consume(EXTERNAL)) return false;
    node(SyntaxKind.EXTERNAL, m, s);
    return true;
  }

  /**
   * Parses the "FunctionDecl" rule without the leading keywords.
   * @return kind of the declaration
   */
  private SyntaxKind functionDecl() {
    if(token.keyword != null && token.keyword.reserved) error(RESERVED_X, token.keyword);
    eqName(FUNCNAME_X);
    paramList(true);
    if(!external()) enclosed(false);
    return SyntaxKind.FUNCTION_DECL;
  }

  /**
   * Parses the "ParamList" and "ParamListWithDefaults" rules and an optional result type.
   * @param dflt allow default values
   */
  private void paramList(final boolean dflt) {
    final int m = top, s = token.start;
    final boolean open = check(SyntaxKind.LPAREN);
    if(token.kind == SyntaxKind.DOLLAR) {
      do {
        final int pm = top, ps = token.start;
        variable(true);
        if(dflt && consume(SyntaxKind.ASSIGN)) check(single(), NOEXPR);
        node(SyntaxKind.PARAMETER, pm, ps);
      } while(comma());
    }
    if(open) check(SyntaxKind.RPAREN);
    node(SyntaxKind.PARAMETERS, m, s);
    optAsType();
  }

  /**
   * Parses the "LabeledRecordTypeDecl" rule without the leading keywords.
   * @return kind of the declaration
   */
  private SyntaxKind recordDecl() {
    eqName(TYPENAME_X);
    int m = top, s = token.start;
    if(consume(EXTENDS)) {
      eqName(TYPENAME_X);
      node(SyntaxKind.RECORD_EXTENDS, m, s);
    }
    if(check(SyntaxKind.LPAREN) && !consume(SyntaxKind.RPAREN)) {
      do {
        m = top;
        s = token.start;
        final boolean fixed = consume(SyntaxKind.PERCENT);
        if(fixed) require(FIXED);
        ncName(NONCNAME_X);
        asType();
        if(consume(SyntaxKind.ASSIGN)) check(single(), NOEXPR);
        else if(fixed) error(WRONGCHAR_X_X, ":=", found());
        node(SyntaxKind.RECORD_FIELD, m, s);
      } while(comma());
      check(SyntaxKind.RPAREN);
    }
    m = top;
    s = token.start;
    if(consume(WHERE)) {
      check(single(), NOEXPR);
      node(SyntaxKind.RECORD_WHERE, m, s);
    }
    return SyntaxKind.RECORD_DECL;
  }

  // EXPRESSIONS ==================================================================================

  /**
   * Parses the "Expr" rule.
   * @return {@code true} if an expression was found
   */
  private boolean expr() {
    final int m = top;
    if(!single()) {
      if(token.kind == SyntaxKind.EOF) error(NOEXPR);
      return false;
    }
    if(token.kind == SyntaxKind.COMMA) {
      while(comma()) operand(single(), ",");
      wrap(SyntaxKind.SEQUENCE, m);
    }
    return true;
  }

  /**
   * Parses the "EnclosedExpr" rule.
   * @param raw do not scan the token after the closing brace
   * @return {@code true} if an expression was found
   */
  private boolean enclosed(final boolean raw) {
    final int m = top, s = token.start;
    if(!check(SyntaxKind.LBRACE)) {
      // the next closing brace may belong to an enclosing expression
      node(SyntaxKind.ENCLOSED, m, s);
      return false;
    }
    final boolean found = token.kind != SyntaxKind.RBRACE && expr();
    if(token.kind != SyntaxKind.RBRACE) {
      error(WRONGCHAR_X_X, "}", found());
      // the characters that enclose the expression may follow
      if(!raw || token.kind != SyntaxKind.STRING && !at(token.start, "</")) {
        recover(SyntaxKind.RBRACE);
      }
    }
    if(token.kind == SyntaxKind.RBRACE) {
      if(!raw) {
        consume();
      } else {
        if(full) leaf(token.kind, token.start, token.end);
        lastEnd = token.end;
      }
    }
    node(SyntaxKind.ENCLOSED, m, s);
    return found;
  }

  /**
   * Parses the "ParenthesizedExpr" rule.
   */
  private void parenthesized() {
    final int m = top, s = token.start;
    check(SyntaxKind.LPAREN);
    if(token.kind != SyntaxKind.RPAREN) expr();
    check(SyntaxKind.RPAREN);
    node(SyntaxKind.PARENTHESIZED, m, s);
  }

  /**
   * Parses the "ExprSingle" rule for an operand that is followed by a delimiter.
   * @return {@code true} if an expression was found
   */
  private boolean single() {
    return single(false);
  }

  /**
   * Parses the "ExprSingle" rule.
   * @param outer an 'else' after the expression belongs to an outer conditional
   * @return {@code true} if an expression was found
   */
  private boolean single(final boolean outer) {
    // a declaration follows an incomplete expression
    if(declaring()) return false;
    final boolean old = outerElse;
    outerElse = outer;
    final boolean found = token.keyword != null && keywordExpr() || operators(Precedence.OR);
    outerElse = old;
    return found;
  }

  /**
   * Checks if a keyword is followed by a token, and registers a hint otherwise.
   * @param kind expected kind
   * @return result of check
   */
  private boolean follows(final SyntaxKind kind) {
    if(peek() == kind) return true;
    addHint(EXPECTAFTER_X_X, "'" + kind.string + "'", token.keyword);
    return false;
  }

  /**
   * Parses expressions that are introduced by a keyword.
   * @return {@code true} if an expression was found
   */
  private boolean keywordExpr() {
    final Keyword kw = token.keyword;
    switch(kw) {
      case FOR, LET -> {
        return flwor();
      }
      case SOME, EVERY -> {
        if(follows(SyntaxKind.DOLLAR)) {
          quantified();
          return true;
        }
      }
      case SWITCH -> {
        if(follows(SyntaxKind.LPAREN)) {
          switchh();
          return true;
        }
      }
      case TYPESWITCH -> {
        if(follows(SyntaxKind.LPAREN)) {
          typeswitch();
          return true;
        }
      }
      case IF -> {
        if(follows(SyntaxKind.LPAREN)) {
          iff();
          return true;
        }
      }
      case TRY -> {
        if(follows(SyntaxKind.LBRACE)) {
          tryCatch();
          return true;
        }
      }
      case INSERT, DELETE, RENAME, REPLACE -> {
        final Keyword next = lexer.peek(0).keyword;
        if(next == NODE || next == NODES || kw == REPLACE && next == VALUE) {
          update(kw);
          return true;
        }
        addHint(EXPECTAFTER_X_X, kw == REPLACE ? "'node' or 'value of'" : "'node'", kw);
      }
      case COPY -> {
        if(follows(SyntaxKind.DOLLAR)) {
          copyModify();
          return true;
        }
      }
      case INVOKE, UPDATING -> {
        return updatingCall();
      }
      case RETURN, WHERE, ORDER, GROUP, SATISFIES, THEN, ELSE, CASE, DEFAULT ->
        addHint(QUERYEND_X, kw);
      case DECLARE -> addHint(DECLINCOMPLETE);
      case IMPORT -> addHint(EXPECTAFTER_X_X, "'module' or 'schema'", kw);
      default -> { }
    }
    return false;
  }

  /**
   * Checks if a keyword introduces a clause of a FLWOR expression.
   * @param keyword {@code for} or {@code let}
   * @param next next keyword (can be {@code null})
   * @return result of check
   */
  private static boolean startsClause(final Keyword keyword, final Keyword next) {
    return next != null && switch(next) {
      case MEMBER, KEY, VALUE, SLIDING, TUMBLING -> keyword == FOR;
      case SCORE -> keyword == LET;
      default -> false;
    };
  }

  // FLWOR ========================================================================================

  /**
   * Parses the "FLWORExpr" rule.
   * @return {@code true} if an expression was found
   */
  private boolean flwor() {
    final int m = top, s = token.start;
    if(!clause()) return false;
    while(clause());
    if(token.keyword == RETURN) consume();
    else error(FLWORRETURN);
    operand(single(outerElse), RETURN);
    node(SyntaxKind.FLWOR, m, s);
    return true;
  }

  /**
   * Parses a clause of a FLWOR expression.
   * @return {@code true} if a clause was found
   */
  private boolean clause() {
    final Keyword kw = token.keyword;
    if(kw == null) return false;
    final int m = top, s = token.start;
    switch(kw) {
      case FOR, LET -> {
        if(!startsClause(kw, lexer.peek(0).keyword) && !follows(SyntaxKind.DOLLAR)) return false;
        consume();
        if(kw == LET) {
          do letBinding(); while(comma());
          node(SyntaxKind.LET_CLAUSE, m, s);
        } else if(token.keyword == SLIDING || token.keyword == TUMBLING) {
          windowClause();
          node(SyntaxKind.WINDOW_CLAUSE, m, s);
        } else {
          do forBinding(); while(comma());
          node(SyntaxKind.FOR_CLAUSE, m, s);
        }
      }
      case WHERE, WHILE, TRACE -> {
        consume();
        operand(single(), kw);
        node(kw == WHERE ? SyntaxKind.WHERE_CLAUSE : kw == WHILE ? SyntaxKind.WHILE_CLAUSE :
          SyntaxKind.TRACE_CLAUSE, m, s);
      }
      case GROUP -> {
        consume();
        check(BY);
        do groupSpec(); while(comma());
        node(SyntaxKind.GROUP_CLAUSE, m, s);
      }
      case STABLE, ORDER -> {
        if(consume(STABLE)) check(ORDER);
        else consume();
        check(BY);
        do orderSpec(); while(comma());
        node(SyntaxKind.ORDER_CLAUSE, m, s);
      }
      case COUNT -> {
        if(!follows(SyntaxKind.DOLLAR)) return false;
        consume();
        variable(false);
        node(SyntaxKind.COUNT_CLAUSE, m, s);
      }
      default -> {
        return false;
      }
    }
    return true;
  }

  /**
   * Parses the "ForBinding" rule.
   */
  private void forBinding() {
    final int m = top, s = token.start;
    if(add(MEMBER)) {
      variable(true);
    } else if(token.keyword == KEY || token.keyword == VALUE) {
      if(add(KEY)) variable(true);
      if(add(VALUE)) variable(true);
    } else {
      variable(true);
      if(add(ALLOWING)) check(EMPTY);
    }
    if(add(AT)) variable(false);
    if(add(SCORE)) variable(false);
    check(IN);
    check(single(), NOEXPR);
    node(SyntaxKind.FOR_BINDING, m, s);
  }

  /**
   * Parses the "LetBinding" rule.
   */
  private void letBinding() {
    final int m = top, s = token.start;
    SyntaxKind kind = SyntaxKind.LET_BINDING;
    if(add(SCORE)) {
      variable(false);
    } else {
      final SyntaxKind next = token.kind == SyntaxKind.DOLLAR ? peek() : null;
      if(next == SyntaxKind.LPAREN || next == SyntaxKind.LBRACKET || next == SyntaxKind.LBRACE) {
        kind = SyntaxKind.LET_STRUCT;
        consume();
        add();
        do variable(true); while(comma());
        if(next == SyntaxKind.LPAREN) check(SyntaxKind.RPAREN);
        else if(next == SyntaxKind.LBRACKET) check(SyntaxKind.RBRACKET);
        else check(SyntaxKind.RBRACE);
        asType();
      } else {
        variable(true);
      }
    }
    check(SyntaxKind.ASSIGN);
    check(single(), NOEXPR);
    node(kind, m, s);
  }

  /**
   * Parses the "WindowClause" rule without the leading keyword.
   */
  private void windowClause() {
    final boolean sliding = token.keyword == SLIDING;
    add();
    check(WINDOW);
    variable(true);
    check(IN);
    check(single(), NOEXPR);
    int m = top, s = token.start;
    if(consume(START)) {
      windowCond();
      node(SyntaxKind.WINDOW_START, m, s);
    }
    m = top;
    s = token.start;
    final boolean only = add(ONLY);
    if(only || sliding || token.keyword == END) {
      check(END);
      windowCond();
      node(SyntaxKind.WINDOW_END, m, s);
    }
  }

  /**
   * Parses the variables and the condition of a window.
   */
  private void windowCond() {
    if(token.kind == SyntaxKind.DOLLAR) variable(false);
    if(add(AT)) variable(false);
    if(add(PREVIOUS)) variable(false);
    if(add(NEXT)) variable(false);
    if(consume(WHEN)) check(single(), NOEXPR);
  }

  /**
   * Parses the "GroupingSpec" rule.
   */
  private void groupSpec() {
    final int m = top, s = token.start;
    varName();
    // without assignment, the name refers to an existing variable
    final boolean binding = optAsType() || token.kind == SyntaxKind.ASSIGN;
    node(binding ? SyntaxKind.VARIABLE : SyntaxKind.VAR_REF, m, s);
    if(binding) {
      check(SyntaxKind.ASSIGN);
      check(single(), NOEXPR);
    }
    collation();
    node(SyntaxKind.GROUP_SPEC, m, s);
  }

  /**
   * Parses the "OrderSpec" rule.
   */
  private void orderSpec() {
    final int m = top, s = token.start;
    operand(single(), "order by");
    add(ASCENDING, DESCENDING);
    if(consume(EMPTY)) require(GREATEST, LEAST);
    collation();
    node(SyntaxKind.ORDER_SPEC, m, s);
  }

  /**
   * Parses an optional collation.
   */
  private void collation() {
    final int m = top, s = token.start;
    if(consume(COLLATION)) {
      stringLiteral();
      node(SyntaxKind.COLLATION, m, s);
    }
  }

  // CONTROL FLOW =================================================================================

  /**
   * Parses the "QuantifiedExpr" rule.
   */
  private void quantified() {
    final int m = top, s = token.start;
    add();
    do {
      final int bm = top, bs = token.start;
      variable(true);
      check(IN);
      check(single(), NOSOME);
      node(SyntaxKind.FOR_BINDING, bm, bs);
    } while(comma());
    check(SATISFIES);
    check(single(outerElse), NOSOME);
    node(SyntaxKind.QUANTIFIED, m, s);
  }

  /**
   * Parses the "SwitchExpr" rule.
   */
  private void switchh() {
    final int m = top, s = token.start;
    consume();
    parenthesized();
    final boolean brace = consume(SyntaxKind.LBRACE);
    if(token.keyword != CASE) error(WRONGCHAR_X_X, CASE, found());
    while(token.keyword == CASE) {
      final int cm = top, cs = token.start;
      while(consume(CASE)) check(expr(), NOSWITCH);
      check(RETURN);
      check(single(), NOSWITCH);
      node(SyntaxKind.SWITCH_CASE, cm, cs);
    }
    if(!brace || token.kind != SyntaxKind.RBRACE) {
      final int dm = top, ds = token.start;
      check(DEFAULT);
      check(RETURN);
      check(single(!brace && outerElse), NOSWITCH);
      node(SyntaxKind.SWITCH_DEFAULT, dm, ds);
    }
    if(brace) check(SyntaxKind.RBRACE);
    node(SyntaxKind.SWITCH, m, s);
  }

  /**
   * Parses the "TypeswitchExpr" rule.
   */
  private void typeswitch() {
    final int m = top, s = token.start;
    consume();
    check(SyntaxKind.LPAREN);
    check(expr(), NOTYPESWITCH);
    check(SyntaxKind.RPAREN);
    final boolean brace = consume(SyntaxKind.LBRACE), cases = token.keyword == CASE;
    while(token.keyword == CASE) {
      final int cm = top, cs = token.start;
      consume();
      if(token.kind == SyntaxKind.DOLLAR) {
        variable(false);
        check(AS);
      }
      do sequenceType(); while(consume(SyntaxKind.PIPE));
      check(RETURN);
      check(single(), NOTYPESWITCH);
      node(SyntaxKind.TYPESWITCH_CASE, cm, cs);
    }
    if(!brace || token.kind != SyntaxKind.RBRACE) {
      final int dm = top, ds = token.start;
      check(DEFAULT);
      if(token.kind == SyntaxKind.DOLLAR) variable(false);
      check(RETURN);
      check(single(!brace && outerElse), NOTYPESWITCH);
      node(SyntaxKind.TYPESWITCH_DEFAULT, dm, ds);
    }
    if(brace) check(SyntaxKind.RBRACE);
    if(!cases) error(NOTYPESWITCH);
    node(SyntaxKind.TYPESWITCH, m, s);
  }

  /**
   * Parses the "IfExpr" rule.
   */
  private void iff() {
    final int m = top, s = token.start;
    int bm = top, bs = token.start;
    boolean then = true;
    consume();
    while(true) {
      check(SyntaxKind.LPAREN);
      check(expr(), NOIF);
      check(SyntaxKind.RPAREN);
      // braces must be used if the previous branch had braces
      final boolean braced = !then;
      then = !braced && consume(THEN);
      if(then) {
        check(single(true), NOIF);
      } else if(braced || token.kind == SyntaxKind.LBRACE) {
        enclosed(false);
      } else {
        error(NOTHEN_X, found());
      }
      node(SyntaxKind.IF_BRANCH, bm, bs);
      // if(1) then if(2) { 3 } else 4: braced conditionals have no 'else' in the specification
      if(!then && outerElse || !consume(ELSE)) break;

      bm = top;
      bs = token.start;
      if(token.keyword == IF && (!then || peek() == SyntaxKind.LPAREN)) {
        consume();
      } else {
        if(then) check(single(outerElse), NOIF);
        else enclosed(false);
        break;
      }
    }
    node(SyntaxKind.IF, m, s);
  }

  /**
   * Parses the "TryCatchExpr" rule.
   */
  private void tryCatch() {
    final int m = top, s = token.start;
    consume();
    enclosed(false);
    boolean found = false;
    while(token.keyword == CATCH) {
      final int cm = top, cs = token.start;
      consume();
      if(!nameTestUnion()) error(EXPECTAFTER_X_X, "error name or '*'", CATCH);
      enclosed(false);
      node(SyntaxKind.CATCH, cm, cs);
      found = true;
    }
    if(token.keyword == FINALLY) {
      final int fm = top, fs = token.start;
      consume();
      enclosed(false);
      node(SyntaxKind.FINALLY, fm, fs);
      found = true;
    }
    if(!found) error(NOCATCH);
    node(SyntaxKind.TRY, m, s);
  }

  // OPERATORS ====================================================================================

  /**
   * Parses binary operators with precedence climbing.
   * @param min minimum precedence
   * @return {@code true} if an expression was found
   */
  private boolean operators(final int min) {
    final int m = top;
    if(!arrow()) {
      if(token.kind == SyntaxKind.BANG) error(UNKNOWNOP_X_X, "!", "'not(...)'");
      return false;
    }
    int max = Precedence.PIPELINE;
    while(true) {
      final int prec = precedence();
      if(prec < min || prec > max) {
        if(token.kind == SyntaxKind.PERCENT) error(UNKNOWNOP_X_X, "%", "'mod'");
        else if(token.kind == SyntaxKind.INVALID && at(token.start, "&&"))
          error(UNKNOWNOP_X_X, "&&", "'and'");
        return true;
      }
      max = operator(prec, m);
    }
  }

  /**
   * Returns the precedence of the current token as binary operator.
   * @return precedence, or {@code 0} if the token is no operator
   */
  private int precedence() {
    final SyntaxKind kind = token.kind;
    if(kind != SyntaxKind.NAME) return kind.precedence;
    final Keyword kw = token.keyword;
    return kw == null || kw == CONTAINS && lexer.peek(0).keyword != TEXT ? 0 : kw.precedence;
  }

  /**
   * Parses all operators with the same precedence.
   * @param prec precedence
   * @param mark position of the first operand
   * @return maximum precedence of subsequent operators
   */
  private int operator(final int prec, final int mark) {
    switch(prec) {
      case Precedence.OR -> chain(prec, mark, SyntaxKind.OR, false);
      case Precedence.AND -> chain(prec, mark, SyntaxKind.AND, false);
      case Precedence.OTHERWISE -> chain(prec, mark, SyntaxKind.OTHERWISE, false);
      case Precedence.CONCAT -> chain(prec, mark, SyntaxKind.CONCAT, false);
      case Precedence.PIPELINE -> chain(prec, mark, SyntaxKind.PIPELINE, false);
      case Precedence.UNION -> chain(prec, mark, SyntaxKind.UNION, false);
      case Precedence.ADD -> chain(prec, mark, SyntaxKind.ADDITIVE, true);
      case Precedence.MULTIPLY -> chain(prec, mark, SyntaxKind.MULTIPLICATIVE, true);
      case Precedence.INTERSECT -> chain(prec, mark, SyntaxKind.INTERSECT_EXCEPT, true);
      case Precedence.COMPARISON -> comparison(mark);
      case Precedence.CONTAINS -> ftContains(mark);
      case Precedence.RANGE -> {
        consume();
        operand(operators(prec + 1), TO);
        wrap(SyntaxKind.RANGE, mark);
      }
      case Precedence.BUT_WITH -> {
        while(consume(BUT)) {
          check(WITH);
          operand(operators(prec + 1), WITH);
        }
        wrap(SyntaxKind.BUT_WITH, mark);
      }
      case Precedence.UPDATE -> {
        while(true) {
          if(consume(TRANSFORM)) check(WITH);
          else if(!consume(UPDATE)) break;
          enclosed(false);
        }
        wrap(SyntaxKind.TRANSFORM_WITH, mark);
      }
      case Precedence.INSTANCE -> {
        consume();
        check(OF);
        sequenceType();
        wrap(SyntaxKind.INSTANCE, mark);
      }
      case Precedence.CAST, Precedence.CASTABLE -> {
        consume();
        check(AS);
        castTarget();
        wrap(prec == Precedence.CAST ? SyntaxKind.CAST : SyntaxKind.CASTABLE, mark);
      }
      default -> {
        consume();
        check(AS);
        sequenceType();
        wrap(prec == Precedence.TREAT ? SyntaxKind.TREAT : SyntaxKind.COERCE, mark);
      }
    }
    return prec - 1;
  }

  /**
   * Parses a chain of operators with the same precedence.
   * @param prec precedence
   * @param mark position of the first operand
   * @param kind kind of the resulting node
   * @param operators add operators to the tree
   */
  private void chain(final int prec, final int mark, final SyntaxKind kind,
      final boolean operators) {
    do {
      final int s = token.start, e = token.end;
      if(operators) add();
      else consume();
      if(!operators(prec + 1)) operand(false, Arrays.copyOfRange(input, s, e));
    } while(precedence() == prec);
    wrap(kind, mark);
  }

  /**
   * Parses the "ComparisonExpr" rule.
   * @param mark position of the first operand
   */
  private void comparison(final int mark) {
    final int s = token.start, e = token.end;
    // longest token rule asks for <?
    if(token.kind == SyntaxKind.LESS && at(e) == '?') raise(CMPEXPR, e);
    if(token.kind == SyntaxKind.EQUAL && at(e) == '=') {
      raise(UNKNOWNOP_X_X, s, "==", "'=' or 'eq'");
    } else if(token.kind == SyntaxKind.LESS && at(e) == '>') {
      raise(UNKNOWNOP_X_X, s, "<>", "'!=' or 'ne'");
    }
    add();
    if(!operators(Precedence.COMPARISON + 1)) operand(false, Arrays.copyOfRange(input, s, e));
    wrap(SyntaxKind.COMPARISON, mark);
  }

  /**
   * Parses the "ArrowExpr" rule.
   * @return {@code true} if an expression was found
   */
  private boolean arrow() {
    final int m = top;
    if(!unary()) return false;
    boolean found = false;
    while(token.kind == SyntaxKind.FAT_ARROW || token.kind == SyntaxKind.MAPPING_ARROW) {
      final boolean mapping = token.kind == SyntaxKind.MAPPING_ARROW;
      consume();
      final int am = top, s = token.start;
      final boolean named = arrowTarget();
      argumentList(named);
      node(mapping ? SyntaxKind.MAPPING : SyntaxKind.ARROW, am, s);
      found = true;
    }
    if(found) wrap(SyntaxKind.ARROWS, m);
    return true;
  }

  /**
   * Parses the target of an arrow expression.
   * @return {@code true} if the target is a function name
   */
  private boolean arrowTarget() {
    switch(token.kind) {
      case DOLLAR -> varRef();
      case LPAREN -> parenthesized();
      case LBRACE, LBRACKET, PERCENT -> primary();
      default -> {
        final Keyword kw = token.keyword;
        final boolean function = kw == MAP || kw == ARRAY || kw == FUNCTION || kw == FN ||
          name() && peek() == SyntaxKind.HASH && lexer.peek(1).kind == SyntaxKind.INTEGER;
        if(function && primary()) return false;
        if(kw != null && kw.reserved) error(RESERVED_X, kw);
        eqName(ARROWSPEC_X);
        return true;
      }
    }
    return false;
  }

  /**
   * Parses the "UnaryExpr" rule.
   * @return {@code true} if an expression was found
   */
  private boolean unary() {
    if(token.kind != SyntaxKind.MINUS && token.kind != SyntaxKind.PLUS) return valueExpr();
    final int m = top, s = token.start;
    do add(); while(token.kind == SyntaxKind.MINUS || token.kind == SyntaxKind.PLUS);
    check(valueExpr(), EVALUNARY);
    node(SyntaxKind.UNARY, m, s);
    return true;
  }

  /**
   * Parses the "ValueExpr" rule.
   * @return {@code true} if an expression was found
   */
  private boolean valueExpr() {
    if(token.keyword == VALIDATE && validate()) return true;
    final int m = top, s = token.start;
    if(pragma()) {
      if(check(SyntaxKind.LBRACE)) {
        if(!expr()) error(NOPRAGMA);
        check(SyntaxKind.RBRACE);
      }
      node(SyntaxKind.EXTENSION, m, s);
      return true;
    }
    // simple map expressions
    if(!path()) return false;
    if(token.kind == SyntaxKind.BANG) {
      while(consume(SyntaxKind.BANG)) operand(path(), "!");
      wrap(SyntaxKind.SIMPLE_MAP, m);
    }
    return true;
  }

  /**
   * Parses the "ValidateExpr" rule.
   * @return {@code true} if an expression was found
   */
  private boolean validate() {
    final Lexeme next = lexer.peek(0);
    final int mode = next.keyword == LAX || next.keyword == STRICT ? 1 :
      next.keyword == TYPE && lexer.peek(1).kind != SyntaxKind.LBRACE ? 2 : 0;
    if(lexer.peek(mode).kind != SyntaxKind.LBRACE) return false;
    final int m = top, s = token.start;
    consume();
    for(int i = 0; i < mode; i++) add();
    consume();
    check(expr(), NOEXPR);
    check(SyntaxKind.RBRACE);
    node(SyntaxKind.VALIDATE, m, s);
    return true;
  }

  /**
   * Parses pragmas.
   * @return {@code true} if a pragma was found
   */
  private boolean pragma() {
    boolean found = false;
    while(token.kind == SyntaxKind.LPAREN && at(token.end) == '#') {
      int p = token.end + 1;
      // no whitespace: parenthesized QName literal, unless it follows a pragma
      if(!found && p < length && !ws(p)) break;
      final int m = top, s = token.start;
      seek(p);
      if(name() && token.start == skipWs(p)) {
        // the content is no XQuery code: do not request the next token
        if(token.kind == SyntaxKind.URI_NAME) checkUri();
        leaf(token.kind, token.start, token.end);
        lastEnd = token.end;
      } else {
        missing(QNAME_X, found(skipWs(p)));
      }
      p = lastEnd;
      if(at(p) != '#' && !ws(p)) raise(PRAGMAINV, p);
      p = skipWs(p);
      final int start = p;
      p = find("#)", p);
      if(p == length) raise(PRAGMAINV, p);
      int end = p;
      while(end > start && ws(end - 1)) end--;
      leaf(SyntaxKind.PRAGMA_CONTENT, start, end);
      seek(Math.min(length, p + 2));
      node(SyntaxKind.PRAGMA, m, s);
      found = true;
    }
    return found;
  }

  // PATHS ========================================================================================

  /**
   * Parses the "PathExpr" rule.
   * @return {@code true} if an expression was found
   */
  private boolean path() {
    final int m = top, s = token.start;
    if(token.kind == SyntaxKind.SLASH || token.kind == SyntaxKind.SLASHES) {
      final boolean slashes = token.kind == SyntaxKind.SLASHES;
      add();
      if(!step()) {
        if(slashes) missing(STEPMISS_X, found());
        node(SyntaxKind.PATH, m, s);
        return true;
      }
    } else {
      if(!step()) return false;
      if(token.kind != SyntaxKind.SLASH && token.kind != SyntaxKind.SLASHES) return true;
    }
    while(true) {
      if(token.kind == SyntaxKind.SLASHES) add();
      else if(!consume(SyntaxKind.SLASH)) break;
      if(!step()) missing(STEPMISS_X, found());
    }
    node(SyntaxKind.PATH, m, s);
    return true;
  }

  /**
   * Parses the "StepExpr" rule.
   * @return {@code true} if a step was found
   */
  private boolean step() {
    final int m = top;
    if(!primary()) return axisStep();

    // postfix expressions
    boolean found = false;
    while(true) {
      final int s = token.start;
      if(token.kind == SyntaxKind.LBRACKET) {
        predicate();
      } else if(token.kind == SyntaxKind.LPAREN) {
        final int am = top;
        argumentList(false);
        node(SyntaxKind.ARGUMENTS, am, s);
      } else if(token.kind == SyntaxKind.METHOD_ARROW) {
        final int am = top;
        consume();
        ncName(NONCNAME_X);
        argumentList(false);
        node(SyntaxKind.METHOD_CALL, am, s);
      } else if(token.kind != SyntaxKind.QUESTION || !lookup()) {
        break;
      }
      found = true;
    }
    if(found) wrap(SyntaxKind.POSTFIX, m);
    return true;
  }

  /**
   * Parses the "Predicate" rule.
   */
  private void predicate() {
    final int m = top, s = token.start;
    consume();
    check(expr(), INCOMPLETE);
    check(SyntaxKind.RBRACKET);
    node(SyntaxKind.PREDICATE, m, s);
  }

  /**
   * Parses the "AxisStep" rule.
   * @return {@code true} if a step was found
   */
  private boolean axisStep() {
    final int m = top, s = token.start;
    boolean wrap = true;
    if(token.kind == SyntaxKind.AT) {
      add();
      check(nodeTest(), NOATTNAME);
    } else if(token.kind == SyntaxKind.DOTDOT) {
      add();
    } else if(token.keyword != null && token.keyword.axis && peek() == SyntaxKind.COLONS) {
      final Keyword axis = token.keyword;
      add();
      consume();
      if(!nodeTest()) missing(AXISMISS_X, axis);
    } else {
      if(!simpleNodeTest()) return false;
      wrap = false;
    }
    while(token.kind == SyntaxKind.LBRACKET) {
      predicate();
      wrap = true;
    }
    if(wrap) node(SyntaxKind.STEP, m, s);
    return true;
  }

  /**
   * Parses the "NodeTest" rule.
   * @return {@code true} if a test was found
   */
  private boolean nodeTest() {
    final int m = top, s = token.start;
    if(token.kind == SyntaxKind.LBRACE) {
      enclosed(false);
      node(SyntaxKind.DYNAMIC_TEST, m, s);
      return true;
    }
    if(token.kind == SyntaxKind.LPAREN) {
      consume();
      do {
        if(!simpleNodeTest()) return false;
      } while(consume(SyntaxKind.PIPE));
      check(SyntaxKind.RPAREN);
      node(SyntaxKind.TEST_UNION, m, s);
      return true;
    }
    return simpleNodeTest();
  }

  /**
   * Parses the "SimpleNodeTest" rule.
   * @return {@code true} if a test was found
   */
  private boolean simpleNodeTest() {
    if(name() && peek() == SyntaxKind.LPAREN) {
      if(token.keyword == null || !token.keyword.nodeKind) return false;
      kindTest();
      return true;
    }
    return nameTest();
  }

  /**
   * Parses the "NameTestUnion" rule.
   * @return {@code true} if a test was found
   */
  private boolean nameTestUnion() {
    if(!nameTest()) return false;
    while(consume(SyntaxKind.PIPE)) {
      if(!nameTest()) missing(QNAME_X, found());
    }
    return true;
  }

  /**
   * Parses the "NameTest" rule.
   * @return {@code true} if a test was found
   */
  private boolean nameTest() {
    final int e = token.end;
    switch(token.kind) {
      case STAR -> {
        if(at(e) == ':' && lexer.isStart(e + 1)) {
          lexer.extend(SyntaxKind.LOCAL_WILDCARD, lexer.ncName(e + 1));
        } else {
          lexer.extend(SyntaxKind.WILDCARD, e);
        }
      }
      case NAME -> {
        if(at(e) == ':' && at(e + 1) == '*' && lexer.ncName(token.start) == e) {
          lexer.extend(SyntaxKind.PREFIX_WILDCARD, e + 2);
        }
      }
      case URI_NAME, URI_WILDCARD -> checkUri();
      default -> {
        return false;
      }
    }
    add(token.kind);
    return true;
  }

  // PRIMARY EXPRESSIONS ==========================================================================

  /**
   * Parses the "PrimaryExpr" rule.
   * @return {@code true} if an expression was found
   */
  private boolean primary() {
    switch(token.kind) {
      case NAME, URI_NAME -> {
        return named();
      }
      case DOLLAR -> varRef();
      case STRING -> stringLiteral();
      case INTEGER, HEX_INTEGER, BINARY_INTEGER, DECIMAL, DOUBLE -> numericLiteral();
      case LPAREN -> parenthesized();
      case DOT -> add(SyntaxKind.CONTEXT_VALUE);
      case LBRACE -> map();
      case LBRACKET -> array();
      case HASH -> qnameLiteral();
      case PERCENT -> inlineFunction();
      case QUESTION -> {
        return lookup();
      }
      case BACKTICK -> stringTemplate();
      case LESS -> {
        return dirConstructor();
      }
      default -> {
        return false;
      }
    }
    return true;
  }

  /**
   * Parses the "VarRef" rule.
   */
  private void varRef() {
    final int m = top, s = token.start;
    varName();
    node(SyntaxKind.VAR_REF, m, s);
  }

  /**
   * Parses a primary expression that starts with a name.
   * @return {@code true} if an expression was found
   */
  private boolean named() {
    final Keyword kw = token.keyword;
    final int m = top, s = token.start;
    switch(peek()) {
      case LPAREN -> {
        if(kw != null && kw.reserved) {
          if(kw != FUNCTION && kw != FN) return false;
          inlineFunction();
          return true;
        }
        eqName(FUNCNAME_X);
        argumentList(true);
        node(SyntaxKind.FUNCTION_CALL, m, s);
        return true;
      }
      case HASH -> {
        if(lexer.peek(1).kind == SyntaxKind.INTEGER) {
          if(kw != null && kw.reserved) error(RESERVED_X, kw);
          eqName(FUNCNAME_X);
          consume();
          numericLiteral();
          node(SyntaxKind.FUNCTION_REF, m, s);
          return true;
        }
        return kw != null && compConstructor(kw);
      }
      default -> {
        // register hints
        return kw != null && (compConstructor(kw) || word(kw));
      }
    }
  }

  /**
   * Parses a primary expression that consists of a keyword and an enclosed expression.
   * @param kw keyword
   * @return {@code true} if an expression was found
   */
  private boolean word(final Keyword kw) {
    final int m = top, s = token.start;
    final boolean brace = peek() == SyntaxKind.LBRACE;
    switch(kw) {
      case FUNCTION, FN -> {
        if(brace) inlineFunction();
        else addHint(EXPECTAFTER_X_X, "'(' or '{'", kw);
      }
      case MAP -> {
        if(follows(SyntaxKind.LBRACE)) map();
      }
      case ARRAY -> {
        if(follows(SyntaxKind.LBRACE)) {
          consume();
          enclosed(false);
          node(SyntaxKind.CURLY_ARRAY, m, s);
        }
      }
      case ORDERED, UNORDERED -> {
        if(brace) {
          consume();
          enclosed(false);
          node(SyntaxKind.ORDERED, m, s);
        }
      }
      default -> {
        return false;
      }
    }
    return brace;
  }

  /**
   * Parses the arguments of a function call.
   * @param keywords allow keyword arguments
   */
  private void argumentList(final boolean keywords) {
    if(!check(SyntaxKind.LPAREN) || consume(SyntaxKind.RPAREN)) return;
    if(token.kind == SyntaxKind.EOF) error(INCOMPLETE);
    boolean keyword = false;
    do {
      final int m = top, s = token.start;
      if(keywords && name() && peek() == SyntaxKind.ASSIGN) {
        eqName(QNAME_X);
        consume();
        argument();
        node(SyntaxKind.KEYWORD_ARGUMENT, m, s);
        keyword = true;
      } else {
        if(keyword) error(FUNCARG_X, found());
        argument();
      }
    } while(comma());
    check(SyntaxKind.RPAREN);
  }

  /**
   * Parses the "Argument" rule.
   */
  private void argument() {
    if(token.kind == SyntaxKind.QUESTION && placeholder()) {
      add(SyntaxKind.PLACEHOLDER);
    } else if(!single()) {
      missing(FUNCARG_X, found());
    }
  }

  /**
   * Checks if a question mark is a placeholder.
   * @return result of check
   */
  private boolean placeholder() {
    final SyntaxKind next = peek();
    return next == SyntaxKind.COMMA || next == SyntaxKind.RPAREN;
  }

  /**
   * Parses the "Lookup" rule.
   * @return {@code true} if a lookup was found
   */
  private boolean lookup() {
    if(placeholder()) return false;
    final int m = top, s = token.start;
    consume();
    switch(token.kind) {
      case STAR -> add(SyntaxKind.WILDCARD);
      case LPAREN -> parenthesized();
      case DOLLAR -> varRef();
      case NAME -> ncName(KEYSPEC_X);
      case COLON, COLONS, ASSIGN ->
        // Elvis operator
        error(KEYSPEC_X, QueryError.similar(found(), "otherwise"));
      case DOT -> add(SyntaxKind.CONTEXT_VALUE);
      default -> {
        if(token.kind == SyntaxKind.MINUS || !constant()) missing(KEYSPEC_X, found());
      }
    }
    node(SyntaxKind.LOOKUP, m, s);
    // hint for a conditional expression written as 'condition ? then : else'
    if(token.kind == SyntaxKind.COLON) hint = new SyntaxError(QUERYCOLON, token.start);
    return true;
  }

  /**
   * Parses the "MapConstructor" rule.
   */
  private void map() {
    final int m = top, s = token.start;
    consume(MAP);
    consume();
    if(!consume(SyntaxKind.RBRACE)) {
      do {
        final int em = top, es = token.start;
        check(single(), INVMAPKEY);
        if(consume(SyntaxKind.COLON)) check(single(), INVMAPVAL);
        node(SyntaxKind.MAP_ENTRY, em, es);
      } while(comma());
      check(SyntaxKind.RBRACE);
    }
    node(SyntaxKind.MAP, m, s);
  }

  /**
   * Parses the "SquareArrayConstructor" rule.
   */
  private void array() {
    final int m = top, s = token.start;
    consume();
    if(!consume(SyntaxKind.RBRACKET)) {
      do check(single(), INVMAPVAL); while(comma());
      check(SyntaxKind.RBRACKET);
    }
    node(SyntaxKind.ARRAY, m, s);
  }

  /**
   * Parses the "InlineFunctionExpr" rule.
   */
  private void inlineFunction() {
    final int m = top, s = token.start;
    while(token.kind == SyntaxKind.PERCENT) annotation();
    if(token.keyword != FUNCTION && token.keyword != FN) {
      error(NOANN);
    } else {
      consume();
      if(token.kind != SyntaxKind.LBRACE) paramList(false);
    }
    enclosed(false);
    node(SyntaxKind.INLINE_FUNCTION, m, s);
  }

  /**
   * Parses the "StringTemplate" and "StringConstructor" rules.
   */
  private void stringTemplate() {
    final int m = top, s = token.start;
    final boolean constr = at(s, "``[");
    int p = s + (constr ? 3 : 1), r = p;
    while(true) {
      if(p >= length) {
        raise(INCOMPLETE, length);
        break;
      }
      final int b = input[p];
      if(constr ? b == ']' && at(p, "]``") : b == '`' && at(p + 1) != '`') {
        if(p > r) leaf(SyntaxKind.CHARS, r, p);
        p += constr ? 3 : 1;
        break;
      }
      if(constr ? b == '`' && at(p + 1) == '{' : b == '{' && at(p + 1) != '{') {
        if(p > r) leaf(SyntaxKind.CHARS, r, p);
        p = enclosed(p + (constr ? 1 : 0));
        if(constr) {
          if(at(p) != '`') raise(WRONGCHAR_X_X, p, "`", found(p));
          p++;
        }
        r = p;
      } else if(!constr && (b == '{' || b == '}' || b == '`')) {
        if(at(p + 1) != b) raise(WRONGCHAR_X_X, p + 1, (char) b, found(p + 1));
        p += 2;
      } else {
        p++;
      }
    }
    seek(Math.min(p, length));
    node(constr ? SyntaxKind.STRING_CONSTRUCTOR : SyntaxKind.STRING_TEMPLATE, m, s);
  }

  // CONSTRUCTORS =================================================================================

  /**
   * Parses the "ComputedConstructor" rule.
   * @param kw keyword
   * @return {@code true} if a constructor was found
   */
  private boolean compConstructor(final Keyword kw) {
    final SyntaxKind kind = switch(kw) {
      case DOCUMENT -> SyntaxKind.COMP_DOCUMENT;
      case ELEMENT -> SyntaxKind.COMP_ELEMENT;
      case ATTRIBUTE -> SyntaxKind.COMP_ATTRIBUTE;
      case NAMESPACE -> SyntaxKind.COMP_NAMESPACE;
      case TEXT -> SyntaxKind.COMP_TEXT;
      case COMMENT -> SyntaxKind.COMP_COMMENT;
      case PROCESSING_INSTRUCTION -> SyntaxKind.COMP_PI;
      default -> null;
    };
    if(kind == null) return false;
    final boolean named = kw != DOCUMENT && kw != TEXT && kw != COMMENT;
    int n = 0;
    if(named && lexer.peek(n).kind != SyntaxKind.LBRACE) {
      if(lexer.peek(n).kind == SyntaxKind.HASH) n++;
      final SyntaxKind nk = lexer.peek(n).kind;
      n = nk.eqName() ? n + 1 : -1;
    }
    if(n == -1 || lexer.peek(n).kind != SyntaxKind.LBRACE) {
      addHint(EXPECTAFTER_X_X, named ? "name and '{'" : "'{'", kw);
      return false;
    }

    final int m = top, s = token.start;
    consume();
    if(named) {
      if(token.kind == SyntaxKind.LBRACE) {
        final int start = token.start;
        if(!enclosed(false)) {
          raise(kw == ELEMENT ? NOELEMNAME : kw == ATTRIBUTE ? NOATTNAME :
            kw == NAMESPACE ? NONSNAME : NOPINAME, start);
        }
        if(token.kind != SyntaxKind.LBRACE) {
          raise(EXPECTAFTER_X_X, start, "name and '{'", kw);
        }
      } else {
        consume(SyntaxKind.HASH);
        if(kw == ELEMENT || kw == ATTRIBUTE) eqName(QNAME_X);
        else ncName(NONCNAME_X);
      }
    }
    enclosed(false);
    node(kind, m, s);
    return true;
  }

  /**
   * Parses the "DirectConstructor" rule.
   * @return {@code true} if a constructor was found
   */
  private boolean dirConstructor() {
    final int s = token.start;
    int p = s + 1;
    if(at(p) != '!' && at(p) != '?') {
      // element constructor: name, followed by '/', '>' or an attribute
      final int q = lexer.qName(p);
      if(q == p) return false;
      p = skipWs(q);
      if(at(p) != '/' && at(p) != '>') {
        final int a = lexer.qName(p);
        if(a == p || at(skipWs(a)) != '=') return false;
      }
    }
    seek(dirConstructor(s));
    return true;
  }

  /**
   * Parses a direct constructor.
   * @param offset offset of the opening angle bracket
   * @return offset after the constructor
   */
  private int dirConstructor(final int offset) {
    final int b = at(offset + 1);
    return b == '!' ? dirComment(offset) : b == '?' ? dirPI(offset) : dirElement(offset);
  }

  /**
   * Parses the "DirCommentConstructor" rule.
   * @param offset offset
   * @return offset after the constructor
   */
  private int dirComment(final int offset) {
    int p = offset + 2;
    for(int i = 0; i < 2; i++, p++) {
      if(at(p) != '-') {
        raise(WRONGCHAR_X_X, p, '-', found(p));
        break;
      }
    }
    p = find("--", p);
    if(p == length) {
      raise(NOCOMMENT, p);
    } else {
      p += 2;
      if(at(p) != '>') raise(WRONGCHAR_X_X, p, '>', found(p));
      else p++;
    }
    leaf(SyntaxKind.DIR_COMMENT, offset, p);
    return p;
  }

  /**
   * Parses the "DirPIConstructor" rule.
   * @param offset offset
   * @return offset after the constructor
   */
  private int dirPI(final int offset) {
    final int m = top, n = offset + 2;
    int p = n;
    if(!lexer.isStart(p)) raise(NONCNAME_X, p, found(p));
    else p = lexer.ncName(p);
    final byte[] name = Arrays.copyOfRange(input, n, p);
    if(at(p) == ':' && lexer.isStart(p + 1)) {
      raise(NONCNAME_X, p, Arrays.copyOfRange(input, n, lexer.qName(n)));
    }
    if(Token.eq(Token.lc(name), Token.XML)) raise(PIXML_X, p, name);
    leaf(SyntaxKind.NAME, n, p);

    final int c = skipWs(p);
    if(c == p && !at(p, "?>")) raise(NOPI, p);
    p = find("?>", c);
    leaf(SyntaxKind.CHARS, c, p);
    if(p == length) raise(NOPI, p);
    else p += 2;
    lastEnd = p;
    node(SyntaxKind.DIR_PI, m, offset);
    return p;
  }

  /**
   * Parses the "DirElemConstructor" rule.
   * @param offset offset
   * @return offset after the constructor
   */
  private int dirElement(final int offset) {
    final int m = top, n = offset + 1;
    int p = lexer.qName(n);
    if(p == n) raise(ELEMNAME_X, p, found(p));
    final int ne = p;
    leaf(SyntaxKind.NAME, n, p);
    boolean value = true;
    while(true) {
      // an attribute without value may directly be followed by the next one
      final int w = skipWs(p);
      if(w == p && value || !lexer.isStart(w)) {
        p = w;
        break;
      }
      p = dirAttribute(w);
      value = input[p - 1] == '"' || input[p - 1] == '\'';
    }
    if(at(p) != '/' && at(p) != '>') {
      raise(WRONGCHAR_X_X, p, '>', found(p));
      // continue with the end of the start tag
      while(p < length && input[p] != '/' && input[p] != '>' && input[p] != '<') p++;
    }

    if(at(p) == '/') {
      p++;
      if(at(p) != '>') raise(WRONGCHAR_X_X, p, '>', found(p));
      else p++;
    } else {
      if(at(p) == '>') p++;
      elements.add(n).add(ne);
      p = dirElemContent(p, n, ne);
      elements.size(elements.size() - 2);
      if(p < length) {
        final int c = p + 2;
        p = lexer.qName(c);
        if(p == c) {
          raise(ELEMNAME_X, p, found(p));
        } else if(!Arrays.equals(input, n, ne, input, c, p)) {
          raise(TAGWRONG_X_X, p, Arrays.copyOfRange(input, n, ne),
              Arrays.copyOfRange(input, c, p));
          // the end tag of an enclosing element
          if(opened(c, p)) {
            lastEnd = c - 2;
            node(SyntaxKind.DIR_ELEMENT, m, offset);
            return c - 2;
          }
        }
        p = skipWs(p);
        if(at(p) != '>') raise(WRONGCHAR_X_X, p, '>', found(p));
        else p++;
      }
    }
    lastEnd = p;
    node(SyntaxKind.DIR_ELEMENT, m, offset);
    return p;
  }

  /**
   * Checks if an element with a specific name is open.
   * @param start start offset of the name
   * @param end end offset of the name
   * @return result of check
   */
  private boolean opened(final int start, final int end) {
    for(int e = elements.size() - 2; e >= 0; e -= 2) {
      if(Arrays.equals(input, elements.get(e), elements.get(e + 1), input, start, end)) return true;
    }
    return false;
  }

  /**
   * Parses a direct attribute.
   * @param offset offset
   * @return offset after the attribute
   */
  private int dirAttribute(final int offset) {
    final int m = top;
    int p = lexer.qName(offset);
    leaf(SyntaxKind.NAME, offset, p);
    p = skipWs(p);
    if(at(p) != '=') raise(WRONGCHAR_X_X, p, '=', found(p));
    else p = skipWs(p + 1);
    final int quote = at(p);
    if(quote == '"' || quote == '\'') {
      p = attributeValue(p + 1, quote);
    } else {
      raise(NOQUOTE_X, p, found(p));
    }
    lastEnd = p;
    node(SyntaxKind.DIR_ATTRIBUTE, m, offset);
    return p;
  }

  /**
   * Parses the value of a direct attribute.
   * @param offset offset after the opening quote
   * @param quote quote
   * @return offset after the closing quote
   */
  private int attributeValue(final int offset, final int quote) {
    int p = offset, r = offset;
    while(true) {
      final int b = at(p);
      if(b == quote) {
        if(at(p + 1) != quote) {
          if(p > r) leaf(SyntaxKind.CHARS, r, p);
          return p + 1;
        }
        p += 2;
      } else if(b == '{' && at(p + 1) != '{') {
        if(p > r) leaf(SyntaxKind.CHARS, r, p);
        p = enclosed(p);
        r = p;
      } else if(b == '{' || b == '}') {
        p = brace(p);
      } else if(b == '<' || p >= length) {
        raise(NOQUOTE_X, p, found(p));
        if(p > r) leaf(SyntaxKind.CHARS, r, p);
        return p;
      } else {
        p = b == '&' ? entity(p) : p + 1;
      }
    }
  }

  /**
   * Parses the content of a direct element.
   * @param offset offset after the start tag
   * @param ns start of the element name
   * @param ne end of the element name
   * @return offset of the end tag
   */
  private int dirElemContent(final int offset, final int ns, final int ne) {
    int p = offset, r = offset;
    while(true) {
      final int b = at(p);
      final boolean cdata = b == '<' && at(p, "<![CDATA["), end = b == '<' && at(p + 1) == '/';
      if(p >= length || b == '<' || b == '{' && at(p + 1) != '{') {
        if(p > r) leaf(SyntaxKind.CHARS, r, p);
        if(p >= length) {
          raise(NOCLOSING_X, p, Arrays.copyOfRange(input, ns, ne));
          return p;
        }
        if(end) return p;
        if(cdata) {
          final int s = p;
          p = find("]]>", p + 9);
          if(p == length) raise(NOCDATA, p);
          else p += 3;
          leaf(SyntaxKind.CDATA, s, p);
        } else if(b == '<') {
          p = dirConstructor(p);
        } else {
          p = enclosed(p);
        }
        r = p;
      } else if(b == '{' || b == '}') {
        p = brace(p);
      } else {
        p = b == '&' ? entity(p) : p + 1;
      }
    }
  }

  /**
   * Parses an enclosed expression in a direct constructor or template.
   * @param offset offset of the opening brace
   * @return offset after the closing brace
   */
  private int enclosed(final int offset) {
    seek(offset);
    enclosed(true);
    return lastEnd;
  }

  /**
   * Checks a doubled brace.
   * @param offset offset
   * @return offset after the brace
   */
  private int brace(final int offset) {
    final int p = offset + 1;
    if(at(p) == at(offset)) return p + 1;
    raise(WRONGCHAR_X_X, p, '}', found(p));
    return p;
  }

  /**
   * Finds a string.
   * @param string ASCII string
   * @param offset offset
   * @return offset of the string, or the length of the input
   */
  private int find(final String string, final int offset) {
    int p = offset;
    while(p < length && !at(p, string)) p++;
    return p;
  }

  /**
   * Checks if a whitespace character is found at an offset.
   * @param offset offset
   * @return result of check
   */
  private boolean ws(final int offset) {
    return offset < length && input[offset] >= 0 && input[offset] <= ' ';
  }

  /**
   * Skips whitespace, but no comments.
   * @param offset offset
   * @return offset after the whitespace
   */
  private int skipWs(final int offset) {
    int p = offset;
    while(ws(p)) p++;
    return p;
  }

  // TYPES ========================================================================================

  /**
   * Parses the "SequenceType" rule.
   */
  private void sequenceType() {
    final int m = top, s = token.start;
    if(token.keyword == EMPTY_SEQUENCE) {
      consume();
      if(check(SyntaxKind.LPAREN)) check(SyntaxKind.RPAREN);
      node(SyntaxKind.EMPTY_SEQUENCE, m, s);
      return;
    }
    itemType();
    if(token.kind == SyntaxKind.QUESTION || token.kind == SyntaxKind.STAR ||
        token.kind == SyntaxKind.PLUS) {
      add();
      node(SyntaxKind.SEQUENCE_TYPE, m, s);
    }
  }

  /**
   * Parses the "ItemType" rule.
   */
  private void itemType() {
    final int m = top, s = token.start;
    if(token.kind == SyntaxKind.LPAREN) {
      choiceItemType();
    } else if(token.kind == SyntaxKind.PERCENT) {
      while(token.kind == SyntaxKind.PERCENT) annotation();
      itemType();
      node(SyntaxKind.ANNOTATED_TYPE, m, s);
    } else if(name() && peek() == SyntaxKind.LPAREN) {
      final Keyword kw = token.keyword;
      if(kw == ITEM) {
        consume();
        consume();
        check(SyntaxKind.RPAREN);
        node(SyntaxKind.ITEM_TYPE, m, s);
      } else if(kw != null && kw.nodeKind) {
        kindTest();
      } else if(!compoundType()) {
        unknownType();
      }
    } else {
      eqName(TYPEINVALID_X);
    }
  }

  /**
   * Parses the "ChoiceItemType" rule.
   */
  private void choiceItemType() {
    final int m = top, s = token.start;
    consume();
    do itemType(); while(consume(SyntaxKind.PIPE));
    check(SyntaxKind.RPAREN);
    node(SyntaxKind.CHOICE_TYPE, m, s);
  }

  /**
   * Parses an unknown type with parentheses.
   */
  private void unknownType() {
    final int m = top, s = token.start;
    eqName(TYPEINVALID_X);
    int depth = 0;
    do {
      if(token.kind == SyntaxKind.LPAREN) depth++;
      else if(token.kind == SyntaxKind.RPAREN) depth--;
      else if(token.kind == SyntaxKind.EOF) break;
      consume();
    } while(depth > 0);
    node(SyntaxKind.UNKNOWN_TYPE, m, s);
  }

  /**
   * Parses function, map, array, record and enumeration types.
   * @return {@code true} if a type was found
   */
  private boolean compoundType() {
    final Keyword kw = token.keyword;
    final SyntaxKind kind = kw == null ? null : switch(kw) {
      case FUNCTION, FN -> SyntaxKind.FUNCTION_TYPE;
      case MAP -> SyntaxKind.MAP_TYPE;
      case ARRAY -> SyntaxKind.ARRAY_TYPE;
      case RECORD -> SyntaxKind.RECORD_TYPE;
      case ENUM -> SyntaxKind.ENUM_TYPE;
      default -> null;
    };
    if(kind == null) return false;
    final int m = top, s = token.start;
    consume();
    consume();
    final boolean any = kw != ENUM && token.kind == SyntaxKind.STAR;
    if(any) add();
    else compoundArguments(kind);
    check(SyntaxKind.RPAREN);
    if(kind == SyntaxKind.FUNCTION_TYPE && !any) {
      check(AS);
      sequenceType();
    }
    node(kind, m, s);
    return true;
  }

  /**
   * Parses the arguments of a compound type.
   * @param kind kind of the type
   */
  private void compoundArguments(final SyntaxKind kind) {
    switch(kind) {
      case MAP_TYPE -> {
        itemType();
        check(SyntaxKind.COMMA);
        sequenceType();
      }
      case ARRAY_TYPE -> sequenceType();
      case ENUM_TYPE -> {
        do stringLiteral(); while(comma());
      }
      default -> {
        if(token.kind == SyntaxKind.RPAREN) return;
        final boolean record = kind == SyntaxKind.RECORD_TYPE;
        do {
          final int m = top, s = token.start;
          if(record) {
            if(token.kind == SyntaxKind.STRING) stringLiteral();
            else ncName(NOSTRNCN_X);
            asType();
          } else {
            if(token.kind == SyntaxKind.DOLLAR) {
              varName();
              check(AS);
            }
            sequenceType();
          }
          node(record ? SyntaxKind.RECORD_FIELD : SyntaxKind.PARAMETER, m, s);
        } while(comma());
      }
    }
  }

  /**
   * Parses the "XNodeType", "GNodeType" and "JNodeType" rules.
   */
  private void kindTest() {
    final Keyword kw = token.keyword;
    final int m = top, s = token.start;
    add();
    consume();
    if(kw == SCHEMA_ELEMENT || kw == SCHEMA_ATTRIBUTE) {
      eqName(QNAME_X);
    } else if(token.kind != SyntaxKind.RPAREN) {
      switch(kw) {
        case ELEMENT, ATTRIBUTE -> {
          if(nameTestUnion() && comma()) {
            final int tm = top, ts = token.start;
            eqName(QNAME_X);
            if(kw == ELEMENT) consume(SyntaxKind.QUESTION);
            node(SyntaxKind.TYPE_NAME, tm, ts);
          }
        }
        case DOCUMENT_NODE -> {
          if((token.keyword == ELEMENT || token.keyword == SCHEMA_ELEMENT) &&
              peek() == SyntaxKind.LPAREN) {
            kindTest();
          } else {
            nameTestUnion();
          }
        }
        case PROCESSING_INSTRUCTION -> {
          if(token.kind == SyntaxKind.STRING) stringLiteral();
          else if(token.kind == SyntaxKind.NAME) ncName(NONCNAME_X);
        }
        case JNODE -> jnodeTest();
        default -> { }
      }
    }
    check(SyntaxKind.RPAREN);
    node(SyntaxKind.KIND_TEST, m, s);
  }

  /**
   * Parses the arguments of the "JNodeType" rule.
   */
  private void jnodeTest() {
    if(token.kind == SyntaxKind.STAR) {
      add(SyntaxKind.WILDCARD);
    } else if(token.kind == SyntaxKind.LPAREN) {
      final int m = top, s = token.start;
      consume();
      check(SyntaxKind.RPAREN);
      node(SyntaxKind.PARENTHESIZED, m, s);
    } else if(!constant()) {
      if(token.kind != SyntaxKind.NAME) return;
      ncName(NONCNAME_X);
    }
    if(comma()) sequenceType();
  }

  /**
   * Parses the "CastTarget" rule.
   */
  private void castTarget() {
    final int m = top, s = token.start;
    if(token.kind == SyntaxKind.LPAREN) {
      choiceItemType();
    } else if(name() && peek() == SyntaxKind.LPAREN) {
      if(!compoundType()) unknownType();
    } else {
      eqName(TYPEINVALID_X);
    }
    if(token.kind == SyntaxKind.QUESTION) add();
    node(SyntaxKind.CAST_TARGET, m, s);
  }

  // UPDATES ======================================================================================

  /**
   * Parses the "InsertExpr", "DeleteExpr", "RenameExpr" and "ReplaceExpr" rules.
   * @param kw keyword
   */
  private void update(final Keyword kw) {
    final int m = top, s = token.start;
    consume();
    if(add(VALUE)) check(OF);
    if(!consume(NODES)) check(NODE);
    check(single(kw == DELETE && outerElse), INCOMPLETE);
    switch(kw) {
      case INSERT -> {
        if(consume(AS)) {
          require(FIRST, LAST);
          check(INTO);
        } else if(!add(INTO, AFTER, BEFORE)) {
          error(INSERTMODE);
        }
      }
      case RENAME -> check(AS);
      case REPLACE -> check(WITH);
      default -> { }
    }
    if(kw != DELETE) check(single(outerElse), INCOMPLETE);
    node(SyntaxKind.valueOf(kw.name()), m, s);
  }

  /**
   * Parses the "CopyModifyExpr" rule.
   */
  private void copyModify() {
    final int m = top, s = token.start;
    consume();
    do {
      final int bm = top, bs = token.start;
      variable(false);
      check(SyntaxKind.ASSIGN);
      check(single(), INCOMPLETE);
      node(SyntaxKind.LET_BINDING, bm, bs);
    } while(comma());
    check(MODIFY);
    check(single(), INCOMPLETE);
    check(RETURN);
    check(single(outerElse), INCOMPLETE);
    node(SyntaxKind.COPY_MODIFY, m, s);
  }

  /**
   * Parses the "UpdatingFunctionCall" rule.
   * @return {@code true} if an expression was found
   */
  private boolean updatingCall() {
    final int m = top, s = token.start, es = errors.size();
    // names are only parsed once: nested calls would lead to exponential runtime
    if(updatingNames.contains(s)) return false;
    final boolean invoke = token.keyword == INVOKE, outer = outerElse;
    if(invoke) {
      if(lexer.peek(0).keyword != UPDATING) return false;
      consume();
    }
    consume();
    // 'updating' may be the name of a function or element: errors are raised by the second attempt
    final boolean name = !invoke && (token.kind == SyntaxKind.LPAREN ||
      token.kind == SyntaxKind.LBRACKET || token.kind == SyntaxKind.HASH);
    boolean found;
    try {
      found = primary() && token.kind == SyntaxKind.LPAREN && !(name && errors.size() > es);
    } catch(final Stop ex) {
      if(!name) throw ex;
      found = false;
    }
    if(found) {
      consume();
      if(!consume(SyntaxKind.RPAREN)) {
        if(token.kind == SyntaxKind.EOF) error(INCOMPLETE);
        do {
          if(!single()) missing(FUNCARG_X, found());
        } while(comma());
        check(SyntaxKind.RPAREN);
      }
      node(SyntaxKind.UPDATING_CALL, m, s);
      return true;
    }
    // backtracking: 'updating (a)' is a function call, 'updating (a) (b)' an updating call
    updatingNames.add(s);
    top = m;
    if(name) errors.subList(es, errors.size()).clear();
    outerElse = outer;
    seek(s);
    return false;
  }

  // FULL TEXT ====================================================================================

  /**
   * Parses the "FTContainsExpr" rule.
   * @param mark position of the first operand
   */
  private void ftContains(final int mark) {
    consume();
    consume();
    ftSelection();
    final int m = top, s = token.start;
    if(consume(WITHOUT)) {
      check(CONTENT);
      operand(operators(Precedence.UNION), CONTENT);
      node(SyntaxKind.FT_IGNORE, m, s);
    }
    wrap(SyntaxKind.FT_CONTAINS, mark);
  }

  /**
   * Parses the "FTSelection" rule.
   */
  private void ftSelection() {
    final int m = top;
    ftOr();
    while(ftFilter());
    if(top > m + 1) wrap(SyntaxKind.FT_SELECTION, m);
  }

  /**
   * Parses the "FTPosFilter" rule.
   * @return {@code true} if a filter was found
   */
  private boolean ftFilter() {
    final Keyword kw = token.keyword;
    if(kw == null) return false;
    final int m = top, s = token.start;
    switch(kw) {
      case ORDERED -> {
        consume();
        node(SyntaxKind.FT_ORDERED, m, s);
      }
      case WINDOW -> {
        consume();
        check(operators(Precedence.ADD), INCOMPLETE);
        ftUnit();
        node(SyntaxKind.FT_WINDOW, m, s);
      }
      case DISTANCE -> {
        consume();
        if(!ftRange(false)) error(FTRANGE);
        ftUnit();
        node(SyntaxKind.FT_DISTANCE, m, s);
      }
      case AT -> {
        consume();
        if(!add(START, END)) error(INCOMPLETE);
        node(SyntaxKind.FT_CONTENT, m, s);
      }
      case ENTIRE -> {
        add();
        check(CONTENT);
        node(SyntaxKind.FT_CONTENT, m, s);
      }
      case SAME, DIFFERENT -> {
        add();
        if(!add(SENTENCE, PARAGRAPH)) error(INCOMPLETE);
        node(SyntaxKind.FT_SCOPE, m, s);
      }
      default -> {
        return false;
      }
    }
    return true;
  }

  /**
   * Parses the "FTUnit" rule.
   */
  private void ftUnit() {
    if(!add(WORDS, SENTENCES, PARAGRAPHS)) error(INCOMPLETE);
  }

  /**
   * Parses the "FTOr" rule.
   */
  private void ftOr() {
    final int m = top;
    ftAnd();
    if(token.keyword == FTOR) {
      while(consume(FTOR)) ftAnd();
      wrap(SyntaxKind.FT_OR, m);
    }
  }

  /**
   * Parses the "FTAnd" rule.
   */
  private void ftAnd() {
    final int m = top;
    ftMildNot();
    if(token.keyword == FTAND) {
      while(consume(FTAND)) ftMildNot();
      wrap(SyntaxKind.FT_AND, m);
    }
  }

  /**
   * Parses the "FTMildNot" rule.
   */
  private void ftMildNot() {
    final int m = top;
    ftUnaryNot();
    if(token.keyword == NOT) {
      while(consume(NOT)) {
        check(IN);
        ftUnaryNot();
      }
      wrap(SyntaxKind.FT_MILD_NOT, m);
    }
  }

  /**
   * Parses the "FTUnaryNot" rule.
   */
  private void ftUnaryNot() {
    final int m = top, s = token.start;
    final boolean not = consume(FTNOT);
    ftPrimaryWithOptions();
    if(not) node(SyntaxKind.FT_NOT, m, s);
  }

  /**
   * Parses the "FTPrimaryWithOptions" rule.
   */
  private void ftPrimaryWithOptions() {
    final int m = top;
    ftPrimary();
    while(token.keyword == USING) ftMatchOption();
    final int wm = top, ws = token.start;
    if(consume(WEIGHT)) {
      enclosed(false);
      node(SyntaxKind.FT_WEIGHT, wm, ws);
    }
    if(top > m + 1) wrap(SyntaxKind.FT_PRIMARY, m);
  }

  /**
   * Parses the "FTPrimary" rule.
   */
  private void ftPrimary() {
    final int m = top, s = token.start;
    if(pragma()) {
      if(check(SyntaxKind.LBRACE)) {
        if(token.kind == SyntaxKind.RBRACE) error(NOPRAGMA);
        else ftSelection();
        check(SyntaxKind.RBRACE);
      }
      node(SyntaxKind.FT_EXTENSION, m, s);
      return;
    }
    if(token.kind == SyntaxKind.LPAREN) {
      consume();
      ftSelection();
      check(SyntaxKind.RPAREN);
      node(SyntaxKind.PARENTHESIZED, m, s);
      return;
    }
    if(token.kind == SyntaxKind.STRING) stringLiteral();
    else if(token.kind == SyntaxKind.LBRACE) enclosed(false);
    else error(NOFTSELECT_X, found());

    if(add(ALL)) add(WORDS);
    else if(add(ANY)) add(WORD);
    else add(PHRASE);

    final int tm = top, ts = token.start;
    if(consume(OCCURS)) {
      if(!ftRange(false)) error(FTRANGE);
      check(TIMES);
      node(SyntaxKind.FT_TIMES, tm, ts);
    }
    node(SyntaxKind.FT_WORDS, m, s);
  }

  /**
   * Parses the "FTRange" and "FTLiteralRange" rules.
   * @param literal only accept integer literals
   * @return {@code true} if a range was found
   */
  private boolean ftRange(final boolean literal) {
    final int m = top, s = token.start;
    if(token.keyword == AT) {
      final Keyword next = lexer.peek(0).keyword;
      if(next != LEAST && next != MOST) return false;
      consume();
    } else if(token.keyword != EXACTLY && token.keyword != FROM) {
      return false;
    }
    final boolean from = token.keyword == FROM;
    add();
    ftAdditive(literal);
    if(from) {
      check(TO);
      ftAdditive(literal);
    }
    node(SyntaxKind.FT_RANGE, m, s);
    return true;
  }

  /**
   * Parses a value of a full-text range.
   * @param literal only accept integer literals
   */
  private void ftAdditive(final boolean literal) {
    if(!literal) {
      check(operators(Precedence.ADD), INCOMPLETE);
    } else if(token.kind == SyntaxKind.INTEGER) {
      numericLiteral();
    } else {
      error(INTEXP);
    }
  }

  /**
   * Parses the "FTMatchOption" rule.
   */
  private void ftMatchOption() {
    final int m = top, s = token.start;
    consume();
    final boolean no = add(NO);
    final Keyword kw = no && token.keyword != null && switch(token.keyword) {
      case STEMMING, THESAURUS, STOP, WILDCARDS, FUZZY -> false;
      default -> true;
    } ? null : token.keyword;
    switch(kw == null ? IN : kw) {
      case LOWERCASE, UPPERCASE, STEMMING, WILDCARDS -> add();
      case CASE, DIACRITICS -> {
        add();
        require(SENSITIVE, INSENSITIVE);
      }
      case LANGUAGE -> {
        add();
        stringLiteral();
      }
      case OPTION -> {
        add();
        eqName(QNAME_X);
        stringLiteral();
      }
      case FUZZY -> {
        add();
        if(token.kind == SyntaxKind.INTEGER) {
          numericLiteral();
          check(ERRORS);
        }
      }
      case THESAURUS -> {
        add();
        if(!no) {
          final boolean paren = consume(SyntaxKind.LPAREN);
          if(!add(DEFAULT)) ftThesaurusID();
          while(paren && comma()) ftThesaurusID();
          if(paren) check(SyntaxKind.RPAREN);
        }
      }
      case STOP -> {
        add();
        check(WORDS);
        if(!no) {
          if(!add(DEFAULT)) ftStopWords();
          while(add(UNION, EXCEPT)) ftStopWords();
        } else if(token.keyword == DEFAULT) {
          error(FTSTOP);
        }
      }
      default -> error(FTMATCH_X, found());
    }
    node(SyntaxKind.FT_OPTION, m, s);
  }

  /**
   * Parses the "FTThesaurusID" rule.
   */
  private void ftThesaurusID() {
    final int m = top, s = token.start;
    check(AT);
    stringLiteral();
    if(add(RELATIONSHIP)) stringLiteral();
    if(ftRange(true)) check(LEVELS);
    node(SyntaxKind.FT_LOCATION, m, s);
  }

  /**
   * Parses the "FTStopWords" rule.
   */
  private void ftStopWords() {
    final int m = top, s = token.start;
    if(consume(SyntaxKind.LPAREN)) {
      do stringLiteral(); while(comma());
      check(SyntaxKind.RPAREN);
      node(SyntaxKind.FT_STOP_WORDS, m, s);
    } else if(consume(AT)) {
      stringLiteral();
      node(SyntaxKind.FT_LOCATION, m, s);
    } else {
      error(FTSTOP);
    }
  }
}
