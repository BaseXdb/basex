package org.basex.query;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;
import static org.basex.util.Token.normalize;

import java.io.*;
import java.util.*;

import org.basex.core.*;
import org.basex.core.users.*;
import org.basex.io.*;
import org.basex.io.serial.*;
import org.basex.query.ann.*;
import org.basex.query.expr.*;
import org.basex.query.expr.gflwor.*;
import org.basex.query.func.*;
import org.basex.query.parse.*;
import org.basex.query.scope.*;
import org.basex.query.util.*;
import org.basex.query.util.format.*;
import org.basex.query.util.hash.*;
import org.basex.query.util.list.*;
import org.basex.query.util.parse.*;
import org.basex.query.util.pkg.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.ft.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;
import org.basex.util.options.*;

/**
 * Creates modules from the syntax tree of a query.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class ModuleBuilder extends ExprBuilder implements ModuleImporter {
  /** Query string. */
  private final String query;
  /** Parse state, shared with the builders of imported modules. */
  private final ParseState state;

  /** Modules to be parsed. */
  private final ArrayList<ModInfo> modules = new ArrayList<>();
  /** Namespaces. */
  private final TokenObjectMap<byte[]> namespaces = new TokenObjectMap<>();
  /** Parsed variables. */
  private final ArrayList<StaticVar> vars = new ArrayList<>();
  /** Parsed functions. */
  private final ArrayList<StaticFunc> funcs = new ArrayList<>();
  /** Declarations of derived record types (declared after the module has been processed). */
  private final QNmMap<RecordDecl> derived = new QNmMap<>();
  /** Kinds of unique declarations that have been processed. */
  private final HashSet<Enum<?>> declared = new HashSet<>();

  /** XQDoc string of module. */
  private String moduleDoc = "";
  /** XQDoc string of the current declaration. */
  private String doc = "";
  /** Identity of the record declarations of the module. */
  private Object recordIdentity = new Object();

  /**
   * Type constructor data.
   * @param decl type declaration
   * @param doc xqdoc string
   * @param funcs functions of the declaring module
   */
  private record TypeCnstr(TypeDecl decl, String doc, ArrayList<StaticFunc> funcs) { }

  /**
   * Declaration of a labeled record type.
   * @param builder builder of the declaring module
   * @param name record name
   * @param base name of the base type (can be {@code null})
   * @param fields declared fields
   * @param untyped names of the declared fields without type
   * @param anns annotations
   * @param constraint integrity constraint (can be {@code null})
   * @param doc documentation
   * @param info input info
   */
  private record RecordDecl(ModuleBuilder builder, QNm name, QNm base,
      TokenObjectMap<ShapeField> fields, TokenSet untyped, AnnList anns, Expr constraint,
      String doc, InputInfo info) { }

  /**
   * State that is processed after all modules have been processed.
   */
  private static final class ParseState {
    /** Type references that could not be resolved within their module. */
    private final ArrayList<TypeRef> typeRefs = new ArrayList<>();
    /** Map key types and cast targets that refer to a named type. */
    private final ArrayList<DeferredRef> deferred = new ArrayList<>();
    /** Data for type constructors. */
    private final ArrayList<TypeCnstr> typeCnstrs = new ArrayList<>();
    /** Integrity constraints of record types. */
    private final ArrayList<Closure> constraints = new ArrayList<>();
    /** Derived record types whose base types are declared in modules that are still processed. */
    private final QNmMap<RecordDecl> derived = new QNmMap<>();
  }

  /**
   * Constructor.
   * @param query query string
   * @param uri base URI (can be {@code null}; only passed on if not bound to static context yet)
   * @param qc query context
   * @param sc static context (can be {@code null})
   */
  ModuleBuilder(final String query, final String uri, final QueryContext qc,
      final StaticContext sc) {
    this(query, uri, qc, sc, new ParseState());
  }

  /**
   * Constructor.
   * @param query query string
   * @param uri base URI (can be {@code null}; only passed on if not bound to static context yet)
   * @param qc query context
   * @param sc static context (can be {@code null})
   * @param state parse state, shared with the builders of imported modules
   */
  private ModuleBuilder(final String query, final String uri, final QueryContext qc,
      final StaticContext sc, final ParseState state) {
    super(query, uri, qc, sc);
    this.query = query;
    this.state = state;
  }

  // MODULES ======================================================================================

  /**
   * Checks if the input is a library module.
   * @return result of check
   */
  boolean isLibrary() {
    return QueryParser.isLibrary(input);
  }

  /**
   * Creates a main module.
   * @return module
   * @throws QueryException query exception
   */
  MainModule mainModule() throws QueryException {
    final SyntaxNode root = parse(false), body = root.last();
    prolog(root, root.size() - 1);
    comments(root.size() > 1 ? root.child(root.size() - 2).end : 0, body);

    localVars.pushContext(false);
    final Expr expr = checkpoint(body, Checkpoint.Kind.MAIN, "");
    final VarScope vs = localVars.popContext();
    final MainModule mm = new MainModule(expr, vs, sc);
    mm.set(funcs, vars, sc.imports, namespaces, options, moduleDoc);
    finish();
    check(mm);
    return mm;
  }

  /**
   * Creates a main module for an expression with local variables.
   * @param values names and values of the variables
   * @param ctx context value (can be {@code null})
   * @return module
   * @throws QueryException query exception
   */
  MainModule mainModule(final QNmMap<Value> values, final Value ctx) throws QueryException {
    final SyntaxNode root = parse(false), body = root.last();
    // declarations would change the static context of the calling code
    if(root.size() > 1) throw error(QUERYEND_X, root.child(0), text(root.child(0)));

    localVars.pushContext(false);
    final InputInfo ii = info(body);
    final ArrayList<Clause> clauses = new ArrayList<>();
    for(final QNm name : values) {
      clauses.add(new Let(localVars.add(new Var(name, null, qc, ii)), values.get(name)));
    }
    final Expr ex = expr(body);
    Expr expr = ctx != null ? new Pipeline(ii, ctx, ex) : ex;
    if(!clauses.isEmpty()) expr = new GFLWOR(ii, clauses, expr);

    final MainModule mm = new MainModule(expr, localVars.popContext(), sc);
    mm.set(funcs, vars, sc.imports, namespaces, options, moduleDoc);
    finish();
    check(mm);
    // the position is only known if it is requested by the debugged code
    if(ctx != null && ex.has(Flag.POS)) {
      throw BASEX_ERROR_X.get(ii, "position() and last() are not available.");
    }
    return mm;
  }

  /**
   * Creates a library module.
   * @param root indicates if this library is or is not imported by another module
   * @return module
   * @throws QueryException query exception
   */
  LibraryModule libraryModule(final boolean root) throws QueryException {
    final SyntaxNode node = parse(true), decl = node.child(SyntaxKind.MODULE_DECL);
    final byte[] prefix = text(decl.child(0)), uri = uriLiteral(decl.child(1));
    if(uri.length == 0) throw error(NSMODURI, decl.child(1));
    sc.module = new QNm(prefix, uri);
    sc.ns.add(prefix, uri, info(decl.child(0)));
    namespaces.put(prefix, uri);

    final byte[] pth = qc.modules.path(sc.baseIO());
    qc.modules.uri(pth, uri);
    // records of modules with a location are identified by their path
    if(!(root && qc.modules.inlineModule)) recordIdentity = string(pth);

    prolog(node, node.size());
    finish();
    if(root) check(null);

    final LibraryModule lm = new LibraryModule(sc);
    lm.set(funcs, vars, sc.imports, namespaces, options, moduleDoc);
    return lm;
  }

  /**
   * Parses the input.
   * @param library library or main module
   * @return root node
   * @throws QueryException query exception
   */
  private SyntaxNode parse(final boolean library) throws QueryException {
    checkCharacters();
    final SyntaxTree tree = QueryParser.parse(input, library, false);
    if(tree.version != null) checkVersion(tree.version);
    checkSyntax(tree);
    return tree.root;
  }

  /**
   * Checks if the input contains invalid characters.
   * @throws QueryException query exception
   */
  private void checkCharacters() throws QueryException {
    final int ql = query.length();
    for(int q = 0, cp; q < ql; q += Character.charCount(cp)) {
      cp = query.codePointAt(q);
      if(!XMLToken.valid10(cp)) throw MODLEINV_X.get(
          info(SyntaxTree.input(query.substring(0, q)).length), Strings.describe(cp));
    }
  }

  /**
   * Checks a version string.
   * @param node string literal
   * @throws QueryException query exception
   */
  private void checkVersion(final SyntaxNode node) throws QueryException {
    final String version = string(stringLiteral(node)).replaceAll("0+(\\d)", "$1");
    if(!QueryContext.isSupported(version)) throw error(XQUERYVER_X, node, version);
  }

  /**
   * Finishes a module.
   * @throws QueryException query exception
   */
  private void finish() throws QueryException {
    if(sc.elemNS != null) sc.ns.add(EMPTY, sc.elemNS, null);
    if(debug != null) debug.assign(info(0).path());
    declareDerived(derived, true);
    // reject item type declarations of this module that depend on themselves
    checkTypes(sc.types.values());
    resolveTypeRefs();
    // checked after all modules have been processed
    state.deferred.addAll(deferred);
  }

  /**
   * Rejects item type declarations that depend on themselves.
   * @param tds type declarations
   * @throws QueryException query exception
   */
  private static void checkTypes(final Iterable<TypeDecl> tds) throws QueryException {
    final Cycles<TypeDecl> cycles = new Cycles<>() {
      @Override
      protected Iterable<TypeDecl> next(final TypeDecl td) {
        final ArrayList<TypeDecl> list = new ArrayList<>();
        for(final QNm ref : td.refs) {
          final TypeDecl target = td.info.sc().typeDecl(ref);
          if(target != null) list.add(target);
        }
        return list;
      }

      @Override
      protected QueryException error(final TypeDecl td) {
        return CIRCTYPE_X.get(td.info, td.name.prefixString());
      }
    };
    for(final TypeDecl td : tds) cycles.visit(td);
  }

  /**
   * Resolves references to the named types that are visible in the current module, and defers
   * the remaining references until all modules have been processed.
   */
  private void resolveTypeRefs() {
    for(final QNm nm : typeRefs) {
      final TypeRef ref = typeRefs.get(nm);
      final Type type = sc.type(nm);
      if(type != null) ref.resolve(type);
      else state.typeRefs.add(ref);
    }
  }

  /**
   * Resolves references that could not be resolved within their module, against the public types
   * of the imported modules.
   * @throws QueryException query exception
   */
  private void resolveDeferredTypeRefs() throws QueryException {
    for(final TypeRef ref : state.typeRefs) {
      if(ref.resolved()) continue;
      Type type = ref.info().sc().type(ref.name());
      if(type == null) {
        for(final InputInfo ii : ref.infos())
          qc.unresolved(TYPEUNKNOWN_X.get(ii, BasicType.similar(ref.name())));
        // valid as map key and cast target: prevents subsequent errors
        type = BasicType.STRING;
      }
      ref.resolve(type);
    }
  }

  /**
   * Checks function calls, variable references and updating semantics.
   * @param main main module ({@code null} for library modules)
   * @throws QueryException query exception
   */
  private void check(final MainModule main) throws QueryException {
    // declare derived record types whose base types were declared later (cyclic imports)
    declareDerived(state.derived, false);
    // reject declarations that clash with imported types
    final QNmMap<TypeDecl> publics = qc.modules.publicTypes();
    for(final TypeDecl td : qc.modules.types()) {
      final TypeDecl pub = publics.get(td.name);
      if(pub != null && pub != td && td.info.sc().imports.contains(td.name.uri())) {
        throw DUPLTYPE_X.get(td.info, td.name.prefixString());
      }
    }
    // reject item type declarations across modules that depend on themselves
    checkTypes(publics.values());
    // resolve deferred (cross-module) type references
    resolveDeferredTypeRefs();
    // check referenced map key types and cast targets
    for(final DeferredRef dr : state.deferred) {
      if(dr.cast()) {
        checkCastTarget(dr.ref(), false, dr.info());
      } else if(!dr.ref().instanceOf(BasicType.ANY_ATOMIC_TYPE)) {
        throw MAPKEYATOMIC_X.get(dr.info(), dr.ref());
      }
    }
    // declare constructor functions for named item types
    for(final TypeCnstr tc : state.typeCnstrs) {
      if(cnstrType(tc.decl.seqType.type)) declareTypeCnstr(tc);
    }
    // resolve function calls
    qc.funcs.resolve(qc);
    // resolve variable references
    qc.vars.resolve(qc);
    qc.raiseUnresolved();
    // check memoized functions (checkpoints are nondeterministic)
    if(debug == null) qc.funcs.checkMemo();

    final ContextScope cs = qc.code.ctxValue;
    if(cs != null && cs.expr.has(Flag.UPD)) throw UPCTX.get(qc.code.ctxInfo);

    if(qc.updating) {
      // check updating semantics if updating expressions exist
      for(final Closure func : state.constraints) {
        if(func.expr.has(Flag.UPD)) throw UPNOT_X.get(func.info(), "integrity constraint");
      }
      qc.funcs.checkUp();
      qc.vars.checkUp();
      qc.code.fields.checkUp();
      if(main != null) main.expr.checkUp();
      // check if main expression is updating
      qc.updating = main != null && main.expr.has(Flag.UPD);
    }
  }

  /**
   * Checks if a named item type has a constructor function.
   * @param type declared type
   * @return result of check
   */
  private static boolean cnstrType(final Type type) {
    final Type tp = type.deref();
    return tp.instanceOf(BasicType.ANY_ATOMIC_TYPE) &&
        !tp.oneOf(BasicType.ANY_ATOMIC_TYPE, BasicType.NOTATION);
  }

  /**
   * Declares a constructor function for a named item type.
   * @param tc constructor function information
   * @throws QueryException query exception
   */
  private void declareTypeCnstr(final TypeCnstr tc) throws QueryException {
    final TypeDecl td = tc.decl;
    final InputInfo ii = td.info;
    localVars.pushContext(false);
    final Params params = new Params();
    // generalized atomic type: cast the supplied argument to the declared type
    final SeqType st = td.seqType.type.seqType(Occ.ZERO_OR_ONE);
    params.add(new QNm(Keyword.VALUE.string), Types.ANY_ATOMIC_TYPE_ZO, new ContextValue(ii), ii);
    params.seqType(st).finish(qc, localVars);
    final Expr expr = new Cast(ii, new VarRef(null, params.vars()[0]), st);
    final VarScope vs = localVars.popContext();
    tc.funcs.add(qc.funcs.declare(new StaticFunc(td.name, params.seqType(), params.vars(),
        params.defaults(), expr, td.anns, vs, ii, tc.doc, st)));
  }

  // PROLOG =======================================================================================

  /**
   * Processes the declarations of the prolog.
   * @param root root node
   * @param end index after the last declaration
   * @throws QueryException query exception
   */
  private void prolog(final SyntaxNode root, final int end) throws QueryException {
    boolean imported = false;
    int offset = 0;
    for(int n = 0; n < end; n++) {
      final SyntaxNode node = root.child(n);
      comments(offset, node);
      offset = node.end;
      if(!setter(node)) {
        // modules are imported after the first part of the prolog
        if(!imported) {
          importModules();
          imported = true;
        }
        declaration(node);
      }
      doc = "";
    }
    if(!imported) importModules();

    // register serialization parameters; the parameter document is read when they are requested
    if(!sparams.isEmpty()) {
      final String key = SerializerOptions.PARAMETER_DOCUMENT.name();
      final Object[] document = sparams.remove(key);
      if(document != null) qc.output(key, document);
      final SerializerOptions sopts = new SerializerOptions();
      for(final Map.Entry<String, Object[]> entry : sparams.entrySet()) {
        final Object[] value = entry.getValue();
        sopts.parse(entry.getKey(), (String) value[0], (InputInfo) value[1], qc);
        qc.output(entry.getKey(), value);
      }
    }
  }

  /**
   * Processes the comments in front of a declaration or the query body.
   * @param start start offset
   * @param node declaration or query body
   */
  private void comments(final int start, final SyntaxNode node) {
    final boolean decl = switch(node.kind) {
      case FUNCTION_DECL, VAR_DECL, RECORD_DECL, TYPE_DECL -> true;
      default -> false;
    };
    for(int p = start; p < node.start;) {
      if(input[p] != '(' || input[p + 1] != ':') {
        p++;
        continue;
      }
      final int end = SyntaxTree.comment(input, p);
      if(input[p + 2] == '~') doc = string(substring(input, p + 3, end - 2));
      p = end;
      // the last comment is adopted by the declaration, the first one by the module
      if(moduleDoc.isEmpty() && !(decl && ws(substring(input, p, node.start)))) {
        moduleDoc = doc.trim();
        doc = "";
      }
    }
  }

  /**
   * Processes the header of a module or a declaration of the first part of the prolog.
   * @param node node
   * @return {@code false} if the declaration belongs to the second part
   * @throws QueryException query exception
   */
  private boolean setter(final SyntaxNode node) throws QueryException {
    switch(node.kind) {
      case VERSION_DECL -> {
        if(node.has(Keyword.ENCODING)) {
          final SyntaxNode encoding = node.last();
          final String error = Strings.checkEncoding(string(stringLiteral(encoding)));
          if(error != null) throw error(XQUERYENC2_X, encoding, error);
        }
      }
      case MODULE_DECL -> { }
      case NAMESPACE_DECL -> {
        final byte[] prefix = text(node.child(0)), uri = uriLiteral(node.child(1));
        if(sc.ns.resolveDeclared(prefix) != null) throw error(DUPLNSDECL_X, node.child(0), prefix);
        sc.ns.add(prefix, uri, info(node.child(0)));
        namespaces.put(prefix, uri);
      }
      case DEFAULT_NAMESPACE_DECL -> defaultNamespaceDecl(node);
      case BOUNDARY_SPACE_DECL -> {
        checkDuplicate(node, DUPLBOUND);
        sc.spaces = node.child(0).is(Keyword.PRESERVE);
      }
      case BASE_URI_DECL -> {
        checkDuplicate(node, DUPLBASE);
        sc.baseURI(string(uriLiteral(node.child(0))));
      }
      case CONSTRUCTION_DECL -> {
        checkDuplicate(node, DUPLCONS);
        sc.strip = node.child(0).is(Keyword.STRIP);
      }
      case ORDERING_DECL -> {
        checkDuplicate(node, DUPLORD);
        sc.ordered = node.child(0).is(Keyword.ORDERED);
      }
      case REVALIDATION_DECL -> {
        checkDuplicate(node, DUPLREVAL);
        if(!node.child(0).is(Keyword.SKIP)) throw error(NOREVAL, node.child(0));
      }
      case COPY_NAMESPACES_DECL -> {
        checkDuplicate(node, DUPLCOPYNS);
        sc.preserveNS = node.child(0).is(Keyword.PRESERVE);
        sc.inheritNS = node.child(1).is(Keyword.INHERIT);
      }
      case EMPTY_ORDER_DECL -> {
        checkDuplicate(node, DUPLORDEMP);
        sc.orderGreatest = node.child(0).is(Keyword.GREATEST);
      }
      case COLLATION_DECL -> {
        checkDuplicate(node, DUPLCOLL);
        sc.collation = collation(node.child(0), WHICHDEFCOLL_X);
      }
      case DECIMAL_FORMAT_DECL -> decimalFormatDecl(node);
      case FT_OPTION_DECL -> {
        // subsequent assignment required to enable duplicate checks
        final FTOpt fto = new FTOpt();
        final int ns = node.size();
        for(int n = 0; n < ns; n++) ftMatchOption(node.child(n), fto);
        sc.ftOpt().assign(fto);
      }
      case SCHEMA_IMPORT -> schemaImport(node);
      case MODULE_IMPORT -> moduleImport(node);
      default -> {
        return false;
      }
    }
    return true;
  }

  /**
   * Checks that a declaration occurs only once.
   * @param node node
   * @param error error for duplicate declarations
   * @throws QueryException query exception
   */
  private void checkDuplicate(final SyntaxNode node, final QueryError error) throws QueryException {
    if(!declared.add(node.kind)) throw error(error, node);
  }

  /**
   * Processes the "DefaultNamespaceDecl" rule.
   * @param node node
   * @throws QueryException query exception
   */
  private void defaultNamespaceDecl(final SyntaxNode node) throws QueryException {
    final SyntaxNode literal = node.last();
    final boolean elem = node.has(Keyword.ELEMENT);
    byte[] uri = normalize(stringLiteral(literal));
    final boolean any = elem && eq(uri, ANY_URI);
    if(!any) uri = uriLiteral(literal);
    if(eq(XML_URI, uri)) throw error(BINDXMLURI_X_X, literal, uri, XML);
    if(eq(XMLNS_URI, uri)) throw error(BINDXMLURI_X_X, literal, uri, XMLNS);

    if(!declared.add(elem ? Keyword.ELEMENT : Keyword.FUNCTION)) throw error(DUPLNS, node);
    if(elem) {
      sc.elemNsFixed = node.has(Keyword.FIXED);
      sc.elemNsAny = any;
      sc.elemNS = any || uri.length == 0 ? null : uri;
    } else {
      sc.funcNS = uri;
    }
  }

  /**
   * Processes the "DecimalFormatDecl" rule.
   * @param node node
   * @throws QueryException query exception
   */
  private void decimalFormatDecl(final SyntaxNode node) throws QueryException {
    // use empty name for default declaration
    final int ns = node.size();
    final boolean def = ns == 0 || node.child(0).kind == SyntaxKind.DECIMAL_FORMAT_PROPERTY;
    final byte[] name = (def ? QNm.EMPTY : qName(node.child(0), null)).unique();

    // check if format has already been declared
    if(sc.decFormats.get(name) != null) throw error(DECDUPL, node);

    // collect all property declarations
    final DecFormatOptions dfo = new DecFormatOptions();
    for(int n = def ? 0 : 1; n < ns; n++) {
      final SyntaxNode property = node.child(n);
      final String prop = string(text(property.child(0)));
      if(prop.equals(DecFormatOptions.FORMAT_NAME.name())) {
        throw error(FORMPROP_X, property, Options.unknown(prop));
      }
      if(dfo.get(prop) != null) throw error(DECDUPLPROP_X, property, prop);
      try {
        dfo.assign(prop, string(stringLiteral(property.child(1))));
      } catch(final BaseXException ex) {
        throw error(FORMPROP_X, property, ex);
      }
    }
    sc.decFormats.put(name, new DecFormatter(dfo, info(node)));
  }

  /**
   * Processes the "SchemaImport" rule.
   * @param node node
   * @throws QueryException query exception
   */
  private void schemaImport(final SyntaxNode node) throws QueryException {
    if(node.child(0).kind == SyntaxKind.NAME) {
      final byte[] prefix = text(node.child(0));
      if(eq(prefix, XML, XMLNS)) throw error(BINDXML_X, node.child(0), prefix);
      if(uriLiteral(node.child(1)).length == 0) throw error(NSEMPTY, node.child(1));
    }
    throw error(IMPLSCHEMA, node);
  }

  /**
   * Processes the "ModuleImport" rule.
   * @param node node
   * @throws QueryException query exception
   */
  private void moduleImport(final SyntaxNode node) throws QueryException {
    final boolean ns = node.child(0).kind == SyntaxKind.NAME;
    final SyntaxNode literal = node.child(ns ? 1 : 0);
    final byte[] uri = uriLiteral(literal);
    if(uri.length == 0) throw error(NSMODURI, literal);
    if(sc.imports.contains(uri)) throw error(DUPLMODULE_X, literal, uri);
    sc.imports.add(uri);

    // add non-default namespace
    if(ns) {
      final byte[] prefix = text(node.child(0)), su = sc.ns.resolveDeclared(prefix);
      if(su == null) {
        sc.ns.add(prefix, uri, info(node.child(0)));
        namespaces.put(prefix, uri);
      } else {
        final byte[] mu = sc.module == null ? null : sc.module.uri();
        if(!eq(su, uri) || !eq(mu, uri)) throw error(DUPLNSDECL_X, node.child(0), prefix);
      }
    }

    // check modules at specified locations
    final ModInfo mi = new ModInfo();
    for(int n = ns ? 2 : 1; n < node.size(); n++) mi.paths.add(uriLiteral(node.child(n)));
    if(mi.paths.isEmpty()) {
      // check module files that have been pre-declared by a test API
      final TokenList pths = qc.modules.declared(uri);
      if(pths != null) {
        pths.forEach(mi.paths::add);
        mi.declared = true;
      }
    }
    mi.uri = uri;
    mi.info = info(literal);
    modules.add(mi);
  }

  /**
   * Imports all modules.
   * @throws QueryException query exception
   */
  private void importModules() throws QueryException {
    for(final ModInfo mi : modules) {
      final String uri = string(mi.uri);
      // no paths specified: skip statically available modules; try to resolve module URI
      if(mi.paths.isEmpty() && !Functions.staticURI(mi.uri) &&
          !qc.resources.modules().addImport(uri, this, mi.info)) throw WHICHMOD_X.get(mi.info, uri);
      // parse supplied paths
      for(final byte[] pth : mi.paths) {
        // modules pre-declared by the caller require no permissions, unless the code is untrusted
        if(!mi.declared || !sc.maxPerm.has(Perm.ADMIN)) checkExternal(string(pth), mi.info);
        module(string(pth), uri, mi.info);
      }
    }
  }

  @Override
  public void checkExternal(final String location, final InputInfo info) throws QueryException {
    if(!sc.maxPerm.has(Perm.ADMIN)) throw EXTERNALRESOURCE_X.get(info, location);
    if(!qc.access && !qc.user().has(Perm.ADMIN)) {
      throw BASEX_PERMISSION_X_X.get(info, Perm.ADMIN, location);
    }
  }

  @Override
  public void module(final String path, final String uri, final InputInfo info)
      throws QueryException {

    final IO io = sc.location(path, uri, info);
    if(io == null) throw WHICHMODFILE_X.get(info, path);
    final byte[] tPath = qc.modules.path(io);

    // check if module has already been parsed
    final byte[] tUri = token(uri), pUri = qc.modules.uri(tPath);
    if(pUri != null) {
      if(!eq(tUri, pUri)) throw WRONGMODULE_X_X_X.get(info, io.name(), uri, pUri);
    } else {
      qc.modules.uri(tPath, tUri);

      // adopt shared module, or read and parse it
      if(qc.modules.files != null) qc.modules.files.add(IO.get(string(tPath)));
      final SharedModules shared = qc.modules.shared;
      LibraryModule lib;
      try {
        lib = shared != null ? shared.library(io, qc) : null;
        if(lib == null) lib = new ModuleBuilder(io.readString(), io.path(), qc, null, state).
            libraryModule(false);
      } catch(final IOException ex) {
        throw WHICHMODFILE_X.get(info, io).cause(ex);
      }

      // check if import and declaration URI match
      qc.modules.library(tPath, lib);
      final byte[] muri = lib.sc.module.uri();
      if(!uri.equals(string(muri))) throw WRONGMODULE_X_X_X.get(info, io.name(), uri, muri);
    }
  }

  /**
   * Processes a declaration of the second part of the prolog.
   * @param node node
   * @throws QueryException query exception
   */
  private void declaration(final SyntaxNode node) throws QueryException {
    switch(node.kind) {
      case CONTEXT_VALUE_DECL -> contextValueDecl(node);
      case OPTION_DECL -> optionDecl(node.child(0), node.child(1));
      case VAR_DECL -> varDecl(node);
      case FUNCTION_DECL -> functionDecl(node);
      case TYPE_DECL -> typeDecl(node);
      case RECORD_DECL -> recordDecl(node);
      default -> throw Util.notExpected(node.kind);
    }
  }

  /**
   * Processes the "ContextValueDecl" rule.
   * @param node node
   * @throws QueryException query exception
   */
  private void contextValueDecl(final SyntaxNode node) throws QueryException {
    final InputInfo ii = info(node.child(0));
    if(sc.module == null) qc.code.ctxInfo = ii;
    final boolean item = node.child(0).is(Keyword.ITEM);
    checkDuplicate(node, DUPLVALUE);

    final SeqType cst = sc.ctxType;
    SeqType st = cst != null ? cst : item ? Types.ITEM_O : Types.ITEM_ZM;
    final SyntaxNode asType = node.child(SyntaxKind.AS_TYPE), value = node.last();
    if(asType != null) {
      final SyntaxNode type = asType.child(0);
      st = item ? itemType(type).seqType() : sequenceType(type);
      sc.ctxType = st;
      if(sc.module == null) qc.code.ctxType = st;
    }

    if(value.kind == SyntaxKind.EXTERNAL) return;
    if(node.child(SyntaxKind.EXTERNAL) == null) qc.code.finalCtx = true;

    localVars.pushContext(false);
    final Expr expr = expr(value);
    final VarScope vs = localVars.popContext();
    qc.code.ctxValue = new ContextScope(expr, st, vs, sc, ii, doc);

    if(sc.module != null) throw error(DECITEM, node);
  }

  /**
   * Processes the "VarDecl" rule.
   * @param node node
   * @throws QueryException query exception
   */
  private void varDecl(final SyntaxNode node) throws QueryException {
    final AnnList anns = annotations(node);
    final int n = anns.size();
    // variables cannot be updating
    if(anns.contains(Annotation.UPDATING)) throw error(UPDATINGVAR, node.child(n));
    anns.check(true, true);

    final Var var = newVar(node.child(n));
    if(!anns.contains(Annotation.PRIVATE) && sc.module != null && !var.name.eqUri(sc.module)) {
      throw MODULENS_X.get(var.info, var);
    }

    localVars.pushContext(false);
    final boolean external = node.child(SyntaxKind.EXTERNAL) != null;
    final SyntaxNode value = node.last();
    Expr expr = null;
    if(value.kind != SyntaxKind.EXTERNAL) {
      declaration = string(var.name.varString());
      expr = checkpoint(value, Checkpoint.Kind.VARIABLE, declaration);
      declaration = null;
    }
    final VarScope vs = localVars.popContext();
    vars.add(qc.vars.declare(new StaticVar(var, expr, anns, external, vs, doc, false)));
  }

  /**
   * Processes the "FunctionDecl" rule.
   * @param node node
   * @throws QueryException query exception
   */
  private void functionDecl(final SyntaxNode node) throws QueryException {
    final AnnList anns = annotations(node).check(false, true);
    final int n = anns.size();
    final SyntaxNode nm = node.child(n), body = node.last();
    final InputInfo ii = info(nm);
    final QNm name = qName(nm, sc.funcNS);
    if(!anns.contains(Annotation.PRIVATE) && sc.module != null && !name.eqUri(sc.module)) {
      throw MODULENS_X.get(ii, name.prefixString());
    }

    localVars.pushContext(false);
    final Params params = paramList(node, n + 1);
    // input info of the body will refer to this, even after inlining
    declaration = Strings.concat(name.prefixString(), '#', params.size());
    final Expr expr = body.kind == SyntaxKind.EXTERNAL ? null :
      checkpoint(body, Checkpoint.Kind.FUNCTION, declaration);
    if(expr instanceof final Checkpoint cp)
      cp.position.function = debug.position(ii, nm.start, nm.end, true, true);
    declaration = null;
    final VarScope vs = localVars.popContext();
    final byte[] uri = name.uri();
    if(NSGlobal.reserved(uri) || Functions.builtIn(name) != null) {
      throw FNRESERVED_X.get(ii, name.prefixString());
    }
    funcs.add(qc.funcs.declare(new StaticFunc(name, params.seqType(), params.vars(),
        params.defaults(), expr, anns, vs, ii, doc, null)));
  }

  /**
   * Processes the "ItemTypeDecl" rule.
   * @param node node
   * @throws QueryException query exception
   */
  private void typeDecl(final SyntaxNode node) throws QueryException {
    final AnnList anns = annotations(node);
    final int n = anns.size();
    final SyntaxNode nm = node.child(n);
    final InputInfo ii = info(nm);
    final QNm qn = checkTypeName(nm, anns);
    // collect referenced type names to detect cyclic or self-referential declarations
    final QNmSet refs = new QNmSet();
    currentTypeDeps = refs;
    final SeqType st = itemType(node.child(n + 1)).seqType();
    currentTypeDeps = null;
    state.typeCnstrs.add(new TypeCnstr(declareType(qn, st, refs, anns, ii), doc, funcs));
  }

  /**
   * Checks the name and the annotations of a type declaration.
   * @param node name
   * @param anns annotations
   * @return type name
   * @throws QueryException query exception
   */
  private QNm checkTypeName(final SyntaxNode node, final AnnList anns) throws QueryException {
    // types cannot be updating
    if(anns.contains(Annotation.UPDATING)) throw error(UPDATINGTYPE, node);
    anns.check(false, true);

    final QNm qn = qName(node, nsScope.typeNS());
    if(sc.types.contains(qn) || derived.contains(qn)) {
      throw error(DUPLTYPE_X, node, qn.prefixString());
    }
    if(NSGlobal.reserved(qn.uri())) throw error(TYPERESERVED_X, node, qn.prefixString());
    return qn;
  }

  /**
   * Processes the "LabeledRecordTypeDecl" rule.
   * @param node node
   * @throws QueryException query exception
   */
  private void recordDecl(final SyntaxNode node) throws QueryException {
    final AnnList anns = annotations(node);
    int n = anns.size();
    final SyntaxNode nm = node.child(n++);
    final int ns = node.size();
    final InputInfo ii = info(nm);
    final QNm qn = checkTypeName(nm, anns);
    final QNm base = n < ns && node.child(n).kind == SyntaxKind.RECORD_EXTENDS ?
      qName(node.child(n++).child(0), nsScope.typeNS()) : null;

    final TokenObjectMap<ShapeField> fields = new TokenObjectMap<>();
    final TokenSet untyped = new TokenSet();
    for(; n < ns && node.child(n).kind == SyntaxKind.RECORD_FIELD; n++) {
      final SyntaxNode field = node.child(n);
      final int fs = field.size();
      // optional keyword, name, optional type, optional expression
      final boolean fixed = field.child(0).is(Keyword.FIXED);
      int f = fixed ? 1 : 0;
      final SyntaxNode fn = field.child(f++);
      final byte[] name = text(fn);
      final SeqType seqType = f < fs && field.child(f).kind == SyntaxKind.AS_TYPE ?
        sequenceType(field.child(f++).child(0)) : null;
      if(fields.contains(name)) throw error(DUPFIELD_X, fn, name);
      Expr init = null;
      if(f < fs) {
        // the initializing expression is evaluated like the one of a global variable
        localVars.pushContext(false);
        final Expr expr = expr(field.child(f));
        final VarScope vs = localVars.popContext();
        final QNm vn = new QNm(concat(qn.string(), cpToken('?'), name), qn.uri());
        init = qc.code.fields.declare(new Var(vn, seqType, qc, info(fn)), expr, vs);
      }
      if(seqType == null) untyped.add(name);
      fields.put(name, new ShapeField(seqType, init, fixed));
    }
    // the integrity constraint is a focus function, bound to a variable like a field initializer
    Expr constraint = null;
    if(n < ns) {
      final SyntaxNode where = node.child(n);
      localVars.pushContext(false);
      final Closure func = focusFunction(AnnList.EMPTY, where);
      state.constraints.add(func);
      final QNm vn = new QNm(concat(qn.string(), token("?where")), qn.uri());
      constraint = qc.code.fields.declare(new Var(vn, null, qc, info(where)), func,
          localVars.popContext());
    }
    final RecordDecl rd = new RecordDecl(this, qn, base, fields, untyped, anns, constraint, doc,
        ii);
    if(base != null) derived.put(qn, rd);
    else declareRecord(rd, fields, null);
  }

  /**
   * Declares derived record types, after their base record types.
   * @param exts derived record types
   * @param defer defer declarations whose base types are unknown
   * @throws QueryException query exception
   */
  private static void declareDerived(final QNmMap<RecordDecl> exts, final boolean defer)
      throws QueryException {
    if(exts.isEmpty()) return;
    final Cycles<RecordDecl> cycles = new Cycles<>() {
      @Override
      protected Iterable<RecordDecl> next(final RecordDecl ext) {
        final RecordDecl base = exts.get(ext.base);
        return base != null ? Collections.singletonList(base) : Collections.emptyList();
      }
      @Override
      protected void finish(final RecordDecl ext) throws QueryException {
        ext.builder.declareDerived(ext, defer);
      }
      @Override
      protected QueryException error(final RecordDecl ext) {
        return RECORDBASE_X.get(ext.info, ext.base.prefixString());
      }
    };
    for(final RecordDecl ext : exts.values()) cycles.visit(ext);
  }

  /**
   * Declares a derived record type.
   * @param rd derived record type
   * @param defer defer the declaration if the base type is unknown
   * @throws QueryException query exception
   */
  private void declareDerived(final RecordDecl rd, final boolean defer) throws QueryException {
    // references in item type declarations are resolved later
    Type tp = sc.type(rd.base);
    for(final QNmSet names = new QNmSet(); tp instanceof final TypeRef ref && !ref.resolved() &&
        names.add(ref.name());) tp = sc.type(ref.name());
    // the base type may be declared by a module that is still being processed (cyclic imports)
    if(defer && (tp == null || TypeRef.unresolved(tp))) {
      state.derived.put(rd.name, rd);
      return;
    }
    if(!(tp != null && tp.deref() instanceof final RecordType ext) || ext.any()) {
      throw RECORDBASE_X.get(rd.info, rd.base.prefixString());
    }
    // inherited fields come first; redeclared fixed fields keep their position
    final TokenObjectMap<ShapeField> fields = new TokenObjectMap<>(), efields = ext.fields();
    for(final byte[] key : efields) fields.put(key, efields.get(key));
    for(final byte[] key : rd.fields) {
      ShapeField field = rd.fields.get(key);
      final ShapeField ef = fields.get(key);
      if(ef != null) {
        if(!ef.isFixed() || !field.isFixed()) throw DUPFIELD_X.get(rd.info, key);
        final SeqType fst = field.seqType(), est = ef.seqType();
        if(rd.untyped.contains(key)) {
          // the initializing expression is coerced to the inherited type
          ((StaticVarRef) field.init()).declType(est);
          field = field.with(est);
        } else if(!fst.instanceOf(est)) {
          throw RECORDFIELD_X_X_X.get(rd.info, key, est, fst);
        }
      }
      fields.put(key, field);
    }
    final RecordType rt = declareRecord(rd, fields, ext);
    // references of a deferred declaration were not resolved within the module
    final TypeRef ref = typeRefs.get(rd.name);
    if(ref != null) ref.resolve(rt);
  }

  /**
   * Declares a labeled record type and its constructor function.
   * @param rd record declaration
   * @param fields all fields, including inherited ones
   * @param base base record type (can be {@code null})
   * @return record type
   * @throws QueryException query exception
   */
  private RecordType declareRecord(final RecordDecl rd, final TokenObjectMap<ShapeField> fields,
      final RecordType base) throws QueryException {
    // records of different declarations are different types
    final RecordType rt = new RecordType(fields, rd.name, rd.anns, recordIdentity, rd.constraint,
        base);
    // record types may be recursive: references are not followed
    declareType(rd.name, rt.seqType(), new QNmSet(), rd.anns, rd.info);
    declareRecordCnstr(rt, rd.doc, rd.info);
    return rt;
  }

  /**
   * Declares a named item type.
   * @param qn type name
   * @param st declared type
   * @param refs names of the referenced types
   * @param anns annotations
   * @param ii input info
   * @return type declaration
   * @throws QueryException query exception
   */
  private TypeDecl declareType(final QNm qn, final SeqType st, final QNmSet refs,
      final AnnList anns, final InputInfo ii) throws QueryException {
    final TypeDecl td = new TypeDecl(qn, st, refs, anns, ii);
    qc.modules.type(td);
    sc.types.put(qn, td);
    return td;
  }

  /**
   * Declares a record constructor function for the specified record type.
   * @param rt record type
   * @param xqdoc documentation
   * @param ii input info
   * @throws QueryException query exception
   */
  private void declareRecordCnstr(final RecordType rt, final String xqdoc, final InputInfo ii)
      throws QueryException {

    // fixed fields are no parameters
    final TokenObjectMap<ShapeField> fields = rt.fields();
    final int fs = fields.size();
    localVars.pushContext(false);
    final Params params = new Params();
    for(int f = 1; f <= fs; f++) {
      final ShapeField rf = fields.value(f);
      if(!rf.isFixed()) params.add(new QNm(fields.key(f)), rf.seqType(), rf.init(), ii);
    }
    params.seqType(rt.seqType()).finish(qc, localVars);

    // fixed fields are assigned the values of their initializing expressions
    final Var[] pv = params.vars();
    final Expr[] args = new Expr[fs];
    for(int f = 1, p = 0; f <= fs; f++) {
      final ShapeField rf = fields.value(f);
      args[f - 1] = rf.isFixed() ? rf.init() : new VarRef(null, pv[p++]);
    }
    final Expr expr = ShapeConstructor.get(ii, rt, args);
    final VarScope vs = localVars.popContext();
    funcs.add(qc.funcs.declare(new StaticFunc(rt.name(), params.seqType(), pv, params.defaults(),
        expr, rt.anns(), vs, ii, xqdoc, null)));
  }
}
