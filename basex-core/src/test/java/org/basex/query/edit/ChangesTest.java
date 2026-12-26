package org.basex.query.edit;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.charset.*;

import org.basex.*;
import org.basex.io.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for changing several XQuery files.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ChangesTest extends SandboxTest {
  /**
   * Files.
   * @throws IOException I/O exception
   */
  @Test public void files() throws IOException {
    final String query = "not(not('ä')),\r\nnot(not(1))\r\n";
    final IOFile file = new IOFile(sandbox(), "changes.xq");
    file.write("\uFEFF" + query);
    final FileChange change = change(file);
    assertEquals(2, change.count());
    assertEquals("\uFEFF" + query, Token.string(change.before()));
    assertEquals("\uFEFF'ä',\r\n1\r\n", Token.string(change.after()));
    // syntax errors, invalid encodings
    for(final byte[] contents : new byte[][] { Token.token("not(not(1)) +"),
        "not(not('ä'))".getBytes(StandardCharsets.ISO_8859_1) }) {
      file.write(contents);
      assertNull(change(file));
    }
    // no matches
    file.write("1");
    assertEquals(0, change(file).count());
    // missing file
    assertNull(change(new IOFile(sandbox(), "missing.xq")));
  }

  /** Line endings of new code. */
  @Test public void newlines() {
    final IOFile file = new IOFile(sandbox(), "newlines.xq");
    for(final String nl : new String[] { "\n", "\r\n" }) {
      write(file, "not(not((1," + nl + "2))),\n3" + nl);
      assertEquals("(1," + nl + "2),\n3" + nl, Token.string(change(file).after()));
    }
  }

  /**
   * Removes double negations in a file.
   * @param file file
   * @return change (can be {@code null})
   */
  private static FileChange change(final IOFile file) {
    return CodePattern.get("not(not($a))").replace(file, CodePattern.get("$a"));
  }
}
