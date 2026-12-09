package org.basex.gui.text;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.*;
import java.util.concurrent.*;

import javax.swing.*;

import org.basex.gui.*;
import org.basex.util.*;
import org.junit.jupiter.api.*;

/**
 * Tests for background syntax analysis.
 *
 * @author BaseX Team, BSD License
 */
public final class TextRendererTest {
  /**
   * A queued XQuery result cannot be published after switching syntax.
   * @throws Exception exception
   */
  @Test public void syntaxChange() throws Exception {
    final Field coloring = TextRenderer.class.getDeclaredField("coloring");
    coloring.setAccessible(true);
    final Field analysis = TextRenderer.class.getDeclaredField("analysis");
    analysis.setAccessible(true);
    final TextRenderer[] renderer = new TextRenderer[1];
    SwingUtilities.invokeAndWait(() -> {
      final GUIOptions options = new GUIOptions();
      options.set(GUIOptions.WORDWRAP, false);
      GUIConstants.init(options);
      final EditorOptions opts = new EditorOptions(options);
      final TextEditor editor = new TextEditor(opts);
      editor.text(Token.token("1"));
      renderer[0] = new TextRenderer(editor, null, null, true, false, opts);
      renderer[0].syntax(new SyntaxXQuery());
      renderer[0].colors();
      try {
        ((Future<?>) coloring.get(renderer[0])).get(30, TimeUnit.SECONDS);
      } catch(final Exception ex) {
        throw new AssertionError(ex);
      }
      renderer[0].syntax(new SyntaxXML());
    });
    SwingUtilities.invokeAndWait(() -> {
      try {
        assertNull(analysis.get(renderer[0]));
      } catch(final IllegalAccessException ex) {
        throw new AssertionError(ex);
      } finally {
        renderer[0].removeNotify();
      }
    });
  }
}
