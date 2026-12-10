package org.basex.util.ft;

import static org.basex.core.Text.*;
import static org.basex.data.DataText.*;

import java.io.*;
import java.util.*;

import org.basex.core.*;
import org.basex.data.*;
import org.basex.io.*;
import org.basex.io.in.DataInput;
import org.basex.io.out.DataOutput;
import org.basex.query.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * Stop words for full-text requests.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class StopWords {
  /** Tokens. */
  private final TokenSet set = new TokenSet();
  /** Operations that are applied when the stop words are resolved (can be {@code null}). */
  private ArrayList<Pending> pending;
  /** Indicates if the stop words of the database are added first. */
  private boolean defaults;
  /** Unresolved stop words with requested database defaults (can be {@code null}). */
  private StopWords template;

  /**
   * Default constructor.
   */
  public StopWords() { }

  /**
   * Constructor, reading a stopword file and storing the stopwords in the database.
   * @param data data reference
   * @param file stopwords file (can be empty string)
   * @throws IOException I/O exception
   */
  private StopWords(final Data data, final String file) throws IOException {
    if(!file.isEmpty()) read(IO.get(file), false);
    try(DataOutput out = new DataOutput(data.meta.dbFile(DATASWL))) {
      set.write(out);
    }
    data.meta.swsource = file;
    data.meta.dirty = true;
  }

  /**
   * Returns the stopwords for building a full-text index, reading the stopword file if necessary.
   * @param data data reference
   * @return stop words
   * @throws IOException I/O exception
   */
  public static StopWords build(final Data data) throws IOException {
    final String path = data.meta.stopwords;
    return stored(data, path) ? get(data) : new StopWords(data, path);
  }

  /**
   * Raises an error if the stopword file for building a full-text index does not exist.
   * @param data existing database (can be {@code null})
   * @param path path to stopword file
   * @throws BaseXException database exception
   */
  public static void check(final Data data, final String path) throws BaseXException {
    if(!path.isEmpty() && !stored(data, path) && !IO.get(path).exists()) {
      throw new BaseXException(RES_NOT_FOUND_X, path);
    }
  }

  /**
   * Copies the stored stopwords to a new database if they were read from its stopword file.
   * @param source source database
   * @param target target database
   * @throws IOException I/O exception
   */
  public static void copy(final Data source, final Data target) throws IOException {
    if(stored(source, target.meta.stopwords)) {
      source.meta.dbFile(DATASWL).copyTo(target.meta.dbFile(DATASWL));
      target.meta.swsource = source.meta.swsource;
    }
  }

  /**
   * Discards the source of the stored stopwords, enforcing that the stopword file is read again.
   * @param data data reference
   */
  public static void reset(final Data data) {
    data.meta.swsource = null;
  }

  /**
   * Checks if the stored stopwords of a database were read from the specified file.
   * @param data data reference (can be {@code null})
   * @param path path to stopword file
   * @return result of check
   */
  private static boolean stored(final Data data, final String path) {
    return data != null && !data.inMemory() && path.equals(data.meta.swsource) &&
        data.meta.dbFile(DATASWL).exists();
  }

  /**
   * Returns the stop words of a database.
   * @param data data reference
   * @return stop words
   */
  public static StopWords get(final Data data) {
    final StopWords sw = new StopWords();
    final String path = data.meta.stopwords;
    if(path.isEmpty()) return sw;

    final IOFile file = data.meta.dbFile(DATASWL);
    try {
      if(data.inMemory()) {
        sw.read(IO.get(path), false);
      } else if(file.exists()) {
        try(DataInput in = new DataInput(file)) {
          sw.set.read(in);
        }
      }
    } catch(final IOException ex) {
      Util.debug(ex);
    }
    return sw;
  }

  /**
   * Requests the stop words of the database, which are added when the stop words are resolved.
   */
  public void requestDefaults() {
    defaults = true;
    if(pending == null) pending = new ArrayList<>();
  }

  /**
   * Reads a stop words file.
   * @param file file reference
   * @param exclude exclude stop words
   * @throws IOException I/O exception
   */
  public void read(final IO file, final boolean exclude) throws IOException {
    for(final String term : file.readString().trim().split("\\s+")) {
      final byte[] token = Token.token(term);
      if(exclude) remove(token);
      else add(token);
    }
  }

  /**
   * Checks if the specified stopword exists.
   * @param token token to be looked up
   * @return result of check
   */
  public boolean contains(final byte[] token) {
    return !set.isEmpty() && set.contains(token);
  }

  /**
   * Returns the stop words, normalized like the query tokens.
   * @param opt full-text options
   * @return normalized stop words
   */
  public StopWords normalize(final FTOpt opt) {
    final StopWords sw = new StopWords();
    final FTLexer lexer = new FTLexer(opt);
    for(final byte[] word : set) {
      lexer.init(word);
      final byte[] first = lexer.hasNext() ? lexer.nextToken() : null;
      // words that are not tokenized to a single token are adopted unchanged
      sw.add(first != null && !lexer.hasNext() ? first : word);
    }
    return sw;
  }

  /**
   * Removes the specified stopword.
   * @param token token to be removed
   */
  public void remove(final byte[] token) {
    if(pending != null) pending.add(new Pending(token, null, null, true, null));
    else set.remove(token);
  }

  /**
   * Adds the specified stopword.
   * @param token token to be added
   */
  public void add(final byte[] token) {
    if(pending != null) pending.add(new Pending(token, null, null, false, null));
    else set.add(token);
  }

  /**
   * Adds a stop word file that will be read when the stop words are resolved.
   * @param file file reference
   * @param location location of the file
   * @param exclude exclude stop words
   * @param info input info (can be {@code null})
   */
  public void add(final IO file, final String location, final boolean exclude,
      final InputInfo info) {
    if(pending == null) pending = new ArrayList<>();
    pending.add(new Pending(null, file, location, exclude, info));
  }

  /**
   * Returns stop words with the database defaults and the contents of the stop word files.
   * @param qc query context
   * @param data database for default stop words (can be {@code null})
   * @return resolved stop words, or self reference if nothing needs to be resolved
   * @throws QueryException query exception
   */
  public StopWords resolve(final QueryContext qc, final Data data) throws QueryException {
    if(template != null) return template.resolve(qc, data);
    if(pending == null) return this;

    // stop words are resolved once per query and database
    final Data db = defaults ? data : null;
    return qc.resources.resolve(Arrays.asList(this, db), () -> {
      final StopWords sw = db != null ? get(db) : new StopWords();
      if(defaults) sw.template = this;
      for(final byte[] token : set) sw.add(token);
      for(final Pending op : pending) {
        if(op.file == null) {
          if(op.exclude) sw.remove(op.token);
          else sw.add(op.token);
        } else {
          QueryResources.checkAccess(op.file, op.location, qc, op.info);
          try {
            sw.read(op.file, op.exclude);
          } catch(final IOException ex) {
            throw QueryError.NOSTOPFILE_X.get(op.info, op.file).cause(ex);
          }
        }
      }
      return sw;
    });
  }

  /**
   * Operation that is applied when the stop words are resolved.
   * @param token stop word (can be {@code null})
   * @param file stop word file (can be {@code null})
   * @param location location of the file (can be {@code null})
   * @param exclude exclude stop words
   * @param info input info (can be {@code null})
   */
  private record Pending(byte[] token, IO file, String location, boolean exclude,
      InputInfo info) { }
}
