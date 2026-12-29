package org.basex.query.func;

import java.util.*;
import java.util.function.*;
import java.util.regex.*;

import org.basex.core.users.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.util.*;
import org.basex.query.util.list.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.options.*;

/**
 * Definition of a built-in function.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class FuncDefinition {
  /** Suffix of an optional or repeated parameter. */
  private static final Pattern PARAM_SUFFIX = Pattern.compile("(\\?|\\.\\.\\.)$");

  /** Result type. */
  public final SeqType seqType;
  /** Name of function. */
  public final QNm name;
  /** Parameter names. */
  public final QNm[] params;
  /** Parameter types. */
  public final SeqType[] types;

  /** Function constructor. */
  final Supplier<? extends StandardFunc> supplier;
  /** Minimum and maximum number of arguments. */
  final int[] minMax;
  /** Number of parameters that are not hidden. */
  final int visible;
  /** Minimum permission. */
  final Perm perm;
  /** Supplier for the options of the options parameter (can be {@code null}). */
  final Supplier<? extends Options> options;
  /** Position of the options parameter ({@code -1} if there is none). */
  final int optionsArg;

  /** Descriptive parameter string. */
  private final String paramString;
  /** Compiler flags. */
  private final EnumSet<Flag> flags;

  /**
   * Constructs a function signature.
   * @param supplier function implementation constructor
   * @param string descriptive function string, containing the function name and its arguments
   *   in parentheses. Optional arguments are suffixed with a question mark, hidden arguments are
   *   prefixed with a tilde; three dots indicate that the number of arguments of a function is
   *   not limited
   * @param parameters parameter types and options
   * @param seqType return type
   * @param flags static function properties
   * @param uri URI
   * @param perm minimum permission
   */
  FuncDefinition(final Supplier<? extends StandardFunc> supplier, final String string,
      final Params parameters, final SeqType seqType, final EnumSet<Flag> flags,
      final byte[] uri, final Perm perm) {

    this.supplier = supplier;
    this.seqType = seqType;
    this.flags = flags;
    this.perm = perm;
    options = parameters.options();
    optionsArg = parameters.optionsArg();

    name = name(string, uri);
    final String allParams = paramString(string);
    minMax = minMax(allParams);

    final String[] prms = split(allParams);
    final int pl = prms.length;
    params = new QNm[pl];
    final StringBuilder sb = new StringBuilder();
    int vsbl = 0;
    for(int p = 0; p < pl; p++) {
      final String prm = prms[p];
      final boolean hidden = Strings.startsWith(prm, '~');
      if(!hidden) {
        if(vsbl++ > 0) sb.append(", ");
        sb.append(prm);
      }
      params[p] = new QNm(PARAM_SUFFIX.matcher(hidden ? prm.substring(1) : prm).replaceFirst(""));
    }
    visible = vsbl;
    paramString = sb.toString();

    // assign the type of the options parameter
    types = parameters.types();
    if(optionsArg != -1) {
      final Occ occ = optionsArg < minMax[0] ? Occ.EXACTLY_ONE : Occ.ZERO_OR_ONE;
      types[optionsArg] = options.get().type().seqType(occ);
    }

    // treat updating expressions as nondeterministic
    if(flags.contains(Flag.UPD)) flags.add(Flag.NDT);
  }

  /**
   * Extracts the function name from a description string.
   * @param string description string
   * @param uri URI
   * @return function name
   */
  public static QNm name(final String string, final byte[] uri) {
    final String local = string.substring(0, string.indexOf('('));
    return new QNm(NSGlobal.prefix(uri), Token.token(local), uri);
  }

  /**
   * Extracts the parameter string from a description string.
   * @param string description string
   * @return parameter string
   */
  public static String paramString(final String string) {
    return string.substring(string.indexOf('(') + 1).replace(")", "");
  }

  /**
   * Computes the minimum and maximum number of parameters by analyzing the description string.
   * @param paramString parameter string
   * @return min/max values
   */
  public static int[] minMax(final String paramString) {
    int min = 0, max = 0;
    for(final String param : split(paramString)) {
      if(param.endsWith("...")) return new int[] { min, Integer.MAX_VALUE };
      if(!param.endsWith("?")) min++;
      max++;
    }
    return new int[] { min, max };
  }

  /**
   * Splits a parameter string into its single parameters.
   * @param paramString parameter string
   * @return parameters, including their optional and variadic markers
   */
  private static String[] split(final String paramString) {
    if(paramString.isBlank()) return new String[0];
    final String[] prms = Strings.split(paramString, ',');
    final int pl = prms.length;
    for(int p = 0; p < pl; p++) prms[p] = prms[p].trim();
    return prms;
  }

  /**
   * Indicates if an expression has the specified compiler property.
   * @param flag flag
   * @return result of check
   * @see Expr#has(Flag...)
   */
  public boolean has(final Flag flag) {
    return flags.contains(flag);
  }

  /**
   * Returns the function type of this function with the given arity.
   * @param arity number of arguments
   * @param anns annotations
   * @return function type
   */
  FuncType type(final int arity, final AnnList anns) {
    final SeqType[] st = new SeqType[arity];
    final int tl = Math.min(types.length, arity);
    Array.copy(types, tl, st);
    if(variadic()) Arrays.fill(st, tl, arity, types[types.length - 1]);
    return FuncType.get(anns, seqType, st);
  }

  /**
   * Returns the parameter names for an instance of this function with the given arity.
   * @param arity number of arguments
   * @return names of parameters
   */
  QNm[] paramNames(final int arity) {
    final QNm[] qnames = new QNm[arity];
    for(int a = 0; a < arity; a++) qnames[a] = paramName(a);
    return qnames;
  }

  /**
   * Returns the name of the parameter at the specified position.
   * @param arg argument position
   * @return parameter name
   */
  QNm paramName(final int arg) {
    final int nl = params.length;
    return arg < nl ? params[arg] :
      new QNm(Token.concat(params[nl - 1].local(), Token.token(arg - nl + 1)), Token.EMPTY);
  }

  /**
   * Returns the descriptive parameter string, excluding hidden parameters.
   * @return parameter string
   */
  public String paramString() {
    return paramString;
  }

  /**
   * Indicates if this is a variadic function.
   * @return result of check
   */
  public boolean variadic() {
    return minMax[1] == Integer.MAX_VALUE;
  }

  /**
   * Creates a new function instance.
   * @param info input info (can be {@code null})
   * @param args function arguments
   * @return function
   */
  public StandardFunc get(final InputInfo info, final Expr... args) {
    final StandardFunc sf = supplier.get();
    sf.init(info, this, args);
    return sf;
  }

  /**
   * Returns a string representation of the function with the specified
   * arguments. All objects are wrapped with quotes, except for the following ones:
   * <ul>
   * <li>numbers (integer, long, float, double)</li>
   * <li>booleans (which will be suffixed with parentheses)</li>
   * <li>strings starting with a space (which will be chopped)</li>
   * </ul>
   * @param error error mode
   * @param args arguments
   * @return string representation with leading space (simplifies nesting of returned string)
   */
  public String args(final boolean error, final Object... args) {
    final TokenBuilder tb = new TokenBuilder().add(' ').add(name.string()).add('(');
    int c = 0;
    for(final Object arg : args) {
      if(c++ > 0) tb.add(", ");
      if(arg instanceof final ExprInfo ei) {
        tb.add(new QueryString(error).single(ei).toString());
      } else if(arg instanceof Number) {
        tb.add(arg);
      } else if(arg instanceof Boolean) {
        tb.add(arg + "()");
      } else {
        final String str = arg instanceof final byte[] token ? Token.string(token) : arg.toString();
        if(Strings.startsWith(str, ' ')) {
          tb.add(str.substring(1));
        } else {
          tb.add('"' + str.replace("\"", "\"\"") + '"');
        }
      }
    }
    return tb.add(')').toString();
  }

  @Override
  public String toString() {
    return Strings.concat(name.string(), '(', paramString, ')');
  }

  /**
   * Parameter types and options.
   * @param types parameter types ({@code null} at the position of the options parameter)
   * @param options supplier for the options of the options parameter (can be {@code null})
   * @param optionsArg position of the options parameter ({@code -1} if there is none)
   */
  record Params(SeqType[] types, Supplier<? extends Options> options, int optionsArg) { }

  /**
   * Options parameter.
   * @param supplier supplier for the options
   */
  record Opts(Supplier<? extends Options> supplier) { }

  /**
   * Returns the specified parameters.
   * @param params parameter types and at most one options parameter
   * @return parameter types and options
   */
  static Params params(final Object... params) {
    final int pl = params.length;
    final SeqType[] types = new SeqType[pl];
    Supplier<? extends Options> options = null;
    int optionsArg = -1;
    for(int p = 0; p < pl; p++) {
      if(params[p] instanceof final SeqType st) {
        types[p] = st;
      } else if(params[p] instanceof final Opts opts && optionsArg == -1) {
        options = opts.supplier();
        optionsArg = p;
      } else {
        throw Util.notExpected("Invalid parameter: %", params[p]);
      }
    }
    return new Params(types, options, optionsArg);
  }

  /**
   * Returns an options parameter.
   * @param supplier supplier for the options
   * @return options parameter
   */
  static Opts options(final Supplier<? extends Options> supplier) {
    return new Opts(supplier);
  }
}
