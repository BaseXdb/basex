package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.event.*;
import java.lang.reflect.*;
import java.util.*;

import javax.swing.*;

import org.basex.gui.*;
import org.junit.jupiter.api.*;

/**
 * Tests for completion popup refreshes.
 *
 * @author BaseX Team, BSD License
 */
public final class CompletionPopupTest {
  /**
   * Refreshes preserve the selected insertion across regrouping and label changes.
   * @throws Exception exception
   */
  @Test public void selection() throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      GUIConstants.init(new GUIOptions());
      final CompletionPopup popup = new CompletionPopup(null);
      final JList<?> list = list(popup);
      final Completion alpha = Completion.get("$backgroundAlpha", false);
      final Completion beta = Completion.get("$backgroundBeta", false);
      final Completion gamma = Completion.get("$backgroundGamma", false);
      popup.update(new ArrayList<>(List.of(alpha, beta)), "$background");
      assertTrue(popup.key(new KeyEvent(list, KeyEvent.KEY_PRESSED, 0, 0,
        KeyEvent.VK_DOWN, KeyEvent.CHAR_UNDEFINED)));
      assertEquals(beta, list.getSelectedValue());

      final Completion refreshed = new Completion(beta.match(), "$backgroundBeta (module)",
        beta.value(), false);
      popup.update(new ArrayList<>(Arrays.asList(gamma, null, alpha, refreshed)), "$background");
      assertEquals(2, list.getSelectedIndex());
      assertEquals(refreshed, list.getSelectedValue());
    });
  }

  /**
   * The first candidate is selected when the old selection is no longer available.
   * @throws Exception exception
   */
  @Test public void removed() throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      GUIConstants.init(new GUIOptions());
      final CompletionPopup popup = new CompletionPopup(null);
      final JList<?> list = list(popup);
      final Completion alpha = Completion.get("$backgroundAlpha", false);
      final Completion beta = Completion.get("$backgroundBeta", false);
      popup.update(new ArrayList<>(List.of(alpha, beta)), "$background");
      list.setSelectedIndex(1);
      popup.update(new ArrayList<>(List.of(alpha)), "$background");
      assertEquals(0, list.getSelectedIndex());
      assertEquals(alpha, list.getSelectedValue());
    });
  }

  /**
   * Returns the popup's candidate list without opening a native window.
   * @param popup popup
   * @return list
   */
  private static JList<?> list(final CompletionPopup popup) {
    try {
      final Field field = CompletionPopup.class.getDeclaredField("list");
      field.setAccessible(true);
      return (JList<?>) field.get(popup);
    } catch(final ReflectiveOperationException ex) {
      throw new AssertionError(ex);
    }
  }
}
