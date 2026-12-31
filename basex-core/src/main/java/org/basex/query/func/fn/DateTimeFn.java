package org.basex.query.func.fn;

import static org.basex.query.value.type.BasicType.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;

/**
 * Date/time functions.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
abstract class DateTimeFn extends StandardFunc {
  /**
   * Returns the timezone.
   * @param it input item
   * @return timezone or {@link Empty#VALUE}
   */
  protected static Item zon(final ADate it) {
    return it.has(ADate.ZON) ? new DTDur(0, it.tz()) : Empty.VALUE;
  }

  /**
   * Adjusts a date/time item to the specified time zone.
   * @param type target type
   * @param qc query context
   * @return adjusted item
   * @throws QueryException query exception
   */
  final Item adjust(final BasicType type, final QueryContext qc) throws QueryException {
    final Expr value = arg(0);
    final Item item = atomItem(value, qc);
    final Item zone = atomItem(arg(1), qc);
    if(item == Empty.VALUE) return Empty.VALUE;

    final ADate date = (ADate) coerce(item, type, value, qc);
    final boolean empty = zone.isEmpty(), undefined = defined(1) && empty;
    // without a zone argument, the implicit timezone of the query is assigned
    final DTDur dur = !empty ? (DTDur) coerce(zone, DAY_TIME_DURATION, arg(1), qc) :
      undefined ? null : new DTDur(0, qc.dateTime().zone);
    return date.timeZone(dur, undefined, info);
  }

  @Override
  protected Expr opt(final CompileContext cc) {
    return optFirst(!mayBeEmpty(), true, null);
  }

  /**
   * Indicates if an empty sequence can be returned for a non-empty argument.
   * @return result of check
   */
  protected boolean mayBeEmpty() {
    return false;
  }

  /**
   * Checks if the static type of the first argument is an instance of one of the specified types.
   * @param types types
   * @return result of check
   */
  protected final boolean argType(final Type... types) {
    final Type type = arg(0).seqType().type;
    for(final Type tp : types) {
      if(type.instanceOf(tp)) return true;
    }
    return false;
  }
}
