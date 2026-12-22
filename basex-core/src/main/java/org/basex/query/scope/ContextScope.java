package org.basex.query.scope;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.value.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;

/**
 * The scope of an XQuery context value.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ContextScope extends MainModule {
  /** Evaluated context value (can be {@code null}). */
  public volatile Value value;

  /**
   * Constructor.
   * @param expr root expression
   * @param declType declared type (can be {@code null})
   * @param vs variable scope
   * @param sc static context
   * @param info input info (can be {@code null})
   * @param doc xqdoc string (can be {@code null})
   */
  public ContextScope(final Expr expr, final SeqType declType, final VarScope vs,
      final StaticContext sc, final InputInfo info, final String doc) {
    super(expr, vs, sc);
    this.declType = declType;
    this.info = info;
    doc(doc);
  }

  @Override
  public ContextScope copy(final CompileContext cc) {
    final ContextScope cs = new ContextScope(null, declType, new VarScope(), sc, info, null);
    copyExpr(cs, cc);
    return cs;
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    if(value == null) value = coerce(super.value(qc), qc, null);
    return value;
  }
}
