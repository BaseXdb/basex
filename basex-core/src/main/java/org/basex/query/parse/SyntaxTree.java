package org.basex.query.parse;

import java.util.*;

import org.basex.io.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Syntax tree of a query.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxTree {
  /**
   * Declaration of the prolog that binds a namespace.
   * @param node declaration
   * @param prefix prefix (can be {@code null})
   * @param uri namespace URI (can be {@code null})
   * @param locations locations of an imported module
   */
  public record Namespace(SyntaxNode node, String prefix, String uri, List<String> locations) {
    /**
     * Checks if a module is imported.
     * @return result of check
     */
    public boolean imported() {
      return node.kind == SyntaxKind.MODULE_IMPORT && uri != null;
    }
  }

  /** UTF-8 input with normalized line endings. */
  public final byte[] input;
  /** Root node ({@code null} if a reduced tree was requested and the input is invalid). */
  public final SyntaxNode root;
  /** Version string (can be {@code null}). */
  public final SyntaxNode version;
  /** Syntax errors. */
  public final List<SyntaxError> errors;
  /** Declarations of the prolog that bind namespaces (can be {@code null}). */
  private List<Namespace> namespaces;
  /** Comments (can be {@code null}). */
  private List<int[]> comments;
  /** Resolved names (can be {@code null}). */
  private SyntaxNames names;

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
   * Returns the declarations of the prolog that bind namespaces.
   * @return declarations
   */
  public List<Namespace> namespaces() {
    if(namespaces == null) {
      namespaces = new ArrayList<>();
      for(final SyntaxNode node : root.children) {
        switch(node.kind) {
          case NAMESPACE_DECL, DEFAULT_NAMESPACE_DECL, MODULE_IMPORT, MODULE_DECL -> {
            final List<String> strings = new ArrayList<>();
            for(final SyntaxNode child : node.children) {
              if(child.kind == SyntaxKind.STRING) strings.add(string(child, true));
            }
            final String uri = strings.isEmpty() ? null : strings.removeFirst();
            final SyntaxNode name = node.name();
            namespaces.add(new Namespace(node, name != null ? name(name) : null, uri, strings));
          }
          default -> { }
        }
      }
    }
    return namespaces;
  }

  /**
   * Returns the static base URI, against which the locations of modules are resolved.
   * @param file file with this code
   * @return declared base URI, or the supplied file
   */
  public IO base(final IOFile file) {
    final SyntaxNode decl = root.child(SyntaxKind.BASE_URI_DECL);
    final SyntaxNode literal = decl == null ? null : decl.child(SyntaxKind.STRING);
    if(literal == null) return file;
    // a trailing dot indicates a directory
    final String uri = string(literal, true);
    return file.merge(uri.endsWith(".") ? uri + '/' : uri);
  }

  /**
   * Returns the resolved locations of an imported module.
   * @param ns module import
   * @param file file with this code
   * @return locations
   */
  public List<IO> locations(final Namespace ns, final IOFile file) {
    final IO base = base(file);
    return ns.locations().stream().map(base::merge).toList();
  }

  /**
   * Returns the names of all functions, types, variables and annotations of a complete tree.
   * @return names
   */
  public SyntaxNames names() {
    if(names == null) names = new SyntaxNames(this);
    return names;
  }

  /**
   * Returns the documentation in front of a declaration.
   * @param decl declaration (child of the root node)
   * @return trimmed contents of the last documentation comment (empty if there is none)
   */
  public byte[] documentation(final SyntaxNode decl) {
    final int[] doc = doc(decl.start);
    return doc == null ? Token.EMPTY : Token.trim(Token.substring(input, doc[0] + 3, doc[1] - 2));
  }

  /**
   * Returns the last documentation comment between an offset and the preceding token.
   * @param offset offset
   * @return start and end offset (can be {@code null})
   */
  public int[] doc(final int offset) {
    final SyntaxNode before = before(offset);
    final int start = before != null ? before.end : 0;
    int[] doc = null;
    for(final int[] comment : comments()) {
      if(comment[0] >= start && comment[1] <= offset && input[comment[0] + 2] == '~')
        doc = comment;
    }
    return doc;
  }

  /**
   * Returns the end of a comment.
   * @param input input
   * @param offset offset of the comment
   * @return offset after the comment, or {@code -1} if it is not closed
   */
  public static int comment(final byte[] input, final int offset) {
    int depth = 1, p = offset + 2;
    while(p + 1 < input.length) {
      final byte b = input[p];
      if(b == ':' && input[p + 1] == ')') {
        p += 2;
        if(--depth == 0) return p;
      } else if(b == '(' && input[p + 1] == ':') {
        p += 2;
        depth++;
      } else {
        p++;
      }
    }
    return -1;
  }

  /**
   * Returns the input without comments.
   * @return input
   */
  public byte[] withoutComments() {
    final TokenBuilder tb = new TokenBuilder();
    int end = 0;
    for(final int[] comment : comments()) {
      tb.add(input, end, comment[0]).add(' ');
      end = comment[1];
    }
    return tb.add(input, end, input.length).finish();
  }

  /**
   * Returns the comments of a complete tree.
   * @return start and end offsets in ascending order
   */
  public List<int[]> comments() {
    if(comments == null) {
      comments = new ArrayList<>();
      comments(comments(root, 0), input.length);
    }
    return comments;
  }

  /**
   * Collects the comments between the tokens of a node.
   * @param node node
   * @param offset end offset of the preceding token
   * @return end offset of the last token
   */
  private int comments(final SyntaxNode node, final int offset) {
    int end = offset;
    for(final SyntaxNode child : node.children) {
      if(child.size() != 0) {
        end = comments(child, end);
      } else {
        comments(end, child.start);
        end = child.end;
      }
    }
    return end;
  }

  /**
   * Collects the comments between two tokens.
   * @param start start offset
   * @param end end offset
   */
  private void comments(final int start, final int end) {
    for(int p = start; p + 1 < end; p++) {
      if(input[p] != '(' || input[p + 1] != ':') continue;
      final int e = comment(input, p);
      comments.add(new int[] { p, e == -1 ? input.length : e });
      p = comments.getLast()[1] - 1;
    }
  }

  /**
   * Returns the last token that ends before or at an offset.
   * @param offset offset
   * @return token (can be {@code null})
   */
  public SyntaxNode before(final int offset) {
    return before(root, offset);
  }

  /**
   * Returns the last token of a node that ends before or at an offset.
   * @param node node
   * @param offset offset
   * @return token (can be {@code null})
   */
  private static SyntaxNode before(final SyntaxNode node, final int offset) {
    for(int c = Math.min(node.index(offset), node.size() - 1); c >= 0; c--) {
      final SyntaxNode child = node.child(c), token = before(child, offset);
      if(token != null) return token;
      if(child.end > child.start && child.end <= offset) return child;
    }
    return null;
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
   * Returns the text of a name, without the braced URI.
   * @param name name
   * @return text
   */
  public String name(final SyntaxNode name) {
    final int start = start(name);
    return Token.string(input, start, name.end - start);
  }

  /**
   * Returns the local part of a name.
   * @param name name
   * @return local name
   */
  public String local(final SyntaxNode name) {
    final String string = name(name);
    return string.substring(string.indexOf(':') + 1);
  }

  /**
   * Returns the signature of a function, or of the constructor of a record or type.
   * @param decl function, record or type declaration
   * @return signature
   */
  public Signature signature(final SyntaxNode decl) {
    if(decl.kind == SyntaxKind.TYPE_DECL) return new Signature(new String[] { "value?" }, 0, 1);
    final StringList params = new StringList();
    int min = 0;
    for(final SyntaxNode param : (decl.kind == SyntaxKind.RECORD_DECL ? decl :
      decl.child(SyntaxKind.PARAMETERS)).children) {
      // fixed fields are no parameters
      final SyntaxNode name = switch(param.kind) {
        case PARAMETER -> param.child(SyntaxKind.VARIABLE).name();
        case RECORD_FIELD -> param.has(Keyword.FIXED) ? null : param.name();
        default -> null;
      };
      if(name == null) continue;
      final boolean optional = param.child(SyntaxKind.ASSIGN) != null;
      params.add(name(name) + (optional ? "?" : ""));
      if(!optional) min++;
    }
    // the fields of an extended record are unknown
    return new Signature(params.finish(), min,
      decl.child(SyntaxKind.RECORD_EXTENDS) != null ? Integer.MAX_VALUE : params.size());
  }

  /**
   * Returns the number of arguments of a function call or reference.
   * @param call function call or reference
   * @return number of arguments, or {@code -1} if it is unknown
   */
  public int arity(final SyntaxNode call) {
    if(call.kind == SyntaxKind.FUNCTION_REF)
      return Math.max(-1, Token.toInt(Token.delete(text(call.last()), '_')));
    if(call.kind == SyntaxKind.RECORD_EXTENDS) return -1;
    // arguments are separated by commas; the arrow operator supplies the first one
    int arity = call.kind == SyntaxKind.FUNCTION_CALL ? 0 : 1;
    final int cs = call.size();
    for(int c = 1; c < cs; c++) {
      final SyntaxKind kind = call.child(c).kind;
      if(kind != SyntaxKind.LPAREN && kind != SyntaxKind.RPAREN && kind != SyntaxKind.COMMA)
        arity++;
    }
    return arity;
  }

  /**
   * Returns the value of a string literal.
   * @param literal string literal
   * @param normalize normalize whitespace
   * @return value
   */
  public String string(final SyntaxNode literal, final boolean normalize) {
    final int start = literal.start + 1;
    return decode(start, Math.max(start, literal.end - 1), input[literal.start], false, normalize);
  }

  /**
   * Decodes a string.
   * @param start start offset
   * @param end end offset
   * @param quote quote that is doubled ({@code 0}: none)
   * @param braces braces are doubled
   * @param normalize normalize whitespace
   * @return string
   */
  String decode(final int start, final int end, final int quote, final boolean braces,
      final boolean normalize) {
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
    return Token.string(normalize ? Token.normalize(tb.finish()) : tb.finish());
  }
}
