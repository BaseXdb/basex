package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.junit.jupiter.api.Assertions.*;

import org.basex.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * This class tests the Java bindings.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class JavaFunctionTest extends SandboxTest {
  /** Tests calling some Java constructors from XQuery. */
  @Test public void constr() {
    // check java: prefix
    query("Q{java:Integer}new('123')()", 123);
    query("Q{java:Integer}new\u00b7String('456')()", 456);
    query("Q{java:Integer}new\u00b7int(xs:int(789))()", 789);

    query("declare namespace Random = 'java:java.util.Random'; Random:nextInt(Random:new())");
    query("declare namespace List = 'java:org.basex.util.list.StringList'; List:new()");

    // implicitly cast xs:integer to int
    query("Q{java:StringBuilder}new(1)()", "");

    error("declare namespace random = 'java:java.util.random'; random:new()", JAVACLASS_X);
    error("Q{java:java.util.rndm}new()", JAVACLASS_X);
    error("Q{java:java.util.random}new()", JAVACLASS_X);
    error("Q{java:Integer}new\u00b7int('abc')", JAVAARGS_X_X_X);
  }

  /** Tests namespace rewritings. */
  @Test public void rewriteURI() {
    query("Q{java.lang.integer}new('123')()", 123);
    query("Q{java.lang.Integer}new\u00b7int(xs:int(456))()", 456);
    query("declare namespace Random = 'java.util.random'; Random:nextInt(Random:new())");
    query("declare namespace List = 'http://basex.org/util/list/string-list'; List:new()");
  }

  /** Tests calling some Java static fields from XQuery. */
  @Test public void staticField() {
    query("Q{java:java.lang.Math}PI()", Math.PI);
    query("Q{java:org.basex.util.Prop}debug()", false);
    query("Q{org.basex.util.Prop}debug()", false);
    query("Q{http://basex.org/util/Prop}debug()", false);
  }

  /** Tests calling some Java object fields from XQuery. */
  @Test public void field() {
    query("declare namespace Point = 'java:java.awt.Point'; " +
        "Point:new() => Point:x()", 0);
    error("Q{java.awt.Point}x('a')", JAVANOINSTANCE_X_X);
    error("Q{java:java.awt.Point}x·int(Q{java.awt.Point}new())", JAVAARGS_X_X);

    // static method with the same name
    final String ns = "declare namespace n = 'java:org.basex.query.func.JavaFunctionExample'; ";
    query(ns + "n:shared(n:new())", "field");
    query(ns + "n:shared('method')", "method");
    query(ns + "n:shared·String('method')", "method");
    error(ns + "n:shared(<a/>, <b/>)", INVNARGS_X_X);
  }

  /** Tests calling some Java static methods from XQuery. */
  @Test public void staticMethod() {
    query("Q{java.lang.Math}sqrt(xs:double(9.0))", 3);
    query("Q{java.lang.Math}sqrt\u00b7double(xs:double(9.0))", 3);
    error("Q{java:org.basex.query.func.JavaFunctionExample}error()", JAVAEXEC_X_X);
    // raised error, not its cause
    error("Q{java:org.basex.query.func.JavaFunctionExample}queryError()", IETF_INV_X);

    // sequence types
    query("Q{java:org.basex.util.Strings}eqic('1', (('1', '2')))", true);
    query("Q{java:org.basex.util.Strings}eqic('1', (1 to 2) ! string())", true);
  }

  /** Tests calling some Java static methods from XQuery. */
  @Test public void method() {
    query("declare namespace Rectangle = 'java.awt.Rectangle'; " +
        "Rectangle:new(xs:int(2), xs:int(2)) => Rectangle:contains(xs:int(1), xs:int(1))", true);

    query("declare namespace Properties = 'java.util.Properties'; Properties:new()",
        "java:java.util.Properties#0");
    query("declare namespace Properties = 'java.util.Properties'; Properties:new()()",
        "{}");
  }

  /** Tests importing a Java class. */
  @Test public void importClass() {
    query("import module namespace Set = 'java.util.HashSet'; " +
        "let $a := (Set:add('a'), Set:add('b')) return Set:size()", 2);
    query("import module namespace Set = 'java.util.HashSet'; " +
        "let $a := (Set:add(128), Set:add(128)) return Set:size()", 1);
    query("import module namespace Set = 'java.util.HashSet'; " +
        "let $a := Set:add\u00b7java.lang.Object(128) return Set:size()", 1);

    // an imported class is only addressed as module by the importing query
    query("xquery:eval(\"import module namespace set = 'java:java.util.HashSet'; set:size()\"), " +
        "xquery:eval(\"declare namespace set = 'java:java.util.HashSet'; set:new()\")",
        "0\njava:java.util.HashSet#0");
  }

  /** Tests importing a Java class. */
  @Test public void importClass2() {
    // use class with capital and lower case
    query("import module namespace String = 'http://lang.java/String'; " +
        "String:length()", 0);
    query("import module namespace String = 'http://lang.java/string'; " +
        "String:length()", 0);
  }

  /** Tests importing a Java class. */
  @Test public void importClass3() {
    // handle {@link Jav} type
    query("declare namespace Set = 'java.util.HashSet';" +
        "Set:add(Set:new(), Q{java.awt.Point}new())", true);
  }

  /** Tests importing a query module. */
  @Test public void importQueryModule() {
    // address class extending QueryModule
    query("import module namespace qm = 'java:org.basex.query.func.QueryModuleTest';" +
        "qm:fast(0)", "Apple");
    query("import module namespace qm = 'java:org.basex.query.func.QueryModuleTest';" +
        "qm:convenient(xs:int(1))", "Banana");
    query("import module namespace qm = 'java:org.basex.query.func.QueryModuleTest';" +
        "qm:functionNS()", "http://www.w3.org/2005/xpath-functions");
    query("import module namespace qm = 'java:org.basex.query.func.QueryModuleTest';" +
        "qm:faculty(1 to 5)", "120");
  }

  /** Tests the context of module functions that are called in parallel. */
  @Test public void moduleContext() {
    final String imprt = "import module namespace qm = " +
        "'java:org.basex.query.func.QueryModuleTest';\n";
    final IOFile lib = new IOFile(sandbox(), "lib.xqm");
    write(lib, "module namespace lib = 'LIB';\n" +
        "declare default function namespace 'LIB';\n" + imprt +
        "declare function lib:ns() { qm:functionNS() };");

    query("declare default function namespace 'MAIN';\n" + imprt +
        "import module namespace lib = 'LIB' at '" + lib.path() + "';\n" +
        "xquery:fork-join((\n" +
        "  fn() { fn:distinct-values((1 to 1000000) ! qm:functionNS()) },\n" +
        "  fn() { fn:distinct-values((1 to 1000000) ! lib:ns()) }\n" +
        "))", "MAIN\nLIB");
  }

  /** Expression argument. */
  @Test public void expr() {
    query("import module namespace qm = 'java:org.basex.query.func.QueryModuleTest';" +
        "qm:ignore((1 to 10)[. > 1])", "");
  }

  /** Tests importing a Java class and throwing errors. */
  @Test public void importError() {
    // handle {@link Jav} type
    error("declare namespace string = 'java.lang.String'; " +
        "string:concat(string:new(), Q{java.awt.Point}new())", JAVAARGS_X_X_X);
    error("import module namespace qm = 'java:org.basex.query.func.QueryModuleTest'; " +
        "qm:xyz()", JAVAMEMBER_X);
    error("import module namespace qm = 'java:org.basex.query.func.QueryModuleTest'; " +
        "qm:fast()", INVNARGS_X_X);

    query("declare namespace qm = 'java:org.basex.query.func.QueryModuleTest'; " +
        "try{ qm:error(qm:new()) } catch * { $err:code }", "#basex:error");
    query("import module namespace qm = 'java:org.basex.query.func.QueryModuleTest'; " +
        "try { qm:error() } catch * { $err:code }", "#basex:error");
  }

  /** Tests ambiguous signatures. */
  @Test public void ambiguous() {
    query("Q{StringBuilder}new() => Q{StringBuilder}append(1) => string()", 1);
    query("Q{StringBuilder}new() => Q{StringBuilder}append·int(1) => string()", 1);
    query("Q{StringBuilder}new() => Q{StringBuilder}append(xs:int(1)) => string()", 1);
    query("Q{StringBuilder}new() => Q{StringBuilder}append('x') => string()", "x");

    error("Q{StringBuilder}new() => Q{StringBuilder}append(xs:byte(1))", JAVAMULTIPLE_X_X);
    error("Q{java:org.basex.query.func.JavaFunctionExample}new(true())", JAVAMULTIPLE_X_X);

    error("import module namespace StringBuilder = 'java:java.lang.StringBuilder'; " +
        "StringBuilder:append('x')", JAVAMULTIPLE_X_X);

    // DOM parameter types: exact match for elements
    final String ns = "declare namespace n = 'org.basex.query.func.JavaFunctionExample'; ";
    query(ns + "n:ambiguous3(n:new(), <a/>)", "element a");
    query(ns + "n:ambiguous3(n:new(), text { 'a' })", "node a");

    // URI and URL parameters: exact match for Java objects
    query(ns + "n:ambiguous4(n:new(), Q{java:java.net.URI}new('file:/a'))", "uri file:/a");
    query(ns + "n:ambiguous4(n:new(), Q{java:java.net.URL}new('file:/a'))", "url file:/a");
    query(ns + "n:ambiguous4(n:new(), xs:anyURI('a'))", "uri a");
    error(ns + "n:ambiguous4(n:new(), xs:anyURI('file:/a'))", JAVAMULTIPLE_X_X);
  }

  /** Pass on empty sequences. */
  @Test public void emptyDecl() {
    final String ns = "declare namespace n = 'org.basex.query.func.JavaFunctionExample'; ";
    query(ns + "n:string(n:new(), ())", "");
    query(ns + "n:ambiguous1(n:new(), ())", "");

    error(ns + "n:bool(n:new(), ())", JAVAARGS_X_X_X);
    error(ns + "n:ambiguous2(n:new(), ())", JAVAMULTIPLE_X_X);
  }

  /** Pass on empty sequences. */
  @Test public void emptyImport() {
    final String mod = "import module namespace n = 'org.basex.query.func.JavaFunctionExample'; ";
    query(mod + "n:string(())", "");

    error(mod + "n:bool(())", JAVAARGS_X_X_X);
    error(mod + "n:ambiguous1(())", JAVAMULTIPLE_X_X);
    error(mod + "n:ambiguous2(())", JAVAMULTIPLE_X_X);
  }

  /** Address invisible code. */
  @Test public void notVisible() {
    final String ns = "declare namespace n = 'org.basex.query.func.JavaFunctionExample'; ";
    final String mod = "import module namespace n = 'org.basex.query.func.JavaFunctionExample'; ";
    error(ns + "n:var(n:new())", WHICHFUNC_X);
    error(mod + "n:var()", JAVAMEMBER_X);
  }

  /** Error cases. */
  @Test public void errors() {
    final String decode = "Q{java.net.URLDecoder}decode('a%00b,c', 'UTF-8')";
    final String wrapped = "(# db:wrapjava all #) { " + decode + " }";
    error(decode, INVCODE_X);
    error("Q{String}split(" + wrapped + ", ',')", INVCODE_X);
    error("(# db:wrapjava none #) { Q{java.util.Optional}of(" + wrapped + ") }", INVCODE_X);
    error("string(" + wrapped + ")", INVCODE_X);
  }

  /** Instance errors. */
  @Test public void instance() {
    error("Q{String}toString(())", JAVANOINSTANCE_X_X);
    error("Q{String}toString(123)", JAVANOINSTANCE_X_X);

    // items are converted to class instances
    query("Q{java.net.URL}getHost(xs:anyURI('https://basex.org/'))", "basex.org");
    error("Q{java.net.URL}getHost(xs:anyURI('a'))", JAVANOINSTANCE_X_X);
    query("Q{java.math.BigInteger}valueOf(5) => Q{java.math.BigInteger}negate()", -5);
    query("Q{Integer}compareTo·Integer(1, 2)", -1);
    query("Q{java.time.LocalDate}lengthOfMonth(xs:date('2024-02-01'))", 29);
    query("Q{java.util.concurrent.TimeUnit}toSeconds('MINUTES', 2)", 120);
    query("Q{java.util.List}indexOf(('a', 'b'), 'b')", 1);
    // static methods are preferred
    query("Q{Integer}toString(12)", 12);

    // instance methods of other classes are ignored
    query("Q{java.util.Arrays}toString(('a', 'b'))", "[a, b]");
    query("Q{java.util.Arrays}hashCode('abc')", 31 + "abc".hashCode());
  }

  /** Array parameters: exact matches of the component type are preferred. */
  @Test public void arrayMatch() {
    query("Q{java.util.Arrays}toString((1 to 3) ! xs:int(.))", "[1, 2, 3]");
    query("Q{java.util.Arrays}toString((1 to 3) ! xs:double(.))", "[1.0, 2.0, 3.0]");
    query("Q{java.util.Arrays}toString((1, 2))", "[1, 2]");
    // single values: exact scalar matches are preferred
    query("Q{StringBuilder}new() => Q{StringBuilder}append('x') => string()", "x");
    // binary items: byte arrays are preferred
    query("Q{java.util.Arrays}hashCode(xs:base64Binary('AQID'))", 30817);
    query("Q{java.util.Arrays}hashCode(xs:hexBinary('010203'))", 30817);
    // sequences are never passed on to scalar parameters
    error("Q{Integer}bitCount((xs:int(1), xs:int(3)))", JAVAARGS_X_X_X);
  }

  /** XQuery values are not modified by Java code. */
  @Test public void arrayCopy() {
    query("let $s := (3e0, 1e0, 2e0) return (Q{java.util.Arrays}sort·double...($s), $s)",
        "3\n1\n2");
    query("let $s := (5000000003, 5000000001, 5000000002) " +
        "return (Q{java.util.Arrays}sort·long...($s), $s)", "5000000003\n5000000001\n5000000002");
    query("let $s := (3.5, 1.5, 2.5) return (Q{java.util.Arrays}sort·Object...($s), $s)",
        "3.5\n1.5\n2.5");
    query("let $b := xs:base64Binary('AwEC') " +
        "return (Q{java.util.Arrays}sort·byte...($b), string($b))", "AwEC");
    // arrays returned from Java
    query("let $b := Q{java.nio.ByteBuffer}wrap(xs:hexBinary('030102')) " +
        "let $s := Q{java.nio.ByteBuffer}array($b) " +
        "return (Q{java.nio.ByteBuffer}position(Q{java.nio.ByteBuffer}put($b, xs:byte(7))), $s)",
        "1\n3\n1\n2");
  }

  /**
   * Byte arrays bound as binary items are copied.
   * @throws QueryException query exception
   */
  @Test public void bindCopy() throws QueryException {
    final byte[] bytes = { 3, 1, 2 };
    try(QueryProcessor qp = new QueryProcessor(
        "declare variable $b external; string($b)", context)) {
      qp.variable("b", bytes, "xs:base64Binary");
      bytes[0] = 7;
      assertEquals("AwEC", qp.value().toJava());
    }
  }

  /** Java exceptions are returned as error values. */
  @Test public void exceptionValue() {
    query("try { Q{Integer}parseInt('x') } catch * { " +
        "Q{Class}getName(Q{Object}getClass($err:value)), Q{Throwable}getMessage($err:value) }",
        "java.lang.NumberFormatException\nFor input string: \"x\"");
  }

  /** Wrap option: sequence. */
  @Test public void wrapSequence() {
    final String list = "Q{java.util.Arrays}asList(('a', 'b') ! Q{java.io.File}new(.))";
    query("((# db:wrapjava sequence #) { " + list + " }) ! Q{java.io.File}getName(.)", "a\nb");
    query("let $list := (# db:wrapjava all #) { " + list + " } " +
        "return ((# db:wrapjava sequence #) { Q{java.util.List}iterator($list) }) " +
        "! Q{java.io.File}getName(.)", "a\nb");
    query("(# db:wrapjava sequence #) { Q{java.util.stream.IntStream}range(xs:int(0), xs:int(3)) }",
        "0\n1\n2");
    query("(# db:wrapjava sequence #) { Q{java.util.Collections}emptyList() }", "");
    query("(# db:wrapjava sequence #) { Q{java.util.Map}of('a', 1) } instance of fn(*)", true);
    query("(# db:wrapjava none #) { " + list + " }", "a\nb");
    query("(# db:wrapjava none #) { Q{java.util.Map}of('a', 1) }", "{\"a\":1}");
  }

  /** Process arrays. */
  @Test public void array() {
    final String mod = "import module namespace n = 'org.basex.query.func.JavaFunctionExample'; ";
    query(mod + "n:strings(array {})", "");
    query(mod + "n:strings(array { '1' })", 1);
    query(mod + "n:longs(array { 1 })", 1);
    query(mod + "n:chars() => codepoints-to-string()", "ab");
    // null values are dropped
    query(mod + "n:null-array()", "");
    query(mod + "n:null-strings()", "a\nb");
    query("(# db:wrapjava none #) { Q{java.util.Collections}singletonList(()) }", "");
  }

  /** Character parameters. */
  @Test public void gh2018() {
    query("'A' " +
        "=> string-to-codepoints()" +
        "=> xs:unsignedShort()" +
        "=> Q{Character}isUpperCase()",
        true);

    query("Q{Character}isUpperCase(xs:int(65))", true);
    query("Q{Character}isUpperCase(xs:unsignedShort(65))", true);
    error("Q{Character}isUpperCase(65)", JAVAMULTIPLE_X_X);

    query("Q{String}charAt('ABC', 1)", 66);
    query("Q{String}charAt('ABC', xs:byte(1))", 66);
    query("Q{String}charAt('ABC', xs:int(1))", 66);
    query("Q{String}charAt('ABC', xs:decimal(1))", 66);
    query("Q{String}charAt('ABC', xs:double(1))", 66);
    query("Q{String}charAt('ABC', xs:float(1))", 66);
  }

  /** Ensure that items cannot be cast to Java. */
  @Test public void javaCast() {
    error("xs:java('x')", WHICHFUNC_X);
    error("java('x')", WHICHFUNC_X);
    error("'x' cast as xs:java", TYPEUNKNOWN_X);
    error("'x' cast as java", TYPEUNKNOWN_X);
  }

  /** Static check for Java method/variable names. */
  @Test public void javaNameTest() {
    error("rest:XYZ()", WHICHFUNC_X);
    error("Q{java.lang.String}XYZ()", WHICHFUNC_X);
    error("Q{java:java.lang.String}XYZ()", JAVAMEMBER_X);
  }

  /** Pass on Java items to functions. */
  @Test public void funcItem() {
    final String ns = "declare namespace File = 'java:java.io.File'; ";
    query(ns + "declare function db:f($x) { $x }; db:f(File:new('x'))", "java:java.io.File#0");
    query(ns + "declare function db:f($x) { $x }; db:f(File:new('x')) => File:toString()", "x");

    query(ns + "declare function db:f($x) { $x }; db:f#1(File:new('x'))", "java:java.io.File#0");
    query(ns + "declare function db:f($x) { $x }; db:f#1(File:new('x')) => File:toString()", "x");

    query(ns + "function($x) { $x }(File:new('x'))", "java:java.io.File#0");
    query(ns + "function($x) { $x }(File:new('x')) => File:toString()", "x");
  }

  /** URI test. */
  @Test public void uri() {
    final String ns = "declare namespace URI = 'java.net.URI'; ";
    query(ns + "URI:get-host(URI:new('http://a'))", "a");
    query(ns + "URI:get-path(URI:new('http://a/b'))", "/b");
  }

  /** Return Java items. */
  @Test public void data() {
    final String ns = "declare namespace List = 'java:java.util.ArrayList'; ";
    query(ns + "List:new()", "java:java.util.ArrayList#0");
    query(ns + "List:new()()", "");
  }

  /** Retrieve function items as Java objects. */
  @Test public void toJava() {
    query("import module namespace Set = 'java:java.util.HashSet'; Set:add(true#0)", "true");

    final String big = "Q{java:java.math.BigInteger}";
    query(big + "new('5') => " + big + "add(3)", 8);
    query(big + "new('5') => " + big + "add(xs:unsignedLong(3))", 8);
    query(big + "new('5') => " + big + "add(-9223372036854775807)", -9223372036854775802L);
    query(big + "valueOf(-5)", -5);
    query("Q{java:java.math.BigDecimal}new(5) => string()", 5);
    query("Q{java:java.math.BigDecimal}new(xs:unsignedLong(5)) => string()", 5);
  }

  /** Test method. */
  @Test public void fromJava() {
    final String mod = "import module namespace n = 'org.basex.query.func.JavaFunctionExample'; ";
    query(mod + "n:data() ! (if(. instance of function(*)) then .() else .)",
        "a\nb\nc\n{\"d\":\"e\"}\nf");

    query(mod + "let $c := n:data() ! (if(. instance of function(*)) then .() else .) "
        + "return ($c[1], $c[2], $c[3], map:keys($c[4]), $c[4]?*, $c[5])",
        "a\nb\nc\nd\ne\nf");

    query("declare namespace Random = 'java:java.util.Random';" +
        "starts-with(Random:new(xs:long(0))(), 'java.util.Random@')", true);
  }

  /** Empty sequences. */
  @Test public void emptySequence() {
    error("Q{java.lang.String}new·java.lang.String(())", JAVAEXEC_X_X);
  }

  /** Array arguments. */
  @Test public void arrays() {
    final String ns = "declare namespace String = 'java:java.lang.String'; ";
    query(ns + "String:new(array { xs:unsignedShort(33) })()", "!");
    query(ns + "String:new·char...(array { xs:unsignedShort(33) })()", "!");
    query("Q{java:java.nio.file.Files}exists(Q{java:java.nio.file.Path}of('.', []), [])", true);
    query(ns + "String:new·char...(array { (65 to 69) ! xs:unsignedShort(.) })()", "ABCDE");
    query(ns + "String:new·char...·int·int(" +
        "  array { (65 to 69) ! xs:unsignedShort(.) }, xs:int(1), xs:int(3)" +
        ")()",
        "BCD");

    // sequences and arrays of Java objects
    final String loader = "declare namespace URL = 'java:java.net.URL'; " +
        "declare namespace Loader = 'java:java.net.URLClassLoader'; ";
    query(loader + "Loader:new((URL:new('file:/a/'), URL:new('file:/b/'))) " +
        "=> Loader:getURLs() => count()", 2);
    query(loader + "Loader:new(URL:new('file:/a/')) => Loader:getURLs() => count()", 1);
    query(loader + "Loader:new([ URL:new('file:/a/'), URL:new('file:/b/') ]) " +
        "=> Loader:getURLs() => count()", 2);
    query("Q{java:java.util.Arrays}toString·int...((1, 2) ! xs:int(.))", "[1, 2]");
    query("Q{java:java.util.Arrays}toString·java.lang.Object...(('a', 'b'))", "[a, b]");
    error(loader + "Loader:new((URL:new('file:/a/'), 'b'))", JAVAARGS_X_X_X);

    // xs:anyURI items are converted to URL and URL[] parameters
    query(loader + "Loader:new((xs:anyURI('file:/a/'), xs:anyURI('file:/b/'))) " +
        "=> Loader:getURLs() => count()", 2);
    query("Q{java:java.net.URL}new·java.net.URL·java.lang.String(" +
        "xs:anyURI('https://basex.org/'), 'x') => Q{java:java.net.URL}getHost()", "basex.org");
    error(loader + "Loader:new(xs:anyURI('foo'))", JAVAARGS_X_X_X);

    // integer subtypes are converted to the component type
    query("Q{java:java.util.Arrays}toString·long...((1, 2) ! xs:unsignedLong(.))", "[1, 2]");
    query("Q{java:java.util.Arrays}toString·char...((65, 66) ! xs:unsignedByte(.))", "[A, B]");

    // numbers are converted to the component type
    query("Q{java:java.util.Arrays}toString·int...((1, 2))", "[1, 2]");
    query("Q{java:java.util.Arrays}toString·int...([ 1, 2 ])", "[1, 2]");
    query("Q{java:java.util.Arrays}toString·double...((1, 2.5))", "[1.0, 2.5]");
    error("Q{java:java.util.Arrays}toString·int...((1, 4278190335))", JAVAARGS_X_X_X);
    // overloads: no conversion, as the choice would depend on the values
    query("Q{java:java.util.Arrays}toString((1.5, 2.5))", "[1.5, 2.5]");
    query("let $out := Q{java:java.io.ByteArrayOutputStream}new() " +
        "return (Q{java:java.io.OutputStream}write($out, 65), string($out))", "A");
    error(ns + "String:new(200)", JAVANONE_X_X_X);
  }

  /** Numbers. */
  @Test public void numbers() {
    query("Q{java:java.lang.Math}abs·float(0.9)", 0.9);
    error("Q{java:java.lang.Math}abs·float(1e300)", JAVAARGS_X_X_X);

    // integer types: exact values only
    final String abs = "Q{java:java.lang.Math}abs·int";
    query(abs + "(-2.0)", 2);
    query(abs + "(-2e0)", 2);
    query(abs + "(-2147483647)", 2147483647);
    error(abs + "(2.00000000000000000001)", JAVAARGS_X_X_X);
    error(abs + "(2.5)", JAVAARGS_X_X_X);
    error(abs + "(2147483648)", JAVAARGS_X_X_X);
    error(abs + "(xs:double('NaN'))", JAVAARGS_X_X_X);
    error(abs + "(xs:double('INF'))", JAVAARGS_X_X_X);
    error("Q{java:java.util.Arrays}toString·int...((1, 2.00000000000000000001))", JAVAARGS_X_X_X);

    // subtypes of the mapped XQuery types
    final String dec = "Q{java:java.math.BigDecimal}";
    query(dec + "new·String('1') => " + dec + "add·java.math.BigDecimal(1)", 2);
    query(dec + "new·String('1') => " + dec + "add·java.math.BigDecimal(xs:int(1))", 2);
    query("Q{java:java.lang.Integer}compareTo·Integer(xs:int(1), xs:short(1))", 0);
    query("Q{java:java.lang.Long}compareTo·Long(1, xs:int(1))", 0);
    query("Q{java:java.lang.Long}toString·long(xs:unsignedLong(1))", 1);
  }

  /** Wrap options. */
  @Test public void wrap() {
    String pattern = "declare namespace S = 'java:String'; " +
        "let $s := (# db:wrapjava % #) { S:new('12') => S:charAt(xs:int(0)) } return $s%";
    query(Util.info(pattern, "all", "()"), 49);
    query(Util.info(pattern, "instance", "()"), 12);
    query(Util.info(pattern, "some", ""), 49);
    query(Util.info(pattern, "none", ""), 49);
    query(Util.info(pattern, "void", ""), "");

    pattern = "declare namespace SB = 'java:StringBuilder'; " +
        "let $s := (# db:wrapjava % #) { SB:new() => SB:append·String('12') } return $s%";
    query(Util.info(pattern, "all", "()"), 12);
    query(Util.info(pattern, "instance", "()"), 12);
    query(Util.info(pattern, "some", "()"), 12);
    query(Util.info(pattern, "none", ""), 12);
    query(Util.info(pattern, "void", ""), "");

    pattern = "declare namespace SB = 'java:String'; " +
        "let $s := (# db:wrapjava % #) { SB:valueOf·long(12) } return $s%";
    query(Util.info(pattern, "all", "()"), 12);
    query(Util.info(pattern, "instance", ""), 12);
    query(Util.info(pattern, "some", ""), 12);
    query(Util.info(pattern, "none", ""), 12);
    query(Util.info(pattern, "void", ""), "");

    pattern = "declare namespace Math = 'java:java.lang.Math'; " +
        "let $s := (# db:wrapjava % #) { Math:PI() } return $s% instance of xs:double";
    query(Util.info(pattern, "all", "()"), true);
    query(Util.info(pattern, "instance", ""), true);
    query(Util.info(pattern, "some", ""), true);
    query(Util.info(pattern, "none", ""), true);
    query(Util.info(pattern, "void", ""), false);

    final String mod = "import module namespace n = 'org.basex.query.func.JavaFunctionExample';";
    pattern = mod + "let $s := (# db:wrapjava % #) { n:bool(true()) } return $s%";
    query(Util.info(pattern, "all", "()"), true);
    query(Util.info(pattern, "instance", " instance of function(*)"), true);
    query(Util.info(pattern, "some", ""), true);
    query(Util.info(pattern, "none", ""), true);
    query(Util.info(pattern, "void", ""), "");
  }

  /** DOM tests. */
  @Test public void dom() {
    final String mod = "import module namespace n = 'org.basex.query.func.JavaFunctionExample'; ";
    query(mod + "n:doc()", "");
    query(mod + "n:text()", "t");
    query(mod + "n:pi()", "<?a b?>");
    query(mod + "n:comment()", "<!--c-->");
    query(mod + "n:element()", "<e/>");
    query(mod + "n:attribute()", "a=\"\"");
    query(mod + "n:ns-attribute() ! namespace-uri()", "u");
    // namespaces declared by DOM ancestors are in scope
    query(mod + "in-scope-prefixes(n:nested()) => sort()", "p\nxml");
    query(mod + "string(resolve-QName(string(n:nested()), n:nested()))", "p:c");
    query(mod + "namespace-uri-from-QName(resolve-QName(string(n:nested()), n:nested()))", "u");
  }

  /** Dates, times and durations. */
  @Test public void temporal() {
    final String none = "((# db:wrapjava none #) { % }) ! `{ . } { type-of(.) }`";
    query(Util.info(none, "Q{java.time.LocalDate}of(2026, 11, 30)"), "2026-11-30 xs:date");
    query(Util.info(none, "Q{java.time.LocalDateTime}of(2026, 11, 30, 10, 15)"),
        "2026-11-30T10:15:00 xs:dateTime");
    query(Util.info(none, "Q{java.time.Instant}ofEpochSecond(0)"),
        "1970-01-01T00:00:00Z xs:dateTime");
    query(Util.info(none, "Q{java.time.LocalTime}of(1, 2, 3, 4000000)"), "01:02:03.004 xs:time");
    query(Util.info(none, "Q{java.time.Year}of(5)"), "0005 xs:gYear");
    query(Util.info(none, "Q{java.time.Year}of(10000)"), "10000 xs:gYear");
    query(Util.info(none, "Q{java.time.LocalDate}of(10000, 1, 1)"), "10000-01-01 xs:date");
    query(Util.info(none, "Q{java.time.Instant}parse('+10000-01-01T00:00:00Z')"),
        "10000-01-01T00:00:00Z xs:dateTime");
    query(Util.info(none, "Q{java.time.YearMonth}of(2026, 11)"), "2026-11 xs:gYearMonth");
    query(Util.info(none, "Q{java.time.Duration}ofMillis(-1500)"),
        "-PT1.5S xs:dayTimeDuration");
    query(Util.info(none, "Q{java.time.Period}of(1, 2, 3)"), "P1Y2M3D xs:duration");
    query(Util.info(none, "Q{java.time.Period}ofMonths(14)"), "P1Y2M xs:yearMonthDuration");
    error(Util.info(none, "Q{java.time.Period}of(0, 1, -1)"), DATEFORMAT_X_X_X);

    // XQuery to Java
    query("Q{java.time.Period}between(xs:date('2026-01-01'), xs:date('2026-03-15')) => string()",
        "P2M14D");
    query("Q{java.time.Duration}between(xs:dateTime('2026-01-01T00:00:00Z'), " +
        "xs:dateTime('2026-01-01T01:30:00.5Z')) => string()", "PT1H30M0.5S");
    query("Q{java.time.OffsetDateTime}from(xs:dateTime('2026-01-01T00:00:00+01:00')) => string()",
        "2026-01-01T00:00+01:00");
    query("Q{java.time.LocalDate}from(xs:date('2026-11-30')) => string()", "2026-11-30");
    query("Q{java.time.YearMonth}from(xs:gYearMonth('2026-11')) => string()", "2026-11");
    query("Q{java.time.Duration}from(xs:dayTimeDuration('P1DT1S')) => string()", "PT24H1S");
  }

  /** Enums. */
  @Test public void enums() {
    final String unit = "Q{java.util.concurrent.TimeUnit}";
    query("type-of((# db:wrapjava none #) { " + unit + "valueOf('SECONDS') })", "xs:string");
    query("(# db:wrapjava none #) { " + unit + "of('MINUTES') }", "MINUTES");
    query(unit + "of('MINUTES') => " + unit + "toString()", "MINUTES");
    error(unit + "of('minutes')", JAVAARGS_X_X_X);
  }

  /** Collections and optionals. */
  @Test public void collections() {
    final String string = "Q{java.lang.String}";
    query(string + "join(',', ('a', 'b', 'c'))", "a,b,c");
    query(string + "join('-', [ 'x', 'y' ])", "x-y");
    query("Q{java.util.Collections}max(('b', 'c', 'a'))", "c");
    query(string + "valueOf·Object({ 'b': 1, 'a': 2 })", "{b=1, a=2}");

    query("(# db:wrapjava none #) { Q{java.util.Optional}of('x') }", "x");
    query("(# db:wrapjava none #) { Q{java.util.Optional}empty() }", "");
  }
}
