package org.basex.query.up.primitives;

import static org.basex.query.QueryError.*;
import static org.basex.util.Token.*;

import java.io.*;
import java.util.*;
import java.util.List;
import java.util.function.*;

import org.basex.build.*;
import org.basex.core.*;
import org.basex.data.*;
import org.basex.index.resource.*;
import org.basex.io.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.up.*;
import org.basex.query.up.primitives.db.*;
import org.basex.query.value.node.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * Contains helper methods for adding documents.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DBNew {
  /** Inputs to be added. */
  public final List<NewInput> inputs;
  /** Data clip with the new documents (can be {@code null}). */
  public DataClip clip;

  /** Query context. */
  private final QueryContext qc;
  /** Input info (can be {@code null}). */
  private final InputInfo info;
  /** Main options for all inputs to be added. */
  private final List<MainOptions> options;

  /**
   * Constructor.
   * @param qc query context
   * @param opts main options
   * @param info input info (can be {@code null})
   * @param inputs list of inputs
   */
  public DBNew(final QueryContext qc, final MainOptions opts, final InputInfo info,
      final NewInput... inputs) {

    this.qc = qc;
    this.info = info;

    final int il = inputs.length;
    this.inputs = new ArrayList<>(il);
    options = new ArrayList<>(il);
    for(final NewInput input : inputs) {
      this.inputs.add(input);
      options.add(opts);
    }
  }

  /**
   * Merges updates.
   * @param add inputs to be added
   */
  public void merge(final DBNew add) {
    inputs.addAll(add.inputs);
    options.addAll(add.options);
  }

  /**
   * Inserts all documents to be added to a temporary database.
   * @param name name of database
   * @param target target database (can be {@code null})
   * @throws QueryException query exception
   */
  public void prepare(final String name, final Data target) throws QueryException {
    if(inputs.isEmpty()) return;
    try {
      // temporary instance will be dropped when the updates have been applied or have failed
      final Data data = build(name, target);
      clip = new DataClip(data).context(qc.context);
      qc.updates().register(clip);
      // reject conflicting paths before files are written
      final FilePaths paths = new FilePaths(data);
      for(final NewInput input : inputs) {
        if(input.type == ResourceType.XML) continue;
        final IOFile file = data.meta.file(input.path, input.type);
        paths.store(file, info);
        if(file.exists() || target != null && target.meta.file(input.path, input.type).exists())
          throw DB_CONFLICT5_X.get(info, input.path);
      }
      paths.check();
      for(final NewInput input : inputs) {
        if(input.type != ResourceType.XML) DBPut.write(data.meta.file(input.path, input.type),
          input.type, input.value != null ? input.value : input.io, info);
      }
    } catch(final IOException ex) {
      throw UPDBERROR_X.get(info, ex);
    } finally {
      options.clear();
      inputs.clear();
    }
  }

  /**
   * Adds the binary and value resources of the temporary database to the files to be created.
   * @param target target database
   * @param paths file paths
   * @param replace checks if an existing file with the specified database path can be replaced
   * @throws QueryException query exception
   */
  public void paths(final Data target, final FilePaths paths, final Predicate<String> replace)
      throws QueryException {
    for(final ResourceType type : Resources.BINARIES) {
      final IOFile dir = clip.data.meta.dir(type), root = target.meta.dir(type);
      for(final String path : clip.data.resources.paths("", type)) {
        final IOFile file = type.filePath(root, path);
        paths.move(type.filePath(dir, path), file, info);
        if(file.exists() && !replace.test(path)) throw DB_CONFLICT5_X.get(info, path);
      }
    }
  }

  /**
   * Creates a temporary database instance with the contents of all inputs.
   * @param name name of database
   * @param target target database (can be {@code null})
   * @return database
   * @throws IOException I/O exception
   */
  private Data build(final String name, final Data target) throws IOException {
    // binary and value resources, and raw files, require an on-disk instance
    final boolean files = target == null || !target.inMemory();
    boolean disk = false;
    final List<Parser> parsers = new ArrayList<>();
    final int is = inputs.size();
    for(int i = 0; i < is; i++) {
      final NewInput input = inputs.get(i);
      final MainOptions mopts = options.get(i);
      if(input.type != ResourceType.XML) {
        disk = true;
      } else if(input.node != null) {
        parsers.add(new NodeParser(input, mopts));
      } else {
        final DirParser parser = new DirParser(input.io, mopts);
        parsers.add(parser.target(input.path));
        disk |= files && parser.raw();
      }
    }

    final MainOptions mopts = options.getFirst();
    final Parser parser = parsers.isEmpty() ? Parser.emptyParser(mopts) :
      parsers.size() == 1 ? parsers.getFirst() : new MultiParser(parsers);
    final StaticOptions sopts = qc.context.soptions;
    final Builder builder;
    if(disk) {
      final String dbName = sopts.createTempDb(name);
      builder = new DiskBuilder(dbName, parser, sopts, mopts);
      builder.binariesDir(sopts.dbPath(dbName));
    } else {
      // main memory mode: never write to disk
      builder = mopts.get(MainOptions.MAINMEM) ? new MemBuilder(name, parser) :
        new SpillBuilder(name, parser, sopts);
    }
    try {
      return qc.pushJob(builder).build();
    } finally {
      qc.popJob();
    }
  }

  /**
   * Returns the node of an input, or a document node that wraps it.
   * @param input new input
   * @return document node
   */
  private static XNode doc(final NewInput input) {
    final XNode node = input.node;
    return node.kind() == Kind.DOCUMENT ? node :
      FDoc.build(token(input.path)).node(node).finish();
  }

  /**
   * Parser for node inputs.
   */
  private static final class NodeParser extends Parser {
    /** Input. */
    private final NewInput input;

    /**
     * Constructor.
     * @param input new input
     * @param mopts main options
     */
    NodeParser(final NewInput input, final MainOptions mopts) {
      super((IO) null, mopts);
      this.input = input;
    }

    @Override
    public void parse(final Builder build) throws IOException {
      new BuilderSerializer(build) {
        @Override
        protected void openDoc(final byte[] name) throws IOException {
          super.openDoc(token(input.path));
        }
      }.serialize(doc(input));
    }
  }
}
