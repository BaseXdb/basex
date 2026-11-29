package org.basex.query.value.type;

import static org.basex.query.QueryError.*;

import java.io.*;
import java.util.regex.*;

import org.basex.api.dom.*;
import org.basex.build.*;
import org.basex.build.xml.*;
import org.basex.core.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.expr.path.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.type.Type.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.w3c.dom.*;
import org.w3c.dom.Text;

/**
 * Node kinds.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public enum Kind {
  /** GNode. */
  NODE("node", null, ID.NOD),

  /** JNode. */
  JNODE("jnode", NODE, ID.JND),

  /** XNode. */
  XNODE("xnode", NODE, ID.XND),

  /** Text. */
  TEXT("text", XNODE, ID.TXT) {
    @Override
    public XNode cast(final Object value, final InputInfo info) {
      if(value instanceof final BXText text) return text.getNode();
      if(value instanceof final Text text) return new FTxt(text);
      return new FTxt(Token.token(value));
    }
  },

  /** Processing instruction. */
  PROCESSING_INSTRUCTION("processing-instruction", XNODE, ID.PI) {
    @Override
    public XNode cast(final Object value, final InputInfo info) throws QueryException {
      if(value instanceof final BXPI pi) return pi.getNode();
      if(value instanceof final ProcessingInstruction pi) return new FPI(pi);
      final Matcher m = matcher("<\\?(.*?) (.*)\\?>", value, info);
      return new FPI(new QNm(m.group(1)), Token.token(m.group(2)));
    }
  },

  /** Element. */
  ELEMENT("element", XNODE, ID.ELM) {
    @Override
    public GNode cast(final Object value, final InputInfo info) throws QueryException {
      if(value instanceof final BXElem elem) return elem.getNode();
      if(value instanceof final Element elem) return FElem.build(elem, null).finish();
      try {
        final DBNode doc = new DBNode(new IOContent(Token.token(value)));
        return doc.childIter(NodeTest.ELEMENT, false).next();
      } catch(final IOException ex) {
        throw NODEERR_X_X.get(info, this, ex);
      }
    }
  },

  /** Document. */
  DOCUMENT("document-node", XNODE, ID.DOC) {
    @Override
    public XNode cast(final Object value, final InputInfo info) throws QueryException {
      if(value instanceof final BXDoc doc) return doc.getNode();
      try {
        if(value instanceof final Document doc) {
          return new DBNode(MemBuilder.build(new DOMWrapper(doc, new MainOptions())));
        }
        if(value instanceof final DocumentFragment df) {
          final String bu = df.getBaseURI();
          return FDoc.build(bu != null ? bu : "", df).finish();
        }
        final byte[] token = Token.token(value);
        return Token.startsWith(token, '<') ? new DBNode(new IOContent(token)) :
          FDoc.build().text(token).finish();
      } catch(final IOException ex) {
        throw NODEERR_X_X.get(info, this, ex);
      }
    }
  },

  /** Attribute. */
  ATTRIBUTE("attribute", XNODE, ID.ATT) {
    @Override
    public XNode cast(final Object value, final InputInfo info) throws QueryException {
      if(value instanceof final BXAttr attr) return attr.getNode();
      if(value instanceof final Attr attr) return new FAttr(attr);
      final Matcher m = matcher(" ?(.*?)=\"(.*)\"", value, info);
      return new FAttr(new QNm(m.group(1)), Token.token(m.group(2)));
    }
  },

  /** Comment. */
  COMMENT("comment", XNODE, ID.COM) {
    @Override
    public XNode cast(final Object value, final InputInfo info) throws QueryException {
      if(value instanceof final BXComm comm) return comm.getNode();
      if(value instanceof final Comment comm) return new FComm(comm);
      final Matcher m = matcher("<!--(.*?)-->", value, info);
      return new FComm(Token.token(m.group(1)));
    }
  },

  /** Namespace. */
  NAMESPACE("namespace-node", XNODE, ID.NSP),

  /** Schema-element. */
  SCHEMA_ELEMENT("schema-element", XNODE, ID.SCE),

  /** Schema-attribute. */
  SCHEMA_ATTRIBUTE("schema-attribute", XNODE, ID.SCA);

  /** Name. */
  final byte[] name;
  /** Parent kind (can be {@code null}). */
  final Kind parent;
  /** Type ID. */
  final ID id;

  /**
   * Constructor.
   * @param name name
   * @param parent parent kind (can be {@code null})
   * @param id type ID
   */
  Kind(final String name, final Kind parent, final ID id) {
    this.name = Token.token(name);
    this.parent = parent;
    this.id = id;
  }

  /** Cached kinds. */
  static final TokenObjectMap<Kind> KINDS = new TokenObjectMap<>();

  static {
    for(final Kind kind : Kind.values()) KINDS.put(kind.name, kind);
  }

  /**
   * Finds and returns the specified node type.
   * @param qname name of type
   * @return kind or {@code null}
   */
  public static Kind get(final QNm qname) {
    return qname.uri().length == 0 ? KINDS.get(qname.local()) : null;
  }

  /**
   * Casts the specified Java value to a node of this kind.
   * @param value Java value
   * @param info input info (can be {@code null})
   * @return cast value
   * @throws QueryException query exception
   */
  GNode cast(final Object value, final InputInfo info) throws QueryException {
    throw FUNCCAST_X_X.get(info, this, value);
  }

  /**
   * Creates a matcher for the specified pattern or raises an error.
   * @param pattern pattern
   * @param value value
   * @param info input info (can be {@code null})
   * @return matcher
   * @throws QueryException query exception
   */
  final Matcher matcher(final String pattern, final Object value, final InputInfo info)
      throws QueryException {
    final Matcher m = Pattern.compile(pattern).matcher(Token.string(Token.token(value)));
    if(m.find()) return m;
    throw NODEERR_X_X.get(info, this, value);
  }

  /**
   * Checks if this is an instance of the specified kind.
   * @param kind kind to check
   * @return result of check
   */
  public final boolean instanceOf(final Kind kind) {
    for(Kind k = this; k != null; k = k.parent) {
      if(k == kind) return true;
    }
    return false;
  }

  /**
   * Computes the union between this kind and the given one, i.e. the least common ancestor
   * of both kinds in the hierarchy.
   * @param kind other kind
   * @return union kind
   */
  public final Kind union(final Kind kind) {
    return kind.instanceOf(this) ? this : parent != null ? parent.union(kind) : NODE;
  }

  /**
   * Checks if this is one of the specified kinds.
   * @param kind1 first kind
   * @param kind2 second kind
   * @return result of check
   */
  public boolean oneOf(final Kind kind1, final Kind kind2) {
    return this == kind1 || this == kind2;
  }

  /**
   * Checks if this is one of the specified kinds.
   * @param kind1 first kind
   * @param kind2 second kind
   * @param kind3 third kind
   * @return result of check
   */
  public boolean oneOf(final Kind kind1, final Kind kind2, final Kind kind3) {
    return this == kind1 || this == kind2 || this == kind3;
  }

  /**
   * Checks if this is one of the specified kinds.
   * @param kind1 first kind
   * @param kind2 second kind
   * @param kind3 third kind
   * @param kind4 fourth kind
   * @return result of check
   */
  public boolean oneOf(final Kind kind1, final Kind kind2, final Kind kind3, final Kind kind4) {
    return this == kind1 || this == kind2 || this == kind3 || this == kind4;
  }

  /**
   * Checks if this is one of the specified kinds.
   * @param kinds kinds
   * @return result of check
   */
  public boolean oneOf(final Kind... kinds) {
    for(final Kind kind : kinds) {
      if(this == kind) return true;
    }
    return false;
  }

  /**
   * Checks if nodes of this kind have no children and can never be parents.
   * @return result of check
   */
  public boolean leaf() {
    return oneOf(ATTRIBUTE, COMMENT, NAMESPACE, PROCESSING_INSTRUCTION, TEXT);
  }

  /**
   * Returns a node type description.
   * @return kind
   */
  public String description() {
    return Token.string(name).replace("-node", "");
  }

  /**
   * Returns a string representation with the specified argument.
   * @param arg argument
   * @return string representation
   */
  public String toString(final String arg) {
    return new TokenBuilder().add(name).add('(').add(arg).add(')').toString();
  }

  @Override
  public String toString() {
    return toString("");
  }
}
