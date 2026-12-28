package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;

import java.util.*;

import org.basex.*;
import org.basex.io.*;
import org.basex.query.func.prof.ProfType.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.junit.jupiter.api.*;

/**
 * This class tests the functions of the Inspection Module.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class InspectModuleTest extends SandboxTest {
  /** Test method. */
  @Test public void code() {
    // declarations with types, annotations and documentation
    refs(".", "(:~ Module. @author X :) module namespace m = 'm';\n" +
      "(:~ Text.\n : @param $a input\n : @return output\n :)\n" +
      "declare %private %rest:path('/') function m:f($a as xs:string*, $b := 1) as item()? " +
      "{ 1 };\n" +
      "declare variable $m:v as xs:integer external;",
      "<module prefix=\"m\" uri=\"m\"><description>Module. @author X</description>" +
      "<function name=\"m:f\" local=\"f\" uri=\"m\" min-arity=\"1\" arity=\"2\" " +
      "external=\"false\" line=\"6\" " +
      "column=\"43\"><argument name=\"a\" type=\"xs:string\" occurrence=\"*\" required=\"true\">" +
      "input</argument><argument name=\"b\" required=\"false\"/><annotation name=\"private\" " +
      "uri=\"http://www.w3.org/2012/xquery\"/><annotation name=\"rest:path\" " +
      "uri=\"http://exquery.org/ns/restxq\"><literal>/</literal></annotation>" +
      "<description>Text.</description><return type=\"item()\" occurrence=\"?\">output</return>" +
      "<reference kind=\"type\" name=\"xs:string\" local=\"string\" " +
      "uri=\"http://www.w3.org/2001/XMLSchema\" line=\"6\" column=\"53\"/></function>" +
      "<variable name=\"m:v\" local=\"v\" uri=\"m\" type=\"xs:integer\" external=\"true\" " +
      "line=\"7\" column=\"19\"><reference kind=\"type\" name=\"xs:integer\" local=\"integer\" " +
      "uri=\"http://www.w3.org/2001/XMLSchema\" line=\"7\" column=\"26\"/></variable></module>");

    // occurrence indicator belongs to the nested type
    refs("function/return/(@type || '|' || @occurrence)",
      "declare function local:f() as function() as xs:int* { fn() { 1 } }; 1",
      "function() as xs:int*|");

    // annotations: updating keyword, whitespace in literals
    refs("function/annotation/(@name || '|' || literal || '|' || @uri)",
      "declare updating function local:a() { () }; declare %updating function local:b() { () }; " +
      "declare %local:c(' a  b ') function local:c() { () }; 1",
      "updating||http://www.w3.org/2012/xquery\nupdating||http://www.w3.org/2012/xquery\n" +
      "local:c| a  b |http://www.w3.org/2005/xquery-local-functions");

    // documentation tags without text
    refs(".//(description, deprecated) ! `{ name() }:{ . }`",
      "(:~\n : Text.\n : @deprecated\n :)\ndeclare function local:f() { 1 }; 1",
      "description:Text.\ndeprecated:");

    // imports: modules do not need to exist
    refs(".", "import module namespace a = 'a' at 'unknown.xqm', 'b.xqm';\na:b($a:c, $d)",
      "<module><import prefix=\"a\" uri=\"a\" line=\"1\" column=\"1\"><location>unknown.xqm" +
      "</location><location>b.xqm</location></import><reference kind=\"function\" name=\"a:b\" " +
      "local=\"b\" uri=\"a\" arity=\"2\" line=\"2\" column=\"1\"/><reference kind=\"variable\" " +
      "name=\"a:c\" local=\"c\" uri=\"a\" line=\"2\" column=\"6\"/><reference kind=\"variable\" " +
      "name=\"d\" local=\"d\" line=\"2\" column=\"12\"/></module>");

    // functions without namespace, local variables, unknown prefixes
    final String refs = "string-join(.//reference/(@name || '#' || @arity || '-' || @uri), ' ')";
    refs(refs, "declare function count($a) { $a }; count(1), count(1, 2), head(1)",
      "count#1- count#2-http://www.w3.org/2005/xpath-functions " +
      "head#1-http://www.w3.org/2005/xpath-functions");
    refs(refs, "declare record path(a, b); path(1, 2), path(<a/>)",
      "path#2- path#1-http://www.w3.org/2005/xpath-functions");
    refs("*/(@name || @min-arity || @arity)", "declare record r(a, b := 1); " +
      "declare record s extends r(c); declare type t as r; 1", "r12\ns\nt01");
    refs(refs, "let $a := 1 return ($a, $b)", "b#-");
    refs(refs, "x:y(), x()", "x:y#0- x#0-");
    // records and types
    refs("(record, type)/@name/string()", "declare record r(a); declare type t as r; 1",
      "r\nt");
    refs("record/field/(@name || '|' || @type || @occurrence || '|' || @required || '|' || .)",
      "(:~\n : R.\n : @param a  A\n : @param $c C\n :)\n" +
      "declare record r(a as xs:string?, b, c := 1, %fixed d := 2); 1",
      "a|xs:string?|true|A\nb||true|\nc||false|C\nd||false|");
    // errors: remaining code is still analyzed
    refs("error/(@line || '/' || @column || ' ' || @code), .//reference/@name/string()",
      "declare function local:f() { 1 + };\nlocal:f()", "1/34 XPST0003\nlocal:f");

    error(_INSPECT_CODE.args("non-existent"), RESWHICH_X);
  }

  /**
   * Evaluates an expression on the description of a query.
   * @param expr expression
   * @param code code
   * @param expected expected result
   */
  private static void refs(final String expr, final String code, final String expected) {
    final IOFile file = new IOFile(sandbox(), "code.xqm");
    write(file, code);
    query(_INSPECT_CODE.args(file.path()) + " ! (" + expr + ')', expected);
  }

  /** Test method. */
  @Test public void context() {
    final Function func = _INSPECT_CONTEXT;
    // queries
    final String query = query("declare function local:x() { 1 }; " + func.args());
    query(query + "/name()", "context");
    query("count(" + query + "/function)", 1);
    query(query + "/function/@name/string()", "local:x");
  }

  /** Test method. */
  @Test public void function() {
    final Function func = _INSPECT_FUNCTION;
    // queries
    String query = query(func.args(" true#0"));
    query(query + "/@name/data()", true);
    query(query + "/@uri/data()", "http://www.w3.org/2005/xpath-functions");
    query(query + "/return/@type/data()", "xs:boolean");
    query(query + "/return/@occurrence/data()", "");

    query = query(func.args(" []"));
    query(query + "/@name/data()", "");
    query(query + "/@uri/data()", "");
    query(query + "/argument/@type/data()", "xs:integer");
    query(query + "/return/@type/data()", "item()");
    query(query + "/return/@occurrence/data()", "*");

    query = query(func.args(" [ 'x' ]"));
    query(query + "/@name/data()", "");
    query(query + "/@uri/data()", "");
    query(query + "/argument/@type/data()", "xs:integer");
    query(query + "/return/@type/data()", "xs:string");
    query(query + "/return/@occurrence/data()", "");

    query = query(func.args(" {}"));
    query(query + "/@name/data()", "");
    query(query + "/@uri/data()", "");
    query(query + "/argument/@type/data()", "xs:anyAtomicType");
    query(query + "/return/@type/data()", "item()");
    query(query + "/return/@occurrence/data()", "*");

    query = query(func.args(" { 1: 'x' }"));
    query(query + "/@name/data()", "");
    query(query + "/@uri/data()", "");
    query(query + "/argument/@type/data()", "xs:anyAtomicType");
    query(query + "/return/@type/data()", "xs:string");
    query(query + "/return/@occurrence/data()", "?");

    query = query(func.args(" fn($a as xs:int) as xs:integer { $a + 1 }"));
    query(query + "/@name/data()", "");
    query(query + "/@uri/data()", "");
    query(query + "/argument/@name/data()", "");
    query(query + "/argument/@type/data()", "xs:int");
    query(query + "/return/@type/data()", "xs:integer");
    query(query + "/return/@occurrence/data()", "");

    query = query("declare %private function Q{U}f($v as xs:int) as xs:integer { $v };" +
        func.args(" Q{U}f#1"));
    query(query + "/@name/data()", "f");
    query(query + "/@uri/data()", "U");
    query(query + "/argument/@name/data()", "v");
    query(query + "/argument/@type/data()", "xs:int");
    query(query + "/annotation/@name/data()", "private");
    query(query + "/annotation/@uri/data()", "http://www.w3.org/2012/xquery");
    query(query + "/return/@type/data()", "xs:integer");
    query(query + "/return/@occurrence/data()", "");

    // declared return type of a compiled function
    query("declare function local:f($v as xs:int) as xs:integer { $v }; local:f(1), "
        + func.args(" function-lookup(xs:QName('local:f'), 1)") + "/return/@type/data(), "
        + _INSPECT_FUNCTIONS.args() + "[function-name(.) = xs:QName('local:f')] ! "
        + func.args(" .") + "/return/@type/data()", "1\nxs:integer\nxs:integer");

    // unknown annotation
    query("declare namespace prefix = 'uri';" +
        func.args(" %prefix:x function() {()}") + "/annotation/@name/data()", "prefix:x");
    query("declare namespace prefix = 'uri';" +
        func.args(" %prefix:x function() {()}") + "/annotation/@uri/data()", "uri");
  }

  /** Test method. */
  @Test public void functions() {
    final Function func = _INSPECT_FUNCTIONS;
    // queries
    final String url = "src/test/resources/hello.xqm";
    query("declare function local:x() { 1 }; " + COUNT.args(func.args()), 1);
    query("declare function local:x() { 2 }; " + func.args() + "()", 2);
    query("declare function local:x($a := (), $b := (), $c := ()) {}; " + COUNT.args(func.args()),
        4);
    query("declare function local:x($a := .) { $a }; "
        + "'x' ! " + func.args() + "[function-arity(.) = 0]()", "x");
    query("import module namespace hello='world' at '" + url + "';" +
        func.args() + "[last()] instance of function(*)", true);

    query("for $f in " + func.args(url)
        + "where local-name-from-QName(function-name($f)) = 'world' "
        + "return $f()", "hello world");
    query("for $f in " + func.args(url)
        + "where local-name-from-QName(function-name($f)) = 'hello' "
        + "return if(function-arity($f) eq 0) then $f() else $f('BaseX')",
        "hello world\nhello BaseX");

    // ensure that closures will be compiled (GH-1194)
    query(func.args(url)
        + "[function-name(.) = QName('world', 'closure')]()", 1);
    query("import module namespace hello='world' at '" + url + "';"
        + func.args() + "[function-name(.) = xs:QName('hello:closure')]()", 1);

    // ensure that a module will only be parsed once
    query(VOID.args(func.args(url)), "");
    query(VOID.args(" (" + func.args(url) + ", " + func.args(url) + ')'), "");
    // module that has already been imported
    query("import module namespace hello='world' at '" + url + "';"
        + func.args(url) + "[function-name(.) = QName('world', 'world')]()", "hello world");

    error(func.args("non-existent"), RESWHICH_X);
    error(func.args("src/test/resources/error.xqm"), INSPECT_PARSE_X);
    error(func.args("src/test/resources/hello-ext.xqm")
        + "[function-name(.) = QName('world', 'ext')]()", FUNCNOIMPL_X);
  }

  /** Test method. */
  @Test public void module() {
    final Function func = _INSPECT_MODULE;
    final String module = "src/test/resources/hello.xqm";
    final String result = query(func.args(module)).replace("{", "{{").replace("}", "}}");

    final String var1 = query(result + "/variable[@name = 'hello:lazy']");
    query(var1 + "/@uri/data()", "world");
    query(var1 + "/@external/data()", false);
    query(var1 + "/annotation/@name/data()", "basex:lazy");
    query(var1 + "/annotation/@uri/data()", "http://basex.org");

    final String var2 = query(result + "/variable[@name = 'hello:ext']");
    query(var2 + "/@external/data()", true);

    final String query1 = query(result + "/function[@name = 'hello:world']");
    query(query1 + "/@uri/data()", "world");
    query(query1 + "/@external/data()", false);
    query(query1 + "/annotation/@name/data()", "public");
    query(query1 + "/annotation/@uri/data()", "http://www.w3.org/2012/xquery");
    query(query1 + "/return/@type/data()", "xs:string");
    query(query1 + "/return/@occurrence/data()", "");

    final String query2 = query(result + "/function[@name = 'hello:internal']").
        replace("{", "{{").replace("}", "}}");
    query(query2 + "/@uri/data()", "world");
    query(query2 + "/annotation/@name/data()[ends-with(., 'ignored')]", "ignored");
    query(query2 + "/annotation/@uri/data()[. = 'ns']", "ns");

    final String query3 = query(func.args("src/test/resources/hello-ext.xqm"));
    query(query3 + "/function[@name = 'hello:ext']/@external/data()", true);

    final String query4 = query(result + "/option[@name = 'name']");
    query(query4 + "/@uri ! data()", "uri");
    query(query4 + "/literal/@type ! data()", "xs:string");
    query(query4 + "/literal ! data()", "ignored");

    query(func.args("src/test/resources/hello-ext.xqm") + "//function/@name/string()", "hello:ext");

    error(func.args("non-existent"), RESWHICH_X);
    error(func.args("src/test/resources/error.xqm"), INSPECT_PARSE_X);
  }

  /** Test method. */
  @Test public void staticContext() {
    final Function func = _INSPECT_STATIC_CONTEXT;
    // queries
    query(func.args(" ()", "namespaces") + "?xml", "http://www.w3.org/XML/1998/namespace");
    query("starts-with(" + func.args(" ()", "base-uri") + ", 'file:')", true);
    // JNode argument is unwrapped
    query("starts-with(" + func.args(" " + JTREE.args(" { 'f': true#0 }") + "/f", "base-uri") +
        ", 'file:')", true);
    query(func.args(" ()", "element-namespace"), "");
    query(func.args(" ()", "function-namespace"), "http://www.w3.org/2005/xpath-functions");
    query(func.args(" ()", "collation"),
        "http://www.w3.org/2005/xpath-functions/collation/codepoint");
    query(func.args(" ()", "boundary-space"), "strip");
    query(func.args(" ()", "ordering"), "ordered");
    query(func.args(" ()", "construction"), "preserve");
    query(func.args(" ()", "default-order-empty"), "least");
    query("declare boundary-space preserve;" + func.args(" ()", "boundary-space"), "preserve");
    // the function is inspected, not invoked: pre-evaluation
    check(func.args(" fn() { 1 }", "boundary-space"), "strip", root(Str.class));
    query(func.args(" ()", "copy-namespaces"), "preserve\ninherit");
    query(func.args(" ()", "decimal-formats") + "('')('percent')", "%");
    // decimal formats for languages are not declared
    query("format-number(" + wrap(1) + ", '0', 'de'), map:keys(" +
        func.args(" ()", "decimal-formats") + ")", "1\n");

    // check different function types
    query(func.args(" true#0", "boundary-space"), "strip");
    query(func.args(" function(){}", "boundary-space"), "strip");
    query(func.args(" function($a){}(?)", "boundary-space"), "strip");

    // errors
    error(func.args(" ()", "unknown"), INSPECT_UNKNOWN_X);
  }

  /** Test method. */
  @Test public void type() {
    final Function func = _INSPECT_TYPE;
    // queries
    query(func.args(" ()"), "empty-sequence()");
    query(func.args(1), "xs:integer");
    query(func.args(" 1 to 2"), "xs:integer+");
    query(func.args(" <_/>"), "element(_)");
    query(func.args(" { 'a': (1, 2)[. = 1] }"), "record(a as xs:integer*)");
    query(func.args(" { 'a': 'b' }"), "record(a as xs:string)");
    query(func.args(" array { 1, <a/> }"), "array(item())");
    query(func.args(" array { 1, 2 }"), "array(xs:integer)");
    // shared empty instances must keep their type
    query(func.args(" {}") + ", {} instance of map(*)", "map(*)\ntrue");
    query(func.args(" []") + ", [] instance of array(*)", "array(*)\ntrue");
    query(func.args(" function() { 1 }"), "fn() as item()*");
    query(func.args(" fn() { 1 }"), "fn() as item()*");

    query(func.args(" 1 to 2", " { 'item': true() }"), "xs:integer");
    query(func.args(" (<a/>, <b/>)[name() = 'a']", " { 'mode': 'expression' }"),
        "element(a|b)*");
    query(func.args(" ('z' cast as enum('x', 'a', 'z'), 'a' cast as (enum('a')|enum('b')))"),
        "enum(\"z\", \"a\")+");

    String expr = " (<a/>, <b/>)[name() = 'a']";
    String result = "element()";
    query(func.args(expr), result);
    query(func.args(expr, " { 'mode': 'computed' }"), result);
    query(func.args(expr, " { 'mode': 'value' }"), result);
    query(func.args(expr, " { 'mode': 'expression' }"), "element(a|b)*");

    expr = " map:put({ 1: text { 2 } }, 2, text { 2 })";
    result = "map(xs:integer, text())";
    query(func.args(expr), result);
    query(func.args(expr, " { 'mode': 'computed' }"), result);
    query(func.args(expr, " { 'mode': 'value' }"), result);
    query(func.args(expr, " { 'mode': 'expression' }"), result);

    // long types are not chopped
    final String x = "x".repeat(300);
    query(func.args(" '" + x + "' cast as enum('" + x + "')"), "enum(\"" + x + "\")");
    final StringJoiner entries = new StringJoiner(", "), fields = new StringJoiner(", ");
    for(int f = 1; f <= 8; f++) {
      final String name = x.substring(0, 40) + f;
      entries.add('\'' + name + "': 1");
      fields.add(name + " as xs:integer");
    }
    query(func.args(" { " + entries + " }"), "record(" + fields + ")");

    checkType("()", new TypeInfo(Empty.class, "empty-sequence()", 0));
    checkType("1", new TypeInfo(Itr.class, "xs:integer", 1));
    checkType("1 to 6", new TypeInfo(RangeSeq.class, "xs:integer+", 6));
  }

  /** Test method. */
  @Test public void xqdoc() {
    final Function func = _INSPECT_XQDOC;
    // validate against xqDoc schema
    final String result = query(func.args("src/test/resources/hello.xqm")).
        replace("{", "{{").replace("}", "}}");
    query(_VALIDATE_XSD.args(' ' + result, "src/test/resources/xqdoc.xsd"));
    query(func.args("src/test/resources/hello-ext.xqm") + "//*:function/*:name/string()",
        "hello:ext");

    // long annotation values are not chopped
    final String y = "y".repeat(300);
    final IOFile module = new IOFile(sandbox(), "ann.xqm");
    write(module, "module namespace m = 'm'; declare %Q{x}a('" + y + "') function m:f() { };");
    query(func.args(module.path()) + "//*:signature/string()",
        "declare %Q{x}a(\"" + y + "\") function m:f() as item()*");

    // tags are output in schema order
    write(module, "module namespace m = 'm';\n(:~\n : X.\n : @x x\n : @since x\n : @see x\n"
        + " : @deprecated x\n : @error x\n : @return x\n : @param $a x\n : @version x\n"
        + " : @author x\n : @param $b x\n :)\ndeclare function m:f($a, $b) { };");
    query(func.args(module.path()) + "//*:comment/*/local-name()", "description\nauthor\nversion\n"
        + "param\nparam\nreturn\nerror\ndeprecated\nsee\nsince\ncustom");
    query(_VALIDATE_XSD.args(' ' + func.args(module.path()), "src/test/resources/xqdoc.xsd"), "");

    // empty prefix: only output for the default element namespace
    final String prefixes = "//*:namespace ! `{ @prefix }={ @uri }`";
    final String decls = "declare option Q{o}o ''; declare %m:a %Q{x}a variable $m:v := 1;";
    write(module, "module namespace m = 'm'; " + decls);
    query(func.args(module.path()) + prefixes, "m=m");
    write(module, "module namespace m = 'm'; declare default element namespace 'e'; " + decls);
    query(func.args(module.path()) + prefixes, "m=m\n=e");
    write(module, "module namespace m = 'm'; declare default element namespace '##any'; " + decls);
    query(func.args(module.path()) + prefixes, "m=m\n=##any");

    error(func.args("non-existent"), RESWHICH_X);
    error(func.args("src/test/resources/error.xqm"), INSPECT_PARSE_X);
  }
}
