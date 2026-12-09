package org.basex.gui.dialog;

import static org.basex.core.Text.*;

import java.awt.*;
import java.awt.event.*;

import org.basex.core.*;
import org.basex.core.MainOptions.MainParser;
import org.basex.gui.*;
import org.basex.gui.layout.*;
import org.basex.io.*;
import org.basex.util.*;

/**
 * Parsing options dialog.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class DialogParsing extends BaseXBack {
  /** Parser options panels. */
  private final DialogParser[] parsers;

  /** Format label. */
  private final BaseXLabel label;
  /** Tabulators. */
  private final BaseXTabs tabs;
  /** Main window reference. */
  private final GUI gui;

  /** Currently chosen parser. */
  private MainParser parser;
  /** Current parser panel. */
  private BaseXBack panel;

  /**
   * Default constructor.
   * @param dialog dialog reference
   * @param tabs tabs
   */
  DialogParsing(final BaseXDialog dialog, final BaseXTabs tabs) {
    border(8, 8, 8, 0);
    gui = dialog.gui();
    this.tabs = tabs;
    label = new BaseXLabel().border(0, 0, 8, 0).large();

    final MainOptions opts = gui.context.options;
    parsers = new DialogParser[] { new DialogXmlParser(dialog, opts),
        new DialogHtmlParser(dialog, opts), new DialogJsonParser(dialog, opts),
        new DialogCsvParser(dialog, opts)
    };

    setLayout(new BorderLayout());
    addComponentListener(new ComponentAdapter() {
      @Override
      public void componentShown(final ComponentEvent e) {
        removeAll();
        label.setText(Util.info(PARSER_X, parser.name()));
        add(label, BorderLayout.NORTH);
        add(panel, BorderLayout.CENTER);
        revalidate();
        repaint();
      }
    });
  }

  /**
   * Sets the chosen parser.
   * @param mp parser
   */
  void setType(final MainParser mp) {
    parser = mp;
    final boolean raw = mp == MainParser.RAW;
    tabs.setEnabledAt(1, !raw);
    if(!raw) panel = parsers[mp.ordinal()];
  }

  /**
   * Adapts the parser options to the chosen input.
   * @param io input
   */
  void input(final IO io) {
    for(final DialogParser dp : parsers) dp.input(io);
  }

  /**
   * Reacts on user input.
   * @return result of check
   */
  boolean action() {
    update();
    boolean ok = true;
    for(final DialogParser dp : parsers) ok &= dp.action(panel == dp);
    return ok;
  }

  /**
   * Updates the parsing options.
   */
  private void update() {
    for(final DialogParser dp : parsers) dp.update();
  }

  /**
   * Sets the parsing options.
   */
  public void setOptions() {
    update();
    for(final DialogParser dp : parsers) dp.setOptions(gui);
  }
}
