package org.basex.gui.text;

import static org.basex.query.parse.gen.Sym.*;

import java.awt.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

import org.basex.gui.*;
import org.basex.query.parse.gen.*;
import org.basex.query.parse.gen.XQuerySyntaxParser.*;
import org.basex.util.*;

/**
 * XQuery colors derived from parser events.
 *
 * @author BaseX Team, BSD License
 */
final class XQueryColors implements BottomUpEventHandler {
  /** Token kinds. */
  enum Kind {
    /** Unclassified text. */ TXT,
    /** Name awaiting its role. */ NAM,
    /** Keyword. */ KWD,
    /** Variable. */ VAR,
    /** Function. */ FNC,
    /** Type. */ TYP,
    /** Namespace. */ PFX,
    /** Element name. */ ELM,
    /** Attribute or property name. */ ATR,
    /** Annotation or pragma. */ ANN,
    /** Tag delimiter. */ TAG,
    /** String content. */ STR,
    /** Number. */ NUM,
    /** Entity, character or QName reference. */ REF,
    /** Comment. */ CMT,
    /** Operator. */ OPR
  }

  /**
   * Colored byte range.
   * @param start start
   * @param end end
   * @param kind kind
   */
  record Span(int start, int end, Kind kind) { }

  /**
   * Symbol on the reduction stack.
   * @param first first terminal
   * @param last last terminal
   * @param name name without a role
   */
  private record Entry(int first, int last, boolean name) { }

  /** Tokens. */
  private final ArrayList<Lexeme> tokens = new ArrayList<>();
  /** Reduction stack. */
  private final ArrayList<Entry> stack = new ArrayList<>();
  /** Shared context analysis. */
  private final XQueryAnalysis.Builder analysis = new XQueryAnalysis.Builder(tokens);
  /** Cancellation check. */
  private final BooleanSupplier obsolete;
  /** Previous token was a dollar sign. */
  private boolean dollar;

  /**
   * Constructor.
   * @param obsolete cancellation check
   */
  private XQueryColors(final BooleanSupplier obsolete) {
    this.obsolete = obsolete;
  }

  /**
   * Checks a leading comment without parsing the rest of a large document.
   * @param text text
   * @param pos caret
   * @return caret is inside leading comment trivia
   */
  static boolean leadingComment(final byte[] text, final int pos) {
    final int[] input = Token.string(text, 0, pos).codePoints().toArray();
    for(int p = 0; p < input.length;) {
      if(Token.ws(input[p])) {
        p++;
      } else if(p + 1 < input.length && input[p] == '(' && input[p + 1] == ':') {
        final XQueryAnalysis.Comment comment = comment(input, p);
        if(!comment.closed()) return true;
        p = comment.end();
      } else {
        break;
      }
    }
    return false;
  }

  /**
   * Retains whole spans in unchanged text in linear time in the text and span counts.
   * @param spans previous spans
   * @param before previous text
   * @param after current text
   * @return provisional spans, for painting only
   */
  static Span[] rebase(final Span[] spans, final byte[] before, final byte[] after) {
    final int mismatch = Arrays.mismatch(before, after);
    if(mismatch == -1) return spans;
    int suffix = 0;
    while(suffix < Math.min(before.length, after.length) - mismatch &&
        before[before.length - suffix - 1] == after[after.length - suffix - 1]) suffix++;
    final int end = before.length - suffix, delta = after.length - before.length;
    final ArrayList<Span> result = new ArrayList<>();
    for(final Span span : spans) {
      if(span.end <= mismatch) result.add(span);
      else if(span.start >= end) {
        result.add(new Span(span.start + delta, span.end + delta, span.kind));
      }
    }
    return result.toArray(Span[]::new);
  }

  /**
   * Analyzes colors and contexts in one parser pass.
   * @param text UTF-8 text
   * @param obsolete cancellation check
   * @return analysis, or {@code null} if superseded
   */
  static XQueryAnalysis analyze(final byte[] text, final BooleanSupplier obsolete) {
    if(obsolete.getAsBoolean()) return null;
    final int[] input = new int[Token.length(text)], offsets = new int[input.length + 1];
    for(int p = 0, c = 0; p < text.length; c++) {
      offsets[c] = p;
      input[c] = Token.cp(text, p);
      p += Token.cl(text, p);
    }
    offsets[input.length] = text.length;
    final XQueryColors colors = new XQueryColors(obsolete);
    final XQuerySyntaxParser parser = new XQuerySyntaxParser(input, colors);
    try {
      for(int from = 0;;) {
        if(obsolete.getAsBoolean()) return null;
        try {
          parser.parse_Module();
          colors.analysis.success(input.length);
          break;
        } catch(final ParseException ex) {
          final int begin = ex.getBegin();
          final int boundary = begin > 0 && begin < input.length && input[begin] == '{' &&
            input[begin - 1] == 'Q' ? begin - 1 : begin;
          final boolean literal = boundary < input.length && (input[boundary] == '<' ||
            input[boundary] == '`' || input[boundary] == 'Q' && boundary + 1 < input.length &&
            input[boundary + 1] == '{');
          colors.analysis.error(boundary, literal, begin == input.length);
          int end = ex.getEnd();
          final int last = colors.tokens.isEmpty() ? -1 : colors.tokens.getLast().sym;
          if(ex.getOffending() < 0 && (last == CDATA_OPEN || last == C_DATA_SECTION_CONTENTS)) {
            colors.token(C_DATA_SECTION_CONTENTS, begin, input.length);
            break;
          } else if(ex.getOffending() < 0 && begin + 1 < input.length &&
              input[begin] == '(' && input[begin + 1] == ':') {
            final XQueryAnalysis.Comment comment = comment(input, begin);
            colors.analysis.comment(comment, true);
            from = comment.end();
          } else if(ex.getOffending() < 0 && begin < input.length &&
              (input[begin] == '\'' || input[begin] == '"')) {
            end = stringEnd(input, begin);
            colors.token(STRING_LITERAL, begin, end);
            colors.analysis.literal(begin, end, false);
            from = end;
          } else if(begin > from) {
            from = begin;
          } else {
            if(ex.getOffending() >= 0) {
              final int sym = ofTerminal(ex.getOffending());
              colors.token(sym, begin, end);
              if(sym == STRING_LITERAL) colors.analysis.literal(begin, end, end == input.length);
            }
            from = Math.max(end, begin + 1);
          }
          if(from >= input.length) break;
          colors.analysis.restart(from);
          colors.analysis.occurrences.restart(from);
          parser.reset(0, from, from);
        }
      }
    } catch(final CancellationException ex) {
      return null;
    }

    final ArrayList<Span> spans = new ArrayList<>();
    int end = 0;
    for(final Lexeme token : colors.tokens) {
      if(token.begin < end) continue;
      end = comments(input, offsets, end, token.begin, spans, colors.analysis);
      if(token.begin < end) continue;
      end = token.end;
      if(token.kind != Kind.TXT && token.kind != Kind.NAM) {
        int start = offsets[token.begin];
        final int limit = offsets[end];
        if(token.sym == STRING_LITERAL) {
          for(int p = start; p < limit; p += Token.cl(text, p)) {
            if(text[p] != '&' || !SyntaxMarkup.reference(text, p)) continue;
            final int e = Token.indexOf(text, ';', p) + 1;
            if(e > limit) continue;
            add(spans, start, p, token.kind);
            add(spans, p, e, Kind.REF);
            start = e;
            p = e - 1;
          }
        }
        add(spans, start, limit, token.kind);
      }
    }
    comments(input, offsets, end, input.length, spans, colors.analysis);
    return colors.analysis.finish(text, offsets, spans.toArray(Span[]::new));
  }

  @Override
  public void reset(final int[] input) {
    stack.clear();
    analysis.occurrences.reset(input);
  }

  @Override
  public void terminal(final int id, final int begin, final int end) {
    if(obsolete.getAsBoolean()) throw new CancellationException();
    final int index = tokens.size();
    final int sym = ofTerminal(id);
    final Kind kind = token(sym, begin, end);
    analysis.terminal(sym, begin);
    analysis.occurrences.terminal(sym, begin, end);
    stack.add(new Entry(index, index, kind == Kind.NAM));
  }

  @Override
  public void nonterminal(final int id, final int begin, final int end, final int count) {
    final int sym = ofNonterminal(id), size = stack.size(), base = size - count;
    analysis.nonterminal(sym, begin, end);
    analysis.occurrences.nonterminal(sym, begin, end, count);
    final boolean name = sym == NCName || sym == QName || sym == EQName ||
      sym == UnreservedFunctionQName;
    final Kind role = switch(sym) {
      case ModuleDecl, NamespaceDecl, SchemaPrefix, ModuleImport -> Kind.PFX;
      case UnreservedFunctionEQName, FunctionDecl, MethodCall -> Kind.FNC;
      case TypeName, ItemTypeDecl, LabeledRecordTypeDecl -> Kind.TYP;
      case VarName, VarNameAndType, VarDecl -> Kind.VAR;
      case DirElemConstructor, CompElemConstructor, ElementName, CompNodeNCName, MarkedNCName ->
        Kind.ELM;
      case DirAttributeList, CompAttrConstructor, AttributeName, NameTest, Selector,
           FieldName, FieldNameAndType, KeySpecifier, JNodeType, OptionDecl,
           FTExtensionOption, DecimalFormatDecl, ProcessingInstructionNodeType -> Kind.ATR;
      case KeywordArgument -> Kind.VAR;
      case Annotation, Pragma -> Kind.ANN;
      case QNameLiteral -> Kind.REF;
      default -> null;
    };
    if(count == 1 && !name && role == null && sym != CDataSection && sym != DirPIConstructor) {
      return;
    }
    if(count == 0) {
      stack.add(new Entry(tokens.size(), tokens.size() - 1, false));
      return;
    }
    final int first = stack.get(base).first, last = stack.get(size - 1).last;
    for(int c = base; c < size; c++) {
      final Entry child = stack.get(c);
      if(sym == DirAttributeList && child.name) {
        analysis.attribute(tokens.get(child.first).begin, tokens.get(child.last).end);
      }
      if(role != null && child.name) {
        for(int t = child.first; t <= child.last; t++) tokens.get(t).kind = role;
      }
      if((sym == DirElemConstructor || sym == CDataSection || sym == DirPIConstructor) &&
          child.first == child.last && tag(tokens.get(child.first).sym)) {
        tokens.get(child.first).kind = Kind.TAG;
      }
    }
    if(name) {
      for(int t = first; t <= last; t++) {
        final Lexeme token = tokens.get(t);
        if(token.kind == Kind.KWD) token.kind = Kind.NAM;
      }
    }
    stack.subList(base, size).clear();
    stack.add(new Entry(first, last, name));
  }

  @Override
  public void ambiguity(final int begin, final int end) { }

  /**
   * Adds a terminal.
   * @param sym symbol
   * @param begin start
   * @param end end
   * @return kind
   */
  private Kind token(final int sym, final int begin, final int end) {
    Kind kind = switch(sym) {
      case STRING_LITERAL, QUOT_ATTR_CONTENT_CHAR, APOS_ATTR_CONTENT_CHAR, ESCAPE_APOS,
           ESCAPE_QUOT, QUOT, APOS, STRING_TEMPLATE_FIXED_PART, STRING_CONSTRUCTOR_CHARS,
           PRAGMA_CONTENTS, C_DATA_SECTION_CONTENTS, DIR_PI_CONTENTS, LBRACE2, RBRACE2,
           BACKTICK, STRING_CONSTRUCTOR_OPEN, STRING_CONSTRUCTOR_CLOSE ->
        Kind.STR;
      case INTEGER_LITERAL, DECIMAL_LITERAL, DOUBLE_LITERAL, HEX_INTEGER_LITERAL,
           BINARY_INTEGER_LITERAL -> Kind.NUM;
      case PREDEFINED_ENTITY_REF, CHAR_REF -> Kind.REF;
      case DIR_COMMENT_CONTENTS, XML_COMMENT_OPEN, XML_COMMENT_CLOSE -> Kind.CMT;
      case PRAGMA_OPEN, PRAGMA_CLOSE, PERCENT_SIGN -> Kind.ANN;
      case DOLLAR -> Kind.VAR;
      case WILDCARD -> Kind.OPR;
      case UNRESERVED_NC_NAME, NON_KEYWORD_Q_NAME, URI_QUALIFIED_NAME -> Kind.NAM;
      case S, ELEMENT_CONTENT_CHAR, EOF, LPAREN, RPAREN, LBRACE, RBRACE, LBRACKET, RBRACKET,
           COMMA, SEMICOLON, COLON -> Kind.TXT;
      default -> {
        final String name = symbol(sym);
        yield name.startsWith("'") && Character.isLetter(name.charAt(1)) || sym == PI_TARGET ?
          Kind.KWD : name.startsWith("'") ? Kind.OPR : Kind.TXT;
      }
    };
    if(dollar && kind != Kind.TXT) kind = Kind.VAR;
    dollar = sym == DOLLAR;
    tokens.add(new Lexeme(sym, begin, end, kind));
    return kind;
  }

  /**
   * Checks for a tag delimiter.
   * @param sym symbol
   * @return result
   */
  private static boolean tag(final int sym) {
    return switch(sym) {
      case LESS, GREATER, EMPTY_TAG_CLOSE, END_TAG_OPEN, CDATA_OPEN, CDATA_CLOSE,
           PI_OPEN, PI_CLOSE -> true;
      default -> false;
    };
  }

  /**
   * Finds the end of a string rejected by the lexer, or the end of the input.
   * @param input code points
   * @param begin opening quote
   * @return end
   */
  private static int stringEnd(final int[] input, final int begin) {
    for(int p = begin + 1; p < input.length; p++) {
      if(input[p] != input[begin]) continue;
      if(p + 1 == input.length || input[p + 1] != input[p]) return p + 1;
      p++;
    }
    return input.length;
  }

  /**
   * Collects comments in a gap between terminals.
   * @param input code points
   * @param offsets byte offsets
   * @param start start
   * @param end end
   * @param spans ranges
   * @param analysis context analysis
   * @return end of the gap or its last comment
   */
  private static int comments(final int[] input, final int[] offsets, final int start,
      final int end, final ArrayList<Span> spans, final XQueryAnalysis.Builder analysis) {
    int consumed = end;
    for(int p = start; p + 1 < end; p++) {
      if(input[p] != '(' || input[p + 1] != ':') continue;
      final int begin = p;
      final XQueryAnalysis.Comment comment = comment(input, begin);
      analysis.comment(comment, false);
      p = comment.end();
      add(spans, offsets[begin], offsets[p], Kind.CMT);
      consumed = p;
      p--;
    }
    return Math.max(end, consumed);
  }

  /**
   * Finds the end of a nested comment, or the end of the input.
   * @param input code points
   * @param begin comment opening
   * @return comment
   */
  private static XQueryAnalysis.Comment comment(final int[] input, final int begin) {
    int p = begin + 2, depth = 1;
    while(p < input.length && depth != 0) {
      if(p + 1 < input.length && input[p] == '(' && input[p + 1] == ':') {
        depth++;
        p += 2;
      } else if(p + 1 < input.length && input[p] == ':' && input[p + 1] == ')') {
        depth--;
        p += 2;
      } else {
        p++;
      }
    }
    return new XQueryAnalysis.Comment(begin, p, depth == 0);
  }

  /**
   * Adds a range, merging adjacent ranges of the same kind.
   * @param spans ranges
   * @param start start
   * @param end end
   * @param kind kind
   */
  private static void add(final ArrayList<Span> spans, final int start, final int end,
      final Kind kind) {
    if(start == end) return;
    final int size = spans.size();
    if(size != 0) {
      final Span last = spans.get(size - 1);
      if(last.end == start && last.kind == kind) {
        spans.set(size - 1, new Span(last.start, end, kind));
        return;
      }
    }
    spans.add(new Span(start, end, kind));
  }

  /**
   * Returns a display color.
   * @param kind token kind
   * @return color
   */
  static Color color(final Kind kind) {
    return switch(kind) {
      case VAR -> GUIConstants.green;
      case STR -> GUIConstants.middleGray;
      case NUM, REF, ATR -> GUIConstants.purple;
      case CMT -> GUIConstants.cyan;
      case KWD, FNC, TYP, PFX, ELM, ANN, TAG -> GUIConstants.blue;
      default -> GUIConstants.textColor;
    };
  }

  /** Parser terminal. */
  static final class Lexeme {
    /** Symbol. */
    final int sym;
    /** Start. */
    final int begin;
    /** End. */
    final int end;
    /** Kind. */
    Kind kind;

    /**
     * Constructor.
     * @param sym symbol
     * @param begin start
     * @param end end
     * @param kind kind
     */
    private Lexeme(final int sym, final int begin, final int end, final Kind kind) {
      this.sym = sym;
      this.begin = begin;
      this.end = end;
      this.kind = kind;
    }
  }
}
