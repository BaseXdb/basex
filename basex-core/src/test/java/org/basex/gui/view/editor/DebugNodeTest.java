package org.basex.gui.view.editor;

import static org.junit.jupiter.api.Assertions.*;

import org.basex.*;
import org.basex.query.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the values of the debugger.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DebugNodeTest extends SandboxTest {
  /**
   * Paths return the nodes they have been created for.
   * @throws Exception exception
   */
  @Test public void paths() throws Exception {
    for(final String prolog : new String[] { "", "declare default element namespace 'u'; " }) {
      paths(prolog, "<a b='1' xml:c='2' xmlns=''><b>3</b>4<b>5</b>6<!--7--></a>");
      paths(prolog, "<a xmlns='u' xmlns:p='v' p:b='1' b='2'><b>3</b><p:b>4</p:b>" +
        "<b xmlns=''>5</b></a>");
    }
  }

  /**
   * Paths are correct if the last group of many children is expanded first.
   * @throws Exception exception
   */
  @Test public void groupedPaths() throws Exception {
    final String query = "<a c='0'>{ (1 to 150) ! element { 'b' || . mod 2 } { . } }</a>";
    try(QueryProcessor qp = new QueryProcessor(query, context)) {
      final DebugNode root = new DebugNode("", qp.value(), '(' + query + ')');
      assertEquals(2, root.getChildCount());
      for(final int g : new int[] { 1, 0 }) {
        final DebugNode group = (DebugNode) root.getChildAt(g);
        final DebugNode child = (DebugNode) group.getChildAt(group.getChildCount() - 1);
        query("string(" + child.path + ')', g == 1 ? 150 : 99);
      }
    }
  }

  /**
   * Copies have the same description, but neither a value nor children.
   * @throws Exception exception
   */
  @Test public void copy() throws Exception {
    try(QueryProcessor qp = new QueryProcessor("<a><b/></a>, 1", context)) {
      final DebugNode node = new DebugNode("$a", qp.value(), "$a"), copy = new DebugNode(node);
      assertEquals(node.toString(), copy.toString());
      assertEquals("$a", copy.path);
      assertNull(copy.value);
      assertFalse(node.isLeaf());
      assertTrue(copy.isLeaf());
      assertEquals(0, copy.getChildCount());
    }
  }

  /** Groups show their size and create their entries on demand. */
  @Test public void group() {
    final int[] created = { 0 };
    final DebugNode group = new DebugNode("g", 150, i -> {
      created[0]++;
      return new DebugNode("e" + i, Itr.get(i), null);
    });
    assertEquals("g \u00b7 (150)", group.toString());
    assertFalse(group.isLeaf());
    assertEquals(0, created[0]);

    // more than 100 entries are divided
    assertEquals(2, group.getChildCount());
    assertEquals(0, created[0]);
    final DebugNode last = (DebugNode) group.getChildAt(1);
    assertEquals("[101 \u2026 150]", last.toString());
    assertEquals(50, last.getChildCount());
    assertEquals(50, created[0]);
    assertEquals("e149: 149 \u00b7 xs:integer", last.getChildAt(49).toString());

    assertEquals(0, new DebugNode("g", 0, i -> null).getChildCount());
  }

  /**
   * Checks the paths of all attributes and children of an element with distinct string values.
   * @param prolog prolog of the query in which the paths are evaluated
   * @param query query that returns the element
   * @throws Exception exception
   */
  private static void paths(final String prolog, final String query) throws Exception {
    try(QueryProcessor qp = new QueryProcessor(query, context)) {
      final DebugNode root = new DebugNode("", qp.value(), '(' + query + ')');
      final int size = root.getChildCount();
      assertTrue(size > 0);
      for(int c = 0; c < size; c++) {
        final DebugNode child = (DebugNode) root.getChildAt(c);
        query(prolog + "string-join(" + child.path + ", '|')",
            Token.string(((Item) child.value).string(null)));
      }
    }
  }
}
