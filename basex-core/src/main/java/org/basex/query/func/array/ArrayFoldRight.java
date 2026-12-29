package org.basex.query.func.array;

import java.util.*;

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
public final class ArrayFoldRight extends ArrayFoldLeft {
  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final XQArray array = toArray(arg(0), qc);
    final Fold fold = fold(qc);
    final ListIterator<Value> iter = array.iterator(array.structSize());
    while(iter.hasPrevious() && fold.add(iter.previous(), qc));
    return fold.result();
  }

  @Override
  protected boolean left() {
    return false;
  }
}
