package org.basex.query.func.file;

import java.io.*;

import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.value.item.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FilePathToUri extends StandardFunc {
  @Override
  public Uri value(final QueryContext qc) throws QueryException {
    final File file = toPath(arg(0), qc).toFile();
    return Uri.get(new IOFile(file, file.isDirectory() ? "/" : "").url());
  }
}
