package org.basex.query.expr.ft;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;
import static org.basex.query.parse.Keyword.*;
import static org.basex.util.ft.FTFlag.*;

import java.util.*;

import org.basex.data.*;
import org.basex.index.*;
import org.basex.index.query.*;
import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.*;
import org.basex.query.expr.index.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.util.ft.*;
import org.basex.query.util.index.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.ft.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * FTWords expression.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FTWords extends FTExpr {
  /** Search mode; default: {@link FTMode#ANY}. */
  final FTMode mode;
  /** Query expression. */
  Expr query;
  /** Minimum and maximum occurrences (can be {@code null}). */
  Expr[] occ;

  /** Simple evaluation. */
  boolean simple;
  /** Input database (can be {@code null}). */
  private IndexDb db;
  /** Pre-evaluated query tokens (can be {@code null}). */
  private TokenList inputs;
  /** Full-text options (can be {@code null}). */
  private FTOpt ftOpt;

  /**
   * Constructor for sequential evaluation.
   * @param info input info (can be {@code null})
   * @param query query expression
   * @param mode search mode
   * @param occ occurrences
   */
  public FTWords(final InputInfo info, final Expr query, final FTMode mode, final Expr[] occ) {
    super(info);
    this.query = query;
    this.mode = mode;
    this.occ = occ;
  }

  /**
   * Constructor for index-based evaluation.
   * @param info input info (can be {@code null})
   * @param db index database
   * @param query query terms
   * @param mode search mode
   */
  public FTWords(final InputInfo info, final IndexDb db, final Value query, final FTMode mode) {
    super(info);
    this.db = db;
    this.query = query;
    this.mode = mode;
  }

  @Override
  public void checkUp() throws QueryException {
    checkNoUp(occ);
    checkNoUp(query);
  }

  @Override
  public FTWords compile(final CompileContext cc) throws QueryException {
    if(occ != null) {
      final int ol = occ.length;
      for(int o = 0; o < ol; o++) occ[o] = occ[o].compile(cc);
    }
    query = query.compile(cc);
    if(db != null) db.compile(cc);
    if(ftOpt == null) ftOpt = cc.ftOpt.copy().resolve(cc.qc, null);

    return optimize(cc);
  }

  @Override
  public FTWords optimize(final CompileContext cc) throws QueryException {
    optimize(cc.qc);
    if(occ != null) {
      final int ol = occ.length;
      for(int o = 0; o < ol; o++) occ[o] = occ[o].simplifyFor(Simplify.DATA, cc);
    }
    return this;
  }

  @Override
  void stopWords(final Data data, final QueryContext qc) throws QueryException {
    if(ftOpt != null) ftOpt = ftOpt.resolve(qc, data);
  }

  /**
   * Prepares query evaluation.
   * @param qc query context
   * @return self reference
   * @throws QueryException query exception
   */
  public FTWords optimize(final QueryContext qc) throws QueryException {
    // pre-evaluate tokens, choose fast evaluation for default search options
    if(query instanceof Value && inputs == null) {
      inputs = inputs(qc);
      simple = mode == FTMode.ANY && occ == null;
    }
    return this;
  }

  /**
   * Assigns full-text options.
   * @param opt full-text options
   * @return self reference
   */
  public FTWords ftOpt(final FTOpt opt) {
    ftOpt = opt;
    return this;
  }

  /**
   * Checks if the index access can be represented by the plain query string.
   * @return result of check
   */
  boolean plain() {
    return simple && ftOpt.th == null && !ftOpt.is(WC) && !ftOpt.is(FZ);
  }

  @Override
  public FTNode value(final QueryContext qc) throws QueryException {
    final FTTokenizer ftt = get(qc);
    if(ftt.pos == 0) ftt.pos = ++qc.ft.pos;
    ftt.matches.reset(ftt.pos);

    final int count = contains(qc, ftt);
    if(count == 0) ftt.matches.size(0);

    // scoring: include number of tokens for calculations
    return new FTNode(ftt.matches, count == 0 ? 0 : Scoring.word(count, qc.ft.lexer.count()));
  }

  @Override
  public FTIter iter(final QueryContext qc) throws QueryException {
    final Data data = db.data(qc, IndexType.FULLTEXT);
    // index access was enforced: match options could not be checked at compile time
    if(conflict(data.meta)) throw FT_INDEX_X.get(info, data.meta.name);
    return new FTIter() {
      FTIndexIterator ftiter;
      int length;

      @Override
      public FTNode next() throws QueryException {
        if(ftiter == null) {
          final FTTokenizer ftt = FTWords.this.get(qc);
          final FTLexer lexer = new FTLexer(ftOpt);

          // length of distinct tokens
          int len = 0;
          // loop through unique tokens
          for(final byte[] input : unique(inputs != null ? inputs : inputs(qc))) {
            lexer.init(input);
            if(!lexer.hasNext()) return null;
            while(lexer.hasNext()) len += lexer.nextToken().length;

            FTIndexIterator iter = iter(lexer.init(input), ftt, data, qc);
            // thesaurus: add the results of the terms that extend the query term
            if(ftOpt.th != null) {
              final ArrayList<FTIndexIterator> iters = new ArrayList<>();
              if(iter != null) iters.add(iter);
              for(final byte[] term : ftt.thesaurus(input)) {
                final FTIndexIterator ir = iter(lexer.init(term), ftt, data, qc);
                if(ir != null) iters.add(ir);
              }
              iter = iters.isEmpty() ? null : iters.size() == 1 ? iters.getFirst() :
                FTIndexIterator.union(iters.toArray(FTIndexIterator[]::new));
            }

            if(iter != null) {
              // create or combine iterator
              if(ftiter == null) {
                length = len;
                ftiter = iter;
              } else if(mode == FTMode.ALL || mode == FTMode.ALL_WORDS) {
                if(iter.size() == 0) return null;
                length += len;
                ftiter = FTIndexIterator.intersect(ftiter, iter, 0);
              } else {
                if(iter.size() == 0) continue;
                length = Math.max(len, length);
                ftiter = FTIndexIterator.union(ftiter, iter);
              }
            }
          }
        }
        return ftiter == null || !ftiter.more() ? null :
          new FTNode(ftiter.matches(), data, ftiter.pre(), length, ftiter.size());
      }
    };
  }

  /**
   * Returns an index iterator for the tokens of a query term.
   * @param lexer lexer, initialized with the query term
   * @param ftt full-text tokenizer
   * @param data data reference
   * @param qc query context
   * @return iterator, or {@code null} if the term has no tokens to be looked up
   */
  private FTIndexIterator iter(final FTLexer lexer, final FTTokenizer ftt, final Data data,
      final QueryContext qc) {
    final StopWords sw = ftt.sw;
    FTIndexIterator iter = null;
    int d = 0;
    while(lexer.hasNext()) {
      final byte[] token = lexer.nextToken();
      if(sw != null && sw.contains(token)) {
        ++d;
      } else {
        final FTIndexIterator ir = lexer.token().length > data.meta.maxlen ?
          scan(lexer, ftt, data) : (FTIndexIterator) data.iter(lexer);
        ir.pos(++qc.ft.pos);
        if(iter == null) {
          iter = ir;
        } else {
          iter = FTIndexIterator.intersect(iter, ir, ++d);
          d = 0;
        }
      }
    }
    return iter;
  }

  /**
   * Returns a scan-based index iterator.
   * @param lexer lexer, including the queried value
   * @param ftt full-text tokenizer
   * @param data data reference
   * @return node iterator
   */
  private FTIndexIterator scan(final FTLexer lexer, final FTTokenizer ftt, final Data data) {
    final FTLexer input = new FTLexer(ftOpt);
    // the token has already been normalized, and extended by thesaurus terms
    final FTTokens fttokens = new FTTokens();
    fttokens.add(new TokenList(1).add(lexer.token()));
    // with mixed content, the string values of the indexed elements are scanned
    final IndexNames names = data.meta.ftmixed ?
      new IndexNames(IndexType.FULLTEXT, data) : null;
    final int kind = names != null ? Data.ELEM : Data.TEXT;
    return new FTIndexIterator() {
      final int sz = data.nodes();
      int pre = -1, ps;

      @Override
      public int pre() {
        return pre;
      }
      @Override
      public boolean more() {
        while(++pre < sz) {
          if(data.kind(pre) != kind || names != null && !names.containsElement(pre)) continue;
          // atomized value of a text node is its own value
          input.init(data.atom(pre));
          ftt.matches = new FTMatches(ps);
          try {
            if(contains(fttokens, input, ftt) != 0) return true;
          } catch(final QueryException ex) {
            // ignore exceptions
            Util.debug(ex);
          }
        }
        return false;
      }
      @Override
      public FTMatches matches() {
        return ftt.matches;
      }
      @Override
      public void pos(final int p) {
        ps = p;
      }
      @Override
      public int size() {
        // worst case
        return Math.max(1, sz / 2);
      }
    };
  }

  /**
   * Returns all tokens of the query input.
   * @param qc query context
   * @return token list
   * @throws QueryException query exception
   */
  private TokenList inputs(final QueryContext qc) throws QueryException {
    final TokenList tl = new TokenList();
    final Iter iter = query.atomIter(qc, info);
    for(Item item; (item = qc.next(iter)) != null;) {
      // skip empty tokens if not all results are needed
      final byte[] token = toToken(item);
      if(token.length != 0 || mode == FTMode.ALL || mode == FTMode.ALL_WORDS) tl.add(token);
    }
    return tl;
  }

  /**
   * Evaluates the full-text match.
   * @param qc query context
   * @param ftt full-text tokenizer
   * @return number of tokens, used for scoring
   * @throws QueryException query exception
   */
  private int contains(final QueryContext qc, final FTTokenizer ftt) throws QueryException {
    ftt.first = true;
    final FTLexer lexer = qc.ft.lexer.copy(ftOpt);

    // use faster evaluation for default options
    int num = 0;
    if(simple) {
      for(final byte[] input : inputs) {
        final FTTokens tokens = ftt.cache(input);
        num = Math.max(num, contains(tokens, lexer, ftt) * tokens.firstSize());
      }
      return num;
    }

    // find and count all matches: occurrences are multiplied if all tokens must be found
    final boolean all = mode == FTMode.ALL || mode == FTMode.ALL_WORDS;
    long oc = 0;
    for(final byte[] input : unique(inputs(qc))) {
      final FTTokens tokens = ftt.cache(input);
      final int o = contains(tokens, lexer, ftt);
      if(all && o == 0) return 0;
      num = Math.max(num, o * tokens.firstSize());
      oc = all && oc != 0 ? oc > Long.MAX_VALUE / o ? Long.MAX_VALUE : oc * o : oc + o;
    }

    // check if occurrences are in valid range. if yes, return number of tokens
    final long mn = occ != null ? toLong(occ[0], qc) : 1;
    final long mx = occ != null ? toLong(occ[1], qc) : Long.MAX_VALUE;
    if(mn == 0 && oc == 0) ftt.matches = FTNot.not(ftt.matches);
    return oc >= mn && oc <= mx ? Math.max(1, num) : 0;
  }

  /**
   * Checks if the first token contains the second full-text term.
   * @param tokens cached query tokens
   * @param input input text
   * @param ftt full-text tokenizer
   * @return number of occurrences
   * @throws QueryException query exception
   */
  private int contains(final FTTokens tokens, final FTLexer input, final FTTokenizer ftt)
      throws QueryException {

    int count = 0;
    final FTMatches matches = ftt.matches;
    final boolean and = !ftt.first && (mode == FTMode.ALL || mode == FTMode.ALL_WORDS);
    final FTBitapSearch bs = new FTBitapSearch(input.init(), tokens, ftt.cmp);
    while(bs.hasNext()) {
      final int s = bs.next(), e = s + bs.size() - 1;
      if(and) matches.and(s, e);
      else matches.or(s, e);
      count++;
    }

    matches.pos++;
    ftt.first = false;
    return count;
  }

  /**
   * Caches and returns the unique query tokens for the given search mode.
   * @param tokens token list
   * @return token set
   */
  private TokenSet unique(final TokenList tokens) {
    // cache all query tokens in a set (duplicates are removed)
    final TokenSet ts = new TokenSet();
    switch(mode) {
      case ALL, ANY -> {
        for(final byte[] token : tokens) ts.add(token);
      }
      case ALL_WORDS, ANY_WORD -> {
        final FTOpt opt = ftOpt.copy();
        opt.set(ST, false);
        final FTLexer lexer = new FTLexer(opt);
        for(final byte[] token : tokens) {
          lexer.init(token);
          while(lexer.hasNext()) ts.add(lexer.nextToken());
        }
      }
      case PHRASE -> {
        final TokenBuilder tb = new TokenBuilder();
        for(final byte[] token : tokens) tb.add(token).add(' ');
        ts.add(tb.trim().finish());
      }
    }
    return ts;
  }

  /**
   * Returns a full-text tokenizer instance.
   * @param qc query context
   * @return tokenizer
   */
  private FTTokenizer get(final QueryContext qc) {
    return qc.exprCaches.get(this, () -> new FTTokenizer(ftOpt, qc, info));
  }

  @Override
  public boolean indexAccessible(final IndexInfo ii) throws QueryException {
    final FTOpt opt = ftOpt;
    final IndexDb idb = db;
    try {
      return accessible(ii);
    } finally {
      // the expression must not be modified if it is only checked
      if(ii.explain) {
        ftOpt = opt;
        db = idb;
        ii.cc.qc.exprCaches.remove(this);
      }
    }
  }

  /**
   * Checks if the full-text index can be accessed, and assigns the options of the database.
   * @param ii index info
   * @return result of check
   * @throws QueryException query exception
   */
  private boolean accessible(final IndexInfo ii) throws QueryException {
    /* if the following conditions yield true, the index is accessed:
     * - all query terms are statically available
     * - no FTTimes option is specified
     * - explicitly set case, diacritics and stemming match options do not
     *   conflict with index options. */
    final Data data = ii.db.data();
    if(occ != null) return false;
    if(data == null && !ii.enforce()) return ii.reject(IDXUNKNOWN);

    final boolean stopwords = data != null && !data.meta.stopwords.isEmpty();
    if(data != null) {
      /* index will be applied if no explicit match options have been set that
       * conflict with the index options. As a consequence, though, index-based
       * querying might yield other results than sequential scanning. */
      final MetaData md = data.meta;
      if(conflict(md)) return ii.reject(IDXOPTIONS);
      // too long tokens and stop words are not indexed, but may match
      if((ftOpt.is(WC) || ftOpt.is(FZ)) && (md.skipped.contains(IndexType.FULLTEXT) ||
          stopwords)) return false;
      // assign database options (options may be shared by copies of this expression)
      ftOpt = ftOpt.copy().assign(md);
    }

    // estimate costs if text is not known at compile time
    if(inputs == null) {
      // stop words cannot be checked
      if(ftOpt.sw != null || stopwords) return false;
      ii.costs = ii.enforce() ? IndexCosts.ENFORCE_DYNAMIC :
        IndexCosts.get(Math.max(2, data.nodes() / 30));
    } else {
      // summarize number of hits; break loop if no hits are expected
      ii.costs = IndexCosts.ZERO;
      final FTTokenizer ftt = get(ii.cc.qc);
      final StopWords sw = ftt.sw;
      final StopWords dbsw = stopwords ? StopWords.get(data).normalize(ftOpt) : null;
      final FTLexer lexer = new FTLexer(ftOpt);
      final TokenSet ts = new TokenSet();
      for(final byte[] input : unique(inputs)) {
        // thesaurus: include the terms that extend the query term
        final TokenList terms = new TokenList(1).add(input);
        if(ftOpt.th != null) terms.add(ftt.thesaurus(input));
        for(final byte[] term : terms) {
          lexer.init(term);
          boolean first = true, stop = false;
          while(lexer.hasNext()) {
            final byte[] token = lexer.nextToken();
            stop = sw != null && sw.contains(token);
            // stop words at the start of a term are not supported by the index
            if(stop && first) return false;
            // stop words of the database are not indexed
            if(!stop && dbsw != null && dbsw.contains(token)) return false;
            first = false;
            if(stop || !ts.add(token)) continue;

            // don't use index if token starts with a wildcard
            if(ftOpt.is(WC) && token[0] == '.') return false;
            // favor full-text index requests over exact queries
            final IndexCosts ic = IndexInfo.costs(data, lexer);
            if(ic == null) return false;
            final int r = ic.results();
            if(r != 0) ii.costs = IndexCosts.add(ii.costs, IndexCosts.get(Math.max(2, r / 100)));
          }
          // stop words at the end of a term are not supported by the index
          if(stop) return false;
        }
      }
    }
    db = ii.db;
    return true;
  }

  /**
   * Checks if explicitly set match options conflict with the options of the full-text index.
   * @param md metadata
   * @return result of check
   */
  private boolean conflict(final MetaData md) {
    return ftOpt.cs != null && ftOpt.cs != (md.casesens ? FTCase.SENSITIVE : FTCase.INSENSITIVE) ||
      ftOpt.isSet(DC) && md.diacritics != ftOpt.is(DC) ||
      ftOpt.isSet(ST) && md.stemming != ftOpt.is(ST) ||
      ftOpt.ln != null && !ftOpt.ln.equals(md.language());
  }

  @Override
  public boolean usesExclude() {
    return occ != null;
  }

  @Override
  public boolean has(final Flag... flags) {
    if(occ != null) {
      for(final Expr o : occ) {
        if(o.has(flags)) return true;
      }
    }
    return db != null && db.has(flags) || query.has(flags);
  }

  @Override
  public boolean inlineable(final InlineContext ic) {
    if(occ != null) {
      for(final Expr o : occ) {
        if(!o.inlineable(ic)) return false;
      }
    }
    return (db == null || db.inlineable(ic)) && query.inlineable(ic);
  }

  @Override
  public VarUsage count(final Var var) {
    VarUsage vu = query.count(var);
    if(occ != null) vu = vu.plus(VarUsage.sum(var, occ));
    if(db != null) vu = vu.plus(db.count(var));
    return vu;
  }

  @Override
  public FTExpr inline(final InlineContext ic) throws QueryException {
    boolean changed = occ != null && ic.inline(occ);
    final Expr inlined = query.inline(ic);
    if(inlined != null) {
      query = inlined;
      changed = true;
    }
    if(db != null) {
      final IndexDb id = db.inline(ic);
      if(id != null) {
        db = id;
        changed = true;
      }
    }
    return changed ? optimize(ic.cc) : null;
  }

  @Override
  public FTExpr copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    final FTWords ftw = new FTWords(info, query.copy(cc, vm), mode,
        occ == null ? null : Arr.copyAll(cc, vm, occ));
    ftw.simple = simple;
    ftw.inputs = inputs;
    ftw.ftOpt = ftOpt;
    if(db != null) ftw.db = db.copy(cc, vm);
    return copyType(ftw);
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    return super.accept(visitor) && query.accept(visitor) &&
        (occ == null || visitAll(visitor, occ)) && (db == null || db.accept(visitor)) &&
        (ftOpt == null || ftOpt.accept(visitor));
  }

  @Override
  public int exprSize() {
    int size = super.exprSize();
    if(occ != null) for(final Expr o : occ) size += o.exprSize();
    if(db != null) size += db.exprSize();
    return size + query.exprSize();
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final FTWords f && query.equals(f.query) &&
        mode == f.mode && Objects.equals(db, f.db) && Objects.equals(ftOpt, f.ftOpt) &&
        Arrays.equals(occ, f.occ) && super.equals(obj);
  }

  @Override
  public void toXml(final QueryPlan plan) {
    plan.add(plan.create(this), ftOpt, occ, query);
  }

  @Override
  public void toString(final QueryString qs) {
    if(query instanceof AStr) {
      qs.token(query);
    } else {
      qs.brace(query);
    }
    switch(mode) {
      case ALL -> qs.token(ALL);
      case ALL_WORDS -> qs.token(ALL).token(WORDS);
      case ANY_WORD -> qs.token(ANY).token(WORD);
      case PHRASE -> qs.token(PHRASE);
      default -> { }
    }
    if(occ != null) {
      qs.token(OCCURS);
      range(qs, occ[0], occ[1], Itr.ZERO);
      qs.token(TIMES);
    }
    if(ftOpt != null) qs.token(ftOpt);
  }
}
