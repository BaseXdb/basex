package org.basex.query.func.array;

import static org.basex.query.func.Function.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.expr.constr.*;
import org.basex.query.util.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ArraySize extends ArrayFn {
  @Override
  public Itr value(final QueryContext qc) throws QueryException {
    final XQArray array = toArray(arg(0), qc);
    return Itr.get(array.structSize());
  }

  @Override
  protected Expr opt(final CompileContext cc) throws QueryException {
    final Expr array = arg(0);
    if(array.has(Flag.NDT)) return this;

    // array:size(array:reverse(A)) → array:size(A)
    if(_ARRAY_REVERSE.is(array) || _ARRAY_SORT.is(array) || _ARRAY_FOR_EACH.is(array))
      return cc.function(_ARRAY_SIZE, info, array.arg(0));
    // array:size(array { E }) → count(E)
    if(array instanceof final CItemArray ca) return cc.function(COUNT, info, ca.expr);
    if(_ARRAY_BUILD.is(array)) return cc.function(COUNT, info, array.arg(0));

    // array:size($array) → INTEGER  (statically known size)
    final long size = arraySize(array);
    return size == -1 ? this : Itr.get(size);
  }
}
