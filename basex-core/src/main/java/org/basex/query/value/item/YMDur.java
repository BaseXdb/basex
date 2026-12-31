package org.basex.query.value.item;

import static org.basex.query.QueryError.*;

import java.math.*;

import org.basex.query.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * YearMonth duration ({@code xs:yearMonthDuration}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class YMDur extends Dur {
  /**
   * Constructor.
   * @param value duration item
   */
  public YMDur(final Dur value) {
    super(BasicType.YEAR_MONTH_DURATION);
    months = value.months;
    seconds = BigDecimal.ZERO;
  }

  /**
   * Constructor.
   * @param value duration item
   * @param dur duration to be added/subtracted
   * @param plus plus/minus flag
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  public YMDur(final YMDur value, final YMDur dur, final boolean plus, final InputInfo info)
      throws QueryException {

    this(value);
    final long add = plus ? dur.months : -dur.months, m = Util.add(months, add);
    // overflow, or minimum value (cannot be negated)
    if(m == Long.MIN_VALUE) throw MONTHRANGE_X.get(info, (double) months + add);
    months = m;
  }

  /**
   * Constructor.
   * @param value duration item
   * @param factor factor
   * @param mult multiplication/division flag
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  public YMDur(final Dur value, final double factor, final boolean mult, final InputInfo info)
      throws QueryException {
    this(value);
    checkFactor(factor, mult, type, info);
    months = scaleMonths(months, factor, mult, info);
  }

  /**
   * Constructor.
   * @param value value
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  public YMDur(final byte[] value, final InputInfo info) throws QueryException {
    super(BasicType.YEAR_MONTH_DURATION);
    final DateScanner ds = new DateScanner(value);
    if(!ds.duration(0, 2, false)) throw dateError(value, "P2000Y12M", info);
    yearMonth(value, ds, info);
    seconds = BigDecimal.ZERO;
  }

  /**
   * Returns the duration in months.
   * @return months
   */
  public long ymd() {
    return months;
  }
}
