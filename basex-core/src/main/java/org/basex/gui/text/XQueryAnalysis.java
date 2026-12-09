package org.basex.gui.text;

import static org.basex.gui.text.SyntaxMarkup.*;
import static org.basex.gui.text.SyntaxMarkup.CONTENT;
import static org.basex.gui.text.SyntaxXQuery.*;
import static org.basex.gui.text.SyntaxXQuery.COMMENT;
import static org.basex.query.parse.gen.Sym.*;
import static org.basex.util.Token.*;

import java.awt.*;
import java.util.*;
import java.util.function.*;

import org.basex.util.list.*;

/**
 * Parser-derived XQuery colors and contexts, indexed by UTF-8 byte offsets.
 *
 * @author BaseX Team, BSD License
 */
final class XQueryAnalysis {
  /** Unknown context after a parse error. */
  static final int UNKNOWN = -1;

  /**
   * Context starting at a byte boundary.
   * @param start byte offset
   * @param mode context
   */
  record Context(int start, int mode) { }

  /**
   * XQuery comment, before conversion to byte offsets.
   * @param start start
   * @param end end
   * @param closed closing delimiter was found
   */
  record Comment(int start, int end, boolean closed) { }

  /**
   * Parser terminal with byte offsets.
   * @param sym symbol
   * @param start start
   * @param end end
   * @param kind grammatical role
   */
  record Token(int sym, int start, int end, XQueryColors.Kind kind) { }

  /**
   * Grammar fact with byte offsets.
   * @param sym symbol
   * @param start start
   * @param end end
   */
  record Construct(int sym, int start, int end) { }

  /**
   * Direct-constructor start tag, up to its closing delimiter.
   * @param start opening angle bracket
   * @param nameEnd end of the element name
   * @param end start of the closing delimiter
   */
  record Tag(int start, int nameEnd, int end) { }

  /** Analyzed text, immutable while in use by the editor. */
  final byte[] text;
  /** Colors. */
  final XQueryColors.Span[] colors;
  /** Contexts at byte boundaries. */
  final Context[] contexts;
  /** Parser terminals. */
  final Token[] tokens;
  /** Grammar facts used by declarations and completion. */
  final Construct[] constructs;
  /** Navigation occurrences. */
  final XQueryOccurrences.Occurrence[] occurrences;
  /** Start tags, including those in incomplete constructors. */
  final Tag[] tags;
  /** Grammar-confirmed top-level restart boundaries. */
  final int[] boundaries;
  /** XQuery comments, in byte offsets. */
  final Comment[] comments;
  /** First parser error, or the end of the text. */
  final int error;
  /** Cached navigation resolver. */
  private volatile XQueryResolver resolver;
  /** Input was accepted without recovery. */
  final boolean complete;

  /**
   * Constructor.
   * @param text text
   * @param colors colors
   * @param contexts contexts
   * @param tokens tokens
   * @param constructs constructs
   * @param occurrences navigation occurrences
   * @param tags start tags
   * @param boundaries restart boundaries
   * @param comments comments
   * @param error first parser error
   * @param complete complete analysis
   */
  private XQueryAnalysis(final byte[] text, final XQueryColors.Span[] colors,
      final Context[] contexts, final Token[] tokens,
      final Construct[] constructs, final XQueryOccurrences.Occurrence[] occurrences,
      final Tag[] tags, final int[] boundaries,
      final Comment[] comments, final int error,
      final boolean complete) {
    this.text = text;
    this.colors = colors;
    this.contexts = contexts;
    this.tokens = tokens;
    this.constructs = constructs;
    this.occurrences = occurrences;
    this.tags = tags;
    this.boundaries = boundaries;
    this.comments = comments;
    this.error = error;
    this.complete = complete;
  }

  /**
   * Analyzes text and completes unfinished constructs for lexical context only.
   * @param text text
   * @param obsolete cancellation check
   * @return analysis, or {@code null}
   */
  static XQueryAnalysis parse(final byte[] text, final BooleanSupplier obsolete) {
    final XQueryAnalysis raw = XQueryColors.analyze(text, obsolete);
    if(raw == null || raw.complete) return raw;
    final byte[] closed = XQueryRecovery.complete(text, obsolete);
    if(obsolete.getAsBoolean()) return null;
    if(closed == null) {
      int from = 0;
      for(final Context ctx : raw.contexts) {
        if(ctx.mode == CODE && ctx.start > raw.error) from = ctx.start;
      }
      if(from == 0) return raw;
      final XQueryAnalysis tail = parse(substring(text, from), obsolete);
      return tail == null ? null : compose(text, false, raw.error, new Slice(raw, 0, from, 0),
        new Slice(tail, 0, tail.text.length, from)).colors(raw.colors);
    }
    final XQueryAnalysis parsed = XQueryColors.analyze(closed, obsolete);
    if(parsed == null) return null;
    final XQueryAnalysis clipped = compose(text, false, raw.error,
      new Slice(parsed, 0, text.length, 0));
    return clipped.colors(raw.colors);
  }

  /**
   * Retains original coloring when deriving tolerant contexts.
   * @param ranges colors
   * @return analysis
   */
  private XQueryAnalysis colors(final XQueryColors.Span[] ranges) {
    return new XQueryAnalysis(text, ranges, contexts, tokens, constructs, occurrences, tags,
      boundaries, comments, error, complete);
  }

  /**
   * Reparses a changed top-level fragment.
   * @param input current text
   * @param limit maximum changed fragment size
   * @return current analysis, or {@code null} if a background parse is needed
   */
  XQueryAnalysis update(final byte[] input, final int limit) {
    final int prefix = Arrays.mismatch(text, input);
    if(prefix == -1) return new XQueryAnalysis(input, colors, contexts, tokens,
      constructs, occurrences, tags, boundaries, comments, error, complete);
    int suffix = 0;
    final int oldLength = text.length, length = input.length;
    while(suffix < Math.min(oldLength, length) - prefix &&
        text[oldLength - suffix - 1] == input[length - suffix - 1]) suffix++;
    int from = 0, to = oldLength;
    for(final int boundary : boundaries) {
      if(boundary <= prefix) from = boundary;
      if(boundary >= oldLength - suffix) {
        to = boundary;
        break;
      }
    }
    final int end = to + length - oldLength;
    if(end < from || end - from > limit) return null;
    final byte[] fragment = substring(input, from, end);
    final XQueryAnalysis part = parse(fragment, () -> false);
    if(part == null) return null;
    // Unchanged suffix facts require a closed fragment.
    if(to < oldLength && (Arrays.binarySearch(part.boundaries, fragment.length) < 0 ||
        !part.complete && !XQueryRecovery.accepts(concat(fragment, token("\n()"))))) return null;
    return compose(input, false, Math.min(error, from + part.error),
      new Slice(this, 0, from, 0), new Slice(part, 0, fragment.length, from),
      new Slice(this, to, oldLength, end));
  }

  /**
   * Completes the prefix of the current declaration at a completion position.
   * @param pos position
   * @param limit maximum fragment size
   * @return completion analysis, or this analysis if recovery is unavailable
   */
  XQueryAnalysis prefix(final int pos, final int limit) {
    if(mode(pos) != UNKNOWN && (pos == 0 || mode(pos - 1) != UNKNOWN)) return this;
    int from = 0;
    for(final int boundary : boundaries) {
      if(boundary > pos) break;
      from = boundary;
    }
    if(pos - from > limit) return this;
    final XQueryAnalysis part = parse(substring(text, from, pos), () -> false);
    if(part == null || part.mode(part.text.length) == UNKNOWN) return this;
    final XQueryAnalysis merged = compose(text, false, error, new Slice(this, 0, from, 0),
      new Slice(part, 0, part.text.length, from), new Slice(this, pos, text.length, pos));
    final TreeMap<Integer, Integer> modes = new TreeMap<>();
    for(final Context ctx : merged.contexts) modes.put(ctx.start, ctx.mode);
    modes.put(pos, part.mode(part.text.length));
    if(pos < text.length) modes.put(pos + cl(text, pos), mode(pos + cl(text, pos)));
    return new XQueryAnalysis(text, colors, modes.entrySet().stream().map(entry ->
      new Context(entry.getKey(), entry.getValue())).toArray(Context[]::new),
      merged.tokens, merged.constructs, merged.occurrences, merged.tags, merged.boundaries,
      merged.comments, error, false);
  }

  /**
   * Source range and its destination offset.
   * @param data source
   * @param start start
   * @param end end
   * @param offset destination
   */
  private record Slice(XQueryAnalysis data, int start, int end, int offset) { }

  /**
   * Combines independently parsed top-level ranges.
   * @param text current text
   * @param complete complete analysis
   * @param error first error
   * @param slices ranges
   * @return analysis
   */
  private static XQueryAnalysis compose(final byte[] text, final boolean complete, final int error,
      final Slice... slices) {
    final ArrayList<XQueryColors.Span> colors = new ArrayList<>();
    final TreeMap<Integer, Integer> modes = new TreeMap<>();
    final ArrayList<Token> tokens = new ArrayList<>();
    final ArrayList<Construct> constructs = new ArrayList<>();
    final ArrayList<XQueryOccurrences.Occurrence> occurrences = new ArrayList<>();
    final ArrayList<Tag> tags = new ArrayList<>();
    final TreeSet<Integer> boundaries = new TreeSet<>();
    final ArrayList<Comment> comments = new ArrayList<>();
    for(final Slice slice : slices) {
      final XQueryAnalysis data = slice.data;
      final int start = slice.start, end = slice.end, shift = slice.offset - start;
      if(start == end) continue;
      modes.put(slice.offset, data.mode(start));
      for(final Context ctx : data.contexts) {
        if(ctx.start > start && ctx.start <= end) modes.put(ctx.start + shift, ctx.mode);
      }
      for(final XQueryColors.Span span : data.colors) {
        if(span.start() < end && span.end() > start) colors.add(new XQueryColors.Span(
          Math.max(start, span.start()) + shift, Math.min(end, span.end()) + shift, span.kind()));
      }
      for(final Token token : data.tokens) {
        if(token.start >= start && token.start < end) tokens.add(new Token(token.sym,
          token.start + shift, Math.min(end, token.end) + shift, token.kind));
      }
      for(final Construct node : data.constructs) {
        if(node.start >= start && node.start < end && (node.end <= end ||
            node.sym == SquareArrayConstructor || node.sym == Predicate || node.sym == FLWORExpr ||
            node.sym == DirElemConstructor)) {
          constructs.add(new Construct(node.sym, node.start + shift,
            Math.min(end, node.end) + shift));
        }
      }
      for(final XQueryOccurrences.Occurrence use : data.occurrences) {
        final XQueryOccurrences.Occurrence sliced = use.slice(start, end, shift);
        if(sliced != null) occurrences.add(sliced);
      }
      for(final Tag tag : data.tags) {
        if(tag.start >= start && tag.nameEnd <= end) tags.add(new Tag(
          tag.start + shift, tag.nameEnd + shift, Math.min(end, tag.end) + shift));
      }
      for(final int boundary : data.boundaries) {
        if(boundary >= start && boundary <= end) boundaries.add(boundary + shift);
      }
      for(final Comment comment : data.comments) {
        if(comment.start >= start && comment.start < end) comments.add(new Comment(
          comment.start + shift, Math.min(end, comment.end) + shift,
          comment.closed && comment.end <= end));
      }
    }
    modes.putIfAbsent(0, CODE);
    final Context[] contexts = modes.entrySet().stream().map(entry ->
      new Context(entry.getKey(), entry.getValue())).toArray(Context[]::new);
    return new XQueryAnalysis(text, colors.toArray(XQueryColors.Span[]::new), contexts,
      tokens.toArray(Token[]::new),
      constructs.toArray(Construct[]::new),
      occurrences.toArray(XQueryOccurrences.Occurrence[]::new), tags.toArray(Tag[]::new),
      boundaries.stream().mapToInt(Integer::intValue).toArray(), comments.toArray(Comment[]::new),
      error, complete);
  }

  /**
   * Returns the navigation index for this immutable analysis.
   * @return resolver
   */
  XQueryResolver resolver() {
    XQueryResolver result = resolver;
    if(result == null) resolver = result = new XQueryResolver(this);
    return result;
  }

  /**
   * Returns the context at a byte boundary.
   * @param pos position
   * @return context
   */
  int mode(final int pos) {
    return contexts[index(pos)].mode;
  }

  /**
   * Finds the first terminal ending after a byte boundary.
   * @param pos position
   * @return index
   */
  int tokenIndex(final int pos) {
    int lo = 0, hi = tokens.length;
    while(lo < hi) {
      final int mid = lo + hi >>> 1;
      if(tokens[mid].end <= pos) lo = mid + 1;
      else hi = mid;
    }
    return lo;
  }

  /**
   * Returns the terminal containing a byte position.
   * @param pos position
   * @return terminal, or {@code null}
   */
  Token at(final int pos) {
    final int t = tokenIndex(pos);
    return t < tokens.length && tokens[t].start <= pos ? tokens[t] : null;
  }

  /**
   * Returns the previous terminal, excluding explicit whitespace.
   * @param pos position
   * @return terminal, or {@code null}
   */
  Token previous(final int pos) {
    for(int t = tokenIndex(pos); t > 0;) {
      final Token token = tokens[--t];
      if(token.sym != S) return token;
    }
    return null;
  }

  /**
   * Returns the next terminal, excluding explicit whitespace.
   * @param pos position
   * @return terminal, or {@code null}
   */
  Token next(final int pos) {
    for(int t = tokenIndex(pos); t < tokens.length; t++) {
      final Token token = tokens[t];
      if(token.start >= pos && token.sym != S) return token;
    }
    return null;
  }

  /**
   * Finds a known grammar construct starting at a position.
   * @param sym symbol
   * @param pos position
   * @return construct, or {@code null}
   */
  Construct construct(final int sym, final int pos) {
    for(int c = constructIndex(pos); c < constructs.length && constructs[c].start == pos; c++) {
      final Construct node = constructs[c];
      if(node.sym == sym && known(node.start, node.end)) return node;
    }
    return null;
  }

  /**
   * Finds the first grammar construct starting at or after a byte boundary.
   * @param pos position
   * @return index
   */
  int constructIndex(final int pos) {
    int lo = 0, hi = constructs.length;
    while(lo < hi) {
      final int mid = lo + hi >>> 1;
      if(constructs[mid].start < pos) lo = mid + 1;
      else hi = mid;
    }
    return lo;
  }

  /**
   * Returns a known XQuery comment starting at a position.
   * @param pos position
   * @return comment, or {@code null}
   */
  Comment comment(final int pos) {
    int lo = 0, hi = comments.length;
    while(lo < hi) {
      final int mid = lo + hi >>> 1;
      if(comments[mid].start < pos) lo = mid + 1;
      else hi = mid;
    }
    if(lo == comments.length || comments[lo].start != pos) return null;
    final Comment comment = comments[lo];
    return mode(pos + 1) == COMMENT && known(pos, comment.end) ? comment : null;
  }

  /**
   * Checks if a range has known context on both sides.
   * @param start start
   * @param end end
   * @return result
   */
  boolean known(final int start, final int end) {
    for(int c = index(start); c < contexts.length; c++) {
      if(contexts[c].start > end) break;
      if(contexts[c].mode == UNKNOWN) return false;
    }
    return true;
  }

  /**
   * Finds the context at a byte boundary.
   * @param pos position
   * @return index
   */
  private int index(final int pos) {
    int lo = 0, hi = contexts.length;
    while(lo < hi) {
      final int mid = lo + hi >>> 1;
      if(contexts[mid].start <= pos) lo = mid + 1;
      else hi = mid;
    }
    return Math.max(0, lo - 1);
  }

  /**
   * Returns the color at a byte offset.
   * @param pos position
   * @param plain default color
   * @return color
   */
  Color color(final int pos, final Color plain) {
    final XQueryColors.Kind kind = kind(pos);
    return switch(kind) {
      case TXT, NAM, OPR -> plain;
      default -> XQueryColors.color(kind);
    };
  }

  /**
   * Returns the grammatical role retained for the original input.
   * @param pos byte offset
   * @return role
   */
  XQueryColors.Kind kind(final int pos) {
    int lo = 0, hi = colors.length;
    while(lo < hi) {
      final int mid = lo + hi >>> 1;
      if(colors[mid].end() <= pos) lo = mid + 1;
      else hi = mid;
    }
    return lo == colors.length || colors[lo].start() > pos ? XQueryColors.Kind.TXT :
      colors[lo].kind();
  }

  /** Collects lexical contexts from grammar terminals and reductions. */
  static final class Builder {
    /** Navigation collector. */
    final XQueryOccurrences.Builder occurrences = new XQueryOccurrences.Builder();
    /** Terminals. */
    private final ArrayList<XQueryColors.Lexeme> terminals;
    /** Reduced declaration and binding facts. */
    private final ArrayList<Construct> constructs = new ArrayList<>();
    /** Initial clauses awaiting their return clause, in code points. */
    private final TreeSet<Integer> clauses = new TreeSet<>();
    /** Most recently reduced return clause. */
    private int returned;
    /** Direct-constructor start tags. */
    private final TreeMap<Integer, Tag> tags = new TreeMap<>();
    /** Top-level separators, in code points. */
    private final IntList boundaries = new IntList();
    /** Constructor openings identified by reductions. */
    private final HashSet<Integer> elements = new HashSet<>();
    /** String interpolation openings identified by reductions. */
    private final HashSet<Integer> interpolations = new HashSet<>();
    /** Openings awaiting a complete grammar construct. */
    private final TreeSet<Integer> pending = new TreeSet<>();
    /** Known parser regions. */
    private final ArrayList<Region> regions = new ArrayList<>();
    /** Comments, kept separate from merged color spans. */
    private final TreeMap<Integer, Comment> comments = new TreeMap<>();
    /** Comment openings reached in known code during recovery. */
    private final HashSet<Integer> recoveredComments = new HashSet<>();
    /** Current restart position. */
    private int from;
    /** First terminal of the current attempt. */
    private int first;
    /** First grammar fact of the current attempt. */
    private int firstConstruct;
    /** Restart is in known code context. */
    private boolean safe = true;
    /** Parsing required recovery. */
    private boolean failed;
    /** First parser error. */
    private int error = -1;

    /**
     * Constructor.
     * @param terminals parser terminals
     */
    Builder(final ArrayList<XQueryColors.Lexeme> terminals) {
      this.terminals = terminals;
    }

    /**
     * Records a possible literal opening.
     * @param sym symbol
     * @param start start
     */
    void terminal(final int sym, final int start) {
      switch(sym) {
        case LESS, BACKTICK, STRING_CONSTRUCTOR_OPEN, PRAGMA_OPEN, PI_OPEN, CDATA_OPEN,
             XML_COMMENT_OPEN -> pending.add(start);
        default -> { }
      }
    }

    /**
     * Records completed grammar constructs.
     * @param sym symbol
     * @param start start
     * @param end end
     */
    void nonterminal(final int sym, final int start, final int end) {
      if(sym == Separator) boundaries.add(end);
      if(sym == ForClause || sym == LetClause) clauses.add(start);
      else if(sym == ReturnClause) returned = start;
      else if(sym == FLWORExpr) {
        // A clause continues until its own return keyword.
        final NavigableSet<Integer> initial = clauses.subSet(start, true, end, false);
        for(final int pos : initial) constructs.add(new Construct(FLWORExpr, pos, returned));
        initial.clear();
      }
      switch(sym) {
        case VarName, VarNameAndType, TypeDeclaration, DirAttributeValue, BoundarySpaceDecl,
             ParamWithDefault, LabeledFieldDecl, SquareArrayConstructor, Predicate,
             WindowStartCondition, WindowEndCondition, ModuleImport, VersionDecl,
             FunctionDecl, VarDecl, LabeledRecordTypeDecl, ItemTypeDecl, Annotation,
             FieldNameAndType, NamespaceDecl, DefaultNamespaceDecl, ModuleDecl, SchemaImport,
             BaseURIDecl,
             DirElemConstructor ->
          constructs.add(new Construct(sym, start, end));
        default -> { }
      }
      if(sym == DirElemConstructor) {
        elements.add(start);
      } else if(sym == StringInterpolation) {
        interpolations.add(start);
      } else if(sym == DirAttributeList) {
        for(int t = terminals.size() - 1; t >= 0; t--) {
          final XQueryColors.Lexeme token = terminals.get(t);
          if(token.begin >= start) continue;
          if(token.sym == LESS) {
            elements.add(token.begin);
            tags.put(token.begin, new Tag(token.begin, start, end));
          }
          if(token.sym == LESS || token.sym == GREATER) break;
        }
      }
      if(sym == ExprSingle || sym == DirElemConstructor || sym == StringConstructor ||
          sym == StringTemplate || sym == Pragma || sym == CDataSection ||
          sym == DirCommentConstructor || sym == DirPIConstructor) {
        pending.subSet(start, true, end, false).clear();
      }
    }

    /**
     * Records a direct attribute name.
     * @param start start
     * @param end end
     */
    void attribute(final int start, final int end) {
      constructs.add(new Construct(AttributeName, start, end));
    }

    /**
     * Records uncertainty after an error.
     * @param pos position
     * @param literal error may start an unreported literal
     * @param eof error at end of input
     */
    void error(final int pos, final boolean literal, final boolean eof) {
      // Failed restarts cannot establish array versus predicate context.
      if(failed) constructs.subList(firstConstruct, constructs.size()).removeIf(node ->
        node.sym == SquareArrayConstructor || node.sym == Predicate);
      if(!failed) error = pos;
      failed = true;
      if(safe) {
        final int end = pending.isEmpty() ? pos : Math.min(pos, pending.first());
        safe = pending.isEmpty() && !literal;
        regions.add(new Region(from, end, first, terminals.size(), safe && eof));
      }
    }

    /**
     * Records a parser restart.
     * @param pos position
     */
    void restart(final int pos) {
      from = pos;
      first = terminals.size();
      firstConstruct = constructs.size();
      pending.clear();
    }

    /**
     * Records a successful parser attempt.
     * @param end end of input
     */
    void success(final int end) {
      if(safe) regions.add(new Region(from, end, first, terminals.size(), true));
    }

    /**
     * Preserves the lexical context of a string skipped by recovery.
     * @param start start
     * @param end end
     * @param eof end boundary is known
     */
    void literal(final int start, final int end, final boolean eof) {
      if(safe) regions.add(new Region(start, end, terminals.size() - 1, terminals.size(), eof));
    }

    /**
     * Records the exact boundaries of a comment.
     * @param comment comment
     * @param recovery comment skipped by recovery
     */
    void comment(final Comment comment, final boolean recovery) {
      comments.putIfAbsent(comment.start, comment);
      if(recovery && safe) recoveredComments.add(comment.start);
    }

    /**
     * Builds contexts at the boundaries of lexical constructs.
     * @param text text
     * @param offsets byte offsets
     * @param colors colors
     * @return analysis
     */
    XQueryAnalysis finish(final byte[] text, final int[] offsets,
        final XQueryColors.Span[] colors) {
      final TreeMap<Integer, Integer> changes = new TreeMap<>();
      final ArrayDeque<Integer> stack = new ArrayDeque<>();
      changes.put(0, UNKNOWN);
      for(final Region region : regions) {
        stack.clear();
        changes.put(offsets[region.start], CODE);
        int mode = CODE, end = offsets[region.start];
        for(final XQueryColors.Lexeme token : terminals.subList(region.first, region.last)) {
          if(token.begin >= region.end) break;
          final int start = offsets[token.begin], limit = offsets[token.end], sym = token.sym;
          if(start < end || start == limit || token.end > region.end) continue;
          end = limit;
          int opening = UNKNOWN, close = limit;
          boolean closing = false;
          switch(sym) {
            case LESS -> {
              if(elements.contains(token.begin)) opening = TAG;
            }
            case END_TAG_OPEN -> mode = ETAG;
            case GREATER -> {
              if(mode == TAG) mode = CONTENT;
              else if(mode == ETAG) closing = true;
            }
            case EMPTY_TAG_CLOSE -> closing = true;
            case QUOT, APOS -> {
              if(mode == TAG) opening = sym == QUOT ? ATTR_D : ATTR_S;
              else closing = mode == ATTR_D || mode == ATTR_S;
            }
            case LBRACE -> {
              if(!interpolations.contains(token.begin - 1)) opening = CODE;
            }
            case RBRACE -> closing = mode == CODE;
            case BACKTICK -> {
              if(interpolations.contains(token.begin)) opening = CODE;
              else if(mode == CODE) opening = TEMPLATE;
              else closing = mode == TEMPLATE;
            }
            case STRING_CONSTRUCTOR_OPEN -> opening = CONSTRUCTOR;
            case STRING_CONSTRUCTOR_CLOSE -> closing = true;
            case CDATA_OPEN -> opening = CDATA;
            case XML_COMMENT_OPEN -> opening = XMLCOMMENT;
            case PI_OPEN -> opening = XMLPI;
            case PRAGMA_OPEN -> opening = PRAGMA;
            case CDATA_CLOSE, XML_COMMENT_CLOSE, PI_CLOSE, PRAGMA_CLOSE -> closing = true;
            case STRING_LITERAL -> {
              changes.put(start + cl(text, start), text[start] == '"' ? STRING_D : STRING_S);
            }
            case URI_QUALIFIED_NAME -> {
              final int brace = indexOf(text, '}', start);
              if(brace != -1 && brace < limit) {
                changes.put(start + 1, EQNAME);
                changes.put(brace + 1, mode);
              }
            }
            default -> { }
          }
          if(opening != UNKNOWN) {
            stack.push(mode);
            mode = opening;
            close = start + cl(text, start);
          } else if(closing) {
            mode = stack.isEmpty() ? CODE : stack.pop();
          } else if(sym == END_TAG_OPEN) {
            close = start + cl(text, start);
          }
          if(changes.lastEntry().getValue() != mode) changes.put(close, mode);
        }
        if(!region.eof) changes.put(offsets[region.end], UNKNOWN);
      }
      for(final Comment comment : comments.values()) {
        final int start = offsets[comment.start], limit = offsets[comment.end];
        final boolean recovered = recoveredComments.contains(comment.start);
        if(!recovered && changes.floorEntry(start).getValue() != CODE) continue;
        final int after = comment.closed && limit == text.length ? CODE :
          changes.floorEntry(limit).getValue();
        changes.subMap(start + 1, true, limit, false).clear();
        if(recovered) changes.put(start, CODE);
        changes.put(start + 1, COMMENT);
        changes.put(limit, comment.closed ? after : COMMENT);
      }
      final ArrayList<Context> contexts = new ArrayList<>();
      int previous = UNKNOWN;
      for(final Map.Entry<Integer, Integer> change : changes.entrySet()) {
        if(change.getValue() == previous && !contexts.isEmpty()) continue;
        previous = change.getValue();
        contexts.add(new Context(change.getKey(), previous));
      }
      final ArrayList<Token> ordered = new ArrayList<>();
      int consumed = 0;
      for(final XQueryColors.Lexeme token : terminals) {
        if(token.begin < consumed || token.begin == token.end) continue;
        ordered.add(new Token(token.sym, offsets[token.begin], offsets[token.end], token.kind));
        consumed = token.end;
      }
      final Token[] tokens = ordered.toArray(Token[]::new);
      final Construct[] facts = constructs.stream().map(node -> new Construct(node.sym,
        offsets[node.start], offsets[node.end])).
        sorted(Comparator.comparingInt(Construct::start)).toArray(Construct[]::new);
      final Tag[] heads = tags.values().stream().map(tag -> new Tag(offsets[tag.start],
        offsets[tag.nameEnd], offsets[tag.end])).toArray(Tag[]::new);
      final TreeSet<Integer> cuts = new TreeSet<>();
      cuts.add(0);
      for(final int boundary : boundaries.toArray()) {
        if(changes.floorEntry(offsets[boundary]).getValue() == CODE) cuts.add(offsets[boundary]);
      }
      final Comment[] remarks = comments.values().stream().map(comment -> new Comment(
        offsets[comment.start], offsets[comment.end], comment.closed)).toArray(Comment[]::new);
      int terminal = 0, last = 0;
      for(final Comment comment : remarks) {
        while(terminal < tokens.length && tokens[terminal].end <= comment.start) {
          if(tokens[terminal].sym != S) last = tokens[terminal].end;
          terminal++;
        }
        if(cuts.contains(last)) {
          cuts.add(comment.start);
          if(comment.closed) cuts.add(comment.end);
        }
      }
      return new XQueryAnalysis(text, colors, contexts.toArray(Context[]::new), tokens,
        facts, occurrences.finish(offsets), heads,
        cuts.stream().mapToInt(Integer::intValue).toArray(), remarks,
        error == -1 ? text.length : offsets[error], !failed);
    }

    /**
     * Parser region with a known initial code context.
     * @param start start
     * @param end end
     * @param first first terminal
     * @param last terminal limit
     * @param eof end boundary is known
     */
    private record Region(int start, int end, int first, int last, boolean eof) { }
  }
}
