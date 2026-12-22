package org.basex.query;

import static org.junit.jupiter.api.Assertions.*;

import org.basex.*;
import org.basex.query.func.fn.*;
import org.junit.jupiter.api.*;

/**
 * Tests for errors that are detected at compile time.
 *
 * @author BaseX Team, BSD License
 * @author Gunther Rademacher
 */
public final class CompileErrorTest extends SandboxTest {
  /**
   * Errors that the compiler detects are available from the compiled query.
   * @throws QueryException query exception
   */
  @Test public void compileError() throws QueryException {
    inline(true);
    final QueryFunction<String, QueryException> compileError = query -> {
      try(QueryContext qc = new QueryContext(context)) {
        qc.parse(query, null);
        qc.compile();
        return FnError.compileError(qc.code.main.expr);
      }
    };

    // errors
    for(final String query : new String[] {
      "matching-segments('abc', 'a')?unknown",
      "1 div 0",
      "'a' + 1",
      "declare record local:r(a, b); declare function local:f($x as local:r) { $x?c }; "
          + "local:f(local:r(1, 2))"
    }) {
      assertNotNull(compileError.apply(query), query);
    }

    // no errors, errors in conditional branches, errors raised by the user
    for(final String query : new String[] {
      "1 + 1",
      "error()",
      "(1, 2)[. = 3]?x",
      "if(random:double() > 2) then 1 div 0 else 2"
    }) {
      assertNull(compileError.apply(query), query);
    }
  }
}
