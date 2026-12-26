package org.basex.gui.text;

import java.util.*;

import org.basex.query.parse.*;
import org.basex.util.*;

/**
 * Indentation rules for XQuery files.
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
  /** Expressions with operators, and operands that are followed by predicates or arguments. */
  private static final Set<SyntaxKind> OPERATIONS = EnumSet.of(SyntaxKind.OR, SyntaxKind.AND,
    SyntaxKind.COMPARISON, SyntaxKind.OTHERWISE, SyntaxKind.CONCAT, SyntaxKind.RANGE,
    SyntaxKind.ADDITIVE, SyntaxKind.MULTIPLICATIVE, SyntaxKind.UNION, SyntaxKind.INTERSECT_EXCEPT,
    SyntaxKind.BUT_WITH, SyntaxKind.INSTANCE, SyntaxKind.TREAT, SyntaxKind.COERCE,
    SyntaxKind.CASTABLE, SyntaxKind.CAST, SyntaxKind.TRANSFORM_WITH, SyntaxKind.PIPELINE,
    SyntaxKind.ARROWS, SyntaxKind.UNARY, SyntaxKind.SIMPLE_MAP, SyntaxKind.PATH, SyntaxKind.STEP,
    SyntaxKind.POSTFIX, SyntaxKind.FT_CONTAINS, SyntaxKind.FT_OR, SyntaxKind.FT_AND,
    SyntaxKind.FT_MILD_NOT);
  /** Opening brackets. */
  private static final Set<SyntaxKind> OPENINGS = EnumSet.of(SyntaxKind.LPAREN, SyntaxKind.LBRACKET,
    SyntaxKind.LBRACE);
  /** Closing brackets. */
  private static final Set<SyntaxKind> CLOSINGS = EnumSet.of(SyntaxKind.RPAREN, SyntaxKind.RBRACKET,
    SyntaxKind.RBRACE);
  /** Keywords that are followed by an expression or type. */
  private static final Set<Keyword> DANGLING = EnumSet.of(Keyword.AS, Keyword.CASE, Keyword.DEFAULT,
    Keyword.ELSE, Keyword.IN, Keyword.OF, Keyword.RETURN, Keyword.SATISFIES, Keyword.THEN,
    Keyword.WHERE, Keyword.WITH);

  /** Line type: no clause. */
  private static final int NONE = 0;
  /** Line type: clause that is followed by further clauses. */
  private static final int CLAUSE = 1;
  /** Line type: last clause of a FLWOR expression ({@code return}). */
  private static final int FINAL = 2;
  /** Line type: branch of a switch expression whose result starts in the next line. */
  private static final int BRANCH = 3;

  /**
   * Start of a line in the syntax tree.
   * @param node outermost node that starts with the line (can be {@code null})
   * @param parent parent of the node
   * @param token first token of the line (can be {@code null})
   * @param before last token before the line (can be {@code null})
   */
  private record Line(SyntaxNode node, SyntaxNode parent, SyntaxNode token, SyntaxNode before) {
    /** No line. */
    static final Line NOLINE = new Line(null, null, null, null);
  }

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
   * @param previous indentation of the previous line
   * @return indentation
   */
  Syntax.Indent indent(final int pos, final int start, final int newlines,
      final Syntax.Indent previous) {
    final Line line = line(pos), prev = start == -1 ? Line.NOLINE : line(start);
    final int eol = TextEditor.eol(tree.input, pos);
    final int type = is(line.token, Keyword.RETURN) ? FINAL : clause(line, eol) ? CLAUSE : NONE;
    final int ref = previous.reference(), branches = previous.branches();
    // the commas of a clause separate its own operands, not the operands of an enclosing list
    final boolean separates = type != CLAUSE;
    // the branches of a switch expression are indented alike, their results by one more level
    // (a line may also start with a further case of the same branch)
    final SyntaxNode branch = is(line.node, Keyword.CASE) ? line.parent : line.node;
    if(branch != null && BRANCHES.contains(branch.kind)) {
      final int level = firstBranch(line) ? line.parent.child(SyntaxKind.LBRACE) != null ? 0 :
        previous.extra() + 1 : branches;
      if(level != -1)
        return new Syntax.Indent(level, level, returns(branch, eol) ? NONE : BRANCH, true, level);
    }
    if(type == FINAL && previous.type() == BRANCH)
      return indent(branches + 1, branches + 1, FINAL, true, branches);
    // a conditional branch is aligned with a preceding branch or condition that starts a line
    // (or closes its operand); otherwise, it continues the preceding line, unless that line
    // continues a branch
    if(newlines == 1 && is(line.token, Keyword.THEN, Keyword.ELSE)) {
      final boolean aligned = is(prev.token, Keyword.IF) && is(line.token, Keyword.ELSE) ||
        is(prev.token, Keyword.THEN, Keyword.ELSE) ||
        prev.token != null && CLOSINGS.contains(prev.token.kind);
      final int extra = previous.extra();
      return indent(aligned ? extra : extra > ref ? ref : ref + 1, ref, previous.type(), separates,
        branches);
    }
    // the operands of a logical expression that starts in the first line of a bracket are aligned
    if(newlines == 1 && previous.extra() <= ref && is(line.before, Keyword.AND, Keyword.OR) &&
        (is(prev.before, Keyword.AND, Keyword.OR) || prev.before != null && prev.node != null &&
        OPENINGS.contains(prev.before.kind) && line.parent.start == prev.node.start))
      return indent(previous.extra(), ref, previous.type(), separates, branches);
    // a clause continuation opens a new baseline; a non-clause continuation is transparent and
    // preserves the clause context, so that a following clause stays aligned with the continued one
    if(continued(line, prev, newlines)) return type != NONE ?
      indent(ref + 1, ref + 1, type, separates, branches) :
      indent(ref + 1, ref, previous.type(), separates, branches);
    // consecutive clauses are indented alike
    if(type != NONE && previous.type() == CLAUSE)
      return indent(ref, ref, type, separates, branches);
    // further operands of a clause are indented; the clause remains the reference
    if(previous.type() == CLAUSE && line.before != null && line.before.kind == SyntaxKind.COMMA &&
        (CLAUSES.contains(line.parent.kind) || line.parent.kind == SyntaxKind.QUANTIFIED ||
        line.parent.kind == SyntaxKind.COPY_MODIFY))
      return indent(ref + 1, ref, CLAUSE, false, branches);
    return indent(0, 0, type, separates, branches);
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
   * Creates an indentation; the branches of a switch expression end with a lower indentation.
   * @param extra additional levels this line is indented by
   * @param reference additional levels of the expression this line belongs to
   * @param type type of the line
   * @param separates separators of the line separate the operands of the enclosing list
   * @param branches additional levels of the branches of the previous line ({@code -1}: none)
   * @return indentation
   */
  private static Syntax.Indent indent(final int extra, final int reference, final int type,
      final boolean separates, final int branches) {
    return new Syntax.Indent(extra, reference, type, separates, extra > branches ? branches : -1);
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
   * Checks if a token is one of the specified keywords.
   * @param token token (can be {@code null})
   * @param keywords keywords
   * @return result of check
   */
  static boolean is(final SyntaxNode token, final Keyword... keywords) {
    return token != null && Enums.oneOf(token.keyword, keywords);
  }

  /**
   * Checks if a line starts with a clause that is followed by further clauses.
   * @param line line
   * @param eol end of the line
   * @return result of check
   */
  private static boolean clause(final Line line, final int eol) {
    // the line starts with a clause, or with the FLWOR expression itself
    SyntaxNode flwor = line.node;
    if(flwor == null) return false;
    if(CLAUSES.contains(flwor.kind)) {
      flwor = line.parent;
    } else {
      while(flwor.kind != SyntaxKind.FLWOR) {
        if(flwor.size() == 0 || flwor.child(0).start != flwor.start) return false;
        flwor = flwor.child(0);
      }
    }
    // the last FLWOR expression of the line is not completed in the same line
    while(flwor.kind == SyntaxKind.FLWOR && returns(flwor, eol)) flwor = flwor.last();
    return flwor.kind == SyntaxKind.FLWOR && flwor.start < eol;
  }

  /**
   * Checks if the return keyword of a node precedes the end of a line.
   * @param node FLWOR expression or branch of a switch expression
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
   * Checks if a line starts with the first branch of a switch expression.
   * @param line line that starts with a branch
   * @return result of check
   */
  private static boolean firstBranch(final Line line) {
    for(final SyntaxNode child : line.parent.children) {
      if(BRANCHES.contains(child.kind)) return child == line.node;
    }
    return false;
  }

  /**
   * Checks if a line continues the expression of the previous one.
   * @param line line
   * @param prev previous line
   * @param newlines number of line breaks between the two lines
   * @return result of check
   */
  private static boolean continued(final Line line, final Line prev, final int newlines) {
    // annotations continue a declaration
    final SyntaxNode node = line.node, before = line.before;
    if(node != null && node.kind == SyntaxKind.ANNOTATION) return true;
    if(newlines != 1 || before == null) return false;
    if(node != null) {
      // the conditions of a window clause continue the clause
      if(node.kind == SyntaxKind.WINDOW_START || node.kind == SyntaxKind.WINDOW_END) return true;
      // an operator, an operand or a predicate continues the preceding operand
      if(OPERATIONS.contains(line.parent.kind) && node != line.parent.child(0)) return true;
      // alternative types, values of declarations
      if(node.kind == SyntaxKind.PIPE || node.kind == SyntaxKind.EQUAL) return true;
    }
    if(before.kind == SyntaxKind.PIPE || before.kind == SyntaxKind.EQUAL ||
        before.kind == SyntaxKind.ASSIGN) return true;
    // a conditional expression that ends with 'else' is a guard: the alternative is not indented
    if(before.is(Keyword.ELSE) && is(prev.token, Keyword.IF)) return false;
    return DANGLING.contains(before.keyword);
  }
}
