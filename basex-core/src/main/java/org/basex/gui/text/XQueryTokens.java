package org.basex.gui.text;

import static org.basex.util.Token.*;

import java.util.*;

import org.basex.query.edit.*;
import org.basex.query.parse.*;
import org.basex.query.util.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * Highlighting of an XQuery text: assigns a mode to every position and a color to every character.
 * All information is derived from the syntax tree.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class XQueryTokens {
  /** Mode: code. */
  static final int CODE = SyntaxMarkup.MODES;
  /** Mode: comment. */
  static final int COMMENT = SyntaxMarkup.MODES + 1;
  /** Mode: other characters (strings, templates, URIs, pragmas, XML comments, CDATA). */
  static final int LITERAL = SyntaxMarkup.MODES + 2;

  /** Color: default. */
  static final int PLAIN = 0;
  /** Color: keywords, built-in functions, tags. */
  static final int BLUE = 1;
  /** Color: variables. */
  static final int GREEN = 2;
  /** Color: numbers, references, attribute names. */
  static final int PURPLE = 3;
  /** Color: comments. */
  static final int CYAN = 4;
  /** Color: strings. */
  static final int GRAY = 5;

  /** Reserved words and type names. */
  private static final HashSet<String> KEYWORDS = new HashSet<>();

  // initialize keywords
  static {
    for(final Keyword keyword : Keyword.values()) KEYWORDS.add(keyword.string);
    for(final BasicType type : BasicType.values()) KEYWORDS.add(string(type.qname().prefixId()));
  }

  /** Text. */
  final byte[] text;
  /** Syntax tree (can be {@code null}). */
  private final SyntaxTree tree;
  /** Modes of the positions between two characters. */
  private final byte[] modes;
  /** Colors of the characters. */
  private final byte[] colors;
  /** End of an unfinished tag. */
  private int last;
  /** Last processed token (can be {@code null}). */
  private SyntaxNode token;

  /**
   * Constructor.
   * @param text text
   * @param tree complete syntax tree ({@code null}: no highlighting)
   */
  XQueryTokens(final byte[] text, final SyntaxTree tree) {
    this.text = text;
    this.tree = tree;
    modes = new byte[text.length + 1];
    colors = new byte[text.length];
    Arrays.fill(modes, (byte) CODE);
    if(tree == null) return;
    code(tree.root);
    for(final int[] comment : tree.comments()) {
      range(comment[0], comment[1], SyntaxTree.comment(text, comment[0]) != -1, COMMENT, CYAN);
    }
  }

  /**
   * Returns the mode at a position.
   * @param pos position between two characters
   * @return mode
   */
  int mode(final int pos) {
    return modes[pos];
  }

  /**
   * Returns the color of a character.
   * @param pos position of the character
   * @return color
   */
  int color(final int pos) {
    return pos < colors.length ? colors[pos] : PLAIN;
  }

  /**
   * Assigns a mode and a color to a range; nested ranges are assigned afterwards.
   * @param start start offset
   * @param end end offset
   * @param closed the range is closed by a delimiter (otherwise, it can be continued)
   * @param mode mode
   * @param color color
   */
  private void range(final int start, final int end, final boolean closed, final int mode,
      final int color) {
    // the positions before the first and after the last character belong to the enclosing range
    Arrays.fill(modes, start + 1, closed ? end : end + 1, (byte) mode);
    Arrays.fill(colors, start, end, (byte) color);
  }

  // CODE =========================================================================================

  /**
   * Processes the children of a node.
   * @param node node
   */
  private void code(final SyntaxNode node) {
    for(final SyntaxNode child : node.children) {
      final int start = child.start, end = child.end;
      switch(child.kind) {
        case DIR_ELEMENT -> element(child);
        case DIR_COMMENT, DIR_PI -> range(start, end, ends(child, 4, ">"), LITERAL, CYAN);
        case PRAGMA -> range(start, end, ends(child, 4, "#)"), LITERAL, CYAN);
        case STRING_TEMPLATE -> literal(child, start, ends(child, 2, "`"));
        case STRING_CONSTRUCTOR -> literal(child, start, ends(child, 6, "]``"));
        case STRING -> {
          range(start, end, end > start + 1 && text[end - 1] == text[start], LITERAL, GRAY);
          references(start, end);
        }
        default -> {
          if(child.size() != 0) code(child);
          else if(end > start && start >= last) token(child, node);
        }
      }
    }
  }

  /**
   * Checks if a node ends with a delimiter.
   * @param node node
   * @param length minimum length of a closed node
   * @param delimiter delimiter
   * @return result of check
   */
  private boolean ends(final SyntaxNode node, final int length, final String delimiter) {
    return node.end - node.start >= length &&
      startsWith(text, delimiter, node.end - delimiter.length());
  }

  /**
   * Processes a token.
   * @param node token
   * @param parent parent node
   */
  private void token(final SyntaxNode node, final SyntaxNode parent) {
    final int end = node.end;
    int start = node.start, cl = PLAIN;
    switch(node.kind) {
      case INTEGER, HEX_INTEGER, BINARY_INTEGER, DECIMAL, DOUBLE -> cl = PURPLE;
      case DOLLAR -> cl = name(skipWs(text, end)) ? GREEN : PLAIN;
      case PERCENT -> cl = name(end) ? BLUE : PLAIN;
      case NAME -> cl = name(node, parent);
      case URI_NAME, URI_WILDCARD -> {
        final boolean name = node.kind == SyntaxKind.URI_NAME;
        final int local = name ? tree.start(node) : end - 1;
        range(start, local, text[local - 1] == '}', LITERAL, GRAY);
        references(start, local);
        if(name) cl = name(node, parent);
        start = local;
      }
      case LESS -> {
        if(parent.kind != SyntaxKind.COMPARISON && name(end)) tag(start);
      }
      default -> { }
    }
    if(cl != PLAIN) Arrays.fill(colors, start, end, (byte) cl);
    token = node;
  }

  /**
   * Checks if a name starts at an offset.
   * @param offset offset
   * @return result of check
   */
  private boolean name(final int offset) {
    return XMLToken.isNCStartChar(Syntax.cp(text, offset));
  }

  /**
   * Returns the color of a name.
   * @param name name
   * @param parent parent node
   * @return color
   */
  private int name(final SyntaxNode name, final SyntaxNode parent) {
    if(token != null) {
      if(token.kind == SyntaxKind.DOLLAR) return GREEN;
      if(token.kind == SyntaxKind.PERCENT && token.end == name.start) return BLUE;
    }
    if(name.keyword != null) return BLUE;

    final boolean plain = switch(parent.kind) {
      case PATH, STEP, LOOKUP, METHOD_CALL, RECORD_FIELD, MODULE_DECL, MODULE_IMPORT,
        NAMESPACE_DECL -> true;
      case FUNCTION_DECL, RECORD_DECL, TYPE_DECL, KEYWORD_ARGUMENT -> name == parent.name();
      default -> false;
    };
    if(plain) return PLAIN;

    // an EQName is resolved via its braced URI; a lexical prefix is ignored (XQuery 4.0, 'EQName')
    String string = tree.name(name);
    if(name.kind == SyntaxKind.URI_NAME) {
      final byte[] prefix = NSGlobal.prefix(substring(text, name.start + 2, tree.start(name) - 1));
      if(prefix.length == 0) return PLAIN;
      string = string(prefix) + ':' + tree.local(name);
    }
    // built-in functions are only highlighted if they are called or referenced
    return KEYWORDS.contains(string) || name == parent.function() &&
      XQueryCode.SIGNATURES.containsKey(string) ? BLUE : PLAIN;
  }

  // LITERALS AND CONSTRUCTORS ====================================================================

  /**
   * Processes a template, a string constructor or an attribute value.
   * @param node node
   * @param start start of the literal
   * @param closed the literal is closed by a delimiter
   */
  private void literal(final SyntaxNode node, final int start, final boolean closed) {
    range(start, node.end, closed, LITERAL, GRAY);
    for(final SyntaxNode child : node.children) {
      if(child.kind == SyntaxKind.ENCLOSED) {
        // the code of a string constructor is introduced by a backtick
        if(node.kind == SyntaxKind.STRING_CONSTRUCTOR) modes[child.start] = CODE;
        enclosed(child);
      } else if(node.kind == SyntaxKind.DIR_ATTRIBUTE && child.kind == SyntaxKind.CHARS) {
        references(child.start, child.end);
      }
    }
  }

  /**
   * Processes an enclosed expression in a literal or in element content.
   * @param node node
   */
  private void enclosed(final SyntaxNode node) {
    range(node.start, node.end, node.child(SyntaxKind.RBRACE) != null, CODE, PLAIN);
    code(node);
  }

  /**
   * Processes a direct element.
   * @param node node
   */
  private void element(final SyntaxNode node) {
    final int start = node.start, end = node.end, ns = node.size();
    final boolean closed = text[end - 1] == '>';
    range(start, end, closed, SyntaxMarkup.CONTENT, PLAIN);

    // start tag: element name, attributes, closing symbols
    int n = 1;
    while(n < ns && node.child(n).kind == SyntaxKind.DIR_ATTRIBUTE) n++;
    int e = node.child(n - 1).end;
    while(e < end && "/><".indexOf(text[e]) == -1) e++;
    if(e < end && text[e] == '/') e++;
    if(e < end && text[e] == '>') e++;
    range(start, e, text[e - 1] == '>', SyntaxMarkup.TAG, PLAIN);
    for(int p = start; p < e; p++) {
      if(!ws(text[p])) colors[p] = BLUE;
    }
    for(int a = 1; a < n; a++) {
      final SyntaxNode attr = node.child(a);
      final int name = attr.child(0).end, ae = attr.end;
      Arrays.fill(colors, attr.start, name, (byte) PURPLE);
      int p = skipWs(text, name);
      if(Syntax.cp(text, p) == '=') p = skipWs(text, p + 1);
      if(p < ae) literal(attr, p, ae > p + 1 && text[ae - 1] == text[p]);
    }

    // content and end tag
    for(; n < ns; n++) {
      final SyntaxNode child = node.child(n);
      e = child.end;
      switch(child.kind) {
        case CHARS -> references(child.start, e);
        case DIR_ELEMENT -> element(child);
        case ENCLOSED -> enclosed(child);
        default -> range(child.start, e, ends(child, 4, ">"), LITERAL, CYAN);
      }
    }
    if(e < end) range(e, end, closed, SyntaxMarkup.ETAG, BLUE);
  }

  /**
   * Processes the start of a tag that has not been completed yet.
   * @param start offset of the angle bracket
   */
  private void tag(final int start) {
    last = start + 1;
    while(last < text.length && (text[last] == ':' || XMLToken.isNCChar(Syntax.cp(text, last))))
      last += cl(text, last);
    // the name can be followed by an attribute
    range(start, last, true, SyntaxMarkup.TAG, BLUE);
    Arrays.fill(modes, last, skipWs(text, last) + 1, (byte) SyntaxMarkup.TAG);
  }

  /**
   * Highlights entity and character references.
   * @param start start offset
   * @param end end offset
   */
  private void references(final int start, final int end) {
    for(int p = start; p < end; p++) {
      if(text[p] == '&' && SyntaxMarkup.reference(text, p))
        Arrays.fill(colors, p, indexOf(text, ';', p) + 1, (byte) PURPLE);
    }
  }
}
