package org.basex.query.func;

import static org.basex.core.Text.*;
import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.core.cmd.Set;
import org.basex.core.parse.Commands.*;
import org.basex.io.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.basex.util.http.MediaType;
import org.basex.util.list.*;
import org.basex.util.options.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * This class tests the functions of the Database Module.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DbModuleTest extends SandboxTest {
  /** Invalid characters for database names. */
  private static final char[] INVALID = ",*?;\\/:\"<>|".toCharArray();
  /** Test file. */
  private static final String XML = "src/test/resources/input.xml";
  /** Test file. */
  private static final String CSV = "src/test/resources/input.csv";
  /** Test file. */
  private static final String HTML = "src/test/resources/input.html";
  /** Test folder. */
  private static final String FLDR = "src/test/resources/dir/";
  /** Number of XML files for folder. */
  private static final int XMLFILES;

  static {
    int files = 0;
    for(final IOFile file : new IOFile(FLDR).children()) {
      if(file.name().endsWith(IO.XMLSUFFIX)) ++files;
    }
    XMLFILES = files;
  }

  /** Initializes a test. */
  @BeforeEach public void initTest() {
    execute(new CreateDB(NAME, XML));
  }

  /** Finalizes a test. */
  @AfterEach public void finish() {
    set(MainOptions.MAINMEM, false);
    set(MainOptions.UPDINDEX, true);
    set(MainOptions.TEXTINCLUDE, "");
    set(MainOptions.ATTRINCLUDE, "");
    set(MainOptions.TOKENINCLUDE, "");
    set(MainOptions.FTINCLUDE, "");
    set(MainOptions.STRIPWS, false);
    execute(new DropDB(NAME));
  }

  /** Test method. */
  @Test public void addMainMem() {
    final Function func = _DB_ADD;
    execute(new DropDB(NAME));
    set(MainOptions.MAINMEM, true);
    execute(new CreateDB(NAME, XML));
    error(func.args(NAME, " xs:base64Binary('AQID')", "b.bin"), DB_MAINMEM_X);
    error(func.args(NAME, 123, "v"), DB_MAINMEM_X);
    error(func.args(NAME, XML, "r.xml", " { 'parser': 'raw' }"), UPDBERROR_X);
    assertFalse(context.soptions.dbPath(NAME).exists());
  }

  /** Test method. */
  @Test public void add() {
    final Function func = _DB_ADD;
    query("count(" + COLLECTION.args(NAME) + ")", 1);
    query(func.args(NAME, XML));
    query("count(" + COLLECTION.args(NAME) + ")", 2);

    query(func.args(NAME, " <root/>", "t1.xml"));
    query("count(" + COLLECTION.args(NAME + "/t1.xml") + "/root)", 1);

    query(func.args(NAME, " document { <root/> }", "t2.xml"));
    query("count(" + COLLECTION.args(NAME + "/t2.xml") + "/root)", 1);

    query(func.args(NAME, " <root/>", "test/t3.xml"));
    query("count(" + COLLECTION.args(NAME + "/test/t3.xml") + "/root)", 1);

    query(func.args(NAME, XML, "in/"));
    query("count(" + COLLECTION.args(NAME + "/in/input.xml") + "/html)", 1);

    query(func.args(NAME, XML, "test/t4.xml"));
    query("count(" + COLLECTION.args(NAME + "/test/t4.xml") + "/html)", 1);

    query(func.args(NAME, FLDR, "test/dir"));
    query("count(" + COLLECTION.args(NAME + "/test/dir") + ")", XMLFILES);

    query("for $f in " + _FILE_LIST.args(FLDR, true, "*.xml") +
        " return " + func.args(NAME, " '" + FLDR + "' || $f", "dir"));
    query("count(" + COLLECTION.args(NAME + "/dir") + ")", XMLFILES);

    query("for $i in 1 to 3 return " + func.args(NAME, " <root/>", " 'doc' || $i"));
    query("count(" + " for $i in 1 to 3 return " +
        COLLECTION.args(" '" + NAME + "/doc' || $i") + ")", 3);

    // specify parsing options
    query(func.args(NAME, " '<a> </a>'", "strip.xml",
        " { '" + lc(MainOptions.STRIPWS) + "': true() }"));
    query(_DB_GET.args(NAME, "strip.xml"), "<a/>");
    query(func.args(NAME, " '<a> </a>'", "nostrip.xml",
        " { '" + lc(MainOptions.STRIPWS) + "': false() }"));
    query(_DB_GET.args(NAME, "nostrip.xml"), "<a> </a>");

    // specify parsing options
    query(func.args(NAME, CSV, "csv2.xml",
        " { 'parser': 'csv', 'csvparser': { 'header': 'true' } }"));
    query("exists(" + _DB_GET.args(NAME, "csv2.xml") + "//City)", true);
    query(func.args(NAME, CSV, "csv3.xml",
        " { 'parser': 'csv', 'csvparser': { 'header': true() } }"));
    query("exists(" + _DB_GET.args(NAME, "csv3.xml") + "//City)", true);

    error(func.args(NAME, CSV, "csv.xml",
        " { 'parser': ('csv', 'html') }"), BASEX_OPTIONS_X);
    query(func.args(NAME, CSV, "csv4.xml",
        " { 'parser': 'csv', 'csvparser': { 'header': ('A', 'B') } }"));
    query("exists(" + _DB_GET.args(NAME, "csv4.xml") + "//A)", true);
    error(func.args(NAME, CSV, "csv.xml",
        " { 'parser': 'csv', 'csvparser': { 'headr': 'true' } }"), BASEX_OPTIONS_X);
    error(func.args(NAME, CSV, "csv.xml",
        " { 'parser': 'csv', 'csvparser': 'headr=true' }"), BASEX_OPTIONS_X);
    error(func.args(NAME, CSV, "csv.xml",
        " { 'parser': 'csv', 'csvparser': 'header=true' }"), BASEX_OPTIONS_X);

    error(func.args(NAME, " <a/>"), DB_PATH_X);
    error("declare base-uri 'http://x/y.xml'; " + func.args(NAME, " document { <a/> }"),
        DB_PATH_X);
    error(func.args(NAME, " <a/>", " ()"), DB_PATH_X);
    error(func.args(NAME, " <a/>", ""), DB_PATH_X);
    error(func.args(NAME, " <a/>", "/"), DB_PATH_X);

    // add document with namespaces
    query(_DB_ADD.args(NAME, " document { <x xmlns:a='a' a:y='' /> }", "x"));
  }

  /** Test method: adding mixed XML, binary, and value resources. */
  @Test public void add2() {
    final Function func = _DB_ADD;

    // type dispatch: binary literal becomes a binary resource
    query(func.args(NAME, " xs:hexBinary('41')", "bin1"));
    query(_DB_GET_BINARY.args(NAME, "bin1"), "A");

    // type dispatch: map is stored as a value resource
    query(func.args(NAME, " { 'a': 1 }", "val1"));
    query(_DB_GET_VALUE.args(NAME, "val1") + "?a", 1);

    // explicit override: string stored as a value resource
    query(func.args(NAME, "Hello", " { 'val2': 'value' }"));
    query(_DB_GET_VALUE.args(NAME, "val2"), "Hello");

    // multi-input: XML node + binary literal + value in a single call
    query(func.args(NAME,
        " (<doc/>, xs:hexBinary('42'), { 'k': 'v' })",
        " ('multi.xml', 'multi.bin', 'multi.val')"));
    query(_DB_GET.args(NAME, "multi.xml") + "/root()", "<doc/>");
    query(_DB_GET_BINARY.args(NAME, "multi.bin"), "B");
    query(_DB_GET_VALUE.args(NAME, "multi.val") + "?k", "v");

    // duplicate XML paths in one call: allowed (db:add semantics)
    query(func.args(NAME, " (<a/>, <a/>)", " ('dup.xml', 'dup.xml')"));
    query("count(" + _DB_GET.args(NAME, "dup.xml") + ")", 2);

    // duplicate binary path within one call: conflict
    error(func.args(NAME,
        " (xs:hexBinary('41'), xs:hexBinary('42'))",
        " ('clash.bin', 'clash.bin')"), DB_CONFLICT5_X);
    // duplicate value path within one call: conflict
    error(func.args(NAME, " (1, 2)", " ('clash.val', 'clash.val')"), DB_CONFLICT5_X);

    // two calls in a single query: the conflict is detected when the updates are merged
    error(func.args(NAME, " xs:hexBinary('41')", " { 'merge.bin': 'binary' }") + ", " +
        func.args(NAME, " xs:hexBinary('42')", " { 'merge.bin': 'binary' }"), DB_CONFLICT5_X);

    // existing binary resource: second db:add against same path is rejected
    query(func.args(NAME, " xs:hexBinary('41')", "exists.bin"));
    error(func.args(NAME, " xs:hexBinary('42')", "exists.bin"), DB_CONFLICT5_X);
    // existing value resource: same
    query(func.args(NAME, " 1", "exists.val"));
    error(func.args(NAME, " 2", "exists.val"), DB_CONFLICT5_X);

    // empty inputs: no-op
    query(func.args(NAME, " ()"));

    // error: count mismatch between inputs and paths
    error(func.args(NAME, " (<a/>, <b/>)", "only-one.xml"), DB_ARGS_X_X);

    // error: type 'binary' with a non-binary, non-string input
    error(func.args(NAME, " xs:date('2026-05-13')", " { 'x.bin': 'binary' }"), INVTYPE_X);
    // error: type 'xml' with a binary literal
    error(func.args(NAME, " xs:hexBinary('41')", " { 'x.xml': 'xml' }"), INVTYPE_X);
    // error: empty path for binary
    error(func.args(NAME, " xs:hexBinary('41')", " { '': 'binary' }"), DB_PATH_X);
    // error: empty path for value
    error(func.args(NAME, " 1", " { '': 'value' }"), DB_PATH_X);

    // error: input pointing to a directory
    error(func.args(NAME, " <doc/>", " { 'x.bin': 'binary' }"), WHICHRES_X);
  }

  /** Test method. */
  @Test public void alter() {
    // close database in global context
    final Function func = _DB_ALTER;
    execute(new Close());

    // rename database to new name and vice versa
    query(func.args(NAME, NAME + 'a'));
    query(func.args(NAME + 'a', NAME));

    // invalid names
    for(final char ch : INVALID) error(func.args("x", ch), DB_NAME_X);
    for(final char ch : INVALID) error(func.args(ch, "x"), DB_NAME_X);

    // same name is disallowed
    error(func.args(NAME, NAME), DB_CONFLICT4_X);
    // source database does not exist
    error(func.args(NAME + "alter", NAME), DB_GET1_X);
  }

  /** Test method. */
  @Test public void alterBackup() {
    // close database in global context
    final Function func = _DB_ALTER_BACKUP;
    execute(new Close());

    query(_DB_CREATE_BACKUP.args(NAME));

    // rename database to new name and vice versa
    query(func.args(NAME, NAME + 'a'));
    query(func.args(NAME + 'a', NAME));

    // invalid names
    for(final char ch : INVALID) error(func.args("x", ch), DB_NAME_X);
    for(final char ch : INVALID) error(func.args(ch, "x"), DB_NAME_X);

    // same name is disallowed
    error(func.args(NAME, NAME), DB_CONFLICT4_X);
    // source database does not exist
    error(func.args(NAME + "alter", NAME), DB_NOBACKUP_X);

    // alter backup twice during the same query
    error(func.args(NAME, NAME + 'a') + ',' + func.args(NAME, NAME + 'b'), DB_CONFLICT2_X_X);

    execute(new DropBackup(NAME));
    error(func.args(NAME, NAME + "alter"), DB_NOBACKUP_X);
  }

  /** Test method. */
  @Test public void attribute() {
    // run function without and with index
    final Function func = _DB_ATTRIBUTE;
    execute(new DropIndex(CmdIndex.ATTRIBUTE));
    error(func.args(NAME, "0"), DB_NOINDEX_X_X);

    execute(new CreateIndex(CmdIndex.ATTRIBUTE));
    query(func.args(NAME, "0"), "id=\"0\"");
    query(func.args(NAME, "0", "id"), "id=\"0\"");
    query(func.args(NAME, "0", "XXX"), "");
    query(func.args(NAME, "XXX"), "");

    // name filter: index size must not be assigned as result size
    query("let $a := " + func.args(NAME, "0", "XXX") + " return count($a)", 0);
    // unprefixed attribute names are in no namespace
    query("declare default element namespace 'd'; " + func.args(NAME, "0", "id"), "id=\"0\"");
  }

  /** Test method. */
  @Test public void attributeRange() {
    // run function without and with index
    final Function func = _DB_ATTRIBUTE_RANGE;
    execute(new DropIndex(CmdIndex.ATTRIBUTE));
    error(func.args(NAME, "0", "9") + "/data()", DB_NOINDEX_X_X);

    execute(new CreateIndex(CmdIndex.ATTRIBUTE));
    query(func.args(NAME, "0", "9") + "/data()", "0\n1");
    query(func.args(NAME, "XXX", "XXX"), "");

    query(func.args(NAME, "0", "9", "id") + "/data()", "0\n1");
    query(func.args(NAME, "0", "9", "xyz"), "");
  }

  /** Test method. */
  @Test public void backups() {
    final Function func = _DB_BACKUPS;
    query("count(" + func.args(NAME) + ")", 0);
    execute(new CreateBackup(NAME, "BLA"));
    query("count(" + func.args() + ")", 1);
    query("count(" + func.args(NAME) + ")", 1);
    query("count(" + func.args(NAME) + "/(@database | @date | @size | @comment))", 4);
    query(func.args(NAME) + "/@comment ! data()", "BLA");
    query("count(" + func.args(NAME + 'X') + ")", 0);
    execute(new DropBackup(NAME));
    query("count(" + func.args(NAME) + ")", 0);
  }

  /** Test method. */
  @Test public void contentType() {
    final Function func = _DB_CONTENT_TYPE;
    query(_DB_ADD.args(NAME, " <a/>", "xml"));
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('626C61')", "binary"));
    query(func.args(NAME, "xml"), MediaType.APPLICATION_XML.toString());
    query(func.args(NAME, "binary"), MediaType.APPLICATION_OCTET_STREAM.toString());
    error(func.args(NAME, "test"), WHICHRES_X);
  }

  /** Test method. */
  @Test public void copy() {
    // close database in global context
    final Function func = _DB_COPY;
    execute(new Close());

    // copy database to new name and vice versa
    query(func.args(NAME, NAME + 'c'));
    try {
      query(func.args(NAME + 'c', NAME));
    } finally {
      query(_DB_DROP.args(NAME + 'c'));
    }

    // invalid names
    for(final char ch : INVALID) error(func.args("x", ch), DB_NAME_X);
    for(final char ch : INVALID) error(func.args(ch, "x"), DB_NAME_X);

    // same name is disallowed
    error(func.args(NAME, NAME), DB_CONFLICT4_X);
    // source database does not exist
    error(func.args(NAME + "copy", NAME), DB_GET1_X);

    // copy to the same target twice during the same query
    error(func.args(NAME, NAME + 'c') + ',' + func.args(NAME, NAME + 'c'), DB_CONFLICT1_X_X);
    // copy to two targets during the same query: primitives are merged
    try {
      query(func.args(NAME, NAME + 'c') + ',' + func.args(NAME, NAME + 'd'));
      query(_DB_EXISTS.args(NAME + 'c') + " and " + _DB_EXISTS.args(NAME + 'd'), true);
    } finally {
      query(_DB_DROP.args(NAME + 'c') + ',' + _DB_DROP.args(NAME + 'd'));
    }
  }

  /** Test method. */
  @Test public void counts() {
    final Function func = _DB_COUNTS;
    execute(new CreateDB(NAME, "<works>"
        + "<w y='1905'><c>A</c><c>B</c><c>A</c></w><w y='1911'><c x='1'>B</c></w><w/>"
        + "</works>"));
    final String nodes = " db:get('" + NAME + "')//w";

    // values are counted once per node, in the order in which they are found
    query(entries(func.args(nodes, " fn { c }")), "A=1\nB=2");
    query(entries(func.args(nodes, " fn { c/@x }")), "1=1");
    query(entries(func.args(nodes, " fn($w as element(w)) { $w/c }")), "A=1\nB=2");
    query(entries(func.args(" <a><b>x</b><b>x</b></a>", " fn { b }")), "x=1");

    // options
    query(entries(func.args(nodes, " fn { c }", " { 'missing': 'none' }")),
        "A=1\nB=2\nnone=1");
    query(entries(func.args(nodes, " fn { c }", " { 'missing': 'A' }")), "A=2\nB=2");
    query(entries(func.args(nodes, " fn { @y }", " { 'width': 10 }")), "1900=1\n1910=1");
    query(func.args(nodes, " fn { @y }", " { 'width': 10 }") + " => map:keys() => head()"
        + " instance of xs:double", true);

    // other functions are invoked for each node
    query(entries(func.args(nodes, " fn($w) { $w/c ! lower-case(.) }")), "a=1\nb=2");
    query("declare function local:f($values as fn(node()) as xs:anyAtomicType*) {"
        + func.args(nodes, " $values") + "}; " + entries("local:f(fn { c })"), "A=1\nB=2");

    // namespaces
    execute(new CreateDB(NAME, "<w xmlns:p='u'><p:c>A</p:c><c>B</c></w>"));
    query("declare namespace p = 'u'; " + entries(func.args(nodes, " fn { p:c }")), "A=1");
    query(entries(func.args(nodes, " fn { *:c }")), "A=1\nB=1");
    execute(new CreateDB(NAME, "<r><w><c xmlns='u'>A</c><c>B</c></w></r>"));
    query(entries(func.args(nodes, " fn($w) { $w/c }")), "B=1");
    execute(new CreateDB(NAME, "<w xmlns='u'><c>A</c><c>B</c></w>"));
    query(entries(func.args(" db:get('" + NAME + "')/*", " fn($w) { $w/Q{u}c }")), "A=1\nB=1");

    error(func.args(nodes, " fn { c }", " { 'width': 0 }"), INVALIDVALUE_X_X);
    error(func.args(nodes, " fn($a, $b) { $a }"), INVARITY_X_X);
  }

  /**
   * Returns a query that converts value counts to strings.
   * @param counts query that returns value counts
   * @return query
   */
  private static String entries(final String counts) {
    return "map:for-each(" + counts + ", fn($k, $v) { $k || '=' || $v })";
  }

  /** Test method. */
  @Test public void create() {
    final Function func = _DB_CREATE;
    execute(new Close());

    // create DB without initial content
    query(func.args(NAME));
    query(_DB_EXISTS.args(NAME), true);

    // create DB w/ initial content
    query(func.args(NAME, " <dummy/>", "t1.xml"));
    query(_DB_GET.args(NAME) + "/root()", "<dummy/>");

    // create DB w/ initial content via document constructor
    query(func.args(NAME, " document { <dummy/> }", "t2.xml"));
    query(_DB_GET.args(NAME) + "/root()", "<dummy/>");

    // create DB w/ initial content given as string
    query(func.args(NAME, " <dummy/>", "t1.xml"));
    query(_DB_GET.args(NAME) + "/root()", "<dummy/>");

    // create DB w/ initial content multiple times
    query(func.args(NAME, " <dummy/>", "t1.xml"));
    query(func.args(NAME, " <dummy/>", "t1.xml"));
    query(_DB_GET.args(NAME) + "/root()", "<dummy/>");

    // try to create DB twice during same query
    error(func.args(NAME) + ',' + func.args(NAME), DB_CONFLICT1_X_X);

    // create DB from file
    query(func.args(NAME, XML, "in/"));
    query("count(" + COLLECTION.args(NAME + "/in/input.xml") + "/html)", 1);

    // create DB from folder
    query(func.args(NAME, FLDR, "test/dir"));
    query("count(" + COLLECTION.args(NAME + "/test/dir") + ")", XMLFILES);

    // create DB w/ more than one input
    query(func.args(NAME, " (<a/>, <b/>)", " ('1.xml', '2.xml')"));
    query(func.args(NAME, " (<a/>, '" + XML + "')", " ('1.xml', '2.xml')"));

    error(func.args(NAME, " ()", "1.xml"), DB_ARGS_X_X);
    error(func.args(NAME, " (<a/>, <b/>)", "1.xml"), DB_ARGS_X_X);

    // create and drop more than one database
    query("for $i in 1 to 5 return " + func.args(" '" + NAME + "' || $i"));
    query("for $i in 1 to 5 return " + _DB_DROP.args(" '" + NAME + "' || $i"));

    // create DB with initial EMPTY content
    error(func.args(""), DB_NAME_X);

    // try to access non-existing DB
    query(_DB_DROP.args(NAME));
    error(func.args(NAME) + ',' + _DB_DROP.args(NAME), DB_GET1_X);

    // run update on existing DB then drop it and create a new one
    query(func.args(NAME, " <a/>", "a.xml"));
    query("insert node <dummy/> into " + _DB_GET.args(NAME));
    query(func.args(NAME, " <dummy/>", "t1.xml") +
        ", insert node <dummy/> into " + _DB_GET.args(NAME) + ',' +
        _DB_DROP.args(NAME));
    query(_DB_GET.args(NAME) + "/root()", "<dummy/>");

    // eventually drop database
    query(_DB_DROP.args(NAME));

    // specify index options
    for(final boolean b : new boolean[] { true, false }) {
      query(func.args(NAME, " ()", " ()",
          " { '" + lc(MainOptions.UPDINDEX) + "': " + b + "() }"));
      query(_DB_INFO.args(NAME) + "//" + lc(MainOptions.UPDINDEX) + "/text()", b);
    }
    assertEquals(true, context.options.get(MainOptions.UPDINDEX));

    final String[] numberOptions = lc(MainOptions.MAXCATS, MainOptions.MAXLEN);
    final String[] boolOptions = lc(MainOptions.TEXTINDEX, MainOptions.ATTRINDEX,
        MainOptions.TOKENINDEX, MainOptions.FTINDEX, MainOptions.STEMMING,
        MainOptions.CASESENS, MainOptions.DIACRITICS);
    final String[] stringOptions = lc(MainOptions.LANGUAGE, MainOptions.STOPWORDS);

    for(final String option : numberOptions) {
      query(func.args(NAME, " ()", " ()", " { '" + option + "': 1 }"));
    }
    for(final String option : boolOptions) {
      for(final boolean v : new boolean[] { true, false }) {
        query(func.args(NAME, " ()", " ()", " { '" + option + "': " + v + "() }"));
      }
    }
    for(final String option : stringOptions) {
      query(func.args(NAME, " ()", " ()", " { '" + option + "': '' }"));
    }

    // specify parsing options
    query(func.args(NAME, " '<a> </a>'", "a.xml",
        " { '" + lc(MainOptions.STRIPWS) + "': true() }"));
    query(_DB_GET.args(NAME), "<a/>");
    query(func.args(NAME, " '<a> </a>'", "a.xml",
        " { '" + lc(MainOptions.STRIPWS) + "': false() }"));
    query(_DB_GET.args(NAME), "<a> </a>");

    query("(# db:stripws true #) { " + func.args(NAME, " '<a> </a>'", "a.xml") + " }");
    query(_DB_GET.args(NAME), "<a/>");

    // global options are ignored; declarations, pragmas and supplied options are applied
    final String updindex = _DB_INFO.args(NAME) + "//" + lc(MainOptions.UPDINDEX) + "/text()";
    set(MainOptions.STRIPWS, true);
    set(MainOptions.UPDINDEX, false);
    query(func.args(NAME, " '<a> </a>'", "a.xml"));
    query(_DB_GET.args(NAME), "<a> </a>");
    query(updindex, true);
    set(MainOptions.STRIPWS, false);
    set(MainOptions.UPDINDEX, true);

    query("declare option db:stripws 'true'; " + func.args(NAME, " '<a> </a>'", "a.xml"));
    query(_DB_GET.args(NAME), "<a/>");
    query("(# db:updindex false #) { " + func.args(NAME) + " }");
    query(updindex, false);
    query("declare option db:updindex 'false'; " + func.args(NAME));
    query(updindex, false);
    query("(# db:updindex false #) { " +
        func.args(NAME, " ()", " ()", " { 'updindex': true() }") + " }");
    query(updindex, true);

    final String path = "src/test/resources/example.json";
    query("(# db:parser json #) { " + func.args(NAME, path, "a.json") + " }");
    query(_DB_GET.args(NAME) + "/* ! name()", "json");

    // invalid index options are rejected before the existing database is replaced
    final String ftmixed = " { '" + lc(MainOptions.FTINDEX) + "': true(), '" +
        lc(MainOptions.FTMIXED) + "': true()";
    error(func.args(NAME, " ()", " ()", ftmixed + " }"), BASEX_OPTIONS_X);
    query(_DB_GET.args(NAME) + "/* ! name()", "json");
    query(func.args(NAME, " ()", " ()",
        ftmixed + ", '" + lc(MainOptions.FTINCLUDE) + "': 'p' }"));
    query(_DB_EXISTS.args(NAME), true);

    // specify unknown or invalid options
    error(func.args(NAME, " ()", " ()", " { 'xyz': 'abc' }"),
        BASEX_OPTIONS_X);
    error(func.args(NAME, " ()", " ()", " { '" + lc(MainOptions.MAXLEN) + "': 'a' }"),
        BASEX_OPTIONS_X);
    error(func.args(NAME, " ()", " ()", " { '" + lc(MainOptions.TEXTINDEX) + "': 'nope' }"),
        BASEX_OPTIONS_X);

    // invalid names
    for(final char ch : INVALID) error(func.args(ch), DB_NAME_X);
  }

  /** Test method. */
  @Test public void create2() {
    final Function func = _DB_CREATE;
    final String dbName = NAME + "DBCreate";

    query(func.args(dbName));
    execute(new Open(dbName));
    error(func.args(dbName), DB_LOCK1_X);
    // close and try again
    execute(new Close());
    query(func.args(dbName));
    // eventually drop database
    query(_DB_DROP.args(dbName));
  }

  /** Test method: creating a database with mixed XML, binary, and value resources. */
  @Test public void create3() {
    final Function func = _DB_CREATE;
    execute(new Close());

    // type dispatch: binary literal becomes a binary resource
    query(func.args(NAME, " xs:hexBinary('41')", "bin"));
    query(_DB_GET_BINARY.args(NAME, "bin"), "A");

    // type dispatch: maps are stored as values
    query(func.args(NAME, " { 'a': 1 }", "data"));
    query(_DB_GET_VALUE.args(NAME, "data") + "?a", 1);

    // type dispatch: integers are stored as values
    query(func.args(NAME, " 42", "answer"));
    query(_DB_GET_VALUE.args(NAME, "answer"), 42);

    // explicit override: string stored as a value resource (db:put-value semantics)
    query(func.args(NAME, "Hallo Welt", " { 'note.txt': 'value' }"));
    query(_DB_GET_VALUE.args(NAME, "note.txt"), "Hallo Welt");

    // explicit override: xs:anyURI stored as a value resource
    query(func.args(NAME, " xs:anyURI('http://example.org/')", " { 'uri': 'value' }"));
    query(_DB_GET_VALUE.args(NAME, "uri"), "http://example.org/");

    // explicit override: file path read as binary
    query(func.args(NAME, XML, " { 'a.bin': 'binary' }"));
    query("string-length(" + _DB_GET_BINARY.args(NAME, "a.bin") + ") > 0", true);

    // explicit override: type 'xml' on a string is identical to default behavior
    query(func.args(NAME, XML, " { 'a.xml': 'xml' }"));
    query("count(" + _DB_GET.args(NAME, "a.xml") + "/html)", 1);

    // explicit override: node stored as a value resource (XDM value, not XML)
    query(func.args(NAME, " <node/>", " { 'node.xdm': 'value' }"));
    query(_DB_GET_VALUE.args(NAME, "node.xdm"), "<node/>");

    // mixed inputs: XML node + binary literal in one call
    query(func.args(NAME, " (<doc/>, xs:hexBinary('42'))", " ('doc.xml', 'b')"));
    query(_DB_GET.args(NAME, "doc.xml") + "/root()", "<doc/>");
    query(_DB_GET_BINARY.args(NAME, "b"), "B");

    // mixed inputs in a single call: XML, binary literal, value, IO ref as binary
    query(func.args(NAME,
        " (<doc/>, xs:hexBinary('42'), { 'k': 'v' }, '" + XML + "')",
        " ('doc.xml', 'b', { 'data': 'value' }, { 'page.html': 'binary' })"));
    query(_DB_GET.args(NAME, "doc.xml") + "/root()", "<doc/>");
    query(_DB_GET_BINARY.args(NAME, "b"), "B");
    query(_DB_GET_VALUE.args(NAME, "data") + "?k", "v");
    query("string-length(" + _DB_GET_BINARY.args(NAME, "page.html") + ") > 0", true);

    // error: more than one entry in the metadata map
    error(func.args(NAME, "x", " { 'a.txt': 'value', 'b': 'value' }"), DB_PATH_X);
    // error: empty path in the metadata map
    error(func.args(NAME, "x", " { '': 'value' }"), DB_PATH_X);
    // error: no single resource type in the metadata map
    error(func.args(NAME, "x", " { 'a': () }"), DB_PATH_X);
    error(func.args(NAME, "x", " { 'a': ('value', 'value') }"), DB_PATH_X);
    // error: unknown resource type
    error(func.args(NAME, "x", " { 'a': 'unknown' }"), EXP_FOUND_X_X);
    // error: type 'binary' with a non-binary, non-string input
    error(func.args(NAME, " xs:date('2026-05-13')", " { 'a': 'binary' }"), INVTYPE_X);
    // error: type 'xml' with a binary literal
    error(func.args(NAME, " xs:hexBinary('41')", " { 'a': 'xml' }"), INVTYPE_X);
    // error: duplicate binary path within a single call
    error(func.args(NAME,
        " (xs:hexBinary('41'), xs:hexBinary('42'))",
        " ('clash', 'clash')"), DB_CONFLICT5_X);
    // error: duplicate value path within a single call
    error(func.args(NAME, " (1, 2)", " ('clash', 'clash')"), DB_CONFLICT5_X);

    // error: input pointing to a directory
    error(func.args(NAME, " <doc/>", " { 'x.bin': 'binary' }"), WHICHRES_X);

    // eventually drop database
    query(_DB_DROP.args(NAME));
  }

  /** Invalid index options must not replace an existing database. */
  @Test public void createIndexError() {
    final Function func = _DB_CREATE;
    execute(new Close());
    query(func.args(NAME, " (<old/>, xs:hexBinary('00'))", " ('old.xml', 'old.bin')"));
    for(final String options : new String[] {
      " { 'ftindex': true(), 'stopwords': 'unknown-stopwords.txt' }",
      " { 'ftindex': true(), 'ftmixed': true() }",
      " { 'textindex': true(), 'textinclude': '1bad' }"
    }) {
      error(func.args(NAME, " <new>text</new>", "new.xml", options), BASEX_OPTIONS_X);
      error(func.args(NAME, " (<new>text</new>, xs:hexBinary('00'))", " ('new.xml', 'new.bin')",
          options), BASEX_OPTIONS_X);
      error(_DB_OPTIMIZE.args(NAME, false, options), BASEX_OPTIONS_X);
    }
    query(_DB_LIST.args(NAME), "old.xml\nold.bin");
    query(_DB_DROP.args(NAME));
  }

  /**
   * Index updates and rebuilds use the stored stop words, even if the original file was deleted.
   * @param updindex incremental index update flag
   * @throws IOException I/O exception
   */
  @ParameterizedTest
  @ValueSource(booleans = { false, true })
  public void stopwordsDeleted(final boolean updindex) throws IOException {
    execute(new Close());
    final IOFile file = new IOFile(sandbox(), "stopwords.txt");
    file.write("the");
    query(_DB_CREATE.args(NAME, " <a><b>the cat</b></a>", "a.xml", " { 'ftindex': true(), " +
        "'updindex': " + updindex + "(), 'stopwords': '" + file.path() + "' }"));
    file.delete();

    final String tokens = _FT_TOKENS.args(NAME) + " => string-join(' ')";
    query("insert node <b>the dog</b> into " + _DB_GET.args(NAME) + "/a");
    query(_DB_INFO.args(NAME) + "//ftindex/text()", updindex);
    query(_DB_OPTIMIZE.args(NAME));
    query(_DB_INFO.args(NAME) + "//ftindex/text()", true);
    query(tokens, "cat dog");
    query(_DB_OPTIMIZE.args(NAME, true));
    query(tokens, "cat dog");
    query(_DB_DROP.args(NAME));
  }

  /** Test method. */
  @Test public void createBackup() {
    final Function func = _DB_CREATE_BACKUP;
    query("count(" + _DB_BACKUPS.args(NAME) + ")", 0);
    query(func.args(NAME));
    query("count(" + _DB_BACKUPS.args(NAME) + ")", 1);

    // create and drop backup of general data
    query(func.args());
    query("count(" + _DB_BACKUPS.args("") + ")", 1);
    query("count(" + _DB_BACKUPS.args() + ")", 2);

    final int size1 = Integer.parseInt(query(_DB_BACKUPS.args(NAME) + "/@size ! data()"));
    query(_DB_DROP_BACKUP.args(NAME));
    query(func.args(NAME, " { 'compress': false() }"));
    final int size2 = Integer.parseInt(query(_DB_BACKUPS.args(NAME) + "/@size ! data()"));
    assertTrue(size1 < size2, "Compressed backup is not smaller than uncompressed one");

    query(_DB_DROP_BACKUP.args(NAME));
    query(func.args(NAME, " { 'comment': 'BLA' }"));
    query(_DB_BACKUPS.args(NAME) + "/@comment ! data()", "BLA");

    // invalid names
    for(final char ch : INVALID) error(func.args(ch), DB_NAME_X);
    // try to back up non-existing database
    error(func.args(NAME + "backup"), DB_GET1_X);

    // create backup twice during the same query
    error(func.args(NAME) + ',' + func.args(NAME), DB_CONFLICT2_X_X);
  }

  /** Test method. */
  @Test public void delete() {
    final Function func = _DB_DELETE;
    execute(new Add("test/docs", FLDR));
    query(func.args(NAME, "test"));
    query("count(" + COLLECTION.args(NAME + "/test") + ")", 0);

    // directories of deleted file resources are removed as well
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('00')", "binary/dir/binary.data"));
    query(_DB_PUT_VALUE.args(NAME, " 1", "value/dir/value.data"));
    query(func.args(NAME, "binary/dir/binary.data"));
    query(func.args(NAME, "value/dir/value.data"));
    query(_DB_DIR.args(NAME, "") + "/self::dir", "");
  }

  /** Test method. */
  @Test public void dir() {
    final Function func = _DB_DIR;
    query(_DB_ADD.args(NAME, " <a/>", "xml/doc.xml"));
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('626C61')", "binary/binary.data"));
    query(_DB_PUT_VALUE.args(NAME, " 1 to 5", "value/value.data"));

    String call = func.args(NAME, "xml");
    query(call + "/@type/data()", "xml");
    query(call + "/@content-type/data()", MediaType.APPLICATION_XML.toString());
    query(call + "/@modified-date/xs:dateTime(.)");
    query(call + "/@size/data()", 2);
    query(call + "/text()", "doc.xml");

    call = func.args(NAME, "binary/");
    query(call + "/@type/data()", "binary");
    query(call + "/@content-type/data()", MediaType.APPLICATION_OCTET_STREAM.toString());
    query(call + "/@modified-date/xs:dateTime(.) > xs:dateTime('1971-01-01T00:00:01')", true);
    query(call + "/@size/data()", 3);
    query(call + "/text()", "binary.data");

    call = func.args(NAME, "value/");
    query(call + "/@type/data()", "value");
    query(call + "/@content-type/data()", MediaType.APPLICATION_OCTET_STREAM.toString());
    query(call + "/@modified-date/xs:dateTime(.) > xs:dateTime('1971-01-01T00:00:01')", true);
    query(call + "/@size/data()", 6);
    query(call + "/text()", "value.data");

    query(func.args(NAME, "test"), "");
    error(func.args("notAvailable", ""), DB_GET2_X);
    // databases are not listed if no name is given
    error(func.args(wrap(""), ""), DB_NAME_X);

    // non-ASCII directory names
    query(_DB_ADD.args(NAME, " <a/>", "pathö/a§.xml"));
    query(func.args(NAME, "pathö") + "/string()", "a§.xml");
  }

  /** Test method. */
  @Test public void drop() {
    final Function func = _DB_DROP;
    final String dbName = NAME + "DBCreate";

    // drop existing DB
    query(_DB_CREATE.args(dbName, " <dummy/>", "doc.xml"));
    query(func.args(dbName));
    query(_DB_EXISTS.args(dbName), false);

    // drop database that has been opened by the query
    for(final boolean mainmem : new boolean[] { false, true }) {
      query(_DB_CREATE.args(dbName, " <dummy/>", "doc.xml"));
      set(MainOptions.MAINMEM, mainmem);
      query("if(" + _DB_GET.args(dbName) + ") { " + func.args(dbName) + " }");
      query(_DB_EXISTS.args(dbName), false);
      set(MainOptions.MAINMEM, false);
    }

    // invalid names
    for(final char ch : INVALID) error(func.args(ch), DB_NAME_X);
    // try to drop non-existing DB
    error(func.args(dbName), DB_GET1_X);
  }

  /** Test method. */
  @Test public void dropBackup() {
    // create and drop backup
    final Function func = _DB_DROP_BACKUP;
    query(_DB_CREATE_BACKUP.args(NAME));
    query(func.args(NAME));
    query("count(" + _DB_BACKUPS.args(NAME) + ")", 0);

    // create and drop backup file
    query(_DB_CREATE_BACKUP.args(NAME));
    query(func.args(' ' + query(_DB_BACKUPS.args(NAME))));

    // create and drop backup of general data
    query(_DB_CREATE_BACKUP.args(""));
    query(func.args(' ' + query(_DB_BACKUPS.args(""))));

    // invalid name
    for(final char ch : INVALID) error(func.args(String.valueOf(ch)), DB_NAME_X);
    // backup file does not exist
    error(func.args(NAME), DB_NOBACKUP_X);
    error(func.args(""), DB_NOBACKUP_X);
    error(func.args(), DB_NOBACKUP_X);
    // check if drop is called before create
    error(_DB_CREATE_BACKUP.args(NAME) + ',' + func.args(NAME), DB_NOBACKUP_X);

    // drop backup twice during the same query
    query(_DB_CREATE_BACKUP.args(NAME));
    error(func.args(NAME) + ',' + func.args(NAME), DB_CONFLICT2_X_X);
    query(func.args(NAME));
  }

  /** Test method. */
  @Test public void exists() {
    final Function func = _DB_EXISTS;
    query(_DB_ADD.args(NAME, " <a/>", "x/xml"));
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('626C61')", "x/binary"));
    // checks if the specified resources exist (false expected for directories)
    query(func.args(NAME), true);
    query(func.args(NAME, "x/xml"), true);
    query(func.args(NAME, "x/binary"), true);
    query(func.args(NAME, "xxx"), false);
    query(func.args(NAME, "x"), false);
    query(func.args(NAME, ""), false);

    // false expected for missing database
    execute(new DropDB(NAME));
    check(func.args(NAME), false, root(Bln.class));
  }

  /** Test method. */
  @Test public void export() {
    final Function func = _DB_EXPORT;
    // exports the database
    query(func.args(NAME, sandbox()));
    final IOFile path = new IOFile(sandbox(), XML.replaceAll(".*/", ""));
    query(_FILE_EXISTS.args(path));
    // serializes as text; ensures that the output contains no angle bracket
    query(func.args(NAME, sandbox(), " { 'method': 'text' }"));
    query("0[contains(" + _FILE_READ_TEXT.args(path) + ", '&lt;')]", "");
    // deletes the exported file
    query(_FILE_DELETE.args(path));
  }

  /** Test method. */
  @Test public void flush() {
    final Function func = _DB_FLUSH;
    query(func.args(NAME));
    error(func.args(NAME + "unknown"), DB_GET2_X);

    // flush twice during the same query: primitives are merged
    query(func.args(NAME) + ',' + func.args(NAME));
  }

  /** Test method. */
  @Test public void get() {
    final Function func = _DB_GET;
    query("count(" + func.args(NAME) + ")", 1);
    query("count(" + func.args(NAME, "") + ")", 1);
    query("count(" + func.args(NAME, "unknown") + ")", 0);

    // close database instance
    execute(new Close());
    query("count(" + func.args(NAME, "unknown") + ")", 0);
    query(func.args(NAME) + "//title/text()", "XML");

    // reference invalid path
    if(Prop.WIN) error(func.args(NAME, "*"), DB_PATH_X);

    // run function on non-existing database
    execute(new DropDB(NAME));
    error(func.args(NAME), DB_GET2_X);
  }

  /** Test method. */
  @Test public void getBinary() {
    final Function func = _DB_GET_BINARY, put = _DB_PUT_BINARY;
    error(func.args(NAME, "unknown"), WHICHRES_X);
    query(put.args(NAME, " xs:hexBinary('41')", "path"));
    query("xs:hexBinary(" + func.args(NAME, "path") + ')', "A");
    query(_DB_DELETE.args(NAME, "path"));

    query("(0 to 5) !" + put.args(NAME, " bin:encode-string(string(.))",
        " 'path' || ."), "");
    query("(0 to 5) !" + func.args(NAME, " 'path' || ."), "0\n1\n2\n3\n4\n5");
    query(func.args(NAME) + " => map:keys() => count()", 6);

    query(func.args(NAME, "path0"), 0);
    query("(0 to 5) !" + _DB_DELETE.args(NAME, " 'path' || ."));
    error(func.args(NAME, "path0"), WHICHRES_X);
  }

  /** Test method. */
  @Test public void getId() {
    final Function func = _DB_GET_ID;
    query(func.args(NAME, " ()"), "");
    query(func.args(NAME, 0) + "//title/text()", "XML");
    query(func.args(NAME, " (0, 1)") + "//title/text()", "XML");
    error(func.args(NAME, -1), DB_RANGE_X_X);
    error(func.args(NAME, Integer.MAX_VALUE), DB_RANGE_X_X);
    error(func.args(NAME, 4294967296L), DB_RANGE_X_X);
    error(func.args(NAME, Long.MAX_VALUE), DB_RANGE_X_X);

    // deleted nodes
    set(MainOptions.UPDINDEX, true);
    execute(new CreateDB(NAME, "<a><b/><c/></a>"));
    query("delete node " + _DB_GET.args(NAME) + "//b");
    error(func.args(NAME, 2), DB_RANGE_X_X);
    query(func.args(NAME, 3) + "/name()", "c");
    execute(new Close());
    execute(new Open(NAME));
    error(func.args(NAME, 2), DB_RANGE_X_X);
  }

  /** Test method. */
  @Test public void getPre() {
    final Function func = _DB_GET_PRE;
    query(func.args(NAME, " ()"), "");
    query(func.args(NAME, 0) + "//title/text()", "XML");
    query(func.args(NAME, " (0, 1)") + "//title/text()", "XML");
    error(func.args(NAME, -1), DB_RANGE_X_X);
    error(func.args(NAME, Integer.MAX_VALUE), DB_RANGE_X_X);
    error(func.args(NAME, 4294967296L), DB_RANGE_X_X);
    error(func.args(NAME, Long.MAX_VALUE), DB_RANGE_X_X);
  }

  /** Test method. */
  @Test public void getValue() {
    final Function func = _DB_GET_VALUE, put = _DB_PUT_VALUE;
    query("(0 to 5) !" + put.args(NAME, " .", " 'path' || ."), "");
    query("(0 to 5) !" + func.args(NAME, " 'path' || ."), "0\n1\n2\n3\n4\n5");
    query(func.args(NAME) + " => map:keys() => count()", 6);

    query(func.args(NAME, "path0"), 0);
    query("(0 to 5) !" + _DB_DELETE.args(NAME, " 'path' || ."));
    error(func.args(NAME, "path0"), WHICHRES_X);
  }

  /** Test method. */
  @Test public void info() {
    final Function func = _DB_INFO;
    query("count(" + func.args(NAME) + "//" +
        SIZE.replaceAll("[- ]", "").toLowerCase(Locale.ENGLISH) + ')', 1);
  }

  /** Test method. */
  @Test public void inspect() {
    final Function func = _DB_INSPECT;
    query(func.args(NAME) + "?valid", true);
    query("empty(" + func.args(NAME) + "?issues)", true);
    query(func.args(NAME) + "?nodes = count(" + _DB_GET.args(NAME) +
        " ! (descendant-or-self::node(), descendant::*/@*))", true);

    execute(new CreateDB(NAME, "<a b='c'>d<!--e--><?f g?></a>"));
    query(func.args(NAME) + " instance of db:inspection-result-record", true);
    query(func.args(NAME) + "?nodes", 6);
    error(func.args(NAME + "unknown"), DB_GET2_X);
  }

  /** Test method. */
  @Test public void list() {
    // add documents
    final Function func = _DB_LIST;
    execute(new Add("test/docs", FLDR));
    contains(func.args(NAME), "test/docs");
    contains(func.args(NAME, "test/"), "test/docs");
    contains(func.args(NAME, "test/docs/input.xml"), "input.xml");

    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('62')", "bin/b"));
    query(func.args(NAME, "bin/"), "bin/b");
    query(func.args(NAME, "bin/b"), "bin/b");

    query(_DB_PUT_VALUE.args(NAME, " 1 to 5", "value/value.data"));
    query(func.args(NAME, "value/"), "value/value.data");

    // create two other database and compare substring
    execute(new CreateDB(NAME + 1));
    execute(new CreateDB(NAME + 2));
    contains(func.args(), NAME + 1 + '\n' + NAME + 2);
    execute(new DropDB(NAME + 1));
    execute(new DropDB(NAME + 2));
  }

  /** Test method. */
  @Test public void listDetails() {
    final Function func = _DB_LIST_DETAILS;
    query(func.args() + "/@resources/string()", 1);

    query(_DB_ADD.args(NAME, " <a/>", "xml/xml.xml"));
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('626C61')", "binary/binary.data"));
    query(_DB_PUT_VALUE.args(NAME, " 1 to 5", "value/value.data"));

    String call = func.args(NAME, "xml/");
    query(call + "/@type/data()", "xml");
    query(call + "/@content-type/data()", MediaType.APPLICATION_XML.toString());
    query(call + "/@modified-date/xs:dateTime(.)");
    query(call + "/@size/data()", 2);
    query(call + "/text()", "xml/xml.xml");

    call = func.args(NAME, "binary/");
    query(call + "/@type/data()", "binary");
    query(call + "/@content-type/data()", MediaType.APPLICATION_OCTET_STREAM.toString());
    query(call + "/@modified-date/xs:dateTime(.) > xs:dateTime('1971-01-01T00:00:01')", true);
    query(call + "/@size/data()", 3);
    query(call + "/text()", "binary/binary.data");

    call = func.args(NAME, "value/");
    query(call + "/@type/data()", "value");
    query(call + "/@content-type/data()", MediaType.APPLICATION_OCTET_STREAM.toString());
    query(call + "/@modified-date/xs:dateTime(.) > xs:dateTime('1971-01-01T00:00:01')", true);
    query(call + "/@size/data()", 6);
    query(call + "/text()", "value/value.data");

    query(func.args(NAME, "test"), "");
    error(func.args("notAvailable"), DB_GET2_X);
  }

  /** Test method. */
  @Test public void name() {
    final Function func = _DB_NAME;
    query(func.args(_DB_GET.args(NAME)), NAME);
    query(func.args(_DB_GET.args(NAME) + "/*"), NAME);
    error(func.args(" <x/>"), DB_NODE_X);
    error(func.args(" <x/> update {}"), DB_NODE_X);
  }

  /** Test method. */
  @Test public void nodeId() {
    final Function func = _DB_NODE_ID;
    query(func.args(" /html"), 1);
    query(func.args(" / | /html"), "0\n1");
    error(func.args(" <x/> update {}"), DB_NODE_X);

    // IDs of shifted nodes, with and without ID-PRE mapping
    for(final boolean updindex : new boolean[] { false, true }) {
      set(MainOptions.UPDINDEX, updindex);
      execute(new CreateDB(NAME, "<a><b/><c/></a>"));
      query("delete node /a/b");
      query(func.args(" /a/c"), 3);
      query(func.args(" " + _DB_GET.args(NAME) + "/a/c"), 3);
      query(_DB_GET_ID.args(NAME, " " + func.args(" /a/c")) + "/name()", "c");
    }
  }

  /** Test method. */
  @Test public void nodePre() {
    final Function func = _DB_NODE_PRE;
    query(func.args(" /html"), 1);
    query(func.args(" / | /html"), "0\n1");
    error(func.args(" <x/> update {}"), DB_NODE_X);

    // main-memory database
    set(MainOptions.MAINMEM, true);
    execute(new CreateDB(NAME, XML));
    query(func.args(" /html"), 1);
    query(func.args(_DB_GET.args(NAME) + "/html"), 1);
    query(_DB_NODE_ID.args(" /html"), 1);
    query(_DB_NAME.args(" /html"), NAME);
    query(_DB_PATH.args(" /html"), XML.replaceAll(".*/", ""));
    error(func.args(" <x/> update {}"), DB_NODE_X);
  }

  /** Test method. */
  @Test public void optimize() {
    final Function func = _DB_OPTIMIZE;

    // simple optimize call
    query(func.args(NAME));
    query(func.args(NAME));
    // opened database cannot be fully optimized
    error(func.args(NAME, true, " { 'maxlen': 1 }"), UPDBERROR_X);
    query(_DB_PROPERTY.args(NAME, "maxlen"), 96);
    execute(new Close());
    query(func.args(NAME, true));

    // optimize twice during the same query: the 'all' flags are merged
    query(func.args(NAME) + ',' + func.args(NAME, true));

    // commands
    final CmdIndex[] cis = { CmdIndex.TEXT, CmdIndex.ATTRIBUTE, CmdIndex.TOKEN, CmdIndex.FULLTEXT };
    // options
    final String[] indexes = lc(MainOptions.TEXTINDEX, MainOptions.ATTRINDEX,
        MainOptions.TOKENINDEX, MainOptions.FTINDEX);
    final String[] includes = lc(MainOptions.TEXTINCLUDE, MainOptions.ATTRINCLUDE,
        MainOptions.TOKENINCLUDE, MainOptions.FTINCLUDE);
    final String[] boolOptions = new StringList(indexes).add(lc(MainOptions.STEMMING,
        MainOptions.CASESENS, MainOptions.DIACRITICS)).finish();
    final String[] stringOptions = lc(MainOptions.LANGUAGE, MainOptions.STOPWORDS);
    final String[] numberOptions = lc(MainOptions.MAXCATS, MainOptions.MAXLEN);

    // check single options
    for(final String option : numberOptions)
      query(func.args(NAME, false, " { '" + option + "': 1 }"));
    for(final String option : boolOptions) {
      for(final boolean bool : new boolean[] { true, false })
        query(func.args(NAME, false, " { '" + option + "': " + bool + "() }"));
    }
    for(final String option : stringOptions)
      query(func.args(NAME, false, " { '" + option + "': '' }"));
    // ensure that option in context was not changed
    assertEquals(true, context.options.get(MainOptions.TEXTINDEX));

    // check invalid options
    error(func.args(NAME, false, " { 'xyz': 'abc' }"),
        BASEX_OPTIONS_X);
    error(func.args(NAME, false, " { '" + lc(MainOptions.UPDINDEX) + "': 1 }"),
        BASEX_OPTIONS_X);
    error(func.args(NAME, false, " { '" + lc(MainOptions.MAXLEN) + "': 'a' }"),
        BASEX_OPTIONS_X);
    error(func.args(NAME, false, " { '" + lc(MainOptions.TEXTINDEX) + "': 'nope' }"),
        BASEX_OPTIONS_X);

    // check if optimize call adopts original options
    query(func.args(NAME));
    for(final String ind : indexes) query(_DB_INFO.args(NAME) + "//" + ind + "/text()", false);
    for(final String inc : includes) query(_DB_INFO.args(NAME) + "//" + inc + "/text()", "");

    // check if options in context are adopted
    execute(new Open(NAME));
    for(final String inc : includes) execute(new Set(inc, "a"));
    for(final CmdIndex ci : cis) execute(new CreateIndex(ci));
    execute(new Close());
    query(func.args(NAME));
    for(final String ind : indexes) query(_DB_INFO.args(NAME) + "//" + ind + "/text()", true);
    for(final String inc : includes) query(_DB_INFO.args(NAME) + "//" + inc + "/text()", "a");

    // check if options in context are adopted, even if database is closed (reset options)
    execute(new Open(NAME));
    for(final String inc : includes) execute(new Set(inc, ""));
    for(final CmdIndex cmd : cis) execute(new DropIndex(cmd));
    for(final String ind : indexes) query(_DB_INFO.args(NAME) + "//" + ind + "/text()", false);
    for(final String inc : includes) query(_DB_INFO.args(NAME) + "//" + inc + "/text()", "");
    execute(new Close());
    query(func.args(NAME));
    for(final String ind : indexes) query(_DB_INFO.args(NAME) + "//" + ind + "/text()", false);
    for(final String inc : includes) query(_DB_INFO.args(NAME) + "//" + inc + "/text()", "");

    // check if options specified in map are adopted
    final StringBuilder options = new StringBuilder();
    for(final String option : indexes) options.append('\'').append(option).append("': true(),");
    for(final String option : includes) options.append('\'').append(option).append("': 'a',");
    options.append('\'').append(lc(MainOptions.UPDINDEX)).append("': true()");
    query(func.args(NAME, true, " { " + options + " }"));

    for(final String ind : indexes) query(_DB_INFO.args(NAME) + "//" + ind + "/text()", true);
    for(final String inc : includes) query(_DB_INFO.args(NAME) + "//" + inc + "/text()", "a");
    query(_DB_INFO.args(NAME) + "//" + lc(MainOptions.UPDINDEX) + "/text()", true);
  }

  /** Test method. */
  @Test public void optimizeFullText() {
    final Function func = _DB_OPTIMIZE;
    execute(new Close());
    query(_DB_CREATE.args(NAME, " <x>Häuser Hause</x>", "x.xml", " { 'ftindex': true(), "
        + "'stemming': true(), 'casesens': true(), 'diacritics': true(), 'language': 'de' }"));
    final String info = _DB_INFO.args(NAME) + "//indexes/";

    // original full-text options are preserved
    for(final boolean all : new boolean[] { false, true }) {
      query(func.args(NAME, all));
      query(info + "(stemming, casesens, diacritics) ! string()", "true\ntrue\ntrue");
      query(info + "language/string()", "German");
    }
    // options specified in the map are adopted
    query(func.args(NAME, false, " { 'casesens': false(), 'language': 'en' }"));
    query(info + "(stemming, casesens, diacritics) ! string()", "true\nfalse\ntrue");
    query(info + "language/string()", "English");
  }

  /** Test method. */
  @Test public void option() {
    final Function func = _DB_OPTION;
    query(func.args("addraw"), false);
    query(func.args("ADDRAW"), false);
    query(func.args("runs"), 1);
    query(func.args("bindings"), "");
    query(func.args("serializer") + "?indent", "no");

    // values without string representation
    query(func.args("csvparser") + "?header", false);
    query(func.args("csvparser") + "?select-columns", "");
    query(func.args("jsonparser") + "?null", "");
    query("declare option db:csvparser 'select-columns=2'; "
        + func.args("csvparser") + "?select-columns", 2);

    // pragmas: no pre-evaluation outside the pragma scope
    query("let $key := string(<_>intparse</_>) return (# db:intparse true #) { "
        + func.args(" $key") + " }", true);

    error(func.args("XYZ"), DB_OPTION_X);
  }

  /** Test method. */
  @Test public void optionMap() {
    final Function func = _DB_OPTION_MAP;
    query(func.args() + "?addraw", false);
    query(func.args() + "?ADDRAW", "");
    query(func.args() + "?runs", 1);
    query(func.args() + "?bindings", "");
    query(func.args() + "?serializer?indent", "no");
    query(func.args() + "?xyz", "");

    // pragmas: no pre-evaluation outside the pragma scope
    query("let $f := fn() { " + func.args() + " } "
        + "return (# db:intparse true #) { $f()?intparse }", true);
  }

  /** Test method. */
  @Test public void path() {
    final Function func = _DB_PATH;
    query(func.args(_DB_GET.args(NAME)), XML.replaceAll(".*/", ""));
    query(func.args(_DB_GET.args(NAME) + "/*"), XML.replaceAll(".*/", ""));
    error(func.args(" <x/>"), DB_NODE_X);
    error(func.args(" <x/> update {}"), DB_NODE_X);
  }

  /** Test method. */
  @Test public void property() {
    final Function func = _DB_PROPERTY;
    query(func.args(NAME, "name"), NAME);
    query(func.args(NAME, "NAME"), NAME);
    error(func.args(NAME, "xyz"), DB_PROPERTY_X);
  }

  /** Test method. */
  @Test public void propertyMap() {
    final Function func = _DB_PROPERTY_MAP;
    query(func.args(NAME) + "?name", NAME);
    query(func.args(NAME) + "?NAME", "");
    query(func.args(NAME) + "?xyz", "");
  }

  /** Test method. */
  @Test public void putHtml() {
    final String opts = " { 'parser': 'html' }";
    query(_DB_PUT.args(NAME, HTML, "html/put.htm", opts));
    query(_DB_ADD.args(NAME, HTML, "html/add.htm", opts));
    query(_DB_PUT.args(NAME, " '<html/>'", "html/string.htm", opts));
    query("sort(" + _DB_LIST.args(NAME, "html") + ')',
        "html/add.htm\nhtml/put.htm\nhtml/string.htm");
  }

  /** Test method. */
  @Test public void put() {
    final Function func = _DB_PUT;

    execute(new Add("test", XML));

    query(func.args(NAME, " <R1/>", XML));
    query("count(" + COLLECTION.args(NAME + '/' + XML) + "/R1)", 1);
    query("count(" + COLLECTION.args(NAME + '/' + XML) + "/R2)", 0);

    query(func.args(NAME, " document { <R2/> }", XML));
    query("count(" + COLLECTION.args(NAME + '/' + XML) + "/R1)", 0);
    query("count(" + COLLECTION.args(NAME + '/' + XML) + "/R2)", 1);

    query(func.args(NAME, XML, XML));
    query("count(" + COLLECTION.args(NAME + '/' + XML) + "/R1)", 0);
    query("count(" + COLLECTION.args(NAME + '/' + XML) + "/R2)", 0);
    query("count(" + COLLECTION.args(NAME + '/' + XML) + "/html)", 1);

    // GH-1302: replace same target more than once
    error("(1 to 2) ! " + func.args(NAME, XML, "3.xml"), UPMULTDOC_X_X);
    error("(1 to 2) ! " + func.args(NAME, XML, "X.xml"), UPMULTDOC_X_X);
    error(_DB_ADD.args(NAME, XML, "X.xml") + ',' + func.args(NAME, XML, "X.xml"), UPMULTDOC_X_X);
    error(func.args(NAME, XML, "X.xml") + ',' + _DB_ADD.args(NAME, XML, "X.xml"), UPMULTDOC_X_X);

    // GH-1302: check replacements of existing and new paths
    query(func.args(NAME, XML, "3.xml") + ',' + func.args(NAME, XML, "4.xml"));
    query(func.args(NAME, " <a/>", "3.xml") + ',' + func.args(NAME, " <a/>", "5.xml"));

    // GH-1302: check replacements of new paths
    query(func.args(NAME, XML, "6.xml") + ',' + func.args(NAME, XML, "7.xml"));
    query(func.args(NAME, " <a/>", "8.xml") + ',' + func.args(NAME, " <a/>", "9.xml"));

    // GH-2459
    query(func.args(NAME, "<x/>", "10.xml"));
    query(_DB_GET.args(NAME, "10.xml"), "<x/>");
    query(func.args(NAME, "<y/>", "10.xml"));
    query(_DB_GET.args(NAME, "10.xml"), "<y/>");
    query(func.args(NAME, "<z/>", "10.xml", " { 'replace': false() }"));
    query(_DB_GET.args(NAME, "10.xml"), "<y/>");
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('787878')", "10.xml"));
    query(func.args(NAME, "<z/>", "10.xml", " { 'replace': false() }"));
    query(_DB_GET.args(NAME, "10.xml"), "");
    query(func.args(NAME, "<x/>", "11.xml", " { 'replace': false() }"));
    query(_DB_GET.args(NAME, "11.xml"), "<x/>");
    query(func.args(NAME, "<y/>", "11.xml", " { 'replace': true() }"));
    query(_DB_GET.args(NAME, "11.xml"), "<y/>");

    error(func.args(NAME, " xs:hexBinary('41')", ""), DB_PATH_X);
    error(func.args(NAME, " xs:hexBinary('41')", "a/"), DB_PATH_X);
  }

  /** Replacing a document must not inflate the reported document count (meta.ndocs). */
  @Test public void putReplaceCount() {
    final Function func = _DB_PUT;
    // database initially holds one document; add a second one with a known path
    query(func.args(NAME, " <a/>", "doc.xml"));
    query("count(" + _DB_GET.args(NAME) + ")", 2);
    query("xs:integer(" + _DB_INFO.args(NAME) + "//documents)", 2);

    // repeated replacement of the same document must keep the count stable
    for(int i = 0; i < 3; i++) {
      query(func.args(NAME, " <a><b/></a>", "doc.xml"));
      query("count(" + _DB_GET.args(NAME) + ")", 2);
      query("xs:integer(" + _DB_INFO.args(NAME) + "//documents)", 2);
    }
  }

  /** Test method. */
  @Test public void putBinary() {
    final Function func = _DB_PUT_BINARY;
    // binary item: stored verbatim
    query(func.args(NAME, " xs:hexBinary('41')", "binary1"));
    query(_DB_GET_BINARY.args(NAME, "binary1"), "A");
    query(func.args(NAME, " xs:hexBinary('62')", "binary2"));
    query(_DB_GET_BINARY.args(NAME, "binary2"), "b");
    // JNode input is unwrapped
    query(func.args(NAME, " " + JTREE.args(" { 'b': xs:hexBinary('43') }") + "/b", "binary3"));
    query(_DB_GET_BINARY.args(NAME, "binary3"), "C");

    // string input: interpreted as URI of an existing file
    error(func.args(NAME, "no-such-file.bin", "errPath"), WHICHRES_X);
    // non-string/non-binary atomic inputs rejected
    error(func.args(NAME, 123, "errType"), INVTYPE_X);

    // store the same path twice during the same query
    error(func.args(NAME, " xs:hexBinary('41')", "b") + ',' +
        func.args(NAME, " xs:hexBinary('42')", "b"), DB_CONFLICT5_X);

    // GH-2462: replace existing XML resource (hex of '<xml/>')
    query(_DB_PUT.args(NAME, "<xml/>", "mixed"));
    query(func.args(NAME, " xs:hexBinary('3C786D6C2F3E')", "mixed"));
    query(_DB_GET_BINARY.args(NAME, "mixed"), "<xml/>");
    query(_DB_GET.args(NAME, "mixed"), "");

    // GH-2459: replace option (hex of '<blu/>' and '<bla/>')
    query(func.args(NAME, " xs:hexBinary('3C626C752F3E')", "mixed",
        " { 'replace': true() }"));
    query(_DB_GET_BINARY.args(NAME, "mixed"), "<blu/>");
    query(func.args(NAME, " xs:hexBinary('3C626C612F3E')", "mixed",
        " { 'replace': false() }"));
    query(_DB_GET_BINARY.args(NAME, "mixed"), "<blu/>");
    query(_DB_GET.args(NAME, "mixed"), "");

    // two puts to the same effective path within one query
    error(func.args(NAME, " xs:hexBinary('01')", "x") + ", " +
        func.args(NAME, " xs:hexBinary('02')", "x"), DB_CONFLICT5_X);
  }

  /** Test method. */
  @Test public void putValue() {
    final Function func = _DB_PUT_VALUE;
    query(func.args(NAME, "a", "value1"));
    query(func.args(NAME, " 1 to 2", "value2"));
    query(_DB_GET_VALUE.args(NAME, "value1"), "a");
    query(_DB_GET_VALUE.args(NAME, "value2"), "1\n2");
    query(func.args(NAME, 1, "value2"));
    query(_DB_GET_VALUE.args(NAME, "value2"), 1);

    query(func.args(NAME, " string(attribute a { 'x' })", "value3"));
    query(_DB_GET_VALUE.args(NAME, "value3"), "x");

    // GH-2462: replace existing resource
    query(_DB_PUT.args(NAME, "<xml/>", "mixed"));
    query(func.args(NAME, "<xml/>", "mixed"));
    query(_DB_GET_VALUE.args(NAME, "mixed"), "<xml/>");
    query(_DB_GET.args(NAME, "mixed"), "");

    // GH-2459
    query(func.args(NAME, "<blu/>", "mixed", " { 'replace': true() }"));
    query(_DB_GET_VALUE.args(NAME, "mixed"), "<blu/>");
    query(func.args(NAME, "<bla/>", "mixed", " { 'replace': false() }"));
    query(_DB_GET_VALUE.args(NAME, "mixed"), "<blu/>");
    query(_DB_GET.args(NAME, "mixed"), "");

    error(func.args(NAME, "x", "value/x") + ", " + func.args(NAME, "x", "value//x"),
        DB_CONFLICT5_X);
    error(_DB_PUT_VALUE.args(NAME, "VALUE", ".."), DB_PATH_X);
    error(func.args(NAME, " fold-left(1 to 100_000, [], fn($a, $_) { [ $a ] })", "deep"),
        BASEX_NESTED);
  }

  /** Put operations only replace resources at the exact path. */
  @Test public void putExactPath() {
    final String list = "string-join(" + _DB_LIST_DETAILS.args(NAME, "a") +
        " ! `{ @type }:{ . }`, ' ')";
    query(_DB_ADD.args(NAME, " <b/>", "a/b.xml"));
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('41')", "a"));
    query(list, "xml:a/b.xml binary:a");
    query(_DB_PUT.args(NAME, " <a/>", "a"));
    query(list, "xml:a/b.xml xml:a");
    query(_DB_PUT_VALUE.args(NAME, 1, "a"));
    query(list, "xml:a/b.xml value:a");
    query(_DB_PUT.args(NAME, " <a/>", "a", " { 'replace': false() }"));
    query(list, "xml:a/b.xml value:a");
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('41')", "a"));
    query(list, "xml:a/b.xml binary:a");
    query(_DB_PUT_VALUE.args(NAME, 1, "a"));
    query(list, "xml:a/b.xml value:a");
    query(_DB_PUT.args(NAME, " xs:hexBinary('41')", "a"));
    query(list, "xml:a/b.xml binary:a");

    // duplicate documents are merged
    query(_DB_ADD.args(NAME, " <x/>", "x") + ',' + _DB_ADD.args(NAME, " <y/>", "x"));
    query(_DB_PUT.args(NAME, " <z/>", "x"));
    query(_DB_GET.args(NAME, "x"), "<z/>");

    // file resources cannot replace directories
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('41')", "dir/bin"));
    error(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('41')", "dir"), DB_PATH_DIR_X);
    error(_DB_PUT.args(NAME, " xs:hexBinary('41')", "dir"), DB_PATH_DIR_X);
    query(_DB_PUT.args(NAME, " <dir/>", "dir"));
    query(_DB_LIST.args(NAME, "dir"), "dir\ndir/bin");
    query(_DB_PUT_VALUE.args(NAME, 1, "val/x"));
    error(_DB_PUT_VALUE.args(NAME, 1, "val"), DB_PATH_DIR_X);
    error(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('41')", "y/z") + ',' +
        _DB_PUT_BINARY.args(NAME, " xs:hexBinary('41')", "y"), DB_PATH_DIR_X);
  }

  /**
   * Directory inputs replace all documents at and below the path.
   * @throws IOException I/O exception
   */
  @Test public void putDirectory() throws IOException {
    final IOFile dir = new IOFile(sandbox(), "input");
    new IOFile(dir, "a.xml").write("<a/>");
    new IOFile(dir, "sub/b.xml").write("<b/>");
    // file systems do not guarantee the order in which directory entries are returned
    final String list = "string-join(sort(" + _DB_LIST.args(NAME, "t") + "), ' ')";
    query(_DB_ADD.args(NAME, " <old/>", "t/old.xml"));
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('41')", "t"));
    query(_DB_PUT.args(NAME, dir.path(), "t"));
    query(list, "t t/a.xml t/sub/b.xml");
    query(_DB_PUT.args(NAME, dir.path(), "t"));
    query(list, "t t/a.xml t/sub/b.xml");
  }

  /** Test method. */
  @Test public void rename() {
    final Function func = _DB_RENAME;

    execute(new Add("test/docs", FLDR));
    query("count(" + COLLECTION.args(NAME + "/test") + ")", XMLFILES);

    // rename document
    query(func.args(NAME, "test", "newtest"));
    query("count(" + COLLECTION.args(NAME + "/test") + ")", 0);
    query("count(" + COLLECTION.args(NAME + "/newtest") + ")", XMLFILES);

    // rename the same documents twice during the same query
    error(func.args(NAME, "newtest", "a") + ',' + func.args(NAME, "newtest", "b"), UPMULTREPV_X);

    // rename the same binary resource twice during the same query
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('41')", "bin/x"));
    error(func.args(NAME, "bin/x", "bin/a") + ',' + func.args(NAME, "bin/x", "bin/b"),
        UPPATHREN_X);

    // invalid target
    error(func.args(NAME, "input.xml", " ''"), DB_PATH_X);
    error(func.args(NAME, "input.xml", " '/'"), DB_PATH_X);
    error(func.args(NAME, "input.xml", " '.'"), DB_PATH_X);

    // rename paths
    query(func.args(NAME, "", "x"));
    query("count(" + COLLECTION.args(NAME + "/x/newtest") + ")", XMLFILES);

    // rename binary file
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('')", "file1"));
    query(func.args(NAME, "file1", "file2"));
    query(_DB_GET_BINARY.args(NAME, "file2"));
    error(_DB_GET_BINARY.args(NAME, "file1"), WHICHRES_X);

    query(func.args(NAME, "file2", "dir1/file3"));
    query(_DB_GET_BINARY.args(NAME, "dir1/file3"));
    query(func.args(NAME, "dir1", "dir2"));

    query(_DB_GET_BINARY.args(NAME, "dir2/file3"));
    error(_DB_GET_BINARY.args(NAME, "dir1"), WHICHRES_X);

    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('')", "file4"));
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('')", "dir3/file5"));

    error(func.args(NAME, "dir2", "file4"), DB_PATH_X);
    error(func.args(NAME, "file4", "dir2"), DB_PATH_X);

    // move files in directories
    query(func.args(NAME, "dir2", "dir3"));
    query(_DB_GET_BINARY.args(NAME, "dir3/file3"));
    query(_DB_GET_BINARY.args(NAME, "dir3/file5"));

    query(_DB_PUT_VALUE.args(NAME, 1, "v/value1"));
    query(func.args(NAME, "v", "w"));
    query(_DB_GET_VALUE.args(NAME, "w/value1"), 1);
    query(_DB_PUT_VALUE.args(NAME, 1, "v/value2"));
    query(func.args(NAME, "v", "w"));
    query(_DB_GET_VALUE.args(NAME, "w/value1"), 1);
    query(_DB_GET_VALUE.args(NAME, "w/value2"), 1);
    query(func.args(NAME, "w", "v"));
    query(_DB_GET_VALUE.args(NAME, "v/value1"), 1);
    query(_DB_GET_VALUE.args(NAME, "v/value2"), 1);

    // emptied directories are removed as well
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('')", "e1/e2/file6"));
    query(func.args(NAME, "e1/e2/file6", "file6"));
    query(_DB_DIR.args(NAME, "") + "/self::dir[. = 'e1']", "");
  }

  /** Test method. */
  @Test public void restore() {
    final Function func = _DB_RESTORE;
    execute(new Close());

    // backup and restore
    query(_DB_CREATE_BACKUP.args(NAME));
    query(func.args(NAME));
    query(func.args(NAME));

    // backup and restore general data
    query(_DB_CREATE_BACKUP.args(""));
    query(func.args(""));
    query(func.args());

    // drop backups
    query(_DB_DROP_BACKUP.args(NAME));
    error(func.args(NAME), DB_NOBACKUP_X);

    // invalid names
    for(final char ch : INVALID) error(func.args(ch), DB_NAME_X);
  }

  /** Test method. */
  @Test public void system() {
    final Function func = _DB_SYSTEM;
    contains(func.args(), Prop.VERSION);
  }

  /** Test method. */
  @Test public void text() {
    // run function without and with index
    final Function func = _DB_TEXT;
    execute(new DropIndex(CmdIndex.TEXT));
    error(func.args(NAME, "XML"), DB_NOINDEX_X_X);

    execute(new CreateIndex(CmdIndex.TEXT));
    query(func.args(NAME, "XML"), "XML");
    query(func.args(NAME, "XXX"), "");
  }

  /** Test method. */
  @Test public void textRange() {
    // run function without and with index
    final Function func = _DB_TEXT_RANGE;
    execute(new DropIndex(CmdIndex.TEXT));
    error(func.args(NAME, "Exercise", "Fun"), DB_NOINDEX_X_X);

    execute(new CreateIndex(CmdIndex.TEXT));
    query(func.args(NAME, "Exercise", "Fun"), "Exercise 1\nExercise 2");
    query(func.args(NAME, "XXX", "XXX"), "");
  }

  /** Test method. */
  @Test public void token() {
    // run function without and with index
    final Function func = _DB_TOKEN;
    execute(new DropIndex(CmdIndex.TOKEN));
    error("data(" + func.args(NAME, "0") + ")", DB_NOINDEX_X_X);

    execute(new CreateIndex(CmdIndex.TOKEN));
    query("data(" + func.args(NAME, "0") + ")", 0);
    query("data(" + func.args(NAME, "0", "id") + ")", 0);
    query("data(" + func.args(NAME, "0", "XXX") + ")", "");
    query("data(" + func.args(NAME, "XXX") + ")", "");
  }

  /** Test method. */
  @Test public void type() {
    final Function func = _DB_TYPE;
    query(_DB_ADD.args(NAME, " <a/>", "xml.xml"));
    query(_DB_PUT_BINARY.args(NAME, " xs:hexBinary('626C61')", "bla.bin"));
    query(func.args(NAME, "xml.xml"), "xml");
    query(func.args(NAME, "bla.bin"), "binary");
  }

  /**
   * Returns a lower-case representation of the specified option.
   * @param option option
   * @return string
   */
  private static String lc(final Option<?> option) {
    return option.name().toLowerCase(Locale.ENGLISH);
  }

  /**
   * Returns lower-case representations of the specified options.
   * @param options options
   * @return string
   */
  private static String[] lc(final Option<?>... options) {
    final StringList sl = new StringList();
    for(final Option<?> option : options) sl.add(lc(option));
    return sl.finish();
  }
}
