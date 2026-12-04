package org.basex.query.func.fn;

import static org.basex.query.QueryError.*;

import org.basex.core.jobs.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.func.fn.PlanFn.*;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Converts elements to maps.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ElementToMap {
  /** Conversion plan. */
  private final Plan plan;
  /** Shared data references. */
  private final SharedData shared;
  /** Interruptible job. */
  private final Job job;
  /** Input info (can be {@code null}). */
  private final InputInfo info;

  /**
   * Constructor.
   * @param eopts options for converting between elements and maps
   * @param shared shared data references
   * @param job interruptible job
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  public ElementToMap(final ElementsOptions eopts, final SharedData shared, final Job job,
      final InputInfo info) throws QueryException {
    this.shared = shared;
    this.job = job;
    this.info = info;
    plan = PlanFn.plan(eopts, shared, info);
  }

  /**
   * Converts a document or element node to a map, or to the value of its root entry.
   * @param node document or element node
   * @param root name of the root element to be omitted (can be {@code null})
   * @return map, value of the root entry, or empty sequence
   * @throws QueryException query exception
   */
  public Item convert(final XNode node, final byte[] root) throws QueryException {
    // a document node is represented by its single element child (may be preceded by comments, PIs)
    XNode elem = node;
    if(elem.type.instanceOf(NodeType.DOCUMENT)) {
      for(final GNode child : elem.childIter()) {
        if(child.kind() == Kind.ELEMENT) {
          elem = (XNode) child;
          break;
        }
      }
    }
    final Item value = apply(entry(elem), elem);
    if(value.isEmpty()) return value;

    final byte[] name = nodeName(elem, null);
    if(root == null) return XQMap.get(Str.get(name), value);
    if(!Token.eq(name, root)) {
      throw JSON_SERIALIZE_X.get(info, Util.info("Root element '%' expected, found '%'", root,
          name));
    }
    return value;
  }

  /**
   * Returns a matching plan entry for the specified element.
   * @param node node
   * @return plan entry
   */
  private PlanEntry entry(final GNode node) {
    final PlanEntry pe = PlanFn.entry(node.qname(), plan);
    return pe != null ? pe : PlanFn.entry(node);
  }

  /**
   * Casts a string value to a selected type.
   * @param type selected type (can be {@code null})
   * @param explicit type was prescribed by the supplied plan
   * @param value string value
   * @return cast item
   * @throws QueryException query exception
   */
  private Item cast(final PlanType type, final boolean explicit, final byte[] value)
      throws QueryException {
    // empty and whitespace-only content is never cast
    if(type != null && type != PlanType.STRING && !Token.ws(value)) {
      try {
        final Item cast = switch(type) {
          case BOOLEAN -> {
            final Boolean b = Bln.parse(value);
            yield b != null ? Bln.get(b) : null;
          }
          case INTEGER -> Itr.get(Str.get(value).itr(info));
          case DECIMAL -> Dec.get(Str.get(value).dec(info));
          case DOUBLE -> Dbl.get(Str.get(value).dbl(info));
          default -> null;
        };
        if(cast != null) return cast;
      } catch(final QueryException ex) {
        Util.debug(ex);
      }
      // value could not be cast to the prescribed type
      if(!plan.liberal && explicit) throw PLAN_TYPE_X_X.get(info, type, value);
    }
    return Atm.get(value);
  }

  /**
   * Applies the layout of a plan entry.
   * @param entry plan entry
   * @param node node
   * @return value
   * @throws QueryException query exception
   */
  private Item apply(final PlanEntry entry, final GNode node) throws QueryException {
    PlanEntry pe = entry;
    if(!valid(pe, node)) {
      // fall back to the wildcard layout, which must be applicable as well
      pe = plan.entries.get(QNm.EMPTY);
      if(pe != null && !valid(pe, node)) pe = null;
    }
    if(pe != null) {
      try {
        return create(pe, node);
      } catch(final QueryException ex) {
        // type errors are final; they must not trigger layout fallback
        if(ex.error() == PLAN_TYPE_X_X) throw ex;
        Util.debug(ex);
      }
    }
    throw PLAN_X_X.get(info, entry.layout, node);
  }

  /**
   * Checks if the layout of a plan entry can be applied to a node.
   * @param pe plan entry
   * @param node node
   * @return result of check
   */
  private static boolean valid(final PlanEntry pe, final GNode node) {
    return switch(pe.layout) {
      case EMPTY, EMPTY_PLUS ->
        PlanFn.children(Kind.ELEMENT, node).isEmpty() &&
        PlanFn.empty(PlanFn.children(Kind.TEXT, node));
      case SIMPLE, SIMPLE_PLUS ->
        PlanFn.children(Kind.ELEMENT, node).isEmpty();
      case LIST, LIST_PLUS -> {
        final GNodeList children = PlanFn.children(Kind.ELEMENT, node);
        yield PlanFn.empty(PlanFn.children(Kind.TEXT, node)) && PlanFn.equalNames(children) &&
          (children.isEmpty() || children.get(0).qname().eq(pe.child));
      }
      case RECORD, SEQUENCE ->
        PlanFn.empty(PlanFn.children(Kind.TEXT, node));
      default ->
        true;
    };
  }

  /**
   * Applies the layout of a plan entry.
   * @param pe plan entry
   * @param node node
   * @return resulting value
   * @throws QueryException query exception
   */
  private Item create(final PlanEntry pe, final GNode node) throws QueryException {
    return switch(pe.layout) {
      case EMPTY ->
        Str.EMPTY;
      case EMPTY_PLUS ->
        attributes(node).map();
      case SIMPLE ->
        cast(pe.type, pe.explicitType, node.string());
      case SIMPLE_PLUS -> {
        final MapBuilder mb = attributes(node);
        yield mb.put(contentKey(mb), cast(pe.type, pe.explicitType, node.string())).map();
      }
      case LIST ->
        list(node);
      case LIST_PLUS -> {
        final MapBuilder mb = attributes(node);
        final Str key = Str.get(nodeName(pe.child, true, node, plan.marker));
        yield combine(mb, key, list(node)).map();
      }
      case RECORD ->
        record(node);
      case SEQUENCE ->
        mixed(node, true);
      case MIXED ->
        mixed(node, false);
      case XML ->
        xml(node);
      case DEEP_SKIP ->
        Empty.VALUE;
      default ->
        throw PLAN_X_X.get(null, pe.layout, node);
    };
  }

  /**
   * Returns the plan entry for an attribute.
   * @param name attribute name
   * @return entry, or {@code null} if the plan has no entry for this attribute
   */
  private PlanEntry attributeEntry(final QNm name) {
    final PlanEntry pe = plan.entries.get(name);
    return pe != null && pe.attribute ? pe : null;
  }

  /**
   * Returns the value of an attribute.
   * @param attr attribute
   * @return value (can be {@code null})
   * @throws QueryException query exception
   */
  private Item attribute(final GNode attr) throws QueryException {
    final PlanEntry entry = attributeEntry(attr.qname());
    final byte[] value = attr.string();
    if(entry != null) {
      return entry.type == PlanType.SKIP ? null : cast(entry.type, entry.explicitType, value);
    }
    // attributes without plan entry: the type is inferred from the individual value
    return cast(PlanType.get(attr), false, value);
  }

  /**
   * Returns an attribute map.
   * @param node node
   * @return attributes
   * @throws QueryException query exception
   */
  private MapBuilder attributes(final GNode node) throws QueryException {
    final GNodeList attributes = PlanFn.children(Kind.ATTRIBUTE, node);
    final String marker = marker(node, attributes);
    // values of attributes with the same formatted name are combined into an array
    final TokenObjectMap<ArrayBuilder> cache = new TokenObjectMap<>();
    for(final GNode attr : attributes) {
      final Item value = attribute(attr);
      if(value != null) {
        cache.computeIfAbsent(nodeName(attr.qname(), false, node, marker),
            () -> new ArrayBuilder(job)).add(value);
      }
    }
    final MapBuilder mb = new MapBuilder(cache.size());
    for(final byte[] name : cache) {
      final XQArray array = cache.get(name).array();
      mb.put(name, array.structSize() == 1 ? array.valueAt(0) : array);
    }
    return mb;
  }

  /**
   * Returns the attribute marker for the attributes of a node.
   * @param node node
   * @param attributes attributes of the node
   * @return marker (can be {@code null})
   */
  private String marker(final GNode node, final GNodeList attributes) {
    final String marker = plan.marker;
    if(attributes.isEmpty() || "@".equals(marker)) return marker;
    final TokenSet names = new TokenSet();
    for(final GNode child : PlanFn.children(Kind.ELEMENT, node)) {
      names.add(nodeName(child, node));
    }
    // a marker that does not distinguish attributes from child elements is replaced by '@'
    for(final GNode attr : attributes) {
      final PlanEntry entry = attributeEntry(attr.qname());
      if((entry == null || entry.type != PlanType.SKIP) &&
          names.contains(nodeName(attr, node))) return "@";
    }
    return marker;
  }

  /**
   * Returns the content key, prepending {@code #} characters to avoid clashes with existing keys.
   * @param mb map builder with the keys generated so far
   * @return content key
   * @throws QueryException query exception
   */
  private Str contentKey(final MapBuilder mb) throws QueryException {
    Str key = plan.content;
    while(mb.contains(key)) key = Str.get(Token.concat(Token.cpToken('#'), key.string()));
    return key;
  }

  /**
   * Adds an entry to an attribute map, combining it with an existing entry into an array.
   * @param mb attribute map
   * @param key key
   * @param value value
   * @return attribute map
   * @throws QueryException query exception
   */
  private MapBuilder combine(final MapBuilder mb, final Str key, final Value value)
      throws QueryException {
    final Value old = mb.get(key);
    if(old == null) return mb.put(key, value);
    // attribute values are atomic: an existing array contains combined attribute values
    final ArrayBuilder ab = new ArrayBuilder(job);
    if(old instanceof final XQArray array) {
      ab.addMembers(array);
    } else {
      ab.add(old);
    }
    return mb.put(key, ab.add(value).array());
  }

  /**
   * Returns a string representation of the name of the node.
   * @param node node
   * @param parent parent (can be {@code null})
   * @return name
   */
  private byte[] nodeName(final GNode node, final GNode parent) {
    return nodeName(node.qname(), node.kind() == Kind.ELEMENT, parent, plan.marker);
  }

  /**
   * Returns a string representation of the name of the node.
   * @param qnm QName
   * @param element element flag
   * @param parent parent (can be {@code null})
   * @param marker attribute marker (can be {@code null})
   * @return name
   */
  private byte[] nodeName(final QNm qnm, final boolean element, final GNode parent,
      final String marker) {
    final byte[] uri = qnm.uri();
    final byte[] local = plan.escape ? PlanFn.decode(qnm.local()) : qnm.local();
    // attributes in the xml namespace are always output with the prefix 'xml'
    final byte[] name = !element && Token.eq(uri, QueryText.XML_URI) ?
      QNm.name(Token.XML, local) : switch(plan.name) {
      case EQNAME ->
        uri.length != 0 ? QNm.eqName(uri, local) : local;
      case LEXICAL ->
        qnm.withLocal(local);
      case LOCAL ->
        local;
      default ->
        (element ? parent == null ? uri.length == 0 :
          parent.qname().eqUri(qnm) : uri.length == 0) ? local : QNm.eqName(uri, local);
    };
    return shared.token(!element && marker != null ? Token.concat(marker, name) : name);
  }

  /**
   * Returns a list item.
   * @param node node
   * @return array
   * @throws QueryException query exception
   */
  private XQArray list(final GNode node) throws QueryException {
    final GNodeList children = PlanFn.children(Kind.ELEMENT, node);
    final ArrayBuilder ab = new ArrayBuilder(job, children.size());
    for(final GNode ch : children) {
      ab.add(apply(entry(ch), ch));
    }
    return ab.array();
  }

  /**
   * Returns a record item.
   * @param node node
   * @return map
   * @throws QueryException query exception
   */
  private XQMap record(final GNode node) throws QueryException {
    final MapBuilder map = attributes(node);
    final TokenObjectMap<GNodeList> cache = new TokenObjectMap<>();
    for(final GNode ch : PlanFn.children(Kind.ELEMENT, node)) {
      cache.computeIfAbsent(nodeName(ch, node), GNodeList::new).add(ch);
    }
    for(final byte[] name : cache) {
      final GNodeList children = cache.get(name);
      final PlanEntry pe = entry(children.get(0));
      if(pe.layout != PlanLayout.DEEP_SKIP) {
        final ArrayBuilder ab = new ArrayBuilder(job, children.size());
        for(final GNode ch : children) {
          ab.add(apply(pe, ch));
        }
        final XQArray array = ab.array();
        map.put(name, array.structSize() == 1 ? array.valueAt(0) : array);
      }
    }
    return map.map();
  }

  /**
   * Returns a mixed-layout item.
   * @param node node
   * @param ignoreEmpty ignore empty text nodes
   * @return array
   * @throws QueryException query exception
   */
  private XQArray mixed(final GNode node, final boolean ignoreEmpty) throws QueryException {
    final ArrayBuilder ab = new ArrayBuilder(job);
    final GNodeList attributes = PlanFn.children(Kind.ATTRIBUTE, node);
    final String marker = marker(node, attributes);
    for(final GNode attr : attributes) {
      final Item value = attribute(attr);
      if(value != null) {
        ab.add(new MapBuilder().put(nodeName(attr.qname(), false, node, marker), value).map());
      }
    }
    for(final GNode child : node.childIter()) {
      final Item item = switch(child.kind()) {
        case COMMENT ->
          new MapBuilder().put(PlanFn.COMMENT, child.string()).map();
        case ELEMENT ->
          new MapBuilder().put(nodeName(child, node), apply(entry(child), child)).map();
        case PROCESSING_INSTRUCTION ->
          new MapBuilder().put(PlanFn.PI, new MapBuilder().put(PlanFn.TARGET,
            Str.get(child.name(), BasicType.NCNAME)).put(PlanFn.DATA, child.string()).map()).map();
        case TEXT -> {
          final byte[] text = child.string();
          yield ignoreEmpty && Token.ws(text) ? null : Atm.get(text);
        }
        default -> null;
      };
      if(item != null) ab.add(item);
    }
    return ab.array();
  }

  /**
   * Returns an XML item.
   * @param node node
   * @return string
   * @throws QueryException query exception
   */
  private static Str xml(final GNode node) throws QueryException {
    try {
      return Str.get(node.serialize(new SerializerOptions()).finish());
    } catch(final QueryIOException ex) {
      throw ex.getCause(null);
    }
  }
}
