package org.basex.query.parse;

import org.basex.query.*;

/**
 * Syntax error.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 *
 * @param error query error
 * @param offset offset
 * @param args error arguments
 */
public record SyntaxError(QueryError error, int offset, Object... args) {
  /**
   * Returns the error message.
   * @return message
   */
  public String message() {
    return error.get(null, args).getLocalizedMessage();
  }
}
