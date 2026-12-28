package org.basex.query.value.node;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;
import static org.basex.query.parse.Keyword.*;
import static org.basex.util.Token.*;

import java.util.function.*;

import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.w3c.dom.*;

/**
 * Processing instruction node fragment.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FPI extends FNode {
  /** Closing characters. */
  public static final byte[] CLOSE = { '?', '>' };

  /** PI name. */
  private final QNm name;
  /** PI value. */
  private final byte[] value;

  /**
   * Constructor for creating a processing instruction.
   * @param name name
   * @param value value
   */
  public FPI(final QNm name, final byte[] value) {
    super(NodeType.PROCESSING_INSTRUCTION);
    this.name = name;
    this.value = value;
  }

  /**
   * Constructor for creating a processing instruction from a DOM node.
   * Originally provided by Erdal Karaca.
   * @param pi DOM node
   */
  public FPI(final ProcessingInstruction pi) {
    this(new QNm(pi.getTarget()), token(pi.getData()));
  }

  @Override
  public QNm qname() {
    return name;
  }

  @Override
  public byte[] name() {
    return name.string();
  }

  @Override
  public byte[] string() {
    return value;
  }

  @Override
  public FPI materialize(final Predicate<Data> test, final boolean funcs, final InputInfo ii,
      final QueryContext qc) {
    return materialized(test, funcs, ii) ? this : new FPI(name, value);
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this, NAME, name.string(), VALUE, value));
  }

  @Override
  public void toString(final QueryString qs) {
    qs.pi(name.string(), value);
  }

  /**
   * Checks the specified token for validity.
   * @param atom token to be checked
   * @param info input info (can be {@code null})
   * @return token
   * @throws QueryException query exception
   */
  public static byte[] parse(final byte[] atom, final InputInfo info) throws QueryException {
    if(!valid(atom)) throw CPICONT_X.get(info, atom);
    return atom;
  }

  /**
   * Checks if the specified token is a valid processing instruction content.
   * @param atom token to be checked
   * @return result of check
   */
  public static boolean valid(final byte[] atom) {
    return !contains(atom, CLOSE);
  }

  /**
   * Returns the content of a constructed processing instruction.
   * @param atom atomized value
   * @param info input info (can be {@code null})
   * @return content without leading whitespace
   * @throws QueryException query exception
   */
  public static byte[] content(final byte[] atom, final InputInfo info) throws QueryException {
    int i = -1;
    final int al = atom.length;
    while(++i < al && ws(atom[i]));
    return parse(substring(atom, i), info);
  }
}
