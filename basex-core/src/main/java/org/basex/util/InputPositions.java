package org.basex.util;

import java.util.*;

import org.basex.query.util.*;
import org.basex.util.list.*;

/**
 * Converts byte offsets of a UTF-8 input to input infos. Lines are separated by newlines, columns
 * are counted in codepoints.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class InputPositions {
  /** Input. */
  private final byte[] input;
  /** Input path (can be {@code null}). */
  private final String path;
  /** ASCII flag. */
  private final boolean ascii;
  /** Start offsets of the lines. */
  private final int[] lines;

  /** Index of the most recently requested line. */
  private int lastLine;
  /** Most recently requested offset. */
  private int lastOffset;
  /** Column of the most recently requested offset. */
  private int lastColumn = 1;
  /** Origin of the most recently created input info (can be {@code null}). */
  private InputInfo.Origin origin;

  /**
   * Constructor.
   * @param input UTF-8 input with normalized line endings
   * @param path input path (can be {@code null})
   */
  public InputPositions(final byte[] input, final String path) {
    this.input = input;
    this.path = path;
    final IntList list = new IntList();
    list.add(0);
    boolean asc = true;
    final int il = input.length;
    for(int i = 0; i < il; i++) {
      final byte b = input[i];
      if(b < 0) asc = false;
      else if(b == '\n') list.add(i + 1);
    }
    ascii = asc;
    lines = list.finish();
  }

  /**
   * Creates input information.
   * @param offset byte offset
   * @param ns statically known namespaces (can be {@code null})
   * @param decl enclosing declaration (can be {@code null})
   * @return input info
   */
  public InputInfo info(final int offset, final NSScope ns, final String decl) {
    // input infos of the same scope share their origin
    if(origin == null || origin.decl != decl || origin.ns != ns) {
      origin = new InputInfo.Origin(path, decl, ns);
    }
    final int l = line(offset);
    return new InputInfo(origin, l + 1, column(offset, l));
  }

  /**
   * Returns the index of the line that contains an offset.
   * @param offset offset
   * @return line index
   */
  private int line(final int offset) {
    // positions are mostly requested in ascending order: check the last line first
    int l = lastLine;
    if(lines[l] > offset || l + 1 < lines.length && lines[l + 1] <= offset) {
      l = Arrays.binarySearch(lines, offset);
      if(l < 0) l = -l - 2;
      lastLine = l;
    }
    return l;
  }

  /**
   * Returns the column of an offset.
   * @param offset offset
   * @param line line index
   * @return column
   */
  private int column(final int offset, final int line) {
    final int start = lines[line];
    if(ascii) return offset - start + 1;

    // count from the last offset if it is in the same line and closer than the start of the line
    final int last = lastOffset;
    final boolean same = last >= start && (line + 1 == lines.length || last < lines[line + 1]);
    final int column = same && Math.abs(offset - last) < offset - start ?
      offset >= last ? lastColumn + count(last, offset) : lastColumn - count(offset, last) :
      1 + count(start, offset);
    lastOffset = offset;
    lastColumn = column;
    return column;
  }

  /**
   * Counts the codepoints between two offsets.
   * @param start start offset
   * @param end end offset
   * @return number of codepoints
   */
  private int count(final int start, final int end) {
    int c = 0;
    for(int i = start; i < end; i++) {
      if((input[i] & 0xC0) != 0x80) c++;
    }
    return c;
  }
}
