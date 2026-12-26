package org.basex.query.parse;

/**
 * Kinds of the nodes of a syntax tree: tokens (leaves) and grammar rules.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
@SuppressWarnings("javadoc")
public enum SyntaxKind {
  // TOKENS =======================================================================================

  /** End of input. */ EOF,
  /** Invalid character. */ INVALID,
  /** QName or keyword. */ NAME,
  /** Name with URI: {@code Q{uri}name}. */ URI_NAME,
  /** Wildcard: {@code *}, {@code *:name}, {@code prefix:*}, {@code Q{uri}*}. */
  WILDCARD, LOCAL_WILDCARD, PREFIX_WILDCARD, URI_WILDCARD,
  /** String literal. */ STRING,
  /** Numeric literals. */ INTEGER, HEX_INTEGER, BINARY_INTEGER, DECIMAL, DOUBLE,
  /** Brackets. */ LPAREN("("), RPAREN(")"), LBRACKET("["), RBRACKET("]"), LBRACE("{"), RBRACE("}"),
  /** Punctuation. */ COMMA(","), SEMICOLON(";"), DOLLAR("$"),
  HASH, PERCENT, AT, DOT, DOTDOT, QUESTION, BACKTICK,
  /** Colons. */ COLON, COLONS, ASSIGN(":="),
  /** Path operators. */ SLASH, SLASHES, BANG,
  /** Arrows. */ FAT_ARROW, MAPPING_ARROW, METHOD_ARROW,
  /** Pipeline. */ THIN_ARROW,
  /** Comparisons. */
  EQUAL("="), NOT_EQUAL, LESS, LESS_EQUAL, GREATER, GREATER_EQUAL, PRECEDES, FOLLOWS,
  /** Arithmetics. */ PLUS, MINUS, STAR, TIMES, DIVIDE,
  /** Union, concatenation. */ PIPE, PIPES,
  /** Characters of direct constructors, string templates and constructors. */ CHARS,
  /** CDATA section. */ CDATA,
  /** Contents of a pragma. */ PRAGMA_CONTENT,

  // MODULES ======================================================================================

  MAIN_MODULE, LIBRARY_MODULE, VERSION_DECL, MODULE_DECL, NAMESPACE_DECL, DEFAULT_NAMESPACE_DECL,
  BOUNDARY_SPACE_DECL, BASE_URI_DECL, CONSTRUCTION_DECL, ORDERING_DECL, REVALIDATION_DECL,
  COPY_NAMESPACES_DECL, DECIMAL_FORMAT_DECL, COLLATION_DECL, EMPTY_ORDER_DECL, FT_OPTION_DECL,
  OPTION_DECL, SCHEMA_IMPORT, MODULE_IMPORT, CONTEXT_VALUE_DECL, VAR_DECL, FUNCTION_DECL, TYPE_DECL,
  RECORD_DECL, RECORD_FIELD, RECORD_EXTENDS, RECORD_WHERE, DECIMAL_FORMAT_PROPERTY,
  ANNOTATION, PARAMETERS, PARAMETER, EXTERNAL,

  // EXPRESSIONS ==================================================================================

  SEQUENCE, PARENTHESIZED, ENCLOSED,
  FLWOR, FOR_CLAUSE, FOR_BINDING, LET_CLAUSE, LET_BINDING, LET_STRUCT, WINDOW_CLAUSE, WINDOW_START,
  WINDOW_END, WHERE_CLAUSE, WHILE_CLAUSE, TRACE_CLAUSE, GROUP_CLAUSE, GROUP_SPEC, ORDER_CLAUSE,
  ORDER_SPEC, COUNT_CLAUSE, COLLATION, VARIABLE,
  QUANTIFIED, SWITCH, SWITCH_CASE, SWITCH_DEFAULT, TYPESWITCH, TYPESWITCH_CASE, TYPESWITCH_DEFAULT,
  IF, IF_BRANCH, TRY, CATCH, FINALLY,
  /** Binary and postfix operators, in ascending order of their precedence. */
  OR, AND, COMPARISON, FT_CONTAINS, OTHERWISE, CONCAT, RANGE, ADDITIVE, MULTIPLICATIVE, UNION,
  INTERSECT_EXCEPT, BUT_WITH, INSTANCE, TREAT, COERCE, CASTABLE, CAST, TRANSFORM_WITH, PIPELINE,
  ARROWS, ARROW, MAPPING, UNARY, VALIDATE, EXTENSION, PRAGMA, SIMPLE_MAP, PATH, STEP, TEST_UNION,
  DYNAMIC_TEST, PREDICATE, POSTFIX, LOOKUP, METHOD_CALL, ARGUMENTS, KEYWORD_ARGUMENT, PLACEHOLDER,
  VAR_REF, CONTEXT_VALUE, FUNCTION_CALL, FUNCTION_REF, INLINE_FUNCTION, ORDERED,
  MAP, MAP_ENTRY, ARRAY, CURLY_ARRAY, QNAME_LITERAL, BOOLEAN_LITERAL, NEGATIVE_LITERAL,
  STRING_TEMPLATE, STRING_CONSTRUCTOR,

  // CONSTRUCTORS =================================================================================

  DIR_ELEMENT, DIR_ATTRIBUTE, DIR_COMMENT, DIR_PI,
  COMP_DOCUMENT, COMP_ELEMENT, COMP_ATTRIBUTE, COMP_NAMESPACE, COMP_TEXT, COMP_COMMENT, COMP_PI,

  // TYPES ========================================================================================

  SEQUENCE_TYPE, EMPTY_SEQUENCE, ANNOTATED_TYPE, ITEM_TYPE, KIND_TEST, TYPE_NAME, AS_TYPE,
  FUNCTION_TYPE, MAP_TYPE, ARRAY_TYPE, RECORD_TYPE, ENUM_TYPE, CHOICE_TYPE, UNKNOWN_TYPE,
  CAST_TARGET,

  // UPDATES ======================================================================================

  INSERT, DELETE, RENAME, REPLACE, COPY_MODIFY, UPDATING_CALL,

  // FULL TEXT ====================================================================================

  FT_IGNORE, FT_SELECTION, FT_OR, FT_AND, FT_MILD_NOT, FT_NOT, FT_PRIMARY, FT_WORDS,
  FT_TIMES, FT_EXTENSION, FT_ORDERED, FT_WINDOW, FT_DISTANCE, FT_SCOPE, FT_CONTENT, FT_RANGE,
  FT_WEIGHT, FT_OPTION, FT_LOCATION, FT_STOP_WORDS,

  // ERRORS =======================================================================================

  /** Skipped input. */ ERROR,
  /** Inserted token or expression. */ MISSING;

  /** String of a token that is reported if it is missing (can be {@code null}). */
  final String string;

  /**
   * Constructor.
   */
  SyntaxKind() {
    this(null);
  }

  /**
   * Constructor for tokens.
   * @param string string (can be {@code null})
   */
  SyntaxKind(final String string) {
    this.string = string;
  }

  /**
   * Returns the kind of the expression for which this token is the operator.
   * @return kind (can be {@code null})
   */
  SyntaxKind operator() {
    return switch(this) {
      case EQUAL, NOT_EQUAL, LESS, LESS_EQUAL, GREATER, GREATER_EQUAL, PRECEDES, FOLLOWS ->
        COMPARISON;
      case PIPES -> CONCAT;
      case PLUS, MINUS -> ADDITIVE;
      case STAR, TIMES, DIVIDE -> MULTIPLICATIVE;
      case PIPE -> UNION;
      case THIN_ARROW -> PIPELINE;
      default -> null;
    };
  }

  /**
   * Checks if this is a name with or without URI.
   * @return result of check
   */
  public boolean eqName() {
    return this == NAME || this == URI_NAME;
  }
}
