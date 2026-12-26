package org.basex.gui.text;

import static org.basex.gui.GUIConstants.*;
import static org.basex.util.Token.*;

import java.awt.*;
import java.util.*;
import java.util.stream.*;

import org.basex.util.*;

/**
 * This class defines syntax highlighting for Javascript, TypeScript and Java files.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class SyntaxJS extends Syntax {
  /** Languages. */
  enum Language {
    /** Javascript. */
    JAVASCRIPT(JS_KEYWORDS, true),
    /** TypeScript. */
    TYPESCRIPT(TS_KEYWORDS, true),
    /** Java. */
    JAVA(JAVA_KEYWORDS, false);

    /** Keywords. */
    final Set<String> keywords;
    /** Indicates if the language has regular expression literals. */
    final boolean regex;

    /**
     * Constructor.
     * @param keywords keywords
     * @param regex regular expression literals
     */
    Language(final Set<String> keywords, final boolean regex) {
      this.keywords = keywords;
      this.regex = regex;
    }
  }

  /** Java keywords, including contextual keywords and literals. */
  private static final Set<String> JAVA_KEYWORDS = Set.of(
    "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
    "continue", "default", "do", "double", "else", "enum", "extends", "false", "final",
    "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
    "interface", "long", "native", "new", "null", "package", "permits", "private", "protected",
    "public", "record", "return", "sealed", "short", "static", "strictfp", "super", "switch",
    "synchronized", "this", "throw", "throws", "transient", "true", "try", "var", "void",
    "volatile", "when", "while", "yield"
  );
  /** Javascript keywords. */
  private static final Set<String> JS_KEYWORDS = Set.of(
    // https://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Lexical_grammar#Keywords
    "await", "break", "case", "catch", "class", "const", "continue", "debugger", "default",
    "delete", "do", "else", "enum", "export", "extends", "finally", "for", "function", "if",
    "implements", "import", "in", "instanceof", "interface", "let", "new", "package", "private",
    "protected", "public", "return", "static", "super", "switch", "this", "throw", "try",
    "typeof", "var", "void", "while", "with", "yield"
  );
  /** TypeScript keywords: Javascript keywords and keywords of type declarations. */
  private static final Set<String> TS_KEYWORDS = Stream.concat(JS_KEYWORDS.stream(), Stream.of(
    "abstract", "as", "declare", "infer", "is", "keyof", "namespace", "readonly", "satisfies",
    "type")).collect(Collectors.toUnmodifiableSet());

  /** Mode: code. */
  private static final int CODE = 0;
  /** Mode: double-quoted string. */
  private static final int STRING_D = 1;
  /** Mode: single-quoted string. */
  private static final int STRING_S = 2;
  /** Mode: template literal. */
  private static final int TEMPLATE = 3;
  /** Mode: line comment. */
  private static final int LINE = 4;
  /** Mode: block comment. */
  private static final int BLOCK = 5;
  /** Mode: regular expression. */
  private static final int REGEX = 6;
  /** Mode: character class of a regular expression. */
  private static final int CLASS = 7;

  /** Keywords that end an operand: they are followed by a division, not by a regular expression. */
  private static final Set<String> OPERANDS = Set.of("super", "this");

  /** Language. */
  private final Language language;

  /**
   * Constructor for Javascript.
   */
  SyntaxJS() {
    this(Language.JAVASCRIPT);
  }

  /**
   * Constructor.
   * @param language language
   */
  SyntaxJS(final Language language) {
    this.language = language;
  }

  @Override
  boolean code(final int mode) {
    return mode == CODE;
  }

  @Override
  Color color(final int mode) {
    return switch(mode) {
      case STRING_D, STRING_S, TEMPLATE, REGEX, CLASS -> middleGray;
      case LINE, BLOCK -> cyan;
      default -> plain;
    };
  }

  @Override
  Color mode(final byte[] text, final int pos, final int end, final int ch, final int mode) {
    return switch(mode) {
      case LINE, BLOCK -> {
        close(text, pos, mode == LINE ? "\n" : "*/");
        yield cyan;
      }
      case STRING_D, STRING_S -> {
        if(ch == '\\') state[SKIP] = 1;
        else if(ch == (mode == STRING_D ? '"' : '\'')) close(0);
        yield middleGray;
      }
      case TEMPLATE -> {
        if(ch == '\\') {
          state[SKIP] = 1;
        } else if(ch == '`') {
          close(0);
        } else if(ch == '$' && cp(text, pos + 1) == '{') {
          // substitution: '${ ... }'
          enter(CODE, 1);
        }
        yield middleGray;
      }
      case REGEX -> {
        // a character class may contain the delimiter: '/[/]/'
        if(ch == '\\') state[SKIP] = 1;
        else if(ch == '[') enter(CLASS, 0);
        // a regular expression is limited to a single line
        else if(ch == '/' || ch == '\n') close(0);
        yield middleGray;
      }
      case CLASS -> {
        if(ch == '\\') state[SKIP] = 1;
        else if(ch == ']' || ch == '\n') close(0);
        yield middleGray;
      }
      default -> {
        if(ch == '/') {
          final int next = cp(text, pos + 1);
          if(next == '/' || next == '*') {
            enter(next == '/' ? LINE : BLOCK, 1);
            yield cyan;
          }
          if(language.regex && !operand(text, pos)) {
            enter(REGEX, 0);
            yield middleGray;
          }
          yield plain;
        }
        if(ch == '"' || ch == '\'') {
          enter(ch == '"' ? STRING_D : STRING_S, 0);
          yield middleGray;
        }
        if(ch == '`') {
          enter(TEMPLATE, 0);
          yield middleGray;
        }
        if(ch == '{') {
          enter(CODE, 0);
          yield plain;
        }
        if(ch == '}') {
          close(0);
          yield plain;
        }
        if(Token.digit(ch)) yield purple;
        if(!XMLToken.isNCStartChar(ch)) yield plain;
        yield language.keywords.contains(string(text, pos, end - pos)) ? blue : plain;
      }
    };
  }

  /**
   * Checks if the text before a slash ends an operand: the slash is an operator, or it starts a
   * regular expression.
   * @param text text
   * @param pos position of the slash
   * @return result of check
   */
  private static boolean operand(final byte[] text, final int pos) {
    int p = skipWsBack(text, pos);
    // comments are skipped: 'return /* c */ /a/'
    while(p > 0 && text[p] == '/' && text[p - 1] == '*') {
      p -= 3;
      while(p >= 0 && !startsWith(text, "/*", p)) p--;
      if(p < 0) return false;
      p = skipWsBack(text, p);
    }
    final int ch = Syntax.cp(text, p);
    if(")]}\"'`*".indexOf(ch) != -1) return true;
    if(!XMLToken.isNCChar(ch)) return false;
    // identifiers, numbers and contextual TypeScript keywords ("node.type / 2") end an operand
    final int start = nameStart(text, p);
    final String name = string(text, start, p + cl(text, p) - start);
    return !JS_KEYWORDS.contains(name) || OPERANDS.contains(name);
  }

  @Override
  public byte[] commentOpen() {
    return XMLToken.JSCOMM_O;
  }

  @Override
  public byte[] commentEnd() {
    return XMLToken.JSCOMM_C;
  }
}
