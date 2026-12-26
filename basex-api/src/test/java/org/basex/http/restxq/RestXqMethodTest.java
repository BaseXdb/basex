package org.basex.http.restxq;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;

import org.basex.core.*;
import org.basex.http.*;
import org.basex.io.in.*;
import org.basex.util.http.MediaType;
import org.junit.jupiter.api.*;

/**
 * This test contains RESTXQ methods.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class RestXqMethodTest extends RestXqTest {
  /**
   * {@code %POST} method.
   * @throws Exception exception
   */
  @Test public void post() throws Exception {
    // text
    String f = "declare %R:POST('{$x}') %R:path('') function m:f($x) { $x };";
    post(f, "12", "12", MediaType.TEXT_PLAIN);
    post(f, "<x>A</x>", "<x>A</x>", MediaType.APPLICATION_XML);
    // XML bodies are parsed with the options of the server
    final MainOptions mopts = HTTPContext.get().context().options;
    mopts.set(MainOptions.STRIPWS, true);
    try {
      post(f, "<x/>", "<x> </x>", MediaType.APPLICATION_XML);
    } finally {
      mopts.set(MainOptions.STRIPWS, false);
    }
    // json
    f = "declare %R:POST('{$x}') %R:path('') function m:f($x) { $x/json/* };";
    post(f, "<A>B</A>", "{ \"A\":\"B\" }", MediaType.APPLICATION_JSON);
    // csv
    f = "declare %R:POST('{$x}') %R:path('') function m:f($x) { $x/csv/*/* };";
    post(f, "<entry>A</entry>", "A", MediaType.TEXT_CSV);
    // binary
    f = "declare %R:POST('{$x}') %R:path('') function m:f($x) { $x };";
    post(f, "AAA", "AAA", MediaType.APPLICATION_OCTET_STREAM);
    post(f, "AAA", "AAA", new MediaType("whatever/type"));
  }

  /**
   * {@code %QUERY} method.
   * @throws Exception exception
   */
  @Test public void query() throws Exception {
    // QUERY method with body
    register("declare %R:QUERY('{$b}') %R:path('') function m:f($b) { $b };");
    assertEquals("12", send(200, "QUERY", new ArrayInput("12"), MediaType.TEXT_PLAIN, ""));
    // QUERY method without body
    register("declare %R:QUERY %R:path('') function m:f() { 'x' };");
    assertEquals("x", send(200, "QUERY", null, null, ""));
  }

  /**
   * Custom method.
   * @throws Exception exception */
  @Test public void method() throws Exception {
    // standard HTTP method without body
    get("x", "declare %R:method('GET') %R:path('') function m:f() { 'x' };", "");
    // standard HTTP method specified twice
    get(500, "declare %R:method('GET') %R:GET %R:path('') function m:f() { 'x' };", "");
    // standard HTTP method without body, body provided in request
    get(500, "declare %R:method('GET', '{$b}') %R:path('') function m:f($b) { $b };", "");
    // standard HTTP method with body, body provided in request
    post("declare %R:method('POST', '{$b}') %R:path('') function m:f($b) { $b };", "12", "12",
        MediaType.TEXT_PLAIN);

    // ignore case
    get("x", "declare %R:method('get') %R:path('') function m:f() { 'x' };", "");
    get(500, "declare %R:method('get') declare %R:method('GET') %R:path('') "
        + "function m:f() { 'x' };", "");

    // custom HTTP method without body
    register("declare %R:method('RETRIEVE') %R:path('') function m:f() { 'x' };");
    assertEquals("x", send(200, "RETRIEVE", null, null, ""));

    // custom HTTP method with body
    register("declare %R:method('RETRIEVE', '{$b}') %R:path('') function m:f($b) { $b };");
    assertEquals("12", send(200, "RETRIEVE", new ArrayInput("12"), MediaType.TEXT_PLAIN, ""));

    // custom HTTP method specified twice
    register("declare %R:method('RETRIEVE') %R:method('RETRIEVE') %R:path('') "
        + "function m:f() { 'x' };");
    send(500, "RETRIEVE", null, null, "");
  }

  /**
   * Method annotations.
   * @throws Exception exception
   */
  @Test public void methodAgnostic() throws Exception {
    // function with method annotation is preferred
    register("declare %R:GET %R:path('') function m:f() { 'get' }; "
        + "declare %R:path('') function m:g() { 'any' };");
    get("get", "");
    assertEquals("any", send(200, "RETRIEVE", null, null, ""));

    // more specific path is preferred
    register("declare %R:GET %R:path('{$x}') function m:f($x) { 'get' }; "
        + "declare %R:path('a') function m:g() { 'any' };");
    get("any", "a");
  }

  /**
   * Methods that are not supported by an existing path.
   * @throws Exception exception
   */
  @Test public void methodNotAllowed() throws Exception {
    // the path is addressed by another method
    register("declare %R:GET %R:path('') function m:f() { 'x' };");
    assertEquals("Method not allowed: POST. Supported: GET, HEAD, OPTIONS.",
        post(405, "", MediaType.TEXT_PLAIN, ""));
    assertEquals("GET, HEAD, OPTIONS", header("Allow"));
    send(405, "RETRIEVE", null, null, "");
    // HEAD requests are answered by GET functions
    register("declare %R:POST %R:path('') function m:f() { 'x' };");
    head(405, "");
    assertEquals("OPTIONS, POST", header("Allow"));
    // a method-agnostic function accepts all methods
    register("declare %R:path('') function m:f() { 'x' };");
    assertEquals("x", send(200, "RETRIEVE", null, null, ""));
    // an unknown path is not found
    register("declare %R:GET %R:path('a') function m:f() { 'x' };");
    post(404, "", MediaType.TEXT_PLAIN, "");
  }

  /**
   * {@code %HEAD} method.
   * @throws Exception exception
   */
  @Test public void head() throws Exception {
    // correct return type
    head("declare %R:HEAD %R:path('') function m:f() { <R:response/> };");
    head("declare %R:HEAD %R:path('') function m:f() as element(R:response) { <R:response/> };");
    // wrong type
    headError("declare %R:HEAD %R:path('') function m:f() {};");
    headError("declare %R:HEAD %R:path('') function m:f() { <response/> };");
    headError("declare %R:HEAD %R:path('') function m:f() as element(R:response)* {};");

    // correct return type
    head("declare %R:GET %R:path('') function m:f() { () };");
    head("declare %R:GET %R:path('') function m:f() { 1 to 5 };");

    // GET function is preferred to method-agnostic function
    register("declare %R:GET %R:path('a') function m:f() { 'x' }; "
        + "declare %R:path('{$p=.+}') function m:g($p) { "
        + "  <R:response><http:response status='404'/></R:response> };");
    head(200, "a");
  }

  /**
   * {@code %OPTIONS} method.
   * @throws Exception exception
   */
  @Test public void options() throws Exception {
    options("declare %R:OPTIONS %R:path('') function m:f() {};", "");
    options("declare %R:OPTIONS %R:path('') function m:f() { 1 };", "1");

    options("declare %R:GET %R:path('') function m:f() { <R:response/> };", "");

    // method-agnostic functions must not be triggered by OPTIONS requests (preflight, admin)
    options("declare %R:path('') function m:f() { 'secret' };", "");
    assertEquals("DELETE, GET, HEAD, OPTIONS, PATCH, POST, PUT, QUERY", header("Allow"));

    // supported methods of the requested path
    register("declare %R:GET %R:path('a') function m:f() { 'x' }; "
        + "declare %R:POST %R:path('a') function m:g() { 'x' };");
    options("a");
    assertEquals("GET, HEAD, OPTIONS, POST", header("Allow"));
    // unknown path is not found
    send(404, "OPTIONS", null, null, "b");
  }

  /**
   * A method-agnostic {@code %perm:check} must still guard an explicit {@code %OPTIONS} function.
   * @throws Exception exception
   */
  @Test public void optionsPermissionCheck() throws Exception {
    register("declare namespace P = 'http://basex.org/modules/perm'; "
        + "declare %P:check('') function m:c() as element(R:response) { "
        + "  <R:response><http:response status='403'/></R:response> }; "
        + "declare %R:OPTIONS %R:path('') function m:f() { 'secret' };");
    send(403, "OPTIONS", null, null, "");
  }

  /**
   * Executes the specified OPTIONS request and tests the result.
   * @param function function to test
   * @param exp expected result
   * @throws IOException I/O exception
   */
  private static void options(final String function, final String exp) throws IOException {
    register(function);
    assertEquals(exp, options(""));
  }

  /**
   * Executes the specified OPTIONS request and tests the result.
   * @param function function to test
   * @param exp expected result
   * @param request request body
   * @param type media type
   * @throws IOException I/O exception
   */
  private static void post(final String function, final String exp, final String request,
      final MediaType type) throws IOException {
    register(function);
    assertEquals(exp, post(request, type, ""));
  }

  /**
   * Executes the specified HEAD request and tests the result.
   * @param function function to test
   * @throws Exception exception
   */
  private static void head(final String function) throws Exception {
    register(function);
    assertEquals("", head(200, ""));
  }

  /**
   * Executes the specified HEAD request and tests for an error.
   * @param function function to test
   * @throws Exception exception
   */
  private static void headError(final String function) throws Exception {
    register(function);
    head(500, "");
  }
}
