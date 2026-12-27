package org.basex.query;

import static org.basex.util.Token.*;

import java.util.*;

import org.basex.data.*;
import org.basex.index.path.*;
import org.basex.query.parse.*;
import org.basex.query.value.node.*;
import org.basex.util.list.*;

/**
 * Suggests names for completing the path at the end of a query. The syntax tree of the query is
 * evaluated on the path summary of a database.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class QuerySuggest {
  /** Nodes with operands that are evaluated in the context of a predicate. */
  private static final Set<SyntaxKind> OPERANDS = EnumSet.of(SyntaxKind.PREDICATE,
    SyntaxKind.PARENTHESIZED, SyntaxKind.FUNCTION_CALL, SyntaxKind.SEQUENCE, SyntaxKind.OR,
    SyntaxKind.AND, SyntaxKind.COMPARISON, SyntaxKind.UNION, SyntaxKind.ADDITIVE,
    SyntaxKind.MULTIPLICATIVE, SyntaxKind.CONCAT, SyntaxKind.INTERSECT_EXCEPT,
    SyntaxKind.OTHERWISE, SyntaxKind.RANGE, SyntaxKind.UNARY, SyntaxKind.IF, SyntaxKind.IF_BRANCH,
    SyntaxKind.ARGUMENTS, SyntaxKind.KEYWORD_ARGUMENT);

  /** Data reference. */
  private final Data data;
  /** Input. */
  private final byte[] input;
  /** Syntax tree. */
  private final SyntaxTree tree;
  /** Suggestions. */
  private final StringList list = new StringList();
  /** End of the valid input. */
  private int valid;

  /**
   * Constructor.
   * @param query query string
   * @param data data reference
   */
  public QuerySuggest(final String query, final Data data) {
    this.data = data;
    input = SyntaxTree.input(query);
    // a prefix is only parsed as name if it is followed by a local name
    tree = QueryParser.parse(endsWith(input, ':') ? concat(input, "_") : input);
    valid = input.length;
  }

  /**
   * Returns the query suggestions.
   * @return sorted list of suggestions, followed by the input to which they can be appended
   */
  public StringList suggest() {
    visit(tree.root, data.paths().root());
    return list.sort().add(string(input, 0, valid));
  }

  /**
   * Finds the path at the end of a node.
   * @param node node
   * @param context context nodes
   */
  private void visit(final SyntaxNode node, final ArrayList<PathNode> context) {
    int last = node.size() - 1;
    // skip expressions that are missing because the previous one is incomplete
    while(last > 0 && node.child(last).kind == SyntaxKind.MISSING &&
        node.child(last - 1).size() != 0) last--;
    if(last < 0) return;

    final SyntaxNode child = node.child(last);
    switch(child.kind) {
      case PATH -> {
        final int end = child.size() - 1;
        final ArrayList<PathNode> nodes = path(child, context, end);
        if(end == 0) add(data.paths().root(), null, child.end, child.end);
        else complete(child.child(end), nodes);
      }
      case STEP, POSTFIX -> complete(child, context);
      case MISSING -> {
        // names of the root are only suggested in paths
        if(node.kind == SyntaxKind.PREDICATE || OPERANDS.contains(node.kind) &&
          !context.equals(data.paths().root())) complete(child, context);
      }
      case NAME, LOCAL_WILDCARD, KIND_TEST -> {
        if(OPERANDS.contains(node.kind)) complete(child, context);
      }
      default -> visit(child, context);
    }
  }

  /**
   * Evaluates the steps of a path.
   * @param path path
   * @param context context nodes
   * @param end index after the last child to be evaluated
   * @return resulting nodes
   */
  private ArrayList<PathNode> path(final SyntaxNode path, final ArrayList<PathNode> context,
      final int end) {
    ArrayList<PathNode> nodes = context;
    for(int p = 0; p < end; p++) {
      final SyntaxNode child = path.child(p);
      if(child.kind == SyntaxKind.SLASH || child.kind == SyntaxKind.SLASHES) {
        if(p == 0) nodes = data.paths().root();
        if(child.kind == SyntaxKind.SLASHES) nodes = descendantOrSelf(nodes);
      } else {
        nodes = step(child, nodes);
      }
    }
    return nodes;
  }

  /**
   * Completes the last step of a path.
   * @param step step
   * @param nodes context nodes
   */
  private void complete(final SyntaxNode step, final ArrayList<PathNode> nodes) {
    final SyntaxNode last = step.size() == 0 ? step : step.last();
    final SyntaxNode test = step.kind == SyntaxKind.STEP ? last : step;
    if(test.kind == SyntaxKind.KIND_TEST) {
      // name in an element or attribute test
      final Keyword kw = test.child(0).keyword, axis = step.child(0).keyword;
      final SyntaxNode name = test.last();
      final boolean named = name.kind == SyntaxKind.NAME;
      if((kw == Keyword.ELEMENT || kw == Keyword.ATTRIBUTE) &&
          (named || name.kind == SyntaxKind.LPAREN)) {
        add(nodes, axis != null ? axis : kw, named ? name.start : name.end, name.end);
      }
    } else if(last.kind == SyntaxKind.PREDICATE || step.kind == SyntaxKind.POSTFIX) {
      visit(step, step(step, nodes));
    } else if(last == step || step.kind == SyntaxKind.STEP) {
      if(last.kind == SyntaxKind.MISSING || last.kind == SyntaxKind.NAME ||
          last.kind == SyntaxKind.LOCAL_WILDCARD) {
        final boolean at = last != step && step.child(0).kind == SyntaxKind.AT;
        final Keyword axis = last == step ? null : at ? Keyword.AT : step.child(0).keyword;
        add(nodes, axis, at ? step.start : last.start, last.end);
      }
    } else {
      visit(step, nodes);
    }
  }

  /**
   * Adds suggestions for a name at the end of the input.
   * @param context context nodes
   * @param axis axis, {@link Keyword#AT} for an abbreviated attribute step (can be {@code null})
   * @param start start of the name, or of the at sign
   * @param end end of the name
   */
  private void add(final ArrayList<PathNode> context, final Keyword axis, final int start,
      final int end) {

    // only complete names at the end of the input
    final boolean at = axis == Keyword.AT;
    final byte[] name = substring(input, at ? start + 1 : start, end);
    if(name.length == 0 ? !ws(substring(input, end)) : end < input.length) return;

    final boolean local = startsWith(name, token("*:"));
    final byte[] prefix = local ? local(name) : name;
    boolean more = prefix.length == 0;
    for(final PathNode node : axis(context, axis)) {
      byte[] token = node.token(data);
      if(axis != null && !at && startsWith(token, '@')) token = substring(token, 1);
      final byte[] nm = at ? substring(token, 1) : local ? local(token) : token;
      if(token.length != 0 && startsWith(nm, prefix)) {
        list.addUnique(string(token));
        more |= nm.length > prefix.length;
      }
    }
    // no suggestions if the name is complete
    if(!more) list.reset();
    if(!list.isEmpty() && start != end) valid = start;
  }

  /**
   * Evaluates a step.
   * @param step step, or expression
   * @param nodes context nodes
   * @return resulting nodes
   */
  private ArrayList<PathNode> step(final SyntaxNode step, final ArrayList<PathNode> nodes) {
    return switch(step.kind) {
      case CONTEXT_VALUE -> nodes;
      case PATH -> path(step, nodes, step.size());
      case PARENTHESIZED -> step.size() == 3 ? step(step.child(1), nodes) :
        new ArrayList<>();
      case POSTFIX -> step.child(1).kind == SyntaxKind.PREDICATE ?
        step(step.child(0), nodes) : new ArrayList<>();
      case STEP -> {
        final SyntaxNode first = step.child(0);
        yield switch(first.kind) {
          case DOTDOT -> axis(nodes, Keyword.PARENT);
          case AT -> test(axis(nodes, Keyword.ATTRIBUTE), step.child(1));
          default -> step.child(1).kind == SyntaxKind.COLONS ?
            test(axis(nodes, first.keyword), step.child(2)) : step(first, nodes);
        };
      }
      case NAME, WILDCARD, LOCAL_WILDCARD, PREFIX_WILDCARD ->
        test(axis(nodes, Keyword.CHILD), step);
      case KIND_TEST -> test(axis(nodes, step.child(0).is(Keyword.ATTRIBUTE) ?
        Keyword.ATTRIBUTE : Keyword.CHILD), step);
      default -> new ArrayList<>();
    };
  }

  /**
   * Returns the nodes that match a node test.
   * @param nodes nodes
   * @param test node test
   * @return resulting nodes
   */
  private ArrayList<PathNode> test(final ArrayList<PathNode> nodes, final SyntaxNode test) {
    final ArrayList<PathNode> result = new ArrayList<>();
    for(final PathNode node : nodes) {
      if(matches(node, test)) result.add(node);
    }
    return result;
  }

  /**
   * Checks if a node matches a node test.
   * @param node node
   * @param test node test
   * @return result of check
   */
  private boolean matches(final PathNode node, final SyntaxNode test) {
    if(test.kind == SyntaxKind.KIND_TEST) {
      final Keyword kw = test.child(0).keyword;
      final int kind = XNode.dbKind(ExprBuilder.kind(kw));
      return (kw == Keyword.NODE || node.kind == kind) &&
        (kw != Keyword.ELEMENT && kw != Keyword.ATTRIBUTE ||
        test.child(2).kind == SyntaxKind.RPAREN || matches(node, test.child(2)));
    }
    final boolean attribute = node.kind == Data.ATTR;
    if(!attribute && node.kind != Data.ELEM) return false;
    final byte[] token = node.token(data), name = attribute ? substring(token, 1) : token;
    final byte[] text = tree.text(test);
    return switch(test.kind) {
      case WILDCARD -> true;
      case NAME -> eq(name, text);
      case LOCAL_WILDCARD -> eq(local(name), local(text));
      case PREFIX_WILDCARD -> eq(prefix(name), prefix(text));
      default -> false;
    };
  }

  /**
   * Returns the nodes on an axis.
   * @param context context nodes
   * @param axis axis (children and attributes if {@code null})
   * @return resulting nodes
   */
  private static ArrayList<PathNode> axis(final ArrayList<PathNode> context, final Keyword axis) {
    if(axis == null) return PathIndex.desc(context, false);
    final ArrayList<PathNode> nodes = switch(axis) {
      case CHILD, ELEMENT, ATTRIBUTE, AT -> PathIndex.desc(context, false);
      case DESCENDANT -> PathIndex.desc(context, true);
      case DESCENDANT_OR_SELF -> descendantOrSelf(context);
      case SELF -> new ArrayList<>(context);
      case PARENT -> PathIndex.parent(context);
      case ANCESTOR -> ancestors(context);
      case ANCESTOR_OR_SELF -> union(context, ancestors(context));
      case FOLLOWING_SIBLING, PRECEDING_SIBLING -> siblings(context);
      case FOLLOWING_SIBLING_OR_SELF, PRECEDING_SIBLING_OR_SELF -> union(context,
        siblings(context));
      case FOLLOWING, PRECEDING -> rootDescendants(context);
      case FOLLOWING_OR_SELF, PRECEDING_OR_SELF -> union(context, rootDescendants(context));
      default -> new ArrayList<>();
    };
    final boolean attribute = axis == Keyword.ATTRIBUTE || axis == Keyword.AT;
    nodes.removeIf(node -> axis != Keyword.SELF && attribute != (node.kind == Data.ATTR));
    return nodes;
  }

  /**
   * Returns the specified nodes and their descendants.
   * @param nodes nodes
   * @return resulting nodes
   */
  private static ArrayList<PathNode> descendantOrSelf(final ArrayList<PathNode> nodes) {
    return union(nodes, PathIndex.desc(nodes, true));
  }

  /**
   * Returns the ancestors of the specified nodes.
   * @param nodes nodes
   * @return resulting nodes
   */
  private static ArrayList<PathNode> ancestors(final ArrayList<PathNode> nodes) {
    final LinkedHashSet<PathNode> set = new LinkedHashSet<>();
    for(final PathNode node : nodes) {
      // the ancestors of a known node are known as well
      for(PathNode nd = node.parent; nd != null && set.add(nd); nd = nd.parent);
    }
    return new ArrayList<>(set);
  }

  /**
   * Returns the possible siblings of the specified nodes, as the summary has no document order.
   * @param nodes nodes
   * @return resulting nodes
   */
  private static ArrayList<PathNode> siblings(final ArrayList<PathNode> nodes) {
    final ArrayList<PathNode> list = new ArrayList<>(nodes);
    list.removeIf(node -> node.kind == Data.ATTR);
    return PathIndex.desc(PathIndex.parent(list), false);
  }

  /**
   * Returns all descendants of the root, as the summary has no document order.
   * @param nodes nodes
   * @return resulting nodes
   */
  private static ArrayList<PathNode> rootDescendants(final ArrayList<PathNode> nodes) {
    final ArrayList<PathNode> roots = ancestors(nodes);
    roots.removeIf(node -> node.parent != null);
    return PathIndex.desc(roots, true);
  }

  /**
   * Returns the distinct nodes of two lists.
   * @param nodes1 first nodes
   * @param nodes2 second nodes
   * @return resulting nodes
   */
  private static ArrayList<PathNode> union(final ArrayList<PathNode> nodes1,
      final ArrayList<PathNode> nodes2) {
    final LinkedHashSet<PathNode> set = new LinkedHashSet<>(nodes1);
    set.addAll(nodes2);
    return new ArrayList<>(set);
  }
}
