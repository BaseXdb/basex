package org.basex.query.ann;

import static org.basex.query.QueryText.*;

import java.util.*;

import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * Annotation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Ann {
  /** Input info (can be {@code null}). */
  public final InputInfo info;
  /** Annotation definition ({@code null} if {@link #name} is assigned). */
  public final Annotation definition;
  /** Non-standard annotation ({@code null} if {@link #definition} is assigned). */
  private final QNm name;
  /** Value. */
  private final Value value;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param definition definition
   * @param value value
   */
  public Ann(final InputInfo info, final Annotation definition, final Value value) {
    this.info = info;
    this.value = value;
    this.definition = definition;
    name = null;
  }

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param name name
   * @param value value
   */
  public Ann(final InputInfo info, final QNm name, final Value value) {
    this.info = info;
    this.value = value;
    this.name = name;
    definition = null;
  }

  /**
   * Returns the name of the annotation.
   * @return name
   */
  public QNm name() {
    return definition != null ? definition.name : name;
  }

  /**
   * Returns the value of the annotation.
   * @return value
   */
  public Value value() {
    return value;
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final Ann ann && (name != null ? ann.name != null &&
        name.eq(ann.name) : definition == ann.definition) && value.equals(ann.value);
  }

  /**
   * Adds the annotation to a query string.
   * @param qs query string builder
   */
  public void toString(final QueryString qs) {
    qs.concat("%", name().prefixId(XQ_URI));
    if(value.isEmpty()) return;
    // strings are not chopped: annotations are declarations (e.g. in xqdoc signatures)
    final ArrayList<Object> args = new ArrayList<>();
    for(final Item item : value) {
      args.add(item instanceof final Str str ? QueryString.toLiteral(str.string(), !qs.error()) :
        item);
    }
    qs.params(args.toArray());
  }

  @Override
  public String toString() {
    final QueryString qs = new QueryString();
    toString(qs);
    return qs.toString();
  }
}
