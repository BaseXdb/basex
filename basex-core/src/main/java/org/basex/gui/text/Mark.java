package org.basex.gui.text;

/**
 * Mark in the margin of a line.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param message message
 * @param error error
 */
public record Mark(String message, boolean error) {
  /**
   * Merges this mark with another one of the same line.
   * @param mark other mark
   * @return merged mark
   */
  public Mark merge(final Mark mark) {
    return new Mark(message + " · " + mark.message, error || mark.error);
  }
}
