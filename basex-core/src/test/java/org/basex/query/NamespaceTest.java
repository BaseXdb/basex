package org.basex.query;

import static org.basex.core.Text.*;
import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.basex.util.Token.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.data.*;
import org.basex.io.*;
import org.basex.query.expr.index.*;
import org.basex.query.util.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.junit.jupiter.api.Test;

/**
 * This class tests namespaces.
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
public final class NamespaceTest extends SandboxTest {
  /** Test documents. */
  private static final String[][] DOCS = {
    { "d1", "<x/>" },
    { "d2", "<x xmlns='xx'/>" },
    { "d3", "<a:x xmlns:a='aa'><b:y xmlns:b='bb'/></a:x>" },
    { "d4", "<a:x xmlns:a='aa'><a:y xmlns:b='bb'/></a:x>" },
    { "d5", "<a:x xmlns:a='aa'/>" },
    { "d6", "<a:x xmlns='xx' xmlns:a='aa'><a:y xmlns:b='bb'/></a:x>" },
    { "d7", "<x xmlns='xx'><y/></x>" },
    { "d8", "<a><b xmlns='B'/><c/></a>" },
    { "d9", "<a xmlns='A'><b><c/><d xmlns='D'/></b><e/></a>" },
    { "d10", "<a xmlns='A'><b><c/><d xmlns='D'><g xmlns='G'/></d></b><e/></a>"},
    { "d11", "<a xmlns='A'><b xmlns:ns1='AA'><d/></b><c xmlns:ns1='AA'>" +
    "<d/></c></a>" },
    { "d12", "<a><b/><c xmlns='B'/></a>" },
    { "d13", "<a><b xmlns='A'/></a>" },
    { "d14", "<a xmlns='A'><b xmlns='B'/><c xmlns='C'/></a>" },
    { "d15", "<a xmlns='A'><b xmlns='B'/><c xmlns='C'><d xmlns='D'/></c>" +
    "<e xmlns='E'/></a>" },
    { "d16", "<a><b/></a>" },
    { "d17", "<ns:a xmlns:ns='NS'><b/></ns:a>" },
    { "d18", "<n xmlns:ns='ns'><a/></n>"},
    { "d19", "<x:n xmlns:x='X'/>"},
    { "d20", "<x:a xmlns:x='A'><x:b xmlns:x='B'/><x:c/></x:a>"},
    { "d21", "<n><a xmlns:p1='u1'><b xmlns:p2='u2'/></a><c/></n>"}
  };

  /** Simple tests. */
  @Test public void simple() {
    query("string(namespace-uri-for-prefix('xml', <X/>))", "http://www.w3.org/XML/1998/namespace");
    query("string(namespace-uri-for-prefix('xs', <X/>))", "");
    query("string(namespace-uri-for-prefix('xs', <xs:X/>))", "http://www.w3.org/2001/XMLSchema");
    query("count(string(namespace-uri-for-prefix((), <X/>)))", 1);
    query("count(string(namespace-uri-for-prefix('', <X/>)))", 1);
    query("count(namespace-uri-for-prefix('', <a/>))", 0);
    query("count(namespace-uri-for-prefix((), <a/>))", 0);
    query("count(namespace-uri-for-prefix('', <a xmlns=''/>))", 0);
    query("count(namespace-uri-for-prefix((), <a xmlns=''/>))", 0);
    query("string(<x xmlns:n='U' a='{ namespace-uri-for-prefix('n', <n:x/>) }'/>/@a)", "U");
    query("string(<x a='{ namespace-uri-for-prefix('n', <n:x/>) }' xmlns:n='U'/>/@a)", "U");

    query("string(<e xmlns:p='u'>{ namespace-uri(<p:e/>) }</e>)", "u");
    query("string(<e xmlns='u'>{ namespace-uri(<a/>) }</e>)", "u");
    query("string(<e>{ namespace-uri(<a/>) }</e>)", "");
    query("declare default element namespace 'u'; string(<e>{ namespace-uri(<a/>) }</e>)", "u");
    query("string(<e xmlns='u'>{namespace-uri-from-QName(xs:QName('a'))}</e>)", "u");

    query("string(element { QName('U', 'p:e') } { in-scope-prefixes(<e/>) })", "xml");
    query("number(<e xmlns:p='u'>{count(in-scope-prefixes(<e p:x='a'/>))}</e>)", 2);
    query("declare default element namespace 'x'; count(in-scope-prefixes(<a/>))", 2);
    query("declare default element namespace 'x'; count(in-scope-prefixes(<a xmlns=''/>))", 1);
    query("declare default element namespace 'x'; count(in-scope-prefixes(<a xmlns=''/>))", 1);
    query("declare default element namespace 'x'; count(<a xmlns='y'/>/self::Q{y}a)", 1);
    query("declare default element namespace 'x'; count(<a xmlns=''/>/self::Q{}a)", 1);

    query("exists(<e xmlns:p='u'>{ <a/>/p:x }</e>)", true);
    query("count(namespace p { 'u' })", 1);

    query("string(<e a='{ <e>X</e>/self::e }' xmlns='A'/>/@*)", "X");

    query("<_ xmlns='a'>{ namespace { '' } { 'a' } }</_> ! name()", "_");
    query("<_ xmlns='a'>{ element E { namespace { '' } { 'a' } } }</_> ! name()", "_");
    query("<_:_ xmlns:_='_'>{ namespace { '' } { 'b' } }</_:_> ! name()", "_:_");

    query("declare namespace p = 'A'; <p:l>{ namespace p { 'B' } }</p:l> => in-scope-prefixes()",
        "p\np_1\nxml");

    query("<e xmlns='E'/> -> namespace-uri()", "E");
    query("<a:e xmlns:a='A'/> -> namespace-uri()", "A");
    query("<e a='{<e b:a='42' xmlns:b='N'/>/@a:a}' xmlns:a='N'/>/@a -> data()", 42);
    query("<e a='{<x a:b='42' xmlns:a='A'/>/@Q{A}b}'/>/@a -> data()", 42);
    query("<e a='{<f xmlns='N'/> -> namespace-uri()}'/>/@a -> data()", "N");
    query("<e a:a='42' xmlns:a='A'/>/@*:a -> namespace-uri()", "A");
    query("<e a='{f:identity(42)}' xmlns:f='http://www.w3.org/2005/xpath-functions'/>/@a -> data()",
        42);
    query("<e a='{let $x:v := 42 return $y:v}' xmlns:x='N' xmlns:y='N'/>/@a -> data()", 42);
    query(
        "<e a='{0 cast as type:byte}' xmlns:type='http://www.w3.org/2001/XMLSchema'/>/@a -> data()",
        0);

    error("<e a='{f:identity(42)}'/>", NOURI_X);
    error("<e xmlns:a='A' xmlns:a='B'/>", DUPLNSDEF_X);
    error("<e xmlns:xml='X'/>", BINDXML_X);
  }

  /** Two-pass parsing of attributes. */
  @Test public void attributeValueSkip() {
    for(final String query : new String[] {
      "<e a='{1}' xmlns:p='u'/>",
      "<e a='{1 < 2}'/>",
      "<e a='{1 <= 2}'/>",
      "<e a='{let $r := <r><a/><b/></r> return $r/a << $r/b}'/>",
      "<e a='{(1, 2)[. > 1]}'/>",
      "<e a='{<x y=\"1\"/>/@y}'/>",
      "<e a='{<x b=\"{1}\">{2}</x>/@b}'/>",
      "<e a='{<x>{{ }}</x>}'/>",
      "<e a='{<x><![CDATA[ } { ]]></x>}'/>",
      "<e a='{<x><!-- } --></x>}'/>",
      "<e a='{<?t }{ ?>}'/>",
      "<e a='{ (: } { :) 1 }'/>",
      "declare namespace pr = 'u'; <e a='{ (# pr:x } { #) { 1 } }'/>",
      "<e a='{ \"}{\" }'/>",
      "<e a='{ \"a\"\"b\" }'/>",
      "<e a='{ ``[ text } end ]`` }'/>",
      "<e a='{ `x{1}y` }'/>",
      "<e a='{ 1 instance of Q{http://www.w3.org/2001/XMLSchema}integer }'/>",
      "<e a='{{lit}}'/>",
      "<e a=\"say \"\"hi\"\"\"/>",
      "<e a='{1}' xmlns:m='http://www.w3.org/2005/xpath-functions' b='{m:abs(-2)}'/>",
      "<e a=\"{ for $i in 1 return <c>it's</c> }\"/>",
      "<e a=\"{ if(true()) then <c>{{</c> else () }\"/>",
      "<e a='{ <x><b>2</b></x>/(1 <b) }'/>",
      "<e a='{ <x><b>1</b></x>/(1 instance of xs:integer? <b) }'/>",
      "<e a='{ <x><b>1</b></x>/(1 instance of xs:integer+ <b) }'/>",
      "<e a='{ <x><b>1</b></x>/(<b>0</b> <b) }'/>",
      "<e a='{ 1 + <b>1</b> }'/>",
    }) query(query);
  }

  /** Simple tests. */
  @Test public void invalidNamespaces() {
    error("namespace p { '' }", CNINVNS_X);
    error("namespace p { 'http://www.w3.org/2000/xmlns/' }", CNINVNS_X);

    error("namespace xml { '' }", CNXML);
    error("namespace xml { 'http://www.w3.org//XML/1998/namespace' }", CNXML);

    error("namespace xmlns { 'u' }", CNINV_X);

    error("declare copy-namespaces no-preserve no-inherit; 1", WRONGCHAR_X_X);
    error("declare namespace = 'x'; 1", NONAME_X);
  }

  /** Duplicate namespaces. */
  @Test public void duplicateNamespaces() {
    error("<e xmlns='x'>{ namespace { '' } { 'B' } }</e>",
        DUPLNSCONS_X);
    error("<_ xmlns='a'>{ namespace { '' } { 'B' } }</_>",
        DUPLNSCONS_X);
    // inherited namespaces are overridden by namespace nodes
    query("<_ xmlns='A'>{ element E { namespace { '' } { 'B' } } }</_>",
        "<_ xmlns=\"A\"><_1:E xmlns=\"B\" xmlns:_1=\"A\"/></_>");
    query("<x xmlns='a'>{ element { QName('v', 'e') } { namespace { '' } { 'u' } } }</x>",
        "<x xmlns=\"a\"><_1:e xmlns=\"u\" xmlns:_1=\"v\"/></x>");
    query("declare default element namespace 'a'; element e { namespace { '' } { 'u' } }",
        "<_1:e xmlns=\"u\" xmlns:_1=\"a\"/>");

    error("element e { namespace { '' } { 'u' } }",
        EMPTYNSCONS);
    error("<e xmlns=''>{ namespace { '' } { 'B' } }</e>",
        EMPTYNSCONS);
    error("let $e := element E { namespace { '' } { 'B' } } return <_ xmlns='A'>{ $e }</_>",
        EMPTYNSCONS);

    query("element Q{x}a { attribute a {}," +
        "element Q{x}b { namespace { '' } { 'x' } } } ! local-name(.)", "a");
    query("element Q{x}a { attribute a {} update {}," +
        "element Q{x}b { namespace { '' } { 'x' } } } ! local-name(.)", "a");

    // prefixes of namespace nodes are never changed
    error("<e xmlns:p='u'>{ namespace p { 'v' } }</e>", DUPLNSCONS_X);
    error("<p:e xmlns:p='u'>{ namespace p { 'v' } }</p:e>", DUPLNSCONS_X);
    query("<e xmlns:p='u'>{ namespace p { 'u' } }</e>", "<e xmlns:p=\"u\"/>");
    // an undeclared default namespace is no binding
    query("<p:e xmlns:p='x' xmlns=''>{ namespace { '' } { 'y' } }</p:e>",
        "<p:e xmlns:p=\"x\" xmlns=\"y\"/>");
    // prefixes of node names are changed instead
    query("element { QName('v', 'p:e') } { namespace p { 'u' } }",
        "<p_1:e xmlns:p=\"u\" xmlns:p_1=\"v\"/>");
    query("element { QName('v', 'e') } { namespace { '' } { 'u' } }",
        "<_1:e xmlns=\"u\" xmlns:_1=\"v\"/>");
  }

  /**
   * Checks if namespace hierarchy structure is updated correctly on the
   * descendant axis after a NSNode has been inserted.
   */
  @Test public void insertIntoShiftPreValues() {
    create(12);
    query("insert node <b xmlns:ns='A'/> into" + _DB_GET.args("d12") + "/*:a/*:b");
    assertEquals(NL +
        "  Pre[3] xmlns:ns=\"A\"" + NL +
        "  Pre[4] xmlns=\"B\"",
        context.data().nspaces.toString());
  }

  /**
   * Checks if namespace hierarchy structure is updated correctly on the
   * descendant axis after a NSNode has been inserted.
   */
  @Test public void insertIntoShiftPreValues2() {
    create(13);
    query("insert node <c/> as first into" + _DB_GET.args("d13") + "/a");
    assertEquals(NL +
        "  Pre[3] xmlns=\"A\"",
        context.data().nspaces.toString());
  }

  /**
   * Checks if namespace hierarchy structure is updated correctly on the
   * descendant axis after a NSNode has been inserted.
   */
  @Test public void insertIntoShiftPreValues3() {
    create(14);
    query("insert node <n xmlns='D'/> into" + _DB_GET.args("d14") + "/*:a/*:b");
    assertEquals(NL +
        "  Pre[1] xmlns=\"A\"" + NL +
        "    Pre[2] xmlns=\"B\"" + NL +
        "      Pre[3] xmlns=\"D\"" + NL +
        "    Pre[4] xmlns=\"C\"",
        context.data().nspaces.toString());
  }

  /**
   * Checks if namespace hierarchy structure is updated correctly on the
   * descendant axis after a NSNode has been deleted.
   */
  @Test public void deleteShiftPreValues() {
    create(12);
    query("delete node" + _DB_GET.args("d12") + "/a/b");
    assertEquals(NL +
        "  Pre[2] xmlns=\"B\"",
        context.data().nspaces.toString());
  }

  /**
   * Checks if namespace hierarchy structure is updated correctly on the
   * descendant axis after a NSNode has been deleted.
   */
  @Test public void deleteShiftPreValues2() {
    create(14);
    query("delete node" + _DB_GET.args("d14") + "/*:a/*:b");
    assertEquals(NL +
        "  Pre[1] xmlns=\"A\"" + NL +
        "    Pre[2] xmlns=\"C\"",
        context.data().nspaces.toString());
  }

  /**
   * Checks if namespace hierarchy structure is updated correctly on the
   * descendant axis after a NSNode has been deleted.
   */
  @Test public void deleteShiftPreValues3() {
    create(15);
    query("delete node" + _DB_GET.args("d15") + "/*:a/*:c");
    assertEquals(NL +
        "  Pre[1] xmlns=\"A\"" + NL +
        "    Pre[2] xmlns=\"B\"" + NL +
        "    Pre[3] xmlns=\"E\"",
        context.data().nspaces.toString());
  }

  /**
   * Checks if namespace hierarchy structure is updated correctly on the
   * descendant axis after a NSNode has been deleted.
   */
  @Test public void deleteShiftPreValues4() {
    create(16);
    query("delete node" + _DB_GET.args("d16") + "/a/b");
    assertTrue(context.data().nspaces.toString().isEmpty());
  }

  /** Bulk updates and single updates yield the same namespace nodes. */
  @Test public void bulkUpdates() {
    final String[] updates = {
      "delete node $n",
      "rename node $n as QName('N' || db:node-id($n), 'n' || db:node-id($n) || ':n')",
      "replace node $n with <r xmlns:r='R'><s xmlns:s='S'/></r>",
      "insert node <i:i xmlns:i='I'/> into $n",
      "insert node (<j/>, <j xmlns:j='J'><k xmlns:k='K'/></j>) before $n",
      "insert node (attribute { QName('A', 'a:a') } {}, attribute { QName('B', 'b:b') } {}) into $n"
    };
    final Random random = new Random(0);
    for(int i = 0; i < 25; i++) {
      // random document
      final StringBuilder xml = new StringBuilder("<x>");
      for(int n = 0, level = 0; n < 40 || level > 0; n++) {
        final boolean open = n < 40 && (level == 0 || random.nextBoolean());
        xml.append(!open ? "</e>" : random.nextBoolean() ? "<e xmlns:p='P'>" : "<e>");
        level += open ? 1 : -1;
      }
      final String input = xml.append("</x>").toString();
      final String bulk = NAME + "bulk", single = NAME + "single";
      execute(new CreateDB(bulk, input));
      execute(new CreateDB(single, input));

      final ArrayList<String> list = new ArrayList<>();
      for(final String id : query("tail(//*) ! db:node-id(.)").split("\n")) {
        if(random.nextInt(3) == 0) continue;
        list.add("for $n in" + _DB_GET_ID.args(single, " " + id) + " return " +
            updates[random.nextInt(updates.length)]);
      }
      final String all = String.join(", ", list).replace(single, bulk);
      query(all);
      // descendants are updated before their ancestors
      Collections.reverse(list);
      for(final String update : list) query(update);

      final String nodes = context.data().nspaces.toString(), result = query("/");
      execute(new Open(bulk));
      assertEquals(nodes, context.data().nspaces.toString(), input + '\n' + all);
      assertEquals(result, query("/"), input + '\n' + all);
    }
  }

  /**
   * Inserts an attribute with namespace.
   */
  @Test public void insertAttributeWithNs() {
    create(1);
    query("insert node attribute { QName('ns', 'prefix:local') } {} into /*");
    final Data data = context.data();
    assertFalse(data.nsFlag(0));
    assertTrue(data.nsFlag(1));
    assertFalse(data.nsFlag(2));
    assertEquals(0, data.uriId(1, data.kind(1)));
    assertEquals(1, data.uriId(2, data.kind(2)));
    assertEquals("ns", string(data.nspaces.uri(1)));
  }

  /**
   * Tests for correct namespace hierarchy, esp. if namespace nodes
   * on the following axis of an insert/delete operation are
   * updated correctly.
   */
  @Test public void delete1() {
    create(11);
    query("delete node" + _DB_GET.args("d11") + "/*:a/*:b",
        _DB_GET.args("d11") + "/*:a",
        "<a xmlns='A'><c xmlns:ns1='AA'><d/></c></a>");
  }

  /**
   * Tests if a namespace node is deleted.
   */
  @Test public void delete2() {
    create(21);
    query("delete node //b");
    assertEquals(NL +
        "  Pre[2] xmlns:p1=\"u1\"",
        context.data().nspaces.toString());
  }

  /** Test query. */
  @Test public void copy1() {
    query(
        "copy $c := <x:a xmlns:x='xx'><b/></x:a>/b modify () return $c",
        "<b xmlns:x='xx'/>");
  }

  /**
   * Detects corrupt namespace hierarchy.
   */
  @Test public void copy2() {
    create(4);
    query(
        "declare namespace a='aa';" +
        "copy $c := " + _DB_GET.args("d4") + " modify () return $c//a:y",
        "<a:y xmlns:a='aa' xmlns:b='bb'/>");
  }

  /**
   * Detects missing prefix declaration.
   */
  @Test public void copy3() {
    create(4);
    query(
        "declare namespace a='aa';" +
        "copy $c := " + _DB_GET.args("d4") + "//a:y modify () return $c",
        "<a:y xmlns:a='aa' xmlns:b='bb'/>");
  }

  /**
   * Detects duplicate namespace declaration in MemData instance.
   */
  @Test public void copy4() {
    query(
        "copy $c := <a xmlns='test'><b><c/></b><d/></a> modify () return $c",
        "<a xmlns='test'><b><c/></b><d/></a>");
  }

  /**
   * Detects bogus namespace after insert.
   */
  @Test public void bogusDetector() {
    create(1);
    query(
        "insert node <a xmlns='test'><b><c/></b><d/></a> into" + _DB_GET.args("d1") + "/x",
        "declare namespace na = 'test'; " + _DB_GET.args("d1") + "/x/na:a",
        "<a xmlns='test'><b><c/></b><d/></a>");
  }

  /**
   * Detects empty default namespace in serializer.
   */
  @Test public void emptyDefaultNamespace() {
    query("<ns:x xmlns:ns='X'><y/></ns:x>",
        "<ns:x xmlns:ns='X'><y/></ns:x>");
  }

  /**
   * Detects duplicate default namespace in serializer.
   */
  @Test public void duplicateDefaultNamespace() {
    query("<x xmlns='X'>{ <y xmlns='X'/> }</x>",
        "<x xmlns='X'><y/></x>");
  }

  /**
   * Detects malformed namespace hierarchy.
   */
  @Test public void nsHierarchy() {
    create(9);
    query("insert node <f xmlns='F'/> into" + _DB_GET.args("d9") + "//*:e");
    assertEquals(NL +
        "  Pre[1] xmlns=\"A\"" + NL +
        "    Pre[4] xmlns=\"D\"" + NL +
        "    Pre[6] xmlns=\"F\"",
        context.data().nspaces.toString());
  }

  /**
   * Detects malformed namespace hierarchy.
   */
  @Test public void nsHierarchy2() {
    create(10);
    query("insert node <f xmlns='F'/> into" + _DB_GET.args("d10") + "//*:e");
    assertEquals(NL +
        "  Pre[1] xmlns=\"A\"" + NL +
        "    Pre[4] xmlns=\"D\"" + NL +
        "      Pre[5] xmlns=\"G\"" + NL +
        "    Pre[7] xmlns=\"F\"",
        context.data().nspaces.toString());
  }

  /**
   * Detects malformed namespace hierarchy inserting an element.
   */
  @Test public void nsHierarchy3() {
    query(transform(
        "<a xmlns='x'/>",
        "insert node <a xmlns='y'/> into $input"),
        "<a xmlns='x'><a xmlns='y'/></a>");

    // in-depth test
    create(2);
    query("insert node <a xmlns='y'/> into" + _DB_GET.args("d2") + "//*:x");
    assertEquals(NL +
        "  Pre[1] xmlns=\"xx\"" + NL +
        "    Pre[2] xmlns=\"y\"",
        context.data().nspaces.toString());
  }

  /**
   * Detects malformed namespace hierarchy adding a document to an empty DB.
   */
  @Test public void nsHierarchy4() {
    execute(new CreateDB("d00x"));
    execute(new Add("x", "<A xmlns='A'><B/><C/></A>"));
    query("/", "<A xmlns='A'><B/><C/></A>");
  }

  /**
   * Inserts elements without namespace below an element with a default namespace.
   */
  @Test public void insertNoNamespace() {
    query(transform("<a xmlns='u'/>", "insert node <b><c/></b> into $input"),
        "<a xmlns='u'><b xmlns=''><c/></b></a>");
    query(transform("<a xmlns='u'/>", "insert node <b xmlns='u'/> into $input"),
        "<a xmlns='u'><b/></a>");
    query(transform("<a/>", "insert node <b/> into $input"), "<a><b/></a>");

    execute(new CreateDB(NAME, "<a xmlns='u'><b/></a>"));
    query("insert node <c/> into " + _DB_GET.args(NAME) + "/*:a/*:b");
    query(_DB_GET.args(NAME), "<a xmlns='u'><b><c xmlns=''/></b></a>");
  }

  /**
   * Serializes a namespace URI that equals a prefix.
   */
  @Test public void serializeUriPrefix() {
    query("parse-xml('<r xmlns:u=\"U\"><x xmlns=\"u\"/></r>')//*:x",
        "<x xmlns='u' xmlns:u='U'/>");
  }

  /**
   * Checks the common default namespace of documents with multiple root elements.
   */
  @Test public void defaultNsRoots() {
    execute(new CreateDB(NAME));
    query(_DB_ADD.args(NAME, " document { <a xmlns='X'/>, <b xmlns='X'/> }", "d1.xml"));
    query(_DB_ADD.args(NAME, " <c/>", "d2.xml"));
    query("count(" + _DB_GET.args(NAME) + "//c)", 1);

    execute(new CreateDB(NAME));
    query(_DB_ADD.args(NAME, " document { <a xmlns='X'/>, <b/> }", "d1.xml"));
    query(_DB_ADD.args(NAME, " <c xmlns='X'/>", "d2.xml"));
    query("count(" + _DB_GET.args(NAME) + "//b)", 1);

    // root element added to a document
    execute(new CreateDB(NAME, "<a xmlns='X'/>"));
    query("count(//*:a)", 1);
    query("insert node <b/> into /");
    query("count(//b)", 1);
  }

  /**
   * Resolves the namespaces of names that are bound to different URIs in a database.
   */
  @Test public void nsUri() {
    final StringBuilder sb = new StringBuilder("<root>");
    for(int i = 1; i <= 100; i++) sb.append("<entry><title>t").append(i).append("</title></entry>");
    execute(new CreateDB(NAME, sb.append("<div xmlns='X'><p/></div></root>").toString()));
    check("count(//entry[title = 't5'])", 1, exists(ValueAccess.class));
    query("count(//p)", 0);
    query("declare default element namespace 'X'; count(//p)", 1);

    // name bound to different URIs
    execute(new CreateDB(NAME,
        "<root><title>t</title><div xmlns='X'><title>t</title></div></root>"));
    query("count(//title[. = 't'])", 1);
    query("declare default element namespace 'X'; count(//title[. = 't'])", 1);

    // prefix bound to different URIs
    execute(new CreateDB(NAME, "<root xmlns:p='A'><p:a p:x='1'/><x xmlns:p='B'><p:b p:y='2'/></x>" +
        "</root>"));
    query("declare namespace p = 'A'; count(//p:a), count(//p:b), count(//@p:x), count(//@p:y)",
        "1\n0\n1\n0");
    query("declare namespace p = 'B'; count(//p:a), count(//p:b), count(//@p:x), count(//@p:y)",
        "0\n1\n0\n1");
  }

  /**
   * Checks the limit for distinct namespaces in updates.
   */
  @Test public void namespaceLimit() {
    final String root = _DB_GET.args(NAME) + "/r";
    final String elems = " ! element { QName('U' || ., 'e') } {}";

    // inserted elements
    execute(new CreateDB(NAME, "<r/>"));
    query("insert node (1 to 200)" + elems + " into " + root);
    error("insert node (201 to 300)" + elems + " into " + root, BASEX_LIMIT_X_X);
    query("count(" + root + "/*)", 200);

    // renamed elements
    execute(new CreateDB(NAME, "<r/>"));
    query("insert node (1 to 300) ! <e/> into " + root);
    error("for $e at $p in " + root + "/e return rename node $e as QName('U' || $p, 'e')",
        BASEX_LIMIT_X_X);
    query("count(" + root + "/e)", 300);

    // added documents
    execute(new CreateDB(NAME, "<r/>"));
    error(_DB_ADD.args(NAME, " <a>{ (1 to 150)" + elems + " }</a>", "a.xml") + ", " +
        _DB_ADD.args(NAME, " <b>{ (151 to 300)" + elems + " }</b>", "b.xml"), UPDBERROR_X);
    query(_DB_GET.args(NAME) + " ! name(*)", "r");

    // added documents (command)
    final StringBuilder a = new StringBuilder("<a>"), b = new StringBuilder("<b>");
    for(int i = 1; i <= 150; i++) a.append("<e xmlns='U").append(i).append("'/>");
    for(int i = 151; i <= 300; i++) b.append("<e xmlns='U").append(i).append("'/>");
    execute(new CreateDB(NAME, a.append("</a>").toString()));
    assertThrows(BaseXException.class,
        () -> new Add("b.xml", b.append("</b>").toString()).execute(context));
    query("count(" + _DB_GET.args(NAME) + ")", 1);
  }

  /**
   * Checks namespace conflicts in pending updates.
   */
  @Test public void updateConflicts() {
    // elements of a replacement do not conflict with each other
    query(transform("<r xmlns='u'><a/></r>",
        "replace node $input/*:a with (<a/>, <b xmlns='u'/>)"),
        "<r xmlns='u'><a xmlns=''/><b/></r>");
    query(transform("<r><a/></r>",
        "replace node $input/a with (<p:a xmlns:p='x'/>, <p:b xmlns:p='y'/>)"),
        "<r><p:a xmlns:p='x'/><p:b xmlns:p='y'/></r>");
    // attributes inserted into a replaced element
    query(transform("<r><a/></r>",
        "replace node $input/a with <p:a xmlns:p='w'/>, " +
        "insert node attribute { QName('u', 'p:x') } {} into $input/a"),
        "<r><p:a xmlns:p='w'/></r>");

    // conflicting attributes
    error(transform("<r a=''/>",
        "replace node $input/@a with " +
        "(attribute { QName('x', 'p:a') } {}, attribute { QName('y', 'p:b') } {})"),
        UPNSCONFL2_X_X_X);
    error(transform("<r/>",
        "insert node attribute { QName('x', 'p:a') } {} into $input, " +
        "insert node attribute { QName('y', 'p:b') } {} into $input"),
        UPNSCONFL2_X_X_X);
    // renamed element and inserted attribute
    error(transform("<r/>",
        "rename node $input as QName('w', 'p:r'), " +
        "insert node attribute { QName('u', 'p:x') } {} into $input"),
        UPNSCONFL2_X_X_X);
    // renamed element without namespace, inherited default namespace
    error(transform("<r xmlns='u'><a/></r>", "rename node $input/*:a as QName('', 'a')"),
        UPNSCONFL_X_X_X);
  }

  /** Test query. */
  @Test public void copy5() {
    query(
        "copy $c := <n><a:y xmlns:a='aa'/><a:y xmlns:a='aa'/></n> " +
        "modify () return $c",
    "<n><a:y xmlns:a='aa'/><a:y xmlns:a='aa'/></n>");
  }

  /**
   * Test query.
   */
  @Test public void insertD2intoD1() {
    create(1, 2);
    query(
        "insert node" + _DB_GET.args("d2") + " into" + _DB_GET.args("d1") + "/x",
        _DB_GET.args("d1"),
        "<x><x xmlns='xx'/></x>");
  }

  /**
   * Test query.
   */
  @Test public void insertD3intoD1() {
    create(1, 3);
    query(
        "insert node" + _DB_GET.args("d3") + " into" + _DB_GET.args("d1") + "/x",
        _DB_GET.args("d1") + "/x/*",
        "<a:x xmlns:a='aa'><b:y xmlns:b='bb'/></a:x>");
  }

  /**
   * Test query.
   */
  @Test public void insertD3intoD1b() {
    create(1, 3);
    query(
        "insert node" + _DB_GET.args("d3") + " into" + _DB_GET.args("d1") + "/x",
        _DB_GET.args("d1") + "/x/*/*",
        "<b:y xmlns:b='bb' xmlns:a='aa'/>");
  }

  /**
   * Detects missing prefix declaration.
   */
  @Test public void insertD4intoD1() {
    create(1, 4);
    query(
        "declare namespace a='aa'; insert node" + _DB_GET.args("d4") + "/a:x/a:y " +
        "into" + _DB_GET.args("d1") + "/x",
        _DB_GET.args("d1") + "/x",
        "<x><a:y xmlns:a='aa' xmlns:b='bb'/></x>");
  }

  /**
   * Detects duplicate prefix declaration at pre=0 in MemData instance after insert.
   * Though result correct, prefix 'a' is declared twice. -> Solution?
   */
  @Test public void insertD4intoD5() {
    create(4, 5);
    query(
        "declare namespace a='aa';insert node" + _DB_GET.args("d4") + "//a:y " +
        "into" + _DB_GET.args("d5") + "/a:x",
        "declare namespace a = 'aa'; " + _DB_GET.args("d5") + "//a:y",
        "<a:y xmlns:a='aa' xmlns:b='bb'/>");
  }

  /**
   * Detects duplicate namespace declarations in MemData instance.
   */
  @Test public void insertD7intoD1() {
    create(1, 7);
    query(
        "declare namespace x='xx';insert node" + _DB_GET.args("d7") + "/x:x into" +
            _DB_GET.args("d1") + "/x",
        _DB_GET.args("d1") + "/x",
        "<x><x xmlns='xx'><y/></x></x>");
  }

  /**
   * Detects general problems with namespace references.
   */
  @Test public void insertD6intoD4() {
    create(4, 6);
    query(
        "declare namespace a = 'aa'; insert node" + _DB_GET.args("d6") + " into" +
            _DB_GET.args("d4") + "/a:x",
        "declare namespace a = 'aa'; " + _DB_GET.args("d4") + "/a:x/a:y",
        "<a:y xmlns:a='aa' xmlns:b='bb'/>");
  }

  /**
   * Detects general problems with namespace references.
   */
  @Test public void insertTransform1() {
    query(
        "declare default element namespace 'xyz';" +
        "copy $foo := <foo/> modify insert nodes (<bar/>, <baz/>)" +
        "into $foo return $foo",
        "<foo xmlns='xyz'><bar/><baz/></foo>");
  }

  /**
   * Detects general problems with namespace references.
   */
  @Test public void insertTransform2() {
    query(
        "copy $foo := <foo/> modify insert nodes (<bar/>)" +
        "into $foo return $foo",
        "<foo><bar/></foo>");
  }

  /**
   * Tests, whether the PRE values of the namespace structure nodes are correctly adjusted after
   * inserts.
   */
  @Test public void insertTransform3() {
    query(transform("document { <X><C xmlns:c='NS'/></X> }",
        "insert node <B><B b:b='B' xmlns:b='B'/></B> before $input/X/*:C"),
        "<X><B><B xmlns:b='B' b:b='B'/></B><C xmlns:c='NS'/></X>");
  }

  /**
   * Detects wrong namespace references.
   */
  @Test public void uriStack() {
    create(8);
    query(
        _DB_GET.args("d8"),
        "<a><b xmlns='B'/><c/></a>");
  }

  /**
   * Deletes the document node and checks if namespace nodes of descendants
   * are deleted as well. F.i. adding a document via REST/PUT deletes a
   * document node if the given document/name is already stored in the target
   * collection. If the test fails, this may lead to superfluous namespace nodes.
   * @throws IOException I/O exception
   */
  @Test public void deleteDocumentNode() throws IOException {
    create(2);
    context.data().startUpdate(context.options);
    context.data().delete(0);
    context.data().finishUpdate(context.options);
    final byte[] ns = context.data().defaultNs();
    assertTrue(ns != null && ns.length == 0);
  }

  /**
   * Checks a path optimization fix.
   */
  @Test public void queryPathOpt() {
    create(17);
    query(_DB_GET.args("d17") + "/descendant::*:b", "<b xmlns:ns='NS'/>");
  }

  /**
   * Checks a path optimization fix.
   */
  @Test public void queryPathOpt2() {
    create(17);
    query(_DB_GET.args("d17") + "/*:a/*:b", "<b xmlns:ns='NS'/>");
  }

  /**
   * Inserts an element with a prefixed attribute and checks
   * if there are superfluous namespace declarations for the element.
   */
  @Test public void gh249() {
    create(18);
    query(
      "declare namespace ns='ns'; " +
      "insert node <b ns:id='0'/> into /n/a");
    query("//*:a", "<a xmlns:ns='ns'><b ns:id='0'/></a>");
  }

  /**
   * Checks namespace declarations.
   */
  @Test public void renameNSCheck1() {
    query(
      "copy $copy := <a/> " +
      "modify rename node $copy as QName('uri', 'e') " +
      "return $copy",
      "<e xmlns=\"uri\"/>");
  }

  /**
   * Checks namespace declarations.
   */
  @Test public void renameNSCheck2() {
    query(
      "copy $n := <a><b/></a> " +
      "modify rename node $n/b as QName('uri', 'e') " +
      "return $n/*:e",
      "<e xmlns=\"uri\"/>");
  }

  /**
   * Checks namespace declarations.
   */
  @Test public void renameNSCheck3() {
    query(
      "copy $n := <a c='d'/> " +
      "modify rename node $n as QName('uri', 'e') " +
      "return $n",
      "<e xmlns=\"uri\" c=\"d\"/>");
  }

  /**
   * Checks namespace declarations.
   */
  @Test public void renameNSCheck4() {
    query(
      "copy $a := <a a='v'/> " +
      "modify rename node $a/@a as QName('uri', 'p:a') " +
      "return $a",
      "<a xmlns:p='uri' p:a='v'/>");
  }

  /**
   * Checks namespace declarations.
   */
  @Test public void renameNSCheck5() {
    error(
      "copy $a := <a xmlns:p='A' a='v'/> " +
      "modify rename node $a/@a as QName('uri', 'p:a') " +
      "return $a",
      UPNSCONFL_X_X_X);
  }

  /**
   * Checks if duplicate attributes are detected if a default namespace is declared.
   */
  @Test public void duplAttribute1() {
    error(
      "<e xmlns='URI' a=''/> update { insert node attribute a {} into . }",
      UPATTDUPL_X);
  }

  /**
   * Checks namespace declarations.
   */
  @Test public void renameRemoveNS1() {
    error(
      "copy $a := <a xmlns='A'><b xmlns='B'/></a> " +
      "modify for $el in $a/descendant-or-self::element() return " +
      "rename node $el as QName('',local-name($el)) " +
      "return $a",
      UPNSCONFL_X_X_X);
  }

  /**
   * Checks namespace declarations.
   */
  @Test public void renameRemoveNS2() {
    query(
      "copy $a := <a:a xmlns:a='A'><b:a xmlns:b='B'/></a:a> " +
      "modify for $el in $a/descendant-or-self::element() return " +
      "rename node $el as QName('',local-name($el)) " +
      "return $a",
      "<a xmlns:a='A'><a xmlns:b='B'/></a>");
  }

  /**
   * Checks duplicate namespace declarations.
   */
  @Test public void avoidDuplicateNSDeclaration() {
    create(19);
    query(
      "let $b := <a xmlns:x='X' x:id='0'/> " +
      "return insert node $b//@*:id into /*:n");
    assertEquals(1, context.data().namespaces(1).size());
  }

  /** Handles duplicate prefixes. */
  @Test public void duplicatePrefixes1() {
    query(
      "<e xmlns:p='u'>{ <a xmlns:p='u' p:a='v'/>/@* }</e>",
      "<e xmlns:p='u' p:a='v'/>");
  }

  /** Handles duplicate prefixes. */
  @Test public void duplicatePrefixes2() {
    query(
      "<e xmlns:p='u1'>{ <a xmlns:p='u2' p:a='v'/>/@* }</e>",
      "<e xmlns:p='u1' xmlns:p_1='u2' p_1:a='v'/>");
  }

  /** Handles duplicate prefixes. */
  @Test public void duplicatePrefixes3() {
    query(
      "<e xmlns:p='u' xmlns:p1='u1'>{ <a xmlns:p='u1' p:a='v'/>/@* }</e>",
      "<e xmlns:p='u' xmlns:p1='u1' p1:a='v'/>");
  }

  /** Handles duplicate prefixes. */
  @Test public void duplicatePrefixes4() {
    query(
      "<e xmlns:p='u' xmlns:p1='u1'>{ <a xmlns:p='u2' p:a='v'/>/@* }</e>",
      "<e xmlns:p='u' xmlns:p1='u1' xmlns:p_1='u2' p_1:a='v'/>");
  }

  /**
   * Test query.
   * Detects malformed namespace hierarchy.
   */
  @Test public void nsInAtt() {
    query("data(<a a='{ namespace-uri-for-prefix('x', <x:a/>) }' xmlns:x='X'/>/@a)",
        "X");
  }

  /**
   * Test query.
   * Detects malformed namespace hierarchy.
   */
  @Test public void nsInBraces() {
    query("<a xmlns:x='X'>{namespace-uri-for-prefix('x', <x:b/>)}</a>/text()",
        "X");
  }

  /**
   * Test query.
   */
  @Test public void defaultElementNamespaceTest() {
    query("declare default element namespace 'a';" +
        "let $x as element(a) := <a/> return $x",
        "<a xmlns=\"a\"/>");
  }

  /**
   * Serializes and copies namespaces inherited from ancestors.
   */
  @Test public void inheritedNamespaces() {
    query("<a xmlns:p='u'><b/></a>/b", "<b xmlns:p=\"u\"/>");
    query("<n>{ <a xmlns:p='u'><b/></a>/b }</n>", "<n><b xmlns:p=\"u\"/></n>");
    query("<n>{ <a xmlns:p='u'><b/></a>/b }</n>/b ! in-scope-prefixes(.) => sort()", "p\nxml");
    query("declare copy-namespaces no-preserve, inherit;"
        + "<n>{ <a xmlns:p='u'><b/></a>/b }</n>", "<n><b/></n>");
    query("declare copy-namespaces preserve, no-inherit;"
        + "let $b := <a xmlns:p='u'><b/></a>/b\n"
        + "return <n xmlns:q='v'>{ $b }</n>/b ! in-scope-prefixes(.) => sort()",
        "p\nxml");

    // database nodes
    final String doc = "parse-xml('<a xmlns:p=\"u\"><b><p:c/></b></a>')/a/b";
    query("<n xmlns:q='v'>{ " + doc + " }</n>/b ! in-scope-prefixes(.) => sort()",
        "p\nq\nxml");
    query("declare copy-namespaces preserve, no-inherit;"
        + "<n xmlns:q='v'>{ " + doc + " }</n>/b ! in-scope-prefixes(.) => sort()", "p\nxml");
    query("declare copy-namespaces no-preserve, inherit;"
        + "<n xmlns:q='v'>{ " + doc + " }</n>/b ! in-scope-prefixes(.) => sort()", "q\nxml");
    query("declare copy-namespaces no-preserve, no-inherit;"
        + "<n xmlns:q='v'>{ " + doc + " }</n>/b ! in-scope-prefixes(.) => sort()", "xml");
    query("declare copy-namespaces no-preserve, no-inherit;"
        + "<n xmlns:q='v'>{ " + doc + " }</n>/b/* ! in-scope-prefixes(.) => sort()", "p\nxml");

    // prefixed database nodes, which are copied to fragments that declare the prefix
    final String pref = "parse-xml('<r xmlns:a=\"A\" xmlns:b=\"B\" xmlns:c=\"C\"><x>"
        + "<a:y b:z=\"\"/></x></r>')//*:y";
    query("<n>{ " + pref + " }</n>/* ! in-scope-prefixes(.) => sort()", "a\nb\nc\nxml");
    query("declare copy-namespaces preserve, no-inherit;"
        + "<n xmlns:q='v'>{ " + pref + " }</n>/* ! in-scope-prefixes(.) => sort()",
        "a\nb\nc\nxml");
  }

  /**
   * Copies and adopts elements that inherit the namespaces of the enclosing constructor.
   */
  @Test public void contentNamespaces() {
    final String scope = " ! string-join(sort(in-scope-prefixes(.)[. ne 'xml']) ! "
        + "`{ . }={ namespace-uri-for-prefix(., $e) }`, ' ')";
    query("<r xmlns:p='u'>{ (1, 2) ! <x/> }</r>", "<r xmlns:p=\"u\"><x/><x/></r>");
    query("for $e in <r xmlns:p='u'>{ (1, 2) ! <x/> }</r>/x return $e" + scope, "p=u\np=u");
    query("for $e in <r xmlns:p='u'><x/></r>/x return $e" + scope, "p=u");
    // additional namespaces of the parent are inherited
    query("for $e in <r xmlns:p='u'>{ namespace q { 'v' }, <x/> }</r>/x return $e" + scope,
        "p=u q=v");
    query("for $e in <r xmlns:p='u'>{ attribute { QName('v', 'q:a') } { }, <x/> }</r>/x "
        + "return $e" + scope, "p=u q=v");
    // the copy retains a prefix that is bound to another URI by the parent
    query("for $e in <r xmlns:p='u'>{ element { QName('v', 'p:e') } { <x/> } }</r>/*/x "
        + "return $e" + scope, "p=u");
    // an adopted node keeps the namespaces of its original parent
    query("let $x := <r xmlns:p='u'><x/></r>/x "
        + "for $e in ((# db:copynode false #) { <w>{ $x }</w> })/x return $e" + scope, "p=u");
  }

  /**
   * Copies elements without default namespace into elements with default namespace.
   */
  @Test public void inheritedDefaultNamespace() {
    final String doc = "parse-xml('<d/>')/*";
    query("element Q{u}w { " + doc + " }", "<w xmlns=\"u\"><d xmlns=\"\"/></w>");
    query("element Q{u}w { " + doc + " }/* ! in-scope-prefixes(.)", "xml");
    query("<x>{ element Q{u}w { " + doc + " } }</x>",
        "<x><w xmlns=\"u\"><d xmlns=\"\"/></w></x>");
    query("let $d := <d/> return <w xmlns='u'>{ $d }</w>/* ! in-scope-prefixes(.)", "xml");
    query("<w xmlns='u'>{ " + doc + " }</w>/* ! in-scope-prefixes(.)", "xml");
    query("declare namespace p = 'p'; element p:w { namespace { '' } { 'u' }, " + doc + " }"
        + "/* ! in-scope-prefixes(.) => sort()", "p\nxml");
    query("<a xmlns='u'>{ element Q{p}p:w { " + doc + " } }</a>/*/* ! in-scope-prefixes(.)"
        + " => sort()", "p\nxml");
    query("declare copy-namespaces no-preserve, inherit;"
        + "<w xmlns='u'>{ " + doc + " }</w>/* ! in-scope-prefixes(.)", "xml");
    query("<w xmlns='u'>{ parse-xml('<d xmlns=\"v\"/>')/* }</w>/* ! in-scope-prefixes(.)"
        + " => sort() => string-join(',')", ",xml");
    // prefixed elements inherit the default namespace
    query("<w xmlns='u'>{ parse-xml('<p:d xmlns:p=\"p\"/>')/* }</w>/*"
        + " ! namespace-uri-for-prefix('', .)", "u");
    query("declare default element namespace 'u';"
        + "element w { element { QName('p', 'p:d') } {} }/* ! namespace-uri-for-prefix('', .)",
        "u");
  }

  /**
   * Tests with default element namespace set to ##any.
   */
  @Test public void defaultElementNamespaceAny() {
    final String defAny = "declare default element namespace '##any';\n";

    // element-axis NameTest => *:a
    query(defAny + "<a/>/self::a", "<a/>");
    query(defAny + "element Q{a}a {}/self::a", "<a xmlns=\"a\"/>");
    query(defAny + "element Q{a}a {}/self::Q{}a", "");
    query(defAny + "<r xmlns:x='X' xmlns:y='Y'><a/><x:a/><y:a/></r>/a",
        "<a xmlns:x=\"X\" xmlns:y=\"Y\"/>\n<x:a xmlns:x=\"X\" xmlns:y=\"Y\"/>\n"
        + "<y:a xmlns:y=\"Y\" xmlns:x=\"X\"/>");
    query(defAny + "<r xmlns:x='X'><x:a/></r>/*[self::a]", "<x:a xmlns:x=\"X\"/>");

    // attributes are unaffected
    query(defAny + "count(<e xmlns:x='X' a='' x:a=''/>/@a)", 1);
    query(defAny + "count(<e xmlns:x='X' a='' x:a=''/>/@*)", 2);

    // element(...) node tests
    query(defAny + "<a/> instance of element(a)", true);
    query(defAny + "<a xmlns='X'/> instance of element(a)", true);
    query(defAny + "<a/> instance of element(Q{}a)", true);
    query(defAny + "element Q{X}a {} instance of element(Q{}a)", false);
    query(defAny + "document { element Q{X}a {} } instance of document-node(element(a))", true);

    // unprefixed type names => xs:*
    query(defAny + "42 instance of integer", true);
    query(defAny + "'42' cast as integer", 42);
    error(defAny + "declare type t as xs:integer; 42 instance of t", TYPERESERVED_X);
    error(defAny + "declare record r(a); 42", TYPERESERVED_X);

    // other contexts fall back to no namespace
    query(defAny + "namespace-uri(element a {})", "");
    query(defAny + "<r xmlns:x='X'><a/><x:a/></r>/Q{}a", "<a xmlns:x=\"X\"/>");
    query(defAny + "declare option output:method 'text';serialize(<x>42</x>, "
        + "{'cdata-section-elements': xs:QName('x')})", "<x><![CDATA[42]]></x>");

    // inspect:static-context reports ##any
    query(defAny + "inspect:static-context((), 'element-namespace')", "##any");

    // with fixed + ##any, constructor xmlns must not suppress ##any behavior
    query("declare fixed default element namespace '##any'; " +
        "<a xmlns='u'><b/>{ <u:c xmlns:u='u'/>/self::c }</a>",
        "<a xmlns=\"u\"><b/><u:c xmlns:u=\"u\"/></a>");

    // ##any in xmlns context
    error("<a xmlns='##any'/>", INVURI_X);
  }

  /**
   * Test query.
   * Detects malformed namespace hierarchy.
   */
  @Test public void newPrefix() {
    query("<a>{ attribute {QName('U', 'a')} {} }</a>",
        "<a xmlns:ns0='U' ns0:a=''/>");
  }

  /**
   * Test query.
   * Detects malformed namespace hierarchy.
   */
  @Test public void newPrefix2() {
    query("<a xmlns:ns1='ns1'><b xmlns='ns1'>" +
        "<c>{attribute {QName('ns1', 'att1')} {}," +
        "attribute {QName('ns2', 'att2')} {}}</c></b></a>",
        "<a xmlns:ns1='ns1'><b xmlns='ns1'>" +
        "<c xmlns:ns0='ns1' xmlns:ns1='ns2' ns0:att1='' ns1:att2=''/>" +
        "</b></a>");
  }

  /** Undeclared prefixes (XML 1.1) and elements that do not inherit parent prefixes. */
  @Test public void undeclarations() {
    final String parsed = PARSE_XML.args("<?xml version='1.1'?>"
        + "<a xmlns:p='urn:p'><b xmlns:p=''><c/></b></a>");
    query("in-scope-prefixes(" + parsed + "//c)", "xml");
    query("namespace-uri-for-prefix('p', " + parsed + "//c)", "");
    error("resolve-QName('p:x', " + parsed + "//c)", NSDECL_X);
    query("(" + parsed + " update { insert node attribute { QName('urn:q', 'p:x') } { '' } "
        + "into .//b })//b/@* ! namespace-uri()", "urn:q");
    query("in-scope-prefixes(<x xmlns:p='urn:x'>{ " + parsed + "//b }</x>/b)", "p\nxml");

    final String opts = " { 'version': '1.1', 'undeclare-prefixes': true() }";
    final String noInherit = "declare copy-namespaces preserve, no-inherit; "
        + "let $b := <b><c/></b> let $r := <a xmlns:p='urn:p'>{ $b }</a> return ";
    query(noInherit + "in-scope-prefixes($r/b)", "xml");
    query(noInherit + "in-scope-prefixes(($r update { })/b)", "xml");
    query(noInherit + "in-scope-prefixes((copy $c := $r modify () return $c)/b)", "xml");
    query(noInherit + "serialize($r," + opts + ")",
        "<a xmlns:p=\"urn:p\"><b xmlns:p=\"\"><c/></b></a>");
    query(noInherit + "serialize($r update { }," + opts + ")",
        "<a xmlns:p=\"urn:p\"><b xmlns:p=\"\"><c/></b></a>");
    query(noInherit + "serialize($r)", "<a xmlns:p=\"urn:p\"><b><c/></b></a>");
    query("declare copy-namespaces preserve, no-inherit; let $x := <p:x xmlns:p='urn:p'/> "
        + "return <a xmlns='urn:a'>{ $x }</a>",
        "<a xmlns=\"urn:a\"><p:x xmlns:p=\"urn:p\" xmlns=\"\"/></a>");
  }

  /** Materialized copies of constructed elements keep their inherited namespaces. */
  @Test public void materialize() {
    final String upd = "update(<t><u/></t>, fn { ./u }, { 'replace': "
        + "<a xmlns:p='urn:p'><b><c/></b></a>/b })/b";
    query("sort(in-scope-prefixes(" + upd + "))", "p\nxml");
    query("sort(in-scope-prefixes(" + upd + "/c))", "p\nxml");

    // untouched subtrees keep their undeclarations
    final String parsed = PARSE_XML.args("<?xml version='1.1'?>"
        + "<r xmlns:p='urn:p'><a xmlns:p=''><b/></a><c/></r>") + "/*";
    query("in-scope-prefixes(update(" + parsed + ", fn { ./c }, { 'delete': () })/a/b)", "xml");
    query("declare copy-namespaces preserve, no-inherit; let $b := <b><c/></b> "
        + "return in-scope-prefixes(update(<a xmlns:p='urn:p'>{ $b }<d/></a>, fn { ./d }, "
        + "{ 'delete': () })/b/c)", "xml");
  }

  /** Updated trees retain document order. */
  @Test public void updateOrder() {
    final String r = " <r><a><b/></a><c/></r>";
    query("let $u := update(" + r + ", fn { ./a }, { 'rename': QName('', 'x') }) "
        + "return $u/x << $u/x/b", true);
    query("let $u := update(" + r + ", fn { ./a }, { 'insert-before': <x/> }) "
        + "return ($u/x << $u/a, $u/x << $u/a/b)", "true\ntrue");
  }

  /**
   * Test query for stripping existing namespaces.
   * @throws Exception exception
   */
  @Test public void stripNS() throws Exception {
    final IO io = IO.get("<a xmlns:a='a'><b><c/><c/><c/></b></a>");
    try(QueryProcessor qp = new QueryProcessor("/*:a/*:b", context).context(new DBNode(io))) {
      final XNode sub = (XNode) qp.iter().next();
      query(DataBuilder.stripNamespace(sub, token("a"), context).serialize().toString(),
          "<b><c/><c/><c/></b>");
    }
    for(final String[] test : new String[][] {
      { "<a xmlns='a' xmlns:q='q'><b/></a>", "<a xmlns:q=\"q\"><b/></a>" },
      { "<a xmlns='a'><p:b xmlns:p='a'/></a>", "<a><p:b xmlns:p=\"a\"/></a>" },
      { "<a xmlns='k'><b xmlns='a'><c/></b></a>", "<a xmlns=\"k\"><b xmlns=\"\"><c/></b></a>" }
    }) {
      final XNode node = DataBuilder.stripNamespace(new DBNode(IO.get(test[0])), token("a"),
          context);
      assertEquals(test[1], node.serialize().toString());
    }
  }

  /**
   * Test query.
   * Detects malformed namespace hierarchy.
   */
  public void xuty0004() {
    final String query = "declare variable $input-context external;" +
        "let $source as node()* := (" +
        "    <status>on leave</status>," +
        "    <!-- for 6 months -->" +
        "  )," +
        "  $target := $input-context/works[1]/employee[1]" +
        "return insert nodes $source into $target";
    try(QueryProcessor qp = new QueryProcessor(query, context)) {
      qp.value();
    } catch(final QueryException ex) {
      assertEquals("XUTY0004", ex.error().toString());
    }
    fail("should throw XUTY0004");
  }

  /**
   * Tests preserve, no-inherit for copy expression. Related to XQUTS
   * id-insert-expr-081-no-inherit.xq. Tests if no-inherit has a persistent
   * effect. Is it actually supposed to?
   * The <new/> tag is inserted into a fragment f using no-inherit and copy.
   * The resulting fragment is inserted into a database. The
   * namespaces in scope with prefix 'ns' are finally checked for the
   * inserted <new/> tag. If the result is non-empty we may have a problem -
   * being not able to propagate the no-inherit flag to our table.
   */
  public void copyPreserveNoInheritPersistent() {
    query("declare copy-namespaces preserve, no-inherit;" +
        "declare namespace my = 'ns';" +
        "let $v := (copy $c := <my:n><my:a/></my:n>" +
        "modify insert node <new/> into $c " +
        "return $c)" +
        "return insert node $v into" + _DB_GET.args("d2") + "/n",
        "namespace-uri-for-prefix('my'," + _DB_GET.args("d2") + "//*:new)",
        "");
  }

  /**
   * Checks that copying with no-preserve removes unused namespaces after the first one.
   */
  @Test public void copyNoPreserve() {
    query("declare copy-namespaces no-preserve, no-inherit;"
        + "element o { element { QName('', 'e') } { namespace foo { 'f' } } }", "<o><e/></o>");
    query("declare copy-namespaces no-preserve, no-inherit;"
        + "element o { element e { namespace a { 'A' }, namespace b { 'B' },"
        + "namespace c { 'C' } } }", "<o><e/></o>");
  }

  /**
   * Checks that enclosed direct constructors are copied and inherit namespaces.
   */
  @Test public void copyEnclosedDirect() {
    final String prolog = "declare namespace foo = 'urn:foo';";
    query(prolog + "in-scope-prefixes(<foo:n><e/></foo:n>/*)", "xml");
    query(prolog + "in-scope-prefixes(<foo:n>{ <e/> }</foo:n>/*) => sort()", "foo\nxml");
    query(prolog + "in-scope-prefixes(let $e := <e/> return <foo:n>{ $e }</foo:n>/*) => sort()",
        "foo\nxml");
    query(prolog + "in-scope-prefixes(<foo:n>{ document { <e/> } }</foo:n>/*) => sort()",
        "foo\nxml");
    query("declare copy-namespaces preserve, no-inherit;" + prolog
        + "in-scope-prefixes(<foo:n>{ <e/> }</foo:n>/*)", "xml");
  }

  /**
   * Checks if a query uses the outer default namespace.
   */
  @Test public void defaultNS() {
    create(1);
    query("<h xmlns='U'>{" + _DB_GET.args("d1") + "/x }</h>/*", "");
  }

  /**
   * Test query.
   */
  @Test public void precedingSiblingNsDecl() {
    create(20);
    query("//Q{A}a", "<x:a xmlns:x='A'><x:b xmlns:x='B'/><x:c/></x:a>");
    query("//Q{A}b", "");
    query("//Q{A}c", "<x:c xmlns:x='A'/>");
    query("//Q{B}a", "");
    query("//Q{B}b", "<x:b xmlns:x='B'/>");
    query("//Q{B}c", "");
  }

  /** Attribute constructor in an element with a default namespace. */
  @Test public void attributeConstructor() {
    query("<n xmlns='u'>{ attribute { 'a' }{ 1 }}</n>/@a/string()", 1);
  }

  /** URI-qualified names. */
  @Test public void uriQualifiedName() {
    query("declare function local:text($t) {$t}; "
        + "Q{http://www.w3.org/2005/xquery-local-functions}text#1('abc')", "abc");
    query("declare function Q{http://www.w3.org/2005/xquery-loc"
        + "al-functions}text($t) {$t}; local:text('abc')", "abc");
    query("declare function local:text($t) {$t}; "
        + "Q{http://www.w3.org/2005/xquery-local-functions}text('abc')", "abc");
    query("declare function local:text($t) {$t}; "
        + "'abc' => Q{http://www.w3.org/2005/xquery-local-functions}text()", "abc");
  }

  /**
   * Test query.
   */
  @Test public void duplicateXMLNamespace() {
    create(1);
    query("insert node attribute xml:space { 'preserve' } into /x", "");
    query(".", "<x xml:space='preserve'/>");
    error("insert node attribute xml:space { 'preserve' } into /x", UPATTDUPL_X);
  }

  /**
   * Test query.
   */
  @Test public void duplicateNamespaceUpdates() {
    query("copy $c := <a xmlns='X'/> modify (" +
          "  rename node $c as QName('X', 'b')," +
          "  insert node attribute c { 'a' } into $c" +
          ") return $c", "<b xmlns=\"X\" c=\"a\"/>");
    error("copy $c := <a xmlns='X'/> modify (" +
        "  rename node $c as QName('Y', 'b')," +
        "  insert node attribute c { 'a' } into $c" +
        ") return $c", UPNSCONFL_X_X_X);
    query("copy $c := <a/> modify (" +
        "  rename node $c as QName('X', 'b')," +
        "  insert node attribute c { 'a' } into $c" +
        ") return $c", "<b xmlns=\"X\" c=\"a\"/>");
  }

  /**
   * Test query (#780).
   */
  @Test public void xmlNS() {
    query("insert node (<w:a xmlns:w='X' xml:x=''><w:b/><w:c/><w:d/><w:e/><w:f/></w:a>," +
        "<w:g xmlns:w='X' xml:y=''/>) into <w:h xmlns:w='X' xml:z=''/>");
    query("insert node (<w:a xmlns:w='X' xmlns:a='a' a:x=''><w:b/><w:c/><w:d/><w:e/><w:f/></w:a>," +
        "<w:g xmlns:w='X' xmlns:a='a' a:y=''/>) into <w:h xmlns:w='X' xmlns:a='a' a:z=''/>");
  }

  /** Documents with irregular namespaces, wildcard name tests. */
  @Test public void gh2184() {
    execute(new CreateDB("db"));
    execute(new Add("a", "<A xmlns='a'/>"));
    execute(new Add("b", "<b:B xmlns:b='b'/>"));
    query("/*:B", "<b:B xmlns:b=\"b\"/>");
    execute(new Close());
    query("db:get('db')/*:B", "<b:B xmlns:b=\"b\"/>");
  }

  /** Wildcard name test with xml namespace on database content (GH-2642). */
  @Test public void gh2642() {
    final String doc = "<x xml:a=''><xml:a/></x>";
    execute(new CreateDB("db", doc));
    query("/x[@xml:a]", doc);
    query("/x[@*:a]", doc);
    query("/x[*:a]", doc);
  }

  /** Tests fixed default element namespaces. */
  @Test public void fixed() {
    // non-fixed: constructor xmlns="" changes the default namespace seen by enclosed expressions
    query("declare default element namespace 'foo';" +
        "<a xmlns=''>{ element b {} }</a>",
        "<a><b/></a>");
    // fixed: constructor xmlns="" does not change the default namespace of enclosed expressions
    query("declare fixed default element namespace 'foo';" +
        "<a xmlns=''>{ element b {} }</a>",
        "<a><b xmlns=\"foo\"/></a>");
    // fixed does not affect direct element constructors themselves
    query("declare fixed default element namespace 'foo';" +
        "<a xmlns=''><b/></a>",
        "<a><b/></a>");
    // direct constructor in enclosed expression still uses constructor namespace, not fixed default
    query("declare fixed default element namespace 'foo';" +
        "<a xmlns=''>{ <b/> }</a>",
        "<a><b/></a>");
    // computed constructor uses fixed default; nested direct constructor uses constructor namespace
    query("declare fixed default element namespace 'foo';" +
        "<a xmlns=''>{ element c { <d/> } }</a>",
        "<a><c xmlns=\"foo\"><d xmlns=\"\"/></c></a>");
    // non-fixed version: both computed and direct constructors end up in no namespace
    query("declare default element namespace 'foo';" +
        "<a xmlns=''>{ element c { <d/> } }</a>",
        "<a><c><d/></c></a>");
    // prefixed names are unaffected
    query("declare fixed default element namespace 'foo';" +
        "declare namespace p = 'bar';" +
        "<a xmlns=''>{ element p:b {} }</a>",
        "<a><p:b xmlns:p=\"bar\"/></a>");
    // restoration after leaving direct constructor scope
    query("declare fixed default element namespace 'foo';" +
        "(<a xmlns=''>{ element b {} }</a>, element c {})",
        "<a><b xmlns=\"foo\"/></a>\n<c xmlns=\"foo\"/>");

    error("import schema fixed default element namespace 'http://www.w3.org/2003/05/soap-envelope' "
        + "at 'http://www.w3.org/2003/05/soap-envelope/'; 42", IMPLSCHEMA);
  }

  /**
   * Checks the common default namespace of databases with several documents.
   */
  @Test public void defaultNamespace() {
    // all documents share one default namespace
    execute(new CreateDB(NAME));
    execute(new Add("a.xml", "<r xmlns='urn:d'><c/></r>"));
    execute(new Add("b.xml", "<r xmlns='urn:d'><c/></r>"));
    execute(new Close());
    // the name test cannot yield results: the step is discarded at compile time
    check("count(" + _DB_GET.args(NAME) + "//c)", 0, root(Itr.class));
    query("count(" + _DB_GET.args(NAME) + "//*:c)", 2);
    query("declare default element namespace 'urn:d'; count(" + _DB_GET.args(NAME) + "//c)", 2);
    query("count(" + _DB_GET.args(NAME) + "//Q{urn:d}c)", 2);

    // documents with different default namespaces: no common namespace
    execute(new CreateDB(NAME));
    execute(new Add("a.xml", "<r xmlns='urn:d'><c/></r>"));
    execute(new Add("b.xml", "<r xmlns='urn:e'><c/></r>"));
    execute(new Close());
    // no common default namespace: the step is evaluated
    check("count(" + _DB_GET.args(NAME) + "//c)", 0, empty(Itr.class));
    query("count(" + _DB_GET.args(NAME) + "//*:c)", 2);
    query("count(" + _DB_GET.args(NAME) + "//Q{urn:d}c)", 1);

    // a descendant undeclares the default namespace: no common namespace
    execute(new CreateDB(NAME));
    execute(new Add("a.xml", "<r xmlns='urn:d'><c/></r>"));
    execute(new Add("b.xml", "<r xmlns='urn:d'><s xmlns=''><c/></s></r>"));
    execute(new Close());
    // no common default namespace: the step must not be discarded
    check("count(" + _DB_GET.args(NAME) + "//c)", 1, empty(Itr.class));
    query("count(" + _DB_GET.args(NAME) + "//*:c)", 2);
    query("count(" + _DB_GET.args(NAME) + "//Q{urn:d}c)", 1);
  }

  /**
   * Optimizes a shared name test for two databases with different namespace structures.
   */
  @Test public void sharedNameTest() {
    final String name2 = NAME + '2';
    query(_DB_CREATE.args(NAME, " <x xmlns:p='u' p:a=''/>", "a.xml"));
    query(_DB_CREATE.args(name2, " <x a=''><y xmlns:p='u' p:a=''/><z xmlns:q='u' q:a=''/></x>",
        "a.xml"));
    query("declare function f($d) { count($d//@Q{u}a) }; f(" + _DB_GET.args(NAME) + "), f(" +
        _DB_GET.args(name2) + ')', "1\n2");
    query(_DB_DROP.args(name2));
  }

  /**
   * Checks the common default namespace of a compressed namespace structure.
   */
  @Test public void manyDefaultNamespaces() {
    // one namespace node per document: too many for the old format
    final int count = 4200;
    query("db:create('" + NAME + "', (1 to " + count + ") ! parse-xml('" +
        "<r xmlns=\"urn:d\"><c/></r>'), (1 to " + count + ") ! (. || '.xml'))");
    execute(new Close());
    assertTrue(new IOFile(context.soptions.dbPath(NAME), "nsp.basex").exists(),
        "compressed namespaces expected");

    // the name test cannot yield results: the step is discarded at compile time
    check("count(" + _DB_GET.args(NAME) + "//c)", 0, root(Itr.class));
    query("count(" + _DB_GET.args(NAME) + "//*:c)", count);
    query("declare default element namespace 'urn:d'; count(" + _DB_GET.args(NAME) + "//c)", count);
  }

  /**
   * Stores a namespace structure that is large enough to be split into several blocks.
   */
  @Test public void manyNamespaces() {
    // number of elements: exceeds the block size of the compressed namespace structure
    final int count = 1000;
    // number of sets: exceeds the value range that is inlined in a compressed entry
    final int sets = 20;
    final StringBuilder sb = new StringBuilder("<a xmlns:x='X'>");
    for(int c = 1; c <= count; c++) {
      sb.append("<b xmlns:p").append(c % sets).append("='U").append(c % sets).append('\'');
      // varying distances between the elements that declare namespaces
      if(c % 7 == 0) sb.append("><c/><c/><c/><c/><c/><c/><c/><c/></b>");
      else sb.append("/>");
    }
    final String doc = sb.append("</a>").toString();
    execute(new CreateDB(NAME, doc));

    // reopen the database and check the declarations around the block boundaries
    execute(new Close());
    query(_DB_GET.args(NAME) + " => serialize()", doc.replace('\'', '"'));
    for(final int c : new int[] { 1, 255, 256, 257, 512, 513, count }) {
      query("namespace-uri-for-prefix('p" + c % sets + "', " + _DB_GET.args(NAME) +
          "/a/b[" + c + "])", "U" + c % sets);
    }
    // update the database: the structure is inflated and written back
    query("insert node <d/> into " + _DB_GET.args(NAME) + "/a");
    execute(new Close());
    query("count(" + _DB_GET.args(NAME) + "//b[namespace-uri-for-prefix('p1', .) = 'U1'])",
        count / sets);
  }

  /**
   * Stores namespaces whose PRE values are too far apart to be inlined in a compressed entry.
   */
  @Test public void distantNamespaces() {
    // number of elements: exceeds the number of nodes that are stored in the old format
    final int count = 4200;
    final StringBuilder sb = new StringBuilder("<a xmlns:x='X'>");
    for(int c = 1; c <= count; c++) sb.append("<b xmlns:p='U'/>");
    // gap between two elements that declare namespaces: exceeds two bytes
    for(int c = 0; c < 20000; c++) sb.append("<f/>");
    final String doc = sb.append("<b xmlns:q='V'/></a>").toString();
    execute(new CreateDB(NAME, doc));

    execute(new Close());
    query(_DB_GET.args(NAME) + " => serialize()", doc.replace('\'', '"'));
    query("namespace-uri-for-prefix('q', " + _DB_GET.args(NAME) + "/a/b[last()])", "V");
    query("namespace-uri-for-prefix('p', " + _DB_GET.args(NAME) + "/a/b[1])", "U");
    query("count(" + _DB_GET.args(NAME) + "//b[namespace-uri-for-prefix('p', .) = 'U'])", count);
  }

  /**
   * Resolves namespaces that are declared by elements without declaring descendants.
   */
  @Test public void leafAncestors() {
    // the declaring element is the first leaf, or the last leaf of the first block
    for(final int before : new int[] { 0, 255 }) {
      final String e = "<e xmlns:b='urn:b'/>";
      execute(new CreateDB(NAME, "<r xmlns:a='urn:a'>" + e.repeat(before) +
          "<a:x xmlns:a='urn:aa'><a:k/></a:x>" + e.repeat(5000) + "</r>"));
      execute(new Close());
      query(_DB_INSPECT.args(NAME) + "?valid", true);
      query("rename node " + _DB_GET.args(NAME) + "/r/*:x/* as QName('urn:aa', 'a:m')");
      query("namespace-uri(" + _DB_GET.args(NAME) + "/r/*:x/*)", "urn:aa");
    }
  }

  /**
   * Checks that the namespace storage format switches with the size of the structure.
   */
  @Test public void storageFormat() {
    final IOFile file = new IOFile(context.soptions.dbPath(NAME), "nsp.basex");

    // check if small structures are stored in the old format
    execute(new CreateDB(NAME, "<a><b xmlns:p='U'/></a>"));
    execute(new Close());
    final boolean legacy = !file.exists();

    // create a structure that is too large for the old format
    final int count = 4200;
    final StringBuilder sb = new StringBuilder("<a>");
    for(int c = 1; c <= count; c++) sb.append("<b xmlns:p='U'/>");
    execute(new CreateDB(NAME, sb.append("</a>").toString()));
    execute(new Close());
    assertTrue(file.exists(), "compressed namespaces expected");
    query("count(" + _DB_GET.args(NAME) + "//b[namespace-uri-for-prefix('p', .) = 'U'])", count);

    // delete most of the elements: the structure is stored in the old format again
    query("delete node " + _DB_GET.args(NAME) + "/a/b[position() > 10]");
    execute(new Close());
    assertEquals(legacy, !file.exists(), "unexpected storage format");
    query("count(" + _DB_GET.args(NAME) + "//b[namespace-uri-for-prefix('p', .) = 'U'])", 10);

    // insert the elements again: the compressed format is used once more
    query("for $i in 1 to " + count + " return insert node <b xmlns:p='U'/> into " +
        _DB_GET.args(NAME) + "/a");
    execute(new Close());
    assertTrue(file.exists(), "compressed namespaces expected");
    query("count(" + _DB_GET.args(NAME) + "//b[namespace-uri-for-prefix('p', .) = 'U'])",
        count + 10);
  }

  /**
   * Checks that copied attributes without prefix do not override the default element namespace.
   */
  @Test public void copiedAttributeDefaultNS() {
    query("declare default element namespace 'U';"
        + "let $name := ('a', 'b')[" + _RANDOM_INTEGER.args(1) + " + 1] "
        + "return <x>{ parse-xml('<y c=\"1\"/>')/*/@*, element { $name } { } }</x>"
        + "/* ! namespace-uri()", "U");
  }

  /**
   * Creates the specified test databases.
   * @param db database numbers
   */
  private static void create(final int... db) {
    for(final int d : db) {
      final String[] doc = DOCS[d - 1];
      execute(new CreateDB(doc[0], doc[1]));
    }
  }

  /** Renaming an element to a name in a default namespace: no propagation to descendants. */
  @Test public void renameDefaultNamespace() {
    execute(new CreateDB(NAME, "<a><b><c><d xmlns='w'><e/></d><f/></c>"
        + "<p:q xmlns:p='v'><r/></p:q></b></a>"));
    query("rename node /a/b as QName('u', 'b')");
    query("/a/*:b", "<b xmlns='u'><c xmlns=''><d xmlns='w'><e/></d><f/></c>"
        + "<p:q xmlns:p='v' xmlns=''><r/></p:q></b>");
    query("//*[namespace-uri() = ''] ! in-scope-prefixes(.)[. = '']", "");

    // the namespace tree remains nested
    assertEquals(NL +
        "  Pre[2] xmlns=\"u\"" + NL +
        "    Pre[3] xmlns=\"\"" + NL +
        "      Pre[4] xmlns=\"w\"" + NL +
        "    Pre[7] xmlns:p=\"v\" xmlns=\"\"",
        context.data().nspaces.toString());

    // later updates see the correct bindings
    query("insert node <g/> into /a/*:b, rename node //f as QName('x', 'f')");
    query("/a/*:b/*:g ! in-scope-prefixes(.)", "xml");
    query("//*:f ! namespace-uri()", "x");
  }

  /** Renaming elements below an undeclared default namespace. */
  @Test public void renameBelowUndeclaration() {
    query("<a xmlns='v'><b xmlns=''><c/></b></a> update { rename node .//*:c as QName('u', 'c') }",
        "<a xmlns='v'><b xmlns=''><c xmlns='u'/></b></a>");
    query("<a xmlns='v'><b xmlns=''><c/></b></a> update { rename node .//*:b as QName('u', 'b') }",
        "<a xmlns='v'><b xmlns='u'><c xmlns=''/></b></a>");
  }

  /** Namespace fixup in element constructors. */
  @Test public void constructorFixup() {
    // attributes renamed because of a prefix conflict keep their parent
    query("string-join(element e { <a xmlns:p='u1' p:y=''/>/@*, <a xmlns:p='u2' p:y=''/>/@* }"
        + "/@* ! count(..))", "11");
    // namespace nodes for the xml prefix add no binding
    query("in-scope-prefixes(element e { "
        + "namespace xml { 'http://www.w3.org/XML/1998/namespace' } })", "xml");
    // unprefixed attributes do not use the default namespace
    query("declare copy-namespaces no-preserve, no-inherit; string-join(sort(in-scope-prefixes("
        + "<w>{ parse-xml(\"<a xmlns='d' xmlns:q='q'><q:b id='1'/></a>\")//*:b }</w>/*)), ',')",
        "q,xml");
  }

  /** Namespaces of direct element constructors are statically scoped. */
  @Test public void constructorScope() {
    final String f = "declare %basex:inline(0) function f($s) { $s cast as xs:QName };"
        + "declare %basex:inline(0) function g($s) { element { $s } {} };";
    error(f + "<x xmlns:p='u'>{ f(string-join(('p', 'c'), ':')) }</x>", NSDECL_X);
    error(f + "<x xmlns:p='u'>{ g(string-join(('p', 'c'), ':')) }</x>", NOQNNAMENS_X);
    query("<x xmlns:p='u'>{ in-scope-prefixes(parse-xml('<y/>')/*) }</x>/string()", "xml");
    // a fixed default element namespace is only ignored by the names of direct constructors
    query("declare fixed default element namespace 'f';"
        + "<a xmlns='d'>{ string-join(((element { 'c' } {}, element c {}, element #c {}, <c/>)"
        + " ! namespace-uri(), namespace-uri-from-QName(xs:QName('c'))), ' ') }</a>/string()",
        "f f f d f");
  }

  /**
   * Copies and transfers retain names, namespaces, in-scope namespaces and document order.
   * Each source tree is passed through each mechanism, and differences are returned.
   */
  @Test public void transfers() {
    query("""
      let $sig := fn($n) {
        for $e in $n/descendant-or-self::*
        let $scope := sort(in-scope-prefixes($e)[. ne 'xml']) !
          `{ . }={ namespace-uri-for-prefix(., $e) }`
        return `{ name($e) }[{ namespace-uri($e) }]{{{ string-join($scope, ' ') }}}{
          string-join($e/@* ! ` @{ name() }[{ namespace-uri() }]`) }{
          if(every $c in $e/* satisfies $e << $c) then '' else ' ORDER' }`
      }
      let $sources := {
        'parsed': parse-xml('<r xmlns="urn:d" xmlns:p="urn:p"><a xmlns="">' ||
          '<p:b xmlns:q="urn:q" q:x="1"/></a><c/></r>')/*,
        'constructed': <r xmlns="urn:d" xmlns:p="urn:p"><a xmlns="">
          <p:b xmlns:q="urn:q" q:x="1"/></a><c/></r>,
        'parsed-sub': parse-xml('<r xmlns="urn:d" xmlns:p="urn:p"><a xmlns:z="urn:z">' ||
          '<p:b/></a></r>')/*/*,
        'constructed-sub': <r xmlns="urn:d" xmlns:p="urn:p"><a xmlns:z="urn:z"><p:b/></a></r>/*,
        'xml11': parse-xml('<?xml version="1.1"?><r xmlns:p="urn:p"><a xmlns:p=""><b/></a>' ||
          '</r>')/*,
        'computed': element { QName('urn:x', 'x:r') } {
          namespace y { 'urn:y' }, attribute { QName('urn:z', 'z:a') } { 1 }, element c { }
        },
        'noinherit': xquery:eval('declare copy-namespaces preserve, no-inherit; ' ||
          'let $b := <b><c/></b> return <a xmlns:p="urn:p">{ $b }</a>'),
        'noinherit-default': xquery:eval('declare copy-namespaces preserve, no-inherit; ' ||
          'let $b := <p:b xmlns:p="urn:p"><c/></p:b> return <a xmlns="urn:a">{ $b }</a>'),
        'nopreserve': xquery:eval('declare copy-namespaces no-preserve, inherit; let $b := ' ||
          '<r xmlns:u="urn:u"><b><c xmlns:v="urn:v"/></b></r>/b ' ||
          'return <a xmlns:p="urn:p">{ $b }</a>'),
        'rebound': parse-xml('<r xmlns:p="urn:1"><a xmlns:p="urn:2"><p:b/></a><p:c/></r>')/*,
        'attr-ancestor': parse-xml('<r xmlns:p="urn:p"><a><b p:x="1"/></a></r>')/*/*,
        'json': json-to-xml('{"a":[1,{"b":true}]}')/*
      }
      (: sources with prefix undeclarations, which cannot be serialized as XML 1.0 :)
      let $undeclared := ('xml11', 'noinherit')
      let $mechanisms := {
        'constructor': fn($n) { <w>{ $n }</w>/* },
        'copy-modify': fn($n) { copy $c := $n modify () return $c },
        'update': fn($n) { $n update { } },
        'transform-with': fn($n) { $n transform with { } },
        'fn:update-replace': fn($n) {
          update(<t><u/></t>, fn { ./u }, { 'replace': $n })/*
        },
        'fn:update-insert-after': fn($n) {
          update(<t><u/></t>, fn { ./u }, { 'insert-after': $n })/*[2]
        },
        'fn:update-untouched': fn($n) { update($n, fn { ./*[0] }, { 'delete': () }) },
        'fn:update-rename-child': fn($n) {
          update($n, fn { ./*[1] }, { 'rename': fn { node-name(.) } })
        },
        'fn:update-rename-leaf': fn($n) {
          update($n, fn { (.//*)[last()] }, { 'rename': fn { node-name(.) } })
        },
        'xquf-rename-leaf': fn($n) {
          $n update { for $c in (.//*)[last()] return rename node $c as node-name($c) }
        },
        'xquf-insert': fn($n) { (copy $c := <t/> modify insert node $n into $c return $c)/* },
        'xquf-replace': fn($n) {
          (copy $c := <t><u/></t> modify replace node $c/u with $n return $c)/*
        },
        'fork-join': fn($n) { xquery:fork-join(fn() { $n }) },
        'eval-binding': fn($n) {
          xquery:eval('declare variable $n external; $n', { 'n': $n })
        },
        'eval-copy': fn($n) {
          xquery:eval('declare variable $n external; <w>{ $n }</w>/*', { 'n': $n })
        },
        'copynode-false': fn($n) { ((# db:copynode false #) { <w>{ $n }</w> })/* },
        'strip-unused': fn($n) { util:strip-namespaces($n, 'unused') },
        'serialize-parse': fn($n) {
          parse-xml(serialize($n, { 'version': '1.1', 'undeclare-prefixes': true(),
            'omit-xml-declaration': false() }))/*
        },
        'xslt-identity': fn($n) {
          xslt:transform($n, <xsl:stylesheet version="1.0"
            xmlns:xsl="http://www.w3.org/1999/XSL/Transform"><xsl:template match="/">
            <xsl:copy-of select="."/></xsl:template></xsl:stylesheet>)/*
        }
      }
      for $s in map:keys($sources)
      let $source := $sources($s), $expected := $sig($source)
      for $m in map:keys($mechanisms)
      where not($m = 'xslt-identity' and $s = $undeclared)
      let $result := try { $sig($mechanisms($m)($source)) } catch * { $err:description }
      where not(deep-equal($expected, $result))
      return `{ $s } / { $m }: { string-join($result, ', ') }`
      """, "");
  }

  /**
   * Runs a query and matches the result against the expected output.
   * @param query query
   * @param expected expected output
   */
  private static void query(final String query, final String expected) {
    query(null, query, expected);
  }

  /**
   * Runs an updating query and matches the result of the second query
   * against the expected output.
   * @param first first query (can be {@code null})
   * @param second second query
   * @param expected expected output
   */
  private static void query(final String first, final String second, final String expected) {
    if(first != null) query(first);
    final String res = query(second).trim().replace('"', '\'');
    final String exp = expected.replace('"', '\'');
    compare(second, res, exp, null);
  }
}
