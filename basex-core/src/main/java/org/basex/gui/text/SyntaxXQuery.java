package org.basex.gui.text;

import static org.basex.gui.text.XQueryNames.*;
import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import java.awt.*;
import java.io.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;

import org.basex.gui.text.XQueryAnalysis.Token;
import org.basex.gui.text.XQueryDeclarations.*;
import org.basex.gui.text.XQueryOccurrences.Occurrence;
import org.basex.io.*;
import org.basex.query.ann.*;
import org.basex.query.func.*;
import org.basex.query.func.inspect.*;
import org.basex.query.parse.gen.*;
import org.basex.query.util.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * This class defines syntax highlighting for XQuery files.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class SyntaxXQuery extends SyntaxMarkup {
  /** Maximum text size for synchronous context analysis. */
  private static final int MAX_ANALYSIS = 16384;

  /** Code completion snippets. */
  private static final ArrayList<Completion> SNIPPETS = new ArrayList<>();
  /** Code completions (types, functions), ordered by relevance. */
  private static final ArrayList<ArrayList<Completion>> COMPLETIONS = new ArrayList<>();
  /** Code completions (types). */
  private static final ArrayList<Completion> TYPES = new ArrayList<>();
  /** Code completions (annotations), ordered by relevance. */
  private static final ArrayList<ArrayList<Completion>> ANNOTATIONS = new ArrayList<>();
  /** Code completions (declarations that follow the {@code declare} keyword). */
  private static final ArrayList<Completion> PROLOG = new ArrayList<>();
  /** Code completions (declarations that follow the {@code declare default} keywords). */
  private static final ArrayList<Completion> DEFAULTS = new ArrayList<>();
  /** Code completions (start and snippets of prolog declarations). */
  private static final ArrayList<Completion> DECLARATIONS = new ArrayList<>();
  /** Code completions (keywords that follow an operand). */
  private static final ArrayList<Completion> FOLLOWERS = new ArrayList<>();
  /** Signatures of the built-in functions, with and without namespace prefix. */
  private static final HashMap<String, Signature> SIGNATURES = new HashMap<>();
  /** Keywords that precede the name of a bound variable. */
  private static final BitSet BINDERS = Sym.set(Sym.AT, Sym.CASE, Sym.COPY, Sym.COUNT, Sym.END,
    Sym.EVERY, Sym.FOR, Sym.KEY, Sym.LET, Sym.MEMBER, Sym.NEXT, Sym.PREVIOUS, Sym.SCORE,
    Sym.SOME, Sym.START, Sym.VALUE, Sym.VARIABLE);
  /** Declarations of imported modules, indexed by their paths. */
  private static final HashMap<String, Imported> MODULES = new HashMap<>();
  /** Code completions (documentation tags of a comment). */
  private static final ArrayList<Completion> TAGS = new ArrayList<>();
  /** Placeholder in a snippet for the namespace prefix of a library module. */
  private static final String PLACEHOLDER = "~";
  /** Pattern for abbreviating names: hyphens and colons separate the words of a name. */
  private static final Pattern ABBR = Pattern.compile("(:?.)[^-:]*-?");

  /** Line type: no clause. */
  private static final int NONE = 0;
  /** Line type: clause that is followed by further clauses. */
  private static final int CLAUSE = 1;
  /** Line type: last clause of a FLWOR expression ({@code return}). */
  private static final int FINAL = 2;
  /** Line type: branch of a switch expression whose result starts in the next line. */
  private static final int BRANCH = 3;
  /** Mode: code. */
  static final int CODE = MODES;
  /** Mode: double-quoted string. */
  static final int STRING_D = MODES + 1;
  /** Mode: single-quoted string. */
  static final int STRING_S = MODES + 2;
  /** Mode: string template ({@code `...`}). */
  static final int TEMPLATE = MODES + 3;
  /** Mode: string constructor ({@code ``[...]``}). */
  static final int CONSTRUCTOR = MODES + 4;
  /** Mode: comment. */
  static final int COMMENT = MODES + 5;
  /** Mode: pragma. */
  static final int PRAGMA = MODES + 6;
  /** Mode: URI of an EQName ({@code Q{...}}). */
  static final int EQNAME = MODES + 7;

  // initialize code completions
  static {
    final ArrayList<Completion> abbrs = new ArrayList<>(), names = new ArrayList<>(),
        prefixedAbbrs = new ArrayList<>(), prefixedNames = new ArrayList<>(),
        annAbbrs = new ArrayList<>(), annNames = new ArrayList<>();

    DECLARATIONS.add(new Completion(DECLARE, DECLARE, DECLARE + ' ', false));
    final TokenObjectMap<byte[]> map = Util.properties("completions.properties");
    for(final byte[] key : map) {
      final String value = string(map.get(key));
      final Completion snippet = new Completion(string(key), value, value, false);
      // declarations are no expressions: they are only proposed where a new one may start
      final boolean declare = value.startsWith(DECLARE + ' ');
      (declare || value.startsWith(MODULE + ' ') ||
        value.startsWith(IMPORT + ' ') ? DECLARATIONS : SNIPPETS).add(snippet);
      // declarations are also matched by their keywords: 'declare decimal-format'
      if(declare) DECLARATIONS.add(new Completion(
        value.replaceAll("[^a-z -].*", "").strip(), value, value, true));
    }
    // add the keywords of clauses and operators, ordered by relevance
    for(final int[] symbols : new int[][] {
      { Sym.RETURN }, { Sym.WHERE }, { Sym.ORDER, Sym.BY }, { Sym.GROUP, Sym.BY },
      { Sym.STABLE, Sym.ORDER, Sym.BY }, { Sym.THEN }, { Sym.ELSE }, { Sym.IN }, { Sym.AT },
      { Sym.AS }, { Sym.SATISFIES }, { Sym.CASE }, { Sym.DEFAULT }, { Sym.ASCENDING },
      { Sym.DESCENDING }, { Sym.AND }, { Sym.OR }, { Sym.OTHERWISE }, { Sym.TO }, { Sym.DIV },
      { Sym.IDIV }, { Sym.MOD }, { Sym.UNION }, { Sym.INTERSECT }, { Sym.EXCEPT },
      { Sym.INSTANCE, Sym.OF }, { Sym.TREAT, Sym.AS }, { Sym.CASTABLE, Sym.AS },
      { Sym.CAST, Sym.AS }
    }) {
      final StringJoiner words = new StringJoiner(" ");
      for(final int sym : symbols) words.add(XQuerySymbols.spelling(sym));
      final String keyword = words.toString();
      FOLLOWERS.add(new Completion(keyword, keyword, keyword + ' ', false));
    }
    // add node kinds and atomic types
    for(final Kind kind : Kind.values()) TYPES.add(Completion.get(kind.toString(), false));
    for(final BasicType type : BasicType.values()) {
      TYPES.add(Completion.get(type.toString(), false));
    }
    // add types with a mandatory argument: the cursor is placed inside the parentheses
    for(final String name : new String[] { ARRAY, ENUM, FUNCTION, MAP, RECORD }) {
      TYPES.add(new Completion(name, name + "()", name + "(|)", false));
    }
    // add functions (functions of the default namespace can also be called without prefix)
    for(final FuncDefinition fd : Functions.BUILT_IN.values()) {
      if(Functions.HIDDEN.contains(fd.name)) continue;
      final String args = '(' + fd.paramString() + ')', value = fd.params.length > 0 ? "(|)" : "()";
      final boolean deflt = eq(fd.name.uri(), FN_URI);
      final String prefixed = string(fd.name.prefixId());
      final Signature signature = Signature.get(args);
      SIGNATURES.put(prefixed, signature);
      if(deflt) {
        final String local = string(fd.name.local());
        SIGNATURES.put(local, signature);
        add(local, args, value, abbrs, names, false);
      }
      add(prefixed, args, value, prefixedAbbrs, prefixedNames, deflt);
    }
    // add annotations (annotations of the XQuery namespace are specified without prefix)
    for(final Annotation ann : Annotation.values()) {
      final String params = ann.paramString, args = params.isEmpty() ? "" : '(' + params + ')';
      add(string(ann.name.prefixId(XQ_URI)), args, params.isEmpty() ? "" : "(|)",
        annAbbrs, annNames, false);
    }
    // add the declarations of a prolog, which continue the keywords that introduce them
    continuations(PROLOG, DECLARE + ' ');
    continuations(DEFAULTS, DECLARE + ' ' + DEFAULT + ' ');
    // add the documentation tags, which are followed by their description
    for(final byte[] tag : Inspect.DOC_TAGS) {
      final String name = string(tag);
      TAGS.add(new Completion(name, name, name + ' ', false));
    }
    TAGS.sort(Comparator.comparing(Completion::match));

    Collections.addAll(COMPLETIONS, TYPES, abbrs, names, prefixedAbbrs, prefixedNames);
    Collections.addAll(ANNOTATIONS, annAbbrs, annNames);
  }

  /** Most recent analysis (event dispatch thread). */
  private XQueryAnalysis analysis;

  /**
   * Installs a background analysis.
   * @param result analysis
   */
  void analysis(final XQueryAnalysis result) {
    analysis = result;
  }

  /**
   * Prepares current-text context for an editing command.
   * @param text text
   * @return analysis, or {@code null} if unavailable
   */
  XQueryAnalysis analyze(final byte[] text) {
    return analyze(text, true);
  }

  /**
   * Obtains current analysis, optionally limiting synchronous work.
   * @param text text
   * @param limited apply the interactive size limit
   * @return analysis, or {@code null} if unavailable
   */
  private XQueryAnalysis analyze(final byte[] text, final boolean limited) {
    if(analysis != null && analysis.text == text) return analysis;
    if(analysis != null) {
      final XQueryAnalysis updated = analysis.update(text, MAX_ANALYSIS);
      if(updated != null) return analysis = updated;
    }
    // Explicit declaration extraction and imported files may be parsed fully on the event thread.
    if(limited && text.length > MAX_ANALYSIS) return null;
    analysis = XQueryAnalysis.parse(text, () -> false);
    return analysis;
  }

  @Override
  Syntax navigation(final byte[] text) {
    final XQueryAnalysis current = analyze(text);
    if(current == null) return null;
    final Syntax syntax = new Syntax() {
      @Override
      int before(final byte[] input, final int pos) {
        return current.mode(pos);
      }

      @Override
      Color mode(final byte[] input, final int pos, final int end, final int ch, final int mode) {
        state[MODE] = current.mode(end);
        return plain;
      }

      @Override
      boolean code(final int mode) {
        return SyntaxXQuery.this.code(mode);
      }

      @Override
      boolean known(final int start, final int end) {
        return current.known(start, end);
      }
    };
    syntax.init(plain);
    return syntax;
  }

  @Override
  int initialMode() {
    return CODE;
  }

  @Override
  boolean code(final int mode) {
    // tags are code as well (see SyntaxMarkup)
    return mode == CODE || super.code(mode);
  }

  @Override
  boolean completable(final byte[] text, final int caret) {
    final Context context = new Context(caret);
    scan(text, context);
    if(context.mode == TAG || context.mode == ETAG || context.mode == COMMENT) return true;
    if(context.mode != CODE) return false;
    return context.before == CODE;
  }

  @Override
  boolean completeStart(final int ch) {
    // variables, annotations and the lookups of maps and arrays
    return ch == '$' || ch == '%' || ch == '?' || super.completeStart(ch);
  }

  /**
   * Prepares the complete input for explicit formatting.
   * @param text text
   * @return analysis
   */
  XQueryAnalysis prepare(final byte[] text) {
    return analyze(text, false);
  }

  @Override
  int before(final byte[] text, final int pos) {
    state[SKIP] = 0;
    return prepare(text).mode(pos);
  }

  @Override
  Color mode(final byte[] text, final int pos, final int end, final int ch, final int mode) {
    state[MODE] = analysis.mode(end);
    return analysis.color(pos, plain);
  }

  @Override
  boolean hasDeclarations() {
    return true;
  }

  @Override
  ArrayList<Declaration> declarations(final byte[] text) {
    return new XQueryDeclarations(analyze(text, false)).values;
  }

  @Override
  Declaration declaration(final byte[] text, final String name, final boolean local) {
    if(local && !name.startsWith("Q{") && !name.startsWith("$Q{"))
      return super.declaration(text, name, true);
    final XQueryAnalysis data = analyze(text, false);
    return declaration(data, new XQueryNames(data), name, -1);
  }

  /**
   * Finds a declaration by expanded name.
   * @param data analysis
   * @param names namespace bindings
   * @param name lexical name
   * @param pos source position
   * @return declaration, or {@code null}
   */
  private static Declaration declaration(final XQueryAnalysis data, final XQueryNames names,
      final String name, final int pos) {
    final XQueryDeclarations declarations = new XQueryDeclarations(data);
    for(final Declaration declaration : declarations.values) {
      final int dp = declaration.pos();
      if(dp == pos || names.same(name, pos, declaration.name(), dp,
          declarations.records.contains(dp)))
        return declaration;
    }
    return null;
  }

  @Override
  ArrayList<ArrayList<Completion>> completions(final byte[] text, final int pos,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    final Context context = new Context(pos);
    final ArrayList<Declaration> declarations = scan(text, context);
    if(context.mode != CODE && context.mode != TAG && context.mode != ETAG &&
        context.mode != COMMENT) return new ArrayList<>();
    // snippets adopt the namespace prefix of a library module
    final String prefix = context.prefix.isEmpty() ? "" : context.prefix + ":";

    final int before = prev(text, pos);
    // an at sign introduces a documentation tag; a comment has no other candidates
    if(context.mode == COMMENT) return before == '@' ? single(TAGS) : new ArrayList<>();
    // a percent sign introduces an annotation
    if(before == '%') return ANNOTATIONS;
    if(context.mode == TAG) {
      return single(tagCandidates(text, pos, context.elements, context.attributes));
    }
    // an end tag is closed by the name of the innermost open element
    if(context.mode == ETAG) return context.element == null ? new ArrayList<>() :
      single(candidates(new TokenSet(context.element), ""));
    // a question mark introduces the lookup of a map or array, or of a record field
    if(before == '?') {
      final ArrayList<ArrayList<Completion>> lists = single(candidates(context.fields, ""));
      lists.add(candidates(context.lookups, ""));
      return lists;
    }
    // a sequence type follows the 'as' and 'instance of' keywords
    final Token previous = context.previous;
    final int symbol = previous == null ? -1 : previous.sym();
    if(previous != null && previous.kind() == XQueryColors.Kind.KWD &&
        (symbol == Sym.AS || symbol == Sym.OF)) {
      final ArrayList<ArrayList<Completion>> lists = single(candidates(context.types, ""));
      lists.add(TYPES);
      return lists;
    }
    // a declaration is continued by the keywords of its syntax
    if(context.prolog == Prolog.DECLARED) return single(resolve(PROLOG, prefix));
    if(context.prolog == Prolog.DEFAULTED) return single(resolve(DEFAULTS, prefix));
    // the name of a new declaration has no candidates
    if(context.prolog == Prolog.NAME) return new ArrayList<>();

    if(analysis != null && analysis.text == text) declarations.addAll(imported(text, modules));
    final ArrayList<Declaration> merged = merge(declarations);
    final ArrayList<Completion> local = new ArrayList<>();
    for(final Declaration declaration : merged) {
      // functions are completed with their parameters; variables are in scope in the whole module
      final String name = declaration.name();
      if(name.indexOf('$') != -1) {
        local.add(Completion.get(name, false));
      } else {
        // the cursor is placed inside the parentheses if the function has parameters
        final String args = declaration.args();
        local.add(new Completion(name.toLowerCase(Locale.ENGLISH), name + args,
          name + (args.length() > 2 ? "(|)" : "()"), false));
      }
    }
    local.addAll(candidates(context.variables, ""));

    final ArrayList<ArrayList<Completion>> lists = new ArrayList<>();
    // an operand is followed by a keyword; an argument may start with its parameter name
    if(previous != null && !context.type) {
      final XQueryColors.Kind kind = previous.kind();
      final int ch = cp(text, back(text, previous.end()));
      if(kind == XQueryColors.Kind.NUM || kind == XQueryColors.Kind.STR ||
          kind != XQueryColors.Kind.KWD && XMLToken.isNCStartChar(cp(text, previous.start())) ||
          ")]}'\"`*".indexOf(ch) != -1) lists.add(FOLLOWERS);
      else if(symbol == Sym.LPAREN || symbol == Sym.COMMA) {
        lists.add(arguments(text, previous.start(), merged));
      }
    }
    lists.add(local);
    // a new declaration may be started
    if(context.prolog == Prolog.INITIAL) lists.add(resolve(DECLARATIONS, prefix));
    lists.add(resolve(SNIPPETS, prefix));
    lists.addAll(COMPLETIONS);
    return lists;
  }

  @Override
  Signature signature(final String name) {
    return SIGNATURES.get(name);
  }

  @Override
  Definition definition(final byte[] text, final int pos) {
    return definition(text, pos, null);
  }

  @Override
  Definition definition(final byte[] text, final int pos,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    final XQueryAnalysis current = analyze(text);
    if(current == null) return null;
    final XQueryResolver resolver = current.resolver();
    Occurrence use = resolver.at(pos);
    if(use == null) {
      Token token = current.at(pos);
      if(token == null || !XMLToken.isNCStartChar(cp(text, token.start()))) {
        token = current.previous(pos);
        if(token == null || token.end() != pos) return null;
      }
      final int start = token.start(), end = token.end();
      if(!XMLToken.isNCStartChar(cp(text, start)) || !current.known(start, end) ||
          current.mode(start) != CODE || token.kind() == XQueryColors.Kind.STR) return null;
      final Token before = current.previous(start);
      final boolean variable = before != null && before.sym() == Sym.DOLLAR;
      final String name = (variable ? "$" : "") + string(text, start, end - start);
      if(!variable && !call(text, end)) return new Definition(null, name, -1, start, end);
      use = new Occurrence(variable ? XQueryOccurrences.Kind.VARIABLE :
        XQueryOccurrences.Kind.FUNCTION, name, start, end, false,
        0, Integer.MAX_VALUE, -1, -1, false, false, false, null, end);
    }
    if(use.kind() == XQueryOccurrences.Kind.FUNCTION && !use.declaration() && use.arity() < 0)
      use = unfinished(current, use);
    final String name = use.name();
    final int start = use.start(), end = use.end();
    if(!current.known(start, end) || current.mode(start) != CODE) return null;
    if(use.declaration() || resolver.names.key(use).computed())
      return new Definition(null, name, -1, start, end);
    final Occurrence target = resolver.resolve(use);
    if(target != null) {
      final boolean builtin = resolver.names.fallback(use) && SIGNATURES.containsKey(name) &&
        use.arity() >= 0 && !XQueryResolver.fits(use, target);
      if(!builtin) return new Definition(null, name, target.start(), start, end);
    }
    final String expanded = resolver.names.name(use);
    if(expanded != null) {
      final ArrayList<Occurrence> candidates = new ArrayList<>();
      final IdentityHashMap<Occurrence, IOFile> files = new IdentityHashMap<>();
      final String uri = namespace(expanded);
      for(final Import item : imports(text)) {
        if(!item.uri.equals(uri)) continue;
        // Without a file resolver, retain the location hint for callers that only inspect names.
        if(modules == null) {
          if(item.location != null) return new Definition(item.location, expanded, -1, start, end);
          continue;
        }
        for(final IOFile file : modules.apply(uri, item.location)) {
          final XQueryResolver imported = module(file).resolver;
          if(imported == null) continue;
          for(final Occurrence declaration : imported.candidates(use, resolver.names, true)) {
            if(!files.containsKey(declaration)) candidates.add(declaration);
            files.put(declaration, file);
          }
        }
      }
      final Occurrence chosen = use.kind() == XQueryOccurrences.Kind.FUNCTION ?
        XQueryResolver.choose(use, candidates) :
        candidates.isEmpty() ? null : candidates.getFirst();
      if(chosen != null) return new Definition(files.get(chosen).path(), expanded, -1, start, end,
        use.arity(), use.kind() == XQueryOccurrences.Kind.TYPE);
    }
    return new Definition(null, name, -1, start, end);
  }

  /**
   * Counts arguments in an unreduced call without crossing literal text.
   * @param data analysis
   * @param use function name
   * @return occurrence with the current argument count
   */
  private static Occurrence unfinished(final XQueryAnalysis data, final Occurrence use) {
    final Token next = data.next(use.end());
    if(next == null || next.sym() != Sym.LPAREN) return use;
    int depth = 0, arity = 1;
    for(int t = data.tokenIndex(next.start()); t < data.tokens.length; t++) {
      final Token item = data.tokens[t];
      if(!data.known(item.start(), item.end()) ||
          data.mode(item.start()) != CODE && data.mode(item.end()) != CODE) continue;
      if(item.kind() == XQueryColors.Kind.STR || item.kind() == XQueryColors.Kind.CMT) continue;
      switch(item.sym()) {
        case Sym.LPAREN, Sym.LBRACE, Sym.LBRACKET -> depth++;
        case Sym.RPAREN, Sym.RBRACE, Sym.RBRACKET -> { if(--depth == 0) return use; }
        case Sym.COMMA -> { if(depth == 1) arity++; }
        default -> { }
      }
    }
    final Token before = data.previous(use.start());
    if(before != null && before.sym() == Sym.FAT_ARROW) arity++;
    return new Occurrence(use.kind(), use.name(), use.start(), use.end(), false, 0,
      Integer.MAX_VALUE, arity, -1, use.keywords(), false, false, null, data.text.length);
  }

  @Override
  Declaration declaration(final byte[] text, final String name, final int arity) {
    return declaration(text, name, arity, false);
  }

  @Override
  Declaration declaration(final byte[] text, final String name, final int arity,
      final boolean type) {
    final XQueryAnalysis data = analyze(text, false);
    final XQueryResolver resolver = data.resolver();
    final Occurrence use = new Occurrence(type ? XQueryOccurrences.Kind.TYPE :
      name.startsWith("$") ? XQueryOccurrences.Kind.VARIABLE : XQueryOccurrences.Kind.FUNCTION,
      name, -1, -1, false, 0, Integer.MAX_VALUE, arity, -1, false, false, false, null, -1);
    final ArrayList<Occurrence> candidates = resolver.candidates(use, resolver.names, true);
    final Occurrence chosen = use.kind() == XQueryOccurrences.Kind.FUNCTION ?
      XQueryResolver.choose(use, candidates) : candidates.isEmpty() ? null : candidates.getFirst();
    if(chosen == null) return null;
    for(final Declaration declaration : declarations(text)) {
      if(declaration.pos() == chosen.start()) return declaration;
    }
    if(type) {
      int line = 1;
      for(int p = 0; p < chosen.start(); p++) if(text[p] == '\n') line++;
      return new Declaration(chosen.name(), "", chosen.start(), line);
    }
    return null;
  }

  @Override
  String outline(final byte[] text, final Definition definition,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    if(definition.type()) return null;
    final String name = definition.name();
    final String location = definition.location();
    if(location != null) {
      for(final IOFile file : modules.apply(null, location)) {
        try {
          final byte[] source = file.read();
          final SyntaxXQuery syntax = new SyntaxXQuery();
          final Declaration declaration = syntax.declaration(source, name, definition.arity());
          if(declaration == null) continue;
          return name.startsWith("$") ? syntax.outline(source, declaration.pos()) :
            string(text, definition.start(), definition.end() - definition.start()) +
              Signature.get(declaration.args()).args();
        } catch(final IOException ex) {
          Util.debug(ex);
        }
      }
      return null;
    }
    if(!name.startsWith("$")) {
      // functions are outlined if they are called or referenced, even if they are built-in
      final int s = definition.start(), e = definition.end();
      final XQueryAnalysis data = analyze(text);
      final Token before = data == null ? null : data.previous(s);
      if(!call(text, e) || before != null &&
          (before.sym() == Sym.FUNCTION || before.sym() == Sym.RECORD)) return null;
      final String called = string(text, s, e - s);
      final XQueryNames names = new XQueryNames(data);
      if(names.unknown(called, s)) return null;
      Signature signature = null;
      if(definition.found()) {
        for(final Declaration declaration : declarations(text)) {
          if(declaration.pos() == definition.pos()) {
            signature = Signature.get(declaration.args());
            break;
          }
        }
      }
      if(signature == null) signature = signature(called);
      return signature != null ? called + signature.args() : null;
    }
    return definition.found() ? outline(text, definition.pos()) : null;
  }

  /**
   * Returns the binding of the variable whose name starts at the specified position.
   * @param text text
   * @param pos position of the variable name
   * @return binding, or {@code null} if it cannot be determined
   */
  String outline(final byte[] text, final int pos) {
    final XQueryAnalysis data = analyze(text, false);
    final Token dollar = data.previous(pos);
    if(dollar == null || dollar.sym() != Sym.DOLLAR) return null;
    final Token before = data.previous(dollar.start());
    final int start = before != null && before.kind() == XQueryColors.Kind.KWD &&
      before.sym() != Sym.VARIABLE && BINDERS.get(before.sym()) ?
          before.start() : dollar.start();
    int end = pos;
    for(final Token item : data.tokens) {
      if(item.start() == pos) end = item.end();
      if(item.start() > pos) {
        if(item.sym() == Sym.AS) {
          for(final XQueryAnalysis.Construct node : data.constructs) {
            if(node.sym() == Sym.TypeDeclaration && node.start() == item.start()) end = node.end();
          }
        }
        break;
      }
    }
    return string(normalize(subtoken(text, start, end)));
  }

  /**
   * Checks if a name is followed by an argument list or a function reference.
   * @param text text
   * @param end end of the name
   * @return result of check
   */
  private boolean call(final byte[] text, final int end) {
    final XQueryAnalysis data = analyze(text);
    final Token next = data == null ? null : data.next(end);
    return next != null && data.known(end, next.end()) &&
      (next.sym() == Sym.LPAREN || next.sym() == Sym.HASH);
  }

  @Override
  ArrayList<Declaration> imported(final byte[] text,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    final ArrayList<Declaration> list = new ArrayList<>();
    for(final Import item : imports(text)) {
      final String prefix = item.prefix.isEmpty() ? "Q{" + item.uri + '}' : item.prefix + ':';
      for(final IOFile file : modules.apply(item.uri, item.location)) {
        for(final Declaration declaration : module(file).declarations) {
          final String local = declaration.local(), name = local.startsWith("$") ?
            '$' + prefix + local.substring(1) : prefix + local;
          list.add(new Declaration(name, declaration.args(), -1, declaration.line()));
        }
      }
    }
    return list;
  }

  /**
   * Reads module imports reported by the grammar.
   * @param text text
   * @return imports
   */
  private ArrayList<Import> imports(final byte[] text) {
    final ArrayList<Import> imports = new ArrayList<>();
    final XQueryAnalysis data = analyze(text, false);
    String base = null;
    for(final XQueryAnalysis.Construct node : data.constructs) {
      if(node.sym() != Sym.BaseURIDecl) continue;
      for(int t = data.tokenIndex(node.start()); t < data.tokens.length; t++) {
        final Token item = data.tokens[t];
        if(item.end() > node.end()) break;
        if(item.sym() == Sym.STRING_LITERAL) base = literal(text, item.start(), item.end());
      }
    }
    if(base != null) {
      base = base.replace('\\', '/');
      if(!IOUrl.isFileURL(base) && IO.get(base) instanceof final IOFile file &&
          file.isAbsolute()) {
        final boolean directory = base.endsWith("/");
        base = file.file().toURI().toString();
        if(directory && !base.endsWith("/")) base += '/';
      }
    }
    for(final XQueryAnalysis.Construct node : data.constructs) {
      if(node.sym() != Sym.ModuleImport || !data.known(node.start(), node.end())) continue;
      String prefix = null, uri = null;
      final ArrayList<String> locations = new ArrayList<>();
      for(final Token item : data.tokens) {
        if(item.start() < node.start()) continue;
        if(item.end() > node.end()) break;
        if(item.kind() == XQueryColors.Kind.PFX) {
          prefix = string(text, item.start(), item.end() - item.start());
        } else if(item.sym() == Sym.STRING_LITERAL) {
          final String value = literal(text, item.start(), item.end());
          if(uri == null) uri = string(normalize(token(value)));
          else locations.add(value);
        }
      }
      if(uri == null) continue;
      if(prefix == null) prefix = "";
      if(locations.isEmpty()) imports.add(new Import(prefix, uri, null));
      else for(final String location : locations) {
        if(location.isEmpty()) continue;
        final String hint = location.replace('\\', '/');
        imports.add(new Import(prefix, uri, base == null ? hint :
          UriParser.resolve(base, hint)));
      }
    }
    return imports;
  }

  /**
   * Returns cached declarations and namespaces of a module file.
   * @param file module file
   * @return module information
   */
  private static Imported module(final IOFile file) {
    final String path = file.path();
    final long time = file.timeStamp();
    final Imported cached = MODULES.get(path);
    if(cached != null && cached.time == time) return cached;

    ArrayList<Declaration> declarations;
    XQueryResolver resolver = null;
    try {
      final XQueryAnalysis data = new SyntaxXQuery().analyze(file.read(), false);
      final XQueryDeclarations declared = new XQueryDeclarations(data);
      declarations = declared.values;
      resolver = data.resolver();
    } catch(final IOException ex) {
      Util.debug(ex);
      declarations = new ArrayList<>();
    }
    final Imported module = new Imported(time, declarations, resolver);
    MODULES.put(path, module);
    return module;
  }

  /**
   * Returns the parameter names of the function whose argument list encloses the specified
   * position.
   * @param text text
   * @param last position of the opening parenthesis or comma before the completed string
   * @param declarations declarations of the module
   * @return candidates
   */
  private ArrayList<Completion> arguments(final byte[] text, final int last,
      final ArrayList<Declaration> declarations) {
    final ArrayList<Completion> list = new ArrayList<>();
    final TextEditor editor = new TextEditor(EditorOptions.DEFAULTS);
    editor.text(text);
    editor.pos(last + 1);
    final TextEditor.Call call = editor.call(this);
    if(call == null) return list;
    final Token before = analyze(text).previous(call.start());
    if(before != null && before.sym() == Sym.DOLLAR) return list;

    // built-in functions take precedence, as in the signature popup
    final String name = string(text, call.start(), call.end() - call.start());
    Signature signature = signature(name);
    if(signature == null) signature = signature(declarations, name);
    if(signature != null) {
      for(int p = 0; p < signature.params(); p++) {
        final String param = signature.name(p);
        list.add(new Completion(param, param + " :=", param + " := ", false));
      }
    }
    return list;
  }

  /**
   * Adds the snippets that continue a declaration, without the keywords that introduce it.
   * @param list list to be filled
   * @param keywords keywords of the declaration, followed by a space
   */
  private static void continuations(final ArrayList<Completion> list, final String keywords) {
    for(final Completion snippet : DECLARATIONS) {
      final String value = snippet.value();
      // the keywords themselves continue no declaration
      if(!snippet.alias() && value.length() > keywords.length() && value.startsWith(keywords)) {
        // the candidate is matched by the keyword that follows
        final String string = value.substring(keywords.length());
        final int s = string.indexOf(' ');
        list.add(new Completion(s == -1 ? string : string.substring(0, s), string, string, false));
      }
    }
  }

  /**
   * Returns the keyword before the specified position.
   * @param text text
   * @param pos position
   * @return symbol, or {@code -1}
   */
  private int previousKeyword(final byte[] text, final int pos) {
    final Token token = formatPrevious(prepare(text), pos);
    return token != null && token.kind() == XQueryColors.Kind.KWD ? token.sym() : -1;
  }

  /**
   * Replaces the placeholders of the specified candidates with a namespace prefix.
   * @param candidates candidates
   * @param prefix namespace prefix
   * @return candidates
   */
  private static ArrayList<Completion> resolve(final ArrayList<Completion> candidates,
      final String prefix) {
    final ArrayList<Completion> list = new ArrayList<>(candidates.size());
    for(final Completion candidate : candidates) {
      final String label = candidate.label();
      list.add(label.contains(PLACEHOLDER) ? new Completion(candidate.match(),
        label.replace(PLACEHOLDER, prefix), candidate.value().replace(PLACEHOLDER, prefix),
        candidate.alias()) :
        candidate);
    }
    return list;
  }

  /**
   * Adds the completions for a built-in function or annotation.
   * @param name function or annotation name
   * @param args argument string to be appended to the label
   * @param value string to be appended to the inserted name
   * @param abbrs completions for the abbreviated name
   * @param names completions for the full name
   * @param alias prefixed name of a function that can also be called without prefix
   */
  private static void add(final String name, final String args, final String value,
      final ArrayList<Completion> abbrs, final ArrayList<Completion> names, final boolean alias) {
    final String label = name + args, insert = name + value;
    abbrs.add(new Completion(ABBR.matcher(name).replaceAll("$1").toLowerCase(Locale.ENGLISH),
      label, insert, alias));
    names.add(new Completion(name.toLowerCase(Locale.ENGLISH), label, insert, alias));
  }

  /**
   * Returns the function and variable declarations of the specified text.
   * @param text text
   * @param context context of the code completion
   * @return declarations
   */
  private ArrayList<Declaration> scan(final byte[] text, final Context context) {
    final int pos = context.pos;
    final XQueryAnalysis current = analyze(text);
    if(current == null) {
      context.mode = XQueryColors.leadingComment(text, pos) ? COMMENT : XQueryAnalysis.UNKNOWN;
      return new ArrayList<>();
    }
    final XQueryAnalysis data = current.prefix(pos, MAX_ANALYSIS);
    final TokenList elements = new TokenList();
    final HashMap<Integer, XQueryAnalysis.Tag> heads = new HashMap<>();
    context.mode = pos <= 0 ? CODE : data.mode(pos);
    context.before = pos <= 0 ? CODE : data.mode(back(text, pos));
    for(final XQueryAnalysis.Tag head : data.tags) {
      if(head.nameEnd() > text.length || head.start() >= data.error &&
          !data.known(head.start(), head.end())) continue;
      heads.put(head.end(), head);
      context.elements.add(substring(text, head.start() + 1, head.nameEnd()));
      if(pos == head.start() || context.mode == XQueryAnalysis.UNKNOWN &&
          head.start() <= pos && pos <= head.end()) context.mode = TAG;
    }
    final HashSet<Integer> bindings = new HashSet<>();
    for(final XQueryAnalysis.Construct node : data.constructs) {
      if(node.end() > text.length || node.start() >= data.error &&
          !data.known(node.start(), node.end())) continue;
      if(node.sym() == Sym.VarName || node.sym() == Sym.VarNameAndType) {
        bindings.add(node.start());
      }
      if(node.sym() == Sym.AttributeName) {
        context.attributes.add(substring(text, node.start(), node.end()));
      } else if(node.sym() == Sym.DirAttributeValue && context.mode == TAG &&
          node.start() <= pos && pos < node.end()) {
        context.mode = data.mode(pos);
      }
    }
    final XQueryDeclarations declared = new XQueryDeclarations(data);
    for(final byte[] type : declared.types) context.types.add(type);
    for(final byte[] field : declared.fields) context.fields.add(field);
    context.prefix = declared.prefix;
    context.prolog = declared.prolog(pos);
    boolean captured = false, endTag = false, binding = false;
    Token previous = null;
    for(final Token item : data.tokens) {
      final int start = item.start(), end = item.end(), sym = item.sym();
      if(start >= text.length) break;
      if(!captured && end > pos) {
        context.element = elements.isEmpty() ? null : elements.peek();
        context.previous = previous;
        if(endTag) context.mode = ETAG;
        captured = true;
      }
      if(sym == Sym.END_TAG_OPEN &&
          (start < current.error || current.known(start, end))) {
        endTag = true;
      }
      if(sym == Sym.GREATER) {
        final XQueryAnalysis.Tag head = heads.get(start);
        if(head != null) elements.add(substring(text, head.start() + 1, head.nameEnd()));
        else if(endTag && !elements.isEmpty()) elements.pop();
        endTag = false;
      }
      final boolean code = data.known(start, end) && data.mode(start) == CODE &&
        data.mode(end) == CODE;
      if(!code) {
        previous = item;
        continue;
      }
      if(sym == Sym.DOLLAR) {
        binding = bindings.contains(start) || declared.parameters.contains(start) ||
          previous != null && previous.kind() == XQueryColors.Kind.KWD &&
          BINDERS.get(previous.sym());
      }
      if(XMLToken.isNCStartChar(cp(text, start)) &&
          item.kind() != XQueryColors.Kind.STR && item.kind() != XQueryColors.Kind.CMT) {
        final String word = string(text, start, end - start);
        final int prev = previous == null ? -1 : previous.sym();
        if(prev == Sym.DOLLAR && data.known(previous.start(), end) && start <= pos && binding) {
          if(start < pos) context.variables.add(token('$' + word));
        }
        if(prev == Sym.QUESTION && previous.end() == start) context.lookups.add(token(word));
      }
      if(sym == Sym.SEMICOLON && start < pos) {
        context.variables.clear();
      }
      previous = item;
    }
    if(!captured) {
      context.element = elements.isEmpty() ? null : elements.peek();
      context.previous = previous;
      if(endTag) context.mode = ETAG;
    }
    for(final XQueryAnalysis.Construct node : data.constructs) {
      if(node.sym() == Sym.TypeDeclaration && context.previous != null &&
          node.end() == context.previous.end()) context.type = true;
    }
    return declared.values;
  }

  @Override
  public byte[] commentOpen() {
    return XMLToken.XQCOMM_O;
  }

  @Override
  public byte[] commentEnd() {
    return XMLToken.XQCOMM_C;
  }

  @Override
  Indent indent(final byte[] text, final int pos, final int last, final int start,
      final int mode, final int newlines, final Indent previous) {
    // the attributes of a tag are indented, as in XML
    if(tag()) return super.indent(text, pos, last, start, mode, newlines, previous);

    final boolean code = mode == CODE;
    final int name = keyword(text, pos);
    final int type = name == Sym.RETURN ? FINAL : clause(text, pos) ? CLAUSE : NONE;
    final int ref = previous.reference(), branches = previous.branches();
    // the commas of a clause separate its own operands, not the operands of an enclosing list
    final boolean separates = type != CLAUSE;
    // the branches of a switch expression are indented alike, their results by one more level
    if(name == Sym.CASE || name == Sym.DEFAULT) {
      final int header = header(text, last, previous);
      final int level = header != -1 ? header : branches;
      if(level != -1) {
        final boolean result = lineKeyword(text, pos, Sym.RETURN);
        return new Indent(level, level, result ? NONE : BRANCH, true, level);
      }
    }
    if(type == FINAL && previous.type() == BRANCH)
      return indent(branches + 1, branches + 1, FINAL, true, previous);
    // a conditional branch is aligned with a preceding branch or condition that starts a line
    // (or closes its operand); otherwise, it continues the preceding line, unless that line
    // continues a branch
    if(newlines == 1 && (name == Sym.THEN || name == Sym.ELSE)) {
      final int first = keyword(text, start);
      final Token token = formatToken(prepare(text), start);
      final boolean aligned = first == Sym.IF && name == Sym.ELSE ||
        first == Sym.THEN || first == Sym.ELSE || token != null && switch(token.sym()) {
          case Sym.RPAREN, Sym.RBRACKET, Sym.RBRACE -> true;
          default -> false;
        };
      final int extra = previous.extra();
      return indent(aligned ? extra : extra > ref ? ref : ref + 1, ref, previous.type(), separates,
        previous);
    }
    // the operands of a logical expression that starts in the first line of a bracket are aligned
    final int keyword = previousKeyword(text, last);
    if(code && newlines == 1 && start != -1 && previous.extra() <= ref &&
        (keyword == Sym.AND || keyword == Sym.OR)) {
      final Token before = formatPrevious(prepare(text), start);
      if(before != null && (switch(before.sym()) {
        case Sym.LPAREN, Sym.LBRACKET, Sym.LBRACE -> true;
        default -> false;
      } || before.kind() == XQueryColors.Kind.KWD &&
          (before.sym() == Sym.AND || before.sym() == Sym.OR)))
        return indent(previous.extra(), ref, previous.type(), separates, previous);
    }
    // a clause continuation opens a new baseline; a non-clause continuation is transparent and
    // preserves the clause context, so that a following clause stays aligned with the continued one
    if(continued(text, pos, last, start, code || mode == COMMENT, newlines)) return type != NONE ?
      indent(ref + 1, ref + 1, type, separates, previous) :
      indent(ref + 1, ref, previous.type(), separates, previous);
    // consecutive clauses are indented alike
    if(type != NONE && previous.type() == CLAUSE)
      return indent(ref, ref, type, separates, previous);
    // further operands of a clause are indented; the clause remains the reference
    final Token before = formatPrevious(prepare(text), last);
    if(code && before != null && before.sym() == Sym.COMMA && previous.type() == CLAUSE)
      return indent(ref + 1, ref, CLAUSE, false, previous);
    return indent(0, 0, type, separates, previous);
  }

  /**
   * Checks if a line starts with a clause that is followed by further clauses.
   * @param text text
   * @param pos start of the line
   * @return result of check
   */
  private boolean clause(final byte[] text, final int pos) {
    final XQueryAnalysis data = prepare(text);
    final Token token = formatToken(data, pos);
    if(token == null || token.kind() != XQueryColors.Kind.KWD) return false;
    return switch(token.sym()) {
      case Sym.FOR, Sym.LET -> {
        final XQueryAnalysis.Construct scope = data.construct(Sym.FLWORExpr, pos);
        final int nl = indexOf(text, '\n', pos);
        yield scope == null || scope.end() >= (nl == -1 ? text.length : nl);
      }
      case Sym.COUNT, Sym.GROUP, Sym.ORDER, Sym.STABLE, Sym.WHERE, Sym.WINDOW -> true;
      default -> false;
    };
  }

  /**
   * Creates an indentation; the branches of a switch expression end with a lower indentation.
   * @param extra additional levels this line is indented by
   * @param reference additional levels of the expression this line belongs to
   * @param type type of the line
   * @param separates separators of the line separate the operands of the enclosing list
   * @param previous indentation of the previous line
   * @return indentation
   */
  private static Indent indent(final int extra, final int reference, final int type,
      final boolean separates, final Indent previous) {
    final int branches = previous.branches();
    return new Indent(extra, reference, type, separates, extra > branches ? branches : -1);
  }

  /**
   * Checks if a line continues the expression of the previous one.
   * @param text text
   * @param pos start of the line
   * @param last position after the last character of the previous line
   * @param start position of the first character of the previous line
   * @param code indicates if the previous line ends with code
   * @param newlines number of line breaks between the two lines
   * @return result of check
   */
  private boolean continued(final byte[] text, final int pos, final int last,
      final int start, final boolean code, final int newlines) {
    final XQueryAnalysis data = prepare(text);
    final Token first = formatToken(data, pos), before = formatPrevious(data, last);
    if(first == null) return false;
    // annotations continue a declaration
    if(first.sym() == Sym.PERCENT_SIGN) return true;
    if(newlines != 1 || !code) return false;
    // an operator at the start of the line continues the preceding expression
    if(infix(first) || switch(first.sym()) {
      case Sym.EQUALS, Sym.PLUS, Sym.BAR, Sym.BAR2, Sym.BANG, Sym.NOT_EQUALS,
           Sym.FAT_ARROW, Sym.LOOKUP_ARROW -> true;
      default -> false;
    }) return true;
    // a predicate continues the preceding operand
    if(data.construct(Sym.Predicate, pos) != null) return true;
    // the conditions of a window clause continue the clause
    if(data.construct(Sym.WindowStartCondition, pos) != null ||
        data.construct(Sym.WindowEndCondition, pos) != null) return true;
    if(before == null) return false;
    if(switch(before.sym()) {
      case Sym.EQUALS, Sym.NOT_EQUALS, Sym.PLUS, Sym.MINUS, Sym.LESS, Sym.LESS2,
           Sym.LESS_EQUAL, Sym.GREATER, Sym.GREATER2, Sym.GREATER_EQUAL, Sym.BAR, Sym.BAR2,
           Sym.BANG, Sym.SLASH, Sym.SLASH2, Sym.ASSIGN, Sym.FAT_ARROW, Sym.THIN_ARROW,
           Sym.LOOKUP_ARROW, Sym.MAPPING_ARROW -> true;
      default -> false;
    }) return true;
    // a conditional expression that ends with 'else' is a guard: the alternative is not indented
    if(before.sym() == Sym.ELSE && keyword(text, start) == Sym.IF) return false;
    return infix(before) || before.kind() == XQueryColors.Kind.KWD && switch(before.sym()) {
      case Sym.AS, Sym.CASE, Sym.DEFAULT, Sym.ELSE, Sym.IN, Sym.OF, Sym.RETURN, Sym.SATISFIES,
           Sym.THEN, Sym.WHERE, Sym.WITH -> true;
      default -> false;
    };
  }

  /**
   * Checks for an operator keyword that continues an operand.
   * @param token terminal
   * @return result of check
   */
  private static boolean infix(final Token token) {
    return token.kind() == XQueryColors.Kind.KWD && switch(token.sym()) {
      case Sym.AND, Sym.BUT, Sym.CAST, Sym.CASTABLE, Sym.DIV, Sym.EXCEPT, Sym.IDIV,
           Sym.INSTANCE, Sym.INTERSECT, Sym.MOD, Sym.OR, Sym.OTHERWISE, Sym.TO, Sym.TREAT,
           Sym.UNION, Sym.UPDATE, Sym.EQ, Sym.NE, Sym.LT, Sym.LE, Sym.GT, Sym.GE,
           Sym.IS, Sym.IS_NOT, Sym.PRECEDES, Sym.PRECEDES_OR_IS, Sym.FOLLOWS,
           Sym.FOLLOWS_OR_IS -> true;
      default -> false;
    };
  }

  /**
   * Returns a known terminal with the original input's grammatical role.
   * @param data analysis
   * @param pos position
   * @return terminal, or {@code null}
   */
  private static Token formatToken(final XQueryAnalysis data, final int pos) {
    final Token token = data.at(pos);
    if(token == null || token.start() != pos || !data.known(token.start(), token.end()))
      return null;
    final XQueryColors.Kind kind = data.kind(pos);
    return kind == token.kind() ? token :
      new Token(token.sym(), token.start(), token.end(), kind);
  }

  /**
   * Returns the previous terminal in known code.
   * @param data analysis
   * @param pos position
   * @return terminal, or {@code null}
   */
  private static Token formatPrevious(final XQueryAnalysis data, final int pos) {
    final Token token = data.previous(pos);
    return token == null || data.mode(token.start()) != CODE || data.mode(token.end()) != CODE ?
      null : formatToken(data, token.start());
  }

  /**
   * Returns the indentation of the branches if the line that ends at the specified position is
   * the header of a switch expression.
   * @param text text
   * @param last position after the last character of the line
   * @param previous indentation of the line
   * @return additional levels of the branches ({@code -1}: no header)
   */
  private int header(final byte[] text, final int last, final Indent previous) {
    final XQueryAnalysis data = prepare(text);
    Token end = formatPrevious(data, last);
    if(end == null) return -1;
    final boolean braces = end.sym() == Sym.LBRACE;
    if(braces) end = formatPrevious(data, end.start());
    if(end == null || end.sym() != Sym.RPAREN) return -1;
    for(int t = data.tokenIndex(end.end()) - 1, depth = 0; t >= 0; t--) {
      final Token token = data.tokens[t];
      if(token.sym() == Sym.RPAREN) depth++;
      else if(token.sym() == Sym.LPAREN && --depth == 0) {
        final Token name = formatPrevious(data, token.start());
        if(name != null && name.kind() == XQueryColors.Kind.KWD &&
            (name.sym() == Sym.SWITCH || name.sym() == Sym.TYPESWITCH) &&
            data.known(name.start(), end.end())) return braces ? 0 : previous.extra() + 1;
        break;
      }
    }
    return -1;
  }

  /**
   * Checks for a keyword in the rest of a line.
   * @param text text
   * @param pos position
   * @param sym keyword symbol
   * @return result of check
   */
  private boolean lineKeyword(final byte[] text, final int pos, final int sym) {
    final int nl = indexOf(text, '\n', pos), end = nl == -1 ? text.length : nl;
    final XQueryAnalysis data = prepare(text);
    for(int t = data.tokenIndex(pos); t < data.tokens.length; t++) {
      final Token token = data.tokens[t];
      if(token.start() >= end) break;
      if(token.start() >= pos && token.sym() == sym && keyword(text, token.start()) == sym)
        return true;
    }
    return false;
  }

  /**
   * Returns the keyword at the specified position.
   * @param text text
   * @param pos position
   * @return symbol, or {@code -1}
   */
  private int keyword(final byte[] text, final int pos) {
    final Token token = formatToken(prepare(text), pos);
    return token != null && token.kind() == XQueryColors.Kind.KWD ? token.sym() : -1;
  }

  @Override
  String separators() {
    // colons are no separators: they occur in QNames, axes, map entries and ':='
    return ",";
  }

  @Override
  String lists() {
    // curly braces enclose no lists: their commas may separate let clauses or map entries
    return "([";
  }

  @Override
  boolean padded(final byte[] text, final int pos) {
    final XQueryAnalysis data = prepare(text);
    return data.kind(pos) != XQueryColors.Kind.STR &&
      data.construct(Sym.SquareArrayConstructor, pos) != null;
  }

  @Override
  boolean wrappable(final byte[] text, final int pos, final boolean spans) {
    // conditions keep their lines, unless they start in a new line
    final int name = previousKeyword(text, pos);
    if(name == Sym.IF || name == Sym.SWITCH || name == Sym.TYPESWITCH || name == Sym.WHILE)
      return spans && newline(text, pos + 1);
    // the parameters of inline functions are only wrapped if they span lines (the bodies are)
    return spans || name != Sym.FN && name != Sym.FUNCTION;
  }

  @Override
  boolean boundarySpace(final byte[] text) {
    final XQueryAnalysis data = prepare(text);
    for(final XQueryAnalysis.Construct node : data.constructs) {
      if(node.sym() != Sym.BoundarySpaceDecl || !data.known(node.start(), node.end())) continue;
      for(int t = data.tokenIndex(node.start()); t < data.tokens.length; t++) {
        final Token token = data.tokens[t];
        if(token.start() >= node.end()) break;
        if(token.sym() == Sym.PRESERVE) return false;
      }
    }
    return true;
  }

  /**
   * Declarations of an imported module.
   * @param time timestamp of the module file
   * @param declarations declarations
   * @param resolver navigation index ({@code null}: unreadable module)
   */
  private record Imported(long time, ArrayList<Declaration> declarations,
      XQueryResolver resolver) { }

  /**
   * Module import.
   * @param prefix namespace prefix
   * @param uri namespace URI
   * @param location module location, or {@code null}
   */
  private record Import(String prefix, String uri, String location) { }

  /** Names and states that are collected by a text scan for a code completion. */
  private static final class Context {
    /** Start of the completed string. */
    private final int pos;
    /** Names of the variables in scope. */
    private final TokenSet variables = new TokenSet();
    /** Last terminal before the completion position. */
    private Token previous;
    /** A sequence type ends at the previous terminal. */
    private boolean type;
    /** Names of all lookups. */
    private final TokenSet lookups = new TokenSet();
    /** Names of declared types and records. */
    private final TokenSet types = new TokenSet();
    /** Names of the fields of declared records. */
    private final TokenSet fields = new TokenSet();
    /** Names of all element constructors. */
    private final TokenSet elements = new TokenSet();
    /** Names of all attribute constructors. */
    private final TokenSet attributes = new TokenSet();
    /** Namespace prefix of a library module. */
    private String prefix = "";
    /** Prolog context at the completion position. */
    private Prolog prolog = Prolog.OUTSIDE;
    /** Highlighting mode at the completion position. */
    private int mode = CODE;
    /** Context before the character at the completion boundary. */
    private int before = CODE;
    /** Name of the innermost element that is open at the completion position (can be
     * {@code null}). */
    private byte[] element;

    /**
     * Constructor.
     * @param pos start of the completed string
     */
    private Context(final int pos) {
      this.pos = pos;
    }
  }
}
