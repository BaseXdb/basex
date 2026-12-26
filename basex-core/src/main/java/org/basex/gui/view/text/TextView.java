package org.basex.gui.view.text;

import static org.basex.core.Text.*;
import static org.basex.gui.GUIConstants.*;
import static org.basex.util.Token.*;

import java.awt.*;
import java.io.*;

import javax.swing.*;

import org.basex.core.*;
import org.basex.gui.*;
import org.basex.gui.layout.*;
import org.basex.gui.layout.BaseXFileChooser.*;
import org.basex.gui.text.*;
import org.basex.gui.view.*;
import org.basex.io.*;
import org.basex.io.out.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.seq.*;
import org.basex.util.*;

/**
 * This class offers a fast text view, using the {@link TextPanel} class.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class TextView extends View {
  /** Search editor. */
  private final SearchEditor editor;

  /** Info label for total time. */
  private final BaseXLabel label;
  /** Text Area. */
  private final TextPanel text;

  /** Cached command (can be {@code null}). */
  private Command cachedCmd;
  /** Cached nodes (can be {@code null}). */
  private DBNodes cachedNodes;

  /**
   * Default constructor.
   * @param notifier view notifier
   */
  public TextView(final ViewNotifier notifier) {
    super(TEXTVIEW, notifier, GUIOptions.SHOWTEXT, false);
    border(5).layout(new BorderLayout(0, 5));

    text = new TextPanel(gui);
    text.setSyntax(new SyntaxXML());
    editor = new SearchEditor(gui, text);
    label = new BaseXLabel(" ").resize(1.25f);

    final AbstractButton save = BaseXButton.get("c_save", SAVE, false, gui);
    save.addActionListener(e -> save());

    final BaseXToolBar buttons = new BaseXToolBar();
    buttons.add(save);
    buttons.add(editor.button());

    final BaseXBack north = new BaseXBack(false).layout(new BorderLayout(10, 10));
    north.add(buttons, BorderLayout.WEST);
    north.add(label, BorderLayout.CENTER);
    north.add(new BaseXHeader(RESULT), BorderLayout.EAST);
    add(north, BorderLayout.NORTH);

    add(editor, BorderLayout.CENTER);
    refreshLayout();
  }

  /**
   * Focuses the text.
   */
  public void focusText() {
    text.requestFocusInWindow();
  }

  @Override
  public void refreshInit() {
    refreshContext(true, true);
  }

  @Override
  public void refreshMark() {
    final Context context = gui.context;
    final DBNodes nodes = context.marked;
    setText(nodes != null && nodes.isEmpty() ? context.current() : nodes);
  }

  @Override
  public void refreshContext(final boolean more, final boolean quick) {
    setText(gui.context.current());
  }

  @Override
  public void refreshLayout() {
    text.setFont(mfont);
    editor.bar().refreshLayout();
  }

  @Override
  public void refreshUpdate() {
    refreshContext(true, true);
  }

  /**
   * Serializes the specified value.
   * @param value value to display (can be {@code null})
   */
  public void setText(final Value value) {
    final Context context = gui.context;
    if(visible()) {
      cachedNodes = null;
      cachedCmd = null;
      try {
        final ArrayOutput ao = new ArrayOutput();
        long size = 0;
        if(value != null) {
          ao.setLimit(gui.gopts.get(GUIOptions.MAXTEXT));
          value.serialize(Serializer.unencoded(ao, context.options.get(MainOptions.SERIALIZER)));
          size = value.size();
        }
        setText(ao, size, null);
        if(ao.finished() && value instanceof final DBNodes nodes) cachedNodes = nodes;
      } catch(final IOException ex) {
        Util.debug(ex);
        setText(new ArrayOutput(), 0, ex);
      }
    }
  }

  /**
   * Caches the output, or indicates that the query must be executed again in order to retrieve
   * the full result.
   * @param out cached output
   * @param command command
   * @param result result (can be {@code null})
   * @throws QueryException query exception
   */
  public void cache(final ArrayOutput out, final Command command, final Value result)
      throws QueryException {

    // cache command or node set
    cachedCmd = null;
    cachedNodes = null;

    final int max = gui.gopts.get(GUIOptions.MAXRESULTS);
    boolean cacheCmd = false;
    if(result != null && result.size() >= max) {
      // result was larger than number of retrieved result items: create new command instance
      cacheCmd = true;
    } else if(out.finished()) {
      // cache is exhausted... cache node set, or create new command instance
      if(result instanceof final DBNodes nodes) cachedNodes = nodes;
      else cacheCmd = true;
    }
    // otherwise, the displayed text and the cached result are equal

    // create new command instance
    if(cacheCmd) cachedCmd = command.copy(gui.context);
  }

  /**
   * Sets the output text.
   * @param out cached output
   * @param results number of results
   * @param throwable error, can be {@code null}
   */
  public void setText(final ArrayOutput out, final long results, final Throwable throwable) {
    final byte[] buffer = out.buffer();
    final int size = (int) out.size();
    final byte[] chop = token(ELLIPSIS);
    final int cl = chop.length;
    if(out.finished() && size >= cl) Array.copyFromStart(chop, cl, buffer, size - cl);
    text.setText(buffer, size);

    String info;
    if(throwable != null) {
      info = throwable.getLocalizedMessage();
    } else {
      info = BaseXLayout.results(results, size, gui);
      if(out.finished()) info += " (" + CHOPPED + ')';
    }
    label.setText(info);
  }

  /**
   * Saves the displayed text.
   */
  private void save() {
    final BaseXFileChooser fc = new BaseXFileChooser(gui,
        SAVE_AS, gui.gopts.get(GUIOptions.WORKPATH)).suffix(IO.XMLSUFFIX);

    final IOFile file = fc.select(Mode.FSAVE);
    // a paused query may have locked the database
    if(file == null || cachedCmd != null && !gui.stopDebugging()) return;
    gui.gopts.setFile(GUIOptions.WORKPATH, file.parent());

    BaseXLayout.busy(text, () -> {
      try(PrintOutput out = new PrintOutput(file)) {
        final Context context = gui.context;
        if(cachedCmd != null) {
          cachedCmd.execute(context, out);
        } else if(cachedNodes != null) {
          cachedNodes.serialize(Serializer.get(out, context.options.get(MainOptions.SERIALIZER)));
        } else {
          out.write(text.getText());
        }
      } catch(final IOException ex) {
        Util.debug(ex);
        BaseXDialog.error(gui, Util.info(FILE_NOT_SAVED_X, file));
      }
    });
  }
}
