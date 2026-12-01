package org.basex.query.util;

import static org.basex.util.Token.*;

import java.util.*;

import org.basex.core.*;
import org.basex.core.jobs.*;
import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.iter.*;
import org.basex.query.util.DataFTBuilder.*;
import org.basex.query.util.ft.*;
import org.basex.query.util.list.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Data builder. Provides methods for copying XML nodes into a main-memory database instance.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DataBuilder {
  /** Interruptible job. */
  private final Job job;
  /** Target data instance. */
  private final MemData data;
  /** Full-text result builder (can be {@code null}). */
  private DataFTBuilder ftbuilder;
  /** Copy-namespaces mode: drop namespaces that are not used by elements and attributes. */
  private boolean noPreserve;

  /**
   * Constructor.
   * @param data target data
   * @param job interruptible job (can be {@code null})
   */
  public DataBuilder(final MemData data, final Job job) {
    this.data = data;
    this.job = job != null ? job : new Job() { };
  }

  /**
   * Attaches full-text position data.
   * @param name name of marker element
   * @param pos full-text position data
   * @param len length of extract
   * @return self reference
   */
  public DataBuilder ftpos(final byte[] name, final FTPosData pos, final int len) {
    ftbuilder = new DataFTBuilder(pos, len, data.elemNames.put(name));
    return this;
  }

  /**
   * Drops namespaces that are used neither by elements nor by their attributes.
   * @return self reference
   */
  public DataBuilder noPreserve() {
    noPreserve = true;
    return this;
  }

  /**
   * Adds database entries for the specified node.
   * @param node node
   * @throws QueryException query exception
   */
  public void build(final XNode node) throws QueryException {
    build(new GNodeList().add(node));
    // parentless element copies keep the base URI of the original node (see DBNode#baseURI)
    if(node.kind() == Kind.ELEMENT) {
      try {
        data.meta().original = string(node.contextBaseURI());
      } catch(final QueryException ex) {
        // invalid base URIs are not propagated
        Util.debug(ex);
      }
    }
  }

  /**
   * Adds database entries for the specified nodes.
   * @param nodes node list
   * @throws QueryException query exception
   */
  public void build(final GNodeList nodes) throws QueryException {
    data.meta.update(MetaUpdate.NONE);
    int next = data.nodes();
    for(final GNode node : nodes) next = addNode((XNode) node, next, -1);

    // see Builder#addElem
    limit(data.elemNames.size(), 0x8000, "distinct element names");
    limit(data.attrNames.size(), 0x8000, "distinct attribute names");
    limit(data.nspaces.size(), 0x100, "distinct namespaces");
    if(next < 0) limit(0, 0, "nodes");
  }

  /**
   * Checks a value limit and optionally throws an exception.
   * @param value value
   * @param limit limit
   * @param message error message
   * @throws QueryException query exception
   */
  private static void limit(final int value, final int limit, final String message)
      throws QueryException {
    if(value >= limit) throw QueryError.BASEX_LIMIT_X_X.get(null, message, limit);
  }

  /**
   * Adds a node.
   * @param node node to be added
   * @param pre node position
   * @param par node parent
   * @return PRE value of next node
   */
  private int addNode(final XNode node, final int pre, final int par) {
    job.checkStop();
    return switch(node.kind()) {
      case DOCUMENT -> addDoc(node, pre);
      case ELEMENT -> addElem(node, pre, par);
      case TEXT -> addText(node, pre, par);
      case ATTRIBUTE -> addAttr(node, pre, par);
      case COMMENT -> addComm(node, pre, par);
      case PROCESSING_INSTRUCTION -> addPI(node, pre, par);
      default -> throw Util.notExpected();
    };
  }

  /**
   * Adds a document node.
   * @param node node to be added
   * @param pre PRE value
   * @return PRE value of next node
   */
  private int addDoc(final XNode node, final int pre) {
    final int size = size(node, false);
    data.doc(size, node.baseURI());
    final int last = data.nodes();
    data.insert(last);
    int next = pre + 1;
    for(final GNode child : node.childIter()) next = addNode((XNode) child, next, pre);
    if(size != next - pre) data.size(last, Data.DOC, next - pre);
    return next;
  }

  /**
   * Adds an attribute.
   * @param node node to be added
   * @param pre PRE value
   * @param par parent reference
   * @return PRE value of next node
   */
  private int addAttr(final XNode node, final int pre, final int par) {
    final int last = data.nodes();
    final QNm qname = node.qname();
    final byte[] prefix = qname.prefix(), uri = qname.uri();
    // create new namespace entry if this is a prefixed and standalone attribute
    final int uriId = uri.length == 0 || eq(prefix, XML) ? 0 :
      par == -1 ? data.nspaces.add(last, prefix, uri, data) : data.nspaces.uriId(uri);

    final int nameId = data.attrNames.put(qname.string());
    data.attr(pre - par, nameId, node.string(), uriId, node.attrType());
    data.insert(last);
    return pre + 1;
  }

  /**
   * Adds a text node.
   * @param node node to be added
   * @param pre PRE value
   * @param par parent reference
   * @return PRE value of next node
   */
  private int addText(final XNode node, final int pre, final int par) {
    // check full-text mode
    int dist = pre - par;
    final ArrayList<DataFTMarker> marks = ftbuilder != null ? ftbuilder.build(node) : null;
    if(marks == null) {
      addText(node.string(), dist);
      return pre + 1;
    }

    // adopt namespace from ancestor
    final int uriId = data.nspaces.uriIdForPrefix(EMPTY, true);
    int ts = marks.size();
    for(final DataFTMarker marker : marks) {
      if(marker.mark) {
        // open element
        data.elem(dist++, ftbuilder.name(), 1, 2, uriId, false);
        data.insert(data.nodes());
        ts++;
      }
      addText(marker.token, marker.mark ? 1 : dist);
      dist++;
    }
    return pre + ts;
  }

  /**
   * Adds a text.
   * @param text text node
   * @param dist distance
   */
  private void addText(final byte[] text, final int dist) {
    data.text(dist, text, Data.TEXT);
    data.insert(data.nodes());
  }

  /**
   * Adds a processing instruction.
   * @param node node to be added
   * @param pre PRE value
   * @param par parent reference
   * @return PRE value of next node
   */
  private int addPI(final XNode node, final int pre, final int par) {
    final byte[] value = trim(concat(node.name(), cpToken(' '), node.string()));
    data.text(pre - par, value, Data.PI);
    data.insert(data.nodes());
    return pre + 1;
  }

  /**
   * Adds a comment.
   * @param node node to be added
   * @param pre PRE value
   * @param par parent reference
   * @return PRE value of next node
   */
  private int addComm(final XNode node, final int pre, final int par) {
    data.text(pre - par, node.string(), Data.COMM);
    data.insert(data.nodes());
    return pre + 1;
  }

  /**
   * Adds an element node.
   * @param node node to be added
   * @param pre PRE value
   * @param par parent reference
   * @return PRE value of next node
   */
  private int addElem(final XNode node, final int pre, final int par) {
    final int last = data.nodes();

    // add new namespaces, and namespaces of names that are not in scope
    final QNm qname = node.qname();
    Atts ns = par == -1 ? node.nsScope() : node.namespaces();
    if(noPreserve) ns = node.usedNamespaces(ns);
    if(par != -1) ns = node.nsUndeclare(ns);
    ns = declare(ns, qname, true);
    for(final GNode attr : node.attributeIter()) ns = declare(ns, ((XNode) attr).qname(), false);
    ns = data.nspaces.newBindings(ns);
    data.nspaces.open(last, ns);

    // collect node properties
    final int nameId = data.elemNames.put(qname.string());
    final int size = size(node, false), asize = size(node, true);
    final byte[] uri = qname.uri();
    final int uriId = uri.length == 0 ? 0 : data.nspaces.uriId(uri);

    // add element node
    data.elem(pre - par, nameId, asize, size, uriId, !ns.isEmpty());
    data.insert(last);

    // add attributes and child nodes
    int cPre = pre + 1;
    for(final GNode attr : node.attributeIter()) cPre = addAttr((XNode) attr, cPre, pre);
    for(final GNode child : node.childIter()) cPre = addNode((XNode) child, cPre, pre);

    // finalize namespace structure
    data.nspaces.close(last);

    // update size if additional nodes have been added by the descendants
    if(size != cPre - pre) data.size(last, Data.ELEM, cPre - pre);
    return cPre;
  }

  /**
   * Adds a declaration for the namespace of a name if its prefix is bound to another URI.
   * @param ns namespaces declared by the element
   * @param qname element or attribute name
   * @param elem element flag
   * @return namespaces to be declared
   */
  private Atts declare(final Atts ns, final QNm qname, final boolean elem) {
    final byte[] prefix = qname.prefix(), uri = qname.uri();
    if(!elem && prefix.length == 0 || eq(prefix, XML)) return ns;
    byte[] bound = ns.value(prefix);
    if(bound == null) bound = data.nspaces.uri(data.nspaces.uriIdForPrefix(prefix, true));
    return eq(bound != null ? bound : EMPTY, uri) ? ns : new Atts(ns).add(prefix, uri);
  }

  /**
   * Returns the number of descendants of a fragment, including the node itself.
   * @param node fragment node
   * @param att count attributes instead of elements
   * @return number of descendants + 1 or attribute size + 1
   */
  private static int size(final XNode node, final boolean att) {
    if(node instanceof final DBNode dbnode) {
      final Data data = dbnode.data();
      final int kind = node.dbKind();
      final int pre = dbnode.pre();
      return att ? data.attSize(pre, kind) : data.size(pre, kind);
    }

    int size = 1;
    final BasicNodeIter iter = node.attributeIter();
    while(iter.next() != null) ++size;
    if(!att) {
      for(final GNode child : node.childIter()) size += size((XNode) child, false);
    }
    return size;
  }

  /**
   * Returns a new node without the specified namespace.
   * @param node node to be copied
   * @param uri namespace to be stripped
   * @param ctx database context
   * @return new node
   * @throws QueryException query exception
   */
  public static XNode stripNamespace(final XNode node, final byte[] uri, final Context ctx)
      throws QueryException {

    if(!node.kind().oneOf(Kind.ELEMENT, Kind.DOCUMENT)) return node;

    final MemData data = new MemData(ctx.sharedMeta());
    final DataBuilder db = new DataBuilder(data, null);
    db.build(node);

    final int uriId = data.nspaces.uriId(uri);
    if(uriId == 0) return new DBNode(data);

    // check if the namespace is referenced by prefixed names
    final int size = data.nodes();
    boolean prefixed = false;
    for(int pre = 0; pre < size && !prefixed; pre++) {
      final int kind = data.kind(pre);
      prefixed = (kind == Data.ELEM || kind == Data.ATTR) && data.uriId(pre, kind) == uriId &&
          prefix(data.name(pre, kind)).length != 0;
    }
    for(int pre = 0; pre < size; pre++) {
      if(data.kind(pre) != Data.ELEM) continue;
      // remove default declarations (and unused prefixed ones) of the namespace
      final Atts ns = data.namespaces(pre);
      final int nl = ns.size();
      for(int n = 0; n < nl; n++) {
        final byte[] prefix = ns.name(n);
        if(eq(ns.value(n), uri) && (prefix.length == 0 || !prefixed)) {
          data.undeclare(pre, prefix);
        }
      }
      if(data.uriId(pre, Data.ELEM) == uriId) {
        final byte[] name = data.name(pre, Data.ELEM);
        if(prefix(name).length == 0) data.update(pre, Data.ELEM, name, EMPTY);
      }
    }
    return new DBNode(data);
  }

  /**
   * Returns a new node without the specified namespaces.
   * @param node node to be copied
   * @param prefixes prefixes of namespaces to be stripped (if empty, strips all namespaces)
   * @param ctx database context
   * @param info input info (can be {@code null})
   * @return new node
   * @throws QueryException query exception
   */
  public static XNode stripNamespaces(final XNode node, final TokenSet prefixes, final Context ctx,
      final InputInfo info) throws QueryException {

    if(!node.kind().oneOf(Kind.ELEMENT, Kind.DOCUMENT)) return node;

    final MemData data = new MemData(ctx.sharedMeta());
    final DataBuilder db = new DataBuilder(data, null);
    db.build(node);
    if(data.nspaces.isEmpty()) return new DBNode(data);

    final boolean all = prefixes.isEmpty();
    final TokenSet atts = new TokenSet();
    final int size = data.nodes();
    for(int pre = 0; pre < size; pre++) {
      final int kind = data.kind(pre);
      if(kind == Data.ELEM) {
        atts.clear();
        final Atts ns = data.namespaces(pre);
        final int nl = ns.size();
        for(int n = 0; n < nl; n++) {
          final byte[] prefix = ns.name(n);
          if(all || prefixes.contains(prefix)) data.undeclare(pre, prefix);
        }
      } else if(kind != Data.ATTR) {
        continue;
      }
      byte[] name = data.name(pre, kind);
      if(data.uriId(pre, kind) != 0 && (all || prefixes.contains(prefix(name)))) {
        name = local(name);
        data.update(pre, kind, name, EMPTY);
      }
      // check if namespace removal leads to duplicate attribute names
      // <x xmlns:prefix='URU' prefix:name='' name=''/>
      if(kind == Data.ATTR && !atts.add(name)) throw QueryError.BASEX_STRIP_X.get(info, name);
    }
    return new DBNode(data);
  }
}
