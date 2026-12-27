package org.basex.query.edit;

import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import java.util.*;

import org.basex.query.parse.*;
import org.basex.query.parse.SyntaxTree.*;
import org.basex.query.util.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * This class finds variables, functions, imports and namespaces that are not used.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class XQueryUnused {
  /** Local names of functions that find other functions at runtime. */
  private static final Set<String> DYNAMIC = Set.of("function-lookup", "functions", "context");

  /** Local names of types and functions that create or return names with static namespaces. */
  private static final Set<String> QNAMES = Set.of("QName", "parse-QName", "resolve-QName",
    "map-to-element", "static-context");

  /** Syntax tree. */
  private final SyntaxTree tree;
  /** Functions may be found at runtime. */
  private final boolean dynamic;
  /** Prefixes and braced URIs of all names. */
  private final HashSet<String> namespaces = new HashSet<>();
  /** Names may be computed at runtime. */
  private boolean computed;
  /** String literals (with quotes) and characters of templates and constructors. */
  private final ArrayList<byte[]> strings = new ArrayList<>();

  /**
   * Constructor.
   * @param tree syntax tree without errors
   */
  XQueryUnused(final SyntaxTree tree) {
    this.tree = tree;
    dynamic = Checks.any(tree.names().list, name -> name.call() && DYNAMIC.contains(name.local));
  }

  /**
   * Returns the unused variables, functions, records, types, imports and namespaces.
   * @return start and end positions in ascending order
   */
  ArrayList<int[]> get() {
    final ArrayList<int[]> ranges = new ArrayList<>();
    for(final SyntaxName name : names()) ranges.add(XQueryCode.range(name, name.node.start));
    for(final SyntaxNode node : imports()) ranges.add(new int[] { node.start, node.end });
    for(final SyntaxNode node : namespaces()) ranges.add(new int[] { node.start, node.end });
    ranges.sort(Comparator.comparingInt(range -> range[0]));
    return ranges;
  }

  /**
   * Returns the unused variables, functions, records and types.
   * @return names of the declarations
   */
  ArrayList<SyntaxName> names() {
    final List<SyntaxName> names = tree.names().list;
    final HashSet<SyntaxName> used = new HashSet<>();
    for(final SyntaxName name : names) {
      if(name.decl() != null && !name.declares()) used.add(name.decl());
    }
    final ArrayList<SyntaxName> list = new ArrayList<>();
    for(final SyntaxName name : names) {
      // an underscore indicates that a variable is ignored; calls of extended records are unknown
      if(name.declares() && !used.contains(name) && tree.input[name.start] != '_' &&
        (name.variable() ? removable(name) : !dynamic && internal(name) &&
        name.parent.child(SyntaxKind.RECORD_EXTENDS) == null)) list.add(name);
    }
    return list;
  }

  /**
   * Returns the unused module imports.
   * @return imports
   */
  ArrayList<SyntaxNode> imports() {
    // imports without prefix are ignored
    return unused(ns -> !dynamic && ns.imported() && ns.prefix() != null, ns ->
      computed || used(ns.uri()));
  }

  /**
   * Returns the namespace declarations that are not used or that bind a predeclared prefix.
   * @return declarations
   */
  ArrayList<SyntaxNode> namespaces() {
    return unused(ns -> ns.node().kind == SyntaxKind.NAMESPACE_DECL, ns ->
      !eq(token(ns.uri()), NSGlobal.uri(token(ns.prefix()))) &&
      (dynamic || computed || usedPrefix(ns.prefix())));
  }

  /**
   * Returns unused declarations of namespaces.
   * @param candidate checks if a declaration is considered
   * @param used checks if a declaration is used
   * @return declarations
   */
  private ArrayList<SyntaxNode> unused(final Checks<Namespace> candidate,
      final Checks<Namespace> used) {
    final ArrayList<SyntaxNode> list = new ArrayList<>();
    for(final Namespace ns : tree.namespaces()) {
      if(!candidate.ok(ns)) continue;
      if(strings.isEmpty()) references(tree.root);
      if(!used.ok(ns)) list.add(ns.node());
    }
    return list;
  }

  /**
   * Collects the namespaces and strings of all references.
   * @param node node
   */
  private void references(final SyntaxNode node) {
    for(final SyntaxNode child : node.children) {
      // imported types may be derived from xs:QName
      final SyntaxName type = node.kind == SyntaxKind.CAST_TARGET ||
        node.kind == SyntaxKind.TYPE_DECL ? tree.names().get(child) : null;
      computed |= type != null && type.decl() == null && !type.uri.equals(string(XS_URI)) ||
        child.kind.eqName() && QNAMES.contains(tree.local(child)) && switch(node.kind) {
        case CAST_TARGET, CHOICE_TYPE, TYPE_DECL, FUNCTION_REF, ARROW, MAPPING -> true;
        case FUNCTION_CALL -> node.child(SyntaxKind.STRING) == null || !literal(node);
        default -> false;
      };
      switch(child.kind) {
        case NAME, PREFIX_WILDCARD -> {
          final byte[] prefix = prefix(tree.text(child));
          if(prefix.length != 0) namespaces.add(string(prefix));
        }
        case URI_NAME -> namespaces.add(
          QNm.eqName(new SyntaxScope(tree, child.start).uri(child, false), ""));
        case URI_WILDCARD -> {
          final String name = string(tree.text(child));
          namespaces.add(name.substring(0, name.lastIndexOf('}') + 1));
        }
        case STRING, CHARS -> strings.add(tree.text(child));
        case COMP_ELEMENT, COMP_ATTRIBUTE -> computed |= child.name() == null &&
          !literal(child.child(SyntaxKind.ENCLOSED));
        case RENAME -> computed |= child.last().kind != SyntaxKind.STRING;
        default -> { }
      }
      references(child);
    }
  }

  /**
   * Checks if the operands of a node are string literals, which are considered separately.
   * @param node function call or enclosed expression
   * @return result of check
   */
  private static boolean literal(final SyntaxNode node) {
    return Checks.all(node.children, child -> child == node.function() || Enums.oneOf(child.kind,
      SyntaxKind.LPAREN, SyntaxKind.RPAREN, SyntaxKind.LBRACE, SyntaxKind.RBRACE,
      SyntaxKind.COMMA, SyntaxKind.STRING));
  }

  /**
   * Checks if the namespace of an imported module is used.
   * @param uri namespace URI
   * @return result of check
   */
  private boolean used(final String uri) {
    if(namespaces.contains(QNm.eqName(uri, ""))) return true;
    // the namespace may be bound by an attribute of an element constructor
    final byte[] value = token(uri);
    if(Checks.any(strings, string -> eq(string, value))) return true;
    // the namespace may be bound to several prefixes
    for(final Namespace ns : tree.namespaces()) {
      if(!uri.equals(ns.uri())) continue;
      if(ns.node().kind == SyntaxKind.DEFAULT_NAMESPACE_DECL) return true;
      if(ns.prefix() != null && usedPrefix(ns.prefix())) return true;
    }
    return false;
  }

  /**
   * Checks if a namespace prefix is used.
   * @param prefix prefix
   * @return result of check
   */
  private boolean usedPrefix(final String prefix) {
    if(namespaces.contains(prefix)) return true;
    // strings may contain names, e.g. in annotations
    final byte[] name = token(prefix + ':');
    for(final byte[] string : strings) {
      for(int p = -1; (p = indexOf(string, name, p + 1)) != -1;) {
        if(p == 0 || !XMLToken.isNCChar(string[p - 1])) return true;
      }
    }
    return false;
  }

  /**
   * Checks if a declaration can only be referenced in this text.
   * @param name name of a function, type or variable declaration
   * @return result of check
   */
  private boolean internal(final SyntaxName name) {
    final SyntaxNode decl = name.variable() ? name.binding : name.parent;
    if(decl.child(SyntaxKind.EXTERNAL) != null) return false;
    // functions with other annotations may be called by the processor
    final List<SyntaxName> anns = tree.names().annotations(name);
    return anns.isEmpty() ? tree.root.child(SyntaxKind.MODULE_DECL) == null :
      Checks.all(anns, SyntaxName::hides);
  }

  /**
   * Checks if an unused variable can be removed.
   * @param name name of the variable
   * @return result of check
   */
  private boolean removable(final SyntaxName name) {
    final SyntaxNode binding = name.binding;
    return switch(binding.kind) {
      case VAR_DECL -> internal(name);
      case LET_BINDING -> name.owner.kind != SyntaxKind.COPY_MODIFY;
      // other variables are bound by their position
      case LET_STRUCT -> binding.child(SyntaxKind.LBRACE) != null;
      case FOR_BINDING, WINDOW_CLAUSE -> name.parent != binding.child(SyntaxKind.VARIABLE);
      case WINDOW_START, WINDOW_END, COUNT_CLAUSE, TYPESWITCH_CASE, TYPESWITCH_DEFAULT -> true;
      default -> false;
    };
  }
}
