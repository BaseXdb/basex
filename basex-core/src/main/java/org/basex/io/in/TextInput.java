package org.basex.io.in;

import static org.basex.util.Strings.*;

import java.io.*;
import java.util.regex.*;

import org.basex.io.*;
import org.basex.util.*;

/**
 * This class provides buffered access to textual input.
 * The input encoding will initially be guessed by analyzing the first bytes;
 * it can also be explicitly set by calling {@link #encoding(String)}.
 * UTF-8 will be used as default encoding.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class TextInput extends BufferInput {
  /** Encoding in an XML declaration. */
  private static final Pattern XML_ENCODING = Pattern.compile("""
<\\?xml\\s+version\\s*=\\s*['\"][^'\"]*['\"]\\s+encoding\\s*=\\s*['\"]([A-Za-z][\\w.-]*)['\"]""");
  /** Decoder. */
  private TextDecoder decoder;
  /** Replace invalid input with Unicode replacement character. */
  private boolean fallback = true;

  /**
   * Constructor.
   * @param is input stream
   * @throws IOException I/O exception
   */
  public TextInput(final InputStream is) throws IOException {
    this(is, null);
  }

  /**
   * Constructor.
   * @param is input stream
   * @param encoding encoding (ignored if {@code null})
   * @throws IOException I/O exception
   */
  public TextInput(final InputStream is, final String encoding) throws IOException {
    super(is);
    guess(encoding);
  }

  /**
   * Constructor.
   * @param io input
   * @throws IOException I/O exception
   */
  public TextInput(final IO io) throws IOException {
    this(io, null);
  }

  /**
   * Constructor.
   * @param io input
   * @param encoding encoding (ignored if {@code null})
   * @throws IOException I/O exception
   */
  public TextInput(final IO io, final String encoding) throws IOException {
    super(io);
    guess(encoding);
  }

  /**
   * Constructor for already decoded input, bypassing the encoding detection.
   * @param array array input
   * @param decoder decoder
   */
  private TextInput(final byte[] array, final TextDecoder decoder) {
    super(new ArrayInput(array));
    this.decoder = decoder;
  }

  /**
   * Returns a text input for an already decoded UTF-8 token.
   * @param token token
   * @return text input
   */
  public static TextInput get(final byte[] token) {
    return new TextInput(token, new TextDecoder.UTF8());
  }

  /**
   * Reads the first bytes of the input stream to guess the text encoding.
   * @param encoding encoding (ignored if {@code null})
   * @throws IOException I/O exception
   */
  private void guess(final String encoding) throws IOException {
    try {
      mark(0);
      final int a = readByte(), b = readByte(), c = readByte(), d = readByte();
      String enc = normEncoding(encoding, false);
      int skip = 0;
      if(Strings.eq(enc, UTF8, null) && a == 0xEF && b == 0xBB && c == 0xBF) {
        enc = UTF8;
        skip = 3;
      } else if(Strings.eq(enc, UTF16, UTF16LE, null) && a == 0xFF && b == 0xFE) {
        enc = UTF16LE;
        skip = 2;
      } else if(Strings.eq(enc, UTF16, UTF16BE, null) && a == 0xFE && b == 0xFF) {
        enc = UTF16BE;
        skip = 2;
      } else if(Strings.eq(enc, UTF16, null) && a == '<' && b == 0 && c == '?' && d == 0) {
        enc = UTF16LE;
      } else if(Strings.eq(enc, UTF16, null) && a == 0 && b == '<' && c == 0 && d == '?') {
        enc = UTF16BE;
      } else if(Strings.eq(enc, UTF16)) {
        enc = UTF16BE;
      } else if(enc == null) {
        enc = UTF8;
      }
      reset();
      for(int s = 0; s < skip; s++) readByte();
      decoder = TextDecoder.get(enc);
    } catch(final IOException ex) {
      close();
      throw ex;
    }
  }

  /**
   * Checks the input for valid XML characters and throws an exception if invalid
   * characters are found.
   * @param flag flag to be set
   * @return self reference
   */
  public TextInput fallback(final boolean flag) {
    fallback = flag;
    decoder.fallback = flag;
    return this;
  }

  /**
   * Sets a new encoding.
   * @param encoding encoding (ignored if {@code null} or an empty string)
   * @return self reference
   * @throws IOException I/O exception
   */
  public TextInput encoding(final String encoding) throws IOException {
    if(encoding != null && !encoding.isEmpty()) {
      final String enc = normEncoding(encoding, false);
      decoder = TextDecoder.get(!Strings.eq(enc, UTF16) ? enc :
        decoder.encoding.equals(UTF16LE) ? UTF16LE : UTF16BE);
      decoder.fallback = fallback;
    }
    return this;
  }

  /**
   * Adopts the supported encoding of an XML declaration at the start of the input.
   * @return self reference
   * @throws IOException I/O exception
   */
  public TextInput xmlEncoding() throws IOException {
    final TextDecoder peek = TextDecoder.get(decoder.encoding);
    final StringBuilder sb = new StringBuilder();
    mark(0);
    for(int cp; sb.length() < 256 && (cp = peek.read(this)) != -1 && cp != '>';) {
      sb.appendCodePoint(cp);
    }
    reset();
    final Matcher matcher = XML_ENCODING.matcher(sb);
    return matcher.lookingAt() && checkEncoding(matcher.group(1)) == null ?
      encoding(matcher.group(1)) : this;
  }

  /**
   * Returns the encoding.
   * @return encoding
   */
  public String encoding() {
    return decoder.encoding;
  }

  /**
   * Returns the next codepoint.
   * @return next codepoint
   * @throws IOException I/O exception
   */
  @Override
  public int read() throws IOException {
    final int cp = decoder.read(this);
    if(cp != -1 && !XMLToken.valid11(cp)) {
      if(fallback) return Token.REPLACEMENT;
      throw new InputException(cp);
    }
    return cp;
  }

  /**
   * Copies buffered ASCII characters to the token builder, up to the next control character
   * other than tab, or the next XML delimiter.
   * @param tb token builder
   * @param xml stop at XML delimiters
   * @return number of copied characters
   */
  int copyText(final TokenBuilder tb, final boolean xml) {
    if(!(decoder instanceof TextDecoder.UTF8)) return 0;
    final byte[] buf = array;
    final int s = bpos, e = bsize;
    int p = s;
    if(xml) {
      for(byte b; p < e && ((b = buf[p]) >= ' ' && b < 0x7F || b == '\t') && b != '<' &&
        b != '&' && b != ']'; p++);
    } else {
      for(byte b; p < e && ((b = buf[p]) >= ' ' || b == '\t'); p++);
    }
    tb.add(buf, s, p);
    bpos = p;
    return p - s;
  }

  @Override
  public byte[] content() throws IOException {
    // read input in one go; adopt it verbatim, or decode it in memory
    final byte[] bytes = super.content();
    return decoder.adoptable(bytes) ? bytes :
      new TextInput(bytes, decoder).fallback(fallback).cache().finish();
  }

  /**
   * Retrieves the whole text and closes the stream.
   * @return token builder instance
   * @throws IOException I/O exception
   */
  public final TokenBuilder cache() throws IOException {
    try {
      final TokenBuilder tb = new TokenBuilder(Array.initialCapacity(length));
      while(true) {
        copyText(tb, false);
        final int ch = read();
        if(ch == -1) return tb;
        tb.add(ch);
      }
    } finally {
      close();
    }
  }
}
