package org.basex.query.edit;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the errors of XQuery texts.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CodeErrorTest extends SandboxTest {
  /** Marked code. */
  @Test public void ranges() {
    errors("$a-b", "$a-b");
    errors("local:f-g(1)", "local:f-g");
    errors("1 => local:f-g()", "local:f-g");
    errors("local:f-g#1", "local:f-g");
    errors("1 instance of p-q, 2 instance of p-q", "p-q", "p-q");
    errors("1 instance of element(*, p-q)", "p-q");
    errors("1 instance of Q{u}p-q", "Q{u}p-q");
    // syntax errors
    errors("(1 +, 2)", ",");
  }

  /** Suggested names. */
  @Test public void fixes() {
    fix("coun(1)", "count(1)");
    fix("1 => coun()", "1 => count()");
    fix("let $abcd := 1 return $abce", "let $abcd := 1 return $abcd");
    fix("declare function local:abcde() { 1 }; local:abcdf()",
      "declare function local:abcde() { 1 }; local:abcde()");
    fix("1 instance of xs:integr", "1 instance of xs:integer");
    fix("1 instance of elemnt()", "1 instance of element()");
    fix("for $abcd in 1 group by $abce return 1", "for $abcd in 1 group by $abcd return 1");
    // all references get a suggestion from their own scope
    assertEquals(List.of("$abcd", "$abcd", "$abcf"), errors("let $abcd := 1 " +
      "return ($abce, $abce), let $abcf := 1 return $abce").stream().map(CodeError::fix).toList());
    // no suggestion
    fix("$x", null);
    fix("null()", null);
    fix("1 instance of null", null);
    // names of imported modules: preserve the prefix
    write(new IOFile(sandbox(), "l.xqm"), "module namespace l = 'u'; " +
      "declare variable $l:abcd := 1; declare function l:efgh() { 1 };");
    final String imprt = "import module namespace m = 'u' at '" +
      new IOFile(sandbox(), "l.xqm").path() + "'; ";
    fix(imprt + "$m:abce", imprt + "$m:abcd");
    fix(imprt + "m:efgi()", imprt + "m:efgh()");
    // the prefix of the suggested name is not bound
    fix(imprt + "$abce", null);
    fix(imprt + "efgi()", null);
    // the suggestion refers to a parameter
    fix("declare function local:x($alpha) { $alpha }; local:x(alph := 0)", null);
    fix("declare function date($dates) { $dates }; date(date := 1)", null);
  }

  /**
   * Compares the marked code of a query.
   * @param query query
   * @param expected expected code
   */
  private static void errors(final String query, final String... expected) {
    assertArrayEquals(expected, errors(query).stream().map(error ->
      query.substring(error.start(), error.end())).toArray(String[]::new), query);
  }

  /**
   * Applies the correction of the first error.
   * @param query query
   * @param expected expected result ({@code null}: no correction)
   */
  private static void fix(final String query, final String expected) {
    final CodeError error = errors(query).getFirst();
    assertEquals(expected, error.fix() == null ? null :
      query.substring(0, error.start()) + error.fix() + query.substring(error.end()), query);
  }

  /**
   * Returns the errors of a query.
   * @param query query without line breaks
   * @return errors
   */
  private static List<CodeError> errors(final String query) {
    final XQueryCode code = new XQueryCode(Token.token(query));
    if(!code.errors().isEmpty()) return code.errors();
    try(QueryContext qc = new QueryContext(context)) {
      return qc.check(query, null).stream().map(ex -> code.error(ex.column() - 1, ex)).toList();
    }
  }
}
