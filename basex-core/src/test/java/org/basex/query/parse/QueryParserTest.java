package org.basex.query.parse;

import static org.basex.query.QueryError.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.*;
import org.basex.query.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.junit.jupiter.api.Test;

/**
 * Tests for the query parser.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class QueryParserTest extends SandboxTest {
  /** Queries that cover all parts of the grammar. */
  private static final String[] QUERIES = {
    // literals, names, lookups
    "1, 1_000, 0xFF, 0b11, .5, 1.5e-3, 'a''b', \"&lt;&#x20;\", $p:a, $Q{u}a, #a, (#b), a:b#1",
    "$m?a?1?*?(1 to 2)?$k, ?a, [ 1, 2 ](1), { 'a': 1, 2: { } }, map { }, array { 1, 2 }",
    "`a{{b{ 1 }``c`, ``[a`{ 1, 2 }`b]``",
    // operators, paths
    "1 + 2 - 3 * 4 div 5 idiv 6 mod 7 × 8 ÷ 9, -+-1, 1 to 2, 'a' || 'b', 1 = 2, 1 eq 2, a is b, "
      + "a << b, a >> b, a or b and c, a otherwise b, a | b union c intersect d except e",
    "/, //a, /a/b//c, a/../@b, child::a[1][. = 2], descendant-or-self::*:a, p:*, Q{u}*, "
      + "attribute::(a | b), child::{ 'a' }, element(a | b, xs:untyped)/text(), /*[* * *]",
    "a => b(1) => $c() =!> (fn { . })(), a ! b, a -> b, $a =?> b(1), f(1, ?, a := 2)",
    "1 instance of xs:integer*, 1 cast as xs:string?, 1 castable as (xs:string | enum('a')), "
      + "1 treat as record(a, 'b' as map(xs:string, item()+)), 1 coerce as fn($a as a) as b",
    "(# db:a b #) { 1 }, fn($a as xs:string, $b) as a { $a }, %a:b(1) function() { }, fn { . }",
    // clauses, control flow
    "for $a as a allowing empty at $i in 1, member $m in 2 let $b := 1, $( $x, $y ) as a := 2 "
      + "for key $k value $v in 3 where 1 while 2 count $c group by $g := 1 collation 'c', $h "
      + "stable order by 1 ascending empty least collation 'd', 2 descending trace 1 return 1",
    "for tumbling window $w in 1 start $s at $p previous $q next $n when 1 only end when 2 "
      + "return $w, for sliding window $w in 1 end $e return $w",
    "some $x as a in 1, $y in 2 satisfies 3, every $x in 1 satisfies 2",
    "if(1) then 2 else if(3) then 4 else 5, if(1) { 2 }, if(1) then 2 else if(3) { 4 }, "
      + "switch(1) case 1 case 2 return 3 default return 4, switch() { case 1 return 2 }, "
      + "typeswitch(1) case $a as a | b return 1 default $b return 2",
    "try { 1 } catch * { 2 } catch a:b | Q{u}* { 3 } finally { 4 }",
    // constructors
    "<a xmlns='u' b='{ 1 }c{{''&amp;' c=\"\">x{ 1 }}}<!-- c --><?p i?><![CDATA[ < ]]><b/></a >",
    "document { }, element a { 1 }, element { 1 } { 2 }, attribute #a { }, text { 1 }, "
      + "comment { 1 }, processing-instruction a { 1 }, namespace a { 1 }",
    // updates, full text
    "insert node a as first into b, delete nodes a, rename node a as 'b', replace value of node a "
      + "with b, copy $a := 1, $b := 2 modify 3 return 4, a update { b }, invoke updating $f(1)",
    "a contains text { 1 } all words occurs at least 1 times using stemming using language 'de' "
      + "weight { 1 } ftand ('b' ftor ftnot 'c') ordered window 1 words same sentence at start",
    // prolog
    "xquery version '4.0' encoding 'UTF-8'; (:~ doc :) declare namespace a = 'a'; "
      + "import module namespace b = 'b' at 'c', 'd'; declare base-uri 'a'; "
      + "declare decimal-format a:b NaN = 'c'; declare default element namespace ''; "
      + "declare %a:b(1) variable $a as a external := 1; declare context value as a := 1; "
      + "declare function a:b($a, $b := 1) as a external; declare option a:b 'c'; "
      + "declare type a:b as (a | b); declare record a:c(a as a := 1, b) ; 1",
  };

  /** The printed tree is identical to the input, also for incomplete queries. */
  @Test public void lossless() {
    for(final String query : QUERIES) {
      assertEquals(List.of(), print(query).errors, query);
      final int ql = query.length();
      for(int q = 0; q < ql; q++) {
        print(query.substring(0, q));
        print(query.substring(q));
        print(query.substring(0, q) + query.substring(q + 1));
      }
    }
  }

  /** The tree contains the nodes that follow after an error. */
  @Test public void recovery() {
    final String query = "declare function f( { 1 }; declare variable $x := ; $x + 1";
    final SyntaxTree tree = print(query);
    assertFalse(tree.errors.isEmpty());
    assertTrue(tree.root.toString().contains("VAR_DECL"), tree.root::toString);
  }


  /** The reduced tree contains no punctuation. */
  @Test public void reduced() {
    reduced("1 + (2, 3)", "MAIN_MODULE[ADDITIVE[INTEGER, PLUS, "
      + "PARENTHESIZED[SEQUENCE[INTEGER, INTEGER]]]]");
    reduced("/a/b[1]", "MAIN_MODULE[PATH[SLASH, NAME, STEP[NAME, PREDICATE[INTEGER]]]]");
    reduced("a//@b", "MAIN_MODULE[PATH[NAME, SLASHES, STEP[AT, NAME]]]");
    reduced("f(1, a := ?)", "MAIN_MODULE[FUNCTION_CALL[NAME, INTEGER, "
      + "KEYWORD_ARGUMENT[NAME, PLACEHOLDER]]]");
    reduced("<a b='c'>{ 1 }</a>", "MAIN_MODULE[DIR_ELEMENT[NAME, DIR_ATTRIBUTE[NAME, CHARS], "
      + "ENCLOSED[INTEGER]]]");
  }

  /** The parser of the engine stops at the first error. */
  @Test public void firstError() {
    firstError("1 +", EXPECTAFTER_X_X, 3);
    firstError("(1, 2", WRONGCHAR_X_X, 5);
    firstError("<a></b>", TAGWRONG_X_X, 6);
    firstError("'a", NOQUOTE_X, 2);
    firstError("1 (: a", COMCLOSE, 6);
  }

  /** The complete tree contains all errors, but no follow-up errors. */
  @Test public void errors() {
    errors("1, 2");
    errors("1 +", 3);
    errors("(1 +, 2, 3 *), 4", 4, 12);
    errors("<a>{ 1 + }</a>, <b>{ 2 * }</b>", 9, 25);
    errors("let $a := (1, 2 let $b := 3 return $a", 16, 37);
    errors("declare variable $a := 1 declare variable $b := ; $a", 25, 48);
    // unclosed strings end with their line
    errors("let $a := \"abc\nreturn (1 + )", 14, 27);
    // follow-up errors
    errors("1 == 2", 2);
    errors("for $x in 1 to 3, return $x", 18);
  }

  /** Numbers that are followed by other characters. */
  @Test public void numbers() {
    query("0xFF-1, 0b11-1, 1-1, 1.5-1, 1e3-1", "254\n2\n0\n0.5\n999");
    for(final String number : new String[] { "0b12", "0xFFg", "0b1or 0", "0x_1", "0x", "1_" }) {
      error(number, NUMBER_X);
    }
  }

  /** A minus sign can only precede numbers. */
  @Test public void negative() {
    query("jtree([ 1 ])/* instance of jnode(-1)", false);
    query("jtree({ 'a': 1 })/a instance of jnode(a)", true);
    error("jtree({ 'a': 1 })/a instance of jnode(-a)", WRONGCHAR_X_X);
    error("jtree({ 'a': 1 })/a instance of jnode(-a, item())", WRONGCHAR_X_X);
    error("declare %local:a(-) variable $a := 1; $a", ANNVALUE_X);
  }

  /** Unpaired surrogates. */
  @Test public void surrogates() {
    error("'a\uD800b'", MODLEINV_X);
    error("'\uDC00\uD800'", MODLEINV_X);
    error("'?', '\uD835\uDCB3', '\uD800'", MODLEINV_X);
    query("'? \uD835\uDCB3'", "? \uD835\uDCB3");
    query("'\uD835\uDCB3' = '&#x1D4B3;'", true);
  }

  /** Documentation of modules and declarations. */
  @Test public void documentation() {
    final String function = "declare function local:f() { 1 }; ",
        record = "declare record local:f(); ",
        result = "string(inspect:function(local:f#0)/description)";
    for(final String declaration : new String[] { function, record }) {
      query("(:~ Module :)(:~ Declaration :) " + declaration + result, "Declaration");
      query("(:~ Declaration :) " + declaration + result, "Declaration");
      query("(:~ Module :)(: Comment :) " + declaration + result, "");
      query("(:~ Module :) declare namespace a = 'a'; " + declaration + result, "");
    }
  }

  /** Positions in queries with other characters than ASCII. */
  @Test public void positions() {
    final byte[] input = Token.token("\u00F6\u00F6\u00F6 a\n\u00F6 b");
    final InputPositions positions = new InputPositions(input, null);
    // the offsets are not requested in ascending order
    for(final int[] test : new int[][] { { 12, 2, 3 }, { 7, 1, 5 }, { 0, 1, 1 }, { 9, 2, 1 },
        { 4, 1, 3 }, { 7, 1, 5 } }) {
      final InputInfo info = positions.info(test[0], null, null);
      assertEquals(test[1], info.line(), "Offset: " + test[0]);
      assertEquals(test[2], info.column(), "Offset: " + test[0]);
    }
  }

  /** Pragmas: whitespace is only required if a QName literal may start. */
  @Test public void pragmas() {
    query("(# db:inlinelimit 1 #) (# db:unrolllimit 1 #) { 1 }", 1);
    query("(# db:inlinelimit 1 #)(#db:unrolllimit 1 #) { 1 }", 1);
    query("(#db:inlinelimit) instance of xs:QName", true);
    error("(#db:inlinelimit 1 #) { 1 }", WRONGCHAR_X_X);
  }

  /**
   * Types of bound values.
   * @throws Exception exception
   */
  @Test public void bindingTypes() throws Exception {
    for(final String[] test : new String[][] { { "x:y", "Namespace prefix not declared: x." },
        { "xs:integer(", "Unknown type: xs:integer." },
        { "xs:unknown", "Unknown type: xs:unknown." }, { "", null }, { " xs:integer ? ", null },
        { "xs:integer", null } }) {
      try(QueryProcessor qp = new QueryProcessor("declare variable $x external; $x", context)) {
        final String expected = test[1];
        try {
          qp.variable("x", "1", test[0]);
          assertEquals("1", qp.value().serialize().toString());
          assertNull(expected, test[0]);
        } catch(final QueryException ex) {
          assertEquals(expected, ex.getLocalizedMessage(), test[0]);
          assertNull(ex.info());
        }
      }
    }
  }

  /** Library modules. */
  @Test public void library() {
    for(final String query : new String[] { "module namespace a = 'a';", "(: a :)module(: b :)"
        + "namespace a = 'a';", "xquery version '4.0' encoding 'a'; module namespace a = 'a';" }) {
      assertTrue(QueryParser.isLibrary(Token.token(query)), query);
    }
    for(final String query : new String[] { "", "module", "module/namespace", "module div module",
        "'module namespace'", "(: module namespace a = 'a'; :)", "xquery version", "xquery" }) {
      assertFalse(QueryParser.isLibrary(Token.token(query)), query);
    }
  }

  /** Keywords can be used as names. */
  @Test public void keywords() {
    for(final Keyword keyword : Keyword.values()) {
      final StringList queries = new StringList("a/#", "#/a", "#[1]", "(#)", "$#", "$a?#");
      if(!Keyword.RESERVED.contains(keyword)) {
        queries.add("declare function #($a) { $a }; 1", "#(1)", "#(a := 1)", "#(?)(1)", "#~1(1)",
          "1 => #()", "#(#(1))");
      }
      for(final String query : queries) {
        final byte[] input = Token.token(query.replace("#", keyword.string).replace('~', '#'));
        final SyntaxTree tree = QueryParser.parse(input, false, false);
        assertEquals(List.of(), tree.errors, Token.string(input));
      }
    }
  }

  /** Elements with the name 'declare' that precede a default branch. */
  @Test public void declare() {
    for(final String query : new String[] {
        "switch(1) case 1 return declare default return 2",
        "typeswitch(1) case xs:integer return declare default return 2",
        "typeswitch(1) case xs:integer return declare default $x return $x" }) {
      assertEquals("", first(print(query)), query);
      query("<x><declare/></x>/(" + query + ") ! name()", "declare");
    }
  }

  /** Functions and elements with the name 'updating', and updating function calls. */
  @Test public void updating() {
    final String function = "declare function updating($a) { $a }; ";
    query(function + "updating(1), updating(a := 1), updating(?)(1), updating#1(1)", "1\n1\n1\n1");
    query("<x><updating><updating/></updating></x>/(updating[updating] ! name())", "updating");
    query("declare updating function local:f($a) { }; "
        + "let $f := local:f#1 return updating $f(1)", "");
    error("updating (1, )(2)", FUNCARG_X);
    // no exponential runtime
    query(function + "updating(".repeat(100) + 1 + ")".repeat(100), 1);
    query("<x/>/(" + "updating[".repeat(100) + 1 + "]".repeat(100) + ')', "");
  }

  /** The encoding is checked after the syntax of a query, the version before. */
  @Test public void version() {
    error("xquery version '4.0' encoding 'a b'; 1", XQUERYENC2_X);
    error("xquery encoding 'a b'; 1", XQUERYENC2_X);
    error("xquery version '5.0' encoding 'a b'; 1 +", XQUERYVER_X);
    error("xquery version '4.0' encoding 'a b'; 1 +", EXPECTAFTER_X_X);
  }

  /** Nested expressions do not lead to unexpected errors. */
  @Test public void nested() {
    error("(".repeat(20000), BASEX_OVERFLOW);
    assertSame(BASEX_OVERFLOW, QueryParser.parse(Token.token("(".repeat(100000))).errors.
        getFirst().error());
    query("(".repeat(500) + '1' + ")".repeat(500), 1);
  }

  /**
   * Parses a query and checks the printed tree.
   * @param query query
   * @return syntax tree
   */
  private static SyntaxTree print(final String query) {
    final byte[] input = SyntaxTree.input(query);
    final SyntaxTree tree = QueryParser.parse(input, false, true);
    final TokenBuilder tb = new TokenBuilder();
    final int end = print(tree.root, 0, input, tb);
    assertEquals(query, tb.add(input, end, input.length).toString());
    // the first error and the grammar rules do not depend on the kind of the tree
    final SyntaxTree reduced = QueryParser.parse(input, false, false);
    assertEquals(first(reduced), first(tree), query);
    if(reduced.root != null) assertEquals(rules(reduced.root), rules(tree.root), query);
    return tree;
  }

  /**
   * Returns the first error of a syntax tree.
   * @param tree syntax tree
   * @return error and offset, or an empty string
   */
  private static String first(final SyntaxTree tree) {
    if(tree.errors.isEmpty()) return "";
    final SyntaxError error = tree.errors.getFirst();
    return error.error().name() + ' ' + error.offset();
  }

  /**
   * Returns the grammar rules of a node.
   * @param node node
   * @return string
   */
  private static String rules(final SyntaxNode node) {
    final StringBuilder sb = new StringBuilder();
    if(node.kind.compareTo(SyntaxKind.MAIN_MODULE) >= 0) {
      sb.append(node.kind).append('[');
      for(final SyntaxNode child : node.children) sb.append(rules(child));
      sb.append(']');
    }
    return sb.toString();
  }

  /**
   * Prints the tokens of a node and the gaps in front of them.
   * @param node node
   * @param offset end offset of the last printed token
   * @param input input
   * @param tb token builder
   * @return end offset of the last printed token
   */
  private static int print(final SyntaxNode node, final int offset, final byte[] input,
      final TokenBuilder tb) {
    assertTrue(node.start >= offset, () -> "Overlap: " + node);
    int end = offset;
    final int ns = node.size();
    if(ns == 0) {
      tb.add(input, offset, node.end);
      end = node.end;
    }
    for(int n = 0; n < ns; n++) {
      // children do not exceed their parent
      assertTrue(node.child(n).start >= node.start, () -> "Start: " + node);
      end = print(node.child(n), end, input, tb);
    }
    assertTrue(end <= node.end, () -> "Overlap: " + node);
    return end;
  }

  /**
   * Checks the reduced tree of a query.
   * @param query query
   * @param expected expected tree (without keywords)
   */
  private static void reduced(final String query, final String expected) {
    final SyntaxTree tree = QueryParser.parse(SyntaxTree.input(query), false, false);
    assertEquals(expected, tree.root.toString().replaceAll("NAME:[\\w-]+", "NAME"));
  }

  /**
   * Checks the errors in the complete tree of a query.
   * @param query query
   * @param offsets expected offsets
   */
  private static void errors(final String query, final int... offsets) {
    assertArrayEquals(offsets, print(query).errors.stream().mapToInt(SyntaxError::offset).toArray(),
      query);
  }

  /**
   * Checks the first error of a query.
   * @param query query
   * @param error expected error
   * @param offset expected offset
   */
  private static void firstError(final String query, final QueryError error, final int offset) {
    final SyntaxTree tree = QueryParser.parse(SyntaxTree.input(query), false, false);
    assertNull(tree.root);
    assertEquals(1, tree.errors.size());
    assertSame(error, tree.errors.getFirst().error());
    assertEquals(offset, tree.errors.getFirst().offset());
  }
}
