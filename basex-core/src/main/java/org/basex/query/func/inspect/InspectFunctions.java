package org.basex.query.func.inspect;

import static org.basex.query.QueryError.*;

import java.util.*;

import org.basex.core.users.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.scope.*;
import org.basex.query.util.*;
import org.basex.query.util.parse.*;
import org.basex.query.value.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class InspectFunctions extends StandardFunc {
  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final String source = toStringOrNull(arg(0), qc);

    // returns all functions from the query context
    if(source == null) {
      final ValueBuilder vb = new ValueBuilder(qc);
      for(final StaticFunc sf : qc.funcs) {
        if(!NSGlobal.reserved(sf.name.uri())) addItems(vb, sf, qc);
      }
      return vb.value(this);
    }

    // URI specified: return functions of imported module, or compile module and return new ones
    final IOContent src = toContent(source, qc);
    Value funcs = qc.globalCaches.functions(src.path());
    if(funcs != null) return funcs;

    // module has already been imported: return its functions
    final LibraryModule lib = qc.modules.library(qc.modules.path(IO.get(src.path())));
    final ArrayList<StaticFunc> list;
    if(lib != null) {
      list = lib.funcs;
      qc.funcs.compileAll(new CompileContext(qc, true));
    } else {
      list = new ArrayList<>();
      // cache existing functions
      final HashSet<StaticFunc> old = new HashSet<>();
      qc.funcs.forEach(old::add);

      // the parsed module inherits the permission of the calling code
      final Perm perm = qc.maxPerm;
      qc.maxPerm = perm(qc);
      try {
        qc.parse(src.toString(), src.path());
        qc.funcs.compileAll(new CompileContext(qc, true));
      } catch(final QueryException ex) {
        throw INSPECT_PARSE_X.get(info, ex);
      } finally {
        qc.maxPerm = perm;
      }
      // collect new functions
      for(final StaticFunc sf : qc.funcs) {
        if(!old.contains(sf)) list.add(sf);
      }
    }

    final ValueBuilder vb = new ValueBuilder(qc);
    for(final StaticFunc sf : list) addItems(vb, sf, qc);
    funcs = vb.value(this);
    qc.globalCaches.functions(src.path(), funcs);
    return funcs;
  }

  @Override
  protected Expr opt(final CompileContext cc) {
    // templates: functions are compiled by each query
    cc.qc.checkGeneric();
    if(!defined(0)) cc.qc.funcs.compileAll(cc);
    return this;
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    // locked resources of compiled sources cannot be detected statically
    return (defined(0) ? visitor.unknownLocks() : visitor.staticFuncs()) && visitor.lookup() &&
        super.accept(visitor);
  }

  /**
   * Builds function items for all arities of a static function and adds them to the given value
   * builder.
   * @param vb value builder
   * @param sf static function
   * @param qc query context
   * @throws QueryException query exception
   */
  private static void addItems(final ValueBuilder vb, final StaticFunc sf, final QueryContext qc)
      throws QueryException {
    for(int a = sf.minItemArity(); a <= sf.arity(); a++) {
      final FuncBuilder fb = new FuncBuilder(sf.info, a, true);
      vb.add(Functions.item(sf, fb, qc).item(qc, sf.info));
    }
  }
}
