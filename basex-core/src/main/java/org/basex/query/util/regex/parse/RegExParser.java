package org.basex.query.util.regex.parse;

import static org.basex.query.util.regex.parse.RegExLexer.Kind.*;

import java.util.*;
import java.util.regex.*;

import org.basex.query.util.regex.*;
import org.basex.query.util.regex.parse.RegExLexer.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * A parser for XSD regular expressions.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class RegExParser {
  /** Lexer. */
  private final RegExLexer lexer;
  /** Tokens that have been looked ahead. */
  private final ArrayList<Symbol> ahead = new ArrayList<>();
  /** If the wildcard {@code .} matches any character. */
  private final boolean dotAll;
  /** Multi-line matching mode, {@code ^} and {@code $} match on line bounds. */
  private final boolean multiLine;
  /** Case-insensitive matching mode. */
  private final boolean insensitive;

  /** Group counter. */
  private int groups;
  /** Closed groups. */
  private final Map<Integer, Group> closed = new HashMap<>();
  /** Closed named groups. */
  private final Map<String, Group> names = new HashMap<>();
  /** Path of current atom: sequence numbers of branches and atoms currently being processed. */
  private final IntList atomPath = new IntList();
  /** Opened (positive) and closed (negative) capturing groups, in the order of the pattern. */
  private final IntList events = new IntList();
  /** Java numbers of the capturing groups (index: group number, can be {@code null}). */
  private int[] javaGroups;

  /**
   * Constructor.
   * @param regex regular expression to parse
   * @param strip strip whitespace while lexing
   * @param comments allow comments while lexing
   * @param all dot matches all
   * @param multi multi line search
   * @param insens case-insensitive matching
   */
  public RegExParser(final byte[] regex, final boolean strip, final boolean comments,
      final boolean all, final boolean multi, final boolean insens) {
    lexer = new RegExLexer(regex, strip, comments);
    dotAll = all;
    multiLine = multi;
    insensitive = insens;
  }

  /**
   * Returns the Java numbers of the capturing groups.
   * @return numbers (index: group number), or {@code null} if they are identical
   */
  public int[] groups() {
    return javaGroups;
  }

  /**
   * Parses the regular expression.
   * @return expression
   * @throws PatternSyntaxException syntax error
   */
  public RegExp parse() {
    final RegExp regex = regExp(false);
    consume(EOF);
    number();
    return regex;
  }

  /**
   * Assigns Java numbers to the capturing groups and to the markers of groups with back-references.
   */
  private void number() {
    final int[] java = new int[groups + 1];
    int n = 0;
    for(final int e : events.finish()) {
      if(e > 0) {
        java[e] = ++n;
      } else {
        final Group group = closed.get(-e);
        if(group.hasBackRef()) group.setMarker(++n);
      }
    }
    for(int g = 1; g <= groups; g++) closed.get(g).setNumber(java[g]);
    if(n != groups) javaGroups = java;
  }

  /**
   * Parses the "regExp" rule.
   * @param lookbehind flag indicating lookbehind expression
   * @return expression
   */
  private RegExp regExp(final boolean lookbehind) {
    final RegExpList branches = new RegExpList();
    atomPath.push(0);
    branches.add(branch(lookbehind));
    while(kind() == OR) {
      consume();
      atomPath.push(atomPath.pop() + 1);
      branches.add(branch(lookbehind));
    }
    atomPath.pop();
    return branches.size() == 1 ? branches.get(0) : new Disjunction(branches.finish());
  }

  /**
   * Parses the "branch" rule.
   * @param lookbehind flag indicating lookbehind expression
   * @return expression
   */
  private RegExp branch(final boolean lookbehind) {
    final RegExpList pieces = new RegExpList();
    atomPath.push(0);
    for(RegExp piece; (piece = piece(lookbehind)) != null;) {
      pieces.add(piece);
      atomPath.push(atomPath.pop() + 1);
    }
    atomPath.pop();
    return pieces.size() == 1 ? pieces.get(0) : new Branch(pieces.finish());
  }

  /**
   * Parses the "piece" rule or an assertion.
   * @param lookbehind flag indicating lookbehind expression
   * @return expression, or {@code null} if no piece follows
   */
  private RegExp piece(final boolean lookbehind) {
    final RegExp assertion = assertion();
    if(assertion != null) {
      if(lookbehind) throw error("Lookbehind assertions must not contain nested assertions.");
      return assertion;
    }
    final RegExp atom = atom(lookbehind);
    if(atom == null) return null;
    final Quantifier quantifier = quantifier();
    if(quantifier == null) return atom;
    if(lookbehind) throw error("Lookbehind assertions must not contain quantifiers.");
    return new Piece(atom, quantifier);
  }

  /**
   * Parses the "quantifier" rule.
   * @return quantifier, or {@code null} if no quantifier follows
   */
  private Quantifier quantifier() {
    int min = 0, max;
    switch(kind()) {
      case Q_MARK -> max = 1;
      case STAR -> max = -1;
      case PLUS -> {
        min = 1;
        max = -1;
      }
      case QUANT_OPEN -> {
        consume();
        min = quantity();
        max = min;
        if(kind() == COMMA) {
          consume();
          max = -1;
          if(kind() == NUMBER) {
            max = quantity();
            if(min > max) throw error("Illegal quantifier: " + min + " > " + max);
          }
        }
        if(kind() != QUANT_CLOSE) throw unexpected();
      }
      default -> {
        return null;
      }
    }
    consume();
    final boolean lazy = kind() == Q_MARK;
    if(lazy) consume();
    return new Quantifier(min, max, lazy);
  }

  /**
   * Parses a number in a quantifier.
   * @return number
   */
  private int quantity() {
    final int number = Strings.toInt(consume(NUMBER).image());
    if(number == Integer.MIN_VALUE) throw error("Number in quantifier is too large");
    return number;
  }

  /**
   * Parses the "atom" rule.
   * @param lookbehind flag indicating lookbehind expression
   * @return expression, or {@code null} if no atom follows
   */
  private RegExp atom(final boolean lookbehind) {
    return switch(kind()) {
      case CHAR -> new Literal(cp(consume()), insensitive);
      case SINGLE_ESC, MULTI_ESC, CAT_ESC -> Escape.get(consume().image());
      case BR_OPEN -> charClassExpr();
      case WILDCARD -> {
        consume();
        yield new Wildcard(dotAll);
      }
      case NPAR_OPEN, PAR_OPEN, NAMED_PAR_OPEN -> {
        if(lookbehind) {
          throw error("Lookbehind assertions must not contain parenthesized expressions.");
        }
        yield group();
      }
      case BACK_REF, NAMED_BACK_REF -> {
        if(lookbehind) throw error("Lookbehind assertions must not contain backward references.");
        yield backReference();
      }
      default -> null;
    };
  }

  /**
   * Parses a parenthesized group.
   * @return group
   */
  private Group group() {
    final Symbol symbol = consume();
    final boolean capture = symbol.kind() != NPAR_OPEN;
    final int number = capture ? ++groups : 0;
    if(capture) events.add(number);
    final RegExp regExp = regExp(false);
    consume(PAR_CLOSE);

    final String name = symbol.kind() == NAMED_PAR_OPEN ? name(symbol) : null;
    final Group group = new Group(regExp, capture, name, atomPath.toArray());
    if(capture) {
      closed.put(number, group);
      events.add(-number);
      if(name != null) names.put(name, group);
    }
    return group;
  }

  /**
   * Returns the name of a named group or back-reference.
   * @param symbol token
   * @return name
   */
  private static String name(final Symbol symbol) {
    final String image = symbol.image();
    return image.substring(3, image.length() - 1);
  }

  /**
   * Parses the "backReference" rule.
   * @return expression
   */
  private BackRef backReference() {
    final Symbol symbol = consume();
    final Group group;
    if(symbol.kind() == BACK_REF) {
      int backref = symbol.image().charAt(1) - '0';
      for(Symbol next; (next = peek(1)).kind() == CHAR;) {
        final int ch = next.image().charAt(0), br = 10 * backref + ch - '0';
        if(!Token.digit(ch) || br > groups) break;
        consume();
        backref = br;
      }
      group = closed.get(backref);
    } else {
      group = names.get(name(symbol));
    }
    if(group == null) throw error("Illegal back-reference: " + symbol.image());

    final int[] path = group.getAtomPath();
    int diff = 0;
    while(atomPath.get(diff) == path[diff]) ++diff;
    // paths that differ in a branch (even index): the back-reference can be omitted when serialized
    final boolean differentBranch = (diff & 1) == 0;
    if(!differentBranch) group.setHasBackRef();
    return new BackRef(group, differentBranch, insensitive);
  }

  /**
   * Parses the "charClassExpr" and "charClassSub" rules.
   * @return character class
   */
  private CharClass charClassExpr() {
    consume(BR_OPEN);
    final boolean negative = kind() == CHAR && "^".equals(peek(1).image());
    if(negative) consume();
    final CharGroup group = posCharGroup(negative);
    CharClass sub = null;
    if(kind() == TO) {
      consume();
      sub = charClassExpr();
    }
    consume(BR_CLOSE);
    return new CharClass(group, sub);
  }

  /**
   * Parses the "posCharGroup" and "charRange" rules.
   * @param negative negation flag
   * @return character group
   */
  private CharGroup posCharGroup(final boolean negative) {
    final RegExpList list = new RegExpList();
    do {
      final Symbol first = peek(1), second = peek(2);
      final Kind kind = first.kind();
      Symbol third;
      if(second.kind() == CHAR && "-".equals(second.image()) &&
          (third = peek(3)).kind() != BR_CLOSE && third.kind() != TO && third.kind() != EOF &&
          (kind == CHAR || kind == SINGLE_ESC && charOrEsc(third.kind()))) {
        if("-".equals(first.image()) || "-".equals(third.image())) {
          throw error("Unescaped hyphen in character range.");
        }
        if(!charOrEsc(third.kind())) throw unexpected(3);
        final int min = cp(consume());
        consume();
        final int max = cp(consume());
        if(min > max) {
          throw error("Illegal range: " + Literal.escape(min) + " > " + Literal.escape(max));
        }
        list.add(new CharRange(min, max, insensitive));
      } else if(kind == CHAR) {
        list.add(new Literal(cp(consume()), insensitive));
      } else if(groupItem(kind)) {
        for(final RegExp re : Escape.inGroup(consume().image())) list.add(re);
      } else {
        throw unexpected();
      }
    } while(groupItem(kind()));
    return new CharGroup(list.finish(), negative);
  }

  /**
   * Checks if a token of the specified kind can start an item of a character group.
   * @param kind kind
   * @return result of check
   */
  private static boolean groupItem(final Kind kind) {
    return kind == CHAR || kind == SINGLE_ESC || kind == MULTI_ESC || kind == CAT_ESC;
  }

  /**
   * Checks if a token of the specified kind is a character or a single-character escape.
   * @param kind kind
   * @return result of check
   */
  private static boolean charOrEsc(final Kind kind) {
    return kind == CHAR || kind == SINGLE_ESC;
  }

  /**
   * Returns the code point of a character or a single-character escape.
   * @param symbol token
   * @return code point
   */
  private static int cp(final Symbol symbol) {
    return symbol.kind() == SINGLE_ESC ? Escape.getCp(symbol.image()) :
      symbol.image().codePointAt(0);
  }

  /**
   * Parses the "assertion" rule.
   * @return expression, or {@code null} if no assertion follows
   */
  private RegExp assertion() {
    final Kind kind = kind();
    return switch(kind) {
      case LINE_START, LINE_END -> {
        consume();
        yield new LineBorder(kind == LINE_START, multiLine);
      }
      case WORD_BOUNDARY -> new WordBoundary(consume().image().charAt(1) == 'b');
      case POS_LOOKAHEAD, NEG_LOOKAHEAD, POS_LOOKBEHIND, NEG_LOOKBEHIND -> {
        consume();
        final boolean behind = kind == POS_LOOKBEHIND || kind == NEG_LOOKBEHIND;
        final RegExp regExp = regExp(behind);
        consume(PAR_CLOSE);
        yield new LookAround(behind, kind == POS_LOOKAHEAD || kind == POS_LOOKBEHIND, regExp);
      }
      default -> null;
    };
  }

  /**
   * Returns an upcoming token.
   * @param n position of the token (starting with {@code 1})
   * @return token
   */
  private Symbol peek(final int n) {
    while(ahead.size() < n) ahead.add(lexer.token());
    return ahead.get(n - 1);
  }

  /**
   * Returns the kind of the next token.
   * @return kind
   */
  private Kind kind() {
    return peek(1).kind();
  }

  /**
   * Consumes the next token.
   * @return token
   */
  private Symbol consume() {
    return ahead.isEmpty() ? lexer.token() : ahead.removeFirst();
  }

  /**
   * Consumes the next token, which must be of the specified kind.
   * @param kind expected kind
   * @return token
   */
  private Symbol consume(final Kind kind) {
    if(kind() != kind) throw unexpected();
    return consume();
  }

  /**
   * Creates an error for the next token.
   * @return error
   */
  private PatternSyntaxException unexpected() {
    return unexpected(1);
  }

  /**
   * Creates an error for an upcoming token.
   * @param n position of the token (starting with {@code 1})
   * @return error
   */
  private PatternSyntaxException unexpected(final int n) {
    final Symbol symbol = peek(n);
    return error(symbol.kind() == EOF ? "Unexpected end" : "Unexpected token: " + symbol.image());
  }

  /**
   * Creates an error.
   * @param message error message
   * @return error
   */
  private PatternSyntaxException error(final String message) {
    return lexer.error(message);
  }
}
