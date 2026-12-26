package org.basex.query.up.primitives.db;

import static org.basex.query.QueryError.*;
import static org.basex.util.Token.*;

import java.io.*;

import org.basex.core.*;
import org.basex.data.*;
import org.basex.index.resource.*;
import org.basex.io.*;
import org.basex.io.out.DataOutput;
import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.up.*;
import org.basex.query.up.primitives.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Update primitive for the {@link Function#_DB_PUT_BINARY} and {@link Function#_DB_PUT_VALUE}
 * functions.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DBPut extends DBUpdate {
  /** Resource type (binary or value). */
  private final ResourceType rt;
  /** Sources to be stored, keyed by target path. */
  private final TokenObjectMap<Object> paths = new TokenObjectMap<>();

  /**
   * Constructor.
   * @param data data
   * @param rt resource type (binary or value)
   * @param source source to be stored (value, or {@link IO} reference to a binary)
   * @param path target path
   * @param info input info (can be {@code null})
   */
  public DBPut(final Data data, final ResourceType rt, final Object source, final String path,
      final InputInfo info) {
    super(rt == ResourceType.BINARY ? UpdateType.DBPUTBINARY : UpdateType.DBPUT, data, info);
    this.rt = rt;
    paths.put(token(path), source);
  }

  @Override
  public void paths(final FilePaths files) throws QueryException {
    for(final byte[] path : paths) files.store(data.meta.file(string(path), rt), info);
  }

  @Override
  public void apply() throws QueryException {
    for(final byte[] path : paths) {
      try {
        write(data.meta.file(string(path), rt), rt, paths.get(path), info);
      } catch(final IOException ex) {
        throw UPDBPUT_X.get(info, path).cause(ex);
      }
    }
  }

  /**
   * Writes a binary or value resource.
   * @param file target file
   * @param rt resource type (binary or value)
   * @param source source to be stored (value, or {@link IO} reference to a binary)
   * @param info input info (can be {@code null})
   * @throws IOException I/O exception
   * @throws QueryException query exception
   */
  public static void write(final IOFile file, final ResourceType rt, final Object source,
      final InputInfo info) throws IOException, QueryException {
    if(rt == ResourceType.BINARY) {
      try(InputStream is = source instanceof final Bin bin ? bin.input(info) :
          ((IO) source).inputStream()) {
        file.write(is);
      }
    } else {
      try(DataOutput out = new DataOutput(file)) {
        Stores.write(out, (Value) source, info);
      }
    }
  }

  @Override
  public void merge(final Update update) throws QueryException {
    final TokenObjectMap<Object> put = ((DBPut) update).paths;
    for(final byte[] path : put) {
      if(paths.contains(path)) throw DB_CONFLICT5_X.get(info, path);
      paths.put(path, put.get(path));
    }
  }

  @Override
  public int size() {
    return paths.size();
  }
}
