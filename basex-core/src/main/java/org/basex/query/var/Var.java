package org.basex.query.var;

import static org.basex.query.QueryText.*;
import static org.basex.query.QueryError.*;
import static org.basex.query.parse.Keyword.*;

import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * Variable expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @author Leo Woerteler
 */
public final class Var extends ExprInfo {
  /** Variable name. */
  public final QNm name;
  /** Variable ID. */
  public final int id;
  /** Input info (can be {@code null}). */
  public final InputInfo info;

  /** Declared type ({@code null} if no type or {@code item()*} was specified). */
  public SeqType declType;
  /** Stack slot ({@code -1} if unused). */
  int slot;

  /** Actual type (by type inference). */
  private final ExprType exprType;
  /** Input expression, source of the data reference and DDO flag (can be {@code null}). */
  private Expr ex;

  /**
   * Constructor for a variable with an already known stack slot.
   * @param name variable name
   * @param declType declared type, {@code null} for no check
   * @param qc query context, used for generating a variable ID
   * @param info input info (can be {@code null})
   * @param slot stack slot ({@code -1} if unused)
   * @param exprType expression type (can be {@code null})
   */
  public Var(final QNm name, final SeqType declType, final QueryContext qc, final InputInfo info,
      final int slot, final ExprType exprType) {
    this.name = name;
    this.info = info;
    this.slot = slot;
    this.declType = declType == null || declType.eq(Types.ITEM_ZM) ? null : declType;
    this.exprType = exprType != null ? exprType : new ExprType(Types.ITEM_ZM);
    id = qc.varIDs++;
  }

  /**
   * Constructor.
   * @param name variable name
   * @param declType declared sequence type, {@code null} for no check
   * @param qc query context, used for generating a variable ID
   * @param info input info (can be {@code null})
   */
  public Var(final QNm name, final SeqType declType, final QueryContext qc, final InputInfo info) {
    this(name, declType, qc, info, -1, null);
  }

  /**
   * Copy constructor.
   * @param var variable to copy
   * @param qc query context
   */
  public Var(final Var var, final QueryContext qc) {
    this(var.name, var.declType, qc, var.info, -1, new ExprType(var.exprType));
  }

  /**
   * Checks if two parameter lists have the same types (their names can differ).
   * @param params1 first parameters
   * @param params2 second parameters
   * @return result of check
   */
  public static boolean equalTypes(final Var[] params1, final Var[] params2) {
    final int pl = params1.length;
    if(pl != params2.length) return false;
    for(int p = pl; --p >= 0;) {
      if(!params1[p].seqType().eq(params2[p].seqType())) return false;
    }
    return true;
  }

  /**
   * Checks if the specified argument types narrow at least one parameter type.
   * @param params parameters
   * @param argTypes argument types
   * @return result of check
   */
  public static boolean narrows(final Var[] params, final SeqType[] argTypes) {
    final int pl = params.length;
    if(argTypes.length < pl) return false;
    for(int p = 0; p < pl; p++) {
      final SeqType at = argTypes[p], pt = params[p].seqType();
      if(!at.eq(pt) && at.instanceOf(pt)) return true;
    }
    return false;
  }

  /**
   * Stack slot of this variable.
   * @return stack slot ({@code -1} if unused)
   */
  public int slot() {
    return slot;
  }

  /**
   * Sequence type of values bound to this variable.
   * @return sequence type
   */
  public SeqType seqType() {
    final SeqType st = exprType.seqType(), dt = declType;
    if(dt == null) return st;
    // refine to the bound type only if it is a subtype; else the declared type is authoritative
    return st.instanceOf(dt) ? st : dt;
  }

  /**
   * Attaches an input expression.
   * @param expr input expression
   */
  public void expr(final Expr expr) {
    ex = expr;
  }

  /**
   * Returns the result size.
   * @return result size
   */
  public long size() {
    return exprType.size();
  }

  /**
   * Returns the distinct document order flag. See {@link Expr#ddo} for details.
   * @return result of check
   */
  public boolean ddo() {
    if(ex != null) return ex.ddo();
    final SeqType st = seqType();
    return st.zeroOrOne() && st.type instanceof NodeType;
  }

  /**
   * Returns the data reference bound to this variable. See {@link Expr#data} for details.
   * @return data reference (can be {@code null})
   */
  public Data data() {
    return ex != null ? ex.data() : null;
  }

  /**
   * Declared type of this variable.
   * @return declared type
   */
  public SeqType declaredType() {
    return declType == null ? Types.ITEM_ZM : declType;
  }

  /**
   * Tries to refine the type of this variable through the type of the bound expression.
   * @param st sequence type of the bound expression
   * @param cc compilation context (can be {@code null})
   * @throws QueryException query exception
   */
  public void refineType(final SeqType st, final CompileContext cc) throws QueryException {
    refineType(st, st.zero() ? 0 : st.one() ? 1 : -1, cc);
  }

  /**
   * Tries to refine the type of this variable through the type of the bound expression.
   * @param st sequence type of the bound expression
   * @param size size (can be {@code -1})
   * @param cc compilation context (can be {@code null})
   * @throws QueryException query exception
   */
  public void refineType(final SeqType st, final long size, final CompileContext cc)
      throws QueryException {

    if(declType != null) {
      if(declType.occ.intersect(st.occ) == null) {
        throw typeError(declType, st, null, name, info);
      }
      if(!st.instanceOf(declType)) {
        // coercion may change the items: their number is kept if each item yields one item
        final SeqType dt = exprType.seqType();
        final Occ occ = dt.occ.intersect(st.occ);
        if(occ != null && st.coercedOcc(declType.type) == Occ.EXACTLY_ONE) {
          exprType.assign(dt, occ, occ.check(size) ? size : -1);
        }
        return;
      }
      if(cc != null) cc.info(info, OPTTYPE_X_X, declType, id());
      declType = null;
    }

    final SeqType dt = exprType.seqType();
    if(!dt.instanceOf(st)) {
      // the new type provides new information
      final SeqType it = dt.intersect(st);
      if(it != null) exprType.assign(it, size);
    }
  }

  /**
   * Returns an equivalent to the given expression that checks this variable's type.
   * @param expr expression
   * @param cc compilation context
   * @return checked expression
   * @throws QueryException query exception
   */
  public Expr checked(final Expr expr, final CompileContext cc) throws QueryException {
    return declType != null ? new TypeCheck(info, expr, declType, name).optimize(cc) : expr;
  }

  /**
   * Checks the type of this value and casts/promotes it when necessary.
   * @param value value to be checked
   * @param qc query context
   * @param cc compilation context (can be {@code null})
   * @return checked and possibly cast value
   * @throws QueryException query exception
   */
  public Value checkType(final Value value, final QueryContext qc, final CompileContext cc)
      throws QueryException {
    return declType != null ? declType.coerce(value, qc, info, name, cc) : value;
  }

  /**
   * Tries to adopt the given type check.
   * @param st type to check
   * @return {@code true} if the check could be adopted, {@code false} otherwise
   */
  public boolean adoptCheck(final SeqType st) {
    if(declType != null && !st.instanceOf(declType)) return declType.instanceOf(st);
    declType = st;
    return true;
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.attachVariable(plan.create(this), this, true));
  }

  /**
   * Returns a unique representation of the variable.
   * @return variable ID
   */
  public byte[] id() {
    // implicit error variables of catch clauses cannot be renamed
    final byte[] string = name.varString();
    return Token.eq(name.uri(), ERROR_URI) ? string : Token.concat(string, "_", id);
  }

  @Override
  public void toString(final QueryString qs) {
    toString(qs, declaredType());
  }

  /**
   * Adds the variable and the specified type to a query string.
   * @param qs query string
   * @param type type to be added
   */
  public void toString(final QueryString qs, final SeqType type) {
    if(qs.error()) {
      qs.token(name.varString());
    } else {
      qs.token(id());
      if(!type.eq(Types.ITEM_ZM)) qs.token(AS).token(type);
    }
  }
}
