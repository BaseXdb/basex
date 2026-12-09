package org.basex.gui.text;

import org.basex.query.parse.gen.*;

/**
 * Literal spellings supplied by the generated grammar symbols.
 *
 * @author BaseX Team, BSD License
 */
final class XQuerySymbols {
  /** Private constructor. */
  private XQuerySymbols() { }

  /**
   * Returns a literal terminal's spelling, decoding the grammar's doubled apostrophes.
   * @param sym grammar symbol
   * @return spelling
   * @throws IllegalArgumentException if the symbol is not a literal terminal
   */
  static String spelling(final int sym) {
    final String name = Sym.symbol(sym);
    if(!Sym.isTerminal(sym) || !name.startsWith("'") || !name.endsWith("'"))
      throw new IllegalArgumentException("Not a literal terminal: " + name);
    return name.substring(1, name.length() - 1).replace("''", "'");
  }
}
