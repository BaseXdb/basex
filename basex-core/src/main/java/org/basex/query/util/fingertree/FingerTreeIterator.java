package org.basex.query.util.fingertree;

import java.util.*;

/**
 * Iterator over the elements of a finger tree.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 *
 * @param <E> element type
 */
final class FingerTreeIterator<E> implements Iterator<E> {
  /** Number of remaining elements. */
  private long remaining;

  /** Stack of deep trees. */
  private DeepTree<?, E>[] trees;
  /** Position of the current node in the digits (negative: left, positive: right). */
  private int deepPos;
  /** Stack pointer for the deep trees. */
  private int tTop;

  /** Node stack. */
  private InnerNode<?, E>[] nodes;
  /** Position stack. */
  private int[] poss;
  /** Stack pointer. */
  private int nTop = -1;

  /** Current leaf node. */
  private Node<E, E> leaf;
  /** Position inside the current leaf. */
  private int leafPos;

  /**
   * Constructor for iterating over a single node.
   * @param root root node
   */
  FingerTreeIterator(final Node<?, E> root) {
    remaining = root.size();
    descend(root);
  }

  /**
   * Constructor for iterating over a deep fingertree.
   * @param tree finger tree
   */
  @SuppressWarnings("unchecked")
  FingerTreeIterator(final DeepTree<?, E> tree) {
    remaining = tree.size();
    trees = new DeepTree[8];
    trees[0] = tree;
    deepPos = -tree.left.length;
    descend(tree.left[0]);
  }

  @Override
  public boolean hasNext() {
    return remaining > 0;
  }

  @Override
  public E next() {
    remaining--;
    if(leafPos == leaf.arity()) {
      // leaf drained: backtrack, go to next sub-node or next node of the tree
      while(nTop >= 0 && poss[nTop] == nodes[nTop].arity() - 1) nTop--;
      descend(nTop >= 0 ? nodes[nTop].getSub(++poss[nTop]) : nextNode());
    }
    return leaf.getSub(leafPos++);
  }

  /**
   * Returns the next node of the current deep tree.
   * @return node
   */
  private Node<?, E> nextNode() {
    final DeepTree<?, E> tree = trees[tTop];
    // go to next node in left digit
    if(deepPos < -1) return tree.left[tree.left.length + ++deepPos];

    if(deepPos > 0) {
      // go to next node in right digit
      if(deepPos < tree.right.length) return tree.right[deepPos++];
      // right digit drained: backtrack one level
      trees[tTop--] = null;
    } else if(deepPos == -1) {
      final FingerTree<?, E> middle = tree.middle;
      if(middle instanceof final SingletonTree<?, E> single) {
        // iterate through the one middle node
        deepPos = 0;
        return single.elem;
      }
      if(middle instanceof final DeepTree<?, E> deep) {
        // go one level deeper
        if(++tTop == trees.length) trees = Arrays.copyOf(trees, 2 * tTop);
        trees[tTop] = deep;
        deepPos = -deep.left.length;
        return deep.left[0];
      }
    }
    // middle tree is empty or drained: go to first node in right digit
    deepPos = 1;
    return trees[tTop].right[0];
  }

  /**
   * Descends to the first leaf of the specified node.
   * @param node node
   */
  @SuppressWarnings("unchecked")
  private void descend(final Node<?, E> node) {
    Node<?, E> sub = node;
    while(sub instanceof InnerNode) {
      if(nodes == null) {
        nodes = new InnerNode[8];
        poss = new int[8];
      }
      if(++nTop == nodes.length) {
        nodes = Arrays.copyOf(nodes, 2 * nTop);
        poss = Arrays.copyOf(poss, 2 * nTop);
      }
      nodes[nTop] = (InnerNode<?, E>) sub;
      poss[nTop] = 0;
      sub = nodes[nTop].getSub(0);
    }
    leaf = (Node<E, E>) sub;
    leafPos = 0;
  }
}
