package org.basex.gui.dialog;

import static org.basex.core.Text.*;

import java.awt.*;
import java.util.function.*;

import org.basex.gui.*;
import org.basex.gui.GUIConstants.Msg;
import org.basex.gui.layout.*;
import org.basex.util.*;

/**
 * Dialog for entering a single text.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DialogText extends BaseXDialog {
  /** Text. */
  private final BaseXTextField text;
  /** Returns an error message for invalid texts. */
  private final Function<String, String> check;
  /** Returns a warning for valid texts (can be {@code null}). */
  private final Function<String, String> warn;
  /** Buttons. */
  private final BaseXBack buttons;
  /** Info label. */
  private final BaseXLabel info;
  /** Last checked text (can be {@code null}). */
  private String last;

  /**
   * Constructor.
   * @param win calling window
   * @param title title
   * @param label label
   * @param old old text (can be {@code null})
   * @param check returns an error message, or {@code null} if a text is valid
   * @param warn returns a warning or {@code null} for a valid text (can be {@code null})
   */
  public DialogText(final BaseXWindow win, final String title, final String label,
      final String old, final Function<String, String> check,
      final Function<String, String> warn) {
    super(win, title);
    this.check = check;
    this.warn = warn;

    set(new BaseXLabel(label + COL, false, true).border(0, 0, 6, 0), BorderLayout.NORTH);

    text = new BaseXTextField(this, old);
    if(win == gui) BaseXLayout.setWidth(text, gui.getWidth() / 4);
    info = new BaseXLabel(" ");

    final BaseXBack p = new BaseXBack(new BorderLayout(0, 8));
    p.add(text, BorderLayout.NORTH);
    p.add(info, BorderLayout.CENTER);
    set(p, BorderLayout.CENTER);

    buttons = okCancel();
    set(buttons, BorderLayout.SOUTH);
    action(null);
    finish();
  }

  /**
   * Opens a dialog for renaming a function, type or variable.
   * @param gui reference to the main window
   * @param old old name
   * @param valid returns {@code false} if a valid name conflicts with another one
   * @return dialog
   */
  public static DialogText rename(final GUI gui, final String old, final Predicate<byte[]> valid) {
    return new DialogText(gui, RENAME, NAME, old, string -> {
      final byte[] name = Token.token(string);
      return XMLToken.isNCName(name) ? valid.test(name) ? null : Util.info(NAME_CONFLICT_X, name) :
        Util.info(NAME_INVALID_X, name);
    }, null);
  }

  @Override
  public void action(final Object cmp) {
    // the check may be expensive
    final String string = text();
    if(string.equals(last)) return;
    last = string;
    final String error = check.apply(string);
    ok = error == null;
    if(ok) info.setText(warn != null ? warn.apply(string) : null, Msg.WARN);
    else info.setText(error, Msg.ERROR);
    enableOK(buttons, B_OK, ok);
  }

  @Override
  public void close() {
    // the text may not have been checked yet
    action(null);
    if(ok) super.close();
  }

  /**
   * Returns the entered text.
   * @return text without surrounding whitespace
   */
  public String text() {
    return text.getText().trim();
  }
}
