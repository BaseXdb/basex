package org.basex.data;

import static org.basex.util.Token.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.*;

import org.basex.core.*;
import org.basex.index.*;
import org.basex.index.name.*;
import org.basex.index.path.*;
import org.basex.index.query.*;
import org.basex.index.resource.*;
import org.basex.index.stats.*;
import org.basex.index.value.*;
import org.basex.io.*;
import org.basex.io.random.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * This class represents a database instance. It provides low-level access to all
 * properties and values stored in a single database.
 *
 * An XML node is accessed by its {@code pre} value, which is not stored itself, but
 * given by the table position. The following restrictions are imposed on the data:
 * <ul>
 * <li>The table is limited to 2^31 entries (pre values are signed int's)</li>
 * <li>A maximum of 2^15 different element and attribute names is allowed</li>
 * <li>A maximum of 2^8 different namespaces is allowed</li>
 * </ul>
 * Each node occupies 128 bits. The current storage layout looks as follows:
 *
 * <pre>
 * COMMON ATTRIBUTES:
 * - Byte     0:  KIND: Node kind (bits: 2-0)
 * - Byte 12-15:  UNID: Unique Node ID
 * DOCUMENT NODES (kind = 0):
 * - Byte  3- 7:  TEXT: Text reference
 * - Byte  8-11:  SIZE: Number of descendants
 * ELEMENT NODES (kind = 1):
 * - Byte     0:  ATTS: Number of attributes (bits: 7-3).
 *                      Calculated in real-time if bit range is too small
 * - Byte  1- 2:  NAME: Namespace Flag (bit: 15), Name (bits: 14-0)
 * - Byte     3:  NURI: Namespace URI
 * - Byte  4- 7:  DIST: Distance to parent node
 * - Byte  8-11:  SIZE: Number of descendants
 * TEXT, COMMENT, PI NODES (kind = 2, 4, 5):
 * - Byte  3- 7:  TEXT: Text reference
 * - Byte  8-11:  DIST: Distance to parent node
 * ATTRIBUTE NODES (kind = 3):
 * - Byte     0:  DIST: Distance to parent node (bits: 7-3)
 *                      Calculated in real-time if bit range is too small
 * - Byte  1- 2:  NAME: Namespace Flag (bit: 15), Name (bits: 14-0)
 * - Byte  3- 7:  TEXT: Attribute value reference
 * - Byte    10:  TYPE: IDREFS flag (bit: 1), ID flag (bit: 0)
 * - Byte    11:  NURI: Namespace (bits: 7-3)
 * </pre>
 *
 * As all methods of this class are optimized for performance, no checks are
 * performed on the arguments (e.g.: if the string value of a text node is
 * requested, the specified PRE value must point to a text node).
 *
 * NOTE: the class is not thread-safe. It is imperative that all read/write accesses
 * are synchronized over a single context's read/write lock.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class Data {
  /** Node kind: document (code: {@code 0}). */
  public static final byte DOC = 0x00;
  /** Node kind: element (code: {@code 1}). */
  public static final byte ELEM = 0x01;
  /** Node kind: text (code: {@code 2}). */
  public static final byte TEXT = 0x02;
  /** Node kind: attribute (code: {@code 3}). */
  public static final byte ATTR = 0x03;
  /** Node kind: comment (code: {@code 4}). */
  public static final byte COMM = 0x04;
  /** Node kind: processing instruction (code: {@code 5}). */
  public static final byte PI = 0x05;

  /** Attribute type flag: ID. */
  public static final int IS_ID = 0x01;
  /** Attribute type flag: IDREF or IDREFS. */
  public static final int IS_IDREFS = 0x02;

  /** Static node counter. */
  private static final AtomicInteger ID = new AtomicInteger();
  /** Unique ID. Negative ID values are ok (IDs are subtracted when being compared). */
  public final int dbid = ID.incrementAndGet();

  /** Resource index. */
  public final Resources resources = new Resources(this);
  /** Meta data (read-only if {@link MetaData#shared}; see {@link #meta()}). */
  public MetaData meta;
  /** Last (highest) ID assigned to a node. Can be {@code -1} if the database is empty. */
  public int lastid = -1;

  /** Element names. */
  public Names elemNames;
  /** Attribute names. */
  public Names attrNames;
  /** Namespace index. */
  public Namespaces nspaces;
  /** Path index, created on demand (can be {@code null}). */
  PathIndex paths;
  /** Source locations of the parsed nodes (can be {@code null}). */
  public Locations locations;
  /** Namespace URIs of the names (can be {@code null}). */
  private NSNames nsNames;
  /** Number of modifications since the database instance was created. */
  private volatile int modifications;
  /** Text index. */
  public ValueIndex textIndex;
  /** Attribute value index. */
  public ValueIndex attrIndex;
  /** Token index. */
  public ValueIndex tokenIndex;
  /** Full-text index. */
  public ValueIndex ftIndex;

  /** Indicates if distances are to be updated. */
  public boolean updateDists = true;
  /** ID-PRE mapping. */
  public IdPreMap idmap;

  /** Table access file. */
  protected TableAccess table;
  /** Closed flag. */
  protected boolean closed;

  /**
   * Default constructor.
   * @param meta meta data
   */
  protected Data(final MetaData meta) {
    this.meta = meta;
    lastid = meta.lastid;
  }

  /**
   * Closes the database.
   */
  public void close() {
    closed = true;
  }

  /**
   * Indicates if the database has been closed.
   * @return result of check
   */
  public final boolean closed() {
    return closed;
  }

  /**
   * Creates the specified index.
   * @param type index to be created
   * @param cmd calling command
   * @throws IOException I/O exception
   */
  public abstract void createIndex(IndexType type, Command cmd) throws IOException;

  /**
   * Drops the specified index.
   * @param type index to be dropped
   * @throws BaseXException database exception
   */
  public abstract void dropIndex(IndexType type) throws BaseXException;

  /**
   * Starts an update operation: writes a file to disk to indicate that an update is going on,
   * and exclusively locks the table file.
   * @param opts main options
   * @throws BaseXException database exception
   */
  public abstract void startUpdate(MainOptions opts) throws BaseXException;

  /**
   * Finishes an update operation: removes the update file and the exclusive lock.
   * @param opts main options
   */
  public abstract void finishUpdate(MainOptions opts);

  /**
   * Flushes updated data.
   * @param all flush all data
   */
  public abstract void flush(boolean all);

  /**
   * Returns an index iterator for the specified token.
   * @param search index search definition
   * @return index iterator
   */
  public final IndexIterator iter(final IndexSearch search) {
    return index(search.type()).iter(search);
  }

  /**
   * Returns a cost estimation for searching the specified token.
   * Smaller values are better, a value of zero indicates that no results will be returned.
   * @param search index search definition
   * @return cost estimation, or {@code null} if index access is not possible
   */
  public final IndexCosts costs(final IndexSearch search) {
    return index(search.type()).costs(search);
  }

  /**
   * Returns info on the specified index structure.
   * @param type index type
   * @param options main options
   * @return info
   */
  public final byte[] info(final IndexType type, final MainOptions options) {
    return index(type).info(options);
  }

  /**
   * Returns the path index.
   * @return path index
   */
  public final PathIndex paths() {
    if(paths == null) paths = new PathIndex(this);
    return paths;
  }

  /**
   * Returns an index for the specified index type.
   * @param type index type
   * @return index
   */
  public final Index index(final IndexType type) {
    return switch(type) {
      case ELEMNAME  -> elemNames;
      case ATTRNAME  -> attrNames;
      case TEXT      -> textIndex;
      case ATTRIBUTE -> attrIndex;
      case TOKEN     -> tokenIndex;
      case FULLTEXT  -> ftIndex;
      case PATH      -> paths();
    };
  }

  /**
   * Returns an atomized content for any node kind.
   * The atomized value can be an attribute value or XML content.
   * @param pre PRE value
   * @return atomized value
   */
  public final byte[] atom(final int pre) {
    return switch(kind(pre)) {
      case TEXT, COMM ->
        text(pre, true);
      case ATTR ->
        text(pre, false);
      case PI -> {
        final byte[] txt = text(pre, true);
        final int i = indexOf(txt, ' ');
        yield i == -1 ? EMPTY : substring(txt, i + 1);
      }
      default -> {
        // create atomized text node
        TokenBuilder tb = null;
        byte[] t = EMPTY;
        int p = pre;
        final int s = p + size(p, kind(p));
        while(p < s) {
          final int k = kind(p);
          if(k == TEXT) {
            final byte[] txt = text(p, true);
            if(t == EMPTY) {
              t = txt;
            } else {
              if(tb == null) tb = new TokenBuilder().add(t);
              tb.add(txt);
            }
          }
          p += attSize(p, k);
        }
        yield tb == null ? t : tb.finish();
      }
    };
  }

  /**
   * Returns the length of the atomized content of a node.
   * @param pre PRE value
   * @return length
   */
  public final int atomLen(final int pre) {
    final int kind = kind(pre);
    return switch(kind) {
      case TEXT, COMM -> textLen(pre, true);
      case ATTR -> textLen(pre, false);
      case PI -> atom(pre).length;
      default -> {
        // add lengths of all descendant text nodes
        int len = 0, p = pre;
        final int s = p + size(p, kind);
        while(p < s) {
          final int k = kind(p);
          if(k == TEXT) len += textLen(p, true);
          p += attSize(p, k);
        }
        yield len;
      }
    };
  }

  /**
   * Returns the common default namespace of all documents of the database.
   * @return namespace, or {@code null} if there is no common namespace
   */
  public byte[] defaultNs() {
    return nspaces.defaultNs(meta.ndocs, this);
  }

  /**
   * Resolves the namespace URI of a lexical element or attribute name of the database.
   * @param name lexical name
   * @param element element name (attribute otherwise)
   * @return URI, or {@code null} if the name cannot be resolved
   */
  public byte[] nsUri(final byte[] name, final boolean element) {
    final byte[] prefix = prefix(name);
    if(prefix.length == 0 && !element) return EMPTY;
    if(eq(prefix, XML)) return XMLToken.XML_URI;
    final byte[] uri = prefix.length == 0 ? defaultNs() : nspaces.uniqueUri(prefix);
    if(uri != null) return uri;

    // resolve the URI of the specific name
    NSNames nsn = nsNames;
    if(nsn == null) nsNames = nsn = new NSNames(this);
    return nsn.uri(name, element);
  }

  // RETRIEVING VALUES ============================================================================

  /**
   * Returns the meta data for modifications, replacing a shared instance by a private copy.
   * @return meta data
   */
  public final MetaData meta() {
    if(meta.shared) meta = new MetaData(meta);
    return meta;
  }

  /**
   * Returns the number of nodes.
   * @return number of nodes
   */
  public final int nodes() {
    return table.nodes;
  }

  /**
   * Returns a PRE value for the specified ID.
   * @param id unique node ID
   * @return PRE value or {@code -1} if ID was not found
   */
  public final int pre(final int id) {
    if(meta.updindex) return idmap.pre(id);

    // find PRE value in the table; start with specified ID
    final int size = nodes();
    for(int p = Math.max(0, id); p < size; p++) {
      if(id == id(p)) return p;
    }
    final int ps = Math.min(size, id);
    for(int p = 0; p < ps; p++) {
      if(id == id(p)) return p;
    }
    // ID not found
    return -1;
  }

  /**
   * Returns a unique node ID.
   * @param pre PRE value
   * @return node ID
   */
  public final int id(final int pre) {
    return table.read4(pre, 12);
  }

  /**
   * Returns the node kind ({@link #DOC}, {@link #ELEM}, {@link #TEXT}, {@link #ATTR},
   * {@link #COMM}, {@link #PI}).
   * @param pre PRE value
   * @return node kind
   */
  public final int kind(final int pre) {
    return table.read1(pre, 0) & 0x07;
  }

  /**
   * Returns a PRE value of the parent node.
   * @param pre PRE value
   * @param kind node kind
   * @return PRE value of the parent node
   */
  public final int parent(final int pre, final int kind) {
    return pre - dist(pre, kind);
  }

  /**
   * Returns the distance of the specified node.
   * @param pre PRE value
   * @param kind node kind
   * @return distance
   */
  public final int dist(final int pre, final int kind) {
    return switch(kind) {
      case ELEM -> table.read4(pre, 4);
      case TEXT, COMM, PI -> table.read4(pre, 8);
      case ATTR -> {
        int d = table.read1(pre, 0) >> 3 & IO.MAXATTS;
        // skip additional attributes if value is larger than maximum range
        if(d == IO.MAXATTS) while(d < pre && kind(pre - d) == ATTR) d++;
        yield d;
      }
      default -> pre + 1;
    };
  }

  /**
   * Returns the size value (number of descendant table entries).
   * @param pre PRE value
   * @param kind node kind
   * @return size value
   */
  public final int size(final int pre, final int kind) {
    return kind == ELEM || kind == DOC ? table.read4(pre, 8) : 1;
  }

  /**
   * Returns the number of attributes plus 1.
   * @param pre PRE value
   * @param kind node kind
   * @return number of attributes
   */
  public final int attSize(final int pre, final int kind) {
    int s = kind == ELEM ? table.read1(pre, 0) >> 3 & IO.MAXATTS : 1;
    // skip additional attributes if value is larger than maximum range
    if(s == IO.MAXATTS) {
      while(s < nodes() - pre && kind(pre + s) == ATTR) s++;
    }
    return s;
  }

  /**
   * Finds the specified attribute and returns its value.
   * @param att attribute ID of the attribute to be found
   * @param pre PRE value
   * @return attribute value or {@code null}
   */
  public final byte[] attValue(final int att, final int pre) {
    final int a = pre + attSize(pre, kind(pre));
    int p = pre;
    while(++p != a) {
      if(nameId(p) == att) return text(p, false);
    }
    return null;
  }

  /**
   * Returns the ID of the name of an element, attribute or processing instruction.
   * @param pre PRE value
   * @return name ID
   */
  public final int nameId(final int pre) {
    return table.read2(pre, 1) & 0x7FFF;
  }

  /**
   * Returns the name of an element, attribute or processing instruction.
   * @param pre PRE value
   * @param kind node kind
   * @return name
   */
  public final byte[] name(final int pre, final int kind) {
    if(kind == PI) {
      final byte[] name = text(pre, true);
      final int i = indexOf(name, ' ');
      return i == -1 ? name : substring(name, 0, i);
    }
    return (kind == ELEM ? elemNames : attrNames).key(nameId(pre));
  }

  /**
   * Returns the ID of the namespace URI of the addressed element or attribute.
   * @param pre PRE value
   * @param kind node kind
   * @return ID of the namespace URI, or {@code 0} if node has no namespace
   */
  public final int uriId(final int pre, final int kind) {
    return kind == ELEM || kind == ATTR ? table.read1(pre, kind == ELEM ? 3 : 11) & 0xFF : 0;
  }

  /**
   * Returns the type flags ({@link #IS_ID}, {@link #IS_IDREFS}) of an attribute.
   * @param pre PRE value
   * @return type flags
   */
  public final int attrType(final int pre) {
    return meta.atttypes ? table.read1(pre, 10) : 0;
  }

  /**
   * Returns the name and namespace URI of the addressed element or attribute.
   * @param pre PRE value
   * @param kind node kind
   * @return array with name and namespace URI
   */
  public final byte[][] qname(final int pre, final int kind) {
    final byte[] name = name(pre, kind);
    byte[] uri = null;
    final boolean hasPrefix = indexOf(name, ':') != -1;
    if(hasPrefix || !nspaces.isEmpty()) {
      final int uriId = uriId(pre, kind);
      if(uriId > 0) {
        uri = nspaces.uri(uriId);
      } else if(hasPrefix && eq(prefix(name), XML)) {
        uri = XMLToken.XML_URI;
      }
    }
    return new byte[][] { name, uri == null ? EMPTY : uri };
  }

  /**
   * Returns the namespace flag of the addressed element.
   * @param pre PRE value
   * @return namespace flag
   */
  public final boolean nsFlag(final int pre) {
    return (table.read1(pre, 1) & 0x80) != 0;
  }

  /**
   * Returns all namespace prefixes and URIs that are defined for the specified PRE value.
   * Should only be called for element nodes.
   * @param pre PRE value
   * @return key and value IDs
   */
  public final Atts namespaces(final int pre) {
    return nsFlag(pre) ? nspaces.values(pre, this) : new Atts();
  }

  /**
   * Returns the namespaces in scope of the specified element, including undeclarations.
   * @param pre PRE value of an element
   * @return prefixes and URIs
   */
  private Atts nsScope(final int pre) {
    final Atts ns = new Atts();
    for(int p = pre; p != -1 && kind(p) == ELEM; p = parent(p, ELEM)) ns.addMissing(namespaces(p));
    return ns;
  }

  /**
   * Returns the namespaces defined for the specified element, plus the namespace of its name.
   * @param pre PRE value of an element
   * @return prefixes and URIs
   */
  public final Atts elemNamespaces(final int pre) {
    final Atts nsp = namespaces(pre);
    final byte[][] qname = qname(pre, ELEM);
    final byte[] prefix = prefix(qname[0]);
    if(!nsp.contains(prefix) && !eq(prefix, XML)) nsp.add(prefix, qname[1]);
    return nsp;
  }

  /**
   * Returns the reference to a text (text, comment, pi, document) or attribute value.
   * @param pre PRE value
   * @return disk offset
   */
  public final long textRef(final int pre) {
    return table.read5(pre, 3);
  }

  /**
   * Returns a text (text, comment, pi, document) or attribute value.
   * @param pre PRE value
   * @param text text/attribute flag
   * @return atomized value
   */
  public abstract byte[] text(int pre, boolean text);

  /**
   * Returns a text (text, comment, pi, document) or attribute value as integer value.
   * {@link Long#MIN_VALUE} is returned if the input is no valid integer.
   * @param pre PRE value
   * @param text text/attribute flag
   * @return numeric value
   */
  public abstract long textItr(int pre, boolean text);

  /**
   * Returns a text (text, comment, pi, document) or attribute value as double value.
   * {@link Double#NaN} is returned if the input is no valid double.
   * @param pre PRE value
   * @param text text/attribute flag
   * @return numeric value
   */
  public abstract double textDbl(int pre, boolean text);

  /**
   * Returns the byte length of a (possibly compressed) text (text, comment, pi, document).
   * @param pre PRE value
   * @param text text/attribute flag
   * @return length
   */
  public abstract int textLen(int pre, boolean text);

  /**
   * Returns the size of the file that stores texts or attribute values.
   * @param text text or attribute value flag
   * @return size in bytes ({@code 0} for main-memory instances)
   */
  public long heapSize(@SuppressWarnings("unused") final boolean text) {
    return 0;
  }

  /**
   * Checks if the reference to a text (text, comment, pi, document) or attribute value is valid.
   * @param pre PRE value
   * @param text text/attribute flag
   * @return result of check
   */
  public abstract boolean validText(int pre, boolean text);

  // UPDATE OPERATIONS ============================================================================

  /**
   * Registers a modification of the database.
   * @param accuracy metadata that remains accurate
   */
  private void modified(final MetaUpdate accuracy) {
    meta().update(accuracy);
    locations = null;
    nsNames = null;
    nspaces.modified();
    modifications++;
  }

  /**
   * Returns the number of modifications since the database instance was created.
   * @return number of modifications
   */
  public final int modifications() {
    return modifications;
  }

  /**
   * Adds the nodes of an inserted subtree to the path index and the name statistics.
   * @param pre PRE value of the first inserted node
   * @param size number of inserted nodes
   * @return {@code true} if the metadata could be updated
   */
  private boolean indexPaths(final int pre, final int size) {
    // metadata can only be updated if it was accurate before
    if(!meta.complete || paths == null) return false;

    final int par = parent(pre, kind(pre));
    final PathNode node = par == -1 ? null : paths.node(par);
    if(par != -1 && node == null) return false;

    // stacks of open nodes: PRE values, element name IDs and path nodes
    final IntList pres = new IntList().add(par);
    final IntList names = new IntList().add(par != -1 && kind(par) == ELEM ? nameId(par) : 0);
    final ArrayList<PathNode> nodes = new ArrayList<>();
    nodes.add(node);

    final int last = pre + size;
    for(int curr = pre; curr < last; curr++) {
      final byte kind = (byte) kind(curr);
      final int parPre = parent(curr, kind);
      while(pres.peek() > parPre) {
        pres.pop();
        names.pop();
        nodes.removeLast();
      }
      final PathNode pn = nodes.getLast();
      final int name = names.peek();
      // nodes other than documents must be attached to an existing path node
      if(pn == null && kind != DOC) return false;

      switch(kind) {
        case DOC -> {
          pres.push(curr);
          names.push(0);
          nodes.add(paths.index(null, 0, DOC, null));
        }
        case ELEM -> {
          final int id = nameId(curr);
          elemNames.store(elemNames.key(id));
          if(name != 0) elemNames.createStats(name).setLeaf(false);
          pres.push(curr);
          names.push(id);
          nodes.add(paths.index(pn, id, ELEM, null));
        }
        case ATTR -> {
          final int id = nameId(curr);
          final byte[] value = text(curr, false);
          attrNames.store(attrNames.key(id), value);
          paths.index(pn, id, ATTR, value);
        }
        default -> {
          final byte[] value = text(curr, true);
          if(name != 0) {
            final Stats stats = elemNames.createStats(name);
            if(kind == TEXT) stats.add(value, meta);
            else stats.setLeaf(false);
          }
          paths.index(pn, 0, kind, value);
        }
      }
    }
    paths.finish(meta, elemNames);
    return true;
  }

  /**
   * Updates (renames) the name of an element, attribute or processing instruction.
   * @param pre PRE value of the node to be updated
   * @param kind node kind of the updated node
   * @param name name of the new element, attribute or processing instruction
   * @param uri namespace URI
   */
  public final void update(final int pre, final int kind, final byte[] name, final byte[] uri) {
    modified(MetaUpdate.NONE);

    if(kind == PI) {
      updateText(pre, trim(concat(name, cpToken(' '), atom(pre))), PI);
    } else {
      // check if namespace has changed
      final byte[] prefix = prefix(name);
      final int oldUriId = nspaces.uriIdForPrefix(prefix, pre, this);
      final boolean changed = nspaces.declare(oldUriId, uri);
      final boolean nsFlag = uri.length != 0 && changed && !eq(prefix, XML);
      final int nsPre = kind == ATTR ? parent(pre, kind) : pre;
      final int uriId = nsFlag ? declare(nsPre, prefix, uri) : uri.length == 0 ? 0 : oldUriId;

      // write IDs of namespace URI and name
      final ValueIndex[] indexes = meta.updindex ? valueIndexes() : new ValueIndex[0];
      for(final ValueIndex index : indexes) index.rename(pre, kind);
      if(kind == ATTR) {
        // renamed attributes lose their DTD type
        if(meta.atttypes) table.write1(pre, 10, 0);
        table.write1(pre, 11, uriId);
        table.write2(pre, 1, attrNames.put(name));
      } else {
        table.write1(pre, 3, uriId);
        table.write2(pre, 1, (nsFlag(pre) ? 1 << 15 : 0) | elemNames.put(name));
        if(prefix.length == 0 && changed) {
          // a changed default namespace is not propagated to descendants
          if(uri.length == 0) declare(pre, EMPTY, EMPTY);
          inheritDefault(pre, oldUriId != 0 ? nspaces.uri(oldUriId) : EMPTY);
        }
      }
      for(final ValueIndex index : indexes) index.renamed(pre, kind);
    }
  }

  /**
   * Declares a default namespace for child elements without own default namespace.
   * @param pre PRE value of the parent element
   * @param uri namespace URI
   */
  private void inheritDefault(final int pre, final byte[] uri) {
    final int end = pre + size(pre, ELEM);
    for(int p = pre + attSize(pre, ELEM); p < end;) {
      final int k = kind(p);
      if(k == ELEM && !namespaces(p).contains(EMPTY)) declare(p, EMPTY, uri);
      p += size(p, k);
    }
  }

  /**
   * Updates (replaces) the value of a single text, comment, pi, attribute or document node.
   * @param pre PRE value of the node to be updated
   * @param kind node kind
   * @param value value to be updated (text, comment, pi, attribute, document name)
   */
  public final void update(final int pre, final int kind, final byte[] value) {
    final byte[] val = kind == PI ? trim(concat(name(pre, kind), cpToken(' '), value)) : value;
    if(eq(val, text(pre, kind != ATTR))) return;

    modified(MetaUpdate.COUNTS);
    updateText(pre, val, kind);
    if(kind == DOC) resources.rename(pre, value);
  }

  /**
   * Rapid Replace implementation. Replaces parts of the database with the specified data instance.
   * @param pre PRE value of the node to be replaced
   * @param source clip with source data
   * @return success flag
   */
  public final boolean replace(final int pre, final DataClip source) {
    final int sCount = source.size();
    if(sCount == 0 || !bufferSize(sCount)) return false;

    modified(MetaUpdate.COMPLETE);

    // update index structures
    final int tKind = kind(pre), tSize = size(pre, tKind), tPar = parent(pre, tKind);
    indexDelete(pre, id(pre), tSize);
    // the replaced target document is removed; source documents are counted below
    if(tKind == DOC) --meta.ndocs;

    final Data sData = source.data;
    int sTopPre = source.start;
    for(int sPre = source.start; sPre < source.end; sPre++) {
      // properties of the source node
      final int sKind = sData.kind(sPre);
      final int sSize = sData.size(sPre, sKind);
      final int sPar = sData.parent(sPre, sKind);
      final int cPre = pre + sPre - source.start;

      // calculate new distance value
      final int cDist;
      if(sPre == sTopPre) {
        // handle top level entry: calculate distance based on target database
        cDist = cPre - tPar;
        // calculate PRE value of next top level entry
        sTopPre += sSize;
      } else {
        cDist = sPre - sPar;
      }

      switch(sKind) {
        case DOC -> {
          // add document
          doc(sSize, sData.text(sPre, true));
          ++meta.ndocs;
        }
        case ELEM ->
          // add element (rapid replace is only used without namespaces)
          elem(cDist, elemNames.put(sData.name(sPre, sKind)), sData.attSize(sPre, sKind), sSize,
              0, false);
        case TEXT, COMM, PI ->
          // add text
          text(cDist, sData.text(sPre, true), sKind);
        case ATTR ->
          // add attribute
          attr(cDist, attrNames.put(sData.name(sPre, sKind)), sData.text(sPre, false), 0,
              sData.attrType(sPre));
        default -> { }
      }
    }

    // replace table entries, reset buffer size
    table.replace(pre, buffer(), tSize);
    bufferSize(1);

    // if necessary, increase/decrease size of ancestors and adjust distances of siblings
    final int diff = sCount - tSize;
    if(diff != 0) {
      int p = tPar;
      while(p >= 0) {
        final int k = kind(p);
        size(p, k, size(p, k) + diff);
        p = parent(p, k);
      }
      updateDist(pre + sCount, diff);
    }

    // adjust attribute size of parent if attributes are inserted
    // attribute size of parent cannot be decreased via a replace expression.
    int sPre = source.start;
    if(sData.kind(sPre) == ATTR) {
      int d = 0;
      while(sPre < source.end && sData.kind(sPre++) == ATTR) d++;
      if(d > 1) attSize(tPar, kind(tPar), d + attSize(tPar, ELEM) - 1);
    }

    // add entries to index structures
    indexAdd(pre, lastid - sCount + 1, sCount, source);
    // register new paths and names; invalidate metadata if this is not possible
    if(!indexPaths(pre, sCount)) modified(MetaUpdate.NONE);
    return true;
  }

  /**
   * Deletes a node and its descendants.
   * @param pre PRE value of the node to be deleted
   */
  public final void delete(final int pre) {
    modified(MetaUpdate.COMPLETE);

    // delete references in document index
    int kind = kind(pre);
    final int size = size(pre, kind);

    // delete entries in value indexes
    indexDelete(pre, id(pre), size);

    // delete textual values
    if(kind != DOC && kind != ELEM) delete(pre, kind != ATTR);

    // attributes: reduce attribute size and size of the parent element
    int par = pre;
    if(kind == ATTR) {
      par = parent(par, ATTR);
      attSize(par, ELEM, attSize(par, ELEM) - 1);
      size(par, ELEM, size(par, ELEM) - 1);
      kind = kind(par);
    }

    // delete namespace nodes and propagate PRE value shifts (before node sizes are touched!)
    nspaces.delete(pre, size, this);

    // reduce size of ancestors
    while(par > 0 && kind != DOC) {
      par = parent(par, kind);
      kind = kind(par);
      size(par, kind, size(par, kind) - size);
    }

    // decrease document counter
    if(kind(pre) == DOC) --meta.ndocs;

    // delete node from table structure and reduce document size
    table.delete(pre, size);

    updateDist(pre, -size);
  }

  /**
   * Inserts standalone attributes (without root element).
   * @param pre target PRE value (insertion position)
   * @param par target parent PRE value of node
   * @param source clip with source data
   */
  public final void insertAttr(final int pre, final int par, final DataClip source) {
    if(nspaces.isEmpty() && source.data.nspaces.isEmpty()) {
      insert(pre, par, source);
    } else {
      // #1168/2: store one by one (otherwise, namespace declarations may be added more than once)
      for(int s = 0; s < source.fragments; s++) {
        final int start = source.start + s;
        insert(pre + s, par, new DataClip(source.data, start, start + 1));
      }
    }
    attSize(par, ELEM, attSize(par, ELEM) + source.size());
  }

  /**
   * Inserts a data instance at the specified PRE value. Notes:
   * <ul>
   *   <li> The data instance in the specified data clip must differ from this instance.</li>
   *   <li> Attributes must be inserted via {@link #insertAttr}.</li>
   * </ul>
   * @param pre target PRE value (insertion position)
   * @param par target parent PRE value of node ({@code -1} if document is added)
   * @param source clip with source data
   */
  public final void insert(final int pre, final int par, final DataClip source) {
    final int sCount = source.size();
    if(sCount == 0) return;

    modified(MetaUpdate.EXACT);
    resources.docs();

    // resize buffer to cache more entries
    final int bSize = Math.min(sCount, IO.ENTRIES);
    bufferSize(bSize);

    // organize namespaces to avoid duplicate declarations
    final NSScope nsScope = new NSScope(pre, sCount, this);

    final Data sData = source.data;
    // indicates if namespaces need to be considered
    final boolean ns = !nspaces.isEmpty() || !sData.nspaces.isEmpty();
    // namespaces of the new parent that are not inherited (copy-namespaces no-inherit)
    final Atts parScope = ns && !source.inherit() && par != -1 ? nsScope(par) : null;
    int c = 0, sTopPre = source.start;
    for(int sPre = sTopPre; sPre < source.end; sPre++, c++) {
      if(c != 0 && c % bSize == 0) insert(pre + c - bSize);

      // values of source node
      final int sKind = sData.kind(sPre);
      final int sSize = sData.size(sPre, sKind);

      // PRE and DIST value of new node
      final int nPre = pre + c, nDist;
      final boolean top = sPre == sTopPre;
      if(top) {
        // handle top level entry: calculate distance based on target database
        nDist = nPre - par;
        // calculate PRE value of next top level entry
        sTopPre += sSize;
      } else {
        // handle descendant node: calculate distance based on source database
        nDist = sData.dist(sPre, sKind);
      }
      // documents: use -1 as namespace root
      final int nsPre = sKind == DOC ? -1 : nPre - nDist;
      nsScope.loop(nsPre, c);

      switch(sKind) {
        case DOC -> {
          // add document
          nsScope.open(nPre);
          doc(sSize, sData.text(sPre, true));
          ++meta.ndocs;
        }
        case ELEM -> {
          // add element
          final Atts nsp = ns ? sData.elemNamespaces(sPre) : new Atts();
          if(parScope != null && top) {
            final int ps = parScope.size();
            for(int p = 0; p < ps; p++) {
              final byte[] prefix = parScope.name(p);
              if(parScope.value(p).length != 0 && !nsp.contains(prefix)) nsp.add(prefix, EMPTY);
            }
          }
          final boolean nsFlag = nsScope.open(nPre, nsp);
          final byte[] name = sData.name(sPre, sKind);
          elem(nDist, elemNames.put(name), sData.attSize(sPre, sKind), sSize,
              nspaces.uriIdForPrefix(prefix(name), true), nsFlag);
        }
        case TEXT, COMM, PI ->
          // add text, comment or processing instruction
          text(nDist, sData.text(sPre, true), sKind);
        case ATTR -> {
          // add attribute
          final byte[] name = sData.name(sPre, sKind);
          int uriId = sData.uriId(sPre, sKind);
          // extend namespace scope and write namespace flag if attribute has a new namespace
          if(uriId != 0) {
            final byte[] prefix = prefix(name), uri = sData.nspaces.uri(uriId);
            uriId = nspaces.uriIdForPrefix(prefix, false);
            if(nspaces.declare(uriId, uri) && !eq(prefix, XML)) uriId = declare(nsPre, prefix, uri);
          }
          attr(nDist, attrNames.put(name), sData.text(sPre, false), uriId, sData.attrType(sPre));
        }
        default -> { }
      }
    }
    // finalize and update namespace structure
    nsScope.close();

    // write final entries and reset buffer
    if(bufferPos != 0) insert(pre + c - 1 - (c - 1) % bSize);
    bufferSize(1);

    // increase size of ancestors
    int cPre = par;
    while(cPre >= 0) {
      final int cKind = kind(cPre);
      size(cPre, cKind, size(cPre, cKind) + sCount);
      cPre = parent(cPre, cKind);
    }

    // update index structures
    indexAdd(pre, id(pre), sCount, source);

    // register new paths and names; invalidate metadata if this is not possible
    if(!indexPaths(pre, sCount)) modified(MetaUpdate.NONE);

    // finally, update distances
    updateDist(pre + sCount, sCount);
  }

  /**
   * This method updates the distance values of the specified PRE value
   * and the following siblings of all ancestor-or-self nodes.
   * @param pre root node
   * @param size size to be added/removed
   */
  private void updateDist(final int pre, final int size) {
    if(updateDists) {
      int p = pre;
      while(p < nodes()) {
        final int k = kind(p);
        if(k == DOC) break;
        dist(p, k, dist(p, k) + size);
        p += size(p, k);
      }
    }
  }

  /**
   * Sets the node ID.
   * @param pre PRE value
   * @param value value to be stored
   */
  public final void id(final int pre, final int value) {
    table.write4(pre, 12, value);
  }

  /**
   * Sets the size value.
   * @param pre PRE value
   * @param kind node kind
   * @param value value to be stored
   */
  public final void size(final int pre, final int kind, final int value) {
    if(kind == ELEM || kind == DOC) table.write4(pre, 8, value);
  }

  /**
   * Sets the reference to a text/attribute value.
   * @param pre PRE value
   * @param off offset
   */
  protected final void textRef(final int pre, final long off) {
    table.write5(pre, 3, off);
  }

  /**
   * Updates the specified text or attribute value.
   * @param pre PRE value
   * @param value content
   * @param kind node kind
   */
  protected abstract void updateText(int pre, byte[] value, int kind);

  /**
   * Sets the distance.
   * @param pre PRE value
   * @param kind node kind
   * @param value value
   */
  public final void dist(final int pre, final int kind, final int value) {
    if(kind == ATTR) table.write1(pre, 0, Math.min(value, IO.MAXATTS) << 3 | ATTR);
    else if(kind != DOC) table.write4(pre, kind == ELEM ? 4 : 8, value);
  }

  /**
   * Sets the attribute size.
   * @param pre PRE value
   * @param kind node kind
   * @param value value
   */
  private void attSize(final int pre, final int kind, final int value) {
    // the magic value 31 is used to signal that there are 31 or more attributes
    if(kind == ELEM) table.write1(pre, 0, Math.min(value, IO.MAXATTS) << 3 | ELEM);
  }

  /**
   * Declares a namespace for the specified element.
   * @param pre PRE value of the element
   * @param prefix prefix
   * @param uri namespace URI
   * @return ID of the namespace URI
   */
  private int declare(final int pre, final byte[] prefix, final byte[] uri) {
    nsFlag(pre, true);
    return nspaces.add(pre, prefix, uri, this);
  }

  /**
   * Sets the namespace flag.
   * @param pre PRE value
   * @param nsFlag namespace flag
   */
  private void nsFlag(final int pre, final boolean nsFlag) {
    table.write1(pre, 1, table.read1(pre, 1) & 0x7F | (nsFlag ? 0x80 : 0));
  }

  /**
   * Deletes the namespace declaration of a prefix from the addressed element.
   * @param pre PRE value
   * @param prefix prefix
   */
  public final void undeclare(final int pre, final byte[] prefix) {
    if(nsFlag(pre)) {
      modified(MetaUpdate.NONE);
      nsFlag(pre, nspaces.deletePrefix(pre, prefix, this));
    }
  }

  /**
   * Inserts the internal buffer to the storage without updating the table structure.
   * @param pre insert position
   */
  public final void insert(final int pre) {
    table.insert(pre, buffer());
  }

  /**
   * Deletes the specified text entry.
   * @param pre PRE value
   * @param text text (text, comment or pi) or attribute flag
   */
  protected abstract void delete(int pre, boolean text);

  // INSERTS WITHOUT TABLE UPDATES ================================================================

  /** Buffer for caching new table entries. */
  private byte[] buffer = new byte[IO.NODESIZE];
  /** Buffer position. */
  private int bufferPos;

  /**
   * Tries to resize the update buffer.
   * @param size number of table entries
   * @return success flag
   */
  private boolean bufferSize(final int size) {
    final int bs = size << IO.NODEPOWER;
    if(bs < 0) return false;
    buffer = new byte[bs];
    return true;
  }

  /**
   * Adds a document to the internal update buffer.
   * @param size node size
   * @param value document name
   */
  public final void doc(final int size, final byte[] value) {
    final int id = newID();
    final long v = textRef(value, true);
    s(DOC); s(0); s(0); s(v >> 32);
    s(v >> 24); s(v >> 16); s(v >> 8); s(v);
    s(size >> 24); s(size >> 16); s(size >> 8); s(size);
    s(id >> 24); s(id >> 16); s(id >> 8); s(id);
  }

  /**
   * Adds an element to the internal update buffer.
   * @param dist parent distance
   * @param nameId ID of element name
   * @param asize number of attributes
   * @param size node size
   * @param uriId ID of namespace URI
   * @param nsFlag namespace flag
   */
  public final void elem(final int dist, final int nameId, final int asize, final int size,
      final int uriId, final boolean nsFlag) {

    // build and insert new entry
    final int id = newID();
    final int n = nsFlag ? 1 << 7 : 0;
    s(Math.min(IO.MAXATTS, asize) << 3 | ELEM);
    s(n | (byte) (nameId >> 8)); s(nameId); s(uriId);
    s(dist >> 24); s(dist >> 16); s(dist >> 8); s(dist);
    s(size >> 24); s(size >> 16); s(size >> 8); s(size);
    s(id >> 24); s(id >> 16); s(id >> 8); s(id);
  }

  /**
   * Adds a text, comment or processing instruction to the internal update buffer.
   * @param dist parent distance
   * @param value string value
   * @param kind node kind
   */
  public final void text(final int dist, final byte[] value, final int kind) {
    // build and insert new entry
    final int id = newID();
    final long v = textRef(value, true);
    s(kind); s(0); s(0); s(v >> 32);
    s(v >> 24); s(v >> 16); s(v >> 8); s(v);
    s(dist >> 24); s(dist >> 16); s(dist >> 8); s(dist);
    s(id >> 24); s(id >> 16); s(id >> 8); s(id);
  }

  /**
   * Adds an attribute to the internal update buffer.
   * @param dist parent distance
   * @param nameId ID of attribute name
   * @param value attribute value
   * @param uriId ID of namespace URI
   * @param type type flags ({@link #IS_ID}, {@link #IS_IDREFS})
   */
  public final void attr(final int dist, final int nameId, final byte[] value, final int uriId,
      final int type) {
    // add attribute to text storage
    final int id = newID();
    final long v = textRef(value, false);
    s(Math.min(IO.MAXATTS, dist) << 3 | ATTR);
    s(nameId >> 8); s(nameId); s(v >> 32);
    s(v >> 24); s(v >> 16); s(v >> 8); s(v);
    s(0); s(0); s(type); s(uriId);
    s(id >> 24); s(id >> 16); s(id >> 8); s(id);
    if(type != 0 && !meta.atttypes) meta().atttypes = true;
  }

  /**
   * Stores the specified value in the update buffer.
   * @param value value to be stored
   */
  private void s(final int value) {
    buffer[bufferPos++] = (byte) value;
  }

  /**
   * Generates a new ID.
   * @return ID
   */
  private int newID() {
    return ++lastid;
  }

  /**
   * Stores the specified value in the update buffer.
   * @param value value to be stored
   */
  private void s(final long value) {
    buffer[bufferPos++] = (byte) value;
  }

  /**
   * Returns the byte buffer.
   * @return byte buffer
   */
  private byte[] buffer() {
    final byte[] bb = bufferPos == buffer.length ? buffer : Arrays.copyOf(buffer, bufferPos);
    bufferPos = 0;
    return bb;
  }

  /**
   * Generates a reference for a text (text, comment, pi, document) or attribute value.
   * @param value text to be indexed
   * @param text text/attribute flag
   * @return reference
   */
  protected abstract long textRef(byte[] value, boolean text);

  /**
   * Deletes entries from the index structures.
   * @param pre first PRE value of the nodes to delete
   * @param id ID (a simple value update is indicated by the value {@code -1})
   * @param size number of descendants
   */
  protected final void indexDelete(final int pre, final int id, final int size) {
    if(id != -1) resources.delete(pre, size);
    if(meta.updindex) {
      for(final ValueIndex index : valueIndexes()) index.delete(pre, size);
      if(id != -1) {
        // base IDs ascend with PRE values, inserted nodes have no base descendants
        final int baseid = idmap.baseid();
        if(id <= baseid) {
          int last = pre + size - 1;
          while(id(last) > baseid) last--;
          idmap.markDeleted(id, id(last));
        }
        idmap.delete(pre, id, -size);
      }
    }
  }

  /**
   * Inserts new entries in the index structure.
   * @param pre first PRE value of the nodes to insert
   * @param id ID (a simple value update is indicated by the value {@code -1})
   * @param size number of descendants
   * @param clip data clip to be inserted
   */
  protected final void indexAdd(final int pre, final int id, final int size, final DataClip clip) {
    if(id != -1) resources.insert(pre, clip);
    if(meta.updindex) {
      if(id != -1) idmap.insert(pre, id, size);
      for(final ValueIndex index : valueIndexes()) index.insert(pre, size);
    }
  }

  /**
   * Returns the existing value indexes.
   * @return value indexes
   */
  public final ValueIndex[] valueIndexes() {
    final ValueIndex[] indexes = { textIndex, attrIndex, tokenIndex, ftIndex };
    int i = 0;
    for(final ValueIndex index : indexes) {
      if(index != null) indexes[i++] = index;
    }
    return i == indexes.length ? indexes : Arrays.copyOf(indexes, i);
  }

  // HELPER FUNCTIONS =============================================================================

  /**
   * Indicates if this data instance is in main memory or on disk.
   * @return result of check
   */
  public abstract boolean inMemory();

  @Override
  public final String toString() {
    final int max = 20;
    final DataPrinter dp = new DataPrinter(this);
    dp.add(0, max);
    return nodes() > max ? dp + Text.DOTS : dp.toString();
  }
}
