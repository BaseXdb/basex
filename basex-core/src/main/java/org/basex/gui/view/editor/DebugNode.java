package org.basex.gui.view.editor;

import static org.basex.util.Token.*;

import java.util.*;
import java.util.function.*;

import javax.swing.tree.*;

import org.basex.core.*;
import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Tree node for the value of a variable. The children are created when they are requested.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class DebugNode extends DefaultMutableTreeNode {
  /** Maximum number of children; larger values are grouped. */
  private static final int MAX_CHILDREN = 100;
  /** Maximum length of a value string. */
  private static final int MAX_LENGTH = 200;

  /** Name of a variable, an entry or a group. */
  final String name;
  /** Value ({@code null} for groups, errors and copies). */
  final Value value;
  /** Expression that returns the value (can be {@code null}). */
  final String path;
  /** Chopped string representation of the value, or error message (empty for groups). */
  final String string;
  /** Type and size of the value, or size of a group (can be empty). */
  final String type;
  /** Indicates if the value is new or has changed. */
  boolean changed;

  /** Code for creating the children ({@code null} if they have been created or do not exist). */
  private Runnable loader;

  /**
   * Constructor.
   * @param name name of a variable or an entry
   * @param value value
   * @param path expression that returns the value (can be {@code null})
   */
  DebugNode(final String name, final Value value, final String path) {
    this.name = name;
    this.value = value;
    this.path = path;
    final long size = value.size();
    string = string(chop(normalize(token(value.toErrorString())), MAX_LENGTH));
    type = value.seqType() + (size > 1 ? " (" + size + ')' : "");

    if(size > 1) {
      loader = () -> add(0, size, i -> {
        final String step = "[" + (i + 1) + ']';
        return new DebugNode(step, value.itemAt(i), path(step));
      });
    } else if(value instanceof final XQStruct struct) {
      final long entries = struct.structSize();
      if(entries > 0) loader = () -> add(0, entries, i -> {
        final Item key = struct.keyAt(i);
        return new DebugNode(key.toString(), struct.valueAt(i), path('?' + specifier(key)));
      });
    } else if(value instanceof final XNode node && (node.hasAttributes() || node.hasChildren())) {
      loader = () -> children(node);
    }
  }

  /**
   * Constructor for a group or an error.
   * @param name name of the group, or expression that has raised an error
   * @param error error message (empty for groups)
   */
  DebugNode(final String name, final String error) {
    this.name = name;
    value = null;
    path = null;
    string = error;
    type = "";
  }

  /**
   * Constructor for a group whose size is displayed.
   * @param name name of the group
   * @param size number of entries
   * @param entry function for creating the node of an entry
   */
  DebugNode(final String name, final long size, final LongFunction<DebugNode> entry) {
    this.name = name;
    value = null;
    path = null;
    string = "";
    type = "(" + size + ')';
    loader = () -> add(0, size, entry);
  }

  /**
   * Constructor for a copy without value and children.
   * @param node node to be copied
   */
  DebugNode(final DebugNode node) {
    name = node.name;
    value = null;
    path = node.path;
    string = node.string;
    type = node.type;
  }

  /**
   * Returns the lookup specifier for a key of a map or an array.
   * @param key key
   * @return specifier
   */
  private static String specifier(final Item key) {
    if(key instanceof final Str str) {
      final byte[] token = str.string();
      return string(XMLToken.isNCName(token) ? token : QueryString.toLiteral(token, false));
    }
    // negative integers are already enclosed by parentheses
    return key instanceof Itr ? key.toString() : "(" + key + ')';
  }

  /**
   * Returns the expression for a child.
   * @param step last step
   * @return expression (can be {@code null})
   */
  private String path(final String step) {
    return path != null ? path + step : null;
  }

  /**
   * Adds the attributes and children of a node.
   * @param node node
   */
  private void children(final XNode node) {
    // children of database nodes are cached as PRE values
    final Data data = node.data();
    final ItemList items = new ItemList();
    final IntList pres = new IntList();
    final Consumer<GNode> cache = nd -> {
      if(data != null) pres.add(((DBNode) nd).pre());
      else items.add(nd);
    };
    for(final GNode attribute : node.attributeIter()) cache.accept(attribute);
    final int attributes = items.size() + pres.size();
    for(final GNode child : node.childIter()) cache.accept(child);
    final Value nodes = data != null ? DBNodeSeq.get(pres, data, false, false) : items.value();
    // positions of children with the same name or kind, computed on demand
    final IntList positions = new IntList();
    final HashMap<String, Integer> counts = new HashMap<>();
    add(0, nodes.size(), i -> {
      for(int c = attributes + positions.size(); c <= i; c++) {
        positions.add(counts.merge(name((XNode) nodes.itemAt(c), true), 1, Integer::sum));
      }
      final XNode nd = (XNode) nodes.itemAt(i);
      final String test = name(nd, true);
      return new DebugNode(name(nd, false), nd, path(i < attributes ? "/@" + test :
        "/" + test + '[' + positions.get((int) i - attributes) + ']'));
    });
  }

  /**
   * Returns the name or kind of a node.
   * @param node node
   * @param unique return unique name with namespace URI
   * @return name or kind test
   */
  private static String name(final XNode node, final boolean unique) {
    final Kind kind = node.kind();
    if(!kind.oneOf(Kind.ELEMENT, Kind.ATTRIBUTE)) return kind.toString();
    // default element namespaces do not apply to attributes
    return string(!unique ? node.name() : kind == Kind.ELEMENT ? node.qname().eqName() :
      node.qname().unique());
  }

  /**
   * Adds children.
   * @param start offset of the first entry
   * @param size number of entries
   * @param entry function for creating the node of an entry
   */
  private void add(final long start, final long size, final LongFunction<DebugNode> entry) {
    // size of the groups: 1 (single entries), 100, 10000, ...
    long group = 1;
    while(size / group > MAX_CHILDREN) group *= MAX_CHILDREN;
    for(long s = 0; s < size; s += group) {
      if(group == 1) {
        add(entry.apply(start + s));
      } else {
        final long first = start + s, entries = Math.min(group, size - s);
        final DebugNode node = new DebugNode("[" + (first + 1) + " \u2026 " +
            (first + entries) + ']', "");
        node.loader = () -> node.add(first, entries, entry);
        add(node);
      }
    }
  }

  @Override
  public boolean isLeaf() {
    return loader == null && super.getChildCount() == 0;
  }

  @Override
  public int getChildCount() {
    final Runnable code = loader;
    if(code != null) {
      loader = null;
      code.run();
    }
    return super.getChildCount();
  }

  @Override
  public String toString() {
    return name + (string.isEmpty() ? "" : ": " + string) +
      (type.isEmpty() ? "" : Text.MIDDOT + type);
  }
}
