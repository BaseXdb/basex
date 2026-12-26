package org.basex.gui.layout;

import static org.basex.gui.GUIConstants.*;
import static org.basex.gui.layout.BaseXKeys.*;
import static org.basex.util.Token.*;

import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.dnd.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import java.text.*;
import java.util.*;
import java.util.List;
import java.util.function.*;

import javax.swing.*;
import javax.swing.border.*;

import org.basex.core.*;
import org.basex.gui.*;
import org.basex.gui.dialog.*;
import org.basex.gui.listener.*;
import org.basex.gui.text.*;
import org.basex.io.*;
import org.basex.util.*;

/**
 * This class provides static layout and paint helper methods which are used all over
 * the GUI.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class BaseXLayout {
  /** Desktop hints. */
  private static final Map<?, ?> HINTS = (Map<?, ?>)
    Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints");
  /** Flag for adding rendering hints. */
  private static boolean hints = true;

  /** Shortcut string for meta key (short-circuited, for headless tests). */
  private static final String META = GraphicsEnvironment.isHeadless() ||
      Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx() == InputEvent.CTRL_DOWN_MASK ?
      "ctrl" : "meta";

  /** Key listener for global shortcuts (can be {@code null}). */
  private static KeyListener keys;
  /** Client property key for the default button of a component. */
  private static final String DEFAULT_BUTTON = "defaultButton";

  /** Private constructor. */
  private BaseXLayout() { }

  /**
   * If enabled, focuses the specified component.
   * @param comp component to be focused
   */
  static void focus(final Component comp) {
    final GUI gui = (GUI) SwingUtilities.getAncestorOfClass(GUI.class, comp);
    if(gui == null) return;
    if(gui.gopts.get(GUIOptions.MOUSEFOCUS) && comp.isEnabled()) comp.requestFocusInWindow();
  }

  /**
   * Set desktop hints (not supported by all platforms).
   * @param g graphics reference
   */
  public static void hints(final Graphics g) {
    if(HINTS != null && hints) {
      try {
        ((Graphics2D) g).addRenderingHints(HINTS);
      } catch(final Exception ex) {
        Util.stack(ex);
        hints = false;
      }
    }
  }

  /**
   * Activates graphics antialiasing.
   * @param g graphics reference
   */
  public static void antiAlias(final Graphics g) {
    final Graphics2D g2 = (Graphics2D) g;
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
  }

  /**
   * Chooses the antialiasing renderer.
   * @param g graphics reference
   * @param type antialiasing type
   */
  public static void antiAlias(final Graphics g, final String type) {
    final Object hint = switch(type) {
      case "Off"  -> RenderingHints.VALUE_TEXT_ANTIALIAS_OFF;
      case "On"   -> RenderingHints.VALUE_TEXT_ANTIALIAS_ON;
      case "GASP" -> RenderingHints.VALUE_TEXT_ANTIALIAS_GASP;
      default     -> null;
    };
    if(hint != null) ((Graphics2D) g).setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, hint);
  }

  /**
   * Moves the selection of a list if a navigation key is pressed.
   * @param list list
   * @param e key event
   * @return {@code true} if the event was processed
   */
  public static boolean scroll(final JList<?> list, final KeyEvent e) {
    final int page = Math.max(1, list.getVisibleRowCount());
    final int count = NEXTLINE.is(e) ? 1 : PREVLINE.is(e) ? -1 : NEXTPAGE.is(e) ? page :
      PREVPAGE.is(e) ? -page : 0;
    if(count == 0) return false;
    final int index = Math.max(0, Math.min(list.getModel().getSize() - 1,
      list.getSelectedIndex() + count));
    list.setSelectedIndex(index);
    list.ensureIndexIsVisible(index);
    return true;
  }

  /**
   * Sets the scaled component width, adopting the original component height.
   * @param comp component
   * @param w width
   */
  public static void setWidth(final Component comp, final int w) {
    comp.setPreferredSize(new Dimension(w, comp.getPreferredSize().height));
  }

  /**
   * Sets the scaled component height, adopting the original component width.
   * @param comp component
   * @param h height
   */
  public static void setHeight(final Component comp, final int h) {
    comp.setPreferredSize(new Dimension(comp.getPreferredSize().width, h));
  }

  /**
   * Returns a border with the specified insets.
   * @param t top distance
   * @param l left distance
   * @param b bottom distance
   * @param r right distance
   * @return border
   */
  public static EmptyBorder border(final int t, final int l, final int b, final int r) {
    return new EmptyBorder(t, l, b, r);
  }

  /**
   * Adds drag and drop functionality.
   * @param comp component
   * @param dnd drag and drop handler
   */
  public static void addDrop(final JComponent comp, final DropHandler dnd) {
    comp.setDropTarget(new DropTarget(comp, DnDConstants.ACTION_COPY_OR_MOVE, null, true, null) {
      @Override
      public synchronized void drop(final DropTargetDropEvent dtde) {
        dtde.acceptDrop(DnDConstants.ACTION_COPY_OR_MOVE);
        for(final Object clip : fromClipboard(dtde::getTransferable)) {
          dnd.drop(clip);
        }
        comp.requestFocusInWindow();
      }
    });
  }

  /**
   * Returns a keystroke for the specified command.
   * @param cmd command
   * @return keystroke or {@code null}
   */
  public static KeyStroke keyStroke(final GUICommand cmd) {
    final Object sc = cmd.shortcuts();
    if(sc == null) return null;

    final String scut;
    if(sc instanceof final BaseXKeys[] scs) {
      if(scs.length == 0) return null;
      scut = scs[0].shortCut();
    } else {
      scut = Util.info(sc, META);
    }
    final KeyStroke ks = KeyStroke.getKeyStroke(scut);
    if(ks == null) Util.errln("Could not assign shortcut: " + sc + " / " + scut);
    return ks;
  }

  /**
   * Sets a mnemonic for the specified button.
   * @param b button
   * @param mnem mnemonics that have already been assigned
   */
  public static void setMnemonic(final AbstractButton b, final StringBuilder mnem) {
    // do not set mnemonics for Mac! Alt+key used for special characters.
    if(Prop.MAC) return;

    // find and assign unused mnemonic
    final String label = b.getText();
    final int ll = label.length();
    for(int l = 0; l < ll; l++) {
      final char ch = Character.toLowerCase(label.charAt(l));
      if(!letter(ch) || mnem.indexOf(String.valueOf(ch)) != -1) continue;
      b.setMnemonic(ch);
      mnem.append(ch);
      break;
    }
  }

  /**
   * Returns the clipboard contents.
   * @param clipboard clipboard supplier (can be {@code null})
   * @return clipboard contents
   */
  public static ArrayList<Object> fromClipboard(final Supplier<Transferable> clipboard) {
    // try multiple times (system clipboard may be blocked by another process)
    final ArrayList<Object> list = new ArrayList<>();
    final int n = 10;
    for(int i = 1; i <= n; i++) {
      try {
        final Transferable tr = clipboard != null ? clipboard.get() :
          Toolkit.getDefaultToolkit().getSystemClipboard().getContents(null);
        if(tr != null) {
          fromTransferable(tr, list);
        } else {
          Util.debugln("Clipboard has no contents.");
        }
        break;
      } catch(final IllegalStateException ex) {
        Util.debug(ex);
        Performance.sleep(i * 200L);
      }
    }
    return list;
  }

  /**
   * Adds the files or the text of a transferable to the specified list.
   * @param tr transferable
   * @param list list of clipboard contents
   */
  @SuppressWarnings("unchecked")
  private static void fromTransferable(final Transferable tr, final List<Object> list) {
    try {
      if(tr.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
        list.addAll((List<File>) tr.getTransferData(DataFlavor.javaFileListFlavor));
        return;
      }
      if(tr.isDataFlavorSupported(DataFlavor.stringFlavor)) {
        list.add(tr.getTransferData(DataFlavor.stringFlavor));
        return;
      }
    } catch(final IOException | UnsupportedFlavorException ex) {
      Util.debug(ex);
    }
    // owners may fail to convert single formats (e.g. Emacs on X11): try other plain-text flavors
    final DataFlavor[] flavors = tr.getTransferDataFlavors();
    for(final DataFlavor df : flavors) {
      if(df.isMimeTypeEqual("text/plain") && df.isFlavorTextType()) {
        try(Reader reader = df.getReaderForText(tr)) {
          final StringWriter sw = new StringWriter();
          reader.transferTo(sw);
          list.add(sw.toString());
          return;
        } catch(final IOException | UnsupportedFlavorException ex) {
          Util.debug(ex);
        }
      }
    }
    final StringBuilder sb = new StringBuilder("Data flavors not supported:\n");
    for(final DataFlavor df : flavors) sb.append("- ").append(df).append('\n');
    Util.debugln(sb);
  }

  /**
   * Copies the specified string to the clipboard.
   * @param text text
   */
  public static void toClipboard(final String text) {
    // try multiple times (system clipboard may be blocked by another process)
    final int n = 10;
    for(int i = 1; i <= n; i++) {
      try {
        final Clipboard clip = Toolkit.getDefaultToolkit().getSystemClipboard();
        clip.setContents(new StringSelection(text), null);
        return;
      } catch(final Exception ex) {
        if(i == n) {
          Util.stack(ex);
        } else {
          Util.debug(ex);
          Performance.sleep(i * 200L);
        }
      }
    }
  }

  /**
   * Copies the specified file path to the clipboard.
   * @param path path
   */
  public static void copyPath(final String path) {
    try {
      toClipboard(Paths.get(path).toRealPath().toString());
    } catch(final Exception ex) {
      Util.stack(ex);
    }
  }

  /**
   * Drag and drop handler.
   * @author BaseX Team, BSD License
   * @author Christian Gruen
   */
  @FunctionalInterface
  public interface DropHandler {
    /**
     * Drops a file.
     * @param object object to be dropped
     */
    void drop(Object object);
  }

  /**
   * Assigns a button that is pressed if Enter is typed in the component or its descendants.
   * @param comp component
   * @param button default button
   */
  public static void defaultButton(final JComponent comp, final AbstractButton button) {
    comp.putClientProperty(DEFAULT_BUTTON, button);
  }

  /**
   * Returns the default button of the specified component or its closest ancestor.
   * @param comp component
   * @return button or {@code null}
   */
  private static AbstractButton defaultButton(final Component comp) {
    for(Component c = comp; c != null; c = c.getParent()) {
      if(c instanceof final JComponent jc &&
          jc.getClientProperty(DEFAULT_BUTTON) instanceof final AbstractButton button) {
        return button;
      }
    }
    return null;
  }

  /**
   * Adds default listeners to the specified component.
   * @param comp component
   * @param win parent window
   */
  public static void addInteraction(final Component comp, final BaseXWindow win) {
    comp.addMouseListener((MouseEnteredListener) e -> focus(comp));

    // check if component is a dialog
    final BaseXDialog dialog = win.dialog();
    if(dialog == null) {
      // no: window is main window
      comp.addKeyListener(globalShortcuts(win.gui()));
    } else {
      // yes: add default keys
      comp.addKeyListener((KeyPressedListener) e -> {
        final BaseXCombo combo = comp instanceof final BaseXCombo bxc ? bxc : null;
        if(combo != null && combo.isPopupVisible()) return;

        // do not close dialog if button or editor is focused
        if(ENTER.is(e) && !(comp instanceof BaseXButton || comp instanceof TextPanel)) {
          // press the default button of the enclosing panel, or close the dialog
          final AbstractButton button = defaultButton(comp);
          if(button == null) dialog.close();
          else if(button.isEnabled()) button.doClick();
        } else if(ESCAPE.is(e)) {
          // do not cancel dialog if search bar is opened
          boolean close = true;
          if(comp instanceof final TextPanel tp) {
            final SearchBar bar = tp.getSearch();
            close = bar == null || !bar.deactivate(true);
          }
          if(close) dialog.cancel();
        }
      });
    }
  }

  /**
   * Makes a component clickable.
   * @param <C> component type
   * @param comp component
   * @param action action to be performed on a click
   * @return component
   */
  public static <C extends JComponent> C clickable(final C comp, final Runnable action) {
    comp.setCursor(CURSORHAND);
    comp.addMouseListener((MouseClickedListener) e -> action.run());
    return comp;
  }

  /**
   * Creates a label that opens the specified URL in the browser.
   * @param url URL
   * @param gui reference to the main window
   * @return label
   */
  public static BaseXLabel link(final String url, final GUI gui) {
    final BaseXLabel link = new BaseXLabel("<html><u>" + url + "</u></html>");
    link.setForeground(blue);
    return clickable(link, () -> BaseXDialog.browse(gui, url));
  }

  /**
   * Shows a wait cursor on a component while an action is performed.
   * @param comp component
   * @param action action
   */
  public static void busy(final Component comp, final Runnable action) {
    final Cursor cursor = comp.isCursorSet() ? comp.getCursor() : null;
    comp.setCursor(CURSORWAIT);
    try {
      action.run();
    } finally {
      comp.setCursor(cursor);
    }
  }

  /**
   * Returns or creates a new key listener for global shortcuts.
   * @param gui gui reference
   * @return key listener
   */
  private static KeyListener globalShortcuts(final GUI gui) {
    if(keys == null) keys = (KeyPressedListener) e -> {
      // focus input bar
      if(FOCUSINPUT.is(e)) gui.focusInput();
      // focus editor
      else if(FOCUSEDITOR.is(e)) gui.focusEditor();
      // focus text
      else if(FOCUSTEXT.is(e)) gui.focusText();
      // focus debug panel
      else if(FOCUSDEBUG.is(e)) gui.focusDebug();

      // change font size
      final int fs = gui.gopts.get(GUIOptions.FONTSIZE);
      long nfs = fs;
      if(INCFONT.is(e)) {
        nfs = Math.max(fs + 1, Math.round(fs * 1.05));
      } else if(DECFONT.is(e)) {
        nfs = Math.min(fs - 1, Math.round(fs / 1.05));
      } else if(NORMFONT.is(e)) {
        nfs = (long) (dmfont.getSize() * 1.4);
      }
      if(fs != nfs) {
        gui.gopts.set(GUIOptions.FONTSIZE, Math.clamp(nfs, 1, 128));
        gui.updateLayout();
      }
    };
    return keys;
  }

  /**
   * Adds human-readable shortcuts to the specified string.
   * @param string tooltip string
   * @param sc shortcut (can be {@code null})
   * @return tooltip
   */
  public static String addShortcut(final String string, final String sc) {
    if(sc == null) return string;
    final StringBuilder sb = new StringBuilder();
    for(final String s : sc.split(" ")) {
      String t = "%".equals(s) ? Prop.MAC ? "meta" : "control" : s;
      if(t.length() != 1) t = Toolkit.getProperty("AWT." + t.toLowerCase(Locale.ENGLISH), t);
      sb.append('+').append(t);
    }
    return string + " (" + sb.substring(1) + ')';
  }

  /**
   * Adds a human-readable shortcut to the specified string.
   * @param string tooltip string
   * @param key shortcut
   * @return tooltip
   */
  public static String addShortcut(final String string, final BaseXKeys key) {
    return string + " (" + key + ')';
  }

  /**
   * Returns a string representation of the specified value.
   * @param val value to be evaluated
   * @return value as string
   */
  public static String value(final double val) {
    return string(chopNumber(token(val)));
  }

  /**
   * Draws a colored cell.
   * @param g graphics reference
   * @param xs horizontal start position
   * @param xe horizontal end position
   * @param ys vertical start position
   * @param ye vertical end position
   * @param focus highlighting flag
   */
  public static void drawCell(final Graphics g, final int xs, final int xe, final int ys,
      final int ye, final boolean focus) {

    g.setColor(gray);
    g.drawRect(xs, ys, xe - xs - 1, ye - ys - 1);
    g.setColor(backColor);
    g.drawRect(xs + 1, ys + 1, xe - xs - 3, ye - ys - 3);
    g.setColor(focus ? lightGray : backColor);
    g.fillRect(xs + 1, ys + 1, xe - xs - 2, ye - ys - 2);
  }

  /**
   * Draws a centered string to the panel.
   * @param g graphics reference
   * @param string string to be drawn
   * @param w panel width
   * @param y vertical position
   */
  public static void drawCenter(final Graphics g, final String string, final int w, final int y) {
    g.drawString(string, (w - width(g, string)) / 2, y);
  }

  /**
   * Draws a visualization tooltip.
   * @param g graphics reference
   * @param tt tooltip label
   * @param x horizontal position
   * @param y vertical position
   * @param w width
   * @param c color depth
   */
  public static void drawTooltip(final Graphics g, final String tt, final int x, final int y,
      final int w, final int c) {
    final int tw = width(g, tt);
    final int th = g.getFontMetrics().getHeight();
    final int xx = Math.min(w - tw - 8, x);
    g.setColor(color(c));
    g.fillRect(xx - 1, y - th, tw + 4, th);
    g.setColor(backColor);
    g.drawString(tt, xx, y - 4);
  }

  /**
   * Returns the width of the specified text.
   * @param g graphics reference
   * @param s string to be evaluated
   * @return string width
   */
  public static int width(final Graphics g, final String s) {
    return g.getFontMetrics().stringWidth(s);
  }

  /**
   * Draws the specified string and chops the last characters if there is not enough space.
   * @param g graphics reference
   * @param string string
   * @param x x coordinate
   * @param y y coordinate
   * @param w width
   * @param fs font size
   */
  public static void chopString(final Graphics g, final byte[] string, final int x, final int y,
      final int w, final int fs) {

    // too little space: skip rendering
    if(w < 10) return;
    int j = string.length;
    try {
      for(int s = 0, l = 0, fw = 0; s < j; s += l) {
        final int ww = width(g, cp(string, s));
        if(fw + ww >= w - 4) {
          j = Math.max(1, s - l);
          if(s > 1) fw -= width(g, cp(string, s - 1));
          g.drawString("..", x + fw, y + fs);
          break;
        }
        fw += ww;
        l = cl(string, s);
      }
    } catch(final Exception ex) {
      Util.debug(ex);
    }
    g.drawString(string(string, 0, j), x, y + fs);
  }

  /**
   * Returns the width of the specified string.
   * Cached font widths are used to speed up calculation.
   * @param g graphics reference
   * @param string string
   * @return string width
   */
  public static int width(final Graphics g, final byte[] string) {
    int fw = 0;
    try {
      // ignore faulty character sets
      final int sl = string.length;
      for(int s = 0; s < sl; s += cl(string, s)) fw += width(g, cp(string, s));
    } catch(final Exception ex) {
      Util.debug(ex);
    }
    return fw;
  }

  /**
   * Returns the character width of the specified character.
   * @param g graphics reference
   * @param cp code point
   * @return character width
   */
  public static int width(final Graphics g, final int cp) {
    return g.getFontMetrics().charWidth(cp);
  }

  /**
   * Resizes a font.
   * @param comp component
   * @param factor resize factor
   */
  public static void resizeFont(final JComponent comp, final float factor) {
    final Font f = comp.getFont();
    comp.setFont(f.deriveFont(f.getSize() * factor));
  }

  /**
   * Uses a bold font for the specified component.
   * @param comp component
   */
  public static void boldFont(final JComponent comp) {
    comp.setFont(comp.getFont().deriveFont(Font.BOLD));
  }

  /**
   * Returns the file name and a reverse representation of the file path.
   * @param file file
   * @return path
   */
  public static String reversePath(final IOFile file) {
    final StringBuilder sb = new StringBuilder();
    final String[] names = file.file().getParent().split("[/\\\\]");
    for(int n = names.length - 1; n >= 0; n--) {
      sb.append(names[n]);
      if(n > 0) sb.append('/');
    }
    return sb.toString();
  }

  /**
   * Returns a string representation for the specified file.
   * @param file file (can be {@code null})
   * @param full full path
   * @return string
   */
  public static String info(final IOFile file, final boolean full) {
    final StringBuilder sb = new StringBuilder();
    if(file != null) {
      sb.append(full ? file.path() : file.name());
      if(file.exists()) sb.append(" (").append(Performance.formatHuman(file.length())).append(')');
    }
    return sb.toString();
  }

  /**
   * Returns a grouped representation of the specified number.
   * @param number number
   * @return string representation
   */
  public static String format(final long number) {
    return new DecimalFormat("#,###,###").format(number);
  }

  /**
   * Returns a string representation of the number of results.
   * @param count number of results (ignored if {@code -1})
   * @param bytes number of bytes (ignored if {@code -1})
   * @param gui GUI reference
   * @return result string
   */
  public static String results(final long count, final long bytes, final GUI gui) {
    final GUIOptions gopts = gui.gopts;
    final BiFunction<Long, Integer, String> more = (num, max) -> num >= max ? "\u2265" : "";
    final StringBuilder sb = new StringBuilder();
    if(count >= 0) {
      final String text = more.apply(count, gopts.get(GUIOptions.MAXRESULTS)) + format(count);
      sb.append(Util.info(Text.RESULTS_X, text));
      if(bytes >= 0) {
        final int maxtext = gopts.get(GUIOptions.MAXTEXT);
        sb.append(", ").append(more.apply(bytes, maxtext)).append(Performance.formatHuman(bytes));
      }
    }
    return sb.isEmpty() ? " " : sb.toString();
  }

  /**
   * Assigns macOS-specific interface GUI properties.
   * @param gui GUI reference
   */
  public static void initMac(final GUI gui) {
    try {
      // show menu in the screen menu instead of inside the application window
      System.setProperty("apple.laf.useScreenMenuBar", "true");

      final Desktop desktop = Desktop.getDesktop();
      desktop.setAboutHandler(e -> DialogAbout.show(gui));
      desktop.setPreferencesHandler(e -> DialogPrefs.show(gui));
      desktop.setQuitHandler((e, r) -> {
        if(gui.quit()) r.performQuit();
        else r.cancelQuit();
      });

      final Taskbar taskbar = Taskbar.getTaskbar();
      taskbar.setIconImage(BaseXImages.get("logo_large"));
    } catch(final Exception ex) {
      Util.errln("Failed to initialize native Mac OS X interface:");
      Util.stack(ex);
    }
  }
}
