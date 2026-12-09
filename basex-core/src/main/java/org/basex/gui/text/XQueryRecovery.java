package org.basex.gui.text;

import static org.basex.gui.text.XQuerySymbols.*;
import static org.basex.query.parse.gen.Sym.*;
import static org.basex.util.Token.*;

import java.util.*;
import java.util.function.*;

import org.basex.query.parse.gen.*;
import org.basex.query.parse.gen.XQuerySyntaxParser.*;

/**
 * Completes an editing fragment using terminals expected by the grammar.
 *
 * @author BaseX Team, BSD License
 */
final class XQueryRecovery implements BottomUpEventHandler {
  /** Closing terminals. */
  private static final int[] SYMBOLS = { RBRACE, RBRACKET, RPAREN, QUOT, APOS,
    EMPTY_TAG_CLOSE, END_TAG_OPEN, XML_COMMENT_CLOSE, CDATA_CLOSE, PI_CLOSE, PRAGMA_CLOSE,
    BACKTICK, STRING_CONSTRUCTOR_CLOSE, SEMICOLON };

  /**
   * Completes a fragment by appending grammar terminals to a copy of the input.
   * @param text text
   * @param obsolete cancellation check
   * @return completed text, or {@code null}
   */
  static byte[] complete(final byte[] text, final BooleanSupplier obsolete) {
    String query = string(text);
    ParseException error = error(query);
    for(int step = 0; error != null && step < 64; step++) {
      if(obsolete.getAsBoolean()) return null;
      final HashSet<Integer> expected = new HashSet<>();
      for(final int token : XQuerySyntaxParser.getExpectedTokenCodes(error)) {
        expected.add(ofTerminal(token));
      }
      final LinkedHashSet<String> suffixes = new LinkedHashSet<>();
      if(query.endsWith("</")) suffixes.add("_>");
      if(query.endsWith(":") || query.endsWith("$")) suffixes.add("_");
      final int begin = error.getBegin();
      final int offset = query.offsetByCodePoints(0, begin);
      if(offset < query.length()) {
        final char ch = query.charAt(offset);
        if(ch == '\'' || ch == '"') suffixes.add(Character.toString(ch));
      }
      for(final int sym : SYMBOLS) {
        if(expected.contains(sym) && (sym != BACKTICK ||
            expected.contains(STRING_TEMPLATE_FIXED_PART))) {
          suffixes.add(sym == END_TAG_OPEN ? spelling(sym) + '_' + spelling(GREATER) :
            spelling(sym));
        }
      }
      if(expected.contains(C_DATA_SECTION_CONTENTS)) suffixes.add(spelling(CDATA_CLOSE));
      if(expected.contains(DIR_PI_CONTENTS)) suffixes.add(spelling(PI_CLOSE));
      if(expected.contains(PRAGMA_CONTENTS)) suffixes.add(spelling(PRAGMA_CLOSE));
      if(expected.contains(STRING_CONSTRUCTOR_CHARS))
        suffixes.add(spelling(STRING_CONSTRUCTOR_CLOSE));
      if(expected.contains(COMMENT_CONTENTS)) suffixes.add(spelling(COMMENT_CLOSE));
      if(offset < query.length() && query.charAt(offset) == '<') {
        Collections.addAll(suffixes, "/>", "=''/>", ">");
      }
      if(expected.contains(NON_KEYWORD_Q_NAME)) Collections.addAll(suffixes, "()", "_");
      else if(expected.contains(LBRACE)) suffixes.add("{}");
      for(final int sym : new int[] { THEN, ELSE, RETURN, IN }) {
        if(expected.contains(sym)) suffixes.add(' ' + spelling(sym) + " ()");
      }
      Collections.addAll(suffixes, "()", "_");

      boolean progress = false;
      for(final String suffix : suffixes) {
        if(obsolete.getAsBoolean()) return null;
        final String next = query + suffix;
        final ParseException failure = error(next);
        if(failure == null) return token(next);
        if(failure.getBegin() > begin) {
          query = next;
          error = failure;
          progress = true;
          break;
        }
      }
      if(!progress) return null;
    }
    return error == null ? token(query) : null;
  }

  /**
   * Parses a fragment without retaining events.
   * @param query query
   * @return error, or {@code null}
   */
  private static ParseException error(final String query) {
    try {
      new XQuerySyntaxParser(query, new XQueryRecovery()).parse_Module();
      return null;
    } catch(final ParseException ex) {
      return ex;
    }
  }

  /**
   * Checks if the grammar accepts a fragment without recovery.
   * @param text text
   * @return result
   */
  static boolean accepts(final byte[] text) {
    return error(string(text)) == null;
  }

  @Override
  public void reset(final int[] input) { }

  @Override
  public void ambiguity(final int begin, final int end) { }

  @Override
  public void terminal(final int id, final int begin, final int end) { }

  @Override
  public void nonterminal(final int id, final int begin, final int end, final int count) { }
}
