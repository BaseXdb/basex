package org.basex.gui.text;

import static org.basex.gui.GUIConstants.*;
import static org.basex.util.Token.*;

import java.awt.*;
import java.util.*;
import java.util.function.*;

import org.basex.io.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * This class defines syntax highlighting for XML files: markup without embedded code.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxXML extends SyntaxMarkup {
  /** Attribute that preserves whitespace. */
  private static final byte[] SPACE = token("xml:space");
  /** Mode: content of a script element. */
  private static final int SCRIPT = MODES;
  /** Mode: content of a style element. */
  private static final int STYLE = MODES + 1;
  /** Mode: internal subset of a doctype declaration. */
  private static final int SUBSET = MODES + 2;

  /** Highlighter for scripts. */
  private final SyntaxJS script = new SyntaxJS();
  /** Highlighter for stylesheets. */
  private final SyntaxCSS style = new SyntaxCSS();
  /** Highlighter for internal subsets. */
  private final SyntaxDTD dtd = new SyntaxDTD();

  /** Element names of the current completion scan (can be {@code null}). */
  private TokenSet elements;
  /** Attribute names of the current completion scan (can be {@code null}). */
  private TokenSet attributes;
  /** Name of the last start tag of the current completion scan (can be {@code null}). */
  private byte[] element;

  @Override
  public byte[] commentOpen() {
    return XMLToken.COMM_O;
  }

  @Override
  public byte[] commentEnd() {
    return XMLToken.COMM_C;
  }

  @Override
  void reset() {
    super.reset();
    script.init(plain);
    style.init(plain);
    dtd.init(plain);
  }

  @Override
  Syntax nested(final int mode) {
    return switch(mode) {
      case SCRIPT -> script;
      case STYLE -> style;
      case SUBSET -> dtd;
      default -> null;
    };
  }

  @Override
  Color color(final int mode) {
    // the remaining characters of CDATA delimiters in embedded code
    return nested(mode) != null ? cyan : super.color(mode);
  }

  @Override
  Color mode(final byte[] text, final int pos, final int end, final int ch, final int mode) {
    // the internal subset of a doctype declaration is closed by a bracket outside declarations
    if(mode == DOCTYPE && ch == '[') {
      enter(SUBSET, 0);
      dtd.reset();
      return cyan;
    }
    if(mode == SUBSET) {
      if(ch != ']' || !dtd.top()) return dtd.color(text, pos, end);
      close(0);
      return cyan;
    }
    final Syntax nested = nested(mode);
    if(nested != null) {
      // the end tag closes the embedded code
      if(tag(text, pos, mode == SCRIPT ? "</script" : "</style")) return open(text, pos);
      // the delimiters of CDATA sections are no code: '<![CDATA[ ... ]]>'
      final int delim = startsWith(text, pos, "<![CDATA[") ? 9 :
        startsWith(text, pos, "]]>") ? 3 : 0;
      if(delim == 0) return nested.color(text, pos, end);
      state[SKIP] = delim - 1;
      return cyan;
    }
    final Color color = super.mode(text, pos, end, ch, mode);
    if(mode == TAG && ch == '>') {
      final int embedded = embedded(text, pos);
      if(embedded != CONTENT) {
        nested(embedded).reset();
        state[MODE] = embedded;
      }
    }
    return color;
  }

  /**
   * Returns the mode of the content of the element whose start tag ends at the specified position.
   * @param text text
   * @param pos position of the closing angle bracket
   * @return mode
   */
  private static int embedded(final byte[] text, final int pos) {
    // attribute values may contain angle brackets
    int s = pos, quote = 0;
    while(s > 0 && (quote != 0 || text[s] != '<')) {
      final byte b = text[s--];
      if(quote == 0 ? b == '"' || b == '\'' : b == quote) quote = quote == 0 ? b : 0;
    }
    return tag(text, s, "<script") ? SCRIPT : tag(text, s, "<style") ? STYLE : CONTENT;
  }

  /**
   * Checks if a tag with the specified name starts at the specified position, ignoring case.
   * @param text text
   * @param pos position
   * @param tag start of the tag, in lower case
   * @return result of check
   */
  private static boolean tag(final byte[] text, final int pos, final String tag) {
    final int tl = tag.length();
    if(pos + tl > text.length) return false;
    for(int t = 0; t < tl; t++) {
      if(lc(text[pos + t]) != tag.charAt(t)) return false;
    }
    return !XMLToken.isNCChar(cp(text, pos + tl));
  }

  @Override
  boolean boundarySpace(final byte[] text) {
    // 'xml:space' turns the whitespace between tags into significant text
    return indexOf(text, SPACE) == -1;
  }

  @Override
  ArrayList<ArrayList<Completion>> completions(final byte[] text, final int pos,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    elements = new TokenSet();
    attributes = new TokenSet();

    // collect the names of the document and the element that is open at the specified position
    final TokenList stack = new TokenList();
    byte[] open = null;
    reset();
    for(int p = 0, tl = text.length; p < tl;) {
      final int cl = cl(text, p);
      color(text, p, p + cl);
      openElements(stack, text, p);
      if(p < pos) open = stack.isEmpty() ? null : stack.peek();
      p += cl;
    }

    final ArrayList<Completion> list;
    final int slash = back(text, pos);
    if(cp(text, slash) == '/' && prev(text, slash) == '<') {
      // an end tag is closed by the name of the innermost open element
      list = open == null ? new ArrayList<>() : candidates(new TokenSet(open), "");
    } else {
      list = tagCandidates(text, pos, elements, attributes);
    }
    elements = null;
    attributes = null;
    element = null;
    return single(list);
  }

  /**
   * Updates the names of the open elements after the character at the specified position.
   * @param stack names of the open elements
   * @param text text
   * @param pos position
   */
  private void openElements(final TokenList stack, final byte[] text, final int pos) {
    // the name of a start tag is pushed when the element is opened, and popped by its end tag
    if(elementOpen(text, pos)) stack.add(element);
    else if(modeBefore() == ETAG && modeAfter() != ETAG && !stack.isEmpty()) stack.pop();
  }

  @Override
  boolean completable() {
    // completions are proposed in tags, including the position after the opening angle bracket
    final int after = modeAfter();
    return after == TAG || after == ETAG;
  }

  @Override
  void classify(final byte[] text, final int start, final int end) {
    // the element name directly follows the opening angle bracket
    if(elements == null) return;
    final byte[] name = substring(text, start, end);
    if(start > 0 && text[start - 1] == '<') {
      elements.add(name);
      element = name;
    } else {
      attributes.add(name);
    }
  }
}
