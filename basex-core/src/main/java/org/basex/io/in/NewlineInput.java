package org.basex.io.in;

import java.io.*;

import org.basex.io.*;
import org.basex.util.*;

/**
 * This class provides convenient access to text input. System dependent
 * line breaks ({@code \r\n}, {@code \n}, {@code \r}) will be normalized to
 * newline characters {@code \n}, and the input encoding will be guessed by
 * analyzing the first bytes.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class NewlineInput extends TextInput {
  /** Next value ({@code -2} means no caching). */
  private int next = -2;
  /** Normalize XML 1.1 line ends. */
  private boolean xml11;

  /**
   * Constructor.
   * @param is input stream
   * @throws IOException I/O exception
   */
  public NewlineInput(final InputStream is) throws IOException {
    this(is, null);
  }

  /**
   * Constructor.
   * @param is input stream
   * @param encoding encoding (ignored if {@code null})
   * @throws IOException I/O exception
   */
  public NewlineInput(final InputStream is, final String encoding) throws IOException {
    super(is, encoding);
  }

  /**
   * Constructor.
   * @param in input
   * @throws IOException I/O exception
   */
  public NewlineInput(final IO in) throws IOException {
    this(in, null);
  }

  /**
   * Constructor.
   * @param in input
   * @param encoding encoding (ignored if {@code null})
   * @throws IOException I/O exception
   */
  public NewlineInput(final IO in, final String encoding) throws IOException {
    super(in, encoding);
  }

  @Override
  public NewlineInput fallback(final boolean flag) {
    super.fallback(flag);
    return this;
  }

  /**
   * Normalizes the XML 1.1 line ends NEL and LS.
   */
  void xml11() {
    xml11 = true;
  }

  @Override
  public byte[] content() throws IOException {
    return cache().finish();
  }

  @Override
  public int read() throws IOException {
    int n = next;
    if(n == -2) {
      n = super.read();
    } else {
      next = -2;
    }
    if(n == '\r') {
      n = super.read();
      if(n != '\n' && !(xml11 && n == 0x85)) next = n;
      return '\n';
    }
    return xml11 && (n == 0x85 || n == 0x2028) ? '\n' : n;
  }

  @Override
  int copyText(final TokenBuilder tb, final boolean xml) {
    return next == -2 ? super.copyText(tb, xml) : 0;
  }

  /**
   * Reads and returns a single line.
   * @return line or {@code null}
   * @throws IOException I/O exception
   */
  public String readLine() throws IOException {
    final TokenBuilder tb = new TokenBuilder();
    return readLine(tb) ? tb.toString() : null;
  }

  /**
   * Copies a single line to the specified token builder.
   * @param tb token builder to be filled
   * @return {@code true} if more input was found
   * @throws IOException I/O exception
   */
  public boolean readLine(final TokenBuilder tb) throws IOException {
    tb.reset();
    while(true) {
      copyText(tb, false);
      final int ch = read();
      if(ch == -1) return !tb.isEmpty();
      if(ch == '\n') return true;
      tb.add(ch);
    }
  }
}
