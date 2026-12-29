package org.basex.query.func.array;

import org.basex.query.*;
import org.basex.query.func.fn.*;
import org.basex.query.value.*;
import org.basex.query.value.array.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class ArrayFoldLeft extends FnFoldLeft {
  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final XQArray array = toArray(arg(0), qc);
    final Fold fold = fold(qc);
    for(final Value value : array.members()) {
      if(!fold.add(value, qc)) break;
    }
    return fold.result();
  }

  @Override
  protected boolean array() {
    return true;
  }
}
