package org.basex.gui.text;

import static org.basex.util.Token.*;

import java.util.*;

import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Code formatter: indents lines by their bracket nesting, collapses whitespace, and wraps
 * expressions that exceed the line margin.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class Formatter {
  /** Length of an expression that spans several lines. */
  private static final int MULTILINE = -1;
  /** Character that separates the operands of a list (JSON: no colon). */
  private static final int LIST_SEPARATOR = ',';

  /**
   * State of a bracketed expression that is currently open.
   * @param broken expression is placed on several lines
   * @param separated operands of the expression are placed on separate lines
   * @param spans operands of the expression span several lines
   * @param indent indentation of the line with the opening bracket
   * @param inline expression is enclosed in a string or an attribute value
   * @param indents indentations of the lines before the opening bracket
   */
  private record Bracket(boolean broken, boolean separated, boolean spans, Syntax.Indent indent,
      boolean inline, TreeMap<Integer, Syntax.Indent> indents) { }

  /**
   * State of an element that is currently open.
   * @param mixed content of the element contains text
   * @param level nesting depth of the enclosing content
   * @param indent indentation of the line with the start tag
   * @param indents indentations of the lines before the start tag
   */
  private record Element(boolean mixed, int level, Syntax.Indent indent,
      TreeMap<Integer, Syntax.Indent> indents) { }

  /**
   * Comment that starts a line and has been moved.
   * @param start start of the line in the text
   * @param length length of the original indentation
   * @param line start of the line in the formatted text
   * @param indent length of the new indentation
   */
  private record Comment(int start, int length, int line, int indent) { }

  /** Syntax highlighter: supplies the modes of the formatted text. */
  private final Syntax syntax;
  /** Separators: preceded by no space, followed by a single space. */
  private final String separators;
  /** Brackets of lists: if a list is broken, its operands are placed on separate lines. */
  private final String lists;
  /** Indentation of a single level. */
  private final byte[] spaces;
  /** Line margin ({@code 0}: expressions will not be wrapped). */
  private final int margin;
  /** Formatted text. */
  private final TokenBuilder tb = new TokenBuilder();

  /** Indentation of the first line: it is retained if a text fragment is formatted. */
  private byte[] base = EMPTY;
  /** Start of the current line in the formatted text. */
  private int line;
  /** Position of the first character of the current line in the text ({@code -1}: none). */
  private int first = -1;
  /** Nesting depth of the brackets. */
  private int level;
  /** Indicates if a line break must be inserted before the next character. */
  private boolean wrap;
  /** Indicates if the current line contains comments only. */
  private boolean comment;
  /** Start of the whitespace that precedes the current character ({@code -1}: none). */
  private int wsStart = -1;
  /** Number of line breaks in that whitespace. */
  private int wsLines;
  /** Indicates if that whitespace occurs in element content. */
  private boolean wsContent;
  /** Indicates if that content is mixed. */
  private boolean wsMixed;
  /** Last character that was not whitespace. */
  private int lastChar;
  /** Indicates if the last character that was not whitespace was code. */
  private boolean lastCode;
  /** Indicates if the last non-whitespace character closed a tag or an enclosed expression. */
  private boolean lastContent;
  /** Indicates if boundary whitespace may be indented. */
  private boolean boundary;
  /** Indentations of the previous lines in the current bracket, and where they start to apply. */
  private TreeMap<Integer, Syntax.Indent> indents = new TreeMap<>();
  /** Comment that starts a line and has been moved ({@code null}: none). */
  private Comment moved;

  /**
   * Constructor.
   * @param syntax syntax highlighter
   * @param spaces indentation of a single level
   * @param margin line margin ({@code 0}: expressions will not be wrapped)
   */
  Formatter(final Syntax syntax, final byte[] spaces, final int margin) {
    this.syntax = syntax;
    this.spaces = spaces;
    this.margin = margin;
    separators = syntax.separators();
    lists = syntax.lists();
  }

  /**
   * Formats a range of the specified text.
   * @param text text
   * @param start start of the range
   * @param end end of the range
   * @return formatted range
   */
  byte[] format(final byte[] text, final int start, final int end) {
    final BoolList direct = new BoolList();
    final IntList segments = new IntList();
    final IntList lengths = lengths(text, start, end, direct, segments);
    base = base(text, start, end);
    boundary = syntax.boundarySpace(text);
    final BoolList mixed = mixed(text);
    syntax.reset();

    final ArrayDeque<Bracket> brackets = new ArrayDeque<>();
    final ArrayDeque<Element> elements = new ArrayDeque<>();
    elements.push(new Element(mixed.get(0), 0, Syntax.Indent.NONE, indents));
    int index = 0, element = 0, eol = -1;
    // the preceding text supplies the mode and the open elements
    for(int p = 0; p < start;) {
      final int cl = cl(text, p);
      syntax.color(text, p, p + cl);
      if(boundary) {
        if(syntax.elementOpen(text, p)) {
          elements.push(new Element(mixed.get(++element), 0, Syntax.Indent.NONE, indents));
        } else if(syntax.elementClose() && elements.size() > 1) {
          elements.pop();
        }
      }
      p += cl;
    }
    for(int p = start; p < end;) {
      final int cl = cl(text, p), ch = cp(text, p);
      syntax.color(text, p, p + cl);
      if(syntax.codeBefore()) moved = null;

      // whitespace in code and in element content: discarded, replaced by a line break, or adopted
      final boolean code = syntax.code(), content = syntax.content();
      if(ws(ch) && (code || content)) {
        if(wsStart == -1) {
          wsStart = p;
          wsContent = content;
          wsMixed = elements.peek().mixed();
        }
        if(ch == '\n') wsLines++;
        p += cl;
        continue;
      }

      // closing bracket or end tag: leave the current level
      boolean brk = false;
      Syntax.Indent close = null;
      if(closing(ch) && !brackets.isEmpty()) {
        // the closing bracket is indented like the line that contains the opening one
        final Bracket bracket = brackets.pop();
        brk = bracket.broken();
        close = bracket.indent();
        indents = bracket.indents();
        if(brk) level = Math.max(0, level - 1 - close.extra());
      } else if(boundary && syntax.elementClose() && elements.size() > 1) {
        // the end tag and the rest of the enclosing content are indented like the start tag
        final Element elem = elements.pop();
        level = elem.level();
        close = elem.indent();
        indents = elem.indents();
      }
      whitespace(text, p, brk, close, ch);

      // the expression continues after the closing bracket: restore the state of its first line
      if(close != null) indents.put(p, close);

      // opening bracket or start tag: enter a new level
      final int column = tb.size() - line;
      add(text, p, p + cl);
      if(ch == '\n' && moved != null) {
        // skip the characters that have been replaced
        for(int s = commentIndent(text, p + cl, end); s > 0; s--) syntax.color(text, ++p, p + 1);
      }
      if(opening(ch)) {
        // the body of a declaration is not affected by the indentation of the header
        if(syntax.body(text, p)) indents.put(p + cl, Syntax.Indent.NONE);
        // an expression is broken if its own operands span several lines, or if its line is too
        // long; expressions in strings and attribute values and short expressions are not wrapped
        final boolean known = index < lengths.size(), spans = known && direct.get(index);
        final int length = known ? lengths.get(index) : 0;
        final boolean inline = !brackets.isEmpty() && brackets.peek().inline() ||
          !syntax.codeBefore() && !syntax.content(syntax.modeBefore());
        wrap = (spans || margin > 0 && length != 0 && !inline &&
          (length == MULTILINE || length >= margin / 4) && column + segments.get(index) > margin) &&
          syntax.wrappable(text, p, spans);
        index++;
        brackets.push(new Bracket(wrap, wrap && lists.indexOf(ch) != -1, spans, lastIndent(),
          inline, indents));
        // the indentation of the line with the opening bracket is adopted by the enclosed lines
        if(wrap) {
          level += 1 + lastIndent().extra();
          indents = new TreeMap<>();
        }
      } else if(ch == LIST_SEPARATOR && code && !brackets.isEmpty() &&
          brackets.peek().separated()) {
        // lines with several operands are retained if they fit into the margin
        if(eol < p) eol = TextEditor.eol(text, p);
        wrap = syntax.separates(text, p, brackets.peek().spans() &&
          (margin == 0 || tb.size() - line + eol - p <= margin));
      } else if(boundary && syntax.elementOpen(text, p)) {
        // the content of an element is only indented if it starts in the next line
        elements.push(new Element(mixed.get(++element), level, lastIndent(), indents));
        if(Syntax.newline(text, p + cl)) {
          level += 1 + lastIndent().extra();
          indents = new TreeMap<>();
        }
      }
      lastChar = ch;
      lastCode = code;
      lastContent = syntax.contentStart();
      p += cl;
    }

    // trailing whitespace: retain line breaks, discard spaces (unless they separate other text)
    if(end < text.length && wsStart != -1 && (wsContent || wsLines == 0 && !ws(text[end]))) {
      add(text, wsStart, end);
    } else {
      lineBreaks(wsLines);
    }
    return tb.finish();
  }

  /**
   * Returns the lengths of all bracketed expressions, in the order of their opening brackets.
   * @param text text
   * @param start start of the range
   * @param end end of the range
   * @param direct assigns for every expression if its own operands are followed by a line break
   * @param segments assigns for every expression the length of the rest of its line, which ends
   *   with a line break, the enclosing expression or an operand separator
   * @return lengths ({@link #MULTILINE}, or {@code 0} if the bracket has no counterpart)
   */
  private IntList lengths(final byte[] text, final int start, final int end,
      final BoolList direct, final IntList segments) {
    syntax.scan(text, start);

    // stack: indexes of the lengths, and positions of the opening brackets
    final IntList lengths = new IntList(), indexes = new IntList(), positions = new IntList();
    // expressions whose line has not ended yet: indexes, nesting depths, positions
    final IntList open = new IntList(), depths = new IntList(), starts = new IntList();
    int pending = -1;
    boolean spans = false;
    for(int p = start; p < end;) {
      final int cl = cl(text, p), ch = cp(text, p);
      syntax.color(text, p, p + cl);
      final boolean closes = closing(ch) && !indexes.isEmpty(), code = syntax.code();
      // end of a line: the lines of the expressions at the same or a deeper nesting depth end
      final int depth = indexes.size();
      if(ch == '\n' || code && (closes || separators.indexOf(ch) != -1 && depth > 0 &&
          lists.indexOf(text[positions.peek()]) != -1)) {
        // the nesting depths of the stack never decrease
        while(!open.isEmpty() && (ch == '\n' || depths.peek() >= depth)) {
          depths.pop();
          final int index = open.pop(), pos = starts.pop();
          segments.set(index, p - pos);
        }
      }
      if(ch == '\n' && code) {
        if(pending == -1) spans = depth > 0 && lengths.get(indexes.peek()) == MULTILINE;
        for(int i = indexes.size() - 1; i >= 0; i--) lengths.set(indexes.get(i), MULTILINE);
        // a line break in a tag is nested in a constructor: it breaks no enclosing expression
        if(!indexes.isEmpty() && !syntax.tag()) pending = indexes.peek();
      } else if(!ws(ch)) {
        // a line break that is only followed by the closing bracket separates no operands, unless
        // they already span lines
        if(pending != -1) {
          if(!closes || indexes.peek() != pending || spans) direct.set(pending, true);
          pending = -1;
        }
        if(opening(ch)) {
          open.add(lengths.size());
          depths.add(depth);
          starts.add(p);
          segments.add(end - p);
          indexes.add(lengths.size());
          positions.add(p);
          lengths.add(0);
          direct.add(false);
        } else if(closes) {
          final int index = indexes.pop(), pos = positions.pop();
          if(lengths.get(index) != MULTILINE) lengths.set(index, p - pos);
        }
      }
      p += cl;
    }
    return lengths;
  }

  /**
   * Assigns for the document and all its elements if their direct content contains text.
   * @param text text
   * @return flags, in the order of the start tags (the first entry refers to the document)
   */
  private BoolList mixed(final byte[] text) {
    // the whitespace of mixed content is significant, including the whitespace between its tags
    final BoolList mixed = new BoolList().add(false);
    if(!boundary) return mixed;

    syntax.reset();
    final IntList indexes = new IntList().add(0);
    for(int p = 0, tl = text.length; p < tl;) {
      final int cl = cl(text, p);
      syntax.color(text, p, p + cl);
      if(syntax.elementOpen(text, p)) {
        indexes.add(mixed.size());
        mixed.add(false);
      } else if(syntax.elementClose()) {
        if(indexes.size() > 1) indexes.pop();
      } else if(syntax.content() && !ws(cp(text, p))) {
        mixed.set(indexes.peek(), true);
      }
      p += cl;
    }
    return mixed;
  }

  /**
   * Checks if a character opens a bracketed expression in code.
   * @param ch character
   * @return result of check
   */
  private boolean opening(final int ch) {
    return Syntax.OPENING.indexOf(ch) != -1 && syntax.codeAfter();
  }

  /**
   * Checks if a character closes a bracketed expression in code.
   * @param ch character
   * @return result of check
   */
  private boolean closing(final int ch) {
    return Syntax.CLOSING.indexOf(ch) != -1 && syntax.codeBefore();
  }

  /**
   * Adds the whitespace that precedes a character.
   * @param text text
   * @param end end of the whitespace
   * @param brk enforce a line break (the character closes a wrapped expression)
   * @param close indentation of the line with the opening bracket or start tag if the character
   *   closes an expression or element ({@code null} if it does not)
   * @param ch character that follows the whitespace
   */
  private void whitespace(final byte[] text, final int end, final boolean brk,
      final Syntax.Indent close, final int ch) {
    final int ln = line;
    if(wsContent) {
      // boundary whitespace is indented if it spans lines; other text is adopted unchanged
      if(boundary && !wsMixed && wsLines > 0 && lastContent && syntax.contentEnd()) {
        lineBreaks(wsLines);
        indent(close != null ? close.extra() : 0);
        indents.put(end, Syntax.Indent.NONE);
      } else if(wsStart != -1) {
        add(text, wsStart, end);
        // the indentation of mixed content is the reference for its nested lines, but not its last
        if(wsMixed && wsLines > 0 && !syntax.elementClose()) {
          level = levels(text, wsStart, end);
          indents.put(end, Syntax.Indent.NONE);
        }
      }
    } else if(wsLines > 0 && !(lastCode && syntax.body(text, end))) {
      // the brace of a declaration body is moved to the header, unless a comment precedes
      // a line with comments is transparent: it is indented like the next line of code
      final int next = close == null ? syntax.next(text, end) : end;
      comment = next != end && (TextEditor.eol(text, end) < next || next == text.length);
      int lines = 0;
      for(int p = next - 1; p >= end && ws(text[p]); p--) if(text[p] == '\n') lines++;
      // comments belong to a section, unless they are followed by an empty line
      lineBreaks(lines < 2 && syntax.section(text, end) ? 2 : wsLines);
      if(lines == 0) lines = wsLines;
      // the indentation rules of the syntax are only applied if the line closes no expression
      final Syntax.Indent ind = close != null ? close :
        syntax.indent(text, next, first, lines, indents);
      indent(ind.extra());
      // the attributes of a tag are indented, but the line with the tag name stays the reference
      if(!syntax.tag() && !comment) indents.put(end, ind);
      // the further lines of a comment are moved along with its first line
      if(next != end) {
        final int bol = TextEditor.bol(text, end), length = end - bol, size = tb.size() - line;
        if(length != size) moved = new Comment(bol, length, line, size);
      }
    } else if(wrap || brk) {
      // line breaks are only inserted if the character is not the first one of a line
      if(tb.size() > line) {
        add('\n');
        indent(brk ? close.extra() : 0);
      }
    } else if(tb.isEmpty()) {
      // indentation of the first line: it is retained, but it may start a clause
      if(wsStart != -1) add(text, wsStart, end);
      indents.put(end, syntax.indent(text, end, -1, 0, indents));
      first = end;
    } else if(!empty(ch) && separators.indexOf(ch) == -1) {
      // whitespace is collapsed, and a single space is added after a separator
      final int spcs = wsStart != -1 ? end - wsStart :
        lastCode && separators.indexOf(lastChar) != -1 ? 1 : 0;
      tb.repeat(' ', syntax.spaces(text, end, spcs));
    }
    if(line != ln && !comment) first = end;
    wrap = false;
    wsStart = -1;
    wsLines = 0;
    wsContent = false;
    wsMixed = false;
  }

  /**
   * Returns the indentation of the last line.
   * @return indentation
   */
  private Syntax.Indent lastIndent() {
    return Syntax.Indent.last(indents);
  }

  /**
   * Indents a further line of a moved comment relative to its first line.
   * @param text text
   * @param start start of the line
   * @param end end of the formatted range
   * @return number of characters of the original indentation that have been replaced
   */
  private int commentIndent(final byte[] text, final int start, final int end) {
    int p = start;
    while(p < end && (text[p] == ' ' || text[p] == '\t')) p++;
    if(p == end || text[p] == '\n') return 0;

    // lines that are indented with other characters are not moved
    final int old = Math.min(p - start, moved.length);
    if(!Arrays.equals(text, start, start + old, text, moved.start, moved.start + old)) return 0;
    for(int c = 0; c < moved.indent - moved.length + old; c++) add(tb.get(moved.line + c));
    return old;
  }

  /**
   * Checks if a character closes the bracket that was opened by the last one.
   * @param ch character
   * @return result of check
   */
  private boolean empty(final int ch) {
    final int opening = Syntax.OPENING.indexOf(lastChar);
    return opening != -1 && Syntax.CLOSING.indexOf(ch) == opening;
  }

  /**
   * Adds line breaks; at most one empty line is retained.
   * @param count number of line breaks
   */
  private void lineBreaks(final int count) {
    for(int c = Math.min(count, 2); c > 0; c--) add('\n');
  }

  /**
   * Indents the current line.
   * @param extra additional levels
   */
  private void indent(final int extra) {
    add(base, 0, base.length);
    for(int l = level + extra; l > 0; l--) add(spaces, 0, spaces.length);
  }

  /**
   * Returns the number of indentation levels of the last line of the specified whitespace.
   * @param text text
   * @param start start of the whitespace
   * @param end end of the whitespace
   * @return levels
   */
  private int levels(final byte[] text, final int start, final int end) {
    return (end - Math.max(start, TextEditor.bol(text, end))) / spaces.length;
  }

  /**
   * Returns the indentation of the first line of a text.
   * @param text text
   * @param start start of the range
   * @param end end of the range
   * @return indentation
   */
  private static byte[] base(final byte[] text, final int start, final int end) {
    int p = start;
    while(p < end && (text[p] == ' ' || text[p] == '\t')) p++;
    return p < end && text[p] != '\n' ? substring(text, start, p) : EMPTY;
  }

  /**
   * Adds a character.
   * @param ch character
   */
  private void add(final int ch) {
    tb.addByte((byte) ch);
    if(ch == '\n') line = tb.size();
  }

  /**
   * Adds a range of characters.
   * @param text text
   * @param start start position
   * @param end end position
   */
  private void add(final byte[] text, final int start, final int end) {
    for(int p = start; p < end; p++) add(text[p]);
  }
}
