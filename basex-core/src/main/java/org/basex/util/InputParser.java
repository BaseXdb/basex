package org.basex.util;

import static org.basex.core.Text.*;
import static org.basex.util.Token.*;

import java.util.*;

import org.basex.query.util.*;
import org.basex.util.list.*;

/**
 * Base class for parsing various inputs, such as database commands or queries.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class InputParser {
  /** Parsing exception. */
  private static final String FOUND = ", found '%'";

  /** Input string as codepoints. */
  public final int[] input;
  /** Input length. */
  public final int length;

  /** Input path. */
  public String path;
  /** Current input position. */
  public int pos;
  /** Marked input position. */
  public int mark;
  /** Start positions of the lines (can be {@code null}). */
  private int[] lines;
  /** Index of the most recently requested line. */
  private int lastLine;
  /** Origin of the most recently created input info (can be {@code null}). */
  private InputInfo.Origin origin;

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
   * Checks if the current character equals the specified one.
   * @param cp character to be checked
   * @return result of check
   */
  public final boolean current(final int cp) {
    final int i = pos;
    return i < length && cp == input[i];
  }

  /**
   * Remembers the current position.
   */
  protected final void mark() {
    mark = pos;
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
   * Checks if the specified character is a quote.
   * @param cp character to be checked
   * @return result
   */
  protected static boolean quote(final int cp) {
    return cp == '"' || cp == '\'';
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
   * Returns a "found" string, containing the current name, number or character.
   * @return completion
   */
  protected final byte[] found() {
    final int cp = current();
    if(cp == 0) return EMPTY;
    int e = pos + 1;
    if(XMLToken.isNCStartChar(cp) || digit(cp)) {
      while(e < length && (XMLToken.isNCChar(input[e]) || input[e] == ':' && e + 1 < length &&
          XMLToken.isNCStartChar(input[e + 1]))) e++;
    }
    return Util.inf(FOUND, e == pos + 1 ? currentAsString() : substring(pos, e));
  }

  /**
   * Returns a maximum of 15 remaining characters that have not yet been parsed.
   * @return query substring
   */
  protected final String remaining() {
    final TokenBuilder tb = new TokenBuilder();
    final int pl = Math.min(length, pos + 15);
    int p = pos;
    for(; p < pl; p++) {
      final int cp = input[p];
      if(cp == '\n') break;
      tb.add(cp);
    }
    while(p < length && ws(input[p])) p++;
    return tb + (p == length ? "" : DOTS);
  }

  /**
   * Returns an input substring.
   * @param s start index
   * @param e end index
   * @return substring
   */
  public final TokenBuilder substring(final int s, final int e) {
    final TokenBuilder tb = new TokenBuilder();
    for(int i = s; i < e; i++) tb.add(input[i]);
    return tb;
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
  public InputInfo info() {
    return info(null, null);
  }

  /**
   * Creates input information.
   * @param ns statically known namespaces (can be {@code null})
   * @param decl enclosing declaration (can be {@code null})
   * @return input info
   */
  protected final InputInfo info(final NSScope ns, final String decl) {
    final int p = Math.min(pos, length), l = line(p);
    // input infos of the same scope share their origin
    if(origin == null || origin.path != path || origin.decl != decl || origin.ns != ns) {
      origin = new InputInfo.Origin(path, decl, ns);
    }
    return new InputInfo(origin, l + 1, p - lines[l] + 1);
  }

  /**
   * Returns the index of the line that contains the specified position.
   * @param position position
   * @return line index
   */
  private int line(final int position) {
    if(lines == null) {
      final IntList list = new IntList();
      list.add(0);
      for(int i = 0; i < length; i++) {
        if(input[i] == '\n') list.add(i + 1);
      }
      lines = list.finish();
    }
    final int[] ls = lines;
    // positions are mostly requested in ascending order: check the last line first
    int l = lastLine;
    if(ls[l] > position || l + 1 < ls.length && ls[l + 1] <= position) {
      l = Arrays.binarySearch(ls, position);
      if(l < 0) l = -l - 2;
      lastLine = l;
    }
    return l;
  }
}
