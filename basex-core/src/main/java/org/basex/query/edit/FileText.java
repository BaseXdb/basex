package org.basex.query.edit;

import static org.basex.util.Token.*;

import java.io.*;
import java.util.*;

import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.query.parse.*;

/**
 * Text of a file, parts of which can be replaced without changing its line endings.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class FileText {
  /** UTF-8 byte order mark. */
  private static final byte[] BOM = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };

  /** Original contents. */
  private final byte[] contents;
  /** Length of the byte order mark. */
  private final int bom;
  /** Contents are valid UTF-8 and can be changed without loss. */
  final boolean writable;
  /** Decoded contents with normalized line endings. */
  final byte[] input;

  /**
   * Constructor.
   * @param file file
   * @throws IOException I/O exception
   */
  FileText(final IOFile file) throws IOException {
    contents = file.read();
    try(TextInput ti = new TextInput(new IOContent(contents))) {
      final String string = ti.cache().toString();
      final byte[] decoded = token(string);
      bom = contents.length - decoded.length;
      writable = eq(contents, decoded) || eq(contents, concat(BOM, decoded));
      input = SyntaxTree.input(string);
    }
  }

  /**
   * Applies edits to the contents.
   * @param edits edits of the normalized contents in ascending order
   * @return change with original line endings
   */
  FileChange apply(final List<Edit> edits) {
    // new lines adopt the first line ending of the file
    final int nl = indexOf(contents, '\n');
    final boolean crlf = nl > 0 && contents[nl - 1] == '\r';
    final ArrayList<Edit> list = new ArrayList<>();
    int c = bom, i = 0;
    for(final Edit edit : edits) {
      final int start = offset(c, edit.start() - i);
      c = offset(start, edit.end() - edit.start());
      i = edit.end();
      list.add(new Edit(start, c, crlf ? replace(edit.text(), token("\n"), token("\r\n")) :
        edit.text()));
    }
    return new FileChange(contents, Edit.apply(contents, list), edits.size());
  }

  /**
   * Returns the offset of the original contents after a number of normalized bytes.
   * @param offset start offset
   * @param count number of bytes of the normalized contents
   * @return offset
   */
  private int offset(final int offset, final int count) {
    int c = offset;
    for(int n = 0; n < count; n++) {
      // carriage returns in front of newlines are not part of the normalized contents
      if(contents[c] == '\r' && c + 1 < contents.length && contents[c + 1] == '\n') c++;
      c++;
    }
    return c;
  }
}
