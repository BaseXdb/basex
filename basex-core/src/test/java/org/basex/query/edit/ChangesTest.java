package org.basex.query.edit;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.charset.*;
import java.util.*;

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
    final Changes changes = changes();
    final IOFile file = new IOFile(sandbox(), "changes.xq");
    file.write("\uFEFF" + query);
    changes.add(file);
    // syntax errors, invalid encodings, other files
    final IOFile other = new IOFile(sandbox(), "other.xq");
    for(final byte[] contents : new byte[][] { Token.token("not(not(1)) +"),
        "not(not('ä'))".getBytes(StandardCharsets.ISO_8859_1), Token.token("1") }) {
      other.write(contents);
      changes.add(other);
    }
    // missing file
    changes.add(new IOFile(sandbox(), "missing.xq"));
    assertEquals(3, changes.skipped());
    assertEquals(Set.of(file.path()), changes.files().keySet());
    final FileChange change = changes.files().get(file.path());
    assertEquals(2, change.count());
    assertEquals("\uFEFF" + query, Token.string(change.before()));
    assertEquals("\uFEFF'ä',\r\n1\r\n", Token.string(change.after()));
  }

  /** Line endings of new code. */
  @Test public void newlines() {
    final IOFile file = new IOFile(sandbox(), "newlines.xq");
    for(final String nl : new String[] { "\n", "\r\n" }) {
      write(file, "not(not((1," + nl + "2))),\n3" + nl);
      final Changes changes = changes();
      changes.add(file);
      assertEquals("(1," + nl + "2),\n3" + nl,
        Token.string(changes.files().get(file.path()).after()));
    }
  }

  /**
   * Returns changes that remove double negations.
   * @return changes
   */
  private static Changes changes() {
    return new Changes(CodePattern.get("not(not($a))"), CodePattern.get("$a"));
  }
}
