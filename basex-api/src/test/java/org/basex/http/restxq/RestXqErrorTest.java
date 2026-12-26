package org.basex.http.restxq;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;

import org.basex.core.cmd.Close;
import org.basex.core.cmd.CreateDB;
import org.basex.core.cmd.DropDB;
import org.junit.jupiter.api.*;

/**
 * This test contains RESTXQ errors.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class RestXqErrorTest extends RestXqTest {
  /**
   * Error annotation.
   * @throws Exception exception
   */
  @Test public void error() throws Exception {
    // catch errors
    get("F", "declare %R:path('') function m:a() { error() };" +
        "declare %R:error('*') function m:b() { 'F' };", "");
    get("F", "declare %R:path('') function m:a() { error(xs:QName('x')) };" +
        "declare %R:error('x') function m:b() { 'F' };", "");
    get("F", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('*:FORG0001') function m:b() { 'F' };", "");
    get("F", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('err:*') function m:b() { 'F' };", "");
    get("F", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('err:FORG0001') function m:b() { 'F' };", "");
    get("F", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('err:FORG0001') function m:b() { 'F' };", "");
    get("F", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('Q{http://www.w3.org/2005/xqt-errors}FORG0001')"
        + "function m:b() { 'F' };", "");
    get("F", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('Q{http://www.w3.org/2005/xqt-errors}*')"
        + "function m:b() { 'F' };", "");

    // competing error annotations
    get("1", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('err:FORG0001') function m:b() { '1' };" +
        "declare %R:error('err:*') function m:d() { '2' };" +
        "declare %R:error('*:FORG0001') function m:c() { '3' };" +
        "declare %R:error('*') function m:e() { '4' };", "");
    get("2", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('err:*') function m:d() { '2' };" +
        "declare %R:error('*:FORG0001') function m:c() { '3' };" +
        "declare %R:error('*') function m:e() { '4' };", "");
    get("3", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('err:*') function m:d() { '3' };" +
        "declare %R:error('*') function m:e() { '4' };", "");

    // duplicate error annotations
    get("F", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('*') function m:b() { 'F' };", "");
    get("F", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('err:FORG0001', 'err:FORG0002') function m:b() { 'F' };", "");
    get("F", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('*:FORG0001', '*:FORG0002') function m:b() { 'F' };", "");
    get("F", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('err:*', 'unit:*') function m:b() { 'F' };", "");
    get("F", "declare %R:path('') function m:a() { 1 + <a/> };" +
        "declare %R:error('unit:*') %R:error('err:*') function m:b() { 'F' };", "");
  }

  /**
   * Error annotations that are restricted to a path.
   * @throws Exception exception
   */
  @Test public void errorPath() throws Exception {
    final String f = "declare %R:path('/a/{$x}') function m:a($x) { 1 + <a/> };" +
        "declare %R:path('/b') function m:b() { 1 + <a/> };";
    final String c = "declare %R:path('/a/{$x}') %R:error('*') function m:c($x) { '1' };";

    // handler is only invoked for errors that are raised under its path
    get("1", f + c, "a/x");
    get(500, f + c, "b");
    // handler with a path is preferred over a global one
    final String d = "declare %R:error('*') function m:d() { '2' };";
    get("1", f + c + d, "a/x");
    get("2", f + c + d, "b");
    // path segments are bound to the handler
    get("x", f + "declare %R:path('/a/{$x}') %R:error('*') function m:c($x) { $x };", "a/x");
    // handlers for the same code do not conflict if their paths differ
    get("2", f + c + "declare %R:path('/b') %R:error('*') function m:e() { '2' };", "b");
    // handler with a path is no endpoint
    get(404, "declare %R:path('/a') %R:error('*') function m:a() { 'F' };", "a");
  }

  /**
   * Errors with error annotation.
   * @throws Exception exception
   */
  @Test public void errorErrors() throws Exception {
    // error (no appropriate error annotation)
    get(500, "declare %R:path('') function m:a() { error(xs:QName('x')) };" +
        "declare %R:error('y') function m:b() { 'F' };", "");
    // error (invalid name test)
    register("declare %R:path('') function m:a() { () };" +
        "declare %R:error('unknown:*') function m:b() { 'F' };");
    assertContains(get(500, ""), "No namespace declared for 'unknown:");
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('*:In Valid') function m:b() { 'F' };", "");
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('In Valid') function m:b() { 'F' };", "");
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('Q{http://www.w3.org/2005/xqt-errors}') function m:b() { 'F' };", "");
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('Q{{}}x') function m:b() { 'F' };", "");
    // duplicate error annotations
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('*') function m:b() { 'F' };" +
        "declare %R:error('*') function m:b() { 'F' };", "");
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('*:FORG0001') function m:b() { 'F' };" +
        "declare %R:error('*:FORG0001') function m:b() { 'F' };", "");
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('err:*') function m:b() { 'F' };" +
        "declare %R:error('err:*') function m:b() { 'F' };", "");
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('error') function m:b() { 'F' };" +
        "declare %R:error('error') function m:b() { 'F' };", "");
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('err:FORG0001') function m:b() { 'F' };" +
        "declare %R:error('Q{http://www.w3.org/2005/xqt-errors}FORG0001')"
        + "function m:b() { 'F' };", "");
    // duplicate error annotations
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('*') %R:error('*') function m:b() { 'F' };", "");
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('*', '*') function m:b() { 'F' };", "");
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('x', 'x') function m:b() { 'F' };", "");
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('err:x', 'err:x') function m:b() { 'F' };", "");
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('*:x', '*:x') function m:b() { 'F' };", "");
    get(500, "declare %R:path('') function m:a() { () };" +
        "declare %R:error('x:*', 'x:*') function m:b() { 'F' };", "");
  }

  /**
   * Response bodies raised via {@code web:error} (no error function).
   * @throws Exception exception
   */
  @Test public void errorResponse() throws Exception {
    // status is derived from the raised name; plain-text body (default)
    register("declare %R:path('') function m:a() { web:error(400, 'bad') };");
    assertEquals("bad", get(400, ""));
    // structured body, serialized as JSON
    register("declare %R:path('') function m:a() { " +
        "web:error(400, { 'code': 42 }, { 'method': 'json' }) };");
    assertEquals("{\"code\":42}", get(400, ""));
    // the output encoding only determines which characters are escaped
    register("declare %R:path('') function m:a() { web:error(400, <a>é€</a>, " +
        "{ 'method': 'xml', 'encoding': 'ISO-8859-1', 'omit-xml-declaration': true() }) };");
    assertEquals("<a>é&#x20AC;</a>", get(400, ""));
    // status codes are only derived from valid 'status' names
    get(404, "declare %R:path('') function m:a() { error(xs:QName('R:status404')) };", "");
    get(500, "declare %R:path('') function m:a() { error(xs:QName('R:status999')) };", "");
    get(500, "declare %R:path('') function m:a() { error(xs:QName('R:other')) };", "");
  }

  /**
   * Connections are aborted if an error is raised after the response has been committed.
   * @throws Exception exception
   */
  @Test public void errorCommitted() throws Exception {
    // error during evaluation
    final String f = "declare %R:path('') function m:a() { " +
        "for $i in 1 to 100000 return if($i = 100000) then error() else $i };";
    register(f);
    assertThrows(IOException.class, () -> get(200, ""));
    // error function cannot replace the response anymore
    register(f + "declare %R:error('*') function m:b() { 'F' };");
    assertThrows(IOException.class, () -> get(200, ""));
    // error during serialization
    register("declare %R:path('') %output:method('json') function m:a() { " +
        "{ 'a': string-join((1 to 100000) ! 'x'), 'b': (1, 2) } };");
    assertThrows(IOException.class, () -> get(200, ""));
  }

  /**
   * Values that cannot be bound are rejected as bad requests.
   * @throws Exception exception
   */
  @Test public void bindingError() throws Exception {
    final String f = "declare %R:path('') %R:query-param('a', '{$a}') " +
        "function m:f($a as xs:integer) { $a };";
    register(f);
    assertEquals("Query parameter 'a' must be of type xs:integer, found: \"x\".",
        get(400, "", "a", "x"));
    // the application can still handle the error
    get("caught", f + "declare %R:error('*') function m:e() { 'caught' };", "?a=x");
  }

  /**
   * Error.
   * @throws Exception exception
   */
  @Test public void errorParam() throws Exception {
    // catch errors
    get("#err:FOER0000", "declare %R:path('') function m:a() { error() };" +
        "declare %R:error('*') %R:error-param('code', '{$x}') " +
        "function m:b($x) { $x };", "");
    get("#x", "declare %R:path('') function m:a() { error(xs:QName('x')) };" +
        "declare %R:error('*') %R:error-param('code', '{$x}') " +
        "function m:b($x) { $x };", "");
    get("!!!", "declare %R:path('') function m:a() { error(xs:QName('x'), '!!!') };" +
        "declare %R:error('*') %R:error-param('description', '{$x}') " +
        "function m:b($x) { $x };", "");
  }

  /**
   * Database nodes in error values are copied before the failed query releases its locks.
   * @throws Exception exception
   */
  @Test public void errorValue() throws Exception {
    execute(new CreateDB(NAME, "<a/>"));
    execute(new Close());
    try {
      get("copied", "declare %R:path('') function m:a() { error((), '', db:get('" + NAME +
          "')/a) };declare %R:error('*') %R:error-param('value', '{$v}') " +
          "function m:b($v) { try { db:name($v) } catch * { 'copied' } };", "");
    } finally {
      execute(new DropDB(NAME));
    }
  }
}
