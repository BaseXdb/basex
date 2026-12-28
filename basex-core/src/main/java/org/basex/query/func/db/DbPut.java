package org.basex.query.func.db;

import org.basex.core.*;
import org.basex.core.MainOptions.MainParser;
import org.basex.data.*;
import org.basex.index.resource.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.up.*;
import org.basex.query.up.primitives.*;
import org.basex.query.up.primitives.db.*;
import org.basex.query.up.primitives.node.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.util.list.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DbPut extends DbNew {
  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final Data data = toData(qc);
    final Item input = toNodeOrAtomItem(arg(1), false, qc);
    final String path = toDbPath(arg(2), qc);
    final DbOptions options = toOptions(qc);

    if(input instanceof Bin) {
      // store binary resource
      putFile(data, path, ResourceType.BINARY, input, options, qc);
    } else {
      // directories and archives replace all documents at and below the path
      final NewInput ni = toNewInput(input, path, qc);
      final boolean tree = ni.tree();
      if(!tree && ni.io != null && new DBOptions(options, qc, info).mainOptions().
          get(MainOptions.PARSER) == MainParser.RAW) {
        // raw parser: store file as binary resource
        final String target = (ni.path.isEmpty() ? "" : ni.path + '/') + ni.io.name();
        putFile(data, target, ResourceType.BINARY, ni.io, options, qc);
        return Empty.VALUE;
      }
      final IntList docs = tree ? data.resources.docs(path) : data.resources.docsAt(path);
      if(put(docs, tree ? 0 : data.resources.files(path), options)) {
        // store XML documents: replace existing document or add new ones
        final Updates updates = qc.updates();
        int d = 0;
        final Update update = docs.isEmpty() ?
          new DBAdd(data, options, true, qc, info, ni) :
          new ReplaceDoc(docs.get(d++), data, ni, options, qc, info);
        updates.add(update, qc);
        if(!tree) deleteFiles(data, path, null, qc);
        // delete spare documents
        final int ds = docs.size();
        for(; d < ds; d++) updates.add(new DeleteNode(docs.get(d), data, info), qc);
      }
    }
    return Empty.VALUE;
  }

  @Override
  protected Expr opt(final CompileContext cc) {
    arg(1).skipCopy();
    return this;
  }
}
