package org.basex.query.parse;

import static org.basex.util.Token.*;

import java.util.*;

import org.basex.query.parse.SyntaxTree.*;
import org.basex.query.util.*;

/**
 * Position in a complete syntax tree: the nodes that lead to an offset, and the variables that are
 * in scope there.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxScope {
  /** Nodes with variables that are visible in the nodes that follow. */
  private static final Set<SyntaxKind> BINDINGS = EnumSet.of(SyntaxKind.FOR_CLAUSE,
    SyntaxKind.FOR_BINDING, SyntaxKind.LET_CLAUSE, SyntaxKind.LET_BINDING, SyntaxKind.LET_STRUCT,
    SyntaxKind.WINDOW_CLAUSE, SyntaxKind.WINDOW_START, SyntaxKind.WINDOW_END,
    SyntaxKind.GROUP_CLAUSE, SyntaxKind.GROUP_SPEC, SyntaxKind.COUNT_CLAUSE, SyntaxKind.PARAMETERS,
    SyntaxKind.PARAMETER);
  /** Nodes with variables that must have distinct names. */
  private static final Set<SyntaxKind> DISTINCT = EnumSet.of(SyntaxKind.PARAMETERS,
    SyntaxKind.FOR_BINDING, SyntaxKind.WINDOW_CLAUSE);
  /** Tokens that separate operands. */
  private static final Set<SyntaxKind> SEPARATORS = EnumSet.of(SyntaxKind.COMMA,
    SyntaxKind.SEMICOLON, SyntaxKind.LPAREN, SyntaxKind.RPAREN, SyntaxKind.LBRACKET,
    SyntaxKind.RBRACKET, SyntaxKind.LBRACE, SyntaxKind.RBRACE);
  /** Nodes whose variables are visible in their own expressions. */
  private static final Set<SyntaxKind> OWNERS = EnumSet.of(SyntaxKind.TYPESWITCH_CASE,
    SyntaxKind.TYPESWITCH_DEFAULT, SyntaxKind.WINDOW_START, SyntaxKind.WINDOW_END);

  /** Syntax tree. */
  private final SyntaxTree tree;
  /** Nodes from the root to the innermost node. */
  public final List<SyntaxNode> path = new ArrayList<>();
  /** Indexes of the nodes in their parent nodes. */
  private final List<Integer> indexes = new ArrayList<>();

  /**
   * Constructor for an empty path.
   * @param tree syntax tree
   */
  SyntaxScope(final SyntaxTree tree) {
    this.tree = tree;
  }

  /**
   * Constructor.
   * @param tree syntax tree
   * @param offset offset
   */
  public SyntaxScope(final SyntaxTree tree, final int offset) {
    this.tree = tree;
    SyntaxNode node = tree.root;
    path.add(node);
    while(true) {
      // whitespace and unfinished input belong to the preceding node
      int c = node.index(offset);
      if(c == node.size() || node.child(c).start > offset) c--;
      if(c < 0) break;
      node = node.child(c);
      path.add(node);
      indexes.add(c);
    }
  }

  /**
   * Returns the innermost node.
   * @return node
   */
  public SyntaxNode node() {
    return path.getLast();
  }

  /**
   * Returns the parent of the innermost node.
   * @return node (can be {@code null})
   */
  public SyntaxNode parent() {
    return path.size() > 1 ? path.get(path.size() - 2) : null;
  }

  /**
   * Returns the local variables that are in scope.
   * @return variables (innermost ones last)
   */
  public List<SyntaxNode> variables() {
    final List<SyntaxNode> list = new ArrayList<>();
    final int ps = indexes.size();
    for(int p = 0; p < ps; p++) visible(path.get(p), indexes.get(p), list);
    return list;
  }

  /**
   * Collects the variables that are bound by the preceding siblings of a child.
   * @param node node
   * @param index index of the child
   * @param list variables
   */
  private static void visible(final SyntaxNode node, final int index,
      final List<SyntaxNode> list) {
    if(node.kind == SyntaxKind.ERROR || node.child(index).kind == SyntaxKind.ERROR) {
      list.addAll(new Unexpected(node).visible(index));
    } else {
      for(int i = 0; i < index; i++) bind(node, node.child(i), list);
    }
  }

  /**
   * Returns the variables of the innermost binding whose names must be distinct.
   * @return variables
   */
  public List<SyntaxNode> distinct() {
    final List<SyntaxNode> list = new ArrayList<>();
    for(final SyntaxNode node : path.reversed()) {
      if(DISTINCT.contains(node.kind)) {
        collect(node, list);
        break;
      }
    }
    return list;
  }

  /**
   * Collects the variables that are in scope at the end of an unfinished node.
   * @param node node
   * @param list variables
   */
  private static void addUnfinished(final SyntaxNode node, final List<SyntaxNode> list) {
    for(SyntaxNode nd = node; nd.size() != 0; nd = nd.last()) {
      // the parameters of a function are not visible after its body
      final SyntaxNode last = nd.last();
      if(last.kind == SyntaxKind.ENCLOSED && last.child(SyntaxKind.RBRACE) != null) return;
      final int ns = nd.size() - 1;
      for(int n = 0; n < ns; n++) bind(nd, nd.child(n), list);
    }
  }

  /**
   * Collects the variables of a child that are visible in the children that follow.
   * @param node node
   * @param child child
   * @param list variables
   */
  static void bind(final SyntaxNode node, final SyntaxNode child, final List<SyntaxNode> list) {
    // default values cannot refer to other parameters
    if(node.kind == SyntaxKind.PARAMETERS) return;
    if(BINDINGS.contains(child.kind)) {
      collect(child, list);
    } else if(child.kind == SyntaxKind.VARIABLE && OWNERS.contains(node.kind)) {
      list.add(child);
    }
  }

  // NAMES ========================================================================================

  /**
   * Returns the namespace URI of a name.
   * @param name name
   * @param function function name
   * @return URI, or the prefix followed by a colon if it is unknown
   */
  public String uri(final SyntaxNode name, final boolean function) {
    if(name.kind == SyntaxKind.URI_NAME) {
      return tree.decode(name.start + 2, tree.start(name) - 1, 0, false, true);
    }
    final byte[] prefix = prefix(tree.text(name));
    return prefix.length != 0 ? uri(prefix) : name.type ? defaultNS(Keyword.ELEMENT) :
      function ? defaultNS(Keyword.FUNCTION) : "";
  }

  /**
   * Returns the namespace URI of a prefix.
   * @param prefix prefix
   * @return URI, or the prefix followed by a colon if it is unknown
   */
  public String uri(final byte[] prefix) {
    // namespaces of the enclosing elements
    final byte[] xmlns = concat(XMLNS_COLON, prefix);
    for(final SyntaxNode node : path.reversed()) {
      if(node.kind != SyntaxKind.DIR_ELEMENT) continue;
      // the name is followed by the attributes and the contents
      for(int c = 1; c < node.size() && node.child(c).kind == SyntaxKind.DIR_ATTRIBUTE; c++) {
        final SyntaxNode child = node.child(c);
        if(eq(tree.text(child.child(0)), xmlns)) return child.size() == 1 ? "" :
          tree.decode(child.child(1).start, child.child(1).end, tree.input[child.end - 1], true,
            true);
      }
    }
    // namespaces of the prolog
    final String string = string(prefix);
    for(final Namespace ns : tree.namespaces()) {
      if(string.equals(ns.prefix()) && ns.uri() != null) return ns.uri();
    }
    // statically known namespaces
    final byte[] uri = NSGlobal.uri(prefix);
    return uri != null ? string(uri) : string + ':';
  }

  /**
   * Returns the default namespace for functions, or for elements and types.
   * @param keyword keyword of the declaration
   * @return URI (can be empty)
   */
  private String defaultNS(final Keyword keyword) {
    for(final Namespace ns : tree.namespaces()) {
      final SyntaxNode node = ns.node();
      if(node.kind == SyntaxKind.DEFAULT_NAMESPACE_DECL && node.has(keyword) && ns.uri() != null)
        return ns.uri();
    }
    return "";
  }

  // VARIABLES ====================================================================================

  /**
   * Collects the variables of a binding.
   * @param node node
   * @param list variables
   */
  private static void collect(final SyntaxNode node, final List<SyntaxNode> list) {
    for(final SyntaxNode child : node.children) {
      if(child.kind == SyntaxKind.VARIABLE) list.add(child);
      else if(BINDINGS.contains(child.kind)) collect(child, list);
    }
  }

  /**
   * Variables that are visible in unexpected input, which continues the preceding expression.
   *
   * @author BaseX Team, BSD License
   * @author Christian Gruen
   */
  static final class Unexpected {
    /** Node. */
    private final SyntaxNode node;
    /** Visible variables. */
    private final List<SyntaxNode> list = new ArrayList<>();
    /** Assigned variables after the last separator. */
    private final List<SyntaxNode> assigned = new ArrayList<>();
    /** Number of variables before the last separator. */
    private int size;
    /** Index of the current child. */
    private int pos;

    /**
     * Constructor.
     * @param node node
     */
    Unexpected(final SyntaxNode node) {
      this.node = node;
    }

    /**
     * Returns the variables that are bound by the preceding siblings of a child.
     * @param index index of the child (equal to or larger than the previous one)
     * @return variables
     */
    List<SyntaxNode> visible(final int index) {
      while(true) {
        final SyntaxNode child = node.child(pos);
        if(SEPARATORS.contains(child.kind)) {
          // only assigned variables are visible after a separator
          list.subList(size, list.size()).clear();
          list.addAll(assigned);
          assigned.clear();
          size = list.size();
        }
        if(pos == index) return list;

        final SyntaxNode next = node.child(++pos);
        // assignment without clause: '$x := 1'
        if(child.kind == SyntaxKind.VAR_REF && (next.kind == SyntaxKind.ERROR ? next.child(0) :
            next).kind == SyntaxKind.ASSIGN) {
          list.add(child);
          assigned.add(child);
        } else {
          addUnfinished(child, list);
        }
      }
    }
  }
}
