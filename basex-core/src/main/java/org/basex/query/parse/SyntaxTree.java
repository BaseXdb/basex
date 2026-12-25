package org.basex.query.parse;

import java.util.*;

import org.basex.util.*;

/**
 * Syntax tree of a query.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxTree {
  /** UTF-8 input with normalized line endings. */
  public final byte[] input;
  /** Root node ({@code null} if a reduced tree was requested and the input is invalid). */
  public final SyntaxNode root;
  /** Version string (can be {@code null}). */
  public final SyntaxNode version;
  /** Syntax errors. */
  public final List<SyntaxError> errors;

  /**
   * Constructor.
   * @param input UTF-8 input with normalized line endings
   * @param root root node (can be {@code null})
   * @param version version string (can be {@code null})
   * @param errors syntax errors
   */
  SyntaxTree(final byte[] input, final SyntaxNode root, final SyntaxNode version,
      final List<SyntaxError> errors) {
    this.input = input;
    this.root = root;
    this.version = version;
    this.errors = errors;
  }

  /**
   * Converts a query to UTF-8 and normalizes its line endings.
   * @param query query string
   * @return input
   */
  public static byte[] input(final String query) {
    return Token.token(query.indexOf('\r') == -1 ? query :
      query.replace("\r\n", "\n").replace('\r', '\n'));
  }

  /**
   * Returns the text of a node.
   * @param node node
   * @return text
   */
  public byte[] text(final SyntaxNode node) {
    return Arrays.copyOfRange(input, node.start, node.end);
  }

  /**
   * Returns the character of an entity or character reference.
   * @param input input
   * @param offset offset of the ampersand
   * @return codepoint, or {@code -1} if the reference is incomplete or too large
   */
  public static int entity(final byte[] input, final int offset) {
    final int end = Token.indexOf(input, ';', offset);
    if(end == -1) return -1;
    final String name = Token.string(input, offset + 1, end - offset - 1);
    if(name.startsWith("#")) {
      final boolean hex = name.startsWith("#x");
      try {
        return Integer.parseInt(name.substring(hex ? 2 : 1), hex ? 16 : 10);
      } catch(final NumberFormatException ex) {
        Util.debug(ex);
        return -1;
      }
    }
    return switch(name) {
      case "lt" -> '<';
      case "gt" -> '>';
      case "amp" -> '&';
      case "quot" -> '"';
      case "apos" -> '\'';
      default -> -1;
    };
  }

  /**
   * Returns the input without comments.
   * @return input
   */
  public byte[] withoutComments() {
    final TokenBuilder tb = new TokenBuilder();
    addGap(addTokens(root, 0, tb), input.length, tb);
    return tb.finish();
  }

  /**
   * Adds the tokens of a node and the gaps in front of them.
   * @param node node
   * @param offset end offset of the last added token
   * @param tb token builder
   * @return end offset of the last added token
   */
  private int addTokens(final SyntaxNode node, final int offset, final TokenBuilder tb) {
    int end = offset;
    for(final SyntaxNode child : node.children) {
      if(child.size() == 0) {
        addGap(end, child.start, tb);
        tb.add(input, child.start, child.end);
        end = child.end;
      } else {
        end = addTokens(child, end, tb);
      }
    }
    return end;
  }

  /**
   * Adds the input between two tokens, with spaces instead of comments.
   * @param start start offset
   * @param end end offset
   * @param tb token builder
   */
  private void addGap(final int start, final int end, final TokenBuilder tb) {
    // gaps can contain delimiters of direct constructors
    for(int p = start; p < end;) {
      if(input[p] == '(' && p + 1 < end && input[p + 1] == ':') {
        final int e = QueryLexer.comment(input, p);
        tb.add(' ');
        p = e == -1 ? end : e;
      } else {
        tb.addByte(input[p++]);
      }
    }
  }

  /**
   * Returns the start of a name, without the braced URI.
   * @param name name
   * @return start offset
   */
  public int start(final SyntaxNode name) {
    if(name.kind != SyntaxKind.URI_NAME) return name.start;
    final int end = Token.indexOf(input, '}', name.start);
    return end == -1 || end >= name.end ? name.end : end + 1;
  }

  /**
   * Returns the normalized value of a string literal.
   * @param literal string literal
   * @return value
   */
  public String string(final SyntaxNode literal) {
    final int start = literal.start + 1;
    return decode(start, Math.max(start, literal.end - 1), input[literal.start], false);
  }

  /**
   * Decodes a string, and normalizes its whitespace.
   * @param start start offset
   * @param end end offset
   * @param quote quote that is doubled ({@code 0}: none)
   * @param braces braces are doubled
   * @return string
   */
  String decode(final int start, final int end, final int quote, final boolean braces) {
    final TokenBuilder tb = new TokenBuilder();
    for(int p = start; p < end; p++) {
      final byte b = input[p];
      final int cp = b == '&' ? entity(input, p) : -1;
      if(cp != -1) {
        tb.add(cp);
        p = Token.indexOf(input, ';', p);
      } else {
        tb.addByte(b);
        if(p + 1 < end && input[p + 1] == b && (b == quote || braces &&
            (b == '{' || b == '}'))) p++;
      }
    }
    return Token.string(Token.normalize(tb.finish()));
  }
}
