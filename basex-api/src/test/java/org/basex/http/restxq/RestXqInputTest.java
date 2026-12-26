package org.basex.http.restxq;

import static org.junit.jupiter.api.Assertions.*;

import org.basex.util.http.MediaType;
import org.junit.jupiter.api.*;

/**
 * This test contains RESTXQ filters.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class RestXqInputTest extends RestXqTest {
  /**
   * JSON: {@code %input} annotation.
   * @throws Exception exception
   */
  @Test public void jsonInput() throws Exception {
    post("<A__B/>", "declare %R:POST('{$x}') %R:path('') %input:json('lax=no') "
        + "function m:f($x) {$x/*/*};", "", "{ \"A_B\": \"\" }", MediaType.APPLICATION_JSON);
    post("<A_B/>", "declare %R:POST('{$x}') %R:path('') %input:json('lax=true') "
        + "function m:f($x) {$x/*/*};", "", "{ \"A_B\": \"\" }", MediaType.APPLICATION_JSON);
  }

  /**
   * JSON: {@code input} option declaration.
   * @throws Exception exception
   */
  @Test public void jsonOption() throws Exception {
    post("x", "declare option input:json 'format=w3'; "
        + "declare %R:POST('{$x}') %R:path('') function m:f($x) {$x?a};", "",
        "{ \"a\": \"x\" }", MediaType.APPLICATION_JSON);
    post("<A_B/>", "declare option input:json 'format=w3'; "
        + "declare %R:POST('{$x}') %R:path('') %input:json('format=direct,lax=true') "
        + "function m:f($x) {$x/*/*};", "", "{ \"A_B\": \"\" }", MediaType.APPLICATION_JSON);
  }

  /**
   * JSON: content-type parameters.
   * @throws Exception exception
   */
  @Test public void jsonContentType() throws Exception {
    post("<A__B/>", "declare %R:POST('{$x}') %R:path('') function m:f($x) {$x/*/*};", "",
        "{ \"A_B\": \"\" }",
        new MediaType(MediaType.APPLICATION_JSON + ";lax=false"));
    post("<A_B/>", "declare %R:POST('{$x}') %R:path('') function m:f($x) {$x/*/*};", "",
        "{ \"A_B\": \"\" }", new MediaType(MediaType.APPLICATION_JSON + ";lax=yes"));
  }

  /**
   * JSON.
   * @throws Exception exception
   */
  @Test public void json() throws Exception {
    post("<A__B/>", "declare %R:POST('{$x}') %R:path('') function m:f($x) {$x/*/*};", "",
        "{ \"A_B\": \"\" }", MediaType.APPLICATION_JSON);
  }

  /**
   * JSON: conversion to maps and arrays, derived from the type of the body variable.
   * @throws Exception exception
   */
  @Test public void jsonTyped() throws Exception {
    final String f = "declare %R:POST('{$x}') %R:path('') ";
    final MediaType json = MediaType.APPLICATION_JSON;
    post("x", f + "function m:f($x as map(*)) { $x?a };", "", "{ \"a\": \"x\" }", json);
    post("2", f + "function m:f($x as array(*)) { array:size($x) };", "", "[ 1, 2 ]", json);
    post("2", f + "function m:f($x as (map(*) | array(*))) { array:size($x) };", "",
        "[ 1, 2 ]", json);

    // records: integers are accepted
    final String record = "declare record m:person(name as xs:string, age as xs:integer);" + f;
    post("6", record + "function m:f($x as m:person) { $x?age + 1 };", "",
        "{ \"name\": \"A\", \"age\": 5 }", json);
    post(400, "{ \"name\": \"A\", \"age\": \"5\" }", json, "");

    // empty input
    post("true", f + "function m:f($x as map(*)?) { empty($x) };", "", "null", json);
    assertEquals("true", post("", json, ""));
    register(f + "function m:f($x as map(*)) { empty($x) };");
    post(400, "null", json, "");

    // types that permit other input: conversion to XML
    post("true", f + "function m:f($x as item()) { $x instance of document-node() };", "",
        "{}", json);
    post("true", f + "function m:f($x as (map(*) | document-node())) { " +
        "$x instance of document-node() };", "", "{}", json);
    post("<A_B/>", f + "%input:json('format=direct,lax=true') " +
        "function m:f($x as document-node()) { $x/*/* };", "", "{ \"A_B\": \"\" }", json);
  }

  /**
   * JSON: options for input that is converted to maps and arrays.
   * @throws Exception exception
   */
  @Test public void jsonTypedOptions() throws Exception {
    final String f = "declare %R:POST('{$x}') %R:path('') ";
    final String function = "function m:f($x as map(*)) { $x?a instance of xs:TYPE };";
    final String integer = function.replace("TYPE", "integer");
    final String dbl = function.replace("TYPE", "double");
    final String input = "{ \"a\": 5 }";
    final MediaType json = MediaType.APPLICATION_JSON;

    post("true", f + integer, "", input, json);
    post("true", f + "%input:json('format=direct') " + integer, "", input, json);
    // explicit number format, explicit format
    post("true", f + "%input:json('number-format=double') " + dbl, "", input, json);
    post("true", f + "%input:json('format=w3') " + dbl, "", input, json);
    // parameters of the media type
    post("true", f + dbl, "", input, new MediaType(json + ";number-format=double"));
    post("true", f + dbl, "", input, new MediaType(json + ";format=w3"));
    register(f + integer);
    post(400, input, new MediaType(json + ";format=direct"), "");
  }

  /**
   * JSON: options for a typed request body do not affect form parameters.
   * @throws Exception exception
   */
  @Test public void jsonTypedForm() throws Exception {
    final String multipart = "--b\r\nContent-Disposition: form-data; name=\"a\"\r\n" +
        "Content-Type: application/json\r\n\r\n{ \"b\": 1 }\r\n--b--\r\n";
    final MediaType type = new MediaType(MediaType.MULTIPART_FORM_DATA + ";boundary=b");
    post("true", "declare %R:POST('{$x}') %R:path('') %R:form-param('a', '{$a}') " +
        "function m:f($x as map(*)*, $a) { $x?b instance of xs:integer and " +
        "not($a instance of map(*)) };", "", multipart, type);
  }

  /**
   * CSV: {@code %input} annotation.
   * @throws Exception exception
   */
  @Test public void csvInput() throws Exception {
    // test input annotation
    post("", "declare %R:POST('{$x}') %R:path('') %input:csv('header=no') "
        + "function m:f($x) {$x//A};", "", "A\n1", MediaType.TEXT_CSV);
    post("<A>1</A>", "declare %R:POST('{$x}') %R:path('') %input:csv('header=yes') "
        + "function m:f($x) {$x//A};", "", "A\n1", MediaType.TEXT_CSV);
  }

  /**
   * CSV: content-type parameters.
   * @throws Exception exception
   */
  @Test public void csvContentType() throws Exception {
    post("", "declare %R:POST('{$x}') %R:path('') function m:f($x) {$x//A};", "",
        "A\n1", new MediaType(MediaType.TEXT_CSV + ";header=no"));
    post("<A>1</A>", "declare %R:POST('{$x}') %R:path('') function m:f($x) {$x//A};", "",
        "A\n1", new MediaType(MediaType.TEXT_CSV + ";header=yes"));
  }

  /**
   * CSV.
   * @throws Exception exception
   */
  @Test public void csv() throws Exception {
    post("", "declare %R:POST('{$x}') %R:path('') function m:f($x) {$x//A};", "",
        "A\n1", MediaType.TEXT_CSV);
  }

  /**
   * XML: entity-expansion bomb in the request body must be rejected, not expanded.
   * @throws Exception exception
   */
  @Test public void xmlEntityExpansion() throws Exception {
    register("declare %R:POST('{$x}') %R:path('') function m:f($x) { $x };");
    // bounded 'billion laughs' (~111k expansions, exceeding the JDK default limit)
    final String bomb = "<?xml version='1.0'?>\n"
        + "<!DOCTYPE x [\n"
        + "<!ENTITY a 'aaaaaaaaaa'>\n"
        + "<!ENTITY b '&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;'>\n"
        + "<!ENTITY c '&b;&b;&b;&b;&b;&b;&b;&b;&b;&b;'>\n"
        + "<!ENTITY d '&c;&c;&c;&c;&c;&c;&c;&c;&c;&c;'>\n"
        + "<!ENTITY e '&d;&d;&d;&d;&d;&d;&d;&d;&d;&d;'>\n"
        + "<!ENTITY f '&e;&e;&e;&e;&e;&e;&e;&e;&e;&e;'>\n"
        + "]>\n<x>&f;</x>";
    post(400, bomb, MediaType.APPLICATION_XML, "");
  }
}
