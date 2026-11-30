package org.basex.io;

import java.io.*;

import org.tukaani.xz.*;

/**
 * XZ streams via XZ for Java.
 * Separate class: refers to an optional external library (see {@link org.basex.util.ExternalLib}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class XzStreams {
  /** Private constructor. */
  private XzStreams() { }

  /**
   * Returns a decompressing input stream.
   * @param is input stream
   * @return decompressing stream
   * @throws IOException I/O exception
   */
  static InputStream input(final InputStream is) throws IOException {
    return new XZInputStream(is);
  }

  /**
   * Returns a compressing output stream.
   * @param os output stream
   * @return compressing stream
   * @throws IOException I/O exception
   */
  static OutputStream output(final OutputStream os) throws IOException {
    return new XZOutputStream(os, new LZMA2Options());
  }
}
