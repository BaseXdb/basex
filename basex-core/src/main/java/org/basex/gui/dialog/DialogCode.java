package org.basex.gui.dialog;

import static org.basex.core.Text.*;

import java.awt.*;

import org.basex.gui.*;
import org.basex.gui.GUIConstants.Msg;
import org.basex.gui.layout.*;
import org.basex.query.edit.*;
import org.basex.util.*;

/**
 * Dialog for finding and replacing code.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DialogCode extends BaseXDialog {
  /** Pattern of the code to be found. */
  private final BaseXCombo find;
  /** Pattern of the new code. */
  private final BaseXCombo replace;
  /** Find button. */
  private final BaseXButton findButton;
  /** Replace button. */
  private final BaseXButton replaceButton;
  /** Info label. */
  private final BaseXLabel info;

  /** Pattern of the code to be found (can be {@code null}). */
  private CodePattern pattern;
  /** Pattern of the new code ({@code null}: code is only searched). */
  private CodePattern replacement;

  /**
   * Constructor.
   * @param gui reference to the main window
   * @param code initial code (can be empty)
   */
  public DialogCode(final GUI gui, final String code) {
    super(gui, FIND_CODE);

    find = new BaseXCombo(this, true).history(GUIOptions.CODEFIND, gui.gopts);
    replace = new BaseXCombo(this, true).history(GUIOptions.CODEREPLACE, gui.gopts);
    find.setText(code);
    replace.setText("");
    BaseXLayout.setWidth(find, gui.getWidth() / 3);
    BaseXLayout.setWidth(replace, gui.getWidth() / 3);
    info = new BaseXLabel(" ");

    final BaseXBack p = new BaseXBack(new RowLayout(8));
    p.add(new BaseXLabel(CODE_PLACEHOLDERS));
    p.add(new BaseXLabel(FIND + COL, true, true));
    p.add(find);
    p.add(new BaseXLabel(REPLACE_WITH + COL, true, true));
    p.add(replace);
    p.add(info);
    set(p, BorderLayout.CENTER);

    findButton = new BaseXButton(this, FIND);
    replaceButton = new BaseXButton(this, REPLACE_ALL + ELLIPSIS);
    set(newButtons(findButton, replaceButton, B_CANCEL), BorderLayout.SOUTH);
    action(null);
    finish();
  }

  @Override
  public void action(final Object cmp) {
    final String code = find.getText(), string = replace.getText();
    pattern = CodePattern.get(code);
    final CodePattern repl = CodePattern.get(string);
    ok = pattern != null && pattern.searchable();
    final boolean valid = ok && repl != null && pattern.accepts(repl);
    findButton.setEnabled(ok);
    replaceButton.setEnabled(valid);
    info.setText(!ok && !code.isBlank() ? Util.info(INVALID_X, FIND) :
      ok && !valid && !string.isBlank() ? Util.info(INVALID_X, REPLACE_WITH) : null, Msg.ERROR);

    if(cmp == replaceButton) replacement = repl;
    if(cmp == findButton || cmp == replaceButton) close();
  }

  @Override
  public void close() {
    if(!ok) return;
    find.updateHistory();
    if(replacement != null) replace.updateHistory();
    super.close();
  }

  /**
   * Returns the pattern of the code to be found.
   * @return pattern
   */
  public CodePattern pattern() {
    return pattern;
  }

  /**
   * Returns the pattern of the new code.
   * @return pattern ({@code null}: code is only searched)
   */
  public CodePattern replacement() {
    return replacement;
  }
}
