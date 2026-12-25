package org.basex.query.parse;

import static org.basex.util.Token.*;

import java.util.*;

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
      int c = node.size() - 1;
      while(c >= 0 && node.child(c).start > offset) c--;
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
    for(int p = 0; p < ps; p++) {
      final SyntaxNode node = path.get(p);
      final int index = indexes.get(p);
      if(node.kind == SyntaxKind.ERROR || node.child(index).kind == SyntaxKind.ERROR) {
        // unexpected input continues the preceding expression
        int start = index;
        while(start >= 0 && !SEPARATORS.contains(node.child(start).kind)) start--;
        for(int i = 0; i < index; i++) {
          final SyntaxNode child = node.child(i), next = node.child(i + 1);
          // assignment without clause: '$x := 1'
          if(child.kind == SyntaxKind.VAR_REF && (next.kind == SyntaxKind.ERROR ? next.child(0) :
              next).kind == SyntaxKind.ASSIGN) list.add(child);
          else if(i > start) addUnfinished(child, list);
        }
      } else if(node.kind != SyntaxKind.PARAMETERS) {
        // default values cannot refer to other parameters
        addVisible(node, index, list);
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
      addVisible(nd, nd.size() - 1, list);
    }
  }

  /**
   * Collects the variables of a node that are visible in one of its children.
   * @param node node
   * @param index index of the child
   * @param list variables
   */
  private static void addVisible(final SyntaxNode node, final int index,
      final List<SyntaxNode> list) {
    for(int i = 0; i < index; i++) {
      final SyntaxNode child = node.child(i);
      if(BINDINGS.contains(child.kind)) {
        collect(child, list);
      } else if(child.kind == SyntaxKind.VARIABLE && OWNERS.contains(node.kind)) {
        list.add(child);
      }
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
      return tree.decode(name.start + 2, tree.start(name) - 1, 0, false);
    }
    final byte[] prefix = prefix(tree.text(name));
    if(prefix.length == 0) return function ? funcNS() : "";
    // namespaces of the enclosing elements
    final byte[] xmlns = concat(XMLNS_COLON, prefix);
    for(final SyntaxNode node : path.reversed()) {
      if(node.kind != SyntaxKind.DIR_ELEMENT) continue;
      for(final SyntaxNode child : node.children) {
        if(child.kind == SyntaxKind.DIR_ATTRIBUTE &&
            eq(tree.text(child.child(0)), xmlns)) {
          return child.size() == 1 ? "" : tree.decode(child.child(1).start, child.child(1).end,
            tree.input[child.end - 1], true);
        }
      }
    }
    // namespaces of the prolog
    for(final SyntaxNode node : tree.root.children) {
      if(node.kind == SyntaxKind.NAMESPACE_DECL || node.kind == SyntaxKind.MODULE_IMPORT ||
          node.kind == SyntaxKind.MODULE_DECL) {
        final SyntaxNode child = node.name(), uri = node.child(SyntaxKind.STRING);
        if(child != null && uri != null && eq(tree.text(child), prefix))
          return tree.string(uri);
      }
    }
    // statically known namespaces
    final byte[] uri = NSGlobal.uri(prefix);
    return uri != null ? string(uri) : string(prefix) + ':';
  }

  /**
   * Returns the default function namespace.
   * @return URI (can be empty)
   */
  private String funcNS() {
    for(final SyntaxNode node : tree.root.children) {
      final SyntaxNode uri = node.kind == SyntaxKind.DEFAULT_NAMESPACE_DECL &&
        node.has(Keyword.FUNCTION) ? node.child(SyntaxKind.STRING) : null;
      if(uri != null) return tree.string(uri);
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
}
