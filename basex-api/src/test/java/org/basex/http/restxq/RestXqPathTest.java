package org.basex.http.restxq;

import org.junit.jupiter.api.*;

/**
 * This test contains RESTXQ paths.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class RestXqPathTest extends RestXqTest {
  /**
   * Retrieves the root.
   * @throws Exception exception
   */
  @Test public void get() throws Exception {
    // root access
    get("root", "declare %R:path('') function m:f() { 'root' };", "");
    get("root", "declare %R:path('/') function m:f() { 'root' };", "");
    // explicit GET method
    get("root", "declare %R:GET %R:path('') function m:f() { 'root' };", "");
    // duplicate GET method
    get(500, "declare %R:GET %R:GET %R:path('') function m:f() { 'root' };", "");
  }

  /**
   * Retrieves paths.
   * @throws Exception exception
   */
  @Test public void getTest() throws Exception {
    get("ok", "declare %R:path('/test') function m:f() { 'ok' };", "test");
  }

  /**
   * Retrieves paths with variables.
   * @throws Exception exception
   */
  @Test public void getVariable() throws Exception {
    final String f = "declare %R:path('/var/{$x}') function m:f($x) {$x};";
    get("x", f, "var/x");
    get("y", f, "var/y");
  }

  /**
   * Retrieves paths with namespace declarations.
   * @throws Exception exception
   */
  @Test public void getVariableNS() throws Exception {
    get("z", "declare default element namespace 'X';" +
            "declare %R:path('{$x}') function m:f($x) {$x};", "z");
    get("z", "declare %R:path('{$m:x}') function m:f($m:x) {$m:x};", "z");
  }

  /**
   * Retrieves path with variables on root level.
   * @throws Exception exception
   */
  @Test public void getRootVariable() throws Exception {
    final String f = "declare %R:path('{$x}/a/b/c') function m:f($x) {$x};";
    get("x", f, "x/a/b/c");
    get(404, f, "x/a/b/d");
  }

  /**
   * Retrieves paths with typed variables.
   * @throws Exception exception
   */
  @Test public void getInteger() throws Exception {
    final String f = "declare %R:path('/{$x}') function m:f($x as xs:int) {$x};";
    get("2", f, "2");
    get(400, f, "StRiNg");
  }

  /**
   * Retrieves path with multiple variables.
   * @throws Exception exception
   */
  @Test public void getMultiply() throws Exception {
    final String f = "declare %R:path('{$x}/{$y}') function " +
        "m:f($x as xs:integer,$y as xs:integer) {$x*$y};";
    get("6", f, "2/3");
    get(400, f, "2/x");
  }

  /**
   * Retrieves path with encoded URI.
   * @throws Exception exception
   */
  @Test public void getEncodedURI() throws Exception {
    get("1", "declare %R:path('%7b') function m:f() {1};", "%7b");
    get("1", "declare %R:path('%7b') function m:f() {1};", "%7B");
    get("1", "declare %R:path('%7B') function m:f() {1};", "%7b");
    get("1", "declare %R:path('%7C') function m:f() {1};", "%7C");
    get("1", "declare %R:path('+') function m:f() {1};", "+");
    get("1", "declare %R:path(' ') function m:f() {1};", "%20");
    get("1", "declare %R:path('%2b') function m:f() {1};", "+");
    get("1", "declare %R:path('%20') function m:f() {1};", "%20");
    get(500, "declare %R:path('%F') function m:f() {1};", "");
    get(500, "declare %R:path('%') function m:f() {1};", "");
  }

  /**
   * Checks if undeclared functions are reported.
   * @throws Exception exception
   */
  @Test public void unknownFunction() throws Exception {
    get(500, "declare %R:path('') function m:f() { m:foo() };", "");
  }

  /**
   * {@code %path} annotation.
   * @throws Exception exception
   */
  @Test public void pathAnn() throws Exception {
    // correct syntax
    get(200, "declare %R:path('') function m:f() {()};", "");
    // no path annotation
    get(500, "declare %R:GET function m:f() {()};", "");
    // no path argument
    get(500, "declare %R:path function m:f() {()};", "");
    // empty path argument
    get(500, "declare %R:path() function m:f() {()};", "");
    // two path arguments
    get(500, "declare %R:path('a', 'b') function m:f() {()};", "a");
    // path not found
    get(404, "declare %R:path('') function m:f() { 1 };", "X");
    get(404, "declare %R:path('a') function m:f() { 1 };", "");
  }

  /**
   * Multiple {@code %path} annotations.
   * @throws Exception exception
   */
  @Test public void pathAnns() throws Exception {
    // a function is addressed by each of its paths
    final String f = "declare %R:path('a') %R:path('b') function m:f() { 'x' };";
    get("x", f, "a");
    get("x", f, "b");
    get(404, f, "c");
    // a service can cover its root and its sub-paths with a single function
    final String g = "declare %R:path('/p') %R:path('/p/{$x=.*}') " +
        "function m:f($x as xs:string?) { $x otherwise 'root' };";
    get("root", g, "p");
    get("a/b", g, "p/a/b");
    // the same variable may be declared by several path templates
    final String h = "declare %R:path('/q/{$x}') %R:path('/q/{$x}/{$y}') " +
        "function m:f($x, $y as xs:string?) { $x || ($y otherwise '') };";
    get("a", h, "q/a");
    get("ab", h, "q/a/b");
    // the more specific path is chosen
    get("2", "declare %R:path('/{$x}') %R:path('/s') function m:f($x as xs:string?) " +
        "{ if(exists($x)) then 1 else 2 };", "s");
    // identical paths are rejected, regardless of how they are written
    get(500, "declare %R:path('/t') %R:path('/t') function m:f() { 1 };", "t");
    get(500, "declare %R:path('t') %R:path('/t') function m:f() { 1 };", "t");
    get(500, "declare %R:path('%7b') %R:path('{{') function m:f() { 1 };", "t");
    get(500, "declare %R:path('{$a}') %R:path('{$b}') function m:f($a, $b) { 1 };", "t");
    // the same collision is only detected at request time if two functions are involved
    get(500, "declare %R:path('/{$a}/t') function m:f($a) { 1 };" +
        "declare %R:path('/{$b}/t') function m:g($b) { 2 };", "x/t");
    // identical paths of different functions are legal if their methods differ
    get("1", "declare %R:GET %R:path('/t') function m:f() { 1 };" +
        "declare %R:POST %R:path('/t') function m:g() { 2 };", "t");
    // variables of unmatched templates must be optional
    final String u = "declare %R:path('/u') %R:path('/u/{$x}') ";
    get(400, u + "function m:f($x as xs:string) { $x };", "u");
    get(400, u + "function m:f($x as xs:string+) { $x };", "u");
    // only the path that leaves the variable unbound fails
    get("a", u + "function m:f($x as xs:string) { $x };", "u/a");
    // untyped arguments and optional types are fine
    get("", u + "function m:f($x) { $x };", "u");
    get("", u + "function m:f($x as xs:string?) { $x };", "u");
    // a variable that all templates bind may be mandatory
    get("a", "declare %R:path('/u/{$x}') %R:path('/u/{$x}/e') function m:f($x as xs:string) " +
        "{ $x };", "u/a");
    // variable in template missing
    get(500, "declare %R:path('/v') %R:path('/v/{$x}') function m:f() { 1 };", "v");
  }

  /**
   * {@code %path} segments.
   * @throws Exception exception
   */
  @Test public void pathVar() throws Exception {
    // correct syntax
    get("1", "declare %R:path('{$x}') function m:f($x) {$x};", "1");
    // invalid variable definitions
    get(500, "declare %R:path('{a}') function m:f() {()};", "a");
    get(500, "declare %R:path('{ $a }') function m:f() {()};", "a");
    // invalid variable name
    get(500, "declare %R:path('{$x::x}') function m:f() {()};", "a");
    get(500, "declare %R:path('{$x x}') function m:f() {()};", "a");
    // missing argument
    get(500, "declare %R:path('{$x}') function m:f() {()};", "a");
    // variable in template specified twice
    get(500, "declare %R:path('{$x}/{$x}') function m:f($x) {()};", "a");
    // variable in template missing
    get(500, "declare %R:path('') function m:f($x) {()};", "");
    // variable must inherit xs:anyAtomicType
    get(400, "declare %R:path('{$x}') function m:f($x as node()) {$x};", "1");
  }

  /**
   * Paths with regular expressions.
   * @throws Exception exception
   */
  @Test public void regex() throws Exception {
    get("a/b/c", "declare %R:path('p/{$x=.+}') function m:f($x) { $x };", "p/a/b/c");
    get("123", "declare %R:path('p/{$x=[0-9]+}') function m:f($x) { $x };", "p/123");
    get(404, "declare %R:path('p/{$x=[0-9]+}') function m:f($x) { $x };", "p/123a");
    get("3ab12",
        "declare %R:path('{$a=\\d+}{$b=\\w+}{$c=\\d}') " +
            "function m:f($a, $b, $c) { $c || $b || $a };", "12ab3");
    get(404,
        "declare %R:path('{$a=\\d+}{$b=\\w+}{$c=\\d}') " +
            "function m:f($a, $b, $c) { $c || $b || $a };", "12ab3x");

    get("2",
        "declare %R:path('{$p=.+}') function m:f1($p) { 1 }; " +
            "declare %R:path('{$p=.+}/x') function m:f2($p) { 2 };", "1/x");
    get("1",
        "declare %R:path('{$p=.+}') function m:f1($p) { 1 }; " +
            "declare %R:path('{$p=.+}/x') function m:f2($p) { 2 };", "1");
  }

  /**
   * Various annotations.
   * @throws Exception exception
   */
  @Test public void various() throws Exception {
    // correct syntax
    get("x", "declare %R:path('') function m:f() { 'x' };", "");
    // invalid annotation
    get(500, "declare %R:path('') %R:xyz function m:f() { 'x' };", "");
  }

  /**
   * Prefixed path variable whose URI is the default element namespace.
   * @throws Exception exception
   */
  @Test public void prefixedVariable() throws Exception {
    get("x", "declare default element namespace 'U'; declare namespace p = 'U';" +
        "declare %R:path('v/{$p:a}') function m:f($p:a) { $p:a };", "v/x");
  }

  /**
   * Path variables in the WADL description.
   * @throws Exception exception
   */
  @Test public void wadl() throws Exception {
    get("x xs:integer id xs:string?", "declare %R:path('w/{ $x = [0-9]+ }') " +
        "%R:query-param('id', '{$y}') function m:f($x as xs:integer, $y as xs:string?) {" +
        "  string-join(rest:wadl()//*:param ! `{ @name } { @type }`, ' ') };", "w/1");
    // media type of a function that returns a map
    get("application/json", "declare %R:path('w') function m:f() as map(*) {" +
        "  { 'a': 1 } };" +
        "declare %R:path('x') function m:g() {" +
        "  string(rest:wadl()//*:resource[@path = 'w']//@mediaType) };", "x");
  }
}
