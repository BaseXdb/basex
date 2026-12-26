package org.basex.http.restxq;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.util.http.HTTPText;
import org.basex.util.http.MediaType;
import org.junit.jupiter.api.*;

/**
 * This test contains RESTXQ filters.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class RestXqFilterTest extends RestXqTest {
  /**
   * {@code %consumes} annotation.
   * @throws Exception exception
   */
  @Test public void consumes() throws Exception {
    get(415, "declare %R:path('') %R:consumes('text/plain') function m:f() { 1 };", "");
    get("1", "declare %R:path('') %R:consumes('*/*') function m:f() { 1 };", "");
    get(415, "declare %R:path('') %R:consumes('text/plain;bla=blu') function m:f() { 1 };", "");
  }

  /**
   * {@code %consumes} annotation.
   * @throws Exception exception
   */
  @Test public void consumesMultiple() throws Exception {
    get("1", "declare %R:path('') %R:consumes('text/plain', '*/*') function m:f() { 1 };", "");
    get("1", "declare %R:path('') %R:consumes('text/plain') %R:consumes('*/*')"
        + "function m:f() { 1 };", "");
    get("2", "declare %R:path('') %R:consumes('text/plain') function m:f() { 1 };"
        + "declare %R:path('') %R:consumes('*/*') function m:g() { 2 };", "");
  }

  /**
   * {@code %consumes} annotation.
   * @throws Exception exception
   */
  @Test public void consumesError() throws Exception {
    get(415, "declare %R:path('') %R:consumes('X') function m:f() { 1 };", "");
  }

  /**
   * Content types that are not consumed by an existing path.
   * @throws Exception exception
   */
  @Test public void unsupportedType() throws Exception {
    register("declare %R:POST %R:path('') %R:consumes('application/xml') function m:f() { 1 };");
    assertEquals("Unsupported content type: text/plain. Supported: application/xml.",
        post(415, "x", MediaType.TEXT_PLAIN, ""));
    assertEquals("Missing content type. Supported: application/xml.",
        send(415, "POST", null, null, ""));
    assertEquals("1", post("<x/>", MediaType.APPLICATION_XML, ""));
  }

  /**
   * Media types that are not produced by an existing path.
   * @throws Exception exception
   */
  @Test public void notAcceptable() throws Exception {
    register("declare %R:path('') %R:produces('application/xml') function m:f() { 1 };");
    assertEquals("No acceptable media type. Supported: application/xml.",
        send(406, "GET", null, null, Map.of("Accept", "image/png"), ""));
    send(200, "GET", null, null, Map.of("Accept", "application/xml"), "");
  }

  /**
   * {@code %produces} annotation.
   * @throws Exception exception
   */
  @Test public void produces() throws Exception {
    get("1", "declare %R:path('') %R:produces('text/plain') function m:f() { 1 };", "");
    get("1", "declare %R:path('') %R:produces('*/*') function m:f() { 1 };", "");
    get("1", "declare %R:path('') %R:produces('text/plain;bla=blu') function m:f() { 1 };", "");
  }

  /**
   * {@code %produces} annotation.
   * @throws Exception exception
   */
  @Test public void producesMultiple() throws Exception {
    get("1", "declare %R:path('') %R:produces('text/plain', '*/*') function m:f() { 1 };", "");
    get("1", "declare %R:path('') %R:produces('text/plain') %R:produces('*/*') " +
            "function m:f() { 1 };", "");
  }

  /**
   * Invalid quality factors.
   * @throws Exception exception
   */
  @Test public void qualityFactor() throws Exception {
    register("declare %R:path('') %R:produces('text/plain;qs=5') function m:f() { 1 };");
    assertContains(get(500, ""), "Quality factor must be in the range 0-1: qs=5.");
    register("declare %R:path('') %R:produces('text/plain;qs=x') function m:f() { 1 };");
    assertContains(get(500, ""), "Quality factor must be in the range 0-1: qs=x.");
  }

  /**
   * Content types derived from the result.
   * @throws Exception exception
   */
  @Test public void contentType() throws Exception {
    contentType(MediaType.APPLICATION_XML, "", "<x/>");
    contentType(MediaType.APPLICATION_XML, "", "document { comment { }, <x/> }");
    contentType(MediaType.APPLICATION_XML, "", "<R:response/>, <x/>");
    contentType(MediaType.APPLICATION_XML, "%output:method('adaptive')", "<x/>");
    contentType(MediaType.APPLICATION_XML, "%output:method('xml')", "1");
    contentType(MediaType.TEXT_PLAIN, "", "1");
    contentType(MediaType.TEXT_PLAIN, "", "<x/>, <y/>");
    contentType(MediaType.TEXT_PLAIN, "", "document { <x/>, <y/> }");
    contentType(MediaType.TEXT_PLAIN, "", "attribute a { }");
    contentType(MediaType.APPLICATION_JSON, "", "{ 'a': 1 }");
    contentType(MediaType.APPLICATION_JSON, "%R:produces('application/json')", "{ 'a': 1 }");
    contentType(MediaType.APPLICATION_JSON, "", "<R:response/>, { 'a': 1 }");
    contentType(MediaType.TEXT_PLAIN, "", "{ 'a': 1 }, { 'a': 2 }");
    contentType(MediaType.TEXT_PLAIN, "%output:method('adaptive')", "{ 'a': 1 }");
    contentType(MediaType.TEXT_PLAIN, "%output:media-type('text/plain')", "{ 'a': 1 }");
    contentType(MediaType.TEXT_PLAIN, "%output:typed('yes')", "{ 'a': (1, 2) }");
    contentType(new MediaType("application/x+json"), "%output:media-type('application/x+json')",
        "{ 'a': 1 }");
    contentType(MediaType.TEXT_PLAIN, "%output:method('adaptive')", "xs:base64Binary('AA==')");
    contentType(MediaType.APPLICATION_OCTET_STREAM, "", "xs:base64Binary('AA==')");
    contentType(MediaType.TEXT_HTML, "%output:media-type('text/html')", "1");
    contentType(null, "", "()");
    // results of unknown size
    contentType(MediaType.TEXT_PLAIN, "", "(1 to 2) ! <x/>[random:double() < 2]");
    contentType(MediaType.APPLICATION_XML, "", "(1 to 2)[. = 1] ! <x/>");
  }

  /**
   * Maps and arrays are output as JSON.
   * @throws Exception exception
   */
  @Test public void json() throws Exception {
    final String f = "declare %R:path('') function m:f() ";
    get("{\"a\":true}", f + "{ { 'a': true() } };", "");
    get("[1,null]", f + "{ [ 1, () ] };", "");
    // result of unknown size
    get("{\"a\":1}", f + "{ (1 to 2)[. = 1] ! { 'a': . } };", "");

    // several items, other media types: unchanged
    final String map = "{\"a\":true()}";
    get(map + '\n' + map, f + "{ (1 to 3)[. < 3] ! { 'a': true() } };", "");
    final String header = "{ <R:response><http:response><http:header name='Content-Type' " +
        "value='TYPE'/></http:response></R:response>, { 'a': true() } };";
    get("{\"a\":true}", f + header.replace("TYPE", "application/json"), "");
    get(map, f + header.replace("TYPE", "text/plain"), "");

    // values that are rejected by JSON: no truncated response
    get(500, f + "{ { 'a': (1, 2) } };", "");
    get(500, f + "{ { 'a': string-join((1 to 100000) ! 'x'), 'b': (1, 2) } };", "");

    // both directions
    post("{\"name\":\"A\",\"age\":5}",
        "declare record m:person(name as xs:string, age as xs:integer);" +
        "declare %R:POST('{$p}') %R:path('') function m:add($p as m:person) as m:person { $p };",
        "", "{ \"name\": \"A\", \"age\": 5 }", MediaType.APPLICATION_JSON);
  }

  /**
   * Registers a function and checks the content type of its response.
   * @param expected expected media type (can be {@code null})
   * @param anns annotations
   * @param result function body
   * @throws Exception exception
   */
  private static void contentType(final MediaType expected, final String anns,
      final String result) throws Exception {
    get(200, "declare %R:path('') " + anns + " function m:f() { " + result + " };", "");
    final String type = header(HTTPText.CONTENT_TYPE);
    assertEquals(expected != null ? expected.type() : null,
        type != null ? new MediaType(type).type() : null, result);
  }

  /**
   * {@code <restxq:response/>} elements.
   * @throws Exception exception
   */
  @Test public void response() throws Exception {
    get("1", "declare %R:path('') function m:f() { <R:response/>, 1 };", "");
    get("<R:R xmlns:R=\"http://exquery.org/ns/restxq\"/>", "declare %R:path('')" +
        "function m:f() { <R:R/> };", "");
    get(200, "declare %R:path('') function m:f() { " +
        "<R:response><http:response/></R:response> };", "");
    get(200, "declare %R:path('') function m:f() { " +
        "<R:response><http:response status='200'/></R:response> };", "");
    get("OK", "declare %R:path('') function m:f() { " +
        "<R:response><http:response status='200' message='OK'/></R:response>, 'OK'};", "");
    get(200, "declare %R:path('') function m:f() { " +
        "<R:response><http:response stat='404' href='x' version='1.1'/></R:response> };", "");
  }

  /**
   * Erroneous {@code <restxq:response/>} elements.
   * @throws Exception exception
   */
  @Test public void responseError() throws Exception {
    get(500, "declare %R:path('') function m:f() { " +
        "<R:response abc='x'/> };", "");
    get(500, "declare %R:path('') function m:f() { " +
        "<R:response>X</R:response> };", "");
    get(500, "declare %R:path('') function m:f() { " +
        "<R:response><X/></R:response> };", "");
    get(500, "declare %R:path('') function m:f() { " +
        "<R:response><http:response>X</http:response></R:response> };", "");
  }

  /**
   * Status codes of {@code <http:response/>} elements.
   * @throws Exception exception
   */
  @Test public void responseStatus() throws Exception {
    final String f = "declare %R:path('') function m:f() { " +
        "<R:response><http:response status='CODE'/></R:response> };";
    get(200, f.replace("CODE", "200"), "");
    get(599, f.replace("CODE", "599"), "");
    // invalid status codes are rejected as in web:error
    register(f.replace("CODE", "abc"));
    assertContains(get(500, ""), "Invalid status code: abc");
    register(f.replace("CODE", "99"));
    assertContains(get(500, ""), "Invalid status code: 99");
    register(f.replace("CODE", "600"));
    assertContains(get(500, ""), "Invalid status code: 600");
  }
}
