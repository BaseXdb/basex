package org.basex.query.func.fn;

import static org.basex.query.QueryError.*;

import java.util.function.*;

import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.util.*;
import org.basex.query.util.hash.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.node.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.basex.util.options.*;

/**
 * Plan functions.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class PlanFn extends StandardFunc {
  /** Options for converting between elements and maps. */
  public static class ElementsOptions extends Options {
    /** Option. */
    public static final StringOption ATTRIBUTE_MARKER = new StringOption("attribute-marker", "@");
    /** Option. */
    public static final StringOption CONTENT_KEY = new StringOption("content-key", "#content");
    /** Option. */
    public static final EnumOption<NameFormat> NAME_FORMAT =
        new EnumOption<>("name-format", NameFormat.DEFAULT);
    /** Option. */
    public static final ValueOption PLAN = new ValueOption("plan", Types.MAP_ZO);
    /** Option. */
    public static final BooleanOption LIBERAL = new BooleanOption("liberal", false);
    /** Option. */
    public static final BooleanOption ESCAPE_NAMES = new BooleanOption("escape-names", false);
  }

  /** Resolves the predefined xml prefix. */
  public static final UnaryOperator<byte[]> XML_PREFIX =
      prefix -> Token.eq(prefix, Token.XML) ? QueryText.XML_URI : null;

  /** Comment string. */
  static final Str COMMENT = Str.get("#comment");
  /** PI string. */
  static final Str PI = Str.get("#processing-instruction");
  /** Target string. */
  static final Str TARGET = Str.get("#target");
  /** Data string. */
  static final Str DATA = Str.get("#data");
  /** Start of an escape sequence. */
  private static final byte[] ESC = Token.token("_x");
  /** Escaped empty name. */
  private static final byte[] ESC_EMPTY = Token.token("_x_");
  /** Layout string. */
  private static final Str LAYOUT = Str.get("layout");
  /** Type string. */
  private static final Str TYPE = Str.get("type");
  /** Child string. */
  private static final Str CHILD = Str.get("child");

  /** Conversion plan. */
  static final class Plan {
    /** Plan entries of elements. */
    final QNmMap<PlanEntry> entries = new QNmMap<>();
    /** Plan entries of attributes. */
    final QNmMap<PlanEntry> attributes = new QNmMap<>();
    /** Name format. */
    NameFormat name;
    /** Attribute marker. */
    String marker;
    /** Content key. */
    Str content;
    /** Liberal mode: retain values that cannot be cast to a prescribed type. */
    boolean liberal;
    /** Escape names (SQL/XML). */
    boolean escape;
  }

  /** Name format. */
  enum NameFormat {
    /** fn:name.       */ LEXICAL,
    /** fn:local-name. */ LOCAL,
    /** Q{uri}local.   */ EQNAME,
    /** Default.       */ DEFAULT;

    @Override
    public String toString() {
      return Enums.string(this);
    }
  }

  /** Types. */
  enum PlanType {
    /** Type 'integer'. */ INTEGER,
    /** Type 'decimal'. */ DECIMAL,
    /** Type 'double'.  */ DOUBLE,
    /** Type 'boolean'. */ BOOLEAN,
    /** Type 'string'.  */ STRING,
    /** Type 'skip'.    */ SKIP;

    /**
     * Infers a data type for the string values of the specified nodes.
     * @param nodes nodes
     * @return type
     */
    static PlanType get(final GNode... nodes) {
      boolean dbl = true, integer = true, decimal = true, leadingZero = false, bool = true;
      boolean large = false;
      for(final GNode node : nodes) {
        final byte[] value = node.string(), trimmed = Token.trim(value);
        if(dbl) {
          final double d = Token.toDouble(value);
          if(Double.isNaN(d) || Double.isInfinite(d)) dbl = false;
        }
        if(integer) {
          if(integerLexical(trimmed)) {
            leadingZero |= leadingZero(trimmed);
            large |= Token.toLong(trimmed) == Long.MIN_VALUE && !Token.eq(trimmed, Token.MIN_LONG);
          } else {
            integer = false;
          }
        }
        if(decimal && !decimalLexical(trimmed)) decimal = false;
        if(bool && Bln.parse(trimmed) == null) bool = false;
      }
      // integers beyond the range of xs:long are inferred as decimals
      if(dbl) return integer ? leadingZero ? STRING : large ? DECIMAL : INTEGER :
        decimal ? DECIMAL : DOUBLE;
      return bool ? BOOLEAN : STRING;
    }

    /**
     * Checks if a trimmed token is in the lexical space of xs:integer.
     * @param token token
     * @return result of check
     */
    private static boolean integerLexical(final byte[] token) {
      final int tl = token.length;
      int t = tl > 0 && (token[0] == '+' || token[0] == '-') ? 1 : 0;
      if(t == tl) return false;
      for(; t < tl; t++) {
        if(!Token.digit(token[t])) return false;
      }
      return true;
    }

    /**
     * Checks if a trimmed integer token starts with a leading zero followed by another digit.
     * @param token token (in the lexical space of xs:integer)
     * @return result of check
     */
    private static boolean leadingZero(final byte[] token) {
      final int tl = token.length, t = tl > 0 && (token[0] == '+' || token[0] == '-') ? 1 : 0;
      return t + 1 < tl && token[t] == '0';
    }

    /**
     * Checks if a trimmed token is in the lexical space of xs:decimal.
     * @param token token
     * @return result of check
     */
    private static boolean decimalLexical(final byte[] token) {
      final int tl = token.length;
      int t = tl > 0 && (token[0] == '+' || token[0] == '-') ? 1 : 0;
      boolean digit = false, dot = false;
      for(; t < tl; t++) {
        final byte b = token[t];
        if(Token.digit(b)) digit = true;
        else if(b == '.' && !dot) dot = true;
        else return false;
      }
      return digit;
    }

    @Override
    public String toString() {
      return Enums.string(this);
    }
  }

  /** Layouts. */
  enum PlanLayout {
    /** Layout 'empty'.       */ EMPTY,
    /** Layout 'empty-plus'.  */ EMPTY_PLUS,
    /** Layout 'simple'.      */ SIMPLE,
    /** Layout 'simple-plus'. */ SIMPLE_PLUS,
    /** Layout 'list'.        */ LIST,
    /** Layout 'list-plus'.   */ LIST_PLUS,
    /** Layout 'record'.      */ RECORD,
    /** Layout 'sequence'.    */ SEQUENCE,
    /** Layout 'mixed'.       */ MIXED,
    /** Layout 'xml'.         */ XML,
    /** Layout 'deep-skip'.   */ DEEP_SKIP,
    /** Layout 'error'.       */ ERROR;

    @Override
    public String toString() {
      return Enums.string(this);
    }
  }

  /** Entry of a plan. */
  static final class PlanEntry {
    /** Attribute flag. */
    boolean attribute;
    /** Layout ({@code null} for attributes). */
    PlanLayout layout;
    /** Type (can be {@code null}). */
    PlanType type;
    /** Type was explicitly prescribed by the supplied plan (not inferred). */
    boolean explicitType;
    /** Child (can be {@code null}). */
    QNm child;
  }

  /**
   * Builds a conversion plan.
   * @param options options
   * @param shared shared data references
   * @param info input info (can be {@code null})
   * @return conversion plan
   * @throws QueryException query exception
   */
  static Plan plan(final ElementsOptions options, final SharedData shared, final InputInfo info)
      throws QueryException {
    final Plan plan = new Plan();
    plan.name = options.get(ElementsOptions.NAME_FORMAT);
    plan.marker = options.get(ElementsOptions.ATTRIBUTE_MARKER);
    plan.content = Str.get(options.get(ElementsOptions.CONTENT_KEY));
    plan.liberal = options.get(ElementsOptions.LIBERAL);
    plan.escape = options.get(ElementsOptions.ESCAPE_NAMES);

    final Value pln = options.get(ElementsOptions.PLAN);
    if(!pln.isEmpty()) {
      map(pln, info).forEach((key, value) -> {
        final byte[] token = key.string(info);
        final boolean attr = Token.startsWith(token, '@');
        final QNm name = Token.eq(token, Token.cpToken('*')) ? QNm.EMPTY :
          name(attr ? Token.substring(token, 1) : token, shared);
        // entries with keys in other formats are ignored
        if(name == null) return;

        final PlanEntry pe = new PlanEntry();
        pe.attribute = attr;
        final XQMap map = map(value, info);
        map.forEach((k, v) -> {
          final byte[] field = k.string(info);
          if(!Token.eq(field, TYPE.string()) && (attr || !Token.eq(field, LAYOUT.string(),
              CHILD.string()))) {
            throw unexpected(Token.string(field), v.toErrorString(), name, info);
          }
        });
        final Value layout = map.get(LAYOUT);
        if(!layout.isEmpty()) {
          final String string = Token.string(token(layout, info));
          pe.layout = Enums.get(PlanLayout.class, string);
          if(pe.layout == null) throw unexpected("layout", string, name, info);
        }
        final Value type = map.get(TYPE);
        if(!type.isEmpty()) {
          final String string = Token.string(token(type, info));
          pe.type = Enums.get(PlanType.class, string);
          if(pe.type == null) throw unexpected("type", string, name, info);
          pe.explicitType = true;
        }
        final Value child = map.get(CHILD);
        if(!child.isEmpty()) {
          final byte[] childName = token(child, info);
          pe.child = name(childName, shared);
          if(pe.child == null) {
            throw unexpected("child", Token.string(childName), name, info);
          }
        }
        (attr ? plan.attributes : plan.entries).put(name, pe);

        // error handling
        if(pe.layout == null && !pe.attribute) throw missing("layout", name, info);
        if(pe.layout == PlanLayout.LIST || pe.layout == PlanLayout.LIST_PLUS) {
          if(pe.child == null) throw missing("child", name, info);
        } else if(pe.child != null) {
          throw unexpected("child", pe.child, name, info);
        }
        if(pe.layout == PlanLayout.SIMPLE || pe.layout == PlanLayout.SIMPLE_PLUS) {
          // 'skip' is reserved for attributes
          if(pe.type == PlanType.SKIP) throw unexpected("type", pe.type, name, info);
        } else if(!pe.attribute && pe.type != null) {
          throw unexpected("type", pe.type, name, info);
        }
      });
    }
    return plan;
  }

  /**
   * Encodes the local part of a map key with SQL/XML name escaping.
   * @param key key
   * @param prefixed preserve the prefix of a prefixed name
   * @return encoded key
   */
  static byte[] encode(final byte[] key, final boolean prefixed) {
    final int kl = key.length;
    if(kl > 1 && key[0] == 'Q' && key[1] == '{') {
      final int c = Token.indexOf(key, '}');
      if(c != -1 && Token.indexOf(key, '{', 2) == -1) {
        return Token.concat(Token.substring(key, 0, c + 1), encode(Token.substring(key, c + 1)));
      }
    }
    final int c = Token.indexOf(key, ':');
    if(c != -1 && (prefixed || Token.eq(Token.substring(key, 0, c), Token.XML))) {
      return Token.concat(Token.substring(key, 0, c + 1), encode(Token.substring(key, c + 1)));
    }
    return encode(key);
  }

  /**
   * Encodes a local name with SQL/XML name escaping.
   * @param local local name
   * @return encoded name
   */
  private static byte[] encode(final byte[] local) {
    final int ll = local.length;
    if(ll == 0) return ESC_EMPTY;
    if(XMLToken.isNCName(local) && Token.indexOf(local, ESC) == -1) return local;
    return encode(Token.cps(local));
  }

  /**
   * Encodes the codepoints of a non-empty local name with SQL/XML name escaping.
   * @param cps codepoints
   * @return encoded name
   */
  private static byte[] encode(final int[] cps) {
    final int cl = cps.length;
    final TokenBuilder tb = new TokenBuilder(cl);
    for(int c = 0; c < cl; c++) {
      final int cp = cps[c];
      final boolean underscore = cp == '_' && c + 1 < cl && cps[c + 1] == 'x';
      if(!underscore && (c == 0 ? XMLToken.isNCStartChar(cp) : XMLToken.isNCChar(cp))) {
        tb.add(cp);
      } else {
        tb.add(ESC).add(Token.hex(cp, cp > 0xFFFF ? 6 : 4)).add('_');
      }
    }
    return tb.finish();
  }

  /**
   * Decodes a local name with SQL/XML name escaping.
   * @param local local name
   * @return decoded name
   */
  static byte[] decode(final byte[] local) {
    if(Token.eq(local, ESC_EMPTY)) return Token.EMPTY;
    if(Token.indexOf(local, ESC) == -1) return local;
    final int ll = local.length;
    final IntList cps = new IntList(ll);
    for(int l = 0; l < ll;) {
      // escape sequence: _x, 4 or 6 hex digits, _
      if(local[l] == '_' && l + 1 < ll && local[l + 1] == 'x') {
        int e = l + 2, cp = 0;
        for(int d; e < ll && e - l - 2 < 6 && (d = Token.dec(local[e])) != -1; e++) {
          cp = cp << 4 | d;
        }
        final int hl = e - l - 2;
        if((hl == 4 || hl == 6) && e < ll && local[e] == '_') {
          cps.add(cp);
          l = e + 1;
          continue;
        }
      }
      cps.add(Token.cp(local, l));
      l += Token.cl(local, l);
    }
    // only decode names that the encoding rules would produce for a valid key
    final int[] key = cps.finish();
    if(!Token.eq(encode(key), local)) return local;
    final TokenBuilder tb = new TokenBuilder(ll);
    for(final int cp : key) {
      if(!XMLToken.valid11(cp)) return local;
      tb.add(cp);
    }
    return tb.finish();
  }

  /**
   * Parses a name in the format {@code local} or {@code Q{uri}local}.
   * @param token token
   * @param shared shared data references
   * @return QName, or {@code null} if the token has another format
   */
  private static QNm name(final byte[] token, final SharedData shared) {
    if(XMLToken.isNCName(token)) return shared.qName(token);
    final byte[][] parsed = QNm.parseExpanded(token, false);
    return parsed != null && XMLToken.isNCName(parsed[0]) ? shared.qName(parsed[0], parsed[1]) :
      null;
  }

  /**
   * Returns the map of a plan value.
   * @param value value
   * @param info input info (can be {@code null})
   * @return map
   * @throws QueryException query exception
   */
  private static XQMap map(final Value value, final InputInfo info) throws QueryException {
    if(value instanceof final XQMap map) return map;
    throw typeError(value, Types.MAP, info);
  }

  /**
   * Returns the string of a plan value.
   * @param value value
   * @param info input info (can be {@code null})
   * @return string
   * @throws QueryException query exception
   */
  private static byte[] token(final Value value, final InputInfo info) throws QueryException {
    if(value instanceof final Item item && item.type.isStringOrUntyped()) return item.string(info);
    throw typeError(value, BasicType.STRING, info);
  }

  /**
   * Returns an exception for a missing plan key.
   * @param key key
   * @param name node name
   * @param info input info (can be {@code null})
   * @return exception
   */
  private static QueryException missing(final String key, final QNm name, final InputInfo info) {
    return INVALIDOPTION_X.get(info, Util.info("Missing key '%' (node: %).", key, name));
  }

  /**
   * Returns an exception for an unexpected plan key.
   * @param key key
   * @param value value
   * @param name node name
   * @param info input info (can be {@code null})
   * @return exception
   */
  private static QueryException unexpected(final String key, final Object value, final QNm name,
      final InputInfo info) {
    return INVALIDOPTION_X.get(info, Util.info("Unexpected key '%':'%' (node: %).", key, value,
        name));
  }

  /**
   * Returns the plan entry for an element name, falling back to the wildcard entry.
   * @param name element name
   * @param plan plan
   * @return entry, or {@code null} if the plan has no entry for this element
   */
  static PlanEntry entry(final QNm name, final Plan plan) {
    final PlanEntry pe = plan.entries.get(name);
    return pe != null ? pe : plan.entries.get(QNm.EMPTY);
  }

  /**
   * Returns a plan entry for the specified nodes.
   * @param nodes nodes
   * @return entry
   */
  static PlanEntry entry(final GNode... nodes) {
    final PlanEntry pe = new PlanEntry();
    final GNodeList attributes = children(Kind.ATTRIBUTE, nodes);
    final GNodeList elements = children(Kind.ELEMENT, nodes);
    final GNodeList texts = children(Kind.TEXT, nodes);
    if(elements.isEmpty() && texts.isEmpty()) {
      pe.layout = attributes.isEmpty() ? PlanLayout.EMPTY : PlanLayout.EMPTY_PLUS;
    } else if(elements.isEmpty()) {
      pe.layout = attributes.isEmpty() ? PlanLayout.SIMPLE : PlanLayout.SIMPLE_PLUS;
      pe.type = PlanType.get(nodes);
    } else if(empty(texts)) {
      if(equalNames(elements) && Checks.any(nodes, node ->
          children(Kind.ELEMENT, node).size() > 1)) {
        pe.layout = attributes.isEmpty() ? PlanLayout.LIST : PlanLayout.LIST_PLUS;
        pe.child = elements.get(0).qname();
      } else if(Checks.all(nodes, PlanFn::differentNames)) {
        pe.layout = PlanLayout.RECORD;
      } else {
        pe.layout = PlanLayout.SEQUENCE;
      }
    } else {
      pe.layout = PlanLayout.MIXED;
    }
    return pe;
  }

  /**
   * Checks if the string values of all nodes are empty.
   * @param nodes node list
   * @return result of check
   */
  static boolean empty(final GNodeList nodes) {
    return Checks.all(nodes, node -> Token.normalize(node.string()).length == 0);
  }

  /**
   * Returns the children of the specified type.
   * @param kind kind to be found
   * @param nodes nodes
   * @return children
   */
  static GNodeList children(final Kind kind, final GNode... nodes) {
    final GNodeList list = new GNodeList();
    for(final GNode node : nodes) {
      if(kind == Kind.ATTRIBUTE) {
        for(final GNode child : node.attributeIter()) {
          if(!Token.eq(child.qname().uri(), QueryText.XSI_URI)) list.add(child);
        }
      } else {
        for(final GNode child : node.childIter()) {
          if(child.kind() == kind) list.add(child);
        }
      }
    }
    return list;
  }

  /**
   * Checks if the names of the children of the specified node are distinct.
   * @param node node
   * @return result of check
   */
  private static boolean differentNames(final GNode node) {
    final QNmSet names = new QNmSet();
    for(final GNode child : children(Kind.ELEMENT, node)) {
      if(!names.add(child.qname())) return false;
    }
    return !names.isEmpty();
  }

  /**
   * Checks if all element names are equal.
   * @param nodes element nodes
   * @return result of check
   */
  static boolean equalNames(final GNodeList nodes) {
    QNm name = null;
    for(final GNode node : nodes) {
      if(name == null) name = node.qname();
      else if(!name.eq(node.qname())) return false;
    }
    return true;
  }
}
