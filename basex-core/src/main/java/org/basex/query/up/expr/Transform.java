package org.basex.query.up.expr;

import static org.basex.query.QueryError.*;
import static org.basex.query.parse.Keyword.*;

import java.util.*;

import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.expr.gflwor.*;
import org.basex.query.iter.*;
import org.basex.query.up.*;
import org.basex.query.util.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Transform expression.
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
public final class Transform extends Copy {
  /** Variable bindings created by copy clause. */
  private final Let[] copies;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   * @param copies copy expressions
   * @param modify modify expression
   * @param rtrn return expression
   */
  public Transform(final InputInfo info, final Let[] copies, final Expr modify, final Expr rtrn) {
    super(info, Types.ITEM_ZM, modify, rtrn);
    this.copies = copies;
  }

  @Override
  public Expr compile(final CompileContext cc) throws QueryException {
    // input is not attached to the variable: the copy has new data, and its name may change
    for(final Let copy : copies) {
      copy.expr = copy.expr.compile(cc);
      copy.var.refineType(copyType(copy.expr.seqType().type).seqType(), cc);
    }
    return super.compile(cc);
  }

  @Override
  public Expr optimize(final CompileContext cc) {
    final SeqType st = arg(target()).seqType();
    exprType.assign(st.type, st.occ);
    return this;
  }

  @Override
  public void checkUp() throws QueryException {
    for(final Let copy : copies) copy.checkUp();
    super.checkUp();
    arg(target()).checkUp();
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Updates tmp = qc.updates(), updates = new Updates(true);
    qc.updates = updates;

    try {
      for(final Let copy : copies) {
        final Iter iter = copy.expr.unwrappedIter(qc);
        Item item = iter.next();
        Value error = null;
        if(item == null) {
          error = Empty.VALUE;
        } else if(!(item instanceof XNode)) {
          error = item;
        } else {
          final Item item2 = iter.next();
          if(item2 != null) error = item.append(item2, qc);
        }
        if(error != null) throw UPSINGLE_X_X.get(copy.info(), copy.var.name.prefixString(),
            error);

        // create main memory copy of node
        item = copy((XNode) item, qc);
        // add resulting node to variable
        qc.set(copy.var, item);
        if(item.data() != null) updates.addData(item.data());
      }

      if(!arg(update()).value(qc).isEmpty()) throw UPMODIFY.get(info);
      updates.prepare(qc);
      updates.apply(qc);
      // cached results may refer to the updated copies
      if(!updates.isEmpty()) qc.exprCaches.clear();
    } finally {
      qc.updates = tmp;
    }
    return arg(target()).value(qc);
  }

  @Override
  public boolean has(final Flag... flags) {
    return Checks.any(copies, copy -> copy.has(flags)) ||
           Flag.CNS.oneOf(flags) ||
           Flag.UPD.oneOf(flags) && arg(target()).has(Flag.UPD) ||
           super.has(Flag.remove(flags, Flag.UPD));
  }

  @Override
  public boolean inlineable(final InlineContext ic) {
    for(final Let copy : copies) {
      if(!copy.inlineable(ic)) return false;
    }
    return super.inlineable(ic);
  }

  @Override
  public VarUsage count(final Var var) {
    return VarUsage.sum(var, copies).plus(super.count(var));
  }

  @Override
  public Expr inline(final InlineContext ic) throws QueryException {
    boolean changed = ic.inline(args());
    for(final Let copy : copies) {
      final Expr inlined = ic.inlineOrNull(copy.expr);
      if(inlined != null) {
        copy.expr = inlined;
        changed = true;
      }
    }
    return changed ? optimize(ic.cc) : null;
  }

  @Override
  public Expr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    return copyType(new Transform(info, copyAll(cc, vm, copies), arg(update()).copy(cc, vm),
        arg(target()).copy(cc, vm)));
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    return visitAll(visitor, copies) && super.accept(visitor);
  }

  @Override
  public int exprSize() {
    int size = 1;
    for(final Let copy : copies) size += copy.exprSize();
    return size + super.exprSize();
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final Transform tf && Arrays.equals(copies, tf.copies) &&
        super.equals(obj);
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this), copies, args());
  }

  @Override
  public void toString(final QueryString qs) {
    qs.open().token(COPY);
    boolean more = false;
    for(final Let copy : copies) {
      if(more) qs.token(',');
      else more = true;
      qs.token(copy.var.id()).token(":=").single(copy.expr);
    }
    qs.token(MODIFY).single(arg(update())).token(RETURN).single(arg(target())).close();
  }
}
