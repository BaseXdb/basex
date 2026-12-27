package org.basex.gui.text;

import static org.basex.gui.GUIConstants.*;

import java.awt.*;
import java.util.*;

import org.basex.data.*;
import org.basex.query.edit.*;
import org.basex.query.parse.*;
import org.basex.util.*;

/**
 * This class defines syntax highlighting and formatting for XQuery files.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class SyntaxXQuery extends SyntaxMarkup {
  /** Code of the last processed text (can be {@code null}). */
  private XQueryCode code;
  /** Highlighting of the last processed text (can be {@code null}). */
  private XQueryTokens tokens;

  // HIGHLIGHTING =================================================================================

  @Override
  boolean code(final int mode) {
    // tags are code as well (see SyntaxMarkup)
    return mode == XQueryTokens.CODE || super.code(mode);
  }

  @Override
  Color color(final byte[] text, final int pos, final int end) {
    final XQueryTokens tk = tokens(text);
    modes(tk.mode(pos), tk.mode(end));
    return switch(tk.color(pos)) {
      case XQueryTokens.BLUE -> blue;
      case XQueryTokens.GREEN -> green;
      case XQueryTokens.PURPLE -> purple;
      case XQueryTokens.CYAN -> cyan;
      case XQueryTokens.GRAY -> middleGray;
      default -> plain;
    };
  }

  /**
   * Returns the highlighting of a text.
   * @param text text
   * @return highlighting
   */
  private XQueryTokens tokens(final byte[] text) {
    if(tokens == null || tokens.text != text) tokens =
      new XQueryTokens(text, text.length > XQueryCode.MAX ? null : xquery(text).tree);
    return tokens;
  }

  // CODE =========================================================================================

  @Override
  XQueryCode xquery(final byte[] text) {
    if(code == null || code.text != text) code = new XQueryCode(text);
    return code;
  }

  @Override
  public byte[] commentOpen() {
    return XMLToken.XQCOMM_O;
  }

  @Override
  public byte[] commentEnd() {
    return XMLToken.XQCOMM_C;
  }

  // COMPLETIONS ==================================================================================

  @Override
  boolean completable() {
    // names are completed in the tags of element constructors, tags in comments
    final int after = modeAfter();
    return modeBefore() == XQueryTokens.CODE && after == XQueryTokens.CODE || after == TAG ||
      after == ETAG || after == XQueryTokens.COMMENT;
  }

  @Override
  boolean completeStart(final int ch) {
    // variables, annotations and the lookups of maps and arrays
    return ch == '$' || ch == '%' || ch == '?' || super.completeStart(ch);
  }

  @Override
  ArrayList<ArrayList<Completion>> completions(final byte[] text, final int pos,
      final ModuleResolver modules, final Data data) {
    // the mode of a tag is entered by its angle bracket
    final int mode = tokens(text).mode(cp(text, pos) == '<' ? pos + 1 : pos);
    // an unfinished end tag may have been parsed as comparison
    final boolean etag = mode == XQueryTokens.CODE && pos > 1 &&
      Token.startsWith(text, "</", pos - 2);
    return new XQueryCompletions(xquery(text), pos).get(etag ? ETAG : mode, modules, data);
  }

  // FORMATTING ===================================================================================

  @Override
  Indent indent(final byte[] text, final int pos, final int start, final int newlines,
      final TreeMap<Integer, Indent> indents) {
    // the attributes of a tag are indented, as in XML
    return tag() ? super.indent(text, pos, start, newlines, indents) :
      new XQueryIndent(xquery(text).tree).indent(pos, start, newlines, indents);
  }

  @Override
  int next(final byte[] text, final int pos) {
    int p = pos;
    while(Token.startsWith(text, commentOpen(), p)) {
      final int end = SyntaxTree.comment(text, p);
      p = end == -1 ? text.length : Token.skipWs(text, end);
    }
    return p;
  }

  @Override
  String separators() {
    // colons are no separators: they occur in QNames, axes, map entries and ':='
    return ",";
  }

  @Override
  String lists() {
    // curly braces enclose no lists: their commas may separate let clauses or map entries
    return "([";
  }

  @Override
  boolean wrappable(final byte[] text, final int pos, final boolean spans) {
    return new XQueryIndent(xquery(text).tree).wrappable(pos, spans);
  }

  @Override
  boolean separates(final byte[] text, final int pos, final boolean fits) {
    return new XQueryIndent(xquery(text).tree).separates(pos, fits);
  }

  @Override
  boolean body(final byte[] text, final int pos) {
    return text[pos] == '{' && new XQueryIndent(xquery(text).tree).body(pos);
  }

  @Override
  int spaces(final byte[] text, final int pos, final int count) {
    // spaces are only added next to equals signs and the brackets of arrays
    return count == 0 && (!codeBefore() || "=]".indexOf(text[pos]) == -1 &&
      "=[".indexOf(text[pos - 1]) == -1) ? 0 :
      new XQueryIndent(xquery(text).tree).spaces(pos, count);
  }

  @Override
  boolean section(final byte[] text, final int pos) {
    return new XQueryIndent(xquery(text).tree).section(pos);
  }

  @Override
  boolean boundarySpace(final byte[] text) {
    final SyntaxNode decl = xquery(text).tree.root.child(SyntaxKind.BOUNDARY_SPACE_DECL);
    return decl == null || !decl.has(Keyword.PRESERVE);
  }
}
