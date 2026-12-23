package org.basex.index.resource;

import static org.basex.data.DataText.*;
import static org.basex.util.Token.*;

import java.io.*;

import org.basex.data.*;
import org.basex.io.in.DataInput;
import org.basex.io.out.DataOutput;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * <p>This data structure contains references to all document nodes in a database.
 * The document nodes are incrementally updated.</p>
 *
 * <p>If updates are performed, the path order is discarded, as the update would be more expensive
 * in some cases (e.g. when bulk insertions of new documents are performed). A tree structure could
 * be introduced to offer better general performance.</p>
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @author Lukas Kircher
 */
final class Docs {
  /** Data reference. */
  private final Data data;
  /** Pre values of document nodes (can be {@code null}).
   * This variable should always be requested via {@link #docs()}. */
  private IntList docList;
  /** Document paths (can be {@code null}).
   * This variable should always be requested via {@link #paths()}. */
  private TokenList pathList;
  /** Comparison keys of the document paths (can be {@code null}). */
  private TokenList pathKeys;
  /** Mapping for path order (can be {@code null}).
   * This variable should always be requested via {@link #order()}. */
  private int[] pathOrder;
  /** Dirty flag. */
  private boolean dirty;
  /** Indicates if a path index is available. */
  private boolean pathIndex;

  /**
   * Constructor.
   * @param data data reference
   */
  Docs(final Data data) {
    this.data = data;
  }

  /**
   * Reads the document index.
   * @param in input stream
   * @throws IOException I/O exception
   */
  synchronized void read(final DataInput in) throws IOException {
    docList = in.readDiffs();
    pathIndex = data.meta.dbFile(DATAPTH).exists();
  }

  /**
   * Writes the document index.
   * @param out output stream
   * @throws IOException I/O exception
   */
  void write(final DataOutput out) throws IOException {
    out.writeDiffs(docs());
    if(dirty && pathIndex) {
      // retrieve paths (must be called before file is opened for writing!)
      final byte[][] paths = paths().toArray();
      // write paths
      try(DataOutput doc = new DataOutput(data.meta.dbFile(DATAPTH))) {
        doc.writeTokens(paths);
      }
      dirty = false;
    }
  }

  /**
   * Returns a list with the {@code pre} values of all document nodes.
   * @return PRE values
   */
  synchronized IntList docs() {
    if(docList == null) {
      final IntList pres = new IntList();
      final int is = data.nodes();
      for(int pre = 0; pre < is;) {
        final int k = data.kind(pre);
        if(k == Data.DOC) pres.add(pre);
        pre += data.size(pre, k);
      }
      update();
      docList = pres;
    }
    return docList;
  }

  /**
   * Returns a list with the document paths.
   * @return document paths
   */
  private synchronized TokenList paths() {
    if(pathList != null) return pathList;

    final IntList docs = docs();
    final int ds = docs.size();
    if(pathIndex) {
      // try to read paths from disk
      try(DataInput in = new DataInput(data.meta.dbFile(DATAPTH))) {
        pathList = new TokenList(in.readTokens());
      } catch(final IOException ex) {
        Util.debug(ex);
      }
      // discard paths of databases that were created with an older version (case-folded paths)
      if(pathList != null && (pathList.size() != ds || ds > 0 &&
          !eq(pathList.get(0), normalize(data.text(docs.get(0), true))))) pathList = null;
    }

    // generate paths
    if(pathList == null) {
      // paths have not been stored to disk yet; scan table
      final TokenList paths = new TokenList(ds);
      for(int d = 0; d < ds; d++) {
        paths.add(normalize(data.text(docs.get(d), true)));
      }
      pathIndex = true;
      pathList = paths;
      update();
    }
    return pathList;
  }

  /**
   * Returns a list with the comparison keys of the document paths.
   * @return comparison keys (can be internal representation!)
   */
  private synchronized TokenList keys() {
    final TokenList paths = paths();
    if(Prop.CASE) return paths;
    if(pathKeys == null) {
      final TokenList keys = new TokenList(paths.size());
      for(final byte[] path : paths) {
        final byte[] key = key(path);
        keys.add(eq(key, path) ? path : key);
      }
      pathKeys = keys;
    }
    return pathKeys;
  }

  /**
   * Returns an array with offsets to the sorted document paths.
   * @return path order
   */
  private synchronized int[] order() {
    if(pathOrder == null) {
      pathOrder = Array.createOrder(keys().toArray(), false, true);
    }
    return pathOrder;
  }

  /**
   * Adds entries to the index and updates subsequent nodes.
   * @param pre insertion position
   * @param clip data clip
   */
  void insert(final int pre, final DataClip clip) {
    // find all document nodes in the given data instance
    final IntList il = new IntList();
    final Data src = clip.data;
    for(int dpre = clip.start; dpre < clip.end;) {
      final int k = src.kind(dpre);
      if(k == Data.DOC) il.add(pre + dpre);
      dpre += src.size(dpre, k);
    }
    final int[] pres = il.finish();
    final int ps = pres.length;

    // find insertion offset
    final IntList docs = docs();
    int i = docs.sortedIndexOf(pre);
    if(i < 0) i = -i - 1;

    // insert paths from given data instance
    if(pathIndex) {
      final TokenList paths = paths();
      final byte[][] tmp = new byte[ps][];
      for(int t = 0; t < ps; t++) tmp[t] = normalize(clip.data.text(pres[t] - pre, true));
      paths.insert(i, tmp);
    }

    // insert PRE values
    docs.insert(i, pres);
    // adjust PRE values of following document nodes
    docs.incFrom(clip.size(), i + ps);

    update();
  }

  /**
   * Deletes the specified entry and updates subsequent nodes.
   * @param pre PRE value
   * @param size number of deleted nodes
   */
  void delete(final int pre, final int size) {
    // find insertion offset
    final IntList docs = docs();
    final int doc = docs.sortedIndexOf(pre);

    // PRE value points to a document node...
    if(doc >= 0) {
      if(pathIndex) paths().remove(doc);
      docs.remove(doc);
    }

    // adjust PRE values of following document nodes
    docs.incFrom(-size, doc < 0 ? -doc - 1 : doc);
    update();
  }

  /**
   * Updates the index after a document has been renamed.
   * @param pre PRE value of updated document
   * @param value new name
   */
  void rename(final int pre, final byte[] value) {
    if(pathIndex) paths().set(docs().sortedIndexOf(pre), normalize(value));
    update();
  }

  /**
   * Notifies the meta structures of an update and invalidates the indexes.
   */
  private synchronized void update() {
    pathOrder = null;
    pathKeys = null;
    data.meta.dirty = true;
    dirty = true;
  }

  /**
   * Returns the PRE values of all document nodes matching the specified path.
   * @param path input path
   * @param scope scope of the returned documents
   * @return PRE values (can be internal representation!)
   */
  synchronized IntList docs(final String path, final DocScope scope) {
    // invalid path, or no documents: return empty list
    final String pth = MetaData.normPath(path);
    if(pth == null) return new IntList(0);

    // empty path: return all documents
    final IntList docs = docs();
    if(scope == DocScope.ALL && pth.isEmpty()) return docs;

    // normalize paths, check for explicit directory indicator
    byte[] exact = EMPTY, prefix = key(normalize(token(pth)));
    if(!(pth.isEmpty() || Strings.endsWith(pth, '/'))) {
      exact = prefix;
      prefix = concat(exact, cpToken('/'));
    }

    // relevant paths: exact hits and prefixes
    final TokenSet set = scope == DocScope.DIRECTORY ? new TokenSet() : null;
    final IntList il = new IntList();
    final TokenList keys = keys();
    final int ks = keys.size();
    for(int k = 0; k < ks; k++) {
      final byte[] pt = keys.get(k);
      boolean add = eq(pt, exact);
      if(!add) {
        add = startsWith(pt, prefix);
        if(add && scope != DocScope.ALL) {
          final int i = indexOf(pt, cpToken('/'), prefix.length + 1);
          if(i != -1) add = scope == DocScope.DIRECTORY && set.add(substring(pt, prefix.length, i));
        }
      }
      if(add) il.add(docs.get(k));
    }
    return il;
  }

  /**
   * Returns the PRE value of a document node that matches the specified path.
   * @param path input path
   * @return PRE value, or {@code -1} if the document does not exist or if the path is invalid
   */
  synchronized int doc(final String path) {
    final int f = first(path);
    return f == -1 ? -1 : docs().get(order()[f]);
  }

  /**
   * Returns the PRE values of all document nodes whose path equals the specified path.
   * @param path input path
   * @return PRE values
   */
  synchronized IntList docsAt(final String path) {
    final IntList il = new IntList();
    final int f = first(path);
    if(f != -1) {
      final TokenList keys = keys();
      final IntList docs = docs();
      final int[] order = order();
      final byte[] key = keys.get(order[f]);
      for(int o = f; o < order.length && eq(keys.get(order[o]), key); o++) {
        il.add(docs.get(order[o]));
      }
    }
    return il.sort();
  }

  /**
   * Returns the position of the first entry in the path order that matches the specified path.
   * @param path input path
   * @return position, or {@code -1} if no document has this path or if the path is invalid
   */
  private int first(final String path) {
    final String pth = MetaData.normPath(path);
    if(pth == null || pth.isEmpty()) return -1;
    final byte[] npth = key(normalize(token(pth)));
    final TokenList keys = keys();
    final int[] order = order();
    final int ol = order.length;
    int l = 0, h = ol;
    while(l < h) {
      final int m = l + h >>> 1;
      if(compare(keys.get(order[m]), npth) < 0) l = m + 1;
      else h = m;
    }
    return l < ol && eq(keys.get(order[l]), npth) ? l : -1;
  }

  /**
   * Determines whether the given path is the path to a document directory.
   * @param path given path (will be normalized by adding a trailing slash)
   * @return path to a directory or not
   */
  synchronized boolean isDir(final String path) {
    final byte[] prefix = key(concat(path, cpToken('/')));
    for(final byte[] key : keys()) {
      if(startsWith(key, prefix)) return true;
    }
    return false;
  }

  /**
   * Adds the database paths for the child documents of the given path to the given map.
   * @param path path
   * @param dir returns directories instead of files
   * @param map map with resource types
   */
  synchronized void children(final String path, final boolean dir,
      final TokenObjectMap<ResourceType> map) {

    final String pth = MetaData.normPath(path);
    if(pth == null) return;

    // normalize root path
    byte[] root = token(pth);
    if(root.length != 0) root = concat(root, cpToken('/'));

    final IntList docs = docs();
    final int ds = docs.size();
    for(int d = 0; d < ds; d++) {
      byte[] np = data.text(docs.get(d), true);
      if(startsWith(np, root)) {
        np = substring(np, root.length, np.length);
        final int i = indexOf(np, cpToken('/'));
        // no more slashes means this must be a leaf
        if(!dir && i == -1) map.put(np, ResourceType.XML);
        else if(dir && i >= 0) map.put(substring(np, 0, i), ResourceType.XML);
      }
    }
  }

  /**
   * Returns the normalized index path representation for the specified path.
   * The returned path begins with a slash.
   * @param path input path (without leading slash)
   * @return canonical path
   */
  private static byte[] normalize(final byte[] path) {
    return concat(cpToken('/'), path);
  }

  /**
   * Returns the key of a path for comparisons. As the index must be platform-independent,
   * the case is not folded before a path is stored, but before it is compared.
   * @param path normalized path
   * @return comparison key
   */
  private static byte[] key(final byte[] path) {
    return Prop.CASE ? path : lc(path);
  }

  @Override
  public String toString() {
    final Table table = new Table();
    table.header.add(TABLEPRE);
    table.header.add(TABLECON);

    final TokenList paths = paths();
    final IntList docs = docs();
    final int ds = docs.size();
    for(int d = 0; d < ds; d++) {
      table.contents.add(new TokenList().add(docs.get(d)).add(paths.get(d)));
    }
    return table.toString();
  }
}
