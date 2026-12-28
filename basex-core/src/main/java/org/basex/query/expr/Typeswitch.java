package org.basex.query.expr;

import static org.basex.query.parse.Keyword.*;

import java.util.*;

import org.basex.query.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Typeswitch expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Typeswitch extends ASwitch<TypeswitchGroup> {
  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param cond condition
   * @param groups case groups (last one is default)
   */
  public Typeswitch(final InputInfo info, final Expr cond, final TypeswitchGroup[] groups) {
    super(info, cond, groups);
  }

  @Override
  Typeswitch rebuild(final TypeswitchGroup[] grps) {
    return new Typeswitch(info, cond, grps);
  }

  @Override
  TypeswitchGroup copy(final TypeswitchGroup group, final Expr expr) {
    return group.copy(expr);
  }

  @Override
  Expr branch(final TypeswitchGroup group) {
    return group.expr;
  }

  @Override
  void branch(final TypeswitchGroup group, final Expr expr) {
    group.expr = expr;
  }

  @Override
  public Expr[] conditions() {
    return new Expr[] { cond };
  }

  @Override
  public void checkUp() throws QueryException {
    checkNoUp(cond);
    checkAllUp(branches());
  }

  @Override
  public Expr optimize(final CompileContext cc) throws QueryException {
    // typeswitch(1) case xs:integer return A default return B → A
    if(cond instanceof final Value value) {
      for(final TypeswitchGroup group : groups) {
        if(group.match(value, null)) {
          return cc.replaceWith(this, () -> {
            group.inline(value, cc);
            return group.expr;
          });
        }
      }
    }

    final SeqType ct = cond.seqType();
    removeCases(ct, Severity.INFO, cc);
    assignType();

    // choose first branch if it always matches, if no other is left, or if all results are equal
    // typeswitch($i) case xs:integer return A default return B → A
    // typeswitch($i) case xs:string return A default return B → B
    // typeswitch(E) case xs:string return A default return A → void(E), A
    final Expr expr = cc.replaceWith(this, () -> {
      final TypeswitchGroup first = groups[0];
      if(first.matches(ct) || Checks.all(groups, group -> first.expr.equals(group.expr))) {
        return first.rewrite(cond, cc);
      }
      if(groups.length == 2 && first.seqTypes.length == 1 && !cond.has(Flag.NDT)) {
        // typeswitch(E) case xs:string return A default return B →
        // if(E instance of xs:string) then A else B
        final Expr iff = new Instance(info, cond, first.seqTypes[0]).optimize(cc);
        final Expr thn = first.rewrite(cond, cc), els = groups[1].rewrite(cond, cc);
        return new If(info, iff, thn, els).optimize(cc);
      }
      return this;
    });
    if(expr == this && cc.narrowed() == -1) {
      // typeswitch($x) case xs:integer return $x + 0 ... → ... case xs:integer return $x ...
      for(final TypeswitchGroup group : groups) group.narrow(cond, cc);
      assignType();
    }
    return expr;
  }

  @Override
  void removeCases(final SeqType ct, final Severity severity, final CompileContext cc)
      throws QueryException {
    final ArrayList<SeqType> types = new ArrayList<>();
    final ArrayList<TypeswitchGroup> list = new ArrayList<>(groups.length);
    for(final TypeswitchGroup group : groups) {
      if(group.removeTypes(ct, types, severity, cc)) list.add(group);
    }
    groups = list.toArray(TypeswitchGroup[]::new);
  }

  @Override
  public Iter iter(final QueryContext qc) throws QueryException {
    return group(qc).iter(qc);
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    return group(qc).value(qc);
  }

  @Override
  protected boolean ebv(final QueryContext qc) throws QueryException {
    return group(qc).ebv(qc, info);
  }

  @Override
  public boolean eager() {
    return Checks.all(groups, TypeswitchGroup::eager);
  }

  /**
   * Returns the typeswitch group with a matching expression.
   * @param qc query context
   * @return group
   * @throws QueryException query exception
   */
  private TypeswitchGroup group(final QueryContext qc) throws QueryException {
    final Value value = cond.value(qc);
    for(final TypeswitchGroup group : groups) {
      if(group.match(value, qc)) return group;
    }
    throw Util.notExpected();
  }

  @Override
  public VarUsage count(final Var var) {
    return cond.count(var).plus(VarUsage.maximum(var, groups));
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new Typeswitch(info, cond.copy(cc, vm), Arr.copyAll(cc, vm, groups)));
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof Typeswitch && super.equals(obj);
  }

  @Override
  public void toString(final QueryString qs) {
    qs.open().token(TYPESWITCH).paren(cond).tokens(groups).close();
  }
}
