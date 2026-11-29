package org.basex.query.func.fn;

import static org.basex.query.value.type.BasicType.*;

import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.node.*;
import org.basex.query.value.type.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Gunther Rademacher
 */
public final class FnNodeTypeAnnotation extends FnSchemaType {
  /** The function's argument type. */
  private static final SeqType ARG_TYPE = Types.ELEMENT_OR_ATTRIBUTE_O;

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final XNode node = (XNode) coerce(toNode(arg(0), qc), ARG_TYPE, arg(0), qc);
    return annotate(qc, info, node.kind() == Kind.ATTRIBUTE ? UNTYPED_ATOMIC : UNTYPED);
  }
}
