package org.basex.query.scope;

import org.basex.query.*;
import org.basex.query.ann.*;
import org.basex.query.expr.*;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;

/**
 * Common superclass for static functions and variables.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public abstract class StaticDecl extends StaticScope {
  /** Annotations. */
  public AnnList anns;

  /** Cached properties of the expression. */
  private final FlagCache props = new FlagCache(flag -> expr.has(flag));

  /**
   * Constructor.
   * @param name name
   * @param declType declared return type (can be {@code null})
   * @param anns annotations
   * @param vs variable scope
   * @param info input info
   * @param doc xqdoc string
   */
  protected StaticDecl(final QNm name, final SeqType declType, final AnnList anns,
      final VarScope vs, final InputInfo info, final String doc) {
    super(info.sc());
    this.name = name;
    this.declType = declType;
    this.anns = anns;
    this.vs = vs;
    this.info = info;
    doc(doc);
  }

  /**
   * Creates a copy of this declaration without expressions.
   * @param cc compilation context
   * @return copy
   * @see #copyExprs
   */
  public abstract StaticDecl copyDecl(CompileContext cc);

  /**
   * Assigns copies of the expressions of this declaration to its copy.
   * @param copy copy of this declaration
   * @param cc compilation context
   */
  public void copyExprs(final StaticDecl copy, final CompileContext cc) {
    copyExpr(copy, cc);
    copy.compiled = compiled;
  }

  @Override
  public final void reset() {
    compiled = false;
  }

  /**
   * Checks if the expression of this declaration has one of the specified compiler properties.
   * @param flags flags
   * @return result of check
   * @see Expr#has(Flag...)
   */
  public boolean has(final Flag... flags) {
    return expr != null && props.has(flags);
  }

  /**
   * Checks if this declaration is visible in the given static context.
   * @param ctx static context
   * @return result of check
   */
  public boolean visible(final StaticContext ctx) {
    return sc == ctx || !anns.contains(Annotation.PRIVATE);
  }

  /**
   * Returns the type of this expression. If no type has been declared in the expression,
   * it is derived from the expression type.
   * @return return type
   */
  public SeqType seqType() {
    return declType != null ? declType : expr != null ? expr.seqType() : Types.ITEM_ZM;
  }
}
