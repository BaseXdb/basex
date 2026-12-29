package org.basex.query;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.function.*;
import java.util.stream.*;

import org.basex.*;
import org.basex.core.jobs.*;
import org.basex.io.*;
import org.basex.query.debug.*;
import org.basex.query.debug.QueryDebugger.*;
import org.basex.query.iter.*;
import org.basex.util.*;
import org.junit.jupiter.api.Test;

/**
 * Tests for debugging queries.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DebuggerTest extends SandboxTest {
  /** Example: function and FLWOR expression. */
  private static final String EXAMPLE = """
    declare function local:f($n) {
      let $s := $n * 2
      return $s
    };
    for $i in 1 to 2
    let $x := local:f($i)
    where $x > 2
    return $x""";

  /** Debugger that processes a list of commands. */
  private static class Script implements QueryDebugger {
    /** Commands (after the last one, the query is resumed). */
    private final Iterator<Command> commands;
    /** Stops. */
    private final ArrayList<Stop> stops = new ArrayList<>();
    /** Descriptions of the stops. */
    private final StringJoiner result = new StringJoiner("\n");

    /**
     * Constructor.
     * @param commands commands
     */
    private Script(final Command... commands) {
      this.commands = List.of(commands).iterator();
    }

    @Override
    public Command stop(final Stop stop) {
      stops.add(stop);
      final StringBuilder sb = new StringBuilder();
      if(stop.reason() != Reason.STEP) sb.append(stop.reason()).append(' ');
      for(final Frame frame : stop.frames()) {
        sb.append(frame.label()).append('@');
        sb.append(frame.position().info.line()).append(' ');
      }
      final StringJoiner sj = new StringJoiner(" ");
      for(final Variable var : stop.frames().getFirst().variables()) {
        sj.add(var.name() + '=' + var.value());
      }
      result.add(sb.append(sj).toString().trim());
      return commands.hasNext() ? commands.next() : Command.RESUME;
    }
  }

  /** Steps into all checkpoints. */
  @Test public void into() {
    debug(EXAMPLE, """
      @5
      @6 $i=1
      local:f#1@2 @6 $n=1
      local:f#1@3 @6 $n=1 $s=2
      @7 $i=1 $x=2
      @6 $i=2
      local:f#1@2 @6 $n=2
      local:f#1@3 @6 $n=2 $s=4
      @7 $i=2 $x=4
      @8 $i=2 $x=4""", "4", all(Command.INTO));
  }

  /** Steps over function calls. */
  @Test public void over() {
    debug(EXAMPLE, """
      @5
      @6 $i=1
      @7 $i=1 $x=2
      @6 $i=2
      @7 $i=2 $x=4
      @8 $i=2 $x=4""", "4", all(Command.OVER));
  }

  /** Steps out of a function. */
  @Test public void out() {
    debug(EXAMPLE, """
      @5
      @6 $i=1
      local:f#1@2 @6 $n=1
      @7 $i=1 $x=2""", "4", Command.INTO, Command.INTO, Command.OUT);
  }

  /** Results of functions. */
  @Test public void returned() {
    // step over: function called by the last expression
    returned("- - local:f#1=2 - local:f#1=4 -", all(Command.OVER));
    // step into: not available in the called function
    returned("- - - - local:f#1=2 - - - local:f#1=4 -", all(Command.INTO));
    // step out
    returned("- - - local:f#1=2", Command.INTO, Command.INTO, Command.OUT);
    // several calls: last one, but no function that has been called by another one
    final Script script = debug("""
      declare function local:f($n) { $n + 1 };
      declare function local:g($n) { local:f($n) * 2 };
      let $a := local:g(1)
      return $a""", """
      @3
      @4 $a=4""", "4", all(Command.OVER));
    assertEquals("local:g#1", script.stops.getLast().returned().name());
    // function that has been called by a variable
    for(final Stop stop : debug("""
      declare function local:h() { 1 };
      declare function local:g() { 2 };
      declare variable $v := local:h() + 1;
      $v + local:g()""", """
      @4
      $v@3 @4
      local:h#0@1 $v@3 @4
      local:g#0@2 @4""", "4", all(Command.INTO)).stops) assertNull(stop.returned());

    // iterated result: the function result is preserved between two items
    final Script script2 = new Script(all(Command.OVER));
    try(QueryProcessor qp = new QueryProcessor("""
      declare function local:f($n) { $n + 1 };
      local:f(1),
      local:f(2)""", path(), context, null)) {
      qp.jc().debug = new DebugSession(script2, Command.INTO);
      final Iter iter = qp.iter();
      while(iter.next() != null);
    } catch(final QueryException ex) {
      fail(ex);
    }
    assertEquals("@2\n@3", script2.result.toString());
    assertEquals("local:f#1", script2.stops.getLast().returned().name());
  }

  /** Breakpoints. */
  @Test public void breakpoints() {
    // line 3
    breakpoints(EXAMPLE, """
      BREAKPOINT local:f#1@3 @6 $n=1 $s=2
      BREAKPOINT local:f#1@3 @6 $n=2 $s=4""", 3);
    // line 4: moved to the next line with a checkpoint
    breakpoints(EXAMPLE, "BREAKPOINT @5", 4);
    // no more checkpoints
    breakpoints(EXAMPLE, "", 9);
  }

  /** Breakpoints of functions. */
  @Test public void functions() {
    // the body starts with a clause that has no checkpoint, or with a loop: one stop for each call
    final String query = """
      declare
        %private
        function local:f(
          $n
        ) {
        let $a := 1
        for $i in 1 to $n
        return $i + $a
      };
      for $x in 1 to 2
      return local:f($x)""", result = "2\n2\n3";
    final String stops = "BREAKPOINT local:f#1@6 @11 $n=1\nBREAKPOINT local:f#1@6 @11 $n=2";
    // lines before the name are moved to the name
    for(final int line : new int[] { 1, 2, 3 }) breakpoints(query, stops, result, line, "");
    breakpoints(query, "BREAKPOINT local:f#1@6 @11 $n=2", result, 3, "$n = 2");
    breakpoints(query, "", result, 3, "$n = 3");

    // next step stops in the body; the name is no additional step
    debug(query, "BREAKPOINT local:f#1@6 @11 $n=2\nlocal:f#1@7 @11 $n=2 $a=1", result,
        Command.RESUME, session -> session.breakpoints(path(),
        Map.of(3, new Breakpoint("", 2, "", true))), Command.INTO);

    // function and body in a single line; recursive calls
    breakpoints("declare function local:f($n) { if($n) then local:f($n - 1) else 7 };\nlocal:f(1)",
      "BREAKPOINT local:f#1@1 @2 $n=1\nBREAKPOINT local:f#1@1 local:f#1@1 @2 $n=0", "7", 1, "");

    // target
    debug(query, "local:f#1@6 @11 $n=1", result, null, session -> session.target(path(), 3));
  }

  /** Parallelized functions: all branches are run one after another in the query thread. */
  @Test public void parallel() {
    final String function = "declare function local:f($n) {\n  $n + 1\n};\n";
    final String fork = "for $i in 1 to 4 return fn() { local:f($i) }";
    for(final Map.Entry<String, String> test : Map.of(
        "xquery:fork-join(" + fork + ")", "2\n3\n4\n5",
        "xquery:fork-join(" + fork + ", { 'parallel': 2 })", "2\n3\n4\n5",
        "xquery:for-each(1 to 4, local:f#1)", "2\n3\n4\n5",
        "xquery:reduce(1 to 4, 0, fn($r, $i) { $r + local:f($i) }, op('+'))", "14").entrySet()) {
      final Script script = new Script();
      final DebugSession session = new DebugSession(script, Command.RESUME);
      session.breakpoints(path(), Map.of(2, new Breakpoint("")));
      run(function + test.getKey(), session, test.getValue());
      assertEquals("1 2 3 4", script.stops.stream().map(stop -> stop.frames().getFirst().
        variables().getFirst().value().toString()).collect(Collectors.joining(" ")), test.getKey());
    }
    // the first successful function wins
    breakpoints(function + "xquery:fork-any((fn() { error() }, " + fork + "))",
        "ERROR fn#0@4 @4\nBREAKPOINT local:f#1@2 fn#0@4 @4 $n=1", "2", 2, "");
  }

  /** Conditions of breakpoints. */
  @Test public void conditions() {
    final String stops = """
      BREAKPOINT local:f#1@3 @6 $n=1 $s=2
      BREAKPOINT local:f#1@3 @6 $n=2 $s=4""";
    breakpoints(EXAMPLE, "BREAKPOINT local:f#1@3 @6 $n=2 $s=4", "4", 3, "$n = 2");
    breakpoints(EXAMPLE, stops, "4", 3, "$s");
    breakpoints(EXAMPLE, "", "4", 3, "$n > 2");
    breakpoints(EXAMPLE, "", "4", 3, "()");
    // context value
    breakpoints("(1, 2) ! (\nlet $a := . + 1\nreturn $a)", "BREAKPOINT @2 .=2", "2\n3", 2,
        ". = 2 and (1 to 6)[. = 3]");
    // variables of callers are not visible, errors stop the query
    for(final Map.Entry<String, QueryError> test : Map.of("$i = 2", QueryError.VARUNDEF_X,
        "($n, $s)", QueryError.ARGTYPE_X_X_X, "$n = ", QueryError.INCOMPLETE,
        "delete node <a/>", QueryError.XQUERY_NOUPDATES).entrySet()) {
      for(final Stop stop : breakpoints(EXAMPLE, stops, "4", 3, test.getKey()).stops) {
        assertTrue(test.getValue().eq(stop.error().qname()), test.getKey());
      }
    }

    // breakpoints without condition are preferred if several ones are moved to the same position;
    // breakpoints of a function and its body: a single stop
    final Breakpoint always = new Breakpoint(""), never = new Breakpoint("$n > 2");
    for(final Map<Integer, Breakpoint> lines : List.of(Map.of(2, always, 3, never),
        Map.of(2, never, 3, always), Map.of(1, always, 3, always))) {
      debug("declare function local:f($n) {\n\n  $n * 2\n};\nlocal:f(1)",
          "BREAKPOINT local:f#1@3 @5 $n=1", "2", Command.RESUME,
          session -> session.breakpoints(path(), new TreeMap<>(lines)));
    }

    // steps and pauses stop independently of the condition
    debug(EXAMPLE, "@5\n@6 $i=1\nlocal:f#1@2 @6 $n=1", "4", Command.INTO,
        session -> session.breakpoints(path(), Map.of(6, new Breakpoint("$i = 3"))),
        Command.INTO, Command.INTO);
  }

  /** Disabled breakpoints. */
  @Test public void disabled() {
    final Breakpoint enabled = new Breakpoint("$n = 1");
    final Breakpoint disabled = new Breakpoint("").enable(false);
    // disabled breakpoints are not moved to the position of enabled ones
    debug(EXAMPLE, "BREAKPOINT local:f#1@2 @6 $n=1", "4", null, session -> session.breakpoints(
        path(), new TreeMap<>(Map.of(1, disabled, 2, enabled, 3, disabled))));
    // no enabled breakpoint: stop at the first expression
    debug(EXAMPLE, "@5", "4", null, session -> session.breakpoints(path(), Map.of(3, disabled)));
  }

  /** Descriptions and precedence of breakpoints with properties. */
  @Test public void properties() {
    final Breakpoint plain = new Breakpoint(""), condition = new Breakpoint("$n > 1");
    final Breakpoint hits = new Breakpoint("", 2, "", true);
    final Breakpoint message = new Breakpoint("", 1, "$n", true);
    assertEquals("", plain.info());
    assertEquals("$n > 1", condition.info());
    assertEquals("\u2265 2", hits.info());
    assertEquals("\u2192 $n", message.info());
    assertEquals("$n > 1 \u00b7 \u2265 2 \u00b7 \u2192 $n",
        new Breakpoint("$n > 1", 2, "$n", true).info());

    for(final Breakpoint breakpoint : List.of(condition, hits, message)) {
      // breakpoints that always stop the query are preferred
      assertEquals(plain, plain.merge(breakpoint));
      assertEquals(plain, breakpoint.merge(plain));
      // disabled breakpoints are ignored
      assertEquals(breakpoint, plain.enable(false).merge(breakpoint));
      assertEquals(breakpoint, breakpoint.merge(plain.enable(false)));
    }
  }

  /** Hit counts of breakpoints. */
  @Test public void hits() {
    final String query = "for $i in 1 to 5\nreturn\n$i + 1", result = "2\n3\n4\n5\n6";
    hits(query, new Breakpoint("", 4, "", true), "$i=4 $i=5", result);
    hits(query, new Breakpoint("", 6, "", true), "", result);
    // only hits that satisfy the condition are counted
    hits(query, new Breakpoint("$i mod 2 = 1", 2, "", true), "$i=3 $i=5", result);

    // hits are counted from the start if the breakpoint is changed
    final DebugSession[] session = new DebugSession[1];
    final Script script = new Script() {
      @Override
      public Command stop(final Stop stop) {
        session[0].breakpoints(path(), Map.of(1, new Breakpoint("")));
        session[0].breakpoints(path(), Map.of(3, new Breakpoint("", 2, "", true)));
        return super.stop(stop);
      }
    };
    session[0] = new DebugSession(script, Command.RESUME);
    session[0].breakpoints(path(), Map.of(3, new Breakpoint("$i = 1")));
    run(query, session[0], result);
    assertEquals("BREAKPOINT @3 $i=1\nBREAKPOINT @3 $i=3\nBREAKPOINT @3 $i=5",
        script.result.toString());
  }

  /** Messages of breakpoints. */
  @Test public void messages() {
    final ArrayList<String> traces = new ArrayList<>();
    context.setExternal(new QueryTracer() {
      @Override
      public void printTrace(final String message) {
        traces.add(message);
      }
    });
    final String query = "for $i in 1 to 3\nreturn\n$i + 1", result = "2\n3\n4";
    hits(query, new Breakpoint("", 1, "$i * 2", true), "", result);
    assertEquals(List.of("$i * 2: 2", "$i * 2: 4", "$i * 2: 6"), traces);
    traces.clear();
    hits(query, new Breakpoint("$i > 1", 2, "$i", true), "", result);
    assertEquals(List.of("$i: 3"), traces);
    // the query is stopped if the expression is invalid
    hits(query, new Breakpoint("$i = 1", 1, "$n", true), "$i=1", result);
  }

  /**
   * Runs a query with a breakpoint in line 3.
   * @param query query
   * @param breakpoint breakpoint
   * @param expected expected variables of all stops
   * @param result expected result
   */
  private static void hits(final String query, final Breakpoint breakpoint, final String expected,
      final String result) {
    final Script script = new Script();
    final DebugSession session = new DebugSession(script, Command.RESUME);
    session.breakpoints(path(), Map.of(3, breakpoint));
    run(query, session, result);
    assertEquals(expected, script.result.toString().replace("BREAKPOINT @3 ", "").
        replace('\n', ' '));
  }

  /** Lines at which a query can be stopped. */
  @Test public void lines() {
    final Script script = new Script();
    final DebugSession session = new DebugSession(script, Command.RESUME);
    assertNull(session.lines(path()));
    run(EXAMPLE, session, "4");
    assertEquals(Set.of(1, 2, 3, 5, 6, 7, 8), session.lines(path()));
  }

  /** Lines at which only breakpoints, targets and steps into expressions stop. */
  @Test public void parts() {
    final String query = "sum((\n1 + 0,\n2 + 1))";
    debug(query, "@1", "4", all(Command.OVER));
    debug(query, "@1\n@2\n@3", "4", all(Command.INTO));
    breakpoints(query, "BREAKPOINT @2", 2);
    breakpoints(query, "BREAKPOINT @3", 3);
    // members of results, including literals
    breakpoints("if(true()) then (\n(),\n4\n) else ()", "BREAKPOINT @3", 3);
    // contents of constructors
    breakpoints("2 * <a>\n<b>{ 1 + 1 }</b>\n<c>{ 1 + 2 }</c></a>/b", "BREAKPOINT @3", 3);
    breakpoints("sum(({\n'a': 1 + 0,\n'b': 2 + 1\n})?*)", "BREAKPOINT @3", 3);
    // predicates
    breakpoints("(3 to 4)\n[. > 3]", "BREAKPOINT @2 .=3\nBREAKPOINT @2 .=4", 2);

    debug(query, "@3", "4", Command.RESUME, session -> session.target(path(), 3));

    // literals of operands are skipped, the next step stops at the next clause
    debug("let $a := (\n5,\n1 + 1)\nreturn $a[2]", "BREAKPOINT @3\n@4 $a=(5, 2)", "2",
        Command.RESUME, session -> session.breakpoints(path(), Map.of(2, new Breakpoint(""))),
        Command.INTO);
  }

  /** Arguments have checkpoints if they do not start on the line of the function call. */
  @Test public void arguments() {
    final String query = "not(\n<x>1</x> = 1\n),\n1", result = "false\n1";
    breakpoints(query, "BREAKPOINT @2", result, 2, "");
    stepInto(query, "@1\n@2\n@4", result);
    debug(query, "@1\n@4", result, all(Command.OVER));
    stepInto("not(<x>1</x> = 1),\n1", "@1\n@2", result);
    // literals are skipped
    stepInto("concat(\n'a',\nstring(1))", "@1\n@3", "a1");
    // arrow expressions, dynamic function calls
    stepInto("'a'\n=> concat(\nstring(1))", "@1\n@3", "a1");
    stepInto("sum#1(\n1 + 1)", "@1\n@2", "2");
  }

  /** Operands have checkpoints if they do not start on the line of the enclosing expression. */
  @Test public void operands() {
    // concatenations, arithmetic expressions
    stepInto("string(1) ||\nstring(2) ||\n'c'", "@1\n@2", "12c");
    stepInto("string(1) || string(2)", "@1", "12");
    stepInto("count(<a/>)\n+ count(<b/>)\n- count(<c/>)", "@1\n@2\n@3", "1");
    // string templates and constructors
    stepInto("`{ string(1) }\n{ string(2) }`", "@1\n@2", "1\n2");
    stepInto("``[`{ string(1) }`\n`{ string(2) }`]``", "@1\n@2", "1\n2");
    // mapping arrow expressions: one stop for each item
    final String query = "(1, 2)\n=!> string()\n=!> concat('a')";
    stepInto(query, "@1\n@2\n@3\n@2\n@3", "1a\n2a");
    debug(query, "@1", "1a\n2a", all(Command.OVER));
    stepInto("(1, 2) =!> string()", "@1", "1\n2");
  }

  /** Several expressions start on the line of a breakpoint. */
  @Test public void nestedBreakpoint() {
    breakpoints("let $a := count(for $i in (1 to 2) return $i) return $a", "BREAKPOINT @1", "2",
        1, "");
  }

  /** A module is parsed again by a nested query. */
  @Test public void parsedAgain() {
    write(new IOFile(sandbox(), "m.xqm"), """
      module namespace m = 'm';
      declare function m:f() {
        1 + count(<a/>)
      };""");
    final String module = new IOFile(sandbox(), "m.xqm").path();
    final Script script = new Script();
    final DebugSession session = new DebugSession(script, Command.RESUME);
    session.breakpoints(module, Map.of(3, new Breakpoint("")));
    run("import module namespace m = 'm' at 'm.xqm';\n" +
      "let $a := xquery:eval('import module namespace m = ''m'' at ''" + module + "''; m:f()')\n" +
      "return $a + m:f()", session, "4");
    assertEquals(2, script.stops.size());
  }

  /** Breakpoints of a module that is imported with another spelling. */
  @Test public void pathCase() {
    if(Prop.CASE) return;
    write(new IOFile(sandbox(), "case.xqm"), "module namespace m = 'm';\n" +
      "declare function m:f($n) {\n  $n + 1\n};");
    final String module = new IOFile(sandbox(), "case.xqm").path();
    final Script script = new Script();
    final DebugSession session = new DebugSession(script, Command.RESUME);
    session.breakpoints(module, Map.of(3, new Breakpoint("")));
    final String query = "import module namespace m = 'm' at 'Case.xqm';\nm:f(1)";
    run(query, session, "2");
    assertEquals("BREAKPOINT m:f#1@3 @2 $n=1", script.result.toString());
    assertNotNull(session.source(module));
    assertEquals(Set.of(2, 3), session.lines(module));

    debug(query, "m:f#1@3 @2 $n=1", "2", Command.RESUME, s -> s.target(module, 3));
  }

  /** Without command, a query is stopped at the first expression if it has no breakpoints. */
  @Test public void first() {
    debug(EXAMPLE, "@5", "4", null,
        session -> session.breakpoints(path() + "m", Map.of(1, new Breakpoint(""))));
    debug(EXAMPLE, "BREAKPOINT @8 $i=2 $x=4", "4", null,
        session -> session.breakpoints(path(), Map.of(8, new Breakpoint(""))));
  }

  /** Target line. */
  @Test public void target() {
    debug(EXAMPLE, "@7 $i=1 $x=2", "4", Command.RESUME, session -> session.target(path(), 7));
    // without command: target is the first stop, unless the line does not exist
    debug(EXAMPLE, "@7 $i=1 $x=2", "4", null, session -> session.target(path(), 7));
    debug(EXAMPLE, "@5", "4", null, session -> session.target(path(), 9));
  }

  /** Pause. */
  @Test public void pause() {
    debug(EXAMPLE, "PAUSE @5", "4", Command.RESUME, DebugSession::pause);
  }

  /** Clauses. */
  @Test public void clauses() {
    debug("""
      for $a in (1, 2, 3)
      group by $b := $a mod 2
      order by $b
      count $c
      return
        $a""", """
      @1
      @2 $a=1
      @2 $a=2
      @2 $a=3
      @3 $b=1 $a=(1, 3)
      @3 $b=0 $a=2
      @6 $b=0 $a=2 $c=1
      @6 $b=1 $a=(1, 3) $c=2""", "2\n1\n3", all(Command.INTO));
    debug("""
      for tumbling window $w in (1, 2)
      start $s when
        $s = 1
      return
        $w""", """
      @1
      @3 $s=1
      @3 $s=2
      @5 $s=1 $w=(1 to 2)""", "1\n2", all(Command.INTO));
    // hidden variables
    debug("""
      for member $m in [ 1 ]
      let $($x, $y) := (2, 3)
      return
        $m + $x""", """
      @1
      @2 $m=1
      @4 $m=1 $x=2 $y=3""", "3", all(Command.INTO));
    // unused variables and constant conditions
    debug("""
      let $a := (1, 2)
      where true()
      return
        5""", """
      @1
      @2 $a=(1 to 2)
      @4 $a=(1 to 2)""", "5", all(Command.INTO));
  }

  /** Quantified expressions. */
  @Test public void quantified() {
    debug("""
      some $x in
        (1, 2, 3 + 0)
      satisfies
        $x = 2""", """
      @2
      @4 $x=1
      @4 $x=2""", "true", all(Command.INTO));
  }

  /** Updating expressions. */
  @Test public void updating() {
    debug("""
      copy $c :=
        <a/>
      modify
        insert node text { 'b' } into $c
      return
        $c""", """
      @2
      @4 $c=<a/>
      @4 $c=<a/>
      @6 $c=<a.../>""", "<a>b</a>", all(Command.INTO));
    // operands of updates: not reached by stepping over
    final String query = "(<a/> update {\ninsert node <b/> into .,\ninsert node\n<c/> into .\n})/*";
    final String result = "<b/>\n<c/>";
    debug(query, "@1\n@2 .=<a/>\n@3 .=<a/>", result, all(Command.OVER));
    for(final int line : new int[] { 2, 3, 4 }) {
      breakpoints(query, "BREAKPOINT @" + line + " .=<a/>", result, line, "");
    }
  }

  /** Branches. */
  @Test public void branches() {
    debug("""
      if(<a/> = 'b')
      then 1
      else if(<a/> = '')
      then 2
      else 3""", """
      @1
      @3
      @4""", "2", all(Command.INTO));
    debug("""
      switch(<a/>)
        case 'b' return 1
        case '' return
          2
        default return 3""", """
      @1
      @4""", "2", all(Command.INTO));
    debug("""
      switch()
        case <a/> = 'b' return 1
        case <a/> = '' return
          2
        default return 3""", """
      @2
      @3
      @4""", "2", all(Command.INTO));
    debug("""
      typeswitch(<a/>)
        case $a as element() return
          name($a)
        default return 3""", """
      @1
      @3 $a=<a/>""", "a", all(Command.INTO));
  }

  /** Inline functions. */
  @Test public void inline() {
    debug("""
      let $a := (1, 3)[. > 0]
      return for-each($a, fn($b) {
        $a[1] + $b
      })""", """
      @1
      @2 $a=(1, 3)
      fn#1@3 @2 $b=1 $a=(1, 3)
      fn#1@3 @2 $b=3 $a=(1, 3)""", "2\n4", all(Command.INTO));
    // focus functions
    debug("""
      for-each(1 to 2, fn {
        . + 1
      })""", """
      @1
      fn#1@2 @1 .=1
      fn#1@2 @1 .=2""", "2\n3", all(Command.INTO));
  }

  /** Recursive functions. */
  @Test public void recursion() {
    debug("""
      declare function local:f($n) {
        if($n = 0)
        then 0
        else local:f($n - 1)
      };
      local:f(1)""", """
      @6
      local:f#1@2 @6 $n=1
      local:f#1@4 @6 $n=1
      local:f#1@2 local:f#1@4 @6 $n=0
      local:f#1@3 local:f#1@4 @6 $n=0""", "0", all(Command.INTO));
  }

  /** Endless recursion: the stack of the query is limited. */
  @Test public void overflow() {
    final String query = """
      declare function local:f($n) { 1 + local:f($n + 1) };
      for $i in 1 to 20
      let $a := try { local:f(1) } catch * { $i }
      return $a""";
    final Script script = new Script();
    final DebugSession session = new DebugSession(script, Command.RESUME);
    session.breakpoints(path(), Map.of(4, new Breakpoint("")));
    run(query, session, String.join("\n",
        IntStream.rangeClosed(1, 20).mapToObj(Integer::toString).toList()));
    for(final Stop stop : script.stops) assertEquals(1, stop.frames().size());
  }

  /** Context values. */
  @Test public void context() {
    debug("""
      (1, 2) ! (
        let $a := . + 1
        return $a
      )""", """
      @1
      @2 .=1
      @3 .=1 $a=2
      @2 .=2
      @3 .=2 $a=3""", "2\n3", all(Command.INTO));
  }

  /** Predicates in the line of the step or filter expression have no checkpoints. */
  @Test public void predicates() {
    debug("(1 to 3)[. > 1 and . < 3]", "@1", "2", all(Command.INTO));
    debug("(1 to 3)[. > 1\nand . < 3]", "@1\n@2 .=2\n@2 .=3", "2", all(Command.INTO));
    debug("(1 to 3)[some $a in (. + 1, 5) satisfies\n$a = 3]", """
      @1
      @1 .=1
      @2 .=1 $a=2
      @2 .=1 $a=5
      @1 .=2
      @2 .=2 $a=3
      @1 .=3
      @2 .=3 $a=4
      @2 .=3 $a=5""", "2", all(Command.INTO));
    // checkpoints are created again after the predicate
    debug("(1 to 3)[. = 2] ! (. + 1)", "@1\n@1 .=2", "3", all(Command.INTO));

    // index access is preserved
    execute(new org.basex.core.cmd.CreateDB(NAME, "<x><a i='1'/><a i='2'/></x>"));
    execute(new org.basex.core.cmd.Close());
    try {
      final String path = "db:get('" + NAME + "')//a";
      assertTrue(plan(path + "[@i = '2']").contains("ValueAccess"));
      assertTrue(plan(path + "[@i = '2' and not(b)]").contains("ValueAccess"));
      assertFalse(plan(path + "\n[@i = '2']").contains("ValueAccess"));
      // names of databases that are passed on by a mapping or pipeline are known at compile time
      for(final String op : new String[] { "!", "->" }) {
        final String query = "'" + NAME + "' " + op + " db:get(.)//a[@i = '2']";
        assertTrue(plan(query).contains("ValueAccess"), query);
      }
    } finally {
      execute(new org.basex.core.cmd.DropDB(NAME));
    }
  }

  /** Steps into mappings, pipelines, predicates and sequences. */
  @Test public void stepInto() {
    final String map = "((1 to 2)\n! string())\n[. = '2']";
    debug(map, "@1", "2", all(Command.OVER));
    // step over and out: leave the predicate
    final String let = "let $a := (1 to 3)\n[. = 2]\nreturn $a";
    debug(let, "@1\n@2 .=1\n@3 $a=2", "2", Command.INTO, Command.OVER);
    debug(let, "@1\n@2 .=1", "2", Command.INTO, Command.OUT);

    stepInto(map, """
      @1
      @2 .=1
      @3 .="1"
      @2 .=2
      @3 .="2\"""", "2");
    stepInto("(1, 2)\n-> count(.)", """
      @1
      @2 .=(1 to 2)""", "2");
    // numeric predicates keep their meaning
    stepInto("(4 to 6)[1]", "@1", "4");
    stepInto("(4 to 6)\n[last()]", """
      @1
      @2 .=4
      @2 .=5
      @2 .=6""", "6");
    stepInto("<a><b/><c/></a>/*\n[2]\n[self::c]", """
      @1
      @3 .=<c/>""", "<c/>");
    // the position is only known if it is requested
    stepInto("(1, 2) ! (position(),\n(4 to 5)\n[. > 4])", """
      @1
      @1 .=1 position()=1
      @2 .=1
      @3 .=4
      @3 .=5
      @1 .=2 position()=2
      @2 .=2
      @3 .=4
      @3 .=5""", "1\n5\n2\n5");
    // members of results: reached by all steps
    for(final Command command : new Command[] { Command.INTO, Command.OVER }) {
      debug("1,\n2,\n3", """
        @1
        @2
        @3""", "1\n2\n3", all(command));
      debug("if(true()) then (\n1,\n(2,\n3)\n) else ()", """
        @1
        @2
        @3
        @4""", "1\n2\n3", all(command));
    }
    final String calls = """
      declare function local:f($n) {
        $n,
        $n + 1
      };
      local:f(1),
      local:f(3)""";
    debug(calls, "@5\n@6", "1\n2\n3\n4", all(Command.OVER));
    debug(calls, "@5\nlocal:f#1@2 @5 $n=1\nlocal:f#1@3 @5 $n=1\n@6", "1\n2\n3\n4",
        Command.INTO, Command.OVER, Command.OVER);
    debug(calls, "@5\nlocal:f#1@2 @5 $n=1\n@6", "1\n2\n3\n4", Command.INTO, Command.OUT);
    // members of operands: only reached by stepping into the expression
    debug("count((\n1 + 0,\n2 + 1))", "@1", "2", all(Command.OVER));
    // literals are skipped if the sequence is an operand
    stepInto("let $a := (1,\n5,\n5 + 1)\nreturn $a", """
      @1
      @3
      @4 $a=(1, 5, 6)""", "1\n5\n6");
    // variable references are skipped as well
    stepInto("let $a := 1\nreturn count((\n$a,\n$a + 1))", """
      @1
      @2 $a=1
      @4 $a=1""", "2");
    // contents of constructors
    stepInto("<a>{ string(1) }{\nstring(2) }</a>", """
      @1
      @1
      @2""", "<a>12</a>");
    stepInto("sum([ 1 + 1,\n2,\n2 + 2 ])", """
      @1
      @1
      @3""", "8");
    stepInto("map:items({ 'a': 1 + 1,\n'b': 2,\n'c': 2 + 2 })", """
      @1
      @1
      @3""", "2\n2\n4");
    stepInto("map:items({ 'a': true(),\n'b': 1 + 1 })", """
      @1
      @2""", "true\n2");
    // operands of logical and otherwise expressions
    stepInto("<a/> = 'b'\nor <a/> = ''\nor <a/> = 'c'", """
      @1
      @2""", "true");
    stepInto("<a/>/b\notherwise string(1)\notherwise string(2)", """
      @1
      @2""", "1");
    // a nested clause has a checkpoint of its own
    stepInto("(1, 2) ! (\nlet $a := . + 1\nreturn $a)", """
      @1
      @2 .=1
      @3 .=1 $a=2
      @2 .=2
      @3 .=2 $a=3""", "2\n3");
  }

  /** Functions have no context value, and they can be passed on to other jobs. */
  @Test public void absentContext() {
    debug("""
      declare function local:f($a) {
        $a + 1
      };
      (1, 2) ! local:f(.)""", """
      @4
      @4 .=1
      local:f#1@2 @4 $a=1
      @4 .=2
      local:f#1@2 @4 $a=2""", "2\n3", all(Command.INTO));
    debug("job:execute(fn() { let $a := 1 + 1 return $a })", "@1", "2", all(Command.INTO));
  }

  /** Global variables. */
  @Test public void globals() {
    final Script script = debug("""
      declare variable $a := <a/>;
      let $b := name($a)
      return $b""", """
      @2
      $a@1 @2
      @3 $b="a\"""", "a", all(Command.INTO));
    assertEquals(0, script.stops.getFirst().frames().getFirst().globals().size());
    assertEquals("$a", script.stops.getLast().frames().getFirst().globals().getFirst().name());

    // calls of other queries have their own variables
    final IOFile file = new IOFile(sandbox(), "globals.xq");
    write(file, "declare variable $g := <inner/>;\nname($g),\n2");
    final Script script2 = debug("declare variable $g := <outer/>;\nname($g),\n" +
      "xquery:eval(xs:anyURI('" + file.path() + "'))", "BREAKPOINT @3 @3", "outer\ninner\n2",
      Command.RESUME, session -> session.breakpoints(file.path(), Map.of(3, new Breakpoint(""))));
    assertEquals("[<inner/>, <outer/>]", script2.stops.getFirst().frames().stream().map(frame ->
      frame.globals().getFirst().value()).toList().toString());
  }

  /** Callers after operands with lazy results. */
  @Test public void callers() {
    breakpoints("""
      declare function local:g() { 5 };
      count(for $i in 1 to 2 return
      (1 to 5)[. > $i]) = local:g()""", "BREAKPOINT local:g#0@1 @2", "false", 1, "");
    breakpoints("""
      declare function local:g() { 5 };
      count(for $i in (<a><b/></a>, <a/>) return
      $i/*) = local:g()""", "BREAKPOINT local:g#0@1 @2", "false", 1, "");
    // calls during the iteration
    breakpoints("""
      declare function local:g($n) { $n > 1 };
      count(for $i in 1 to 2 return
      (1 to $i)[local:g(.)])""", """
      BREAKPOINT local:g#1@1 @3 $n=1
      BREAKPOINT local:g#1@1 @3 $n=1
      BREAKPOINT local:g#1@1 @3 $n=2""", "1", 1, "");
  }

  /** Errors of type checks. */
  @Test public void typeErrors() {
    // results of functions
    error("""
      declare function local:f($n) as xs:integer {
        'a' || $n
      };
      local:f(1)""", "ERROR local:f#1@2 @4 $n=1");
    error("""
      declare function local:f($n) as xs:integer {
        let $a := $n + 1
        return
          'a' || $a
      };
      local:f(1)""", "ERROR local:f#1@4 @6 $n=1 $a=2");
    error("""
      declare function local:f($n) as xs:integer {
        ($n, $n + 1)
      };
      local:f(1)""", "ERROR local:f#1@2 @4 $n=1");
    error("""
      let $f := fn($n) as xs:integer {
        'a' || $n
      }
      return
        $f(1)""", "ERROR fn#1@2 @5 $n=1");
    // variables
    error("""
      let $a := 1 + 1
      let $b as xs:integer := 'a' || $a
      return $b""", "ERROR @2 $a=2");
    error("""
      declare variable $a as xs:integer := string(<a/>);
      $a + 1""", "ERROR $a@1 @2");
    // coerced values
    debug("""
      declare function local:f($n) as xs:integer {
        <a>{ $n }</a>
      };
      let $a as xs:string := <a>{ local:f(1) }</a>
      return $a""", "@4\n@4\nlocal:f#1@2 @4 $n=1\n@5 $a=\"1\"", "1", Command.INTO,
      Command.INTO, Command.OUT);
  }

  /**
   * Runs a query that raises an error.
   * @param query query
   * @param expected expected stops
   */
  private static void error(final String query, final String expected) {
    final Script script = new Script();
    assertThrows(QueryException.class, () -> value(query,
        new DebugSession(script, Command.RESUME)));
    assertEquals(expected, script.result.toString());
  }

  /** Errors. */
  @Test public void errors() {
    final Script script = new Script();
    final String query = """
      declare function local:f($n) {
        let $x := $n - 1
        return 1 div $x
      };
      local:f(1)""";
    final DebugSession session = new DebugSession(script, Command.RESUME);
    final QueryException error = assertThrows(QueryException.class, () -> value(query, session));
    assertEquals("ERROR local:f#1@3 @5 $n=1 $x=0", script.result.toString());
    // last reported error
    assertTrue(session.reported(error));
    assertTrue(session.reported(new QueryIOException(error)));
    assertFalse(session.reported(QueryError.BASEX_ERROR_X.get(null, "")));
    assertFalse(session.reported(null));

    // error after a condition
    error("""
      let $a := <a><b/><b/></a>
      return (
        if($a/b)
        then 1
        else 2,
        error()
      )""", "ERROR @6 $a=<a>...</a>");

    // caught errors
    final Script script2 = new Script(all(Command.INTO));
    run("""
      try {
        error()
      } catch * {
        $err:code
      }""", new DebugSession(script2, Command.INTO), "#err:FOER0000");
    assertTrue(script2.result.toString().startsWith("@2\n@4 $err:code="));

    // no stop at caught errors
    debug("""
      for $i in 1 to 2
      return try {
        let $s := 'x' || $i
        return xs:integer($s)
      } catch * {
        0
      }""", "", "0\n0", Command.RESUME, s -> { });

    // errors that are not caught by the active try clauses
    final String function = "declare function local:f($n) {\n  1 div $n\n};\n";
    error(function + "try { local:f(0) } catch err:XYZ { 0 }", "ERROR local:f#1@2 @4 $n=0");
    error(function + "try { try { local:f(0) } catch err:X { 0 } } catch err:Y | err:Z { 0 }",
        "ERROR local:f#1@2 @4 $n=0");
    // outer clause
    debug(function + "try { try { local:f(0) } catch err:X { 0 } } " +
        "catch err:Y | err:FOAR0001 { 1 }", "", "1", Command.RESUME, s -> { });
  }

  /** Nested queries: no positions, but calls. */
  @Test public void nested() {
    debug("""
      let $a := xquery:eval('let $b := 1 + 1 return $b')
      return $a""", """
      @1
      @2 $a=2""", "2", all(Command.INTO));
  }

  /** Memoized functions. */
  @Test public void memo() {
    debug("""
      declare %basex:memo function local:f($n) as xs:integer {
        $n + 1
      };
      local:f(1), local:f(1)""", """
      @4
      local:f#1@2 @4 $n=1
      @4""", "2\n2", all(Command.INTO));
  }

  /** Evaluates expressions while a query is stopped. */
  @Test public void evaluate() {
    // variables of the current and the calling function
    evaluate(EXAMPLE, 3, "4", 0, "$n + $s", "3", "sum(($n, $s) ! (. * 2))", "6",
      "for $n in 1 to 2 let $m := $n return $m", "(1 to 2)");
    evaluate(EXAMPLE, 3, "4", 1, "$i", "1", "$n", QueryError.VARUNDEF_X, "$x",
      QueryError.VARUNDEF_X);
    // global variables, which may be hidden by local ones
    evaluate("""
      declare variable $a := <a/>;
      declare variable $b := <b/>;
      let $c := (name($a), name($b))
      let $a := 1
      return
        $c""", 6, "a\nb", 0, "($a, name($b))", "(1, \"b\")");
    // context value
    evaluate("(5, 6) ! (\nlet $a := . + 1\nreturn $a)", 3, "6\n7", 0, ". * $a", "30",
      "(1 to 2) ! .", "(1 to 2)");
    // the position is only known to the evaluated query
    evaluate("(5, 6) ! (\nlet $a := . + position()\nreturn $a)", 2, "6\n8", 0,
      "position()", QueryError.BASEX_ERROR_X, ". = last()", QueryError.BASEX_ERROR_X,
      "(7 to 9)[position() = last()]", "9", "(7 to 9) ! position()", "(1 to 3)");
    // namespaces, functions with checkpoints
    evaluate("""
      declare namespace p = 'p';
      let $p:f := fn($n) {
        $n + 1
      }
      return
        $p:f(1)""", 6, "2", 0, "$p:f(2)", "3", "$Q{p}f(3)", "4", "name(<p:a/>)", "\"p:a\"");
    // invalid expressions, declarations, updates
    evaluate(EXAMPLE, 3, "4", 0, "1 +", QueryError.NOEXPR, "error()", QueryError.FUNERR1,
      "declare variable $a := 1; $a", QueryError.QUERYEND_X, "delete node <a/>",
      QueryError.XQUERY_NOUPDATES, "<a/> update {}", "<a/>");
  }

  /** Expressions can only access locked databases, and pending updates are preserved. */
  @Test public void evaluateLocks() {
    execute(new org.basex.core.cmd.CreateDB(NAME, "<x/>"));
    execute(new org.basex.core.cmd.CreateDB(NAME + 2, "<y/>"));
    execute(new org.basex.core.cmd.Close());
    try {
      final String query = "let $a := db:get('" + NAME + "')\nreturn (\n" +
        "insert node <z/> into $a/x, update:output(1))";
      evaluate(query, 2, "1", 0, "name($a/*)", "\"x\"", "db:get('" + NAME + "')/x ! name()",
        "\"x\"", "let $n := '" + NAME + "' return count(db:get($n))", "1",
        "db:get('" + NAME + "2')", QueryError.BASEX_ERROR_X,
        "count(($a/x update { insert node <y/> into . })/y)", "1");
      query("db:get('" + NAME + "')", "<x><z/></x>");
    } finally {
      execute(new org.basex.core.cmd.DropDB(NAME));
      execute(new org.basex.core.cmd.DropDB(NAME + 2));
    }
  }

  /** Pending updates and locks. */
  @Test public void updates() {
    execute(new org.basex.core.cmd.CreateDB(NAME, "<x><a/><b/></x>"));
    execute(new org.basex.core.cmd.Close());
    try {
      updates("for $n in db:get('" + NAME + "')/x/*\nreturn\ndelete node $n",
        "", "[DeleteNode: <a/>, DeleteNode: <b/>]");
      query("db:get('" + NAME + "')", "<x/>");

      // updates of a nested list and its outer list; other operations; applied to no database
      final String path = path() + ".xml";
      final String query = """
        try {
          delete node db:get('%1$s')/x,
          db:optimize('%1$s'),
          db:create-backup('%1$s'),
          user:create('%1$s', ''),
          put(<c/>, '%2$s'),
          for $i in 1
          return
          error()
        } catch * { }""".formatted(NAME, path);
      updates(query, "", "[DeleteNode: <x/>, DBOptimize: \"" + NAME + "\", Put: \"" + path +
        "\", BackupCreate: \"" + NAME + "\", Create: \"" + NAME + "\"]");
      query("db:get('" + NAME + "')", "<x/>");
    } finally {
      execute(new org.basex.core.cmd.DropDB(NAME));
    }

    // updates of a copied node
    updates("<a><b/><c/></a> update {\nfor $n in *\nreturn\ndelete node $n\n}",
      "<a/>", "[DeleteNode: <b/>]");
  }

  /** Opened databases. */
  @Test public void databases() {
    execute(new org.basex.core.cmd.CreateDB(NAME, "<x/>"));
    execute(new org.basex.core.cmd.CreateDB(NAME + 2, "<y/>"));
    execute(new org.basex.core.cmd.Close());
    try {
      final Script script = new Script(all(Command.OVER));
      run("for $n in ('" + NAME + "', '" + NAME + "2')\nlet $d := db:get($n)\nreturn name($d/*)",
        new DebugSession(script, Command.INTO), "x\ny");
      final StringJoiner sj = new StringJoiner(" ");
      for(final Stop stop : script.stops) {
        final String names = stop.databases().stream().map(data -> data.meta.name).
            collect(Collectors.joining(","));
        sj.add(stop.frames().getFirst().position().info.line() + ":" + names);
      }
      assertEquals("1: 2: 3:" + NAME + " 2:" + NAME + " 3:" + NAME + ',' + NAME + 2, sj.toString());
    } finally {
      execute(new org.basex.core.cmd.DropDB(NAME));
      execute(new org.basex.core.cmd.DropDB(NAME + 2));
    }
  }

  /** Final stop before updates are applied. */
  @Test public void updatesFinish() {
    final String delete = "update:output('1'),\ndelete node <a><b/></a>/b";
    assertEquals("[0 (), 0 \"1\", 1 \"1\"]", pending(debug(delete, "@1\n@2\n@1", "1",
        all(Command.OVER))));
    assertEquals("[0 (), 0 \"1\", 0 \"1\", 1 \"1\"]", pending(debug(delete, "@1\n@2\n@2\n@1", "1",
        all(Command.INTO))));
    // output without updates
    assertEquals("[0 (), 0 \"1\"]", pending(debug("update:output('1')", "@1\n@1", "1",
        all(Command.OVER))));
    // no final stop: resumed query, no updates
    debug(delete, "@1\n@2", "1", Command.OVER);
    debug("if(<a/> = 'b') then delete node <a/> else ()", "@1\n@1", "", all(Command.OVER));
  }

  /** Updates are not applied if the query is stopped. */
  @Test public void updatesStop() {
    execute(new org.basex.core.cmd.CreateDB(NAME, "<x/>"));
    execute(new org.basex.core.cmd.Close());
    try {
      final String query = "delete node db:get('" + NAME + "')/x";
      assertThrows(JobException.class, () -> value(query, new DebugSession(stop -> {
        if(!stop.updates().isEmpty()) throw new JobException("");
        return Command.OVER;
      }, Command.INTO)));
      query("db:get('" + NAME + "')", "<x/>");
    } finally {
      execute(new org.basex.core.cmd.DropDB(NAME));
    }
  }

  /**
   * Returns the number of pending updates and the cached output of all stops.
   * @param script debugger
   * @return string
   */
  private static String pending(final Script script) {
    return script.stops.stream().map(stop -> stop.updates().size() + " " + stop.output()).
      toList().toString();
  }

  /** Stops a query that is waiting for a command. */
  @Test public void stop() {
    final QueryProcessor[] qps = new QueryProcessor[1];
    final QueryDebugger debugger = stop -> {
      new Thread(() -> {
        Performance.sleep(50);
        qps[0].stop();
      }).start();
      Thread.sleep(60000);
      return Command.RESUME;
    };
    try(QueryProcessor qp = new QueryProcessor("1 + 1", path(), context, null)) {
      qps[0] = qp;
      qp.jc().debug = new DebugSession(debugger, Command.INTO);
      qp.register(context);
      try {
        assertThrows(JobException.class, qp::value);
      } finally {
        qp.unregister(context);
      }
    }
  }

  /**
   * Returns the path of the query.
   * @return path
   */
  private static String path() {
    return new IOFile(sandbox(), "query.xq").path();
  }

  /**
   * Returns an array with a repeated command.
   * @param command command
   * @return commands
   */
  private static Command[] all(final Command command) {
    final Command[] commands = new Command[100];
    Arrays.fill(commands, command);
    return commands;
  }

  /**
   * Debugs a query.
   * @param query query
   * @param expected expected stops
   * @param result expected result
   * @param commands commands
   * @return debugger
   */
  private static Script debug(final String query, final String expected, final String result,
      final Command... commands) {
    return debug(query, expected, result, Command.INTO, session -> { }, commands);
  }

  /**
   * Debugs a query with an initialized session.
   * @param query query
   * @param expected expected stops
   * @param result expected result
   * @param command first command (can be {@code null})
   * @param init function for initializing the session
   * @param commands next commands
   * @return debugger
   */
  private static Script debug(final String query, final String expected, final String result,
      final Command command, final Consumer<DebugSession> init, final Command... commands) {
    final Script script = new Script(commands);
    final DebugSession session = new DebugSession(script, command);
    init.accept(session);
    run(query, session, result);
    assertEquals(expected, script.result.toString());
    return script;
  }

  /**
   * Debugs a query and steps into all checkpoints.
   * @param query query
   * @param expected expected stops
   * @param result expected result
   */
  private static void stepInto(final String query, final String expected, final String result) {
    debug(query, expected, result, all(Command.INTO));
  }

  /**
   * Returns the optimized string of a debugged query.
   * @param query query
   * @return string
   */
  private static String plan(final String query) {
    try(QueryProcessor qp = new QueryProcessor(query, path(), context, null)) {
      qp.jc().debug = new DebugSession(new Script(), Command.RESUME);
      qp.optimize();
      return qp.toXml().serialize().toString();
    } catch(final QueryException | QueryIOException ex) {
      throw new AssertionError(ex);
    }
  }

  /**
   * Debugs the example and checks the results of functions.
   * @param expected expected functions and results of all stops
   * @param commands commands
   */
  private static void returned(final String expected, final Command... commands) {
    final Script script = new Script(commands);
    run(EXAMPLE, new DebugSession(script, Command.INTO), "4");
    final StringJoiner sj = new StringJoiner(" ");
    for(final Stop stop : script.stops) {
      final Variable var = stop.returned();
      sj.add(var == null ? "-" : var.name() + '=' + var.value());
    }
    assertEquals(expected, sj.toString());
  }

  /**
   * Evaluates expressions at the first stop in a line.
   * @param query query
   * @param line line
   * @param result expected result of the query
   * @param index index of the call
   * @param tests expressions, each followed by the expected result or error
   */
  private static void evaluate(final String query, final int line, final String result,
      final int index, final Object... tests) {
    final DebugSession[] session = new DebugSession[1];
    final ArrayList<Stop> stops = new ArrayList<>();
    session[0] = new DebugSession(stop -> {
      stops.add(stop);
      for(int t = 0; t < tests.length; t += 2) {
        final String expr = (String) tests[t];
        Object actual;
        try {
          actual = session[0].evaluate(expr, index).toString();
        } catch(final QueryException ex) {
          // compare codes; syntax errors have different messages
          actual = tests[t + 1] instanceof final QueryError error &&
            error.eq(ex.qname()) ? error : ex.getMessage();
        }
        assertEquals(tests[t + 1], actual, expr);
      }
      return Command.RESUME;
    }, Command.RESUME);
    session[0].target(path(), line);
    run(query, session[0], result);
    // the evaluated code is not debugged
    assertEquals(1, stops.size());
  }

  /**
   * Runs an updating query and checks the pending updates at each stop, and the locks.
   * @param query query
   * @param result expected result of the query
   * @param expected expected pending updates at the last stop
   */
  private static void updates(final String query, final String result, final String expected) {
    final ArrayList<String> updates = new ArrayList<>();
    final HashSet<String> locks = new HashSet<>();
    run(query, new DebugSession(stop -> {
      // the targets must be accessed before the updates are applied
      final String string = stop.updates().stream().map(up -> Util.className(up) + ": " +
        up.target().toErrorString()).toList().toString();
      if(updates.isEmpty() || !updates.getLast().equals(string)) updates.add(string);
      locks.add(stop.locks().toString());
      return Command.OVER;
    }, Command.INTO), result);
    assertEquals("[]", updates.getFirst());
    assertEquals(expected, updates.getLast());
    assertEquals(1, locks.size());
    assertEquals(query.contains(NAME), locks.toString().contains(NAME), locks.toString());
  }

  /**
   * Runs a query with a breakpoint.
   * @param query query
   * @param expected expected stops
   * @param line line
   */
  private static void breakpoints(final String query, final String expected, final int line) {
    breakpoints(query, expected, "4", line, "");
  }

  /**
   * Runs a query with a conditional breakpoint.
   * @param query query
   * @param expected expected stops
   * @param result expected result
   * @param line line
   * @param condition condition (can be empty)
   * @return debugger
   */
  private static Script breakpoints(final String query, final String expected, final String result,
      final int line, final String condition) {
    final Script script = new Script();
    final DebugSession session = new DebugSession(script, Command.RESUME);
    session.breakpoints(path(), Map.of(line, new Breakpoint(condition)));
    run(query, session, result);
    assertEquals(expected, script.result.toString(), condition);
    return script;
  }

  /**
   * Runs a query and checks the result.
   * @param query query
   * @param session debug session
   * @param result expected result
   */
  private static void run(final String query, final DebugSession session, final String result) {
    try {
      assertEquals(result, value(query, session));
    } catch(final QueryException ex) {
      fail(ex);
    }
  }

  /**
   * Returns the serialized result of a query.
   * @param query query
   * @param session debug session
   * @return result
   * @throws QueryException query exception
   */
  private static String value(final String query, final DebugSession session)
      throws QueryException {
    try(QueryProcessor qp = new QueryProcessor(query, path(), context, null)) {
      qp.jc().debug = session;
      qp.parse();
      qp.compile();
      qp.register(context);
      try {
        return normNL(qp.value().serialize().toString());
      } finally {
        qp.unregister(context);
      }
    } catch(final QueryIOException ex) {
      throw ex.getCause();
    }
  }
}
