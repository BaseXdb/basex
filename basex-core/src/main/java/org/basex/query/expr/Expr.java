package org.basex.query.expr;

import java.util.*;

import org.basex.data.*;
import org.basex.index.path.*;
import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.gflwor.*;
import org.basex.query.expr.path.*;
import org.basex.query.func.*;
import org.basex.query.func.fn.*;
import org.basex.query.iter.*;
import org.basex.query.up.expr.*;
import org.basex.query.util.*;
import org.basex.query.util.index.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Abstract class for representing XQuery expressions.
 * Expressions are divided into {@link ParseExpr} and {@link Value} classes.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class Expr extends ExprInfo {
  /**
   * Checks if the updating semantics are satisfied.
   * This function is only called if any updating expression was found in the query.
   * @throws QueryException query exception
   */
  public abstract void checkUp() throws QueryException;

  /**
   * Compiles and optimizes the expression, assigns types and cardinalities.
   * @param cc compilation context
   * @return optimized expression
   * @throws QueryException query exception
   */
  public abstract Expr compile(CompileContext cc) throws QueryException;

  /**
   * Optimizes an already compiled expression without recompiling its sub-expressions.
   * @param cc compilation context
   * @return optimized expression
   * @throws QueryException query exception
   */
  public abstract Expr optimize(CompileContext cc) throws QueryException;

  /* Results should be checked in this order:
   * 1. eager(), for expressions that supply their result as a value
   * 2. Iter.value(), for iterators that turn out to be value-based
   * 3. Iter.size() and Iter.get(long), for known result sizes
   * 4. Iter.next()
   */

  /**
   * Evaluates the expression and returns an iterator on the resulting items.
   * If this method is not implemented, {@link #value(QueryContext)} must be implemented instead.
   * @param qc query context
   * @return iterator
   * @throws QueryException query exception
   */
  public abstract Iter iter(QueryContext qc) throws QueryException;

  /**
   * Evaluates the expression and returns the resulting value.
   * If this method is not implemented, {@link #iter(QueryContext)} must be implemented instead.
   * @param qc query context
   * @return value
   * @throws QueryException query exception
   */
  public abstract Value value(QueryContext qc) throws QueryException;

  /**
   * Indicates if the result of this expression is available without creating an iterator.
   * @return result of check
   */
  public abstract boolean eager();

  /**
   * Returns the value of this expression if it is available without creating an iterator.
   * @param qc query context
   * @return value, or {@code null} if an iterator is required
   * @throws QueryException query exception
   */
  public final Value eagerValue(final QueryContext qc) throws QueryException {
    return eager() ? value(qc) : null;
  }

  /**
   * Evaluates the expression and returns the resulting item,
   * or {@link Empty#VALUE} if the expression yields an empty sequence.
   * @param qc query context
   * @param ii input info (can be {@code null})
   * @return item or {@link Empty#VALUE}
   * @throws QueryException query exception
   */
  public abstract Item item(QueryContext qc, InputInfo ii) throws QueryException;

  /**
   * Returns an iterator for the atomized items of the evaluated expression.
   * @param qc query context
   * @param ii input info (can be {@code null})
   * @return iterator
   * @throws QueryException query exception
   */
  protected final Iter toAtomIter(final QueryContext qc, final InputInfo ii) throws QueryException {
    return toAtomIter(iter(qc), qc, ii);
  }

  /**
   * Returns an iterator for the atomized items of an iterator that has been created by this
   * expression.
   * @param iter iterator of this expression
   * @param qc query context
   * @param ii input info (can be {@code null})
   * @return iterator
   * @throws QueryException query exception
   */
  protected final Iter toAtomIter(final Iter iter, final QueryContext qc, final InputInfo ii)
      throws QueryException {
    final SeqType st = seqType();
    if(st.type.instanceOf(BasicType.ANY_ATOMIC_TYPE)) return iter;

    return new AtomIter(iter, qc, ii, st.atomizesToOne() ? iter.size() : -1);
  }

  /**
   * Returns an iterator for the atomized items of the evaluated expression.
   * @param qc query context
   * @param ii input info (can be {@code null})
   * @return iterator
   * @throws QueryException query exception
   */
  public abstract Iter atomIter(QueryContext qc, InputInfo ii) throws QueryException;

  /**
   * Evaluates the expression and returns the resulting, atomized item,
   * or {@link Empty#VALUE} if the expression yields an empty sequence.
   * @param qc query context
   * @param ii input info (can be {@code null})
   * @return item or {@link Empty#VALUE}
   * @throws QueryException query exception
   */
  public abstract Item atomItem(QueryContext qc, InputInfo ii) throws QueryException;

  /**
   * Evaluates the expression and returns the atomized items.
   * @param qc query context
   * @param ii input info (can be {@code null})
   * @return atomized items
   * @throws QueryException query exception
   */
  public abstract Value atomValue(QueryContext qc, InputInfo ii) throws QueryException;

  /**
   * Evaluates the expression and returns an iterator on the resulting, unwrapped items.
   * @param qc query context
   * @return iterator
   * @throws QueryException query exception
   */
  public Iter unwrappedIter(final QueryContext qc) throws QueryException {
    final Iter iter = iter(qc);
    if(!seqType().mayBeJNode()) return iter;

    return new Iter() {
      private Iter unwrapped;

      @Override
      public Item next() throws QueryException {
        while(true) {
          if(unwrapped == null) {
            final Item item = iter.next();
            if(item == null) return null;
            if(item instanceof final JNode jnode) {
              unwrapped = jnode.value.unwrappedIter(qc);
            } else {
              return item;
            }
          }
          final Item item = unwrapped.next();
          if(item != null) return item;
          unwrapped = null;
        }
      }
    };
  }

  /**
   * Evaluates the expression and returns the unwrapped items.
   * @param qc query context
   * @return value
   * @throws QueryException query exception
   */
  public abstract Value unwrappedValue(QueryContext qc) throws QueryException;

  /**
   * Evaluates the expression and returns the unwrapped item, lending the specified input info
   * to {@link Value} receivers, which have none of their own.
   * @param qc query context
   * @param ii input info (can be {@code null})
   * @return item
   * @throws QueryException query exception
   */
  public Item unwrappedItem(final QueryContext qc, final InputInfo ii) throws QueryException {
    return seqType().mayBeJNode() ? unwrappedValue(qc).item(qc, info(ii)) : item(qc, info(ii));
  }

  /**
   * Computes the effective boolean value of this expression.
   * @param qc query context
   * @param ii input info (can be {@code null})
   * @return result of check
   * @throws QueryException query exception
   */
  public abstract boolean ebv(QueryContext qc, InputInfo ii) throws QueryException;

  /**
   * Performs a predicate test.
   * @param qc query context
   * @param ii input info (can be {@code null})
   * @param pos position of context item ({@code >= 1})
   * @return result of check
   * @throws QueryException query exception
   */
  public abstract boolean predicate(QueryContext qc, InputInfo ii, long pos) throws QueryException;

  /**
   * Tests if this is a vacuous expression (empty sequence or error function).
   * This check is needed for updating queries.
   * @return result of check
   */
  public boolean vacuous() {
    return results(Expr::vacuous);
  }

  /**
   * Returns the data reference bound to this expression.
   * @return data reference (can be {@code null})
   */
  public Data data() {
    return null;
  }

  /**
   * Returns the result size.
   * @return size, or {@code -1} if it is unknown
   */
  public abstract long size();

  /**
   * Returns the size of the atomized result.
   * @return size, or {@code -1} if it is unknown
   */
  public final long atomSize() {
    return seqType().atomizesToOne() ? size() : -1;
  }

  /**
   * Returns the size of a structure resulting from this expression.
   * @return size, or {@code -1} if it is unknown or if the result is not a structure
   */
  public long structSize() {
    final ShapeType sh = exactShape();
    return sh != null ? sh.fields().size() : -1;
  }

  /**
   * Returns the shape of a single map resulting from this expression if its field set is fixed.
   * @return shape (can be {@code null})
   */
  public ShapeType exactShape() {
    // records of extending types may have additional fields
    final SeqType st = seqType();
    return st.one() && st.type instanceof final ShapeType sh && !sh.labeled() ? sh : null;
  }

  /**
   * Indicates if an expression has one of the specified compiler properties. This method must only
   * be called at compile time. It is invoked to test properties of sub-expressions.
   * It returns {@code true} if at least one flag matches an expression.
   * @param flags flags to be checked
   * @return result of check
   */
  public abstract boolean has(Flag... flags);

  /**
   * Checks if the given variable is used by this expression.
   * @param var variable to be checked
   * @return {@code true} if the variable is used
   */
  public final boolean uses(final Var var) {
    // return true iff the search was aborted, i.e. the variable is used
    return !accept(new ASTVisitor() {
      @Override
      public boolean used(final VarRef ref) {
        // abort when the variable is used
        return ref.var != var;
      }
    });
  }

  /**
   * Checks if inlining is possible.
   * This function is called by {@link InlineContext#inlineable}.
   *
   * The following tests might reject inlining if the expression depends on the context value:
   * <ul>
   *   <li>{@link Preds#inlineable}</li>
   *   <li>{@link Path#inlineable}</li>
   *   <li>{@link SimpleMap#inlineable}</li>
   *   <li>{@link Pipeline#inlineable}</li>
   *   <li>{@link TransformWith#inlineable}</li>
   * </ul>
   *
   * @param ic inlining context
   * @return result of check
   */
  public abstract boolean inlineable(InlineContext ic);

  /**
   * Checks how often a variable or context reference is used in this expression.
   *
   * This function is, among others, called by:
   * <ul>
   *   <li> {@link Closure#optimize}</li>
   *   <li> {@link GFLWOR#inlineForLet}</li>
   *   <li> {@link GFLWOR#optimizePos}</li>
   *   <li> {@link GFLWOR#simplify}</li>
   *   <li> {@link GFLWOR#unusedVars}</li>
   *   <li> {@link SimpleMap#optimize}</li>
   *   <li> {@link TypeswitchGroup#optimize}</li>
   * </ul>
   *
   * @param var variable ({@link Var} reference) or context ({@code null}) to inline
   * @return number of usages, see {@link VarUsage}
   */
  public abstract VarUsage count(Var var);

  /**
   * Inlines an expression into this one, replacing all variable or context references.
   * This function is called by {@link InlineContext#inline(Expr)} (see invocations of these
   * functions for further inlinings).
   *
   * The variable reference is replaced in:
   * <ul>
   *   <li> {@link OrderBy#inline}</li>
   *   <li> {@link VarRef#inline}</li>
   * </ul>
   * The context is replaced in:
   * <ul>
   *   <li> {@link ContextFn#inline}</li>
   *   <li> {@link ContextValue#inline}</li>
   *   <li> {@link Lookup#inline}</li>
   * </ul>
   *
   * @param ic inlining context
   * @return resulting expression if something has changed, {@code null} otherwise
   * @throws QueryException query exception
   */
  public abstract Expr inline(InlineContext ic) throws QueryException;

  /**
   * Copies an expression. Used for inlining functions, or for copying static queries.
   * It is utilized by {@link VarRef#inline}, {@link FuncItem#inline},
   * {@link Closure#inline} and {@link StaticFunc#inline}.
   * @param cc compilation context
   * @param vm mapping from old variable IDs to new variable copies.
   *           Required by {@link Closure#copy} and {@link VarRef#copy}
   * @return copied expression
   */
  public abstract Expr copy(CompileContext cc, IntObjectMap<Var> vm);

  /**
   * Simplifies the expression. Overridden by many expressions;
   * calls {@link #simplify(Simplify, CompileContext)} otherwise.
   * @param mode mode of simplification
   * @param cc compilation context
   * @return simplified or original expression
   * @throws QueryException query exception
   * @see Simplify
   */
  public Expr simplifyFor(final Simplify mode, final CompileContext cc) throws QueryException {
    return simplify(mode, cc);
  }

  /**
   * Refines the parameter types of a function expression.
   * Overridden by {@link FuncItem} and {@link Closure}.
   * @param cc compilation context
   * @param argTypes argument types
   * @return refined or original expression
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  public Expr refineFunc(final CompileContext cc, final SeqType... argTypes) throws QueryException {
    return this;
  }

  /**
   * Simplifies the body of a function expression.
   * Overridden by {@link Closure}.
   * @param mode mode of simplification
   * @param cc compilation context
   * @return simplified or original expression
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  public Expr simplifyFunc(final Simplify mode, final CompileContext cc) throws QueryException {
    return this;
  }

  /**
   * Simplifies the expression.
   * @param mode mode of simplification
   * @param cc compilation context
   * @return simplified or original expression
   * @throws QueryException query exception
   * @see Simplify
   */
  public final Expr simplify(final Simplify mode, final CompileContext cc) throws QueryException {
    Expr expr = this;
    if(mode.conditional()) {
      // boolean(<a/>) → true()
      // E[()] → E[false()]
      final SeqType st = seqType();
      final boolean nodes = st.instanceOf(Types.XNODE_OM);
      if((nodes || st.zero()) && !has(Flag.NDT)) expr = Bln.get(nodes);
    } else if(mode.oneOf(Simplify.COUNT, Simplify.EXISTENCE) && !(this instanceof Value)) {
      // count(db:get('db')//with-known-result-size) → replicate('', size)
      final long size = size();
      if(size != -1 && !has(Flag.NDT)) expr = SingletonSeq.get(Str.EMPTY, size);
    }
    return expr != this ? cc.simplify(this, expr, mode) : this;
  }

  /**
   * Returns the static type of the resulting value.
   * @return sequence type
   */
  public abstract SeqType seqType();

  /**
   * Returns the function type of this expression.
   * @return function type, or {@code null} if expression yields no functions
   */
  public FuncType funcType() {
    return seqType().type.funcType();
  }

  /**
   * Indicates if this expression returns items in document order without duplicates.
   * @return result of check
   */
  public boolean ddo() {
    return seqType().zeroOrOne();
  }

  /**
   * Indicates if the nodes returned by this expression have no parent.
   * @return result of check
   */
  public boolean parentless() {
    return false;
  }

  /**
   * Returns the occurrence indicator of the child or attribute nodes of the returned node that
   * match the specified test.
   * @param test test
   * @param attributes attribute or child nodes
   * @return occurrence indicator (can be {@code null})
   */
  public Occ childOcc(@SuppressWarnings("unused") final Test test,
      @SuppressWarnings("unused") final boolean attributes) {
    return null;
  }

  /**
   * Indicates if this expression is <i>navigational</i>: a context reference, an axis step, or a
   * (syntactic) combination thereof. Used by the path operator to decide whether a step navigates
   * to nodes or is rewritten to a dynamic selector for JNode navigation.
   * @return result of check
   */
  public boolean navigational() {
    return false;
  }

  /**
   * Indicates if this expression can be evaluated repeatedly at negligible cost.
   * @return result of check
   */
  public boolean duplicable() {
    return false;
  }

  /**
   * Returns the arguments/operands of an expression (function, list, etc.).
   * @return arguments or {@code null}
   */
  public Expr[] args() {
    return null;
  }

  /**
   * Returns the specified argument/operand of an expression (function, list, etc.).
   * @param a index of argument
   * @return argument or {@link Empty#UNDEFINED} if argument is undefined
   */
  public Expr arg(final int a) {
    final Expr[] args = args();
    return args != null && a < args.length ? args[a] : Empty.UNDEFINED;
  }

  /**
   * Optimizes an expression for positional access.
   * Overridden by {@link Itr}, {@link Range}, {@link RangeSeq}.
   * @param op comparison operator
   * @param cc compilation context
   * @return boolean result, optimized or original expression
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  public Expr optimizePos(final CmpOp op, final CompileContext cc) throws QueryException {
    return simplifyFor(Simplify.DATA, cc).simplifyFor(Simplify.SET, cc);
  }

  /**
   * Checks if an expression can be rewritten to an index access.
   * If so, the index expression will be bound to {@link IndexInfo#expr}.
   * This method will be called by the {@link Path} expression.
   * @param ii index info (can be {@code null})
   * @return true if an index can be used
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  public boolean indexAccessible(final IndexInfo ii) throws QueryException {
    return false;
  }

  /**
   * Checks if the expression will never match if it is evaluated as predicate, based on the path
   * summary and the statistics of a database.
   * This method will be called by the {@link Path} expression.
   * @param nodes path nodes of the context
   * @param data data reference
   * @return true if the predicate will never match
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  public boolean noMatches(final ArrayList<PathNode> nodes, final Data data) throws QueryException {
    return false;
  }

  /**
   * Checks if this expression is deterministic, performs no updates, does not access the context
   * value and position, and calls no higher-order function.
   * @return result of check
   */
  public final boolean isSimple() {
    return !has(Flag.CTX, Flag.NDT, Flag.HOF, Flag.POS);
  }

  /**
   * Checks if this expression has free variables.
   * @return {@code true} if there are variables which are used but not declared in this expression,
   *         {@code false} otherwise
   */
  public final boolean hasFreeVars() {
    final Var[] vars = freeVars();
    return vars == null || vars.length != 0;
  }

  /**
   * Returns the variables that are used but not declared in this expression.
   * @return variables, or {@code null} if they cannot be determined
   */
  public final Var[] freeVars() {
    final BitSet declared = new BitSet();
    final VarStack vars = new VarStack();
    return accept(new ASTVisitor() {
      @Override
      public boolean variable(final Var var) {
        declared.set(var.id);
        return true;
      }

      @Override
      public boolean used(final VarRef ref) {
        // free variables are marked as declared after their first occurrence
        final Var var = ref.var;
        if(!declared.get(var.id)) {
          declared.set(var.id);
          vars.add(var);
        }
        return true;
      }
    }) ? vars.finish() : null;
  }

  /**
   * Tries to merge two expressions that are part of an EBV test.
   * Called by {@link And}, {@link Or}, {@link Step} and {@link Filter}.
   * Overridden by {@link CmpG}, {@link CmpRange},
   * {@link IntPos}, {@link SimplePos} and others.
   * @param expr second expression
   * @param or union or intersection
   * @param cc compilation context
   * @return optimized expression or {@code null}
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  public Expr mergeEbv(final Expr expr, final boolean or, final CompileContext cc)
      throws QueryException {
    return null;
  }

  /**
   * Finds and marks tail calls, enabling TCO.
   * @param cc compilation context, {@code null} if the changes should not be reported
   */
  @SuppressWarnings("unused")
  public void markTailCalls(final CompileContext cc) { }

  /**
   * Rewrites the accumulating expressions of a function body.
   * @param uf unfolding context
   * @param cc compilation context
   * @return new expression
   * @throws QueryException query exception
   */
  public Expr unfold(final Unfolding uf, final CompileContext cc) throws QueryException {
    return uf.base(this, cc);
  }

  /**
   * Marks node constructors whose results will only be serialized.
   */
  public void skipCopy() {
    results(expr -> {
      expr.skipCopy();
      return true;
    });
  }

  /**
   * Checks the operands whose results are returned unchanged, and not more than once.
   * @param test test
   * @return {@code true} if all operands are accepted, or {@code false} if they are unknown
   */
  public boolean results(@SuppressWarnings("unused") final Checks<Expr> test) {
    return false;
  }

  /**
   * Indicates if a node constructor can adopt the nodes of the result, as they are newly
   * constructed and referenced nowhere else, or if it recreates them anyway.
   * @param funcs functions that are currently checked (can be {@code null})
   * @return result of check
   */
  public boolean fresh(final HashSet<StaticFunc> funcs) {
    final SeqType st = seqType();
    // attributes, texts and namespaces are always recreated
    return st.zero() || st.type.instanceOf(BasicType.ANY_ATOMIC_TYPE) ||
      st.type instanceof final NodeType nt &&
      nt.kind().oneOf(Kind.ATTRIBUTE, Kind.TEXT, Kind.NAMESPACE) ||
      results(expr -> expr.fresh(funcs));
  }

  /**
   * Traverses this expression, notifying the visitor of declared and used variables,
   * and checking the tree for other recursive properties.
   * @param visitor visitor
   * @return if the walk should be continued
   */
  public abstract boolean accept(ASTVisitor visitor);

  /**
   * Visit all given expressions with the given visitor.
   * @param visitor visitor
   * @param exprs expressions to visit
   * @return success flag
   */
  protected static boolean visitAll(final ASTVisitor visitor, final Expr... exprs) {
    for(final Expr expr : exprs) {
      if(!expr.accept(visitor)) return false;
    }
    return true;
  }

  /**
   * Counts the number of expressions in this expression's subtree.
   * This method is e.g. called by {@link StaticFunc#inline} to check if an expression
   * is small enough to be inlined.
   * @return number of expressions
   */
  public abstract int exprSize();

  /**
   * Refines the expression type.
   * @param expr original expression
   */
  public abstract void refineType(Expr expr);

  /**
   * Tries to push the given type check inside this expression.
   * @param tc type check to push into the expression
   * @param cc compilation context
   * @return resulting expression if successful (this expression if no check was required),
   *   {@code null} otherwise
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  protected Expr inlineTypeCheck(final TypeCheck tc, final CompileContext cc)
      throws QueryException {
    return null;
  }

  /**
   * Tries to apply a function to the results of this expression without duplicating it.
   * @param func function to apply to the subexpression that yields the results
   * @param positional indicates if the function depends on the position of the results
   * @param cc compilation context
   * @return resulting expression or {@code null}
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  protected Expr mapResults(final QueryFunction<Expr, Expr> func, final boolean positional,
      final CompileContext cc) throws QueryException {
    return null;
  }

  /**
   * Applies a function to the return expressions of all branches of this expression.
   * @param func function to apply to each branch
   * @param cc compilation context
   * @return resulting expression or {@code null}
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  public Expr mapBranches(final QueryFunction<Expr, Expr> func, final CompileContext cc)
      throws QueryException {
    return null;
  }

  /**
   * Returns the expressions that select a branch of this expression.
   * @return conditions (can be {@code null})
   */
  public Expr[] conditions() {
    return null;
  }

  /**
   * Returns the input info of this expression, or the supplied reference as fallback.
   * @param info fallback reference
   * @return info or {@code null}
   */
  public final InputInfo info(final InputInfo info) {
    final InputInfo ii = info();
    return ii != null ? ii : info;
  }

  /**
   * {@inheritDoc}
   * <div>
   * This function is e.g. called by:
   * <ul>
   *   <li>{@link If#optimize(CompileContext)}, {@link Switch#optimize(CompileContext)},
   *     {@link Typeswitch#optimize(CompileContext)}, in order to discard identical expressions.
   *   </li>
   *   <li>{@link CmpRange#mergeEbv(Expr, boolean, CompileContext)},
   *     in order to merge expressions with identical input.
   *   </li>
   *   <li>{@link CmpG#optimize(CompileContext)} or {@link CmpV#optimize(CompileContext)},
   *     in order to pre-evaluate equality tests.
   *   </li>
   *   <li>{@link CmpG#optimize(CompileContext)},
   *     in order to compare the start and end value.
   *   </li>
   *   <li>{@link PathCache}, in order to find identical root values at runtime.
   *   </li>
   * </ul>
   * </div>
   */
  @Override
  public abstract boolean equals(Object obj);
}
