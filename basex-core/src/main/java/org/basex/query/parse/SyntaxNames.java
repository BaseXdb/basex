package org.basex.query.parse;

import static org.basex.query.QueryText.*;

import java.util.*;

import org.basex.query.func.*;
import org.basex.query.parse.SyntaxName.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * Names of the functions, types, variables and annotations of a complete syntax tree. All
 * references are resolved in a single pass.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxNames {
  /** Names in document order. */
  public final List<SyntaxName> list = new ArrayList<>();
  /** Syntax tree. */
  private final SyntaxTree tree;
  /** Names by their tokens. */
  private final Map<SyntaxNode, SyntaxName> nodes = new HashMap<>();
  /** Declarations of the prolog by their expanded names. */
  private final Map<String, List<SyntaxName>> decls = new HashMap<>();
  /** Current position in the tree. */
  private final SyntaxScope scope;
  /** Local variables that are visible at the current position (innermost ones last). */
  private final List<SyntaxNode> variables = new ArrayList<>();

  /**
   * Constructor.
   * @param tree complete syntax tree
   */
  SyntaxNames(final SyntaxTree tree) {
    this.tree = tree;
    scope = new SyntaxScope(tree);
    collect(tree.root);
    // declarations of the prolog can follow their references
    for(final SyntaxName name : list) {
      if(name.decl == null && name.kind != Kind.ANNOTATION) name.decl = find(name, name.uri);
    }
  }

  /**
   * Collects the names of a node.
   * @param node node
   */
  private void collect(final SyntaxNode node) {
    scope.path.add(node);
    final int size = variables.size(), cs = node.size();
    SyntaxScope.Unexpected unexpected = null;
    for(int c = 0; c < cs; c++) {
      final SyntaxNode child = node.child(c);
      if(child.size() == 0 && !child.kind.eqName()) continue;

      // unexpected input has its own visibility rules
      final boolean error = child.size() != 0 && (node.kind == SyntaxKind.ERROR ||
        child.kind == SyntaxKind.ERROR);
      final List<SyntaxNode> old = error ? truncate(size) : null;
      if(error) {
        if(unexpected == null) unexpected = new SyntaxScope.Unexpected(node);
        variables.addAll(unexpected.visible(c));
      }
      if(child.size() != 0) collect(child);
      else if(child.keyword == null) add(child, node);
      if(error) {
        truncate(size);
        variables.addAll(old);
      }
      SyntaxScope.bind(node, child, variables);
    }
    if(variables.size() > size) truncate(size);
    scope.path.removeLast();
  }

  /**
   * Removes the variables of the current node.
   * @param size number of variables to be preserved
   * @return removed variables
   */
  private List<SyntaxNode> truncate(final int size) {
    final List<SyntaxNode> visible = variables.subList(size, variables.size());
    final List<SyntaxNode> old = new ArrayList<>(visible);
    visible.clear();
    return old;
  }

  /**
   * Adds a name, and resolves the reference to a local variable.
   * @param node token
   * @param parent parent node
   */
  private void add(final SyntaxNode node, final SyntaxNode parent) {
    final boolean name = node == parent.name(), call = node == parent.function();
    final boolean variable = name && parent.kind == SyntaxKind.VARIABLE;
    final Kind kind = variable || name && parent.kind == SyntaxKind.VAR_REF ? Kind.VARIABLE :
      parent.kind == SyntaxKind.ANNOTATION ? Kind.ANNOTATION : Kind.FUNCTION;
    final boolean decl = name && switch(parent.kind) {
      case FUNCTION_DECL, RECORD_DECL, TYPE_DECL -> true;
      default -> false;
    };
    if(kind == Kind.FUNCTION && !decl && !call && !node.type) return;

    final SyntaxName sn = new SyntaxName(tree, node, kind, scope.uri(node, call || decl),
      list.size(), scope.path, variable || decl);
    list.add(sn);
    nodes.put(node, sn);
    if(kind == Kind.VARIABLE && !variable) sn.decl = local(sn, variables);
    if(decl || variable && sn.global())
      decls.computeIfAbsent(sn.toString(), k -> new ArrayList<>(1)).add(sn);
  }

  /**
   * Returns the closest preceding binding of a local variable.
   * @param ref variable reference
   * @param vars visible variables (innermost ones last)
   * @return binding (can be {@code null})
   */
  public SyntaxName local(final SyntaxName ref, final List<SyntaxNode> vars) {
    for(int v = vars.size() - 1; v >= 0; v--) {
      final SyntaxName name = nodes.get(vars.get(v).name());
      if(name != null && name.local.equals(ref.local) && name.uri.equals(ref.uri)) return name;
    }
    return null;
  }

  // REQUESTS =====================================================================================

  /**
   * Returns the name for a token.
   * @param node token (can be {@code null})
   * @return name (can be {@code null})
   */
  public SyntaxName get(final SyntaxNode node) {
    return nodes.get(node);
  }

  /**
   * Returns the name at an offset.
   * @param offset offset
   * @return name (can be {@code null})
   */
  public SyntaxName at(final int offset) {
    final SyntaxNode node = new SyntaxScope(tree, offset).node();
    return offset >= node.start && offset < node.end ? nodes.get(node) : null;
  }

  /**
   * Returns the annotations of a declaration.
   * @param decl declaration
   * @return annotations
   */
  public List<SyntaxName> annotations(final SyntaxName decl) {
    final SyntaxNode node = decl.variable() ? decl.binding : decl.parent;
    return Arrays.stream(node.children).filter(child -> child.kind == SyntaxKind.ANNOTATION).
      map(child -> get(child.name())).filter(Objects::nonNull).toList();
  }

  /**
   * Returns the declarations of functions, records and types, or variables of the prolog.
   * @param variable variables
   * @param local local name
   * @param uri namespace URI
   * @return declarations
   */
  public List<SyntaxName> decls(final boolean variable, final String local, final String uri) {
    return decls.getOrDefault(SyntaxName.string(variable, local, uri), List.of());
  }

  /**
   * Returns the declaration of a function, type or variable in the prolog.
   * @param name reference
   * @param uri namespace URI
   * @return declaration (can be {@code null})
   */
  public SyntaxName find(final SyntaxName name, final String uri) {
    final List<SyntaxName> names = decls(name.variable(), name.local, uri);
    if(!name.call()) {
      for(final SyntaxName decl : names) {
        if(name.variable() || decl.parent.kind != SyntaxKind.FUNCTION_DECL) return decl;
      }
      return null;
    }
    // functions with a matching number of parameters are preferred, unfinished ones are avoided
    SyntaxName found = null, unfinished = null;
    for(final SyntaxName decl : names) {
      final SyntaxNode node = decl.parent, body = node.child(SyntaxKind.ENCLOSED);
      if(node.kind != SyntaxKind.FUNCTION_DECL || body != null && body.size() != 0 ||
          node.child(SyntaxKind.EXTERNAL) != null) {
        if(decl.signature.max() != Integer.MAX_VALUE && decl.signature.accepts(name.arity))
          return decl;
        if(found == null) found = decl;
      } else if(unfinished == null) {
        unfinished = decl;
      }
    }
    // the function may be a built-in one, or declared by an imported module
    return found == null && unfinished == null || builtIn(name.local, uri) ||
      tree.namespaces().stream().anyMatch(ns -> ns.imported() && ns.uri().equals(uri)) ? null :
      found != null ? found : unfinished;
  }

  /**
   * Checks if a function is a built-in one.
   * @param local local name
   * @param uri namespace URI (empty: default function namespace)
   * @return result of check
   */
  public static boolean builtIn(final String local, final String uri) {
    return Functions.builtIn(new QNm(Token.token(local), uri.isEmpty() ? FN_URI :
      Token.token(uri))) != null;
  }
}
