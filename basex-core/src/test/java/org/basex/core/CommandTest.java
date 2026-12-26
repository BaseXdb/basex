package org.basex.core;

import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.Locale;

import org.basex.*;
import org.basex.api.client.*;
import org.basex.core.cmd.*;
import org.basex.core.parse.Commands.*;
import org.basex.core.users.*;
import org.basex.data.*;
import org.basex.io.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;
import org.xml.sax.*;

/**
 * This class tests the database commands.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class CommandTest extends SandboxTest {
  /** Test file name. */
  private static final String FN = "input.xml";
  /** Test folder. */
  private static final String FOLDER = "src/test/resources/";
  /** Test file. */
  private static final String FILE = FOLDER + FN;
  /** Test name. */
  static final String NAME2 = NAME + '2';
  /** Admin. */
  static final String ADMIN = "admin";
  /** Socket reference. */
  static Session session;

  /** Starts the server.
   * @throws IOException I/O exception
   */
  @BeforeAll public static void start() throws IOException {
    session = new LocalSession(context);
    cleanUp();
  }

  /**
   * Deletes the potentially already existing DBs.
   * DBs & User {@link #NAME} and {@link #NAME2}
   * @throws IOException I/O exception
   */
  static void cleanUp() throws IOException {
    session.execute(new DropBackup(NAME));
    session.execute(new DropBackup(NAME2));
    session.execute(new DropDB(NAME));
    session.execute(new DropDB(NAME2));
    session.execute(new DropUser(NAME));
    session.execute(new DropUser(NAME2));
  }

  /**
   * Creates the database.
   * @throws IOException I/O exception
   */
  @AfterEach public final void after() throws IOException {
    cleanUp();
  }

  /** Command test. */
  @Test public final void add() {
    // database must be opened to add files
    no(new Add("", FILE));
    ok(new CreateDB(NAME));
    ok(new Add(FN, FILE));
    ok(new Add("target/" + FN, FILE));
    ok(new Add("/", FILE));
    ok(new Add("test.xml", "<x>te est</x>"));
  }

  /** Command test. */
  @Test public final void addBinaryMainMem() {
    ok(new Set(MainOptions.MAINMEM, true));
    ok(new Set(MainOptions.PARSER, MainOptions.MainParser.RAW));
    ok(new CreateDB(NAME));
    final IOException ex = assertThrows(IOException.class,
        () -> session.execute(new Add(FN, FILE)));
    assertEquals(Text.NO_MAINMEM, ex.getMessage());
    ok(new Set(MainOptions.PARSER, MainOptions.MainParser.XML));
    ok(new Set(MainOptions.MAINMEM, false));
  }

  /** Create Backup Test.
   * Using glob Syntax. */
  @Test public final void alterBackup() {
    no(new AlterBackup("unknown", NAME));

    ok(new CreateDB(NAME));
    ok(new Close());
    ok(new CreateBackup(NAME));

    ok(new AlterBackup(NAME, NAME2));
    ok(new AlterBackup(NAME2, NAME));
    no(new AlterBackup(NAME2, NAME));
    no(new AlterBackup(NAME2, "?"));
    no(new AlterBackup("?", NAME2));
    ok(new DropBackup(NAME));
  }

  /** Command test. */
  @Test public final void alterDB() {
    no(new AlterDB("unknown", NAME));

    ok(new CreateDB(NAME));
    ok(new AlterDB(NAME, NAME2));
    ok(new CreateDB(NAME));
    ok(new Close());
    ok(new AlterDB(NAME, NAME2));
    no(new AlterDB(NAME, NAME2));
    no(new AlterDB(NAME2, "?"));
    no(new AlterDB("?", NAME2));

    // opened database, name with different case
    if(!Prop.CASE) {
      ok(new CreateDB(NAME));
      ok(new AlterDB(NAME.toLowerCase(Locale.ENGLISH), NAME2));
    }
  }

  /** Replaces a database while one of its files is opened elsewhere (GH2800). */
  @Test public final void lockedTarget() {
    ok(new CreateDB(NAME, "<new/>"));
    ok(new CreateDB(NAME2, "<old/>"));
    final File tbl = MetaData.file(context.soptions.dbPath(NAME2), DataText.DATATBL).file();
    final Command[] cmds = { new Close(), new AlterDB(NAME, NAME2), new Copy(NAME, NAME2),
      new Open(NAME2), new OptimizeAll() };
    for(final Command cmd : cmds) {
      // on Windows, the command will fail; the target database must remain intact
      try(RandomAccessFile raf = new RandomAccessFile(tbl, "r")) {
        session.execute(cmd);
      } catch(final IOException ex) {
        Util.debug(ex);
      }
      ok(new XQuery(_DB_GET.args(NAME2)));
    }
  }

  /** Restores the target database if a source file is opened elsewhere (GH2800). */
  @Test public final void lockedSource() {
    ok(new CreateDB(NAME, "<new/>"));
    ok(new CreateDB(NAME2, "<old/>"));
    ok(new Close());
    final File tbl = MetaData.file(context.soptions.dbPath(NAME), DataText.DATATBL).file();
    // on Windows, the command will fail, and the target database must be restored
    String expected = "<new/>";
    try(RandomAccessFile raf = new RandomAccessFile(tbl, "r")) {
      session.execute(new AlterDB(NAME, NAME2));
    } catch(final IOException ex) {
      Util.debug(ex);
      expected = "<old/>";
    }
    assertEquals(expected, ok(new XQuery(_DB_GET.args(NAME2))));
  }

  /** Replaces a database that is opened by the current session. */
  @Test public final void openedTarget() {
    ok(new CreateDB(NAME, "<new/>"));
    ok(new CreateDB(NAME2, "<old/>"));
    ok(new Copy(NAME, NAME2));
    assertEquals("<new/>", ok(new XQuery(_DB_GET.args(NAME2))));
    ok(new Open(NAME2));
    ok(new AlterDB(NAME, NAME2));
    assertEquals("<new/>", ok(new XQuery(_DB_GET.args(NAME2))));
    // the database stays open if it is the source
    ok(new Open(NAME2));
    no(new Copy(NAME2, NAME2));
    if(!Prop.CASE) no(new Copy(NAME2, NAME2.toLowerCase(Locale.ENGLISH)));
    assertEquals("<new/>", ok(new XQuery("/")));
  }

  /** Command test. */
  @Test public final void alterPassword() {
    ok(new CreateUser(NAME, NAME));
    ok(new AlterPassword(NAME, "test"));
    no(new AlterPassword(":", NAME));
    no(new AlterPassword("unknown", NAME));
  }

  /** Command test. */
  @Test public final void alterUser() {
    // admin cannot be renamed
    no(new AlterUser(ADMIN, NAME));
    no(new AlterUser(NAME, ADMIN));
    // invalid name
    no(new AlterUser(":", NAME));
    no(new AlterUser(NAME, ":"));
    // unknown user
    no(new AlterUser("unknown", NAME));

    // create and rename user
    ok(new CreateUser(NAME, NAME));
    ok(new AlterUser(NAME, NAME2));
    // rename to existing user
    ok(new CreateUser(NAME, NAME));
    no(new AlterUser(NAME, NAME2));
  }

  /** Retrieves binary data. */
  @Test public final void binaryGet() {
    ok(new CreateDB(NAME));
    // retrieve non-existing resource
    no(new BinaryGet(NAME2));
    // retrieve existing resource
    ok(new BinaryPut(NAME2, FILE));
    ok(new BinaryGet(NAME2));
  }

  /** Stores binary data. */
  @Test public final void binaryPut() {
    ok(new CreateDB(NAME));
    ok(new BinaryPut(NAME2, FILE));
    // file can be overwritten
    ok(new BinaryPut(NAME2, FILE));
    // adopt name from specified file
    ok(new BinaryPut("", FILE));
    // GH-2462: replace existing resource
    ok(new Delete(FN));
    ok(new Put(FN, "<x/>"));
    ok(new Get(FN));
    ok(new BinaryPut(FN, FILE));
    no(new Get(FN));
    // GH-2459
    try {
      ok(new XQuery(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('41')", FN)));
      ok(new Set(MainOptions.REPLACE, false));
      ok(new BinaryPut(FN, FILE));
      ok(new XQuery(_DB_GET_BINARY.args(NAME, FN)));
      ok(new XQuery("if(not(" + ATOMIC_EQUAL.args(_DB_GET_BINARY.args(NAME, FN),
          " xs:base64Binary('QQ==')") + ")) { error() }"));
      ok(new XQuery(_DB_PUT.args(NAME, "<a/>", FN)));
      ok(new BinaryPut(FN, FILE));
      no(new XQuery(_DB_GET_BINARY.args(NAME, FN)));
    } finally {
      ok(new Set(MainOptions.REPLACE, true));
    }

    // reject invalid or missing names
    no(new BinaryPut("", "</a>"));
    no(new BinaryPut("../x", FILE));
    no(new BinaryPut("dir/", "</a>"));
  }

  /** Stores character input with supplementary characters as UTF-8. */
  @Test public final void binaryPutReader() {
    execute(new CreateDB(NAME2));
    final BinaryPut cmd = new BinaryPut(FN);
    cmd.setInput(new InputSource(new StringReader("a😀")));
    execute(cmd);
    final String hex = "string(" + _DB_GET_BINARY.args(NAME2, FN) + "!xs:hexBinary(.))";
    assertEquals("61F09F9880", query(hex));
    execute(new DropDB(NAME2));
  }

  /** Command test. */
  @Test public final void close() {
    // close is successful, even if no database is opened
    ok(new Close());
    ok(new CreateDB(NAME, FILE));
    ok(new Close());
  }

  /** Create Backup Test.
   * Using glob Syntax. */
  @Test public final void createBackup() {
    no(new CreateBackup(NAME));
    ok(new CreateDB(NAME));
    ok(new CreateDB(NAME2));
    ok(new CreateBackup(NAME));
    ok(new Restore(NAME));
    ok(new Close());
    ok(new Restore(NAME));
    ok(new CreateBackup(NAME, "BLA"));
    ok(new Restore(NAME));
    ok(new DropBackup(NAME));
    ok(new CreateBackup(NAME + '*'));
    ok(new Restore(NAME2));
    ok(new DropBackup(NAME + '*'));
    no(new Restore(":"));
    ok(new CreateBackup(NAME + "?," + NAME));
    ok(new DropBackup(NAME2));
    ok(new Restore(NAME));
    no(new Restore(NAME + '?'));
    ok(new DropBackup(NAME));
  }

  /** Command test. */
  @Test public final void createDB() {
    ok(new CreateDB(NAME, FILE));
    ok(new InfoDB());
    ok(new CreateDB(NAME, FILE));
    ok(new CreateDB(NAME, "<x>te est</x>"));
    ok(new CreateDB("abcde"));
    ok(new DropDB("abcde"));
    ok(new CreateDB("a.b"));
    ok(new DropDB("a.b"));

    // invalid database names
    no(new CreateDB(""));
    no(new CreateDB(" "));
    no(new CreateDB(":"));
    no(new CreateDB("*?"));
    no(new CreateDB("/"));
    no(new CreateDB(".x"));
    no(new CreateDB("x."));
  }

  /** Command test. */
  @Test public final void createIndex() {
    no(new CreateIndex(null));
    for(final CmdIndex cmd : CmdIndex.values()) no(new CreateIndex(cmd));
    ok(new CreateDB(NAME, FILE));
    for(final CmdIndex cmd : CmdIndex.values()) ok(new CreateIndex(cmd));
    no(new CreateIndex("x"));
  }

  /** Command test. */
  @Test public final void createUser() {
    ok(new CreateUser(NAME2, "test"));
    ok(new CreateUser(NAME2, "test"));
    ok(new DropUser(NAME2));
    no(new CreateUser("", ""));
    no(new CreateUser(":", ""));

    ok(new CreateUser(Databases.DBCHARS, ""));
    ok(new DropUser(Databases.DBCHARS));
  }

  /** Command test. */
  @Test public final void delete() {
    // database must be opened to add and delete files
    no(new Delete(FILE));
    ok(new CreateDB(NAME));
    ok(new Delete(FILE));
    ok(new Add("", FILE));
    ok(new Delete(FILE));
    // target need not exist
    ok(new Delete(FILE));
    // delete binary file
    ok(new BinaryPut(FN, FILE));
    ok(new Delete(FN));
    ok(new Delete(FN));
  }

  /** Command test. */
  @Test public final void dir() {
    no(new Dir(FILE));
    ok(new CreateDB(NAME, FILE));
    ok(new Dir(FILE));
  }

  /**
   * Dropping backups.
   */
  @Test public final void dropBackup() {
    // dropping a backup with db name as argument
    ok(new CreateDB(NAME));
    ok(new CreateBackup(NAME));
    ok(new DropBackup(NAME));

    /* Creates 2 dbs: one with a short name (1), the other with a
     * longer name (2). (1) is a prefix of (2). Tests then, whether
     * backups of both dbs are deleted, when we drop backups of (1). */
    ok(new CreateDB(NAME));
    ok(new CreateDB(NAME2));
    ok(new CreateBackup(NAME));
    ok(new CreateBackup(NAME2));
    ok(new DropBackup(NAME));
  }

  /** Command test. */
  @Test public final void dropDB() {
    ok(new DropDB(NAME));
    ok(new CreateDB(NAME, FILE));
    ok(new DropDB(NAME2));
    ok(new DropDB(NAME));
    ok(new DropDB(NAME));
    ok(new CreateDB(NAME));
    ok(new CreateDB(NAME2));
    ok(new DropDB(NAME + '*'));
    no(new Open(NAME2));
    no(new DropDB(":"));
    no(new DropDB(""));

    ok(new CreateDB(NAME));
    ok(new CreateDB(NAME2));
    ok(new DropDB(NAME + ',' + NAME2));
    no(new DropDB(NAME + ", " + ':'));

    // an opened main-memory database is closed
    ok(new Set(MainOptions.MAINMEM, true));
    ok(new CreateDB(NAME));
    ok(new XQuery("."));
    ok(new DropDB(NAME));
    no(new XQuery("."));
    ok(new Set(MainOptions.MAINMEM, false));
  }

  /** Command test. */
  @Test public final void dropIndex() {
    for(final CmdIndex cmd : CmdIndex.values()) no(new DropIndex(cmd));
    ok(new CreateDB(NAME, FILE));
    ok(new CreateIndex(CmdIndex.FULLTEXT));
    // the sandbox server stores its databases in the sandbox root
    final IOFile path = new IOFile(session instanceof LocalSession ?
      context.soptions.dbPath() : sandbox(), NAME);
    final String indexFiles = "(txt|atv|tok|ftx).+\\.basex";
    assertNotEquals(0, path.children(indexFiles).length);
    for(final CmdIndex cmd : CmdIndex.values()) ok(new DropIndex(cmd));
    // index files are deleted
    assertEquals(0, path.children(indexFiles).length);
    no(new DropIndex("x"));
  }

  /** Command test. */
  @Test public final void dropUser() {
    ok(new CreateUser(NAME, NAME));
    ok(new CreateUser(NAME2, NAME));

    ok(new DropUser(NAME));
    ok(new DropUser(NAME2));
    no(new DropUser(""));
    no(new DropUser(NAME2, ":"));

    ok(new CreateDB(NAME));
    ok(new CreateUser(NAME, NAME));
    ok(new CreateUser(NAME2, NAME));
    ok(new DropUser(NAME2, NAME + '*'));
    ok(new DropUser(NAME + ',' + NAME2));
  }

  /** Command test. */
  @Test public final void export() {
    final IOFile exported = new IOFile(sandbox(), FN);
    no(new Export(exported.path()));
    ok(new CreateDB(NAME, FILE));
    ok(new Export(sandbox().toString()));
    ok(exported.exists());
    ok(new Export(sandbox().toString()));
    ok(exported.delete());
  }

  /** Command test. */
  @Test public final void find() {
    no(new Find("1"));
    ok(new CreateDB(NAME, FILE));
    ok(new Find("1"));
  }

  /** Command test. */
  @Test public final void flush() {
    no(new Flush());
    ok(new CreateDB(NAME));
    ok(new Flush());
    ok(new Close());
    no(new Flush());
  }

  /** Command test. */
  @Test public final void get() {
    ok(new CreateDB(NAME));
    // retrieve non-existing resource
    no(new Get(NAME2));
    // retrieve existing resource
    ok(new Add(NAME2, "<x/>"));
    ok(new Get(NAME2));
  }

  /** Command test. */
  @Test public final void grant() {
    ok(new CreateUser(NAME2, "test"));
    ok(new CreateUser(NAME, "test"));
    no(new Grant("something", NAME2));
    ok(new CreateDB(NAME));
    ok(new Grant("none", NAME + '*', NAME + '*'));
    no(new Grant("all", NAME2));
    no(new Grant("all", ":*?", ":*:"));
    ok(new DropUser(NAME + ',' + NAME2));
    no(new Grant("all", NAME));
    no(new Grant("all", NAME + '*', ":"));
  }

  /** Command test. */
  @Test public final void help() {
    no(new Help("bla"));
    ok(new Help(null));
  }

  /** Command test. */
  @Test public final void info() {
    ok(new Info());
  }

  /** Command test. */
  @Test public final void infoDB() {
    no(new InfoDB());
    ok(new CreateDB(NAME, FILE));
    ok(new InfoDB());
  }

  /** Command test. */
  @Test public final void infoIndex() {
    no(new InfoIndex());
    ok(new CreateDB(NAME, FILE));
    ok(new InfoIndex());
    no(new InfoIndex("x"));
  }

  /** Command test. */
  @Test public final void infoTable() {
    no(new InfoStorage("1", "2"));
    ok(new CreateDB(NAME, FILE));
    ok(new InfoStorage());
    ok(new InfoStorage("1", "2"));
    ok(new InfoStorage("1", null));
  }

  /** Command test. */
  @Test public final void list() {
    ok(new List());
    ok(new CreateDB(NAME, FILE));
    ok(new List());
  }

  /** Command test. */
  @Test public final void listdb() {
    no(new List(NAME));
    ok(new CreateDB(NAME, FILE));
    ok(new List(NAME));
  }

  /** Command test. */
  @Test public final void open() {
    no(new Open(NAME));
    ok(new CreateDB(NAME, FILE));
    ok(new Open(NAME));
    ok(new Open(NAME));
    no(new Open(":"));
  }

  /** Command test. */
  @Test public final void optimize() {
    no(new Optimize());
    no(new OptimizeAll());
    ok(new CreateDB(NAME, FILE));
    ok(new Optimize());
    ok(new Optimize());
    ok(new OptimizeAll());
  }

  /** Command test. */
  @Test public final void password() {
    ok(new Password(UserText.ADMIN));
  }

  /** Command test. */
  @Test public final void rename() {
    // database must be opened to rename paths
    no(new Rename(FILE, "xxx"));
    ok(new CreateDB(NAME, FILE));
    // target path must not be empty
    no(new Rename(FN, "."));
    no(new Rename(FN, ".."));
    no(new Rename(FN, "/"));
    no(new Rename(FN, ""));
    ok(new Rename(FILE, FILE));
    ok(new Rename(FILE, "xxx"));
    // source need not exist
    ok(new Rename(FILE, "xxx"));

    // check leading and trailing slashes
    ok(new CreateDB(NAME));
    ok(new Add("x.xml", "<x/>"));
    ok(new Rename("x.xml", "y.xml"));
    assertEquals('/' + NAME + "/y.xml", ok(new XQuery("base-uri(.)")));
    ok(new Rename("/", "a/"));
    assertEquals('/' + NAME + "/a/y.xml", ok(new XQuery("base-uri(.)")));
    ok(new Rename("a/", "/"));
    assertEquals('/' + NAME + "/y.xml", ok(new XQuery("base-uri(.)")));
    ok(new Rename("/", "a"));
    assertEquals('/' + NAME + "/a/y.xml", ok(new XQuery("base-uri(.)")));
    ok(new Rename("a", "/"));
    assertEquals('/' + NAME + "/y.xml", ok(new XQuery("base-uri(.)")));

    // move resources below their own path
    final String list = "string-join(sort(" + _DB_LIST.args(NAME) + "), ' ')";
    ok(new CreateDB(NAME));
    ok(new Add("a/x.xml", "<x/>"));
    ok(new XQuery(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('41')", "a/f")));
    ok(new Rename("a", "a/b/c"));
    assertEquals("a/b/c/f a/b/c/x.xml", ok(new XQuery(list)));
    ok(new Rename("a/b/c/f", "a/b/c/f/g"));
    assertEquals("a/b/c/f/g a/b/c/x.xml", ok(new XQuery(list)));
    ok(new Rename("/", "d"));
    assertEquals("d/a/b/c/f/g d/a/b/c/x.xml", ok(new XQuery(list)));

    // merge resources into existing directories
    ok(new CreateDB(NAME));
    ok(new Add("a/b/x.xml", "<x/>"));
    ok(new XQuery(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('41')", "a/b/f")));
    ok(new XQuery(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('42')", "a/b/b/f")));
    ok(new Rename("a/b", "a"));
    assertEquals("a/b/f a/f a/x.xml", ok(new XQuery(list)));
    assertEquals("A", ok(new XQuery(_DB_GET_BINARY.args(NAME, "a/f"))));
    ok(new Rename("a", "/"));
    assertEquals("b/f f x.xml", ok(new XQuery(list)));
    ok(new XQuery(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('43')", "c/g")));
    ok(new Rename("b", "c"));
    assertEquals("c/f c/g f x.xml", ok(new XQuery(list)));

    // value resources
    ok(new XQuery(_DB_PUT_VALUE.args(NAME, 1, "v")));
    ok(new Rename("v", "w/x"));
    assertEquals("1", ok(new XQuery(_DB_GET_VALUE.args(NAME, "w/x"))));
    ok(new Rename("w/x", "w/x/y"));
    ok(new Rename("w", "v"));
    assertEquals("c/f c/g f v/x/y x.xml", ok(new XQuery(list)));
    // values would be hidden by directories
    ok(new XQuery(_DB_PUT_VALUE.args(NAME, 2, "w/x") + ',' + _DB_PUT_VALUE.args(NAME, 3, "u")));
    no(new Rename("w", "v"));
    no(new Rename("w/x", "u/x"));
    no(new Rename("u", "u/"));
    assertEquals("c/f c/g f u v/x/y w/x x.xml", ok(new XQuery(list)));
    for(final String path : new String[] { "u", "v", "w" }) {
      ok(new XQuery(_DB_DELETE.args(NAME, path)));
    }

    // existing binary resources are not overwritten
    no(new Rename("c", "/"));
    assertEquals("c/f c/g f x.xml", ok(new XQuery(list)));
    no(new Rename("c/f", "f"));
    no(new Rename("c/g", "f/g"));
    no(new Rename("f", "c"));
    assertEquals("c/f c/g f x.xml", ok(new XQuery(list)));
    assertEquals("A", ok(new XQuery(_DB_GET_BINARY.args(NAME, "f"))));
  }

  /** Command test. */
  @Test public final void put() {
    // query to count number of documents
    final String count = COUNT.args(_DB_GET.args(NAME));
    // database must be opened to replace resources
    no(new Put(FILE, "xxx"));
    ok(new CreateDB(NAME, FILE));
    assertEquals("1", ok(new XQuery(count)));
    // replace existing document
    ok(new Put(FN, "<a/>"));
    assertEquals("1", ok(new XQuery(count)));
    // replace existing document (again)
    ok(new Put(FN, "<a/>"));
    assertEquals("1", ok(new XQuery(count)));
    // invalid content
    no(new Put(FN, ""));
    assertEquals("1", ok(new XQuery(count)));
    // invalid paths
    no(new Put(".", "<a/>"));
    no(new Put("..", "<a/>"));
    no(new Put("/", "<a/>"));
    // a failing replace should not remove existing documents
    no(new Put(FN, "<a>"));
    assertEquals("1", ok(new XQuery(count)));
    // replace binary and value resources with XML document
    ok(new XQuery(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('44415441')", "path")));
    ok(new XQuery(_DB_PUT_VALUE.args(NAME, 1, "path")));
    ok(new Put("path", "<b/>"));
    assertEquals("xml", ok(new XQuery(_DB_LIST_DETAILS.args(NAME, "path") + "/@type/string()")));
    // keep resources below the path
    ok(new XQuery(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('44')", "dir/bin")));
    ok(new Put("dir/doc.xml", "<c/>"));
    ok(new Put("dir", "<d/>"));
    assertEquals("dir/doc.xml dir dir/bin",
        ok(new XQuery("string-join(" + _DB_LIST.args(NAME, "dir") + ", ' ')")));
    no(new BinaryPut("dir", FILE));
    // replace value resource with binary resource
    ok(new XQuery(_DB_PUT_VALUE.args(NAME, 1, "val")));
    ok(new BinaryPut("val", FILE));
    assertEquals("binary", ok(new XQuery(_DB_LIST_DETAILS.args(NAME, "val") +
        "/@type/string()")));
    // raw parser: replace document with binary resource
    ok(new Put("raw", "<a/>"));
    ok(new Set(MainOptions.PARSER, MainOptions.MainParser.RAW));
    try {
      ok(new Put("raw", FILE));
    } finally {
      ok(new Set(MainOptions.PARSER, MainOptions.MainParser.XML));
    }
    assertEquals("binary", ok(new XQuery(_DB_LIST_DETAILS.args(NAME, "raw") +
        "/@type/string()")));
    // GH-2459
    try {
      ok(new XQuery(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('41')", FN)));
      ok(new Set(MainOptions.REPLACE, false));
      ok(new Put(FN, FILE));
      ok(new XQuery(_DB_GET_BINARY.args(NAME, FN)));
      ok(new XQuery("if(not(" + ATOMIC_EQUAL.args(_DB_GET_BINARY.args(NAME, FN),
          " xs:base64Binary('QQ==')") + ")) { error() }"));
    } finally {
      ok(new Set(MainOptions.REPLACE, true));
    }
}

  /** Command test. */
  @Test public final void restore() {
    no(new Restore(NAME));
    ok(new CreateDB(NAME));
    ok(new CreateBackup(NAME));
    ok(new Restore(NAME));
    no(new Restore(":"));
    ok(new DropBackup(NAME));
    no(new Restore(NAME));
    ok(new Open(NAME));
    no(new Restore(NAME));
    ok(new XQuery("."));
    ok(new CreateDB("test-1"));
    ok(new CreateBackup("test-1"));
    ok(new Restore("test-1"));
    ok(new DropBackup("test"));
    no(new Restore("test"));
    ok(new DropBackup("test-1"));
    ok(new DropDB("test-1"));

    ok(new CreateDB(Databases.DBCHARS));
    no(new Restore(Databases.DBCHARS));
    ok(new CreateBackup(Databases.DBCHARS));
    ok(new Restore(Databases.DBCHARS));
    ok(new DropBackup(Databases.DBCHARS));
    ok(new DropDB(Databases.DBCHARS));
  }

  /**
   * Command test.
   * @throws IOException I/O exception
   */
  @Test public final void run() throws IOException {
    // test xquery
    IOFile io = new IOFile("test.xq");
    no(new Run(io.path()));
    io.write("// li");
    no(new Run(io.path()));
    ok(new CreateDB(NAME, FILE));
    ok(new Run(io.path()));
    io.delete();
    // test command script (1)
    io = new IOFile("test.bxs");
    io.write("<info/>");
    ok(new Run(io.path()));
    // test command script (2)
    io = new IOFile("test.bxs");
    io.write("</>");
    no(new Run(io.path()));
    io.delete();
  }

  /** Command test. */
  @Test public final void execute() {
    ok(new Execute(new CreateDB(NAME, FILE).toString()));
    ok(new XQuery("//li"));
    ok(new Execute("<info/>"));
    ok(new Execute("<commands><info/><drop-db name='" + NAME + "'/></commands>"));
    no(new XQuery("//li"));

    // pass on command instances
    ok(new Execute(new Info()));
    ok(new Execute(new Info(), new Info()));
  }

  /** Command test. */
  @Test public final void set() {
    ok(new Set(MainOptions.STRIPWS, true));
    ok(new Set(MainOptions.STRIPWS, false));
    ok(new Set("stripws", false));
    ok(new Set("runs", 1));
    ok(new Set(MainOptions.TOKENINCLUDE, "id"));
    ok(new Set(MainOptions.TOKENINCLUDE, ""));
    no(new Set("runs", true));
    no(new Set(NAME2, NAME2));
  }

  /** Command test. */
  @Test public final void showOptions() {
    ok(new ShowOptions());
    ok(new ShowOptions(MainOptions.STRIPWS));
    ok(new ShowOptions(MainOptions.TOKENINCLUDE));
    no(new ShowOptions(NAME2));
  }

  /** Command test. */
  @Test public final void showUsers() {
    ok(new ShowUsers());
    ok(new ShowUsers(NAME));
    ok(new CreateDB(NAME));
    ok(new ShowUsers(NAME));
    no(new ShowUsers(":"));
  }

  /** Command test. */
  @Test public final void xquery() {
    no(new XQuery("/"));
    ok(new CreateDB(NAME, FILE));
    ok(new XQuery("/"));
    ok(new XQuery("1"));
    no(new XQuery("1+"));
  }

  /**
   * Copies of queries.
   * @throws Exception exception
   */
  @Test public final void xqueryCopy() throws Exception {
    final Command cmd = new XQuery("declare variable $a external; " +
      "string-join((., $a, static-base-uri()), '|')").
      bind(null, "C").bind("a", "A").baseURI("http://base.org/");
    final String expected = "C|A|http://base.org/";
    assertEquals(expected, cmd.execute(context));
    assertEquals(expected, cmd.copy(context).execute(context));

    // quotes of a search string must be preserved
    new CreateDB(NAME, "<x><y>a b</y><y>b a</y></x>").execute(context);
    final Command find = new Find("\"a b\"");
    final String result = find.execute(context), copy = find.copy(context).execute(context);
    new DropDB(NAME).execute(context);
    assertEquals("<y>a b</y>", result);
    assertEquals("<y>a b</y>", copy);
  }

  /** Command test. */
  @Test public final void test() {
    no(new org.basex.core.cmd.Test("sfsdssdf"));
    no(new org.basex.core.cmd.Test(FOLDER + "tests.xqm"));
    ok(new org.basex.core.cmd.Test(FOLDER + "tests-ok.xqm"));
  }

  /**
   * Assumes that the specified flag is successful.
   * @param flag flag
   */
  private static void ok(final boolean flag) {
    assertTrue(flag);
  }

  /**
   * Assumes that this command is successful.
   * @param cmd command reference
   * @return result as string or {@code null}
   */
  static String ok(final Command cmd) {
    try {
      return session.execute(cmd);
    } catch(final IOException ex) {
      fail(Util.message(ex));
      return null;
    }
  }

  /**
   * Assumes that this command fails.
   * @param cmd command reference
   */
  private static void no(final Command cmd) {
    try {
      session.execute(cmd);
      fail("\"" + cmd + "\" was supposed to fail.");
    } catch(final IOException expected) {
      Util.debug(expected);
    }
  }
}
