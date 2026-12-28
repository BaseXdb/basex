package org.basex.query.up;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.function.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.io.*;
import org.basex.query.expr.*;
import org.basex.query.func.Function;
import org.basex.query.up.atomic.*;
import org.basex.query.up.primitives.node.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;

/**
 * General test of the XQuery Update Facility implementation.
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
public final class UpdateTest extends SandboxTest {
  /** Test document. */
  private static final String DOC = "src/test/resources/xmark.xml";

  /**
   * Creates a database.
   * @param input input database string; use default if {@code null}
   */
  private static void createDB(final String input) {
    execute(new CreateDB(NAME, input == null ? DOC : input));
  }

  /**
   * Closes the currently opened database.
   */
  @AfterEach public void finish() {
    execute(new Close());
  }

  // BASIC XQUF TESTS *********************************************
  /**
   * Basic delete.
   */
  @Test public void delete() {
    query(transform("<n><a><b/></a><c/><d><e><f/></e><g/></d></n>",
        "delete node $input//b, delete node $input//f, delete node $input//e"),
        "<n><a/><c/><d><g/></d></n>");
  }

  /**
   * Basic delete.
   */
  @Test public void delete2() {
    query(transform("<a><b/><c/><d/></a>",
        "delete node $input//b, delete node $input//c"),
        "<a><d/></a>");
  }

  /**
   * Basic delete.
   */
  @Test public void delete3() {
    final String doc =
        "<n1>" +
            "<n2/><n3/><n4/><n5/><n6/><n7/><n8/><n9/><n10/><n11/>" +
        "</n1>";
    query(transform(doc, "delete node ($input//n3, $input//n5, $input//n7)"),
        "<n1><n2/><n4/><n6/><n8/><n9/><n10/><n11/></n1>");
  }

  /** Transform expression shadowing another variable. */
  @Test public void shadowing() {
    query("let $c := <x/> return copy $c := $c modify () return $c", "<x/>");
    query("declare variable $d := document{ <x/> } update {}; $d/x", "<x/>");
  }

  /** Transform expression containing a simple expression. */
  @Test public void transSimple() {
    error("<a/> update { '' }", UPMODIFY);
    error("copy $a := <a/> modify '' return $a", UPMODIFY);
  }

  /**
   * Checks whether existing indexes etc. are NOT recycled for the copy of a transform expression.
   */
  @Test public void transform2() {
    set(MainOptions.MAINMEM, true);
    try {
      execute(new CreateDB("DBTransform", "<instance><data><vocable hits='1'/></data></instance>"));
      query("for $voc in 1 to 2 "
          + "let $xml :=" + _DB_GET.args("DBTransform")
          + "return $xml update {"
          + "  for $i in 1 to 2 return "
          + "    insert node $xml/instance/data/vocable[@hits = '1'] into ./instance"
          + "}",
          "<instance>"
          + "<data><vocable hits=\"1\"/></data>"
          + "<vocable hits=\"1\"/>"
          + "<vocable hits=\"1\"/></instance>\n"
          + "<instance>"
          + "<data><vocable hits=\"1\"/></data>"
          + "<vocable hits=\"1\"/>"
          + "<vocable hits=\"1\"/></instance>");
    } finally {
      set(MainOptions.MAINMEM, false);
    }
  }

  /** Transform expressions: copied nodes adopt neither the names nor the data of the input. */
  @Test public void transformCopyType() {
    createDB("<e><a/></e>");
    final String doc = _DB_GET.args(NAME);
    query("copy $n := " + doc + " modify rename node $n/e as 'x' return count($n/x)", 1);
    query("copy $n := " + doc + "/e modify rename node $n/a as 'x' return count($n/x)", 1);
    query("let $e := " + doc + "/e return copy $n := $e modify rename node $n/a as 'x' "
        + "return count($n/x)", 1);
    query("copy $n := <a/> modify rename node $n as 'b' return $n instance of element(a)", false);
    query("(<a/> update { rename node . as 'b' }) instance of element(a)", false);
    query("let $n := <a/> update { rename node . as 'b' } return $n instance of element(a)",
        false);
  }

  /** Transform expressions: sizes of copied nodes. */
  @Test public void transformSizes() {
    final String tree = "let $n := fold-left(1 to 100, <x a=''/>, fn($c, $i) { "
        + "<x a='' b=''>{ $c, 'x' }</x> }) ";
    query(tree + "let $c := $n update { } return (deep-equal($n, $c), count($c//node()), "
        + "count($c//@*), $c//x[not(node())]/count(following::node()))", "true\n200\n201\n100");
    query(tree + "let $d := document { <?p?>, $n } let $c := $d update { delete node (.//x)[51] } "
        + "return (count($c//node()), count($c//text()))", "101\n50");
  }

  /** Transform expressions: copy-namespaces mode. */
  @Test public void transformNoPreserve() {
    final String xml = "<x:a xmlns:x='u' xmlns:y='v'><b xmlns:z='w' z:q=''><y:c/></b></x:a>";
    createDB(xml);
    final String prefixes = " ! string-join(sort(in-scope-prefixes(.)), ',')";
    for(final String input : new String[] { xml, _DB_GET.args(NAME) + "/*" }) {
      final String no = "declare copy-namespaces no-preserve, inherit; let $a := " + input;
      query(no + " return (copy $b := $a/b modify () return $b)" + prefixes, "xml,z");
      query(no + " return (copy $b := $a/b modify () return $b/*)" + prefixes, "xml,y,z");
      query(no + " return ($a/b update { })" + prefixes, "xml,z");
      query("let $a := " + input + " return ($a/b update { })" + prefixes, "x,xml,y,z");
    }
  }

  /**
   * Basic insert into.
   */
  @Test public void insertinto() {
    query(transform("<n><a/></n>",
        "insert node <x2/> into $input, insert node <x1/> into $input//a"),
        "<n><a><x1/></a><x2/></n>");
  }

  /**
   * Basic insert into.
   */
  @Test public void insertinto2() {
    query(transform("<n><a/><b/></n>",
        "insert node <x1/> into $input//a, insert node <x2/> into $input//b"),
        "<n><a><x1/></a><b><x2/></b></n>");
  }

  /**
   * Tests {@link InsertIntoAsFirst} on T and a {@link DeleteNode} on the attribute of T.
   */
  @Test public void insertIntoAsFirst() {
    query(transform("<a att='0'/>",
        "insert node <b/> as first into $input, delete node $input/@att"),
        "<a><b/></a>");
  }

  /**
   * Tests {@link InsertIntoAsFirst} on T and a {@link ReplaceNode} on the attribute of T.
   */
  @Test public void insertIntoAsFirst2() {
    query(transform("<a att='0'/>",
        "insert node <b/> as first into $input, replace node $input/@att with " +
        "(attribute { 'att1' } { 0 }, attribute { 'att2' } { 0 })"),
        "<a att1=\"0\" att2=\"0\"><b/></a>");
  }

  /**
   * Tests if insertion sequences are merged in a consistent way.
   */
  @Test public void insertSequenceMerging() {
    query(transform("<n/>",
        "insert node <e1/> into $input, insert node <e2/> into $input"),
        "<n><e1/><e2/></n>");
    query(transform("<n/>",
        "insert node <e1/> as last into $input, insert node <e2/> as last into $input"),
        "<n><e1/><e2/></n>");
    query(transform("<n/>",
        "insert node <e1/> into $input, insert node <e2/> as last into $input"),
        "<n><e1/><e2/></n>");
    query(transform("<n/>",
        "insert node <e1/> as last into $input, insert node <e2/> into $input"),
        "<n><e2/><e1/></n>");
  }

  /**
   * Tests if merged insertion sequences are not shared by other targets.
   */
  @Test public void insertSequenceSharing() {
    query("<r><x/><y/></r> update { insert node <a/> into (x, y), insert node <b/> into x }",
        "<r><x><a/><b/></x><y><a/></y></r>");
    query("<r><x/><y/></r> update { insert node attribute a { } into (x, y), "
        + "insert node attribute b { } into x }",
        "<r><x a=\"\" b=\"\"/><y a=\"\"/></r>");
  }

  /**
   * Delete last node of a data instance. Checks if table limits are crossed.
   */
  @Test public void deleteLastNode() {
    query(transform("<a><b/><c/></a>", "delete node $input//c"), "<a><b/></a>");
  }

  /**
   * Basic lazy replace test.
   */
  @Test public void lazyReplace() {
    query(transform("<n><r>a</r></n>", "replace node $input/r with <r>b</r>"),
        "<n><r>b</r></n>");
  }

  /**
   * ReplaceValue on attribute.
   */
  @Test public void replaceValue() {
    final String result = "<a b=\"a\"/>";
    final String[] replacements = {
        "'a'",
        "attribute a { 'a' }",
        "attribute b { 'a' }",
        "text { 'a' }",
        "comment { 'a' }",
        "processing-instruction x { 'a' }",
        "document { 'a' }",
        "element x { 'a' }",
    };
    for(final String r : replacements)
      query(transform("<a b=''/>", "replace value of node $input/@b with " + r), result);
  }

  /**
   * Replacement of an identical value.
   */
  @Test public void replaceIdenticalValue() {
    query(transform("<a>A</a>",
        "replace value of node $input/text() with 'A'"), "<a>A</a>");
    query(transform("<a a='a'/>",
        "replace value of node $input/@a with 'a'"), "<a a=\"a\"/>");
    query(transform("<?a a?>",
        "replace value of node $input with 'a'"), "<?a a?>");
    query(transform("<!--a-->",
        "replace value of node $input with 'a'"), "<!--a-->");
    query(transform("text { 'A' }",
        "replace value of node $input with 'A'"), "A");
    query(transform("document { 'A' }",
        "replace value of node $input/text() with 'A'"), "A");
  }

  /**
   * Tests detection of duplicate attributes in insertion sequences and whether a
   * combination of delete/insert/replace can lead to duplicate attributes.
   */
  @Test public void duplicateAttribute() {
    // check 'global' duplicate detection
    String q = transform("<x/>",
        "for $i in 1 to 2 return insert node attribute a { 'b' } into $input");
    error(q, UPATTDUPL_X);

    // check if insertion sequence itself is duplicate free (which it is not)
    q = transform("<x a='a'/>",
        "delete node $input/@a," +
        "for $i in 1 to 2 return insert node attribute a { 'b' } into $input");
    error(q, UPATTDUPL_X);

    // replace with a + delete a + insert a
    q = transform("<x a='a'/>",
        "delete node $input/@a, replace node $input/@a with attribute a { 'b' }," +
        "insert node attribute a { 'b' } into $input");
    error(q, UPATTDUPL_X);
  }

  /**
   * Replace last node of a data instance. Checks if table limits are crossed.
   */
  @Test public void replaceLastNode() {
    query(transform("<a><b/><c><d/><d/><d/></c></a>", "replace node $input//c with <c/>"),
        "<a><b/><c/></a>");
  }

  /**
   * Replaces an attribute with two attributes.
   */
  @Test public void replaceAttribute() {
    query(transform("<a att0='0'/>",
        "replace node $input/@att0 with (attribute att1 { '1' }, attribute att2 { '2' })"),
        "<a att1=\"1\" att2=\"2\"/>");
  }

  /**
   * Replaces a target T which is an attribute and has a following node with another
   * parent than T itself.
   */
  @Test public void replaceAttribute2() {
    query(transform("<a><b att0='0'/><c/></a>",
        "replace node $input/b/@att0 with attribute att1 { '1' }"),
        "<a><b att1=\"1\"/><c/></a>");
  }

  /**
   * Replaces a single attribute with a sequence of two attributes to test if i.e. attribute sizes
   * are correctly adjusted.
   */
  @Test public void replaceAttribute3() {
    query(transform("<a id='0' id2='0'/>",
        "replace node $input/@id with (attribute b { '1' }, attribute c { '2' })"),
        "<a b=\"1\" c=\"2\" id2=\"0\"/>");
  }

  /**
   * TC tries to provoke multiple delete atomics on the same PRE within the same snapshot.
   *
   * Only delete primitives {@link DeleteNode} are allowed to create atomic delete
   * updates {@link AtomicUpdateCache}. This ensures that
   * no PRE value is deleted twice by an atomic delete, as the XQUF module resolves
   * multiple operations of the same type on the same node. Deleting a PRE value twice
   * would lead to deleting another node due to PRE shifts after the first delete.
   *
   * If another {@link NodeUpdate} leads to the deletion of a node (i.e.,
   * {@link ReplaceValue}), it must be substituted first by a sequence of other
   * {@link NodeUpdate} that contains the {@link DeleteNode} primitive.
   *
   */
  @Test public void noMultipleAtomicDeletes() {
    query(transform("<n>text<doNotDelete/></n>",
        "replace value of node $input//text() with '', " +
        "delete node $input//text()"),
        "<n><doNotDelete/></n>");
  }

  /**
   * Tests if the substitution of a {@link ReplaceNode} primitive does not interfere with
   * the update types used for substitution that are actually called by the user.
   */
  @Test public void replaceSubstitution() {
    final String doc = "<n><a/></n>";
    // both queries should yield the same result
    final String a = query(transform(doc,
        "replace node $input//a with element shouldBeLast {}, " +
        "insert node <b/> before $input//a"));
    final String b = query(transform(doc,
        "insert node <b/> before $input//a, " +
        "replace node $input//a with element shouldBeLast {}"));
    assertEquals(a, b);
  }

  /**
   * ReplaceElementContent with non-empty text node.
   */
  @Test public void replaceelementcontent1() {
    query(transform("<n id='0'><a/><b><c/></b></n>",
        "replace value of node $input with 'Hello'"),
        "<n id=\"0\">Hello</n>");
  }

  /**
   * ReplaceElementContent with empty text node.
   */
  @Test public void replaceelementcontent2() {
    query(transform("<n id='0'><a/><b><c/></b></n>",
        "replace value of node $input with ''"),
        "<n id=\"0\"/>");
  }

  /**
   * ReplaceElementContent on a target T with a text node and insertBefore on a child of T.
   */
  @Test public void replaceelementcontent3() {
    testBothSequences("<n><A/></n>", "<n>newText</n>",
        "replace value of node $input with 'newText'",
        "insert node <newA/> before $input/A");
  }

  /**
   * ReplaceElementContent on a target T with a text node and a replaceNode on a child
   * of T.
   */
  @Test public void replaceelementcontent4() {
    testBothSequences("<n><A/></n>", "<n>newText</n>",
        "replace value of node $input with 'newText'",
        "replace node $input/A with <newA/>");
  }

  /**
   * ReplaceElementContent on a target T with a text node and insertInto on T.
   */
  @Test public void replaceelementcontent5() {
    testBothSequences("<n><A/></n>", "<n>newText</n>",
        "replace value of node $input with 'newText'",
        "insert node <newA/> into $input");
  }

  /**
   * ReplaceElementContent on a target T with a text node and rename on a child of T.
   * As a RENAME does not introduce any new node identities, the RENAME is lost and T is
   * expected to have no children after the end of the snapshot (except the new text node).
   */
  @Test public void replaceelementcontent6() {
    testBothSequences("<n><A/></n>", "<n>newText</n>",
        "replace value of node $input with 'newText'",
        "rename node $input/A as 'newA'");
  }

  /**
   * ReplaceElementContent on a target T and replaceElementContent on the only child of
   * T.
   */
  @Test public void replaceelementcontent7() {
    testBothSequences("<n><A><B/></A></n>", "<n>newtextA</n>",
        "replace value of node $input with 'newtextA'",
        "replace value of node $input/A with 'newtextB'");
  }

  /**
   * ReplaceNode on a target T and replaceElementContent on the only child of T.
   */
  @Test public void replaceelementcontent8() {
    testBothSequences("<n><A><B/></A></n>", "<n><newA/></n>",
        "replace node $input/A with <newA/>",
        "replace value of node $input/A/B with 'newContentForA'");
  }

  /**
   * ReplaceNode and ReplaceElementContent on a target T.
   */
  @Test public void replaceelementcontent9() {
    testBothSequences("<n><A/></n>", "<n><newA/></n>",
        "replace node $input/A with <newA/>",
        "replace value of node $input/A with 'newContentForA'");
  }

  /**
   * Delete/replace same target.
   */
  @Test public void deleteAndReplaceOnSameTarget() {
    testBothSequences("<a><b/></a>", "<a><newB/></a>",
        "replace node $input/b with <newB/>", "delete node $input/b");
  }

  /**
   * Tests if adding the two given statements to the pending update list leads to the
   * desired result regardless of the order they are added.
   * @param doc input document
   * @param result expected result
   * @param statement1 update statement 1
   * @param statement2 update statement 2
   */
  private static void testBothSequences(final String doc, final String result, final String
    statement1, final String statement2) {
    query(transform(doc, statement1 + ',' + statement2), result);
    query(transform(doc, statement2 + ',' + statement1), result);
  }

  /**
   * Replaces the value of the documents root node.
   */
  @Test public void gh141() {
    createDB("<a/>");
    query("replace value of node /a with 'a'");
    query("/", "<a>a</a>");
  }

  /**
   * Insertion into an empty element.
   */
  @Test public void emptyInsert1() {
    query(
      "copy $x := <X/> modify insert nodes <A/> into $x return $x",
      "<X><A/></X>");
  }

  /**
   * Insertion into an empty document.
   */
  @Test public void emptyInsert2() {
    query(
      "copy $x := document {()} modify insert nodes <X/> into $x return $x",
      "<X/>");
  }

  /**
   * Insertion into an empty document.
   */
  @Test public void emptyInsert3() {
    createDB("<a/>");
    query("delete node /a");
    query("insert nodes <X/> into" + _DB_GET.args(NAME));
    query("/", "<X/>");
  }

  /**
   * Transform expression in function.
   */
  @Test public void transformFunc() {
    final String cmr = "copy $o := <x/> modify () return delete node <a/>";
    query(cmr);
    query("declare %updating function local:f() { " + cmr + " }; local:f()");
    query("declare function local:f() { copy $o := <x/> modify () return 1 }; local:f()", 1);

    error("declare function local:f() { " + cmr + " }; local:f()", UPNOT_X);
  }

  /**
   * Tests a simple call of the optimize command.
   */
  @Test public void optimize() {
    createDB(null);
    query("let $w := //item[@id = 'item0'] " +
      "return (if($w/@id) " +
      "then (delete node $w/@id," + _DB_OPTIMIZE.args(NAME) + ") else ())");
  }

  /** Variable from the inner scope should not be visible. */
  @Test public void outOfScope() {
    error("let $d := copy $e := <a/> modify () return $e return $e", VARUNDEF_X);
  }

  /**
   * The new-namespace flag has to be set for the parent of an inserted
   * attribute.
   */
  @Test public void setNSFlag() {
    query("declare namespace x='x';" +
      "copy $x := <x/> modify insert node attribute x:x {} into $x return $x",
      "<x xmlns:x=\"x\" x:x=\"\"/>");
  }

  /**
   * The new-namespace flag has to be set for the parent of an inserted
   * attribute.
   */
  @Test public void setNSFlag2() {
    query("declare namespace x='x';" +
      "copy $x := <x><a/></x> " +
      "modify insert node attribute x:x {} into $x return $x/a",
      "<a xmlns:x=\"x\"/>");
  }

  /**
   * The new-namespace flag has to be set for the parent of an inserted
   * attribute.
   */
  @Test public void setNSFlag3() {
    query("declare namespace x='x';" +
      "copy $x := <x><a/></x> " +
      "modify insert node attribute x:x {} into $x/a return $x/a",
      "<a xmlns:x=\"x\" x:x=\"\"/>");
  }

  /**
   * Text merging after a simple delete.
   */
  @Test public void textMerging00() {
    query(transform("<a>AA<b/>CC</a>", "delete node $input//b",
        "($input, count($input//text()))"),
        "<a>AACC</a>\n1");
  }

  /**
   * Text merging for a simple insert into statement.
   */
  @Test public void textMerging01() {
    createDB(null);
    query("insert node 'foo' into //item[@id='item0']/location");
    query("(//item[@id='item0']/location/text())[1]", "United Statesfoo");
  }

  /**
   * Text merging for a simple insert into statement in combination with an
   * insert before statement. Checks if PRE value shifts are taken into account.
   */
  @Test public void textMerging02() {
    createDB(null);
    query("insert node 'foo' into //item[@id='item0']/location," +
      "insert node <a/> before //item[@id='item0']");
    query("(//item[@id='item0']/location/text())[1]", "United Statesfoo");
  }

  /**
   * Text merging test. Test 'insert into as first' and whether PRE value
   * shifts are taken into account correctly.
   */
  @Test public void textMerging03() {
    createDB(null);
    query("let $i := //item[@id='item0'] return (insert node 'foo' as " +
      "first into $i/location, insert node 'foo' before $i/location, " +
      "insert node 'foo' into $i/quantity)");
    query("let $i := //item[@id='item0'] return " +
      "(($i/location/text())[1], ($i/quantity/text())[1])",
      "fooUnited States\n1foo");
  }

  /**
   * Text merging for a simple insert into statement. Checks if PRE value shifts
   * are taken into account.
   */
  @Test public void textMerging04() {
    createDB(null);
    query("let $i := //item[@id='item0'] return insert node 'foo' before $i/location/text()");
    query("let $i := //item[@id='item0'] return ($i/location/text())[1]", "fooUnited States");
  }

  /**
   * Text merging for a simple insert into statement. Checks if PRE value shifts
   * are taken into account.
   */
  @Test public void textMerging05() {
    createDB(null);
    query("let $i := //item[@id='item0']/location return " +
      "(insert node 'foo' into $i, delete node $i/text())");
    query("//item[@id='item0']/location/text()", "foo");
  }

  /**
   * Text merging test.
   */
  @Test public void textMerging06() {
    createDB(null);
    query("let $i := //item[@id='item0']/location return " +
      "(insert node <n/> into $i, insert node 'foo' as last into $i)");
    query("let $i := //item[@id='item0']/location return delete node $i/n");
    query("(//item[@id='item0']/location/text())[1]", "United Statesfoo");
  }

  /**
   * Text merging test.
   */
  @Test public void textMerging07() {
    createDB(null);
    query("let $i := //item[@id='item0']/location return insert node 'foo' after $i/text()");
    query("(//item[@id='item0']/location/text())[1]", "United Statesfoo");
  }

  /**
   * Text merging test.
   */
  @Test public void textMerging08() {
    createDB(null);
    query("let $i := //item[@id='item0'] return (insert node 'foo' after $i/location)");
    query("let $i := //item[@id='item0']/location return " +
      "(insert node 'foo' after $i, insert node 'faa' before $i, insert " +
      "node 'faa' into $i, delete node $i/text())");
    query("let $i := //item[@id='item0']/location return ($i/text(), ($i/../text())[2])",
        "faa\nfoofoo\n");
  }

  /**
   * Text merging test for delete operation.
   */
  @Test public void textMerging09() {
    query(transform("<n>aa<d/><d/>cc</n>",
        "delete node $input//d, insert node 'bb' after ($input//d)[1]",
        "count($input//text()), $input//text()"), "1\naabbcc");
  }

  /**
   * Text merging test for delete operation.
   */
  @Test public void textMerging10() {
    query("copy $c := <n>aa<d/><d/>cc</n> " +
      "modify (delete node $c//d, insert node 'bb' before ($c//d)[2]) " +
      "return (count($c//text()), $c//text())", "1\naabbcc");
  }

  /**
   * Text node merging for replace.
   */
  @Test public void textMerging12() {
    final String doc = "<a>shouldBe<Single/>TextNode</a>";
    final String query = "replace node $input/Single with 'Single'";
    final String expected = "<a>shouldBeSingleTextNode</a>";
    checkTextNodeMerging(doc, query, expected, 1);
  }

  /**
   * Text node merging in multiple locations.
   */
  @Test public void textMerging13() {
    final String doc = "<n>T1<a/>T2<b/>T3<c/>T4<d/>T5<e/></n>";
    final String query =
        "replace node $input//e with 'T6'," +
        "insert node 'T11' before $input//a," +
        "delete node ($input//a, $input//b, $input//c), " +
        "replace node $input//d with (<newd/>, 'T44')";
    final String expected = "<n>T1T11T2T3T4<newd/>T44T5T6</n>";
    checkTextNodeMerging(doc, query, expected, 2);
  }

  /**
   * Convenience method for text node merging.
   * @param input input document
   * @param query modification query
   * @param result expected result
   * @param textCount expected number of text nodes in result
   */
  private static void checkTextNodeMerging(final String input, final String query,
                                           final String result, final int textCount) {
    query(transform(input, query), result);
    assertEquals(textCount,
        Integer.parseInt(query(transform(input, query, "count($input//text())"))));
  }

  /**
   * Simple delete.
   */
  @Test public void delayedDistanceAdjustment000() {
    query(transform("<a><b/><c/></a>", "delete node $input/b"), "<a><c/></a>");
  }

  /**
   * Two simple deletes on two empty siblings.
   */
  @Test public void delayedDistanceAdjustment00() {
    query(transform("<a><b/><c/><d/></a>", "delete node ($input/b, $input/c)"),
        "<a><d/></a>");
  }

  /**
   * Tests the distance cache for replacements where the new nodes have
   * the same size as the replaced ones.
   */
  @Test public void delayedDistanceAdjustment0() {
    query("copy $c := <n><a/><n><a/><n/><a/></n><a/><n/><a/></n> " +
          "modify for $a in $c//a return replace node $a with <b/> " +
          "return $c",
          "<n><b/><n><b/><n/><b/></n><b/><n/><b/></n>");
  }

  /**
   * Tests if the common data instance for all insert sequences is built correctly.
   */
  @Test public void dataClipBuildFail() {
    query("copy $c := <n><a/><a/></n> " +
        "modify for $a in $c//a return replace node $a with <b/> " +
        "return $c",
        "<n><b/><b/></n>");
  }

  /**
   * Distance caching tested for inserts at different levels.
   */
  @Test public void delayedDistanceAdjustment1() {
    createDB("<A><B><C/></B><D/></A>");
    query("insert node <XB/> before //B, insert node <XC/> before //C, " +
        "insert node <XD/> before //D");
    query("/", "<A><XB/><B><XC/><C/></B><XD/><D/></A>");
  }

  /**
   * Distance caching tested for inserts at different levels.
   */
  @Test public void delayedDistanceAdjustment2() {
    createDB("<A><B><C/></B><D><E/></D></A>");
    query("insert node <XB/> before //B, insert node <XC/> before //C, " +
        "insert node <XD/> before //D, insert node <XE/> before //E");
    query("/", "<A><XB/><B><XC/><C/></B><XD/><D><XE/><E/></D></A>");
  }

  /**
   * Distance caching tested for inserts at different levels.
   */
  @Test public void delayedDistanceAdjustment3() {
    createDB("<A><B><C/><D/></B></A>");
    query("insert node <XB/> before //B, insert node <XC/> before //C, " +
        "insert node <XXC/> into //C");
    query("/", "<A><XB/><B><XC/><C><XXC/></C><D/></B></A>");
  }

  /**
   * Distance caching tested for inserts at different levels.
   */
  @Test public void delayedDistanceAdjustment4() {
    createDB("<A><B><C/><D/></B><E/></A>");
    query("insert node <XB/> before //B, insert node <XC/> before //C, " +
        "insert node <XXC/> into //C");
    query("/", "<A><XB/><B><XC/><C><XXC/></C><D/></B><E/></A>");
  }

  /**
   * Distance caching tested for inserts at different levels.
   */
  @Test public void delayedDistanceAdjustment5() {
    createDB("<A><B><C/></B></A>");
    query("insert node <XB/> before //B, insert node <XC/> before //C");
    query("/", "<A><XB/><B><XC/><C/></B></A>");
  }

  /**
   * Distance caching tested for simple deletes.
   */
  @Test public void delayedDistanceAdjustment6() {
    createDB("<A><B/><C/></A>");
    query("delete node //B");
    query("/", "<A><C/></A>");
  }

  /**
   * Distance caching tested for simple deletes.
   */
  @Test public void delayedDistanceAdjustment7() {
    createDB("<A><B/><C/><D/><E/></A>");
    query("delete node (//B, //D)");
    query("/", "<A><C/><E/></A>");
  }

  /**
   * Distance caching tested for deletes at different levels.
   */
  @Test public void delayedDistanceAdjustment8() {
    createDB("<A><B/><C><D/><E/></C></A>");
    query("delete node (//B, //D)");
    query("/", "<A><C><E/></C></A>");
  }

  /**
   * Distance caching tested for deletes at different levels.
   */
  @Test public void delayedDistanceAdjustment9() {
    createDB("<A><B/><C><D/><E/><F/></C></A>");
    query("delete node (//B, //D)");
    query("/", "<A><C><E/><F/></C></A>");
  }

  /**
   * Distance caching tested for deletes at different levels.
   */
  @Test public void delayedDistanceAdjustment10() {
    createDB("<A><B/><C><D/><E/></C><F/></A>");
    query("delete node (//B, //D)");
    query("/", "<A><C><E/></C><F/></A>");
  }

  /**
   * Distance caching tested for deletes at different levels.
   */
  @Test public void delayedDistanceAdjustment11() {
    createDB("<A><B/><C/><D/><E/></A>");
    query("delete node (//C, //D)");
    query("/", "<A><B/><E/></A>");
  }

  /**
   * Distance caching tested for deletes at different levels.
   */
  @Test public void delayedDistanceAdjustment12() {
    createDB("<A><B/><C/><D/><E/></A>");
    query("delete node (//B, //C), insert node <CNEW><X/></CNEW> before //D");
    query("/", "<A><CNEW><X/></CNEW><D/><E/></A>");
  }

  /**
   * Distance caching tested for deletes at different levels.
   */
  @Test public void delayedDistanceAdjustment13() {
    createDB("<A><B><C/><D/></B></A>");
    query("insert node <X/> into //C," +
        "insert node <X><Y/></X> before //C," +
        "insert node <X/> after //D");
    query("/", "<A><B><X><Y/></X><C><X/></C><D/><X/></B></A>");
  }

  /**
   * Distance caching tested for neighboring inserts.
   */
  @Test public void delayedDistanceAdjustment14() {
    createDB("<A><B><C/><D/></B></A>");
    query("insert node <X><Y/></X> into //C," +
        "insert node <X><Y/></X> before //C," +
        "insert node <X><Y/></X> after //D");
    query("/", "<A><B><X><Y/></X><C><X><Y/></X>" +
        "</C><D/><X><Y/></X></B></A>");
  }

  /**
   * Distance caching tested for neighboring inserts.
   */
  @Test public void delayedDistanceAdjustment15() {
    createDB("<A><B/><C/></A>");
    query("insert node <X2/> before //C," +
        "insert node <X1/> after //B");
    query("/", "<A><B/><X1/><X2/><C/></A>");
  }

  /**
   * Distance caching tested for neighboring inserts.
   */
  @Test public void delayedDistanceAdjustment16() {
    createDB("<A><B/><C><D/></C><E/></A>");
    query("insert node <X1/> into //C," +
        "insert node <X2/> as last into //C");
    query("/", "<A><B/><C><D/><X1/><X2/></C><E/></A>");
  }

  /**
   * Tests if PRE cache is clear / free of ambiguous entries.
   */
  @Test public void delayedDistanceAdjustment17() {
    createDB("<A><B/><C/><D/></A>");
    query("insert node <X/> after //B, delete node //C");
    query("/", "<A><B/><X/><D/></A>");
  }

  /**
   * Tests if PRE cache is clear / free of ambiguous entries.
   */
  @Test public void delayedDistanceAdjustment18() {
    createDB("<A><B/><C/><D/></A>");
    query("insert node <X/> before //D, delete node //C");
    query("/", "<A><B/><X/><D/></A>");
  }

  /**
   * Tests if PRE cache is clear / free of ambiguous entries.
   */
  @Test public void delayedDistanceAdjustment19() {
    createDB("<A><B/><C/><D/></A>");
    query("replace node //C with <X/>");
    query("/", "<A><B/><X/><D/></A>");
  }

  /**
   * Testing cached distance updates.
   */
  @Test public void delayedDistanceAdjustment20() {
    query("copy $c := <n><a/><a/><a/><a/><a/></n> " +
        "modify (replace node ($c//a)[1] with <b/>, " +
        "replace node ($c//a)[2] with <b/>, " +
        "insert node <c/> into ($c//a)[3], " +
        "replace node ($c//a)[4] with <b/>, " +
        "replace node ($c//a)[5] with <b/>) " +
        "return $c");
  }

  /**
   * Testing cached distance updates. Insert + replace statement on the same target node.
   */
  @Test public void delayedDistanceAdjustment21() {
    query("copy $c := <n><a/><a/><a/></n> " +
        "modify (replace node ($c//a)[1] with <b/>, " +
        "insert node <c/> into ($c//a)[2], " +
        "replace node ($c//a)[2] with <b/>, " +
        "replace node ($c//a)[3] with <b/>) " +
        "return $c",
        "<n><b/><b/><b/></n>");
  }

  /**
   * Testing distance caching when a node is deleted and there have been updates on the
   * descendant axis. Tests effect on following nodes.
   */
  @Test public void delayedDistanceAdjustment22() {
    createDB("<A><B><C/><D/></B><E/></A>");
    query("insert node <X/> into //D, delete node //B");
    query("/", "<A><E/></A>");
  }

  /**
   * Tests if updates are executed in the correct order and if the sorting of updates
   * is stable.
   */
  @Test public void delayedDistanceAdjustment23() {
    createDB("<A><B/></A>");
    query("insert node <P2/> into //B, insert node <P3/> into //A");
    query("/", "<A><B><P2/></B><P3/></A>");
  }

  /**
   * Tests if reordering of updates works correctly.
   */
  @Test public void delayedDistanceAdjustment24() {
    createDB("<A><B/><C/><D/><E/></A>");
    query("insert node <X/> into //B, delete node //C");
    query("/", "<A><B><X/></B><D/><E/></A>");
  }

  /**
   * Tests if reordering of updates works correctly.
   */
  @Test public void delayedDistanceAdjustment25() {
    createDB("<A><B><C/></B><D/><E/></A>");
    query("insert node <X/> into //B, delete node //C");
    query("/", "<A><B><X/></B><D/><E/></A>");
  }

  /**
   * Tests if PRE value shifts are accumulated correctly for a mixture of structural and
   * non-structural updates.
   */
  @Test public void delayedDistanceAdjustment26() {
    query(
        "<n><x at1='0' at2='0'/><y at3='0'/><b/></n> update {" +
        "  delete node .//@at1," +
        "  delete node .//@at3," +
        "  rename node (.//@at2)[1] as 'at2x'" +
        "}",
        "<n><x at2x=\"0\"/><y/><b/></n>");
  }

  /**
   * Tests if side-effecting updates within transform expressions are rejected.
   * Also includes update:output() and fn:put().
   */
  @Test public void dbUpdateTransform() {
    error("copy $c := <a/> modify" + _UPDATE_OUTPUT.args("x") + " return $c", BASEX_UPDATE);
    error("<a/> update { try {" + _UPDATE_OUTPUT.args("x") + " } catch * { } }", BASEX_UPDATE);
    error("copy $c := <a/> modify" + _DB_ADD.args(NAME, " <x/>", "x.xml") + " return $c",
        BASEX_UPDATE);
    error("copy $c := <a/> modify put(<a/>, 'x.txt') return $c", BASEX_UPDATE);
  }

  /** Reject updating functions in built-in higher-order function. */
  @Test public void updatingHof() {
    error("apply(update:output#1, [<b/>])", FUNCUP_X);
    error("for-each(<a/>, update:output#1)", FUNCUP_X);
    error("for-each-pair(<a/>, <b/>, put#2)", FUNCUP_X);
  }

  /** Replaces a node with two others. */
  @Test public void duplAttribute() {
    query("replace node document { <A><B/></A> }//B with (<X/>, <X/>)");
  }

  /** Inserts attributes. */
  @Test public void attributeInserts() {
    // Issue #736
    query("declare namespace x='x';" +
        "let $x := <n01><n/><n/></n01> " +
        "for $n in $x//n " +
        "for $i in 1 to 16 " +
        "return insert node attribute {concat('x:', 'att', $i)} {} into  $n");
  }

  /** Tests the combination of transform expressions and xquery:eval(). */
  @Test public void evalFItem() {
    query("declare function local:c() { copy $a := <a/> modify () return $a };" +
      "xquery:eval('declare variable $c external; $c()', { 'c': local:c#0 })", "<a/>");
  }

  /** Tests adding an attribute and thus crossing the {@link IO#MAXATTS} line. */
  @Test public void gh752() {
    query(
        transform(
            "<x a01='' a02='' a03='' a04='' a05='' a06='' a07='' a08='' a09='' a10=''" +
            "   a11='' a12='' a13='' a14='' a15='' a16='' a17='' a18='' a19='' a20=''" +
            "   a21='' a22='' a23='' a24='' a25='' a26='' a27='' a28='' a29='' a30=''/>",
            "insert node attribute { 'b' } { '' } into $input",
            "count($input/@*)"
        ),
        31
    );
  }

  /**
   * Tests that attribute distances stay valid when the {@link IO#MAXATTS} line is crossed
   * by inserting an attribute as first (following attributes are shifted).
   */
  @Test public void attributeDistance() {
    // navigating from the 32nd attribute back to its parent must yield the element
    query("let $e := <e>{ for $i in 1 to 31 return attribute { 'a' || $i } { $i } }</e>" +
        " update { insert node attribute a0 { 0 } as first into . }" +
        " return name($e/@a31/..)", "e");
    // all 32 attributes must resolve to the element as their parent
    query("let $e := <e>{ for $i in 1 to 31 return attribute { 'a' || $i } { $i } }</e>" +
        " update { insert node attribute a0 { 0 } as first into . }" +
        " return count($e/@*[.. instance of element(e)])", 32);
  }

  /** Tests the "update" and "transform with" operators. */
  @Test public void update() {
    query("<x/> update {}", "<x/>");
    query("<x/> update { insert node <y/> into . }", "<x><y/></x>");
    query("<x/> update {} update {}", "<x/>");
    query("(<x/>, <y/>) update {}", "<x/>\n<y/>");
    error(_UPDATE_OUTPUT.args("a") + " update {}", UPNOT_X);
    error("<x/> update { 1 }", UPMODIFY);

    query("(<a>X</a>/text() update {})/..", "");

    query("<x/> transform with {}", "<x/>");
    query("<x/> transform with { insert node <y/> into . }", "<x><y/></x>");
    error(_UPDATE_OUTPUT.args("a") + " transform with {}", UPNOT_X);
    error("<x/> transform with { 1 }", UPMODIFY);
  }

  /** Tests the relaxed rule that the last step of a path may be simple, vacuous, or updating. */
  @Test public void updateLastStep() {
    query("<X/> ! (delete node .)");
    query("<X/>/(delete node .)");
    query("(<X/>, <Y/>)/(insert node <Z/> into .)");
  }

  /** Tests the expressions in modify clauses for updates. */
  @Test public void modifyCheck() {
    error("copy $c:= <a>X</a> modify 'a' return $c", UPMODIFY);
    error("copy $c:= <a>X</a> modify(delete node $c/text(), 'a') return $c", UPALL);

    error("text { <a/> update { delete node <a/>, <b/> } }", UPALL);
    error("1[<a/> update { delete node <a/>, <b/> }]", UPALL);
    error("for $i in 1 order by (<a/> update { delete node <a/>, <b/> }) return $i", UPALL);
  }

  /** Reject updating function items. */
  @Test public void updatingFuncItems() {
    query(_UPDATE_OUTPUT.args(" ?"), "update:output#1");
    query("update:output#1", "update:output#1");
    query("update:output#1, update:output#1", "update:output#1\nupdate:output#1");

    query("function() { () }()", "");
    query("declare updating function local:a() { () }; local:a#0", "local:a#0");
    query("declare function local:a() { local:a#0 };"
        + "declare updating function local:b() {" + _UPDATE_OUTPUT.args(1) + " }; local:a()",
        "local:a#0");
    query("updating function() { delete node <a/> }()");

    query("let $f := %updating function() {} return updating $f()", "");
    query("updating %updating function() {}()", "");
    query("declare function local:a() { () }; updating local:a#0()", "");

    error("function() { delete node <a/> }()", FUNCUP_X);
    error("updating %updating function() { 1 }()", UPEXPECTF);
    error("%updating function() { 1 }()", UPEXPECTF);

    error(_UPDATE_OUTPUT.args(" ?") + "(<a/>)", FUNCUP_X);
    error("update:output#1(<a/>)", FUNCUP_X);
    error("%updating function($a) {" + _UPDATE_OUTPUT.args("a") + " }(1)", FUNCUP_X);
    error("declare updating function local:a() { () }; local:a#0()", FUNCUP_X);

    query("declare function local:a() { local:b#0 };"
        + "declare updating function local:b() {" + _UPDATE_OUTPUT.args(1) + " }; "
        + "updating local:a()()", 1);
    error("declare function local:a() { local:b#0 };"
        + "declare updating function local:b() {" + _UPDATE_OUTPUT.args(1) + " }; "
        + "local:a()()", FUNCUP_X);

    error("updating count(?)(1)", FUNCNOTUP_X);
    error("updating count#1(1)", FUNCNOTUP_X);
    error("updating function($a) { count($a) }(1)", FUNCNOTUP_X);
    error("declare function local:a() { local:b#0 };"
        + "declare function local:b() { count('1') }; updating local:a()()", FUNCNOTUP_X);
  }

  /** Function tests with %updating annotations. */
  @Test public void updatingFunctionTests() {
    final String u = "declare %updating function local:u() { () }; ";

    // wildcards
    query(u + "local:u#0 instance of %updating fn(*)", true);
    query(u + "local:u#0 instance of fn(*)", true);
    query("count#1 instance of fn(*)", true);
    query("fn { 1 } instance of %updating fn(*)", false);
    query("{} instance of %updating fn(*)", false);
    query("[] instance of %updating fn(*)", false);
    query(u + "(local:u#0, count#1) instance of (%updating fn(*))+", false);
    check(u + "declare %updating function local:v($a) { () }; "
        + "(local:u#0, local:v#1)[" + _RANDOM_INTEGER.args(2) + " >= 0] "
        + "instance of (%updating fn(*))*", true, type(IterFilter.class, "(%updating fn(*))*"));

    // typed tests
    query(u + "local:u#0 instance of %updating fn() as item()*", true);
    query("true#0 instance of %updating fn() as item()*", false);
    query("{} instance of %updating fn(xs:anyAtomicType) as item()*", false);
    query("[] instance of %updating fn(xs:integer) as item()*", false);

    // other annotations are ignored
    query("declare namespace x = 'x'; fn() { 1 } instance of %x:foo fn() as item()*", true);
    query("fn() { 1 } instance of %public fn() as item()*", true);

    // annotations are only allowed for function tests
    error("{} instance of %updating map(*)", NOANN);
    error("[] instance of %updating array(*)", NOANN);
    error("{} instance of %updating map(xs:string, item())", NOANN);
    error("{} instance of %public record(*)", NOANN);
    error("{} instance of %updating record(a)", NOANN);

    // coercion
    query(u + "let $f as %updating fn(*) := local:u#0 return updating $f()", "");
    error(u + "let $f as %updating fn(*) := local:u#0 return $f()", FUNCUP_X);
    error("let $f as %updating fn(*) := fn { 1 } return $f", INVTYPE_X);
    error("let $f as %updating fn(*) := {} return $f", INVTYPE_X);
    error("let $f as %updating fn() as item()* := true#0 return $f", INVTYPE_X);
  }

  /** Coercion of updating functions. */
  @Test public void gh1430() {
    query("let $f := "
        + "function($arg as %updating function(item()*) as empty-sequence()) { $arg } "
        + "return" + VOID.args(" $f(function($e) { $e ! (delete node .) })"), "");
  }

  /** Test method. */
  @Test public void updateCheck() {
    query("declare function local:a() { fold-left((), (), function($a, $b) { local:a() }) };"
        + "declare function local:b() { () }; ()", "");
  }

  /** Test output URI is correctly resolved. */
  @Test public void put() {
    query("declare base-uri \"" + sandbox() + "\"; " + PUT.args(" <a/>", "test.xml"));
    query(_FILE_EXISTS.args(sandbox() + "test.xml"), true);
  }

  /** Test nodes with different PRE values and IDs. */
  @Test public void putId() {
    final String path = sandbox() + "put-id.xml";
    createDB("<a><b/><c/><d/></a>");
    query("delete node //b");
    query(PUT.args(" //c", path));
    query(_FILE_READ_TEXT.args(path), "<c/>");
  }

  /** Test a single node that is written to multiple output paths. */
  @Test public void putMerge() {
    query("declare base-uri \"" + sandbox() + "\"; let $node := <a/> return ("
        + PUT.args(" $node", "merge1.xml") + ',' + PUT.args(" $node", "merge2.xml") + ')');
    query(_FILE_EXISTS.args(sandbox() + "merge1.xml"), true);
    query(_FILE_EXISTS.args(sandbox() + "merge2.xml"), true);

    // the same path can only be used once
    error("declare base-uri \"" + sandbox() + "\"; let $node := <a/> return ("
        + PUT.args(" $node", "merge1.xml") + ',' + PUT.args(" $node", "merge1.xml") + ')',
        UPURIDUP_X);
  }

  /** Writes back updates on documents retrieved via fn:doc or CHECK, but not via fn:parse-xml. */
  @Test public void writeback() {
    final String doc = sandbox() + "wb-doc.xml", parsed = sandbox() + "wb-parsed.xml";
    query(_FILE_WRITE_TEXT.args(doc, "<a/>"));
    query("declare option db:writeback 'true';"
        + "insert node <b/> into " + Function.DOC.args(doc) + "/a,"
        + "insert node <b/> into " + PARSE_XML.args("<a/>", " { 'base-uri': '" + parsed + "' }")
        + "/a");
    query(_FILE_READ_TEXT.args(doc), "<a><b/></a>");
    query(_FILE_EXISTS.args(parsed), false);

    // main-memory document opened in context
    final String checked = sandbox() + "wb-check.xml";
    query(_FILE_WRITE_TEXT.args(checked, "<a/>"));
    set(MainOptions.MAINMEM, true);
    set(MainOptions.WRITEBACK, true);
    try {
      execute(new Check(checked));
      query("insert node <b/> into /a");
    } finally {
      execute(new Close());
      set(MainOptions.WRITEBACK, false);
      set(MainOptions.MAINMEM, false);
    }
    query(_FILE_READ_TEXT.args(checked), "<a><b/></a>");
  }

  /** Allows empty-sequence() as return type for updating functions. */
  @Test public void returnType() {
    query("declare %updating function local:f() as empty-sequence() {delete node <a/>};local:f()");
    query("updating function() as empty-sequence() {delete node <a/>}()");
  }

  /** Window clauses. */
  @Test public void window() {
    query("for tumbling window $w in 1 start when true() "
        + "return" + _UPDATE_OUTPUT.args(" $w"), 1);
    query("for sliding window $w in 1 start when true() end when true() "
        + "return" + _UPDATE_OUTPUT.args(" $w"), 1);
    error("for tumbling window $w in 1 start when delete node <a/> return ()",
        UPNOT_X);
    error("for tumbling window $w in 1 start when () end when delete node <a/> return ()",
        UPNOT_X);
    error("for tumbling window $w in" + _UPDATE_OUTPUT.args(1) + " start when () return ()",
        UPNOT_X);
  }

  /** Checks if updating expressions are treated like nondeterministic code. */
  @Test public void noOptimization() {
    query("<a/> update { . ! (insert node text { '1' } into .) }", "<a>1</a>");
    query("<a/> update { for $a in (1, 2) return insert node text { '1' } into . }", "<a>11</a>");
    query(_UPDATE_OUTPUT.args(1) + ',' + _UPDATE_OUTPUT.args(2), "1\n2");
  }

  /** Test. */
  @Test public void gh1576() {
    query(_UPDATE_OUTPUT.args(" [ ]"), "[]");
    query(_UPDATE_OUTPUT.args(" [ 1, (2, [ 3, 4 ]) ]"), "[1,(2,[3,4])]");
    query(_UPDATE_OUTPUT.args(" {}"), "{}");
    query(_UPDATE_OUTPUT.args(" { 1: { 2: 3 }}"), "{1:{2:3}}");

    error(_UPDATE_OUTPUT.args(" true#0"), BASEX_FUNCTION_X);
    error(_UPDATE_OUTPUT.args(" [ true#0 ]"), BASEX_FUNCTION_X);
    error(_UPDATE_OUTPUT.args(" [1, (2, [ 3, true#0 ])]"), BASEX_FUNCTION_X);
    error(_UPDATE_OUTPUT.args(" { 1: { 2: true#0 }}"), BASEX_FUNCTION_X);
  }

  /** Test. */
  @Test public void gh1693() {
    query("try { () } catch * { () }, delete node <a/>");
  }

  /** Do not merge non-updating expressions. */
  @Test public void gh1943() {
    query("let $c := <a/> ! (. update {}, . update {}) return $c[1] is $c[2]", false);
    query("let $a := <a/> let $c := ($a update {}, $a update {}) return $c[1] is $c[2]", false);

    query("<a/> ! (copy $_ := . modify () return $_)", "<a/>");
    query("let $a := <a/> let $c := ("
        + "  copy $_ := $a modify () return $_,"
        + "  copy $_ := $a modify () return $_"
        + ") return $c[1] is $c[2]", false);
  }

  /** Simple map, update checks. */
  @Test public void gh1957() {
    query("declare %updating function local:f() { (1, 2) !" + VOID.args(" .") + " }; "
        + "local:f()", "");
  }

  /** Simple map, update checks. */
  @Test public void gh1978() {
    createDB(null);
    MemoryLimit.max(0);
    try {
      final String doc = "<_>qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq"
          + "qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqsqqquqqqqqsqqsqqq"
          + "yqqsqqqqqqqqsqsqqqqqqqqqquqqquqqsqqqqqquqyuqqqqsqqquqqqqquqs"
          + "sqqqqqqsqqsqqqqsqqqqqqqqsqqqqqyqqqqsqqsqqqsqqqquqqquqqqqqquq"
          + "qqqqqqquqqqsqqqqqsuqqsqsqqqsqqqsqqsqqqqsqqqsqqqqqqqqsqsqqqsq"
          + "qqqqqqssqqsqqsqqquqqqquqqqqqqqqqsqququqqqsqqqququqqqqqqqsqqq"
          + "qsqqsqqqqqqqqquqqqqqqqqqqquqsqsqqqqqqqqqssqqsqyuqqqqsqqquqqq"
          + "qqqqqqqqqqqqqsqqqqqqqqqqqqqququuyqqsqqqqqqqqsqqqqussqqsqqsqq"
          + "qqyqqqsqqqqsqqqqqqsqqqsusqyqsqqqqqsqqqqqqqssqqqqqqqqsqsquuss"
          + "quuqqqyqqquqqqquqqqqqqqsqqusqsqqqssqquqqqsqqqquusqqqsqqusqsq"
          + "qqqqqqqqqquqqussqqqqyqqqsqyqqsqqqqqqqqqsqqqyqqsqqqqsqqqqsqqs"
          + "qsqqqqqqququqqqsqqqqqqqqququqqqqqqqsqqqqsqqqqqqqqququuyqqquq"
          + "sqsqqqqqqqqqquuqqqqqssuqqssqqqsqsqqqqqqqqqqqqqqqsqqqqquqqqqq"
          + "ssqqsqyuqqqqsqqquqqqqsqqqqqquuqsqqqqqqsqqqqqqquqqquqqssqqqsq"
          + "sqqqqqquqqqqqqqsququqqqqqqysqqqqqqqqqsqqqqqqqqsqqquuqqqqsqqs"
          + "qqqqqqqqqqqqqqsqqqqqquqqqqsqqsqqqqqqqqqsqqqqqqqqsqqsqqqqqqsq"
          + "qqyqqsqqqqqqsqqqqqqsqqqqsqqsqqqqsquqqsqyqqqqqqqsqqqqqqsququq"
          + "qqqsqqqssqqsqqqqqqqqqqquqqqssqqsusqqquqsqqquqqqsqqsqsqqsquqq"
          + "qqqqssqqusqsssqsqqqqqqsqqsqsquqqyqqqqsqqqqqqqqqqqusqsqqqsqqq"
          + "suqqssqqqssqqqqsssqqsqqqqqsqqqqqquqqqqqsqqsqquqqqqqqyqqqqqqq"
          + "qqqqsqqqqssququqqqqqqqqsqqqsqqqquqqqqqsqqqqqqqsqqqqsqqsqsqqq"
          + "qqqqququqqyqqqquqsqqqqqqqqqqsqqqqsqqqqquqqqqqssqqsqqqqsqqqqq"
          + "uqququqsqqsqqqqquqqqququqsqqqqqqsqqsqqqqqsquyqqqqqqqqqqqqsqq"
          + "qssqqqsqqqqqqqqqquqqqssqqsusqqqqqqqsqqqqsqqsqsqqqyqqqqqqqqss"
          + "qsqqsqqqqsqqqquqququqsqqsqqqquqqqququqsqqqqqqqussqsqqsqqqqqs"
          + "quyqqsqqqqsqqqqqqqqqqqsqqqyqqsquqqqqqqqsqqsqsqqqqqqququqqqsq"
          + "qqqqqqqququqqqqqqqqquqqqqqqqqqqqququuyqqquqsqsqqqqqqqqqquuqq"
          + "qqqssuqqssqqqsqsqqqqqqqqqqqqqqsqqqqquqqqqqssqqsqyuqqqqsqqquq"
          + "qqqsqqqqqquuqsqqqqqqsqqqqqqquqqquqqssqqqsqsqqqqquqqqqqqqsquq"
          + "uqqqqqqysqqqqqqqqqsqqqqqqqqsqqquuqqqqqqqqqsqqqqquqquqqqqqqqq"
          + "qqqqsqqqqqqqqsqqsqqqqqqsqqqyqqqqsquqqsqyqqqqqqqsqsqqqqqqsqqq"
          + "qqqsqqqqsqqsqqqqqqsququqqqqsqqqssqqsqqqqqqqqqqquqqqssqqsusqq"
          + "quqsqqquqqqsqqsqsqqsqqqqqqqqqsqqqqquqquqqqqqsquqqqqqqsuqqssq"
          + "qqssqqqqsssqqqssqqusqsssqsqqqqqqsqqqqqusqsqqqqssququqqqqqqqq"
          + "sqqqsqsquqqyqqqqsqqqqqqqquqqqqqqyqqqsqqqqqqqqqqssqqqqqqqqsqq"
          + "qqsqqqqquqqqqqssqqqsqqqqsqqsqsqqqqqssqqqqqqqqqqqsququuqqqssq"
          + "qqqqqqqsqqqqsqqqqquqqqqqssqqsqqquqququqsqqsqqqququqsqqqqqqsq"
          + "qsqqqqqsquyqqqqqqqqqqqqsqqqssqqqsqqqqqqqqqquqqqssqqsuqqqsqqs"
          + "qqqqussqqqsqqqyqqsqqqqsqqqqsqqsqsqqqqququqqqsqqqqqqququqqqsq"
          + "qqsqqqyqqqqqqsqqqqsqqqqqqqqququuyqqquqsqsqqqqqqqqqqqqqqqqqqq"
          + "qqqqqqsqqqqqquqqqqqssqqsqyuqqqqsqqquqqqqqqqqsqyqqqqqqqqqsqqq"
          + "qqssuqqqqqqysqqqqqqqqqqqsqqqqussqqsqqqqsqqsqsqqqqququqqqsqqq"
          + "qqqququqqquqsqqquqqqqqsusqyqqqqsqqqqqqqquqsqsqqqqqqqqqqsquqq"
          + "qssqsqqsqqqqqqqysqqquuqqqqquqqqqqqsqqqsqqqyqqqqsqqqqqqsqqqqq"
          + "qqqqqusqqqqsqqsqqqqqqqqqqqqsqqqqqqqqsqqqqqqqsqqqqqqsqqqyqqqu"
          + "uqqqquqqqqqqqqsqqqqqqsqqqqqqqqsqsqqusqqqqsqqqyqqqyqqqqqsqqsq"
          + "qqqqsqqqqqqqqsqsqqsqqsqyqqqqqqqqqqqsqsqqqqqqqqqsqqqquqqqqquq"
          + "uqsqqsqqqququqsqqqsqqqqsqqsqqqqqsqqqqqqqqsqqqsqqqsququqqsqqs"
          + "qyqqqqqqqqsqqqqqqqqqsqqqquqqqqqqququqsqqquqsqqquqqqsqqsqsqqs"
          + "qqqsqqsqqquqsqsqqqqqqqqquqqqqqsqqusqqqqqsqqquuyqqsquqqqqqqqq"
          + "qqqqqssqsqqqqqqsqqsqqqqqqqqsqqqqsqqqqquqqqqqssqqsqqqqqqsqqqq"
          + "qqqqqqqqssququqqqqqqqqsqqqqqqquqqqqqqqqqqqssqssqqqsqquqqqqqq"
          + "yqqsqqsqqqqqsquyqqsqqqqsqqqqsqqqqsqqsqsqqsqqsquqsqsssqqqqqqq"
          + "qsqqqqsqqqqquqqqqqssqqsquqqqqqqqqqqququqqyqqqquqsqqqqsqquuqq"
          + "ssqqqqqsqqsqsqququqsqqqqqqqqqqqqquqqqqqqqsqqqqquqqqqqsqqqqqq"
          + "qqqqqququqsqqqqqqqququqsqqqssqsqqsqqqqquqqqqququqsqqsqqqququ"
          + "qsqqqsqqqqqssqqqqqqqqqqqsququuqqqssqqsqqqqqsqqqqqquqqqqququq"
          + "sqqsqqqququqsqqsqqsqqqqqsquyqqsqqqqsqqqqsqqqqsqqsqsqqssssqsq"
          + "uqsqqqquqsqsssqsqqqqqqqqqsqqqqqqqqqsqquqsqqqqsqquqqqqqququqs"
          + "qssuyqqsqqqqqsqqquqsqsqqqqqqqqqsqqqqqquqqqqqqqqussqqqsqqqyqq"
          + "squqqqqqqsqqsqsqqqqququqqqsqqqqqqququqqqqqqqqquqqqqqqqqqqqqu"
          + "quuyqqquqsqsqqqqqqqqqqqqqqqqqqqqqqqqqqqqsqqqqqquqqqqqqqqssqq"
          + "sqyuqqqqsqqquqqqqqsqqqqqssuqqqqqqysqqqqqqqqqqqsqqqqussqqsqqq"
          + "uuquqqqqqsqqqqqqqqquqqqqqqqsqqqqsqqsqsqququqsqqsqqsqsqqqququ"
          + "qsqqsqqqqqqqqquqqqqqqqsqqqqqqqqqqqsqqqqqqqqsqqsqqqqqqsqqqyqq"
          + "qqqqqqsququqqsqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq"
          + "qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq"
          + "qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq"
          + "qqqqqqqqqqqqqqqqqqq</_>";
      execute(new Put("x.xml", doc));
      query("string-length(_)", 4099);
    } finally {
      MemoryLimit.max(MemoryLimit.MAX);
    }
  }

  /** Update document, temporary database on disk. */
  @Test public void gh1989() {
    createDB("<a/>");
    MemoryLimit.max(0);
    try {
      query(_DB_PUT.args(NAME, DOC, "Sandbox.xml"));
    } finally {
      MemoryLimit.max(MemoryLimit.MAX);
    }
    query(_DB_EXISTS.args(NAME), true);
    query("file:list(db:option('dbpath'))[starts-with(., '" + NAME + ".')]", "");
  }

  /** Update expression, context position. */
  @Test public void gh2002() {
    query("(<a/>, <b/>) update { insert node position() into . }", "<a>1</a>\n<b>2</b>");
  }

  /** Transform expression: NPE. */
  @Test public void gh2041() {
    error("copy $a := <a/>[. = 'x'] modify () return $a", UPSINGLE_X_X);
  }

  /** Too many element/attribute names. */
  @Test public void gh2042() {
    error("<_>{ (1 to 100000) ! element { 'x' || . } {} }</_> update {}",
        BASEX_LIMIT_X_X);
    error("<_>{ (1 to 100000) ! <_>{ attribute { 'x' || . } {} }</_>}</_> update {}",
        BASEX_LIMIT_X_X);
    error("<_>{ (1 to 1000) ! <_>{ namespace { 'x' || . } { . } }</_>}</_> update {}",
        BASEX_LIMIT_X_X);
  }

  /** Replace with empty sequence. */
  @Test public void gh2094() {
    query("<a><b/></a> update { replace node b with () }", "<a/>");
    query("<a>{ (1 to 10000) ! <b/> }</a> update { * ! (replace node . with ()) }", "<a/>");
    query("<a>{ (1 to 10000) ! <b>X</b> }</a> update { * ! (replace node . with ()) }", "<a/>");
  }

  /** Replace attribute with empty sequence. */
  @Test public void gh2095() {
    query("<e a=''/> update { replace node @a with () }", "<e/>");
    query("<e a='' b=''/> update { replace node @a with () }", "<e b=\"\"/>");
    query("<e a='' b=''/> update { replace node @b with () }", "<e a=\"\"/>");
  }

  /** Replace node: attributes following other nodes. */
  @Test public void replaceAttributeOrder() {
    error("<a>x</a> update { replace node text() with (<b/>, attribute x { }) }", UPWRELM_X);
    error("<a x=''/> update { replace node @x with (<b/>, attribute y { }) }", UPWRATTR_X);
    error("<a/> update { insert node (<b/>, attribute x { }) into . }", UPNOATTRPER_X);
  }

  /** String value of modified text nodes. */
  @Test public void gh2148() {
    query("data(<_>a</_> update { replace node text() with . || 'b' })", "ab");
  }

  /** Bogus namespace conflict when renaming attributes. */
  @Test public void gh2205() {
    query("<_ a=''/> update { rename node @a as 'x' }",
        "<_ x=\"\"/>");
    query("<_ xmlns='_' a=''/> update { rename node @a as 'x' }",
        "<_ xmlns=\"_\" x=\"\"/>");
    query("<_ xmlns:p='_' p:a=''/> update { rename node @Q{_}a as 'a' }",
        "<_ xmlns:p=\"_\" a=\"\"/>");
  }

  /** Updates: Preserve namespace declarations. */
  @Test public void gh2206() {
    final BiConsumer<String, String> run = (query, uri) ->
      query("(<_>{ " + query + "}</_> update {}) ! namespace-uri(*)", uri);
    run.accept("web:response-header(headers := { 'a':'b' })//*:header",
        "http://expath.org/ns/http-client");
    run.accept("json-to-xml('{\"A\":1}')/*/*", "http://www.w3.org/2005/xpath-functions");
    run.accept("analyze-string('a', 'a')/*", "http://www.w3.org/2005/xpath-functions");
  }

  /** Updates: Nodes in the xml namespace. */
  @Test public void gh2227() {
    query("<e a=''/> update { insert node attribute xml:a { '' } into . }",
        "<e xml:a=\"\" a=\"\"/>");
    query("<e xml:a=''/> update { insert node attribute a { '' } into . }",
        "<e a=\"\" xml:a=\"\"/>");
    query("<e/> update { insert nodes (attribute a { '' }, attribute xml:a { '' }) into . }",
        "<e a=\"\" xml:a=\"\"/>");

    error("<e a=''/> update { insert node attribute a { '' } into . }",
        UPATTDUPL_X);
    error("<e xml:a=''/> update { insert node attribute xml:a { 'b' } into . }",
        UPATTDUPL_X);
  }

  /** Update text nodes. */
  @Test public void gh2246() {
    query("text { '' } update { replace value of node . with '' }", "");
    query("text { 'a' } update { replace value of node . with 'a' }", "a");

    query("text { '' } update { replace value of node . with 'a' }", "a");
    query("text { 'a' } update { replace value of node . with '' }", "");
    query("text { 'a' } update { replace value of node . with 'A' }", "A");

    query("<x>{ 'a' }</x> update { replace value of node . with 'a' }", "<x>a</x>");
    query("<x>{ 'a' }</x> update { replace value of node . with '' }", "<x/>");
    query("<x>{ 'a' }</x> update { replace value of node . with 'A' }", "<x>A</x>");
  }

  /** Copy namespace nodes. */
  @Test public void copyNamespace() {
    query("copy $c := namespace p { 'u' } modify () return string($c)", "u");
    query("(namespace p { 'u' } update { }) ! name()", "p");
    query("let $n := namespace p { 'u' } return copy $c := $n modify () return $c is $n", false);
    error("copy $c := namespace p { 'u' } modify rename node $c as 'q' return $c", UPWRTRGTYP_X);
  }

  /** Vacuous calls of compiled functions. */
  @Test public void vacuousCall() {
    query("declare function local:f() as empty-sequence() { void(1) };"
        + "declare %updating function local:g($f) { updating $f() };"
        + "local:g(%updating fn() { local:f() })", "");
  }

  /** Vacuous calls of functions declared as {@code xs:error}. */
  @Test public void vacuousErrorType() {
    for(final String type : new String[] { "xs:error", "xs:error*" }) {
      error("declare function local:f() as " + type + " { error() };"
          + "declare %updating function local:g() { if(<a/>/*) then () else local:f() };"
          + "local:g()", FUNERR1);
    }
  }

  /** Vacuous dynamic calls of functions with a declared empty or error type. */
  @Test public void vacuousDynamicCall() {
    for(final String type : new String[] { "empty-sequence()", "xs:error" }) {
      query("let $f as fn() as " + type + " := fn() { error() } "
          + "return if(<a/>/*) then $f() else delete node <a/>", "");
      query("if(<a/>/*) then (fn() as " + type + " { error() })() else delete node <a/>", "");
    }
    // inferred types are not considered
    error("let $f := fn() as empty-sequence() { () } "
        + "return if(<a/>/*) then $f() else delete node <a/>", UPALL);
    error("let $f as fn() as item()* := fn() { () } "
        + "return if(<a/>/*) then $f() else delete node <a/>", UPALL);
    // function literals are not vacuous
    error("if(<a/>) then fn() as empty-sequence() { () } else delete node <a/>", UPALL);
  }

  /** External function declarations in updating queries. */
  @Test public void externalFunction() {
    query("declare function local:f() external; delete node <a/>", "");
  }

  /** Namespace nodes as update targets. */
  @Test public void namespaceTarget() {
    final String elem = "<a xmlns:p='u'><b/></a>";
    // namespace nodes are ignored by delete, like nodes without parents
    query(elem + " update { delete node namespace::p }", "<a xmlns:p=\"u\"><b/></a>");
    query(elem + " update { delete node (namespace::p, b) }", "<a xmlns:p=\"u\"/>");

    // all other update expressions reject them
    error(elem + " update { replace node namespace::p with <x/> }", UPTRGNODE_X);
    error(elem + " update { replace value of node namespace::p with 'v' }", UPTRGNODE_X);
    error(elem + " update { insert node <x/> before namespace::p }", UPTRGTYP2_X);
    error(elem + " update { insert node <x/> after namespace::p }", UPTRGTYP2_X);
    error(elem + " update { insert node <x/> into namespace::p }", UPTRGTYP_X);
    error(elem + " update { rename node namespace::p as 'q' }", UPWRTRGTYP_X);
  }

  /** Namespace nodes in source sequences. */
  @Test public void namespaceSource() {
    final String ns = "namespace p { 'u' }";
    // insert: namespace nodes must precede other nodes and must not conflict
    query("<t/> update { insert node (" + ns + ", <y/>) into . }", "<t><y/></t>");
    query("<t/> update { insert node (" + ns + ", " + ns + ", <y/>) into . }", "<t><y/></t>");
    error("<t/> update { insert node (<x/>, " + ns + ", <y/>) into . }", NONSALL_X);
    error("<t/> update { insert node (" + ns + ", namespace p { 'v' }, <y/>) into . }",
        DUPLNSCONS_X);

    // replace node: namespace nodes are rejected
    error("<t><x/></t> update { replace node x with " + ns + " }", UPWRELMNS_X);
    error("<t><x/></t> update { replace node x with (<y/>, " + ns + ", <z/>) }", NONSALL_X);
    error("<t a=''/> update { replace node @a with " + ns + " }", UPWRATTR_X);

    // replace value of node: source is atomized like the content of a text constructor
    query("<t>x</t> update { replace value of node . with " + ns + " }", "<t>u</t>");
    query("<t>x</t> update { replace value of node . with (<a>b</a>, 'c', " + ns + ") }",
        "<t>b c u</t>");
    query("<t>x</t> update { replace value of node . with (attribute a { 'b' }, 'c') }",
        "<t>b c</t>");
    query("<t>x</t> update { replace value of node . with () }", "<t/>");
    query("<t a='x'/> update { replace value of node @a with ('', '') }", "<t a=\" \"/>");
  }

  /** Generated attribute prefixes are unique for each namespace URI. */
  @Test public void generatedPrefixes() {
    final String a = "attribute { QName('u', 'a') } { }", b = "attribute { QName('w', 'b') } { }";
    final String result = "<t xmlns:ns0=\"u\" xmlns:ns1=\"w\" ns0:a=\"\" ns1:b=\"\"/>";
    query("<t/> update { insert node (" + a + ", " + b + ") into . }", result);
    query("<t/> update { insert node " + a + " into ., insert node " + b + " into . }", result);
    query("<t c=''/> update { replace node @c with (" + a + ", " + b + ") }", result);
    query("<t a='' b=''/> update { rename node @a as QName('u', 'a'), "
        + "rename node @b as QName('w', 'b') }", result);
    query("<t>{ " + a + ", " + b + " }</t>", result);

    // generated prefixes that are bound by the target are replaced, explicit ones are rejected
    query("<t xmlns:ns0='x'/> update { insert node " + a + " into . }",
        "<t xmlns:ns0=\"x\" xmlns:ns0_1=\"u\" ns0_1:a=\"\"/>");
    query("<t xmlns:ns0='x' c=''/> update { replace node @c with " + a + " }",
        "<t xmlns:ns0=\"x\" xmlns:ns0_1=\"u\" ns0_1:a=\"\"/>");
    error("<t xmlns:ns0='x'/> update { insert node attribute { QName('u', 'ns0:a') } { } "
        + "into . }", UPNSCONFL_X_X_X);

    // map-to-element uses the same prefixes
    query("<t/> update { insert node map-to-element({ 'e': { '@Q{u}a': '' } })/@* into . }",
        "<t xmlns:ns0=\"u\" ns0:a=\"\"/>");
  }

  /** Rename attributes: new names are processed like names of computed constructors. */
  @Test public void renameAttribute() {
    // generated prefix for names with a namespace URI and without prefix
    query("<t a=''/> update { rename node @a as QName('u', 'a') }",
        "<t xmlns:ns0=\"u\" ns0:a=\"\"/>");
    query("<t xmlns:ns0='v' a=''/> update { rename node @a as QName('u', 'a') }",
        "<t xmlns:ns0=\"v\" xmlns:ns0_1=\"u\" ns0_1:a=\"\"/>");
    query("<t a=''/> update { rename node @a as QName('http://www.w3.org/XML/1998/namespace', "
        + "'lang') }", "<t xml:lang=\"\"/>");
    // the default namespace cannot be adopted as attribute prefix
    query("(<t xmlns='u' xmlns:ns0='x' a=''/> update { rename node @a as QName('u', 'a') })"
        + "/@* ! name()", "ns0_1:a");
    query("<e xmlns='u' xmlns:ns0='x'>{ attribute { QName('u', 'a') } { } }</e>/@* ! name()",
        "ns0_1:a");
    // namespaces of enclosing constructors are not in scope of the target
    query("let $x := <x a=''/> return <r xmlns:p='u1'>{ "
        + "$x update { rename node @a as QName('u2', 'p:a') } }</r>",
        "<r xmlns:p=\"u1\"><x xmlns:p=\"u2\" p:a=\"\"/></r>");
    error("<t a=''/> update { rename node @a as 'xmlns' }", CAINV_X);
    error("<t a=''/> update { rename node @a as QName('http://www.w3.org/2000/xmlns/', 'x:a') }",
        CAINV_X);

    // database nodes
    execute(new CreateDB(NAME, "<t xmlns:ns0='v' a=''/>"));
    query("rename node /t/@a as QName('u', 'a')");
    query("/t/@* ! node-name() ! expanded-QName(.)", "Q{u}a");
    query("/t/@* ! name()", "ns0_1:a");
  }

  /** Copies with copy-namespaces no-preserve declare the namespaces of their names. */
  @Test public void copyNoPreserve() {
    final String no = "declare copy-namespaces no-preserve, inherit; copy $c := ";
    query(no + PARSE_XML.args("<r xmlns:p='P'><a><p:b/><d p:x='1'/></a></r>")
        + "/r/a modify () return $c", "<a><p:b xmlns:p=\"P\"/><d xmlns:p=\"P\" p:x=\"1\"/></a>");
    query(no + PARSE_XML.args("<r xmlns:p='P'><a><p:b/><p:c/></a></r>")
        + "/r/a modify () return in-scope-prefixes($c/*[2])", "p\nxml");
    query(no + PARSE_XML.args("<r xmlns:p='P'><a><p:b/><x><p:c/></x></a></r>")
        + "/r/a modify () return in-scope-prefixes($c/x/*)", "p\nxml");
    query(no + PARSE_XML.args("<r xmlns:p='P' xmlns:q='P'><a><p:b/><q:c/></a></r>")
        + "/r/a modify () return in-scope-prefixes($c/*[2])", "q\nxml");
  }

  /** Inserted nodes do not inherit the namespaces of their new parent with no-inherit. */
  @Test public void insertNoInherit() {
    final String no = "declare copy-namespaces preserve, no-inherit; "
        + "let $t := <t xmlns:p='urn:p' xmlns='urn:d'><u/></t> return ";
    query(no + "(copy $c := $t modify insert node <x><y/></x> into $c return $c)//*:y "
        + "! in-scope-prefixes(.)", "xml");
    query(no + "(copy $c := $t modify replace node $c/*:u with <x/> return $c)/*:x "
        + "! in-scope-prefixes(.)", "xml");
    query(no + "copy $c := $t modify insert node <x/> into $c return $c",
        "<t xmlns=\"urn:d\" xmlns:p=\"urn:p\"><u/><x xmlns=\"\"/></t>");
    query("declare copy-namespaces preserve, no-inherit; "
        + "(copy $c := <t xmlns:p='urn:p'><u/></t> modify replace node $c/u with <u/> "
        + "return $c)/u ! in-scope-prefixes(.)", "xml");
    query("(copy $c := <t xmlns:p='urn:p'/> modify insert node <x/> into $c return $c)/x "
        + "! sort(in-scope-prefixes(.))", "p\nxml");
  }

  /** Parentless copies keep the base URI of the original node. */
  @Test public void copyBaseUri() {
    final String uri = "http://x/y/doc.xml";
    final String parsed = PARSE_XML.args("<a><b/></a>", " { 'base-uri': '" + uri + "' }");
    query("base-uri(" + parsed + "/a update { })", uri);
    query("base-uri(" + parsed + "/a/b update { })", uri);
    query("base-uri((" + parsed + "/a update { })/b)", uri);
    query("base-uri(" + parsed + "/a update { } update { })", uri);
    query("base-uri(" + parsed + " update { })", uri);
    query("copy $c := " + parsed + "/a modify () return base-uri($c)", uri);
    query("declare copy-namespaces no-preserve, inherit; "
        + "copy $c := " + parsed + "/a modify () return base-uri($c)", uri);
    query("base-uri(<a xml:base='http://e/'/> update { })", "http://e/");

    // relative xml:base attributes
    final String rel = PARSE_XML.args("<a xml:base='sub/'><b/></a>",
        " { 'base-uri': '" + uri + "' }");
    query("base-uri(" + rel + "/a update { })", "http://x/y/sub/");
    query("base-uri(" + rel + "/a update { } update { })", "http://x/y/sub/");
    query("base-uri((" + rel + "/a update { })/b)", "http://x/y/sub/");
    query("base-uri(" + rel + "/a/b update { })", "http://x/y/sub/");
    query("base-uri(" + rel + "/a update { replace value of node @xml:base with 'c/' })",
        "http://x/y/c/");
    query("base-uri(" + rel + "/a update { delete node @xml:base })", uri);
    query("base-uri(" + _XQUERY_EVAL.args("<a/>", " {}", " { 'base-uri': 'http://e/' }")
        + " update { })", "http://e/");

    final String file = sandbox() + "copy-base.xml";
    query(_FILE_WRITE_TEXT.args(file, "<a/>"));
    query("base-uri(" + Function.DOC.args(file) + "/a update { }) = base-uri("
        + Function.DOC.args(file) + ")", true);
  }

  /** Pending updates of a failed try clause are discarded. */
  @Test public void tryUpdates() {
    query("<a/> update { try { rename node . as 'b', rename node . as 'c' } "
        + "catch * { insert node text { $err:code } into . } }", "<a>err:XUDY0015</a>");
    query("<a/> update { try { rename node . as 'b', error() } "
        + "catch * { insert node <x/> into . } }", "<a><x/></a>");
    query("<a/> update { insert node <x/> into ., try { insert node <y/> into . } catch * { } }",
        "<a><x/><y/></a>");
    query("<a/> update { try { insert node <x/> into ., "
        + "try { insert node <y/> into ., error() } catch * { insert node <z/> into . } "
        + "} catch * { } }", "<a><x/><z/></a>");
    query("<a/> update { try { "
        + "insert node attribute { QName('u1', 'p:x') } { } into ., "
        + "insert node attribute { QName('u2', 'p:y') } { } into . "
        + "} catch * { insert node text { $err:code } into . } }", "<a>err:XUDY0024</a>");
    query("<a b=''/> update { try { "
        + "rename node @b as QName('u1', 'p:b'), rename node . as QName('u2', 'p:a') "
        + "} catch * { insert node text { $err:code } into . } }", "<a b=\"\">err:XUDY0024</a>");
    query("count((<a/> update { try { "
        + "insert node attribute { QName('u1', 'p:x') } { } into ., "
        + "insert node attribute { QName('u1', 'p:y') } { } into . "
        + "} catch * { } })/@*)", 2);
    // conflicts with outer updates are raised outside the try clause
    error("<a/> update { rename node . as 'b', try { rename node . as 'c' } catch * { } }",
        UPMULTREN_X);
    error("<a/> update { insert node attribute { QName('u1', 'p:x') } { } into ., try { "
        + "insert node attribute { QName('u2', 'p:y') } { } into . } catch * { } }",
        UPNSCONFL2_X_X_X);
    // targets of transform expressions are checked after the evaluation of the modify clause
    error("let $x := <x/> return <a/> update { try { insert node <b/> into $x } catch * { } }",
        UPNOTCOPIED_X);
    error("let $x := <x/> return copy $c := <a/> modify "
        + "(try { insert node <b/> into $x } catch * { }) return $c", UPNOTCOPIED_X);
    error("<a/> update { try { " + _UPDATE_OUTPUT.args(1) + " } catch * { } }", BASEX_UPDATE);
    query("let $x := <x/> return <a/> update { try { insert node <b/> into $x, error() } "
        + "catch * { } }", "<a/>");

    query("try { " + _DB_CREATE.args(NAME + "try") + ", error() } catch * { }");
    query(_DB_EXISTS.args(NAME + "try"), false);

    // merged name updates of the try clause
    execute(new CreateDB(NAME, "<a/>"));
    query(_DB_COPY.args(NAME, NAME + "x") + ", try { " + _DB_COPY.args(NAME, NAME + "y") + ", "
        + _DB_COPY.args(NAME, NAME + "z") + " } catch * { }");
    query("every $s in ('x', 'y', 'z') satisfies " + _DB_EXISTS.args(" '" + NAME + "' || $s"),
        true);
    query("('x', 'y', 'z') ! " + _DB_DROP.args(" '" + NAME + "' || ."));

    final String base = "declare base-uri \"" + sandbox() + "\"; ";
    query(base + "try { " + PUT.args(" <a/>", "try.xml") + ", error() } catch * { }, "
        + PUT.args(" <b/>", "try.xml"));
    query(_FILE_READ_TEXT.args(sandbox() + "try.xml"), "<b/>");
    error(base + "try { " + PUT.args(" <a/>", "try.xml") + " } catch * { }, "
        + PUT.args(" <b/>", "try.xml"), UPURIDUP_X);
    // conflicts with outer puts are raised outside the try clause
    error(base + PUT.args(" <a/>", "try.xml") + ", try { "
        + PUT.args(" <b/>", "try.xml") + " } catch * { }", UPURIDUP_X);
    query(base + "try { " + PUT.args(" <a/>", "try2.xml") + ", "
        + PUT.args(" <b/>", "try2.xml") + " } catch * { }");
    query(_FILE_EXISTS.args(sandbox() + "try2.xml"), false);

    query(_UPDATE_OUTPUT.args(1) + ", try { " + _UPDATE_OUTPUT.args(2) + ", error() } "
        + "catch * { " + _UPDATE_OUTPUT.args(3) + " }", "1\n3");
    query(_UPDATE_OUTPUT.args(1) + ", try { " + _UPDATE_OUTPUT.args(2) + " } catch * { }",
        "1\n2");
    query(_UPDATE_OUTPUT.args(1) + ", try { " + _UPDATE_OUTPUT.args(2) + ", "
        + _UPDATE_OUTPUT.args(" " + _UPDATE_CACHE.args()) + " } catch * { }", "1\n2\n1\n2");
    query(_UPDATE_OUTPUT.args(1) + ", try { " + _UPDATE_OUTPUT.args(2) + ", "
        + _UPDATE_OUTPUT.args(" " + _UPDATE_CACHE.args(true)) + " } catch * { }", "1\n2");
  }
}
