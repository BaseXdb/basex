package org.basex.gui.layout;

import java.util.concurrent.*;
import java.util.function.*;

import javax.swing.*;

import org.basex.util.*;

/**
 * Runs background tasks with the {@link SwingWorker} class.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class GUIWorker {
  /** Hidden constructor. */
  private GUIWorker() { }

  /**
   * Runs a task in the background and processes its result in the event dispatch thread.
   * @param <T> result type
   * @param task background task
   * @param done processes the result
   * @param failed processes an exception
   */
  public static <T> void run(final Callable<T> task, final Consumer<T> done,
      final Consumer<Exception> failed) {
    new SwingWorker<T, T>() {
      @Override
      protected T doInBackground() throws Exception {
        return task.call();
      }

      @Override
      protected void done() {
        try {
          done.accept(get());
        } catch(final Exception ex) {
          if(ex.getCause() instanceof InterruptedException) Util.debug(ex);
          else failed.accept(ex);
        }
      }
    }.execute();
  }
}
