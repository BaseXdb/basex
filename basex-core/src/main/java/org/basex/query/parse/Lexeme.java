package org.basex.query.parse;

/**
 * Mutable token of the lexer.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class Lexeme {
  /** Kind. */
  SyntaxKind kind;
  /** Start offset (inclusive). */
  int start;
  /** End offset (exclusive). */
  int end;
  /** Keyword of a name (can be {@code null}). */
  Keyword keyword;
  /** Incomplete string or number. */
  boolean incomplete;
  /** Unclosed comment before the end of the input. */
  boolean unclosed;
}
