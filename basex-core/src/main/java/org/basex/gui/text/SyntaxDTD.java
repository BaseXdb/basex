package org.basex.gui.text;

import static org.basex.gui.GUIConstants.*;

import java.awt.*;
import java.util.*;

import org.basex.util.*;

/**
 * This class defines syntax highlighting for document type definitions.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class SyntaxDTD extends Syntax {
  /** Keywords of markup declarations. */
  private static final Set<String> KEYWORDS = Set.of(
    "ELEMENT", "ATTLIST", "ENTITY", "NOTATION", "EMPTY", "ANY", "CDATA", "ID", "IDREF", "IDREFS",
    "ENTITIES", "NMTOKEN", "NMTOKENS", "SYSTEM", "PUBLIC", "NDATA", "INCLUDE", "IGNORE",
    "PCDATA", "REQUIRED", "IMPLIED", "FIXED"
  );

  /** Mode: outside declarations. */
  private static final int TOP = 0;
  /** Mode: markup declaration. */
  private static final int DECL = 1;
  /** Mode: double-quoted literal. */
  private static final int STRING_D = 2;
  /** Mode: single-quoted literal. */
  private static final int STRING_S = 3;
  /** Mode: comment. */
  private static final int COMMENT = 4;
  /** Mode: processing instruction. */
  private static final int PI = 5;

  @Override
  boolean code(final int mode) {
    return mode == TOP || mode == DECL;
  }

  /**
   * Indicates if the highlighter is outside declarations, comments and processing instructions.
   * @return result of check
   */
  boolean top() {
    return state[MODE] == TOP && state[SKIP] == 0;
  }

  @Override
  Color color(final int mode) {
    return switch(mode) {
      case DECL -> blue;
      case STRING_D, STRING_S -> middleGray;
      case COMMENT, PI -> cyan;
      default -> plain;
    };
  }

  @Override
  Color mode(final byte[] text, final int pos, final int end, final int ch, final int mode) {
    return switch(mode) {
      case COMMENT, PI -> {
        close(text, pos, mode == COMMENT ? "-->" : "?>");
        yield cyan;
      }
      case STRING_D, STRING_S -> {
        if(ch == (mode == STRING_D ? '"' : '\'')) close(0);
        yield middleGray;
      }
      default -> {
        if(SyntaxMarkup.reference(text, pos, '&') || SyntaxMarkup.reference(text, pos, '%')) {
          yield purple;
        }
        if(Token.startsWith(text, "<!--", pos)) {
          enter(COMMENT, 3);
          yield cyan;
        }
        if(Token.startsWith(text, "<?", pos)) {
          enter(PI, 1);
          yield cyan;
        }
        if(mode == DECL) {
          if(ch == '>') close(0);
          if(ch == '"' || ch == '\'') {
            enter(ch == '"' ? STRING_D : STRING_S, 0);
            yield middleGray;
          }
        } else if(Token.startsWith(text, "<!", pos) && !Token.startsWith(text, "<![", pos)) {
          enter(DECL, 1);
          yield blue;
        }
        // brackets outside declarations belong to conditional sections: '<![INCLUDE[ ... ]]>'
        yield ch == '#' || ch == '>' || mode == TOP && "<![]".indexOf(ch) != -1 ||
          KEYWORDS.contains(Token.string(text, pos, end - pos)) ? blue : plain;
      }
    };
  }

  @Override
  public byte[] commentOpen() {
    return XMLToken.COMM_O;
  }

  @Override
  public byte[] commentEnd() {
    return XMLToken.COMM_C;
  }
}
