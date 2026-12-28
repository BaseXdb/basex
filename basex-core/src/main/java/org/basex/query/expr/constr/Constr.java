package org.basex.query.expr.constr;

import static org.basex.query.QueryError.*;
import static org.basex.util.Token.*;

import org.basex.core.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.util.hash.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Node constructor.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Constr {
  /** Maximum subtree size of database nodes that are copied to fragments. */
  private static final int FRAGMENT_SIZE = 100;

  /** Error: attribute position. */
  public QNm errAtt;
  /** Error: duplicate attribute. */
  public QNm duplAtt;
  /** Error: namespace position. */
  QNm errNS;
  /** Error: duplicate namespace. */
  byte[] duplNS;

  /** Node builder. */
  private final FBuilder builder;
  /** Query context. */
  private final QueryContext qc;
  /** Input information (can be {@code null}). */
  private final InputInfo info;
  /** Text cache. */
  private final TokenBuilder text = new TokenBuilder();
  /** Node ID of the cached text, allocated when the text starts. */
  private int textId;
  /** Space separator flag. */
  private boolean more;
  /** Skip copies of enclosed nodes. */
  private final boolean skipCopy;
  /** Copied elements inherit new namespaces. */
  private final boolean inherit;
  /** Default copy-namespaces mode (preserve, inherit). */
  private final boolean defaultNS;
  /** Current expression is a nested direct constructor. */
  private boolean direct;
  /** Nodes of the current expression are referenced nowhere else. */
  private boolean fresh;

  /** Positions of copied or fresh child elements that inherit namespaces (can be {@code null}). */
  private IntList copies;
  /** Namespaces of constructed element, inherited by copied descendants (can be {@code null}). */
  private Atts scope;
  /** Namespaces inherited by constructors in the content (can be {@code null}). */
  private final Atts nsContent;
  /** Indicates if the namespaces inherited by the content include a default namespace. */
  private final boolean dfltContent;
  /** Positions of other adopted children that inherit content namespaces (can be {@code null}). */
  private IntList adopted;

  /**
   * Creates the children of the constructor.
   * @param builder node builder
   * @param skipCopy skip copies of enclosed nodes
   * @param nsContent namespaces inherited by constructors in the content (can be {@code null})
   * @param info input info (can be {@code null})
   * @param qc query context
   */
  public Constr(final FBuilder builder, final boolean skipCopy, final Atts nsContent,
      final InputInfo info, final QueryContext qc) {
    this.builder = builder;
    this.skipCopy = skipCopy;
    this.nsContent = nsContent;
    final byte[] dflt = nsContent != null ? nsContent.value(EMPTY) : null;
    dfltContent = dflt != null && dflt.length != 0;
    this.info = info;
    this.qc = qc;
    inherit = CNode.inheritNS(info);
    defaultNS = CNode.preserveNS(info) && inherit;
  }

  /**
   * Constructs child and attribute nodes.
   * @param exprs input expressions
   * @return self reference
   * @throws QueryException query exception
   */
  public Constr add(final Expr... exprs) throws QueryException {
    final QNmSet qnames = new QNmSet();
    for(final Expr expr : exprs) {
      more = false;
      direct = expr instanceof final CNode cnode && cnode.nested;
      fresh = defaultNS && !skipCopy && expr.fresh(null);
      final Iter iter = expr.iter(qc);
      // atomic items are separated by spaces: reject texts that exceed the maximum size
      if(expr.seqType().type.instanceOf(BasicType.ANY_ATOMIC_TYPE)) {
        final long is = iter.size();
        if(is > 1) Array.checkCapacity(text.size() + Math.min(is - 1, Integer.MAX_VALUE));
      }
      for(Item item; (item = qc.next(iter)) != null && add(item, qnames););
    }
    flushText();
    return this;
  }

  /**
   * Adds a text node for the cached text.
   */
  private void flushText() {
    if(!text.isEmpty()) builder.node(new FTxt(qc.shared.token(text.next()), builder.root, textId));
  }

  /**
   * Recursively adds nodes to the element arrays.
   * @param item current item
   * @param qnames assigned attributes (required for duplicate check)
   * @return true if item was added
   * @throws QueryException query exception
   */
  private boolean add(final Item item, final QNmSet qnames) throws QueryException {
    if(item instanceof final JNode jnode) {
      for(final Item it : jnode.value) {
        if(!add(it, qnames)) return false;
      }
      return true;
    }
    if(item instanceof final XQArray array) {
      for(final Value value : array.members()) {
        for(final Item it : value) {
          if(!add(it, qnames)) return false;
        }
      }
      return true;
    }

    if(item instanceof FItem) throw CONSFUNC_X.get(info, item);

    if(item instanceof final XNode node && node.kind() != Kind.TEXT) {
      // type: nodes (except texts)
      final Kind kind = node.kind();
      if(kind == Kind.ATTRIBUTE) {
        // type: attribute node

        // check if attribute is specified after texts or child nodes
        final QNm name = node.qname();
        if(!text.isEmpty() || builder.children != null) {
          errAtt = name;
          return false;
        }
        // check for duplicate attribute names
        if(!qnames.add(name)) {
          duplAtt = name;
          return false;
        }
        // add attribute
        builder.attr(name, qc.shared.token(node.string()));
      } else if(kind == Kind.NAMESPACE) {
        // type: namespace node

        // no namespace allowed after texts or child nodes
        if(!text.isEmpty() || builder.children != null) {
          errNS = node.qname();
          return false;
        }

        // add namespace
        final byte[] name = node.name(), uri = node.string();
        final byte[] knownUri = builder.namespaces == null ? null : builder.namespaces.value(name);
        if(knownUri == null) {
          builder.ns(name, uri);
        } else if(!eq(uri, knownUri)) {
          // duplicate namespace (ignore duplicates with same URI)
          duplNS = name;
          return false;
        }
      } else if(kind == Kind.DOCUMENT) {
        // type: document node

        final BasicNodeIter iter = node.childIter();
        for(Item it; (it = qc.next(iter)) != null && add(it, qnames););
      } else {
        // type: element/comment/processing instruction node

        flushText();
        // result will only be serialized: share the node, leaving its parent unchanged
        if(skipCopy && !direct) {
          builder.share(node);
        } else {
          // results of nested direct constructors are fresh nodes: adopt them without copying
          final boolean keep = direct || !qc.options().get(MainOptions.COPYNODE);
          // other fresh nodes can be adopted as well if the node IDs remain ascending
          final boolean adopt = !keep && fresh && (builder.children == null ||
              node.id - builder.children.peek().id > 0);
          final boolean content = defaultNS && (direct || !keep) && inheritsContent(node);
          XNode copy = node;
          if(content) {
            if(!keep && !adopt) {
              // the copy keeps the inherited namespaces until they are known to be in scope
              copy = ((FElem) node).materialize(n -> false, false, info, qc, false);
              ((FElem) copy).nsInherited(nsContent);
            }
          } else if(adopt) {
            // an adopted element is changed in place to match a copy
            if(node instanceof final FElem elem) elem.declareInherited();
          } else {
            // copy database nodes to fragments if they are small or copy-namespaces is not default
            copy = !keep && node instanceof final DBNode db &&
              (!defaultNS || db.data().size(db.pre(), db.dbKind()) <= FRAGMENT_SIZE) ?
              FNode.fragment(node) : node.materialize(n -> keep, info, qc);
            // apply copy-namespaces mode to copied element nodes
            if(!keep && copy instanceof final FElem elem) copyNamespaces(node, elem, true);
            // an adopted element keeps the namespaces inherited from its current parent
            if(keep && copy instanceof final FElem elem && elem.nsInherited() == null &&
                elem.parent() instanceof final XNode par) elem.nsInherited(par.nsScope());
          }
          builder.node(copy);
          if(content && keep) {
            if(adopted == null) adopted = new IntList();
            adopted.add(builder.children.size() - 1);
          }
          // remember inheriting copies: the default namespace is known after all children
          if(!keep && inherit && kind == Kind.ELEMENT) {
            if(copies == null) copies = new IntList();
            copies.add(builder.children.size() - 1);
          }
        }
      }
      more = false;
    } else {
      // type: text node or atomic item
      final boolean atomic = !(item instanceof XNode);
      if(text.isEmpty()) textId = GNode.ids(1);
      if(atomic && more) text.add(' ');
      text.add(item.string(info));
      more = atomic;
    }
    return true;
  }

  /**
   * Checks if a node is an element without parent that inherits the namespaces of the content.
   * @param node node
   * @return result of check
   */
  private boolean inheritsContent(final XNode node) {
    // elements in no namespace are excluded if the content has a default namespace
    return nsContent != null && node instanceof final FElem elem && elem.parent() == null &&
        elem.nsInherited() == nsContent && (!dfltContent || elem.qname().hasURI());
  }

  /**
   * Recursively applies the copy-namespaces mode to a copied element and its descendants.
   * @param orig original element (can be {@code null})
   * @param copy copied element
   * @param root root of the copy
   */
  private void copyNamespaces(final XNode orig, final FElem copy, final boolean root) {
    final boolean preserve = CNode.preserveNS(info);
    if(preserve) {
      // the root of the copy declares all namespaces in scope of the original
      if(root) copy.preserve(orig);
      if(inherit) return;
    } else {
      // no-preserve: only keep the namespaces used by the element and its attributes;
      // inheriting descendants must not inherit the default namespace of the constructed element
      copy.noPreserve(inherit && !root);
    }

    if(!inherit) {
      // the copy does not inherit its new parent (root: stop at the declared scope)
      copy.nsInherited(root || !preserve ? FBuilder.NO_NAMESPACES : orig.nsInherited());
    } else if(!root) {
      // descendants only inherit the namespaces of the constructed element
      if(scope == null) scope = new Atts();
      copy.nsInherited(scope);
    }
    // recurse into child elements, tracking the original in lockstep if it is still needed
    final BasicNodeIter ci = copy.childIter(), oi = preserve ? orig.childIter() : null;
    for(GNode c; (c = ci.next()) != null;) {
      final GNode o = oi != null ? oi.next() : null;
      if(c instanceof final FElem ce) copyNamespaces((XNode) o, ce, false);
    }
  }

  /**
   * Raises an error for misplaced or conflicting namespace nodes.
   * @throws QueryException query exception
   */
  public void checkNS() throws QueryException {
    if(errNS != null) throw NONSALL_X.get(info, errNS);
    if(duplNS != null) throw DUPLNSCONS_X.get(info, duplNS);
  }

  /**
   * Enrich and assign in-scope namespaces.
   * @param staticNs in-scope namespaces
   * @param nm element name
   * @throws QueryException query exception
   */
  public void namespaces(final Atts staticNs, final QNm nm) throws QueryException {
    // dynamically added namespaces
    final Atts dynamicNs = builder.namespaces;
    final int sNs = staticNs.size(), dNs = dynamicNs == null ? 0 : dynamicNs.size();
    final Atts inscopeNS = new Atts(sNs + dNs);

    // add static namespaces
    for(int n = 0; n < sNs; n++) add(inscopeNS, staticNs.name(n), staticNs.value(n));

    final byte[] nmUri = nm.uri();
    // a default namespace must not be declared for an element in no namespace
    if(nmUri.length == 0 && dNs != 0 && dynamicNs.contains(EMPTY)) throw EMPTYNSCONS.get(info);

    // add namespaces contributed by namespace nodes in the content sequence (prefixes are fixed)
    for(int n = 0; n < dNs; n++) {
      final byte[] prefix = dynamicNs.name(n), uri = dynamicNs.value(n);
      final int i = inscopeNS.get(prefix);
      if(i == -1) add(inscopeNS, prefix, uri);
      // an undeclared default namespace (empty URI) is no binding
      else if(inscopeNS.value(i).length == 0) inscopeNS.value(i, qc.shared.token(uri));
      else if(!eq(inscopeNS.value(i), uri)) throw DUPLNSCONS_X.get(info, prefix);
    }

    // bind the prefix of the element name; namespace nodes take precedence, so the element is
    // renamed with a generated prefix if its prefix is already bound to another URI (nscons-011)
    if(nm.hasURI()) {
      final byte[] npref = addNS(inscopeNS, nm.prefix(), nmUri, qc.shared);
      if(npref != null) builder.rename(qc.shared.qName(npref, nm.local(), nmUri));
    }

    // copied elements in no namespace must not inherit the default namespace
    if(copies != null) {
      byte[] dflt = inscopeNS.value(EMPTY);
      if(dflt == null && builder.nsInherited != null) dflt = builder.nsInherited.value(EMPTY);
      if(dflt != null && dflt.length != 0) {
        final int cs = copies.size();
        for(int c = 0; c < cs; c++) {
          final int i = copies.get(c);
          builder.replace(i, FElem.undeclare((XNode) builder.children.get(i), dflt));
        }
      }
    }

    builder.namespaces = inscopeNS;
    attributeNS(builder, qc);
    if(scope != null) {
      scope.addMissing(inscopeNS);
      if(builder.nsInherited != null) scope.addMissing(builder.nsInherited);
    }
    if(nsContent != null && (adopted != null || copies != null)) {
      // children inherit the content namespaces from the element if it binds no other URIs
      boolean same = dNs == 0;
      final int is = inscopeNS.size();
      for(int n = sNs; same && n < is; n++) {
        final byte[] uri = nsContent.value(inscopeNS.name(n));
        same = uri != null && eq(uri, inscopeNS.value(n));
      }
      if(same && adopted != null) {
        final int as = adopted.size();
        for(int a = 0; a < as; a++) {
          ((FElem) builder.children.get(adopted.get(a))).nsInherited(null);
        }
      }
      if(copies != null) {
        final int cs = copies.size();
        for(int c = 0; c < cs; c++) {
          // otherwise, copies declare the content namespaces and inherit those of the element
          if(builder.children.get(copies.get(c)) instanceof final FElem elem &&
              elem.nsInherited() == nsContent) {
            if(same) elem.nsInherited(null);
            else elem.declareInherited();
          }
        }
      }
    }
    if(inscopeNS.isEmpty()) builder.namespaces = null;
  }

  /**
   * Binds the namespaces of the attributes of an element. An attribute whose prefix is bound to
   * another URI is renamed.
   * @param builder element builder
   * @param qc query context
   */
  public static void attributeNS(final FBuilder builder, final QueryContext qc) {
    final GNodeList attributes = builder.attributes;
    if(attributes == null) return;

    final int as = attributes.size();
    for(int a = 0; a < as; a++) {
      final GNode attr = attributes.get(a);
      final QNm qnm = attr.qname();
      // skip attributes without prefixes or URIs, and the always bound xml prefix
      if(!qnm.hasPrefix() || !qnm.hasURI() || qnm.eqPrefix(XML)) continue;

      if(builder.namespaces == null) builder.namespaces = new Atts();
      final byte[] auri = qnm.uri();
      final byte[] npref = addNS(builder.namespaces, qnm.prefix(), auri, qc.shared);
      if(npref != null) {
        final QNm aname = qc.shared.qName(npref, qnm.local(), auri);
        builder.replace(a, new FAttr(aname, qc.shared.token(attr.string())));
      }
    }
  }

  /**
   * Adds the specified namespace to the namespace array.
   * If the prefix is already used for another URI, a new name is generated.
   * @param inscopeNS in-scope namespaces
   * @param prefix prefix
   * @param uri URI
   * @param shared shared data references
   * @return resulting prefix or {@code null}
   */
  public static byte[] addNS(final Atts inscopeNS, final byte[] prefix, final byte[] uri,
      final SharedData shared) {
    // the xml binding is always in scope
    if(eq(prefix, XML)) return null;
    final byte[] u = inscopeNS.value(prefix);
    if(u == null) {
      // add undeclared namespace
      inscopeNS.add(shared.token(prefix), shared.token(uri));
    } else if(!eq(u, uri)) {
      // prefixes with different URIs exist; new one must be replaced
      byte[] pref = null;
      // check if one of the existing prefixes (excluding the default) can be adopted
      final int ns = inscopeNS.size();
      for(int n = 0; n < ns; n++) {
        final byte[] name = inscopeNS.name(n);
        if(name.length != 0 && eq(inscopeNS.value(n), uri)) pref = name;
      }
      // if negative, generate a new one that is not used yet
      if(pref == null) {
        int i = 1;
        do {
          pref = concat(prefix, "_", i++);
        } while(inscopeNS.contains(pref));
        inscopeNS.add(shared.token(pref), shared.token(uri));
      }
      return pref;
    }
    return null;
  }

  /**
   * Adds namespaces to the namespace array.
   * @param inscopeNS in-scope namespaces
   * @param prefix prefix
   * @param uri URI
   */
  private void add(final Atts inscopeNS, final byte[] prefix, final byte[] uri) {
    inscopeNS.add(qc.shared.token(prefix), qc.shared.token(uri));
  }
}
