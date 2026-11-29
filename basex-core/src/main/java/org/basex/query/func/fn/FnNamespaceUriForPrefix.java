package org.basex.query.func.fn;

import static org.basex.util.Token.*;

import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FnNamespaceUriForPrefix extends StandardFunc {
  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Value prefix = coerce(arg(0), definition.types[0], qc);
    final byte[] value = prefix.isEmpty() ? EMPTY : ((Item) prefix).string(info);
    final XNode element = toElem(arg(1), qc);

    final byte[] uri = element.nsScopeXML().value(value);
    return uri == null ? Empty.VALUE : Uri.get(uri, false);
  }
}
