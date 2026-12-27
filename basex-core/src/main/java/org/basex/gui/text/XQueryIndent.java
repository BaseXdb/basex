package org.basex.gui.text;

import java.util.*;

import org.basex.query.parse.*;
import org.basex.util.*;

/**
 * Formatting rules for XQuery files: indentation, line breaks, spaces.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class XQueryIndent {
  /** Clauses of a FLWOR expression. */
  private static final Set<SyntaxKind> CLAUSES = EnumSet.of(SyntaxKind.FOR_CLAUSE,
    SyntaxKind.LET_CLAUSE, SyntaxKind.WINDOW_CLAUSE, SyntaxKind.WHERE_CLAUSE,
    SyntaxKind.WHILE_CLAUSE, SyntaxKind.TRACE_CLAUSE, SyntaxKind.GROUP_CLAUSE,
    SyntaxKind.ORDER_CLAUSE, SyntaxKind.COUNT_CLAUSE);
  /** Branches of switch expressions. */
  private static final Set<SyntaxKind> BRANCHES = EnumSet.of(SyntaxKind.SWITCH_CASE,
    SyntaxKind.SWITCH_DEFAULT, SyntaxKind.TYPESWITCH_CASE, SyntaxKind.TYPESWITCH_DEFAULT);
  /** Bindings, map entries, further operations, operands with predicates or arguments. */
  private static final Set<SyntaxKind> OPERATIONS = EnumSet.of(SyntaxKind.BUT_WITH,
    SyntaxKind.INSTANCE, SyntaxKind.TREAT, SyntaxKind.COERCE, SyntaxKind.CASTABLE, SyntaxKind.CAST,
    SyntaxKind.TRANSFORM_WITH, SyntaxKind.PIPELINE, SyntaxKind.ARROWS, SyntaxKind.UNARY,
    SyntaxKind.SIMPLE_MAP, SyntaxKind.PATH, SyntaxKind.STEP, SyntaxKind.POSTFIX,
    SyntaxKind.FT_CONTAINS, SyntaxKind.FT_OR, SyntaxKind.FT_AND, SyntaxKind.FT_MILD_NOT,
    SyntaxKind.FOR_BINDING, SyntaxKind.LET_BINDING, SyntaxKind.GROUP_SPEC, SyntaxKind.ORDER_SPEC,
    SyntaxKind.WINDOW_START, SyntaxKind.WINDOW_END, SyntaxKind.VARIABLE, SyntaxKind.MAP_ENTRY,
    SyntaxKind.RECORD_WHERE, SyntaxKind.INSERT, SyntaxKind.DELETE, SyntaxKind.REPLACE,
    SyntaxKind.RENAME);
  /** Expressions whose operands are aligned. */
  private static final Set<SyntaxKind> BINARY = EnumSet.of(SyntaxKind.OR, SyntaxKind.AND,
    SyntaxKind.COMPARISON, SyntaxKind.OTHERWISE, SyntaxKind.CONCAT, SyntaxKind.RANGE,
    SyntaxKind.ADDITIVE, SyntaxKind.MULTIPLICATIVE, SyntaxKind.UNION, SyntaxKind.INTERSECT_EXCEPT);
  /** Operators of a chain. */
  private static final Set<SyntaxKind> CHAINS = EnumSet.of(SyntaxKind.THIN_ARROW,
    SyntaxKind.FAT_ARROW, SyntaxKind.MAPPING_ARROW, SyntaxKind.BANG);
  /** Parts of an expression whose further lines are indented by one more level. */
  private static final Set<SyntaxKind> PARTS = EnumSet.of(SyntaxKind.FOR_BINDING,
    SyntaxKind.LET_BINDING, SyntaxKind.LET_STRUCT, SyntaxKind.GROUP_SPEC, SyntaxKind.ORDER_SPEC);
  /** Keywords that are followed by a binding, an expression or a type. */
  private static final Set<Keyword> DANGLING = EnumSet.of(Keyword.AS, Keyword.CASE, Keyword.DEFAULT,
    Keyword.ELSE, Keyword.EVERY, Keyword.OF, Keyword.RETURN, Keyword.SATISFIES, Keyword.SOME,
    Keyword.THEN, Keyword.WITH);

  /**
   * Start of a line in the syntax tree.
   * @param node outermost node that starts with the line (can be {@code null})
   * @param parent parent of the node
   * @param token first token of the line (can be {@code null})
   * @param before last token before the line (can be {@code null})
   */
  private record Line(SyntaxNode node, SyntaxNode parent, SyntaxNode token, SyntaxNode before) { }

  /** Syntax tree. */
  private final SyntaxTree tree;

  /**
   * Constructor.
   * @param tree syntax tree
   */
  XQueryIndent(final SyntaxTree tree) {
    this.tree = tree;
  }

  /**
   * Returns the indentation of a line, relative to the expression that encloses it.
   * @param pos start of the line (first character that is no whitespace)
   * @param start position of the first character of the previous line ({@code -1}: none)
   * @param newlines number of line breaks between the two lines
   * @param indents indentations of the previous lines in the current bracket, and the positions
   *   they start to apply
   * @return indentation
   */
  Syntax.Indent indent(final int pos, final int start, final int newlines,
      final TreeMap<Integer, Syntax.Indent> indents) {
    final Syntax.Indent previous = Syntax.Indent.last(indents);
    final Line line = line(pos);
    final SyntaxNode node = line.node, parent = line.parent;
    final int extra = previous.extra(), ref = previous.reference();
    // indentation of the line in which the enclosing expression starts, and of nested lines (no
    // indentation if the expression starts before the current bracket or the formatted text)
    final Syntax.Indent outer = indent(indents, parent.start);
    final int base = outer != null ? outer.extra() : 0, nested = outer != null ? base + 1 : 0;

    // branches of a switch expression and their results, further operands of a clause
    if(node != null && BRANCHES.contains(node.kind) ||
        is(node, Keyword.RETURN) && BRANCHES.contains(parent.kind) ||
        is(line.before, SyntaxKind.COMMA) && bindings(parent))
      return new Syntax.Indent(nested, nested);
    if(is(node, Keyword.THEN) || is(node, Keyword.ELSE) && parent.kind == SyntaxKind.IF)
      return branch(line, indents);
    if(aligned(line, pos)) return outer != null ? outer : Syntax.Indent.NONE;
    if(continued(line, start, newlines)) {
      // the operand of a conditional branch is indented relative to the line with the keyword; the
      // lines that continue this operand are indented like the line it starts in
      final boolean operand = is(line.before, Keyword.THEN, Keyword.ELSE);
      final Syntax.Indent anchor = outer != null && continuable(parent) ? outer : previous;
      final int level = operand ? (alternative(line) ? ref : extra) + 1 :
        Math.max(Math.min(base, extra), anchor.reference() + 1);
      // a line keeps the reference, unless its further lines are indented by one more level
      final boolean part = clause(line, TextEditor.eol(tree.input, pos)) ||
        parent.kind == SyntaxKind.MAP_ENTRY || node != null && PARTS.contains(node.kind);
      return new Syntax.Indent(level, part ? level : operand ? level - 1 : ref);
    }
    // the parts of an expression are aligned with the line in which it starts
    return new Syntax.Indent(base, base);
  }

  /**
   * Indicates if an expression may be wrapped.
   * @param pos position of the opening bracket
   * @param spans the operands of the expression span lines (otherwise, it exceeds the margin)
   * @return result of check
   */
  boolean wrappable(final int pos, final boolean spans) {
    // conditions keep their lines, unless they start in a new line
    final SyntaxNode before = tree.before(pos);
    if(is(before, Keyword.IF, Keyword.SWITCH, Keyword.TYPESWITCH, Keyword.WHILE))
      return spans && Syntax.newline(tree.input, pos + 1);
    // the parameters of inline functions are only wrapped if they span lines (the bodies are)
    return spans || !is(before, Keyword.FN, Keyword.FUNCTION);
  }

  /**
   * Indicates if a comma is followed by a new line.
   * @param pos position of the comma
   * @param fits the current line can be retained
   * @return result of check
   */
  boolean separates(final int pos, final boolean fits) {
    final SyntaxNode parent = line(pos).parent;
    return switch(parent.kind) {
      // parameters and record fields are always placed on separate lines
      case PARAMETERS, RECORD_DECL, RECORD_TYPE -> true;
      // the commas of a clause do not separate the operands of the enclosing list
      default -> !fits && !bindings(parent);
    };
  }

  /**
   * Indicates if a bracket opens the body of a function declaration.
   * @param pos position of the opening bracket
   * @return result of check
   */
  boolean body(final int pos) {
    final Line line = line(pos);
    return line.parent.kind == SyntaxKind.FUNCTION_DECL && is(line.node, SyntaxKind.ENCLOSED);
  }

  /**
   * Returns the number of spaces that are placed before a character.
   * @param pos position of the character
   * @param count number of existing or required spaces
   * @return number of spaces
   */
  int spaces(final int pos, final int count) {
    final Line line = line(pos);
    final SyntaxNode node = line.node, token = line.token, before = line.before;
    final SyntaxKind kind = line.parent.kind;
    // the variables of a destructuring binding are not enclosed in spaces
    if(kind == SyntaxKind.LET_STRUCT && (closes(node) ||
      is(node, SyntaxKind.VARIABLE) && !is(before, SyntaxKind.COMMA))) return 0;
    // aligned columns are retained
    if(count > 1) return is(token, Keyword.AS) || is(token, SyntaxKind.ASSIGN, SyntaxKind.COLON) ||
      is(before, SyntaxKind.COLON) ? count : 1;
    // the members of an array and the equals sign of a declaration are enclosed in spaces
    return count == 1 || kind == SyntaxKind.ARRAY || kind != SyntaxKind.COMPARISON &&
      (is(token, SyntaxKind.EQUAL) || is(before, SyntaxKind.EQUAL)) ? 1 : 0;
  }

  /**
   * Indicates if a line is the first one behind the prolog of a main module.
   * @param pos start of the line
   * @return result of check
   */
  boolean section(final int pos) {
    final Line line = line(pos);
    final SyntaxNode before = line.before, root = line.parent;
    // a version declaration is no prolog
    return root.kind == SyntaxKind.MAIN_MODULE && is(before, SyntaxKind.SEMICOLON) &&
      line.node == root.last() &&
      (root.child(0).kind != SyntaxKind.VERSION_DECL || root.index(before.start) > 1) &&
      Token.skipWs(tree.input, TextEditor.eol(tree.input, before.end)) == pos;
  }

  /**
   * Returns the indentation of the line that contains a position.
   * @param indents indentations of the previous lines, and the positions they start to apply
   * @param pos position
   * @return indentation (can be {@code null})
   */
  private static Syntax.Indent indent(final TreeMap<Integer, Syntax.Indent> indents,
      final int pos) {
    final Map.Entry<Integer, Syntax.Indent> entry = indents.floorEntry(pos);
    return entry != null ? entry.getValue() : null;
  }

  /**
   * Returns the tokens and nodes at the start of a line.
   * @param pos start of the line
   * @return line
   */
  private Line line(final int pos) {
    final SyntaxNode before = tree.before(pos);
    SyntaxNode parent = tree.root;
    while(true) {
      final int cs = parent.size();
      int c = parent.index(pos);
      // missing nodes are empty
      while(c < cs && parent.child(c).end == parent.child(c).start) c++;
      if(c == cs) return new Line(null, parent, null, before);

      final SyntaxNode node = parent.child(c);
      if(node.start >= pos) {
        SyntaxNode token = node;
        while(token.size() != 0 && token.child(0).start == node.start) token = token.child(0);
        return new Line(node, parent, token, before);
      }
      parent = node;
    }
  }

  /**
   * Returns the indentation of a line that starts with a conditional branch.
   * @param line line that starts with 'then' or 'else'
   * @param indents indentations of the previous lines, and the positions they start to apply
   * @return indentation
   */
  private Syntax.Indent branch(final Line line, final TreeMap<Integer, Syntax.Indent> indents) {
    // a branch is aligned if the condition or the preceding branch starts or spans lines;
    // otherwise, it continues the line of the condition
    final SyntaxNode parent = line.parent;
    final boolean aligned;
    int pos = parent.start;
    if(is(line.token, Keyword.THEN)) {
      aligned = closes(first(line.before.start)) || is(first(pos), Keyword.ELSE);
    } else {
      final SyntaxNode branch = parent.child(parent.index(line.token.start) - 1);
      final SyntaxNode operand = branch.last();
      pos = operand.start;
      for(final SyntaxNode child : branch.children) {
        if(child.is(Keyword.THEN)) pos = child.start;
      }
      aligned = closes(first(pos)) || TextEditor.bol(tree.input, operand.end) > pos ||
        is(first(branch.start), Keyword.IF, Keyword.ELSE);
    }
    final Syntax.Indent indent = indent(indents, pos);
    return indent == null ? Syntax.Indent.NONE : aligned || starts(pos) ? indent :
      new Syntax.Indent(indent.extra() + 1, indent.reference());
  }

  /**
   * Checks if a line follows an 'else' keyword (or 'else if') at the end of the preceding operand.
   * @param line line that follows 'then' or 'else'
   * @return result of check
   */
  private boolean alternative(final Line line) {
    SyntaxNode parent = line.parent, token = line.before;
    if(is(token, Keyword.THEN)) {
      token = tree.before(parent.start);
      parent = line(parent.start).parent;
    }
    if(!is(token, Keyword.ELSE) || parent.kind != SyntaxKind.IF) return false;

    final SyntaxNode operand = parent.child(parent.index(token.start) - 1).last();
    final SyntaxNode first = first(token.start);
    return first != null && first.start >= operand.start && first.start < token.start &&
      (!closes(first) || starts(operand.start));
  }

  /**
   * Checks if a line is aligned with the expression it belongs to.
   * @param line line
   * @param pos start of the line
   * @return result of check
   */
  private boolean aligned(final Line line, final int pos) {
    final SyntaxNode node = line.node, parent = line.parent;
    // operators and operands alternate
    return node != null && (CHAINS.contains(node.kind) || BINARY.contains(parent.kind) &&
      parent.index(pos) % 2 == 0) && starts(parent.start);
  }

  /**
   * Checks if a line starts at a position.
   * @param pos position
   * @return result of check
   */
  private boolean starts(final int pos) {
    final SyntaxNode first = first(pos);
    return first != null && first.start == pos;
  }

  /**
   * Returns the first token of the line that contains a position.
   * @param pos position
   * @return token (can be {@code null})
   */
  private SyntaxNode first(final int pos) {
    return line(Token.skipWs(tree.input, TextEditor.bol(tree.input, pos))).token;
  }

  /**
   * Checks if a token is one of the specified keywords.
   * @param token token (can be {@code null})
   * @param keywords keywords
   * @return result of check
   */
  static boolean is(final SyntaxNode token, final Keyword... keywords) {
    return token != null && Enums.oneOf(token.keyword, keywords);
  }

  /**
   * Checks if a token is a closing bracket.
   * @param token token (can be {@code null})
   * @return result of check
   */
  private static boolean closes(final SyntaxNode token) {
    return is(token, SyntaxKind.RPAREN, SyntaxKind.RBRACKET, SyntaxKind.RBRACE);
  }

  /**
   * Checks if a node is of one of the specified kinds.
   * @param node node (can be {@code null})
   * @param kinds kinds
   * @return result of check
   */
  private static boolean is(final SyntaxNode node, final SyntaxKind... kinds) {
    return node != null && Enums.oneOf(node.kind, kinds);
  }

  /**
   * Checks if the parts of a node continue its first line.
   * @param node node
   * @return result of check
   */
  private static boolean continuable(final SyntaxNode node) {
    return BINARY.contains(node.kind) || OPERATIONS.contains(node.kind) ||
      CLAUSES.contains(node.kind);
  }

  /**
   * Checks if the commas of a node separate the operands of a clause.
   * @param node node
   * @return result of check
   */
  private static boolean bindings(final SyntaxNode node) {
    return CLAUSES.contains(node.kind) || node.kind == SyntaxKind.QUANTIFIED ||
      node.kind == SyntaxKind.COPY_MODIFY;
  }

  /**
   * Checks if a line starts with a FLWOR expression that is not completed in the same line.
   * @param line line
   * @param eol end of the line
   * @return result of check
   */
  private static boolean clause(final Line line, final int eol) {
    SyntaxNode flwor = line.node;
    if(flwor == null) return false;
    while(flwor.kind != SyntaxKind.FLWOR) {
      if(flwor.size() == 0 || flwor.child(0).start != flwor.start) return false;
      flwor = flwor.child(0);
    }
    // the last FLWOR expression of the line is not completed in the same line
    while(flwor.kind == SyntaxKind.FLWOR && returns(flwor, eol)) flwor = flwor.last();
    return flwor.kind == SyntaxKind.FLWOR && flwor.start < eol;
  }

  /**
   * Checks if the return keyword of a node precedes the end of a line.
   * @param node FLWOR expression
   * @param eol end of the line
   * @return result of check
   */
  private static boolean returns(final SyntaxNode node, final int eol) {
    for(final SyntaxNode child : node.children) {
      if(child.is(Keyword.RETURN)) return child.start < eol;
    }
    return false;
  }

  /**
   * Checks if a line continues the expression of the previous one.
   * @param line line
   * @param start position of the first character of the previous line ({@code -1}: none)
   * @param newlines number of line breaks between the two lines
   * @return result of check
   */
  private boolean continued(final Line line, final int start, final int newlines) {
    // annotations continue a declaration
    final SyntaxNode node = line.node, before = line.before;
    if(is(node, SyntaxKind.ANNOTATION)) return true;
    if(newlines != 1 || before == null) return false;
    // a part of a clause, an operator, an operand or a predicate continues the preceding one
    if(node != null && continuable(line.parent)) return true;
    // alternative types, further parts of declarations
    if(is(node, SyntaxKind.PIPE, SyntaxKind.EQUAL, SyntaxKind.ASSIGN, SyntaxKind.RECORD_WHERE) ||
        is(node, Keyword.AT) || is(node, Keyword.AS) && line.parent.kind == SyntaxKind.TYPE_DECL ||
        is(before, SyntaxKind.PIPE, SyntaxKind.EQUAL, SyntaxKind.ASSIGN)) return true;
    // a conditional expression that ends with 'else' is a guard: the alternative is not indented
    if(before.is(Keyword.ELSE) && start != -1 && is(line(start).token, Keyword.IF)) return false;
    return DANGLING.contains(before.keyword);
  }
}
