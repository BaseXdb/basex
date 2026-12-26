package org.basex.http.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.net.http.*;

import org.basex.core.*;
import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.query.func.*;
import org.basex.util.http.*;
import org.basex.util.http.MediaType;
import org.junit.jupiter.api.*;

/**
 * This class tests the embedded REST API and the GET method.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class RESTGetTest extends RESTTest {
  /**
   * Run queries.
   * @throws Exception exception
   */
  @Test public void queries() throws Exception {
    get("1", "", "query", 1);
    get("a,b", "", "query", "string-join(('a','b'),',')");
  }

  /**
   * List databases.
   * @throws Exception exception
   */
  @Test public void databases() throws Exception {
    final String result = get(200, "");
    query(result + " ! name()", "databases");
    query(result + " ! namespace-uri()", "http://basex.org/rest");
    query(result + "/node()", "");

    put(null, NAME);
    query(get(200, "") + "/*/text()", NAME);
    delete(200, NAME);
  }

  /**
   * List resources.
   * @throws Exception exception
   */
  @Test public void resources() throws Exception {
    final String xml = NAME + ".xml", bin = "binary.data", value = "data.xquery";
    put(null, NAME);
    put(new ArrayInput("<a/>"), NAME + '/' + xml);
    send(201, Method.PUT.name(), new ArrayInput("XXX"),
        MediaType.APPLICATION_OCTET_STREAM, NAME + '/' + bin);
    get(200, "", "query", Function._DB_PUT_VALUE.args(NAME, "DATA", value));

    query(get(200, NAME) + "/*/text() => sort()", xml + "\n" + bin + "\n" + value);
    get("<a/>", NAME + '/' + xml);
    get("XXX", NAME + '/' + bin);
    get("DATA", NAME + '/' + value);

    delete(200, NAME);
  }

  /**
   * GET Test.
   * @throws Exception exception
   */
  @Test public void input() throws Exception {
    get("<a/>", "", "query", ".", "context", "<a/>");
    get(500, "", "query", ".", "context", "<");

    get("<a/>\n<b/>", "", "query", ".", "context", "<a/>", "context", "<b/>");
  }

  /**
   * Binding.
   * @throws IOException I/O exception
   */
  @Test public void bind() throws IOException {
    get("123", "", "x", 123, "query",
        "declare variable $x as xs:integer external; $x");
    get("124", "", "x", 123, "query",
        "declare variable $x as xs:integer external; $x + 1");
    get("6", "", "a", 1, "b", 2, "c", 3, "query",
        "declare variable $a as xs:integer external;"
        + "declare variable $b as xs:integer external;"
        + "declare variable $c as xs:integer external; $a * $b * $c");

    get("1000", "", "x", 123, "x", 877, "query",
        "declare variable $x as xs:integer* external; sum($x)");
  }

  /**
   * Errors.
   * @throws Exception exception
   */
  @Test public void errors() throws Exception {
    get(500, "", "query", "(");
    get(400, "", "query", "()", "method", "xxx");
    // response has already been committed: connection is aborted
    assertThrows(IOException.class, () -> get(200, "", "query",
        "for $i in 1 to 100000 return if($i = 100000) then error() else $i"));
  }

  /**
   * Content type.
   * @throws Exception exception
   */
  @Test public void contentType() throws Exception {
    check(MediaType.APPLICATION_XML, "?query=1");
    check(MediaType.TEXT_PLAIN, "?command=info");

    check(MediaType.APPLICATION_XML, "?query=1&method=xml");
    check(MediaType.TEXT_HTML, "?query=1&method=xhtml");
    check(MediaType.TEXT_HTML, "?query=1&method=html");
    check(MediaType.TEXT_PLAIN, "?query=1&method=text");
    check(MediaType.APPLICATION_JSON, "?query=1&method=json");

    check(MediaType.APPLICATION_OCTET_STREAM, "?query=1&media-type=application/octet-stream");
    check(MediaType.APPLICATION_XML, "?query=1&media-type=application/xml");
    check(MediaType.TEXT_HTML, "?query=1&media-type=text/html");
    check(new MediaType("xxx"), "?query=1&media-type=xxx");
  }

  /**
   * Executes the specified GET request and checks the media type of the response.
   * @param type expected media type
   * @param query request
   * @throws IOException I/O exception
   */
  private static void check(final MediaType type, final String query) throws IOException {
    final HttpHeaders headers = new IOUrl(REST_ROOT + query).response().headers();
    final MediaType mt = new MediaType(headers.firstValue("Content-Type").get());
    if(!mt.is(type)) fail("Wrong media type: " + mt + " returned, " + type + " expected.");
  }

  /**
   * Specify options.
   * @throws IOException I/O exception
   */
  @Test public void queryOption() throws IOException {
    get("1", "", "query", "1", MainOptions.QUERYINFO.name(), true);
  }

  /**
   * Specify a server file.
   * @throws IOException I/O exception
   */
  @Test public void runOption() throws IOException {
    final String path = context.soptions.get(StaticOptions.WEBPATH);

    new IOFile(path, "query.xq").write("1");
    get("1", "", "run", "query.xq");
    get("1", "", "run", "query");

    new IOFile(path, "script.bxs").write("xquery 2");
    get("2", "", "run", "script.bxs");
    get("2", "", "run", "script");

    new IOFile(path, "script.bxs").write("xquery 3\nxquery 4");
    get("34", "", "run", "script.bxs");

    new IOFile(path, "script.bxs").write("<commands><xquery>5</xquery></commands>");
    get("5", "", "run", "script.bxs");

    new IOFile(path, "script.bxs").write("<set option='maxlen'>123</set>");
    get(200, "", "run", "script.bxs");

    get(404, "", "run", "unknown.abc");

    new IOFile(path, "script.bxs").write("<set option='unknown'>123</set>");
    get(500, "", "run", "script.bxs");

    // files in a sibling directory with the same prefix are rejected
    final IOFile root = context.soptions.restPath();
    final IOFile sibling = new IOFile(root.parent(), root.name() + "2");
    try {
      new IOFile(sibling, "query.xq").write("'" + sibling + "'");
      get(404, "", "run", "../" + sibling.name() + "/query.xq");
    } finally {
      sibling.delete();
    }
  }
}
