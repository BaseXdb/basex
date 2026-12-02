package org.basex.query.value.node;

import static org.basex.query.QueryError.*;
import static org.basex.query.util.DeepEqualOptions.*;
import static org.basex.query.value.type.Kind.*;

import java.io.*;
import java.util.function.*;

import org.basex.api.dom.*;
import org.basex.core.*;
import org.basex.core.jobs.*;
import org.basex.data.*;
import org.basex.io.out.*;
import org.basex.io.out.DataOutput;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.*;
import org.basex.query.expr.path.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.util.collation.*;
import org.basex.query.util.list.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * XML node.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class XNode extends GNode {
  /** QName: xml:base. */
  static final QNm XML_BASE = new QNm(QueryText.BASE, QueryText.XML_URI);
  /** Node Types. */
  private static final NodeType[] TYPES = {
    NodeType.DOCUMENT, NodeType.ELEMENT, NodeType.TEXT, NodeType.ATTRIBUTE,
    NodeType.COMMENT, NodeType.PROCESSING_INSTRUCTION
  };

  /**
   * Constructor.
   * @param type item type
   */
  XNode(final NodeType type) {
    super(type);
  }

  /**
   * Constructor with a pre-allocated node ID.
   * @param type item type
   * @param id node ID
   */
  XNode(final NodeType type, final int id) {
    super(type, id);
  }

  @Override
  public void write(final DataOutput out) throws IOException {
    final ArrayOutput ao = new ArrayOutput();
    Serializer.get(ao).serialize(this);
    out.writeToken(ao.finish());
  }

  @Override
  public final boolean bool(final InputInfo ii) {
    return true;
  }

  @Override
  public final byte[] string(final InputInfo ii) {
    return string();
  }

  @Override
  public final Expr simplifyFor(final Simplify mode, final CompileContext cc)
      throws QueryException {
    Expr expr = this;
    if(mode.stringifying()) {
      // string(<a>A</a>) → string('A')
      expr = Str.get(string());
    } else if(mode.oneOf(Simplify.DATA, Simplify.NUMBER)) {
      // data(<a>A</a>) → data(xs:untypedAtomic('A'))
      expr = atomItem(cc.qc, null);
    }
    return cc.simplify(this, expr, mode);
  }

  @Override
  public final boolean comparable(final Item item) {
    return item.type.isStringOrUntyped();
  }

  @Override
  public final int compare(final Item item, final Collation coll, final boolean transitive,
      final QueryContext qc, final InputInfo ii) throws QueryException {
    return item.type.isStringOrUntyped() ?
      Token.compare(string(), item.string(ii), coll) :
      -item.compare(this, coll, transitive, qc, ii);
  }

  @Override
  public final boolean deepEqual(final Item item, final DeepEqual deep) throws QueryException {
    if(!(item instanceof final XNode node2)) return false;

    final Kind kind1 = kind(), kind2 = node2.kind();
    if(kind1 != kind2) return false;
    final XNode node1 = this;
    if(node1.is(node2)) return true;

    QNm name1 = node1.qname(), name2 = node2.qname();
    if(kind1 == NAMESPACE) return name1.eq(name2) && Token.eq(node1.string(), node2.string());

    // compare names
    final DeepEqualOptions options = deep.options;
    if(name1 != null && (!name1.eq(name2) ||
        options.get(NAMESPACE_PREFIXES) && !name1.eqPrefix(name2)
    )) return false;
    // compare values
    if(kind1.oneOf(TEXT, COMMENT, PROCESSING_INSTRUCTION, ATTRIBUTE) &&
        !Token.eq(node1.string(), node2.string(), deep)) return false;
    // compare base URIs
    if(options.get(BASE_URI)) {
      if(deep.nested) return Token.eq(node1.baseURI(), node2.baseURI());
      final Uri uri1 = node1.baseURI(Uri.EMPTY, true, deep.info);
      final Uri uri2 = node2.baseURI(Uri.EMPTY, true, deep.info);
      if(!uri1.eq(uri2)) return false;
    }
    if(kind1 == ELEMENT) {
      // compare attributes
      final BasicNodeIter iter1 = node1.attributeIter();
      BasicNodeIter iter2 = node2.attributeIter();
      if(iter1.size() != iter2.size()) return false;

      for(GNode attr1; (attr1 = iter1.next()) != null;) {
        name1 = attr1.qname();
        for(GNode attr2;;) {
          attr2 = iter2.next();
          if(attr2 == null) return false;
          name2 = attr2.qname();
          if(name1.eq(name2)) {
            final Bln eq = deep.itemsEqual(attr1, attr2);
            if(eq == Bln.TRUE || eq == null &&
                (!options.get(NAMESPACE_PREFIXES) || name1.eqPrefix(name2)) &&
                Token.eq(attr1.string(), attr2.string(), deep)) break;
            return false;
          }
        }
        iter2 = node2.attributeIter();
      }

      // compare namespaces (nested elements with equal declarations share the equal parent scope)
      if(options.get(IN_SCOPE_NAMESPACES)) {
        final Atts inh1 = node1.nsInherited(), inh2 = node2.nsInherited();
        final boolean same = deep.nested && node1.namespaces().equals(node2.namespaces()) &&
            (inh1 == null ? inh2 == null : inh1.equals(inh2));
        if(!same && !node1.nsScopeXML().equals(node2.nsScopeXML())) return false;
      }
    } else if(kind1 != DOCUMENT) {
      return true;
    }

    final Function<XNode, GNodeList> children = node -> {
      final GNodeList nl = new GNodeList();
      for(final GNode child : node.childIter()) {
        if(deep.qc != null) deep.qc.checkStop();
        final Kind kind = child.kind();
        if((kind != PROCESSING_INSTRUCTION || options.get(PROCESSING_INSTRUCTIONS)) &&
            (kind != COMMENT || options.get(COMMENTS))) {
          nl.add(kind != TEXT || nl.isEmpty() || nl.peek().kind() != TEXT ? child :
            new FTxt(Token.concat(nl.pop().string(), child.string())));
        }
      }
      if(options.get(WHITESPACE) != Whitespace.PRESERVE && !preserve()) {
        for(int n = nl.size() - 1; n >= 0; n--) {
          final GNode child = nl.get(n);
          if(child.kind() == TEXT && Token.ws(child.string())) nl.remove(n);
        }
      }
      return nl;
    };

    final GNodeList list1 = children.apply(node1), list2 = children.apply(node2);
    final int size1 = list1.size();
    if(size1 != list2.size()) return false;
    deep.nested = true;

    // respect order
    if(name1 == null || !options.unordered(name1)) {
      for(final NodeIter iter1 = list1.iter(), iter2 = list2.iter();;) {
        if(deep.qc != null) deep.qc.checkStop();
        final GNode child1 = iter1.next();
        if(child1 == null) return true;
        final GNode child2 = iter2.next();
        if(!deep.equal(child1, child2)) return deep.different(child1, child2);
      }
    }

    // ignore order
    for(int l1 = size1 - 1; l1 >= 0; l1--) {
      boolean found = false;
      for(int l2 = list2.size() - 1; !found && l2 >= 0; l2--) {
        if(deep.qc != null) deep.qc.checkStop();
        if(deep.equal(list1.get(l1), list2.get(l2))) {
          list2.remove(l2);
          found = true;
        }
      }
      if(!found) return deep.different(list1.get(l1), null);
    }
    return true;
  }

  /**
   * Returns if whitespace needs to be preserved.
   * @return result of check
   */
  private boolean preserve() {
    final QNm xs = new QNm(XMLToken.XML_SPACE, QueryText.XML_URI);
    for(XNode node = this; node != null; node = node.parent()) {
      if(node.kind() == ELEMENT) {
        final byte[] v = node.attribute(xs);
        if(v != null) return Token.eq(v, XMLToken.PRESERVE);
      }
    }
    return false;
  }

  @Override
  public final Item atomValue(final QueryContext qc, final InputInfo ii) {
    return atomItem(qc, ii);
  }

  @Override
  public final Item atomItem(final QueryContext qc, final InputInfo ii) {
    return kind().oneOf(PROCESSING_INSTRUCTION, COMMENT, NAMESPACE) ? Str.get(string()) :
      Atm.get(string());
  }

  @Override
  public abstract XNode materialize(Predicate<Data> test, boolean funcs, InputInfo ii,
      QueryContext qc) throws QueryException;

  @Override
  public final XNode materialize(final Predicate<Data> test, final InputInfo ii,
      final QueryContext qc) throws QueryException {
    return materialize(test, false, ii, qc);
  }

  @Override
  public final boolean materialized(final Predicate<Data> test, final boolean funcs,
      final InputInfo ii) {
    return test.test(data());
  }

  /**
   * Creates a database node copy from this node.
   * @param qc query context
   * @return database node
   * @throws QueryException query exception
   */
  public final DBNode copy(final QueryContext qc) throws QueryException {
    return copy(qc.context.sharedMeta(), qc);
  }

  /**
   * Creates a database node copy from this node.
   * @param options main options
   * @param job interruptible job (can be {@code null})
   * @return database node
   * @throws QueryException query exception
   */
  public final DBNode copy(final MainOptions options, final Job job) throws QueryException {
    return copy(new MetaData(options), job);
  }

  /**
   * Creates a database node copy from this node.
   * @param meta meta data
   * @param job interruptible job (can be {@code null})
   * @return database node
   * @throws QueryException query exception
   */
  private DBNode copy(final MetaData meta, final Job job) throws QueryException {
    final MemData data = new MemData(meta);
    new DataBuilder(data, job).build(this);
    return new DBNode(data);
  }

  @Override
  public byte[] name() {
    return null;
  }

  @Override
  public QNm qname() {
    return null;
  }

  /**
   * Returns all namespaces defined for the node.
   * Overridden by {@link FElem} and {@link DBNode}.
   * @return namespace array or {@code null}
   */
  public Atts namespaces() {
    return null;
  }

  /**
   * Returns namespaces inherited from enclosing constructors.
   * @return namespaces or {@code null}
   */
  public Atts nsInherited() {
    return null;
  }

  /**
   * Returns the value of a single text child.
   * @return value, or {@code null} if the children are not a single text node
   */
  public byte[] textValue() {
    return null;
  }

  @Override
  public final BasicNodeIter namespaceIter(final Test test) {
    if(kind() != ELEMENT) return BasicNodeIter.EMPTY;

    // in-scope namespaces, sorted by prefix (see #compareNSpace)
    final Atts atts = nsScopeXML();
    final int as = atts.size();
    final GNodeList list = new GNodeList(as);
    for(int a = 0; a < as; a++) {
      final FNSpace nspace = new FNSpace(atts.name(a), atts.value(a), this);
      if(test == null || test.matches(nspace)) list.add(nspace);
    }
    return list.sort((n1, n2) -> Token.compare(n1.name(), n2.name()), true).iter();
  }

  /**
   * Returns the DTD type flags of an attribute ({@link Data#IS_ID}, {@link Data#IS_IDREFS}).
   * @return type flags
   */
  public int attrType() {
    return 0;
  }

  /**
   * Returns a copy of the in-scope namespaces.
   * @return namespaces
   */
  public final Atts nsScope() {
    final Atts ns = new Atts();
    for(XNode node = this; node != null; node = node.parent()) {
      final Atts nsp = node.namespaces();
      if(nsp != null) ns.addMissing(nsp);
      // frozen inherited set: add it and stop ascending (constructed/no-inherit boundary)
      final Atts inherited = node.nsInherited();
      if(inherited != null) {
        ns.addMissing(inherited);
        break;
      }
    }
    return ns.declared();
  }

  /**
   * Adds undeclarations for the namespaces of the parent that are not in scope of this element.
   * @param ns namespaces declared by this element
   * @return namespaces, or a copy with the undeclarations
   */
  public final Atts nsUndeclare(final Atts ns) {
    final XNode parent = parent();
    final Atts inherited = nsInherited();
    if(parent == null || inherited == null) return ns;
    // nothing to undeclare if the parent shares the inherited namespaces and declares none
    final Atts declared = parent.namespaces();
    if(declared == null || declared.isEmpty() && inherited == parent.nsInherited()) return ns;
    final Atts pscope = parent.nsScope();
    Atts atts = ns;
    final int ps = pscope.size();
    for(int p = 0; p < ps; p++) {
      final byte[] prefix = pscope.name(p), uri = pscope.value(p);
      if(uri.length == 0 || atts.contains(prefix)) continue;
      final byte[] own = uri(prefix);
      if(own == null || own.length == 0) {
        if(atts == ns) atts = new Atts(ns);
        atts.add(prefix, Token.EMPTY);
      }
    }
    return atts;
  }

  /**
   * Returns the in-scope namespace bindings, including the xml prefix and without undeclarations.
   * @return namespaces
   */
  public final Atts nsScopeXML() {
    final Atts ns = nsScope();
    final int d = ns.get(Token.EMPTY);
    if(d != -1 && ns.value(d).length == 0) ns.remove(d);
    return ns.contains(Token.XML) ? ns : ns.add(Token.XML, QueryText.XML_URI);
  }

  /**
   * Indicates if the node may inherit namespaces from ancestors or enclosing constructors.
   * @return result of check
   */
  public final boolean inherits() {
    final Atts inherited = nsInherited();
    return parent() != null || inherited != null && !inherited.isEmpty();
  }

  /**
   * Returns the namespaces whose prefixes are used by the name of the element or its attributes.
   * @param ns namespaces
   * @return used namespaces (the input if all are used)
   */
  public final Atts usedNamespaces(final Atts ns) {
    Atts used = null;
    final int size = ns.size();
    for(int n = 0; n < size; n++) {
      final byte[] prefix = ns.name(n);
      if(usesPrefix(prefix)) {
        if(used != null) used.add(prefix, ns.value(n));
      } else if(used == null) {
        // first unused namespace: copy the preceding ones
        used = new Atts(ns);
        used.size(n);
      }
    }
    return used != null ? used : ns;
  }

  /**
   * Indicates if a prefix is used by the name of the element or one of its attributes.
   * @param prefix prefix
   * @return result of check
   */
  private boolean usesPrefix(final byte[] prefix) {
    if(qname().eqPrefix(prefix)) return true;
    // unprefixed attributes are in no namespace
    if(prefix.length == 0) return false;
    for(final GNode attr : attributeIter()) {
      if(attr.qname().eqPrefix(prefix)) return true;
    }
    return false;
  }

  /**
   * Recursively finds the URI for the specified prefix.
   * @param prefix prefix
   * @return URI or {@code null}
   */
  public final byte[] uri(final byte[] prefix) {
    final Atts ns = namespaces();
    if(ns != null) {
      byte[] u = ns.value(prefix);
      final Atts inherited = nsInherited();
      if(u == null && inherited != null) u = inherited.value(prefix);
      // undeclared prefix (XML 1.1)
      if(u != null) return u.length == 0 && prefix.length != 0 ? null : u;
      if(inherited == null) {
        final XNode n = parent();
        if(n != null) return n.uri(prefix);
      }
    }
    return prefix.length == 0 ? Token.EMPTY : null;
  }

  /**
   * Returns the base URI of the node.
   * @return base URI
   */
  public byte[] baseURI() {
    return Token.EMPTY;
  }

  /**
   * Returns the base URI of the node without its own {@code xml:base} attribute.
   * @return base URI (empty if unknown)
   * @throws QueryException query exception
   */
  public byte[] contextBaseURI() throws QueryException {
    final XNode parent = parent();
    if(parent != null) return parent.baseURI(Uri.EMPTY, true, null).string();
    return attribute(XML_BASE) == null ? baseURI(Uri.EMPTY, true, null).string() : Token.EMPTY;
  }

  /**
   * Returns the document URI of the node.
   * @return document URI
   */
  public byte[] documentURI() {
    return Token.EMPTY;
  }

  /**
   * Returns the static base URI of a node.
   * @param base static base URI
   * @param empty return empty URI if a node has no base URI, or {@code null} otherwise
   * @param info input info (can be {@code null})
   * @return base URI or {@code null}
   * @throws QueryException query exception
   */
  public final Uri baseURI(final Uri base, final boolean empty, final InputInfo info)
      throws QueryException {

    // namespace nodes have no base URI; other leaf nodes inherit it from their parent
    final Kind kind = kind();
    if(kind == NAMESPACE || !kind.oneOf(ELEMENT, DOCUMENT) && parent() == null) {
      return empty ? Uri.EMPTY : null;
    }
    Uri uri = Uri.EMPTY;
    XNode nd = this;
    do {
      final Uri bu = Uri.get(nd.baseURI(), false);
      final boolean stored = nd.kind() == DOCUMENT && nd instanceof DBNode;
      if(!stored && !bu.isValid()) throw INVURI_X.get(info, nd.baseURI());
      uri = bu.resolve(uri);
      if(stored) break;
      nd = nd.parent();
    } while(!uri.isAbsolute() && nd != null);
    return nd == null || uri == Uri.EMPTY ? base.resolve(uri) : uri;
  }

  /**
   * Compares two nodes for their unique order.
   * @param node1 first node
   * @param node2 node to be compared
   * @return result of comparison (-1, 0, 1)
   */
  static int compare(final XNode node1, final XNode node2) {
    // cache parents of first node
    final GNodeList nl = new GNodeList();
    for(XNode node = node1; node != null; node = node.parent()) {
      if(node.is(node2)) return 1;
      nl.add(node);
    }
    // find the lowest common ancestor
    GNode c2 = node2;
    LOOP:
    for(GNode node = node2; (node = node.parent()) != null;) {
      if(node.is(node1)) return -1;
      final int is = nl.size();
      for(int i = 1; i < is; i++) {
        if(!nl.get(i).is(node)) continue;
        // check which node appears as first LCA child
        final GNode c1 = nl.get(i - 1);
        // attributes precede children
        final boolean ch1 = c1.isChild();
        if(ch1 != c2.isChild()) return ch1 ? 1 : -1;
        for(final GNode c : ch1 ? node.childIter() : node.attributeIter()) {
          if(c.is(c1)) return -1;
          if(c.is(c2)) return 1;
        }
        break LOOP;
      }
      c2 = node;
    }
    // distinct trees: compare roots, database trees first
    final XNode root1 = (XNode) nl.peek(), root2 = ((XNode) c2).root();
    final boolean db1 = root1 instanceof DBNode, db2 = root2 instanceof DBNode;
    return db1 == db2 ? root1.compare(root2) : db1 ? -1 : 1;
  }

  /**
   * Compares two nodes for their unique order, at least one of which is an attached
   * namespace node.
   * @param node1 first node
   * @param node2 node to be compared
   * @return result of comparison (-1, 0, 1)
   */
  static int compareNSpace(final XNode node1, final XNode node2) {
    // namespace nodes are generated on demand: compare their parent elements instead
    final XNode par1 = nspaceParent(node1), par2 = nspaceParent(node2);
    final int diff = (par1 != null ? par1 : node1).compare(par2 != null ? par2 : node2);
    if(diff != 0) return diff;
    // namespace nodes follow their element and precede its attributes and children
    if(par1 == null) return -1;
    if(par2 == null) return 1;
    return Integer.signum(Token.compare(node1.name(), node2.name()));
  }

  /**
   * Returns the parent element of an attached namespace node.
   * @param node node
   * @return parent element, or {@code null} if the node is not an attached namespace node
   */
  private static XNode nspaceParent(final XNode node) {
    return node instanceof FNSpace ? node.parent() : null;
  }

  @Override
  public final XNode root() {
    final XNode p = parent();
    return p == null ? this : p.root();
  }

  @Override
  public abstract XNode parent();

  /**
   * Sets the parent node.
   * @param par parent node
   */
  public abstract void parent(FNode par);

  /**
   * Indicates if the node has attributes.
   * @return result of test
   */
  public abstract boolean hasAttributes();

  /**
   * Returns the value of the specified attribute.
   * @param name attribute to be found
   * @return attribute value or {@code null}
   */
  public final byte[] attribute(final QNm name) {
    final BasicNodeIter iter = attributeIter();
    for(GNode node; (node = iter.next()) != null;) {
      if(node.qname().eq(name)) return node.string();
    }
    return null;
  }

  /**
   * Returns the numeric database node kind.
   * @return node kind
   */
  public int dbKind() {
    return dbKind(kind());
  }

  /**
   * Returns the numeric database node kind for a node kind.
   * @param kind node kind
   * @return node kind, or {@code -1} if no corresponding database kind exists
   */
  public static int dbKind(final Kind kind) {
    return switch(kind) {
      case DOCUMENT -> Data.DOC;
      case ELEMENT -> Data.ELEM;
      case TEXT -> Data.TEXT;
      case ATTRIBUTE -> Data.ATTR;
      case COMMENT -> Data.COMM;
      case PROCESSING_INSTRUCTION -> Data.PI;
      default -> -1;
    };
  }

  /**
   * Returns a node type for the specified database kind.
   * @param k database kind
   * @return node type
   */
  public static NodeType type(final int k) {
    return TYPES[k];
  }

  @Override
  public abstract BXNode toJava() throws QueryException;
}
