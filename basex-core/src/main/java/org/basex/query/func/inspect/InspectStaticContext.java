package org.basex.query.func.inspect;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;
import static org.basex.query.parse.Keyword.*;

import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.util.*;
import org.basex.query.util.collation.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.seq.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class InspectStaticContext extends StandardFunc {
  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Item func = arg(0).unwrappedItem(qc, info);
    final String key = toString(arg(1), qc);
    final StaticContext sctx;
    if(func.isEmpty()) {
      sctx = sc();
    } else if(func instanceof final FuncItem fi) {
      sctx = fi.info().sc();
    } else {
      throw INVFUNCITEM_X_X.get(info, func.type, func);
    }

    return switch(key) {
      case "base-uri" ->
        sctx.baseURI();
      case "namespaces" -> {
        final MapBuilder mb = new MapBuilder();
        Atts nsp = sctx.ns.list;
        int ns = nsp.size();
        for(int n = 0; n < ns; n++) {
          mb.put(Str.get(nsp.name(n)), Str.get(nsp.value(n)));
        }
        nsp = NSGlobal.NS;
        ns = nsp.size();
        for(int n = 0; n < ns; n++) {
          final Str nsKey = Str.get(nsp.name(n));
          if(!mb.contains(nsKey)) mb.put(nsKey, Str.get(nsp.value(n)));
        }
        yield mb.map();
      }
      case "element-namespace" ->
          sctx.elemNsAny ? Uri.get(ANY_URI)
                         : sctx.elemNS == null ? Empty.VALUE : Uri.get(sctx.elemNS);
      case "function-namespace" ->
        sctx.funcNS == null ? Str.get(FN_URI) : Uri.get(sctx.funcNS);
      case "collation" ->
        Uri.get(Collations.uri(sctx.collation));
      case "ordering" ->
        Str.get((sctx.ordered ? ORDERED : UNORDERED).string);
      case "construction" ->
        Str.get((sctx.strip ? STRIP : PRESERVE).string);
      case "default-order-empty" ->
        Str.get((sctx.orderGreatest ? GREATEST : LEAST).string);
      case "boundary-space" ->
        Str.get((sctx.spaces ? PRESERVE : STRIP).string);
      case "copy-namespaces" -> {
        final TokenList tl = new TokenList(2);
        tl.add((sctx.preserveNS ? PRESERVE : NO_PRESERVE).string);
        tl.add((sctx.inheritNS ? INHERIT : NO_INHERIT).string);
        yield StrSeq.get(tl);
      }
      case "decimal-formats" -> {
        // enforce creation of default formatter
        sctx.decFormat(QNm.EMPTY, info);
        // loop through all formatters
        final MapBuilder mb = new MapBuilder();
        for(final byte[] format : sctx.decFormats) {
          mb.put(Str.get(format), sctx.decFormats.get(format).toMap());
        }
        yield mb.map();
      }
      default ->
        throw INSPECT_UNKNOWN_X.get(info, key);
    };
  }

  @Override
  public int hofOffsets() {
    // the function is inspected, not invoked
    return 0;
  }
}
