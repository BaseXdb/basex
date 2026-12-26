package org.basex.gui.view.editor;

import static org.basex.util.Token.*;

import java.awt.*;

import javax.swing.*;
import javax.swing.tree.*;

import org.basex.gui.*;

/**
 * Renderer for the variables of a debugged query: name, value and type.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class DebugRenderer extends JPanel implements TreeCellRenderer {
  /** Maximum length of a type string. */
  private static final int MAX_TYPE = 32;

  /** Name. */
  private final JLabel name = new JLabel();
  /** Value. */
  private final JLabel string = new JLabel();
  /** Type. */
  private final JLabel type = new JLabel();

  /**
   * Constructor.
   */
  DebugRenderer() {
    super(new FlowLayout(FlowLayout.LEFT, 0, 0));
    // values must not be interpreted as HTML
    for(final JLabel label : new JLabel[] { name, string, type }) {
      label.putClientProperty("html.disable", Boolean.TRUE);
      add(label);
    }
  }

  @Override
  public Component getTreeCellRendererComponent(final JTree tree, final Object value,
      final boolean selected, final boolean expanded, final boolean leaf, final int row,
      final boolean focus) {

    final Font font = tree.getFont();
    name.setFont(font.deriveFont(Font.BOLD));
    string.setFont(font);
    type.setFont(font);

    final Color color = selected ? UIManager.getColor("Tree.selectionForeground") :
      GUIConstants.textColor;
    setOpaque(selected);
    setBackground(UIManager.getColor("Tree.selectionBackground"));
    name.setForeground(color);
    string.setForeground(color);
    type.setForeground(selected ? color : GUIConstants.middleGray);
    setToolTipText(null);

    // the root node is not visible
    if(value instanceof final DebugNode node) {
      final boolean group = node.string.isEmpty(), error = !group && node.type.isEmpty();
      name.setText(group ? node.name : node.name + ": ");
      string.setText(node.string);
      type.setText(node.type.isEmpty() ? "" : "  " + string(chop(token(node.type), MAX_TYPE)));
      if(node.type.length() > MAX_TYPE) setToolTipText(node.type);
      if(!selected && (error || node.changed)) (group ? name : string).setForeground(
          error ? GUIConstants.red : GUIConstants.blue);
    }
    return this;
  }
}
