package org.basex.query.expr;

import static org.basex.query.func.Function.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.func.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * If expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class If extends Arr {
  /** Visitor that rejects references to global variables and functions. */
  private static final ASTVisitor LOCAL = new ASTVisitor() {
    @Override
    public boolean staticVar(final StaticVar var) {
      return false;
    }

    @Override
    public boolean staticFunc(final StaticFunc func) {
      return false;
    }
  };

  /** Condition. */
  public Expr cond;

  /**
   * Constructor with empty 'else' branch.
   * @param info input info (can be {@code null})
   * @param cond condition
   * @param branch1 'then' branch
   */
  public If(final InputInfo info, final Expr cond, final Expr branch1) {
    this(info, cond, branch1, Empty.VALUE);
  }

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param cond condition
   * @param branch1 'then' branch
   * @param branch2 'else' branch
   */
  public If(final InputInfo info, final Expr cond, final Expr branch1, final Expr branch2) {
    super(info, Types.ITEM_ZM, branch1, branch2);
    this.cond = cond;
  }

  @Override
  protected Expr mapResults(final QueryFunction<Expr, Expr> func, final boolean positional,
      final CompileContext cc) throws QueryException {
    // (if(C) then A else ()) ! F → if(C) then A ! F else ()
    // branches without items (empty sequence, error) are kept
    final boolean none1 = exprs[0].seqType().itemless(), none2 = exprs[1].seqType().itemless();
    if(none1 == none2) return null;
    final Expr branch1 = none1 ? exprs[0] : func.apply(exprs[0]);
    final Expr branch2 = none1 ? func.apply(exprs[1]) : exprs[1];
    return new If(info, cond, branch1, branch2).optimize(cc);
  }

  @Override
  public Expr mapBranches(final QueryFunction<Expr, Expr> func, final CompileContext cc)
      throws QueryException {
    // F(if(C) then A else B) → if(C) then F(A) else F(B)
    return new If(info, cond, func.apply(exprs[0]), func.apply(exprs[1])).optimize(cc);
  }

  @Override
  public Expr[] conditions() {
    return new Expr[] { cond };
  }

  @Override
  public boolean navigational() {
    // an empty branch is equivalent to an omitted 'else' branch
    return Checks.all(exprs, expr -> expr == Empty.VALUE || expr.navigational());
  }

  @Override
  public void checkUp() throws QueryException {
    checkNoUp(cond);
    checkAllUp(exprs);
  }

  @Override
  public Expr compile(final CompileContext cc) throws QueryException {
    // literals, global variables and function calls may have been used on purpose,
    // and a different context value may be bound the next time
    final InputInfo ii = cond.info(info);
    final String string = !cc.dynamic && cond.exprSize() > 1 && !cond.has(Flag.CTX) &&
      cond.accept(LOCAL) ? cond.toString() : null;
    cond = cond.compile(cc);
    // paths without results have already been reported
    if(string != null && cond instanceof Value && cond != Empty.VALUE) {
      cc.remark(ii, QueryText.OPTCOND_X_X, cond.ebv(cc.qc, info), string);
    }

    final int el = exprs.length;
    for(int e = 0; e < el; e++) {
      exprs[e] = cc.compileOrError(exprs[e], false);
    }
    return optimize(cc);
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    if(EMPTY.is(cond)) {
      // if(empty(A)) then B else C → if(exists(A)) then C else B
      cond = cc.function(EXISTS, cond.info(info), cond.arg(0));
      swap();
      cc.info(QueryText.OPTSWAP_X, this);
    } else if(NOT.is(cond)) {
      // if(not(A)) then B else C → if(A) then C else B
      cond = cond.arg(0);
      swap();
      cc.info(QueryText.OPTSWAP_X, this);
    }
    // if(exists($nodes)) → if($nodes)
    cond = cond.simplifyFor(Simplify.EBV, cc);

    return cc.replaceWith(this, opt(cc));
  }

  /**
   * Optimizes the expression.
   * @param cc compilation context
   * @return optimized or original expression
   * @throws QueryException query exception
   */
  private Expr opt(final CompileContext cc) throws QueryException {
    // if(true()) then A else B → A
    if(cond instanceof Value) return expr(cc.qc);

    // if(...empty sequence...) then A else B → B
    final SeqType ct = cond.seqType();
    final boolean ndt = cond.has(Flag.NDT);
    if(ct.zero() && !ndt) return exprs[1];

    // if(A) then B else B → void(A), B (before narrowing, which can make branches different)
    if(exprs[0].equals(exprs[1])) return cc.voidAndReturn(cond, exprs[0], info);

    // narrow operand types: if($x instance of xs:integer) then $x + 0 else B → ... then $x ...
    for(int e = 0; e < 2 && cc.narrowed() == -1; e++) {
      exprs[e] = new Narrowing(cond, e == 0).apply(exprs[e], info, cc);
    }
    // rewrite to otherwise:
    //   if(exists(VALUE)) then VALUE else DEFAULT → VALUE otherwise DEFAULT
    //   if(NODES) then NODES else DEFAULT → NODES otherwise DEFAULT
    final Expr br1 = exprs[0], br2 = exprs[1];
    final Expr cmp = EXISTS.is(cond) ? cond.arg(0) : ct.type instanceof NodeType ? cond : null;
    if(!ndt && cmp != null && cmp.equals(br1)) return new Otherwise(info, br1, br2).optimize(cc);

    // if(A) then B else B → void(A), B
    if(br1.equals(br2)) return cc.voidAndReturn(cond, br1, info);

    // determine type
    final SeqType st1 = br1.seqType(), st2 = br2.seqType();
    exprType.assign(st1.union(st2)).data(exprs);

    // logical rewritings
    if(st1.eq(Types.BOOLEAN_O) && st2.eq(Types.BOOLEAN_O)) {
      if(br1 == Bln.TRUE) return br2 == Bln.FALSE ?
        // if(A) then true() else false() → boolean(A)
        cc.function(BOOLEAN, info, cond) :
        // if(A) then true() else C → A or C
        new Or(info, cond, br2).optimize(cc);
      if(br2 == Bln.TRUE) return br1 == Bln.FALSE ?
        // if(A) then false() else true() → not(A)
        cc.function(NOT, info, cond) :
        // if(A) then B else true() → not(A) or B
        new Or(info, cc.function(NOT, info, cond), br1).optimize(cc);
      // if(A) then false() else C → not(A) and C
      if(br1 == Bln.FALSE) return
        new And(info, cc.function(NOT, info, cond), br2).optimize(cc);
      // if(A) then B else false() → A and B
      if(br2 == Bln.FALSE) return
        new And(info, cond, br1).optimize(cc);

      // if(A) then B else not(B) → boolean(A) = B, if(A) then not(C) else C → boolean(A) != C
      if(contradict(br1, br2, false)) return new CmpG(
          info, cc.function(BOOLEAN, info, cond), br1, CmpOp.EQ).optimize(cc);
      if(contradict(br2, br1, false)) return new CmpG(
          info, cc.function(BOOLEAN, info, cond), br2, CmpOp.NE).optimize(cc);
    }
    return this;
  }

  /**
   * Swaps the arguments.
   */
  public void swap() {
    final Expr tmp = exprs[0];
    exprs[0] = exprs[1];
    exprs[1] = tmp;
  }

  @Override
  public Iter iter(final QueryContext qc) throws QueryException {
    return expr(qc).iter(qc);
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    return expr(qc).value(qc);
  }

  @Override
  protected boolean ebv(final QueryContext qc) throws QueryException {
    return expr(qc).ebv(qc, info);
  }

  @Override
  public boolean eager() {
    return exprs[0].eager() && exprs[1].eager();
  }

  /**
   * Tests the condition and returns the expression to evaluate.
   * @param qc query context
   * @return branch
   * @throws QueryException query exception
   */
  private Expr expr(final QueryContext qc) throws QueryException {
    return exprs[cond.ebv(qc, info) ? 0 : 1];
  }

  @Override
  public boolean has(final Flag... flags) {
    return cond.has(flags) || super.has(flags);
  }

  @Override
  public boolean inlineable(final InlineContext ic) {
    return cond.inlineable(ic) && super.inlineable(ic);
  }

  @Override
  public VarUsage count(final Var var) {
    return cond.count(var).plus(VarUsage.maximum(var, exprs));
  }

  @Override
  public Expr inline(final InlineContext ic) throws QueryException {
    boolean changed = ic.inline(exprs, true);
    final Expr inlined = cond.inline(ic);
    if(inlined != null) {
      changed = true;
      cond = inlined;
    }
    return changed ? optimize(ic.cc) : null;
  }

  @Override
  public If copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new If(info, cond.copy(cc, vm), exprs[0].copy(cc, vm), exprs[1].copy(cc, vm)));
  }

  @Override
  public boolean vacuous() {
    return exprs[0].vacuous() && exprs[1].vacuous();
  }

  @Override
  public boolean ddo() {
    return exprs[0].ddo() && exprs[1].ddo();
  }

  @Override
  public void markTailCalls(final CompileContext cc) {
    for(final Expr expr : exprs) expr.markTailCalls(cc);
  }

  @Override
  public Expr unfold(final Unfolding uf, final CompileContext cc) throws QueryException {
    for(int e = 0; e < 2; e++) exprs[e] = exprs[e].unfold(uf, cc);
    return optimize(cc);
  }

  @Override
  public void skipCopy() {
    for(final Expr expr : exprs) expr.skipCopy();
  }

  @Override
  public Expr simplifyFor(final Simplify mode, final CompileContext cc) throws QueryException {
    final Expr[] ex = simplifyAll(mode, cc);
    return ex != exprs ? new If(info, cond, ex[0], ex[1]).optimize(cc) :
      super.simplifyFor(mode, cc);
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    return cond.accept(visitor) && super.accept(visitor);
  }

  @Override
  public int exprSize() {
    return super.exprSize() + cond.exprSize();
  }

  @Override
  public Expr inlineTypeCheck(final TypeCheck tc, final CompileContext cc) throws QueryException {
    // (if(C) then A else B) coerce as T → if(C) then (A coerce as T) else (B coerce as T)
    boolean changed = false;
    final int el = exprs.length;
    for(int e = 0; e < el; e++) {
      final Expr expr = tc.check(exprs[e], cc);
      if(expr != null) {
        changed = true;
        exprs[e] = expr;
      }
    }
    return changed ? optimize(cc) : this;
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final If iff && cond.equals(iff.cond) && super.equals(obj);
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this), cond, exprs);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.open().token(QueryText.IF).paren(cond).brace(exprs[0]);
    if(exprs[1] != Empty.VALUE) qs.token(QueryText.ELSE).brace(exprs[1]);
    qs.close();
  }
}
