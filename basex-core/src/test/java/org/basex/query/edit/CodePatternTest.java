package org.basex.query.edit;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.util.*;
import org.basex.util.list.*;
import org.junit.jupiter.api.*;

/**
 * Tests for finding and replacing code.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CodePatternTest {
  /** Valid and invalid patterns. */
  @Test public void patterns() {
    for(final String code : new String[] { "", " ", "1 +", "1;", "declare variable $x := 1; $x",
        "module namespace m = 'm';" }) {
      assertNull(CodePattern.get(code), code);
    }
    assertFalse(CodePattern.get("$x").searchable());
    assertTrue(CodePattern.get(" count($x) ").searchable());
    assertTrue(CodePattern.get("$a + $b").accepts(CodePattern.get("$b + 1")));
    assertFalse(CodePattern.get("$a + $b").accepts(CodePattern.get("$c")));
  }

  /** Found code. */
  @Test public void find() {
    find("count($x) > 0", "count(a) > 0, count(\n  (: a :) (1, 2)\n)>0, count(1) > 1, 0 < count(1)",
      "count(a) > 0", "count(\n  (: a :) (1, 2)\n)>0");
    find("count($x)", "count(*), count(.), count(..), count(@a), count(/)", "count(*)", "count(.)",
      "count(..)", "count(@a)", "count(/)");
    // names, strings, numbers
    find("fn:count($x)", "count(1), fn:count(2), a:count(3), Q{a}count(4), count#1",
      "count(1)", "fn:count(2)");
    find("$x = 'a'", "$b = \"a\", 1 = 'b', 1 != 'a'", "$b = \"a\"");
    find("f(' ')", "f(''), f(' '), f(\"&#x20;\"), f('  '), f('\n')", "f(' ')", "f(\"&#x20;\")");
    find("1 + $x", "1 + 1, 1.0 + 1, 1 - 1", "1 + 1");
    // identical placeholders
    find("if($x) then $x else $y", "if(a) then a else b, if(a) then b else a, " +
      "if(f( 1 )) then f(1) else 2", "if(a) then a else b", "if(f( 1 )) then f(1) else 2");
    // nested code
    find("not($x)", "not(not(1))", "not(not(1))", "not(1)");
    // bound variables
    find("for $a in $b return $a", "for $x in 1 to 2 return $x, for $x in 1 return $y, " +
      "for $x as item() in 1 return $x", "for $x in 1 to 2 return $x");
    find("for $a as item() in $b return $a", "for $x as item() in 1 return $x, " +
      "for $x as node() in 1 return $x", "for $x as item() in 1 return $x");
    // number of arguments, keyword arguments
    find("f($x)", "f(), f(1), f(1, 2), f(a := 1), f(?)", "f(1)");
    // code with syntax errors
    find("not($x)", "not(1), +", "not(1)");
  }

  /** Names, literals and tests that are no expressions. */
  @Test public void operands() {
    find("a", "let $a := a return ($a, a(), a#1, a => a(), f(a := a), @a, ?a, a instance of a, " +
      "<a/>, element a { }, { a: 1 }, try { 1 } catch a { 2 }, a[1])",
      "a", "a", "a", "a", "a", "a");
    find("a", "child::(a|b), @(a|b), a/(a|b)", "a", "a");
    find("a", "declare record r(%fixed a := a, a); 1 instance of record('a', a as a)", "a");
    find("?a", "$x?a, ?a, $x?b?a", "?a");
    find("#a", "$x?#a, #a", "#a");
    find(".", "$x?., ., a/.", ".", ".");
    find("<b/>", "<a><b/>{ <b/> }</a>, <b/>", "<b/>", "<b/>", "<b/>");
    find("*", "*, a/*, @*, $x?*, element(*), try { 1 } catch * { 2 }, *[1]", "*", "*", "*");
    find("($x)", "1 => (a)(), $x?(1), switch(1) case (2) return (3) default return 4", "(a)", "(2)",
      "(3)");
    // names of functions, names and wildcards of lookups cannot be used as expressions
    find("$x => $f()", "a => f(), a => $f(), a/b => $f()", "a => $f()", "a/b => $f()");
    find("$x?$k", "$m?name, $m?*, $m?1, $m?$v, $m?(name)", "$m?1", "$m?$v", "$m?(name)");
    // parentheses of full-text selections
    find("($x)", "(a) contains text ('b' ftor (('c'))), a contains text ('d') using stemming, " +
      "a contains text { ('e') } window (5) words, ()", "(a)", "('e')", "(5)");
    find("1", "1, f#1, ?1, $a[1]", "1", "1");
    find("'x'", "import module namespace x = 'x' at 'x'; declare namespace y = 'x'; " +
      "declare %x:x('x') function x:f($a := 'x') { 'x' }; 1", "'x'", "'x'");
    find("text()", "text(), a/text(), . instance of text(), fn($a as text()) as text() { 1 }",
      "text()", "text()");
    replace("a", "b", "let $a := 1 return ($a, a(), a, a#1)",
      "let $a := 1 return ($a, a(), b, a#1)");
  }

  /** Replaced code. */
  @Test public void replace() {
    replace("count($x) > 0", "exists($x)", "if(count(//a[count(b) > 0]) > 0) then 1 else 2",
      "if(exists(//a[exists(b)])) then 1 else 2");
    replace("not($a = $b)", "$a != $b", "not((1, 2) = 2), not(1 = 2) and 1",
      "(1, 2) != 2, 1 != 2 and 1");
    // parentheses
    replace("double($a)", "$a * 2", "double(1 + 2) + double(3), -double(a/b), double(1)[1]",
      "(1 + 2) * 2 + 3 * 2, -(a/b * 2), (1 * 2)[1]");
    replace("minus($a, $b)", "$a - $b", "minus(minus(1, 2), minus(3, 4))", "(1 - 2) - (3 - 4)");
    replace("$a[1]", "head($a)", "(1, 2)[1], //a[1]", "head((1, 2)), //a[1]");
    replace("f($a)", "$a?x", "f(a/b), f($m), f(if(1) then 2 else 3)",
      "(a/b)?x, $m?x, (if(1) then 2 else 3)?x");
    replace("f($a)", "($a, 1)", "f(2)", "(2, 1)");
    replace("f($a)", "$a, 1", "f(2), g(f(2))", "(2, 1), g((2, 1))");
    replace("f($a)", "$a or 1", "f(2) and f(3 or 4)", "(2 or 1) and ((3 or 4) or 1)");
    replace("not(not($a))", "$a", "not(not(1 or 2)) and not(not(not(not(3 or 4))))",
      "(1 or 2) and (3 or 4)");
    replace("($a)", "$a", "let $x := (/) return count((/))", "let $x := (/) return count(/)");
    // braces
    replace("f($a)", "{ 'k': $a }", "<b>{f(3)}</b>, `{f(3)}`",
      "<b>{ { 'k': 3 }}</b>, `{ { 'k': 3 }}`");
    replace("f($a)", "($a)", "<b>f(1){f(1)}</b>", "<b>f(1){(1)}</b>");
    // new code would be parsed differently
    replace("($a)", "$a", "if(1) then (if(2) then 3) else 4", null);
    replace("($a)", "$a", "if(1) then (if(2) { 3 }) else 4", "if(1) then if(2) { 3 } else 4");
    replace("($a)", "$a", "1 => (f())()", null);
    // parentheses that are part of the syntax
    replace("($a)", "$a", "{ 'a': 1 }?(('a')), switch((1)) case (2) return 3 default return ()",
      "{ 'a': 1 }?('a'), switch(1) case 2 return 3 default return ()");
    // variables, order of placeholders
    replace("let $a as item() := $b return $c", "for $a as node() in $b return $a",
      "let $x as item() := 1 return 2", "for $x as node() in 1 return $x");
    replace("for $a in $b return $c", "$b ! (let $a := . return $c)", "for $x in 1 return $x + 1",
      "1 ! (let $x := . return $x + 1)");
    replace("f($a, $b)", "g($b, $a)", "f(f(1, 2), 3)", "g(3, g(2, 1))");
    // variables that would not be declared anymore
    replace("let $a := $b return $c", "$c", "let $x := 1 return $x + 1", null);
    replace("let $a := $b return $c", "$c", "let $x := 1 return $y + 1", "$y + 1");
    // adjacent names and braces
    replace("($x)", "$x", "if(1)then(a)else(b)", "if(1)then a else b");
    replace("f($a)", "`{$a}`", "f({ 'a': 1 }), f(1)", "`{ { 'a': 1 }}`, `{1}`");
    replace("f($a)", "<a>{$a}</a>", "f({ 'a': 1 })", "<a>{ { 'a': 1 }}</a>");
    replace("f($a, $b)", "{ $a:$b }", "f(x, y)", "{ x : y }");
    replace("f($a, $b)", "{ $a:$b }", "f('x', $y)", "{ 'x':$y }");
    // steps do not require parentheses
    replace("not($a = $b)", "$a != $b", "not(price = 10), not(* = @a), not(text() = a/b)",
      "price != 10, * != @a, text() != a/b");
    replace("$x => $f()", "$f($x)", "a => $f(), a => f()", "$f(a), a => f()");
    // escaped braces are part of the result
    replace("f($a)", "`{{{$a}}}`", "f(1)", "`{{{1}}}`");
    replace("f($a)", "<a>{{{$a}}}</a>", "f({ 'a': 1 })", "<a>{{{ { 'a': 1 }}}}</a>");
    // adjacent predicates and lookups
    replace("f($a)", "$a[1]", "f($x)[1], f($x)", "($x[1])[1], $x[1]");
    replace("f($a)", "$a?x", "f($m)?y", "($m?x)?y");
    // comments, syntax errors
    replace("not($x)", "$x", "not((: a :) 1), not((2(: a :)))", "not((: a :) 1), (2(: a :))");
    replace("not($x)", "$x", "not(1), +", null);
    replace("not($x)", "$x", "1, +", "1, +");
    replace("not($x)", "$x", "1", "1");
  }

  /**
   * Finds code.
   * @param pattern pattern
   * @param code code
   * @param expected expected hits
   */
  private static void find(final String pattern, final String code, final String... expected) {
    final byte[] text = Token.token(code);
    final StringList list = new StringList();
    for(final int[] range : CodePattern.get(pattern).find(text)) {
      list.add(Token.string(text, range[0], range[1] - range[0]));
    }
    assertArrayEquals(expected, list.finish(), pattern + ": " + code);
  }

  /**
   * Replaces code.
   * @param pattern pattern
   * @param replacement replacement
   * @param code code
   * @param expected expected result ({@code null}: code cannot be changed)
   */
  private static void replace(final String pattern, final String replacement, final String code,
      final String expected) {
    final byte[] text = Token.token(code);
    final ArrayList<Edit> edits = CodePattern.get(pattern).replace(text,
      CodePattern.get(replacement));
    assertEquals(expected, edits == null ? null : Token.string(Edit.apply(text, edits)), code);
  }
}
