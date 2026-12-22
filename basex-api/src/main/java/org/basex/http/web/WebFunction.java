package org.basex.http.web;

import static org.basex.http.web.WebText.*;
import static org.basex.query.QueryText.*;

import java.io.*;
import java.util.regex.*;

import org.basex.core.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.ann.*;
import org.basex.query.expr.*;
import org.basex.query.func.*;
import org.basex.query.util.list.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * This abstract class defines common methods of Web functions.
 *
 * @author BaseX Team, BSD License
 * @author Johannes Finckh
 */
public abstract class WebFunction implements Comparable<WebFunction> {
  /** Single template pattern. */
  private static final Pattern TEMPLATE = Pattern.compile("\\s*\\{\\s*\\$(.+?)\\s*}\\s*");

  /** Declaration of the user-defined function (without body). */
  public final StaticFunc function;
  /** Return type of the function. */
  public final SeqType seqType;
  /** Web module (only required if used as function template). */
  public final WebModule module;
  /** Serialization parameters. */
  public final SerializerOptions sopts;

  /**
   * Web parameter.
   * @param var variable name
   * @param name name of parameter
   * @param value default value
   */
  public record WebParam(QNm var, String name, Value value) { }

  /**
   * Constructor.
   * @param function user-defined function
   * @param module web module
   * @param qc query context
   * @throws QueryException query exception
   */
  protected WebFunction(final StaticFunc function, final WebModule module, final QueryContext qc)
      throws QueryException {
    this.function = function.copyDecl(new CompileContext(qc, false));
    seqType = function.seqType();
    this.module = module;
    sopts = qc.parameters();
  }

  /**
   * Checks a function for REST and permission annotations. This function is called both
   * when a module is parsed, and when the function is prepared for evaluation.
   * @param mopts main options (for evaluating the input options; {@code null} otherwise)
   * @return {@code true} if function contains relevant annotations
   * @throws QueryException query exception
   * @throws IOException I/O exception
   */
  public abstract boolean parseAnnotations(MainOptions mopts) throws QueryException, IOException;

  /**
   * Creates an exception with the specified message.
   * @param msg message
   * @param ext error extension
   * @return exception
   */
  public final QueryException error(final String msg, final Object... ext) {
    return error(function.info, msg, ext);
  }

  /**
   * Creates an exception with the specified input info and message.
   * @param info input info
   * @param msg message
   * @param ext error extension
   * @return exception
   */
  protected abstract QueryException error(InputInfo info, String msg, Object... ext);

  /**
   * Assigns the serialization parameter of an {@code %output} annotation.
   * @param ann annotation
   * @throws QueryException query exception
   */
  protected final void output(final Ann ann) throws QueryException {
    final QNm name = ann.definition.name;
    try {
      sopts.assign(Token.string(name.local()), toString(ann.value().itemAt(0)));
    } catch(final BaseXException ex) {
      throw error(ann.info, UNKNOWN_PARAMETER_X, ex);
    }
  }

  /**
   * Checks the specified template and adds a variable.
   * @param tmp template string
   * @param declared variable declaration flags
   * @return resulting variable
   * @throws QueryException query exception
   */
  protected final QNm checkVariable(final String tmp, final boolean[] declared)
      throws QueryException {

    final Matcher matcher = TEMPLATE.matcher(tmp);
    if(!matcher.find()) throw error(INV_TEMPLATE_X, tmp);
    final byte[] qname = Token.token(matcher.group(1));
    if(!XMLToken.isQName(qname)) throw error(INV_VARNAME_X, qname);
    return checkVariable(new QNm(qname), declared);
  }

  /**
   * Checks parsed meta data.
   * @param found found flag
   * @param anns list of annotations
   * @param declared declared parameters
   * @return found flag
   * @throws QueryException query exception
   */
  protected final boolean checkParsed(final boolean found, final AnnList anns,
      final boolean[] declared) throws QueryException {

    if(found) {
      final int as = anns.size();
      if(as == 0) throw error(ANN_MISSING);
      if(as > 1) {
        final StringList names = new StringList(anns.size());
        for(final Ann ann : anns) {
          names.add('%' + Token.string(ann.definition.name.prefixId(XQ_URI)));
        }
        throw error(ANN_CONFLICT_X, String.join(", ", names.finish()));
      }

      final int dl = declared.length;
      for(int d = 0; d < dl; d++) {
        if(!declared[d]) throw error(VAR_UNDEFINED_X, function.params[d].name.string());
      }
    }
    return found;
  }

  /**
   * Resolves the namespace prefix of the specified variable name.
   * @param name variable name
   * @return supplied variable name
   */
  protected final QNm resolve(final QNm name) {
    if(name.hasPrefix()) name.uri(function.sc.ns.resolveStatic(name.prefix()));
    return name;
  }

  /**
   * Checks if the specified variable exists in the current function.
   * @param name variable
   * @param declared variable declaration flags
   * @return resulting variable
   * @throws QueryException query exception
   */
  protected final QNm checkVariable(final QNm name, final boolean[] declared)
      throws QueryException {

    resolve(name);
    int p = -1;
    final Var[] params = function.params;
    final int pl = params.length;
    while(++p < pl && !params[p].name.eq(name));

    if(p == params.length) throw error(PARAM_MISSING_X, name.string());
    if(declared[p]) throw error(PARAM_DUPL_X, name.string());

    declared[p] = true;
    return name;
  }

  /**
   * Binds a value to a function argument.
   * @param name variable name
   * @param args arguments
   * @param value value to be bound (can be {@code null})
   * @param qc query context
   * @param input input description
   * @throws QueryException query exception
   */
  protected final void bind(final QNm name, final Expr[] args, final Value value,
      final QueryContext qc, final String input) throws QueryException {

    // skip nulled values
    if(value == null) return;

    final Var[] params = function.params;
    final int pl = params.length;
    for(int p = 0; p < pl; p++) {
      final Var var = params[p];
      if(var.name.eq(name)) {
        // casts and binds the value
        final SeqType st = var.declaredType();
        try {
          args[p] = value.seqType().instanceOf(st) ? value : st.coerce(value, qc, var.info);
        } catch(final QueryException ex) {
          if(value.isEmpty()) throw bindError(Util.info(ARG_MISSING_X_X, input, st)).cause(ex);
          final ItemList items = new ItemList(value.size());
          for(final Item item : value) {
            items.add(item instanceof final Atm atm ? Str.get(atm.string(null)) : item);
          }
          throw bindError(Util.info(ARG_TYPE_X_X_X, input, st, items.value())).cause(ex);
        }
        break;
      }
    }
  }

  /**
   * Returns an exception for a value that cannot be bound to a function argument.
   * @param message error message
   * @return exception
   */
  protected QueryException bindError(final String message) {
    return error(message);
  }

  /**
   * Returns the specified item as a string.
   * @param item item
   * @return string
   */
  protected static String toString(final Item item) {
    return ((Str) item).toJava();
  }

  @Override
  public String toString() {
    return Token.string(function.name.prefixString());
  }
}
