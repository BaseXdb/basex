package org.basex.query;

import static org.junit.jupiter.api.Assertions.*;

import org.basex.*;
import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.util.list.*;
import org.junit.jupiter.api.Test;

/**
 * Tests for the code completion of path expressions, as used by the GUI.
 *
 * @author BaseX Team, BSD License
 * @author Gunther Rademacher
 */
public final class QuerySuggestTest extends SandboxTest {
  /** Document. */
  private static final String XML =
      "<r><a id='1'><b><c/><d x='1'/></b><b2/></a><ab><b/></ab><abc k='v'/></r>";

  /** Document with namespaces, and names with supplementary characters. */
  private static final String XML_NAMES =
      "<r xmlns:p='urn:p' xmlns:q='urn:q'><p:a id='1'><p:b/><q:b/></p:a><a/>"
      + "<\uD835\uDCB3 \uD835\uDCB4='1'><\uD835\uDCB5/></\uD835\uDCB3><ab>x</ab><\u00FC/></r>";

  /** Queries, suggestions, and the input to be completed (if it differs from the query). */
  private static final String[][] CASES = {
    { "", "" },
    { "/", "r" },
    { "/r", "" },
    { "/r/", "a,ab,abc" },
    { "/r/a", "a,ab,abc", "/r/" },
    { "/r/a/", "@id,b,b2" },
    { "/r/a/b", "b,b2", "/r/a/" },
    { "/r/a/b/", "c,d" },
    { "/r/a/b/c", "" },
    { "/r/a/b/c/", "" },
    { "/r/a/b/c/d/", "" },
    { "//", "@id,@k,@x,a,ab,abc,b,b2,c,d,r" },
    { "//b", "b,b2", "//" },
    { "//b/", "c,d" },
    { "/r//", "@id,@k,@x,a,ab,abc,b,b2,c,d" },
    { "/r//c", "" },
    { "/r/a/@id", "" },
    { "/r/a/@id/", "" },
    { "/r/a/b/d/@", "@x", "/r/a/b/d/" },
    { "/r/a[", "@id,b,b2" },
    { "/r/a[b/", "c,d" },
    { "/r/a[b/c]/", "@id,b,b2" },
    { "/r/a[b]/b/", "c,d" },
    { "/r/a[@id='1']/", "@id,b,b2" },
    { "/r/a[@id = '1' and b/", "c,d" },
    { "/r/*", "" },
    { "/r/*/", "@id,@k,b,b2" },
    { "/r/a/*/", "c,d" },
    { "/r/child::", "a,ab,abc" },
    { "/r/child::a/", "@id,b,b2" },
    { "/r/child::a/child::", "b,b2" },
    { "/r/descendant::", "a,ab,abc,b,b2,c,d" },
    { "/r/descendant-or-self::", "a,ab,abc,b,b2,c,d,r" },
    { "/r/parent::", "" },
    { "descendant::b", "b,b2", "descendant::" },
    { "//c/ancestor::", "a,b,r" },
    { "//c/ancestor-or-self::", "a,b,c,r" },
    { "//@x/ancestor::", "a,b,d,r" },
    { "//c/ancestor::a/", "@id,b,b2" },
    { "/ancestor::", "" },
    { "//c/following-sibling::", "c,d" },
    { "//c/preceding-sibling-or-self::", "c,d" },
    { "//c/preceding-sibling::d/", "@x" },
    { "//@x/following-sibling::", "" },
    { "/r/a/b/following::", "a,ab,abc,b,b2,c,d,r" },
    { "/r/a/b/preceding-or-self::ab", "ab,abc", "/r/a/b/preceding-or-self::" },
    { "/following::", "" },
    { "/following-or-self::node()/", "r" },
    { "/r/a/../", "a,ab,abc" },
    { "/r/a/b2/", "" },
    { "/r/x", "" },
    { "/r/x/", "" },
    { "/r/a/b | /r/", "a,ab,abc" },
    { "/r/a, /r/ab/", "b" },
    { "(/r/a/", "@id,b,b2" },
    { "(/r/a)/", "@id,b,b2" },
    { "for $x in /r/a return $x/", "" },
    { "for $x in /r/a return /r/ab/", "b" },
    { "count(/r/a/", "@id,b,b2" },
    { "count(/r/a/b/", "c,d" },
    { "/r/a[count(b/", "c,d" },
    { "/r/a/text()/", "" },
    { "/r/a/node()/", "c,d" },
    { "/r/(a|ab)/", "" },
    { "/r/(a|", "a,ab,abc" },
    { "/r/a/(b|", "@id,b,b2" },
    { "r/", "a,ab,abc" },
    { "r/a/", "@id,b,b2" },
    { "a/b", "" },
    { "'string/", "" },
    { "\"/r/a/", "" },
    { "/r/a/b[c = 'x/", "" },
    { "/r[a/b]/ab/", "b" },
    { "/r/a/b[1]/", "c,d" },
    { "/r/a/b[1", "" },
    { "1 + ", "" },
    { "/r/a/b/c/ ", "" },
    { "/ r / a / ", "@id,b,b2" },
    { "/r/a/b/*:c", "" },
    { "(: comment :) /r/", "a,ab,abc" },
    { "/r/a/b/c/@", "" },
    { "/r/ab/b/", "" },
    { "/r/ab", "ab,abc", "/r/" },
    { "/r/abc/@", "@k", "/r/abc/" },
    { "/r/abc/@k", "" },
    { "/r/a/c", "" },
    { "/r/a/b/c[", "" },
    { "/r/a[b/c[", "" },
    { "/r/a[.", "" },
    { "/r/a[./", "@id,b,b2" },
    { "/r/a[b = /r/", "a,ab,abc" },
    { "/r/a[b = /r/a/", "@id,b,b2" },
    { "/r/a/b/(", "" },
    { "(/r/a)[", "@id,b,b2" },
    { "(/r/a)[b/", "c,d" },
    { "/r/a[b except b", "b,b2", "/r/a[b except " },
    { "/r/a[b otherwise b", "b,b2", "/r/a[b otherwise " },
    { "/r/a[if(b", "b,b2", "/r/a[if(" },
    { "/r/a[-b", "b,b2", "/r/a[-" },
    { "/r/a[$b", "" },
    { "/r/a[b instance of b", "" },
    { "$x[", "" },
    { "'x'[b", "" },
    { "/r/a/b[c ", "" },
    { "/r/a/b[Q{u}c ", "" },
    { "/r/a/b/0x1/", "" },
    { "/r/a/b/1/", "" },
    { "/r/a/b/\"x\"/", "" },
    { "/r/a/b/x", "" },
    { "//a/b/", "c,d" },
    { "//a//", "@id,@x,b,b2,c,d" },
    { "//a//c", "" },
    { "/r/a/b/c/../", "c,d" },
    { "/r/a/b/c/../../", "@id,b,b2" },
    { "/r/element(a)/", "@id,b,b2" },
    { "/r/a/child::element(b)/", "c,d" },
    { "for $x in /r/a/", "@id,b,b2" },
    { "let $a := /r/a/", "@id,b,b2" },
    { "if(/r/a/", "@id,b,b2" },
    { "<x>{ /r/a/", "@id,b,b2" },
    { "<x>{ /r/a/b[", "c,d" },
    { "for $x in /r/a where $x/b/", "" },
    { "/r/a/b and na", "" },
    { "/r/a/attribute::id", "" },
    { "<a>/r/a/", "" },
    { "<a><!-- /r/a/", "" },
    { "<a>don't /r/a/", "" },
    { "<a>x</a>/r/a/", "" },
    { "for $e in <a>x</a> return /r/a/", "@id,b,b2" },
    { "for $e in <a>{ /r/a/", "@id,b,b2" },
    { "<a><![CDATA[ /r/a/", "" },
    { "<a>{ <b>x</b>, /r/a/", "@id,b,b2" },
    { "<a><b/>/r/a/", "" },
    { "1 <a and /r/a/", "@id,b,b2" },
    { "<a>{{ /r/", "" },
    { "<\u3007>/r/a/", "" },
    { "<\u200C>/r/a/", "" },
    { "<\u3007>{ /r/a/", "@id,b,b2" },
    { "for $x in if(1<2) then /r/a/", "@id,b,b2" },
    { "for $x in if(1 < 2) then /r/a/", "@id,b,b2" },
    { "let $x := if(1<2) then /r/a/", "@id,b,b2" },
    { "let $x := if(1<2) then /r/a/b[", "c,d" },
    { "<for>/r/a/", "" },
    { "<a b=\"v\">/r/a/", "" },
    { "for $x in /r/a where 1<2 return /r/", "a,ab,abc" },
    { "<NaN x='a'>/r/a/", "" },
    { "<NaN>/r/a/", "" },
    { "//@", "@id,@k,@x", "//" },
    { "/r/a/@", "@id", "/r/a/" },
    { "/r/a/@i", "@id", "/r/a/" },
    { "/r/a[b", "b,b2", "/r/a[" },
    { "/r/a[b/c", "" },
    { "/r/a[b/c]", "" },
    { "/r/a[@id", "" },
    { "/r/a[@id = '1' and ", "@id,b,b2" },
    { "/r/a[b = ", "@id,b,b2" },
    { "/r/a[b][", "@id,b,b2" },
    { "/r/a[b][b/", "c,d" },
    { "/r/descendant::c", "" },
    { "/r/a/..", "" },
    { "/r/a/b/.", "" },
    { "string(/r/a/@", "@id", "string(/r/a/" },
    { "/r/a/text()", "" },
    { "declare variable $x := /r/a/; ", "" },
    { "/r/a/child::element(b", "b,b2", "/r/a/child::element(" },
    { "/r/a/child::element(", "b,b2" },
    { "/r/a/descendant::element(", "b,b2,c,d" },
    { "/r/a/b/d/attribute::attribute(", "x" },
    { "(/)", "" },
    { "count(/r/a)", "" },
    { "/r/a/b/c/..", "" },
    { "/r/a[@i", "@id", "/r/a[" },
    { "string(/r/a/@i", "@id", "string(/r/a/" },
    { "/r/element(a", "a,ab,abc", "/r/element(" },
    { "/r/element(", "a,ab,abc" },
    { "/r/child::a", "a,ab,abc", "/r/child::" },
    { "for $x in /r/a/b", "b,b2", "for $x in /r/a/" },
    { "count(//element(*", "" },
    { "/r/a/attribute::i", "id", "/r/a/attribute::" },
    { "/r/a/attribute::", "id" },
    { "<a b=\"{ /r/", "a,ab,abc" },
    { "<p:a>/r/a/", "" },
  };

  /** Queries for the document with names. */
  private static final String[][] CASES_NAMES = {
    { "/r/", "a,ab,p:a,\u00FC,\uD835\uDCB3" },
    { "/r/*:a", "a,ab,p:a", "/r/" },
    { "/r/*:a/", "@id,p:b,q:b" },
    { "//*:b", "" },
    { "//*:b/", "" },
    { "/r/a/", "" },
    { "/r/Q{urn:p}a/", "" },
    { "/r/\uD835\uDCB3", "" },
    { "/r/\uD835\uDCB3/", "@\uD835\uDCB4,\uD835\uDCB5" },
    { "/r/\uD835\uDCB3/\uD835\uDCB5", "" },
    { "/r/\uD835\uDCB3/\uD835\uDCB5/", "" },
    { "/r/\uD835\uDCB3/@\uD835\uDCB4", "" },
    { "/r/\uD835\uDCB3/@\uD835\uDCB4/", "" },
    { "/r/\uD835\uDCB3[", "@\uD835\uDCB4,\uD835\uDCB5" },
    { "/r/\uD835\uDCB3[\uD835\uDCB5/", "" },
    { "//\uD835\uDCB5", "" },
    { "//\uD835\uDCB5/", "" },
    { "/r/\u00FC", "" },
    { "/r/\u00FC/", "" },
    { "/r/ab/\u00FC", "" },
    { "(: \uD835\uDCB3 :) /r/\uD835\uDCB3/", "@\uD835\uDCB4,\uD835\uDCB5" },
    { "\"\uD835\uDCB3\" || /r/\uD835\uDCB3/", "@\uD835\uDCB4,\uD835\uDCB5" },
    { "\"\uD835\uDCB3\"[/r/\uD835\uDCB3/", "@\uD835\uDCB4,\uD835\uDCB5" },
    { "\"\uD835\uDCB3\" and /r/\uD835\uDCB3", "" },
    { "for $\uD835\uDCB3 in /r/\uD835\uDCB3 return /r/\uD835\uDCB3/",
      "@\uD835\uDCB4,\uD835\uDCB5" },
    { "for $\uD835\uDCB3 in /r/\uD835\uDCB3/", "@\uD835\uDCB4,\uD835\uDCB5" },
    { "\uD835\uDCB3 + /r/", "a,ab,p:a,\u00FC,\uD835\uDCB3" },
    { "\uD835\uDCB3/", "" },
    { "/\uD835\uDCB3", "" },
    { "/r/\uD835\uDCB3/\uD835\uDCB5/\uD835\uDCB5/", "" },
    { "declare namespace p = \"urn:p\"; /r/", "a,ab,p:a,\u00FC,\uD835\uDCB3" },
    { "declare namespace p = \"urn:p\"; /r/p:a", "" },
    { "declare namespace p = \"urn:p\"; /r/p:a/", "@id,p:b,q:b" },
    { "declare namespace p = \"urn:p\"; /r/p:a/p:b/", "" },
    { "declare namespace p = \"urn:p\"; declare namespace q = \"urn:q\"; /r/p:a/q:b/", "" },
    { "declare namespace p = \"urn:p\"; /r/p:*/", "@id,p:b,q:b" },
    { "declare namespace p = \"urn:p\"; //p:b/", "" },
    { "declare namespace p = \"urn:p\"; /r/p:a[p:b/", "" },
    { "declare default element namespace \"urn:p\"; /r/a/", "" },
    { "declare namespace p = \"urn:p\"; /r/Q{urn:p}a/", "" },
    { "declare namespace \uD835\uDCAB = \"urn:p\"; /r/\uD835\uDCAB:a/", "" },
    { "declare namespace p = \"urn:p\"; (: \uD835\uDCB3 :) /r/p:a/", "@id,p:b,q:b" },
    { "declare namespace p = \"urn:p\"; for $\uD835\uDCB3 in /r/p:a return $\uD835\uDCB3/", "" },
    { "for $\uD835\uDCB3 in /r/\uD835\uDCB3/\uD835\uDCB5/", "" },
    { "/r/\uD835\uDCB3/element(\uD835\uDCB5)/", "" },
    { "/r/p:", "p:a", "/r/" },
    { "/r/p:a", "" },
    { "/r/p:a/", "@id,p:b,q:b" },
    { "/r/p:a/p:", "p:b", "/r/p:a/" },
    { "/r/p:a/p:b", "" },
    { "/r/p:a/q:", "q:b", "/r/p:a/" },
    { "/r/p:a/*:", "@id,p:b,q:b", "/r/p:a/" },
    { "/r/p:a/*:b", "" },
    { "/r/p:a/*:b/", "" },
    { "/r/p:*", "" },
    { "/r/p:*/", "@id,p:b,q:b" },
    { "//p:b", "" },
    { "/r//p:", "p:a,p:b", "/r//" },
    { "/r/p:a/@", "@id", "/r/p:a/" },
    { "/r/p:a/@i", "@id", "/r/p:a/" },
    { "/r/p:a[", "@id,p:b,q:b" },
    { "/r/p:a[p:", "p:b", "/r/p:a[" },
    { "/r/p:a[p:b", "" },
    { "/r/p:a[q:b/", "" },
    { "/r/Q{urn:p}", "" },
    { "/r/p:a/p:b/..", "" },
    { "/r/\uD835\uDCB3/@", "@\uD835\uDCB4", "/r/\uD835\uDCB3/" },
    { "/r/\uD835\uDCB3[\uD835\uDCB5", "" },
    { "/r/\uD835\uDCB3[@", "@\uD835\uDCB4", "/r/\uD835\uDCB3[" },
    { "//\uD835\uDCB3/@", "@\uD835\uDCB4", "//\uD835\uDCB3/" },
    { "/r/\uD835\uDCB3/ )", "" },
    { "/r/\uD835\uDCB3/\uD835\uDCB5/)", "" },
    { "/r/\uD835\uDCB3/\uD835\uDCB5/ ]", "" },
    { "/r/\uD835\uDCB3/!", "" },
    { "/r/\uD835\uDCB3/ 1", "" },
    { "/r/\uD835\uDCB3/p:", "" },
    { "/r/\uD835\uDCB3/\uD835\uDCB5/p:", "" },
    { "declare namespace p = \"urn:p\"; /r/p:", "p:a",
      "declare namespace p = \"urn:p\"; /r/" },
    { "declare namespace p = \"urn:p\"; /r/p:a/p:", "p:b",
      "declare namespace p = \"urn:p\"; /r/p:a/" },
    { "declare namespace p = \"urn:p\"; declare namespace q = \"urn:q\"; /r/p:a/q:",
      "q:b", "declare namespace p = \"urn:p\"; declare namespace q = \"urn:q\"; /r/p:a/" },
    { "declare namespace p = \"urn:p\"; /r/p:a[p:", "p:b",
      "declare namespace p = \"urn:p\"; /r/p:a[" },
    { "declare namespace p = \"urn:p\"; /r/p:a/@",
      "@id", "declare namespace p = \"urn:p\"; /r/p:a/" },
    { "declare namespace \uD835\uDCAB = \"urn:p\"; /r/\uD835\uDCAB:a/\uD835\uDCAB:", "" },
  };

  /** Tests the suggestions. */
  @Test public void suggest() {
    check(XML, CASES);
  }

  /** Tests the suggestions for namespaces and supplementary characters. */
  @Test public void names() {
    check(XML_NAMES, CASES_NAMES);
  }

  /**
   * Checks the suggestions for queries.
   * @param xml document
   * @param cases queries, suggestions, and input to be completed
   */
  private static void check(final String xml, final String[][] cases) {
    // the internal parser supports all name characters
    set(MainOptions.INTPARSE, true);
    try {
      execute(new CreateDB(NAME, xml));
      final StringBuilder errors = new StringBuilder();
      for(final String[] test : cases) {
        final StringList list = new QuerySuggest(test[0], context.data()).suggest();
        final String valid = list.pop(), suggestions = String.join(",", list.toArray());
        final String input = test.length > 2 ? test[2] : test[0];
        if(!suggestions.equals(test[1]) || !valid.equals(input)) {
          errors.append("\n  ").append(test[0]).append("\n    expected: [").append(test[1]).
            append("] ").append(input).append("\n    found:    [").append(suggestions).
            append("] ").append(valid);
        }
      }
      if(!errors.isEmpty()) fail(errors.toString());
    } finally {
      set(MainOptions.INTPARSE, false);
      execute(new DropDB(NAME));
    }
  }
}
