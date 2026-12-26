package org.basex.gui.text;

import org.basex.query.*;

/**
 * Mark in the margin of a line.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param message message
 * @param severity severity
 */
public record Mark(String message, Severity severity) {
  /**
   * Merges this mark with another one of the same line.
   * @param mark other mark
   * @return merged mark
   */
  public Mark merge(final Mark mark) {
    return new Mark(message + " · " + mark.message,
      severity.compareTo(mark.severity) > 0 ? severity : mark.severity);
  }
}
