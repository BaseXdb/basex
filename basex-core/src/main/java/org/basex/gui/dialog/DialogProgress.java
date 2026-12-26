package org.basex.gui.dialog;

import static org.basex.core.Text.*;

import java.awt.*;
import java.awt.event.*;

import javax.swing.*;

import org.basex.core.*;
import org.basex.core.jobs.*;
import org.basex.gui.*;
import org.basex.gui.layout.*;
import org.basex.util.*;

/**
 * Dialog window for displaying the progress of a command execution.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DialogProgress extends BaseXDialog implements ActionListener {
  /** Maximum value of progress bar. */
  private static final int MAX = 600;
  /** Refresh action. */
  private final Timer timer = new Timer(100, this);
  /** Information label. */
  private BaseXLabel info;
  /** Cancel button (can be {@code null}). */
  private BaseXButton cancel;
  /** Executed job (can be {@code null}). */
  private Job job;
  /** Progress bar (can be {@code null}). */
  private JProgressBar bar;

  /**
   * Default constructor.
   * @param win calling window
   * @param jb progress reference
   */
  private DialogProgress(final BaseXWindow win, final Job jb) {
    super(win, "");
    info = new BaseXLabel(" ", true, true);
    set(info, BorderLayout.NORTH);

    if(jb.supportsProg()) {
      bar = new JProgressBar(0, MAX);
      set(bar, BorderLayout.CENTER);
    } else {
      bar = null;
    }
    BaseXLayout.setWidth(info, MAX);

    final BaseXBack s = new BaseXBack(new BorderLayout()).border(10, 0, 0, 0);
    final BaseXBack m = new BaseXBack(new ColumnLayout(5));
    m.add(new BaseXLabel(MEMUSED_C));
    m.add(new BaseXMem(this, false));
    s.add(m, BorderLayout.WEST);

    if(jb.stoppable()) {
      cancel = new BaseXButton(this, B_CANCEL);
      s.add(cancel, BorderLayout.EAST);
    }
    set(s, BorderLayout.SOUTH);

    job = jb;
    timer.start();
    pack();
    setLocationRelativeTo(win.component());
  }

  @Override
  public void cancel() {
    if(cancel != null) cancel.setEnabled(false);
    job.stop();
  }

  @Override
  public void close() {
    dispose();
  }

  @Override
  public void dispose() {
    timer.stop();
    job = null;
    super.dispose();
  }

  @Override
  public void actionPerformed(final ActionEvent e) {
    // refresh events can be queued before the dialog is disposed
    if(job == null) return;
    final Job active = job.active();
    setTitle(active.shortInfo());
    final String detail = active.detailedInfo();
    info.setText(detail.isEmpty() ? " " : detail);
    if(bar != null) bar.setValue((int) (active.progressInfo() * MAX));
  }

  /**
   * Runs the specified job in a new thread, decorated by a progress dialog, and returns
   * when the job has finished or was canceled.
   * @param <J> job type
   * @param gui reference to the main window
   * @param job job to be run
   */
  public static <J extends Job & Runnable> void execute(final GUI gui, final J job) {
    final DialogProgress wait = new DialogProgress(gui, job);
    new Thread(() -> {
      try {
        job.run();
      } finally {
        // the dialog is disposed in the event queue: the job may end before it is made visible
        EventQueue.invokeLater(wait::dispose);
      }
    }).start();
    wait.setVisible(true);
  }

  /**
   * Runs the specified commands, decorated by a progress dialog, and
   * calls {@link BaseXDialog#action} if the dialog is closed.
   * @param win calling window
   * @param cmds commands to be run
   */
  public static void execute(final BaseXWindow win, final Command... cmds) {
    execute(win, null, cmds);
  }

  /**
   * Runs the specified commands, decorated by a progress dialog, and
   * calls {@link BaseXDialog#action} if the dialog is closed.
   * @param win calling window
   * @param post post-processing step (can be {@code null})
   * @param cmds commands to be run
   */
  static void execute(final BaseXWindow win, final Runnable post, final Command... cmds) {
    final GUI gui = win.gui();
    final BaseXDialog dialog = win.dialog();
    if(!gui.stopDebugging()) return;
    for(final Command cmd : cmds) {
      // reset views
      final boolean newData = cmd.newData(gui.context);
      if(newData) gui.notify.init();

      // create wait dialog
      final DialogProgress wait = new DialogProgress(win, cmd);

      // start command thread
      new Thread(() -> {
        // execute command
        final Performance perf = new Performance();
        gui.updating = cmd.updating(gui.context);
        boolean ok = true;
        String info;
        try {
          cmd.execute(gui.context);
          info = cmd.info();
        } catch(final BaseXException ex) {
          Util.debug(ex);
          ok = false;
          info = Util.message(ex);
        } finally {
          gui.updating = false;
        }

        // return status information, close the progress window and report a failed command
        final String time = perf.toString(), message = info;
        final boolean success = ok;
        EventQueue.invokeLater(() -> {
          gui.info.setInfo(message, cmd, time, success, true);
          gui.status.setText(cmd + ": " + time, true);
          wait.dispose();
          if(!success) BaseXDialog.error(gui,
            message.equals(INTERRUPTED) ? COMMAND_CANCELED : message);
        });
      }).start();

      // show progress windows until being disposed
      wait.setVisible(true);

      // initialize views if database was closed before
      if(newData) gui.notify.init();
      else if(cmd.updating(gui.context)) gui.notify.update();
      gui.editor.refreshContextLabel();
    }
    if(dialog != null && dialog.isVisible()) dialog.action(dialog);
    if(post != null) SwingUtilities.invokeLater(post);
  }
}
