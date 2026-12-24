package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;

import org.basex.*;
import org.basex.io.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * This class tests the functions of the File Module.
 *
 * @author BaseX Team, BSD License
 * @author Rositsa Shadura
 * @author Christian Gruen
 */
public final class FileModuleTest extends SandboxTest {
  /** Test path. */
  private static final String PATH = sandbox().path();
  /** Test path. */
  private static final String PATH1 = PATH + NAME;
  /** Test path. */
  private static final String PATH2 = PATH + NAME + '2';
  /** Test path. */
  private static final String PATH3 = PATH + NAME + "/x";
  /** Test path. */
  private static final String PATH4 = PATH + NAME + "/x/y";
  /** Test path, detouring via the parent directory. */
  private static final String RELPATH1 = PATH + "../" + sandbox().name() + '/' + NAME;

  /** Initializes the test. */
  @AfterEach public void init() {
    new IOFile(PATH4).delete();
    new IOFile(PATH3).delete();
    new IOFile(PATH2).delete();
    new IOFile(PATH1).delete();
  }

  /** Test method. */
  @Test public void append() {
    final Function func = _FILE_APPEND;
    // successful queries
    error(func.args(PATH, " ()"), FILE_IS_DIR_X);
    error(func.args(PATH4, " ()"), FILE_NO_DIR_X);

    query(func.args(PATH1, 0));
    query(_FILE_SIZE.args(PATH1), 1);
    query(func.args(PATH1, 0, " ()"));
    query(_FILE_SIZE.args(PATH1), 2);
    query(_FILE_DELETE.args(PATH1));

    query(func.args(PATH1, "a\u00e4", " { 'encoding': 'CP1252' }"));
    query(_FILE_READ_TEXT.args(PATH1, "CP1252"), "a\u00e4");
    query(_FILE_DELETE.args(PATH1));

    query(func.args(PATH1, "<a/>", " { 'method': 'text' }"));
    query(_FILE_READ_TEXT.args(PATH1), "<a/>");
  }

  /** Test method. */
  @Test public void appendBinary() {
    final Function func = _FILE_APPEND_BINARY;
    // queries
    final String bin = " xs:base64Binary('MA==')";
    error(func.args(PATH, bin), FILE_IS_DIR_X);
    error(_FILE_WRITE_BINARY.args(PATH1, "NoBinary"), INVTYPE_X);

    query(func.args(PATH1, bin));
    query(_FILE_SIZE.args(PATH1), 1);
    query(func.args(PATH1, bin));
    query(_FILE_READ_TEXT.args(PATH1), "00");
  }

  /** Test method. */
  @Test public void appendText() {
    final Function func = _FILE_APPEND_TEXT;
    // queries
    error(func.args(PATH, "x"), FILE_IS_DIR_X);
    error(func.args(PATH1, " 123"), INVTYPE_X);

    query(func.args(PATH1, "x"));
    query(_FILE_SIZE.args(PATH1), 1);
    query(func.args(PATH1, "\u00fc", "US-ASCII"));
    query(_FILE_READ_TEXT.args(PATH1), "x?");
  }

  /** Test method. */
  @Test public void appendTextLines() {
    final Function func = _FILE_APPEND_TEXT_LINES;
    // queries
    error(func.args(PATH, "x"), FILE_IS_DIR_X);
    error(func.args(PATH1, 123), INVTYPE_X);

    query(func.args(PATH1, "x"));
    query(_FILE_SIZE.args(PATH1), 1 + Prop.NL.length());
    query(func.args(PATH1, " ('y', 'z')"));
    query(_FILE_SIZE.args(PATH1), 3 * (1 + Prop.NL.length()));
    query(func.args(PATH1, "\u00fc", "US-ASCII"));
    query(_FILE_READ_TEXT_LINES.args(PATH1), "x\ny\nz\n?");
  }

  /** Test method. */
  @Test public void baseDir() {
    final Function func = _FILE_BASE_DIR;
    // successful queries
    final Path path = Paths.get(".").toAbsolutePath().getParent();
    assertEquals(path.toString().toLowerCase(Locale.ENGLISH) + File.separator,
        query(func.args()).toLowerCase(Locale.ENGLISH));
  }

  /** Test method. */
  @Test public void children() {
    final Function func = _FILE_CHILDREN;
    // successful queries
    query(_FILE_WRITE.args(PATH1, "abcd"));
    error(func.args(PATH1), FILE_NO_DIR_X);
    error(func.args(PATH1 + NAME), FILE_NOT_FOUND_X);
    query(_FILE_WRITE.args(PATH1, " ()"));
    error(func.args(PATH1), FILE_NO_DIR_X);
    contains(func.args(PATH), NAME);
  }

  /** Lists a directory that is referenced by a symbolic link. */
  @Test public void listLink() {
    query(_FILE_CREATE_DIR.args(PATH1));
    query(_FILE_WRITE.args(PATH3, "abcd"));
    try {
      Files.createSymbolicLink(Paths.get(PATH2), Paths.get(PATH1));
    } catch(final IOException | UnsupportedOperationException ex) {
      // Windows: symbolic links require privileges
      Assumptions.abort(ex.getMessage());
    }
    final String file = Paths.get(PATH2, "x").toString();
    query(_FILE_LIST.args(PATH2), "x");
    query(_FILE_CHILDREN.args(PATH2), file);
    query(_FILE_DESCENDANTS.args(PATH2), file);
  }

  /** Test method. */
  @Test public void copy() {
    final Function func = _FILE_COPY;
    // queries
    query(_FILE_WRITE.args(PATH1, "A"));
    query(func.args(PATH1, PATH2));
    query(func.args(PATH1, PATH2));
    query(func.args(PATH2, PATH2));
    query(_FILE_SIZE.args(PATH1), 1);
    query(_FILE_SIZE.args(PATH2), 1);

    // same source and target directory (GH-2652)
    query(_FILE_DELETE.args(PATH1));
    query(_FILE_CREATE_DIR.args(PATH1));
    query(func.args(PATH1, PATH1));
    query(_FILE_EXISTS.args(PATH1), true);
    query(_FILE_DELETE.args(PATH1));

    // reject targets located inside the source directory
    query(_FILE_CREATE_DIR.args(PATH3));
    error(func.args(PATH1, PATH3), FILE_CYCLIC_X_X);
    error(func.args(PATH1, PATH1 + "/new"), FILE_CYCLIC_X_X);
  }

  /** Test method. */
  @Test public void copy2() {
    final String query = _FILE_CREATE_DIR.args(PATH1) + ','
        + _FILE_CREATE_DIR.args(PATH2) + ','
        + _FILE_CREATE_DIR.args(PATH3) + ','
        + _FILE_WRITE_TEXT.args(PATH4, "X") + ", "
        + "for $i in" + _FILE_CHILDREN.args(PATH1) + ' '
        + "return" + _FILE_COPY.args(" $i", PATH2);

    query(query);
    query(query);
  }

  /** Test method. */
  @Test public void createDir() {
    final Function func = _FILE_CREATE_DIR;
    // successful queries
    query(func.args(PATH1));
    query(func.args(PATH1));
    query(func.args(PATH3));
    query(_FILE_DELETE.args(PATH1, true));
    query(_FILE_WRITE.args(PATH1, " ()"));
    error(func.args(PATH1), FILE_EXISTS_X);
    error(func.args(PATH3), FILE_EXISTS_X);
  }

  /** Test method. */
  @Test public void createTempDir() {
    final Function func = _FILE_CREATE_TEMP_DIR;
    // successful queries
    final String tmp = query(func.args("", ""));
    query(_FILE_EXISTS.args(tmp), true);
    query(_FILE_IS_DIR.args(tmp), true);
    query(_FILE_IS_FILE.args(tmp), false);
    query(_FILE_DELETE.args(tmp));

    // errors
    error(func.args("", "", PATH4), FILE_NO_DIR_X);
  }

  /** Test method. */
  @Test public void createTempFile() {
    final Function func = _FILE_CREATE_TEMP_FILE;
    // successful queries
    final String tmp = query(func.args());
    query(_FILE_EXISTS.args(tmp), true);
    query(_FILE_IS_DIR.args(tmp), false);
    query(_FILE_IS_FILE.args(tmp), true);
    query(_FILE_DELETE.args(tmp));

    // errors
    error(func.args("", "", PATH4), FILE_NO_DIR_X);
  }

  /** Test method. */
  @Test public void currentDir() {
    final Function func = _FILE_CURRENT_DIR;
    // successful queries
    final Path path = Paths.get(".").toAbsolutePath().getParent();
    assertEquals(path.toString().toLowerCase(Locale.ENGLISH) + File.separator,
        query(func.args()).toLowerCase(Locale.ENGLISH));
  }

  /** Test method. */
  @Test public void delete() {
    final Function func = _FILE_DELETE;
    // successful queries
    query(_FILE_CREATE_DIR.args(PATH3));
    query(func.args(PATH3));
    query(_FILE_CREATE_DIR.args(PATH3));
    query(_FILE_WRITE.args(PATH4, " ()"));
    query(func.args(PATH1, true));
    // raise no error if file does not exist
    query(func.args(PATH1, true));
    query(func.args(PATH1));

    // read-only files
    query(_FILE_CREATE_DIR.args(PATH3));
    query(_FILE_WRITE.args(PATH4, " ()"));
    assertTrue(new File(PATH4).setReadOnly());
    query(func.args(PATH4));
    query(_FILE_EXISTS.args(PATH4), false);
    query(_FILE_WRITE.args(PATH4, " ()"));
    assertTrue(new File(PATH4).setReadOnly());
    query(func.args(PATH1, true));
    query(_FILE_EXISTS.args(PATH1), false);
  }

  /** Test method. */
  @Test public void descendants() {
    final Function func = _FILE_DESCENDANTS;
    query(_FILE_CREATE_DIR.args(PATH1));
    query(_FILE_WRITE.args(PATH3, "abcd"));

    error(func.args(PATH3), FILE_NO_DIR_X);
    error(func.args(PATH3 + NAME), FILE_NOT_FOUND_X);
    contains(func.args(PATH1), "x");

    // build a fresh tree for option-based tests: PATH1/x/y/file.txt
    query(_FILE_DELETE.args(PATH3));
    query(_FILE_CREATE_DIR.args(PATH4));
    query(_FILE_WRITE.args(PATH4 + "/file.txt", "abcd"));

    // default: three entries (x/, x/y/, x/y/file.txt)
    query("count(" + func.args(PATH1) + ")", 3);

    // filter: include only the .txt file
    final String filterTxt = " { 'filter': fn($p) { ends-with($p, '.txt') } }";
    query("count(" + func.args(PATH1, filterTxt) + ")", 1);
    contains(func.args(PATH1, filterTxt), "file.txt");

    // recurse: prune the 'x' subtree -> only x/ itself is returned
    final String prune = " { 'recurse': fn($d) "
        + "{ not(ends-with($d, 'x' || file:dir-separator())) } }";
    query("count(" + func.args(PATH1, prune) + ")", 1);

    // combined: prune ahead of filter -> empty result
    final String both = " { 'filter': fn($p) { ends-with($p, '.txt') }, "
        + "'recurse': fn($d) { not(ends-with($d, 'x' || file:dir-separator())) } }";
    query("count(" + func.args(PATH1, both) + ")", 0);

    // empty options map: equivalent to no options
    query("count(" + func.args(PATH1, " {}") + ")", 3);

    // empty sequence as predicate result: treated as false
    query("count(" + func.args(PATH1, " { 'filter': fn($p) { () } }") + ")", 0);
    query("count(" + func.args(PATH1, " { 'recurse': fn($d) { () } }") + ")", 1);

    // depth: limit the number of subdirectory levels that are traversed
    query("count(" + func.args(PATH1, " { 'depth': 0 }") + ")", 1);
    query("count(" + func.args(PATH1, " { 'depth': 1 }") + ")", 2);
    query("count(" + func.args(PATH1, " { 'depth': 2 }") + ")", 3);
    // depth combined with filter: the .txt file lies below the depth limit
    query("count(" + func.args(PATH1,
        " { 'depth': 1, 'filter': fn($p) { ends-with($p, '.txt') } }") + ")", 0);

    // unknown option
    error(func.args(PATH1, " { 'unknown': true() }"), INVALIDOPTION_X);
  }

  /** Test method. */
  @Test public void dirSeparator() {
    final Function func = _FILE_DIR_SEPARATOR;
    // successful queries
    assertFalse(query(func.args()).isEmpty());
  }

  /** Test method. */
  @Test public void exists() {
    final Function func = _FILE_EXISTS;
    // successful queries
    final String url = IO.FILEPREF + '/' + (Prop.WIN ? '/' + PATH1.replace("\\", "/") : PATH1);
    query(_FILE_WRITE.args(PATH1, " ()"));
    query(func.args(PATH1), true);
    query(func.args(url), true);
    query(_FILE_DELETE.args(PATH1));
    query(func.args(PATH1), false);
    query(func.args(url), false);
  }

  /** Test method. */
  @Test public void isAbsolute() {
    final Function func = _FILE_IS_ABSOLUTE;
    // successful queries
    query(func.args(PATH), true);
    query(func.args("a"), false);
  }

  /** Test method. */
  @Test public void isDir() {
    final Function func = _FILE_IS_DIR;
    // successful queries
    query(func.args(PATH), true);
    query(_FILE_WRITE.args(PATH1, " ()"));
    query(func.args(PATH1), false);
    query(_FILE_DELETE.args(PATH1));
    query(_FILE_CREATE_DIR.args(PATH1));
    query(func.args(PATH1), true);
  }

  /** Test method. */
  @Test public void isFile() {
    final Function func = _FILE_IS_FILE;
    // successful queries
    query(func.args(PATH), false);
    query(_FILE_WRITE.args(PATH1, " ()"));
    query(func.args(PATH1), true);
    query(_FILE_DELETE.args(PATH1));
    query(_FILE_CREATE_DIR.args(PATH1));
    query(func.args(PATH1), false);
  }

  /** Test method. */
  @Test public void lastModified() {
    final Function func = _FILE_LAST_MODIFIED;
    // successful queries
    assertFalse(query(func.args(PATH)).isEmpty());
  }

  /** Test method. */
  @Test public void lineSeparator() {
    final Function func = _FILE_LINE_SEPARATOR;
    // successful queries
    assertFalse(query(func.args()).isEmpty());
  }

  /** Test method. */
  @Test public void list() {
    final Function func = _FILE_LIST;
    // successful queries
    query(_FILE_WRITE.args(PATH1, "abcd"));
    error(func.args(PATH1), FILE_NO_DIR_X);
    error(func.args(PATH1 + NAME), FILE_NOT_FOUND_X);
    query(_FILE_WRITE.args(PATH1, " ()"));
    error(func.args(PATH1), FILE_NO_DIR_X);
    query(func.args(PATH), NAME);
    contains(func.args(PATH, false), NAME);
    contains(func.args(PATH, false, NAME), NAME);
    query(func.args(PATH, false, "XXX"), "");
    query(_FILE_DELETE.args(PATH1));
    // check recursive paths
    query(_FILE_CREATE_DIR.args(PATH1));
    query(_FILE_CREATE_DIR.args(PATH3));
    query(_FILE_WRITE.args(PATH4, " ()"));
    contains(func.args(PATH1, true), "y");
    query(func.args(PATH1, true, "x"), 'x' + File.separator);
  }

  /** Test method. */
  @Test public void listRoots() {
    final Function func = _FILE_LIST_ROOTS;
    query("exists(" + func.args() + ")");
  }

  /** Test method. */
  @Test public void move() {
    final Function func = _FILE_MOVE;
    // queries
    error(func.args(PATH1, PATH2), FILE_NOT_FOUND_X);
    query(_FILE_WRITE.args(PATH1, "a"));
    query(func.args(PATH1, PATH2));
    query(func.args(PATH2, PATH1));
    query(func.args(PATH1, PATH1));
    query(func.args(RELPATH1, PATH1));
    query(_FILE_SIZE.args(PATH1), 1);
    query(_FILE_EXISTS.args(PATH2), false);

    // same source and target directory (GH-2652)
    query(_FILE_DELETE.args(PATH1));
    query(_FILE_CREATE_DIR.args(PATH1));
    query(func.args(PATH1, PATH1));
    query(_FILE_EXISTS.args(PATH1), true);
    query(_FILE_DELETE.args(PATH1));

    // rename directory to different capitalization (GH-2652)
    final String upper = PATH + "X", lower = PATH + "x";
    query(_FILE_CREATE_DIR.args(upper));
    query(func.args(upper, lower));
    final File[] matches = new File(PATH).listFiles(f -> f.getName().equalsIgnoreCase("x"));
    assertEquals(1, matches.length);
    assertEquals("x", matches[0].getName());
    query(_FILE_DELETE.args(lower));

    // reject targets located inside the source directory
    query(_FILE_CREATE_DIR.args(PATH3));
    error(func.args(PATH1, PATH3), FILE_CYCLIC_X_X);
    error(func.args(PATH1, PATH1 + "/new"), FILE_CYCLIC_X_X);
  }

  /** Test method. */
  @Test public void name() {
    final Function func = _FILE_NAME;
    // check with a simple path
    query(func.args(PATH1), NAME);
    // check with a path ending with a directory separator
    query(func.args(PATH1 + File.separator), NAME);
    // check with a path consisting only of directory separators
    query(func.args("/"), "");
    // check with empty string path
    query(func.args(""), "");
    // check using a suffix
    query(func.args(PATH1 + "/test.xml"), "test.xml");
    // file URIs with server names
    if(Prop.WIN) {
      query(func.args("file://server/share/x%20y.txt"), "x y.txt");
      query(func.args("file:////server/share/x%20y.txt"), "x y.txt");
      query(_FILE_IS_ABSOLUTE.args("file://server/share/x.txt"), true);
    }
  }

  /** Test method. */
  @Test public void parent() {
    final Function func = _FILE_PARENT;
    // check with a simple path
    assertEquals(Paths.get(PATH1).getParent() + File.separator, query(func.args(PATH1)));
    // check with an empty path
    query("empty(" + func.args("") + ")", false);
    // check with a path without directory separators
    query("empty(" + func.args(NAME) + ")", false);
    // check with a path without directory separators
    query("empty(" + func.args("/") + ")", true);
  }

  /** Test method. */
  @Test public void pathSeparator() {
    final Function func = _FILE_PATH_SEPARATOR;
    // successful queries
    assertFalse(query(func.args()).isEmpty());
  }

  /**
   * Tests method.
   * @throws IOException I/O exception
   */
  @Test public void pathToNative() throws IOException {
    final Function func = _FILE_PATH_TO_NATIVE;
    // queries
    query(_FILE_WRITE.args(PATH1, " ()"));
    assertEquals(Paths.get(PATH1).toRealPath().toString(), query(func.args(PATH1)));
    query(func.args(RELPATH1), Paths.get(RELPATH1).toRealPath().toString());
    error(func.args(PATH1 + NAME), FILE_NOT_FOUND_X);
  }

  /** Test method. */
  @Test public void pathToURI() {
    final Function func = _FILE_PATH_TO_URI;
    // queries
    final String path = query(func.args(PATH1));
    final String uri = Paths.get(PATH1).toUri().toString();
    assertEquals(uri, path);

    // special characters: identical URIs, accepted by all functions
    for(final String name : new String[] { "a b", "a%b", "a%20b", "a#b", "a[b]", "a\u00a0b",
        "\u00fc", "u\u0308", "\ud83d\udc3e" }) {
      final String file = PATH + name + ".xml";
      query(_FILE_WRITE.args(file, " <x>" + name + "</x>"));
      final String url = query(func.args(file));
      assertEquals(new IOFile(file).url(), url);
      query(func.args(PATH + "x/../" + name + ".xml"), url);
      query("base-uri(doc('" + url + "'))", url);
      query("string(doc('" + url + "'))", name);
      query(_FILE_EXISTS.args(url), true);
      query(_FILE_DELETE.args(url));
    }
  }

  /** Test method. */
  @Test public void readBinary() {
    final Function func = _FILE_READ_BINARY;
    // check errors
    error(func.args(PATH1), FILE_NOT_FOUND_X);
    error(func.args(PATH), FILE_IS_DIR_X);
    // file with single codepoint
    query(_FILE_WRITE.args(PATH1, 0));
    query(func.args(PATH1), 0);
    query(func.args(PATH1, 0), 0);
    query(func.args(PATH1, 0, 1), 0);
    query(func.args(PATH1, 1), "");
    query(func.args(PATH1, 1, 0), "");
    query(func.args(PATH1, 0, 0), "");
    error(func.args(PATH1, -1), FILE_OUT_OF_RANGE_X_X);
    error(func.args(PATH1, 2), FILE_OUT_OF_RANGE_X_X);
    error(func.args(PATH1, 1, Long.MAX_VALUE), FILE_OUT_OF_RANGE_X_X);
    error(func.args(PATH1, 0, -1), FILE_OUT_OF_RANGE_X_X);
    error(func.args(PATH1, 0, 2), FILE_OUT_OF_RANGE_X_X);
    error(func.args(PATH1, 2, 1), FILE_OUT_OF_RANGE_X_X);
    // file with two codepoints
    query(_FILE_WRITE.args(PATH1, "a\u00e4"));
    query(func.args(PATH1), "a\u00e4");
    // file with two codepoints
    query(_FILE_WRITE_BINARY.args(PATH1, " " + _BIN_ENCODE_STRING.args("a\u00e4")));
    query(func.args(PATH1), "a\u00e4");

    // lazy items of different files must not be merged
    query(_FILE_WRITE.args(PATH1, "a"));
    query(_FILE_WRITE.args(PATH2, "b"));
    query("(" + func.args(PATH1) + ", " + func.args(PATH2) + ") -> (. ! string())",
        "YQ==\nYg==");

    // write-protected file
    assertTrue(new File(PATH1).setReadOnly());
    query(func.args(PATH1, 0, 1), "a");
  }

  /** Test method. */
  @Test public void readText() {
    final Function func = _FILE_READ_TEXT;
    // successful queries
    error(func.args(PATH1), FILE_NOT_FOUND_X);
    error(func.args(PATH), FILE_IS_DIR_X);
    query(_FILE_WRITE.args(PATH1, "a\u00e4"));
    query(func.args(PATH1), "a\u00e4");
    query(func.args(PATH1, " { 'encoding': () }"), "a\u00e4");
    error(func.args(PATH1, "UNKNOWN"), FILE_UNKNOWN_ENCODING_X);
    assertEquals(3, query(func.args(PATH1, "CP1252")).length());
    query(_FILE_WRITE_BINARY.args(PATH1, " xs:hexBinary('00')"));
    error(func.args(PATH1), FILE_IO_ERROR_X);
    query(_FILE_WRITE_BINARY.args(PATH1, " xs:hexBinary('89')"));
    query("try { " + func.args(PATH1) + " } catch * " +
        "{ ends-with($err:description, 'encoding: 89') }", true);

    // newline normalization
    query(_FILE_WRITE_BINARY.args(PATH1, " xs:hexBinary('610D0A620D63')"));
    query(STRING_TO_CODEPOINTS.args(" " + func.args(PATH1)), "97\n10\n98\n10\n99");
    query(STRING_TO_CODEPOINTS.args(" " + func.args(PATH1, " { 'normalize-newlines': false() }")),
        "97\n13\n10\n98\n13\n99");
    // byte order mark
    query(_FILE_WRITE_BINARY.args(PATH1, " xs:hexBinary('FEFF0061')"));
    query(func.args(PATH1), "a");

    // lazy items of different files must not be merged
    query(_FILE_WRITE.args(PATH1, "a"));
    query(_FILE_WRITE.args(PATH2, "bb"));
    query("(" + func.args(PATH1) + ", " + func.args(PATH2) + ") -> (. ! string-length())",
        "1\n2");
  }

  /** Test method. */
  @Test public void readTextLines() {
    final Function func = _FILE_READ_TEXT_LINES;
    query(_FILE_WRITE_TEXT_LINES.args(PATH1, " ('a', 'b', 'c', 'd', 'e')"));
    query(func.args(PATH1), "a\nb\nc\nd\ne");
    query(func.args(PATH1, " { 'encoding': () }"), "a\nb\nc\nd\ne");
    query(func.args(PATH1, " { 'normalize-newlines': false() }"), "a\nb\nc\nd\ne");

    // byte order mark
    query(_FILE_WRITE_BINARY.args(PATH2, " xs:hexBinary('FEFF0061000D000A0062')"));
    query(func.args(PATH2), "a\nb");
    query("head(" + func.args(PATH2) + ')', "a");

    // positional access is rewritten to offset and length arguments
    check("head(" + func.args(PATH1) + ')', "a", root(func), empty(HEAD));
    check("tail(" + func.args(PATH1) + ')', "b\nc\nd\ne", root(func), empty(TAIL));
    check(ITEMS_AT.args(" " + func.args(PATH1), 3), "c", root(func), empty(ITEMS_AT));
    check(SUBSEQUENCE.args(" " + func.args(PATH1), 2, 2), "b\nc", root(func),
        empty(SUBSEQUENCE));

    // bounds of nested calls are merged
    check("head(" + SUBSEQUENCE.args(" " + func.args(PATH1), 3, 2) + ')', "c", root(func));
    check("tail(" + func.args(PATH1, "UTF-8", false, 2, 3) + ')', "c\nd", root(func));
    check("head(" + func.args(PATH1, "UTF-8", false, 2) + ')', "b", root(func));
    check("head(" + func.args(PATH1, "US-ASCII") + ')', "a", root(func));
    check("head(" + func.args(PATH1, "UTF-8", true) + ')', "a", root(func));

    // rewrite is skipped if the existing arguments cannot be merged
    check("head(" + func.args(PATH1, " <_>UTF-8</_>") + ')', "a", exists(HEAD));
    final String dyn = " head((1 to 2)[. = 2])";
    check("head(" + func.args(PATH1, "UTF-8", false, dyn) + ')', "b", exists(HEAD));
    check("head(" + func.args(PATH1, "UTF-8", false, 2, dyn) + ')', "b", exists(HEAD));

    // large offsets and lengths (no integer overflow)
    query(func.args(PATH1, " ()", false, " -9223372036854775808", 1), "");
    query(func.args(PATH1, " ()", false, 1, -2147483648), "");
    query(func.args(PATH1, " ()", false, -2147483648, 2147483647), "");
    query(func.args(PATH1, " ()", false, -9223372036854775805L, 9223372036854775807L), "a");
    query(func.args(PATH1, " ()", false, 4, 9223372036854775807L), "d\ne");
    check("head(" + func.args(PATH1, " ()", false, -9223372036854775805L,
        9223372036854775807L) + ')', "a", root(func));
    check(SUBSEQUENCE.args(" " + func.args(PATH1, " ()", false, 2, 9223372036854775807L), 3,
        9223372036854775807L), "d\ne", root(func));
    check("tail(" + func.args(PATH1, " ()", false, 9223372036854775807L) + ')', "", root(func));
  }

  /** Test method. */
  @Test public void resolvePath() {
    final Function func = _FILE_RESOLVE_PATH;
    // queries
    final String path = query(func.args(PATH1));
    final String can1 = Paths.get(PATH1).normalize().toAbsolutePath().toString();
    final String can2 = Paths.get(PATH2).normalize().toAbsolutePath().toString();
    assertEquals(can1, path);
    query("ends-with(" + func.args(".") + ", '" + File.separator + "')", true);

    query("contains(" + func.args(can1, can2) + ", \"" + can1 + "\")", true);
    query("contains(" + func.args("X", can1 + File.separator) + ", \"" +
        can1 + File.separator + "X\")", true);

    query("not(contains(" + func.args("../", can1) + ", '..'))", true);
    query("not(contains(" + func.args("../X", can1) + ", '..'))", true);

    error(func.args(can1, "b"), FILE_IS_RELATIVE_X);
    error(func.args("X", "b"), FILE_IS_RELATIVE_X);
  }

  /** Test method. */
  @Test public void size() {
    final Function func = _FILE_SIZE;
    // successful queries
    query(_FILE_WRITE.args(PATH1, "abcd"));
    query(func.args(PATH1), 4);
    query(func.args(PATH1, false), 4);
    query(func.args(PATH1, true), 4);

    query(func.args(PATH, false), 0);
    query(func.args(PATH, true), 4);
  }

  /** Test method. */
  @Test public void tempDir() {
    final Function func = _FILE_TEMP_DIR;
    // successful queries
    assertEquals(Prop.TEMPDIR, query(func.args()));
  }

  /** Test method. */
  @Test public void write() {
    final Function func = _FILE_WRITE;
    // successful queries
    error(func.args(PATH, " ()"), FILE_IS_DIR_X);
    error(func.args(PATH4, " ()"), FILE_NO_DIR_X);

    query(func.args(PATH1, 0));
    query(_FILE_SIZE.args(PATH1), 1);
    query(func.args(PATH1, 0));
    query(_FILE_SIZE.args(PATH1), 1);
    query(_FILE_DELETE.args(PATH1));

    query(func.args(PATH1, "a\u00e4", " { 'encoding': 'CP1252' }"));
    query(_FILE_READ_TEXT.args(PATH1, "CP1252"), "a\u00e4");

    query(func.args(PATH1, "<a/>", " { 'method': 'text' }"));
    query(_FILE_READ_TEXT.args(PATH1), "<a/>");
    query(_FILE_DELETE.args(PATH1));

    // constructed nodes are only serialized: skip copies
    check(func.args(PATH1, " <x>{ parse-xml('<a xmlns:p=\"u\"><b/></a>')/a/b }</x>"), "",
        exists("CElem[@skipCopy]"));
    query(_FILE_READ_TEXT.args(PATH1), "<x><b xmlns:p=\"u\"/></x>");
    query(_FILE_DELETE.args(PATH1));

    // test spaces in filename
    query(func.args(PATH1 + "%20X", ""));
    query(_FILE_EXISTS.args(PATH1 + "%20X"), true);
    query(_FILE_DELETE.args(PATH1 + "%20X"));
    query(_FILE_EXISTS.args(PATH1 + "%20X"), false);

    query(func.args(PATH1 + " X", ""));
    query(_FILE_EXISTS.args(PATH1 + " X"), true);
    query(_FILE_DELETE.args(PATH1 + " X"));
    query(_FILE_EXISTS.args(PATH1 + " X"), false);
  }

  /** Test method. */
  @Test public void writeBinary() {
    final Function func = _FILE_WRITE_BINARY;
    // check errors
    final String bin = " xs:base64Binary('MA==')";
    error(func.args(PATH, bin), FILE_IS_DIR_X);
    error(func.args(PATH1, "NoBinary"), INVTYPE_X);
    // write file and check size
    query(func.args(PATH1, bin));
    query(_FILE_SIZE.args(PATH1), 1);
    query(func.args(PATH1, bin));
    query(_FILE_SIZE.args(PATH1), 1);
    // write data to specific offset and check size
    error(func.args(PATH1, bin, 2), FILE_OUT_OF_RANGE_X_X);
    query(func.args(PATH1, bin, 0));
    query(_FILE_READ_TEXT.args(PATH1), "0");
    query(func.args(PATH1, bin, 1));
    query(_FILE_READ_TEXT.args(PATH1), "00");

    // GH-2674: read and write same file: content is read before file is truncated
    query(func.args(PATH1, bin));
    query(func.args(PATH1, _LAZY_CACHE.args(_FILE_READ_BINARY.args(PATH1))));
    query(_FILE_READ_TEXT.args(PATH1), "0");

    // streamed archive:create-from: exclude target from archive contents
    query(_FILE_DELETE.args(PATH1));
    query(_FILE_CREATE_DIR.args(PATH1));
    query(func.args(PATH3, bin));
    final String archive = PATH1 + "/archive.zip";
    query(func.args(archive, _ARCHIVE_CREATE_FROM.args(PATH1)));
    query(_ARCHIVE_ENTRIES.args(_FILE_READ_BINARY.args(archive)) + " ! string()", "x");
    // repeated run: existing target must be excluded as well
    query(func.args(archive, _ARCHIVE_CREATE_FROM.args(PATH1)));
    query(_ARCHIVE_ENTRIES.args(_FILE_READ_BINARY.args(archive)) + " ! string()", "x");
  }

  /** Test method. */
  @Test public void writeText() {
    final Function func = _FILE_WRITE_TEXT;
    // queries
    error(func.args(PATH, "x"), FILE_IS_DIR_X);
    error(func.args(PATH1, " 123"), INVTYPE_X);

    query(func.args(PATH1, "x"));
    query(_FILE_SIZE.args(PATH1), 1);
    query(func.args(PATH1, "\u00fc", "US-ASCII"));
    query(_FILE_READ_TEXT.args(PATH1), "?");

    query(func.args(PATH1, "\u00b0"));
    query(_FILE_READ_TEXT.args(PATH1), "\u00b0");
    query(func.args(PATH2, _FILE_READ_TEXT.args(PATH1)));
    query(_FILE_READ_TEXT.args(PATH2), "\u00b0");

    // GH-2674: read and write same file: content is read before file is truncated
    query(func.args(PATH1, "hello"));
    query(func.args(PATH1, _LAZY_CACHE.args(_FILE_READ_TEXT.args(PATH1))));
    query(_FILE_READ_TEXT.args(PATH1), "hello");
    // a lazy item from the target file is read before the target is truncated
    query(func.args(PATH1, _FILE_READ_TEXT.args(PATH1)));
    query(_FILE_READ_TEXT.args(PATH1), "hello");
    query(func.args(PATH1, " string(" + _FILE_READ_TEXT.args(PATH1) + ")"));
    query(_FILE_READ_TEXT.args(PATH1), "hello");
    query(_FILE_APPEND_TEXT.args(PATH1, _FILE_READ_TEXT.args(PATH1)));
    query(_FILE_READ_TEXT.args(PATH1), "hellohello");
    query(_FILE_WRITE_TEXT_LINES.args(PATH1, _FILE_READ_TEXT.args(PATH1)));
    query(_FILE_READ_TEXT_LINES.args(PATH1), "hellohello");
    query(_FILE_WRITE_BINARY.args(PATH1, _FILE_READ_BINARY.args(PATH1)));
    query(_FILE_READ_TEXT_LINES.args(PATH1), "hellohello");

    // leading U+FEFF is string content, not a byte order mark
    final String hex = " string(xs:hexBinary(" + _FILE_READ_BINARY.args(PATH1) + "))";
    query(func.args(PATH1, " char(0xFEFF) || 'x'"));
    query(hex, "EFBBBF78");
    query(_FILE_APPEND_TEXT.args(PATH1, " char(0xFEFF)"));
    query(hex, "EFBBBF78EFBBBF");
  }

  /** Test method. */
  @Test public void writeTextLines() {
    final Function func = _FILE_WRITE_TEXT_LINES;
    // queries
    error(func.args(PATH, "x"), FILE_IS_DIR_X);
    error(func.args(PATH1, " 123"), INVTYPE_X);

    query(func.args(PATH1, "x"));
    query(_FILE_SIZE.args(PATH1), 1 + Prop.NL.length());
    query(func.args(PATH1, "\u00fc", "US-ASCII"));
    query(_FILE_READ_TEXT_LINES.args(PATH1), "?");

    // GH-2674: read and write same file: content is read before file is truncated
    query(func.args(PATH1, "hello"));
    query(func.args(PATH1, " ('x', " + _LAZY_CACHE.args(_FILE_READ_TEXT_LINES.args(PATH1)) + ")"));
    query(_FILE_READ_TEXT_LINES.args(PATH1), "x\nhello");
  }
}
