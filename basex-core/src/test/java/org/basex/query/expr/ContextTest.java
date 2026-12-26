package org.basex.query.expr;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;

import org.basex.*;
import org.basex.core.cmd.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;

/**
 * Tests for the context value.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ContextTest extends SandboxTest {
  /** Creates the test database (context item: {@code <x>X</x>}). */
  @BeforeAll public static void beforeClass() {
    execute(new CreateDB(NAME, "<x>X</x>"));
  }

  /** Drops the test database. */
  @AfterAll public static void afterClass() {
    execute(new DropDB(NAME));
  }

  /** Checks that the outer context value is restored after errors. */
  @Test public void contextItem() {
    query(".", "<x>X</x>");
    query("42[not(.)], .", "<x>X</x>");
    query("try { 1[error()] } catch * {.}", "<x>X</x>");
    query("try { 1[error()][1] } catch * {.}", "<x>X</x>");
    query("try { 1[1][error()] } catch * {.}", "<x>X</x>");
    query("try { let $a := <a><b/></a> return $a/b[error()] } catch * {.}", "<x>X</x>");
    query("declare function local:x() {1+<x/>};1[try { local:x() } catch *{.}]", 1);
    query("try { <a/>/(1+'') } catch * {.}", "<x>X</x>");
    query("('a', 'b') ! count(.)", "1\n1");
  }

  /** Checks that the opened database only replaces external declarations. */
  @Test public void openedDatabase() {
    final String value = _DB_GET.args(NAME) + "/x; name()";
    // repeated queries are cached
    for(int r = 0; r < 3; r++) {
      query("declare context item :=" + value, "x");
      query("declare context item external :=" + value, "");
    }
  }

  /** Checks that function bodies have no context value. */
  @Test public void functionContext() {
    error("declare function local:x() { /x }; local:x()", NOCTX_X);

    // inline functions: context value is only known at runtime, or at compile time
    for(final String prolog : new String[] { "", "declare context item := <x>X</x>; " }) {
      error(prolog + "fn() { . }()", NOCTX_X);
      error(prolog + "fn() { /x }()", NOCTX_X);
      error(prolog + "fn() { x }()", NOCTX_X);
      error(prolog + "fn() { fn() { . } }()()", NOCTX_X);
      // body is optimized after inlining a variable, refining the parameter, adding a type check
      error(prolog + "let $a := 1 return fn() { $a, . }()", NOCTX_X);
      error(prolog + "for-each(1 to 2, fn($a) { $a, . })", NOCTX_X);
      error(prolog + "let $f as fn(xs:integer) as item()* := fn($a) { $a, . } return $f(1)",
          NOCTX_X);

      // captured or assigned focus
      query(prolog + "let $f := string#0 return $f()", "X");
      query(prolog + "fn { . }(1)", 1);
      query(prolog + "fn() { 1 ! . }()", 1);
      query(prolog + "let $c := . return fn() { $c }()", "<x>X</x>");
    }
  }
}
