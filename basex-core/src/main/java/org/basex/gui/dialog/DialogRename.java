package org.basex.gui.dialog;

import static org.basex.core.Text.*;

import java.awt.*;
import java.util.function.*;

import org.basex.gui.*;
import org.basex.gui.GUIConstants.Msg;
import org.basex.gui.layout.*;
import org.basex.util.*;

/**
 * Dialog for renaming a function, type or variable.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DialogRename extends BaseXDialog {
  /** New name. */
  private final BaseXTextField name;
  /** Check for conflicts. */
  private final Predicate<byte[]> check;
  /** Buttons. */
  private final BaseXBack buttons;
  /** Info label. */
  private final BaseXLabel info;
  /** Last checked name (can be {@code null}). */
  private byte[] last;

  /**
   * Constructor.
   * @param gui reference to the main window
   * @param old old name
   * @param check returns {@code false} if a valid name conflicts with another one
   */
  public DialogRename(final GUI gui, final String old, final Predicate<byte[]> check) {
    super(gui, RENAME);
    this.check = check;

    name = new BaseXTextField(this, old);
    BaseXLayout.setWidth(name, gui.getWidth() / 5);
    info = new BaseXLabel(" ");

    final BaseXBack p = new BaseXBack(new BorderLayout(0, 8));
    p.add(name, BorderLayout.NORTH);
    p.add(info, BorderLayout.CENTER);
    set(p, BorderLayout.CENTER);

    buttons = newButtons(B_OK, B_CANCEL);
    set(buttons, BorderLayout.SOUTH);
    action(null);
    finish();
  }

  @Override
  public void action(final Object cmp) {
    // the check may be expensive
    final byte[] nm = name();
    if(Token.eq(nm, last)) return;
    last = nm;
    final boolean valid = XMLToken.isNCName(nm);
    ok = valid && check.test(nm);
    info.setText(ok || nm.length == 0 ? null :
      Util.info(valid ? NAME_CONFLICT_X : NAME_INVALID_X, nm), Msg.ERROR);
    enableOK(buttons, B_OK, ok);
  }

  @Override
  public void close() {
    // the name may not have been checked yet
    action(null);
    if(ok) super.close();
  }

  /**
   * Returns the new name.
   * @return name
   */
  public byte[] name() {
    return Token.token(name.getText().trim());
  }
}
