package org.basex.gui;

import static org.basex.gui.GUICommand.*;
import static org.basex.gui.GUIMenuCmd.*;

import java.awt.*;
import java.awt.event.*;

import javax.swing.*;

import org.basex.core.*;
import org.basex.gui.layout.*;
import org.basex.gui.view.*;
import org.basex.gui.view.map.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * GUI Constants used in different views.
 *
 * To add a new view, please proceed as follows:
 *
 * All views have unique names, which are defined below.
 * The following steps are necessary to add a new view
 * (the implementation of the existing views might help you):
 *
 * <ul>
 *  <li> define a unique name for your view (e.g. {@code map})</li>
 *  <li> add a string for your view, as shown below</li>
 *  <li> add the string in the {@link #VIEWS} string below</li>
 *  <li> create your view implementation in a new sub package
 *    (e.g. {@link MapView}).
 *  <li> add a new {@link View} instance in the {@link GUI} constructor.</li>
 * </ul>
 *
 * Add some more code to allow switching on/off your view:
 *
 * <ul>
 *  <li> add a boolean visibility flag with the view name included
 *    in the {@link GUIOptions} class (e.g. {@link GUIOptions#SHOWMAP})</li>
 *  <li> add strings for the menu text.</li>
 *  <li> optionally add localized translations in the .lang files
 *    (e.g. {@code c_showmap} and {@code c_showmaptt})</li>
 *  <li> add a corresponding command in the {@link GUIMenuCmd} class
 *   (e.g. {@link GUIMenuCmd#C_SHOW_MAP}) and add a reference in the
 *   {@link #MENUITEMS} menu structure</li>
 * </ul>
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class GUIConstants {

  // VIEW NAMES ===================================================================================

  /** Internal name of the Map View. */
  public static final String MAPVIEW = "map";
  /** Internal name of the Folder View. */
  public static final String FOLDERVIEW = "folder";
  /** Internal name of the Text View. */
  public static final String TEXTVIEW = "text";
  /** Internal name of the Table View. */
  public static final String TABLEVIEW = "table";
  /** Internal name of the Info View. */
  public static final String INFOVIEW = "info";
  /** Internal name of the Explore View. */
  public static final String EXPLOREVIEW = "explore";
  /** Internal name of the Plot View. */
  public static final String PLOTVIEW = "plot";
  /** Internal name of the Tree View. */
  public static final String TREEVIEW = "tree";
  /** Internal name of the Editor View. */
  public static final String EDITORVIEW = "editor";

  /**
   * Default GUI Layout. The layout is formatted as follows:
   * The character 'H' or 'V' adds a new horizontal or vertical level,
   * and a level is closed again with the '-' character. All views are
   * separated with spaces, and all views must be specified in this layout.
   * This layout is displayed as soon as a database is opened.
   */
  public static final String VIEWS = "V H " + EDITORVIEW + ' ' + FOLDERVIEW +
    ' ' + MAPVIEW + ' ' + PLOTVIEW + " - H " + TEXTVIEW + ' ' + INFOVIEW +
    ' ' + TABLEVIEW + ' ' + TREEVIEW + ' ' + EXPLOREVIEW + " - -";

  // TOOLBAR ======================================================================================

  /** Toolbar entries, containing the button commands. */
  static final GUIMenuCmd[] TOOLBAR = {
    C_CREATE, C_OPEN_MANAGE, C_PROPERTIES, C_CLOSE, null,
    C_SHOW_EDITOR, C_SHOW_RESULT, C_INDENT_RESULT, C_SHOW_INFO, null,
    C_SHOW_MAP, C_SHOW_TREE, C_SHOW_FOLDER, C_SHOW_PLOT, C_SHOW_TABLE, C_SHOW_EXPLORE, null,
    C_GO_HOME, C_GO_BACK, C_GO_UP, C_GO_FORWARD, C_FILTER_NODES, null,
    C_PREFERENCES
  };

  // MENUBARS =====================================================================================

  /** Top menu entries. */
  static final String[] MENUBAR = {
    Text.DATABASE, Text.FILE, Text.EDIT, Text.SEARCH, Text.QUERY, Text.DEBUG,
    Text.VIEW, Text.VISUALIZATION, Text.HELP
  };

  /**
   * Two-dimensional menu entries, containing the menu item commands.
   * {@link GUICommand#SEPARATOR} references serve as menu separators.
   */
  static final GUICommand[][] MENUITEMS = { {
    C_CREATE, C_OPEN_MANAGE, C_PROPERTIES, C_EXPORT, C_CLOSE, SEPARATOR,
    Prop.MAC ? null : C_PREFERENCES, C_PACKAGES,
    Prop.MAC ? null : SEPARATOR, Prop.MAC ? null : C_EXIT
  }, {
    C_EDIT_NEW, C_EDIT_OPEN, C_EDIT_REVERT, C_EDIT_SAVE, C_EDIT_SAVE_AS, C_EDIT_SAVE_COPY_AS,
    C_EDIT_CLOSE, C_EDIT_CLOSE_ALL
  }, {
    C_UNDO, C_REDO, SEPARATOR,
    C_COMMENT, C_FORMAT, C_RENAME, C_CLEAN_UP, SEPARATOR,
    C_DUPLICATE_LINES, C_DELETE_LINES, C_MOVE_LINES_UP, C_MOVE_LINES_DOWN,
    C_SORT, C_JOIN_LINES, C_SPLIT_LINES, SEPARATOR,
    C_LOWER_CASE, C_UPPER_CASE, C_TITLE_CASE, SEPARATOR,
    C_EXPAND_SELECTION, C_SHRINK_SELECTION
  }, {
    C_FIND, C_FIND_NEXT, C_FIND_PREVIOUS, C_FIND_CONTENTS, C_FIND_CODE, SEPARATOR,
    C_GO_TO_LINE, C_DECLARATIONS, C_GO_TO_DEFINITION, C_FIND_USAGES, C_VISIT_BACK, C_VISIT_FORWARD,
    SEPARATOR,
    C_TOGGLE_BOOKMARK, C_NEXT_BOOKMARK, C_PREVIOUS_BOOKMARK, SEPARATOR,
    C_JUMP_TO_BRACKET, C_JUMP_TO_FILE
  }, {
    C_GO, C_STOP, C_EXTERNAL_VARIABLES, SEPARATOR,
    C_TEST, C_NEXT_ERROR, C_PREVIOUS_ERROR, C_QUICK_FIX, C_CHECK, SEPARATOR,
    C_RT_COMPILATION, C_RT_EXECUTION, C_RT_FILTERING, SEPARATOR,
    C_PROFILE, C_SHOW_ALL_OPTS
  }, {
    C_DEBUG, SEPARATOR,
    C_STEP_INTO, C_STEP_OVER, C_STEP_OUT, C_RESUME, C_RUN_TO_CURSOR, SEPARATOR,
    C_PREVIOUS_CALL, C_NEXT_CALL, SEPARATOR,
    C_TOGGLE_BREAKPOINT, C_BREAKPOINT_CONDITION, C_DISABLE_BREAKPOINT, C_BREAKPOINTS
  }, {
    C_SHOW_EDITOR, C_WORD_WRAP, C_SHOW_PROJECT, SEPARATOR,
    C_SHOW_RESULT, C_INDENT_RESULT, C_SHOW_INFO, SEPARATOR,
    C_SHOW_BUTTONS, C_SHOW_INPUT_BAR
  }, {
    C_SHOW_MAP, C_SHOW_TREE, C_SHOW_FOLDER, C_SHOW_PLOT, C_SHOW_TABLE, C_SHOW_EXPLORE, SEPARATOR,
    C_GO_HOME, C_GO_BACK, C_GO_UP, C_GO_FORWARD, SEPARATOR, C_FILTER_NODES
  }, {
    C_HELP, SEPARATOR, C_COMMUNITY, C_CHECK_FOR_UPDATES, SEPARATOR,
    C_SHOW_MEM, Prop.MAC ? null : C_ABOUT
  }};

  /** Context menu entries. */
  public static final GUIMenuCmd[] POPUP = {
    C_GO_BACK, C_GO_UP, C_GO_FORWARD, C_FILTER_NODES, null, C_COPY_PATH
  };

  // CURSORS ======================================================================================

  /** Arrow cursor. */
  public static final Cursor CURSORARROW = new Cursor(Cursor.DEFAULT_CURSOR);
  /** Hand cursor. */
  public static final Cursor CURSORHAND = new Cursor(Cursor.HAND_CURSOR);
  /** Wait cursor. */
  public static final Cursor CURSORWAIT = new Cursor(Cursor.WAIT_CURSOR);
  /** Left/Right arrow cursor. */
  public static final Cursor CURSORMOVEH = new Cursor(Cursor.E_RESIZE_CURSOR);
  /** Up/Down arrow cursor. */
  public static final Cursor CURSORMOVEV = new Cursor(Cursor.N_RESIZE_CURSOR);
  /** Text cursor. */
  public static final Cursor CURSORTEXT = new Cursor(Cursor.TEXT_CURSOR);
  /** Move cursor. */
  public static final Cursor CURSORMOVE = new Cursor(Cursor.MOVE_CURSOR);

  /** Icon type. */
  public enum Msg {
    /** Warning message. */
    WARN("warn", "warning"),
    /** Error message. */
    ERROR("error", "error"),
    /** Success message. */
    SUCCESS("ok", "information"),
    /** Question message. */
    QUESTION("warn", "question"),
    /** Yes/no/cancel message. */
    YESNOCANCEL("warn", "question");

    /** Small icon. */
    public final Icon small;
    /** Large icon. */
    public final Icon large;

    /**
     * Constructor.
     * @param s small icon
     * @param l large icon
     */
    Msg(final String s, final String l) {
      small = BaseXImages.icon(s);
      large = UIManager.getIcon("OptionPane." + l + "Icon");
    }
  }

  // COLORS =======================================================================================

  /** Indicates if a dark color mode is used. */
  public static boolean dark;

  /** Background color. */
  public static Color backColor;
  /** Text color. */
  public static Color textColor;
  /** Panel color. */
  public static Color panelColor;

  /** Color: red. */
  public static Color red;
  /** Color: light red. */
  public static Color lightRed;
  /** Color: green. */
  public static Color green;
  /** Color: blue. */
  public static Color blue;
  /** Color: purple. */
  public static Color purple;
  /** Color: cyan. */
  public static Color cyan;

  /** Pale gray color. */
  public static Color paleGray;
  /** Cell color. */
  public static Color lightGray;
  /** Button color. */
  public static Color gray;
  /** Color: middle gray. */
  public static Color middleGray;
  /** Dark gray color. */
  public static Color darkGray;

  /** Alpha color. */
  public static Color grayA;
  /** Transparent background color. */
  public static Color middleGrayA;
  /** Transparent green. */
  public static Color greenA;
  /** Pale transparent green. */
  public static Color paleGreenA;

  /** Cached color gradient. */
  private static final Color[] COLORS = new Color[100];

  /** Second bright GUI color. */
  public static Color color1;
  /** Middle color. */
  public static Color color2;
  /** Middle color. */
  public static Color color3;
  /** Dark color. */
  public static Color color4;

  /** Mark color. */
  public static Color colormark1;
  /** Second mark color. */
  public static Color colormark2;
  /** Third mark color. */
  public static Color colormark3;
  /** Fourth mark color. */
  public static Color colormark4;

  /** Alpha color. */
  public static Color color1A;
  /** Transparent background color. */
  public static Color color2A;
  /** Cursor background color. */
  public static Color color3A;
  /** Mark color, custom alpha value. */
  public static Color colormark1A;
  /** Second mark color, custom alpha value. */
  public static Color colormark2A;

  // FONTS ========================================================================================

  /** Font. */
  public static Font font;
  /** Bold Font. */
  public static Font bfont;
  /** Monospace font. */
  public static Font mfont;
  /** Default monospace font. */
  public static Font dmfont;
  /** Current font size. */
  public static int fontSize;
  /** Font size of the popups of the text editor. */
  public static int popupFontSize;

  /** Names of available fonts (can be {@code null}). */
  private static String[] fonts;
  /** Characters for monospace detection. */
  private static final char[] MONOSPACE =  " !,-.01:<ILMWilmw".toCharArray();

  /**
   * Returns the names of all fonts that are available on the system.
   * @return fonts
   */
  public static String[] fonts() {
    if(fonts == null) {
      final String probe = new String(MONOSPACE);
      final StringList list = new StringList();
      for(final String name : GraphicsEnvironment.getLocalGraphicsEnvironment().
          getAvailableFontFamilyNames()) {
        if(new Font(name, Font.PLAIN, 100).canDisplayUpTo(probe) == -1) list.add(name);
      }
      fonts = list.finish();
    }
    return fonts;
  }

  /**
   * Returns the names of all monospace fonts that are available on the system.
   * @return fonts
   */
  public static String[] monoFonts() {
    final JTextField text = new JTextField();
    final StringList monos = new StringList();
    for(final String name : fonts()) {
      if(monoWidth(text.getFontMetrics(new Font(name, Font.PLAIN, 100))) != 0) monos.add(name);
    }
    return monos.finish();
  }

  /**
   * Returns the character cell width of a monospaced font, or {@code 0} if the font is not
   * monospaced. Slight deviations from a fixed width are tolerated.
   * @param fm font metrics
   * @return cell width, or {@code 0}
   */
  public static int monoWidth(final FontMetrics fm) {
    final IntSet set = new IntSet(4);
    int cell = 0;
    for(final char ch : MONOSPACE) {
      final int w = fm.charWidth(ch);
      if(w == 0 || set.add(w) && set.size() > 2) return 0;
      cell = Math.max(cell, w);
    }
    return cell;
  }

  // KEYS =========================================================================================

  /** No modifier. */
  public static final int NO_MOD = 0;
  /** Shift key. */
  public static final int SHIFT = InputEvent.SHIFT_DOWN_MASK;
  /** Alt key. */
  public static final int ALT = InputEvent.ALT_DOWN_MASK;
  /** Control key. */
  public static final int CTRL = InputEvent.CTRL_DOWN_MASK;
  /** Shortcut key (CTRL/META). */
  public static final int META = Prop.MAC ? InputEvent.META_DOWN_MASK :
    InputEvent.CTRL_DOWN_MASK;

  // INITIALIZATION ===============================================================================

  /** Private constructor, preventing class instantiation. */
  private GUIConstants() { }

  /**
   * Initializes UI settings.
   * @param opts gui options
   */
  public static synchronized void init(final GUIOptions opts) {
    final JTextField text = new JTextField();
    final JLabel label = new JLabel();
    backColor = new Color(text.getBackground().getRGB());
    textColor = new Color(text.getForeground().getRGB());
    panelColor = new Color(label.getBackground().getRGB());
    dark = backColor.getRed() + backColor.getGreen() + backColor.getBlue() < 384;

    red = color(224, 0, 0);
    lightRed = color(255, 216, 216);
    green = color(32, 160, 32);
    blue = color(32, 96, 192);
    purple = color(160, 32, 160);
    cyan = color(0, 160, 160);

    paleGray = color(240, 240, 240);
    lightGray = color(224, 224, 224);
    gray = color(160, 160, 160);
    middleGray = color(112, 112, 112);
    darkGray = color(64, 64, 64);

    grayA = color(160, 160, 160, 128);
    middleGrayA = color(112, 112, 112, 128);
    greenA = alpha(green, 80);
    paleGreenA = alpha(green, 32);

    // create color array
    final int r = opts.get(GUIOptions.COLORRED);
    final int g = opts.get(GUIOptions.COLORGREEN);
    final int b = opts.get(GUIOptions.COLORBLUE);
    final int cl = COLORS.length;
    for(int c = 1; c < cl + 1; c++) {
      COLORS[c - 1] = color(Math.max(255 - c * r, 0),
        Math.max(255 - c * g, 0), Math.max(255 - c * b, 0));
    }

    color1 = color(darker(r, 24), darker(g, 25), darker(b, 40));
    color2 = color(darker(r, 32), darker(g, 32), darker(b, 44));
    color3 = color(darker(r, 48), darker(g, 50), darker(b, 40));
    color4 = color(darker(r, 140), darker(g, 100), darker(b, 70));
    colormark1 = color(darker(r, 16), darker(g, 120), darker(b, 240));
    colormark2 = color(darker(r, 16), darker(g, 80), darker(b, 160));
    colormark3 = color(darker(r, 32), darker(g, 160), darker(b, 320));
    colormark4 = color(darker(r, 1), darker(g, 40), darker(b, 80));

    final Color col = COLORS[16];
    color1A = color(darker(r, 110), darker(g, 150), darker(b, 160), 100);
    color2A = alpha(col, 50);
    color3A = alpha(col, 15);
    colormark1A = color(darker(r, 32), darker(g, 160), darker(b, 320), 100);
    colormark2A = color(darker(r, 12), darker(g, 60), darker(b, 120), 100);

    final String name = opts.get(GUIOptions.FONT);

    fontSize = opts.get(GUIOptions.FONTSIZE);
    popupFontSize = Math.max(1, fontSize * 4 / 5);
    font  = new Font(name, Font.PLAIN, fontSize);
    mfont = new Font(opts.get(GUIOptions.MONOFONT), Font.PLAIN, fontSize);
    bfont = new Font(name, Font.BOLD, fontSize);
    dmfont = new Font(opts.get(GUIOptions.MONOFONT), Font.PLAIN, label.getFont().getSize());
  }

  /**
   * Returns the specified color from the color gradient.
   * @param i color index
   * @return color
   */
  public static Color color(final int i) {
    return COLORS[Math.min(COLORS.length - 1, i)];
  }

  // PRIVATE METHODS ==============================================================================

  /**
   * Combines the color value with specified factor and returns a new value.
   * @param c color
   * @param f factor
   * @return converted color value
   */
  private static int darker(final int c, final int f) {
    return Math.max(0, 255 - c * f / 10);
  }

  /**
   * Returns the specified color with the specified RGB values, or a version suited for dark mode.
   * @param r red component
   * @param g green component
   * @param b blue component
   * @return converted color
   */
  private static Color color(final int r, final int g, final int b) {
    return color(r, g, b, 255);
  }

  /**
   * Returns the specified color with the specified RGB and alpha values,
   * or a version suited for dark mode.
   * @param r red component
   * @param g green component
   * @param b blue component
   * @param a alpha component
   * @return converted color
   */
  private static Color color(final int r, final int g, final int b, final int a) {
    if(dark) {
      final double l = .2126 * r + .7152 * g + .0722 * b;
      if(l == 0) return new Color(255, 255, 255, a);
      final double m = (255 - l) / l;
      return new Color((int) Math.min(255, r * m), (int) Math.min(255, g * m),
          (int) Math.min(255, b * m), a);
    }
    return new Color(r, g, b, a);
  }

  /**
   * Assigns an alpha value to an existing color, doubled for dark color modes.
   * @param color color
   * @param a alpha component
   * @return converted color
   */
  private static Color alpha(final Color color, final int a) {
    return new Color(color.getRed(), color.getGreen(), color.getBlue(),
        dark ? Math.min(255, a * 2) : a);
  }
}
