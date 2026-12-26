package org.basex.query.func.inspect;

import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.value.node.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class InspectCode extends StandardFunc {
  @Override
  public FNode value(final QueryContext qc) throws QueryException {
    return new CodeDoc(qc, info).parse(toContent(toString(arg(0), qc), qc));
  }
}
