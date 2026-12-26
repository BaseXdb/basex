package org.basex.gui.layout;

import static org.basex.gui.layout.BaseXKeys.*;

import java.awt.*;
import java.awt.event.*;
import java.util.function.*;

import javax.swing.*;

import org.basex.gui.*;
import org.basex.gui.listener.*;

/**
 * Project-specific Popup menu implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @author Lukas Kircher
 */
public final class BaseXPopup extends JPopupMenu {
  /** Reference to the main window. */
  private final GUI gui;
  /** Popup commands. */
  private final GUICommand[] commands;
  /** Area of the component with its own popup menu (can be {@code null}). */
  private Predicate<Point> area;
  /** Popup menu of the area (can be {@code null}). */
  private BaseXPopup areaPopup;

  /**
   * Constructor.
   * @param comp component reference
   * @param commands associated commands
   */
  public BaseXPopup(final BaseXPanel comp, final GUICommand... commands) {
    this(comp, comp.gui, commands);
  }

  /**
   * Constructor.
   * @param comp component reference
   * @param gui gui reference
   * @param commands associated commands
   */
  public BaseXPopup(final JComponent comp, final GUI gui, final GUICommand... commands) {
    this(gui, commands);

    // both listeners must be implemented to support different platforms
    comp.addMouseListener(new MouseAdapter() {
      @Override
      public void mousePressed(final MouseEvent e) {
        if(!gui.blocked() && e.isPopupTrigger()) {
          final boolean inside = area != null && area.test(e.getPoint());
          (inside ? areaPopup : BaseXPopup.this).show(e.getComponent(), e.getX() - 10,
            e.getY() - 15);
        }
      }
      @Override
      public void mouseReleased(final MouseEvent e) {
        mousePressed(e);
      }
    });
    comp.addKeyListener((KeyPressedListener) e -> {
      if(!gui.blocked() && CONTEXT.is(e)) {
        show(e.getComponent(), 10, 10);
      } else {
        for(final GUICommand cmd : commands) {
          if(cmd instanceof final GUIPopupCmd popup) {
            for(final BaseXKeys sc : popup.shortcuts()) {
              if(sc.is(e)) {
                if(cmd.enabled(gui)) {
                  cmd.execute(gui);
                  e.consume();
                }
                return;
              }
            }
          }
        }
      }
    });
  }

  /**
   * Constructor for a popup menu without listeners.
   * @param gui gui reference
   * @param commands associated commands
   */
  private BaseXPopup(final GUI gui, final GUICommand... commands) {
    this.gui = gui;
    this.commands = commands;

    final StringBuilder mnemCache = new StringBuilder();
    for(final GUICommand cmd : commands) {
      if(cmd == null) {
        addSeparator();
      } else {
        final JMenuItem item = GUIMenu.newItem(cmd, gui, mnemCache);
        item.setAccelerator(BaseXLayout.keyStroke(cmd));
        // Enter chooses the highlighted item, even if it is the shortcut of another one
        item.getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ENTER"), "none");
        add(item);
      }
    }
  }

  /**
   * Assigns a popup menu to an area of the component.
   * @param test checks if a point is located in the area
   * @param cmds associated commands
   */
  public void area(final Predicate<Point> test, final GUICommand... cmds) {
    area = test;
    areaPopup = new BaseXPopup(gui, cmds);
  }

  @Override
  public void show(final Component comp, final int x, final int y) {
    final int cl = commands.length;
    for(int c = 0; c < cl; c++) {
      if(commands[c] != null) {
        final AbstractButton button = (AbstractButton) getComponent(c);
        button.setEnabled(commands[c].enabled(gui));
        button.setSelected(commands[c].selected(gui));
      }
    }
    super.show(comp, x, y);
  }
}
