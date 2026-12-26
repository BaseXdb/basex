package org.basex.query.expr;

import org.basex.query.*;
import org.basex.query.debug.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Expression at which a query can be stopped by the debugger. Only created in debug runs.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Checkpoint extends Single {
  /** Kinds of checkpoints. */
  public enum Kind {
    /** Operand of a clause, condition or branch. */
    EXPR,
    /** Main module. */
    MAIN,
    /** Body of a function. */
    FUNCTION,
    /** Value of a global variable. */
    VARIABLE,
    /** Body of a try clause. */
    TRY
  }

  /** Kind. */
  public final Kind kind;
  /** Function or variable (can be empty). */
  public final String label;
  /** Position in the source code. */
  public final DebugPosition position;
  /** Visible variables. */
  public final Var[] vars;
  /** References to the visible variables, which may have been replaced by other expressions. */
  public final Expr[] refs;
  /** Indicates if a context value is available. */
  public boolean focus;
  /** Catch clauses of a try clause (can be {@code null}). */
  public Catch[] catches;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param expr expression
   * @param kind kind
   * @param label function or variable (can be empty)
   * @param position position in the source code
   * @param vars visible variables
   * @param refs references to the visible variables
   */
  public Checkpoint(final InputInfo info, final Expr expr, final Kind kind, final String label,
      final DebugPosition position, final Var[] vars, final Expr[] refs) {
    super(info, expr, Types.ITEM_ZM);
    this.kind = kind;
    this.label = label;
    this.position = position;
    this.vars = vars;
    this.refs = refs;
  }

  /**
   * Indicates if this checkpoint represents a call.
   * @return result of check
   */
  public boolean call() {
    return kind != Kind.EXPR && kind != Kind.TRY;
  }

  /**
   * Indicates if an error will be caught by this try clause.
   * @param ex error
   * @return result of check
   */
  public boolean catches(final QueryException ex) {
    return ex.isCatchable() && Checks.any(catches, ctch -> ctch.matches(ex));
  }

  @Override
  public void checkUp() throws QueryException {
    expr.checkUp();
  }

  @Override
  public Expr compile(final CompileContext cc) throws QueryException {
    if(cc.qc.focus.value != null) focus = true;
    // errors are raised when the checkpoint has been reached
    expr = cc.compileOrError(expr, false);
    final int rl = refs.length;
    for(int r = 0; r < rl; r++) refs[r] = refs[r].compile(cc);
    return optimize(cc);
  }

  @Override
  public Expr optimize(final CompileContext cc) {
    return adoptType(expr);
  }

  @Override
  public Iter iter(final QueryContext qc) throws QueryException {
    final DebugSession debug = debug(qc);
    if(debug == null) return expr.iter(qc);
    // bodies are evaluated completely, as the call must not be finished too early
    if(eager() || kind == Kind.MAIN && qc.parent != null) return value(qc).iter();

    return debug.iterate(this, qc);
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final DebugSession debug = debug(qc);
    return debug != null ? debug.evaluate(this, qc, () -> expr.value(qc)) : expr.value(qc);
  }

  @Override
  protected boolean ebv(final QueryContext qc) throws QueryException {
    final DebugSession debug = debug(qc);
    return debug != null ? debug.evaluate(this, qc, () -> expr.ebv(qc, info)) : expr.ebv(qc, info);
  }

  /**
   * Returns the debug session if the current thread is debugged.
   * @param qc query context
   * @return debug session (can be {@code null})
   */
  private static DebugSession debug(final QueryContext qc) {
    // functions may be passed on to jobs that are not debugged
    final DebugSession debug = qc.jc().debug;
    return debug != null && debug.active() ? debug : null;
  }

  @Override
  public boolean eager() {
    return kind != Kind.EXPR && kind != Kind.MAIN || expr.eager();
  }

  @Override
  public boolean vacuous() {
    return expr.vacuous();
  }

  @Override
  public boolean ddo() {
    return expr.ddo();
  }

  @Override
  public boolean navigational() {
    return expr.navigational();
  }

  @Override
  public boolean has(final Flag... flags) {
    // the evaluation is visible, and the focus is displayed
    return Flag.NDT.oneOf(flags) || focus && Flag.CTX.oneOf(flags) || super.has(flags);
  }

  @Override
  public boolean inlineable(final InlineContext ic) {
    // preserve the focus, do not replace variables by context references
    return (ic.var == null ? ic.expr instanceof ContextValue : !ic.expr.has(Flag.CTX)) &&
        super.inlineable(ic);
  }

  @Override
  public VarUsage count(final Var var) {
    if(var == null && focus) return VarUsage.MORE_THAN_ONCE;
    // expressions must not be moved to a reference
    return VarUsage.sum(var, refs) != VarUsage.NEVER ? VarUsage.MORE_THAN_ONCE : super.count(var);
  }

  @Override
  public Expr inline(final InlineContext ic) throws QueryException {
    final boolean changed = ic.inline(refs);
    final Expr inlined = expr.inline(ic);
    if(inlined != null) expr = inlined;
    return changed || inlined != null ? optimize(ic.cc) : null;
  }

  @Override
  public Expr inlineTypeCheck(final TypeCheck tc, final CompileContext cc) {
    final Expr checked = tc.check(expr, cc);
    if(checked != null) expr = checked;
    return optimize(cc);
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    return super.accept(visitor) && visitAll(visitor, refs);
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    final Checkpoint copy = new Checkpoint(info, expr.copy(cc, vm), kind, label, position, vars,
        Arr.copyAll(cc, vm, refs));
    copy.focus = focus;
    copy.catches = catches;
    return copyType(copy);
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final Checkpoint cp && position == cp.position &&
        super.equals(obj);
  }

  @Override
  public String description() {
    return expr.description();
  }

  @Override
  public void toString(final QueryString qs) {
    qs.token(expr);
  }
}
