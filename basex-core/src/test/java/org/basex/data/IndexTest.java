package org.basex.data;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.index.*;
import org.basex.io.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * This class tests the {@link MainOptions#UPDINDEX} and {@link MainOptions#AUTOOPTIMIZE} options.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class IndexTest extends SandboxTest {
  /**
   * Finalize test.
   */
  @AfterEach public void after() {
    execute(new DropDB(NAME));
    set(MainOptions.TOKENINDEX, false);
    set(MainOptions.UPDINDEX, true);
    set(MainOptions.AUTOOPTIMIZE, false);
    set(MainOptions.MAINMEM, false);
    set(MainOptions.AUTOFLUSH, true);
    set(MainOptions.FTINDEX, false);
    set(MainOptions.STOPWORDS, "");
    set(MainOptions.TEXTINCLUDE, "");
    set(MainOptions.ATTRINCLUDE, "");
    set(MainOptions.TOKENINCLUDE, "");
  }

  /**
   * Deletes the files of indexes that have been invalidated by an update.
   * @param autoflush autoflush flag
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  public void outdatedFiles(final boolean autoflush) {
    set(MainOptions.AUTOFLUSH, autoflush);
    set(MainOptions.UPDINDEX, false);
    set(MainOptions.FTINDEX, true);
    execute(new CreateDB(NAME, "<x a='a'>x</x>"));
    final IOFile db = context.soptions.dbPath(NAME);
    final String[] files = { "txtl", "txtr", "atvl", "atvr", "ftxx", "ftxy", "ftxz" };
    for(final String file : files) assertTrue(new IOFile(db, file + ".basex").exists(), file);

    // with autoflush, the files are deleted once the update has been written
    execute(new Add("y.xml", "<y>y</y>"));
    for(final String file : files) {
      assertEquals(autoflush, !new IOFile(db, file + ".basex").exists(), file);
    }
    execute(new Flush());
    for(final String file : files) assertFalse(new IOFile(db, file + ".basex").exists(), file);

    execute(new Close());
    query(_DB_INFO.args(NAME) + "//textindex/text()", false);
    query(_DB_INFO.args(NAME) + "//ftindex/text()", false);
    query("count(" + _DB_GET.args(NAME) + ')', 2);
  }

  /**
   * Renames nodes in and out of the selective indexes.
   * @param mainmem main memory flag.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  public void updindexRename(final boolean mainmem) {
    set(MainOptions.MAINMEM, mainmem);
    set(MainOptions.UPDINDEX, true);
    set(MainOptions.TOKENINDEX, true);
    set(MainOptions.TEXTINCLUDE, "a");
    set(MainOptions.ATTRINCLUDE, "a");
    set(MainOptions.TOKENINCLUDE, "a");
    execute(new CreateDB(NAME, "<x><a>A</a><b>B</b><c a='C'/><d b='D'/></x>"));
    query(_DB_TEXT.args(NAME, "A"), "A");
    query(_DB_TEXT.args(NAME, "B"), "");
    query(_DB_ATTRIBUTE.args(NAME, "C") + "/string()", "C");
    query(_DB_ATTRIBUTE.args(NAME, "D") + "/string()", "");
    query(_DB_TOKEN.args(NAME, "C") + "/string()", "C");
    query(_DB_TOKEN.args(NAME, "D") + "/string()", "");

    query("rename node " + _DB_GET.args(NAME) + "//a as 'b'");
    query("rename node " + _DB_GET.args(NAME) + "//b[. = 'B'] as 'a'");
    query("rename node " + _DB_GET.args(NAME) + "//@a as 'b'");
    query("rename node " + _DB_GET.args(NAME) + "//@b[. = 'D'] as 'a'");
    query(_DB_TEXT.args(NAME, "A"), "");
    query(_DB_TEXT.args(NAME, "B"), "B");
    query(_DB_ATTRIBUTE.args(NAME, "C") + "/string()", "");
    query(_DB_ATTRIBUTE.args(NAME, "D") + "/string()", "D");
    query(_DB_TOKEN.args(NAME, "C") + "/string()", "");
    query(_DB_TOKEN.args(NAME, "D") + "/string()", "D");
  }

  /**
   * Test.
   * @param mainmem main memory flag.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  public void updindexText(final boolean mainmem) {
    set(MainOptions.MAINMEM, mainmem);
    set(MainOptions.UPDINDEX, true);
    execute(new CreateDB(NAME));
    for(int i = 0; i < 5; i++) {
      execute(new Put("x.xml", "<x><a>A</a><a>B</a></x>"));
    }
    query(_DB_TEXT.args(NAME, "A"), "A");
    query(_DB_TEXT.args(NAME, "B"), "B");
    query(_DB_INFO.args(NAME) + "//textindex/text()", true);
  }

  /**
   * Test.
   * @param mainmem main memory flag.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  public void updindexText2(final boolean mainmem) {
    set(MainOptions.MAINMEM, mainmem);
    set(MainOptions.UPDINDEX, true);
    execute(new CreateDB(NAME));
    for(int i = 0; i < 5; i++) {
      execute(new Put("x.xml", "<x><a>A</a><a>B</a></x>"));
      execute(new Put("x.xml", "<x><a>A</a><a>C</a></x>"));
    }
    query(_DB_TEXT.args(NAME, "A"), "A");
    query(_DB_TEXT.args(NAME, "C"), "C");
    query(_DB_TEXT.args(NAME, "B"), "");
  }

  /**
   * Test.
   * @param mainmem main memory flag.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  public void updindexText3(final boolean mainmem) {
    set(MainOptions.MAINMEM, mainmem);
    set(MainOptions.UPDINDEX, true);
    execute(new CreateDB(NAME));
    for(int i = 0; i < 5; i++) {
      execute(new Put("x.xml", "<x><a>A</a><a>BC</a><a>DEF</a></x>"));
    }
    query(_DB_TEXT.args(NAME, "A"), "A");
    query(_DB_TEXT.args(NAME, "BC"), "BC");
    query(_DB_TEXT.args(NAME, "DEF"), "DEF");
  }

  /**
   * Test.
   * @param mainmem main memory flag.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  public void updindexAttribute(final boolean mainmem) {
    set(MainOptions.MAINMEM, mainmem);
    set(MainOptions.UPDINDEX, true);
    execute(new CreateDB(NAME));
    for(int i = 0; i < 5; i++) {
      execute(new Add("a", "<x c='c'/>"));
      execute(new Add("a", "<x a='a' b='b'/>"));
      execute(new Put("a", "<x/>"));
    }
    query(_DB_ATTRIBUTE.args(NAME, "a"), "");
    query(_DB_ATTRIBUTE.args(NAME, "b"), "");
    query(_DB_ATTRIBUTE.args(NAME, "c"), "");
  }

  /**
   * Test.
   * @param mainmem main memory flag.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  public void updindexToken(final boolean mainmem) {
    set(MainOptions.MAINMEM, mainmem);
    set(MainOptions.UPDINDEX, true);
    set(MainOptions.TOKENINDEX, true);
    execute(new CreateDB(NAME));

    execute(new Add("a", "<x c='c'/>"));
    query(_DB_TOKEN.args(NAME, "a"), "");
    query("data(" + _DB_TOKEN.args(NAME, "c") + ')', "c");

    for(int i = 0; i < 5; i++) {
      execute(new Add("a", "<x c='c'/>"));
      execute(new Add("a", "<x a='a' b='b'/>"));
      execute(new Put("a", "<x/>"));
    }
    query(_DB_TOKEN.args(NAME, "a"), "");
    query(_DB_TOKEN.args(NAME, "b"), "");
    query(_DB_TOKEN.args(NAME, "c"), "");
    query(_DB_INFO.args(NAME) + "//tokenindex/text()", true);
  }

  /**
   * Test.
   * @param mainmem main memory flag.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  public void updindexReplace1(final boolean mainmem) {
    set(MainOptions.MAINMEM, mainmem);
    set(MainOptions.UPDINDEX, true);
    execute(new CreateDB(NAME, "<X><A>q</A><B>q</B></X>"));
    query("replace node /X/A with 'x', replace node /X/B with 'y'", "");
  }

  /**
   * Test.
   * @param mainmem main memory flag.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  public void updindexReplace2(final boolean mainmem) {
    set(MainOptions.MAINMEM, mainmem);
    set(MainOptions.UPDINDEX, true);
    execute(new CreateDB(NAME));
    execute(new Put("A", "<X a='?' b='a' c='1'/>"));
    execute(new Put("A", "<X a='?' b='b' c='2'/>"));
    execute(new Put("A", "<X/>"));
  }

  /**
   * Test.
   * @param mainmem main memory flag.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  public void updindexOpenClose1(final boolean mainmem) {
    set(MainOptions.MAINMEM, mainmem);
    final boolean openClose = !mainmem;
    set(MainOptions.UPDINDEX, true);
    execute(new CreateDB(NAME));
    for(int i = 0; i < 5; i++) {
      if(openClose) execute(new Open(NAME));
      execute(new Put("x.xml", "<x><a>A</a><a>BC</a></x>"));
      if(openClose) execute(new Close());
    }
    query(_DB_TEXT.args(NAME, "A"), "A");
    query(_DB_TEXT.args(NAME, "BC"), "BC");
  }

  /**
   * Test.
   * @param mainmem main memory flag.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  public void updindexOpenClose2(final boolean mainmem) {
    set(MainOptions.MAINMEM, mainmem);
    final boolean openClose = !mainmem;
    set(MainOptions.UPDINDEX, true);
    execute(new CreateDB(NAME));
    execute(new Put("A", "<a/>"));
    execute(new Put("B", "<a a='1'/>"));
    execute(new Put("C", "<a a='1'/>"));
    execute(new Put("A", "<a a='1'/>"));
    if(openClose) {
      execute(new Close());
      execute(new Open(NAME));
    }
    execute(new Delete("A"));
  }

  /**
   * Test.
   * @param mainmem main memory flag.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  public void autooptimize(final boolean mainmem) {
    set(MainOptions.MAINMEM, mainmem);
    set(MainOptions.UPDINDEX, false);
    set(MainOptions.AUTOOPTIMIZE, true);
    execute(new CreateDB(NAME));
    query(_DB_INFO.args(NAME) + "//textindex/text()", true);
    execute(new Put("x.xml", "<a>A</a>"));
    query(_DB_INFO.args(NAME) + "//textindex/text()", true);
    query(_DB_PUT.args(NAME, " <a>B</a>", "x.xml"));
    query(_DB_INFO.args(NAME) + "//textindex/text()", true);

    set(MainOptions.AUTOOPTIMIZE, false);
    execute(new Optimize());
    execute(new Put("x.xml", "<a>C</a>"));
    query(_DB_INFO.args(NAME) + "//textindex/text()", false);

    execute(new Optimize());
    query(_DB_INFO.args(NAME) + "//textindex/text()", true);
    query(_DB_PUT.args(NAME, " <a>D</a>", "x.xml"));
    query(_DB_INFO.args(NAME) + "//textindex/text()", false);
  }

  /** Finishes an update if the automatic optimization fails. */
  @Test public void autooptimizeError() {
    set(MainOptions.AUTOOPTIMIZE, true);
    execute(new CreateDB(NAME, "<a>A</a>"));

    invalidate();

    // the document is added, but the error is reported
    final String error = Util.info(Text.RES_NOT_FOUND_X, "unknown");
    assertEquals(error, assertThrows(BaseXException.class,
        () -> new Add("b.xml", "<b>B</b>").execute(context)).getMessage());
    query("count(" + _DB_GET.args(NAME) + ')', 2);
    // the error of a failed update is preserved
    assertNotEquals(error, assertThrows(BaseXException.class,
        () -> new Put("b.xml", "<b>").execute(context)).getMessage());

    execute(new CreateIndex(IndexType.FULLTEXT));
    execute(new Add("c.xml", "<c>C</c>"));
    query(_FT_SEARCH.args(NAME, "C"), "C");
  }

  /** Optimizes a database if an update fails after some changes. */
  @Test public void autooptimizePartial() {
    set(MainOptions.UPDINDEX, false);
    set(MainOptions.AUTOOPTIMIZE, true);
    execute(new CreateDB(NAME, "<a>A</a>"));
    execute(new Add("x/b.xml", "<b>B</b>"));
    execute(new BinaryPut("x", "<x/>"));

    // the document is deleted, but the target is located below a file
    assertThrows(BaseXException.class, () -> new BinaryPut("x/b.xml", "<b/>").execute(context));
    query("count(" + _DB_GET.args(NAME) + ')', 1);
    query(_DB_INFO.args(NAME) + "//textindex/text()", true);
  }

  /** Preserves a document if the input of its replacement cannot be read. */
  @Test public void unreadable() {
    execute(new CreateDB(NAME));
    execute(new Add("b.xml", "<b>B</b>"));
    final BinaryPut put = new BinaryPut("b.xml");
    put.setInput(new InputStream() {
      @Override
      public int read() throws IOException {
        throw new IOException("unreadable");
      }
    });
    final Exception ex = assertThrows(BaseXException.class, () -> put.execute(context));
    assertEquals("unreadable", ex.getMessage());
    query(_DB_LIST_DETAILS.args(NAME) + "/@type/string()", "xml");
  }

  /** Applies the updates of all databases if automatic optimizations fail. */
  @Test public void autooptimizeErrors() {
    set(MainOptions.AUTOOPTIMIZE, true);
    final String name2 = NAME + 2, name3 = NAME + 3;
    for(final String name : new String[] { NAME, name2 }) {
      execute(new CreateDB(name, "<a>A</a>"));
      invalidate();
    }
    execute(new Close());

    error(_DB_ADD.args(NAME, " <b/>", "b.xml") + ", " + _DB_ADD.args(name2, " <b/>", "b.xml") +
        ", " + _DB_CREATE.args(name3), UPDBERROR_X);
    query("count(" + _DB_GET.args(NAME) + ')', 2);
    query("count(" + _DB_GET.args(name2) + ')', 2);
    query(_DB_EXISTS.args(name3), true);
    execute(new DropDB(name2));
    execute(new DropDB(name3));
  }

  /** Preserves indexes and their options if new options are invalid. */
  @Test public void createIndexError() {
    set(MainOptions.FTINDEX, true);
    set(MainOptions.AUTOOPTIMIZE, true);
    execute(new CreateDB(NAME, "<a>A</a>"));

    set(MainOptions.STOPWORDS, "unknown");
    set(MainOptions.TEXTINCLUDE, "?");
    for(final IndexType type : new IndexType[] { IndexType.FULLTEXT, IndexType.TEXT }) {
      assertThrows(BaseXException.class, () -> new CreateIndex(type).execute(context));
    }
    execute(new Add("b.xml", "<b>B</b>"));
    query(_FT_SEARCH.args(NAME, "B"), "B");
    query(_DB_TEXT.args(NAME, "B"), "B");
  }

  /** Rejects full-text indexes in main memory. */
  @Test public void createIndexMainmem() {
    set(MainOptions.MAINMEM, true);
    execute(new CreateDB(NAME, "<a>A</a>"));
    assertThrows(BaseXException.class,
        () -> new CreateIndex(IndexType.FULLTEXT).execute(context));
    error(_DB_OPTIMIZE.args(NAME, false, " { 'ftindex': true() }"), UPDBERROR_X);
    execute(new Optimize());
  }

  /** Preserves an existing database if the options for a new one are invalid. */
  @Test public void createDbError() {
    execute(new CreateDB(NAME, "<a>A</a>"));
    set(MainOptions.TEXTINCLUDE, "?");
    assertThrows(BaseXException.class, () -> new CreateDB(NAME, "<b/>").execute(context));
    query(_DB_GET.args(NAME), "<a>A</a>");
  }

  /** Preserves an index if it cannot be dropped. */
  @Test public void dropIndexError() {
    execute(new CreateDB(NAME, "<a>A</a>"));
    final IOFile file = context.data().meta.updateFile();
    assertTrue(file.touch());
    assertThrows(BaseXException.class,
        () -> new DropIndex(IndexType.TEXT).execute(context));
    assertTrue(file.delete());
    execute(new Optimize());
    query(_DB_INFO.args(NAME) + "//textindex/text()", true);
  }

  /**
   * Assigns invalid full-text options to the opened database.
   */
  private static void invalidate() {
    final MetaData meta = context.data().meta;
    meta.createft = true;
    meta.stopwords = "unknown";
    meta.dirty = true;
  }
}
