package org.basex.query.func.db;

import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.core.users.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.iter.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DbBackups extends BackupFn {
  @Override
  public Iter iter(final QueryContext qc) throws QueryException {
    final String name = toStringOrNull(arg(0), qc);
    if(name != null && !name.isEmpty()) toName(Str.get(name), qc);

    final Context ctx = qc.context;
    final StringList backups = new StringList();
    for(final String backup : name == null ? ctx.databases.backups() :
      ctx.databases.backups(name)) {
      if(Databases.permitted(qc.user(), Perm.READ, backup)) backups.add(backup);
    }
    return new BasicIter<FNode>(backups.size()) {
      final IOFile dbpath = ctx.soptions.dbPath();

      @Override
      public FNode get(final long i) {
        final String backup = backups.get((int) i), db = Databases.name(backup);
        final FBuilder elem = FElem.build(Q_BACKUP).text(backup);
        if(!db.isEmpty()) elem.attr(Q_DATABASE, db);
        elem.attr(Q_DATE, Dtm.get(DateTime.parse(Databases.date(backup))).string(info));
        elem.attr(Q_SIZE, new IOFile(dbpath, backup + IO.ZIPSUFFIX).length());
        final String comment = ShowBackups.comment(backup, ctx);
        if(!comment.isEmpty()) elem.attr(Q_COMMENT, comment);
        return elem.finish();
      }
    };
  }
}
