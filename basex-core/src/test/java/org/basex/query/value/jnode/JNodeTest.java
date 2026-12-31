package org.basex.query.value.jnode;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import org.basex.*;
import org.basex.query.*;
import org.basex.query.util.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.junit.jupiter.api.*;

/**
 * {@link JNode} tests.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class JNodeTest extends SandboxTest {
  /** Empty node. */
  private static JNode emptyNode;

  /** String representation. */
  private static final String STRING = "{\"a\":{\"x\":1,\"y\":{\"z\":2}},\"b\":{\"x\":{\"y\":2}}}";
  /** JTree query. */
  private static final String JTREE_STRING = JTREE.args(" " + STRING);
  /** Node: root. */
  private static JNode rootNode;
  /** Node: root.a. */
  private static JNode aNode;
  /** Node: root.a.x. */
  private static JNode axNode;
  /** Node: root.a.y. */
  private static JNode ayNode;
  /** Node: root.a.y.z. */
  private static JNode ayzNode;
  /** Node: root.b. */
  private static JNode bNode;
  /** Node: root.b.x. */
  private static JNode bxNode;
  /** Node: root.b.x.y. */
  private static JNode bxyNode;
  /** All nodes in document order. */
  private static JNode[] nodes;

  /**
   * Creates nodes for testing.
   * @throws QueryException query exception
   */
  @BeforeAll public static void setUp() throws QueryException {
    // maps (equal strings with single characters have the same identity)
    final XQMap ay = new MapBuilder().put(Str.get("z"), Itr.get(2)).map();
    final XQMap bx = new MapBuilder().put(Str.get("y"), Itr.get(2)).map();
    final XQMap a = new MapBuilder().put(Str.get("x"), Itr.get(1)).put(Str.get("y"), ay).map();
    final XQMap b = new MapBuilder().put(Str.get("x"), bx).map();
    final XQMap root = new MapBuilder().put(Str.get("a"), a).put(Str.get("b"), b).map();

    // tree hierarchy
    emptyNode = new JNode(XQMap.empty());

    rootNode = new JNode(root);
    aNode = new JNode(rootNode, 0);
    axNode = new JNode(aNode, 0);
    ayNode = new JNode(aNode, 1);
    ayzNode = new JNode(ayNode, 0);

    bNode = new JNode(rootNode, 1);
    bxNode = new JNode(bNode, 0);
    bxyNode = new JNode(bxNode, 0);

    // {"a":{"x":1,"y":{"z":2}},"b":{"x":{"y":2}}}
    nodes = new JNode[] { rootNode, aNode, axNode, ayNode, ayzNode, bNode, bxNode, bxyNode };
  }

  /**
   * Value atomization.
   * @throws QueryException query exception
   */
  @Test public void atomValue() throws QueryException {
    try(QueryContext qc = new QueryContext(context)) {
      assertEquals(Itr.get(1), axNode.atomValue(qc, null));
      assertEquals(Itr.get(2), ayzNode.atomValue(qc, null));
      assertEquals(Itr.get(2), bxyNode.atomValue(qc, null));

      try {
        rootNode.atomValue(qc, null);
        fail("Error expected");
      } catch(final QueryException ex) {
        assertEquals(QueryError.FIATOMIZE_X, ex.error());
      }
    }
  }

  /**
   * Item atomization.
   * @throws QueryException query exception
   */
  @Test public void atomItem() throws QueryException {
    try(QueryContext qc = new QueryContext(context)) {
      assertEquals(Itr.get(1), axNode.atomItem(qc, null));
    }
  }

  /** Sequence type. */
  @Test public void seqType() {
    assertTrue(rootNode.seqType().type.instanceOf(NodeType.get(Empty.VALUE, Types.MAP_O)));
    assertTrue(aNode.seqType().type.instanceOf(NodeType.get(Str.get("a"), Types.MAP_O)));
    assertTrue(axNode.seqType().type.instanceOf(NodeType.get(Str.get("x"), Types.INTEGER_O)));
    assertFalse(axNode.seqType().type.instanceOf(NodeType.get(Str.get("y"), Types.INTEGER_O)));
  }

  /** Instance check. */
  @Test public void instanceOf() {
    assertTrue(rootNode.instanceOf(NodeType.JNODE));
    assertTrue(rootNode.instanceOf(NodeType.get(null, null)));
    assertTrue(rootNode.instanceOf(NodeType.get(null, Types.ITEM_ZM)));
    assertTrue(rootNode.instanceOf(NodeType.get(null, Types.ITEM_O)));
    assertTrue(rootNode.instanceOf(NodeType.get(null, Types.MAP_O)));
    assertFalse(rootNode.instanceOf(NodeType.get(Str.get("key"), Types.MAP_O)));

    assertTrue(aNode.instanceOf(NodeType.get(null, Types.MAP_O)));
    assertTrue(aNode.instanceOf(NodeType.get(Str.get("a"), Types.MAP_O)));
    assertFalse(aNode.instanceOf(NodeType.get(Str.get("b"), Types.MAP_O)));
    assertFalse(aNode.instanceOf(NodeType.get(null, Types.INTEGER_O)));
    assertFalse(aNode.instanceOf(NodeType.get(Str.get("a"), Types.INTEGER_O)));

    assertTrue(axNode.instanceOf(NodeType.get(null, Types.INTEGER_O)));
    assertTrue(axNode.instanceOf(NodeType.get(Str.get("x"), Types.INTEGER_O)));
  }

  /** Equality. */
  @Test public void is() {
    for(int i = 0; i < nodes.length; i++) {
      for(int j = 0; j < nodes.length; j++) {
        assertEquals(i == j, nodes[i].is(nodes[j]));
        assertEquals(i == j, nodes[j].is(nodes[i]));
      }
    }

    assertFalse(emptyNode.is(rootNode));
    assertFalse(rootNode.is(emptyNode));

    // separately created nodes: equal nodes have equal hash codes
    final JNode ayzNode2 = new JNode(new JNode(new JNode(rootNode, 0), 1), 0);
    assertEquals(ayzNode, ayzNode2);
    assertEquals(ayzNode.hashCode(), ayzNode2.hashCode());

    query(JTREE_STRING + " ! (a is a)", true);
    query(JTREE_STRING + " ! (a is b)", false);
    query(JTREE_STRING + "/a ! (. is .)", true);
    query(JTREE_STRING + " ! (*/.. is .)", true);
    query(JTREE_STRING + "//z ! (../z is .)", true);

    query("jtree([ 1, 2 ]) ! (jnode(1) is jnode(1))", true);
    query("jtree([ 1, 2 ]) ! (jnode(1) is jnode(2))", false);
    query("jtree([ 1, 2 ]) ! (jnode(2) is jnode(1))", false);

    // sequence JNode: children with the same key are told apart by their parent
    query("jtree(({ 'a': 1 }, { 'a': 2 })) ! ((*/a)[1] is (*/a)[1])", true);
    query("jtree(({ 'a': 1 }, { 'a': 2 })) ! ((*/a)[1] is (*/a)[2])", false);
    query("jtree(({ 'a': 1 }, { 'a': 2 })) ! ((*/a)[2] is (*/a)[1])", false);
    query("jtree(({ 'a': 1 }, { 'a': 2 })) ! count(distinct-ordered-nodes(*/a))", 2);
  }

  /** Comparison. */
  @Test public void compare() {
    for(final JNode node : nodes) assertEquals(node.compare(node), 0);
    for(int i = 0; i < nodes.length; i++) {
      for(int j = i + 1; j < nodes.length; j++) {
        assertEquals(-1, nodes[i].compare(nodes[j]));
        assertEquals(1,  nodes[j].compare(nodes[i]));
      }
    }

    assertTrue(rootNode.compare(emptyNode) != 0);
    assertEquals(0, rootNode.compare(emptyNode) + emptyNode.compare(rootNode));

    query(JTREE_STRING + " ! (. << .)", false);
    query(JTREE_STRING + " ! (. >> .)", false);
    query(JTREE_STRING + " ! (a << a)", false);
    query(JTREE_STRING + " ! (a >> a)", false);
    query(JTREE_STRING + " ! (a << b)", true);
    query(JTREE_STRING + " ! (a >> b)", false);
    query(JTREE_STRING + "/a ! (. << .)", false);
    query(JTREE_STRING + " ! (*/.. << .)", false);
    query(JTREE_STRING + " ! (*/.. >> .)", false);

    query("jtree([ 1, 2 ]) ! (jnode(1) << jnode(2))", true);
    query("jtree([ 1, 2 ]) ! (jnode(1) >> jnode(2))", false);
    query("jtree([ 1, 2 ]) ! (jnode(2) << jnode(1))", false);
    query("jtree([ 1, 2 ]) ! (jnode(2) >> jnode(1))", true);

    // sequence JNode: children with the same key are ordered by their parent
    query("jtree(({ 'a': 1 }, { 'a': 2 })) ! ((*/a)[1] << (*/a)[2])", true);
    query("jtree(({ 'a': 1 }, { 'a': 2 })) ! ((*/a)[2] << (*/a)[1])", false);
  }

  /** Identity, order and IDs of looked-up children, for all map representations. */
  @Test public void mapIndex() {
    final String keys = "(1 to 12) ! ";
    for(final String map : new String[] {
      "{ 1: 1 }",
      "{ 1: 1, 'b': 2 }",
      "{ 'a': 1, 'b': 2, 'c': 3 }",
      "{ 'a': 1, 'b': 2, 'c': 3, 'd': 4, 'e': 5, 'f': 6, 'g': 7, 'h': 8, 'i': 9, 'j': 10 }",
      "map:build(" + keys + "`k{ . }`, value := fn { 1 })",
      "map:build(" + keys + "`k{ . }`)",
      "map:build(" + keys + "`k{ . }`, value := fn { xs:double(1) })",
      "map:build(" + keys + "`k{ . }`, value := fn { (., .) })",
      "map:build(" + keys + "xs:untypedAtomic(.), value := string#1)",
      "map:build(" + keys + "xs:untypedAtomic(.), value := fn { 1 })",
      "map:build(" + keys + "xs:untypedAtomic(.), value := fn { (., .) })",
      "map:build(1 to 12)",
      "map:build(1 to 12, value := string#1)",
      "map:build(1 to 12, value := fn { (., .) })",
      "map:build((1, 'a', 2.5, xs:date('2000-01-01'), true(), 'b'))",
      "fold-left(1 to 12, {}, fn($m, $i) { map:put($m, $i, $i) })",
      "fold-left(1 to 12, {}, fn($m, $i) { map:put($m, $i, $i) }) => map:remove(3)"
    }) {
      final String let = "let $m := " + map + " let $j := jtree($m) let $k := map:keys($m) ";
      query(let + "return every $p in 1 to count($k) satisfies ("
          + "let $c := $j/child::{ $k[$p] } return $c is $j/*[$p] and not($c is $j/*[$p + 1]) "
          + "and generate-id($c) = generate-id($j/*[$p]) and ($p = 1 or $j/*[$p - 1] << $c))",
          true);
      query(let + "return deep-equal($j/(for $i in reverse($k) return child::{ $i }) ! jkey(), $k)",
          true);
    }
  }

  /** Root. */
  @Test public void root() {
    for(int i = 1; i < nodes.length; i++) {
      assertEquals(rootNode, nodes[i].root());
    }
  }

  /** Parent. */
  @Test public void parent() {
    assertEquals(null, rootNode.parent());
    assertEquals(rootNode, aNode.parent());
    assertEquals(rootNode, bNode.parent());
    assertEquals(aNode.parent(), bNode.parent());
    assertNotEquals(aNode.parent(), ayzNode.parent());
  }

  /** Child check. */
  @Test public void hasChildren() {
    assertTrue(rootNode.hasChildren());
    assertTrue(aNode.hasChildren());
    assertFalse(bxyNode.hasChildren());
  }

  /** Sequence JNodes: a value with more than one item gets its own level of children. */
  @Test public void sequence() {
    // the children of a sequence JNode are keyed by their position
    query("jtree({ 'c': (44, 55) })/c => count()", 1);
    query("jtree({ 'c': (44, 55) })/c/* => count()", 2);
    query("jtree({ 'c': (44, 55) })/c/* ! jkey()", "1\n2");
    query("jtree({ 'c': (44, 55) })/c/* ! jvalue()", "44\n55");
    query("jtree({ 'c': (44, 55) })/c/jnode(2) ! jvalue()", 55);
    query("jtree({ 'c': (44, 55) })//jnode() => count()", 3);

    // empty and singleton values are leaves
    query("jtree({ 'c': 44 })/c/* => count()", 0);
    query("jtree({ 'c': () })/c/* => count()", 0);
    query("jtree(42)/* => count()", 0);
    query("jtree(())/* => count()", 0);

    // a root JNode may wrap a sequence as well
    query("jtree((1, 2, 3))/* ! jkey()", "1\n2\n3");
    query("jtree((1, 2, 3))/* ! jvalue()", "1\n2\n3");

    // maps and arrays in a sequence are only reachable via the sequence JNode
    query("jtree(({ 'a': 1 }, { 'a': 2 }))/a => count()", 0);
    query("jtree(({ 'a': 1 }, { 'a': 2 }))/*/a ! jvalue()", "1\n2");
    query("jtree(({ 'a': 1 }, { 'a': 2 }))//a ! jvalue()", "1\n2");
    query("jtree(([ 1 ], [ 2 ]))/*/* ! jvalue()", "1\n2");

    // the parent of a sequence item is the sequence JNode, not the map entry
    query("jtree({ 'c': (44, 55) })/c/jnode(1)/.. ! jkey()", "c");
    query("jtree({ 'c': (44, 55) })/c/jnode(1)/ancestor::jnode() => count()", 2);
  }

  /**
   * Deep equality.
   * @throws QueryException query exception
   */
  @Test public void deepEqual() throws QueryException {
    final DeepEqual de = new DeepEqual();
    assertTrue(rootNode.deepEqual(rootNode, de));
    assertTrue(ayzNode.deepEqual(bxyNode, de));
    assertFalse(rootNode.deepEqual(aNode, de));
  }


  /**
   * Serialization.
   * @throws QueryIOException query I/O exception
   */
  @Test public void serialize() throws QueryIOException {
    assertEquals(STRING, rootNode.serialize().toString());
    query(JTREE_STRING, STRING);
    query(JTREE_STRING + "/.", STRING);

    // a JNode is wrapped in its container; items of a sequence have none
    query("jtree({ 'a': 11 })/a", "{\"a\":11}");
    query("jtree([ 22, 33 ])/*", "[22]\n[33]");
    query("jtree({ 'c': (44, 55) })/c/*", "44\n55");
    query("jtree((1, [ 2 ], { 'k': 3 }))/*", "1\n[2]\n{\"k\":3}");
  }

  /** Node tests. */
  @Test public void nodeTest() {
    query(JTREE_STRING + "//node() => count()", 7);
    query(JTREE_STRING + "//xnode() => count()", 0);
    query(JTREE_STRING + "//element() => count()", 0);
    query(JTREE_STRING + "//jnode() => count()", 7);
    query(JTREE_STRING + "//jnode(*) => count()", 7);
    query(JTREE_STRING + "//jnode(x) => count()", 2);
    query(JTREE_STRING + "//jnode(*, xs:integer) => count()", 3);
    query(JTREE_STRING + "//jnode(x, xs:integer) => count()", 1);
    query(JTREE_STRING + "//jnode('x', xs:integer) => count()", 1);
    query(JTREE_STRING + "//jnode(\"x\", xs:integer) => count()", 1);
    query(JTREE_STRING + "//jnode(\"x\", xs:numeric) => count()", 1);
    query(JTREE_STRING + "//jnode(x, xs:anyAtomicType) => count()", 1);
    query(JTREE_STRING + "//jnode(x, item()) => count()", 2);
    query(JTREE_STRING + "//jnode(x, map(*)) => count()", 1);
    query(JTREE_STRING + "//jnode(x, item()*) => count()", 2);

    query(JTREE_STRING + "//jnode(X)", "");
    query(JTREE_STRING + "//jnode(#Q{}x)", "");
    query(JTREE_STRING + "//jnode(1)", "");
    query(JTREE_STRING + "//jnode(1.0)", "");
    query(JTREE_STRING + "//jnode(1e0)", "");
    query(JTREE_STRING + "//jnode(0xF)", "");
    query(JTREE_STRING + "//jnode(true())", "");
    query(JTREE_STRING + "//jnode(false())", "");

    error("[ 8, 9 ]/jnode(-0x8000000000000001)", RANGE_X);
    query("[ 8, 9 ]/jnode(-0x8000000000000000)", "");
    query("[ 8, 9 ]/jnode(-0x7FFFFFFFFFFFFFFF)", "");
    query("[ 8, 9 ]/jnode(-1)", "");
    query("[ 8, 9 ]/jnode(0)", "");
    query("[ 8, 9 ]/jnode(1)", "[8]");
    query("[ 8, 9 ]/jnode(2)", "[9]");
    query("[ 8, 9 ]/jnode(3)", "");
    query("[ 8, 9 ]/jnode(0x7FFFFFFF)", "");
    query("[ 8, 9 ]/jnode(0x7FFFFFFFFFFF)", "");
    query("[ 8, 9 ]/jnode(0x7FFFFFFFFFFFFFFF)", "");
    error("[ 8, 9 ]/jnode(0x8000000000000000)", RANGE_X);
  }

  /** Attribute step. */
  @Test public void axisAttribute() {
    error(JTREE_STRING + "/@*", ATTRAXIS_X);
    error(JTREE_STRING + "/attribute::*", ATTRAXIS_X);
    error(JTREE_STRING + "/attribute::attribute()", ATTRAXIS_X);
    error(JTREE_STRING + "/attribute::attribute(a)", ATTRAXIS_X);
  }

  /** Namespace step. */
  @Test public void axisNamespace() {
    error(JTREE_STRING + "/namespace::*", NSAXIS_X);
    error(JTREE_STRING + "/namespace::a", NSAXIS_X);
    error(JTREE_STRING + "/namespace-node()", NSAXIS_X);
    error(JTREE_STRING + "/namespace::{ 'a' }", NSAXIS_X);
    error("{ 'a': 1 }/namespace::*", NSAXIS_X);
  }

  /** Child step. */
  @Test public void axisChild() {
    query(JTREE_STRING + "/b", "{\"b\":{\"x\":{\"y\":2}}}");
    query(JTREE_STRING + "/b/x", "{\"x\":{\"y\":2}}");
    query(JTREE_STRING + "/b/x/y", "{\"y\":2}");

    query(JTREE_STRING + "/*", "{\"a\":{\"x\":1,\"y\":{\"z\":2}}}\n{\"b\":{\"x\":{\"y\":2}}}");
    query(JTREE_STRING + "/*/*", "{\"x\":1}\n{\"y\":{\"z\":2}}\n{\"x\":{\"y\":2}}");
    query(JTREE_STRING + "/*/*/*", "{\"z\":2}\n{\"y\":2}");
    query(JTREE_STRING + "/*/*/*/*", "");

    query(JTREE_STRING + "/* => count()", 2);
    query(JTREE_STRING + "/*/* => count()", 3);
    query(JTREE_STRING + "/*/*/* => count()", 2);
    query(JTREE_STRING + "/*/*/*/* => count()", 0);
  }

  /** Descendant step. */
  @Test public void axisDescendant() {
    query(JTREE_STRING + "//b", "{\"b\":{\"x\":{\"y\":2}}}");
    query(JTREE_STRING + "//x", "{\"x\":1}\n{\"x\":{\"y\":2}}");
    query(JTREE_STRING + "//y", "{\"y\":{\"z\":2}}\n{\"y\":2}");

    query(JTREE_STRING + "//* => count()", 7);
    query(JTREE_STRING + "//*//* => count()", 5);
    query(JTREE_STRING + "//*//*//* => count()", 2);
    query(JTREE_STRING + "//*//*//*//* => count()", 0);
    query(JTREE_STRING + "//x => count()", 2);
  }

  /** Descendant-or-self step. */
  @Test public void axisDescendantOrSelf() {
    query(JTREE_STRING + "/descendant-or-self::* => count()", 8);
    query(JTREE_STRING + "/descendant-or-self::*/descendant-or-self::* => count()", 8);
    query(JTREE_STRING + "/descendant-or-self::*/descendant-or-self::*/descendant-or-self::* "
        + "=> count()", 8);
  }

  /** Direct key lookup: pruned and unpruned traversals must return the same nodes. */
  @Test public void axisDirectLookup() {
    // atomic values: subtrees may be pruned via a direct key lookup
    final String flat = "{ 'a': 1, 'b': 2, 'c': 3, 'd': 4, 'e': 5 }";
    // nested values: deeper matches must not be pruned
    final String deep = "{ 'a': { 'b': { 'a': 1 } } }";

    // context type known at compile time: the step is specialized to a JNode test
    query(flat + " -> count(descendant::a)", 1);
    query(flat + " -> count(descendant::z)", 0);
    query(flat + " -> count(child::a)", 1);
    query(deep + " -> count(descendant::a)", 2);
    query(deep + " -> count(descendant::b)", 1);
    query(deep + " -> count(child::b)", 0);

    // context type unknown at compile time: the results must be the same
    final String jflat = "parse-json('{ \"a\": 1, \"b\": 2, \"c\": 3, \"d\": 4, \"e\": 5 }')";
    final String jdeep = "parse-json('{ \"a\": { \"b\": { \"a\": 1 } } }')";
    query(jflat + " -> count(descendant::a)", 1);
    query(jflat + " -> count(descendant::z)", 0);
    query(jflat + " -> count(child::a)", 1);
    query(jdeep + " -> count(descendant::a)", 2);
    query(jdeep + " -> count(descendant::b)", 1);
    query(jdeep + " -> count(child::b)", 0);

    // untyped atomic keys are selected like string keys
    query("map:merge(({ xs:untypedAtomic('a'): 1 }, { xs:untypedAtomic('b'): 2 }, "
        + "{ xs:untypedAtomic('c'): 3 }, { xs:untypedAtomic('d'): 4 }, "
        + "{ xs:untypedAtomic('e'): 5 })) -> count(descendant::a)", 1);
    // integer keys and array members are never selected by a name test
    query("map:merge(({ 1: 1 }, { 2: 2 }, { 3: 3 }, { 4: 4 }, { 5: 5 })) "
        + "-> count(descendant::a)", 0);
    query("[ 1, 2, 3, 4, 5 ] -> count(descendant::a)", 0);
    // namespaced and local name tests never select JNodes
    query(flat + " -> count(descendant::Q{urn:x}a)", 0);
    query(flat + " -> count(descendant::*:a)", 0);

    // selectors: array members are keyed by integers
    query("jtree([ 10, 20 ])/2.0 ! jkey() ! (. instance of xs:integer)", true);
    query("jtree((10, 20))/2.0 ! jkey() ! (. instance of xs:integer)", true);
    query("jtree([ 10, 20 ])/2.5", "");
    // selectors: map entries keep their stored keys
    query("jtree({ 1: 'a' })/1.0 ! jkey() ! (. instance of xs:integer)", true);
    query("jtree({ 'x': 'a' })/xs:untypedAtomic('x') ! jkey() ! (. instance of xs:string)",
        true);
    query("jtree({ 'x': 'a', 'y': 'b' })/y ! path()", "/y");
    query("let $j := jtree({ 'x': 'a', 'y': 'b' }) return $j/y is $j/*[2]", true);
    // typed maps
    final String ints = "jtree(map:merge((1 to 100) ! { .: string(.) }))";
    query(ints + "/50.0 ! jkey() ! (. instance of xs:integer)", true);
    final String strs = "jtree(map:merge((1 to 100) ! { string(.): . }))";
    query(strs + "/xs:untypedAtomic('50') ! jkey() ! (. instance of xs:string)", true);
    final String atms = "jtree(map:merge((1 to 100) ! { xs:untypedAtomic(.): . }))";
    query(atms + "/child::{ '50' } ! jkey() ! (. instance of xs:untypedAtomic)", true);
    // trie map
    final String trie = "jtree(map:put(map:merge((1 to 100) ! { .: . }), 'x', 0))";
    query(trie + "/50.0 ! jkey() ! (. instance of xs:integer)", true);
    query("let $j := " + trie + " return $j/50 is $j/*[50]", true);
  }

  /** Ancestor step. */
  @Test public void axisAncestor() {
    query(JTREE_STRING + "//y/ancestor::y", "");
    query(JTREE_STRING + "//y/ancestor::x", "{\"x\":{\"y\":2}}");
    query(JTREE_STRING + "//y/ancestor::b", "{\"b\":{\"x\":{\"y\":2}}}");
    query(JTREE_STRING + "//y/ancestor::* => count()", 4);
    query(JTREE_STRING + "//y/ancestor::node() => count()", 4);
  }

  /** Ancestor-or-self step. */
  @Test public void axisAncestorOrSelf() {
    query(JTREE_STRING + "//y/ancestor-or-self::y", "{\"y\":{\"z\":2}}\n{\"y\":2}");
    query(JTREE_STRING + "//y/ancestor-or-self::x", "{\"x\":{\"y\":2}}");
    query(JTREE_STRING + "//y/ancestor-or-self::b", "{\"b\":{\"x\":{\"y\":2}}}");
    query(JTREE_STRING + "//y/ancestor-or-self::* => count()", 6);
    query(JTREE_STRING + "//y/ancestor-or-self::node() => count()", 6);
  }

  /** Self step. */
  @Test public void axisSelf() {
    query(JTREE_STRING + "//*/self::y", "{\"y\":{\"z\":2}}\n{\"y\":2}");
    query(JTREE_STRING + "//*/self::z", "{\"z\":2}");
    query(JTREE_STRING + "//*/self::w", "");

    query(JTREE_STRING + "//z/self::z", "{\"z\":2}");
    query(JTREE_STRING + "//z/self::*", "{\"z\":2}");
    query(JTREE_STRING + "//z/self::jnode()", "{\"z\":2}");
    query(JTREE_STRING + "//z/self::node()", "{\"z\":2}");
    query(JTREE_STRING + "//z/self::xnode()", "");
  }

  /** Parent step. */
  @Test public void axisParent() {
    query(JTREE_STRING + "//z/..", "{\"y\":{\"z\":2}}");
    query(JTREE_STRING + "//z/../..", "{\"a\":{\"x\":1,\"y\":{\"z\":2}}}");
    query(JTREE_STRING + "/*/..", STRING);
    query(JTREE_STRING + "/*/../..", "");
  }

  /** Item step: the items of a value, regardless of its cardinality. */
  @Test public void axisItem() {
    final String names = "jtree([ { 'm': () }, { 'm': 'H' }, { 'm': ('E', 'D') } ])";
    // sequence JNode: same nodes as the child axis
    query("jtree({ 'c': (44, 55) })/c/item::* ! jkey()", "1\n2");
    query("jtree({ 'c': (44, 55) })/c/item::* ! jvalue()", "44\n55");
    query("jtree({ 'c': (44, 55) })/c ! (item::jnode(2) is jnode(2))", true);
    query("jtree({ 'c': (44, 55) })/c/item::*/.. ! jkey()", "c");
    // empty value: no items
    query("jtree({ 'c': () })/c/item::* => count()", 0);
    // singleton: a single item node with key 1 whose parent is the origin
    query("jtree({ 'c': 44 })/c/item::* ! jkey()", 1);
    query("jtree({ 'c': 44 })/c/item::* ! jvalue()", 44);
    query("jtree({ 'c': 44 })/c/item::{ 1 } ! jvalue()", 44);
    query("jtree({ 'c': 44 })/c/item::{ 2 } => count()", 0);
    query("jtree({ 'c': 44 })/c/item::*/.. ! jkey()", "c");
    query("jtree({ 'c': [ 44 ] })/c/item::*/1 ! jvalue()", 44);
    query("jtree({ 'c': 44 })/c/item::*/item::* ! jkey()", 1);
    query("jtree(44)/item::* ! jvalue()", 44);
    query("jtree(44)/item::*/..", 44);
    // spec example: three leaf JNodes vs. two children
    query(names + "/*/m/item::* ! jvalue()", "H\nE\nD");
    query(names + "/*/m/child::* ! jvalue()", "E\nD");

    // item nodes are no children, and they are distinct from them
    query("jtree({ 'c': [ 44 ] })/c ! (item::* is jnode(1))", false);
    query("jtree({ 'c': [ 44 ] })/c ! (item::*/1 is jnode(1))", false);
    query("jtree({ 'c': [ 44 ] })/c ! (item::* is item::*)", true);
    query("jtree({ 'c': [ 44 ] })/c ! (generate-id(item::*) = generate-id(.))", false);
    query("jtree({ 'c': [ 44 ] })/c ! (generate-id(item::*) = generate-id(jnode(1)))", false);
    query("jtree({ 'c': [ 44 ] })/c ! (item::* >> .)", true);
    query("jtree({ 'c': [ 44 ] })/c ! (item::* << jnode(1))", true);
    query("jtree({ 'c': [ 44 ] })/c ! (item::*/1 << jnode(1))", true);
    query("jtree({ 'c': [ 44 ] })/c ! ((jnode(1), item::*) ! jvalue())", "44\n[44]");
    query("jtree({ 'c': [ 44 ] })/c ! ((jnode(1) | item::*) ! jvalue())", "[44]\n44");
    // like attributes, item nodes have no siblings, and the children of the parent follow them
    query("jtree({ 'c': [ 44 ] })/c ! count(item::*/following-sibling::*)", 0);
    query("jtree({ 'c': [ 44 ], 'd': 1 })/c/item::*/following::* ! jvalue()", "44\n1");
    query("jtree({ 'c': [ 44 ] })/c ! (item::*/following::* is jnode(1))", true);
    query("jtree({ 'c': [ 44 ] })/c/jnode(1)/preceding::* => count()", 0);
    query("jtree({ 'c': [ 44 ] })/c/item::*/ancestor::* => count()", 2);
    query("jtree({ 'c': [ 44 ] })/c//item::* => count()", 2);
    query("jtree({ 'c': [ 44 ] })//* => count()", 2);
    query("jtree({ 'c': 44 })/c/item::* ! path()", "/c/item::*");
    query("jtree({ 'c': [ 44 ] })/c/item::*/1 ! path()", "/c/item::*/1");
    query("jtree({ 'c': (44, 55) })/c/item::* ! path()", "/c/1\n/c/2");

    // serialization: item nodes have no container
    query("jtree({ 'c': 44 })/c/item::*", 44);
    query("jtree({ 'c': [ 44 ] })/c/item::*", "[44]");
    query("jtree([ { 'c': 44 } ])/*/item::*", "{\"c\":44}");
    query("jtree({ 'c': 44 })/c/item::* ! string()", 44);

    // item axis on XML nodes
    error("<a/>/item::*", ITEMAXIS_X);
    error("document { <a/> }/item::*", ITEMAXIS_X);
    error("(<a/>, { 'c': 44 })/item::*", ITEMAXIS_X);
  }

  /** Preceding-sibling step. */
  @Test public void axisPrecedingSibling() {
    query(JTREE_STRING + "//y/preceding-sibling::*", "{\"x\":1}");
    query(JTREE_STRING + "//x/preceding-sibling::*", "");

    // array members and map entries, positional access, name test, item node
    final String array = " jtree(array:build(1 to 5))/*[3]";
    query(array + "/preceding-sibling::* ! jkey()", "1\n2");
    query(array + "/preceding-sibling::*[1] ! jkey()", 2);
    query(" jtree({ 'a': 1, 'b': 2, 'c': 3 })/c/preceding-sibling::a ! jkey()", "a");
    query(" jtree(1)/item::*/preceding-sibling::*", "");
    // linear costs
    query(" count(jtree(array:build(1 to 100_000))/* ! preceding-sibling::*[1])", 99_999);
  }

  /** Following-sibling step. */
  @Test public void axisFollowingSibling() {
    query(JTREE_STRING + "//y/following-sibling::*", "");
    query(JTREE_STRING + "//x/following-sibling::*", "{\"y\":{\"z\":2}}");

    // array members and map entries, positional access, name test, item node
    final String array = " jtree(array:build(1 to 5))/*[3]";
    query(array + "/following-sibling::* ! jkey()", "4\n5");
    query(array + "/following-sibling::*[1] ! jkey()", 4);
    query(" jtree({ 'a': 1, 'b': 2, 'c': 3 })/a/following-sibling::c ! jkey()", "c");
    query(" jtree(1)/item::*/following-sibling::*", "");
    // linear costs
    query(" count(jtree(array:build(1 to 100_000))/* ! following-sibling::*[1])", 99_999);
  }

  /** Following step. */
  @Test public void axisFollowing() {
    query(JTREE_STRING + "/*/following::* => count()", 3);
    query(JTREE_STRING + "//z/following::* => count()", 3);
    query(JTREE_STRING + "//b/following::* => count()", 0);
    query(JTREE_STRING + "//a/following::* => count()", 3);
 }

  /** Preceding step. */
  @Test public void axisPreceding() {
    query(JTREE_STRING + "/*/preceding::* => count()", 4);
    query(JTREE_STRING + "//*/preceding::* => count()", 4);
    query(JTREE_STRING + "//z/preceding::*", "{\"x\":1}");
    query(JTREE_STRING + "//b/preceding::* => count()", 4);
    query(JTREE_STRING + "//a/preceding::* => count()", 0);
 }

  /** Absolute path expressions starting at a map or array. */
  @Test public void absolutePath() {
    // single slash: map or array is coerced to a root JNode
    query("declare context item := { 'a': 1, 'b': 2 }; /a", "{\"a\":1}");
    query("declare context item := { 'a': 1, 'b': 2 }; /b", "{\"b\":2}");
    query("declare context item := { 'a': 1, 'b': 2 }; /* => count()", 2);
    query("declare context item := [ 8, 9 ]; /jnode(2)", "[9]");
    // an absolute path is a navigational step: it starts at the root of the context JNode
    query("({ 'a': 1 }) / (/a)", "{\"a\":1}");

    // double slash: descendants of the coerced root JNode
    query("declare context item := { 'a': { 'b': 2 } }; //b", "{\"b\":2}");
    query("declare context item := { 'a': { 'b': 2 } }; //jnode() => count()", 2);
    query("declare context item := [ [ 1, 2 ] ]; //jnode(*, xs:integer) => count()", 2);

    // type error if the context item is neither node, map, nor array
    error("declare context item := 123; /a", PATHNODE_X_X_X);
    error("declare context item := 123; //a", PATHNODE_X_X_X);
    error("declare context item := <a/>; /a", NODOC_X);
  }

  /** Nested path expressions: only navigational steps navigate, others select by key. */
  @Test public void nestedPath() {
    // a nested path rooted in a variable is no navigational step: its value is used as a key
    query("let $j := { 'a': 1 } return $j/($j/a)", "");
    query("let $j := { 'a': 1 } return $j/(($j/a)[true()])", "");
    query("let $j := { 'a': { 'b': 2 } } return $j/($j/a/b)", "");
    // equivalent form with the inner JNode precomputed
    query("let $j := { 'a': 1 } let $x := $j/a return $j/$x", "");
    // navigational steps: the path root must still be coerced to a JNode
    query("let $j := { 'a': 1 } return $j/(a[true()])", "{\"a\":1}");
    query("let $j := { 'a': { 'b': 2 } } return $j/(a/b)", "{\"b\":2}");
  }

  /** Non-navigational steps over JNodes are selectors: their value is atomized to a key. */
  @Test public void pathResultType() {
    error("let $j := { 'a': 1 } return $j/$j", FIATOMIZE_X);
    error("{ 'a': 1 }/({ 'b': 2 })", FIATOMIZE_X);
    error("{ 'a': 1 }/(true#0)", FIATOMIZE_X);
    query("{ 'a': { 'b': 'c' } }/<a>a</a>", "{\"a\":{\"b\":\"c\"}}");
    query("{ 'a': 1 }/<x>y</x>", "");
    query("{ 'a': 1 }/(<x>y</x>, 'a')", "{\"a\":1}");
    query("[ 10, 20, 30 ]/(2)", "[20]");
    query("{ 'a': 1 }/('a')", "{\"a\":1}");
    query("{ 'a': 1 }/(42)", "");
  }

  /** Lookups on a path result: the JNode is coerced to its jvalue, the value is returned. */
  @Test public void pathLookup() {
    query("(" + JTREE_STRING + "/a)?x", 1);
    query("(" + JTREE_STRING + "/a)?y?z", 2);
    query("(" + JTREE_STRING + "/b)?x?y", 2);
    // navigation ('/') and lookup ('?') can be mixed within one expression
    query("(" + JTREE_STRING + "/b/x)?y", 2);
    query("({ 'a': { 'b': 3 } }/a)?b", 3);
    // lookup on a JNode whose value is atomic raises a type error
    error("(" + JTREE_STRING + "//x)?y", LOOKUP_X);

    // a lookup is no navigational step: it is evaluated as a selector with absent focus
    final String map = "let $m := { 'p': { 'name': 'N', 'x': 1 } } return $m/p/";
    error(map + "x/(..)?name", SELECTORCTX_X);
    error(map + "x/(parent::node())?name", SELECTORCTX_X);
    error(map + "(.)?name", SELECTORCTX_X);
    error("{ 'a': { 'b': { 'c': 1 } } }/(a)?b?c", SELECTORCTX_X);
    query(map + "x ! (..)?name", "N");
    query("<a><b/></a>/(b ! { 'c': 1 })?c", 1);
  }

  /** Static types of atomized JNodes. */
  @Test public void atomizedType() {
    check("distinct-values({ [ <?_ x?> ]: 1 }/*)", 1, type(DATA, "xs:integer"));
    check("distinct-values({ 'a': (1, 2), 'b': 3 }/*)", "1\n2\n3",
        type(DISTINCT_VALUES, "xs:integer+"));
    check("distinct-values({ 'a': [ 1, 2 ] }/*)", "1\n2", type(DISTINCT_VALUES, "xs:integer*"));

    // each JNode atomizes to exactly one item
    final String j = "{ 'a': 1, 'b': 2 }";
    check("data(" + j + "/*)", "1\n2", root(DATA) + " and .//@size = 2");
    check("count(" + j + "/*) = count(distinct-values(" + j + "/*))", true,
        exists(DUPLICATE_VALUES));
    check("items-at((1, 2), " + j + "/a)", 1, type(ITEMS_AT, "xs:integer?"));
    final String func = "declare %%basex:inline(0) function f($m as map(xs:string, xs:integer)) "
        + "{ %s }; f({ 'a': random:integer(1) }), f({ 'b': 3, 'a': 2 })";
    check(String.format(func, "zero-or-one($m/a) coerce as xs:integer?"), "0\n2",
        empty(ZERO_OR_ONE));
    check(String.format(func, "count(data($m/*))"), "1\n2", empty(DATA));
    check(String.format(func, "for $j in $m/* order by $j return string($j)"), "0\n2\n3",
        exists(SORT));

    // arithmetic rewrites must atomize JNodes
    query("let $j := jtree({ 'a': 6 }) return ($j/a * 1, $j/a - 0, $j/a div 1)", "6\n6\n6");

    // single-item comparisons must atomize JNodes
    query("{ 'a': 1 }/a = 1", true);
    query("{ 'a': 1 }/a eq 1", true);
    query("{ 'a': 2.5 }/a > 1 and { 'a': 2.5 }/a < 3", true);
    query("{ 'a': 'x' }/a > 'a' and { 'a': 'x' }/a < 'z'", true);
    query("{ 'a': [ [ 7 ] ] }/a = 7", true);
    query("{ 'a': () }/a = 1", false);
    query("[ (), () ]/* = 1", false);
    query("[ (), () ]/* > 'a' and [ (), () ]/* < 'z'", false);
    query("[ (), () ]/* || ''", "");
    query("atomic-equal({ 'a': 1 }/a, 1)", true);
  }

  /** Coercion: JNodes that do not match the required type are replaced with their values. */
  @Test public void coerce() {
    // dynamic input, prevents pre-evaluation
    final String j = "(if(random:double() < 2) then { 'e': (), 'm': ({ 'a': 1 }, { 'a': 2 }) } "
        + "else {})";
    final String f = "declare function f($m as %s) { count($m) }; f(%s)";

    // atomized JNode with empty value
    query(String.format(f, "xs:base64Binary?", "{ 'e': () }/e"), 0);
    query(String.format(f, "xs:base64Binary?", j + "/e"), 0);
    query("let $x as xs:string? := { 'e': () }/e return empty($x)", true);

    // non-atomic target types
    query(String.format(f, "map(*)?", "{ 'e': () }/e"), 0);
    query(String.format(f, "map(*)?", j + "/e"), 0);
    query(String.format(f, "map(*)*", "{ 'm': ({ 'a': 1 }, { 'a': 2 }) }/m"), 2);
    query(String.format(f, "map(*)*", j + "/m"), 2);
    query(String.format(f, "map(*)*", j + "/e"), 0);
    error(String.format(f, "map(*)", j + "/m"), INVTYPE_X);
    query("count(" + j + "/m coerce as fn(*)*)", 2);
    query("count(" + j + "/m coerce as (map(*) | xs:string)*)", 2);
    query("count(" + j + "/m coerce as jnode())", 1);
    query("count(zero-or-one(" + j + "/m) coerce as map(*)*)", 2);
    query("empty((" + j + "/e otherwise { 'b': 1 }) coerce as map(*)?)", true);

    // choice with atomic alternative: arrays are atomized
    final String a = "(if(random:double() < 2) then [ 1, 2 ] else [])";
    query("count(" + a + " coerce as (map(*) | xs:integer)*)", 2);
    query("let $x as (map(*) | xs:integer)* := " + a + " return count($x)", 2);
  }

  /** EBV. */
  @Test public void ebv() {
    query("boolean([] => jtree())", true);
    query("boolean({} => jtree())", true);
    query("boolean({ 0: 0, false(): false() } => jtree())", true);

    query("if({} => jtree()) { 1 }", 1);
    query("if({ 0: 0, false(): false() } => jtree()) { 1 }", 1);
  }

  /** Node constructors. */
  @Test public void constructors() {
    query("<a>{ [ <b/> ]/1 }</a>", "<a><b/></a>");
    query("<a>{ [ [ 1, 2 ] ]/1, 3 }</a>", "<a>1 2 3</a>");
    query("document { jtree(<b/>) }", "<b/>");
    error("<a>{ { 'x': {} }/x }</a>", CONSFUNC_X);
  }
}
