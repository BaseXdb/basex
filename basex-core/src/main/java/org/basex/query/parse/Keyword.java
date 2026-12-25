package org.basex.query.parse;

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
  AFTER, ALL, ALLOWING, ANCESTOR(Flag.AXIS), ANCESTOR_OR_SELF(Flag.AXIS), AND(Precedence.AND), ANY,
  ARRAY(Flag.RESERVED), AS, ASCENDING, AT, ATTRIBUTE(Flag.KIND, Flag.AXIS),
  BASE_URI, BEFORE, BOUNDARY_SPACE, BUT(Precedence.BUT_WITH), BY,
  CASE, CAST(Precedence.CAST), CASTABLE(Precedence.CASTABLE), CATCH, CHILD(Flag.AXIS),
  COERCE(Precedence.COERCE), COLLATION, COMMENT(Flag.KIND), CONSTRUCTION,
  CONTAINS(Precedence.CONTAINS), CONTENT, CONTEXT, COPY, COPY_NAMESPACES, COUNT,
  DECIMAL_FORMAT, DECLARE, DEFAULT, DELETE, DESCENDANT(Flag.AXIS), DESCENDANT_OR_SELF(Flag.AXIS),
  DESCENDING, DIACRITICS, DIFFERENT, DISTANCE, DIV(Precedence.MULTIPLY), DOCUMENT,
  DOCUMENT_NODE(Flag.KIND),
  ELEMENT(Flag.KIND), ELSE, EMPTY, EMPTY_SEQUENCE, ENCODING, END, ENTIRE,
  ENUM(Flag.RESERVED), EQ(Precedence.COMPARISON), ERRORS, EVERY, EXACTLY,
  EXCEPT(Precedence.INTERSECT), EXTENDS, EXTERNAL,
  FALSE, FINALLY, FIRST, FIXED, FN(Flag.RESERVED), FOLLOWING(Flag.AXIS),
  FOLLOWING_OR_SELF(Flag.AXIS), FOLLOWING_SIBLING(Flag.AXIS), FOLLOWING_SIBLING_OR_SELF(Flag.AXIS),
  FOLLOWS(Precedence.COMPARISON), FOLLOWS_OR_IS(Precedence.COMPARISON), FOR, FROM, FT_OPTION, FTAND,
  FTNOT, FTOR, FUNCTION(Flag.RESERVED), FUZZY,
  GE(Precedence.COMPARISON), GREATEST, GROUP, GT(Precedence.COMPARISON),
  IDIV(Precedence.MULTIPLY), IF(Flag.RESERVED), IMPORT, IN, INHERIT, INSENSITIVE, INSERT,
  INSTANCE(Precedence.INSTANCE), INTERSECT(Precedence.INTERSECT), INTO, INVOKE,
  IS(Precedence.COMPARISON), IS_NOT(Precedence.COMPARISON), ITEM(Flag.RESERVED, Flag.AXIS),
  JNODE(Flag.KIND), KEY,
  LANGUAGE, LAST, LAX, LE(Precedence.COMPARISON), LEAST, LET, LEVELS, LOWERCASE,
  LT(Precedence.COMPARISON),
  MAP(Flag.RESERVED), MEMBER, MOD(Precedence.MULTIPLY), MODIFY, MODULE, MOST,
  NAMESPACE(Flag.AXIS), NAMESPACE_NODE(Flag.KIND), NE(Precedence.COMPARISON), NEXT,
  NO, NO_INHERIT, NO_PRESERVE, NODE(Flag.KIND), NODES, NOT,
  OCCURS, OF, ONLY, OPTION, OR(Precedence.OR), ORDER, ORDERED, ORDERING,
  OTHERWISE(Precedence.OTHERWISE),
  PARAGRAPH, PARAGRAPHS, PARENT(Flag.AXIS), PHRASE, PRECEDES(Precedence.COMPARISON),
  PRECEDES_OR_IS(Precedence.COMPARISON), PRECEDING(Flag.AXIS), PRECEDING_OR_SELF(Flag.AXIS),
  PRECEDING_SIBLING(Flag.AXIS), PRECEDING_SIBLING_OR_SELF(Flag.AXIS), PRESERVE, PREVIOUS,
  PROCESSING_INSTRUCTION(Flag.KIND),
  RECORD(Flag.RESERVED), RELATIONSHIP, RENAME, REPLACE, RETURN, REVALIDATION,
  SAME, SATISFIES, SCHEMA, SCHEMA_ATTRIBUTE(Flag.KIND),
  SCHEMA_ELEMENT(Flag.KIND), SCORE, SELF(Flag.AXIS), SENSITIVE, SENTENCE, SENTENCES,
  SKIP, SLIDING, SOME, STABLE, START, STEMMING, STOP, STRICT, STRIP, SWITCH(Flag.RESERVED),
  TEXT(Flag.KIND), THEN, THESAURUS, TIMES, TO(Precedence.RANGE), TRACE,
  TRANSFORM(Precedence.UPDATE), TREAT(Precedence.TREAT), TRUE, TRY, TUMBLING, TYPE(Flag.RESERVED),
  TYPESWITCH(Flag.RESERVED),
  UNION(Precedence.UNION), UNORDERED, UPDATE(Precedence.UPDATE), UPDATING, UPPERCASE, USING,
  VALIDATE, VALUE, VARIABLE, VERSION,
  WEIGHT, WHEN, WHERE, WHILE, WILDCARDS, WINDOW, WITH, WITHOUT, WORD, WORDS,
  XNODE(Flag.KIND), XQUERY;

  /** Properties of a keyword. */
  private enum Flag {
    /** Reserved function name. */
    RESERVED,
    /** Name of a node kind, which is reserved as well. */
    KIND,
    /** Name of an axis. */
    AXIS
  }

  /** Size of the hash table (power of two). */
  private static final int SIZE = 1024;
  /** Hash table with linear probing. */
  private static final Keyword[] TABLE = new Keyword[SIZE];
  /** Maximum length of a keyword. */
  static final int MAX;

  static {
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
  /** Precedence as binary operator ({@code 0}: no operator). */
  public final int precedence;
  /** Reserved function name. */
  final boolean reserved;
  /** Name of a node kind. */
  final boolean nodeKind;
  /** Name of an axis. */
  final boolean axis;
  /** Token. */
  private final byte[] token;

  /**
   * Constructor.
   * @param flags properties
   */
  Keyword(final Flag... flags) {
    this(0, flags);
  }

  /**
   * Constructor for operators.
   * @param precedence precedence
   * @param flags properties
   */
  Keyword(final int precedence, final Flag... flags) {
    this.precedence = precedence;
    boolean r = false, k = false, a = false;
    for(final Flag flag : flags) {
      r |= flag == Flag.RESERVED || flag == Flag.KIND;
      k |= flag == Flag.KIND;
      a |= flag == Flag.AXIS;
    }
    reserved = r;
    nodeKind = k;
    axis = a;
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
