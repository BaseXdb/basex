package org.basex.query.func;

import java.util.*;
import java.util.function.*;

import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.expr.gflwor.*;
import org.basex.query.parse.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Body of a function item that binds the values captured by a closure.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ClosureBody extends Single {
  /** Captured variables. */
  private final Var[] vars;
  /** Captured values. */
  private final Value[] values;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param vars captured variables
   * @param values captured values
   * @param expr function body
   */
  ClosureBody(final InputInfo info, final Var[] vars, final Value[] values, final Expr expr) {
    super(info, expr, expr.seqType());
    this.vars = vars;
    this.values = values;
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final int vl = vars.length;
    for(int v = 0; v < vl; v++) qc.set(vars[v], values[v]);
    return expr.value(qc);
  }

  /**
   * Returns an expression that binds the captured values for another body.
   * @param body function body
   * @return expression
   */
  public ClosureBody with(final Expr body) {
    return new ClosureBody(info, vars, values, body);
  }

  /**
   * Returns a copy of this expression in which the captured values are materialized.
   * @param test test for data references that can be shared
   * @param copies set to which the materialized values are added
   * @param ii input info (can be {@code null})
   * @param qc query context
   * @return this expression, or a copy
   * @throws QueryException query exception
   */
  public ClosureBody materialize(final Predicate<Data> test, final Set<Value> copies,
      final InputInfo ii, final QueryContext qc) throws QueryException {
    Value[] mat = null;
    final int vl = values.length;
    for(int v = 0; v < vl; v++) {
      final Value value = values[v].materialize(test, true, ii, qc);
      if(value != values[v]) {
        copies.add(value);
        if(mat == null) mat = values.clone();
        mat[v] = value;
      }
    }
    return mat != null ? new ClosureBody(info, vars, mat, expr) : this;
  }

  /**
   * Compares this expression with another one, using deep equality for the captured values.
   * @param ex expression to compare with
   * @param deep deep equality comparison
   * @return result of check
   * @throws QueryException query exception
   */
  public boolean deepEqual(final Expr ex, final DeepEqual deep) throws QueryException {
    if(!(ex instanceof final ClosureBody cb) || values.length != cb.values.length) return false;
    final int vl = values.length;
    for(int v = 0; v < vl; v++) {
      if(!deep.equal(values[v], cb.values[v])) return false;
    }
    return expr.equals(cb.expr);
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    // the copy is embedded in another function: let $captured := VALUE return BODY
    final ArrayList<Clause> clauses = new ArrayList<>();
    final int vl = vars.length;
    for(int v = 0; v < vl; v++) {
      clauses.add(new Let(cc.copy(vars[v], vm), values[v].copy(cc, vm)));
    }
    return new GFLWOR(info, clauses, expr.copy(cc, vm));
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    final int vl = vars.length;
    for(int v = 0; v < vl; v++) {
      if(!(values[v].accept(visitor) && visitor.declared(vars[v]))) return false;
    }
    return expr.accept(visitor);
  }

  @Override
  public void checkUp() throws QueryException {
    expr.checkUp();
  }

  @Override
  public int exprSize() {
    int size = super.exprSize();
    for(final Value value : values) size += value.exprSize();
    return size;
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final ClosureBody cb && Arrays.equals(vars, cb.vars) &&
        Arrays.equals(values, cb.values) && super.equals(obj);
  }

  @Override
  public String description() {
    return "closure";
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this), vars, values, expr);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.open();
    final int vl = vars.length;
    for(int v = 0; v < vl; v++) {
      qs.token(Keyword.LET).token(vars[v]).token(":=").single(values[v]);
    }
    qs.token(Keyword.RETURN).single(expr).close();
  }
}
