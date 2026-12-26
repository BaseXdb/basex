package org.basex.query.parse;

/**
 * Node of a syntax tree: a token (without children) or the result of a grammar rule.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxNode {
  /** No children. */
  static final SyntaxNode[] NONE = { };

  /** Kind. */
  public final SyntaxKind kind;
  /** Start offset (inclusive). */
  public final int start;
  /** End offset (exclusive). */
  public final int end;
  /** Name that is used as keyword (can be {@code null}). */
  public final Keyword keyword;
  /** Children. */
  public final SyntaxNode[] children;
  /** Primary expression or simple step. */
  public boolean primary;
  /** Name of a type or record. */
  public boolean type;

  /**
   * Constructor.
   * @param kind kind
   * @param start start offset (inclusive)
   * @param end end offset (exclusive)
   * @param keyword keyword (can be {@code null})
   * @param children children
   */
  SyntaxNode(final SyntaxKind kind, final int start, final int end, final Keyword keyword,
      final SyntaxNode[] children) {
    this.kind = kind;
    this.start = start;
    this.end = end;
    this.keyword = keyword;
    this.children = children;
  }

  /**
   * Returns the number of children.
   * @return number of children
   */
  public int size() {
    return children.length;
  }

  /**
   * Returns a child.
   * @param index index
   * @return child
   */
  public SyntaxNode child(final int index) {
    return children[index];
  }

  /**
   * Returns the index of the first child that ends after an offset.
   * @param offset offset
   * @return index, or the number of children if there is none
   */
  public int index(final int offset) {
    int l = 0;
    for(int h = children.length - 1; l <= h;) {
      final int m = l + h >>> 1;
      if(children[m].end > offset) h = m - 1;
      else l = m + 1;
    }
    return l;
  }

  /**
   * Checks if this node encloses and exceeds a range.
   * @param s start of the range
   * @param e end of the range
   * @return result of check
   */
  public boolean encloses(final int s, final int e) {
    return start <= s && e <= end && (start < s || e < end);
  }

  /**
   * Returns the last child.
   * @return last child
   */
  public SyntaxNode last() {
    return children[children.length - 1];
  }

  /**
   * Returns the first child of a specific kind.
   * @param knd kind
   * @return child (can be {@code null})
   */
  public SyntaxNode child(final SyntaxKind knd) {
    for(final SyntaxNode node : children) {
      if(node.kind == knd) return node;
    }
    return null;
  }

  /**
   * Returns the first child that is a name and no keyword.
   * @return name (can be {@code null})
   */
  public SyntaxNode name() {
    for(final SyntaxNode node : children) {
      if(node.kind.eqName() && node.keyword == null) return node;
    }
    return null;
  }

  /**
   * Returns the name of the function that is called or referenced by this node.
   * @return name (can be {@code null})
   */
  public SyntaxNode function() {
    return switch(kind) {
      case FUNCTION_CALL, FUNCTION_REF, ARROW, MAPPING -> child(0).kind.eqName() ? child(0) : null;
      case RECORD_EXTENDS -> name();
      default -> null;
    };
  }

  /**
   * Checks if this node is a specific keyword.
   * @param kw keyword
   * @return result of check
   */
  public boolean is(final Keyword kw) {
    return keyword == kw;
  }

  /**
   * Checks if a child is a specific keyword.
   * @param kw keyword
   * @return result of check
   */
  public boolean has(final Keyword kw) {
    for(final SyntaxNode node : children) {
      if(node.is(kw)) return true;
    }
    return false;
  }

  @Override
  public String toString() {
    final StringBuilder sb = new StringBuilder(kind.toString());
    if(children.length != 0) {
      sb.append('[');
      for(final SyntaxNode node : children) {
        if(node != children[0]) sb.append(", ");
        sb.append(node);
      }
      sb.append(']');
    } else if(keyword != null) {
      sb.append(':').append(keyword);
    }
    return sb.toString();
  }
}
