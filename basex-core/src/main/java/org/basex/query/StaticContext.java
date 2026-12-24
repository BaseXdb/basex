package org.basex.query;

import static org.basex.query.QueryError.*;
import static org.basex.util.Token.*;

import javax.xml.catalog.*;
import javax.xml.transform.*;
import javax.xml.transform.sax.*;

import org.basex.core.users.*;
import org.basex.io.*;
import org.basex.query.func.*;
import org.basex.query.util.*;
import org.basex.query.util.collation.*;
import org.basex.query.util.format.*;
import org.basex.query.util.hash.*;
import org.basex.query.util.parse.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.Util;
import org.basex.util.ft.*;
import org.basex.util.hash.*;
import org.xml.sax.*;

/**
 * This class contains the static context of an expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class StaticContext {
  /** Decimal formats. */
  public final TokenObjectMap<DecFormatter> decFormats = new TokenObjectMap<>();
  /** Declared named item types. */
  public final QNmMap<TypeDecl> types = new QNmMap<>();
  /** Public named item types of all library modules of the query. */
  private final QNmMap<TypeDecl> publics;
  /** Static and dynamic namespaces. */
  public final NSContext ns = new NSContext();
  /** Full-text options of the prolog (can be {@code null}). */
  private FTOpt ftOpt;
  /** Maximum permission of the code. */
  public final Perm maxPerm;

  /** Default collation (default collation ({@link QueryText#COLLATION_URI}): {@code null}). */
  public Collation collation;
  /** Default element/type namespace fixed flag. */
  public boolean elemNsFixed;
  /** Default element/type namespace ##any flag. */
  public boolean elemNsAny;
  /** Default element/type namespace. */
  public byte[] elemNS;
  /** Default function namespace. */
  public byte[] funcNS;
  /** Module path reported in errors, overriding the static base URI (can be {@code null}). */
  public String modulePath;
  /** Name of module (not assigned for main module). */
  public QNm module;
  /** URIs of modules loaded by the current file. */
  public final TokenSet imports = new TokenSet();

  /** Construction mode. */
  public boolean strip;
  /** Ordering mode. */
  public boolean ordered = true;
  /** Default order for empty sequences. */
  public boolean orderGreatest;
  /** Boundary-space policy. */
  public boolean spaces;
  /** Copy-namespaces mode: (no-)preserve. */
  public boolean preserveNS = true;
  /** Copy-namespaces mode: (no-)inherit. */
  public boolean inheritNS = true;
  /** Arithmetic mode: decimal (instead of double). */
  public boolean decimal;

  /** Static type of context value. */
  public SeqType ctxType;
  /** Custom URI resolver (can be {@code null}). */
  private UriResolver resolver;
  /** Sets an XML catalog URI resolver. */
  private final URIResolver uriResolver;

  /** Base URI of the working directory. */
  private static final Uri WORKDIR = Uri.get(Prop.WORKDIR.url());

  /** Static Base URI. */
  private Uri baseURI = Uri.EMPTY;
  /** IO representation of the static base URI (lazily assigned). */
  private IO baseIO;

  /**
   * Constructor.
   * @param qc query context
   */
  public StaticContext(final QueryContext qc) {
    maxPerm = qc.maxPerm;
    publics = qc.modules.publicTypes();
    resolver = qc.modules.resolver;
    uriResolver = qc.options().resolver().uriResolver();
  }

  /**
   * Declares a namespace.
   * A namespace is undeclared if the specified URI is an empty string.
   * The default element namespace is set if the specified prefix is empty.
   * @param prefix namespace prefix
   * @param uri namespace URI
   * @throws QueryException query exception
   */
  void namespace(final String prefix, final String uri) throws QueryException {
    final byte[] prefix1 = token(prefix);
    final byte[] u = token(uri);
    if(prefix1.length == 0) {
      elemNsAny = Token.eq(u, QueryText.ANY_URI);
      elemNS = elemNsAny || u.length == 0 ? null : u;
    } else if(u.length == 0) {
      ns.delete(prefix1);
    } else {
      ns.add(prefix1, u, null);
    }
  }

  /**
   * Indicates if namespaces or decimal formats have been declared.
   * @return result of check
   */
  boolean hasDecls() {
    return ns.list.size() != 0 || elemNS != null || elemNsAny || !decFormats.isEmpty();
  }

  /**
   * Returns the preferred numeric type.
   * @return {@link BasicType#DECIMAL} or {@link BasicType#DOUBLE}
   */
  public BasicType numericType() {
    return decimal ? BasicType.DECIMAL : BasicType.DOUBLE;
  }

  /**
   * Returns the static base URI.
   * @return base URI
   */
  public Uri baseURI() {
    return baseURI;
  }

  /**
   * Sets the static base URI.
   * @param uri URI to be set: an empty URI will be ignored, {@code null} invalidates the URI
   */
  public void baseURI(final String uri) {
    baseURI(uri, false);
  }

  /**
   * Sets the static base URI.
   * @param uri URI to be set: an empty URI will be ignored, {@code null} invalidates the URI
   * @param resolved URI has already been resolved, and must not be passed on to the XML catalog
   */
  public void baseURI(final String uri, final boolean resolved) {
    String string = "";
    if(uri != null) {
      // ignore empty URIs
      if(uri.isEmpty()) return;
      // working directory: adopt cached references
      if(uri.equals("./") && baseURI == Uri.EMPTY) {
        baseURI = WORKDIR;
        baseIO = Prop.WORKDIR;
        return;
      }
      // adopt original URIs that do not adhere to a known IO schema
      final IO io = IO.get(uri);
      string = io instanceof IOContent ? uri : (resolved ? io : resolveDefault(uri)).url();
      // #1062: check if specified URI points to a directory. if yes, add trailing slash
      if(!Strings.endsWith(string, '/') &&
        (Strings.endsWith(uri, '.') || Strings.endsWith(uri, '/'))) string += '/';
    }
    baseURI = Uri.get(string);
    baseIO = null;
  }

  /**
   * Returns an IO representation of the static base URI.
   * @return IO reference (can be {@code null})
   */
  public IO baseIO() {
    if(baseIO == null && baseURI != Uri.EMPTY) baseIO = IO.get(string(baseURI.string()));
    return baseIO;
  }

  /**
   * Assigns a custom URI resolver.
   * @param custom URI resolver
   */
  public void resolver(final UriResolver custom) {
    resolver = custom;
  }

  /**
   * Resolves the specified path against the base URI.
   * @param path to be resolved
   * @return resulting path
   */
  public IO resolve(final String path) {
    return resolve(path, (String) null);
  }

  /**
   * Returns an IO reference for the specified path.
   * If a base URI exists, it is merged with the path.
   * @param path file path
   * @param uri module namespace (can be {@code null}, only relevant for custom resolver)
   * @return io reference
   */
  public IO resolve(final String path, final String uri) {
    try {
      return resolve(path, uri, null);
    } catch(final QueryException ex) {
      throw new QueryRTException(ex);
    }
  }

  /**
   * Returns an IO reference for the specified resource location.
   * @param path location
   * @param uri module namespace (can be {@code null}, only relevant for custom resolver)
   * @return io reference, or {@code null} if the location cannot be resolved
   */
  public IO location(final String path, final String uri) {
    try {
      return location(path, uri, null);
    } catch(final QueryException ex) {
      throw new QueryRTException(ex);
    }
  }

  /**
   * Resolves the specified path against the base URI.
   * @param path to be resolved
   * @param info input info (can be {@code null})
   * @return resulting path
   * @throws QueryException query exception
   */
  public IO resolve(final String path, final InputInfo info) throws QueryException {
    return resolve(path, null, info);
  }

  /**
   * Resolves the specified path with the custom URI resolver, or against the base URI.
   * @param path to be resolved
   * @param uri module namespace (can be {@code null}, only relevant for custom resolver)
   * @param info input info (can be {@code null})
   * @return resulting path
   * @throws QueryException query exception
   */
  private IO resolve(final String path, final String uri, final InputInfo info)
      throws QueryException {
    final IO io = resolveCustom(path, uri, info);
    return io != null ? io : resolveDefault(path);
  }

  /**
   * Returns an IO reference for the specified resource location.
   * @param path location
   * @param uri module namespace (can be {@code null}, only relevant for custom resolver)
   * @param info input info (can be {@code null})
   * @return io reference, or {@code null} if the location cannot be resolved
   * @throws QueryException query exception
   */
  public IO location(final String path, final String uri, final InputInfo info)
      throws QueryException {
    final IO io = resolveCustom(path, uri, info);
    if(io != null) return io;
    // strings that are neither locations nor XML fragments cannot be resolved
    final IO dflt = resolveDefault(path);
    return dflt instanceof IOContent && !IO.isXml(path.trim()) ? null : dflt;
  }

  /**
   * Resolves the specified path with the custom URI resolver.
   * @param path file path
   * @param uri module namespace (can be {@code null})
   * @param info input info (can be {@code null})
   * @return io reference, or {@code null} if no custom resolver exists or applies
   * @throws QueryException query exception
   */
  private IO resolveCustom(final String path, final String uri, final InputInfo info)
      throws QueryException {
    if(resolver == null) return null;
    try {
      return resolver.resolve(path, uri, baseURI);
    } catch(final QueryException ex) {
      throw ex.info() == null ? ex.info(info) : ex;
    } catch(final RuntimeException ex) {
      throw IOERR_X.get(info, ex);
    }
  }

  /**
   * Resolves the specified path against the base URI, ignoring the custom URI resolver.
   * @param path file path
   * @return io reference
   */
  public IO resolveDefault(final String path) {
    final IO base = baseIO();
    // try to resolve the path against the XML catalog resolver
    if(uriResolver != null) {
      try {
        final Source s = uriResolver.resolve(path, base != null ? base.path() : null);
        final InputSource is = s instanceof final SAXSource ss ? ss.getInputSource() : null;
        final String id = is != null ? is.getSystemId() : null;
        if(id != null) return IO.get(id);
      } catch(final TransformerException | CatalogException ex) {
        Util.debug(ex);
      }
    }
    return base != null ? base.merge(path) : IO.get(path);
  }

  /**
   * Returns a decimal format.
   * @param name name
   * @param info input info (can be {@code null})
   * @return decimal format or {@code null}
   * @throws QueryException query exception
   */
  public synchronized DecFormatter decFormat(final QNm name, final InputInfo info)
      throws QueryException {
    final byte[] id = name.unique();
    DecFormatter df = decFormats.get(id);
    if(df != null) return df;
    // decimal formats for languages are not part of the declared formats
    if(!eq(id, EMPTY)) return DecFormatter.forLanguage(id, info);
    // lazy instantiation of default decimal format
    df = new DecFormatter();
    decFormats.put(id, df);
    return df;
  }

  /**
   * Returns the full-text options of the prolog.
   * @return full-text options
   */
  public FTOpt ftOpt() {
    if(ftOpt == null) ftOpt = new FTOpt();
    return ftOpt;
  }

  /**
   * Checks if the full-text options of the prolog are accepted by the visitor.
   * @param visitor visitor
   * @return result of check
   */
  public boolean acceptFTOpt(final ASTVisitor visitor) {
    return ftOpt == null || ftOpt.accept(visitor);
  }

  /**
   * Returns a declared named item type or a public type of an imported module.
   * @param name type name
   * @return type declaration (can be {@code null})
   */
  public TypeDecl typeDecl(final QNm name) {
    final TypeDecl td = types.get(name);
    return td != null || !imports.contains(name.uri()) ? td : publics.get(name);
  }

  /**
   * Returns a declared, imported or built-in named item type.
   * @param name type name
   * @return type, or {@code null} if it is unknown
   */
  public Type type(final QNm name) {
    final TypeDecl td = typeDecl(name);
    return td != null ? td.seqType.type : Records.BUILT_IN.get(name);
  }

  @Override
  public String toString() {
    return Util.className(this) + '[' + baseIO() + ']';
  }
}
