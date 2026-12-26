package org.basex.gui.layout;

import static java.awt.event.KeyEvent.*;
import static org.basex.gui.GUIConstants.*;
import static org.basex.util.Prop.*;

import java.awt.event.*;

/**
 * This class offers system-dependent key mappings.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @author Leo Woerteler
 * @author Klavs Prieditis
 */
public enum BaseXKeys {

  // Cursor

  /** Left.                  */ PREVCHAR(NO_MOD, VK_LEFT, SHIFT),
  /** Right.                 */ NEXTCHAR(NO_MOD, VK_RIGHT, SHIFT),
  /** Word left.             */ PREVWORD(MAC ? ALT : META, VK_LEFT, SHIFT),
  /** Word right.            */ NEXTWORD(MAC ? ALT : META, VK_RIGHT, SHIFT),
  /** Beginning of line.     */ LINESTART(MAC ? META : NO_MOD, MAC ? VK_LEFT : VK_HOME, SHIFT,
                                    NO_MOD, MAC ? VK_HOME : -1),
  /** End of line.           */ LINEEND(MAC ? META : NO_MOD, MAC ? VK_RIGHT : VK_END, SHIFT,
                                    NO_MOD, MAC ? VK_END : -1),

  /** Up.                    */ PREVLINE(NO_MOD, VK_UP, SHIFT),
  /** Down.                  */ NEXTLINE(NO_MOD, VK_DOWN, SHIFT),
  /** Page up.               */ PREVPAGE(NO_MOD, VK_PAGE_UP, SHIFT),
  /** Page down.             */ NEXTPAGE(NO_MOD, VK_PAGE_DOWN, SHIFT),
  /** Beginning of text.     */ TEXTSTART(META, MAC ? VK_UP : VK_HOME, SHIFT),
  /** End of text.           */ TEXTEND(META, MAC ? VK_DOWN : VK_END, SHIFT),
  /** Scroll up.             */ SCROLLUP(MAC ? ALT : META, VK_UP),
  /** Scroll down.           */ SCROLLDOWN(MAC ? ALT : META, VK_DOWN),

  /** Tab key.               */ TAB(NO_MOD, VK_TAB, SHIFT),

  /** Page up (read-only).   */ PREVPAGE_RO(SHIFT, VK_SPACE),
  /** Page down (read-only). */ NEXTPAGE_RO(NO_MOD, VK_SPACE),

  // Editing

  /** Delete backwards.      */ DELPREV(NO_MOD, VK_BACK_SPACE, SHIFT),
  /** Delete.                */ DELNEXT(NO_MOD, VK_DELETE),

  /** Undo.                  */ UNDOSTEP(META, VK_Z),
  /** Redo.                  */ REDOSTEP(MAC ? META | SHIFT : META, MAC ? VK_Z : VK_Y),

  /** Cut.                   */ CUT(META, VK_X, NO_MOD, SHIFT, VK_DELETE),
  /** Copy.                  */ COPY(META, VK_C, NO_MOD, META, VK_INSERT),
  /** Paste.                 */ PASTE(META, VK_V, NO_MOD, SHIFT, VK_INSERT),
  /** Select all.            */ SELECTALL(META, VK_A),

  /** Move line(s) down.     */ MOVEDOWN(MAC ? ALT | SHIFT : ALT, VK_DOWN),
  /** Move line(s) up.       */ MOVEUP(MAC ? ALT | SHIFT : ALT, VK_UP),

  /** Code completion.       */ COMPLETE(CTRL, VK_SPACE),

  /** Delete word backwards. */ DELPREVWORD(MAC ? ALT : META, VK_BACK_SPACE),
  /** Delete word.           */ DELNEXTWORD(MAC ? ALT : META, VK_DELETE),
  /** Delete line to begin.  */ DELLINESTART(META | (MAC ? NO_MOD : SHIFT), VK_BACK_SPACE),
  /** Delete line to end.    */ DELLINEEND(META | (MAC ? NO_MOD : SHIFT), VK_DELETE),
  /** Delete complete line.  */ DELLINES(META | SHIFT, VK_D),
  /** Duplicate line(s).     */ DUPLLINES(META, VK_D),

  /** Next occurrence.       */ NEXTOCCUR(MAC ? CTRL : ALT, MAC ? VK_G : VK_J),
  /** Remove occurrence.     */ PREVOCCUR(MAC ? CTRL | SHIFT : ALT | SHIFT, MAC ? VK_G : VK_J),
  /** All occurrences.       */ ALLOCCUR(MAC ? CTRL | META : META | ALT | SHIFT,
                                    MAC ? VK_G : VK_J),
  /** Add caret above.       */ CARETUP(META | ALT | SHIFT, VK_UP),
  /** Add caret below.       */ CARETDOWN(META | ALT | SHIFT, VK_DOWN),

  // Navigation

  /** Jump to input bar.     */ FOCUSINPUT(META, VK_F12),
  /** Jump to editor.        */ FOCUSEDITOR(NO_MOD, VK_F12),
  /** Jump to text.          */ FOCUSTEXT(SHIFT, VK_F12),
  /** Jump to debug panel.   */ FOCUSDEBUG(ALT, VK_F12),

  /** Next tab.              */ NEXTTAB(CTRL, VK_TAB),
  /** Previous tab.          */ PREVTAB(CTRL | SHIFT, VK_TAB),
  /** Close tab.             */ CLOSETAB(META, VK_F4),

  // Find

  /** Find search term.      */ FIND(META, VK_F),
  /** Find next hit.         */ FINDNEXT(MAC ? META : NO_MOD, VK_F3, NO_MOD, META, VK_G),
  /** Find previous hit.     */ FINDPREV(MAC ? META | SHIFT : SHIFT, VK_F3, NO_MOD,
                                             META | SHIFT, VK_G),
  /** Match case.            */ MATCHCASE(SHIFT, VK_F4),
  /** Whole word.            */ WHOLEWORD(SHIFT, VK_F5),
  /** Regular expression.    */ REGEX(SHIFT, VK_F6),
  /** Dot matches all.       */ DOTALL(SHIFT, VK_F7),

  // Font

  /** Increment size.        */ INCFONT(META, VK_PLUS, NO_MOD, META, VK_EQUALS),
  /** Decrease size.         */ DECFONT(META, VK_MINUS),
  /** Standard size.         */ NORMFONT(META, VK_0),

  // General

  /** Run test.              */ TESTS(META | SHIFT, VK_ENTER),

  /** Escape.                */ ESCAPE(NO_MOD, VK_ESCAPE),
  /** Context menu.          */ CONTEXT(NO_MOD, VK_CONTEXT_MENU),
  /** Copy path.             */ COPYPATH(META | SHIFT, VK_C),
  /** File history.          */ HISTORY(META, VK_F6),

  /** Refresh.               */ REFRESH(NO_MOD, VK_F5),
  /** Rename.                */ RENAME(NO_MOD, VK_F2),
  /** New directory.         */ NEWDIR(META | SHIFT, VK_N),

  /** Space key.             */ SPACE(NO_MOD, VK_SPACE, SHIFT | META),
  /** Enter.                 */ ENTER(NO_MOD, VK_ENTER),
  /** Shift Enter.           */ SHIFT_ENTER(SHIFT, VK_ENTER),
  /** Meta Enter.            */ META_ENTER(META, VK_ENTER);

  /** Modifiers. */
  private final int modifiers;
  /** Key. */
  private final int key;
  /** Exclusive modifiers flag. */
  private final int allowed;
  /** Alternative modifiers. */
  private final int altModifiers;
  /** Alternative key ({@code -1}: none). */
  private final int altKey;

  /**
   * Constructor with an alternative key combination.
   * @param modifiers modifiers (shift, control, meta, alt key)
   * @param key key code
   * @param allowed additionally allowed modifiers
   * @param altModifiers alternative modifiers
   * @param altKey alternative key code ({@code -1}: none)
   */
  BaseXKeys(final int modifiers, final int key, final int allowed, final int altModifiers,
      final int altKey) {
    this.modifiers = modifiers;
    this.key = key;
    this.allowed = allowed;
    this.altModifiers = altModifiers;
    this.altKey = altKey;
  }

  /**
   * Constructor.
   * @param modifiers modifiers (shift, control, meta, alt key)
   * @param key key code
   * @param allowed additionally allowed modifiers
   */
  BaseXKeys(final int modifiers, final int key, final int allowed) {
    this(modifiers, key, allowed, NO_MOD, -1);
  }

  /**
   * Constructor for non-exclusive modifiers.
   * @param m modifiers
   * @param k key code
   */
  BaseXKeys(final int m, final int k) {
    this(m, k, NO_MOD, NO_MOD, -1);
  }

  /**
   * Returns true if the specified key combination was pressed.
   * @param e key event
   * @return result of check
   */
  public boolean is(final KeyEvent e) {
    final int c = e.getKeyCode();
    final int cc = c == VK_UNDEFINED ? getExtendedKeyCodeForChar(e.getKeyChar()) : c;
    final int m = e.getModifiersEx() | allowed;
    return m == (modifiers | allowed) && cc == key ||
        altKey != -1 && m == (altModifiers | allowed) && cc == altKey;
  }

  /**
   * Returns true if the system's shortcut key was pressed.
   * @param e input event
   * @return result of check
   */
  public static boolean sc(final InputEvent e) {
    return (META & e.getModifiersEx()) == META;
  }

  /**
   * Returns true if the pressed key includes a control key.
   * @param e key event
   * @return result of check
   */
  public static boolean control(final KeyEvent e) {
    // With Mac, special characters are available via ALT
    return e.isControlDown() || e.isMetaDown() || !MAC && e.isAltDown();
  }

  /**
   * Returns true if the pressed key is a modifier key (including 'escape' and 'tab' + control key).
   * @param e key event
   * @return result of check
   */
  public static boolean modifier(final KeyEvent e) {
    final int c = e.getKeyCode();
    return c == 0 || c == VK_ALT || c == VK_SHIFT || c == VK_META || c == VK_CONTROL ||
        c == VK_PAUSE || c == VK_CAPS_LOCK || c == VK_ESCAPE && !e.isShiftDown() ||
        c == VK_TAB && (e.isAltDown() || e.isMetaDown() || e.isControlDown());
  }

  @Override
  public String toString() {
    final StringBuilder sb = new StringBuilder(InputEvent.getModifiersExText(modifiers));
    if(!sb.isEmpty()) sb.append('+');
    return sb.append(getKeyText(key)).toString();
  }

  /**
   * Returns a shortcut string.
   * @return shortcut string
   */
  String shortCut() {
    final StringBuilder sb = new StringBuilder();
    if((modifiers & InputEvent.META_DOWN_MASK) != 0) sb.append("meta").append(' ');
    if((modifiers & InputEvent.CTRL_DOWN_MASK) != 0) sb.append("ctrl").append(' ');
    if((modifiers & InputEvent.ALT_DOWN_MASK) != 0) sb.append("alt").append(' ');
    if((modifiers & InputEvent.SHIFT_DOWN_MASK) != 0) sb.append("shift").append(' ');

    if(key == VK_ENTER) sb.append("ENTER");
    else if(key == VK_DELETE) sb.append("DELETE");
    else if(key == VK_PERIOD) sb.append("PERIOD");
    else sb.append(getKeyText(key));
    return sb.toString();
  }
}

