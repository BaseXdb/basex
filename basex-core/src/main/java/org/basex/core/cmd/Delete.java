package org.basex.core.cmd;

import static org.basex.core.Text.*;

import org.basex.core.users.*;
import org.basex.data.*;
import org.basex.index.resource.*;
import org.basex.io.*;
import org.basex.query.up.atomic.*;
import org.basex.util.list.*;

/**
 * Evaluates the 'delete' command and deletes resources from a database.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Delete extends ACreate {
  /**
   * Default constructor.
   * @param target target to delete
   */
  public Delete(final String target) {
    super(Perm.WRITE, true, target);
  }

  @Override
  protected boolean run() {
    final Data data = context.data();
    final String path = MetaData.normPath(args[0]);
    if(path == null) return error(PATH_INVALID_X, args[0]);

    final IntList docs = data.resources.docs(path);
    return update(data, () -> {
      // delete XML documents
      final AtomicUpdateCache auc = new AtomicUpdateCache(data);
      int size = docs.size();
      for(int d = 0; d < size; d++) auc.addDelete(docs.get(d));
      auc.execute(false);
      // delete binaries
      for(final ResourceType type : Resources.BINARIES) {
        size += binaries(data, path, type);
      }
      return info(RES_DELETED_X_X, size, jc().performance);
    });
  }

  /**
   * Deletes binary resources.
   * @param data data reference
   * @param path path to resources
   * @param type resource type
   * @return number of deleted files
   */
  static int binaries(final Data data, final String path, final ResourceType type) {
    final IOFile bin = data.meta.file(path, type);
    if(bin == null || !bin.exists()) return 0;
    final int size = bin.files();
    bin.delete();
    // discard directories that have been emptied
    bin.parent().deleteEmpty(data.meta.dir(type));
    return size;
  }
}
