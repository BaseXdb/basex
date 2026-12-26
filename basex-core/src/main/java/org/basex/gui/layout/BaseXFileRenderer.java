package org.basex.gui.layout;

import java.awt.*;

import javax.swing.*;

import org.basex.core.*;
import org.basex.gui.*;
import org.basex.io.*;

/**
 * Renderer for list entries that refer to files. An entry consists of a title, contents, details
 * and the reversed path of the file; the full path is shown as tooltip.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param <E> type of the entries
 */
public abstract class BaseXFileRenderer<E> extends JPanel implements ListCellRenderer<E> {
  /** Components that are never clipped. */
  protected final JPanel main = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
  /** Title. */
  protected final JLabel title = new JLabel();
  /** Contents. */
  protected final JLabel contents = new JLabel();
  /** Details. */
  protected final JLabel details = new JLabel();
  /** Reversed path. */
  private final JLabel path = new JLabel();
  /** All labels. */
  private final JLabel[] labels = { title, contents, details, path };
  /** File of the current entry (can be {@code null}). */
  private IOFile file;

  /**
   * Constructor.
   */
  protected BaseXFileRenderer() {
    this(true);
  }

  /**
   * Constructor.
   * @param paths show paths
   */
  protected BaseXFileRenderer(final boolean paths) {
    super(new BorderLayout());
    setBorder(BaseXLayout.border(1, 1, 1, 1));
    // code must not be interpreted as HTML
    for(final JLabel label : labels) {
      label.putClientProperty("html.disable", Boolean.TRUE);
    }
    main.setOpaque(false);
    main.add(title);
    main.add(contents);
    main.add(details);
    add(main, BorderLayout.WEST);
    // the path is clipped if there is not enough space
    path.setPreferredSize(new Dimension());
    if(paths) add(path, BorderLayout.CENTER);
  }

  /**
   * Assigns the components of an entry.
   * @param value entry
   */
  protected abstract void render(E value);

  /**
   * Assigns the strings of an entry.
   * @param io file (can be {@code null})
   * @param name title
   * @param text contents (can be empty)
   * @param info details (can be empty)
   */
  protected final void set(final IOFile io, final String name, final String text,
      final String info) {
    title.setText(name);
    contents.setText(text.isEmpty() ? "" : Text.MIDDOT + text);
    details.setText(info.isEmpty() ? "" : Text.MIDDOT + info);
    // successive entries often refer to the same file
    if(io != file) path.setText(io == null ? "" : Text.MIDDOT + BaseXLayout.reversePath(io));
    file = io;
  }

  @Override
  public Component getListCellRendererComponent(final JList<? extends E> list, final E value,
      final int index, final boolean selected, final boolean focus) {

    title.setForeground(GUIConstants.textColor);
    contents.setForeground(GUIConstants.textColor);
    details.setForeground(GUIConstants.gray);
    path.setForeground(GUIConstants.gray);
    // default colors can be changed, but are ignored if the entry is selected
    render(value);
    setBackground(selected ? list.getSelectionBackground() : list.getBackground());
    for(final JLabel label : labels) {
      label.setFont(list.getFont());
      if(selected) label.setForeground(list.getSelectionForeground());
    }
    if(!contents.getText().isEmpty()) BaseXLayout.boldFont(title);
    return this;
  }

  @Override
  public String getToolTipText() {
    return file == null ? null : BaseXLayout.info(file, true);
  }
}
