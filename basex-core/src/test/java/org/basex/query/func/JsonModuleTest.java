package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;

import org.basex.*;
import org.junit.jupiter.api.*;

/**
 * This class tests the functions of the JSON Module.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class JsonModuleTest extends SandboxTest {
  /** Map and array types are refined while parsed values are built. */
  @Test public void refinedTypes() {
    final Function func = PARSE_JSON;
    query(func.args("{ \"a\": 1, \"b\": 2 }") + " instance of map(xs:string, xs:double)", true);
    query(func.args("{ \"a\": \"x\", \"b\": \"y\" }")
        + " instance of map(xs:string, xs:string)", true);
    query(func.args("{ \"a\": 1, \"b\": \"y\" }")
        + " instance of map(xs:string, xs:anyAtomicType)", true);
    query(func.args("{ \"a\": { \"b\": 1 } }")
        + " instance of map(xs:string, map(xs:string, xs:double))", true);
    query(func.args("[ 1, 2, 3 ]") + " instance of array(xs:double)", true);
    query(func.args("{ \"a\": null }") + " instance of map(xs:string, empty-sequence())", true);

    // the refined type must not change the parsed values
    query(func.args("{ \"a\": 1, \"b\": 2.5, \"c\": \"x\", \"d\": null, \"e\": [ 1, 2 ] }")
        + " => serialize({ 'method': 'json' })",
        "{\"a\":1,\"b\":2.5,\"c\":\"x\",\"d\":null,\"e\":[1,2]}");
    // values must survive the resizing of the underlying hash table
    query("let $m := " + func.args(" '{' || string-join((1 to 500) ! "
        + "('\"k' || . || '\":' || . || '.5'), ',') || '}'")
        + " return every $k in 1 to 500 satisfies $m('k' || $k) eq $k + 0.5e0", true);
  }

  /** Test method. */
  @Test public void doc() {
    final Function func = _JSON_DOC;
    query(func.args(" ()"), "");
    query(func.args(" []"), "");
    query(func.args(" <_/>/text()"), "");

    final String path = "src/test/resources/example.json";
    query(func.args(path) + "//name ! string()", "Smith");
    query(func.args(path, " { 'format': 'w3' }") + "?name", "Smith");
    query(func.args(path, " { 'json-lines': true() }") + "//name ! string()", "Smith");
  }

  /** Test method. */
  @Test public void parseXml() {
    // default output
    parse(" ()", "", "");
    parse(" []", "", "");
    parse("[]", "", "<json type=\"array\"/>");
    parse("{}", "", "<json type=\"object\"/>");
    parse("{ \"\\t\" : 0 }", "",
        "<json type=\"object\"><_0009 type=\"number\">0</_0009></json>");
    parse("{ \"a\" :0 }", "", "<json type=\"object\"><a type=\"number\">0</a></json>");
    parse("{ \"\" : 0 }", "", "<json type=\"object\"><_ type=\"number\">0</_></json>");
    parse("{ \"\" : 0.0e0 }", "", "...<_ type=\"number\">0.0e0</_>");
    parse("{ \"\" : null }", "", "...<_ type=\"null\"/>");
    parse("{ \"\" : true }", "", "...<_ type=\"boolean\">true</_>");
    parse("{ \"\" : {} }", "", "... type=\"object\"><_ type=\"object\"/>");
    parse("{ \"\" : [] }", "", "... type=\"object\"><_ type=\"array\"/>");
    parse("{ \"A\" : 0, \"B\": 1 }", "",
        "... type=\"object\"><A type=\"number\">0</A><B type=\"number\">1</B>");
    parse("{ \"O\" : [ 1 ] }", "", "...<O type=\"array\"><_ type=\"number\">1</_></O>");
    parse("{ \"A\" : [ 0, 1 ] }", "",
        "...<A type=\"array\"><_ type=\"number\">0</_><_ type=\"number\">1</_>");
    parse("{ \"\" : 0.0 }", "", "...>0.0<");

    // merging data types
    parse("[]", "'merge': true()", "<json arrays=\"json\"/>");
    parse("{}", "'merge': true()", "<json objects=\"json\"/>");
    parse("{ \"\\t\" : 0 }", "'merge': true()",
        "<json objects=\"json\" numbers=\"_0009\"><_0009>0</_0009></json>");
    parse("{ \"a\" :0 }", "'merge': true()",
        "<json objects=\"json\" numbers=\"a\"><a>0</a></json>");
    parse("{ \"\" : 0 }", "'merge': true()",
        "<json objects=\"json\" numbers=\"_\"><_>0</_></json>");
    parse("{ \"\" : 0.0e0 }", "'merge': true()", "...<_>0.0e0</_>");
    parse("{ \"\" : null }", "'merge': true()", "...<_/>");
    parse("{ \"\" : true }", "'merge': true()", "...<_>true</_>");
    parse("{ \"\" : {} }", "'merge': true()", "... objects=\"json _\"><_/>");
    parse("{ \"\" : [] }", "'merge': true()", "... objects=\"json\" arrays=\"_\"><_/>");
    parse("{ \"A\" : 0, \"B\": 1 }", "'merge': true()",
        "... objects=\"json\" numbers=\"A B\"><A>0</A><B>1</B>");
    parse("{ \"O\" : [ 1 ] }", "'merge': true()",
        "... objects=\"json\" arrays=\"O\" numbers=\"_\"><O><_>1</_></O>");
    parse("{ \"A\" : [ 0, 1 ] }", "'merge': true()",
        "... objects=\"json\" arrays=\"A\" numbers=\"_\"><A><_>0</_><_>1</_>");
    // merged type attributes are in document order
    query("let $r := json:parse('{ \"a\": { \"a\": true, \"c\": 1 } }', { 'merge': true() })/json "
        + "return string-join(($r//c | $r/a/@type | $r/@numbers | $r/a/a) ! name(), ' ')",
        "numbers type a c");

    // errors
    parseError("", "");
    parseError("{", "");
    parseError("{ \"", "");
    parseError("{ \"\" : 00 }", "");
    parseError("{ \"\" : 0. }", "");
    parseError("{ \"\\c\" : 0 }", "");
    parseError("{ \"\" : 0e }", "");
    parseError("{ \"\" : 0.1. }", "");
    parseError("{ \"\" : 0.1e }", "");
    parseError("{ \"a\" : 0 }}", "");
    parseError("{ \"a\" : 0, }", "'liberal': false()");
  }

  /** Duplicate keys, 'use-first' policy: the suppressed value and its nested content is dropped. */
  @Test public void parseDuplicates() {
    final String first = "<json type=\"object\"><x type=\"number\">1</x></json>";
    final String opt = "'duplicates': 'use-first'";
    // scalar duplicate
    parse("{ \"x\": 1, \"x\": 2 }", opt, first);
    // object duplicate (and its nested pairs) must not leak through
    parse("{ \"x\": 1, \"x\": { \"y\": 2 } }", opt, first);
    // array duplicate (and its items) must not leak through
    parse("{ \"x\": 1, \"x\": [ 1, 2 ] }", opt, first);
    // deeply nested duplicate value
    parse("{ \"x\": 1, \"x\": { \"y\": { \"z\": 2 } } }", opt, first);
    // duplicate within the suppressed value
    parse("{ \"x\": 1, \"x\": { \"y\": 1, \"y\": 2 } }", opt, first);
    // a valid container sibling after a suppressed duplicate is still emitted
    parse("{ \"x\": 1, \"x\": { \"y\": 2 }, \"z\": { \"w\": 3 } }", opt,
        "<json type=\"object\"><x type=\"number\">1</x><z type=\"object\">" +
        "<w type=\"number\">3</w></z></json>");

    // same suppression for the 'attributes' format
    final String attsOpt = opt + ", 'format': 'attributes'";
    final String attsFirst =
        "<json type=\"object\"><pair name=\"x\" type=\"number\">1</pair></json>";
    parse("{ \"x\": 1, \"x\": { \"y\": 2 } }", attsOpt, attsFirst);
    parse("{ \"x\": 1, \"x\": [ 1, 2 ] }", attsOpt, attsFirst);

    // same suppression for the 'w3-xml' format, as used by fn:json-to-xml
    final String basicOpt = opt + ", 'format': 'w3-xml'";
    final String basicFirst = "<map xmlns=\"http://www.w3.org/2005/xpath-functions\">" +
        "<number key=\"x\">1</number></map>";
    parse("{ \"x\": 1, \"x\": { \"y\": 2 } }", basicOpt, basicFirst);
    parse("{ \"x\": 1, \"x\": [ 1, 2 ] }", basicOpt, basicFirst);
  }

  /** Coverage for every value of the 'duplicates' option and its per-format defaults. */
  @Test public void parseDuplicatesPolicies() {
    final Function func = _JSON_PARSE;
    final String in = "{ \"x\": 1, \"x\": 2 }";

    // tree formats (direct): reject errors, use-first keeps the first, use-last is unsupported,
    // retain keeps both; the default for non-W3 formats is 'use-first'
    final String one = "<json type=\"object\"><x type=\"number\">1</x></json>";
    final String two =
        "<json type=\"object\"><x type=\"number\">1</x><x type=\"number\">2</x></json>";
    error(func.args(in, " { 'duplicates': 'reject' }"), JSON_PARSE_X);
    query(func.args(in, " { 'duplicates': 'use-first' }"), one);
    error(func.args(in, " { 'duplicates': 'use-last' }"), JSON_OPTIONS_X);
    query(func.args(in, " { 'duplicates': 'retain' }"), two);
    query(func.args(in), one);

    // xquery format (maps): reject errors, use-first/use-last select a value, retain is unsupported
    error(func.args(in, " { 'format': 'w3', 'duplicates': 'reject' }"), JSON_PARSE_X);
    query(func.args(in, " { 'format': 'w3', 'duplicates': 'use-first' }"), "{\"x\":1}");
    query(func.args(in, " { 'format': 'w3', 'duplicates': 'use-last' }"), "{\"x\":2}");
    error(func.args(in, " { 'format': 'w3', 'duplicates': 'retain' }"), JSON_OPTIONS_X);

    // W3 XML format (basic): the default is 'retain' (both kept), use-last is unsupported
    query(func.args(in, " { 'format': 'w3-xml' }"), "<map xmlns=\"http://www.w3.org/2005/" +
        "xpath-functions\"><number key=\"x\">1</number><number key=\"x\">2</number></map>");
    error(func.args(in, " { 'format': 'w3-xml', 'duplicates': 'use-last' }"), JSON_OPTIONS_X);

    // jsonml rejects duplicate object keys regardless of the chosen policy
    error(func.args("[ \"a\", { \"b\": \"1\", \"b\": \"2\" } ]",
        " { 'format': 'jsonml', 'duplicates': 'retain' }"), JSON_PARSE_X);

    // the wrapped json:* error messages must stay intact (no truncation to '1' or 'duplicates')
    final String dup = "{\"x\":1,\"x\":2}";
    query("try { " + func.args(dup, " { 'duplicates': 'reject' }") +
        " } catch * { $err:description }", "(1:11): Key \"x\" occurs more than once.");
    query("try { " + func.args(dup, " { 'duplicates': 'use-last' }") +
        " } catch * { $err:description }",
        "'duplicates':'use-last' is not supported by the target format.");
  }

  /** Test method. */
  @Test public void parseJsonML() {
    parse("[ \"a\" ]", "'format': 'jsonml'", "<a/>");
    parse("[ \"a\", \"A\" ]", "'format': 'jsonml'", "<a>A</a>");
    parse("[ \"a\", { \"b\": \"c\" } ]", "'format': 'jsonml'", "<a b=\"c\"/>");
    parse("[ \"a\", { \"b\": \"\", \"c\": \"\" } ]", "'format': 'jsonml'", "<a b=\"\" c=\"\"/>");

    // adjacent strings are merged to a single text node
    query("json:parse('[ \"a\", \"b\", \"c\", [ \"d\", \"e\" ], \"f\", \"\", \"g\" ]', " +
        "{ 'format': 'jsonml' })//text()/string()", "bc\ne\nfg");

    // namespace declarations are ignored
    query("json:parse('[ \"a\", { \"xmlns\": \"u\", \"b\": \"c\" } ]', " +
        "{ 'format': 'jsonml' })/a/@*/name()", "b");
    // attributes after text
    parseError("[ \"a\", \"b\", { \"c\": \"\" } ]", "'format': 'jsonml'");
    // duplicate attribute
    parseError("[ \"a\", { \"b\": \"\", \"b\": \"\" } ]", "'format': 'jsonml'");
  }

  /** Test method. */
  @Test public void parseW3() {
    final Function func = _JSON_PARSE;
    // queries
    String options = " { 'format': 'w3' }";
    query(func.args("{}", options), "{}");
    query(func.args("{\"A\":1}", options), "{\"A\":1}");
    query(func.args("{\"\":null}", options), "{\"\":()}");

    query(func.args("[]", options), "[]");
    query(func.args("[\"A\"]", options), "[\"A\"]");
    query(func.args("[1,true]", options), "[1,true()]");

    query(func.args("1", options), 1);
    query(func.args("\"f\"", options), "f");
    query(func.args("false", options), false);
    query(func.args("null", options), "");

    query(func.args("1234567890123456789012345678901234567890", options), "1.2345678901234568e+39");
    query(func.args("1234567890123456789012345678901234567890" +
        ".123456789012345678901234567890123456789", options), "1.2345678901234568e+39");
    query(func.args("1234567890123456789012345678901234567890" +
        "e1234567890123456789012345678901234567890", options), "INF");
    query(func.args("0E1", options), 0);
    query(func.args("0E-1", options), 0);
    query(func.args("0E+1", options), 0);
    query(func.args("-0E+1", options), "-0");
    query(func.args("0E00", options), 0);
    query(func.args("123e-123", options), "1.23e-121");
    query(func.args("123.4e-123", options), "1.234e-121");
    query(func.args("123.456E0001", options), "1234.56");
    query(func.args("-123.456E0001", options), "-1234.56");
    query(func.args("[ -123.456E0001, 0 ]", options), "[-1234.56,0]");

    options = " { 'format': 'w3', 'number-format': 'decimal' }";
    String input = "1234567890123456789012345678901234567890";
    query(func.args(input, options), input);
    input = "1234567890123456789012345678901234567890.123456789012345678901234567890123456789";
    query(func.args(input, options), input);
  }

  /** Tests the configuration argument of {@code json:parse(...)}. */
  @Test public void parseConfig() {
    final Function func = _JSON_PARSE;
    // queries
    query(func.args("[\"A\",{\"B\":\"C\"}]",
        " { 'format': 'jsonml' }"),
        "<A B=\"C\"/>");
    query("array:size(" + func.args("[\"A\",{\"B\":\"C\"}]",
        " { 'format': 'w3' }") + ')',
        2);
    query(func.args("\"\\t\\u000A\"",
        " { 'format': 'w3', 'escape': true(), 'liberal': true() }"),
        "\\t\\n");
    query("string-to-codepoints(" + func.args("\"\\t\\u000A\"",
        " { 'format': 'w3', 'escape': false(), 'liberal': true() }") + ')',
        "9\n10");
    // control characters U+007F to U+009F are escaped as well
    query(func.args("\"\\u007F\\u0080\\u009F\"", " { 'format': 'w3', 'escape': true() }"),
        "\\u007F\\u0080\\u009F");
    query("string-to-codepoints(" + func.args("\"\\u007F\"",
        " { 'format': 'w3', 'escape': false() }") + ')', 127);

    error(func.args("42", " { 'spec': 'garbage' }"), INVALIDOPTION_X);

    // escape cannot be combined with a fallback function; the json:options message must pass
    // through the wrapping intact (regression for the JSON_OPTIONS_X template)
    final String escFb = " { 'escape': true(), 'fallback': fn($s) { $s } }";
    error(func.args("\"x\"", escFb), JSON_OPTIONS_X);
    query("try { " + func.args("\"x\"", escFb) + " } catch * { $err:description }",
        "Escape cannot be combined with fallback function.");
  }

  /** Tests the json-lines option of {@code json:parse(...)}. */
  @Test public void parseJsonLines() {
    final Function func = _JSON_PARSE;
    final String w3 = " { 'json-lines': true(), 'format': 'w3' }";
    query(func.args("{\"a\":1}\n{\"a\":2}", w3) + " ! ?a", "1\n2");
    query(func.args("\n1\n\n2\n", w3), "1\n2");
    query(func.args("[\n1\n]\n2", w3) + " => count()", 2);
    query(func.args("null\n1", w3), 1);
    query(func.args("", w3), "");
    query(func.args("1\n2", " { 'json-lines': true() }") + " ! string()", "1\n2");
    // type information is merged per document
    query(func.args("{\"a\":1}\n{\"b\":2}", " { 'json-lines': true(), 'merge': true() }") +
        "[2]/json/@numbers ! string()", "b");

    error(func.args("1 2", w3), JSON_PARSE_X);
    error(func.args("[1][2]", w3), JSON_PARSE_X);
    error(func.args("[1]\n[2][3]", w3), JSON_PARSE_X);
    error(func.args("{\n} {}", w3), JSON_PARSE_X);
    error(PARSE_JSON.args("1", " { 'json-lines': true() }"), INVALIDOPTION_X);
  }

  /** Test method. */
  @Test public void parseElements() {
    final Function func = _JSON_PARSE;
    final String opt = "'format': 'w3-mapping'";
    parse("{ \"name\": { \"first\": \"Jane\", \"middle\": [ \"E\", \"M\" ] } }", opt,
        "<name><first>Jane</first><middle>E</middle><middle>M</middle></name>");
    parse("{ \"a\": 1 }", opt, "<a>1</a>");
    parse("{ \"a\": 12345678901234567890 }", opt, "<a>12345678901234567890</a>");
    query(func.args("{ \"a\": 12345678901234567890 }", " { " + opt +
        ", 'number-format': 'double' }") + " => string() => contains('E')", true);
    query(func.args("{ \"a\": 1 }", " { " + opt + " }") + " instance of document-node()", true);
    query(func.args("{ \"a\": null }", " { " + opt + " }") +
        "/a/@Q{http://www.w3.org/2001/XMLSchema-instance}nil => string()", "true");

    // root element, plan, options of fn:map-to-element
    parse("[ 1, 2 ]", opt + ", 'mapping': { 'root': 'json', 'plan': { 'json': { 'layout': " +
        "'list', 'child': 'n' } } }", "<json><n>1</n><n>2</n></json>");
    parse("{ \"a\": 1, \"b\": 2 }", opt + ", 'mapping': { 'root': 'json' }",
        "<json><a>1</a><b>2</b></json>");
    parse("{ \"p\": { \"_id\": \"x\" } }", opt + ", 'mapping': { 'attribute-marker': '_' }",
        "<p id=\"x\"/>");
    error(func.args("{}", " { " + opt + ", 'mapping': { 'x': 1 } }"), INVALIDOPTION_X);
    query(func.args("{\"a\":1}\n{\"a\":2}", " { " + opt + ", 'json-lines': true() }") +
        " => count()", 2);

    // strict conversion: single-entry maps, valid names
    error(func.args("[ 1 ]", " { " + opt + " }"), JSON_PARSE_X);
    error(func.args("{ \"a\": 1, \"b\": 2 }", " { " + opt + " }"), JSON_PARSE_X);
    error(func.args("{ \"a b\": 1 }", " { " + opt + " }"), JSON_PARSE_X);

    // options are specific to the format
    error(func.args("{}", " { 'root': 'json' }"), INVALIDOPTION_X);
    error(func.args("{}", " { 'format': 'w3', 'mapping': {} }"), INVALIDOPTION_X);
    error(func.args("{}", " { " + opt + ", 'null': 0 }"), INVALIDOPTION_X);
  }

  /** Test method. */
  @Test public void serializeElements() {
    final Function func = _JSON_SERIALIZE;
    final String opt = "'format': 'w3-mapping'";
    serial("<name><first>Jane</first></name>", opt, "{\"name\":{\"first\":\"Jane\"}}");
    serial("document { <json><a>1</a></json> }", opt + ", 'mapping': { 'root': 'json' }",
        "{\"a\":1}");
    serial("<a>x</a>", opt + ", 'mapping': { 'plan': { 'a': { 'layout': 'simple', 'type': " +
        "'boolean' } }, 'liberal': true() }", "{\"a\":\"x\"}");
    error(func.args(" <a>x</a>", " { " + opt +
        ", 'mapping': { 'plan': { 'a': { 'layout': 'simple', 'type': 'boolean' } } } }"),
        JSON_SERIALIZE_X);
    error(func.args(" <a/>", " { " + opt + ", 'mapping': { 'root': 'json' } }"),
        JSON_SERIALIZE_X);
    error(func.args(" document { 'x' }", " { " + opt + " }"), JSON_SERIALIZE_X);

    // round trip
    final String json = "{\"a\":[1,2],\"b\":\"x\"}";
    final String opts = " { " + opt + ", 'mapping': { 'root': 'json', 'plan': { 'json': { " +
        "'layout': 'record' } } } }";
    query(func.args(' ' + _JSON_PARSE.args(json, opts), opts), json);

    // options are specific to the format
    error(func.args(" <json type='object'/>", " { 'root': 'json' }"), INVALIDOPTION_X);
    error(func.args(" <json type='object'/>", " { 'mapping': { 'liberal': true() } }"),
        INVALIDOPTION_X);
    query(SERIALIZE.args(" <a/>", " { 'method': 'json', 'json': { " + opt + " } }"),
        "{\"a\":\"\"}");
    query(SERIALIZE.args(" document { <json><a>1</a></json> }", " { 'method': 'json', " +
        "'json': { " + opt + ", 'mapping': { 'root': 'json' } } }"), "{\"a\":1}");
    error(SERIALIZE.args(" <json type='object'/>", " { 'method': 'json', 'json': { " +
        "'mapping': { 'root': 'json' } } }"), SERPARAM_X);
  }

  /** Test method. */
  @Test public void serialize() {
    serial("<json type='object'/>", "", "{}");
    serial("<json objects='json'/>", "", "{}");
    serial("<json type='array'/>", "", "[]");
    serial("<json arrays='json'/>", "", "[]");
    serial("<json type='number'>1</json>", "", 1);
    serial("<json type='array'><_ type='null'/></json>", "", "[null]");
    serial("<json type='array'><_ type='string'/></json>", "", "[\"\"]");
    serial("<json type='array'><_ type='string'>x</_></json>", "", "[\"x\"]");
    serial("<json type='array'><_ type='number'>1</_></json>", "", "[1]");
    serial("<json numbers=\"_\" type='array'><_>1</_></json>", "", "[1]");
    serial("<json type='object'><city>Kraków</city></json>", "", "{\"city\":\"Kraków\"}");
    serial("<Kraków a='Kraków'>Kraków</Kraków>", "'format': 'jsonml'",
        "[\"Kraków\", {\"a\":\"Kraków\"},\"Kraków\"]");
    serial("text { 'x' }", "'format': 'jsonml'", "\"x\"");

    // numbers are normalized
    query("for $n in ('+1', '-01', '00', '.5', '-.5', '1.', '1.e5', ' 1 ', '1E+5') return " +
        _JSON_SERIALIZE.args(" <json type='number'>{ $n }</json>"),
        "1\n-1\n0\n0.5\n-0.5\n1.0\n1.0e5\n1\n1E+5");
    serial("<json type='number'>1<!--c-->.5</json>", "", "1.5");
    serial("<json type='object'><pair name='a' type='number'>+1</pair></json>",
        "'format': 'attributes'", "{\"a\":1}");
    for(final String number : new String[] { "-+1", "+-1", ".", "-.", ".e5", "1e", "1.5." }) {
      serialError("<json type='number'>" + number + "</json>", "");
    }
    serialError("<json type='number'>INF</json>", "");
    serialError("<json type='number'><!--c--></json>", "");

    // booleans
    serial("<json type='boolean'>tr<!--c-->ue</json>", "", true);
    serialError("<json type='boolean'>true<!--c-->true</json>", "");
    serialError("<json type='boolean'><!--c--></json>", "");

    // text nodes separated by comments or processing instructions
    serial("<json>x<!--c-->y</json>", "", "\"xy\"");
    serial("<json type='object'><a>x<?p?>y</a></json>", "", "{\"a\":\"xy\"}");
    serial("<json type='array'><_><!--c--></_><_ type='null'><!--c--></_></json>", "",
        "[\"\",null]");

    serialError("<json type='o'/>", ""); // invalid type
    serialError("<json type='array'><_ type='number'/></json>", ""); // value needed
    serialError("<json type='array'><_ type='boolean'/></json>", ""); // value needed
    serialError("<json type='array'><_ type='null'>x</_></json>", ""); // no value
  }

  /** Bidirectional tests. */
  @Test public void serializeParse() {
    query("json:serialize(<x xmlns='X'>{ json:parse('{}') }</x>/*)", "{}");
  }

  /**
   * Runs the specified query.
   * @param input query input
   * @param options options
   * @param expected expected result
   */
  private static void parse(final String input, final String options, final Object expected) {
    query(input, options, expected, _JSON_PARSE);
  }

  /**
   * Runs the specified query.
   * @param input query input
   * @param options options
   * @param expected expected result
   */
  private static void serial(final String input, final String options, final Object expected) {
    query(' ' + input, options, expected, _JSON_SERIALIZE);
  }

  /**
   * Tests a query which yields an error.
   * @param input query input
   * @param options options
   * @param expected expected result
   * @param function function
   */
  private static void query(final String input, final String options, final Object expected,
      final Function function) {

    final String query = options.isEmpty() ? function.args(input) :
      function.args(input, " { " + options + " }");
    final String exp = expected.toString();
    if(exp.startsWith("...")) {
      contains(query, exp.substring(3));
    } else {
      query(query, expected);
    }
  }

  /**
   * Tests a query which yields an error.
   * @param input query input
   * @param options options
   */
  private static void parseError(final String input, final String options) {
    error(input, options, _JSON_PARSE);
  }

  /**
   * Tests a query which yields an error.
   * @param input query input
   * @param options options
   */
  private static void serialError(final String input, final String options) {
    error(' ' + input, options, _JSON_SERIALIZE);
  }

  /**
   * Tests a query which yields an error.
   * @param input query input
   * @param options options
   * @param function function
   */
  private static void error(final String input, final String options, final Function function) {
    final String query = function.args(input, " { " + options + " }");
    error(query, INVALIDOPTION_X, JSON_PARSE_X, PARSE_JSON_X_X_X, JSON_SERIALIZE_X);
  }
}
