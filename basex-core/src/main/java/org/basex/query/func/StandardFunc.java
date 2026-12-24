package org.basex.query.func;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.Map.*;
import java.util.function.*;

import org.basex.core.*;
import org.basex.core.jobs.*;
import org.basex.core.locks.*;
import org.basex.core.users.*;
import org.basex.data.*;
import org.basex.io.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.*;
import org.basex.query.iter.*;
import org.basex.query.scope.*;
import org.basex.query.util.*;
import org.basex.query.util.collation.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;
import org.basex.util.options.*;

/**
 * Built-in functions.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class StandardFunc extends Arr {
  /** Function definition. */
  public FuncDefinition definition;
  /** Options, parsed at compile time (can be {@code null}). */
  private Options staticOptions;

  /**
   * Constructor.
   */
  protected StandardFunc() {
    super(null, Types.ITEM_ZM);
  }

  /**
   * Initializes the function.
   * @param ii input info (can be {@code null})
   * @param df function definition
   * @param args function arguments
   */
  final void init(final InputInfo ii, final FuncDefinition df, final Expr[] args) {
    info = ii;
    definition = df;
    exprs = args;
    exprType.assign(df.seqType);
  }

  /**
   * Checks if the current user and the calling code have the permission to call this function.
   * @param qc query context
   * @throws QueryException query exception
   */
  final void checkPerm(final QueryContext qc) throws QueryException {
    checkPerm(qc, definition.perm);
  }

  @Override
  public final Expr optimize(final CompileContext cc) throws QueryException {
    try {
      checkPerm(cc.qc);
      return optimized(cc);
    } catch(final CompileContext.Deferred ignore) {
      // templates: functions that depend on the query are checked and optimized per query
      return this;
    }
  }

  /**
   * Optimizes the function.
   * @param cc compilation context
   * @return optimized or original expression
   * @throws QueryException query exception
   */
  private Expr optimized(final CompileContext cc) throws QueryException {
    simplifyArgs(cc);
    // parse constant options, check keys and constant values of others
    final Supplier<? extends Options> options = definition.options;
    if(options != null && staticOptions == null) {
      final Expr expr = arg(definition.optionsArg);
      try {
        if(expr instanceof final Value value) {
          staticOptions = toOptions(value, options.get(), cc.qc).seal();
        } else {
          options.get().check(expr, cc.qc, info);
        }
      } catch(final QueryException ex) {
        throw error(ex);
      }
    }

    // apply custom optimizations
    final Expr expr = opt(cc);
    if(expr != this) return cc.replaceWith(this, expr);

    // pre-evaluate if arguments are values and not too large
    final SeqType st = definition.seqType;
    return values(st.occ.max > 1 || st.type instanceof FType, cc) && isSimple() &&
      !has(Flag.CNS, Flag.DYN) ? cc.preEval(this) : this;
  }

  /**
   * Simplifies the types of all arguments. This function is overridden by functions that
   * rely on the original argument type.
   * @param cc compilation context
   * @throws QueryException query exception
   */
  protected void simplifyArgs(final CompileContext cc) throws QueryException {
    final int al = args().length;
    for(int a = 0; a < al; a++) {
      // consider variable-size parameters
      final int p = Math.min(a, definition.types.length - 1);
      final Type type = definition.types[p].type;
      // string-length(string($elem)) → string-length($elem)
      if(type.instanceOf(BasicType.ANY_ATOMIC_TYPE)) {
        final Simplify mode = simplifyMode(type);
        arg(a, arg -> arg.simplifyFor(mode, cc));
      } else if(type instanceof final FuncType ft && ft.declType != null &&
          ft.declType.instanceOf(Types.ANY_ATOMIC_TYPE_ZM)) {
        // sort($input, (), fn($x) { data($x) }) → sort($input, (), fn($x) { $x })
        arg(a, arg -> arg.simplifyFunc(Simplify.DATA, cc));
      }
    }
  }

  /**
   * Returns the simplification mode for an argument with the specified atomic parameter type.
   * @param type parameter type
   * @return simplification mode
   */
  protected Simplify simplifyMode(final Type type) {
    return type == BasicType.DOUBLE ? Simplify.NUMBER :
      type == BasicType.NUMERIC ? Simplify.numeric(sc()) :
      type.instanceOf(BasicType.STRING) ? Simplify.STRING : Simplify.DATA;
  }

  /**
   * Performs function-specific optimizations.
   * @param cc compilation context
   * @return optimized or original expression
   * @throws QueryException query exception
   */
  @SuppressWarnings("unused")
  protected Expr opt(final CompileContext cc) throws QueryException {
    return this;
  }

  /**
   * Adapts the code of an error raised by this function.
   * @param ex query exception
   * @return converted exception
   */
  protected QueryException error(final QueryException ex) {
    return ex;
  }

  @Override
  public StandardFunc copy(final CompileContext cc, final IntObjectMap<Var> vm) {
    final StandardFunc sf = definition.get(info, copyAll(cc, vm, args()));
    sf.staticOptions = staticOptions;
    return copyType(sf);
  }

  /**
   * Optimizes a function that returns an empty sequence when the first atomized argument is empty,
   * and adjusts the occurrence indicator if the argument will always yield one item.
   * @return original or optimized expression
   */
  protected final Expr optFirst() {
    return optFirst(true, true, null);
  }

  /**
   * Optimizes a function that returns an empty sequence when the first argument or the
   * context value is empty.
   * <ul>
   *   <li> Returns the first argument (or the context) if it yields an empty sequence.</li>
   *   <li> Sets the occurrence indicator to 1 if the argument returns at least one item.</li>
   * </ul>
   * @param occ assign occurrence indicator
   *   ({@code true} if function will always yield one result if first argument is non-empty)
   * @param atom argument will be atomized
   * @param value context value (ignored if {@code null})
   * @return original or optimized expression
   */
  protected final Expr optFirst(final boolean occ, final boolean atom, final Value value) {
    final Expr expr = defined(0) ? arg(0) : value;
    if(expr != null) {
      final SeqType st = expr.seqType();
      if(st.zero()) return expr instanceof Dummy ? Empty.VALUE : expr;
      if(occ && (atom ? st.atomOcc() : st.occ).min >= 1 && exprType.seqType().zeroOrOne()) {
        exprType.assign(Occ.EXACTLY_ONE);
      }
    }
    return this;
  }

  /**
   * Optimizes a function that returns an empty sequence when one of two atomized arguments
   * is empty.
   * @param expr1 first argument
   * @param expr2 second argument
   * @param cc compilation context
   * @return original or optimized expression
   * @throws QueryException query exception
   */
  protected final Expr optPair(final Expr expr1, final Expr expr2, final CompileContext cc)
      throws QueryException {
    final SeqType st1 = expr1.seqType(), st2 = expr2.seqType();
    if(st1.zero()) return cc.voidAndReturn(expr2, expr1, info);
    if(st2.zero()) return cc.voidAndReturn(expr1, expr2, info);
    if(st1.atomOcc().min >= 1 && st2.atomOcc().min >= 1) exprType.assign(Occ.EXACTLY_ONE);
    return this;
  }

  /**
   * Serializes the data from the specified iterator.
   * @param iter data to serialize
   * @param sopts serialization parameters
   * @param err error to raise
   * @param qc query context
   * @return result
   * @throws QueryException query exception
   */
  protected final byte[] serialize(final Iter iter, final SerializerOptions sopts,
      final QueryError err, final QueryContext qc) throws QueryException {
    return Serializer.serialize(iter, sopts, err, info, qc);
  }

  @Override
  public final boolean has(final Flag... flags) {
    for(final Flag flag : flags) {
      if(switch(flag) {
        case HOF -> hofOffsets() > 0;
        case UPD -> hasUPD();
        case CTX -> hasCTX();
        case CNS -> hasCNS();
        case NDT -> hasNDT() || funcArgs(flag);
        case DYN -> definition.has(flag) || funcArgs(flag);
        default -> definition.has(flag);
      }) return true;
    }
    // check arguments (without function invocation; it only applies to the function itself)
    return super.has(Flag.remove(flags, Flag.HOF));
  }

  /**
   * Checks whether the bodies of function arguments may have the specified property.
   * @param flag flag
   * @return result of check
   */
  private boolean funcArgs(final Flag flag) {
    final int hof = hofOffsets(), al = args().length;
    for(int a = 0; a < al; a++) {
      if((hof & 1 << a) != 0 && switch(arg(a)) {
        case final FuncItem fi -> fi.expr.has(flag);
        case final Closure closure -> closure.has(flag);
        default -> true;
      }) return true;
    }
    return false;
  }

  /**
   * Indicates if this function is updating.
   * @return result of check
   */
  public boolean hasUPD() {
    return definition.has(Flag.UPD);
  }

  /**
   * Indicates if this function relies on the context.
   * @return result of check
   */
  public boolean hasCTX() {
    return definition.has(Flag.CTX);
  }

  /**
   * Indicates if this function constructs nodes.
   * @return result of check
   */
  public boolean hasCNS() {
    return definition.has(Flag.CNS);
  }

  /**
   * Indicates if this function is nondeterministic.
   * @return result of check
   */
  public boolean hasNDT() {
    return definition.has(Flag.NDT);
  }

  /**
   * Returns the offsets to possible higher-order function arguments.
   * Used to assess further properties, e.g. if a function is nondeterministic.
   * @return bit offsets to function arguments (1: first argument, 2: second argument, 4: ...),
   *   {@code 0} if no HOF parameter exists, or
   *   {@code Integer#MAX_VALUE} if the functions cannot be accessed via offsets
   */
  protected int hofOffsets() {
    if(definition.has(Flag.HOF)) return Integer.MAX_VALUE;
    int bits = 0;
    final int tl = definition.types.length;
    for(int t = 0; t < tl; t++) {
      if(definition.types[t].type instanceof FuncType) bits |= hofOffset(t);
    }
    return bits;
  }

  /**
   * Returns a higher-order bit offset for the specified argument if it is present.
   * @param i index of argument
   * @return bit offset or {@code 0}
   * @see #hofOffsets
   */
  protected final int hofOffset(final int i) {
    return defined(i) ? 1 << i : 0;
  }

  @Override
  public boolean vacuous() {
    return size() == 0 && !has(Flag.UPD);
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    final Data data = data();
    return (data == null || visitor.database(data)) && super.accept(visitor);
  }

  /**
   * Returns a coerced version of a function item argument.
   * @param i index of argument
   * @param cc compilation context
   * @return coerced argument
   * @throws QueryException query exception
   */
  public final Expr coerceFunc(final int i, final CompileContext cc) throws QueryException {
    return coerceFunc(i, cc, -1);
  }

  /**
   * Returns a coerced version of a function item argument.
   * @param i index of function argument
   * @param cc compilation context
   * @param arity arity of target function (ignored if {@code -1})
   * @return coerced argument
   * @throws QueryException query exception
   */
  public final Expr coerceFunc(final int i, final CompileContext cc, final int arity)
      throws QueryException {

    FuncType ft = (FuncType) definition.types[i].type;
    if(arity != -1 && arity != ft.argTypes.length) ft = ft.with(arity);
    return new TypeCheck(info, arg(i), ft.seqType()).optimize(cc);
  }

  /**
   * Simplifies a function that returns the items of its first argument in a different order.
   * @param mode mode of simplification
   * @param cc compilation context
   * @return simplified or original expression
   * @throws QueryException query exception
   */
  protected final Expr simplifyOrder(final Simplify mode, final CompileContext cc)
      throws QueryException {
    // count(reverse(A)) → count(A), $a = sort(B) → $a = B
    final Expr input = mode.unordered() ? reordered(this) : null;
    return cc.simplify(this, input != null ? input : this, mode);
  }

  /**
   * Returns the arity of a function expression.
   * @param expr function
   * @return arity, or {@code -1} if unknown
   */
  public static int arity(final Expr expr) {
    final FuncType ft = expr.funcType();
    if(ft != null) {
      final SeqType[] at = ft.argTypes;
      if(at != null) return at.length;
    }
    return -1;
  }

  /**
   * Opens a database at compile time.
   * @param cc compilation context
   * @return self reference
   * @throws QueryException query exception
   */
  protected final Expr compileData(final CompileContext cc) throws QueryException {
    if(cc.dynamicContext() && defined(0) && arg(0) instanceof Value) {
      final Data data = toData(cc.qc);
      exprType.data(data);
      cc.info(OPTOPEN_X, data.meta.name);
    }
    return this;
  }

  /**
   * Returns the input of an expression that only reorders the items of its own input.
   * @param input input expression
   * @return input of the expression, or {@code null}
   */
  protected static Expr reordered(final Expr input) {
    return (Function.REVERSE.is(input) || Function.SORT.is(input) ||
      Function.SORT_BY.is(input) || Function.SORT_WITH.is(input)) && !input.has(Flag.NDT) ?
      input.arg(0) : null;
  }

  /**
   * Tries to embed a positional function call in the input argument.
   * @param cc compilation context
   * @param skip skip evaluation of remaining operands
   * @return optimized or original expression
   * @throws QueryException query exception
   */
  protected Expr embed(final CompileContext cc, final boolean skip) throws QueryException {
    final QueryFunction<Expr, Expr> call = input -> definition.get(info,
        new ExprList().add(args()).set(0, input).finish()).optimize(cc);

    // head($nodes ! name()) → head($nodes) ! name()
    // foot((1 to 8) ! <_>{ . }</_>) → foot((1 to 8)) ! <_>{ . }</_>
    // do not rewrite positional access: foot($nodes ! position())
    // do not rewrite non-deterministic expressions: foot($nodes ! file:append($name, .))
    if(arg(0) instanceof SimpleMap) {
      final Expr[] ops = arg(0).args();
      if(Checks.all(ops, op ->
          op == ops[0] || op.seqType().one() && !op.has(Flag.POS, Flag.NDT))) {
        final Expr fn = call.apply(ops[0]);
        return skip ? fn : SimpleMap.get(cc, info, new ExprList(ops.clone()).set(0, fn).finish());
      }
    }
    // util:range(if(C) then A else B, 1, $n)
    // → if(C) then util:range(A, 1, $n) else util:range(B, 1, $n)
    // count(switch($s) case 'a' return A default return B)
    // → switch($s) case 'a' return count(A) default return count(B)
    // do not duplicate expensive arguments: subsequence(if(C) then A else B, f($x))
    if(Checks.all(args(), arg -> arg == arg(0) ||
        arg instanceof Value || arg instanceof VarRef || arg instanceof ContextValue)) {
      final Expr mapped = arg(0).mapBranches(call, cc);
      if(mapped != null) return mapped;
    }
    return this;
  }

  /**
   * Evaluates an argument that is guarded by a non-empty input (first argument).
   * @param <T> result type
   * @param supplier argument evaluation
   * @param empty result for an empty input
   * @param qc query context
   * @return result of the evaluation, or the empty result if it failed and the input is empty
   * @throws QueryException query exception
   */
  protected final <T> T guarded(final QuerySupplier<T> supplier, final T empty,
      final QueryContext qc) throws QueryException {
    try {
      return supplier.get();
    } catch(final QueryException ex) {
      if(qc.next(arg(0).iter(qc)) != null) throw ex;
      return empty;
    }
  }

  /**
   * Evaluates an expression to a date.
   * @param expr expression
   * @param qc query context
   * @return date or {@code null}
   * @throws QueryException query exception
   */
  protected final ADate toGregorianOrNull(final Expr expr, final QueryContext qc)
      throws QueryException {
    final Item item = atomItem(expr, qc);
    return item.isEmpty() ? null : (ADate) coerce(item, Types.GREGORIAN_ZO, expr, qc);
  }

  /**
   * Evaluates an expression to a date of the specified type.
   * @param expr expression
   * @param type expected type
   * @param qc query context
   * @return date, or {@code null} if the expression yields an empty sequence
   * @throws QueryException query exception
   */
  protected final ADate toDateOrNull(final Expr expr, final BasicType type,
      final QueryContext qc) throws QueryException {
    final Item item = atomItem(expr, qc);
    return item.isEmpty() ? null : (ADate) coerce(item, type, expr, qc);
  }

  /**
   * Converts an item to a compact node.
   * @param item item
   * @param qc query context
   * @return compact node
   * @throws QueryException query exception
   */
  protected final DBNode toDBNode(final Item item, final QueryContext qc) throws QueryException {
    if(item instanceof final DBNode node) {
      // fragments are unnamed; named main-memory instances are databases if MAINMEM is enabled
      final Data data = node.data();
      if(!data.inMemory() || !data.meta.name.isEmpty() &&
          qc.options().get(MainOptions.MAINMEM)) return node;
    }
    throw DB_NODE_X.get(info, item);
  }

  /**
   * Evaluates an expression to a token contained in an {@link AStr} instance.
   * @param expr expression
   * @param qc query context
   * @return {@link AStr} instance
   * @throws QueryException query exception
   */
  protected final AStr toStr(final Expr expr, final QueryContext qc) throws QueryException {
    final Item value = atomItem(expr, qc);
    return value instanceof final AStr str ? str : Str.get(toToken(value, expr));
  }

  /**
   * Evaluates an expression to a token contained in an {@link AStr} instance.
   * @param expr expression
   * @param qc query context
   * @return {@link AStr} instance (zero-length if result is an empty sequence)
   * @throws QueryException query exception
   */
  protected final AStr toZeroStr(final Expr expr, final QueryContext qc) throws QueryException {
    final Item value = atomItem(expr, qc);
    return value.isEmpty() ? Str.EMPTY : value instanceof final AStr str ? str :
      Str.get(toToken(value, expr));
  }

  /**
   * Evaluates an expression to a map.
   * @param expr expression
   * @param qc query context
   * @return map (empty map if the expression yields an empty sequence)
   * @throws QueryException query exception
   */
  protected final XQMap toEmptyMap(final Expr expr, final QueryContext qc) throws QueryException {
    final Item item = expr.unwrappedItem(qc, info);
    return item.isEmpty() ? XQMap.empty() : toMap(item, expr);
  }

  /**
   * Evaluates an expression to a duration.
   * @param expr expression
   * @param qc query context
   * @return duration, or {@code null} if the expression yields an empty sequence
   * @throws QueryException query exception
   */
  protected final Dur toDurOrNull(final Expr expr, final QueryContext qc) throws QueryException {
    final Item item = atomItem(expr, qc);
    return item.isEmpty() ? null : (Dur) coerce(item, BasicType.DURATION, expr, qc);
  }

  @Override
  protected final QueryException argTypeError(final Item item, final Type type, final Expr expr) {
    // find argument; if it is supplied more than once, choose the one with an incompatible type
    final SeqType[] types = definition.types;
    final int al = exprs.length, tl = types.length;
    int arg = -1, found = 0;
    boolean mismatch = false;
    for(int a = 0; a < al; a++) {
      if(exprs[a] != expr) continue;
      final boolean mm = !types[Math.min(a, tl - 1)].instance(item);
      if(found == 0 || mm && !mismatch) {
        arg = a;
        found = 1;
        mismatch = mm;
      } else if(mm == mismatch) {
        found++;
      }
    }
    if(found != 1) return super.argTypeError(item, type, expr);

    final SeqType st = types[Math.min(arg, tl - 1)];
    return typeError(item, mismatch ? st : type.seqType(), definition.paramName(arg), info);
  }

  @Override
  protected final QNm argName(final Expr expr) {
    int arg = -1;
    final int al = exprs.length;
    for(int a = 0; a < al; a++) {
      if(exprs[a] != expr) continue;
      if(arg != -1) return null;
      arg = a;
    }
    return arg != -1 ? definition.paramName(arg) : null;
  }

  /**
   * Evaluates an expression to a collation.
   * @param expr expression
   * @param qc query context
   * @return collation (can be {@code null})
   * @throws QueryException query exception
   */
  protected final Collation toCollation(final Expr expr, final QueryContext qc)
      throws QueryException {
    return toCollation(toTokenOrNull(expr, qc), qc);
  }

  /**
   * Evaluates an item to a collation.
   * @param collation collation URI (can be {@code null})
   * @param qc query context
   * @return collation (can be {@code null})
   * @throws QueryException query exception
   */
  protected final Collation toCollation(final byte[] collation, final QueryContext qc)
      throws QueryException {
    return Collations.get(collation, qc, info, WHICHCOLL_X);
  }

  /**
   * Checks if the function can be pre-evaluated despite a collation argument.
   * @param c position of the collation argument
   * @param cc compile context
   * @return {@code true} if no collation is defined or if it is a valid static value
   * @throws QueryException query exception
   */
  protected final boolean validCollation(final int c, final CompileContext cc)
      throws QueryException {
    if(!defined(c)) return true;
    if(arg(c) instanceof final Value collation) {
      toCollation(collation, cc.qc);
      return true;
    }
    return false;
  }

  /**
   * Evaluates an expression to a file path.
   * @param expr expression
   * @param qc query context
   * @return file path
   * @throws QueryException query exception
   */
  protected final Path toPath(final Expr expr, final QueryContext qc) throws QueryException {
    return toPath(toString(expr, qc), qc);
  }

  /**
   * Converts a path to a file path.
   * @param path path string
   * @param qc query context
   * @return file path
   * @throws QueryException query exception
   */
  protected final Path toPath(final String path, final QueryContext qc) throws QueryException {
    final Path p = toRawPath(path);
    final Path cd = qc.resources.currentDir;
    return cd != null ? cd.resolve(p) : p;
  }

  /**
   * Evaluates an expression to a file path that is not resolved against the current directory.
   * @param expr expression
   * @param qc query context
   * @return file path
   * @throws QueryException query exception
   */
  protected final Path toRawPath(final Expr expr, final QueryContext qc) throws QueryException {
    return toRawPath(toString(expr, qc));
  }

  /**
   * Converts a path to a file path that is not resolved against the current directory.
   * @param path path string
   * @return file path
   * @throws QueryException query exception
   */
  protected final Path toRawPath(final String path) throws QueryException {
    try {
      if(!IOUrl.isFileURL(path)) return Paths.get(path);
      // Paths.get(URI) rejects non-ASCII characters on Unix, File(URI) rejects server names
      final URI uri = new URI(path);
      return uri.getRawAuthority() != null ? Paths.get(uri) : new File(uri).toPath();
    } catch(final IllegalArgumentException | URISyntaxException ex) {
      throw FILE_INVALID_PATH_X.get(info, path).cause(ex);
    }
  }

  /**
   * Evaluates an expression to a reference to an existing input resource.
   * @param expr expression
   * @param qc query context
   * @return input resource
   * @throws QueryException query exception
   */
  protected final IO toIO(final Expr expr, final QueryContext qc) throws QueryException {
    return toIO(toString(expr, qc), false);
  }

  /**
   * Returns a reference to an existing input resource.
   * @param uri URI string
   * @param content allow string content
   * @return IO reference
   * @throws QueryException query exception
   */
  protected final IO toIO(final String uri, final boolean content) throws QueryException {
    final IO io = sc().location(uri, null, info);
    if(io == null) throw RESURI_X.get(info, uri);
    if(io instanceof IOContent && io.path().isEmpty()) {
      if(!content) throw RESURI_X.get(info, uri);
    } else {
      final String path = IOUrl.stripUserInfo(io.toString());
      if(io instanceof IOFile && io.isDir()) throw RESDIR_X.get(info, io);
      if(!io.exists()) throw RESWHICH_X.get(info, path);
      if(!Uri.get(uri).isValid()) throw RESURI_X.get(info, IOUrl.stripUserInfo(uri));
    }
    return io;
  }

  /**
   * Converts a string item (URI or string content) to an input reference.
   * @param item item
   * @param expr expression that yielded the item
   * @return IO reference
   * @throws QueryException query exception
   */
  protected final IO toIO(final Item item, final Expr expr) throws QueryException {
    if(item.type.isStringOrUntyped()) return toIO(toString(item), true);
    throw argTypeError(item, Types.STRING_OR_NODE, expr);
  }

  /**
   * Evaluates an expression to an input resource.
   * @param expr expression (xs:anyURI with URI or xs:string with content)
   * @param qc query context
   * @return input resource
   * @throws QueryException query exception
   */
  protected final IOContent toContent(final Expr expr, final QueryContext qc)
      throws QueryException {
    return toContent(toAtomItem(expr, qc), expr, qc);
  }

  /**
   * Returns an input resource.
   * @param item item
   * @param expr expression that yielded the item (can be {@code null})
   * @param qc query context
   * @return input resource
   * @throws QueryException query exception
   */
  protected final IOContent toContent(final Item item, final Expr expr, final QueryContext qc)
      throws QueryException {
    return item instanceof Uri ? toContent(string(item.string(info)), qc) :
      new IOContent(toToken(item, expr));
  }

  /**
   * Creates a job specification for a query or a function to be invoked.
   * @param query query or function to be invoked
   * @param args variable bindings or function arguments
   * @param options job options
   * @param service register job as service
   * @param qc query context
   * @return job specification
   * @throws QueryException query exception
   */
  protected final QueryJobSpec toJobSpec(final Expr query, final Expr args,
      final JobOptions options, final boolean service, final QueryContext qc)
      throws QueryException {

    final Item item = query.unwrappedItem(qc, info);
    final FuncItem function = toInvocable(item, query);
    if(function != null) {
      // a service is written to disk, and a scheduled job outlives the query that created it
      if(service || QueryJobSpec.scheduled(options)) throw JOBS_FUNCTION.get(info);
      // the job must not depend on the query that created it: copy database nodes
      final Value[] values = toArguments(args, function, qc);
      for(int v = 0; v < values.length; v++) {
        values[v] = values[v].materialize(TransferVisitor.SHAREABLE, true, info, qc);
      }
      return new QueryJobSpec(options,
          function.materialize(TransferVisitor.SHAREABLE, true, info, qc), values).
          queryOptions(qc.optionsState());
    }

    final IOContent content = toContent(item, query, qc);
    final String uri = toBaseUri(content.url(), options, JobOptions.BASE_URI);
    options.set(JobOptions.BASE_URI, uri != null ? uri : string(sc().baseURI().string()));
    final HashMap<String, Value> bindings = toBindings(args, qc);
    if(service) {
      if(!bindings.isEmpty()) throw JOBS_SERVICE.get(info);
      // the id is the only handle for unregistering a service
      final String id = options.get(JobOptions.ID);
      if(id == null || id.isEmpty()) throw JOBS_SERVICE_ID.get(info);
      // runtime restrictions are bound to the calling session, not to a persisted job
      for(final Option<?> restriction : JobOptions.RESTRICTIONS) {
        if(options.modified(restriction)) throw JOBS_SERVICE_X.get(info, restriction.name());
      }
      // services are restarted from their persisted options, which have no nested parameters
      final Option<?> serializer = JobOptions.SERIALIZER;
      if(options.contains(serializer)) throw JOBS_SERVICE_X.get(info, serializer.name());
    }

    // copy database nodes of variable values
    for(final Entry<String, Value> binding : bindings.entrySet()) {
      binding.setValue(binding.getValue().materialize(TransferVisitor.SHAREABLE, true, info, qc));
    }
    // services are restarted from disk: they must not depend on the options of the caller
    return new QueryJobSpec(options, bindings, content, qc.modules.resolver,
        uri != null ? null : "").queryOptions(service ? null : qc.optionsState());
  }

  /**
   * Returns a materialized, compact version of the specified value.
   * @param value value
   * @param qc query context
   * @return compact value
   * @throws QueryException query exception
   */
  protected final Value compact(final Value value, final QueryContext qc) throws QueryException {
    try {
      return value.materialize(n -> false, info, qc).shrink(qc);
    } catch(final StackOverflowError ex) {
      throw BASEX_NESTED.get(info).cause(ex);
    }
  }

  /**
   * Annotates the inline functions of the first two arguments for evaluation in another query.
   */
  protected final void evalFunc() {
    final ASTVisitor visitor = new ASTVisitor() {
      @Override
      public boolean subScope(final Scope scope) {
        if(scope instanceof final Closure closure) closure.eval();
        return true;
      }
    };
    for(int a = 0; a < 2 && defined(a); a++) arg(a).accept(visitor);
  }

  /**
   * Returns a function item that can be invoked as query.
   * @param item item
   * @param expr expression that yielded the item
   * @return function item, or {@code null} if the item is no function
   * @throws QueryException query exception
   */
  protected final FuncItem toInvocable(final Item item, final Expr expr) throws QueryException {
    if(item instanceof final FuncItem function) return function;
    // maps and arrays are function items, but they are no queries either
    if(item instanceof FItem) throw argTypeError(item, Types.QUERY_SPEC_O.type, expr);
    return null;
  }

  /**
   * Evaluates an expression to the arguments of a function to be invoked.
   * @param expr expression
   * @param function function item
   * @param qc query context
   * @return function arguments
   * @throws QueryException query exception
   */
  protected final Value[] toArguments(final Expr expr, final FuncItem function,
      final QueryContext qc) throws QueryException {

    final Item item = expr.unwrappedItem(qc, info);
    final XQArray array = item.isEmpty() ? XQArray.empty() : toArray(item, expr);
    final int as = (int) array.structSize();
    final int ar = function.arity();
    if(as != ar) throw applyError(function, as, ar, true, info);

    final Value[] args = new Value[as];
    int a = 0;
    for(final Value member : array.members()) args[a++] = member;
    return args;
  }

  /**
   * Returns an input resource.
   * @param source source
   * @param qc query context
   * @return input resource
   * @throws QueryException query exception
   */
  protected final IOContent toContent(final String source, final QueryContext qc)
      throws QueryException {
    checkPerm(qc, Perm.ADMIN);
    final IO io = toIO(source, false);
    try {
      return new IOContent(io.readString(), io.url());
    } catch(final IOException ex) {
      throw IOERR_X.get(info, ex);
    }
  }

  /**
   * Returns the base URI for the given path and the associated option.
   * @param path custom path (can be {@code null})
   * @param options options
   * @param option base-uri option
   * @return base URI, or {@code null} if it is inherited (can be {@code null})
   */
  private String toBaseUri(final String path, final Options options,
      final StringOption option) {
    final String base = options.get(option);
    return base != null && !base.isEmpty() ? resolveUri(base) :
      path != null && !path.isEmpty() ? path : null;
  }

  /**
   * Creates the static context of a query with its base URI and module path.
   * @param qctx query context
   * @param path custom path (can be {@code null})
   * @param options options
   * @param option base-uri option
   * @return static context
   */
  protected final StaticContext toStaticContext(final QueryContext qctx, final String path,
      final Options options, final StringOption option) {
    final StaticContext sctx = new StaticContext(qctx);
    final String uri = toBaseUri(path, options, option);
    sctx.baseURI(uri != null ? uri : string(sc().baseURI().string()));
    // an inherited base URI is not reported as module path
    if(uri == null) sctx.modulePath = "";
    return sctx;
  }

  /**
   * Resolves a URI against the static base URI.
   * @param uri URI
   * @return resolved URI
   */
  protected final String resolveUri(final String uri) {
    return string(sc().baseURI().resolve(Uri.get(uri)).string());
  }

  /**
   * Evaluates an expression to an encoding string.
   * @param expr expression (can be empty)
   * @param err error to raise
   * @param qc query context
   * @return normalized encoding string or {@code null}
   * @throws QueryException query exception
   */
  protected final String toEncodingOrNull(final Expr expr, final QueryError err,
      final QueryContext qc) throws QueryException {
    return toEncodingOrNull(toStringOrNull(expr, qc), err);
  }

  /**
   * Evaluates an expression to an encoding string.
   * @param encoding encoding (can be {@code null})
   * @param err error to raise
   * @return normalized encoding string or {@code null}
   * @throws QueryException query exception
   */
  protected final String toEncodingOrNull(final String encoding, final QueryError err)
      throws QueryException {

    if(encoding == null) return null;
    final String error = Strings.checkEncoding(encoding);
    if(error != null) throw err.get(info, error);
    return Strings.normEncoding(encoding, false);
  }

  /**
   * Converts an item to a node or an atomized item.
   * @param expr expression
   * @param empty allow empty item
   * @param qc query context
   * @return node, atomized item or {@code null}
   * @throws QueryException query exception
   */
  protected final Item toNodeOrAtomItem(final Expr expr, final boolean empty, final QueryContext qc)
      throws QueryException {
    Item item = expr.unwrappedItem(qc, info);
    if(!(item instanceof XNode)) {
      try {
        item = item.atomItem(qc, info);
      } catch(final QueryException ex) {
        throw atomizeError(ex, item, argName(expr), info);
      }
      if(item.isEmpty()) {
        if(empty) return null;
        throw argTypeError(item, BasicType.ITEM, expr);
      }
    }
    return item;
  }

  /**
   * Returns the options of the options parameter, which must not be modified.
   * @param <E> options type
   * @param qc query context
   * @return options
   * @throws QueryException query exception
   */
  @SuppressWarnings("unchecked")
  protected final <E extends Options> E toOptions(final QueryContext qc) throws QueryException {
    final Supplier<? extends Options> options = definition.options;
    if(options == null) throw Util.notExpected("No options declared: %", definition);
    if(staticOptions != null) return (E) staticOptions;
    try {
      return (E) toOptions(arg(definition.optionsArg), options.get(), qc);
    } catch(final QueryException ex) {
      throw error(ex);
    }
  }

  /**
   * Evaluates an expression to a map with string keys and values.
   * @param expr expression (can be empty)
   * @param qc query context
   * @return user options
   * @throws QueryException query exception
   */
  protected final HashMap<String, String> toOptions(final Expr expr, final QueryContext qc)
      throws QueryException {
    final Options opts = new Options();
    opts.assign(toEmptyMap(expr, qc), qc, info);
    return opts.free();
  }

  /**
   * Evaluates an expression and assigns the result to the supplied options.
   * @param <E> options type
   * @param expr expression (can be empty)
   * @param options options template
   * @param qc query context
   * @return options
   * @throws QueryException query exception
   */
  protected final <E extends Options> E toOptions(final Expr expr, final E options,
      final QueryContext qc) throws QueryException {
    final Item item = expr.unwrappedItem(qc, info);
    if(item instanceof final XQMap map) {
      options.assign(map, qc, info);
    } else if(!item.isEmpty()) {
      options.assign(item, info);
    }
    return options;
  }

  /**
   * Returns the options that were parsed at compile time.
   * @param <E> options type
   * @return options (can be {@code null})
   */
  @SuppressWarnings("unchecked")
  protected final <E extends Options> E staticOptions() {
    return (E) staticOptions;
  }

  /**
   * Returns the main options of the context, without access to external resources for
   * users and code without admin permissions.
   * @param qc query context
   * @return main options
   */
  protected final MainOptions mainOptions(final QueryContext qc) {
    final MainOptions mopts = qc.options();
    return qc.allowExternal(info) ? mopts : new MainOptions(mopts).allowExternal(false);
  }

  /**
   * Indicates if the current code and the specified trust option grant full permissions.
   * @param options options
   * @param option trust option
   * @param qc query context
   * @return result of check
   */
  protected final boolean trusted(final Options options, final BooleanOption option,
      final QueryContext qc) {
    // untrusted code cannot grant itself access
    return trusted(qc) && options.get(option) == Boolean.TRUE;
  }

  /**
   * Evaluates an expression to variable bindings.
   * @param expr expression (can be empty)
   * @param qc query context
   * @return variable bindings
   * @throws QueryException query exception
   */
  protected final HashMap<String, Value> toBindings(final Expr expr, final QueryContext qc)
      throws QueryException {

    final HashMap<String, Value> hm = new HashMap<>();
    toEmptyMap(expr, qc).forEach((key, value) -> {
      final byte[] k = key.type.isStringOrUntyped() ? key.string(info) : toQNm(key, expr).unique();
      hm.put(string(k), value);
    });
    return hm;
  }

  /**
   * Evaluates the first expression to a database instance.
   * @param qc query context
   * @return database instance
   * @throws QueryException query exception
   */
  protected final Data toData(final QueryContext qc) throws QueryException {
    final Data data = exprType.data();
    return data != null ? data : toData(toName(arg(0), false, DB_NAME_X, qc), qc);
  }

  /**
   * Evaluates an expression to a name.
   * @param expr expression
   * @param empty accept empty names
   * @param error error to raise
   * @param qc query context
   * @return name
   * @throws QueryException query exception
   */
  protected final String toName(final Expr expr, final boolean empty, final QueryError error,
      final QueryContext qc) throws QueryException {
    final String name = toZeroString(expr, qc);
    if(empty && name.isEmpty() || Databases.validName(name)) return name;
    throw error.get(info, name);
  }

  /**
   * Evaluates an expression to a number of milliseconds.
   * @param expr expression
   * @param qc query context
   * @return number of milliseconds
   * @throws QueryException query exception
   */
  protected final long toMs(final Expr expr, final QueryContext qc) throws QueryException {
    final Dtm dtm = (Dtm) coerce(expr, BasicType.DATE_TIME, qc);
    try {
      return dtm.toInstant(qc).toEpochMilli();
    } catch(final ArithmeticException | DateTimeException ex) {
      throw INTRANGE_X.get(info, dtm.yea()).cause(ex);
    }
  }

  /**
   * Returns a database instance.
   * @param name name of database
   * @param qc query context
   * @return database instance
   * @throws QueryException query exception
   */
  protected final Data toData(final String name, final QueryContext qc) throws QueryException {
    return qc.resources.database(name, qc, definition.has(Flag.UPD), info);
  }

  /**
   * Evaluates an expression to a non-updating function item.
   * @param expr expression
   * @param nargs maximum number of supplied arguments
   * @param qc query context
   * @return function item or {@code null}
   * @throws QueryException query exception
   */
  protected final FItem toFunctionOrNull(final Expr expr, final int nargs, final QueryContext qc)
      throws QueryException {
    final Item item = expr.unwrappedItem(qc, info);
    return item.isEmpty() ? null : toFunction(item, expr, nargs);
  }

  /**
   * Evaluates an expression to a non-updating function item.
   * @param expr expression
   * @param nargs maximum number of supplied arguments
   * @param qc query context
   * @return function item
   * @throws QueryException query exception
   */
  protected final FItem toFunction(final Expr expr, final int nargs, final QueryContext qc)
      throws QueryException {
    return toFunction(expr, nargs, false, qc);
  }

  /**
   * Converts an item to a non-updating function item.
   * @param item item to be converted
   * @param expr expression that yielded the item
   * @param nargs maximum number of supplied arguments
   * @return function item
   * @throws QueryException query exception
   */
  protected final FItem toFunction(final Item item, final Expr expr, final int nargs)
      throws QueryException {
    return checkArity(toFunction(item, expr), nargs, false);
  }

  /**
   * Evaluates an expression to a function item.
   * @param expr expression
   * @param nargs maximum number of supplied arguments
   * @param updating updating flag
   * @param qc query context
   * @return function item
   * @throws QueryException query exception
   */
  protected final FItem toFunction(final Expr expr, final int nargs, final boolean updating,
      final QueryContext qc) throws QueryException {
    return checkArity(toFunction(expr, qc), nargs, updating);
  }

  /**
   * Checks the arity and the updating property of a function item.
   * @param function function
   * @param nargs maximum number of supplied arguments
   * @param updating updating flag
   * @return function item
   * @throws QueryException query exception
   */
  protected final FItem checkArity(final FItem function, final int nargs, final boolean updating)
      throws QueryException {

    checkUp(function, updating);
    final int arity = function.arity();
    if(nargs < arity) throw arityError(function, arity, nargs, true, info);
    return function;
  }

  /**
   * Returns the boolean result of a higher-order function invocation.
   * @param predicate function to be invoked
   * @param args higher-order function arguments
   * @param qc query context
   * @return result
   * @throws QueryException query exception
   */
  protected final boolean test(final FItem predicate, final HofArgs args,
      final QueryContext qc) throws QueryException {
    final Item item = invoke(predicate, args, qc).atomItem(qc, info);
    return item != Empty.VALUE && toBoolean(item);
  }

  /**
   * Invokes a higher-order function.
   * @param function function to be invoked
   * @param args higher-order function arguments
   * @param qc query context
   * @return result
   * @throws QueryException query exception
   */
  protected final Value invoke(final FItem function, final HofArgs args, final QueryContext qc)
      throws QueryException {
    return function.invoke(qc, info, args.get());
  }

  /**
   * Indicates if the supplied argument is defined.
   * @param i index of argument
   * @return result of check
   */
  protected final boolean defined(final int i) {
    return arg(i) != Empty.UNDEFINED;
  }

  /**
   * Tries to lock a database supplied by the specified argument.
   * @param expr expression
   * @param backup argument may address a backup
   * @param write write access
   * @param visitor visitor
   * @return result of check
   */
  protected final boolean dataLock(final Expr expr, final boolean backup, final boolean write,
      final ASTVisitor visitor) {
    return visitor.lock(mopts -> {
      final ArrayList<String> list = new ArrayList<>(1);
      String name = dbName(expr);
      if(name != null && backup) {
        final String db = Databases.name(name);
        if(db.isEmpty()) name = null;
        else list.add(db);
      }
      list.add(name);
      return list;
    }, write);
  }

  /**
   * Tries to lock the backups of a database supplied by the specified argument.
   * @param expr expression
   * @param write write access
   * @param visitor visitor
   * @return result of check
   */
  protected final boolean backupLock(final Expr expr, final boolean write,
      final ASTVisitor visitor) {
    return visitor.lock(mopts -> {
      final ArrayList<String> list = new ArrayList<>(1);
      final String name = dbName(expr), db = name == null ? null : Databases.name(name);
      list.add(db == null || db.isEmpty() ? null : Locking.backup(db));
      return list;
    }, write);
  }

  /**
   * Returns the database name supplied by the specified argument.
   * @param expr expression
   * @return name, or {@code null} if it cannot be resolved statically
   */
  private String dbName(final Expr expr) {
    final String name = expr instanceof final Str str ? string(str.string()) :
      expr instanceof final Atm atm ? string(atm.string(info)) : null;
    return name == null || name.isEmpty() ? null : name;
  }

  /**
   * Visits the arguments of a function that hands its first argument over to a new job.
   * @param visitor visitor
   * @return result of check
   */
  protected final boolean visitJobSpec(final ASTVisitor visitor) {
    final Expr[] args = args();
    final int al = args.length;
    if(!visitor.transferred(args[0])) return false;
    for(int a = 1; a < al; a++) {
      if(!args[a].accept(visitor)) return false;
    }
    return true;
  }

  /**
   * Indicates if the supplied options argument may contain a function.
   * @param i index of argument
   * @return result of check
   */
  protected final boolean functionOption(final int i) {
    if(!(arg(i) instanceof final Value value)) return true;

    final Value v = value instanceof final JNode jnode ? jnode.value : value;
    if(v instanceof final XQMap map) {
      for(final XQMap.Entry entry : map.entries()) {
        if(entry.value() instanceof FItem) return true;
      }
    }
    return false;
  }

  /**
   * Returns the original exception, or a new exception for the specified error.
   * @param ex original exception
   * @param error adapted error (can be {@code null})
   * @return new exception
   */
  protected final QueryException error(final QueryException ex, final QueryError error) {
    return error == null ? ex : error.get(info, ex.getLocalizedMessage()).cause(ex);
  }

  @Override
  public boolean equals(final Object obj) {
    return this == obj || obj instanceof final StandardFunc sf && definition == sf.definition &&
        super.equals(obj);
  }

  @Override
  public final String description() {
    return definition.toString();
  }

  @Override
  public final void toXml(final QueryPlan plan) {
    final byte[] name = definition.name.prefixId(FN_URI);
    final int undefined = undefined();
    if(undefined == 0) {
      plan.add(plan.create(this, NAME, name), args());
    } else {
      final int al = args().length;
      final ExprList args = new ExprList(al - undefined);
      final StringList nms = new StringList(al - undefined);
      for(int a = 0; a < al; a++) {
        if(defined(a)) {
          args.add(arg(a));
          nms.add(definition.paramName(a).toString());
        }
      }
      plan.add(plan.create(this, NAME, name, ARG, String.join(", ", nms.finish())), args.finish());
    }
  }

  @Override
  public void toString(final QueryString qs) {
    // arguments after an omitted argument are added as keyword arguments
    final ArrayList<Object> list = new ArrayList<>();
    final int al = args().length;
    boolean gap = false;
    for(int a = 0; a < al; a++) {
      if(!defined(a)) {
        gap = true;
      } else if(gap) {
        list.add(new QueryString(qs.error()).token(definition.paramName(a).string()).
          token(":=").single(arg(a)));
      } else {
        list.add(arg(a));
      }
    }
    qs.token(definition.name.prefixId(FN_URI)).params(list.toArray());
  }

  /**
   * Returns the number of undefined arguments.
   * @return count
   */
  private int undefined() {
    int c = 0;
    final int al = args().length;
    for(int a = 0; a < al; a++) {
      if(!defined(a)) c++;
    }
    return c;
  }
}
