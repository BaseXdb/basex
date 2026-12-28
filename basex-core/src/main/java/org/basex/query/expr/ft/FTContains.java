package org.basex.query.expr.ft;

import static org.basex.query.QueryText.*;
import static org.basex.query.parse.Keyword.*;

import org.basex.data.*;
import org.basex.index.*;
import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.util.ft.*;
import org.basex.query.util.index.*;
import org.basex.query.value.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.ft.*;
import org.basex.util.hash.*;

/**
 * FTContains expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FTContains extends Single {
  /** Full-text expression. */
  public FTExpr ftexpr;

  /**
   * Constructor.
   * @param expr expression
   * @param ftexpr full-text expression
   * @param info input info (can be {@code null})
   */
  public FTContains(final Expr expr, final FTExpr ftexpr, final InputInfo info) {
    super(info, expr, Types.BOOLEAN_O);
    this.ftexpr = ftexpr;
  }

  @Override
  public Bln value(final QueryContext qc) throws QueryException {
    final boolean scoring = qc.ft.scoring;
    final Iter iter = expr.iter(qc);

    final FTLexer tmp = qc.ft.lexer, lexer = new FTLexer(new FTOpt());
    qc.ft.lexer = lexer;
    try {
      double score = 0;
      int count = 0;
      boolean found = false;
      final FTPosData ftPosData = qc.ft.posData;
      loop:
      for(Item input; (input = qc.next(iter)) != null;) {
        // arrays are atomized, as in the optimized expression
        final Value values = input instanceof XQArray ? input.atomValue(qc, info) : input;
        for(final Item item : values) {
          lexer.init(item.string(info));
          final FTNode it = ftexpr.value(qc);
          final FTMatches all = it.matches();
          if(all.matches()) {
            found = true;
            // without scores and match positions, the first match is sufficient
            if(!scoring && ftPosData == null) break loop;
            if(scoring) score += it.score();
            // cache entry for visualizations or ft:mark/ft:extract
            if(ftPosData != null) {
              final Language ln = lexer.ftOpt().ln;
              if(item instanceof final DBNode node) {
                ftPosData.add(node.data(), node.pre(), all, ln);
              } else if(item instanceof final XNode node) {
                ftPosData.add(node, all, ln);
              }
            }
          }
          count++;
        }
      }
      return found && scoring ? Bln.get(Scoring.avg(score, count)) : Bln.get(found);
    } finally {
      qc.ft.lexer = tmp;
    }
  }

  @Override
  public Expr compile(final CompileContext cc) throws QueryException {
    // options of an enclosing full-text selection do not apply
    final FTOpt tmp = cc.ftOpt;
    cc.ftOpt = info.sc().ftOpt();
    try {
      ftexpr = ftexpr.compile(cc);
      return super.compile(cc);
    } finally {
      cc.ftOpt = tmp;
    }
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    expr = expr.simplifyFor(Simplify.STRING, cc);
    // the stop words of the input database serve as default stop words
    final Data data = expr.data();
    if(data != null) ftexpr.stopWords(data, cc.qc);
    // () contains text 'a' → boolean(())
    return expr.seqType().zero() ?
      cc.replaceWith(this, () -> cc.function(Function.BOOLEAN, info, expr), false) : this;
  }

  @Override
  public boolean has(final Flag... flags) {
    return super.has(flags) || ftexpr.has(flags);
  }

  @Override
  public boolean inlineable(final InlineContext ic) {
    return super.inlineable(ic) && ftexpr.inlineable(ic);
  }

  @Override
  public VarUsage count(final Var var) {
    return super.count(var).plus(ftexpr.count(var));
  }

  @Override
  public Expr inline(final InlineContext ic) throws QueryException {
    final Expr inlined = expr.inline(ic);
    if(inlined != null) expr = inlined;
    final FTExpr ftinlined = ftexpr.inline(ic);
    if(ftinlined != null) ftexpr = ftinlined;
    return inlined != null || ftinlined != null ? optimize(ic.cc) : null;
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    return super.accept(visitor) && ftexpr.accept(visitor);
  }

  @Override
  public int exprSize() {
    return super.exprSize() + ftexpr.exprSize();
  }

  @Override
  public boolean indexAccessible(final IndexInfo ii) throws QueryException {
    // check if index can be utilized
    if(ii.type(expr, IndexType.FULLTEXT) == null) {
      // exclusions are never supported by the index
      return ftexpr.usesExclude() && ii.reject(null);
    }
    if(!ftexpr.indexAccessible(ii)) return false;
    return ii.create(new FTIndexAccess(info, ftexpr, ii.db), true,
        Util.info(OPTINDEX_X_X, "full-text", ftexpr), info);
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new FTContains(expr.copy(cc, vm), ftexpr.copy(cc, vm), info));
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final FTContains ftc && ftexpr.equals(ftc.ftexpr) &&
        super.equals(obj);
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this), expr, ftexpr);
  }

  @Override
  public String description() {
    return "full-text expression";
  }

  @Override
  public void toString(final QueryString qs) {
    qs.open().token(expr).token(CONTAINS).token(TEXT).token(ftexpr).close();
  }
}
