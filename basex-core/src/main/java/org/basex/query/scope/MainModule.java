package org.basex.query.scope;

import static org.basex.query.QueryText.*;
import static org.basex.query.parse.Keyword.*;

import java.io.*;
import java.util.*;
import java.util.List;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.var.*;
import org.basex.util.*;

/**
 * An XQuery main module.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public class MainModule extends AModule {
  /**
   * Constructor.
   * @param expr root expression
   * @param vs variable scope
   * @param sc static context
   */
  public MainModule(final Expr expr, final VarScope vs, final StaticContext sc) {
    super(sc);
    this.expr = expr;
    this.vs = vs;
  }

  /**
   * Creates a copy of this module.
   * @param cc compilation context
   * @return copy
   */
  public MainModule copy(final CompileContext cc) {
    final MainModule mm = new MainModule(null, new VarScope(), sc);
    copyExpr(mm, cc);
    return mm;
  }

  @Override
  public Expr compile(final CompileContext cc) throws QueryException {
    cc.pushScope(vs);
    try {
      expr = expr.compile(cc);
    } finally {
      cc.removeScope(this);
    }
    return null;
  }

  /**
   * Evaluates this module and returns the result.
   * @param qc query context
   * @return result
   * @throws QueryException query exception
   */
  public Value value(final QueryContext qc) throws QueryException {
    final int fp = vs.enter(qc);
    try {
      return expr.value(qc);
    } finally {
      vs.exit(fp, qc);
    }
  }

  /**
   * Creates a result iterator which lazily evaluates this module.
   * @param qc query context
   * @return result iterator
   * @throws QueryException query exception
   */
  public Iter iter(final QueryContext qc) throws QueryException {
    final int fp = vs.enter(qc);
    final Iter iter = expr.iter(qc);
    if(iter.eagerValue() != null) {
      vs.exit(fp, qc);
      return iter;
    }

    return new Iter() {
      boolean more = true;

      @Override
      public Item next() throws QueryException {
        if(more) {
          final Item item;
          try {
            item = iter.next();
          } catch(final StackOverflowError | ArraySizeException | UncheckedIOException ex) {
            throw QueryError.limitError(ex, null);
          }
          if(item != null) return item;
          more = false;
          vs.exit(fp, qc);
        }
        return null;
      }
      @Override
      public Item get(final long i) throws QueryException {
        return iter.get(i);
      }
      @Override
      public long size() throws QueryException {
        return iter.size();
      }
      @Override
      public Value value(final QueryContext q, final Expr ex) throws QueryException {
        try {
          return iter.value(qc, ex);
        } catch(final StackOverflowError | ArraySizeException | UncheckedIOException th) {
          throw QueryError.limitError(th, null);
        }
      }
    };
  }

  @Override
  public final boolean visit(final ASTVisitor visitor) {
    return expr.accept(visitor);
  }

  @Override
  public final void toXml(final QueryPlan plan) {
    expr.toXml(plan);
  }

  /**
   * Adds the namespace declarations of the prolog to a query string.
   * @param qs query string builder
   * @return query string builder
   */
  public final QueryString namespaces(final QueryString qs) {
    final Atts list = sc.ns.list;
    final int ls = list.size();
    for(int l = 0; l < ls; l++) namespace(qs, list.name(l), list.value(l));
    if(sc.elemNsAny) namespace(qs, Token.EMPTY, ANY_URI);
    return qs;
  }

  /**
   * Adds a namespace declaration to a query string.
   * @param qs query string builder
   * @param prefix prefix (empty for the default element namespace)
   * @param uri namespace URI
   */
  private static void namespace(final QueryString qs, final byte[] prefix, final byte[] uri) {
    qs.token(DECLARE);
    if(prefix.length == 0) qs.token(DEFAULT).token(ELEMENT).token(NAMESPACE);
    else qs.token(NAMESPACE).token(prefix).token("=");
    qs.quoted(uri).token(';').newline();
  }

  @Override
  public final void toString(final QueryString qs) {
    for(final StaticDecl decl : references()) qs.token(decl).newline();
    qs.token(expr);
  }

  /**
   * Gathers all function and variable declarations that are referenced by the main module.
   * @return referenced declarations
   */
  public final List<StaticDecl> references() {
    final List<StaticDecl> decls = new ArrayList<>();
    final HashSet<Scope> visited = new HashSet<>();
    visit(new ASTVisitor() {
      @Override
      public boolean staticVar(final StaticVar var) {
        if(visited.add(var)) {
          var.visit(this);
          // initializing expressions of record fields are part of the record declarations
          if(!var.field) decls.add(var);
        }
        return true;
      }

      @Override
      public boolean staticFunc(final StaticFunc func) {
        if(func != null && visited.add(func)) {
          func.visit(this);
          decls.add(func);
        }
        return true;
      }

      @Override
      public boolean subScope(final Scope scope) {
        if(visited.add(scope)) scope.visit(this);
        return true;
      }

      @Override
      public boolean funcItem(final FuncItem func) {
        if(visited.add(func)) func.visit(this);
        return true;
      }

      @Override
      public boolean value(final Value value) {
        funcItems(value);
        return true;
      }
    });
    return decls;
  }
}
