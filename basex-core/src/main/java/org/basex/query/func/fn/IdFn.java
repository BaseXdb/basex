package org.basex.query.func.fn;

import static org.basex.query.QueryError.*;
import static org.basex.util.Token.*;

import java.util.*;

import org.basex.data.*;
import org.basex.index.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.expr.index.*;
import org.basex.query.iter.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Id functions.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
abstract class IdFn extends ContextFn {
  /** Map for data references and ID flags. */
  private final Map<Data, Boolean> indexed = Collections.synchronizedMap(new IdentityHashMap<>());

  @Override
  public final Value value(final QueryContext qc) throws QueryException {
    final Expr values = arg(0);
    final Iter ir = values.atomIter(qc, info);
    final XNode node = toNodeOrNull(arg(1), qc);

    final XNode root = (node != null ? node : toNode(contextArg(qc), qc)).root();
    if(root.kind() != Kind.DOCUMENT) throw IDDOC.get(info);

    final TokenSet idSet = new TokenSet();
    for(Item ids; (ids = qc.next(ir)) != null;) {
      for(final byte[] id : distinctTokens(toToken(ids, values))) {
        if(XMLToken.isNCName(id)) idSet.put(id);
      }
    }
    if(idSet.isEmpty()) return Empty.VALUE;

    final GNodeBuilder results = new GNodeBuilder();
    final boolean idref = idref();
    if(index(root, idref)) {
      // create index iterator
      final Data data = root.data();
      final ValueAccess va = new ValueAccess(info, idSet, idref ? IndexType.TOKEN :
        IndexType.ATTRIBUTE, null, new IndexStaticDb(data, info));

      // collect and return index results, filtered by ID/IDREF attributes
      final Iter iter = va.iter(qc);
      for(Item item; (item = qc.next(iter)) != null;) {
        // check attribute name; check root if database has more than one document
        final XNode attr = (XNode) item;
        if(isId(attr, idref) && (idref || idSet.remove(attr.string()) != 0) &&
            (data.meta.ndocs == 1 || attr.root().is(root))) {
          results.add(idref ? attr : attr.parent());
        }
      }
    } else {
      // otherwise, do sequential scan: parse node and its descendants
      add(idSet, idSet.size(), results, root);
    }
    return results.value(this);
  }

  /**
   * Checks if the IDs can be found in the index.
   * @param root root node
   * @param idref follow IDREF
   * @return result of check
   */
  private boolean index(final XNode root, final boolean idref) {
    // check if index exists
    final Data data = root.data();
    if(data == null || (idref ? !data.meta.tokenindex : !data.meta.attrindex)) return false;
    // check if index names contain ID attributes (token index for IDREF, attribute index for ID)
    final IndexType type = idref ? IndexType.TOKEN : IndexType.ATTRIBUTE;
    return indexed.computeIfAbsent(data, d -> new IndexNames(type, d).containsIds(idref));
  }

  /**
   * Checks if an attribute is an ID or IDREF attribute.
   * @param attr attribute
   * @param idref IDREF flag
   * @return result of check
   */
  private static boolean isId(final XNode attr, final boolean idref) {
    return (attr.attrType() & (idref ? Data.IS_IDREFS : Data.IS_ID)) != 0 ||
      XMLToken.isId(attr.name(), idref);
  }

  /**
   * Adds nodes with the specified ID.
   * @param idSet IDs to be found
   * @param left number of IDs that have not been found yet
   * @param results node cache
   * @param node current node
   * @return number of IDs that have not been found yet
   */
  private int add(final TokenSet idSet, final int left, final GNodeBuilder results,
      final GNode node) {
    final boolean idref = idref();
    int l = left;
    for(final GNode attr : node.attributeIter()) {
      if(isId((XNode) attr, idref)) {
        // ID/IDREF found
        boolean found = false;
        for(final byte[] id : distinctTokens(attr.string())) {
          if(idref ? idSet.contains(id) : idSet.remove(id) != 0) {
            if(!idref) l--;
            if(!found) {
              results.add(idref ? attr : node);
              found = true;
            }
          }
        }
      }
    }
    // stop traversal if all IDs have been found
    for(final GNode child : node.childIter()) {
      if(l == 0) break;
      l = add(idSet, l, results, child);
    }
    return l;
  }

  /**
   * Returns IDREF flag.
   * @return result of check
   */
  boolean idref() {
    return false;
  }

  @Override
  public final int contextIndex() {
    return 1;
  }

  @Override
  public final boolean ddo() {
    return true;
  }
}
