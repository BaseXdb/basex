package org.basex.gui.text;

/**
 * Declaration of a function or variable in a text.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param name name of the declaration, preceded by its annotations
 * @param args parameter names of a function, enclosed in parentheses (empty for a variable)
 * @param pos position of the name in the text
 * @param line line in which the declaration occurs
 */
public record Declaration(String name, String args, int pos, int line) {
  /**
   * Returns the name without namespace prefix or braced URI (variables keep their dollar sign).
   * @return local name
   */
  public String local() {
    final boolean variable = name.startsWith("$");
    final int brace = name.startsWith("Q{", variable ? 1 : 0) ? name.indexOf('}') : -1;
    final int colon = name.indexOf(':', brace + 1);
    return brace == -1 && colon == -1 ? name :
      (variable ? "$" : "") + name.substring(Math.max(brace, colon) + 1);
  }

  @Override
  public String toString() {
    return name;
  }
}
