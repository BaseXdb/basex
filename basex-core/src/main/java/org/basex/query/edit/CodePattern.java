package org.basex.query.edit;

import static org.basex.util.Token.*;
import static org.basex.query.parse.SyntaxKind.*;

import java.io.*;
import java.util.*;
import java.util.function.*;

import org.basex.io.*;
import org.basex.query.parse.*;
import org.basex.util.*;

/**
 * Pattern for finding and replacing XQuery expressions: the variables of the pattern are
 * placeholders for arbitrary expressions.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CodePattern {
  /** Expressions that can be used as operands without parentheses. */
  private static final Set<SyntaxKind> PRIMARY = EnumSet.of(INTEGER, HEX_INTEGER, BINARY_INTEGER,
      DECIMAL, DOUBLE, STRING, VAR_REF, CONTEXT_VALUE, FUNCTION_CALL, FUNCTION_REF, PARENTHESIZED,
      MAP, ARRAY, CURLY_ARRAY, STRING_TEMPLATE, STRING_CONSTRUCTOR, POSTFIX, LOOKUP,
      INLINE_FUNCTION);
  /** Operators, ordered by their precedence. */
  private static final Set<SyntaxKind> OPERATORS = EnumSet.range(OR, UNARY);
  /** Operators with operands that are not allowed to be paths. */
  private static final Set<SyntaxKind> PATHS = EnumSet.of(PIPELINE, ARROWS, ARROW, MAPPING,
      SIMPLE_MAP, PATH, STEP, POSTFIX, LOOKUP, METHOD_CALL, VALIDATE);
  /** Names and tests: simple steps if they are expressions. */
  private static final Set<SyntaxKind> TESTS = EnumSet.of(NAME, URI_NAME, WILDCARD, LOCAL_WILDCARD,
      PREFIX_WILDCARD, URI_WILDCARD, KIND_TEST);
  /** Expressions that can contain sequences. */
  private static final Set<SyntaxKind> SEQUENCES = EnumSet.of(PARENTHESIZED, ENCLOSED, PREDICATE,
      MAIN_MODULE);
  /** Nodes that are no expressions. */
  private static final Set<SyntaxKind> OTHERS = EnumSet.of(KEYWORD_ARGUMENT, PLACEHOLDER, VARIABLE,
      CHARS, MISSING, ERROR);

  /** Syntax tree of the pattern. */
  private final SyntaxTree tree;
  /** Expression. */
  private final SyntaxNode expr;

  /**
   * Constructor.
   * @param tree syntax tree
   * @param expr expression
   */
  private CodePattern(final SyntaxTree tree, final SyntaxNode expr) {
    this.tree = tree;
    this.expr = expr;
  }

  /**
   * Returns a pattern.
   * @param code expression
   * @return pattern, or {@code null} if the code is no valid expression
   */
  public static CodePattern get(final String code) {
    final SyntaxTree tree = QueryParser.parse(SyntaxTree.input(code.strip()));
    SyntaxNode expr = null;
    for(final SyntaxNode node : tree.root.children) {
      if(node.end == node.start) continue;
      if(expr != null) return null;
      expr = node;
    }
    return expr == null || !tree.errors.isEmpty() ||
      tree.root.kind != MAIN_MODULE ? null : new CodePattern(tree, expr);
  }

  /**
   * Checks if the pattern can be searched: a single placeholder would match any expression.
   * @return result of check
   */
  public boolean searchable() {
    return expr.kind != VAR_REF;
  }

  /**
   * Checks if all placeholders of a replacement are also used by this pattern.
   * @param replacement replacement
   * @return result of check
   */
  public boolean accepts(final CodePattern replacement) {
    final HashSet<String> names = new HashSet<>(), others = new HashSet<>();
    names(expr, names);
    replacement.names(replacement.expr, others);
    return names.containsAll(others);
  }

  /**
   * Collects the names of all variables.
   * @param node node
   * @param names names
   */
  private void names(final SyntaxNode node, final HashSet<String> names) {
    if(placeholder(node)) names.add(tree.name(node.name()));
    for(final SyntaxNode child : node.children) names(child, names);
  }

  /**
   * Finds all matching expressions, including nested ones.
   * @param text text
   * @return start and end positions in ascending order
   */
  public ArrayList<int[]> find(final byte[] text) {
    final ArrayList<int[]> ranges = new ArrayList<>();
    final SyntaxTree code = QueryParser.parse(text);
    find(code, code.root, ranges);
    return ranges;
  }

  /**
   * Finds matching expressions.
   * @param code syntax tree of the code
   * @param node node
   * @param ranges start and end positions
   */
  private void find(final SyntaxTree code, final SyntaxNode node, final ArrayList<int[]> ranges) {
    if(match(code, node) != null) ranges.add(new int[] { node.start, node.end });
    for(final SyntaxNode child : node.children) find(code, child, ranges);
  }

  /**
   * Replaces all matching expressions in a file.
   * @param file file
   * @param replacement replacement
   * @return change (can be {@code null} if the file cannot be read, parsed or changed)
   */
  public FileChange replace(final IOFile file, final CodePattern replacement) {
    try {
      final FileText text = new FileText(file);
      final ArrayList<Edit> edits = replace(text.input, replacement);
      if(edits != null && (edits.isEmpty() || text.writable)) return text.apply(edits);
    } catch(final IOException ex) {
      // file may not be accessible
      Util.debug(ex);
    }
    return null;
  }

  /**
   * Returns the edits for replacing all matching expressions.
   * @param text text
   * @param replacement replacement
   * @return edits in ascending order, or {@code null} if the text cannot be changed
   */
  ArrayList<Edit> replace(final byte[] text, final CodePattern replacement) {
    final SyntaxTree code = QueryParser.parse(text);
    if(!code.errors.isEmpty()) return find(text).isEmpty() ? new ArrayList<>() : null;
    final ArrayList<Edit> edits = new ArrayList<>();
    replace(code, code.root, replacement, edits);
    return edits.isEmpty() || valid(code, edits) ? edits : null;
  }

  /**
   * Checks if each new string is parsed as a single expression, and if all variables are declared.
   * @param code syntax tree of the code
   * @param edits edits in ascending order
   * @return result of check
   */
  private static boolean valid(final SyntaxTree code, final ArrayList<Edit> edits) {
    final SyntaxTree changed = QueryParser.parse(Edit.apply(code.input, edits));
    if(!changed.errors.isEmpty() || !undeclared(code).containsAll(undeclared(changed)))
      return false;
    int diff = 0;
    for(final Edit edit : edits) {
      int start = edit.start() + diff, end = start + edit.text().length;
      diff += edit.text().length - (edit.end() - edit.start());
      while(ws(changed.input[start])) start++;
      while(ws(changed.input[end - 1])) end--;
      SyntaxNode node = changed.root;
      while(node != null && (node.start != start || node.end != end)) {
        final int n = node.index(start);
        node = n < node.size() ? node.child(n) : null;
      }
      // a branch without else must not be continued by the else of another branch
      if(node == null || node.kind == IF_BRANCH || OTHERS.contains(node.kind))
        return false;
    }
    return true;
  }

  /**
   * Returns the names of variables without declaration.
   * @param tree syntax tree
   * @return names
   */
  private static HashSet<String> undeclared(final SyntaxTree tree) {
    final HashSet<String> names = new HashSet<>();
    for(final SyntaxName name : tree.names().list) {
      if(name.variable() && !name.declares() && name.decl() == null) names.add(name.toString());
    }
    return names;
  }

  /**
   * Collects the edits for the outermost matching expressions in a node.
   * @param code syntax tree of the code
   * @param parent node
   * @param replacement replacement
   * @param edits edits
   */
  private void replace(final SyntaxTree code, final SyntaxNode parent,
      final CodePattern replacement, final ArrayList<Edit> edits) {
    for(final SyntaxNode node : parent.children) {
      final Operand result = replace(code, node, replacement);
      if(result == null) {
        replace(code, node, replacement, edits);
        continue;
      }
      // adjacent predicates, lookups and calls would be merged to a single expression
      final boolean parens = parentheses(result, parent.kind) ||
        result.kind == POSTFIX && (parent.kind == POSTFIX ||
        parent.kind == STEP);
      edits.add(edit(code.input, node, parens ? '(' + result.code + ')' : result.code));
    }
  }

  /**
   * Returns the new code for an expression.
   * @param code syntax tree of the code
   * @param node expression
   * @param replacement replacement
   * @return new code, or {@code null} if the expression is not to be replaced
   */
  private Operand replace(final SyntaxTree code, final SyntaxNode node,
      final CodePattern replacement) {
    final HashMap<String, SyntaxNode> nodes = match(code, node);
    return nodes == null || comments(code, node, nodes) ? null :
      replacement.code(name -> operand(code, nodes.get(name), replacement));
  }

  /**
   * Returns the code for a placeholder, in which nested expressions have been replaced.
   * @param code syntax tree of the code
   * @param node expression of the placeholder
   * @param replacement replacement
   * @return code
   */
  private Operand operand(final SyntaxTree code, final SyntaxNode node,
      final CodePattern replacement) {
    if(node.kind == VARIABLE)
      return new Operand('$' + Token.string(code.text(node.name())), node.kind);
    final Operand result = replace(code, node, replacement);
    if(result != null) return result;

    final ArrayList<Edit> edits = new ArrayList<>();
    replace(code, node, replacement, edits);
    return new Operand(apply(code, node, edits), node.kind);
  }

  /**
   * Returns the edit for a node: the new code is separated from adjacent code.
   * @param input input
   * @param node node to be replaced
   * @param code new code
   * @return edit
   */
  private static Edit edit(final byte[] input, final SyntaxNode node, final String code) {
    final byte[] string = token(code);
    final TokenBuilder tb = new TokenBuilder();
    final int start = node.start, end = node.end;
    if(start > 0 && separate(input[start - 1], string[0])) tb.add(' ');
    tb.add(string);
    if(end < input.length && separate(string[string.length - 1], input[end])) tb.add(' ');
    return new Edit(start, end, tb.finish());
  }

  /**
   * Applies edits to the text of a node.
   * @param tree syntax tree
   * @param node node
   * @param edits edits in ascending order
   * @return resulting code
   */
  private static String apply(final SyntaxTree tree, final SyntaxNode node,
      final ArrayList<Edit> edits) {
    edits.replaceAll(edit -> new Edit(edit.start() - node.start, edit.end() - node.start,
      edit.text()));
    return Token.string(Edit.apply(tree.text(node), edits));
  }

  /**
   * Checks if two adjacent characters must be separated by a space.
   * @param before first character
   * @param after second character
   * @return result of check
   */
  private static boolean separate(final int before, final int after) {
    // adjacent names must not be merged, doubled braces are escaped
    return name(before) && name(after) || before == '{' && after == '{';
  }

  /**
   * Checks if a character can be part of a name or number.
   * @param ch character or byte
   * @return result of check
   */
  private static boolean name(final int ch) {
    return ch < 0 || ch >= 0x80 || XMLToken.isChar(ch);
  }

  /**
   * Checks if an expression must be parenthesized.
   * @param operand code of the expression
   * @param parent kind of the parent expression
   * @return result of check
   */
  private static boolean parentheses(final Operand operand, final SyntaxKind parent) {
    final SyntaxKind kind = operand.kind;
    if(PRIMARY.contains(kind)) return false;
    if(kind == SEQUENCE) return !SEQUENCES.contains(parent);
    // a single slash would be continued by the next token
    if(operand.code.equals("/"))
      return parent != FUNCTION_CALL && !SEQUENCES.contains(parent);
    final boolean path = kind == PATH || kind == STEP || TESTS.contains(kind);
    return PATHS.contains(parent) || !path && OPERATORS.contains(parent) &&
      (!OPERATORS.contains(kind) || kind.compareTo(parent) <= 0);
  }

  /**
   * Checks if code contains comments that are not part of the placeholders.
   * @param code syntax tree of the code
   * @param node matching expression
   * @param nodes expressions of the placeholders
   * @return result of check
   */
  private static boolean comments(final SyntaxTree code, final SyntaxNode node,
      final HashMap<String, SyntaxNode> nodes) {
    return code.comments().stream().anyMatch(c -> node.encloses(c[0], c[1]) &&
      nodes.values().stream().noneMatch(operand -> operand.encloses(c[0], c[1])));
  }

  /**
   * Returns the code of the pattern with replaced placeholders.
   * @param operands returns the code for a placeholder
   * @return code
   */
  private Operand code(final Function<String, Operand> operands) {
    if(placeholder(expr)) {
      final Operand operand = operands.apply(tree.name(expr.name()));
      return operand.kind == VARIABLE ? new Operand(operand.code, expr.kind) : operand;
    }
    final ArrayList<Edit> edits = new ArrayList<>();
    code(expr, operands, edits);
    return new Operand(apply(tree, expr, edits), expr.kind);
  }

  /**
   * Collects the edits for the placeholders in a node of the pattern.
   * @param parent node
   * @param operands returns the code for a placeholder
   * @param edits edits
   */
  private void code(final SyntaxNode parent, final Function<String, Operand> operands,
      final ArrayList<Edit> edits) {
    for(final SyntaxNode node : parent.children) {
      if(placeholder(node)) {
        final Operand operand = operands.apply(tree.name(node.name()));
        // a variable may have a type
        final int end = node.name().end;
        edits.add(edit(tree.input, node, operand.kind == VARIABLE ?
          operand.code + Token.string(tree.input, end, node.end - end) :
          parentheses(operand, parent.kind) ? '(' + operand.code + ')' : operand.code));
      } else {
        code(node, operands, edits);
      }
    }
  }

  /**
   * Checks if a node of the pattern is a placeholder.
   * @param node node
   * @return result of check
   */
  private static boolean placeholder(final SyntaxNode node) {
    return node.kind == VAR_REF || node.kind == VARIABLE;
  }

  /**
   * Matches an expression against this pattern.
   * @param code syntax tree of the code
   * @param node node
   * @return expressions of the placeholders, or {@code null} if the expression does not match
   */
  private HashMap<String, SyntaxNode> match(final SyntaxTree code, final SyntaxNode node) {
    // names, literals and tests are not necessarily expressions
    if(node.kind != expr.kind || node.primary != expr.primary) return null;
    final HashMap<String, SyntaxNode> nodes = new HashMap<>();
    return equal(tree, expr, null, code, node, null, nodes) ? nodes : null;
  }

  /**
   * Compares two nodes.
   * @param tree1 syntax tree of the first node
   * @param node1 first node
   * @param parent1 parent of the first node (can be {@code null})
   * @param tree2 syntax tree of the second node
   * @param node2 second node
   * @param parent2 parent of the second node (can be {@code null})
   * @param nodes expressions of the placeholders ({@code null}: no placeholders)
   * @return result of check
   */
  private static boolean equal(final SyntaxTree tree1, final SyntaxNode node1,
      final SyntaxNode parent1, final SyntaxTree tree2, final SyntaxNode node2,
      final SyntaxNode parent2, final HashMap<String, SyntaxNode> nodes) {

    if(nodes != null && placeholder(node1)) {
      if(node1.kind == VARIABLE ? !type(tree1, node1, tree2, node2) :
        OTHERS.contains(node2.kind) || TESTS.contains(node2.kind) && !node2.primary)
        return false;
      final SyntaxNode node = nodes.putIfAbsent(tree1.name(node1.name()), node2);
      if(node == null) return true;
      // references to a bound variable
      return node.kind == VARIABLE ? placeholder(node2) &&
        eq(tree2.text(node.name()), tree2.text(node2.name())) :
        equal(tree2, node, null, tree2, node2, null, null);
    }

    final int size = node1.size();
    if(node1.kind != node2.kind || size != node2.size()) return false;
    if(size == 0) return switch(node1.kind) {
      case STRING -> tree1.string(node1, false).equals(tree2.string(node2, false));
      case NAME -> name(tree1, node1, parent1).equals(name(tree2, node2, parent2));
      default -> eq(tree1.text(node1), tree2.text(node2));
    };
    for(int s = 0; s < size; s++) {
      if(!equal(tree1, node1.child(s), node1, tree2, node2.child(s), node2, nodes)) return false;
    }
    return true;
  }

  /**
   * Compares the types of two bound variables.
   * @param tree1 syntax tree of the first node
   * @param node1 first node
   * @param tree2 syntax tree of the second node
   * @param node2 second node
   * @return result of check
   */
  private static boolean type(final SyntaxTree tree1, final SyntaxNode node1,
      final SyntaxTree tree2, final SyntaxNode node2) {
    final int size = node1.size();
    if(node2.kind != VARIABLE || node2.size() != size) return false;
    for(int s = 0; s < size; s++) {
      final SyntaxNode child = node1.child(s);
      if(child != node1.name() &&
        !equal(tree1, child, node1, tree2, node2.child(s), node2, null)) return false;
    }
    return true;
  }

  /**
   * Returns a name; the prefix of the standard functions is removed.
   * @param tree syntax tree
   * @param node name
   * @param parent parent node (can be {@code null})
   * @return name
   */
  private static String name(final SyntaxTree tree, final SyntaxNode node,
      final SyntaxNode parent) {
    final String name = Token.string(tree.text(node));
    return parent != null && node == parent.function() && name.startsWith("fn:") ?
      name.substring(3) : name;
  }

  /**
   * Code of an expression.
   * @param code code
   * @param kind kind of the expression
   */
  private record Operand(String code, SyntaxKind kind) { }
}
