package org.basex.query.expr;

import static org.basex.query.parse.Keyword.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.func.fn.*;
import org.basex.query.util.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * Cast expressions.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
abstract class Convert extends Single {
  /** Target sequence type. */
  final SeqType seqType;

  /**
   * Function constructor.
   * @param info input info (can be {@code null})
   * @param expr expression
   * @param seqType target sequence type
   * @param targetType static type of this expression
   */
  Convert(final InputInfo info, final Expr expr, final SeqType seqType, final SeqType targetType) {
    super(info, expr, targetType);
    this.seqType = seqType;
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    // only atomizing casts benefit from string simplification (not item(), arrays, maps, records)
    final Type dt = seqType.type.deref();
    if(dt != BasicType.ITEM && !(dt instanceof FType)) {
      // xs:string(string($uri)) → xs:string($uri), but xs:int(string($uri)) ≠ xs:int($uri)
      expr = expr.simplifyFor(dt.instanceOf(BasicType.STRING) || dt.isUntyped() ?
        Simplify.STRING : Simplify.DATA, cc);
      // xs:int(string($node)) → xs:int($node)
      final Expr arg = FnNumber.stringInput(expr, cc);
      if(arg != null) expr = arg;
    }
    return this;
  }

  @Override
  public final boolean accept(final ASTVisitor visitor) {
    return super.accept(visitor) && visitor.declared(seqType);
  }

  /**
   * Returns a stricter cast type.
   * @return sequence type
   */
  public final SeqType castType() {
    final SeqType est = expr.seqType();
    Type type = seqType.type;
    Occ occ = seqType.occ;
    if(type instanceof ListType) {
      type = type.atomic();
      occ = Occ.ZERO_OR_MORE;
    } else if(occ == Occ.ZERO_OR_ONE && est.atomOcc().min >= 1) {
      occ = Occ.EXACTLY_ONE;
    }
    return SeqType.get(type, occ);
  }

  /**
   * Checks if the expression can be cast to the specified type.
   * @param castType type to cast to
   * @return result of check or {@code null}
   */
  final Boolean castable(final SeqType castType) {
    final SeqType est = expr.seqType();
    if(est.atomizesToOne()) {
      // the input cardinality is constrained by the target type, also for list types
      final long es = expr.size();
      if(es != -1 && !seqType.occ.check(es)) return false;

      final Type et = est.type, ct = castType.type.deref();
      if(et.instanceOf(ct) && est.occ.instanceOf(castType.occ) &&
          (et.eq(ct) || ct == BasicType.NUMERIC) && ct != BasicType.ERROR) return true;
    }
    return null;
  }

  @Override
  public final void toXml(final QueryPlan plan) {
    plan.add(plan.create(this, AS, seqType), expr);
  }
}
