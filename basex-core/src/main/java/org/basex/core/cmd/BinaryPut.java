package org.basex.core.cmd;

import static org.basex.core.Text.*;

import java.io.*;
import java.nio.charset.*;

import org.basex.core.*;
import org.basex.core.parse.*;
import org.basex.core.parse.Commands.*;
import org.basex.core.users.*;
import org.basex.data.*;
import org.basex.index.resource.*;
import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.io.out.*;
import org.basex.query.up.atomic.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.xml.sax.*;

/**
 * Evaluates the 'binary put' command and stores binary resources in the database.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class BinaryPut extends ACreate {
  /**
   * Constructor, specifying a target path.
   * The input needs to be set via {@link #setInput(InputStream)}.
   * @param path target path
   */
  public BinaryPut(final String path) {
    this(path, null);
  }

  /**
   * Constructor, specifying a target path and an input.
   * @param path target path (can be {@code null})
   * @param input input file
   */
  public BinaryPut(final String path, final String input) {
    super(Perm.WRITE, true, path == null ? "" : path, input);
  }

  @Override
  protected boolean run() {
    String path = MetaData.normPath(args[0]);
    if(path == null) return error(PATH_INVALID_X, args[0]);

    if(in == null) {
      final IO io = IO.get(args[1]);
      if(denied(io)) return error(PERM_REQUIRED_X, Perm.ADMIN);
      if(!io.exists() || io.isDir()) return error(RES_NOT_FOUND_X, io);
      in = io.inputSource();
      // set/add name of document
      if((path.isEmpty() || Strings.endsWith(path, '/')) && !(io instanceof IOContent)) {
        path += io.name();
      }
    }

    final Data data = context.data();
    if(data.inMemory()) return error(NO_MAINMEM);
    if(path.isEmpty() || Strings.endsWith(path, '/')) return error(PATH_INVALID_X, args[0]);

    final String pth = path;
    return update(data, () -> put(data, pth));
  }

  /**
   * Puts a binary resource in the specified database.
   * @param data database
   * @param path target path
   * @return success flag
   * @throws IOException I/O exception
   */
  private boolean put(final Data data, final String path) throws IOException {
    final IOFile bin = data.meta.file(path, ResourceType.BINARY);
    if(bin.isDir()) return error(PATH_IS_DIR_X, path);

    final IntList docs = data.resources.docsAt(path);
    if(options.get(MainOptions.REPLACE) || docs.isEmpty() && data.resources.files(path) == 0) {
      // read input before existing resources are deleted
      final IOFile tmp = data.meta.dir(ResourceType.BINARY).tmp();
      try {
        put(in, tmp);

        // delete XML documents
        final AtomicUpdateCache auc = new AtomicUpdateCache(data);
        final int ds = docs.size();
        for(int d = 0; d < ds; d++) auc.addDelete(docs.get(d));
        auc.execute(false);

        tmp.moveTo(bin, true);
      } finally {
        tmp.delete();
      }
      data.resources.delete(path, ResourceType.VALUE);
    }
    return info(QUERY_EXECUTED_X_X, "", jc().performance);
  }

  /**
   * Writes the specified source to the specified file.
   * @param in input source
   * @param file target file
   * @throws IOException I/O exception
   */
  public static void put(final InputSource in, final IOFile file) throws IOException {
    try(PrintOutput po = new PrintOutput(file)) {
      final Reader r = in.getCharacterStream();
      final InputStream is = in.getByteStream();
      final String id = in.getSystemId();
      if(r != null) {
        final Writer w = new OutputStreamWriter(po, StandardCharsets.UTF_8);
        r.transferTo(w);
        w.flush();
      } else if(is != null) {
        is.transferTo(po);
      } else if(id != null) {
        try(BufferInput bi = BufferInput.get(IO.get(id))) {
          bi.transferTo(po);
        }
      }
    }
  }

  @Override
  public void build(final CmdBuilder cb) {
    cb.init(Cmd.BINARY + " " + CmdBinary.PUT).arg(S_TO, 0).add(1);
  }
}
