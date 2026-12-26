package org.basex.query.scope;

import java.io.*;
import java.util.regex.*;

import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.func.inspect.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * Superclass for static functions, variables and the main expression.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public abstract class StaticScope extends ExprInfo implements Scope {
  /** Leading whitespace and comment characters of a documentation line. */
  private static final Pattern DOC_PREFIX = Pattern.compile("^\\s*:? *");
  /** Documentation line that starts with a tag. */
  private static final Pattern DOC_TAG = Pattern.compile("^@(\\w+)(?:\\s+|$)(.*)$");

  /** Static context. */
  public final StaticContext sc;

  /** Expression of this declaration ({@code null} if this is an external function). */
  public Expr expr;

  /** Input info (can be {@code null}). */
  public InputInfo info;
  /** Name of the scope (can be {@code null}). */
  public QNm name;

  /** Variable scope. */
  protected VarScope vs;
  /** Compilation flag. */
  protected boolean compiled;

  /** Declared type, {@code null} if not specified. */
  protected SeqType declType;

  /** Documentation string. */
  protected byte[] doc = Token.EMPTY;

  /**
   * Constructor.
   * @param sc static context
   */
  StaticScope(final StaticContext sc) {
    this.sc = sc;
  }

  /**
   * Assigns a documentation string.
   * @param string xqdoc string (can be {@code null})
   */
  public void doc(final String string) {
    if(string != null) doc = Token.token(string.trim());
  }

  /**
   * Assigns a copy of the expression to a copy of this scope.
   * @param copy copy of this scope
   * @param cc compilation context
   */
  final void copyExpr(final StaticScope copy, final CompileContext cc) {
    if(expr == null) return;
    cc.pushScope(copy.vs);
    try {
      copy.expr = expr.copy(cc, new IntObjectMap<>());
    } finally {
      cc.removeScope();
    }
  }

  /**
   * Checks if this scope has already been compiled.
   * @return result of check
   */
  public final boolean compiled() {
    return compiled;
  }

  /**
   * Coerces a value to the declared type of this scope.
   * @param value value
   * @param qc query context
   * @param cc compilation context ({@code null} during runtime)
   * @return coerced value
   * @throws QueryException query exception
   */
  protected final Value coerce(final Value value, final QueryContext qc, final CompileContext cc)
      throws QueryException {
    return declType != null ? declType.coerce(value, qc, info, name, cc) : value;
  }

  /**
   * Returns a map with all documentation tags found for this scope, or {@code null} if
   * no documentation exists. The main description is flagged with the "description" key.
   * The supported tags are defined in {@link Inspect#DOC_TAGS} (other tags will be
   * included in the map, too).
   * @return documentation or {@code null}
   */
  public final TokenObjectMap<TokenList> doc() {
    return doc(doc);
  }

  /**
   * Returns a map with all tags of a documentation string.
   * @param doc documentation string
   * @return documentation (can be {@code null})
   */
  public static TokenObjectMap<TokenList> doc(final byte[] doc) {
    if(doc.length == 0) return null;

    final TokenObjectMap<TokenList> map = new TokenObjectMap<>();
    final TokenBuilder key = new TokenBuilder(), tb = new TokenBuilder();
    final Runnable add = () -> {
      final byte[] k = key.isEmpty() ? Inspect.DOC_TAGS[0] : key.next();
      map.computeIfAbsent(k, TokenList::new).add(tb.trim().next());
    };

    final TokenBuilder input = new TokenBuilder();
    try(NewlineInput nli = new NewlineInput(new IOContent(doc))) {
      while(nli.readLine(input)) {
        String line = DOC_PREFIX.matcher(input.toString()).replaceFirst("");
        final Matcher tag = DOC_TAG.matcher(line);
        if(tag.matches()) {
          add.run();
          key.add(tag.group(1));
          line = tag.group(2);
        }
        tb.add(line).add('\n');
      }
    } catch(final IOException ex) {
      throw Util.notExpected(ex);
    }
    add.run();
    return map;
  }
}
