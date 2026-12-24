package org.basex.query.func.file;

import static org.basex.query.QueryError.*;

import java.io.*;
import java.math.*;
import java.nio.file.*;

import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FileReadBinary extends FileFn {
  @Override
  public Value eval(final QueryContext qc) throws QueryException, IOException {
    final Path path = toPath(arg(0), qc);
    final Long offset = toLongOrNull(arg(1), qc);
    final Long length = toLongOrNull(arg(2), qc);
    checkReadable(path);

    // read full file
    final long off = offset != null ? offset : 0;
    if(off == 0 && length == null) {
      return new B64IOLazy(new IOFile(path), FILE_IO_ERROR_X);
    }

    // read chunk
    try(RandomAccessFile raf = new IOFile(path).randomAccess(false)) {
      final long dlen = raf.length(), len = length != null ? length : dlen - off;
      if(off < 0 || off > dlen || len < 0 || len > dlen - off) {
        throw FILE_OUT_OF_RANGE_X_X.get(info, off,
            BigInteger.valueOf(off).add(BigInteger.valueOf(len)));
      }
      final byte[] bytes = new byte[Array.checkCapacity(len)];
      raf.seek(off);
      raf.readFully(bytes);
      return B64.get(bytes);
    }
  }
}
