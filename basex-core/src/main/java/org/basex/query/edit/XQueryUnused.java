package org.basex.query.edit;

import static org.basex.util.Token.*;

import java.util.*;

import org.basex.query.parse.*;
import org.basex.query.parse.SyntaxTree.*;
import org.basex.util.*;

/**
 * This class finds variables, functions and imports of an XQuery text that are not used.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class XQueryUnused {
  /** Local names of functions that find other functions at runtime. */
  private static final Set<String> DYNAMIC = Set.of("function-lookup", "functions", "context");

  /** Syntax tree. */
  private final SyntaxTree tree;
  /** Referenced declarations and bindings. */
  private final HashSet<SyntaxName> used = new HashSet<>();
  /** Prefixes and braced URIs of all names. */
  private final HashSet<String> namespaces = new HashSet<>();
  /** String literals (with quotes) and characters of templates and constructors. */
  private final ArrayList<byte[]> strings = new ArrayList<>();

  /**
   * Constructor.
   * @param tree syntax tree without errors
   */
  XQueryUnused(final SyntaxTree tree) {
    this.tree = tree;
  }

  /**
   * Returns the unused code.
   * @return start and end positions in ascending order
   */
  ArrayList<int[]> get() {
    final ArrayList<int[]> ranges = new ArrayList<>();
    final List<SyntaxName> names = tree.names().list;
    boolean dynamic = false;
    for(final SyntaxName name : names) {
      if(name.decl() != null && !name.declares()) used.add(name.decl());
      dynamic |= name.call() && DYNAMIC.contains(name.local);
    }
    for(final SyntaxName name : names) {
      // an underscore indicates that a variable is ignored
      if(name.declares() && !used.contains(name) && tree.input[name.start] != '_' &&
        (name.variable() ? removable(name) : !dynamic && name.parent.kind ==
        SyntaxKind.FUNCTION_DECL && internal(name.parent))) ranges.add(new int[] {
          (name.variable() ? name.parent : name.node).start, name.node.end });
    }
    // imports without prefix are ignored
    final List<Namespace> imports = dynamic ? List.of() : tree.namespaces().stream().filter(ns ->
      ns.imported() && ns.prefix() != null).toList();
    if(!imports.isEmpty()) references(tree.root);
    for(final Namespace ns : imports) {
      if(!used(ns.uri())) ranges.add(new int[] { ns.node().start, ns.node().end });
    }
    ranges.sort(Comparator.comparingInt(range -> range[0]));
    return ranges;
  }

  /**
   * Collects the namespaces and strings of all references.
   * @param node node
   */
  private void references(final SyntaxNode node) {
    for(final SyntaxNode child : node.children) {
      switch(child.kind) {
        case NAME, PREFIX_WILDCARD -> {
          final byte[] prefix = prefix(tree.text(child));
          if(prefix.length != 0) namespaces.add(string(prefix));
        }
        case URI_NAME, URI_WILDCARD -> {
          final String name = string(tree.text(child));
          namespaces.add(name.substring(0, name.lastIndexOf('}') + 1));
        }
        case STRING, CHARS -> strings.add(tree.text(child));
        default -> { }
      }
      references(child);
    }
  }

  /**
   * Checks if the namespace of an imported module is used.
   * @param uri namespace URI
   * @return result of check
   */
  private boolean used(final String uri) {
    if(namespaces.contains("Q{" + uri + '}')) return true;
    // the namespace may be bound by an attribute of an element constructor
    final byte[] value = token(uri);
    if(Checks.any(strings, string -> eq(string, value))) return true;
    // the namespace may be bound to several prefixes
    for(final Namespace ns : tree.namespaces()) {
      if(!uri.equals(ns.uri())) continue;
      if(ns.node().kind == SyntaxKind.DEFAULT_NAMESPACE_DECL) return true;
      if(ns.prefix() == null) continue;
      if(namespaces.contains(ns.prefix())) return true;
      // strings may contain names, e.g. in annotations
      final byte[] name = token(ns.prefix() + ':');
      if(Checks.any(strings, string -> contains(string, name))) return true;
    }
    return false;
  }

  /**
   * Checks if a declaration can only be referenced in this text.
   * @param decl function or variable declaration
   * @return result of check
   */
  private boolean internal(final SyntaxNode decl) {
    boolean internal = tree.root.child(SyntaxKind.MODULE_DECL) == null;
    for(final SyntaxNode node : decl.children) {
      if(node.kind == SyntaxKind.EXTERNAL) return false;
      if(node.kind != SyntaxKind.ANNOTATION) continue;
      // functions with other annotations may be called by the processor
      if(!tree.names().get(node.name()).hides()) return false;
      internal = true;
    }
    return internal;
  }

  /**
   * Checks if an unused variable can be removed.
   * @param name name of the variable
   * @return result of check
   */
  private boolean removable(final SyntaxName name) {
    final SyntaxNode binding = name.binding;
    return switch(binding.kind) {
      case VAR_DECL -> internal(binding);
      case LET_BINDING -> name.owner.kind != SyntaxKind.COPY_MODIFY;
      // other variables are bound by their position
      case LET_STRUCT -> binding.child(SyntaxKind.LBRACE) != null;
      case FOR_BINDING, WINDOW_CLAUSE -> name.parent != binding.child(SyntaxKind.VARIABLE);
      case WINDOW_START, WINDOW_END, COUNT_CLAUSE, TYPESWITCH_CASE, TYPESWITCH_DEFAULT -> true;
      default -> false;
    };
  }
}
