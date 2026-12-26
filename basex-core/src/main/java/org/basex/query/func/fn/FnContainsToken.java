package org.basex.query.func.fn;

import static org.basex.util.Token.*;

import org.basex.index.*;
import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.iter.*;
import org.basex.query.util.collation.*;
import org.basex.query.util.index.*;
import org.basex.query.value.item.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FnContainsToken extends StandardFunc {
  @Override
  public Bln value(final QueryContext qc) throws QueryException {
    return Bln.get(ebv(qc));
  }

  @Override
  protected boolean ebv(final QueryContext qc) throws QueryException {
    final byte[] token = trim(toToken(arg(1), qc));
    final Collation collation = toCollation(arg(2), qc);
    if(token.length != 0) {
      final Expr value = arg(0);
      final Iter iter = value.atomIter(qc, info);
      for(Item item; (item = qc.next(iter)) != null;) {
        for(final byte[] tok : split(normalize(toToken(item, value)), ' ')) {
          if(Collation.compare(token, tok, collation) == 0) return true;
        }
      }
    }
    return false;
  }

  @Override
  protected Expr opt(final CompileContext cc) throws QueryException {
    // both rewrites require that a static collation is valid
    if(validCollation(2, cc)) {
      final Expr input = arg(0), token = arg(1);
      // contains-token((), $token) → false()
      if(input.seqType().zero()) {
        return cc.voidAndReturn(List.get(cc, info, input, token), Bln.FALSE, info);
      }
      // contains-token($input, '') → false() (input is not evaluated at runtime either)
      if(token instanceof final Str str && trim(str.string()).length == 0) return Bln.FALSE;
    }
    return this;
  }

  @Override
  protected void simplifyArgs(final CompileContext cc) throws QueryException {
    super.simplifyArgs(cc);
    // contains-token(replicate($x, 2), $t) → contains-token($x, $t)
    arg(0, arg -> arg.simplifyFor(Simplify.SET, cc));
  }

  @Override
  public boolean indexAccessible(final IndexInfo ii) throws QueryException {
    final Expr value = arg(0), token = arg(1);
    final IndexType type = ii.type(value, IndexType.TOKEN);
    if(type == null) return false;
    // support limited to codepoint collation
    if(defined(2) || defaultCollation() != null) return ii.reject(QueryText.IDXCOLLATION);
    if(!token.seqType().oneString()) return ii.reject(QueryText.IDXTYPE);
    // the runtime trims the lookup token; the same must happen for index access
    final Expr expr = ii.cc.function(Function.NORMALIZE_SPACE, info, token);
    return ii.create(expr, type, info);
  }
}
