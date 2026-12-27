package org.basex.gui.dialog;

import static org.basex.core.Text.*;

import java.awt.*;

import org.basex.gui.*;
import org.basex.gui.layout.*;

/**
 * Dialog for cleaning up XQuery code.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DialogCleanUp extends BaseXDialog {
  /** Cleanups. */
  private final BaseXCheckBox[] cleanups;

  /**
   * Default constructor.
   * @param gui reference to the main window
   */
  public DialogCleanUp(final GUI gui) {
    super(gui, CLEAN_UP);

    final GUIOptions gopts = gui.gopts;
    cleanups = new BaseXCheckBox[] {
      new BaseXCheckBox(this, ADD_MISSING_IMPORTS, GUIOptions.CLEANMISSING, gopts),
      new BaseXCheckBox(this, REMOVE_UNUSED_CODE, GUIOptions.CLEANCODE, gopts),
      new BaseXCheckBox(this, ORGANIZE_IMPORTS, GUIOptions.CLEANIMPORTS, gopts),
      new BaseXCheckBox(this, REMOVE_UNUSED_NS, GUIOptions.CLEANNS, gopts),
      new BaseXCheckBox(this, NORMALIZE_QUOTES, GUIOptions.CLEANQUOTES, gopts),
      new BaseXCheckBox(this, UPDATE_XQDOC, GUIOptions.CLEANDOC, gopts),
      new BaseXCheckBox(this, FORMAT, GUIOptions.CLEANFORMAT, gopts)
    };
    final BaseXBack p = new BaseXBack(new RowLayout());
    for(final BaseXCheckBox cleanup : cleanups) p.add(cleanup);
    set(p, BorderLayout.CENTER);
    set(okCancel(), BorderLayout.SOUTH);
    finish();
  }

  @Override
  public void close() {
    for(final BaseXCheckBox cleanup : cleanups) cleanup.assign();
    super.close();
  }
}
