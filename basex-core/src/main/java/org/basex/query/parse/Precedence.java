package org.basex.query.parse;

/**
 * Precedences of binary and postfix operators, in ascending order.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class Precedence {
  /** Or. */
  static final int OR = 1;
  /** And. */
  static final int AND = 2;
  /** Value, general and node comparisons. */
  static final int COMPARISON = 3;
  /** Full-text expression. */
  static final int CONTAINS = 4;
  /** Otherwise. */
  static final int OTHERWISE = 5;
  /** String concatenation. */
  static final int CONCAT = 6;
  /** Range. */
  static final int RANGE = 7;
  /** Addition and subtraction. */
  static final int ADD = 8;
  /** Multiplication and division. */
  static final int MULTIPLY = 9;
  /** Union. */
  static final int UNION = 10;
  /** Intersect and except. */
  static final int INTERSECT = 11;
  /** But with. */
  static final int BUT_WITH = 12;
  /** Instance of. */
  static final int INSTANCE = 13;
  /** Treat as. */
  static final int TREAT = 14;
  /** Coerce as. */
  static final int COERCE = 15;
  /** Castable as. */
  static final int CASTABLE = 16;
  /** Cast as. */
  static final int CAST = 17;
  /** Transform with, update. */
  static final int UPDATE = 18;
  /** Pipeline. */
  static final int PIPELINE = 19;

  /** Private constructor. */
  private Precedence() { }
}
