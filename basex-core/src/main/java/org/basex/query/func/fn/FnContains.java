package org.basex.query.func.fn;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.util.*;
import org.basex.query.util.collation.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.util.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class FnContains extends StandardFunc {
  @Override
  public final Bln value(final QueryContext qc) throws QueryException {
    return Bln.get(ebv(qc));
  }

  @Override
  protected final boolean ebv(final QueryContext qc) throws QueryException {
    final byte[] value = toZeroToken(arg(0), qc);
    final byte[] substring = toZeroToken(arg(1), qc);
    final Collation collation = toCollation(arg(2), qc);
    return match(value, substring, collation);
  }

  /**
   * Checks if the value matches the substring.
   * @param value value
   * @param substring substring
   * @param collation collation (can be {@code null})
   * @return result of check
   * @throws QueryException query exception
   */
  boolean match(final byte[] value, final byte[] substring, final Collation collation)
      throws QueryException {
    return collation == null ? Token.contains(value, substring) :
      collation.contains(value, substring, info);
  }

  @Override
  protected final Expr opt(final CompileContext cc) throws QueryException {
    final Expr value = arg(0), substring = arg(1);
    // f($a, '') → true(), f($a, $a) → true() (matches under any valid collation)
    if(value.seqType().stringOrEmpty() && !value.has(Flag.NDT) &&
        (substring == Empty.VALUE || substring == Str.EMPTY || value.equals(substring)) &&
        validCollation(2, cc)) {
      return Bln.TRUE;
    }
    return this;
  }
}
