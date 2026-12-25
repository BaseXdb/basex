package org.basex.util;

import java.util.*;

/**
 * Base class for parsing simple inputs, such as database commands or dates.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class InputParser {
  /** Input string as codepoints. */
  public final int[] input;
  /** Input length. */
  public final int length;

  /** Input path. */
  public String path;
  /** Current input position. */
  public int pos;

  /**
   * Constructor.
   * @param input input
   */
  public InputParser(final String input) {
    // convert to codepoints, normalize newlines (surrogate pairs and CRLF shrink, nothing grows)
    final int sl = input.length();
    final int[] cps = new int[sl];
    int l = 0;
    for(int s = 0; s < sl;) {
      int cp = input.codePointAt(s);
      s += Character.charCount(cp);
      if(cp == '\r') {
        cp = '\n';
        if(s < sl && input.charAt(s) == '\n') s++;
      }
      cps[l++] = cp;
    }
    this.input = l == sl ? cps : Arrays.copyOf(cps, l);
    length = l;
  }

  /**
   * Checks if more characters are found.
   * @return result of check
   */
  public final boolean more() {
    return pos < length;
  }

  /**
   * Returns the current character.
   * @return current character
   */
  public final int current() {
    final int i = pos;
    return i < length ? input[i] : 0;
  }

  /**
   * Returns the next character.
   * @return next character, or {@code 0} if string is exhausted
   */
  protected final int next() {
    final int i = pos + 1;
    return i < length ? input[i] : 0;
  }

  /**
   * Consumes the next character.
   * @return next character, or {@code 0} if string is exhausted
   */
  public final int consume() {
    return pos < length ? input[pos++] : 0;
  }

  /**
   * Peeks forward and consumes the character if it equals the specified one.
   * @param cp character to consume
   * @return true if character was found
   */
  public final boolean consume(final int cp) {
    final int i = pos;
    if(i >= length || cp != input[i]) return false;
    ++pos;
    return true;
  }

  /**
   * Peeks forward and consumes the string if it equals the specified one.
   * @param string string to consume
   * @return true if string was found
   */
  public final boolean consume(final String string) {
    int i = pos;
    final int l = string.length();
    if(i + l > length) return false;
    for(int s = 0; s < l; s++) {
      if(input[i++] != string.charAt(s)) return false;
    }
    pos = i;
    return true;
  }

  /**
   * Returns the current character as string.
   * @return current character
   */
  protected final String currentAsString() {
    return Strings.describe(more() ? current() : -1);
  }

  /**
   * Creates input information.
   * @return input info
   */
  public final InputInfo info() {
    final int p = Math.min(pos, length);
    int line = 1, start = 0;
    for(int i = 0; i < p; i++) {
      if(input[i] == '\n') {
        line++;
        start = i + 1;
      }
    }
    return new InputInfo(path, line, p - start + 1);
  }
}
