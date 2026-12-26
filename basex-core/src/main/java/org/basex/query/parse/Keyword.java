package org.basex.query.parse;

import java.util.*;

import org.basex.util.*;

/**
 * Keywords of the XQuery grammar, including Update, Full Text and the extensions of BaseX.
 * The lexer attaches keywords to names; the parser decides if a name is used as keyword.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
@SuppressWarnings("javadoc")
public enum Keyword {
  AFTER, ALL, ALLOWING, ANCESTOR, ANCESTOR_OR_SELF, AND(SyntaxKind.AND), ANY, ARRAY, AS, ASCENDING,
  AT, ATTRIBUTE,
  BASE_URI, BEFORE, BOUNDARY_SPACE, BUT(SyntaxKind.BUT_WITH), BY,
  CASE, CAST(SyntaxKind.CAST), CASTABLE(SyntaxKind.CASTABLE), CATCH, CHILD,
  COERCE(SyntaxKind.COERCE), COLLATION, COMMENT, CONSTRUCTION, CONTAINS(SyntaxKind.FT_CONTAINS),
  CONTENT, CONTEXT, COPY, COPY_NAMESPACES, COUNT,
  DECIMAL_FORMAT, DECLARE, DEFAULT, DELETE, DESCENDANT, DESCENDANT_OR_SELF, DESCENDING, DIACRITICS,
  DIFFERENT, DISTANCE, DIV(SyntaxKind.MULTIPLICATIVE), DOCUMENT, DOCUMENT_NODE,
  ELEMENT, ELSE, EMPTY, EMPTY_SEQUENCE, ENCODING, END, ENTIRE, ENUM, EQ(SyntaxKind.COMPARISON),
  ERRORS, EVERY, EXACTLY, EXCEPT(SyntaxKind.INTERSECT_EXCEPT), EXTENDS, EXTERNAL,
  FALSE, FINALLY, FIRST, FIXED, FN, FOLLOWING, FOLLOWING_OR_SELF, FOLLOWING_SIBLING,
  FOLLOWING_SIBLING_OR_SELF, FOLLOWS(SyntaxKind.COMPARISON), FOLLOWS_OR_IS(SyntaxKind.COMPARISON),
  FOR, FROM, FT_OPTION, FTAND, FTNOT, FTOR, FUNCTION, FUZZY,
  GE(SyntaxKind.COMPARISON), GREATEST, GROUP, GT(SyntaxKind.COMPARISON),
  IDIV(SyntaxKind.MULTIPLICATIVE), IF, IMPORT, IN, INHERIT, INSENSITIVE, INSERT,
  INSTANCE(SyntaxKind.INSTANCE), INTERSECT(SyntaxKind.INTERSECT_EXCEPT), INTO, INVOKE,
  IS(SyntaxKind.COMPARISON), IS_NOT(SyntaxKind.COMPARISON), ITEM,
  JNODE, KEY,
  LANGUAGE, LAST, LAX, LE(SyntaxKind.COMPARISON), LEAST, LET, LEVELS, LOWERCASE,
  LT(SyntaxKind.COMPARISON),
  MAP, MEMBER, MOD(SyntaxKind.MULTIPLICATIVE), MODIFY, MODULE, MOST,
  NAMESPACE, NAMESPACE_NODE, NE(SyntaxKind.COMPARISON), NEXT, NO, NO_INHERIT, NO_PRESERVE, NODE,
  NODES, NOT,
  OCCURS, OF, ONLY, OPTION, OR(SyntaxKind.OR), ORDER, ORDERED, ORDERING,
  OTHERWISE(SyntaxKind.OTHERWISE),
  PARAGRAPH, PARAGRAPHS, PARENT, PHRASE, PRECEDES(SyntaxKind.COMPARISON),
  PRECEDES_OR_IS(SyntaxKind.COMPARISON), PRECEDING, PRECEDING_OR_SELF, PRECEDING_SIBLING,
  PRECEDING_SIBLING_OR_SELF, PRESERVE, PREVIOUS, PROCESSING_INSTRUCTION,
  RECORD, RELATIONSHIP, RENAME, REPLACE, RETURN, REVALIDATION,
  SAME, SATISFIES, SCHEMA, SCHEMA_ATTRIBUTE, SCHEMA_ELEMENT, SCORE, SELF, SENSITIVE, SENTENCE,
  SENTENCES, SKIP, SLIDING, SOME, STABLE, START, STEMMING, STOP, STRICT, STRIP, SWITCH,
  TEXT, THEN, THESAURUS, TIMES, TO(SyntaxKind.RANGE), TRACE, TRANSFORM(SyntaxKind.TRANSFORM_WITH),
  TREAT(SyntaxKind.TREAT), TRUE, TRY, TUMBLING, TYPE, TYPESWITCH,
  UNION(SyntaxKind.UNION), UNORDERED, UPDATE(SyntaxKind.TRANSFORM_WITH), UPDATING, UPPERCASE, USING,
  VALIDATE, VALUE, VARIABLE, VERSION,
  WEIGHT, WHEN, WHERE, WHILE, WILDCARDS, WINDOW, WITH, WITHOUT, WORD, WORDS,
  XNODE, XQUERY;

  /** Names of node kinds. */
  static final Set<Keyword> KINDS = EnumSet.of(ATTRIBUTE, COMMENT, DOCUMENT_NODE, ELEMENT, JNODE,
    NAMESPACE_NODE, NODE, PROCESSING_INSTRUCTION, SCHEMA_ATTRIBUTE, SCHEMA_ELEMENT, TEXT, XNODE);
  /** Reserved function names, including the names of node kinds. */
  static final Set<Keyword> RESERVED = EnumSet.of(ARRAY, ENUM, FN, FUNCTION, IF, ITEM, MAP, RECORD,
    SWITCH, TYPE, TYPESWITCH);
  /** Names of axes. */
  static final Set<Keyword> AXES = EnumSet.of(ANCESTOR, ANCESTOR_OR_SELF, ATTRIBUTE, CHILD,
    DESCENDANT, DESCENDANT_OR_SELF, FOLLOWING, FOLLOWING_OR_SELF, FOLLOWING_SIBLING,
    FOLLOWING_SIBLING_OR_SELF, ITEM, NAMESPACE, PARENT, PRECEDING, PRECEDING_OR_SELF,
    PRECEDING_SIBLING, PRECEDING_SIBLING_OR_SELF, SELF);

  /** Size of the hash table (power of two). */
  private static final int SIZE = 1024;
  /** Hash table with linear probing. */
  private static final Keyword[] TABLE = new Keyword[SIZE];
  /** Maximum length of a keyword. */
  static final int MAX;

  static {
    RESERVED.addAll(KINDS);
    int max = 0;
    for(final Keyword keyword : values()) {
      int h = 0;
      for(final byte b : keyword.token) h = hash(h, b);
      h &= SIZE - 1;
      while(TABLE[h] != null) h = h + 1 & SIZE - 1;
      TABLE[h] = keyword;
      max = Math.max(max, keyword.token.length);
    }
    MAX = max;
  }

  /** Keyword as it occurs in a query. */
  public final String string;
  /** Kind of the expression for which the keyword is the operator (can be {@code null}). */
  final SyntaxKind operator;
  /** Token. */
  private final byte[] token;

  /**
   * Constructor.
   */
  Keyword() {
    this(null);
  }

  /**
   * Constructor for operators.
   * @param operator kind of the expression (can be {@code null})
   */
  Keyword(final SyntaxKind operator) {
    this.operator = operator;
    string = Enums.string(this);
    token = Token.token(string);
  }

  /**
   * Adds a byte to a hash code.
   * @param hash hash code
   * @param b byte
   * @return new hash code
   */
  static int hash(final int hash, final byte b) {
    return hash * 31 + b;
  }

  /**
   * Returns the keyword for a name.
   * @param input input
   * @param start start of the name
   * @param length length of the name
   * @param hash hash code of the name
   * @return keyword (can be {@code null})
   */
  static Keyword get(final byte[] input, final int start, final int length, final int hash) {
    for(int h = hash & SIZE - 1;; h = h + 1 & SIZE - 1) {
      final Keyword keyword = TABLE[h];
      if(keyword == null) return null;
      final byte[] token = keyword.token;
      if(token.length == length && Token.startsWith(input, token, start)) return keyword;
    }
  }

  @Override
  public String toString() {
    return string;
  }
}
