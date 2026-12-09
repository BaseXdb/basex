package org.basex.gui.text;

import static org.basex.gui.GUIConstants.*;

import java.awt.*;

/**
 * This class defines syntax highlighting for CSV files: the colors of the columns alternate.
 * A mode consists of the column index (modulo the number of colors) and the kind of field.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class SyntaxCSV extends Syntax {
  /** Kind: unquoted field. */
  private static final int FIELD = 0;
  /** Kind: quoted field. */
  private static final int QUOTED = 1;
  /** Kind: characters after a quoted field (rejected by the parser). */
  private static final int INVALID = 2;
  /** Number of column colors. */
  private static final int COLORS = 5;

  /** Text the separator was detected in (can be {@code null}). */
  private byte[] detected;
  /** Field separator. */
  private int separator;

  @Override
  boolean code(final int mode) {
    return false;
  }

  @Override
  Color color(final int mode) {
    return (mode & 3) == INVALID ? error() : switch(mode >> 2) {
      case 0 -> blue;
      case 1 -> purple;
      case 2 -> cyan;
      case 3 -> middleGray;
      default -> green;
    };
  }

  @Override
  Color mode(final byte[] text, final int pos, final int end, final int ch, final int mode) {
    final int kind = mode & 3, column = mode >> 2;
    if(kind == QUOTED) {
      // doubled quotes are escaped quotes
      if(ch == '"') {
        if(cp(text, pos + 1) == '"') state[SKIP] = 1;
        else state[MODE] = column << 2 | INVALID;
      }
      return color(mode);
    }
    final int sep = separator(text);
    if(ch == sep || ch == '\n') {
      state[MODE] = ch == sep ? (column + 1) % COLORS << 2 | FIELD : FIELD;
      return plain;
    }
    final int prev = prev(text, pos);
    if(ch == '"' && (prev == 0 || prev == sep || prev == '\n')) state[MODE] = column << 2 | QUOTED;
    return color(mode);
  }

  /**
   * Returns the field separator of the specified text.
   * @param text text
   * @return separator
   */
  private int separator(final byte[] text) {
    if(text != detected) {
      int commas = 0, semicolons = 0, tabs = 0;
      boolean quoted = false;
      final int tl = text.length;
      // the scan stops at the first line break, even in quoted fields
      for(int p = 0; p < tl && text[p] != '\n'; p++) {
        final byte b = text[p];
        if(quoted) {
          if(b == '"') {
            if(cp(text, p + 1) == '"') p++;
            else quoted = false;
          }
        } else if(b == '"') {
          // quotes only start fields
          quoted = p == 0 || ",;\t".indexOf(text[p - 1]) != -1;
        } else {
          if(b == ',') commas++;
          else if(b == ';') semicolons++;
          else if(b == '\t') tabs++;
        }
      }
      separator = tabs > commas && tabs > semicolons ? '\t' : semicolons > commas ? ';' : ',';
      detected = text;
    }
    return separator;
  }
}
