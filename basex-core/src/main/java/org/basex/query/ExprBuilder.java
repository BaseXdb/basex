package org.basex.query;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;
import static org.basex.util.Token.normalize;
import static org.basex.util.ft.FTFlag.*;

import java.math.*;
import java.util.*;

import org.basex.core.*;
import org.basex.core.locks.*;
import org.basex.io.*;
import org.basex.query.ann.*;
import org.basex.query.debug.*;
import org.basex.query.expr.*;
import org.basex.query.expr.List;
import org.basex.query.expr.constr.*;
import org.basex.query.expr.ft.*;
import org.basex.query.expr.gflwor.*;
import org.basex.query.expr.path.*;
import org.basex.query.func.*;
import org.basex.query.func.fn.*;
import org.basex.query.parse.*;
import org.basex.query.up.expr.*;
import org.basex.query.up.expr.Insert.*;
import org.basex.query.util.*;
import org.basex.query.util.collation.*;
import org.basex.query.util.hash.*;
import org.basex.query.util.list.*;
import org.basex.query.util.parse.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.ft.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;
import org.basex.util.options.*;
import org.basex.util.similarity.*;

/**
 * Creates expressions from the syntax tree of a query.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
class ExprBuilder {
  /** Name that is no type. */
  private static final byte[] ENUMERATION = token(Keyword.ENUM);
  /** Constant function call. */
  private static final byte[] TRUE_CALL = token("true()");
  /** Constant function call. */
  private static final byte[] FALSE_CALL = token("false()");

  /** Query context. */
  final QueryContext qc;
  /** Static context. */
  final StaticContext sc;
  /** UTF-8 input with normalized line endings. */
  final byte[] input;
  /** Input positions. */
  private final InputPositions positions;
  /** Local variables. */
  final LocalVars localVars;
  /** Debug session (can be {@code null}). */
  final DebugSession debug;

  /** Options. */
  final QNmMap<String> options = new QNmMap<>();
  /** Output declarations. */
  final HashMap<String, Object[]> sparams = new HashMap<>();
  /** References to named types (resolved after all type declarations have been processed). */
  final QNmMap<TypeRef> typeRefs = new QNmMap<>();
  /** Map key types and cast targets that refer to a named type. */
  final ArrayList<DeferredRef> deferred = new ArrayList<>();

  /** Type names referenced by the current item type (can be {@code null}). */
  QNmSet currentTypeDeps;
  /** Statically known namespaces at the current position. */
  NSScope nsScope;
  /** Current function or variable declaration (can be {@code null}). */
  String declaration;
  /** Range error for literal 2^63, which is valid if negated (can be {@code null}). */
  private Expr minError;
  /** Line of a predicate at whose operands and parts the debugger does not stop. */
  private int predLine;

  /**
   * Type reference that is checked after all modules have been processed.
   * @param ref type reference
   * @param info input info of the reference
   * @param cast cast target or map key type
   */
  record DeferredRef(TypeRef ref, InputInfo info, boolean cast) { }

  /** Roles of expressions at which the debugger can stop. */
  private enum Role {
    /** Condition of a branch, or cleanup code: always stop. */
    CONDITION,
    /** Operand of a clause: skip literals. */
    OPERAND,
    /** Result of a body, clause or branch, or member of such a sequence: always stop. */
    RESULT,
    /** Operand or part of an expression: only step into, skip constants and references. */
    PART
  }

  /**
   * Constructor.
   * @param query query string
   * @param uri base URI (can be {@code null}; only passed on if not bound to static context yet)
   * @param qc query context
   * @param sc static context (can be {@code null})
   */
  ExprBuilder(final String query, final String uri, final QueryContext qc,
      final StaticContext sc) {

    this.qc = qc;
    this.sc = sc != null ? sc : new StaticContext(qc);
    if(uri != null) this.sc.baseURI(uri, true);
    nsScope = new NSScope(this.sc);
    localVars = new LocalVars(qc, this.sc);
    debug = qc.debug();
    input = SyntaxTree.input(query);
    final IO baseIO = this.sc.baseIO();
    final String path = this.sc.modulePath != null ? this.sc.modulePath :
      baseIO == null ? null : baseIO.path();
    positions = new InputPositions(input, path);
    if(debug != null) debug.source(path, input);
  }

  /**
   * Creates a sequence type.
   * @return sequence type
   * @throws QueryException query exception
   */
  final SeqType seqType() throws QueryException {
    try {
      final SyntaxTree tree = QueryParser.parseType(input);
      checkSyntax(tree);
      final SeqType st = sequenceType(tree.root);
      for(final QNm name : typeRefs) throw TYPEUNKNOWN_X.get(null, BasicType.similar(name));
      return st;
    } catch(final QueryException ex) {
      throw CASTTYPE_X.get(null, ex.getLocalizedMessage()).cause(ex);
    }
  }

  // DECLARATIONS =================================================================================

  /**
   * Processes the leading annotations of a node.
   * @param node parent node
   * @return annotations (one for each node)
   * @throws QueryException query exception
   */
  final AnnList annotations(final SyntaxNode node) throws QueryException {
    AnnList anns = AnnList.EMPTY;
    for(final SyntaxNode child : node.children) {
      final boolean ann = child.kind == SyntaxKind.ANNOTATION;
      if(!ann && !child.is(Keyword.UPDATING)) break;
      anns = anns.attach(ann ? annotation(child, anns) :
        new Ann(info(child), Annotation.UPDATING, Empty.VALUE));
      if(anns.contains(Annotation.UPDATING)) qc.updating();
    }
    return anns;
  }

  /**
   * Creates an annotation.
   * @param node node
   * @param anns existing annotations
   * @return annotation
   * @throws QueryException query exception
   */
  private Ann annotation(final SyntaxNode node, final AnnList anns) throws QueryException {
    final InputInfo ii = info(node);
    final QNm name = qName(node.child(0), XQ_URI);
    final ItemList items = new ItemList();
    final int ns = node.size();
    for(int n = 1; n < ns; n++) items.add(literal(node.child(n)));

    // check if annotation is a pre-defined one
    final Annotation def = Annotation.get(name);
    final java.util.function.Function<Object, Object> ai = n -> concat(cpToken('%'), n);
    if(def == null) {
      // reject unknown annotations with pre-defined namespaces, ignore others
      final byte[] uri = name.uri();
      if(NSGlobal.prefix(uri).length != 0 && !eq(uri, LOCAL_URI, ERROR_URI)) {
        Object hnt = name.string();
        final String removed = eq(uri, OUTPUT_URI) ? Removed.option(string(name.local())) : null;
        if(removed != null) {
          hnt = Util.info("% (%)", hnt, removed);
        } else {
          hnt = Strings.similar(hnt, Annotation.similar(name),
            a -> ai.apply(name.withLocal(a.name.local())));
        }
        throw (NSGlobal.reserved(uri) ? ANNRESERVED_X : BASEX_ANN1_X).get(ii, ai.apply(hnt));
      }
      return new Ann(ii, name, items.value());
    }

    if(def.single && anns.contains(def)) throw BASEX_ANN3_X.get(ii, ai.apply(name.string()));
    final int is = items.size();
    final IntList arities = Functions.checkArity(is, def.minMax[0], def.minMax[1]);
    if(arities != null) {
      throw BASEX_ANN2_X_X.get(ii, ai.apply(def), arity(QueryError.arguments(is), arities));
    }
    final int al = def.params.length;
    for(int i = 0; i < is; i++) {
      final BasicType type = def.params[Math.min(al - 1, i)];
      final Item item = items.get(i);
      if(!item.type.instanceOf(type)) {
        throw BASEX_ANN_X_X_X.get(ii, ai.apply(def), type, item.seqType());
      }
    }
    return new Ann(ii, def, items.value());
  }

  /**
   * Processes the "OptionDecl" rule.
   * @param nm name
   * @param literal value
   * @throws QueryException query exception
   */
  final void optionDecl(final SyntaxNode nm, final SyntaxNode literal) throws QueryException {
    final QNm qname = qName(nm, XQ_URI);
    final String name = string(qname.local()), value = string(stringLiteral(literal));
    final byte[] uri = qname.uri();

    if(eq(uri, OUTPUT_URI)) {
      // output declaration
      if(sc.module != null) throw error(OUTPUTLIB_X, nm, name);
      if(sparams.put(name, new Object[] { value, info(nm) }) != null) {
        throw error(OUTDUPL_X, nm, name);
      }
    } else if(eq(uri, DB_URI)) {
      // project-specific declaration
      if(sc.module != null) throw error(BASEX_OPTIONSLIB_X, nm, name);
      qc.options.add(name, value, info(nm));
    } else if(eq(uri, BASEX_URI)) {
      // query-specific options
      if(!name.equals("lock")) throw error(BASEX_OPTIONSINV_X, nm, name);
      for(final String lock : Locking.queryLocks(token(value))) qc.code.locks.add(lock);
    } else if(eq(uri, XQ_URI) && name.equals("arithmetic-mode")) {
      // arithmetic mode of the current module
      sc.decimal = value.equals("decimal");
      if(!sc.decimal && !value.equals("double")) {
        throw error(BASEX_OPTIONS_X, literal,
            Util.info(Text.OPT_ONEOF_X_X_X, name, value, "decimal, double"));
      }
    }
    // ignore unknown options
    options.put(qname, value);
  }

  /**
   * Processes the "ParamList" and "ParamListWithDefaults" rules and the result type.
   * @param node parent node
   * @param index index of the parameter list
   * @return parameters
   * @throws QueryException query exception
   */
  final Params paramList(final SyntaxNode node, final int index) throws QueryException {
    final Params params = new Params();
    for(final SyntaxNode param : node.child(index).children) {
      final SyntaxNode var = param.child(0);
      final QNm name = qName(var.child(0), null);
      final SeqType type = var.size() > 1 ? sequenceType(var.child(1)) : null;
      final Expr expr = param.size() > 1 ? expr(param.child(1)) : null;
      params.add(name, type, expr, info(var));
    }
    final SeqType type = node.size() > index + 2 ? sequenceType(node.child(index + 1)) : null;
    return params.seqType(type).finish(qc, localVars);
  }

  // EXPRESSIONS ==================================================================================

  /**
   * Creates an expression.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  final Expr expr(final SyntaxNode node) throws QueryException {
    return switch(node.kind) {
      case STRING -> Str.get(stringLiteral(node));
      case INTEGER, HEX_INTEGER, BINARY_INTEGER -> integer(node);
      case DECIMAL, DOUBLE, BOOLEAN_LITERAL, NEGATIVE_LITERAL, QNAME_LITERAL -> literal(node);
      case VAR_REF -> varRef(node);
      case CONTEXT_VALUE -> new ContextValue(info(node));
      case PARENTHESIZED, ENCLOSED, ORDERED -> enclosed(node);
      case SEQUENCE -> new List(info(node), exprs(node, n -> expr(n, Role.PART)));
      case FUNCTION_CALL -> functionCall(node);
      case FUNCTION_REF -> functionRef(node);
      case INLINE_FUNCTION -> inlineFunction(node);
      case POSTFIX -> postfix(node);
      case LOOKUP -> lookup(node, new ContextValue(info(node)));
      case ARROWS -> arrow(node);
      case NAME, URI_NAME, WILDCARD, LOCAL_WILDCARD, PREFIX_WILDCARD, URI_WILDCARD, KIND_TEST,
        STEP -> Path.get(info(node), null, axisStep(node));
      case PATH -> path(node);
      case SIMPLE_MAP -> new CachedMap(info(node), mapping(node));

      case OR -> new Or(info(node), exprs(node, n -> expr(n, Role.PART)));
      case AND -> new And(info(node), exprs(node, n -> expr(n, Role.PART)));
      case COMPARISON -> comparison(node);
      case OTHERWISE -> new Otherwise(info(node), exprs(node, n -> expr(n, Role.PART)));
      case CONCAT -> new Concat(info(node), exprs(node, n -> part(n, node)));
      case RANGE -> new Range(info(node), expr(node.child(0)), expr(node.child(1)));
      case ADDITIVE, MULTIPLICATIVE -> arithmetic(node);
      case UNION -> new Union(info(node), exprs(node, this::expr));
      case INTERSECT_EXCEPT -> intersectExcept(node);
      case BUT_WITH -> butWith(node);
      case INSTANCE -> new Instance(info(node), expr(node.child(0)), sequenceType(node.child(1)));
      case TREAT -> new Treat(info(node), expr(node.child(0)), sequenceType(node.child(1)));
      case COERCE -> new TypeCheck(info(node), expr(node.child(0)), sequenceType(node.child(1)));
      case CASTABLE -> new Castable(info(node), expr(node.child(0)), castTarget(node.child(1)));
      case CAST -> new Cast(info(node), expr(node.child(0)), castTarget(node.child(1)));
      case TRANSFORM_WITH -> transformWith(node);
      case PIPELINE -> new Pipeline(info(node), mapping(node));
      case UNARY -> unary(node);
      case VALIDATE -> throw error(IMPLVAL, node);
      case EXTENSION -> extension(node);

      case FLWOR -> flwor(node);
      case QUANTIFIED -> quantified(node);
      case SWITCH -> switchh(node);
      case TYPESWITCH -> typeswitch(node);
      case IF -> iff(node);
      case TRY -> tryCatch(node);

      case MAP -> map(node);
      case ARRAY -> node.size() == 0 ? XQArray.empty() :
        new CArray(info(node), exprs(node, n -> expr(n, Role.PART)));
      case CURLY_ARRAY -> curlyArray(node);
      case STRING_TEMPLATE, STRING_CONSTRUCTOR -> stringTemplate(node);
      case DIR_ELEMENT -> dirElement(node);
      case DIR_COMMENT -> new CComm(info(node), false,
          Str.get(Arrays.copyOfRange(input, node.start + 4, node.end - 3)));
      case DIR_PI -> new CPI(info(node), false, Str.get(text(node.child(0))),
          Str.get(text(node.child(1))));
      case COMP_DOCUMENT -> new CDoc(info(node), false, expr(node.child(0), Role.PART));
      case COMP_ELEMENT -> {
        final Expr name = compName(node.child(0), nsScope.elemNS());
        final Atts inherited = nsScope.inherited();
        yield new CElem(info(node), true, name, new Atts(), inherited, inherited,
            expr(node.child(1), Role.PART));
      }
      case COMP_ATTRIBUTE -> new CAttr(info(node), true, compName(node.child(0), null),
          expr(node.child(1), Role.PART));
      case COMP_NAMESPACE -> new CNSpace(info(node), true, compNCName(node.child(0)),
          enclosed(node.child(1)));
      case COMP_TEXT -> new CTxt(info(node), expr(node.child(0), Role.PART));
      case COMP_COMMENT -> new CComm(info(node), true, expr(node.child(0), Role.PART));
      case COMP_PI -> new CPI(info(node), true, compNCName(node.child(0)),
          expr(node.child(1), Role.PART));

      case INSERT, DELETE, RENAME, REPLACE -> update(node);
      case COPY_MODIFY -> copyModify(node);
      case UPDATING_CALL -> updatingCall(node);
      case FT_CONTAINS -> ftContains(node);
      default -> throw Util.notExpected(node.kind);
    };
  }

  /**
   * Creates expressions for all children.
   * @param node node
   * @param func function for creating the expression of a child
   * @return expressions
   * @throws QueryException query exception
   */
  private static Expr[] exprs(final SyntaxNode node, final QueryFunction<SyntaxNode, Expr> func)
      throws QueryException {
    final int ns = node.size();
    final Expr[] exprs = new Expr[ns];
    for(int n = 0; n < ns; n++) exprs[n] = func.apply(node.child(n));
    return exprs;
  }

  /**
   * Creates the operands of a mapping or pipeline.
   * @param node node
   * @return expressions
   * @throws QueryException query exception
   */
  private Expr[] mapping(final SyntaxNode node) throws QueryException {
    final int ns = node.size();
    final Expr[] exprs = new Expr[ns];
    for(int n = 0; n < ns; n++) {
      final SyntaxNode child = node.child(n);
      // no checkpoint after a literal: preserve static database names and index rewritings
      exprs[n] = n == 0 || literalNode(node.child(n - 1)) ? expr(child) : expr(child, Role.PART);
    }
    return exprs;
  }

  /**
   * Creates the expression of a node with at most one child.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  final Expr enclosed(final SyntaxNode node) throws QueryException {
    return node.size() == 0 ? Empty.VALUE : expr(node.child(0));
  }

  /**
   * Creates an expression at which the debugger can stop.
   * @param node node, possibly enclosed by braces
   * @param role role
   * @return expression
   * @throws QueryException query exception
   */
  private Expr expr(final SyntaxNode node, final Role role) throws QueryException {
    return checkpoint(node, Checkpoint.Kind.EXPR, "", role);
  }

  /**
   * Creates a body or the value of a variable at which the debugger can stop.
   * @param node node, possibly enclosed by braces
   * @param kind kind of checkpoint
   * @param label function or variable (can be empty)
   * @return expression
   * @throws QueryException query exception
   */
  final Expr checkpoint(final SyntaxNode node, final Checkpoint.Kind kind, final String label)
      throws QueryException {
    return checkpoint(node, kind, label,
        kind == Checkpoint.Kind.VARIABLE ? Role.OPERAND : Role.RESULT);
  }

  /**
   * Creates an expression at which the debugger can stop.
   * @param node node, possibly enclosed by braces
   * @param kind kind of checkpoint
   * @param label function or variable (can be empty)
   * @param role role
   * @return expression
   * @throws QueryException query exception
   */
  private Expr checkpoint(final SyntaxNode node, final Checkpoint.Kind kind, final String label,
      final Role role) throws QueryException {
    if(node.kind == SyntaxKind.ENCLOSED || node.kind == SyntaxKind.RECORD_WHERE) {
      return node.size() == 0 ? Empty.VALUE :
        checkpoint(node.child(0), kind, label, role);
    }
    if(debug == null) return expr(node);

    if(!stops(node, role)) return expr(node);

    SyntaxNode seq = node;
    while(seq.kind == SyntaxKind.PARENTHESIZED && seq.size() == 1) seq = seq.child(0);
    final boolean members = seq.kind == SyntaxKind.SEQUENCE && role == Role.RESULT;
    final Expr expr = members ?
      new List(info(seq), exprs(seq, n -> expr(n, Role.RESULT))) : expr(node);
    final boolean nested = members || nested(seq), operand = switch(seq.kind) {
      case SEQUENCE, AND, OR, OTHERWISE -> stops(seq.child(0), Role.PART);
      default -> false;
    };
    final boolean into = !nested && !operand;
    final boolean over = !nested && role != Role.PART;
    return checkpoint(node, expr, kind, label, into, over);
  }

  /**
   * Creates a checkpoint for an expression.
   * @param node node
   * @param expr expression
   * @param kind kind of checkpoint
   * @param label function or variable (can be empty)
   * @param into indicates if stepping into expressions stops
   * @param over indicates if the other steps stop
   * @return checkpoint
   */
  private Checkpoint checkpoint(final SyntaxNode node, final Expr expr, final Checkpoint.Kind kind,
      final String label, final boolean into, final boolean over) {
    final InputInfo ii = info(node);
    final Var[] vars = localVars.visible();
    final int vl = vars.length;
    final Expr[] refs = new Expr[vl];
    for(int v = 0; v < vl; v++) refs[v] = new VarRef(ii, vars[v]);
    return new Checkpoint(expr.info(ii), expr, kind, label,
        debug.position(ii, node.start, node.end, into, over), vars, refs);
  }

  /**
   * Creates a part of an expression at which the debugger can stop if it has its own line.
   * @param node node
   * @param parent node of the enclosing expression
   * @return expression
   * @throws QueryException query exception
   */
  private Expr part(final SyntaxNode node, final SyntaxNode parent) throws QueryException {
    return ownLine(node, parent) ? expr(node, Role.PART) : expr(node);
  }

  /**
   * Indicates if a debugged expression does not start on the line of the enclosing expression.
   * @param node node
   * @param parent node of the enclosing expression
   * @return result of check
   */
  private boolean ownLine(final SyntaxNode node, final SyntaxNode parent) {
    // no checkpoints on the line of the parent: preserve optimizations
    return debug != null && info(node).line() != info(parent).line();
  }

  /**
   * Indicates if an expression gets a checkpoint.
   * @param node node
   * @param role role
   * @return result of check
   */
  private boolean stops(final SyntaxNode node, final Role role) {
    return switch(role) {
      case OPERAND -> !literalNode(node);
      case PART -> !trivial(node) && info(node).line() != predLine;
      default -> true;
    };
  }

  /**
   * Indicates if an expression starts with a clause, condition or body with its own checkpoint.
   * @param node node without parentheses
   * @return result of check
   */
  private boolean nested(final SyntaxNode node) {
    return switch(node.kind) {
      case IF, SWITCH, TYPESWITCH, TRY -> true;
      case QUANTIFIED -> stops(node.child(1).last(), Role.OPERAND);
      case COPY_MODIFY -> stops(node.child(0).last(), Role.OPERAND);
      case FLWOR -> {
        final SyntaxNode clause = node.child(0);
        yield stops(clause.kind == SyntaxKind.WINDOW_CLAUSE ? clause.child(2) :
          clause.child(0).last(), Role.OPERAND);
      }
      default -> false;
    };
  }

  /**
   * Indicates if a node is a constant, a variable reference, a context value or empty.
   * @param node node
   * @return result of check
   */
  private boolean trivial(final SyntaxNode node) {
    return switch(node.kind) {
      case VAR_REF, CONTEXT_VALUE, BOOLEAN_LITERAL, NEGATIVE_LITERAL, QNAME_LITERAL -> true;
      case PARENTHESIZED, ENCLOSED -> node.size() == 0 || trivial(node.child(0));
      case FUNCTION_CALL -> eq(text(node), TRUE_CALL, FALSE_CALL);
      default -> literalNode(node);
    };
  }

  /**
   * Indicates if a node is a string or numeric literal.
   * @param node node
   * @return result of check
   */
  private static boolean literalNode(final SyntaxNode node) {
    return node.kind == SyntaxKind.STRING || QueryParser.isNumber(node.kind);
  }

  // OPERATORS ====================================================================================

  /**
   * Processes the "ComparisonExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr comparison(final SyntaxNode node) throws QueryException {
    final Expr expr1 = expr(node.child(0)), expr2 = expr(node.child(2));
    final SyntaxNode op = node.child(1);
    final InputInfo ii = info(op);
    return switch(op.kind) {
      case EQUAL -> new CmpG(ii, expr1, expr2, CmpOp.EQ);
      case NOT_EQUAL -> new CmpG(ii, expr1, expr2, CmpOp.NE);
      case LESS -> new CmpG(ii, expr1, expr2, CmpOp.LT);
      case LESS_EQUAL -> new CmpG(ii, expr1, expr2, CmpOp.LE);
      case GREATER -> new CmpG(ii, expr1, expr2, CmpOp.GT);
      case GREATER_EQUAL -> new CmpG(ii, expr1, expr2, CmpOp.GE);
      case PRECEDES -> new CmpN(ii, expr1, expr2, CmpOp.LT);
      case FOLLOWS -> new CmpN(ii, expr1, expr2, CmpOp.GT);
      default -> switch(op.keyword) {
        case EQ, NE, LT, LE, GT, GE -> new CmpV(ii, expr1, expr2,
            CmpOp.valueOf(op.keyword.name()));
        case IS -> new CmpN(ii, expr1, expr2, CmpOp.EQ);
        case IS_NOT -> new CmpN(ii, expr1, expr2, CmpOp.NE);
        case PRECEDES -> new CmpN(ii, expr1, expr2, CmpOp.LT);
        case PRECEDES_OR_IS -> new CmpN(ii, expr1, expr2, CmpOp.LE);
        case FOLLOWS -> new CmpN(ii, expr1, expr2, CmpOp.GT);
        case FOLLOWS_OR_IS -> new CmpN(ii, expr1, expr2, CmpOp.GE);
        default -> throw Util.notExpected(op.keyword);
      };
    };
  }

  /**
   * Processes the "AdditiveExpr" and "MultiplicativeExpr" rules.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr arithmetic(final SyntaxNode node) throws QueryException {
    Expr expr = expr(node.child(0));
    final int ns = node.size();
    for(int n = 1; n < ns; n += 2) {
      final SyntaxNode op = node.child(n);
      final Calc calc = switch(op.kind) {
        case PLUS -> Calc.ADD;
        case MINUS -> Calc.SUBTRACT;
        case STAR, TIMES -> Calc.MULTIPLY;
        case DIVIDE -> Calc.DIVIDE;
        default -> op.is(Keyword.DIV) ? Calc.DIVIDE : op.is(Keyword.IDIV) ? Calc.DIVIDEINT :
          Calc.MODULO;
      };
      expr = new Arith(info(op), expr, part(node.child(n + 1), node), calc);
    }
    return expr;
  }

  /**
   * Processes the "IntersectExceptExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr intersectExcept(final SyntaxNode node) throws QueryException {
    Expr expr = expr(node.child(0));
    final int ns = node.size();
    for(int n = 1; n < ns;) {
      // merge operands with the same operator
      final SyntaxNode op = node.child(n);
      final ExprList el = new ExprList().add(expr);
      do {
        el.add(expr(node.child(n + 1)));
        n += 2;
      } while(n < ns && node.child(n).keyword == op.keyword);
      final InputInfo ii = info(op);
      expr = op.is(Keyword.INTERSECT) ? new Intersect(ii, el.finish()) :
        new Except(ii, el.finish());
    }
    return expr;
  }

  /**
   * Processes the "ButWithExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr butWith(final SyntaxNode node) throws QueryException {
    Expr expr = expr(node.child(0));
    final int ns = node.size();
    for(int n = 1; n < ns; n++) expr = new ButWith(info(node), expr, expr(node.child(n)));
    return expr;
  }

  /**
   * Processes the "TransformWithExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr transformWith(final SyntaxNode node) throws QueryException {
    Expr expr = expr(node.child(0));
    final int ns = node.size();
    for(int n = 1; n < ns; n++) {
      qc.updating();
      expr = new TransformWith(info(node.child(n)), expr, expr(node.child(n), Role.RESULT));
    }
    return expr;
  }

  /**
   * Processes the "UnaryExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr unary(final SyntaxNode node) throws QueryException {
    boolean minus = false;
    final int ns = node.size() - 1;
    for(int n = 0; n < ns; n++) minus ^= node.child(n).kind == SyntaxKind.MINUS;
    final Expr expr = expr(node.last());
    return minus && expr == minError ? Itr.MIN : new Unary(info(node), expr, minus);
  }

  /**
   * Processes the "ArrowExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr arrow(final SyntaxNode node) throws QueryException {
    Expr expr = expr(node.child(0));
    final int ns = node.size();
    for(int n = 1; n < ns; n++) {
      final SyntaxNode arrow = node.child(n), target = arrow.child(0);
      final boolean mapping = arrow.kind == SyntaxKind.MAPPING;
      final boolean named = target.kind.eqName();
      final QNm name = named ? qName(target, null) : null;
      final Expr func = named ? null : expr(target);

      final InputInfo ii = info(arrow);
      For fr = null;
      Expr arg = expr;
      if(mapping) {
        fr = hiddenFor("item", expr, ii);
        arg = new VarRef(ii, fr.var);
      }
      final FuncBuilder fb = argumentList(arrow, 1, arg, ii);
      expr = named ? qc.funcs.newRef(() -> Functions.get(name, fb, qc)) :
        Functions.dynamic(func, fb);
      if(mapping) {
        if(ownLine(arrow, node)) {
          expr = checkpoint(arrow, expr, Checkpoint.Kind.EXPR, "", true, false);
        }
        expr = new GFLWOR(ii, fr, expr);
      }
    }
    return expr;
  }

  /**
   * Creates an iteration with a variable that is not visible to the expressions that follow.
   * @param name variable name
   * @param expr input expression
   * @param ii input info
   * @return clause
   */
  private For hiddenFor(final String name, final Expr expr, final InputInfo ii) {
    final int s = localVars.openScope();
    final For fr = new For(localVars.add(new Var(new QNm(name), null, qc, ii)), expr);
    localVars.closeScope(s);
    return fr;
  }

  /**
   * Processes the "ExtensionExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr extension(final SyntaxNode node) throws QueryException {
    final ArrayList<Pragma> pragmas = pragmas(node);
    Expr expr = expr(node.last());
    for(int p = pragmas.size() - 1; p >= 0; p--) {
      expr = new Extension(info(node), pragmas.get(p), expr);
    }
    return expr;
  }

  /**
   * Processes the "Pragma" rule.
   * @param node parent node
   * @return pragmas
   * @throws QueryException query exception
   */
  private ArrayList<Pragma> pragmas(final SyntaxNode node) throws QueryException {
    final ArrayList<Pragma> list = new ArrayList<>();
    final int ns = node.size() - 1;
    for(int n = 0; n < ns; n++) {
      final SyntaxNode pragma = node.child(n);
      final QNm name = qName(pragma.child(0), null);
      final byte[] value = text(pragma.child(1));
      if(name.eqPrefix(DB_PREFIX)) {
        // project-specific declaration
        final String key = string(uc(name.local()));
        final MainOptions mopts = qc.options();
        final Option<?> option = mopts.option(key);
        if(option == null) throw error(BASEX_OPTIONS_X, pragma.child(0), mopts.similar(key));
        qc.options.pragma(option);
        list.add(new DBPragma(name, option, value));
      } else if(name.eqPrefix(BASEX_PREFIX)) {
        // project-specific declaration
        list.add(new BaseXPragma(name, value));
      }
    }
    return list;
  }

  // PATHS ========================================================================================

  /**
   * Processes the "PathExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr path(final SyntaxNode node) throws QueryException {
    final SyntaxNode first = node.child(0);
    final int ns = node.size();
    final ExprList el = new ExprList(ns);
    Expr root = null;
    if(first.kind == SyntaxKind.SLASH || first.kind == SyntaxKind.SLASHES) {
      final InputInfo ii = info(node);
      root = Function._UTIL_ROOT.get(ii, new ContextValue(ii));
      // no more steps: return root expression
      if(ns == 1) return root;
      if(first.kind == SyntaxKind.SLASHES) el.add(descendantOrSelf(first));
    } else {
      final Expr expr = step(first);
      if(expr instanceof Step) el.add(expr);
      else root = expr;
    }
    for(int n = 1; n < ns; n++) {
      final SyntaxNode child = node.child(n);
      final Expr step = child.kind == SyntaxKind.SLASHES ? descendantOrSelf(child) : step(child);
      // wrap non-navigational steps for JNode navigation
      el.add(step.navigational() ? step : new DynamicStep(step.info(info(node)), step));
    }
    return Path.get(info(node), root, el.finish());
  }

  /**
   * Creates a step for two slashes.
   * @param node node
   * @return step
   */
  private Step descendantOrSelf(final SyntaxNode node) {
    return new CachedStep(info(node), Axis.DESCENDANT_OR_SELF, NodeTest.NODE);
  }

  /**
   * Processes the "StepExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr step(final SyntaxNode node) throws QueryException {
    return switch(node.kind) {
      case NAME, URI_NAME, WILDCARD, LOCAL_WILDCARD, PREFIX_WILDCARD, URI_WILDCARD, KIND_TEST,
        STEP -> axisStep(node);
      default -> expr(node);
    };
  }

  /**
   * Processes the "AxisStep" rule.
   * @param node step or node test
   * @return step
   * @throws QueryException query exception
   */
  private Step axisStep(final SyntaxNode node) throws QueryException {
    Axis axis = null;
    ExprInfo test = null;
    int n = 0;
    final int ns = node.kind == SyntaxKind.STEP ? node.size() : 0;
    if(ns > 0) {
      final SyntaxNode first = node.child(n++);
      if(first.kind == SyntaxKind.DOTDOT) {
        axis = Axis.PARENT;
        test = NodeTest.NODE;
      } else if(first.kind == SyntaxKind.AT) {
        axis = Axis.ATTRIBUTE;
      } else if(first.keyword != null) {
        axis = Axis.valueOf(first.keyword.name());
      } else {
        test = simpleNodeTest(first, Kind.ELEMENT, true);
      }
      if(test == null) test = nodeTest(node.child(n++), axis.principal());
    } else {
      test = simpleNodeTest(node, Kind.ELEMENT, true);
    }
    if(axis == null) {
      final Kind kind = ((Test) test).kind;
      axis = kind == Kind.ATTRIBUTE ? Axis.ATTRIBUTE : kind == Kind.NAMESPACE ? Axis.NAMESPACE :
        Axis.CHILD;
    }

    final Expr[] preds = new Expr[Math.max(0, ns - n)];
    for(int p = 0; p < preds.length; p++) preds[p] = predicate(node.child(n + p), node);

    // step with node test, or with selector
    final InputInfo ii = info(node);
    return test instanceof final Test t ? new CachedStep(ii, axis, t, preds) :
      new SelectorStep(ii, axis, (Expr) test, preds);
  }

  /**
   * Processes the "Predicate" rule.
   * @param node node
   * @param parent step or filter expression
   * @return expression
   * @throws QueryException query exception
   */
  private Expr predicate(final SyntaxNode node, final SyntaxNode parent) throws QueryException {
    final SyntaxNode child = node.child(0);
    if(debug == null) return expr(child);

    // no checkpoints on the line of the parent: preserve index rewritings
    final int line = info(child).line(), old = predLine;
    if(line == info(parent).line()) predLine = line;
    final Expr expr = expr(child, Role.PART);
    predLine = old;
    return expr;
  }

  /**
   * Processes the "NodeTest" rule.
   * @param node node
   * @param principal principal node kind
   * @return test or selector
   * @throws QueryException query exception
   */
  private ExprInfo nodeTest(final SyntaxNode node, final Kind principal) throws QueryException {
    // dynamic node test: enclosed expression
    if(node.kind == SyntaxKind.DYNAMIC_TEST) return enclosed(node.child(0));
    if(node.kind != SyntaxKind.TEST_UNION) return simpleNodeTest(node, principal, true);

    final int ns = node.size();
    final ArrayList<Test> list = new ArrayList<>(ns);
    for(int n = 0; n < ns; n++) {
      final Test test = simpleNodeTest(node.child(n), principal, true);
      if(!list.contains(test)) list.add(test);
    }
    return Test.get(list);
  }

  /**
   * Processes the "SimpleNodeTest" and "NameTest" rules.
   * @param node node
   * @param kind node kind ({@link Kind#ELEMENT}, {@link Kind#ATTRIBUTE}, or {@code null} for
   *   catch clause)
   * @param all all tests, or only names
   * @return test
   * @throws QueryException query exception
   */
  private Test simpleNodeTest(final SyntaxNode node, final Kind kind, final boolean all)
      throws QueryException {

    final QNm name;
    final NameTest.Scope scope;
    switch(node.kind) {
      case KIND_TEST -> {
        return kindTest(node);
      }
      case WILDCARD -> {
        name = null;
        scope = NameTest.Scope.ALL;
      }
      case LOCAL_WILDCARD -> {
        name = qc.shared.qName(Arrays.copyOfRange(input, node.start + 2, node.end));
        scope = NameTest.Scope.LOCAL;
      }
      case PREFIX_WILDCARD -> {
        name = resolveQNm(Arrays.copyOfRange(input, node.start, node.end - 1), null, node);
        scope = NameTest.Scope.URI;
      }
      case URI_WILDCARD -> {
        name = qc.shared.qName(cpToken(':'), uri(node));
        scope = NameTest.Scope.URI;
      }
      case URI_NAME -> {
        name = uriName(node);
        scope = NameTest.Scope.FULL;
      }
      default -> {
        name = resolveQNm(text(node), kind == Kind.ELEMENT ? nsScope.elemNS() : null, node);
        scope = name.hasPrefix() ? NameTest.Scope.FULL :
          kind == Kind.ELEMENT && sc.elemNsAny ? NameTest.Scope.LOCAL : NameTest.Scope.FLEXIBLE;
      }
    }
    return Test.get(all && kind == Kind.ELEMENT ? null : kind, name, scope, nsScope.elemNS());
  }

  // PRIMARY EXPRESSIONS ==========================================================================

  /**
   * Processes the "PostfixExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr postfix(final SyntaxNode node) throws QueryException {
    Expr expr = expr(node.child(0));
    final int ns = node.size();
    for(int n = 1; n < ns; n++) {
      final SyntaxNode child = node.child(n);
      expr = switch(child.kind) {
        case PREDICATE -> {
          final ExprList el = new ExprList().add(predicate(child, node));
          while(n + 1 < ns && node.child(n + 1).kind == SyntaxKind.PREDICATE) {
            el.add(predicate(node.child(++n), node));
          }
          yield new CachedFilter(info(child), expr, el.finish());
        }
        case ARGUMENTS -> Functions.dynamic(expr, argumentList(child, 0, null, info(child)));
        case LOOKUP -> lookup(child, expr);
        default -> methodCall(child, expr);
      };
    }
    return expr;
  }

  /**
   * Processes the "Lookup" rule.
   * @param node node
   * @param expr context expression
   * @return expression
   * @throws QueryException query exception
   */
  private Expr lookup(final SyntaxNode node, final Expr expr) throws QueryException {
    final SyntaxNode key = node.child(0);
    final Expr specifier = switch(key.kind) {
      case WILDCARD -> Str.WILDCARD;
      case NAME -> Str.get(text(key));
      case PARENTHESIZED, VAR_REF, CONTEXT_VALUE -> expr(key);
      default -> literal(key);
    };
    return new Lookup(info(node), expr, specifier);
  }

  /**
   * Processes the "MethodCall" rule.
   * @param node node
   * @param expr expression
   * @return expression
   * @throws QueryException query exception
   */
  private Expr methodCall(final SyntaxNode node, final Expr expr) throws QueryException {
    final InputInfo ii = info(node);
    final byte[] name = text(node.child(0));
    final For fr = hiddenFor("method", expr, ii);
    final VarRef arg = new VarRef(ii, fr.var);
    final FuncBuilder fb = argumentList(node, 1, arg, ii);
    if(fb.placeholders != 0) throw error(INVPLACEHOLDER_X, node, name);
    final Lookup func = new Lookup(ii, arg, Str.get(name));
    return new GFLWOR(ii, fr, Functions.dynamic(func, fb));
  }

  /**
   * Processes the "VarRef" rule.
   * @param node node
   * @return variable reference
   * @throws QueryException query exception
   */
  private Expr varRef(final SyntaxNode node) throws QueryException {
    return localVars.resolve(qName(node.child(0), null), info(node));
  }

  /**
   * Processes the "FunctionCall" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr functionCall(final SyntaxNode node) throws QueryException {
    final QNm name = qName(node.child(0), null);
    final FuncBuilder fb = argumentList(node, 1, null, info(node));
    return qc.funcs.newRef(() -> Functions.get(name, fb, qc));
  }

  /**
   * Processes the "NamedFunctionRef" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr functionRef(final SyntaxNode node) throws QueryException {
    final QNm name = qName(node.child(0), null);
    final byte[] digits = digits(node.child(1));
    final long arity = toLong(digits);
    if(arity < 0 || arity > Integer.MAX_VALUE) throw error(RANGE_X, node.child(1), digits);
    final InputInfo ii = info(node);
    return qc.funcs.newRef(() -> Functions.item(name, (int) arity, false, ii, qc));
  }

  /**
   * Processes the "ArgumentList" rule.
   * @param node parent node
   * @param start index of the first argument
   * @param expr first argument (can be {@code null})
   * @param ii input info
   * @return function arguments
   * @throws QueryException query exception
   */
  private FuncBuilder argumentList(final SyntaxNode node, final int start, final Expr expr,
      final InputInfo ii) throws QueryException {
    final FuncBuilder fb = new FuncBuilder(ii);
    if(expr != null) fb.add(expr, null);
    final int ns = node.size();
    for(int n = start; n < ns; n++) {
      SyntaxNode arg = node.child(n);
      QNm name = null;
      if(arg.kind == SyntaxKind.KEYWORD_ARGUMENT) {
        name = qName(arg.child(0), null);
        arg = arg.child(1);
      }
      if(fb.add(arg.kind == SyntaxKind.PLACEHOLDER ? Empty.UNDEFINED : part(arg, node), name)) {
        throw error(PARAMTWICE_X, node.child(n), name.prefixString());
      }
    }
    return fb;
  }

  /**
   * Processes the "InlineFunctionExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr inlineFunction(final SyntaxNode node) throws QueryException {
    final AnnList anns = annotations(node).check(false, true);
    final int n = anns.size();
    final Closure closure;
    if(node.child(n).kind == SyntaxKind.PARAMETERS) {
      final HashMap<Var, Expr> global = localVars.pushContext(true);
      final Params params = paramList(node, n);
      final Expr expr = checkpoint(node.last(), Checkpoint.Kind.FUNCTION,
          "fn#" + params.size());
      closure = new Closure(info(node), expr, params, anns, localVars.popContext(), global);
    } else {
      closure = focusFunction(anns, node.last());
    }
    if(anns.contains(Annotation.PRIVATE) || anns.contains(Annotation.PUBLIC)) {
      throw error(NOVISALLOWED, node);
    }
    return closure;
  }

  /**
   * Creates a focus function.
   * @param anns annotations
   * @param node node with the body
   * @return function
   * @throws QueryException query exception
   */
  final Closure focusFunction(final AnnList anns, final SyntaxNode node) throws QueryException {
    final HashMap<Var, Expr> global = localVars.pushContext(true);
    // register the parameter without making it visible to the body
    final InputInfo ii = info(node);
    final int s = localVars.openScope();
    final Params params = new Params().add(new QNm("arg"), Types.ITEM_ZM, null, ii).
        finish(qc, localVars);
    localVars.closeScope(s);
    final Expr expr = new Pipeline(ii, new VarRef(ii, params.vars()[0]),
        checkpoint(node, Checkpoint.Kind.FUNCTION, "fn#1"));
    return new Closure(ii, expr, params, anns, localVars.popContext(), global);
  }

  /**
   * Processes the "MapConstructor" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr map(final SyntaxNode node) throws QueryException {
    final InputInfo ii = info(node);
    final int ns = node.size();
    final ExprList el = new ExprList(ns << 1);
    final ItemSet set = ns > 1 ? new HashItemSet(ItemSet.Mode.ATOMIC, ii) : null;
    for(final SyntaxNode entry : node.children) {
      final Expr key = expr(entry.child(0));
      el.add(key);
      if(entry.size() > 1) {
        if(set != null && key instanceof final Item item && !item.isEmpty() && !set.add(item)) {
          throw error(MAPDUPLKEY_X, entry, key);
        }
        el.add(expr(entry.child(1), Role.PART));
      } else {
        el.add(Empty.UNDEFINED);
      }
    }
    return new CMap(ii, el.finish());
  }

  /**
   * Processes the "CurlyArrayConstructor" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr curlyArray(final SyntaxNode node) throws QueryException {
    final SyntaxNode enclosed = node.child(0);
    return enclosed.size() == 0 ? XQArray.empty() :
      new CItemArray(info(node), expr(enclosed, Role.PART));
  }

  /**
   * Processes the "StringConstructor" and "StringTemplate" rules.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr stringTemplate(final SyntaxNode node) throws QueryException {
    final ExprList el = new ExprList(node.size());
    for(final SyntaxNode child : node.children) {
      if(child.kind == SyntaxKind.ENCLOSED) {
        if(child.size() != 0) {
          el.add(Function.STRING_JOIN.get(info(child), part(child.child(0), node), Str.get(' ')));
        }
      } else if(node.kind == SyntaxKind.STRING_CONSTRUCTOR) {
        el.add(Str.get(text(child)));
      } else {
        // braces and backticks are doubled
        final TokenBuilder tb = new TokenBuilder(child.end - child.start);
        for(int p = child.start; p < child.end; p++) {
          final byte b = input[p];
          tb.addByte(b);
          if(b == '{' || b == '}' || b == '`') p++;
        }
        el.add(Str.get(tb.finish()));
      }
    }
    return el.size() == 1 ? el.get(0) : new Concat(info(node), el.finish());
  }

  // LITERALS =====================================================================================

  /**
   * Creates an integer, or an error expression if the value is out of range.
   * @param node integer
   * @return expression
   */
  private Expr integer(final SyntaxNode node) {
    final Itr itr = integer(node, false);
    if(itr != null) return itr;
    // 2^63: minimum integer, which is only valid if negated
    final Expr error = FnError.get(error(RANGE_X, node, digits(node)));
    if(integer(node, true) != null) minError = error;
    return error;
  }

  /**
   * Creates an item for a literal.
   * @param node node
   * @return item
   * @throws QueryException query exception
   */
  private Item literal(final SyntaxNode node) throws QueryException {
    return switch(node.kind) {
      case STRING -> Str.get(stringLiteral(node));
      case QNAME_LITERAL -> qName(node.child(0), null);
      case BOOLEAN_LITERAL -> Bln.get(node.child(0).is(Keyword.TRUE));
      case NEGATIVE_LITERAL -> numericLiteral(node.child(0), true);
      default -> numericLiteral(node, false);
    };
  }

  /**
   * Creates an item for a number.
   * @param node node
   * @param negate negate number
   * @return item
   * @throws QueryException query exception
   */
  private Item numericLiteral(final SyntaxNode node, final boolean negate) throws QueryException {
    if(node.kind == SyntaxKind.DOUBLE) {
      final double d = Dbl.parse(lc(digits(node)), info(node));
      return Dbl.get(negate ? -d : d);
    }
    if(node.kind == SyntaxKind.DECIMAL) {
      final BigDecimal d = new BigDecimal(string(digits(node)));
      return Dec.get(negate ? d.negate() : d);
    }
    final Itr itr = integer(node, negate);
    if(itr == null) throw error(RANGE_X, node, digits(node));
    return itr;
  }

  /**
   * Creates an integer if the value is in range.
   * @param node decimal, hexadecimal or binary integer
   * @param negate negate number
   * @return integer (can be {@code null})
   */
  private Itr integer(final SyntaxNode node, final boolean negate) {
    // fails for large numbers and underscores
    final long small = !negate && node.kind == SyntaxKind.INTEGER ?
      toLong(input, node.start, node.end) : Long.MIN_VALUE;
    if(small != Long.MIN_VALUE) return Itr.get(small);
    final BigInteger abs = new BigInteger(string(digits(node)),
      node.kind == SyntaxKind.HEX_INTEGER ? 16 : node.kind == SyntaxKind.BINARY_INTEGER ? 2 : 10);
    final BigInteger value = negate ? abs.negate() : abs;
    return value.bitLength() < Long.SIZE ? Itr.get(value.longValue()) : null;
  }

  /**
   * Returns a number without prefix and underscores.
   * @param node node
   * @return token
   */
  private byte[] digits(final SyntaxNode node) {
    final boolean prefix = node.kind == SyntaxKind.HEX_INTEGER ||
      node.kind == SyntaxKind.BINARY_INTEGER;
    return delete(Arrays.copyOfRange(input, node.start + (prefix ? 2 : 0), node.end), '_');
  }

  /**
   * Returns the value of a string literal.
   * @param node node
   * @return value
   * @throws QueryException query exception
   */
  final byte[] stringLiteral(final SyntaxNode node) throws QueryException {
    final int start = node.start + 1, end = node.end - 1;
    final byte quote = input[node.start];
    int p = start;
    while(p < end && input[p] != '&' && input[p] != quote) p++;
    if(p == end) return Arrays.copyOfRange(input, start, end);

    final TokenBuilder tb = new TokenBuilder(end - start);
    decode(start, end, quote, false, tb);
    return tb.finish();
  }

  /**
   * Adds characters, and resolves references and doubled quotes and braces.
   * @param start start offset
   * @param end end offset
   * @param quote quote that is doubled ({@code 0}: none)
   * @param braces braces are doubled
   * @param tb token builder
   * @return {@code true} if a reference was found
   * @throws QueryException query exception
   */
  private boolean decode(final int start, final int end, final int quote, final boolean braces,
      final TokenBuilder tb) throws QueryException {
    boolean found = false;
    for(int p = start; p < end;) {
      final int s = p;
      while(p < end && input[p] != '&' && input[p] != quote &&
          !(braces && (input[p] == '{' || input[p] == '}'))) p++;
      tb.add(input, s, p);
      if(p == end) break;
      if(input[p] == '&') {
        p = entity(p, tb);
        found = true;
      } else {
        tb.addByte(input[p]);
        p += 2;
      }
    }
    return found;
  }

  /**
   * Returns a valid URI.
   * @param node string literal
   * @return URI
   * @throws QueryException query exception
   */
  final byte[] uriLiteral(final SyntaxNode node) throws QueryException {
    final byte[] uri = normalize(stringLiteral(node));
    if(!Uri.get(uri).isValid()) throw error(INVURI_X, node, uri);
    return uri;
  }

  /**
   * Returns a collation.
   * @param node string literal
   * @param error error for unknown collations
   * @return collation (can be {@code null})
   * @throws QueryException query exception
   */
  final Collation collation(final SyntaxNode node, final QueryError error)
      throws QueryException {
    return Collations.get(uriLiteral(node), qc, info(node), error);
  }

  /**
   * Resolves an entity or character reference.
   * @param offset offset
   * @param tb token builder
   * @return offset after the reference
   * @throws QueryException query exception
   */
  private int entity(final int offset, final TokenBuilder tb) throws QueryException {
    final int end = indexOf(input, ';', offset) + 1, cp = SyntaxTree.entity(input, offset);
    if(!XMLToken.valid11(cp)) {
      throw INVCHARREF_X.get(info(offset), chop(Arrays.copyOfRange(input, offset, end), 20));
    }
    tb.add(cp);
    return end;
  }

  // NAMES ========================================================================================

  /**
   * Creates a QName.
   * @param node name
   * @param dflt default namespace URI for unprefixed names (can be {@code null})
   * @return QName
   * @throws QueryException query exception
   */
  final QNm qName(final SyntaxNode node, final byte[] dflt) throws QueryException {
    return node.kind == SyntaxKind.URI_NAME ? uriName(node) : resolveQNm(text(node), dflt, node);
  }

  /**
   * Creates a QName for a name with a URI.
   * @param node name
   * @return QName
   * @throws QueryException query exception
   */
  private QNm uriName(final SyntaxNode node) throws QueryException {
    final byte[] uri = uri(node);
    final byte[] name = Arrays.copyOfRange(input, indexOf(input, '}', node.start) + 1, node.end);
    if(uri.length == 0 && contains(name, ':')) throw error(PREFIXNOURI_X, node, local(name));
    return qc.shared.qName(name, uri);
  }

  /**
   * Returns the URI of a name or wildcard.
   * @param node node
   * @return URI
   * @throws QueryException query exception
   */
  private byte[] uri(final SyntaxNode node) throws QueryException {
    final TokenBuilder tb = new TokenBuilder();
    decode(node.start + 2, indexOf(input, '}', node.start), 0, false, tb);
    final byte[] uri = normalize(tb.finish());
    if(!Uri.get(uri).isValid()) throw error(INVURI_X, node, uri);
    if(eq(uri, XMLNS_URI)) throw error(ILLEGALEQNAME_X, node, uri);
    return uri;
  }

  /**
   * Returns a shared QName with its namespace URI.
   * @param name name (possibly prefixed)
   * @param dflt default namespace URI for unprefixed names (can be {@code null})
   * @param node node
   * @return QName
   * @throws QueryException query exception
   */
  private QNm resolveQNm(final byte[] name, final byte[] dflt, final SyntaxNode node)
      throws QueryException {
    final byte[] prefix = prefix(name);
    if(prefix.length == 0) return qc.shared.qName(name, dflt);
    final byte[] uri = nsScope.uri(prefix);
    if(uri == null) {
      final String pref = string(prefix), removed = Removed.prefix(pref);
      throw error(NOURI_X, node, removed != null ? Util.info("% (%)", pref, removed) : pref);
    }
    return qc.shared.qName(name, uri);
  }

  // VARIABLES ====================================================================================

  /**
   * Creates a variable with an optional type.
   * @param node variable
   * @return variable
   * @throws QueryException query exception
   */
  final Var newVar(final SyntaxNode node) throws QueryException {
    final QNm name = qName(node.child(0), null);
    return new Var(name, node.size() > 1 ? sequenceType(node.child(1)) : null, qc, info(node));
  }

  /**
   * Creates a variable with a fixed type.
   * @param node variable
   * @param type type
   * @return variable
   * @throws QueryException query exception
   */
  private Var newVar(final SyntaxNode node, final SeqType type) throws QueryException {
    return new Var(qName(node.child(0), null), type, qc, info(node));
  }

  // FLWOR ========================================================================================

  /**
   * Processes the "FLWORExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr flwor(final SyntaxNode node) throws QueryException {
    final int s = localVars.openScope();
    final ArrayList<Clause> clauses = new ArrayList<>();
    final TokenObjectMap<Var> curr = new TokenObjectMap<>();
    final int ns = node.size() - 1;
    int size = 0;
    for(int n = 0; n < ns; n++) {
      final SyntaxNode clause = node.child(n);
      switch(clause.kind) {
        case FOR_CLAUSE -> forClause(clause, clauses);
        case LET_CLAUSE -> letClause(clause, clauses);
        case WINDOW_CLAUSE -> clauses.add(windowClause(clause));
        case WHERE_CLAUSE -> clauses.add(
            new Where(expr(clause.child(0), Role.OPERAND), info(clause)));
        case WHILE_CLAUSE -> clauses.add(
            new While(expr(clause.child(0), Role.OPERAND), info(clause)));
        case TRACE_CLAUSE -> clauses.add(
            new Trace(expr(clause.child(0), Role.OPERAND), info(clause)));
        case GROUP_CLAUSE -> clauses.add(groupClause(clause, curr));
        case ORDER_CLAUSE -> clauses.add(orderClause(clause, curr));
        default -> clauses.add(new Count(localVars.add(newVar(clause.child(0),
            Types.INTEGER_O))));
      }
      // update variables of the tuple stream
      for(; size < clauses.size(); size++) {
        for(final Var var : clauses.get(size).vars()) curr.put(var.name.unique(), var);
      }
    }
    final Expr rtrn = expr(node.last(), Role.RESULT);
    localVars.closeScope(s);
    return new GFLWOR(clauses.getFirst().info(), clauses, rtrn);
  }

  /**
   * Processes the "ForClause" rule.
   * @param node node
   * @param clauses list of clauses
   * @throws QueryException query exception
   */
  private void forClause(final SyntaxNode node, final ArrayList<Clause> clauses)
      throws QueryException {

    for(final SyntaxNode binding : node.children) {
      Var member = null, key = null, value = null, fr = null, at = null, score = null;
      boolean empty = false;
      final int bs = binding.size() - 1;
      for(int b = 0; b < bs; b++) {
        final SyntaxNode child = binding.child(b);
        if(child.kind == SyntaxKind.VARIABLE) {
          fr = newVar(child);
        } else {
          switch(child.keyword) {
            case MEMBER -> member = newVar(binding.child(++b));
            case KEY -> key = newVar(binding.child(++b));
            case VALUE -> value = newVar(binding.child(++b));
            case AT -> at = newVar(binding.child(++b), Types.INTEGER_O);
            case SCORE -> score = newVar(binding.child(++b), Types.DOUBLE_O);
            default -> empty = true;
          }
        }
      }
      final InputInfo ii = info(binding);
      final Expr expr = expr(binding.last(), Role.OPERAND);

      // declare variables after the expression, check for duplicates
      final QNmSet names = new QNmSet();
      for(final Var var : new Var[] { member, key, value, fr, at, score }) {
        if(var != null && !names.add(var.name)) throw DUPLVAR_X.get(var.info, var);
      }

      localVars.add(fr, at, score);
      if(fr != null) {
        clauses.add(new For(fr, at, score, expr, empty));
      } else if(member != null) {
        // for member $m in E → for $a in E ! array:split(.) let $m := array:items($a)
        final Var split = new Var(member.name, null, qc, ii);
        localVars.add(split, member);
        clauses.add(new For(split, at, score, forEach(Function._ARRAY_SPLIT, expr, ii), false));
        clauses.add(new Let(member, Function._ARRAY_ITEMS.get(ii, new VarRef(ii, split))));
      } else if(value == null) {
        // for key $k in E → for $k in E ! map:keys(.)
        localVars.add(key);
        clauses.add(new For(key, at, score, forEach(Function._MAP_KEYS, expr, ii), false));
      } else {
        // for key $k value $v in E (the key is optional)
        // → for $e in E ! map:entries(.) let $k := map:keys($e) let $v := map:items($e)
        final Var entries = new Var(value.name, null, qc, ii);
        localVars.add(entries, key, value);
        clauses.add(new For(entries, at, score, forEach(Function._MAP_ENTRIES, expr, ii), false));
        if(key != null) {
          clauses.add(new Let(key, Function._MAP_KEYS.get(ii, new VarRef(ii, entries))));
        }
        clauses.add(new Let(value, Function._MAP_ITEMS.get(ii, new VarRef(ii, entries))));
      }
    }
  }

  /**
   * Iteration over multiple arrays/maps.
   * @param func function to apply
   * @param expr expression
   * @param ii input info
   * @return map expression
   */
  private static Expr forEach(final Function func, final Expr expr, final InputInfo ii) {
    return new CachedMap(ii, expr, func.get(ii, new ContextValue(ii)));
  }

  /**
   * Processes the "LetClause" rule.
   * @param node node
   * @param clauses list of clauses
   * @throws QueryException query exception
   */
  private void letClause(final SyntaxNode node, final ArrayList<Clause> clauses)
      throws QueryException {

    for(final SyntaxNode binding : node.children) {
      if(binding.kind == SyntaxKind.LET_STRUCT) {
        letStruct(binding, clauses);
      } else {
        final boolean score = binding.child(0).kind != SyntaxKind.VARIABLE;
        final Var var = score ? newVar(binding.child(1), Types.DOUBLE_O) :
          newVar(binding.child(0));
        final Expr expr = expr(binding.last(), Role.OPERAND);
        clauses.add(new Let(localVars.add(var), expr, score));
      }
    }
  }

  /**
   * Processes the "LetSequenceBinding", "LetArrayBinding" and "LetMapBinding" rules.
   * @param node node
   * @param clauses list of clauses
   * @throws QueryException query exception
   */
  private void letStruct(final SyntaxNode node, final ArrayList<Clause> clauses)
      throws QueryException {

    final InputInfo ii = info(node);
    final SyntaxKind kind = node.child(0).kind;
    final boolean array = kind == SyntaxKind.LBRACKET, map = kind == SyntaxKind.LBRACE;
    final SeqType type = array ? Types.ARRAY_O : map ? Types.MAP_O : Types.ITEM_ZM;

    final ArrayList<Var> vrs = new ArrayList<>();
    int n = 1;
    while(node.child(n).kind == SyntaxKind.VARIABLE) vrs.add(newVar(node.child(n++)));
    final SeqType asType = node.child(n).kind == SyntaxKind.AS_TYPE ?
      sequenceType(node.child(n).child(0)) : Types.ITEM_ZM;
    final SeqType st = asType.intersect(type);
    if(st == null) throw error(NOSUB_X_X, node, type, asType);

    // name the bound value after the pattern: $( $a, $b )
    final TokenBuilder name = new TokenBuilder().add(array ? '[' : map ? '{' : '(');
    for(final Var var : vrs) name.add(name.size() == 1 ? " " : ", ").add(var.name.varString());
    name.add(' ').add(array ? ']' : map ? '}' : ')');
    final Var struct = new Var(new QNm(name.finish()), st, qc, ii);

    clauses.add(new Let(localVars.add(struct), expr(node.last(), Role.OPERAND)));
    final VarRef ref = new VarRef(ii, struct);
    int i = 0;
    for(final Var var : vrs) {
      i++;
      final Expr expr = array ? Function._ARRAY_GET.get(var.info, ref, Itr.get(i)) :
        map ? new Lookup(var.info, ref, Str.get(var.name.local())) :
        (i < vrs.size() ? Function.ITEMS_AT : Function.SUBSEQUENCE).get(var.info, ref, Itr.get(i));
      clauses.add(new Let(localVars.add(var), expr));
    }
  }

  /**
   * Processes the "TumblingWindowClause" and "SlidingWindowClause" rules.
   * @param node node
   * @return window clause
   * @throws QueryException query exception
   */
  private Window windowClause(final SyntaxNode node) throws QueryException {
    final boolean sliding = node.child(0).is(Keyword.SLIDING);
    final Var var = newVar(node.child(1));
    final Expr expr = expr(node.child(2), Role.OPERAND);

    final SyntaxNode first = node.child(SyntaxKind.WINDOW_START);
    final SyntaxNode last = node.child(SyntaxKind.WINDOW_END);
    final Condition start = first != null ? windowCond(first, true) :
      new Condition(true, null, null, null, null, Bln.TRUE, info(node));
    final Condition end = last != null ? windowCond(last, false) : null;
    final boolean only = last != null && last.has(Keyword.ONLY);
    return new Window(sliding, localVars.add(var), expr, start, only, end);
  }

  /**
   * Processes the "WindowVars" rule and the condition.
   * @param node node
   * @param start start condition flag
   * @return window condition
   * @throws QueryException query exception
   */
  private Condition windowCond(final SyntaxNode node, final boolean start) throws QueryException {
    Var var = null, at = null, prv = null, nxt = null;
    Expr expr = Bln.TRUE;
    final int ns = node.size();
    for(int n = node.has(Keyword.ONLY) ? 1 : 0; n < ns; n++) {
      final SyntaxNode child = node.child(n);
      if(child.kind == SyntaxKind.VARIABLE) {
        var = localVars.add(newVar(child, Types.ITEM_O));
      } else if(n + 1 == ns) {
        expr = expr(child, Role.OPERAND);
      } else {
        final SyntaxNode vr = node.child(++n);
        switch(child.keyword) {
          case AT -> at = localVars.add(newVar(vr, Types.INTEGER_O));
          case PREVIOUS -> prv = localVars.add(newVar(vr, Types.ITEM_ZO));
          default -> nxt = localVars.add(newVar(vr, Types.ITEM_ZO));
        }
      }
    }
    return new Condition(start, var, at, prv, nxt, expr, info(node));
  }

  /**
   * Processes the "OrderByClause" rule.
   * @param node node
   * @param curr variables of the tuple stream
   * @return clause
   * @throws QueryException query exception
   */
  private OrderBy orderClause(final SyntaxNode node, final TokenObjectMap<Var> curr)
      throws QueryException {

    final int ns = node.size();
    final OrderKey[] keys = new OrderKey[ns];
    for(int n = 0; n < ns; n++) {
      final SyntaxNode spec = node.child(n);
      final Expr expr = expr(spec.child(0), Role.OPERAND);
      boolean desc = false, least = !sc.orderGreatest;
      Collation coll = sc.collation;
      final int ss = spec.size();
      for(int s = 1; s < ss; s++) {
        final SyntaxNode modifier = spec.child(s);
        if(modifier.kind == SyntaxKind.COLLATION) {
          coll = collation(modifier.child(0), FLWORCOLL_X);
        } else {
          switch(modifier.keyword) {
            case DESCENDING -> desc = true;
            case GREATEST -> least = false;
            case LEAST -> least = true;
            default -> { }
          }
        }
      }
      keys[n] = new OrderKey(info(spec), expr, desc, least, coll);
    }

    final InputInfo ii = keys[0].info();
    final VarRef[] refs = new VarRef[curr.size()];
    int i = 0;
    for(final Var var : curr.values()) refs[i++] = new VarRef(ii, var);
    return new OrderBy(refs, keys, ii);
  }

  /**
   * Processes the "GroupByClause" rule.
   * @param node node
   * @param curr variables of the tuple stream (grouping variables will be added)
   * @return clause
   * @throws QueryException query exception
   */
  private GroupBy groupClause(final SyntaxNode node, final TokenObjectMap<Var> curr)
      throws QueryException {

    final int ns = node.size();
    final GroupSpec[] specs = new GroupSpec[ns];
    final QNmMap<GroupSpec> names = new QNmMap<>();
    for(int n = 0; n < ns; n++) {
      final SyntaxNode group = node.child(n);
      final Var var = newVar(group.child(0));
      final Expr by;
      if(group.child(0).kind == SyntaxKind.VARIABLE) {
        by = expr(group.child(1), Role.OPERAND);
      } else {
        final VarRef ref = localVars.resolveLocal(var.name, var.info);
        // the grouping variable has to be declared by the same FLWOR expression
        if(ref == null || curr.get(var.name.unique()) != ref.var) {
          final Var similar = Levenshtein.similar(var.name.local(), curr.values(),
              v -> v.name.local());
          throw GVARNOTDEFINED_X.get(var.info, Strings.similar(var.name.varString(), similar,
              v -> v.name.varString()));
        }
        by = ref;
      }

      final Collation coll = group.last().kind == SyntaxKind.COLLATION ?
        collation(group.last().child(0), FLWORCOLL_X) : sc.collation;
      final GroupSpec spec = new GroupSpec(var.info, localVars.add(var), by, coll);
      curr.put(var.name.unique(), var);
      final GroupSpec old = names.put(spec.var.name, spec);
      if(old != null) old.occluded = true;
      specs[n] = spec;
    }

    // find all non-grouping variables that aren't shadowed
    final InputInfo ii = specs[0].info();
    final ArrayList<VarRef> ng = new ArrayList<>();
    final HashSet<Var> grouping = new HashSet<>();
    for(final GroupSpec spec : specs) grouping.add(spec.var);
    for(final Var var : curr.values()) {
      if(!grouping.contains(var)) ng.add(new VarRef(ii, var));
    }

    // add new copies for all non-grouping variables
    final Var[] ngrp = new Var[ng.size()];
    for(int i = ngrp.length; --i >= 0;) {
      final VarRef ref = ng.get(i);
      // if one groups variables such as $x as xs:integer, then the resulting
      // sequence isn't compatible with the type and can't be assigned
      final Var nv = localVars.add(new Var(ref.var.name, null, qc, ref.var.info));
      ngrp[i] = nv;
      curr.put(nv.name.unique(), nv);
    }
    return new GroupBy(specs, ng.toArray(VarRef[]::new), ngrp, ii);
  }

  // CONTROL FLOW =================================================================================

  /**
   * Processes the "QuantifiedExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr quantified(final SyntaxNode node) throws QueryException {
    final boolean some = node.child(0).is(Keyword.SOME);
    final int s = localVars.openScope();
    final ArrayList<Clause> clauses = new ArrayList<>();
    final int ns = node.size() - 1;
    for(int n = 1; n < ns; n++) {
      final SyntaxNode binding = node.child(n);
      final Var var = newVar(binding.child(0));
      final Expr expr = expr(binding.last(), Role.OPERAND);
      clauses.add(new For(localVars.add(var), expr));
    }
    final Expr rtrn = Function.BOOLEAN.get(info(node.last()), expr(node.last(), Role.OPERAND));
    localVars.closeScope(s);

    final InputInfo ii = info(node);
    final GFLWOR flwor = new GFLWOR(ii, clauses, rtrn);
    final CmpG cmp = new CmpG(ii, flwor, Bln.get(some), CmpOp.EQ);
    return some ? cmp : Function.NOT.get(ii, cmp);
  }

  /**
   * Processes the "SwitchExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr switchh(final SyntaxNode node) throws QueryException {
    final SyntaxNode operand = node.child(0);
    final boolean bool = operand.size() == 0;
    final Expr cond = bool ? Bln.TRUE : expr(operand.child(0), Role.CONDITION);

    final ArrayList<SwitchGroup> groups = new ArrayList<>();
    final int ns = node.size();
    for(int n = 1; n < ns; n++) {
      final SyntaxNode group = node.child(n);
      final int gs = group.size() - 1;
      // the first expression is the result
      final Expr[] exprs = new Expr[gs + 1];
      for(int g = 0; g < gs; g++) {
        // the cases of a switch without operand are conditions
        exprs[g + 1] = bool ? expr(group.child(g), Role.CONDITION) : expr(group.child(g));
      }
      exprs[0] = expr(group.child(gs), Role.RESULT);
      groups.add(new SwitchGroup(info(group), exprs));
    }
    // braced switch without default case: return empty sequence if no case matches
    if(node.last().kind != SyntaxKind.SWITCH_DEFAULT) {
      groups.add(new SwitchGroup(info(node), Empty.VALUE));
    }
    return new Switch(info(node), cond, groups.toArray(SwitchGroup[]::new));
  }

  /**
   * Processes the "TypeswitchExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr typeswitch(final SyntaxNode node) throws QueryException {
    final Expr ts = expr(node.child(0), Role.CONDITION);
    final ArrayList<TypeswitchGroup> groups = new ArrayList<>();
    final int s = localVars.openScope(), ns = node.size();
    for(int n = 1; n < ns; n++) {
      final SyntaxNode group = node.child(n);
      final int gs = group.size() - 1;
      int g = 0;
      final Var var = group.child(0).kind == SyntaxKind.VARIABLE ?
        localVars.add(newVar(group.child(g++), Types.ITEM_ZM)) : null;
      final SeqType[] types = new SeqType[gs - g];
      for(int t = 0; t < types.length; t++) types[t] = sequenceType(group.child(g++));
      groups.add(new TypeswitchGroup(info(group), var, types, expr(group.child(gs), Role.RESULT)));
      localVars.closeScope(s);
    }
    // braced typeswitch without default case: return empty sequence if no case matches
    if(node.last().kind != SyntaxKind.TYPESWITCH_DEFAULT) {
      groups.add(new TypeswitchGroup(info(node), null, new SeqType[0], Empty.VALUE));
    }
    return new Typeswitch(info(node), ts, groups.toArray(TypeswitchGroup[]::new));
  }

  /**
   * Processes the "IfExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr iff(final SyntaxNode node) throws QueryException {
    final int ns = node.size();
    final ExprList el = new ExprList(ns << 1);
    int n = 0;
    for(; n < ns && node.child(n).kind == SyntaxKind.IF_BRANCH; n++) {
      final SyntaxNode branch = node.child(n);
      el.add(expr(branch.child(0), Role.CONDITION)).add(expr(branch.child(1), Role.RESULT));
    }
    Expr expr = n < ns ? expr(node.child(n), Role.RESULT) : Empty.VALUE;
    while(--n >= 0) {
      final Expr thn = el.pop(), cond = el.pop();
      expr = new If(info(node.child(n)), cond, thn, expr);
    }
    return expr;
  }

  /**
   * Processes the "TryCatchExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr tryCatch(final SyntaxNode node) throws QueryException {
    final Expr expr = checkpoint(node.child(0), Checkpoint.Kind.TRY, "");
    final ArrayList<Catch> catches = new ArrayList<>();
    Expr fnlly = Empty.VALUE;
    final int ns = node.size();
    for(int n = 1; n < ns; n++) {
      final SyntaxNode child = node.child(n);
      if(child.kind == SyntaxKind.FINALLY) {
        fnlly = expr(child.child(0), Role.CONDITION);
      } else {
        final ArrayList<Test> tests = nameTestUnion(child, 0, child.size() - 1, null);
        final int s = localVars.openScope();
        final InputInfo ii = info(child);
        final Var[] vrs = QueryException.variables(qc, ii);
        localVars.add(vrs);
        catches.add(new Catch(ii, expr(child.last(), Role.RESULT), vrs, tests));
        localVars.closeScope(s);
      }
    }
    final Catch[] ctchs = catches.toArray(Catch[]::new);
    if(expr instanceof final Checkpoint cp) cp.catches = ctchs;
    return new Try(info(node), expr, fnlly, ctchs);
  }

  // CONSTRUCTORS =================================================================================

  /**
   * Processes the "DirElemConstructor" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private CElem dirElement(final SyntaxNode node) throws QueryException {
    final NSScope outer = nsScope;
    final InputInfo ii = info(node);
    final Atts ns = new Atts();
    final int size = node.size();
    int as = 1;
    while(as < size && node.child(as).kind == SyntaxKind.DIR_ATTRIBUTE) as++;
    // attribute names and contents are in scope of the declared namespaces
    namespaces(node, as, ns);
    nsScope = outer.add(ns);

    final ExprList cont = new ExprList(size);
    final QNmSet names = as > 2 ? new QNmSet() : null;
    for(int a = 1; a < as; a++) {
      final SyntaxNode attr = node.child(a);
      if(namespace(attr)) continue;
      final QNm name = resolveQNm(text(attr.child(0)), null, attr);
      if(names != null && !names.add(name)) throw error(ATTDUPL_X, attr, name.prefixString());
      cont.add(new CAttr(info(attr), false, name, attributeValue(attr)));
    }

    final QNm name = resolveQNm(text(node.child(0)), nsScope.dirNS(), node.child(0));
    dirElemContent(node, as, cont);

    final Atts content = nsScope.inherited();
    nsScope = outer;
    return new CElem(ii, false, name, ns, outer.inherited(), content, cont.finish());
  }

  /**
   * Checks if a direct attribute is a namespace declaration.
   * @param node attribute
   * @return result of check
   */
  private boolean namespace(final SyntaxNode node) {
    final SyntaxNode name = node.child(0);
    final int length = name.end - name.start;
    return length >= 5 && startsWith(input, XMLNS, name.start) &&
      (length == 5 || input[name.start + 5] == ':');
  }

  /**
   * Collects the namespace declarations of a direct element constructor.
   * @param node element
   * @param end index after the last attribute
   * @param ns namespaces
   * @throws QueryException query exception
   */
  private void namespaces(final SyntaxNode node, final int end, final Atts ns)
      throws QueryException {

    boolean xmlDecl = false;
    for(int a = 1; a < end; a++) {
      final SyntaxNode attr = node.child(a);
      if(!namespace(attr)) continue;
      final SyntaxNode enclosed = attr.child(SyntaxKind.ENCLOSED);
      if(enclosed != null) throw error(NSCONS, enclosed);
      final byte[] name = text(attr.child(0));
      final boolean pr = name.length > 5;
      final byte[] prefix = pr ? local(name) : EMPTY;
      final Expr[] value = attributeValue(attr);
      final byte[] uri = value.length == 0 ? EMPTY : ((Str) value[0]).string();
      if(eq(prefix, XML) && eq(uri, XML_URI)) {
        if(xmlDecl) throw error(DUPLNSDEF_X, attr, XML);
        xmlDecl = true;
      } else {
        if(!Uri.get(uri).isValid()) throw error(INVURI_X, attr, uri);
        if(pr) {
          if(uri.length == 0) throw error(NSEMPTYURI, attr);
          if(eq(prefix, XML, XMLNS)) throw error(BINDXML_X, attr, prefix);
          if(eq(uri, XML_URI)) throw error(BINDXMLURI_X_X, attr, uri, XML);
          if(eq(uri, XMLNS_URI)) throw error(BINDXMLURI_X_X, attr, uri, XMLNS);
        } else if(eq(uri, XML_URI)) {
          throw error(XMLNSDEF_X, attr, uri);
        }
        if(ns.contains(prefix)) throw error(DUPLNSDEF_X, attr, prefix);
        ns.add(prefix, uri);
      }
    }
  }

  /**
   * Processes the value of a direct attribute.
   * @param node attribute
   * @return value parts
   * @throws QueryException query exception
   */
  private Expr[] attributeValue(final SyntaxNode node) throws QueryException {
    final int ns = node.size();
    final Expr[] exprs = new Expr[ns - 1];
    final int quote = input[node.end - 1];
    for(int n = 1; n < ns; n++) {
      final SyntaxNode child = node.child(n);
      if(child.kind == SyntaxKind.ENCLOSED) {
        exprs[n - 1] = expr(child, Role.PART);
      } else {
        final TokenBuilder tb = new TokenBuilder(child.end - child.start);
        for(int p = child.start; p < child.end;) {
          final byte b = input[p];
          if(b == '&') {
            p = entity(p, tb);
          } else {
            // quotes and braces are doubled
            tb.addByte(b == '\n' || b == '\t' ? (byte) ' ' : b);
            p += b == quote || b == '{' || b == '}' ? 2 : 1;
          }
        }
        exprs[n - 1] = Str.get(tb.finish());
      }
    }
    return exprs;
  }

  /**
   * Processes the content of a direct element constructor.
   * @param node element
   * @param start index of the first content node
   * @param cont list of expressions
   * @throws QueryException query exception
   */
  private void dirElemContent(final SyntaxNode node, final int start, final ExprList cont)
      throws QueryException {

    final int ns = node.size();
    for(int n = start; n < ns;) {
      SyntaxNode child = node.child(n);
      if(child.kind == SyntaxKind.CHARS || child.kind == SyntaxKind.CDATA) {
        // merge adjacent characters and CDATA sections
        final TokenBuilder tb = new TokenBuilder(child.end - child.start);
        boolean strip = !sc.spaces;
        do {
          if(child.kind == SyntaxKind.CHARS) {
            strip &= !decode(child.start, child.end, 0, true, tb);
          } else {
            tb.add(input, child.start + 9, child.end - 3);
            strip = false;
          }
          child = ++n < ns ? node.child(n) : null;
        } while(child != null && (child.kind == SyntaxKind.CHARS ||
            child.kind == SyntaxKind.CDATA));
        final byte[] text = tb.finish();
        if(text.length != 0 && !(strip && Token.ws(text))) cont.add(Str.get(text));
      } else {
        n++;
        if(child.kind == SyntaxKind.ENCLOSED) cont.add(expr(child, Role.PART));
        else cont.add(((CNode) expr(child)).nested());
      }
    }
  }

  /**
   * Processes the "CompNodeName" rule.
   * @param node name
   * @param dflt default namespace (can be {@code null})
   * @return name
   * @throws QueryException query exception
   */
  private Expr compName(final SyntaxNode node, final byte[] dflt) throws QueryException {
    return node.kind == SyntaxKind.ENCLOSED ? enclosed(node) : qName(node, dflt);
  }

  /**
   * Processes the "CompNodeNCName" rule.
   * @param node name
   * @return name
   * @throws QueryException query exception
   */
  private Expr compNCName(final SyntaxNode node) throws QueryException {
    return node.kind == SyntaxKind.ENCLOSED ? enclosed(node) : Str.get(text(node));
  }

  // TYPES ========================================================================================

  /**
   * Processes the "SequenceType" rule.
   * @param node node
   * @return sequence type
   * @throws QueryException query exception
   */
  final SeqType sequenceType(final SyntaxNode node) throws QueryException {
    if(node.kind == SyntaxKind.EMPTY_SEQUENCE) return Types.EMPTY_SEQUENCE_Z;
    if(node.kind != SyntaxKind.SEQUENCE_TYPE) return itemType(node).seqType();
    return itemType(node.child(0)).seqType(switch(node.child(1).kind) {
      case QUESTION -> Occ.ZERO_OR_ONE;
      case PLUS -> Occ.ONE_OR_MORE;
      default -> Occ.ZERO_OR_MORE;
    });
  }

  /**
   * Processes the "ItemType" rule.
   * @param node node
   * @return item type
   * @throws QueryException query exception
   */
  final Type itemType(final SyntaxNode node) throws QueryException {
    switch(node.kind) {
      case NAME, URI_NAME -> {
        // attach default element namespace, or schema namespace if default is ##any
        final QNm name = qName(node, nsScope.typeNS());
        // basic type
        final Type type = BasicType.get(name, false);
        if(type != null) return type;
        if(eq(text(node), ENUMERATION)) throw error(TYPEUNKNOWN_X, node, BasicType.similar(name));
        // record dependency on a named type (for detecting cyclic type declarations)
        if(currentTypeDeps != null) currentTypeDeps.add(name);
        final TypeDecl td = sc.typeDecl(name);
        return td != null ? td.seqType.type : typeRef(name, node);
      }
      case ANNOTATED_TYPE -> {
        final AnnList anns = annotations(node).check(false, false);
        final int n = anns.size();
        final SyntaxNode type = node.child(n);
        if(type.kind == SyntaxKind.FUNCTION_TYPE) return functionType(type, anns);
        // annotations are not allowed for remaining types
        itemType(type);
        throw error(NOANN, node);
      }
      case ITEM_TYPE -> {
        return BasicType.ITEM;
      }
      case KIND_TEST -> {
        return NodeType.get(kindTest(node));
      }
      case UNKNOWN_TYPE -> throw error(WHICHTYPE_X, node, Type.similar(qName(node.child(0), null)));
      default -> {
        return compoundType(node);
      }
    }
  }

  /**
   * Processes choice, enumeration, function, map, array and record types.
   * @param node node
   * @return type
   * @throws QueryException query exception
   */
  private Type compoundType(final SyntaxNode node) throws QueryException {
    final int ns = node.size();
    final boolean any = ns == 1 && node.child(0).kind == SyntaxKind.STAR;
    switch(node.kind) {
      case CHOICE_TYPE -> {
        final ChoiceItemType.Builder builder = new ChoiceItemType.Builder();
        for(int n = 0; n < ns; n++) builder.add(itemType(node.child(n)));
        return builder.build();
      }
      case ENUM_TYPE -> {
        final TokenSet values = new TokenSet();
        for(int n = 0; n < ns; n++) values.add(stringLiteral(node.child(n)));
        return new EnumType(values);
      }
      case FUNCTION_TYPE -> {
        return functionType(node, AnnList.EMPTY);
      }
      case MAP_TYPE -> {
        if(any) return Types.MAP;
        final Type key = itemType(node.child(0));
        if(key instanceof final TypeRef ref && !ref.resolved()) {
          deferred.add(new DeferredRef(ref, info(node.child(0)), false));
        } else if(!key.instanceOf(BasicType.ANY_ATOMIC_TYPE)) {
          throw error(MAPTAAT_X, node.child(0), key);
        }
        return MapType.get(key, sequenceType(node.child(1)));
      }
      case ARRAY_TYPE -> {
        return any ? Types.ARRAY : ArrayType.get(sequenceType(node.child(0)));
      }
      case RECORD_TYPE -> {
        // record(*): any record; record(): empty map
        if(any) return Types.RECORD;
        if(ns == 0) return qc.shared.shape(new ShapeType(new TokenObjectMap<>(0)));
        final TokenObjectMap<ShapeField> fields = new TokenObjectMap<>();
        for(int n = 0; n < ns; n++) {
          final SyntaxNode field = node.child(n), nm = field.child(0);
          final byte[] name = nm.kind == SyntaxKind.STRING ? stringLiteral(nm) : text(nm);
          final SeqType seqType = field.size() > 1 ? sequenceType(field.child(1).child(0)) : null;
          if(fields.contains(name)) throw error(DUPFIELD_X, field, name);
          fields.put(name, new ShapeField(seqType));
        }
        return qc.shared.shape(new ShapeType(fields));
      }
      default -> throw Util.notExpected(node.kind);
    }
  }

  /**
   * Processes the "FunctionType" rule.
   * @param node node
   * @param anns annotations
   * @return type
   * @throws QueryException query exception
   */
  private Type functionType(final SyntaxNode node, final AnnList anns) throws QueryException {
    final AnnList assertions = anns.assertions();
    final int ns = node.size() - 1;
    if(node.last().kind == SyntaxKind.STAR) {
      return assertions.isEmpty() ? Types.FUNCTION :
        FuncType.get(assertions, null, (SeqType[]) null);
    }
    final SeqType[] args = new SeqType[ns];
    final QNmSet names = new QNmSet();
    for(int n = 0; n < ns; n++) {
      final SyntaxNode param = node.child(n);
      if(param.size() > 1) {
        final QNm name = qName(param.child(0), null);
        if(!names.add(name)) throw error(FUNCDUPL_X, param, name.varString());
      }
      args[n] = sequenceType(param.last());
    }
    return FuncType.get(assertions, sequenceType(node.last()), args);
  }

  /**
   * Returns the shared reference to a named type.
   * @param name type name
   * @param node node
   * @return type reference
   */
  private TypeRef typeRef(final QNm name, final SyntaxNode node) {
    final InputInfo ii = info(node);
    final TypeRef ref = typeRefs.computeIfAbsent(name, () -> new TypeRef(name, ii));
    if(ref.info() != ii) ref.add(ii);
    return ref;
  }

  /**
   * Processes the "CastTarget" rule.
   * @param node node
   * @return sequence type
   * @throws QueryException query exception
   */
  private SeqType castTarget(final SyntaxNode node) throws QueryException {
    final SyntaxNode target = node.child(0);
    final Type type = switch(target.kind) {
      case NAME, URI_NAME -> simpleType(target);
      case UNKNOWN_TYPE -> throw error(SIMPLETYPE_X, target,
          qName(target.child(0), null).prefixId(XML));
      default -> compoundType(target);
    };
    // check cast eligibility (forward references are re-checked after resolution)
    checkCastTarget(type, false, info(target));
    return type.seqType(node.size() > 1 ? Occ.ZERO_OR_ONE : Occ.EXACTLY_ONE);
  }

  /**
   * Returns the type for the name of a cast target.
   * @param node name
   * @return type
   * @throws QueryException query exception
   */
  private Type simpleType(final SyntaxNode node) throws QueryException {
    // attach default element namespace, or schema namespace if default is ##any
    final QNm name = qName(node, nsScope.typeNS());
    if(eq(text(node), ENUMERATION)) throw error(TYPEUNKNOWN_X, node, BasicType.similar(name));
    // schema type, list type, or (forward) reference to a named item type
    Type type = ListType.get(name);
    if(type != null) return type;
    type = BasicType.get(name, false);
    if(type == null ? name.eq(BasicType.ANY_SIMPLE_TYPE.qname()) :
      type.oneOf(BasicType.ANY_ATOMIC_TYPE, BasicType.NOTATION)) {
      throw error(INVALIDCAST_X, node, name.prefixId(XML));
    }
    if(type != null) return type;

    final TypeDecl td = sc.typeDecl(name);
    if(td != null) return td.seqType.type;
    // known schema type that is not simple (xs:anyType, xs:untyped)
    if(BasicType.get(name, true) != null) throw error(WHICHCAST_X, node, name.prefixId(XML));
    final TypeRef ref = typeRef(name, node);
    deferred.add(new DeferredRef(ref, info(node), true));
    return ref;
  }

  /**
   * Checks if a type is eligible as cast target (unresolved references are skipped).
   * @param type type to check
   * @param atomic type must be a generalized atomic type
   * @param ii input info
   * @throws QueryException query exception
   */
  static void checkCastTarget(final Type type, final boolean atomic,
      final InputInfo ii) throws QueryException {
    if(TypeRef.unresolved(type)) return;
    final Type tp = type.deref();
    // choice item type: all alternatives must be generalized atomic types
    if(tp instanceof final ChoiceItemType cit) {
      for(final Type alt : cit.types) checkCastTarget(alt, true, ii);
      return;
    }
    // generalized atomic type, enumeration type
    if(tp instanceof EnumType) return;
    if(tp instanceof final BasicType bt && bt.atomic() != null &&
        !bt.oneOf(BasicType.NOTATION, BasicType.ANY_ATOMIC_TYPE, BasicType.ANY_SIMPLE_TYPE))
      return;
    // schema list type; array, map, record types (components are checked while casting)
    if(!atomic && (tp instanceof ListType || tp instanceof ArrayType || tp instanceof MapType))
      return;
    throw INVALIDCAST_X.get(ii, type);
  }

  /**
   * Returns the node kind for a keyword.
   * @param keyword keyword
   * @return node kind
   */
  static Kind kind(final Keyword keyword) {
    return Kind.get(new QNm(keyword.string));
  }

  /**
   * Processes the "XNodeType" rule.
   * @param node node
   * @return test
   * @throws QueryException query exception
   */
  private Test kindTest(final SyntaxNode node) throws QueryException {
    final Keyword kw = node.child(0).keyword;
    if(kw == Keyword.JNODE) return jnodeTest(node);
    final int ns = node.size();
    if(ns > 1) {
      final SyntaxNode child = node.child(1);
      switch(kw) {
        case DOCUMENT_NODE -> {
          return new DocTest(child.kind == SyntaxKind.KIND_TEST ? kindTest(child) :
            Test.get(nameTestUnion(node, 1, ns, Kind.ELEMENT)));
        }
        case ELEMENT, ATTRIBUTE -> {
          return elemAttrTest(node, kind(kw));
        }
        case PROCESSING_INSTRUCTION -> {
          byte[] name = text(child);
          if(child.kind == SyntaxKind.STRING) {
            name = trim(stringLiteral(child));
            if(!XMLToken.isNCName(name)) throw error(INVNCNAME_X, child, name);
          }
          return NameTest.get(qc.shared.qName(name), Kind.PROCESSING_INSTRUCTION);
        }
        default -> throw error(SCHEMAINV_X, child,
            qName(child, nsScope.elemNS()).prefixString());
      }
    }
    return NodeTest.get(kind(kw));
  }

  /**
   * Processes the "ElementNodeType", "AttributeNodeType" and "TypeName" rules.
   * @param node node
   * @param kind node kind ({@link Kind#ELEMENT} or {@link Kind#ATTRIBUTE})
   * @return test
   * @throws QueryException query exception
   */
  private Test elemAttrTest(final SyntaxNode node, final Kind kind) throws QueryException {
    final SyntaxNode last = node.last();
    final boolean typed = last.kind == SyntaxKind.TYPE_NAME;
    final Test test = Test.get(nameTestUnion(node, 1, node.size() - (typed ? 1 : 0), kind));
    if(typed) {
      final QNm name = qName(last.child(0), nsScope.elemNS());
      Type ann = ListType.get(name);
      if(ann == null) ann = BasicType.get(name, true);
      if(ann == null) {
        qc.unresolved(error(TYPEUNDEF_X, last, BasicType.similar(name)));
        return test;
      }
      // nodes are untyped: elements are annotated with xs:untyped, attributes with xs:untypedAtomic
      if(!(kind == Kind.ELEMENT ? ann.oneOf(BasicType.ANY_TYPE, BasicType.UNTYPED) :
        ann.oneOf(BasicType.ANY_TYPE, BasicType.ANY_SIMPLE_TYPE, BasicType.ANY_ATOMIC_TYPE,
          BasicType.UNTYPED_ATOMIC))) return new AnnotationTest(test, ann);
    }
    return test;
  }

  /**
   * Processes the "NameTestUnion" rule.
   * @param node parent node
   * @param start index of the first test
   * @param end index after the last test
   * @param kind node kind ({@link Kind#ELEMENT}, {@link Kind#ATTRIBUTE}, or {@code null})
   * @return name tests
   * @throws QueryException query exception
   */
  private ArrayList<Test> nameTestUnion(final SyntaxNode node, final int start, final int end,
      final Kind kind) throws QueryException {
    final ArrayList<Test> tests = new ArrayList<>(end - start);
    for(int n = start; n < end; n++) tests.add(simpleNodeTest(node.child(n), kind, false));
    return tests;
  }

  /**
   * Processes the "JNodeType" rule.
   * @param node node
   * @return test
   * @throws QueryException query exception
   */
  private Test jnodeTest(final SyntaxNode node) throws QueryException {
    final int ns = node.size();
    Item key = null;
    if(ns > 1) {
      final SyntaxNode child = node.child(1);
      key = switch(child.kind) {
        case WILDCARD -> null;
        case PARENTHESIZED -> Empty.VALUE;
        case NAME -> Str.get(text(child));
        default -> literal(child);
      };
    }
    return JNodeTest.get(key, ns > 2 ? sequenceType(node.child(2)) : null);
  }

  // UPDATES ======================================================================================

  /**
   * Processes the "InsertExpr", "DeleteExpr", "RenameExpr" and "ReplaceExpr" rules.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr update(final SyntaxNode node) throws QueryException {
    qc.updating();
    final InputInfo ii = info(node);
    switch(node.kind) {
      case INSERT -> {
        final Expr source = expr(node.child(0), Role.PART);
        final Mode mode = Mode.valueOf(node.child(1).keyword.name());
        return new Insert(ii, source, mode, expr(node.child(2), Role.PART));
      }
      case DELETE -> {
        return new Delete(ii, expr(node.child(0), Role.PART));
      }
      case RENAME -> {
        return new Rename(ii, expr(node.child(0), Role.PART), expr(node.child(1), Role.PART));
      }
      default -> {
        final boolean value = node.has(Keyword.VALUE);
        final Expr target = expr(node.child(value ? 1 : 0), Role.PART);
        final Expr source = expr(node.last(), Role.PART);
        // replace value of: the source is processed like the content of a text constructor
        return new Replace(ii, target, value ? new CTxt(info(node.last()), source) : source, value);
      }
    }
  }

  /**
   * Processes the "CopyModifyExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr copyModify(final SyntaxNode node) throws QueryException {
    final int s = localVars.openScope(), ns = node.size() - 2;
    final Let[] lets = new Let[ns];
    for(int n = 0; n < ns; n++) {
      final SyntaxNode binding = node.child(n);
      final Var var = newVar(binding.child(0), Types.XNODE_O);
      final Expr expr = expr(binding.last(), Role.OPERAND);
      lets[n] = new Let(localVars.add(var), expr);
    }
    final Expr modify = expr(node.child(ns), Role.RESULT);
    final Expr rtrn = expr(node.child(ns + 1), Role.RESULT);
    localVars.closeScope(s);
    qc.updating();
    return new Transform(info(node), lets, modify, rtrn);
  }

  /**
   * Processes the "UpdatingFunctionCall" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr updatingCall(final SyntaxNode node) throws QueryException {
    final Expr func = expr(node.child(0));
    final Expr[] args = new Expr[node.size() - 1];
    for(int a = 0; a < args.length; a++) args[a] = expr(node.child(a + 1));
    qc.updating();
    return new DynFuncCall(info(node), true, false, func, args);
  }

  // FULL TEXT ====================================================================================

  /**
   * Processes the "FTContainsExpr" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private Expr ftContains(final SyntaxNode node) throws QueryException {
    final Expr expr = expr(node.child(0));
    final FTExpr select = ftExpr(node.child(1));
    if(node.size() > 2) throw error(FTIGNORE, node.child(2));
    return new FTContains(expr, select, info(node));
  }

  /**
   * Creates a full-text expression.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private FTExpr ftExpr(final SyntaxNode node) throws QueryException {
    return switch(node.kind) {
      case FT_SELECTION -> ftSelection(node);
      case FT_OR -> new FTOr(info(node), ftExprs(node, 0));
      case FT_AND -> new FTAnd(info(node), ftExprs(node, 0));
      case FT_MILD_NOT -> {
        // convert "A not in B not in ..." to "A not in (B or ...)"
        final InputInfo ii = info(node);
        final FTExpr expr = ftExpr(node.child(0));
        final FTExpr[] list = ftExprs(node, 1);
        final FTExpr not = list.length == 1 ? list[0] : new FTOr(ii, list);
        if(expr.usesExclude() || not.usesExclude()) throw FTMILD.get(ii);
        yield new FTMildNot(ii, expr, not);
      }
      case FT_NOT -> new FTNot(info(node), ftExpr(node.child(0)));
      case FT_PRIMARY -> ftPrimaryWithOptions(node);
      case FT_EXTENSION -> {
        final ArrayList<Pragma> pragmas = pragmas(node);
        FTExpr expr = ftExpr(node.last());
        for(int p = pragmas.size() - 1; p >= 0; p--) {
          expr = new FTExtension(info(node), pragmas.get(p), expr);
        }
        yield expr;
      }
      case PARENTHESIZED -> ftExpr(node.child(0));
      default -> ftWords(node);
    };
  }

  /**
   * Creates full-text expressions for the children of a node.
   * @param node node
   * @param start index of the first child
   * @return expressions
   * @throws QueryException query exception
   */
  private FTExpr[] ftExprs(final SyntaxNode node, final int start) throws QueryException {
    final FTExpr[] exprs = new FTExpr[node.size() - start];
    for(int e = 0; e < exprs.length; e++) exprs[e] = ftExpr(node.child(e + start));
    return exprs;
  }

  /**
   * Processes the "FTSelection" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private FTExpr ftSelection(final SyntaxNode node) throws QueryException {
    FTExpr expr = ftExpr(node.child(0));
    // the order refers to the selection without filters
    final SyntaxNode ordered = node.child(SyntaxKind.FT_ORDERED);
    if(ordered != null) expr = new FTOrder(info(ordered), expr);
    final int ns = node.size();
    for(int n = 1; n < ns; n++) {
      final SyntaxNode filter = node.child(n);
      final InputInfo ii = info(filter);
      switch(filter.kind) {
        case FT_ORDERED -> { }
        case FT_WINDOW -> expr = new FTWindow(ii, expr, expr(filter.child(0)), ftUnit(filter));
        case FT_DISTANCE -> {
          final Expr[] range = ftRange(filter.child(0), Itr.MIN);
          expr = new FTDistance(ii, expr, range[0], range[1], ftUnit(filter));
        }
        case FT_CONTENT -> {
          expr = new FTContent(ii, expr, FTContents.valueOf(filter.child(0).keyword.name()));
        }
        default -> expr = new FTScope(ii, expr, filter.child(0).is(Keyword.SAME),
            FTBigUnit.valueOf(filter.child(1).keyword.name()));
      }
    }
    return expr;
  }

  /**
   * Processes the "FTPrimaryWithOptions" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private FTExpr ftPrimaryWithOptions(final SyntaxNode node) throws QueryException {
    FTExpr expr = ftExpr(node.child(0));
    final FTOpt fto = new FTOpt();
    int n = 1;
    final int ns = node.size();
    for(; n < ns && node.child(n).kind == SyntaxKind.FT_OPTION; n++) {
      ftMatchOption(node.child(n), fto);
    }
    // check if specified language is not available
    final boolean found = n > 1;
    if(found) {
      if(fto.ln == null) fto.ln = Language.def();
      if(!Tokenizer.supportFor(fto.ln)) throw error(FTNOTOK_X, node.child(1), fto.ln);
      if(fto.is(ST) && !Stemmer.supportFor(fto.ln)) {
        throw error(FTNOSTEM_X, node.child(1), fto.ln);
      }
    }
    // weight option
    if(n < ns) expr = new FTWeight(info(node.child(n)), expr, enclosed(node.child(n).child(0)));
    // skip options if none were specified...
    return found ? new FTOptions(info(node.child(1)), expr, fto) : expr;
  }

  /**
   * Processes the "FTWords" rule.
   * @param node node
   * @return expression
   * @throws QueryException query exception
   */
  private FTExpr ftWords(final SyntaxNode node) throws QueryException {
    final Expr words = expr(node.child(0));
    FTMode mode = FTMode.ANY;
    Expr[] occ = null;
    final int ns = node.size();
    for(int n = 1; n < ns; n++) {
      final SyntaxNode child = node.child(n);
      if(child.kind == SyntaxKind.FT_TIMES) {
        occ = ftRange(child.child(0), Itr.ZERO);
      } else {
        mode = switch(child.keyword) {
          case ALL -> FTMode.ALL;
          case WORDS -> FTMode.ALL_WORDS;
          case WORD -> FTMode.ANY_WORD;
          case PHRASE -> FTMode.PHRASE;
          default -> FTMode.ANY;
        };
      }
    }
    return new FTWords(info(node), words, mode, occ);
  }

  /**
   * Processes the "FTRange" rule.
   * @param node node
   * @param min default minimum
   * @return minimum and maximum
   * @throws QueryException query exception
   */
  private Expr[] ftRange(final SyntaxNode node, final Itr min) throws QueryException {
    final Expr value = expr(node.child(1));
    return switch(node.child(0).keyword) {
      case EXACTLY -> new Expr[] { value, value };
      case LEAST -> new Expr[] { value, Itr.MAX };
      case MOST -> new Expr[] { min, value };
      default -> new Expr[] { value, expr(node.child(2)) };
    };
  }

  /**
   * Processes the "FTUnit" rule.
   * @param node parent node
   * @return unit
   */
  private static FTUnit ftUnit(final SyntaxNode node) {
    return FTUnit.valueOf(node.last().keyword.name());
  }

  /**
   * Processes the "FTMatchOption" rule.
   * @param node node
   * @param opt options
   * @throws QueryException query exception
   */
  final void ftMatchOption(final SyntaxNode node, final FTOpt opt) throws QueryException {
    final boolean using = !node.child(0).is(Keyword.NO);
    int n = using ? 0 : 1;
    final int ns = node.size();
    final Keyword kw = node.child(n++).keyword;
    switch(kw) {
      case LOWERCASE, UPPERCASE, CASE -> {
        if(opt.cs != null) throw error(FTDUP_X, node, Keyword.CASE);
        opt.cs = kw == Keyword.LOWERCASE ? FTCase.LOWER : kw == Keyword.UPPERCASE ? FTCase.UPPER :
          node.child(n).is(Keyword.SENSITIVE) ? FTCase.SENSITIVE : FTCase.INSENSITIVE;
      }
      case DIACRITICS -> {
        if(opt.isSet(DC)) throw error(FTDUP_X, node, kw);
        opt.set(DC, node.child(n).is(Keyword.SENSITIVE));
      }
      case LANGUAGE -> {
        if(opt.ln != null) throw error(FTDUP_X, node, kw);
        final byte[] lan = stringLiteral(node.child(n));
        opt.ln = Language.get(string(lan));
        if(opt.ln == null) throw error(FTNOTOK_X, node.child(n), lan);
      }
      case OPTION -> optionDecl(node.child(n), node.child(n + 1));
      case STEMMING -> {
        if(opt.isSet(ST)) throw error(FTDUP_X, node, kw);
        opt.set(ST, using);
      }
      case THESAURUS -> {
        if(opt.th != null) throw error(FTDUP_X, node, kw);
        opt.th = new ThesList(!using);
        for(; n < ns; n++) {
          if(node.child(n).kind == SyntaxKind.FT_LOCATION) ftThesaurusID(node.child(n), opt.th);
        }
      }
      case STOP -> {
        if(opt.sw != null) throw error(FTDUP_X, node, Keyword.STOP + " " + Keyword.WORDS);
        final StopWords sw = new StopWords();
        opt.sw = sw;
        boolean except = false;
        for(; n < ns; n++) {
          final SyntaxNode child = node.child(n);
          if(child.is(Keyword.DEFAULT)) sw.requestDefaults();
          else if(child.is(Keyword.UNION)) except = false;
          else if(child.is(Keyword.EXCEPT)) except = true;
          else ftStopWords(child, sw, except);
        }
      }
      case WILDCARDS -> {
        if(opt.isSet(WC)) throw error(FTDUP_X, node, kw);
        if(opt.is(FZ)) throw error(FT_OPTIONS, node);
        opt.set(WC, using);
      }
      default -> {
        // extension to the official extension: "using fuzzy"
        if(opt.isSet(FZ)) throw error(FTDUP_X, node, Keyword.FUZZY);
        if(opt.is(WC)) throw error(FT_OPTIONS, node);
        opt.set(FZ, using);
        if(n < ns) opt.errors = Math.clamp(ftInteger(node.child(n)), 0, Integer.MAX_VALUE);
      }
    }
  }

  /**
   * Processes the "FTStopWords" rule.
   * @param node node
   * @param sw stop words
   * @param except exclude stop words
   * @throws QueryException query exception
   */
  private void ftStopWords(final SyntaxNode node, final StopWords sw, final boolean except)
      throws QueryException {
    if(node.kind == SyntaxKind.FT_LOCATION) {
      // optional: resolve URI reference
      final InputInfo ii = info(node.child(0));
      final String location = string(stringLiteral(node.child(0)));
      sw.add(qc.resources.stopWords(location, sc, ii), location, except, ii);
    } else {
      for(final SyntaxNode child : node.children) {
        final byte[] word = stringLiteral(child);
        if(except) sw.remove(word);
        else sw.add(word);
      }
    }
  }

  /**
   * Processes the "FTThesaurusID" rule.
   * @param node node
   * @param queries thesaurus queries
   * @throws QueryException query exception
   */
  private void ftThesaurusID(final SyntaxNode node, final ThesList queries) throws QueryException {
    // optional: resolve URI reference
    final InputInfo ii = info(node.child(0));
    final String location = string(stringLiteral(node.child(0)));
    final IO fl = qc.resources.thesaurus(location, sc, ii);
    byte[] rel = EMPTY;
    long min = 0, max = ThesAccessor.LEVELS;
    final int ns = node.size();
    for(int n = 1; n < ns; n++) {
      final SyntaxNode child = node.child(n);
      if(child.kind == SyntaxKind.STRING) {
        rel = stringLiteral(child);
      } else if(child.kind == SyntaxKind.FT_RANGE) {
        final Keyword kw = child.child(0).keyword;
        final long value = ftInteger(child.child(1));
        if(kw != Keyword.MOST) min = value;
        max = kw == Keyword.LEAST ? Long.MAX_VALUE : kw == Keyword.FROM ?
          ftInteger(child.child(2)) : value;
      }
    }
    queries.add(new ThesAccessor(null, location, fl, rel, min, max, ii));
  }

  /**
   * Returns the number of errors or a thesaurus level.
   * @param node integer
   * @return value
   * @throws QueryException query exception
   */
  private long ftInteger(final SyntaxNode node) throws QueryException {
    return ((ANum) literal(node)).itr();
  }

  // INPUT ========================================================================================

  /**
   * Returns the text of a node.
   * @param node node
   * @return text
   */
  final byte[] text(final SyntaxNode node) {
    return Arrays.copyOfRange(input, node.start, node.end);
  }

  /**
   * Creates input information for the start of a node.
   * @param node node
   * @return input info
   */
  final InputInfo info(final SyntaxNode node) {
    return info(node.start);
  }

  /**
   * Creates input information for an offset.
   * @param offset offset
   * @return input info
   */
  final InputInfo info(final int offset) {
    return positions.info(offset, nsScope, declaration);
  }

  /**
   * Raises the first syntax error.
   * @param tree syntax tree
   * @throws QueryException query exception
   */
  final void checkSyntax(final SyntaxTree tree) throws QueryException {
    if(!tree.errors.isEmpty()) {
      final SyntaxError error = tree.errors.getFirst();
      throw error.error().get(info(error.offset()), error.args());
    }
  }

  /**
   * Creates an error at the start of a node.
   * @param error error
   * @param node node
   * @param args error arguments
   * @return error
   */
  final QueryException error(final QueryError error, final SyntaxNode node,
      final Object... args) {
    return error.get(info(node), args);
  }
}
