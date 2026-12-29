package org.basex.query.func.fn;

import java.util.*;

import org.basex.query.*;
import org.basex.query.iter.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.tree.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FnFoldRight extends FnFoldLeft {
  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Iter input = arg(0).iter(qc);
    final Fold fold = fold(qc);
    long p = input.size();
    if(p != -1) {
      while(--p >= 0 && fold.add(input.get(p), qc));
    } else {
      final Value value = input.value(qc, arg(0));
      p = value.size();
      if(value instanceof final TreeSeq seq) {
        final ListIterator<Item> iter = seq.iterator(p);
        while(iter.hasPrevious() && fold.add(iter.previous(), qc));
      } else {
        while(--p >= 0 && fold.add(value.itemAt(p), qc));
      }
    }
    return fold.result();
  }

  @Override
  protected boolean left() {
    return false;
  }
}
