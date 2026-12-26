package org.basex.gui.dialog;

import static org.basex.core.Text.*;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.function.*;

import javax.swing.*;

import org.basex.gui.*;
import org.basex.gui.layout.*;
import org.basex.gui.listener.*;
import org.basex.gui.view.editor.*;
import org.basex.io.*;
import org.basex.query.debug.*;
import org.basex.util.*;

/**
 * Dialog window with the breakpoints of all files. Changes take effect immediately.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DialogBreakpoints extends BaseXDialog {
  /** Maximum length of the displayed code. */
  private static final int MAX = 100;

  /** Entries. */
  private final JList<Entry> list = new JList<>();
  /** Button for enabling and disabling breakpoints. */
  private final BaseXButton disable;
  /** Button for deleting breakpoints. */
  private final BaseXButton delete;
  /** Lines and breakpoints, grouped by path. */
  private Map<String, Map<Integer, Breakpoint>> breakpoints;

  /**
   * Entry of the list.
   * @param file file
   * @param line line number
   * @param breakpoint breakpoint
   * @param code contents of the line
   */
  private record Entry(IOFile file, int line, Breakpoint breakpoint, String code) { }

  /**
   * Constructor.
   * @param gui reference to the main window
   */
  public DialogBreakpoints(final GUI gui) {
    super(gui, BREAKPOINTS);

    disable = new BaseXButton(this, DISABLE_BREAKPOINT);
    delete = new BaseXButton(this, DELETE);

    final Renderer renderer = new Renderer();
    list.setCellRenderer(renderer);
    list.addMouseListener((MouseClickedListener) e -> {
      final int index = list.locationToIndex(e.getPoint());
      if(index == -1 || !list.getCellBounds(index, index).contains(e.getPoint()) ||
          !SwingUtilities.isLeftMouseButton(e)) return;
      if(e.getX() < renderer.check.getPreferredSize().width) {
        disable(List.of(list.getModel().getElementAt(index)));
      } else if(e.getClickCount() == 2) {
        close();
      }
    });
    list.addKeyListener((KeyPressedListener) e -> {
      if(BaseXKeys.SPACE.is(e)) action(disable);
      else if(BaseXKeys.DELNEXT.is(e)) action(delete);
      else return;
      e.consume();
    });
    list.addListSelectionListener(e -> enableButtons());
    BaseXLayout.addInteraction(list, this);

    final JScrollPane scroll = new JScrollPane(list);
    BaseXLayout.setWidth(scroll, gui.getWidth() / 2);
    BaseXLayout.setHeight(scroll, list.getFont().getSize() * 20);
    set(scroll, BorderLayout.CENTER);
    set(newButtons(disable, delete), BorderLayout.SOUTH);

    refresh();
    list.setSelectedIndex(0);
    enableButtons();
    setResizable(true);
    finish();
  }

  @Override
  public void action(final Object source) {
    final List<Entry> entries = list.getSelectedValuesList();
    if(entries.isEmpty()) return;
    if(source == disable) disable(entries);
    else if(source == delete) update(entries, bp -> null);
  }

  @Override
  public void close() {
    final Entry entry = list.getSelectedValue();
    super.close();
    // files are opened after the dialog has been closed
    final EditorArea edit = entry != null ? gui.editor.open(entry.file) : null;
    if(edit != null) edit.gotoLine(entry.line);
  }

  /**
   * Enables or disables breakpoints, depending on the state of the first one.
   * @param entries entries
   */
  private void disable(final List<Entry> entries) {
    final boolean enabled = !entries.getFirst().breakpoint.enabled();
    update(entries, bp -> bp.enable(enabled));
  }

  /**
   * Updates breakpoints.
   * @param entries entries
   * @param update returns the new breakpoint, or {@code null} if it is to be deleted
   */
  private void update(final List<Entry> entries, final UnaryOperator<Breakpoint> update) {
    final HashSet<IOFile> files = new HashSet<>();
    for(final Entry entry : entries) {
      breakpoints.get(entry.file.path()).computeIfPresent(entry.line, (l, bp) -> update.apply(bp));
      files.add(entry.file);
    }
    for(final IOFile file : files) gui.editor.breakpoints(file, breakpoints.get(file.path()));

    final int[] selected = list.getSelectedIndices();
    refresh();
    list.setSelectedIndices(selected);
    if(list.isSelectionEmpty()) list.setSelectedIndex(list.getModel().getSize() - 1);
  }

  /**
   * Refreshes the list.
   */
  private void refresh() {
    breakpoints = gui.editor.allBreakpoints();
    final ArrayList<Entry> entries = new ArrayList<>();
    breakpoints.forEach((path, map) -> {
      if(map.isEmpty()) return;
      final IOFile file = new IOFile(path);
      final EditorArea edit = gui.editor.editor(file);
      final String[] lines = Token.string(edit != null ? edit.getText() :
        ProjectCode.contents(file)).split("\n");
      map.forEach((line, breakpoint) -> entries.add(new Entry(file, line, breakpoint,
        line > lines.length ? "" : Token.string(Token.chop(Token.token(lines[line - 1].trim()),
        MAX)))));
    });
    list.setListData(entries.toArray(Entry[]::new));
  }

  /**
   * Enables or disables the buttons.
   */
  private void enableButtons() {
    final boolean enabled = !list.isSelectionEmpty();
    disable.setEnabled(enabled);
    delete.setEnabled(enabled);
  }

  /**
   * Renderer for entries: state, position, code, condition and path.
   */
  private static final class Renderer extends BaseXFileRenderer<Entry> {
    /** State. */
    private final JCheckBox check = new JCheckBox();

    /**
     * Constructor.
     */
    private Renderer() {
      check.setOpaque(false);
      main.add(check, 0);
    }

    @Override
    protected void render(final Entry entry) {
      final boolean enabled = entry.breakpoint.enabled();
      check.setSelected(enabled);
      set(entry.file, entry.file.location(entry.line), entry.code, entry.breakpoint.info());
      details.setForeground(enabled ? GUIConstants.purple : GUIConstants.middleGray);
      if(!enabled) {
        title.setForeground(GUIConstants.middleGray);
        contents.setForeground(GUIConstants.middleGray);
      }
    }
  }
}
