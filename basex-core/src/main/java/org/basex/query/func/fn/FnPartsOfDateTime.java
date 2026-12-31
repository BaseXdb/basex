package org.basex.query.func.fn;

import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.seq.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Gunther Rademacher
 */
public final class FnPartsOfDateTime extends DateTimeFn {
  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final ADate value = toGregorianOrNull(arg(0), qc);
    if(value == null) return Empty.VALUE;

    return XQMap.get(Records.DATETIME.get(),
      value.has(ADate.YEA) ? Itr.get(value.yea())     : Empty.VALUE,
      value.has(ADate.MON) ? Itr.get(value.mon())     : Empty.VALUE,
      value.has(ADate.DAY) ? Itr.get(value.day())     : Empty.VALUE,
      value.has(ADate.HRS) ? Itr.get(value.hour())    : Empty.VALUE,
      value.has(ADate.MIN) ? Itr.get(value.minute())  : Empty.VALUE,
      value.has(ADate.SEC) ? Dec.get(value.seconds()) : Empty.VALUE,
      zon(value)
    );
  }
}
