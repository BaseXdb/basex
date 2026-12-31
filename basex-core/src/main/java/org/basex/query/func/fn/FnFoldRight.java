package org.basex.query.func.fn;

import org.basex.query.*;
import org.basex.query.iter.*;
import org.basex.query.value.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FnFoldRight extends FnFoldLeft {
  @Override
  public Value value(final QueryContext qc) throws QueryException {
    Iter input = arg(0).iter(qc);
    final Fold fold = fold(qc);
    if(input.size() == -1) input = input.value(qc, arg(0)).iter();
    long p = input.size();
    while(--p >= 0 && fold.add(input.get(p), qc));
    return fold.result();
  }

  @Override
  protected boolean left() {
    return false;
  }
}
