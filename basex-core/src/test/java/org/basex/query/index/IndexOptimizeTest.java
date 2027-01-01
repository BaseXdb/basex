package org.basex.query.index;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.index.*;
import org.basex.query.expr.ft.*;
import org.basex.query.expr.index.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;

/**
 * This class tests if queries are rewritten for index access.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class IndexOptimizeTest extends SandboxTest {
  /** Creates a test database. */
  @BeforeAll public static void start() {
    execute(new DropDB(NAME));
    set(MainOptions.FTINDEX, true);
    set(MainOptions.TOKENINDEX, true);
    set(MainOptions.QUERYINFO, true);
  }

  /** Checks the open command. */
  @Test public void openDocTest() {
    createDoc();
    execute(new Open(NAME));
    indexCheck("//*[text() = '1']");
    indexCheck("data(//*[@* = 'y'])", 1);
    indexCheck("data(//@*[. = 'y'])", "y");
    indexCheck("//*[text() contains text '1']");
    indexCheck("//a[. = '1']");
    indexCheck("//xml[a = '1']");
    indexCheck(".[.//text() contains text '1']");
    indexCheck("for $s in ('x', '') return //*[text() = $s]", "");
  }

  /** Checks the open command. */
  @Test public void openCollTest() {
    createColl();
    execute(new Open(NAME));
    indexCheck("//*[text() = '1']");
    indexCheck("//*[text() contains text '1']");
    indexCheck("//a[. = '1']");
    indexCheck("//xml[a = '1']");
    indexCheck(".[.//text() contains text '1']");
    indexCheck("for $s in ('x', '') return //*[text() = $s]", "");
  }

  /** Checks the XQuery doc() function. */
  @Test public void docTest() {
    createDoc();
    final String func = DOC.args(NAME);
    indexCheck(func + "//*[text() = '1']");
    indexCheck(func + "//*[text() contains text '2']");
    indexCheck(func + "//a[. = '1']");
    indexCheck(func + "//xml[a = '1']");
    indexCheck(func + "/.[.//text() contains text '1']");
    indexCheck(func + "[.//text() contains text '1']");
    indexCheck("for $s in ('x', '') return " + func + "//*[text() = $s]", "");
  }

  /** Checks the XQuery collection() function. */
  @Test public void collTest() {
    createColl();
    final String func = COLLECTION.args(NAME);
    indexCheck(func + "//*[text() = '1']");
    indexCheck(func + "//*[text() contains text '2']");
    indexCheck(func + "//a[. = '1']");
    indexCheck(func + "//xml[a = '1']");
    indexCheck(func + "/.[.//text() contains text '1']");
    indexCheck(func + "[.//text() contains text '1']");
    indexCheck("for $s in ('x', '', string-join((1 to 513) ! 'a'))"
        + "return " + func + "//*[text() = $s]", "");
  }

  /** Checks the XQuery db:get() function. */
  @Test public void dbGetTest() {
    createColl();
    final String func = _DB_GET.args(NAME);
    indexCheck(func + "//*[text() = '1']");
    indexCheck(func + "//*[text() contains text '2']");
    indexCheck(func + "//a[. = '1']");
    indexCheck(func + "//xml[a = '1']");
    indexCheck("for $s in ('x', '', string-join((1 to 513) ! 'a'))"
        + "return " + func + "//*[text() = $s]", "");
  }

  /** Checks the XQuery db:get() function, using a specific path. */
  @Test public void dbGetExtTest() {
    createColl();
    final String func = _DB_GET.args(NAME, "two");
    indexCheck(func + "//*[text() = '1']", "");
    indexCheck(func + "//*[text() contains text '2']", "");
    indexCheck(func + "//a[. = '1']", "");
    indexCheck(func + "//xml[a = '1']", "");
    indexCheck(func + "//*[text() = '4']", "<a>4</a>");
    indexCheck("for $s in ('x', '', string-join((1 to 513) ! 'a'))"
        + "return " + func + "//*[text() = $s]", "");
  }

  /** Checks token requests. */
  @Test public void tokenTest() {
    createDoc();
    execute(new Open(NAME));
    indexCheck("data(//*[tokenize(@idref) = 'id1'])", 1);
    indexCheck("data(//*[tokenize(@idref, '\\s+') = 'id1'])", 1);
    indexCheck("data(//@*[tokenize(.) = 'id1'])", "id1 id2");
    indexCheck("for $s in ('id2', 'id3') return data(//*[tokenize(@idref) = $s])", 1);
    indexCheck("for $s in ('id2', 'id3') return data(//@*[tokenize(.) = $s])", "id1 id2");

    indexCheck("data(//*[contains-token(@idref, 'id1')])", 1);
    indexCheck("data(//*[contains-token(@idref, '   id1  ')])", 1);
    indexCheck("data(//@*[contains-token(., 'id1')])", "id1 id2");
    indexCheck("for $s in ('id2', 'id3') return data(//*[contains-token(@idref, $s)])", 1);
    indexCheck("for $s in ('id2', 'id3') return data(//@*[contains-token(., $s)])", "id1 id2");
    indexCheck("for $s in ('   id1  ') return data(//*[contains-token(@idref, $s)])", 1);
    // no index access for tokens of wrong type
    error("//*[contains-token(@idref, 1)]", INVTYPE_X);
    error("//*[contains-token(@idref, 'x'[random:integer(1) = 1])]", INVTYPE_X);
    // no index access for non-codepoint default collations
    check("declare default collation " +
        "'http://www.w3.org/2005/xpath-functions/collation/html-ascii-case-insensitive'; " +
        "data(//*[contains-token(@idref, 'ID1')])", 1, empty(ValueAccess.class));
    // no index access for literal patterns
    check("//*[tokenize(@idref, '\\s+', 'q') = 'id1']", "", empty(ValueAccess.class));
    // no index access for explicit whitespace patterns and empty or dynamic search strings
    check("<_ a=' x'/>[tokenize(@a, '\\s+') = '']", "<_ a=\" x\"/>");
    check("//*[tokenize(@idref, '\\s+') = '']", "", empty(ValueAccess.class));
    check("for $s in ('id1', '') return data(//*[tokenize(@idref, '\\s+') = $s])",
        1, empty(ValueAccess.class));
  }

  /** Checks full-text requests. */
  @Test public void ftTest() {
    createDoc();
    execute(new Open(NAME));
    indexCheck("data(//*[text() contains text '1'])", 1);
    indexCheck("data(//*[text() contains text '1 2' any word])", "1\n2 3");
    indexCheck("//*[text() contains text { '2', '4' } all]", "");
    indexCheck("//*[text() contains text { '2', '3' } all words]", "<a>2 3</a>");
    indexCheck("//*[text() contains text { '2', '4' } all words]", "");
  }

  /** Checks if a full-text index with language option is used. */
  @Test public void ftTestLang() {
    set(MainOptions.LANGUAGE, "de");
    createDoc();
    execute(new Open(NAME));
    indexCheck("//text()[. contains text '1']");
    indexCheck("//text()[. contains text '1' using language 'de']");
    indexCheck("//text()[. contains text '1' using language 'German']");
  }

  /** Checks if a case-sensitive full-text index is skipped for conflicting case options. */
  @Test public void ftTestCase() {
    set(MainOptions.CASESENS, true);
    try {
      execute(new CreateDB(NAME, "<x><t>HELLO</t></x>"));
      indexCheck("//t[text() contains text 'HELLO']", "<t>HELLO</t>");
      indexCheck("//t[text() contains text 'HELLO' using case sensitive]", "<t>HELLO</t>");
      check("//t[text() contains text 'HELLO' using lowercase]", "",
          empty(FTIndexAccess.class));
      check("//t[text() contains text 'hello' using uppercase]", "<t>HELLO</t>",
          empty(FTIndexAccess.class));
      check("//t[text() contains text 'hello' using case insensitive]", "<t>HELLO</t>",
          empty(FTIndexAccess.class));
    } finally {
      set(MainOptions.CASESENS, false);
    }
  }

  /** Checks index optimizations inside functions. */
  @Test public void functionInlining() {
    createColl();
    inline(true);

    // document access after inlining
    indexCheck("declare function db:a($d) { collection($d)//text()[. = '1'] }; "
        + "db:a('" + NAME + "')", 1);
    indexCheck("declare function db:b($d, $s) { collection($d)//text()[. = $s] }; "
        + "db:b('" + NAME + "', '1')", 1);

    // text: search term must be string
    final String db = _DB_GET.args(NAME);
    indexCheck("declare function db:c() {" + db + "//text()[. = '1'] }; "
        + "db:c()", 1);
    indexCheck("declare function db:d($x as xs:string) {" + db + "//text()[. = $x] }; "
        + "db:d('1')", 1);
    // full-text: search term may have any type
    indexCheck("declare function db:e() {" + db + "//text()[. contains text '1'] }; "
        + "db:e()", 1);
    indexCheck("declare function db:f($x) {" + db + "//text()[. contains text { $x }] }; "
        + "db:f('1')", 1);
  }

  /** Checks index optimizations inside inline functions. */
  @Test public void closures() {
    createColl();
    inline(false);

    final String db = _DB_GET.args(NAME);
    indexCheck("let $f := fn($x as xs:string) {" + db + "//text()[. = $x] } "
        + "return $f('1')", 1);
    indexCheck("let $f := fn($x) {" + db + "//text()[. contains text { $x }] } "
        + "return $f('1')", 1);
  }

  /** Checks index optimizations inside functions. */
  @Test public void gh1553() {
    createColl();

    indexCheck("declare function db:a() { " + _DB_GET.args(NAME) + "//a[text() = '1'] }; "
        + "db:a()", "<a>1</a>");
    indexCheck("declare function db:b() { collection('" + NAME + "')//text()[. = '1'] }; "
        + "db:b()", 1);
  }

  /** Checks predicate tests for empty strings. */
  @Test public void emptyStrings() {
    createDoc();
    execute(new Open(NAME));
    query("//*[text() = '']", "");
    query("//text()[. = '']", "");
    query("//*[. = '']", "<a/>");
    query("//a[. = '']", "<a/>");
    query("//a[. = <x/>]", "<a/>");

    query("//a[not(text() = '')]/text()", "1\n2 3");
    query("//text()[not(. = '')]", "1\n2 3");
    query("//a[not(. = '')]/text()", "1\n2 3");
  }

  /** Checks comparisons that are rewritten to existence tests. */
  @Test public void existenceComparisons() {
    execute(new CreateDB(NAME, "<xml><a x='y'>1</a><a>2 3</a></xml>"));

    // comparison without predicate: rewritten for index access
    indexCheck("//a = '1'", true);
    indexCheck("//@x = 'y'", true);
    indexCheck("//text() = '1'", true);
    indexCheck("/xml/a = '1'", true);
    indexCheck("some $a in //a satisfies $a = '1'", true);
    indexCheck("if(//a = '1') then 'y' else 'n'", "y");
    indexCheck("not(//a = '1')", false);
    indexCheck("//a = ('1', '4')", true);
    // no index results: statically evaluated
    check("//a = '4'", false, root(Bln.class));

    // no index access: comparison is left untouched
    check("//a[1] = '1'", true, empty(ValueAccess.class));
    check("//* = '1'", true, empty(ValueAccess.class));

    // operand is already indexed: comparison is left untouched
    check("if(//a[@x = 'y']/text() = '1') then 'y' else 'n'", "y", count(ValueAccess.class, 1));
  }

  /** Checks existence tests with full-text and token predicates. */
  @Test public void existencePredicates() {
    createDoc();
    final String root = _DB_GET.args(NAME);
    for(final String path : new String[] { "//a[text() contains text '1']",
        "//xml[a/text() contains text '1']", "//*[tokenize(@idref) = 'id1']",
        "//@idref[tokenize(.) = 'id1']" }) {
      indexCheck("exists(" + root + path + ")", true);
      indexCheck("if(" + root + path + ") then 'y' else 'n'", "y");
    }
    // single document
    indexCheck("exists(" + DOC.args(NAME) + "[.//a/text() contains text '1'])", true);
    // nested predicate, database is only known at runtime
    indexCheck("(# db:enforceindex #) { count(" + _DB_GET.args(wrap(NAME)) +
        "//xml[a[text() contains text '1']]) }", 1);
  }

  /** Checks the selective index feature. */
  @Test public void selectiveIndexTest() {
    try {
      // first run: use index; second run: no index
      for(final String include : new String[] { "a", "b" }) {
        set(MainOptions.TEXTINCLUDE, include);
        set(MainOptions.ATTRINCLUDE, include);
        execute(new CreateDB(NAME, "<xml><a a='1'>1</a></xml>"));

        final String test = exists(ValueAccess.class) + " = " + include.equals("a") + "()";
        check("data(//*[a = '1'])", 1, test);
        check("data(//*[a/text() = '1'])", 1, test);
        check("data(//a[. = '1'])", 1, test);
        check("data(//a[text() = '1'])", 1, test);
        check("data(//*[*/@a = '1'])", 1, test);
        check("data(//*[@a = '1'])", 1, test);
        check("data(//@a[. = '1'])", 1, test);
      }
    } finally {
      set(MainOptions.TEXTINCLUDE, "");
      set(MainOptions.ATTRINCLUDE, "");
    }
  }

  /** Function bodies and default values of parameters are rewritten for index access. */
  @Test public void functions() {
    createDoc();
    final String func = "declare %basex:inline(0) function local:f", path = "//a[text() = '1']";
    for(final String query : new String[] {
      func + "() { count(" + _DB_GET.args(NAME) + path + ") }; local:f()",
      func + "() { count(" + COLLECTION.args(NAME) + path + ") }; local:f()",
      func + "($a := " + _DB_GET.args(NAME) + path + ") { count($a) }; local:f()"
    }) {
      // the third run is based on cached code
      for(int r = 0; r < 3; r++) {
        final XQuery xq = new XQuery(query);
        Assertions.assertEquals("1", execute(xq));
        Assertions.assertTrue(xq.info().contains("apply text index"), xq.info());
      }
    }
  }

  /** Checks mixed downward and upward axes. */
  @Test public void upAndDown() {
    createDoc();
    execute(new Open(NAME));
    query("name(//@x/..[@x = 'y'])", "a");
    query("name(//@*/..[@* = 'y'])", "a");
    query("name(//@*/..[@x = 'y'])", "a");
    query("name(//@x/..[@* = 'y'])", "a");
  }

  /** Index access with nested predicates. */
  @Test public void gh1573() {
    execute(new CreateDB(NAME, "<xml><a>"
        + "<b>A</b></a><a>"
        + "<b>B</b><c>correct</c></a><a>"
        + "<b>B</b><c>wrong</c></a>"
        + "</xml>"));
    query("//c[../preceding-sibling::a[1]/b = 'A']", "<c>correct</c>");
  }

  /** Combined kind tests. */
  @Test public void gh1737() {
    execute(new CreateDB(NAME, "<xml><a y='Y'>A</a><b z='Z'>B</b></xml>"));

    // texts

    indexCheck("//(a | b)[text() = 'A']/name()", "a");
    indexCheck("//*[(a | b)/text() = 'A']/name()", "xml");
    indexCheck("//(a | b)/text()[. = 'A']", "A");

    // attributes
    indexCheck("//*[(@y | @z) = 'Y']/name()", "a");
    indexCheck("//(@y | @z)[. = 'Y']/name()", "y");
  }

  /** Union tests for element values. */
  @Test public void unionTests() {
    execute(new CreateDB(NAME, "<xml><a>A</a><b>A</b><c>C<d>D</d></c><f e='A'/></xml>"));

    indexCheck("//(a | b)[. = 'A'] ! name()", "a\nb");
    indexCheck("//(a | b | zzz)[. = 'A'] ! name()", "a\nb");
    indexCheck("//*[(a | b) = 'A'] ! name()", "xml");

    // elements with child elements are not addressed by the text index
    check("//(a | c)[. = 'A'] ! name()", "a", empty(ValueAccess.class));
    check("//(c | d)[. = 'D'] ! name()", "d", empty(ValueAccess.class));
    // tests for different node kinds
    check("//(a | @e)[. = 'A'] ! name()", "a\ne", empty(ValueAccess.class));

    // the values of all names must be indexed
    try {
      set(MainOptions.TEXTINCLUDE, "a");
      execute(new CreateDB(NAME, "<xml><a>A</a><b>A</b></xml>"));
      check("//(a | b)[. = 'A'] ! name()", "a\nb", empty(ValueAccess.class));
      indexCheck("//a[. = 'A'] ! name()", "a");
    } finally {
      set(MainOptions.TEXTINCLUDE, "");
    }
  }

  /** Steps with selectors. */
  @Test public void selectors() {
    execute(new CreateDB(NAME, "<r><a k='v'>x</a><b k='v'>x</b><c><a>x</a></c></r>"));

    check("//child::{'a'}[text() = 'x'] ! name()", "a\na", empty(ValueAccess.class));
    check("//*[child::{'zz'}/text() = 'x'] ! name()", "", empty(ValueAccess.class));
    check("//*[attribute::{'zz'} = 'v'] ! name()", "", empty(ValueAccess.class));
    query("count(/descendant::{'a'})", 2);
    query("count(/r/child::{'a'})", 1);

    // selectors must not be merged
    final String k = "for $k in ('a', 'b')[. = 'a'] return ";
    query(k + "count(/r/(child::{$k} | child::{$k || 'x'}))", 1);
    query(k + "count(/r/(child::{$k} except child::{'zz' || $k}))", 1);
    query(k + "count(/r/node()[self::{$k}])", 1);
    query(k + "count(reverse(/r/*) ! self::{$k})", 1);
  }

  /** Checks if expressions are rewritten for enforced index access. */
  @Test public void pragma() {
    createDoc();
    final String pragma = "(# db:enforceindex #) { ";
    final String db = _DB_GET.args(wrap(NAME));

    indexCheck(pragma + db + "//a[text() = '1']/text() }", 1);
    indexCheck(pragma + db + "//a/text()[. = '1'] }", 1);
    indexCheck(pragma + db + "/*/@*[. = <_/> ] }", "");

    // no index access (root may not yield all documents of a database)
    check(db + "/*/@*[" + pragma + ". = <_/> }]", "", empty(ValueAccess.class));
  }

  /** Optimizations of predicates that are changed by optimizations. */
  @Test public void gh1597() {
    execute(new CreateDB(NAME, "<x>A</x>"));
    indexCheck("let $s := 0 return *[if($s) then () else .//text() = 'A']", "<x>A</x>");
    check("let $s := 1 return *[if($s) then () else .//text() = 'A']", "", empty());
  }

  /** Optimizations of predicates that are changed by optimizations. */
  @Test public void gh1738() {
    execute(new CreateDB(NAME, "<x a='A'/>"));
    check("(# db:enforceindex #) { "
        + "<_>" + NAME + "</_> ! " + _DB_GET.args(" .") + "//*[comment() = 'A'] }", "",
        empty(ValueAccess.class));
  }

  /** Index access, unfiltered document test. */
  @Test public void gh1948() {
    final String doc = "<a b=\"c\"/>";
    execute(new CreateDB(NAME));
    execute(new Add("a/doc.xml", doc));
    execute(new Add("b/doc.xml", doc));
    execute(new Optimize());
    execute(new Close());
    indexCheck("let $db :=" + _DB_GET.args(NAME, "a") + " return $db/a[@b = 'c']", doc);
  }

  /** Index Rewritings: Mixture of text and attribute comparisons. */
  @Test public void gh2211() {
    final String first = "<a>A</a>";
    final String second = "<b b=\"A\"/>";
    execute(new CreateDB(NAME, "<x>" + first + second + "</x>"));
    query("//*[text() = 'A' or @b = 'A']", first + '\n' + second);
    query("//*[@b = 'A' or text() = 'A']", first + '\n' + second);
  }

  /** Comparisons and filters with lists and unions of paths. */
  @Test public void unionOperands() {
    execute(new CreateDB(NAME, "<xml><a>A</a><b>A</b><c><d>A</d></c></xml>"));

    // operands with a common axis are merged into a single step
    indexCheck("//*[(a, b) = 'A'] ! name()", "xml");
    indexCheck("//*[(a | b) = 'A'] ! name()", "xml");
    // comparisons with other operands are distributed
    indexCheck("//*[(a, c/d) = 'A'] ! name()", "xml");
    indexCheck("//*[(a | c/d) = 'A'] ! name()", "xml");
    // predicates are attached to the operands of a union
    indexCheck("(//a | //c/d)[. = 'A'] ! name()", "a\nd");
    indexCheck("(//a, //c/d)[. = 'A'] ! name()", "a\nd");
    // comparisons with non-values are only distributed if the index is used
    indexCheck("(//a | //c/d) = string(db:get('" + NAME + "')//b)", true);
  }

  /** Bug on contains-token() with token index. */
  @Test public void gh2222() {
    final String xml = "<M v=\"a\">a</M>";
    execute(new CreateDB(NAME, xml));
    execute(new CreateIndex(IndexType.TOKEN));
    query("//M/descendant-or-self::M[@v = 'a']", xml);
    query("//M/descendant-or-self::M[text() = 'a']", xml);
    query("//M/descendant-or-self::M[contains-token(@v, 'a')]", xml);

    query("/M/descendant-or-self::M[@v = 'a']", xml);
    query("/M/descendant-or-self::M[text() = 'a']", xml);
    query("/M/descendant-or-self::M[contains-token(@v, 'a')]", xml);

    query("M/descendant-or-self::M[@v = 'a']", xml);
    query("M/descendant-or-self::M[text() = 'a']", xml);
    query("M/descendant-or-self::M[contains-token(@v, 'a')]", xml);
  }

  /** ENFORCEINDEX, collections. */
  @Test public void gh2442() {
    execute(new CreateDB(NAME));
    execute(new Add("1.xml", "<x>X</x>"));
    execute(new Add("2.xml", "<x>X</x>"));
    execute(new Optimize());
    query("head(db:get('" + NAME + "'))//*[text() = 'X']", "<x>X</x>");
    query("(# db:enforceindex #) { head(db:get('" + NAME + "'))//*[text() = 'X'] }", "<x>X</x>");
  }

  /** ENFORCEINDEX, full-text match options that conflict with the index. */
  @Test public void enforceFtOptions() {
    execute(new CreateDB(NAME, "<x><a>cats</a><a>cat</a><a>BAR</a></x>"));
    final String query = "(# db:enforceindex #) { db:get('" + NAME + "')//a[text() contains text ";
    query(query + "'cat'] }", "<a>cat</a>");
    query(query + "'bar' using case insensitive using no stemming] }", "<a>BAR</a>");
    error(query + "'cat' using stemming] }", FT_INDEX_X);
    error(query + "'BAR' using case sensitive] }", FT_INDEX_X);
    error(query + "'bar' using lowercase] }", FT_INDEX_X);
    error(query + "'bar' using diacritics sensitive] }", FT_INDEX_X);

    set(MainOptions.STEMMING, true);
    try {
      execute(new CreateDB(NAME, "<x><a>cats</a><a>cat</a></x>"));
      query(query + "'cat' using stemming] }", "<a>cats</a>\n<a>cat</a>");
      error(query + "'cat' using no stemming] }", FT_INDEX_X);
    } finally {
      set(MainOptions.STEMMING, false);
    }
  }

  /** Index access: inverted paths that start at or pass through attributes. */
  @Test public void invertAttributePaths() {
    execute(new CreateDB(NAME, "<r><x a='1' b='2'><y c='3'>4</y></x><x a='5' b='6'/></r>"));
    final String root = "db:get('" + NAME + "')";
    query(root + "//x/@b[ancestor::x[@a = '1']]/data()", 2);
    query(root + "//x/@b[ancestor-or-self::*[@a = '1']]/data()", 2);
    query(root + "//@b[../y/@c = '3']/data()", 2);
    query(root + "//@b[../y/text() = '4']/data()", 2);
    query(root + "//@b[following::y/@c = '3']/data()", 2);
    query(root + "//@b[../descendant::y/@c = '3']/data()", 2);
    query(root + "//@b[../../x/@a = '1']/data()", "2\n6");
    query(root + "//x[@b/../@a = '1']/@b/data()", 2);
    query(root + "//x[@node()/../@a = '1']/@b/data()", 2);
    query(root + "//x[@*/self::node()/../@a = '1']/@b/data()", 2);
    query(root + "//x/@b/self::node()[. = '2']/data()", 2);
    query(root + "//x/@b/descendant-or-self::node()[. = '2']/data()", 2);
    // parent steps of attributes are inverted to attribute steps
    check(root + "//@b[../@a = '1']/data()", 2, exists(ValueAccess.class));
    check(root + "//y[../@a = '1']/@c/data()", 3, exists(ValueAccess.class));
  }

  /** Index access: inverted paths that lead from attributes to ancestors and document nodes. */
  @Test public void invertAttributeAncestors() {
    execute(new CreateDB(NAME));
    execute(new Add("1.xml", "<r a='1'><x a='3'><y a='4'/></x></r>"));
    execute(new Add("2.xml", "<r a='2'><x a='3'/></r>"));
    execute(new Optimize());

    final String root = "db:get('" + NAME + "')";
    indexCheck("count(" + root + "[r/@a = '1'])", 1);
    indexCheck("count(" + root + "[*/@a = '1'])", 1);
    indexCheck("count(" + root + "/r[.//@a = '1'])", 1);
    indexCheck("count(" + root + "//*[.//@a = '4'])", 3);
  }

  /** Index access: document nodes are no descendants, node() steps are not redundant. */
  @Test public void invertNodeSteps() {
    execute(new CreateDB(NAME));
    execute(new Add("1.xml", "<r a='1'><x a='3'><y a='4'>A</y></x></r>"));
    execute(new Add("2.xml", "<r a='2'><x a='3'/></r>"));
    execute(new Optimize());

    final String root = "db:get('" + NAME + "')";
    indexCheck("count(" + root + "//node()[.//@a = '1'])", 1);
    indexCheck("count(" + root + "//node()[.//y = 'A'])", 2);
    indexCheck("count(" + root + "/descendant-or-self::node()[.//@a = '1'])", 2);
    indexCheck("count(" + root + "/node()//x[@a = '3'])", 2);
    indexCheck("count(" + root + "/node()//node()[@a = '3'])", 2);
    indexCheck("count(" + root + "//node()//node()[.//@a = '4'])", 2);
  }

  /** Statistics must not be used if only some documents are addressed. */
  @Test public void documentStatistics() {
    execute(new CreateDB(NAME));
    execute(new Add("1.xml", "<x><a>1</a><a>2</a></x>"));
    execute(new Add("2.xml", "<x><a>100</a><a>200</a></x>"));
    execute(new Optimize());

    final String all = "db:get('" + NAME + "')", first = "db:get('" + NAME + "', '1.xml')";
    for(final String root : new String[] { first, "doc('" + NAME + "/1.xml')", all + "[1]" }) {
      query("sum(" + root + "//a)", 3);
      query("avg(" + root + "//a)", 1.5);
      query("max(" + root + "//a)", 2);
      query("distinct-values(" + root + "//a)", "1\n2");
    }
    query("min(db:get('" + NAME + "', '2.xml')//a)", 100);
    query("count((" + first + ", " + first + ")//a)", 2);

    // all documents: statistics are used
    check("sum(" + all + "//a)", 303, root(Dbl.class));
    check("max(" + all + "//a)", 200, root(Dbl.class));
    check("distinct-values(" + all + "//a)", "1\n2\n100\n200", empty(DISTINCT_VALUES));
    // no matches in the database: no matches in single documents
    check(first + "//a[. > 200]", "", root(Empty.class));
  }

  /** Distinct values, retrieved from the statistics. */
  @Test public void distinctValuesStatistics() {
    final String root = "distinct-values(db:get('" + NAME + "')//a";
    execute(new CreateDB(NAME, "<x><a>b</a><a>a</a><a>b</a></x>"));
    check(root + ")", "b\na", empty(DISTINCT_VALUES));

    // empty elements have no text nodes
    execute(new CreateDB(NAME, "<x><a/><a>a</a></x>"));
    query(root + "/text())", "a");
    query(root + ") ! `[{ . }]`", "[]\n[a]");
    // values of different paths
    execute(new CreateDB(NAME, "<x><a>b</a><y><a>c</a></y><a>a</a></x>"));
    query(root + ")", "b\nc\na");
    check("count(" + root + "))", 3, empty(DISTINCT_VALUES));
  }

  /** Leaf flags of elements with mixed content, rebuilt by an optimization. */
  @Test public void optimizeLeaves() {
    execute(new CreateDB(NAME, "<xml><a>x y</a><a>x <b>y</b></a></xml>"));
    query("count(//a[. = 'x y'])", 2);
    query("count(//a[. contains text 'y'])", 2);

    // invalidate and rebuild the name statistics
    query("insert node <!--c--> into //xml");
    execute(new Optimize());
    query("count(//a[. = 'x y'])", 2);
    query("count(//a[. contains text 'y'])", 2);
  }

  /** Comparisons with string conversions. */
  @Test public void stringConversion() {
    execute(new CreateDB(NAME, "<xml><a x='A'>A</a><b/></xml>"));

    indexCheck("//*[string(@x) = 'A'] ! name()", "a");
    indexCheck("//*[string(@x) = ('A', 'B')] ! name()", "a");
    // an absent attribute is converted to an empty string
    check("//*[string(@x) = ''] ! name()", "xml\nb", empty(ValueAccess.class));
    // an error is raised if more than one item is supplied
    check("//*[string(a) = 'A'] ! name()", "xml", empty(ValueAccess.class));
  }

  /** Nested paths with multiple predicates. */
  @Test public void nestedPredicates() {
    execute(new CreateDB(NAME, "<xml><o><i><p>A</p><q>1</q></i><i><p>B</p><q>2</q></i></o>"
        + "<o><i><p>A</p><q>2</q></i></o></xml>"));
    indexCheck("count(//o[i[p = 'A'][q = '2']])", 1);
    indexCheck("count(//o[i[q = '2'][p = 'A']])", 1);
    indexCheck("count(//o[i[p = 'A' and q = '2']])", 1);
    indexCheck("count(//o[i[p = 'B'][q = '2']])", 1);
    indexCheck("count(//o[i[p = 'B'][q = '1']])", 0);
    // positional predicates are respected
    query("count(//o[i[2][p = 'A']])", 0);
    query("count(//o[i[2][p = 'B']])", 1);
  }

  /** A value that does not occur below the addressed path: statically discarded. */
  @Test public void filteredIndexHit() {
    execute(new CreateDB(NAME, "<xml><a>A</a><b>B</b></xml>"));
    check("//b[. = 'A']", "", empty());
    check("count(//b[. = 'A'])", 0, empty(ValueAccess.class));
    check("exists(//b[. = 'A'])", false, empty(ValueAccess.class));
    check("empty(//b[. = 'A'])", true, empty(ValueAccess.class));
  }

  /** A variable is inlined into the database reference of an index access. */
  @Test public void dynamicIndexDb() {
    execute(new CreateDB(NAME));
    execute(new Add("1.xml", "<x>X</x>"));
    execute(new Add("2.xml", "<x>X</x>"));
    execute(new Optimize());
    // the variable is the database reference: it is inlined into the index database
    check("(# db:enforceindex #) { let $d := head(db:get('" + NAME + "'))"
        + " return $d//*[text() = 'X'] }", "<x>X</x>", exists(ValueAccess.class));

    // the variable is the search term: the index database stays untouched
    inline(true);
    check("declare function local:f($v as xs:string) {"
        + " (# db:enforceindex #) { head(db:get('" + NAME + "'))//*[text() = $v] } };"
        + "local:f('X')", "<x>X</x>", exists(ValueAccess.class));
  }

  /**
   * Index access with namespaces (#1763).
   */
  @Test public void gh1763() {
    final String doc = "<a xmlns:x=\"X\"><b>B</b></a>";
    execute(new CreateDB(NAME, doc));

    // explicit text steps: rewritten for index access
    check("/a[.//text() = 'B']", doc, exists(ValueAccess.class));
    check("//a[.//text() = 'B']", doc, exists(ValueAccess.class));
    check("/a/b[text() = 'B']/..", doc, exists(ValueAccess.class));
    check("//b[text() = 'B']/..", doc, exists(ValueAccess.class));
    check("//*[text() = 'B']/..", doc, exists(ValueAccess.class));

    // no default namespace is declared anywhere: no-namespace element tests are rewritten
    check("/a[b = 'B']", doc, exists(ValueAccess.class));
    check("//a[b = 'B']", doc, exists(ValueAccess.class));
    check("/*[b = 'B']", doc, exists(ValueAccess.class));
    check("//*[b = 'B']", doc, exists(ValueAccess.class));

    // local-name wildcard tests: rewritten, as the local name occurs in a single namespace
    check("/a[*:b = 'B']", doc, exists(ValueAccess.class));
    check("//a[*:b = 'B']", doc, exists(ValueAccess.class));
    check("/*:a[*:b = 'B']", doc, exists(ValueAccess.class));
    check("//*:a[*:b = 'B']", doc, exists(ValueAccess.class));
    check("/*[*:b = 'B']", doc, exists(ValueAccess.class));
    check("//*[*:b = 'B']", doc, exists(ValueAccess.class));

    // nonexistent no-namespace names: statically discarded
    check("/a/nonexistent", "", empty());
    check("//nonexistent[. = 'B']", "", empty());

    // attribute values are rewritten for index access
    execute(new CreateDB(NAME, "<a xmlns:x=\"X\"><b id=\"7\">B</b></a>"));
    check("//b[@id = '7']", "<b xmlns:x=\"X\" id=\"7\">B</b>", exists(ValueAccess.class));
  }

  /**
   * Index access with namespaces: soundness with prefixed same-local names (#1763).
   */
  @Test public void gh1763Mixed() {
    // no-namespace <b> (leaf) and prefixed <x:b> (non-leaf) share the local name 'b'
    execute(new CreateDB(NAME, "<a xmlns:x=\"X\"><b>B</b><x:b><c>B</c></x:b></a>"));

    // full no-namespace test is rewritten and matches only the no-namespace element
    check("count(/a[b = 'B'])", "1", exists(ValueAccess.class));
    check("count(//b[. = 'B'])", "1", exists(ValueAccess.class));
    // local-name wildcard is evaluated sequentially and matches both elements
    check("count(//*:b[. = 'B'])", "2", empty(ValueAccess.class));

    // 'B' only occurs below the prefixed element: no-namespace test is statically discarded
    execute(new CreateDB(NAME, "<a xmlns:x=\"X\"><b>b</b><x:b><c>B</c></x:b></a>"));
    check("count(/a[b = 'B'])", "0", empty(ValueAccess.class));
  }

  /**
   * Index access on databases with a default namespace (#1763).
   */
  @Test public void gh1763DefaultNs() {
    // single default namespace: a no-namespace element test never matches and is discarded
    execute(new CreateDB(NAME, "<a xmlns=\"Y\"><b>B</b></a>"));
    check("/a[b = 'B']", "", empty());
    // query default namespace matches the database default namespace: correct result
    check("declare default element namespace 'Y'; count(/a[b = 'B'])", "1");
  }

  /** Index access for integer comparisons (issue #2069). */
  @Test public void gh2069() {
    // attribute and text values are integers: rewrite equality comparisons for index access
    execute(new CreateDB(NAME, "<x><a n='10'>100</a><a n='20'>200</a><a n='30'>300</a></x>"));
    indexCheck("//a[@n = 20]", "<a n=\"20\">200</a>");
    indexCheck("//a[text() = 200]", "<a n=\"20\">200</a>");
    indexCheck("//a[@n = (10, 30)]", "<a n=\"10\">100</a>\n<a n=\"30\">300</a>");

    // mixed integer/double values: no integer rewrite (statistics report double)
    execute(new CreateDB(NAME, "<x><a n='10.5'/><a n='20'/></x>"));
    check("//a[@n = 20]", "<a n=\"20\"/>", empty(ValueAccess.class));

    // non-canonical integer lexical form: '005' parses as xs:integer 5,
    // so XQuery should return the element; the index lookup of token "5", however,
    // does not match "005" → demonstrates a correctness gap of the integer rewrite
    execute(new CreateDB(NAME, "<x><a n='005'/></x>"));
    check("//a[@n = 5]", "<a n=\"005\"/>", exists(ValueAccess.class));

    // namespace declarations on the database: names are resolved, integer rewrite
    execute(new CreateDB(NAME, "<x xmlns:ns='u'><a n='5'/></x>"));
    check("count(//a[@n = 5])", "1", exists(ValueAccess.class));

    // wildcard attribute test: statistics are retrieved from the path summary, integer rewrite
    execute(new CreateDB(NAME, "<x><a n='5'/></x>"));
    check("count(//*[@* = 5])", "1", exists(ValueAccess.class));

    // access closed database
    execute(new Close());
    check("db:get('" + NAME + "')//a[@n = 5]", "<a n=\"5\"/>", exists(ValueAccess.class));

    // integer value not present in the indexed lexical forms: statically known to be empty
    execute(new CreateDB(NAME, "<x><a n='10'/><a n='20'/></x>"));
    check("//a[@n = 999]", "", empty());

    // sequence in which no item matches: same code path, must not throw
    check("//a[@n = (997, 999)]", "", empty());

    // integer range expressions are rewritten via CmpIR + value index
    execute(new CreateDB(NAME, "<x><a n='10'/><a n='20'/><a n='30'/></x>"));
    // `to` range with matches in [min..max]
    check("//a[@n = 10 to 25]", "<a n=\"10\"/>\n<a n=\"20\"/>", exists(ValueAccess.class));
    // ascending sequence (step 1) collapses to a RangeSeq → CmpIR; no matches → empty
    check("//a[@n = (998, 999)]", "", empty());

    // CmpR on untyped operand: integer-category statistics allow value-index rewriting
    check("//a[@n >= 25]", "<a n=\"30\"/>", exists(ValueAccess.class));
    check("//a[@n > 25 and @n < 35]", "<a n=\"30\"/>", exists(ValueAccess.class));
    check("//a[@n >= 100]", "", empty());

    // edge case: stats become DOUBLE (INF parses as Double.POSITIVE_INFINITY) → no integer
    // rewriting, falls back to sequential evaluation, semantics preserved
    execute(new CreateDB(NAME, "<x><a n='INF'/></x>"));
    check("//a[@n >= 25]", "<a n=\"INF\"/>", empty(ValueAccess.class));

    // edge case: stats become STRING (NaN parses as Double.NaN → fallback STRING) → no
    // integer rewriting; NaN is never >= 25 in XQuery semantics
    execute(new CreateDB(NAME, "<x><a n='NaN'/></x>"));
    check("//a[@n >= 25]", "", empty(ValueAccess.class));

    // double statistics: no exact integer lookup, but numeric range index access
    execute(new CreateDB(NAME, "<x><a n='1.5'/><a n='2.5'/></x>"));
    check("//a[@n >= 1 and @n <= 9]", "<a n=\"1.5\"/>\n<a n=\"2.5\"/>",
        exists(RangeAccess.class));
    // range outside the indexed values: no results
    check("//a[@n >= 10 and @n <= 20]", "", empty());

    // untyped values are compared as decimals: results of range access are checked
    execute(new CreateDB(NAME, "<x><a n='1.5'/><a n='9.0000000000000001'/><a n='9'/></x>"));
    check("//a[@n >= 1 and @n <= 9]", "<a n=\"1.5\"/>\n<a n=\"9\"/>", exists(RangeAccess.class));
  }

  /** The database of an index access is supplied by a variable and inlined. */
  @Test public void inlinedDatabase() {
    // the function body is optimized before the argument is inlined
    inline(true);

    // numeric range access
    execute(new CreateDB(NAME, "<x><a n='1.5'/><a n='2.5'/></x>"));
    check("declare function local:f($n) { " + _DB_GET.args(" $n") + "//a[@n >= 1 and @n <= 9] };"
        + "local:f('" + NAME + "')", "<a n=\"1.5\"/>\n<a n=\"2.5\"/>", exists(RangeAccess.class));

    // string range access
    execute(new CreateDB(NAME, "<x><a n='abc'/><a n='xyz'/></x>"));
    check("declare function local:f($n) { " + _DB_GET.args(" $n") + "//a[@n > 'a' "
        + "and @n < 'z'] }; local:f('" + NAME + "')", "<a n=\"abc\"/>\n<a n=\"xyz\"/>",
        exists(StringRangeAccess.class));

    // value index access
    execute(new CreateDB(NAME, "<x><a>abc</a><a>xyz</a></x>"));
    check("declare function local:f($n) { " + _DB_GET.args(" $n") + "//a[text() = 'abc'] };"
        + "local:f('" + NAME + "')", "<a>abc</a>", exists(ValueAccess.class));
  }

  /** Parent steps after index access are evaluated on PRE values. */
  @Test public void parentSteps() {
    execute(new CreateDB(NAME, "<x><a i='1' j='1'/><b i='1'/><c><a i='1'/></c>"
        + "<p:a xmlns:p='P' p:i='1'/><a i='2'/></x>"));
    check("//a[@i = '1']", "<a i=\"1\" j=\"1\"/>\n<a i=\"1\"/>", exists(ValueAccess.class));
    check("//a[@* = '1']", "<a i=\"1\" j=\"1\"/>\n<a i=\"1\"/>", exists(ValueAccess.class));
    check("//*[@i = '1']", "<a i=\"1\" j=\"1\"/>\n<b i=\"1\"/>\n<a i=\"1\"/>",
        exists(ValueAccess.class));
    check("//c[a/@i = '1']", "<c><a i=\"1\"/></c>", exists(ValueAccess.class));
    check("declare namespace p = 'P'; //p:a[@p:i = '1']", "<p:a xmlns:p=\"P\" p:i=\"1\"/>",
        exists(ValueAccess.class));
  }

  /** Index access with multiple search terms. */
  @Test public void multipleTerms() {
    execute(new CreateDB(NAME, "<x><a i='1'>A</a><b i='2'>B</b><a i='2' j='1'>C</a><a>D</a></x>"));
    final String result = "<a i=\"1\">A</a>\n<a i=\"2\" j=\"1\">C</a>";
    check("//a[@i = ('1', '2')]", result, exists(ValueAccess.class));
    check("//a[@* = ('1', '2')]", result, exists(ValueAccess.class));
    check("//a[text() = ('C', 'A', 'X')]", result, exists(ValueAccess.class));
    check("count(//@*[. = ('2', '1')])", 4, exists(ValueAccess.class));
  }

  /** Predicates of wildcard steps before the index step are preserved. */
  @Test public void wildcardPredicates() {
    execute(new CreateDB(NAME, "<a id='1'><b>x</b></a>"));
    check("/*[@id != '1']/b[text() = 'x']", "", exists(ValueAccess.class));
    check("/*[@id != '2']/b[text() = 'x']", "<b>x</b>", exists(ValueAccess.class));
    check("/*/b[text() = 'x']", "<b>x</b>", exists(ValueAccess.class));
  }

  /**
   * Creates a test database.
   */
  private static void createDoc() {
    execute(new CreateDB(NAME, "<xml><a x='y' idref='id1 id2'>1</a><a>2 3</a><a/></xml>"));
    execute(new Close());
  }

  /**
   * Creates a test collection.
   */
  private static void createColl() {
    execute(new CreateDB(NAME));
    execute(new Add("one", "<xml><a>1</a><a>2 3</a></xml>"));
    execute(new Add("two", "<xml><a>4</a><a>5 6</a></xml>"));
    execute(new Optimize());
    execute(new Close());
  }

  /**
   * Check if specified query was rewritten for index access.
   * @param query query to be tested
   */
  private static void indexCheck(final String query) {
    indexCheck(query, null);
  }

  /**
   * Checks if specified query was rewritten for index access, and checks the query result.
   * @param query query to be tested
   * @param expected result or {@code null} for no comparison
   */
  private static void indexCheck(final String query, final Object expected) {
    check(query, expected, exists("*" +
        "[self::" + Util.className(ValueAccess.class) +
        "|self::" + Util.className(FTIndexAccess.class) + ']'));
  }
}
