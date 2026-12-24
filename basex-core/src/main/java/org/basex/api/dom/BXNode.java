package org.basex.api.dom;

import static org.basex.util.Token.*;

import org.basex.data.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.iter.*;
import org.basex.query.util.list.*;
import org.basex.query.value.node.*;
import org.basex.query.value.type.*;
import org.w3c.dom.*;

/**
 * DOM - Node implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class BXNode implements Node {
  /** Node type mapping (see {@link Data} interface). */
  private static final short[] TYPES = {
    Node.DOCUMENT_NODE, Node.ELEMENT_NODE, Node.TEXT_NODE, Node.ATTRIBUTE_NODE,
    Node.COMMENT_NODE, Node.PROCESSING_INSTRUCTION_NODE, Node.CDATA_SECTION_NODE,
    Node.DOCUMENT_FRAGMENT_NODE
  };
  /** Node name mapping (see {@link Data} interface; {@code null}: name of the node). */
  private static final String[] NAMES = {
    "#document", null, "#text", null, "#comment", null, "#cdata-section", "#document-fragment"
  };
  /** Node reference. */
  final XNode nd;

  /**
   * Constructor.
   * @param nd node reference
   */
  BXNode(final XNode nd) {
    this.nd = nd;
  }

  /**
   * Creates a new DOM node instance for the input node.
   * @param node input node
   * @return DOM node, or {@code null} if input is no XML node
   */
  public static BXNode get(final GNode node) {
    return node instanceof final XNode xnode ? switch(node.kind()) {
      case DOCUMENT -> new BXDoc(xnode);
      case ELEMENT -> new BXElem(xnode);
      case TEXT -> new BXText(xnode);
      case COMMENT -> new BXComm(xnode);
      case PROCESSING_INSTRUCTION -> new BXPI(xnode);
      case ATTRIBUTE -> new BXAttr(xnode);
      default -> null;
    } : null;
  }

  @Override
  public final String getNodeName() {
    final String name = NAMES[kind()];
    return name != null ? name : string(nd.name());
  }

  @Override
  public final short getNodeType() {
    return TYPES[kind()];
  }

  /**
   * Returns a numeric value for the node kind.
   * Overridden by {@link BXCData}.
   * @return node kind
   */
  int kind() {
    return nd.dbKind();
  }

  @Override
  public String getNodeValue() {
    return null;
  }

  @Override
  public String getLocalName() {
    return null;
  }

  @Override
  public final BXNode cloneNode(final boolean deep) {
    try {
      return nd.toJava();
    } catch(final QueryException ex) {
      throw new DOMException(DOMException.NOT_SUPPORTED_ERR, ex.getLocalizedMessage());
    }
  }

  @Override
  public final short compareDocumentPosition(final Node node) {
    final XNode other = ((BXNode) node).nd;
    if(nd.is(other)) return 0;
    final boolean following = nd.compare(other) < 0;
    final int order = following ? DOCUMENT_POSITION_FOLLOWING : DOCUMENT_POSITION_PRECEDING;
    return (short) (order | (!nd.root().is(other.root()) ?
      DOCUMENT_POSITION_DISCONNECTED | DOCUMENT_POSITION_IMPLEMENTATION_SPECIFIC :
      contains(nd, other) ? DOCUMENT_POSITION_CONTAINED_BY :
      contains(other, nd) ? DOCUMENT_POSITION_CONTAINS : 0));
  }

  /**
   * Checks if a node is an ancestor of another node.
   * @param node possible ancestor
   * @param desc possible descendant
   * @return result of check
   */
  private static boolean contains(final XNode node, final XNode desc) {
    for(XNode n = desc.parent(); n != null; n = n.parent()) {
      if(n.is(node)) return true;
    }
    return false;
  }

  @Override
  public BXNNode getAttributes() {
    return null;
  }

  @Override
  public final String getBaseURI() {
    return IO.get(string(nd.baseURI())).url();
  }

  @Override
  public BXNList getChildNodes() {
    return new BXNList(finish(nd.childIter()));
  }

  @Override
  public BXNode getFirstChild() {
    return get(nd.childIter().next());
  }

  @Override
  public BXNode getLastChild() {
    GNode node = null;
    for(final GNode n : nd.childIter()) node = n;
    return get(node);
  }

  @Override
  public String getNamespaceURI() {
    return null;
  }

  @Override
  public BXNode getNextSibling() {
    return get(nd.followingSiblingIter(false).next());
  }

  @Override
  public BXNode getPreviousSibling() {
    return get(nd.precedingSiblingIter(false).next());
  }

  @Override
  public BXNode getParentNode() {
    return get(nd.parent());
  }

  @Override
  public final boolean hasChildNodes() {
    return getFirstChild() != null;
  }

  @Override
  public final boolean isSameNode(final Node node) {
    return node instanceof final BXNode bxn && bxn.nd.is(nd);
  }

  @Override
  public BXDoc getOwnerDocument() {
    final XNode root = nd.root();
    return root.kind() == Kind.DOCUMENT ? new BXDoc(root) : null;
  }

  @Override
  public final boolean hasAttributes() {
    return nd.hasAttributes();
  }

  @Override
  public final Object getFeature(final String feature, final String version) {
    return null;
  }

  @Override
  public String getPrefix() {
    return null;
  }

  @Override
  public final String getTextContent() {
    return string(nd.string());
  }

  @Override
  public final BXNode appendChild(final Node node) {
    throw readOnly();
  }

  @Override
  public final Object getUserData(final String name) {
    return null;
  }

  @Override
  public final boolean isSupported(final String name, final String version) {
    return false;
  }

  @Override
  public final BXNode insertBefore(final Node node, final Node ref) {
    throw readOnly();
  }

  @Override
  public final boolean isDefaultNamespace(final String uri) {
    throw notImplemented();
  }

  @Override
  public final boolean isEqualNode(final Node cmp) {
    throw notImplemented();
  }

  @Override
  public final String lookupNamespaceURI(final String prefix) {
    throw notImplemented();
  }

  @Override
  public final String lookupPrefix(final String uri) {
    throw notImplemented();
  }

  @Override
  public final void normalize() {
    throw readOnly();
  }

  @Override
  public final BXNode removeChild(final Node node) {
    throw readOnly();
  }

  @Override
  public final BXNode replaceChild(final Node node, final Node old) {
    throw readOnly();
  }

  @Override
  public final void setNodeValue(final String value) {
    throw readOnly();
  }

  @Override
  public final void setPrefix(final String prefix) {
    throw readOnly();
  }

  @Override
  public final void setTextContent(final String value) {
    throw readOnly();
  }

  @Override
  public final Object setUserData(final String name, final Object value,
      final UserDataHandler handler) {
    throw readOnly();
  }

  @Override
  public final String toString() {
    return '[' + getNodeName() + ": " + getNodeValue() + ']';
  }

  /**
   * Returns all nodes with the given element name.
   * @param name element name
   * @return nodes
   */
  final BXNList getElements(final String name) {
    final GNodeList list = new GNodeList();
    final byte[] nm = "*".equals(name) ? null : token(name);
    for(final GNode n : nd.descendantIter(false)) {
      if(n.kind() == Kind.ELEMENT && (nm == null || eq(nm, n.name()))) {
        list.add(n);
      }
    }
    return new BXNList(list);
  }

  /**
   * Returns a node cache with the specified nodes.
   * @param iter axis iterator
   * @return node cache
   */
  static GNodeList finish(final BasicNodeIter iter) {
    final GNodeList list = new GNodeList();
    for(final GNode n : iter) list.add(n);
    return list;
  }

  /**
   * Returns the internal node representation.
   * @return xquery node
   */
  public final XNode getNode() {
    return nd;
  }

  /**
   * Throws a DOM modification exception.
   * @return DOM exception
   */
  static DOMException readOnly() {
    return new DOMException(DOMException.NO_MODIFICATION_ALLOWED_ERR,
        "DOM implementation is read-only.");
  }

  /**
   * Throws a runtime exception for an unimplemented method.
   * @return runtime exception
   */
  static UnsupportedOperationException notImplemented() {
    return new UnsupportedOperationException();
  }
}
