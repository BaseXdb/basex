package org.basex.query.parse;

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.*;

import org.basex.*;
import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.parse.SyntaxName.*;
import org.basex.query.scope.*;
import org.basex.query.util.*;
import org.basex.query.util.hash.*;
import org.basex.query.util.parse.*;
import org.basex.query.value.item.*;
import org.basex.query.var.*;
import org.basex.util.*;
import org.junit.jupiter.api.Test;

/**
 * Compares the names of a syntax tree with the declarations to which the engine resolves them.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxNamesTest extends SandboxTest {
  /**
   * Local variables.
   * @throws QueryException query exception
   */
  @Test public void localVariables() throws QueryException {
    // clauses
    compare("let $x := 1, $x := $x + 1 let $y := $x return ($x, $y)");
    compare("for $x at $p in 1 to 3 for $x in $x to $p where $x = $p order by $x return $x + $p");
    compare("for member $m at $p in [ 1 ] for key $k value $v at $q in { 1: 2 } " +
      "return ($m, $p, $k, $v, $q)");
    compare("let $s := (1, 2) let $( $a, $b ) := $s let $[ $a, $c ] := [ $a, $b ] " +
      "let ${ $d } := { 'd': $c } return ($a, $b, $c, $d)");
    compare("for $x in 1 to 3 count $c while $c < 3 return $c * $x");
    compare("let $s := 1 for tumbling window $w in (1 to 3) start $s at $p previous $q next $n " +
      "when $s = $p or $q = $n end $e at $f when $e = $s + $f return ($w, $s, $e, $n)");
    // grouping
    compare("for $x in 1 to 3 let $y := $x group by $x return ($x, $y)");
    compare("for $x in 1 to 3 let $y := $x group by $g := $x mod 2, $y return ($x, $g, $y)");
    compare("for $x in 1 to 3 group by $x := $x mod 2 return $x");
    // other bindings
    compare("some $x in 1 to 3, $y in $x satisfies $x = $y, every $x in 1 satisfies $x = 1");
    compare("let $x := 1 return typeswitch($x) case $x as xs:integer return $x " +
      "case $y as xs:string return ($x, $y) default $x return $x");
    compare("let $x := <a/> return (copy $x := $x, $y := $x modify delete node $x/b " +
      "return ($x, $y), $x)");
    // nested scopes
    compare("let $x := 1 let $y := (let $x := 2 return $x) return $x");
    compare("for $x in 1 return some $x in $x satisfies $x");
    compare("let $x := 1 return try { $x } catch * { $x } finally { () }");
    // functions
    compare("let $x := 1 let $f := fn($y, $x) { $x + $y } return $f($x, $x)");
    compare("let $x := 1 return fn() { $x, fn() { $x, let $x := $x return $x }, $x }");
    compare("let $x := 1 let $f := fn { . + $x } return (1 to $x) =!> $f() " +
      "=> fn($a) { $a + $x }()");
    // variables in literals, constructors, lookups, updates and full-text expressions
    compare("let $x := 1 return (`{ $x }`, ``[`{ $x }`]``, <a b='{ $x }'>{ $x }</a>, " +
      "{ 'a': $x }?$x)");
    compare("let $x := <a/> return $x update { insert node $x into . }");
    compare("let $x := 'a' return $x contains text { $x } ftand { $x }");
    // expanded names
    compare("declare namespace p = 'u'; let $p:x := 1, $x := 2 return ($p:x, $x, $Q{u}x, $Q{}x)");
    compare("declare namespace p = 'u'; let $p:x := 1, $Q{v}x := 2 return " +
      "<p:a xmlns:p='v'>{ $p:x }</p:a>");
  }

  /**
   * Global variables.
   * @throws QueryException query exception
   */
  @Test public void globalVariables() throws QueryException {
    compare("declare variable $x := $y; declare variable $y := 1; " +
      "($x, let $x := $x return $x, $x)");
    compare("declare variable $x := let $y := 1 return $y; declare variable $y := $x; $y");
    // parameters are not visible in default values
    compare("declare variable $a := 1; declare function local:f($a, $b := $a) { $a, $b, $x }; " +
      "declare variable $x := local:f($a); local:f(b := $x, a := 1)");
    compare("declare variable $x := 1; declare record local:r(x := $x, y as xs:integer := $x); " +
      "local:r(1, $x)");
    compare("declare namespace p = 'u'; declare variable $p:x := 1; declare variable $x := $p:x; " +
      "($x, $Q{u}x, <a xmlns:p='v' xmlns:q='u'>{ $q:x }</a>)");
    compare("declare default element namespace 'u'; declare variable $x := 1; $x");
  }

  /**
   * Functions and constructors of records.
   * @throws QueryException query exception
   */
  @Test public void functions() throws QueryException {
    // number of arguments
    final String f = "declare function local:f() { 0 }; declare function local:f($a) { $a }; " +
      "declare function local:f($a, $b, $c := 1) { $a, $b, $c }; ";
    compare(f + "local:f(), local:f(1), local:f(1, 2), local:f(1, 2, 3), local:f(a := 1, b := 2)");
    compare(f + "local:f#0, local:f#1, local:f#2, local:f#3, local:f(?), local:f(1, ?)");
    compare(f + "1 => local:f() => local:f(2), (1, 2) =!> local:f(2, 3)");
    compare("declare function f($a_b.c) { 1 }; declare function f($a, $b) { 2 }; f(1), f(1, 2)");
    // recursive functions, functions that follow
    compare("declare function local:f($n) { if($n) then local:g($n - 1) else local:f(1) }; " +
      "declare function local:g($n) { local:f($n) }; local:g(1)");
    // no namespace, built-in functions
    compare("declare function f($x) { $x }; declare function count($a, $b) { $a, $b }; " +
      "f(1), count(1), count(1, 2), fn:count(1), Q{}f(1), true()");
    compare("declare function count($x) { $x }; count(1), fn:count(1), count#1, 1 => count()");
    compare("declare default function namespace 'u'; declare function f() { 1 }; " +
      "declare function count($x) { $x }; f(), count(1), Q{u}f(), fn:count(1)");
    compare("declare namespace p = 'u'; declare function p:f() { 1 }; " +
      "declare function f() { 2 }; p:f(), f(), <a xmlns:p='v' xmlns:q='u'>{ q:f() }</a>, <p:a/>/f");
    // records, types
    compare("declare record local:r(a, b := 1); declare record r(a); local:r(1), local:r(1, 2), " +
      "r(1), local:r#1, 1 => r()");
    compare("declare record local:r(a, %fixed b := 1, c := 2); " +
      "local:r(1, 2), local:r(c := 1, a := 2)");
    compare("declare record x(); x()");
    compare("declare record local:r(a); declare record local:s extends local:r(b); local:s(1, 2)");
    compare("declare record r(a); declare record s extends r(); " +
      "declare function s($a, $b) { 1 }; s(1, 2), s(1)");
    compare("declare type local:t as xs:integer; declare type t as xs:string; " +
      "local:t(1), t(1), 1 => local:t(), local:t#1");
  }

  /** Names of types: the parameter names of function types are ignored. */
  @Test public void types() {
    final SyntaxTree tree = QueryParser.parse(Token.token("declare type t as item(); " +
      "1 instance of fn($a as t, $b as record(c as t)) as t"));
    assertEquals(List.of("t", "t", "t", "t"),
      tree.names().list.stream().map(name -> name.local).toList());
  }

  /** Names of long texts that are no XQuery are resolved in linear time. */
  @Test public void unexpected() {
    for(final char separator : new char[] { ',', ';' }) {
      final String line = "id,name,some text,1,x\n".replace(',', separator);
      final SyntaxTree tree = QueryParser.parse(Token.token(line.repeat(20000)));
      assertTimeout(Duration.ofSeconds(5), tree::names);
    }
  }

  /**
   * Compares the resolved names of a query.
   * @param query query
   * @throws QueryException query exception
   */
  private static void compare(final String query) throws QueryException {
    final byte[] input = SyntaxTree.input(query);
    final InputPositions positions = new InputPositions(input, null);

    // engine: references in closures refer to the first reference to the same variable
    final References refs = new References();
    final QNmMap<TypeDecl> types;
    try(QueryContext qc = new QueryContext(context)) {
      qc.parse(query, null);
      qc.code.main.visit(refs);
      types = qc.code.main.sc.types;
      if(qc.code.ctxValue != null) qc.code.ctxValue.visit(refs);
      for(final StaticFunc func : qc.funcs) func.visit(refs);
      final ArrayList<StaticVar> vars = new ArrayList<>();
      for(final StaticVar var : qc.vars) vars.add(var);
      qc.code.fields.forEach(vars::add);
      for(final StaticVar var : vars) var.visit(refs);
    }

    final TreeMap<String, String> expected = new TreeMap<>(), actual = new TreeMap<>();
    final TreeSet<String> globals = new TreeSet<>();
    for(final SyntaxName name : QueryParser.parse(input).names().list) {
      if(name.kind == Kind.ANNOTATION || name.declares() || !name.variable() && (!name.call() ||
        name.parent.kind == SyntaxKind.RECORD_EXTENDS)) continue;
      // the variables of a catch clause are implicitly declared
      if(name.decl() == null && name.uri.equals(Token.string(QueryText.ERROR_URI))) continue;

      final String key = name + " " + positions.info(name.parent.start, null, null);
      final SyntaxName decl = name.decl();
      String found = decl == null ? null : decl + " " + positions.info((name.variable() ?
        decl.parent : decl.node).start, null, null);
      if(name.variable() && name.global()) {
        // the engine provides no positions for references to global variables
        if(found != null) globals.add(found);
        found = "global";
      }
      actual.put(key, String.valueOf(found));

      String ref = refs.decls.get(key);
      while(refs.decls.containsKey(ref)) ref = refs.decls.get(ref);
      if(ref == null && name.call()) {
        // calls of type constructors are rewritten to casts
        final TypeDecl type = types.get(new QNm(name.local, name.uri));
        if(type != null) ref = name + " " + type.info;
      }
      expected.put(key, ref == null && name.variable() ? "global" : String.valueOf(ref));
    }
    assertEquals(expected, actual, query);
    assertEquals(refs.globals, globals, query);
  }

  /** Collects the references of a parsed query. */
  private static final class References extends ASTVisitor {
    /** Declarations or preceding references, indexed by references. */
    private final HashMap<String, String> decls = new HashMap<>();
    /** Referenced global variables. */
    private final TreeSet<String> globals = new TreeSet<>();

    @Override
    public boolean used(final VarRef ref) {
      final String name = '$' + Token.string(ref.var.name.eqName()) + ' ';
      // skip variables that are created for the reference itself
      final InputInfo info = ref.info(), decl = ref.var.info;
      if(!Objects.equals(info, decl)) decls.put(name + info, name + decl);
      return true;
    }

    @Override
    public boolean staticVar(final StaticVar var) {
      if(!var.field) globals.add('$' + Token.string(var.name.eqName()) + ' ' + var.info);
      return true;
    }

    @Override
    public boolean staticFuncCall(final StaticFuncCall call) {
      final StaticFunc func = call.func();
      if(func == null) return true;
      final String name = Token.string(func.name.eqName()) + ' ';
      decls.put(name + call.info(), name + func.info);
      return true;
    }

    @Override
    public boolean subScope(final Scope scope) {
      return scope.visit(this);
    }

    @Override
    public boolean funcItem(final FuncItem func) {
      return func.visit(this);
    }
  }
}
