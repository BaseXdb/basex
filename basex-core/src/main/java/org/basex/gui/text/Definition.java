package org.basex.gui.text;

/**
 * Definition of a name referenced in a text.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param location location of the imported module that contains the definition
 *   ({@code null}: the definition is contained in the text)
 * @param name name, expanded for imported definitions (variables have a leading dollar sign)
 * @param pos position of the name in the text ({@code -1}: unknown)
 * @param start start of the referencing name
 * @param end end of the referencing name
 * @param arity argument count ({@code -1}: unknown)
 * @param type type reference
 */
record Definition(String location, String name, int pos, int start, int end, int arity,
    boolean type) {
  /**
   * Constructor without an argument count.
   * @param location module location
   * @param name name
   * @param pos declaration position
   * @param start reference start
   * @param end reference end
   */
  Definition(final String location, final String name, final int pos, final int start,
      final int end) {
    this(location, name, pos, start, end, -1, false);
  }

  /**
   * Indicates if the definition was found.
   * @return result of check
   */
  boolean found() {
    return location != null || pos != -1;
  }
}
