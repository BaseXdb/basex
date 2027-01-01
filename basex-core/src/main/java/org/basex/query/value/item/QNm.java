package org.basex.query.value.item;

import static org.basex.query.QueryError.*;
import static org.basex.util.Token.*;
import static org.basex.util.Token.normalize;

import java.io.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;

import javax.xml.namespace.*;

import org.basex.io.out.DataOutput;
import org.basex.query.*;
import org.basex.query.util.*;
import org.basex.query.util.collation.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * QName item ({@code xs:QName}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class QNm extends Item {
  /** QName: empty (invalid, used as internal placeholder). */
  public static final QNm EMPTY = new QNm(Token.EMPTY);
  /** EQName syntax. */
  private static final Pattern EQNAME = Pattern.compile("^Q\\{([^{}]*)\\}(.+)$");

  /** Name with optional prefix. */
  private final byte[] name;
  /** Prefix index. */
  private final int prefix;
  /** Namespace URI (can be {@code null}). */
  private byte[] uri;

  /**
   * Constructor.
   * @param name name (possibly prefixed)
   */
  public QNm(final byte[] name) {
    super(BasicType.QNAME);
    this.name = name;
    prefix = indexOf(name, ':');
  }

  /**
   * Constructor.
   * @param name name (possibly prefixed)
   */
  public QNm(final String name) {
    this(token(name));
  }

  /**
   * Constructor.
   * @param name name (possibly prefixed)
   * @param uri namespace URI (can be {@code null}, or an empty or non-empty string)
   */
  public QNm(final byte[] name, final byte[] uri) {
    this(name);
    uri(uri);
  }

  /**
   * Constructor.
   * @param name name (possibly prefixed)
   * @param uri namespace URI (can be {@code null}, or an empty or non-empty string)
   */
  public QNm(final String name, final byte[] uri) {
    this(token(name), uri);
  }

  /**
   * Constructor.
   * @param name name (possibly prefixed)
   * @param uri namespace URI (can be {@code null}, or an empty or non-empty string)
   */
  public QNm(final String name, final String uri) {
    this(token(name), uri == null ? null : token(uri));
  }

  /**
   * Constructor.
   * @param prefix prefix (can be empty)
   * @param local local name
   * @param uri namespace URI (can be {@code null}, or an empty or non-empty string)
   */
  public QNm(final byte[] prefix, final String local, final byte[] uri) {
    this(prefix, token(local), uri);
  }

  /**
   * Constructor.
   * @param prefix prefix (can be empty)
   * @param local local name
   * @param uri namespace URI (can be {@code null}, or an empty or non-empty string)
   */
  public QNm(final byte[] prefix, final byte[] local, final byte[] uri) {
    this(name(prefix, local), uri);
  }

  /**
   * Constructor, binding a statically known namespace.
   * If no namespace is found, the namespace URI is set to {@code null}.
   * @param name name (possibly prefixed)
   * @param sc static context
   */
  public QNm(final byte[] name, final StaticContext sc) {
    this(name);
    uri(sc.ns.resolveStatic(prefix()));
  }

  /**
   * Constructor for converting a Java QName.
   * @param name qname
   */
  public QNm(final QName name) {
    this(token(name.getPrefix()), name.getLocalPart(), token(name.getNamespaceURI()));
  }

  @Override
  public void write(final DataOutput out) throws IOException {
    out.writeToken(name);
    out.writeBool(uri != null);
    if(uri != null) out.writeToken(uri);
  }

  /**
   * Sets the URI of this QName.
   * @param u URI to be set (can be {@code null}, or an empty or non-empty string)
   */
  public void uri(final byte[] u) {
    uri = u;
  }

  /**
   * Returns the URI of this QName.
   * @return URI
   */
  public byte[] uri() {
    return uri == null ? Token.EMPTY : uri;
  }

  /**
   * Returns the URI of the given QName, or an empty string if {@code null}.
   * @param qnm name (can be {@code null})
   * @return URI
   */
  public static byte[] uri(final QNm qnm) {
    return qnm == null ? Token.EMPTY : qnm.uri();
  }

  /**
   * Checks if the URI of this QName has been explicitly set.
   * @return result of check
   */
  public boolean hasURI() {
    return uri != null;
  }

  @Override
  public byte[] string(final InputInfo ii) {
    return name;
  }

  /**
   * Returns the string value.
   * @return string value
   */
  public byte[] string() {
    return name;
  }

  @Override
  public boolean deepEqual(final Item item, final DeepEqual deep) throws QueryException {
    return atomicEqual(item) && (!deep.options.get(DeepEqualOptions.NAMESPACE_PREFIXES) ||
      eqPrefix((QNm) item));
  }

  /**
   * Compares the specified name.
   * @param qnm name to be compared
   * @return result of check
   */
  public boolean eq(final QNm qnm) {
    if(qnm == this) return true;
    if(uri == null && qnm.uri == null) return Token.eq(name, qnm.name);
    return eqLocal(qnm) && eqUri(qnm);
  }

  /**
   * Compares the namespace URI.
   * @param qnm name to be compared
   * @return result of check
   */
  public boolean eqUri(final QNm qnm) {
    return Token.eq(uri(), qnm.uri());
  }

  /**
   * Compares the local name without creating substrings.
   * @param qnm name to be compared
   * @return result of check
   */
  public boolean eqLocal(final QNm qnm) {
    return eqLocal(qnm.name, qnm.prefix + 1);
  }

  /**
   * Compares the local name without creating a substring.
   * @param local local name
   * @return result of check
   */
  public boolean eqLocal(final byte[] local) {
    return eqLocal(local, 0);
  }

  /**
   * Compares the local name with the remainder of a token.
   * @param token token
   * @param start start of the local name in the token
   * @return result of check
   */
  private boolean eqLocal(final byte[] token, final int start) {
    return Arrays.equals(name, prefix + 1, name.length, token, start, token.length);
  }

  /**
   * Compares the prefix without creating substrings.
   * @param qnm name to be compared
   * @return result of check
   */
  public boolean eqPrefix(final QNm qnm) {
    return eqPrefix(qnm.name, Math.max(qnm.prefix, 0));
  }

  /**
   * Compares the prefix without creating a substring.
   * @param pref prefix
   * @return result of check
   */
  public boolean eqPrefix(final byte[] pref) {
    return eqPrefix(pref, pref.length);
  }

  /**
   * Compares the prefix with the start of a token.
   * @param token token
   * @param end end of the prefix in the token
   * @return result of check
   */
  private boolean eqPrefix(final byte[] token, final int end) {
    return Arrays.equals(name, 0, Math.max(prefix, 0), token, 0, end);
  }

  @Override
  public int compare(final Item item, final Collation coll, final boolean transitive,
      final QueryContext qc, final InputInfo ii) throws QueryException {
    final QNm qnm;
    if(item instanceof final QNm q) {
      qnm = q;
    } else if(item.type.isUntyped() && ii != null && ii.ns() != null) {
      final byte[] nm = trim(item.string(ii));
      if(!XMLToken.isQName(nm)) throw FUNCCAST_X_X_X.get(ii, item.type, type, item);
      qnm = new QNm(nm, ii.ns().uri(Token.prefix(nm)));
      if(!qnm.hasURI() && qnm.hasPrefix()) throw NSDECL_X.get(ii, qnm.prefix());
    } else {
      throw compareError(this, item, ii);
    }
    final int c = Token.compare(uri(), qnm.uri());
    return c != 0 ? c : Token.compare(local(), qnm.local());
  }

  /**
   * Checks if the name contains a prefix.
   * @return result of check
   */
  public boolean hasPrefix() {
    return prefix != -1;
  }

  /**
   * Returns the prefix.
   * @return prefix
   */
  public byte[] prefix() {
    return prefix == -1 ? Token.EMPTY : substring(name, 0, prefix);
  }

  /**
   * Returns the local name.
   * @return local name
   */
  public byte[] local() {
    return prefix == -1 ? name : substring(name, prefix + 1);
  }

  /**
   * Returns a name string with the prefix of this name and the specified local name.
   * @param lcl local name
   * @return name as token
   */
  public byte[] withLocal(final byte[] lcl) {
    return name(prefix(), lcl);
  }

  /**
   * Returns a unique representation of the QName.
   * <ul>
   * <li> If a URI exists, the EQName notation is used.</li>
   * <li> Otherwise, the local name is returned.</li>
   * </ul>
   * @return QName as token
   */
  public byte[] unique() {
    return uri == null ? name : uri.length == 0 ? local() : eqName(uri, local());
  }

  /**
   * Returns an EQName representation.
   * @return QName as token
   */
  public byte[] eqName() {
    return eqName(uri(), local());
  }

  /**
   * Returns a unique representation of the QName.
   * @return QName as token
   * @see #prefixId(byte[])
   */
  public byte[] prefixId() {
    return prefixId(null);
  }

  /**
   * Returns a unique representation of the QName.
   * <ul>
   *   <li> Skips the prefix if the namespace of the QName equals the specified one.</li>
   *   <li> Returns a prefixed name if the namespace URI is statically known.</li>
   *   <li> Otherwise, {@link #unique()} is called.</li>
   * </ul>
   * @param ns default URI (can be {@code null})
   * @return QName as token
   */
  public byte[] prefixId(final byte[] ns) {
    final byte[] u = uri();
    if(ns != null && Token.eq(u, ns)) return local();
    final byte[] p = NSGlobal.prefix(u);
    return p.length != 0 ? name(p, local()) : unique();
  }

  /**
   * Returns the QName string if it has a prefix, or {@link #prefixId()} otherwise.
   * @return QName as token
   */
  public byte[] prefixString() {
    return hasPrefix() ? string() : prefixId();
  }

  /**
   * Returns the local name if the namespace matches the supplied default URI; otherwise behaves
   * like {@link #prefixString()}.
   * @param ns default URI (can be {@code null})
   * @return QName as token
   */
  public byte[] prefixString(final byte[] ns) {
    return ns != null && Token.eq(uri(), ns) ? local() : prefixString();
  }

  /**
   * Returns a representation as variable.
   * @return representation as variable
   */
  public byte[] varString() {
    return Token.concat("$", prefixString());
  }

  @Override
  public QName toJava() {
    return new QName(Token.string(uri()), Token.string(local()), Token.string(prefix()));
  }

  @Override
  public int hashCode() {
    return Token.hashCode(unique());
  }

  @Override
  public byte[] xdmInfo() {
    return new ByteList().add(typeId().asByte()).add(uri()).add(0).finish();
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final QNm qnm && eqUri(qnm) && Token.eq(name, qnm.name);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.token(concat('#', unique()));
  }

  // STATIC METHODS ===============================================================================

  /**
   * Converts a value to a QName, binding statically declared namespaces.
   * @param value value to parse
   * @param dflt default namespace (can be {@code null})
   * @param sc static context (can be {@code null})
   * @return QName
   * @throws QueryException query exception
   */
  public static QNm parse(final byte[] value, final byte[] dflt, final StaticContext sc)
      throws QueryException {
    return parse(value, dflt, sc != null ? sc.ns::resolveStatic : prefix -> null, null);
  }

  /**
   * Converts a value to a QName, binding namespaces known at the input position.
   * @param value value to parse
   * @param dflt default namespace (can be {@code null})
   * @param info input info
   * @return QName
   * @throws QueryException query exception
   */
  public static QNm parse(final byte[] value, final byte[] dflt, final InputInfo info)
      throws QueryException {
    final NSScope ns = info.ns();
    return parse(value, dflt, ns != null ? ns::uri : prefix -> null, info);
  }

  /**
   * Converts a value to a QName.
   * @param value value to parse
   * @param dflt default namespace (can be {@code null})
   * @param uris resolves the URI of a namespace prefix ({@code null} if the prefix is unbound)
   * @param info input info (can be {@code null})
   * @return QName
   * @throws QueryException query exception
   */
  private static QNm parse(final byte[] value, final byte[] dflt,
      final UnaryOperator<byte[]> uris, final InputInfo info) throws QueryException {

    final byte[][] parsed = parseExpanded(value, false);
    if(parsed != null) return new QNm(parsed[0], parsed[1]);

    final byte[] prefix = Token.prefix(value);
    byte[] uri = dflt;
    if(prefix.length != 0) {
      uri = uris.apply(prefix);
      if(uri == null) throw NOURI_X.get(info, prefix);
    }
    if(!XMLToken.isQName(value)) throw INVNAME_X.get(info, value);
    return new QNm(value, uri);
  }

  /**
   * Returns a name with an optional prefix.
   * @param prefix prefix (can be empty)
   * @param local local name
   * @return name
   */
  public static byte[] name(final byte[] prefix, final byte[] local) {
    return prefix.length > 0 ? concat(prefix, cpToken(':'), local) : local;
  }

  /**
   * Parses an EQName and returns its components.
   * @param value QName value
   * @param wc allow name wildcard
   * @return components: name and URI, or {@code null} if no QName is found
   */
  public static byte[][] parseExpanded(final byte[] value, final boolean wc) {
    final Matcher matcher = EQNAME.matcher(Token.string(value));
    if(matcher.matches()) {
      final byte[] uri = normalize(token(matcher.group(1))), name = token(matcher.group(2));
      if(wc && Token.eq(name, cpToken('*'))) return new byte[][] { null, uri };
      if(XMLToken.isQName(name)) return new byte[][] { name, uri };
    }
    return null;
  }

  /**
   * Returns an EQName representation.
   * @param uri URI
   * @param local local name
   * @return QName as token
   */
  public static byte[] eqName(final byte[] uri, final byte[] local) {
    final int ul = uri.length;
    final byte[] key = new byte[ul + 3 + local.length];
    key[0] = 'Q';
    key[1] = '{';
    Array.copyFromStart(uri, ul, key, 2);
    key[ul + 2] = '}';
    Array.copyFromStart(local, local.length, key, ul + 3);
    return key;
  }

  /**
   * Returns an EQName representation.
   * @param uri URI
   * @param local local name
   * @return QName as token
   */
  public static String eqName(final String uri, final String local) {
    return Strings.concat("Q{", uri, "}", local);
  }
}
