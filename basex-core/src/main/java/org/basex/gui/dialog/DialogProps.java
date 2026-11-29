package org.basex.gui.dialog;

import static org.basex.core.Text.*;

import java.awt.*;

import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.data.*;
import org.basex.gui.*;
import org.basex.gui.layout.*;
import org.basex.gui.text.*;
import org.basex.index.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Database properties dialog.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DialogProps extends BaseXDialog {
  /** Help texts. */
  private static final String[] HELP = {
    "", "", H_PATH_INDEX, H_TEXT_INDEX, H_ATTR_INDEX, H_TOKEN_INDEX, ""
  };
  /** Index types. */
  private static final IndexType[] TYPES = {
    IndexType.ELEMNAME, IndexType.ATTRNAME, IndexType.PATH, IndexType.TEXT, IndexType.ATTRIBUTE,
    IndexType.TOKEN, IndexType.FULLTEXT
  };
  /** Label strings. */
  private static final String[] LABELS = {
    ELEMENTS, ATTRIBUTES, PATH_INDEX, TEXT_INDEX, ATTRIBUTE_INDEX, TOKEN_INDEX, FULLTEXT_INDEX
  };

  /** Full-text tab. */
  private final BaseXBack ftPanel;
  /** Name tab. */
  private final BaseXBack namesPanel;
  /** Paths tab. */
  private final BaseXBack pathsPanel;
  /** Indexes tab. */
  private final BaseXBack indexesPanel;
  /** Versions for which the index information was requested. */
  private final int[] requested = new int[LABELS.length];
  /** Version of the database state, incremented after updates. */
  private int version;
  /** Number of running index info computations. */
  private int running;
  /** Tabbed pane. */
  private final BaseXTabs tabs;
  /** Options dialog. */
  private final DialogOptions optionsPanel;
  /** Index information panel. */
  private final TextPanel[] infos = new TextPanel[LABELS.length];
  /** Database info. */
  private final TextPanel dbInfo;
  /** Namespace info. */
  private final TextPanel nsInfo;

  /** Optimize button. */
  private final BaseXButton optimize;
  /** Optimize all button. */
  private final BaseXButton optimizeAll;

  /** Index labels. */
  private final BaseXLabel[] labels = new BaseXLabel[LABELS.length];
  /** Index buttons. */
  private final BaseXButton[] buttons = new BaseXButton[LABELS.length];
  /** Index panels. */
  private final BaseXBack[] panels = new BaseXBack[LABELS.length];
  /** Index creation panels. */
  private final DialogIndex[] indexes = new DialogIndex[LABELS.length];

  /** Add panel. */
  DialogPut addPanel;
  /** Resource panel (can be {@code null}). */
  DialogResources resources;

  /**
   * Default constructor.
   * @param gui reference to the main window
   */
  public DialogProps(final GUI gui) {
    super(gui, DB_PROPS);

    panel.setLayout(new BorderLayout(5, 0));

    // resource tree
    resources = new DialogResources(this);
    resources.setPreferredSize(new Dimension(300, 1));
    set(resources, BorderLayout.WEST);

    // tabs
    addPanel = new DialogPut(this);
    addPanel.border(8);

    final int ll = LABELS.length;
    for(int l = 0; l < ll; l++) {
      labels[l] = new BaseXLabel(LABELS[l]).large();
      panels[l] = new BaseXBack(new BorderLayout(0, 4));
      BaseXLayout.setWidth(panels[l], 600);
      infos[l] = new TextPanel(this, PLEASE_WAIT_D);
    }
    // create/drop buttons for value indexes
    for(int l = 0; l < ll; l++) {
      if(!TYPES[l].value()) continue;
      buttons[l] = new BaseXButton(this, " ");
      BaseXLayout.setHeight(panels[l], 160);
    }
    final Data data = gui.context.data();

    // alternative panels
    indexes[IndexType.TEXT.ordinal()] = new DialogValues(this, IndexType.TEXT);
    indexes[IndexType.ATTRIBUTE.ordinal()] = new DialogValues(this, IndexType.ATTRIBUTE);
    indexes[IndexType.TOKEN.ordinal()] = new DialogValues(this, IndexType.TOKEN);
    indexes[IndexType.FULLTEXT.ordinal()] = new DialogFT(this, false);

    // name indexes
    namesPanel = new BaseXBack(new GridLayout(2, 1, 0, 8)).border(8);
    namesPanel.add(panels[IndexType.ELEMNAME.ordinal()]);
    namesPanel.add(panels[IndexType.ATTRNAME.ordinal()]);
    // path index
    pathsPanel = panels[IndexType.PATH.ordinal()].border(8);
    // indexes
    indexesPanel = new BaseXBack(new GridLayout(3, 1, 0, 8)).border(8);
    indexesPanel.add(panels[IndexType.TEXT.ordinal()]);
    indexesPanel.add(panels[IndexType.ATTRIBUTE.ordinal()]);
    indexesPanel.add(panels[IndexType.TOKEN.ordinal()]);
    // full-text index
    ftPanel = panels[IndexType.FULLTEXT.ordinal()].border(8);

    // info panel
    final BaseXBack infoPanel = new BaseXBack(new GridLayout(2, 1)).border(8);

    final BaseXBack dbPanel = new BaseXBack(new BorderLayout());
    final BaseXLabel db = new BaseXLabel().border(0, 0, 6, 0).large();
    dbPanel.add(db.setChoppedText(DATABASE + COLS + data.meta.name), BorderLayout.NORTH);

    dbInfo = new TextPanel(this);
    dbInfo.setPreferredSize(new Dimension(600, 1));
    dbPanel.add(new SearchEditor(gui, dbInfo), BorderLayout.CENTER);

    final BaseXBack nsPanel = new BaseXBack(new BorderLayout());
    nsPanel.add(new BaseXLabel(NAMESPACES).border(0, 0, 6, 0).large(), BorderLayout.NORTH);

    nsInfo = new TextPanel(this);
    nsInfo.setPreferredSize(new Dimension(600, 1));
    nsPanel.add(new SearchEditor(gui, nsInfo), BorderLayout.CENTER);

    infoPanel.add(dbPanel);
    infoPanel.add(nsPanel);

    // options panel
    optionsPanel = new DialogOptions(this, data);

    final BaseXBack tabsPanel = new BaseXBack(new BorderLayout());
    tabs = new BaseXTabs(this);
    tabs.addTab(RESOURCES, addPanel);
    tabs.addTab(NAMES, namesPanel);
    tabs.addTab(PATHS, pathsPanel);
    tabs.addTab(INDEXES, indexesPanel);
    tabs.addTab(FULLTEXT, ftPanel);
    tabs.addTab(OPTIONS, optionsPanel);
    tabs.addTab(INFORMATION, infoPanel);

    tabs.addChangeListener(evt -> updateInfo());
    tabsPanel.add(tabs, BorderLayout.CENTER);

    optimize = new BaseXButton(this, OPTIMIZE);
    optimizeAll = new BaseXButton(this, OPTIMIZE_ALL);
    tabsPanel.add(newButtons(optimize, optimizeAll), BorderLayout.SOUTH);

    set(tabsPanel, BorderLayout.CENTER);

    action(this);
    setResizable(true);
    finish();
  }

  /**
   * Updates the currently visible index panel.
   */
  private void updateInfo() {
    final Object o = tabs.getSelectedComponent();
    final IntList il = new IntList();
    if(o == namesPanel) {
      il.add(IndexType.ELEMNAME.ordinal());
      il.add(IndexType.ATTRNAME.ordinal());
    } else if(o == pathsPanel) {
      il.add(IndexType.PATH.ordinal());
    } else if(o == indexesPanel) {
      il.add(IndexType.TEXT.ordinal());
      il.add(IndexType.ATTRIBUTE.ordinal());
      il.add(IndexType.TOKEN.ordinal());
    } else if(o == ftPanel) {
      il.add(IndexType.FULLTEXT.ordinal());
    }

    final Data data = gui.context.data();
    final boolean[] val = {
      true, true, true, data.meta.textindex, data.meta.attrindex, data.meta.tokenindex,
      data.meta.ftindex
    };
    final int is = il.size();
    for(int i = 0; i < is; i++) {
      final int idx = il.get(i), v = version;
      if(requested[idx] == v) continue;
      requested[idx] = v;

      running++;
      enableButtons();
      new GUIWorker<byte[]>() {
        @Override
        protected byte[] doInBackground() {
          try {
            return val[idx] ? data.info(TYPES[idx], gui.context.options) :
              Token.token(HELP[idx]);
          } catch(final RuntimeException ex) {
            Util.stack(ex);
            return Token.token(Util.message(ex));
          }
        }

        @Override
        protected void done(final byte[] info) {
          if(v == version) infos[idx].setText(info);
          running--;
          enableButtons();
        }

        @Override
        protected void failed(final Exception ex) {
          super.failed(ex);
          running--;
          enableButtons();
        }
      }.execute();
    }
  }

  /**
   * Enables the buttons that update the database if no index information is being computed.
   */
  private void enableButtons() {
    final Data data = gui.context.data();
    final boolean idle = running == 0;
    for(final BaseXButton button : buttons) {
      if(button != null) button.setEnabled(idle);
    }
    buttons[IndexType.FULLTEXT.ordinal()].setEnabled(idle && !data.inMemory());
    optimize.setEnabled(idle && !data.meta.uptodate);
    optimizeAll.setEnabled(idle && !data.inMemory());
  }

  /**
   * Adds index information to the specified panel and tab.
   * @param i index offset
   * @param alt alternative body component (if {@code null}, {@link #infos} will be displayed)
   */
  private void add(final int i, final BaseXBack alt) {
    final BaseXBack header = new BaseXBack(new BorderLayout(8, 0));
    header.add(labels[i], BorderLayout.WEST);
    if(buttons[i] != null) header.add(buttons[i], BorderLayout.EAST);
    panels[i].removeAll();
    panels[i].add(header, BorderLayout.NORTH);
    panels[i].add(alt != null ? alt : new SearchEditor(gui, infos[i]), BorderLayout.CENTER);
    panels[i].revalidate();
    panels[i].repaint();
  }

  @Override
  public void action(final Object cmp) {
    if(resources == null) return;

    final Data data = gui.context.data();
    final boolean[] exists = { true, true, true, data.meta.textindex, data.meta.attrindex,
        data.meta.tokenindex, data.meta.ftindex };

    Command cmd = null;
    if(cmp == optimize) {
      cmd = new Optimize();
    } else if(cmp == optimizeAll) {
      if(!optionsPanel.action()) return;
      cmd = new OptimizeAll();
      optionsPanel.setOptions(data);
    } else {
      final int bl = buttons.length;
      for(int b = 0; b < bl; b++) {
        if(cmp == buttons[b]) {
          if(exists[b]) {
            if(!confirmDestructive(gui, Util.info(DROPPING_INDEX_X, LABELS[b]))) return;
            cmd = new DropIndex(TYPES[b]);
          } else {
            cmd = new CreateIndex(TYPES[b]);
            indexes[b].setOptions();
          }
          infos[b].setText(PLEASE_WAIT_D);
        }
      }
    }
    if(cmd != null) {
      DialogProgress.execute(this, cmd);
      return;
    }

    resources.action(cmp);
    addPanel.action(cmp);

    final boolean outofdate = !data.meta.uptodate;
    if(cmp == this) {
      final int ll = LABELS.length;
      for(int l = 0; l < ll; l++) {
        // structural index/statistics?
        // updates labels and info panels
        labels[l].setText(!TYPES[l].value() && outofdate
            ? LABELS[l] + " (" + OUT_OF_DATE + ')' : LABELS[l]);
        // update button
        if(buttons[l] != null) buttons[l].setText(exists[l] ? DROP : CREATE);
        add(l, indexes[l] == null || exists[l] ? null : indexes[l]);
      }
      version++;
      updateInfo();
    }

    for(final DialogIndex index : indexes) {
      if(index != null) index.action(true);
    }

    dbInfo.setText(InfoDB.db(data, true, false));
    nsInfo.setText(data.nspaces.info());

    enableButtons();
  }

  @Override
  public void close() {
    for(final DialogIndex index : indexes) {
      if(index != null) index.setOptions();
    }
    super.close();
  }

  @Override
  public void dispose() {
    resources = null;
    addPanel = null;
    super.dispose();
  }
}
