package org.basex.query.var;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;
import static org.basex.query.parse.Keyword.*;

import org.basex.query.*;
import org.basex.query.ann.*;
import org.basex.query.expr.*;
import org.basex.query.scope.*;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * Static variable to which an expression can be assigned.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class StaticVar extends StaticDecl {
  /** Indicates if this variable can be bound from outside the query. */
  public final boolean external;
  /** Value assigned at compile time (can be {@code null}). */
  public volatile Value value;
  /** Flag for lazy evaluation. */
  private final boolean lazy;
  /** Indicates if this variable belongs to a record field. */
  public final boolean field;
  /** Global focus of a loaded module (can be {@code null}). */
  public QueryFocus global;

  /**
   * Constructor for a variable declared in a query.
   * @param var variable
   * @param expr expression to be bound
   * @param anns annotations
   * @param external external flag
   * @param vs variable scope
   * @param doc xqdoc string
   * @param field record field flag
   */
  public StaticVar(final Var var, final Expr expr, final AnnList anns, final boolean external,
      final VarScope vs, final String doc, final boolean field) {
    super(var.name, var.declType, anns, vs, var.info, doc);
    this.expr = expr;
    this.external = external;
    this.field = field;
    lazy = anns.contains(Annotation._BASEX_LAZY);
  }

  /**
   * Copy constructor without expression (see {@link #copyExprs}).
   * @param sv static variable
   */
  private StaticVar(final StaticVar sv) {
    super(sv.name, sv.declType, sv.anns, new VarScope(), sv.info, null);
    doc = sv.doc;
    external = sv.external;
    field = sv.field;
    lazy = sv.lazy;
    // the value may have been pre-evaluated in the template
    value = sv.value;
  }

  @Override
  public StaticVar copyDecl(final CompileContext cc) {
    return new StaticVar(this);
  }

  @Override
  public Expr compile(final CompileContext cc) throws QueryException {
    // external variables without value: raise error at evaluation time
    if(expr != null && !compiled && !(external && cc.qc.generic)) {
      compiled = true;

      final QueryFocus focus = cc.qc.focus;
      cc.qc.focus = focus(cc.qc);
      cc.pushScope(vs);
      try {
        expr = expr.compile(cc);
        // debugger: errors of the type check are raised in the variable
        if(declType != null && expr instanceof Checkpoint) {
          expr = TypeCheck.get(info, expr, declType, name, cc);
        }
      } finally {
        cc.removeScope(this);
        cc.qc.focus = focus;
      }

      // dynamic compilation, eager evaluation: pre-evaluate deterministic expressions that do not
      // depend on the dynamic context (record fields: only if used)
      if(!field && (expr instanceof Value || cc.dynamic && !lazy &&
          !expr.has(Flag.NDT, Flag.DYN)) && cc.evaluable(declType)) {
        try {
          if(value == null) value = compute(cc.qc, cc);
          cc.replaceWith(expr, value);
        } catch(final QueryException ex) {
          if(ex.error() != NOCTX_X) throw ex;
        }
      }
    }
    return null;
  }

  /**
   * Assigns a declared type to this variable.
   * @param st declared type
   */
  void declType(final SeqType st) {
    declType = st;
  }

  /**
   * Returns the type of the values that may be bound to this external variable.
   * @return type
   */
  SeqType externalType() {
    return declType != null ? declType : Types.ITEM_ZM;
  }

  /**
   * Returns the value of this variable.
   * @param qc query context
   * @return value
   * @throws QueryException query exception
   */
  public Value value(final QueryContext qc) throws QueryException {
    if(expr == null) throw VAREMPTY_X.get(info, name());

    final Value cached = value;
    return cached != null ? cached : qc.globals.value(this, qc);
  }

  /**
   * Evaluates the expression of this variable.
   * @param qc query context
   * @param cc compilation context ({@code null} during runtime)
   * @return value
   * @throws QueryException query exception
   */
  Value compute(final QueryContext qc, final CompileContext cc) throws QueryException {
    final QueryFocus focus = qc.focus;
    qc.focus = focus(qc);
    final int fp = vs.enter(qc);
    try {
      return coerce(expr.value(qc), qc, cc);
    } catch(final QueryException ex) {
      // errors of lazy variables can surface anywhere: make them non-catchable
      throw lazy ? ex.notCatchable() : ex;
    } finally {
      vs.exit(fp, qc);
      qc.focus = focus;
    }
  }

  /**
   * Returns the focus for evaluating the expression (record fields have no focus).
   * @param qc query context
   * @return focus
   */
  private QueryFocus focus(final QueryContext qc) {
    return field ? new QueryFocus() : qc.globalFocus(global);
  }

  /**
   * Ensures that the variable expression is not updating.
   * @throws QueryException query exception
   */
  void checkUp() throws QueryException {
    if(expr != null && expr.has(Flag.UPD)) throw UPNOT_X.get(info, description());
  }

  /**
   * Binds an external value and coerces or casts it to the declared type (if specified).
   * @param val value to bind
   * @param qc query context
   * @param cast cast flag, value is coerced if false
   * @throws QueryException query exception
   */
  void bind(final Value val, final QueryContext qc, final boolean cast) throws QueryException {
    if(external && !compiled) {
      if(declType == null || declType.instance(val)) {
        value = val;
      } else {
        try {
          value = declType.coerce(val, qc, info, name, null);
        } catch(final QueryException ex) {
          // values that cannot be coerced (e.g. strings from the command line) are cast
          if(!cast || ex.isInitializer()) throw ex;
          Util.debug(ex);
          value = declType.cast(val, true, qc, info);
        }
      }
      expr = value;
    }
  }

  @Override
  public boolean visit(final ASTVisitor visitor) {
    return visitor.declared(declType) && (expr == null || expr.accept(visitor));
  }

  /**
   * Returns the name of the variable.
   * @return name
   */
  public String name() {
    return Strings.concat(Token.cpToken('$'), name.string());
  }

  @Override
  public String description() {
    return "variable declaration";
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this, NAME, name.string()), expr);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.token(DECLARE).token(anns).token(VARIABLE).token(name());
    if(declType != null) qs.token(AS).token(declType);
    if(external) qs.token(EXTERNAL);
    if(expr != null) qs.token(":=").single(expr);
    qs.token(';');
  }
}
