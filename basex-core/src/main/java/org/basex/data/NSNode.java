package org.basex.data;

import java.io.*;
import java.util.*;

import org.basex.io.in.DataInput;
import org.basex.io.out.DataOutput;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * This class stores a single namespace node.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class NSNode {
  /** Child nodes of leaf nodes. */
  private static final NSNode[] EMPTY_NODES = {};

  /** Child nodes. */
  private NSNode[] nodes;
  /** Number of children. */
  private int size;
  /** Parent node. */
  private NSNode parent;
  /** ID of the set with the prefix/namespace URI pairs. */
  private int setId;
  /** PRE value, or negative distance to the end of the table (see {@link #gap}). */
  private int pre;

  /**
   * Default constructor.
   * @param pre PRE value or {@code -1}
   */
  NSNode(final int pre) {
    this(pre, 0);
  }

  /**
   * Constructor, specifying a set of prefix/namespace URI pairs.
   * @param pre PRE value or {@code -1}
   * @param setId ID of the set with the prefix/namespace URI pairs
   */
  NSNode(final int pre, final int setId) {
    this.pre = pre;
    this.setId = setId;
    nodes = EMPTY_NODES;
  }

  /**
   * Constructor for reading instances with an older storage version.
   * @param in input stream
   * @param parent parent reference
   * @param sets sets of prefix/namespace URI pairs
   * @throws IOException I/O exception
   */
  NSNode(final DataInput in, final NSNode parent, final NSSets sets) throws IOException {
    this.parent = parent;
    pre = in.readNum();
    setId = sets.put(in.readNums());
    size = in.readNum();
    nodes = new NSNode[size];
    for(int n = 0; n < size; n++) nodes[n] = new NSNode(in, this, sets);
  }

  /**
   * Writes a node and its descendants in the format of databases before version 13.
   * @param out output stream
   * @param sets sets of prefix/namespace URI pairs
   * @throws IOException I/O exception
   */
  void write(final DataOutput out, final NSSets sets) throws IOException {
    out.writeNum(pre);
    out.writeNums(sets.get(setId));
    out.writeNum(size);
    for(int c = 0; c < size; c++) nodes[c].write(out, sets);
  }

  /**
   * Counts the nodes of this subtree and stops if the specified limit is exceeded.
   * @param limit node limit
   * @return number of nodes (can be larger than the limit)
   */
  int count(final int limit) {
    int count = 1;
    // the remaining limit is passed on, so that the recursion depth is limited as well
    for(int c = 0; c < size && count <= limit; c++) count += nodes[c].count(limit - count);
    return count;
  }

  /**
   * Returns the specified child.
   * @param i index
   * @return child
   */
  NSNode child(final int i) {
    return nodes[i];
  }

  /**
   * Returns the number of children.
   * @return number of children
   */
  int children() {
    return size;
  }

  /**
   * Returns the PRE value.
   * @return PRE value
   */
  int pre() {
    return pre;
  }

  /**
   * Returns the parent node.
   * @return parent node
   */
  NSNode parent() {
    return parent;
  }

  /**
   * Returns the ID of the set with the prefix/namespace URI pairs.
   * @return set ID
   */
  int setId() {
    return setId;
  }

  // Requesting Namespaces ========================================================================

  /**
   * Finds the namespace node that is located closest to the specified PRE value.
   * @param p PRE value
   * @param data data reference
   * @return node
   */
  NSNode find(final int p, final Data data) {
    NSNode node = this;
    while(true) {
      // return this node if the PRE values of all children are greater than the searched value
      final int s = node.find(p);
      if(s == -1) return node;

      final NSNode ch = node.nodes[s];
      final int cp = ch.pre;
      // return exact hit
      if(cp == p) return ch;
      // found node is preceding sibling
      if(cp + data.size(cp, Data.ELEM) <= p) return node;
      // continue with the child
      node = ch;
    }
  }

  /**
   * Locates a child node with the specified PRE value.
   * <ul>
   *   <li> If the value is found, the position of the child node is returned.</li>
   *   <li> Otherwise, the position of the last child with a smaller PRE value is returned.</li>
   *   <li> -1 is returned if all children have greater PRE values.</li>
   * </ul>
   * @param p PRE value
   * @return position of the child node
   */
  private int find(final int p) {
    int l = 0, h = size - 1;
    while(l <= h) { // binary search
      final int m = l + h >>> 1, v = nodes[m].pre;
      if(v == p) return m;
      // nodes behind the gap have negative values
      if(v >= 0 && v < p) l = m + 1;
      else h = m - 1;
    }
    return l - 1;
  }

  // Updating Namespaces ==========================================================================

  /**
   * Deletes children in the specified range (p .. p + s - 1).
   * @param p PRE value
   * @param s size of the deleted node
   */
  void delete(final int p, final int s) {
    remove(find(p - 1) + 1, find(p + s - 1) + 1);
  }

  /**
   * Removes nodes from the child array.
   * @param s index of the first node
   * @param e index of the last node (exclusive)
   */
  private void remove(final int s, final int e) {
    final int sz = size;
    size -= e - s;
    if(size == 0) {
      nodes = EMPTY_NODES;
    } else if(e > s) {
      Array.remove(nodes, s, e - s, sz);
      Arrays.fill(nodes, size, sz, null);
    }
  }

  /**
   * Adds the specified node into the child array, which is sorted by PRE values.
   * @param node child node
   */
  void add(final NSNode node) {
    if(size == nodes.length) nodes = Arrays.copyOf(nodes, Array.newCapacity(size));

    // find inserting position
    int i = find(node.pre);
    if(i < 0 || node.pre != nodes[i].pre) i++;

    Array.insert(nodes, i, 1, size++, null);
    nodes[i] = node;
    node.parent = this;
  }

  /**
   * Moves the children that belong to the subtree of the specified element to its new node.
   * @param node new namespace node of the element (without children)
   * @param data data reference
   */
  void move(final NSNode node, final Data data) {
    final int s = find(node.pre) + 1;
    if(s == size) return;

    final int end = node.pre + data.size(node.pre, Data.ELEM);
    int e = s;
    for(; e < size; e++) {
      final int p = nodes[e].pre;
      if((p < 0 ? p + data.nodes() + 1 : p) >= end) break;
    }
    if(e == s) return;

    node.children(Arrays.copyOfRange(nodes, s, e));
    remove(s, e);
  }

  /**
   * Assigns the children of this node.
   * @param children child nodes, sorted by their PRE values
   */
  void children(final NSNode[] children) {
    // the array has no spare capacity: it is resized by the next call of add()
    nodes = children;
    size = children.length;
    for(final NSNode child : children) child.parent = this;
  }

  /**
   * Adds the specified prefix and URI reference.
   * @param sets sets of prefix/namespace URI pairs
   * @param prefixId prefix reference
   * @param uriId URI reference
   */
  void add(final NSSets sets, final int prefixId, final int uriId) {
    setId = sets.add(setId, prefixId, uriId);
  }

  /**
   * Deletes the binding of the specified prefix.
   * @param sets sets of prefix/namespace URI pairs
   * @param prefixId prefix reference
   * @return {@code true} if bindings remain
   */
  boolean deletePrefix(final NSSets sets, final int prefixId) {
    setId = sets.deletePrefix(setId, prefixId);
    return setId != 0;
  }

  /**
   * Moves the gap: descendants with the specified or a larger PRE value store the negative distance
   * to the end of the table, which is not changed by updates at smaller positions.
   * @param p PRE value
   * @param end number of table entries + 1 ({@code -1} is reserved for the root)
   */
  void gap(final int p, final int end) {
    // last child before the current gap
    int c = find(Integer.MAX_VALUE);
    for(; c >= 0 && nodes[c].pre >= p; c--) {
      nodes[c].gap(0, end);
      nodes[c].pre -= end;
    }
    if(c >= 0) nodes[c].gap(p, end);
    while(c + 1 < size && nodes[c + 1].pre + end < p) {
      nodes[++c].pre += end;
      nodes[c].gap(p, end);
    }
  }

  // Printing Namespaces ==========================================================================

  /**
   * Adds the namespace entries of a node and its descendants to a list.
   * @param list list with the PRE value, parent PRE value, level and set ID of each entry
   * @param level level of this node
   * @param start first PRE value
   * @param end last PRE value
   */
  void entries(final IntList list, final int level, final int start, final int end) {
    if(parent != null && pre >= start && pre <= end) {
      list.add(pre).add(parent.pre).add(level).add(setId);
    }
    for(int c = 0; c < size; c++) nodes[c].entries(list, level + 1, start, end);
  }

  @Override
  public String toString() {
    return "Pre[" + pre + ']';
  }
}
