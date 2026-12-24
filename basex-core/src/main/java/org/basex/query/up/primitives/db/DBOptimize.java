package org.basex.query.up.primitives.db;

import static org.basex.query.QueryError.*;

import java.io.*;
import java.util.*;

import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.data.*;
import org.basex.index.*;
import org.basex.query.*;
import org.basex.query.up.primitives.*;
import org.basex.util.*;
import org.basex.util.ft.*;
import org.basex.util.options.*;

/**
 * Update primitive for the optimize function.
 *
 * @author BaseX Team, BSD License
 * @author Dimitar Popov
 */
public final class DBOptimize extends DBUpdate {
  /** Main options. */
  private final MainOptions options;
  /** Query context. */
  private final QueryContext qc;
  /** Flag to optimize all database structures. */
  private boolean all;

  /**
   * Constructor.
   * @param data data
   * @param all optimize all database structures flag
   * @param qopts query options
   * @param qc query context
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  public DBOptimize(final Data data, final boolean all, final Options qopts,
      final QueryContext qc, final InputInfo info) throws QueryException {

    super(UpdateType.DBOPTIMIZE, data, info);
    this.all = all;
    this.qc = qc;

    // create options, based on global defaults
    final DBOptions dbopts = new DBOptions(qopts, qc, info);
    final MetaData meta = data.meta;
    dbopts.assignIfAbsent(MainOptions.TEXTINDEX, meta.createtext);
    dbopts.assignIfAbsent(MainOptions.ATTRINDEX, meta.createattr);
    dbopts.assignIfAbsent(MainOptions.TOKENINDEX, meta.createtoken);
    dbopts.assignIfAbsent(MainOptions.FTINDEX, meta.createft);
    dbopts.assignIfAbsent(MainOptions.THESINDEX, meta.createthes);
    dbopts.assignIfAbsent(MainOptions.TEXTINCLUDE, meta.textinclude);
    dbopts.assignIfAbsent(MainOptions.ATTRINCLUDE, meta.attrinclude);
    dbopts.assignIfAbsent(MainOptions.TOKENINCLUDE, meta.tokeninclude);
    dbopts.assignIfAbsent(MainOptions.FTINCLUDE, meta.ftinclude);
    dbopts.assignIfAbsent(MainOptions.FTMIXED, meta.ftmixed);
    dbopts.assignIfAbsent(MainOptions.STEMMING, meta.stemming);
    dbopts.assignIfAbsent(MainOptions.CASESENS, meta.casesens);
    dbopts.assignIfAbsent(MainOptions.DIACRITICS, meta.diacritics);
    dbopts.assignIfAbsent(MainOptions.LANGUAGE, meta.language().toString());
    dbopts.assignIfAbsent(MainOptions.STOPWORDS, meta.stopwords);
    dbopts.assignIfAbsent(MainOptions.UPDINDEX, meta.updindex);
    dbopts.assignIfAbsent(MainOptions.AUTOOPTIMIZE, meta.autooptimize);
    dbopts.assignIfAbsent(MainOptions.MAXCATS, meta.maxcats);
    dbopts.assignIfAbsent(MainOptions.MAXLEN, meta.maxlen);
    options = dbopts.indexingOptions(data);
  }

  @Override
  public void prepare() throws QueryException {
    // check if database can be optimized before options are assigned
    if(data.inMemory() && (all || options.get(MainOptions.FTINDEX)))
      throw UPDBERROR_X.get(info, Text.NO_MAINMEM);
    final String name = data.meta.name;
    if(all && qc.context.datas.pins(name) > 1)
      throw UPDBERROR_X.get(info, Util.info(Text.DB_PINNED_X, name));
  }

  @Override
  public void apply() throws QueryException {
    // check which options have changed
    final int maxlen = options.get(MainOptions.MAXLEN);
    final String textinclude = options.get(MainOptions.TEXTINCLUDE);
    final String attrinclude = options.get(MainOptions.ATTRINCLUDE);
    final String tokeninclude = options.get(MainOptions.TOKENINCLUDE);
    final String ftinclude = options.get(MainOptions.FTINCLUDE);
    final boolean ftmixed = options.get(MainOptions.FTMIXED);
    final boolean stemming = options.get(MainOptions.STEMMING);
    final boolean casesens = options.get(MainOptions.CASESENS);
    final boolean diacritics = options.get(MainOptions.DIACRITICS);
    final Language language = Language.get(options);
    final String stopwords = options.get(MainOptions.STOPWORDS);

    final MetaData meta = data.meta;
    final boolean rebuild = maxlen != meta.maxlen;
    final EnumSet<IndexType> enforce = EnumSet.noneOf(IndexType.class);
    if(!meta.textinclude.equals(textinclude) || rebuild) enforce.add(IndexType.TEXT);
    if(!meta.attrinclude.equals(attrinclude) || rebuild) enforce.add(IndexType.ATTRIBUTE);
    if(!meta.tokeninclude.equals(tokeninclude)) enforce.add(IndexType.TOKEN);
    if(!meta.ftinclude.equals(ftinclude) || rebuild || ftmixed != meta.ftmixed ||
        stemming != meta.stemming || casesens != meta.casesens ||
        diacritics != meta.diacritics || !language.equals(meta.language()) ||
        !stopwords.equals(meta.stopwords)) enforce.add(IndexType.FULLTEXT);

    // assign options to meta data
    meta.createtext = options.get(MainOptions.TEXTINDEX);
    meta.createattr = options.get(MainOptions.ATTRINDEX);
    meta.createtoken = options.get(MainOptions.TOKENINDEX);
    meta.createft = options.get(MainOptions.FTINDEX);
    meta.createthes = options.get(MainOptions.THESINDEX);
    meta.maxcats = options.get(MainOptions.MAXCATS);
    meta.updindex = options.get(MainOptions.UPDINDEX);
    meta.autooptimize = options.get(MainOptions.AUTOOPTIMIZE);
    meta.textinclude = textinclude;
    meta.attrinclude = attrinclude;
    meta.tokeninclude = tokeninclude;
    meta.maxlen = maxlen;
    meta.ftinclude = ftinclude;
    meta.ftmixed = ftmixed;
    meta.stemming   = stemming;
    meta.casesens   = casesens;
    meta.diacritics = diacritics;
    meta.language(language);
    meta.stopwords  = stopwords;

    try {
      if(all) OptimizeAll.optimizeAll(data, qc.context, options, null);
      else Optimize.optimize(data, enforce, null);
    } catch(final IOException ex) {
      throw UPDBERROR_X.get(info, ex);
    }

    // remove old database reference
    if(all) qc.resources.remove(meta.name, qc);
  }

  @Override
  public void merge(final Update update) {
    all |= ((DBOptimize) update).all;
  }

  @Override
  public int size() {
    return 1;
  }
}
