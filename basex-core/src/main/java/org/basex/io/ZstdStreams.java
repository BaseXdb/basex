package org.basex.io;

import java.io.*;

import io.airlift.compress.zstd.*;

/**
 * Zstandard streams via Aircompressor.
 * Separate class: refers to an optional external library (see {@link org.basex.util.ExternalLib}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class ZstdStreams {
  /** Private constructor. */
  private ZstdStreams() { }

  /**
   * Returns a decompressing input stream.
   * @param is input stream
   * @return decompressing stream
   */
  static InputStream input(final InputStream is) {
    return new ZstdInputStream(is);
  }

  /**
   * Returns a compressing output stream.
   * @param os output stream
   * @return compressing stream
   * @throws IOException I/O exception
   */
  static OutputStream output(final OutputStream os) throws IOException {
    return new ZstdOutputStream(os);
  }
}
