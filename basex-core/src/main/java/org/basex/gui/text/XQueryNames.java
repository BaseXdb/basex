package org.basex.gui.text;

import static org.basex.query.parse.gen.Sym.*;
import static org.basex.util.Token.*;

import java.util.*;

import org.basex.gui.text.XQueryAnalysis.*;
import org.basex.gui.text.XQueryAnalysis.Token;
import org.basex.query.*;
import org.basex.query.util.*;
import org.basex.util.*;

/**
 * Namespace bindings derived from grammar reductions.
 *
 * @author BaseX Team, BSD License
 */
final class XQueryNames {
  /** Prolog namespaces. */
  private final HashMap<String, String> uris = new HashMap<>();
  /** Constructor bindings by prefix, in source order. */
  private final HashMap<String, ArrayList<Binding>> bindings = new HashMap<>();
  /** Default function namespace. */
  private String dflt = "";
  /** Explicit default function namespace. */
  private boolean explicit;
  /** Default type namespace for record constructors. */
  private String type = "";

  /**
   * Constructor.
   * @param data analysis
   */
  XQueryNames(final XQueryAnalysis data) {
    final HashMap<Integer, Scope> elements = new HashMap<>();
    for(final Construct node : data.constructs) {
      if(node.sym() == DirElemConstructor) {
        elements.put(node.start(), new Scope(node.start(), node.end(), new HashMap<>()));
        continue;
      }
      if(node.sym() != NamespaceDecl && node.sym() != DefaultNamespaceDecl &&
          node.sym() != ModuleDecl && node.sym() != ModuleImport && node.sym() != SchemaImport ||
          !data.known(node.start(), node.end())) continue;
      String prefix = null;
      boolean function = false;
      for(int t = data.tokenIndex(node.start()); t < data.tokens.length; t++) {
        final Token item = data.tokens[t];
        if(item.end() > node.end()) break;
        if(item.kind() == XQueryColors.Kind.PFX) {
          prefix = string(data.text, item.start(), item.end() - item.start());
        } else if(item.sym() == FUNCTION) {
          function = true;
        } else if(item.sym() == STRING_LITERAL) {
          final String uri = uri(literal(data.text, item.start(), item.end()));
          if(prefix != null) uris.put(prefix, uri);
          if(node.sym() == DefaultNamespaceDecl) {
            if(function) {
              dflt = uri;
              explicit = true;
            } else type = uri.equals("##any") ? string(QueryText.XS_URI) : uri;
          }
          break;
        }
      }
    }
    for(final Tag tag : data.tags) {
      final Scope scope = elements.get(tag.start());
      if(scope == null) continue;
      for(int t = data.tokenIndex(tag.nameEnd()); t < data.tokens.length; t++) {
        final Token item = data.tokens[t];
        if(item.start() >= tag.end()) break;
        if(item.kind() != XQueryColors.Kind.ATR || data.mode(item.start()) != SyntaxMarkup.TAG)
          continue;
        final String name = string(data.text, item.start(), item.end() - item.start());
        if(!name.equals("xmlns") && !name.startsWith("xmlns:")) continue;
        final Token equals = data.next(item.end());
        final Token quote = equals == null || equals.sym() != EQUALS ? null :
          data.next(equals.end());
        final Construct value = quote == null ? null :
          data.construct(DirAttributeValue, quote.start());
        if(value == null || value.end() > tag.end()) continue;
        boolean constant = true;
        for(int v = data.tokenIndex(value.start()); v < data.tokens.length &&
            data.tokens[v].start() < value.end(); v++) {
          if(data.tokens[v].sym() == LBRACE) constant = false;
        }
        if(constant) {
          final String uri = literal(data.text, value.start(), value.end(), true);
          scope.uris.put(name.equals("xmlns") ? "" : name.substring(6), uri(uri));
        } else {
          scope.uris.put(name.equals("xmlns") ? "" : name.substring(6), null);
        }
      }
      for(final Map.Entry<String, String> entry : scope.uris.entrySet()) {
        final ArrayList<Binding> list = bindings.computeIfAbsent(entry.getKey(), key ->
          new ArrayList<>());
        int parent = list.size() - 1;
        while(parent >= 0 && list.get(parent).end < scope.end) parent = list.get(parent).parent;
        list.add(new Binding(scope.start, scope.end, entry.getValue(), parent));
      }
    }
  }

  /**
   * Expands a function or variable name at a source position.
   * @param name lexical name
   * @param pos position ({@code -1}: prolog bindings only)
   * @return expanded name, or {@code null} if a prefix is unbound
   */
  String name(final String name, final int pos) {
    return name(expand(name, pos, false));
  }

  /**
   * Serializes an occurrence's expanded name for navigation between files.
   * @param use occurrence
   * @return expanded name, or {@code null}
   */
  String name(final XQueryOccurrences.Occurrence use) {
    return name(key(use));
  }

  /**
   * Serializes an expanded name.
   * @param expanded identity
   * @return expanded name, or {@code null}
   */
  private static String name(final Name expanded) {
    return expanded.uri == null ? null : (expanded.variable ? "$" : "") +
      "Q{" + expanded.uri.replace("&", "&amp;") + '}' + expanded.local;
  }

  /**
   * Checks if a name depends on a computed namespace binding.
   * @param name lexical name
   * @param pos position
   * @return result
   */
  boolean unknown(final String name, final int pos) {
    return expand(name, pos, false).computed;
  }

  /**
   * Resolves the identity of a name without serializing its URI.
   * @param name lexical name
   * @param pos position
   * @param record record constructor declaration
   * @return identity
   */
  private Name expand(final String name, final int pos, final boolean record) {
    final boolean variable = name.startsWith("$");
    final String word = variable ? name.substring(1) : name;
    String uri;
    int from = 0;
    if(word.startsWith("Q{")) {
      final int brace = word.indexOf('}');
      if(brace == -1) return new Name(variable, null, word, false);
      uri = uri(decode(word.substring(2, brace)));
      from = brace + 1;
    } else {
      final int colon = word.indexOf(':');
      if(colon == -1) {
        uri = variable ? "" : record ? type : dflt;
        if(record) {
          final Binding binding = binding("", pos, pos + token(word).length);
          if(binding != null) {
            if(binding.uri == null) return new Name(variable, null, word, true);
            uri = binding.uri;
          }
        }
      } else {
        final String prefix = word.substring(0, colon);
        uri = uris.get(prefix);
        if(uri == null) {
          final byte[] predefined = NSGlobal.uri(token(prefix));
          if(predefined != null) uri = string(predefined);
        }
        final Binding binding = binding(prefix, pos, pos + token(word).length);
        if(binding != null) {
          if(binding.uri == null) return new Name(variable, null, word, true);
          uri = binding.uri;
        }
        if(uri == null || uri.isEmpty()) return new Name(variable, null, word, false);
      }
    }
    final int colon = word.indexOf(':', from);
    final String local = word.substring(colon == -1 ? from : colon + 1);
    return new Name(variable, uri, local, false);
  }

  /**
   * Expands an occurrence using its name category.
   * @param use occurrence
   * @return identity
   */
  Name key(final XQueryOccurrences.Occurrence use) {
    return expand(use.name(), use.start(), use.record() ||
      use.kind() == XQueryOccurrences.Kind.TYPE);
  }

  /**
   * Checks for implicit fallback to a built-in function.
   * @param use occurrence
   * @return result
   */
  boolean fallback(final XQueryOccurrences.Occurrence use) {
    return !explicit && use.kind() == XQueryOccurrences.Kind.FUNCTION &&
      !use.name().startsWith("Q{") && use.name().indexOf(':') == -1;
  }

  /**
   * Finds the innermost constructor binding around a name.
   * @param prefix prefix
   * @param start start
   * @param end end
   * @return binding, or {@code null}
   */
  private Binding binding(final String prefix, final int start, final int end) {
    final ArrayList<Binding> list = bindings.get(prefix);
    if(list == null || start < 0) return null;
    int lo = 0, hi = list.size();
    while(lo < hi) {
      final int mid = lo + hi >>> 1;
      if(list.get(mid).start <= start) lo = mid + 1;
      else hi = mid;
    }
    for(int b = lo - 1; b >= 0; b = list.get(b).parent) {
      final Binding binding = list.get(b);
      if(end <= binding.end) return binding;
    }
    return null;
  }

  /**
   * Returns the URI of an expanded name.
   * @param name expanded name
   * @return URI
   */
  static String namespace(final String name) {
    return uri(decode(name.substring(name.indexOf('{') + 1, name.indexOf('}'))));
  }

  /**
   * Compares expanded names, retaining lexical matching for unresolved editing fragments.
   * @param first first name
   * @param fp first position
   * @param second second name
   * @param sp second position
   * @return result
   */
  boolean same(final String first, final int fp, final String second, final int sp) {
    return same(first, fp, second, sp, false);
  }

  /**
   * Compares a reference with a function or record constructor declaration.
   * @param first reference name
   * @param fp reference position
   * @param second declaration name
   * @param sp declaration position
   * @param record record constructor declaration
   * @return result
   */
  boolean same(final String first, final int fp, final String second, final int sp,
      final boolean record) {
    final Name a = expand(first, fp, false), b = expand(second, sp, record);
    return !a.computed && !b.computed && a.equals(b);
  }

  /**
   * Returns the value of a quoted literal.
   * @param text text
   * @param start start
   * @param end end
   * @return value
   */
  static String literal(final byte[] text, final int start, final int end) {
    return literal(text, start, end, false);
  }

  /**
   * Decodes a literal, unescaping attribute braces before character references.
   * @param text text
   * @param start start
   * @param end end
   * @param attribute attribute value
   * @return value
   */
  private static String literal(final byte[] text, final int start, final int end,
      final boolean attribute) {
    final String quote = Character.toString(text[start]);
    String value = string(text, start + 1, end - start - 2).replace(quote + quote, quote);
    if(attribute) value = value.replace("{{", "{").replace("}}", "}");
    return decode(value);
  }

  /**
   * Normalizes whitespace in a namespace URI.
   * @param value value
   * @return URI
   */
  private static String uri(final String value) {
    return string(normalize(token(value)));
  }

  /**
   * Decodes character and entity references.
   * @param value value
   * @return decoded value
   */
  private static String decode(final String value) {
    final StringBuilder result = new StringBuilder();
    for(int p = 0; p < value.length(); p++) {
      final char ch = value.charAt(p);
      if(ch == '&') {
        final int close = value.indexOf(';', p + 1);
        if(close != -1) {
          final String key = value.substring(p + 1, close);
          final byte[] entity = XMLToken.getEntity(token(key));
          if(entity != null) {
            result.append(string(entity));
            p = close;
            continue;
          }
          if(key.startsWith("#")) {
            try {
              final boolean hex = key.startsWith("#x");
              result.appendCodePoint(Integer.parseInt(key.substring(hex ? 2 : 1), hex ? 16 : 10));
              p = close;
              continue;
            } catch(final IllegalArgumentException ex) {
              Util.debug(ex);
            }
          }
        }
      }
      result.append(ch);
    }
    return result.toString();
  }

  /**
   * Namespaces of a direct element constructor.
   * @param start start
   * @param end end
   * @param uris namespace bindings
   */
  private record Scope(int start, int end, HashMap<String, String> uris) { }

  /**
   * Constructor binding, linked to the enclosing binding of the same prefix.
   * @param start start
   * @param end end
   * @param uri URI ({@code null}: computed)
   * @param parent enclosing binding index ({@code -1}: none)
   */
  private record Binding(int start, int end, String uri, int parent) { }

  /**
   * Function or variable identity.
   * @param variable variable name
   * @param uri URI ({@code null}: unresolved)
   * @param local local name, or lexical name if unresolved
   * @param computed computed namespace binding
   */
  record Name(boolean variable, String uri, String local, boolean computed) { }
}
