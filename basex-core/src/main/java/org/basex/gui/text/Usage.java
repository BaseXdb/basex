package org.basex.gui.text;

import static org.basex.util.Token.*;

import java.util.*;

import org.basex.query.edit.*;

/**
 * Usage of a function, type, variable or annotation, or code that matches a pattern.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param pos position in the text
 * @param line line number
 * @param code contents of the line
 */
public record Usage(int pos, int line, String code) {
  /** Maximum length of the shown code. */
  private static final int MAX = 100;

  /**
   * Finds the usages of a name in an XQuery text.
   * @param text text
   * @param decl name to be found
   * @return usages in ascending order
   */
  public static ArrayList<Usage> find(final byte[] text, final Declaration decl) {
    // most texts do not need to be parsed
    return contains(text, token(decl.local())) ?
      get(text, new XQueryCode(text).usages(decl)) : new ArrayList<>(0);
  }

  /**
   * Finds code in an XQuery text.
   * @param text text
   * @param pattern pattern
   * @return usages in ascending order
   */
  public static ArrayList<Usage> find(final byte[] text, final CodePattern pattern) {
    return get(text, pattern.find(text));
  }

  /**
   * Returns the usages for ranges of a text.
   * @param text text
   * @param ranges start and end positions in ascending order
   * @return usages
   */
  private static ArrayList<Usage> get(final byte[] text, final ArrayList<int[]> ranges) {
    final ArrayList<Usage> usages = new ArrayList<>();
    int line = 1, start = 0, p = 0;
    String code = null;
    for(final int[] range : ranges) {
      for(; p < range[0]; p++) {
        if(text[p] != '\n') continue;
        line++;
        start = p + 1;
        code = null;
      }
      if(code == null) {
        code = string(normalize(subtoken(text, start, TextEditor.eol(text, p))));
        if(code.length() > MAX) code = code.substring(0, MAX) + "…";
      }
      usages.add(new Usage(range[0], line, code));
    }
    return usages;
  }

  @Override
  public String toString() {
    return line + ": " + code;
  }
}
