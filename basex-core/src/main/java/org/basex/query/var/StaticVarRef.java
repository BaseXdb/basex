package org.basex.query.var;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Reference to a static variable.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class StaticVarRef extends ParseExpr {
  /** Variable name. */
  public final QNm name;
  /** Referenced variable (can be {@code null}). */
  private StaticVar var;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param name variable name
   */
  StaticVarRef(final InputInfo info, final QNm name) {
    super(info, Types.ITEM_ZM);
    this.name = name;
  }

  @Override
  public void checkUp() {
  }

  @Override
  public Expr compile(final CompileContext cc) throws QueryException {
    var.compile(cc);
    return optimize(cc);
  }

  @Override
  public Expr optimize(final CompileContext cc) {
    final Value value = var.value;
    // declare variable $x := 1; $x → 1 (skipped in functions passed on to other queries)
    if(value != null && (cc.dynamicContext() || !cc.dynamic)) {
      cc.info(info, QueryText.OPTINLINE_X_X, this, value);
      return value;
    }
    // templates: bound values of external variables may differ from the default type
    exprType.assign(cc.qc.generic && var.external ? var.externalType() : var.seqType());
    return this;
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    return (var.field ? qc.code.fields.compiled(var, qc) : var).value(qc);
  }

  /**
   * Assigns a declared type to the referenced variable.
   * @param st declared type
   */
  public void declType(final SeqType st) {
    var.declType(st);
  }

  /**
   * Indicates if the referenced variable is bound to a value.
   * @param qc query context
   * @return result of check
   */
  public boolean constant(final QueryContext qc) {
    if(var == null) return false;
    final StaticVar field = qc.code.fields.find(var);
    return (field != null ? field : var).expr instanceof Value;
  }

  @Override
  public boolean has(final Flag... flags) {
    // the variable is evaluated only once: references never construct new nodes
    final Flag[] flgs = Flag.remove(flags, Flag.CNS);
    return flgs.length != 0 && var != null && var.has(flgs);
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    return visitor.staticVar(var);
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    final StaticVarRef ref = new StaticVarRef(info, name);
    ref.var = cc.decl(var);
    return copyType(ref);
  }

  @Override
  public int exprSize() {
    // should always be inlined
    return 0;
  }

  @Override
  public boolean inlineable(final InlineContext v) {
    return true;
  }

  @Override
  public VarUsage count(final Var v) {
    return VarUsage.NEVER;
  }

  @Override
  public Expr inline(final InlineContext ic) {
    return null;
  }

  /**
   * Initializes this reference with the given variable.
   * @param vr variable
   */
  void init(final StaticVar vr) {
    var = vr;
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final StaticVarRef svr && name.eq(svr.name) &&
        var == svr.var;
  }

  @Override
  public void toXml(final QueryPlan plan) {
    // initializing expressions of record fields are inlined
    if(var != null && var.field) var.expr.toXml(plan);
    else plan.add(plan.create(this, QueryText.NAME, name.varString()));
  }

  @Override
  public void toString(final QueryString qs) {
    // initializing expressions of record fields are inlined
    if(var != null && var.field) qs.token(var.expr);
    else qs.token(name.varString());
  }
}
