package org.basex.gui.dialog;

import static org.basex.core.Text.*;

import java.awt.*;

import org.basex.gui.*;
import org.basex.gui.GUIConstants.Msg;
import org.basex.gui.layout.*;
import org.basex.query.debug.*;
import org.basex.query.parse.*;
import org.basex.util.*;

/**
 * Dialog for editing the properties of a breakpoint.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DialogBreakpoint extends BaseXDialog {
  /** Old breakpoint. */
  private final Breakpoint old;
  /** Condition. */
  private final BaseXTextField condition;
  /** Number of the first hit at which the query is stopped. */
  private final BaseXTextField hits;
  /** Expression whose result is output instead of stopping the query. */
  private final BaseXTextField message;
  /** Buttons. */
  private final BaseXBack buttons;
  /** Info label. */
  private final BaseXLabel info = new BaseXLabel(" ");

  /**
   * Constructor.
   * @param gui reference to the main window
   * @param line line number
   * @param breakpoint old breakpoint (can be {@code null})
   */
  public DialogBreakpoint(final GUI gui, final int line, final Breakpoint breakpoint) {
    super(gui, BREAKPOINT_CONDITION);
    old = breakpoint != null ? breakpoint : new Breakpoint("");
    condition = new BaseXTextField(this, old.condition());
    hits = new BaseXTextField(this, old.hits() > 1 ? "" + old.hits() : null);
    message = new BaseXTextField(this, old.message());

    final BaseXBack p = new BaseXBack(new TableLayout(7, 1, 0, 6));
    add(p, Util.info(STOP_IN_LINE_X, line), condition);
    add(p, STOP_AT_HIT, hits);
    add(p, SHOW_INSTEAD, message);
    p.add(info);
    set(p, BorderLayout.CENTER);

    buttons = okCancel();
    set(buttons, BorderLayout.SOUTH);
    action(null);
    finish();
  }

  /**
   * Adds a labeled text field.
   * @param p panel
   * @param label label
   * @param field text field
   */
  private void add(final BaseXBack p, final String label, final BaseXTextField field) {
    BaseXLayout.setWidth(field, gui.getWidth() / 4);
    p.add(new BaseXLabel(label + COL, false, true));
    p.add(field);
  }

  @Override
  public void action(final Object cmp) {
    String error = error(text(condition));
    if(error == null) error = error(text(message));
    if(error == null && !text(hits).isEmpty() && Strings.toInt(text(hits)) < 1)
      error = Util.info(INVALID_X, text(hits));
    ok = error == null;
    if(ok) info.setText(breakpoint().plain() ? NO_CONDITION : null, Msg.WARN);
    else info.setText(error, Msg.ERROR);
    enableOK(buttons, B_OK, ok);
  }

  @Override
  public void close() {
    // the texts may not have been checked yet
    action(null);
    if(ok) super.close();
  }

  /**
   * Returns the edited breakpoint.
   * @return breakpoint
   */
  public Breakpoint breakpoint() {
    return new Breakpoint(text(condition), Math.max(1, Strings.toInt(text(hits))), text(message),
      old.enabled());
  }

  /**
   * Returns the text of a field.
   * @param field text field
   * @return text without tabs, which separate the stored properties, and surrounding whitespace
   */
  private static String text(final BaseXTextField field) {
    return field.getText().replace('\t', ' ').trim();
  }

  /**
   * Returns the first syntax error of an expression.
   * @param expr expression (can be empty)
   * @return error message (can be {@code null})
   */
  private static String error(final String expr) {
    final SyntaxTree tree = QueryParser.parse(SyntaxTree.input(expr), false, false);
    if(expr.isEmpty() || tree.errors.isEmpty()) return null;
    final SyntaxError error = tree.errors.getFirst();
    return error.error().get(null, error.args()).getLocalizedMessage();
  }
}
