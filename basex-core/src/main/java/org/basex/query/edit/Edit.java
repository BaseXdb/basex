package org.basex.query.edit;

import java.util.*;

import org.basex.util.*;

/**
 * Replacement of a part of a text.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param start start position
 * @param end end position
 * @param text new text
 */
public record Edit(int start, int end, byte[] text) {
  /**
   * Returns edits for replacing ranges with the same text.
   * @param ranges start and end positions
   * @param text new text
   * @return edits
   */
  public static ArrayList<Edit> get(final List<int[]> ranges, final byte[] text) {
    final ArrayList<Edit> edits = new ArrayList<>(ranges.size());
    for(final int[] range : ranges) edits.add(new Edit(range[0], range[1], text));
    return edits;
  }

  /**
   * Applies edits to a text.
   * @param text text
   * @param edits edits in ascending order
   * @return new text
   */
  public static byte[] apply(final byte[] text, final List<Edit> edits) {
    final TokenBuilder tb = new TokenBuilder();
    int p = 0;
    for(final Edit edit : edits) {
      tb.add(text, p, edit.start).add(edit.text);
      p = edit.end;
    }
    return tb.add(text, p, text.length).finish();
  }
}
