package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;

/**
 * Tests for the code {@link Formatter}, driven by the XQuery syntax.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XQueryFormatterTest {
  /** Lines are indented by the nesting depth of their brackets. */
  @Test public void indent() {
    format("declare function local:f() {\nfor $i in 1 to 3\nreturn $i\n};",
           "declare function local:f() {\n  for $i in 1 to 3\n  return $i\n};");
    // wrong indentation is corrected
    format("if(true()) {\n        1\n}", "if(true()) {\n  1\n}");
    format("[\n1,\n[\n2\n]\n]", "[\n  1,\n  [\n    2\n  ]\n]");
    // the bracket of an expression that spans several lines starts a new line
    format("local:f(\n1)", "local:f(\n  1\n)");
    // code without line breaks is left alone
    format("count($x)", "count($x)");
    format("(1, 2)", "(1, 2)");
  }

  /** Lines that continue an expression are indented by one more level. */
  @Test public void continued() {
    format("let $x :=\n1\nreturn $x", "let $x :=\n  1\nreturn $x");
    format("return 1 +\n2", "return 1 +\n  2");
    format("if($x) then\n1\nelse\n2", "if($x) then\n  1\nelse\n  2");
    // an expression that is complete is not continued
    format("let $x := 1\nreturn $x", "let $x := 1\nreturn $x");
    format("let $x := <a/>\nreturn $x", "let $x := <a/>\nreturn $x");
    // reserved words that do not expect an operand
    format("for $x in (1, 2)\norder by $x descending\nreturn $x",
           "for $x in (1, 2)\norder by $x descending\nreturn $x");
    // a line that begins with a binary operator continues the previous one
    format("()\notherwise 0", "()\n  otherwise 0");
    format("$a\nand $b", "$a\n  and $b");
    format("return $a and\n$b", "return $a and\n  $b");
    // ...but operands are aligned with an expression that starts a line
    format("not(\n$a and\n$b or\n$c\n)", "not(\n  $a and\n  $b or\n  $c\n)");
    format("f(\n'a' ||\n'b' ||\n'c'\n)", "f(\n  'a' ||\n  'b' ||\n  'c'\n)");
    format("$a or\n$b and\n$c", "$a or\n$b and\n$c");
    format("$a and (: c :)\n$b", "$a and (: c :)\n$b");
    // ...unless the line starts with another expression
    format("(\nlet $x := $a and\n$b\nreturn $x\n)",
      "(\n  let $x := $a and\n    $b\n  return $x\n)");
    // all operators are considered
    format("$a\neq $b", "$a\n  eq $b");
    for(final String op : new String[] { "is", "is-not", "precedes", "follows", "precedes-or-is",
      "follows-or-is", "-", "<" }) {
      format("$a\n" + op + " $b", "$a\n  " + op + " $b");
      format("$a " + op + "\n$b", "$a " + op + "\n$b");
    }
    format("$a\n/ $b", "$a\n  / $b");
    format("$a /\n$b", "$a /\n  $b");
    format("$a\ncoerce as xs:string", "$a\n  coerce as xs:string");
    format("$a coerce as\nxs:string", "$a coerce as\n  xs:string");
    format("$a\ncontains text 'b'\nftand 'c'", "$a\n  contains text 'b'\n  ftand 'c'");
    format("$a\n?b", "$a\n  ?b");
    format("$a\ntransform with { }", "$a\n  transform with {}");
    // ...even if the operand ends with a string
    format("'a'\n|| 'b'", "'a'\n  || 'b'");
    // ...but names of functions are no operators
    format("$a,\ncontains($b, $c),\ntransform($d)", "$a,\ncontains($b, $c),\ntransform($d)");
    // ...and neither are names of fields and steps, constructors and signed numbers
    format("record(\nfrom as xs:string,\nto as xs:string\n)",
           "record(\n  from as xs:string,\n  to as xs:string\n)");
    format("$a/to,\n<b/>,\n-1,\n/c", "$a/to,\n<b/>,\n-1,\n/c");
    // a non-clause continuation does not break the alignment of a following clause
    format("let $x := ()\notherwise 0\nreturn $x", "let $x := ()\n  otherwise 0\nreturn $x");
    format("let $entries :=\nlet $sec := ()\notherwise 0\nreturn {}\nreturn $entries",
           "let $entries :=\n  let $sec := ()\n    otherwise 0\n  return {}\nreturn $entries");
    // the operators of a chain are aligned with an expression that starts a line
    format("$a\n=> f()\n=!> g()", "$a\n=> f()\n=!> g()");
    format("$a\n! f(.)", "$a\n! f(.)");
    format("$a\n-> f(.)", "$a\n-> f(.)");
    format("f(\n(\n1\n)\n=> g()\n)", "f(\n  (\n    1\n  )\n  => g()\n)");
    // ...but not with a keyword, and their operands are indented
    format("let $a := 1\nreturn $a\n=> f()", "let $a := 1\nreturn $a\n  => f()");
    format("let $a := $b\n=> f()\nreturn $a", "let $a := $b\n  => f()\nreturn $a");
    format("$a !\nf(.)", "$a !\n  f(.)");
    // the parts of update expressions are indented
    format("replace node $a\nwith $b", "replace node $a\n  with $b");
    format("insert node $a\ninto $b,\nrename node $c\nas 'd'",
           "insert node $a\n  into $b,\nrename node $c\n  as 'd'");
    // a line that begins with another operator symbol, update or a predicate is indented
    format("$a\n|| $b", "$a\n  || $b");
    format("$a\nupdate { }", "$a\n  update {}");
    format("$a\n[1]", "$a\n  [1]");
    // a line with comments is indented like the next line of code
    format("return if ($a) { 1 }\n(: c :)\nelse { 2 }",
           "return if ($a) { 1 }\n  (: c :)\n  else { 2 }");
    // conditional branches are aligned with a condition that starts a line
    format("if ($a) { 1 }\nelse if ($b) { 2 }\nelse { 3 }",
           "if ($a) { 1 }\nelse if ($b) { 2 }\nelse { 3 }");
    format("if ($a)\nthen 1\nelse 2", "if ($a)\nthen 1\nelse 2");
    // ...and continue a condition in the middle of a line
    format("let $x := if ($a) then 1\nelse 2\nreturn $x",
           "let $x := if ($a) then 1\n  else 2\nreturn $x");
    format("return if ($a)\nthen 1\nelse 2", "return if ($a)\n  then 1\n  else 2");
    // an alternative that follows a guard is not indented
    format("if ($a) then 1 else\nlet $b := 2\nreturn $b",
           "if ($a) then 1 else\nlet $b := 2\nreturn $b");
    // ...but a conditional expression that is bound to a variable is no guard
    format("let $h := if ($a) then $b else\nerror()\nreturn $h",
           "let $h := if ($a) then $b else\n  error()\nreturn $h");
  }

  /** Conditional branches whose operands start in a new line. */
  @Test public void conditions() {
    // the alternative is aligned with the condition, even if the operand spans lines
    format("if ($a) then\nf(\n1\n)\nelse\ng(\n2\n)",
           "if ($a) then\n  f(\n    1\n  )\nelse\n  g(\n    2\n  )");
    format("if ($a) then\nf(\n1\n)\nelse if ($b) then\n<a>{\n2\n}</a>\nelse\n3",
           "if ($a) then\n  f(\n    1\n  )\nelse if ($b) then\n  <a>{\n    2\n  }</a>\nelse\n  3");
    format("if ($a) then\nlet $b := 1\nreturn $b\nelse\n2",
           "if ($a) then\n  let $b := 1\n  return $b\nelse\n  2");
    // the operands of a condition in a continued line are indented relative to that line
    format("let $x :=\nif ($a) then\n1 +\n2\nelse\n3\nreturn $x",
           "let $x :=\n  if ($a) then\n    1 +\n    2\n  else\n    3\nreturn $x");
    format("switch ($a)\ncase 1 return\nif ($a) then\nf(\n1\n)\nelse\n2\ndefault return 3",
           "switch ($a)\n  case 1 return\n    if ($a) then\n      f(\n        1\n      )\n" +
           "    else\n      2\n  default return 3");
    // the branches of a switch expression are still aligned
    format("switch ($a)\ncase 1 return if ($b) then\n1\nelse\n2\ndefault return 3",
           "switch ($a)\n  case 1 return if ($b) then\n    1\n  else\n    2\n  default return 3");
    // the parts of a clause do not continue the operand of the condition
    format("for $a in $b\norder by\nif ($a) then\n1\nelse\n2\ndescending\nreturn $a",
           "for $a in $b\norder by\n  if ($a) then\n    1\n  else\n    2\n" +
           "    descending\nreturn $a");
    format("for tumbling window $w in\nif ($a) then\n1\nelse\n2\nstart $s when true()\nreturn $w",
           "for tumbling window $w in\n  if ($a) then\n    1\n  else\n    2\n" +
           "  start $s when true()\nreturn $w");
    // an operand in parentheses is continued like any other operand
    format("let $x :=\nif ($a) then\n(\n1\n)\n+ 2\nelse 3\nreturn $x",
           "let $x :=\n  if ($a) then\n    (\n      1\n    )\n    + 2\n  else 3\nreturn $x");
    // branches that span lines
    format("for $a in 1\nreturn\nif ($a) then $c\n=> f()\nelse $c\n=> g()",
           "for $a in 1\nreturn\n  if ($a) then $c\n  => f()\n  else $c\n  => g()");
    format("if ($a)\nthen let $b := 1\nreturn $b\nelse 2",
           "if ($a)\nthen let $b := 1\nreturn $b\nelse 2");
    // conditions that end in a line that starts with a string
    format("if ($a = 'b\nc') then 1\nelse 2", "if ($a = 'b\nc') then 1\nelse 2");
    format("if ($a = 'b\nc')\nthen 1\nelse 2", "if ($a = 'b\nc')\nthen 1\nelse 2");
    // 'else' at the end of the preceding operand
    format("if ($a) then\n1 else if ($b) then\n2 else\n3",
           "if ($a) then\n  1 else if ($b) then\n  2 else\n  3");
    format("let $x :=\nif ($a) then\nf(\n1\n) else\n2\nreturn $x",
           "let $x :=\n  if ($a) then\n    f(\n      1\n    ) else\n    2\nreturn $x");
    format("if ($a) then (\n1\n) else\n2", "if ($a) then (\n  1\n) else\n  2");
    // braces in separate lines
    format("let $x :=\ntry\n{\n1\n}\ncatch *\n{\n2\n}\nreturn $x",
           "let $x :=\n  try\n  {\n    1\n  }\n  catch *\n  {\n    2\n  }\nreturn $x");
    format("let $x :=\nif ($a)\n{\n1\n}\nreturn $x",
           "let $x :=\n  if ($a)\n  {\n    1\n  }\nreturn $x");
    // conditions that span lines
    format("let $a := if ($b and\n$c)\nthen 1\nelse 2\nreturn $a",
           "let $a := if ($b and\n  $c)\n  then 1\n  else 2\nreturn $a");
    // conditions and alternatives in a continued line
    format("{\n'a':\nif ($a)\nthen 1\nelse 2\n}",
           "{\n  'a':\n    if ($a)\n    then 1\n    else 2\n}");
    format("let $a := 1,\n$b := if ($a) then 1\nelse 2\nreturn $b",
           "let $a := 1,\n  $b := if ($a) then 1\n    else 2\nreturn $b");
    // branches in parentheses
    format("let $x :=\nif ($a) then (\n1\n)\nelse (\n2\n)\nreturn $x",
           "let $x :=\n  if ($a) then (\n    1\n  )\n  else (\n    2\n  )\nreturn $x");
  }

  /** The further lines of a comment are moved along with its first line. */
  @Test public void comments() {
    format("f(\n(:\n : a\n   b\n\n :)\n1\n)", "f(\n  (:\n   : a\n     b\n\n   :)\n  1\n)");
    format("f(\n      (:\n       : a\n     b\n       :)\n1\n)",
           "f(\n  (:\n   : a\n b\n   :)\n  1\n)");
    // lines that are indented with other characters are not moved
    format("f(\n    (: a\n\t\tb :)\n1\n)", "f(\n  (: a\n\t\tb :)\n  1\n)");
    // the indentation of strings and XML comments is significant
    format("f(\n(: a\n   b :)\n'c\n d',\n<a><!--\n e\n--></a>\n)",
           "f(\n  (: a\n     b :)\n  'c\n d',\n  <a><!--\n e\n--></a>\n)");
    // comments that follow code are adopted unchanged
    format("let $a := 1 (: b\n c :)\nreturn $a", "let $a := 1 (: b\n c :)\nreturn $a");
    // a comment is aligned with the following code, or indented like this code
    format("let $x :=\n(: a\n   b :) f(1)\nreturn $x",
           "let $x :=\n  (: a\n     b :) f(1)\nreturn $x");
    format("{\n'a':\n\n(: b :)\n1\n}", "{\n  'a':\n\n    (: b :)\n    1\n}");
    // the lines of a comment or string do not affect the indentation of the following code
    format("let $x :=\nlet $y := 1\n(: a\n b :)\nlet $z := 'c\nd'\nreturn $z\nreturn $x",
           "let $x :=\n  let $y := 1\n  (: a\n   b :)\n  let $z := 'c\nd'\n  return $z\nreturn $x");
  }

  /** Values of map entries are indented. */
  @Test public void entries() {
    format("{\n'a':\nf(1),\n'b':\n{\n'c': 2\n},\n'd': 3\n}",
           "{\n  'a':\n    f(1),\n  'b':\n    {\n      'c': 2\n    },\n  'd': 3\n}");
    format("{\n'a':\nlet $x := 1\nreturn $x,\n'b'\n: 2\n}",
           "{\n  'a':\n    let $x := 1\n    return $x,\n  'b'\n    : 2\n}");
    // the operands of a value are indented
    format("{\n'a':\nevery $x in $b satisfies\n$x > 0,\n'c':\n$d\n=> f()\n}",
           "{\n  'a':\n    every $x in $b satisfies\n      $x > 0,\n" +
           "  'c':\n    $d\n    => f()\n}");
    // all lines of a value are aligned
    format("{\n'a':\nlet $x :=\nfor $y in 1\nreturn $y\nreturn $x,\n'b': 3\n}",
           "{\n  'a':\n    let $x :=\n      for $y in 1\n      return $y\n" +
           "    return $x,\n  'b': 3\n}");
    format("{\n'a':\nsome $a in 1\nsatisfies $a,\n'b':\ncopy $c := $x\nmodify ()\nreturn $c\n}",
           "{\n  'a':\n    some $a in 1\n    satisfies $a,\n  'b':\n    copy $c := $x\n" +
           "    modify ()\n    return $c\n}");
  }

  /** Parts of bindings are indented. */
  @Test public void bindings() {
    format("for $s\nat $p\nin (1, 2)\nreturn $s", "for $s\n  at $p\n  in (1, 2)\nreturn $s");
    format("for\n$s in 1,\n$t in 2\nlet $u\nas xs:string\n:= 3\nreturn $s",
           "for\n  $s in 1,\n  $t in 2\nlet $u\n  as xs:string\n  := 3\nreturn $s");
    format("for $s in $a\norder by\n$s\ndescending,\n$t\nreturn $s",
           "for $s in $a\norder by\n  $s\n    descending,\n  $t\nreturn $s");
    format("let\n$a := $x\n=> f(),\n$b := $y\n=> g()\nreturn $a",
           "let\n  $a := $x\n    => f(),\n  $b := $y\n    => g()\nreturn $a");
    format("every\n$x in 1,\n$y in 2\nsatisfies $x", "every\n  $x in 1,\n  $y in 2\nsatisfies $x");
    format("(\nsome $x in 1,\n$y in 2 satisfies $x, 3\n)",
           "(\n  some $x in 1,\n    $y in 2 satisfies $x, 3\n)");
    format("(\nfor $x in 1, $y in 2 return $x, 3\n)",
           "(\n  for $x in 1, $y in 2 return $x, 3\n)");
    format("for $x in 1\nwhile\n$x\nreturn $x", "for $x in 1\nwhile\n  $x\nreturn $x");
    format("let $e := some\n$x in 1\nsatisfies $x\nreturn $e",
           "let $e := some\n  $x in 1\nsatisfies $x\nreturn $e");
  }

  /** The opening brace of a function body is moved to the end of the header. */
  @Test public void braces() {
    format("declare function a:b($c as xs:double) as xs:double*\n{\n1 to 2\n};",
           "declare function a:b($c as xs:double) as xs:double* {\n  1 to 2\n};");
    format("declare function a:b(\n$c,\n$d\n)\n\n{\n1\n};",
           "declare function a:b(\n  $c,\n  $d\n) {\n  1\n};");
    format("declare function a:b()\n{ 1 };", "declare function a:b() { 1 };");
    // the header is wrapped if it gets too long
    final String name = "b".repeat(40), param = "$" + "c".repeat(19);
    format("declare function " + name + "(" + param + ")\n{\n1\n};",
           "declare function " + name + "(\n  " + param + "\n) {\n  1\n};");
    // the body is not affected by the indentation of the header
    format("declare\n%updating function a:b()\n{\n1\n};",
           "declare\n  %updating function a:b() {\n  1\n};");
    // a comment keeps its position
    format("declare function a:b() (: c :)\n{\n1\n};",
           "declare function a:b() (: c :)\n{\n  1\n};");
    format("declare function a:b()\n(: c :)\n{\n1\n};",
           "declare function a:b()\n(: c :)\n{\n  1\n};");
    // other braces keep their lines
    format("fn($a)\n{\n$a\n}", "fn($a)\n{\n  $a\n}");
    format("if ($a)\n{\n1\n}", "if ($a)\n{\n  1\n}");
  }

  /** Branches of switch expressions. */
  @Test public void branches() {
    format("switch ($a)\ncase 1 return 2\ndefault return 3",
           "switch ($a)\n  case 1 return 2\n  default return 3");
    format("let $x := switch ($a)\ncase 1 return 2\ndefault return 3\nreturn $x",
           "let $x := switch ($a)\n  case 1 return 2\n  default return 3\nreturn $x");
    format("typeswitch ($a)\ncase xs:string return 2\ndefault return 3",
           "typeswitch ($a)\n  case xs:string return 2\n  default return 3");
    // the result of a branch that starts in the next line is indented
    format("switch ($a)\ncase 1\nreturn 2\ncase 2 return\nlet $b := 3\nreturn $b\ndefault return 4",
           "switch ($a)\n  case 1\n    return 2\n  case 2 return\n    let $b := 3\n"
           + "    return $b\n  default return 4");
    // a branch may have several cases
    format("switch ($a)\ncase 1\ncase 2\nreturn 3\ndefault return 4",
           "switch ($a)\n  case 1\n  case 2\n    return 3\n  default return 4");
    // a FLWOR expression that starts in the line of a branch
    format("switch ($a)\ncase 1 return let $b := 2\nreturn $b\ndefault return 3",
           "switch ($a)\n  case 1 return let $b := 2\n  return $b\n  default return 3");
    // branches in curly braces are indented by the braces
    format("switch ($a) {\ncase 1 return 2\ndefault return 3\n}",
           "switch ($a) {\n  case 1 return 2\n  default return 3\n}");
    // nested switch expressions
    format("switch ($a)\ncase 1 return (\nswitch ($b)\ncase 2 return 3\ndefault return 4\n)\n" +
           "default return 5",
           "switch ($a)\n  case 1 return (\n    switch ($b)\n      case 2 return 3\n" +
           "      default return 4\n  )\n  default return 5");
  }

  /** Only brackets in code are indented. */
  @Test public void code() {
    // brackets in element content are literal text: indenting them changes the result
    format("<a>(x)</a>", "<a>(x)</a>");
    format("<a>\n  text\n</a>", "<a>\n  text\n</a>");
    // brackets in strings, comments and string constructors are no code either
    format("'('", "'('");
    format("(: ( :)", "(: ( :)");
    format("``[ ( ]``", "``[ ( ]``");
    // enclosed expressions are code, even if they occur in constructors
    format("<a>{\nfor $i in 1 to 3\nreturn $i\n}</a>", "<a>{\n" +
        "  for $i in 1 to 3\n  return $i\n}</a>");
    format("<a b=\"{\n1\n}\"/>", "<a b=\"{\n  1\n}\"/>");
  }

  /** Expressions that exceed the line margin are wrapped. */
  @Test public void wrap() {
    final String string = "'" + "a".repeat(80) + "'";
    format("local:f(" + string + ")", "local:f(\n  " + string + "\n)");
    format("local:function(" + string + ")", "local:function(\n  " + string + "\n)");
    // the arguments of a wrapped expression are placed on separate lines
    format("local:f(" + string + ", 'b')", "local:f(\n  " + string + ",\n  'b'\n)");
    // short expressions are not wrapped
    format("local:f('a')", "local:f('a')");
    format("local:f(\n" + string + ", 'b')", "local:f(\n  " + string + ",\n  'b'\n)");
    // the first expression of a line that is too long is wrapped
    format("declare function local:f($cmd as map(*), $state as map(*), $id as xs:integer) " +
        "as element(event) {\n()\n};",
        "declare function local:f(\n  $cmd as map(*),\n  $state as map(*),\n  $id as xs:integer\n" +
        ") as element(event) {\n  ()\n};");
    // conditions are not wrapped (but their operands are), strings and attribute values are not
    final String a = "'" + "a".repeat(30) + "'", b = "'" + "b".repeat(40) + "'";
    format("if ($a = (" + a + ", " + b + ")) then 1 else 2",
        "if ($a = (\n  " + a + ",\n  " + b + "\n)) then 1 else 2");
    format("`{ $aaaaaaaaaaaaaaaaaaaaaaa } { $bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb } "
        + "{ $cccccccccccc }`",
        "`{ $aaaaaaaaaaaaaaaaaaaaaaa } { $bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb } { $cccccccccccc }`");
    // expressions shorter than a quarter of the margin are not wrapped
    final String c = "$" + "c".repeat(60);
    format("$a ! " + c + " ! $err('short')", "$a ! " + c + " ! $err('short')");
    format("$a ! f(" + c + ") ! $err('short')", "$a ! f(\n  " + c + "\n) ! $err('short')");
    // conditions keep their lines
    format("if ($a and\n$b) then 1 else 2", "if ($a and\n  $b) then 1 else 2");
    format("if (\n$a and $b\n) then 1 else 2", "if (\n  $a and $b\n) then 1 else 2");
    // branches in curly braces: the braces are wrapped
    format("let $n := if ($y < $t) { $y + xs:yearMonthDuration('P1Y') } else { $y + " +
        "xs:dayTimeDuration('P1D') }\nreturn $n",
        "let $n := if ($y < $t) {\n  $y + xs:yearMonthDuration('P1Y')\n} else { $y + " +
        "xs:dayTimeDuration('P1D') }\nreturn $n");
    // inline functions: the body is wrapped, not the parameters
    format("let $show := fn($label, $value) { $label || ': ' || serialize($value, " +
        "{ 'method': 'adaptive' }) }\nreturn $show",
        "let $show := fn($label, $value) {\n  $label || ': ' || serialize($value, " +
        "{ 'method': 'adaptive' })\n}\nreturn $show");
    // without margin, no expression is wrapped
    final String query = "local:f(" + string + ")";
    assertEquals(query,
      SyntaxTest.format(new SyntaxXQuery(), query, 0), query);
  }

  /** Line breaks in nested expressions do not break the enclosing one. */
  @Test public void nested() {
    // the body of a function argument is broken, the argument list is not
    format("local:f($a, fn() {\n1\n})", "local:f($a, fn() {\n  1\n})");
    // a tag is nested as well: its line breaks do not break the argument list
    format("local:f($a, <b x='1'\ny='2'/>)", "local:f($a, <b x='1'\n  y='2'/>)");
    // a line break before the closing bracket separates no operands
    format("local:f($a, $b\n)", "local:f($a, $b\n)");
    format("local:f('a\nb'\n)", "local:f('a\nb'\n)");
    // ...unless the operands span lines
    format("{ 'a': f($b,\n$c)\n}", "{\n  'a': f(\n    $b,\n    $c\n  )\n}");
    format("local:f($a, fn() {\n1\n}\n)", "local:f(\n  $a, fn() {\n    1\n  }\n)");
  }

  /** Clauses of a FLWOR expression are indented alike. */
  @Test public void clauses() {
    format("let $x :=\nfor $i in 1 to 3\nreturn $i\nreturn $x",
           "let $x :=\n  for $i in 1 to 3\n  return $i\nreturn $x");
    // an expression that is opened in a continued line adopts its indentation
    format("let $x :=\nfor $i in 1 to 3\nreturn {\n'a': 1\n}\nreturn $x",
           "let $x :=\n  for $i in 1 to 3\n  return {\n    'a': 1\n  }\nreturn $x");
    // annotations continue a declaration
    format("declare\n%updating\nfunction local:f() {\n()\n};",
           "declare\n  %updating\nfunction local:f() {\n  ()\n};");
    // the condition of a record is indented
    format("declare record a(\nb\n) where\n$c;", "declare record a(\n  b\n) where\n  $c;");
    // further parts of a declaration are indented
    format("declare variable $a as item()\n:= 1;", "declare variable $a as item()\n  := 1;");
    format("declare context item\n:= 1;", "declare context item\n  := 1;");
    format("declare type a\nas item();", "declare type a\n  as item();");
    format("declare record a(b)\nwhere $c;", "declare record a(b)\n  where $c;");
    format("import module 'a'\nat 'b';", "import module 'a'\n  at 'b';");
    // annotations of a field or an inline function continue no declaration
    format("declare record a(\n%fixed b := 1\n);", "declare record a(\n  %fixed b := 1\n);");
    format("1,\n%local:a fn() { 1 }", "1,\n%local:a fn() { 1 }");
    // all kinds of clauses
    format("let $x :=\nfor $i in 1 to 3\nwhile $i < 2\nreturn $i\nreturn $x",
           "let $x :=\n  for $i in 1 to 3\n  while $i < 2\n  return $i\nreturn $x");
    // a FLWOR expression with several clauses in the same line
    format("(\nlet $a := 1 let $b := 2 return $a,\n$c\n)",
           "(\n  let $a := 1 let $b := 2 return $a,\n  $c\n)");
    // an empty line ends a continuation
    format("if ($x) then 1 else\n\n2", "if ($x) then 1 else\n\n2");
    // the conditions of a window clause continue the clause
    format("for tumbling window $w in $r\nstart $s when true()\nend next $n when $n != $s\n" +
        "return $w",
        "for tumbling window $w in $r\n  start $s when true()\n  end next $n when $n != $s\n" +
        "return $w");
    // variable names are no keywords
    format("for $k in $as\nlet $l := $k\nreturn $l", "for $k in $as\nlet $l := $k\nreturn $l");
    // further operands of a clause are indented, and the following clause is still aligned
    format("let $a := {},\n$b := (),\n$c := 1\nreturn $a",
           "let $a := {},\n  $b := (),\n  $c := 1\nreturn $a");
    format("for $a in $b\nwhere some $c in $a,\n$d in $c satisfies $d\nreturn $a",
           "for $a in $b\nwhere some $c in $a,\n  $d in $c satisfies $d\nreturn $a");
    // ...but not the operands that follow the FLWOR expression
    format("for $a in (\n1\n) return $a,\n$b", "for $a in (\n  1\n) return $a,\n$b");
    // the operands of a sequence are not indented
    format("1,\n2", "1,\n2");
  }

  /** Boundary whitespace is indented, all other element content is adopted unchanged. */
  @Test public void markup() {
    format("<a>\n<b>x</b>\n{\n1\n}\n</a>", "<a>\n  <b>x</b>\n  {\n    1\n  }\n</a>");
    // enclosed expressions are not wrapped if their line fits into the margin
    format("<a>\n<b>{ $c }</b>\n" + "<c/>\n".repeat(20) + "</a>",
           "<a>\n  <b>{ $c }</b>\n" + "  <c/>\n".repeat(20) + "</a>");
    // the content of an element is only indented if it starts in the next line
    format("<a>{\n1\n}</a>", "<a>{\n  1\n}</a>");
    // the content of an element in a continued line is indented relative to that line
    format("let $x :=\n<a>\n<b/>\n</a>\nreturn $x",
        "let $x :=\n  <a>\n    <b/>\n  </a>\nreturn $x");
    // text is no boundary whitespace: its indentation is significant
    format("<a>\n  text\n</a>", "<a>\n  text\n</a>");
    format("<a>x\n  <b/>\n</a>", "<a>x\n  <b/>\n</a>");
    // mixed content: the whitespace between the tags is significant as well
    format("<a>\n<b>x</b>\ntext\n{ 1 }\n</a>", "<a>\n<b>x</b>\ntext\n{ 1 }\n</a>");
    // its indentation is the reference for the lines that are nested in it
    format("<a>\ntext\n{\n1\n}\n</a>", "<a>\ntext\n{\n  1\n}\n</a>");
    format("{\n'a':\n<p>text\n      {\nlet $a := 1\nreturn $a\n}\n    </p>\n}",
           "{\n  'a':\n    <p>text\n      {\n        let $a := 1\n        return $a\n" +
           "      }\n    </p>\n}");
    // escaped curly braces are literal text, not enclosed expressions
    format("<a>\n{{ }}\n</a>", "<a>\n{{ }}\n</a>");
    // preserved boundary whitespace is significant
    format("declare boundary-space preserve;\n\n<a>\n    <b/>\n</a>",
           "declare boundary-space preserve;\n\n<a>\n    <b/>\n</a>");
    format("(: declare boundary-space preserve; :)\n<a>\n    <b/>\n</a>",
           "(: declare boundary-space preserve; :)\n<a>\n  <b/>\n</a>");
    // the declaration is also found if it is not the first occurrence of the keyword
    format("(: boundary-space :)\ndeclare boundary-space preserve;\n\n<a>\n    <b/>\n</a>",
           "(: boundary-space :)\ndeclare boundary-space preserve;\n\n<a>\n    <b/>\n</a>");
    // the attributes of a tag are indented, and their whitespace is collapsed (as in XML)
    format("<a\nb=\"1\"\nc=\"2\"/>", "<a\n  b=\"1\"\n  c=\"2\"/>");
    format("<a   b=\"1\"/>", "<a b=\"1\"/>");
    // the content of an element is no continuation of the attributes of its tag
    format("<a b='1'\nc='2'>{\n'x'\n}</a>", "<a b='1'\n  c='2'>{\n  'x'\n}</a>");
    format("<a b='1'\nc='2'>\n{ 'x' }\n</a>", "<a b='1'\n  c='2'>\n  { 'x' }\n</a>");
  }

  /** The lines of a broken list may contain several operands. */
  @Test public void lists() {
    format("local:f($a,\n$b, $c)", "local:f(\n  $a,\n  $b, $c\n)");
    format("[1, 2,\n3, 4]", "[\n  1, 2,\n  3, 4\n]");
    // ...unless they exceed the margin
    final String string = "'" + "a".repeat(50) + "'";
    format("(\n" + string + ", " + string + ", 1\n)",
           "(\n  " + string + ",\n  " + string + ", 1\n)");
    // parameters and record fields are placed on separate lines
    format("declare function a($b,\n$c, $d) {};", "declare function a(\n  $b,\n  $c,\n  $d\n) {};");
    format("fn($a,\n$b, $c) { 1 }", "fn(\n  $a,\n  $b,\n  $c\n) { 1 }");
    format("declare record a(b,\nc, d);", "declare record a(\n  b,\n  c,\n  d\n);");
    format("1 instance of record(a,\nb, c)", "1 instance of record(\n  a,\n  b,\n  c\n)");
    // a FLWOR expression in a single line and names of record fields are no clauses
    format("(\nfor $i in $a return $i,\n$b\n)", "(\n  for $i in $a return $i,\n  $b\n)");
    format("record(\norder as xs:string,\ncount as xs:integer\n)",
           "record(\n  order as xs:string,\n  count as xs:integer\n)");
    // lists that fit into a line are left alone, even in a broken expression
    format("local:f(\n(1, 2), $b)", "local:f(\n  (1, 2), $b\n)");
    // curly braces enclose no lists: their commas may separate let clauses
    format("declare function local:f() {\nlet $a := 1, $b := 2\nreturn $a\n};",
           "declare function local:f() {\n  let $a := 1, $b := 2\n  return $a\n};");
    // the commas of a clause separate its own operands, not those of the enclosing list
    format("(\nlet $a := 1, $b := 2\norder by $a, $b\nreturn $a\n)",
           "(\n  let $a := 1, $b := 2\n  order by $a, $b\n  return $a\n)");
  }

  /** Whitespace is collapsed, commas are followed by a single space. */
  @Test public void spaces() {
    format("let $a := 1   +  2\nreturn   $a", "let $a := 1 + 2\nreturn $a");
    // columns are retained
    final String cols = "declare function a(\n  $b    as item()  := (),\n  $abc  as item()\n) {};";
    format(cols, cols);
    format("let $a   := 1\nlet $abc := 2\nreturn $a", "let $a   := 1\nlet $abc := 2\nreturn $a");
    format("{\n  'a'  : 1,\n  'abc':  2\n}", "{\n  'a'  : 1,\n  'abc':  2\n}");
    // the equals sign of a declaration is enclosed in spaces
    format("module namespace a='a';", "module namespace a = 'a';");
    format("import module namespace a='a' at 'b';\n\na:b()",
           "import module namespace a = 'a' at 'b';\n\na:b()");
    format("import schema namespace a= 'a';\n\n1", "import schema namespace a = 'a';\n\n1");
    format("declare namespace a ='a=b';\n\n<a b='c'/>",
           "declare namespace a = 'a=b';\n\n<a b='c'/>");
    format("declare decimal-format a digit='#' NaN='=';\n\n1",
           "declare decimal-format a digit = '#' NaN = '=';\n\n1");
    format("$a='='", "$a='='");
    format("declare namespace a (: b=c :) = 'd';", "declare namespace a (: b=c :) = 'd';");
    format("local:f(1 ,2)", "local:f(1, 2)");
    // empty brackets are collapsed
    format("local:f( )", "local:f()");
    format("declare function local:f() {  };", "declare function local:f() {};");
    format("[ ]", "[]");
    // the members of an array constructor are enclosed in spaces, predicates are not
    format("[1, [2]]", "[ 1, [ 2 ] ]");
    // the variables of a destructuring binding are not enclosed in spaces
    format("let $[  $a,   $b ] := []\nreturn $a", "let $[$a, $b] := []\nreturn $a");
    format("let $( $a,$b ) := (1, 2)\nreturn $a", "let $($a, $b) := (1, 2)\nreturn $a");
    format("let ${ $a as item() } := {}\nreturn $a", "let ${$a as item()} := {}\nreturn $a");
    format("let $[$a,\n$b] := [1]\nreturn $a", "let $[\n  $a,\n  $b\n] := [ 1 ]\nreturn $a");
    format("$a[1]", "$a[1]");
    format("$a[ 1 ]", "$a[ 1 ]");
    format("*:group[1], <a/>[1], text[1]", "*:group[1], <a/>[1], text[1]");
    // the content of elements is preserved
    format("2 * <a>1   2</a>", "2 * <a>1   2</a>");
    // colons are no separators
    format("map { 'a': 1 }", "map { 'a': 1 }");
    format("$x/child::node()", "$x/child::node()");
    // whitespace in strings, comments and element content is untouched
    format("'a  b'", "'a  b'");
    format("(:  c  :)", "(:  c  :)");
    format("<a>x  y</a>", "<a>x  y</a>");
  }

  /** Empty lines and trailing whitespace. */
  @Test public void whitespace() {
    format("1   \n2", "1\n2");
    // a single empty line is retained
    format("1\n\n\n2", "1\n\n2");
    // an indentation of the first line is adopted by all lines (selected text is formatted)
    format("  (\n1\n)", "  (\n    1\n  )");
  }

  /** The prolog of a main module is followed by an empty line. */
  @Test public void prolog() {
    format("declare namespace a = 'a';\n1", "declare namespace a = 'a';\n\n1");
    format("declare namespace a = 'a';\n\n\n1", "declare namespace a = 'a';\n\n1");
    format("declare variable $a := 1;\ndeclare variable $b := 2;\n$a",
           "declare variable $a := 1;\ndeclare variable $b := 2;\n\n$a");
    // ...unless the body starts in the same line
    format("declare namespace a = 'a'; 1", "declare namespace a = 'a'; 1");
    // comments belong to the body, unless they are followed by an empty line
    format("declare namespace a = 'a';\n(: b :)\n1", "declare namespace a = 'a';\n\n(: b :)\n1");
    format("declare namespace a = 'a'; (: b :)\n1", "declare namespace a = 'a'; (: b :)\n\n1");
    format("declare namespace a = 'a';\n(: b :)\n\n1", "declare namespace a = 'a';\n(: b :)\n\n1");
    final String nested = "declare namespace a = 'a';\n(: b (: c :) d :)\n\n1";
    format(nested, nested);
    // no prolog, library modules
    format(";\n1", ";\n\n1");
    format("xquery version '4.0';\n1", "xquery version '4.0';\n1");
    format("module namespace a = 'a';\ndeclare variable $a:a := 1;",
           "module namespace a = 'a';\ndeclare variable $a:a := 1;");
  }

  /** Brackets without counterpart. */
  @Test public void unbalanced() {
    format("{", "{");
    format("}", "}");
    format("(1", "(1");
  }

  /**
   * Compares a formatted query with the expected result, and checks that formatting is idempotent.
   * @param query query string
   * @param expected expected result
   */
  private static void format(final String query, final String expected) {
    SyntaxTest.format(new SyntaxXQuery(), query, expected);
  }
}
