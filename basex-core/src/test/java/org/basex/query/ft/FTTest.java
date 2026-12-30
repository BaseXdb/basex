package org.basex.query.ft;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.io.*;
import org.basex.query.func.*;
import org.basex.query.util.ft.thesaurus.*;
import org.basex.query.value.node.*;
import org.basex.util.*;
import org.basex.util.ft.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;

/**
 * Full-text queries. Node results are checked via their {@code pre} values. The queries are run
 * against a full-text indexed database; {@link FTSeqTest} re-runs them without an index.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class FTTest extends SandboxTest {
  /** Test document. */
  static final String DOC = """
    <fttest>
      <co>
         <w>xml in the first sentence. second sentence.
    third sentence. fourth sentence. fifth sentence.</w>
         <w>XML xml XmL</w>
         <w>we have xml databases</w>
         <w>XML DATABASES</w>
         <w>XML &amp; Databases</w>
      </co>
      <wc>
         <w>hello</w>
      </wc>
      <sc>
         <s>diät-joghurt</s>
         <s>diat-joghurt</s>
      </sc>
      <at><b>B</b>ad one</at>
      <fti>adfas wordt. ook wel eens</fti>
      <fti>wordt ook wel een s</fti>
      <fti>adfad. wordt
    ook wel.eens a</fti>
      <fti>adfad wordt. ook
    wel een s adf</fti>
      <fti>adfad wordt ook. wel een s</fti>
      <atr key='value'/>
      <w>the fifth sentence. fourth sentence.
    third sentence. second sentence. first sentence.</w>
      <wld/>
      <wld>yeah</wld>
      <mix>A<sub/>B</mix>
      <mix>B<sub/>A</mix>
      <order>A B A</order>
    </fttest>""";

  /**
   * Creates the test database.
   * @param ftindex full-text index flag
   */
  static void createDB(final boolean ftindex) {
    set(MainOptions.STRIPWS, true);
    set(MainOptions.FTINDEX, ftindex);
    execute(new CreateDB(NAME, DOC));
    set(MainOptions.FTINDEX, false);
    set(MainOptions.STRIPWS, false);
  }

  /** Creates a full-text indexed database. */
  @BeforeAll public static void beforeClass() {
    createDB(true);
  }

  /** Drops the test database. */
  @AfterAll public static void afterClass() {
    execute(new DropDB(NAME));
  }

  /** Simple contains-text expressions. */
  @Test public void simple() {
    query("'a' contains text 'a'", true);
    query("'a b' contains text 'b'", true);
    query("'abc' contains text 'b'", false);
    pre("//b['true' contains text 'true']", 22);
    query("//@key contains text 'value'", true);
    query("//@key[. contains text 'value']/string()", "value");
    query("//@key contains text 'values'", false);
    query("number('100') + 23 contains text '123'", true);
    query("true() contains text 'true'", true);
    query("false() contains text 'false'", true);
    query("'text' contains text ''", false);
    // excludes are only kept within the distance of an include
    query("'t' contains text ftnot { 't' } distance at most 0 words", true);
    query("'a' contains text ftnot 'b' distance at most 1 words", true);
  }

  /** Full-text on nodes. */
  @Test public void ft() {
    pre("//w[text() contains text 'HELLO']", 14);
    pre("//w[text() contains text 'hello']", 14);
    pre("//w[text() contains text '    hello!...   ']", 14);
    pre("//w[  text  (   )  contains text  '  anarmophism  '  ]  ");
    pre("//w[text() contains text 'db']");
    pre("//mix[text() contains text 'A']", 42, 46);
    pre("//w[text() contains text 'hello']['A' contains text 'A']", 14);
    pre("//w[text() contains text 'hello']['X' contains text 'X' using fuzzy]", 14);
    pre("//w[text() = 'hello' and 'X' contains text 'X']", 14);
    pre("//w[text() = 'hello' and text() contains text 'hello']", 14);
    pre("//wld[text() contains text '']");
    pre("//wld[text() contains text ' ']");
    pre("//*[text() contains text 'yeah']", 40);
  }

  /** Predicates. */
  @Test public void preds() {
    pre("//w[text() contains text 'xml'][text() contains text 'Databases']", 7, 9, 11);
    pre("//fttest[co/w contains text 'xml'][w contains text 'fifth']/atr", 35);
    pre("//fttest[*/text() contains text 'ook'][*/text() contains text 'een']", 1);
    pre("*[*/text() contains text 'ook'][*/text() contains text 'een']", 1);
    pre("//*[text() contains text 'have'][text() contains text 'xml']", 7);
    pre("//*[*/text() contains text 'hello'][*/text() = 'hello']", 13);
    pre("//w[text()[. contains text 'have xml'] contains text 'Databases']", 7);
    pre("/descendant::w[text() contains text 'xml'][2]", 5);
    pre("//w[text() contains text 'xml'][1]", 3);
    pre("//w[text() contains text 'xml'][2]", 5);
    pre("//wc/w[text() contains text 'hello']", 14);
    pre("//mix[text()[1] contains text 'B']", 46);
  }

  /** and/or. */
  @Test public void andOr() {
    pre("//w[text() contains text 'xml' and text() contains text 'databases']", 7, 9, 11);
    pre("//*[*/text() contains text 'have' and */text() contains text 'first']", 2);
    pre("//fti[text() contains text 'eens' or text() contains text 'a']", 25, 29);
    pre("//fti[text() contains text 'eens' and text() contains text 'ook' or "
        + "text() contains text 'a']", 25, 29);
    pre("//fti[text() contains text 'ook' and text() contains text 'eens' or "
        + "text() contains text 'a']", 25, 29);
    pre("//fti[text() contains text 'adf s' or text() contains text 's adf']", 31);
    pre("//fti[contains(text(), 'adf') and text() contains text 'adf']", 31);
    pre("//*[text() contains text 'sentence' and text() contains text 'xml']", 3);
    pre("//mix[text() contains text 'A'][text() contains text 'B']", 42, 46);
  }

  /** Phrases. */
  @Test public void phrase() {
    pre("//w[text() contains text 'xml databases']", 7, 9, 11);
    pre("//w[text() contains text 'xml &amp; databases']", 7, 9, 11);
    pre("//w[text() contains text 'xml :) databases :|']", 7, 9, 11);
    pre("//w[text() contains text 'xml db']");
    pre("/fttest/fti[text() contains text 'wordt ook wel eens']", 25, 29);
  }

  /** Diacritics. */
  @Test public void diacritics() {
    pre("//s[text() contains text 'diat']", 17, 19);
    pre("//s[text() contains text 'diät joghurt' using diacritics insensitive]", 17, 19);
    pre("//s[text() contains text 'diät joghurt' using diacritics sensitive]", 17);
    query("'éé' contains text 'ee' using diacritics insensitive", true);
  }

  /** Case options. */
  @Test public void caseOption() {
    pre("/fttest/co/w[text() contains text 'xml']", 3, 5, 7, 9, 11);
    pre("/fttest/co/w[text() contains text 'xml' using case insensitive]", 3, 5, 7, 9, 11);
    pre("/fttest/co/w[text() contains text 'XML Databases' using case sensitive]", 11);
    pre("/fttest/co/w[text() contains text 'xml databases' using uppercase]", 9);
    pre("/fttest/co/w[text() contains text 'XML' using lowercase]", 3, 5, 7);
    pre("/fttest/co/w[text() contains text 'xml' using uppercase]", 5, 9, 11);
    pre("/fttest/co/w[text() contains text 'XML DATABASES' using lowercase]", 7);
  }

  /** Wildcards on nodes. */
  @Test public void wildCard() {
    pre("/fttest/wc/w[text() contains text '.ello' using wildcards]", 14);
    pre("/fttest/wc/w[text() contains text 'hell.' using wildcards]", 14);
    pre("/fttest/wc/w[text() contains text '.+llo' using wildcards]", 14);
    pre("/fttest/wc/w[text() contains text 'hell.+' using wildcards]", 14);
    pre("/fttest/wc/w[text() contains text '.*llo' using wildcards]", 14);
    pre("/fttest/wc/w[text() contains text 'hel.*' using wildcards]", 14);
    pre("/fttest/wc/w[text() contains text '.*' using wildcards]", 14);
    pre("/fttest/wc/w[text() contains text '.+' using wildcards]", 14);
    pre("/fttest/co/w[text() contains text 'X.+' using wildcards using case sensitive]",
        5, 9, 11);
    pre("/fttest/co/w[text() contains text 'x.+' using wildcards using uppercase]", 5, 9, 11);
    pre("/fttest/wld[text() contains text '.*' using wildcards]", 40);
    pre("/fttest/wld[text() contains text '.+' using wildcards]", 40);
    pre("//w[text() contains text 'he.{1,2}o' using wildcards]", 14);
    pre("//w[text() contains text 'h.+ll.+' using wildcards]", 14);
    pre("//w[text() contains text 'h.\\llo' using wildcards]", 14);
  }

  /** Match options are not applied to embedded contains text expressions. */
  @Test public void embeddedOptions() {
    query("'a' contains text { if('a' contains text 'A') then 'a' else 'z' } "
        + "using case sensitive", true);
    query("declare function local:f() { 'a' contains text 'A' }; "
        + "'a' contains text { if(local:f()) then 'a' else 'z' } using case sensitive", true);
    query("'A' contains text ('z' ftor { if('a' contains text 'a') then 'A' else 'z' } "
        + "using uppercase)", true);
  }

  /** Options of different databases are not shared by copies of an expression. */
  @Test public void databaseOptions() {
    final String db1 = NAME + "stem", db2 = NAME + "nostem";
    query(_DB_CREATE.args(db1, " <x>house</x>", "x.xml",
        " { 'ftindex': true(), 'stemming': true() }"));
    query(_DB_CREATE.args(db2, " <x>house</x>", "x.xml", " { 'ftindex': true() }"));
    query("declare %basex:inline function local:f($db) { "
        + "count(db:get($db)//text()[. contains text 'houses']) }; "
        + "local:f('" + db1 + "'), local:f('" + db2 + "')", "1\n0");
    query(_DB_DROP.args(db1));
    query(_DB_DROP.args(db2));
  }

  /** Wildcards: index entries with multi-byte characters. */
  @Test public void wildCardMultiByte() {
    final String db = NAME + "wc", doc = " <x><a>миры</a><a>abcdefg</a></x>";
    query(_DB_CREATE.args(db, doc, "x.xml", " { 'ftindex': true() }"));
    query("count(" + _DB_GET.args(db) + "//a[text() contains text 'мир.' using wildcards])", 1);
    query(_DB_CREATE.args(db, doc, "x.xml", " { 'ftindex': true(), 'diacritics': true() }"));
    query("count(" + _DB_GET.args(db) + "//a[text() contains text 'a.{5,6}' "
        + "using wildcards using diacritics sensitive])", 1);
    query(_DB_DROP.args(db));
  }

  /** Wildcards on strings, including parse errors. */
  @Test public void wildCardBoolean() {
    query("'a' contains text 'a.+' using wildcards", false);
    query("'aa' contains text 'a.+' using wildcards", true);
    query("'aaaa' contains text 'a.+' using wildcards", true);
    query("'a' contains text 'a.*' using wildcards", true);
    query("'aaaaaa' contains text 'a.*' using wildcards", true);
    query("'a' contains text 'a.' using wildcards", false);
    query("'aa' contains text 'a.' using wildcards", true);
    query("'a' contains text 'a.{0,1}' using wildcards", true);
    query("'aa' contains text 'a.{0,1}' using wildcards", true);
    // parsing tests: should throw exception
    error("'aa' contains text 'a.{0, 1}' using wildcards", FTWILDCARD_X);
    error("'a' contains text 'a.{-1,1}' using wildcards", FTWILDCARD_X);
    error("'a' contains text 'a.{1}' using wildcards", FTWILDCARD_X);
    error("'a' contains text 'a.{1-5}' using wildcards", FTWILDCARD_X);
    query("'hi' contains text '\\h\\i' using wildcards", true);
    // #660: combination of FTAnyAllOption and wildcards
    query("'a' contains text '.*' all words using wildcards", true);
  }

  /** Fuzzy search. */
  @Test public void fuzzy() {
    pre("//*[text() contains text 'Database' using fuzzy]", 7, 9, 11);
    pre("//*[text() contains text 'Databaze' using fuzzy]", 7, 9, 11);
    pre("//*[text() contains text 'Databasing' using fuzzy]");
    query("'abc' contains text 'xyz' using fuzzy 4294967296 errors", true);
    // no errors: exact matches
    pre("//*[text() contains text 'Databaze' using fuzzy 0 errors]");
    pre("//*[text() contains text 'Databases' using fuzzy 0 errors]", 7, 9, 11);
    query("'house' contains text 'mouse' using fuzzy 0 errors", false);
    query("'house' contains text 'house' using fuzzy 0 errors", true);
  }

  /** Any/all options. */
  @Test public void anyAllOption() {
    pre("/fttest/co/w[text() contains text 'xml' any]", 3, 5, 7, 9, 11);
    pre("/fttest/co/w[text() contains text 'xml' all]", 3, 5, 7, 9, 11);
    pre("/fttest/co/w[text() contains text 'xml' any word]", 3, 5, 7, 9, 11);
    pre("/fttest/co/w[text() contains text 'xml' all words]", 3, 5, 7, 9, 11);
    pre("/fttest/co/w[text() contains text 'xml' phrase]", 3, 5, 7, 9, 11);
    query("'text' contains text { '' } any", false);
    query("'text' contains text { '' } all", false);
    query("'text' contains text { '' } all words", false);
    query("'text' contains text { '' } any word", false);
    query("'text' contains text { '' } phrase", false);
    query("'red balloon' contains text { 'red', '', 'balloon' } any", true);
    query("'red balloon' contains text { 'red', '', 'balloon' } all", false);
    query("'red balloon' contains text { 'red', '', 'balloon' } all words", true);
    query("'red balloon' contains text { 'red', '', 'balloon' } any word", true);
    query("'red balloon' contains text { 'red', '', 'balloon' } phrase", true);
  }

  /** Occurrence counts. */
  @Test public void times() {
    pre("//w[text() contains text 'DaTaBaSeS' occurs exactly 1 times]", 7, 9, 11);
    pre("//w[text() contains text 'XmL' occurs exactly 3 times]", 5);
    pre("//w[text() contains text 'xml' occurs exactly 0 times]", 14, 37);
    pre("//w[text() contains text 'xml' occurs at least 3 times]", 5);
    pre("//w[text() contains text 'XmL' occurs at most 2 times]", 3, 7, 9, 11, 14, 37);
    pre("//w[text() contains text 'XmL' occurs from 0 to 1 times]", 3, 7, 9, 11, 14, 37);
    pre("//w[text() contains text 'xml xml' occurs at least 2 times]", 5);
    pre("//w[text() contains text 'xml xml' occurs at least 4 times]");
  }

  /** Any/all with occurrence counts. */
  @Test public void anyAllTimes() {
    query("'a a a' contains text 'a a' occurs exactly 2 times", true);
    query("'a a a' contains text 'a a' any occurs exactly 2 times", true);
    query("'a a a' contains text 'a a' any word occurs exactly 3 times", true);
    query("'a a a' contains text 'a a' all occurs exactly 2 times", true);
    query("'a a a' contains text 'a a' all words occurs exactly 3 times", true);
    query("'a a a' contains text 'a a' phrase occurs exactly 2 times", true);
    query("'a b c' contains text '.' occurs exactly 3 times using wildcards", true);
    query("'a b c' contains text '. .' occurs exactly 2 times using wildcards", true);
    // all: the number of matches is the product of the occurrences
    query("'a a b' contains text 'a b' all words occurs exactly 2 times", true);
    query("'a c b' contains text 'a b' all words occurs exactly 2 times", false);
    query("'a a b b' contains text { 'a', 'b' } all occurs exactly 4 times", true);
    query("'a a b' contains text { 'a', 'b' } any occurs exactly 3 times", true);
  }

  /** ftand/ftor. */
  @Test public void ftAndOr() {
    pre("//w[text() contains text 'XmL' ftand 'Databases']", 7, 9, 11);
    pre("//w[text() contains text 'databases' ftor 'hello']", 7, 9, 11, 14);
    pre("//w[text() contains text 'HELLO' ftand 'hello']", 14);
    pre("//w[text() contains text 'xml' ftand 'databases' ftor 'hello' ]", 7, 9, 11, 14);
    pre("//w[text() contains text 'databases' ftand ('xml' ftor 'hello')]", 7, 9, 11);
    pre("//fti[text() contains text 'adfad' ftand 'wordt' ftand 'ook' "
        + "ftand 'wel' ftand 'een' ftand 's']", 31, 33);
    pre("//*[text() contains text 'databases' ftand 'db']");
    pre("//*[text() contains text 'hola' ftor 'hello']", 14);
    pre("//*[text() contains text 'hola' ftand 'hello']");
    pre("//w[text() contains text 'HELLO' ftand ('hello' using stemming)]", 14);
    pre("//w[text() contains text 'HELLO' ftand ('hello') using stemming]", 14);
  }

  /** Stemming. */
  @Test public void stemming() {
    pre("//w[text() contains text 'xml database' using stemming]", 7, 9, 11);
    pre("//w[text() contains text 'xml database' using no stemming]");
    pre("//w[text() contains text 'xml' ftand 'databasing' using stemming "
        + "using language 'en']", 7, 9, 11);
    pre("//w[text() contains text 'hello' ftor 'database' using stemming]", 7, 9, 11, 14);
    pre("//w[text() contains text ftnot 'database' using stemming]", 3, 5, 14, 37);
    query("'base' contains text 'bases' using stemming", true);
    query("'bases' contains text ('base') using stemming", true);
    query("'base' contains text ('bases') using stemming", true);
    query("'base' contains text ('bases' using stemming) using no stemming", true);
    query("'книга' contains text 'книги'"
        + " using stemming using language 'Russian'", true);
    query("'de' contains text 'de' using stemming using language 'pt'", true);
    query("'mice' contains text 'mouse' using stemming", true);
    query("'symposia' contains text 'symposium' using stemming", true);
    query("'men' contains text 'man' using stemming", true);
    query("'adverse' contains text 'adverse' all words using stemming", true);
    query("'adverse' contains text 'adverse' any word using stemming", true);
    query("'fox' contains text 'fox' any word using stemming", true);
  }

  /** Language option. */
  @Test public void language() {
    pre("//*[text() contains text 'hello' using language 'en']", 14);
    pre("//*[text() contains text 'hello' using language 'de']", 14);
    error("//*[text() contains text 'hello' using language 'jp']", FTNOTOK_X);
  }

  /** Stop words. */
  @Test public void stopWords() {
    pre("//*[text() contains text 'and databases' using stop words ('xml', 'and')]", 7, 9, 11);
    pre("//*[text() contains text 'we use xml' using stop words ('use')]", 7);
    // stop words at the start or end of a phrase
    pre("//*[text() contains text 'and have xml' using stop words ('and')]", 7);
    pre("//*[text() contains text 'and we have' using stop words ('and')]");
    pre("//*[text() contains text 'xml databases and' using stop words ('and')]");
    // a stop word matches any token
    pre("//wc/w[text() contains text 'hello' using stop words ('hello')]", 14);
    // stop words are normalized like query tokens
    query("'x q y' contains text 'x The y' using stop words ('The')", true);
    query("'x q y' contains text 'x the y' using stop words ('THE')", true);
    query("'x q y' contains text 'x thé y' using stop words ('the')", true);
    query("'x q y' contains text 'x The y' using stop words ('the') using case sensitive", false);
  }

  /**
   * Stop word files: read when the query is compiled.
   * @throws IOException I/O exception
   */
  @Test public void stopWordFiles() throws IOException {
    final IOFile file = new IOFile(sandbox(), "stopwords.txt");
    file.write("x y");
    final String path = file.path();
    // literals and files are applied in their order
    query("'a q b' contains text 'x q' using stop words ('a') union at '" + path +
        "' except ('x')", false);
    query("'a q b' contains text 'q y' using stop words ('a') union at '" + path +
        "' except ('x')", true);
    // files of unused expressions are not read
    query("if (random:double() > 1) then 'a' contains text 'b' "
        + "using stop words at 'unknown.txt' else 'unused'", "unused");
    error("'a' contains text 'b' using stop words at 'unknown.txt'", NOSTOPFILE_X);
  }

  /** Atomization. */
  @Test public void atomization() {
    pre("//at[. contains text 'bad one']", 21);
    pre("//atr[@key contains text 'value']", 35);
    // arrays are atomized, no matter if they are known at compile time
    query("[ 'x', 'a' ] contains text 'a'", true);
    query("(if(random:double() < 2) then [ 'x', 'a' ] else 1) contains text 'a'", true);
    query("(if(random:double() < 2) then [ 'x', [ 'a' ] ] else 1) contains text 'b'", false);
  }

  /** Ordered selection. */
  @Test public void ordered() {
    pre("//w[. contains text 'databases' ordered]", 7, 9, 11);
    pre("//w[. contains text 'xml' ftand 'databases' ordered]", 7, 9, 11);
    pre("//w[. contains text 'databases' ftand 'xml' ordered]");
    query("'A B' contains text ('A' ftand 'B' ordered)", true);
    query("'A B' contains text ('A' ftand 'B') ftor ('C' ftand 'D') ordered", true);
    query("'C D' contains text ('A' ftand 'B') ftor ('C' ftand 'D') ordered", true);
    query("'A B C D' contains text ('B' ftand 'A' ordered) ftor "
        + "('C' ftand 'D' ordered) ordered", true);
    // excludes out of order are ignored
    query("'B A' contains text ('A' ftand ftnot 'B') ordered", true);
    query("'A B' contains text ('A' ftand ftnot 'B') ordered", false);
    query("'B' contains text (ftnot 'A') ordered", true);
    // includes at the same position
    query("'A' contains text ('A' ftand 'A') ordered", true);
    query("'A B' contains text 'B' ftor 'A' ordered", true);
    query("'A B' contains text ('B' ftor 'A') ordered", true);
    query("'A B C' contains text ('A' ftor 'C') ftand 'B' ordered", true);
    query("//order contains text { 'A', 'B' } all ordered", true);
    query("//order contains text { 'B', 'A' } all ordered", true);
    query("//order contains text 'A B' all words ordered", true);
    query("//order contains text 'B A' all words ordered", true);
    query("'a b c b' contains text 'a b c' all words ordered", true);
  }

  /** Distance. */
  @Test public void distance() {
    pre("//w[text() contains text 'the' ftand 'fourth' distance exactly 2 sentences]", 3);
    pre("//w[. contains text 'first' ftand 'second' ftand 'third' distance exactly 1 words]",
        3, 37);
    pre("//w[. contains text 'first sentence' ftand 'third sentence' "
        + "distance exactly 2 words]", 3, 37);
    pre("//w[. contains text 'the first sentence' ftand 'third sentence' "
        + "distance exactly 2 words]", 3);
    pre("//w[. contains text 'sentence' ftand 'the' distance exactly 1 words]", 3, 37);
    pre("//w[. contains text ('second' ftand 'third' window 3 words) "
        + "ftand 'sentence' distance exactly 0 words]", 3, 37);
    pre("//w[text() contains text ('second' ftand 'third' window 3 words) "
        + "ftand 'sentence' distance exactly 0 words ordered]", 3, 37);
    pre("//w[. contains text 'third' ftand 'second' "
        + " ftand 'first' distance exactly 1 words ordered]", 37);
    pre("//w[. contains text 'first' ftand 'second' "
        + " ftand 'third' distance exactly 1 words ordered]", 3);
    query("'a b' contains text 'a' ftand ('b') distance exactly 0 words", true);
    query("'a b' contains text ('a') ftand ('b') entire content", true);

    // distance within the same sentence is -1
    query("'a b c' contains text 'a' ftand 'c' distance at most 0 sentences", true);
    query("'a b c' contains text 'a' ftand 'c' distance exactly 0 sentences", false);
    query("'a b c' contains text 'a' ftand 'c' distance at most 9223372036854775807 sentences",
        true);
    query("'a b c' contains text 'a' ftand 'c' distance at least 4294967297 words", false);
    query("'a b c' contains text 'a' ftand 'c' distance exactly 9223372036854775807 words", false);

    // excludes outside the distance range are ignored
    query("'a b x x x c' contains text ('a' ftand 'b' ftand ftnot 'c') "
        + "distance at most 0 words", true);
    query("'a b c' contains text ('a' ftand 'b' ftand ftnot 'c') distance at most 0 words", false);
    // includes with gaps do not cover the entire content
    query("'a b c' contains text ('a' ftand 'c') distance at most 1 words entire content", false);
    query("'a b' contains text ('a' ftand 'b') distance at most 1 words entire content", true);

    // filters with different ranges must not be merged
    query("let $t := 'a b a c' for $f in (fn() { $t contains text 'a' ftand 'c' "
        + "distance at least 5 words }, fn() { $t contains text 'a' ftand 'c' "
        + "distance at least 1 words }) return $f()", "false\ntrue");
    query("let $t := 'a b c' for $f in (fn() { $t contains text 'a' ftand 'c' window 2 words },"
        + "fn() { $t contains text 'a' ftand 'c' window 3 words }) return $f()", "false\ntrue");
    query("let $t := 'a b' for $f in (fn() { $t contains text 'b' at start },"
        + "fn() { $t contains text 'b' at end }) return $f()", "false\ntrue");
  }

  /** Window. */
  @Test public void window() {
    pre("//w[. contains text 'second' ftand 'fifth' window 7 words]", 3, 37);
    pre("//w[. contains text 'second sentence' ftand 'fifth sentence' "
        + "window 8 words]", 3, 37);
    pre("//w[. contains text 'third' ftand 'second' ftand 'fifth' window 7 words]", 3, 37);
    pre("//w[. contains text 'fifth' ftand 'third' "
        + "ftand 'second' ordered window 7 words]", 37);
    pre("//w[. contains text 'fifth' ftand 'third' "
        + "ftand 'second' window 7 words ordered]", 37);
    query("'a b b' contains text 'a b' all words window 2 words", true);
    query("'b a b' contains text 'a b' all words window 2 words", true);
    query("'a b a b' contains text 'a b' all words window 2 words", true);
    query("'a a b' contains text 'a b' all words window 2 words", true);
    query("'a b' contains text 'a b' all words window 9223372036854775807 words", true);
    query("'a b' contains text 'a b' all words window 4294967297 words", true);
    query("'a b b' contains text 'a b' all words window 1 words", false);
    query("'a b' contains text 'a' ftand 'b' window 0 words", false);
    query("'a b' contains text 'a' ftand 'b' window -4294967295 words", false);
    // excludes inside every window
    query("'a c b' contains text ('a' ftand 'b' ftand ftnot 'c') window 3 words", false);
    // adjacent phrases cover the entire content
    query("'a b c d' contains text ('a b' ftand 'c d') window 4 words entire content", true);
    query("'a single event during the custodial history of a manuscript or other object.'"
        + " contains text 'custodial history of a manuscript' all words window 5 words", true);
  }

  /** Scope. */
  @Test public void scope() {
    pre("//fti[. contains text 'wordt ook' same sentence]", 27, 29, 33);
    pre("//fti[text() contains text 'wordt' ftand 'ook' same sentence]", 27, 29, 33);
    pre("//fti[. contains text 'wordt' ftand 'ook' different sentence]", 25, 31);
    pre("//fti[. contains text 'ook' ftand 'wel' same paragraph]", 25, 27, 29, 33);
    pre("//fti[. contains text 'ook' ftand 'wel' different paragraph]", 31);
    query("'a. a b' contains text ('a' ftand 'b') different sentence", true);
    query("'a b. a b' contains text 'a b' all words same sentence", true);
    query("'a b. a b' contains text 'a b' all words different sentence", true);
    query("'a x. y b' contains text 'a b' all words same sentence", false);
    // excludes in other units are ignored
    query("'a. b' contains text ('a' ftand ftnot 'b') same sentence", true);
    query("'a b' contains text ('a' ftand ftnot 'b') same sentence", false);
    query("'b' contains text (ftnot 'a') same sentence", true);
    query("'a. b' contains text (ftnot 'a. b') same sentence", true);
    query("'a. b. c' contains text ('a' ftand 'b' ftand ftnot 'c') different sentence", false);
    query("'a. b c' contains text ('a' ftand 'b' ftand ftnot 'c') different sentence", true);
    // includes spanning several units
    query("'b a. c' contains text ('a. c' ftand 'b') different sentence", true);
  }

  /** Content position. */
  @Test public void content() {
    pre("//w[text() contains text 'xml' at start]", 3, 5, 9, 11);
    pre("//w[. contains text 'databases' at start]");
    pre("//w[. contains text 'xml databases' at start]", 9, 11);
    pre("//w[. contains text 'xml' ftand 'databases' ordered at start]", 9, 11);
    pre("//w[. contains text 'databases' at end]", 7, 9, 11);
    pre("//w[. contains text 'xml databases' at end]", 7, 9, 11);
    pre("//w[. contains text 'xml' ftand 'databases' at end]", 7, 9, 11);
    pre("//w[. contains text 'have xml' at end]");
    pre("//w[text() contains text 'hello' entire content]", 14);
    pre("//w[. contains text 'xml databases' entire content]", 9, 11);
    query("'a b c d' contains text 'a' ftand 'b' ftand 'c' ftand 'd' entire content", true);
    query("'a b c d' contains text 'd' ftand 'c' ftand 'b' ftand 'a' entire content", true);
    query("'a b c d' contains text 'a' ftand 'b' ftand 'c' ftand 'd' entire content ordered",
        true);
    query("'a b c d' contains text 'd' ftand 'c' ftand 'b' ftand 'a' entire content ordered",
        false);
    query("'a b c d' contains text 'a' ftand 'b' at start", true);
    query("'a b c d' contains text 'a' ftand 'b' at start ordered", true);
    query("'a b c d' contains text 'b' ftand 'a' at start", true);
    query("'a b c d' contains text 'b' ftand 'a' at start ordered", false);
    query("'a b c d' contains text 'c' ftand 'd' at end", true);
    query("'a b c d' contains text 'c' ftand 'd' at end ordered", true);
    query("'a b c d' contains text 'd' ftand 'c' at end", true);
    query("'a b c d' contains text 'd' ftand 'c' at end ordered", false);
    query("'a b c' contains text 'b c' ftand 'a' entire content", true);
    query("'a b c' contains text 'a' ftand 'b c' entire content", true);
    query("'a b c' contains text 'a b c' entire content", true);
    query("'a b' contains text 'a' entire content", false);
    query("'a b' contains text 'b' entire content", false);
    query("'a b b' contains text 'a b' all words entire content", false);
    query("'a b' contains text 'a b' all words entire content", true);
  }

  /** Mild not. */
  @Test public void mildNot() {
    pre("//w[text() contains text 'xml' not in 'xml databases']", 3, 5);
    pre("//w[text() contains text 'hello' not in 'xml']", 14);
    query("'a b' contains text 'a' not in 'a b'", false);
    query("'a' contains text 'a' not in 'a'", false);
    query("'a b' contains text 'a b' not in 'a'", true);
    query("'a b a' contains text 'a' not in 'a b'", true);
    query("'a b a b' contains text 'a' not in 'a b'", false);
    // positions covered by all includes of a match
    query("'a b' contains text 'a' not in ('a' ftand 'b')", false);
    query("'a b c' contains text 'a b c' not in ('a' ftand 'c')", true);
    error("'a' contains text 'a' not in ftnot 'a'", FTMILD);
    pre("//w[text() contains text 'xml' not in 'we have']", 3, 5, 7, 9, 11);
  }

  /** Unary not. */
  @Test public void unaryNot() {
    pre("//w[text() contains text ftnot 'xml']", 14, 37);
    pre("//w[text() contains text 'xml' ftand ftnot 'databases']", 3, 5);
    pre("//w[text() contains text ftnot 'databases' ftand 'xml']", 3, 5);
    pre("//*[text() contains text 'adf' ftand ftnot 'xml']", 31);
    pre("//w[text() contains text 'xml' ftand ftnot 'databases' using case sensitive]",
        3, 5, 9, 11);
    pre("//w[text() contains text 'databases' ftor ftnot 'xml']", 7, 9, 11, 14, 37);
    pre("//w[text() contains text 'hello' ftor ftnot 'databases']", 3, 5, 14, 37);
    pre("//w[text() contains text ftnot 'bier']", 3, 5, 7, 9, 11, 14, 37);
    pre("//w[text() contains text ftnot 'bier' ftand ftnot 'wein' ]", 3, 5, 7, 9, 11, 14, 37);
    pre("//w[text() contains text ftnot 'bier' ftor ftnot 'wein' ]", 3, 5, 7, 9, 11, 14, 37);
    pre("//w[text() contains text ftnot 'xml' ftand ftnot 'databeses' ]", 14, 37);
    pre("//fti[text() contains text ftnot (ftnot 'adf') ]", 31);
    pre("//fti[text() contains text 'adf' ftand ftnot (ftnot 'adf')]", 31);
    pre("//fti[text() contains text 'adf' ftor ftnot (ftnot 'adf')]", 31);
    pre("//fti[text() contains text 'adf' ftor ftnot 'adf']", 25, 27, 29, 31, 33);
  }

  /** Thesaurus options. */
  @Test public void thesaurus() {
    final String thes = "'src/test/resources/thesaurus.xml'";
    query("'lucky' contains text 'happy' using thesaurus at " + thes, true);
    // nested options: the thesaurus lists are merged
    query("'lucky' contains text ('happy' using thesaurus at " + thes + ") "
        + "using thesaurus default", true);
    // the same thesaurus on both levels is only registered once
    query("'lucky' contains text ('happy' using thesaurus at " + thes + ") "
        + "using thesaurus at " + thes, true);
    // the inner level has no thesaurus, the outer one is added
    query("'lucky' contains text ('happy' using thesaurus default) "
        + "using thesaurus at " + thes, true);
    // the inner level disables the thesaurus
    query("'lucky' contains text ('happy' using no thesaurus) "
        + "using thesaurus at " + thes, false);
    query("declare ft-option using thesaurus at " + thes + "; "
        + "'lucky' contains text 'happy' using no thesaurus", false);
  }

  /**
   * Thesaurus index.
   * @throws IOException I/O exception
   */
  @Test public void thesaurusIndex() throws IOException {
    final String db = NAME + "thes", file = "src/test/resources/thesaurus.xml";
    query(_DB_CREATE.args(db, file, "thesaurus.xml", " { 'thesindex': true() }"));
    query(_DB_INFO.args(db) + "//thesindex/string()", true);

    final String thes = " using thesaurus at '" + db + "'";
    query("'lucky' contains text 'happy'" + thes, true);
    query("'happy' contains text 'lucky'" + thes, true);
    query("'unlucky' contains text 'happy'" + thes, false);
    query("deep-equal(" + _FT_THESAURUS.args(_DB_GET.args(db), "happy") + ", " +
        _FT_THESAURUS.args(Function.DOC.args(file), "happy") + ")", true);
    thesInfo("'lucky' contains text 'happy'" + thes, "Thesaurus \"" + db + "\": index");
    thesInfo("'lucky' contains text 'happy' using case sensitive" + thes,
        "Thesaurus \"" + db + "\": main memory (full-text options differ)");

    // terms are normalized with the full-text options
    for(final String th : new String[] { thes, " using thesaurus at '" + file + "'" }) {
      query("'LUCKY' contains text 'Häppy'" + th, true);
      query("'lucky' contains text 'Happy' using case sensitive" + th, false);
      query("'lucky' contains text 'häppy' using diacritics sensitive" + th, false);
      query("'lucky' contains text 'happies'" + th, false);
      query("'lucky' contains text 'happies' using stemming" + th, true);
      query("'lucky' contains text 'happy.*' using wildcards" + th, false);
    }

    // updates invalidate the index, optimization recreates it
    query(_DB_ADD.args(db, " <x/>", "x.xml"));
    query(_DB_INFO.args(db) + "//thesindex/string()", false);
    query("'lucky' contains text 'happy'" + thes, true);
    thesInfo("'lucky' contains text 'happy'" + thes,
        "Thesaurus \"" + db + "\": main memory (index is outdated)");
    query(_DB_OPTIMIZE.args(db));
    query(_DB_INFO.args(db) + "//thesindex/string()", true);

    // the index adopts the full-text options of the database
    query(_DB_OPTIMIZE.args(db, false, " { 'stemming': true() }"));
    query(_DB_INFO.args(db) + "//thesindex/string()", true);
    query("'lucky' contains text 'happies'" + thes, true);

    // indexes of other formats are ignored, optimization recreates them
    new IOFile(context.soptions.dbPath(db), "thsr.basex").write(Token.token("x"));
    thesInfo("'lucky' contains text 'happy'" + thes,
        "Thesaurus \"" + db + "\": main memory (index format is outdated)");
    query(_DB_OPTIMIZE.args(db));
    thesInfo("'lucky' contains text 'happy'" + thes, "Thesaurus \"" + db + "\": index");
    query(_DB_DROP.args(db));
  }

  /** Thesaurus index: SKOS concepts. */
  @Test public void thesaurusConcepts() {
    final String db = NAME + "thes", thes = "<rdf:RDF "
        + "xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#' "
        + "xmlns:skos='http://www.w3.org/2004/02/skos/core#'>"
        + "<skos:Concept rdf:about='flower'><skos:prefLabel>flower</skos:prefLabel>"
        + "<skos:altLabel>Blume</skos:altLabel><skos:broader rdf:resource='plant'/>"
        + "</skos:Concept>"
        + "<skos:Concept rdf:about='plant'><skos:prefLabel>plant</skos:prefLabel>"
        + "<skos:altLabel>Pflanze</skos:altLabel><skos:related rdf:resource='garden'/>"
        + "</skos:Concept>"
        + "<skos:Concept rdf:about='garden'><skos:prefLabel>garden</skos:prefLabel>"
        + "<skos:altLabel>Blume</skos:altLabel></skos:Concept>"
        + "</rdf:RDF>";
    query(_DB_CREATE.args(db, " " + thes, "thesaurus.xml", " { 'thesindex': true() }"));
    thesInfo("'plant' contains text 'flower' using thesaurus at '" + db + "'",
        "Thesaurus \"" + db + "\": index");

    // index and main memory yield the same results
    for(final String options : new String[] { " {}", " { 'levels': 0 }", " { 'levels': 1 }",
        " { 'levels': 2 }", " { 'levels': 1 to 3 }", " { 'relationship': 'NT' }",
        " { 'relationship': 'RT' }" }) {
      for(final String term : new String[] { "flower", "blume", "plant", "garden", "x" }) {
        query("deep-equal(" + _FT_THESAURUS.args(_DB_GET.args(db), term, options) + ", " +
            _FT_THESAURUS.args(" " + thes, term, options) + ")", true);
      }
    }
    // a label of two concepts
    query(_FT_THESAURUS.args(_DB_GET.args(db), "blume", " { 'levels': 0 }"), "flower\ngarden");
    query(_FT_THESAURUS.args(_DB_GET.args(db), "blume"), "flower\ngarden\nplant\nPflanze");

    // by default, one level is traversed
    final String th = " using thesaurus at '" + db + "'";
    query("'plant' contains text 'flower'" + th, true);
    query("'garden' contains text 'flower'" + th, false);
    query("'garden' contains text 'flower'" + th + " at most 2 levels", true);
    query("'garden' contains text 'flower'" + th + " exactly 2 levels", true);
    query("'plant' contains text 'flower'" + th + " exactly 2 levels", false);
    // synonyms are matched like the query term, independently of relationship and levels
    query("'flower' contains text 'blume'" + th + " exactly 2 levels", true);
    query("'flower' contains text 'blume'" + th + " relationship 'NT'", true);
    query(_DB_DROP.args(db));
  }

  /** Index rewrite: query options are kept in the optimized query. */
  @Test public void indexRewriteOptions() {
    final String db = NAME + "ft";
    query(_DB_CREATE.args(db, " <x><a>lucky</a></x>", "x.xml", " { 'ftindex': true() }"));
    final String path = "count(" + _DB_GET.args(db) + "//a[text() contains text ";
    final String search = "ft:search(\"" + db + "\", ";
    final String query = path + "'happy' using thesaurus at 'src/test/resources/thesaurus.xml'])";
    query(query, 1);
    thesInfo(query, search + "\"happy\" using language \"English\" using thesaurus at");
    // other query options are retained as well
    thesInfo(path + "'luck.*' using wildcards])", search + "\"luck.*\" using wildcards");
    thesInfo(path + "'lucki' using fuzzy])", search + "\"lucki\" using fuzzy");
    query(_DB_DROP.args(db));
  }

  /**
   * Checks that the query info reports the expected thesaurus source.
   * @param query query
   * @param expected expected info
   */
  private static void thesInfo(final String query, final String expected) {
    set(MainOptions.QUERYINFO, true);
    try {
      final XQuery xq = new XQuery(query);
      execute(xq);
      assertTrue(xq.info().contains(expected), xq.info());
    } finally {
      set(MainOptions.QUERYINFO, false);
    }
  }

  /**
   * Thesaurus: relationships that are stated in both directions are stored once.
   * @throws IOException I/O exception
   */
  @Test public void thesaurusDuplicates() throws IOException {
    final Thesaurus thesaurus = new Thesaurus(new FTOpt(), new DBNode(new IOContent("<rdf:RDF "
        + "xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#' "
        + "xmlns:skos='http://www.w3.org/2004/02/skos/core#'>"
        + "<skos:Concept rdf:about='flower'><skos:prefLabel>flower</skos:prefLabel>"
        + "<skos:broader rdf:resource='plant'/></skos:Concept>"
        + "<skos:Concept rdf:about='plant'><skos:prefLabel>plant</skos:prefLabel>"
        + "<skos:narrower rdf:resource='flower'/></skos:Concept>"
        + "</rdf:RDF>")));
    for(final String term : new String[] { "flower", "plant" }) {
      final int concept = thesaurus.concepts(thesaurus.label(Token.token(term)))[0];
      assertEquals(2, thesaurus.relations(concept).length);
    }
  }

  /** Thesaurus terms with wildcard characters. */
  @Test public void thesaurusWildcards() {
    final String db = NAME + "thes";
    query(_DB_CREATE.args(db, " <thesaurus><entry><term>happy</term><synonym>"
        + "<term>l.cky</term><relationship>RT</relationship></synonym></entry></thesaurus>",
        "thesaurus.xml"));
    final String thes = " using thesaurus at '" + db + "'";
    query("'lucky' contains text 'happy' using wildcards" + thes, false);
    query("'l.cky' contains text 'happy' using wildcards" + thes, true);
    thesInfo("'l.cky' contains text 'happy'" + thes,
        "Thesaurus \"" + db + "\": main memory (no index)");
    query(_DB_DROP.args(db));
  }

  /** Position filters and occurrence indicators with inlined variables. */
  @Test public void inlinedOperands() {
    // window filter
    query("let $n := 3 return 'a b' contains text 'a b' window $n words", true);
    query("let $n := 1 return 'a b' contains text 'a b' window $n words", false);
    // occurrence indicator
    query("let $n := 1 return 'a a' contains text 'a' occurs at least $n times", true);
    query("let $n := 3 return 'a a' contains text 'a' occurs at least $n times", false);
    // search term that is not known at compile time
    pre("//w[text() contains text { " + wrap("hello") + " }]", 14);
    // focus-dependent variable must not be inlined into a predicate of the search term
    query("<x>a</x> ! (let $s := string(.) return 'a b' contains text "
        + "{ tokenize(" + wrap("a z") + ")[. = $s] } all words distance at most 5 words)", true);
  }

  /** Weight declarations. */
  @Test public void weight() {
    query("'a' contains text 'a' weight { 2 }", true);
    query("'a' contains text 'b' weight { 2 }", false);
    // a weight of zero discards all matches
    query("'a' contains text 'a' weight { 0 }", false);

    // the full-text index is not used for weighted expressions
    pre("//w[text() contains text 'hello' weight { 2 }]", 14);
    pre("//w[text() contains text 'hello' weight { 0 }]");

    // inline a variable into the weight
    query("let $w := 2 return 'a' contains text 'a' weight { $w }", true);
    // inline a variable into the search term, but not into the weight
    query("let $t := 'a' return 'a' contains text { $t } weight { 2 }", true);
    // inline a variable that occurs in neither
    query("let $x := 'a' return ($x, 'a' contains text 'a' weight { 2 })", "a\ntrue");

    // weights are limited to values between -1000 and 1000
    error("'a' contains text 'a' weight { 1001 }", FTWEIGHT_X);
    error("'a' contains text 'a' weight { -1001 }", FTWEIGHT_X);
  }

  /** Enclosed expressions of search terms and weights must not be empty. */
  @Test public void gh2828() {
    error("'a' contains text { }", NOEXPR);
    error("'a' contains text { } any word", NOEXPR);
    error("'a' contains text 'a' weight { }", NOEXPR);
    query("'a' contains text { 'a' }", true);
  }
}
