package org.basex.gui.text;

import static org.basex.gui.GUIConstants.*;
import static org.basex.gui.layout.BaseXKeys.*;

import java.awt.*;
import java.awt.event.*;
import java.util.*;

import javax.swing.*;

import org.basex.gui.*;
import org.basex.gui.layout.*;
import org.basex.util.list.*;

/**
 * Popup window with the candidates of a code completion.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class CompletionPopup extends TextPopup {
  /** Minimum number of characters to show. */
  private static final int MINCHARS = 10;
  /** Size of the edges for resizing the popup. */
  private static final int EDGE = 4;

  /** Candidates. */
  private final DefaultListModel<Completion> model = new DefaultListModel<>();
  /** Displayed candidates. */
  private final JList<Completion> list = new JList<>(model);
  /** Candidates that start a new group. */
  private BoolList groups;
  /** Matched string (lower case). */
  private String input = "";
  /** Font for matched characters. */
  private Font boldFont;
  /** Start position of the completed string. */
  private int start;

  /**
   * Constructor.
   * @param panel text panel
   */
  CompletionPopup(final TextPanel panel) {
    super(panel, false);
    list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    list.setCellRenderer(new CandidateRenderer());
    list.setBackground(paleGray);
    list.setCursor(CURSORARROW);
    list.addMouseListener(new MouseAdapter() {
      @Override
      public void mousePressed(final MouseEvent e) {
        final Point point = e.getPoint();
        final int index = list.locationToIndex(point);
        // the nearest candidate is returned for clicks below the last one
        if(index != -1 && list.getCellBounds(index, index).contains(point)) {
          list.setSelectedIndex(index);
          insert();
        }
      }
    });
  }

  @Override
  void timeout() {
    panel.complete(false);
  }

  /**
   * Returns the start position of the completed string.
   * @return position
   */
  int start() {
    return start;
  }

  /**
   * Shows the popup below the specified position.
   * @param candidates candidates
   * @param word completed string
   * @param strt start position of the completed string
   * @param point position, relative to the text panel
   */
  void show(final ArrayList<Completion> candidates, final String word, final int strt,
      final Point point) {
    hide();
    model.clear();
    start = strt;
    update(candidates, word);
    open(point);
  }

  @Override
  Component content() {
    final JScrollPane pane = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
      ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    pane.setBorder(border(0, 0, EDGE, EDGE));
    pane.setBackground(paleGray);
    pane.getVerticalScrollBar().setCursor(CURSORARROW);
    final Resizer resizer = new Resizer();
    pane.addMouseListener(resizer);
    pane.addMouseMotionListener(resizer);
    return pane;
  }

  /**
   * Assigns new candidates and adopts the size of the popup.
   * @param candidates candidates, separated by {@code null} references
   * @param word completed string
   */
  void update(final ArrayList<Completion> candidates, final String word) {
    // a candidate that was selected by the user is preserved
    final Completion selected = list.getSelectedIndex() > 0 ? list.getSelectedValue() : null;
    input = word.toLowerCase(Locale.ENGLISH);
    final ArrayList<Completion> values = new ArrayList<>(candidates.size());
    groups = new BoolList(candidates.size());
    boolean group = false;
    for(final Completion candidate : candidates) {
      if(candidate == null) {
        group = true;
      } else {
        values.add(candidate);
        groups.add(group);
        group = false;
      }
    }
    model.clear();
    model.addAll(values);

    // assign a fixed cell size: the list must not measure every single candidate
    final Font f = list.getFont().deriveFont((float) popupFontSize);
    boldFont = f.deriveFont(Font.BOLD);
    list.setFont(f);
    list.setFixedCellHeight(list.getFontMetrics(f).getHeight());
    final int index = Math.max(0, values.indexOf(selected));
    list.setSelectedIndex(index);
    final int[] size = panel.gui.gopts.get(GUIOptions.COMPLETIONSIZE);
    resize(size[0], size[1]);
    list.ensureIndexIsVisible(index);
  }

  /**
   * Stores and adopts the size of the popup.
   * @param chars number of characters
   * @param rows maximum number of rows
   */
  private void resize(final int chars, final int rows) {
    final int c = Math.max(MINCHARS, chars), r = Math.max(1, rows);
    panel.gui.gopts.set(GUIOptions.COMPLETIONSIZE, new int[] { c, r });
    list.setFixedCellWidth(charWidth() * c);
    list.setVisibleRowCount(Math.min(model.getSize(), r));
    list.revalidate();
    pack();
  }

  /**
   * Returns the width of a character.
   * @return width
   */
  private int charWidth() {
    return list.getFontMetrics(list.getFont()).charWidth('a');
  }

  /**
   * Processes a key event.
   * @param e key event
   * @return {@code true} if the event was processed
   */
  boolean key(final KeyEvent e) {
    if(ESCAPE.is(e)) {
      hide();
    } else if(ENTER.is(e) || TAB.is(e)) {
      insert();
    } else {
      // a single candidate cannot be navigated: the key is processed by the text panel
      return model.getSize() > 1 && !MOVEDOWN.is(e) && !MOVEUP.is(e) && BaseXLayout.scroll(list, e);
    }
    return true;
  }

  /**
   * Inserts the selected candidate.
   */
  private void insert() {
    final Completion candidate = list.getSelectedValue();
    hide();
    if(candidate != null) panel.complete(candidate, start);
  }

  /**
   * Returns the displayed label of a candidate.
   * @param candidate candidate
   * @return label
   */
  private static String label(final Completion candidate) {
    // line breaks of multi-line candidates are indicated by a symbol
    return candidate.label().replace("\n", "⏎");
  }

  /** Resizes the popup if its right or bottom edge is dragged. */
  private final class Resizer extends MouseAdapter {
    /** Type of the resize cursor. */
    private int type;
    /** Screen position at which dragging was started. */
    private Point origin;
    /** Popup size at the start (characters, rows). */
    private int[] size;

    @Override
    public void mouseMoved(final MouseEvent e) {
      final Component pane = e.getComponent();
      // the corner is enlarged to simplify diagonal resizing
      final int x = pane.getWidth() - e.getX(), y = pane.getHeight() - e.getY(), c = EDGE * 4;
      type = x <= c && y <= c ? Cursor.SE_RESIZE_CURSOR : x <= EDGE + 1 ? Cursor.E_RESIZE_CURSOR :
        y <= EDGE + 1 ? Cursor.S_RESIZE_CURSOR : Cursor.DEFAULT_CURSOR;
      pane.setCursor(Cursor.getPredefinedCursor(type));
    }

    @Override
    public void mousePressed(final MouseEvent e) {
      mouseMoved(e);
      origin = e.getLocationOnScreen();
      size = panel.gui.gopts.get(GUIOptions.COMPLETIONSIZE);
    }

    @Override
    public void mouseDragged(final MouseEvent e) {
      if(type == Cursor.DEFAULT_CURSOR) return;

      int chars = size[0], rows = size[1];
      if(type != Cursor.S_RESIZE_CURSOR) {
        chars += Math.round((e.getXOnScreen() - origin.x) / (float) charWidth());
      }
      if(type != Cursor.E_RESIZE_CURSOR) {
        final int count = model.getSize();
        rows = Math.min(count, rows) +
          Math.round((e.getYOnScreen() - origin.y) / (float) list.getFixedCellHeight());
        // the maximum is only reduced if candidates are hidden
        if(rows >= count) rows = Math.max(size[1], rows);
      }
      resize(chars, rows);
    }
  }

  /** Renderer that highlights the matched characters of a candidate. */
  private final class CandidateRenderer extends JComponent implements ListCellRenderer<Completion> {
    /** Label of the rendered candidate. */
    private String label = "";
    /** Additional information on the rendered candidate. */
    private String info = "";
    /** Indicates if the candidate is selected. */
    private boolean selected;
    /** Indicates if the candidate starts a new group. */
    private boolean group;

    @Override
    public Component getListCellRendererComponent(final JList<? extends Completion> lst,
        final Completion value, final int index, final boolean sel, final boolean focus) {
      label = label(value);
      info = value.info();
      selected = sel;
      group = groups.get(index);
      return this;
    }

    @Override
    protected void paintComponent(final Graphics g) {
      BaseXLayout.hints(g);

      final int w = getWidth(), h = getHeight();
      g.setColor(selected ? list.getSelectionBackground() : list.getBackground());
      g.fillRect(0, 0, w, h);
      if(group) {
        g.setColor(lightGray);
        g.drawLine(0, 0, w, 0);
      }
      g.setColor(selected ? list.getSelectionForeground() : textColor);

      final FontMetrics fm = g.getFontMetrics(boldFont);
      final int y = (h - fm.getHeight()) / 2 + fm.getAscent();

      // draw the matched characters in bold; longer labels are clipped
      final int ll = label.length(), il = input.length();
      int x = MARGIN, i = 0, s = 0;
      boolean bold = false;
      for(int l = 0; l < ll; l++) {
        final boolean match = i < il && Character.toLowerCase(label.charAt(l)) == input.charAt(i);
        if(match) i++;
        if(match != bold) {
          x = draw(g, label.substring(s, l), x, y, bold);
          s = l;
          bold = match;
        }
      }
      x = draw(g, label.substring(s), x, y, bold);
      g.setColor(gray);
      draw(g, info, x, y, false);
    }

    /**
     * Draws a string and returns the next horizontal position.
     * @param g graphics reference
     * @param string string
     * @param x horizontal position
     * @param y vertical position
     * @param bold bold flag
     * @return horizontal position
     */
    private int draw(final Graphics g, final String string, final int x, final int y,
        final boolean bold) {
      if(string.isEmpty()) return x;
      g.setFont(bold ? boldFont : list.getFont());
      g.drawString(string, x, y);
      return x + BaseXLayout.width(g, string);
    }
  }
}
