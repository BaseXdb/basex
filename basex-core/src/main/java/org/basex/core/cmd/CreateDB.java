package org.basex.core.cmd;

import static org.basex.core.Text.*;

import java.io.*;

import org.basex.build.*;
import org.basex.core.*;
import org.basex.core.jobs.*;
import org.basex.core.locks.*;
import org.basex.core.parse.*;
import org.basex.core.parse.Commands.Cmd;
import org.basex.core.parse.Commands.CmdCreate;
import org.basex.core.users.*;
import org.basex.data.*;
import org.basex.index.*;
import org.basex.io.*;
import org.basex.util.*;

/**
 * Evaluates the 'create db' command and creates a new database.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CreateDB extends ACreate {
  /**
   * Default constructor.
   * Input can be set via {@link #setInput(InputStream)}.
   * @param name name of database
   */
  public CreateDB(final String name) {
    this(name, null);
  }

  /**
   * Constructor, specifying an initial database input.
   * @param name name of database
   * @param input input reference (local/remote file path or XML string; can be {@code null})
   */
  public CreateDB(final String name, final String input) {
    super(name, input);
  }

  @Override
  protected boolean run() {
    final String name = args[0];
    if(!Databases.validName(name)) return error(NAME_INVALID_X, name);
    // check local permissions
    if(!create(name)) return error(PERM_REQUIRED_X, Perm.ADMIN);

    // choose parser and input
    IO source;
    try {
      source = sourceToIO(name);
      if(in != null) {
        final PushbackInputStream pi = new PushbackInputStream(source.inputStream());
        final int b = pi.read();
        if(b == -1) {
          source = null;
        } else {
          pi.unread(b);
          source = new IOStream(pi, source.name());
        }
      }
    } catch(final IOException ex) {
      return error(ex);
    }

    // create parser instance
    if(source != null && !source.exists()) return error(RES_NOT_FOUND_X, source);
    final Parser parser = source != null ? new DirParser(source, options) :
      Parser.emptyParser(options);

    try {
      // close open database
      Close.close(context);

      final Data data;
      if(options.get(MainOptions.MAINMEM)) {
        // create main memory instance
        try {
          data = pushJob(new MemBuilder(name, parser)).build();
        } finally {
          popJob();
        }
        context.openDB(data);
        context.datas.pin(data);
      } else {
        if(context.pinned(name)) return error(DB_PINNED_X, name);
        // check options before an existing database is dropped
        IndexBuilder.check(options, null);
        if(!DropDB.drop(name, soptions)) return error(DB_NOT_DROPPED_X, name);

        // create disk-based instance
        final DiskBuilder builder = new DiskBuilder(name, parser, soptions, options);
        builder.binariesDir(soptions.dbPath(name));
        pushJob(builder);
        try {
          builder.build().close();
        } finally {
          popJob();
        }

        // second step: open database and create index structures
        final Open open = new Open(name);
        if(!open.run(context)) return error(open.info());

        data = context.data();
      }

      if(!update(data, () -> {
        CreateIndex.create(data, this);
        return info(parser.info() + DB_CREATED_X_X, name, jc().performance);
      })) {
        // remove incompletely created database
        Close.close(context);
        DropDB.drop(data, soptions);
        return false;
      }
      return true;
    } catch(final JobException ex) {
      throw ex;
    } catch(final IOException ex) {
      return error(ex);
    } catch(final Exception ex) {
      // known exceptions:
      // - IllegalArgumentException (UTF8, zip files)
      Util.stack(ex);
      return error(NOT_PARSED_X, parser.source());
    }
  }

  @Override
  public void addLocks() {
    final Locks locks = jc().locks;
    locks.reads.add(Locking.CONTEXT);
    locks.writes.add(args[0]);
  }

  /**
   * Returns a database instance from the specified parser.
   * @param name name of the database
   * @param parser input parser
   * @param ctx database context
   * @param options main options
   * @return new database instance
   * @throws IOException I/O exception
   */
  public static Data create(final String name, final Parser parser, final Context ctx,
      final MainOptions options) throws IOException {
    return create(name, parser, ctx, options, options.get(MainOptions.MAINMEM));
  }

  /**
   * Creates a new database instance, using the specified parser.
   * @param name name of the database
   * @param parser input parser
   * @param ctx database context
   * @param options main options
   * @param mainmem create main-memory instance
   * @return new database instance
   * @throws IOException I/O exception
   */
  public static Data create(final String name, final Parser parser, final Context ctx,
      final MainOptions options, final boolean mainmem) throws IOException {

    // check permissions
    if(!ctx.user().has(Perm.ADMIN)) throw new BaseXException(PERM_REQUIRED_X, Perm.ADMIN);

    // main-memory instances are not shared and can be created in parallel
    if(mainmem) return index(MemBuilder.build(name, parser), ctx);
    synchronized(CreateDB.class) {
      // database is currently locked by another job
      if(ctx.pinned(name)) throw new BaseXException(DB_PINNED_X, name);
      if(!DropDB.drop(name, ctx.soptions)) throw new BaseXException(DB_NOT_DROPPED_X, name);
      new DiskBuilder(name, parser, ctx.soptions, options).build().close();
      return index(Open.open(name, ctx, options, true, true), ctx);
    }
  }

  /**
   * Creates the indexes of a new database instance.
   * @param data data reference
   * @param ctx database context
   * @return data reference
   * @throws IOException I/O exception
   */
  private static Data index(final Data data, final Context ctx) throws IOException {
    try {
      CreateIndex.create(data, null);
    } catch(final IOException ex) {
      // remove incompletely created database
      Close.close(data, ctx);
      DropDB.drop(data, ctx.soptions);
      throw ex;
    }
    return data;
  }

  @Override
  public void build(final CmdBuilder cb) {
    cb.init(Cmd.CREATE + " " + CmdCreate.DB).arg(0).add(1);
  }
}
