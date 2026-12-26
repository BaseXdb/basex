package org.basex.core;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import org.basex.*;
import org.basex.core.cmd.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.func.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;

/**
 * This class tests the database commands.
 *
 * @author BaseX Team, BSD License
 * @author Dominik Abend
 * @author Christian Gruen
 */
public final class CatalogTest extends SandboxTest {
  /** Test folder. */
  private static final String DIR = "src/test/resources/catalog/";
  /** Catalog file. */
  private static final String CATALOG = DIR + "catalog.xml";

  /** Query string: Option declaration. */
  private static final String OPTION = "declare option db:catalog '" + CATALOG + "'; ";
  /** Query string: Pragma. */
  private static final String PRAGMA = "(# db:catalog " + CATALOG + " #) ";

  /** Before.*/
  @BeforeEach public void before() {
    set(MainOptions.CATALOG, "");
    set(MainOptions.DTD, false);
  }

  /** Test method.*/
  @Test public void createDB() {
    set(MainOptions.DTD, true);
    set(MainOptions.CATALOG, CATALOG);
    execute(new CreateDB("document", DIR + "doc.xml"));
    query(_DB_GET.args("document"), "<doc>X</doc>");
  }

  /** Test method. */
  @Test public void xsltTransformImport() {
    // imports the import.xsl stylesheet
    final Function func = _XSLT_TRANSFORM;
    final String xml = "<dummy/>";
    final String xsl =
      " <xsl:stylesheet xmlns:xsl='http://www.w3.org/1999/XSL/Transform' version='1.0'>" +
      "   <xsl:import href='http://import.xsl'/>" +
      " </xsl:stylesheet>";

    query(OPTION + func.args(' ' + xml, xsl), xml);
    query(PRAGMA + "{ " + func.args(' ' + xml, xsl) + " }", xml);
  }

  /** Test method. */
  @Test public void xsltTransformDocument() {
    // returns an XML document with the string contents of import-xsl.xml
    final Function func = _XSLT_TRANSFORM;
    final String xml = "<dummy/>";
    final String xsl =
      " <xsl:stylesheet version='1.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform'>" +
      "   <xsl:template match='/'>" +
      "     <document><xsl:value-of select='document(\"http://import-xsl.xml\")'/></document>" +
      "   </xsl:template>" +
      " </xsl:stylesheet>";
    final String output = "<document>text</document>";

    query(OPTION + func.args(xml, xsl), output);
    query(PRAGMA + "{ " + func.args(xml, xsl) + " }", output);
  }

  /** Test method. */
  @Test public void validateXsd() {
    final Function func = _VALIDATE_XSD;
    final String xml =
      " <xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema'>" +
      "   <xs:import namespace='URI' schemaLocation='http://import.xsd'/>" +
      " </xs:schema>";

    // option declaration
    query(OPTION + func.args("<x xmlns='URI'/>", xml), "");
    query(PRAGMA + "{ " + func.args("<x xmlns='URI'/>", xml) + " }", "");
  }

  /** Test method.*/
  @Test public void dbCreate() {
    final Function func = _DB_CREATE;
    query(func.args("document", DIR + "doc.xml", " ()",
      " { 'catalog': '" + CATALOG + "', 'dtd': true() }"));
    query(_DB_GET.args("document"), "<doc>X</doc>");

    // the catalog of the session is adopted
    set(MainOptions.CATALOG, CATALOG);
    query(func.args("document", DIR + "doc.xml", " ()", " { 'dtd': true() }"));
    query(_DB_GET.args("document"), "<doc>X</doc>");
  }

  /** Test method.*/
  @Test public void fetchXml() {
    final Function func = _FETCH_DOC;
    query(func.args(DIR + "doc.xml",
      " { 'catalog': '" + CATALOG + "', 'dtd': true() }"), "<doc>X</doc>");
  }

  /** Test method.*/
  @Test public void doc() {
    final Function func = DOC;

    set(MainOptions.CATALOG, CATALOG);
    query(func.args("http://doc.xml", " { 'dtd': true(), 'trust-external': true() }"),
        "<doc>X</doc>");
    query(func.args("http://doc.xml", " { 'dtd': false(), 'trust-external': true() }"),
        "<doc>\uFFFD</doc>");
    // untrusted calls ignore the catalog
    error(func.args("http://doc.xml"), EXTERNALRESOURCE_X);
    error(func.args("http://doc.xml", " { 'dtd': true() }"), EXTERNALRESOURCE_X);
    error(func.args("urn:x:unknown"), WHICHRES_X);
  }

  /** Test method.*/
  @Test public void moduleImport() {
    set(MainOptions.CATALOG, CATALOG);
    final String imprt = "import module namespace m = 'urn:x:module' at ";
    query(imprt + "'urn:x:module'; m:f()", "module");
    query(imprt + "'CAT1:/module.xqm'; m:f()", "module");
    error(imprt + "'urn:x:unknown'; m:f()", WHICHMODFILE_X);
    query(LOAD_XQUERY_MODULE.args("urn:x:module", " { 'location-hints': 'urn:x:module' }") +
        "?functions?*?*()", "module");
    error(LOAD_XQUERY_MODULE.args("urn:x:module", " { 'location-hints': 'urn:x:unknown' }"),
        WHICHMODFILE_X);
    error(_XQUERY_EVAL.args(" \"" + imprt + "'urn:x:unknown'; m:f()\"",
        " {}", " { 'base-uri': '' }"), WHICHMODFILE_X);
  }

  /**
   * Base URIs are resolved only once.
   * @throws Exception exception
   */
  @Test public void baseUri() throws Exception {
    final String query = "static-base-uri()", uri = "http://base.xq";
    final IOFile file1 = new IOFile(sandbox(), "base1.xq");
    final IOFile file2 = new IOFile(sandbox(), "base2.xq");
    final IOFile catalog = new IOFile(sandbox(), "base.xml");
    file1.write(query);
    file2.write(query);
    // the URI of the first file is resolved to the second one
    catalog.write("<catalog xmlns='urn:oasis:names:tc:entity:xmlns:xml:catalog'>"
        + "<uri name='" + uri + "' uri='" + file1.url() + "'/>"
        + "<uri name='" + file1.url() + "' uri='" + file2.url() + "'/></catalog>");
    set(MainOptions.CATALOG, catalog.path());

    // cached queries
    final String url = file1.url();
    for(int r = 0; r < 3; r++) {
      query(_XQUERY_EVAL.args(query, " {}", " { 'base-uri': '" + uri + "' }"), url);
    }
    // inherited base URIs, resolved resources
    final String decl = "declare base-uri '" + uri + "'; ", input = " xs:anyURI('" + uri + "')";
    query(decl + _XQUERY_EVAL.args(query), url);
    query(_XQUERY_EVAL.args(input), url);
    for(final String job : new String[] {
      _JOB_EVAL.args(query, " ()", " { 'cache': true(), 'base-uri': '" + uri + "' }"),
      decl + _JOB_EVAL.args(query, " ()", " { 'cache': true() }"),
      _JOB_EVAL.args(input, " ()", " { 'cache': true() }")
    }) {
      final String id = query(job);
      query(_JOB_WAIT.args(id));
      query(_JOB_RESULT.args(id), url);
    }
    // imported modules
    try(QueryProcessor qp = new QueryProcessor("import module namespace m = 'm' at 'm.xqm'; m:f()",
        context)) {
      qp.uriResolver((path, ns, ctx) -> new IOContent(
          "module namespace m = 'm'; declare function m:f() { " + query + " };", url));
      assertEquals(url, qp.value().serialize().toString());
    }
  }

  /**
   * Resources are not accessed if a URI is resolved.
   * @throws Exception exception
   */
  @Test public void lookup() throws Exception {
    final IOFile missing = new IOFile(sandbox(), "missing.xml");
    final IOFile catalog = new IOFile(sandbox(), "lookup.xml");
    catalog.write("<catalog xmlns='urn:oasis:names:tc:entity:xmlns:xml:catalog'>"
        + "<uri name='http://missing.xml' uri='" + missing.url() + "'/></catalog>");
    set(MainOptions.CATALOG, catalog.path());
    try(QueryContext qc = new QueryContext(context)) {
      final StaticContext sc = new StaticContext(qc);
      assertEquals(missing.url(), sc.resolveDefault("http://missing.xml").url());
      assertEquals("http://unknown.xml", sc.resolveDefault("http://unknown.xml").url());
    }
  }

  /** Test method.*/
  @Test public void parseXml() {
    final Function func = PARSE_XML;

    set(MainOptions.CATALOG, CATALOG);
    query(func.args("<!DOCTYPE xml SYSTEM 'http://dtd.dtd'><doc>&amp;x;</doc>",
        " { 'dtd': true(), 'trust-external': true() }"), "<doc>X</doc>");
    query(func.args("<!DOCTYPE xml SYSTEM 'http://dtd.dtd'><doc>&amp;x;</doc>",
        " { 'dtd': false() }"), "<doc>\uFFFD</doc>");

    // untrusted calls ignore the catalog
    error(func.args("<!DOCTYPE xml SYSTEM 'http://dtd.dtd'><doc>&amp;x;</doc>"),
        EXTERNALRESOURCE_X);
    error(func.args("<!DOCTYPE xml SYSTEM 'http://dtd.dtd'><doc>&amp;x;</doc>",
        " { 'dtd': true() }"), EXTERNALRESOURCE_X);
    error(func.args("<!DOCTYPE xml SYSTEM 'http://dtd.dtd'><doc/>", " { 'intparse': true() }"),
        EXTERNALRESOURCE_X);

    set(MainOptions.CATALOG, "");
    query(OPTION + func.args("<!DOCTYPE xml SYSTEM 'http://dtd.dtd'><doc>&amp;x;</doc>",
        " { 'trust-external': true() }"), "<doc>X</doc>");
  }
}
