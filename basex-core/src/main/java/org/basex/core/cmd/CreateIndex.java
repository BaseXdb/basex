package org.basex.core.cmd;

import static org.basex.core.Text.*;

import java.io.*;

import org.basex.core.*;
import org.basex.core.parse.*;
import org.basex.core.parse.Commands.*;
import org.basex.core.users.*;
import org.basex.data.*;
import org.basex.index.*;
import org.basex.util.ft.*;

/**
 * Evaluates the 'create index' command and creates a new index.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CreateIndex extends ACreate {
  /**
   * Default constructor.
   * @param type index type, defined in {@link CmdIndex} (can be {@code null})
   */
  public CreateIndex(final Object type) {
    super(Perm.WRITE, true, type != null ? type.toString() : null);
  }

  @Override
  protected boolean run() {
    final Data data = context.data();
    final CmdIndex ci = getOption(CmdIndex.class);
    if(ci == null) return error(UNKNOWN_CMD_X, this);
    final IndexType type = IndexType.valueOf(ci.name());
    if(type == IndexType.FULLTEXT && data.inMemory()) return error(NO_MAINMEM);

    return update(data, () -> {
      // explicit creation: stopword file will be read again
      IndexBuilder.check(type, options, null);

      final MetaData meta = data.meta;
      if(type == IndexType.FULLTEXT) {
        meta.ftmixed = options.get(MainOptions.FTMIXED);
        meta.stemming = options.get(MainOptions.STEMMING);
        meta.casesens = options.get(MainOptions.CASESENS);
        meta.diacritics = options.get(MainOptions.DIACRITICS);
        meta.language(Language.get(options));
        meta.stopwords = options.get(MainOptions.STOPWORDS);
        StopWords.reset(data);
      }
      meta.create(type, true);
      meta.names(type, options);
      create(type, data, this);
      return info(INDEX_CREATED_X_X, type, jc().performance);
    });
  }

  @Override
  public void build(final CmdBuilder cb) {
    cb.init(Cmd.CREATE + " " + CmdCreate.INDEX).args();
  }

  /**
   * Builds the index structures.
   * @param data data reference
   * @param cmd calling command
   * @throws IOException I/O exception
   */
  static void create(final Data data, final ACreate cmd) throws IOException {
    for(final IndexType type : IndexType.VALUE_INDEXES) {
      if(data.meta.create(type)) create(type, data, cmd);
    }
    if(data.meta.createthes && data instanceof final DiskData dd) dd.thesIndex(true);
  }

  /**
   * Builds the specified index.
   * @param type index to be built
   * @param data data reference
   * @param cmd calling command
   * @throws IOException I/O exception
   */
  static void create(final IndexType type, final Data data, final ACreate cmd) throws IOException {
    DropIndex.drop(type, data);
    data.createIndex(type, cmd);
    data.meta.index(type, true);
    data.meta.optimized.add(type);
  }
}
