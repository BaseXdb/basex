package org.basex.gui.view.editor;

import static org.basex.core.Text.*;
import static org.basex.util.Token.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

import org.basex.gui.*;
import org.basex.gui.dialog.*;
import org.basex.gui.dialog.DialogJump.*;
import org.basex.gui.layout.*;
import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.query.QueryInfo.*;
import org.basex.query.edit.*;
import org.basex.query.func.inspect.*;
import org.basex.util.*;

/**
 * Finds, changes and checks the code of a project in the background.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ProjectCode {
  /** Editor view. */
  private final EditorView view;
  /** Reference to the main window. */
  private final GUI gui;

  /**
   * Constructor.
   * @param view editor view
   */
  ProjectCode(final EditorView view) {
    this.view = view;
    gui = view.gui;
  }

  /**
   * Finds the usages of the name at the caret and shows the result.
   */
  public void usages() {
    final EditorArea editor = view.getEditor();
    final Declaration decl = editor.symbol();
    if(decl != null) find(editor, FIND_USAGES, decl.global(), decl::usages);
  }

  /**
   * Renames the name at the caret in all files that refer to it.
   * @param editor editor
   */
  void rename(final EditorArea editor) {
    // the names are replaced in the saved files
    if(!saved()) return;
    final TreeSet<String> paths = new TreeSet<>(IO.COMPARATOR);
    for(final EditorArea edit : view.editors()) {
      if(edit.opened() && edit.hasDeclarations()) paths.add(edit.file().path());
    }
    final Renaming renaming = editor.renaming();
    if(renaming == null) return;
    paths.add(renaming.file.path());
    final byte[] text = editor.getText();
    final String current = editor.file().path();

    run(() -> {
      paths.addAll(view.project.scan(true));
      return renaming.find(paths);
    }, path -> {
      if(!unchanged(editor, text)) return;
      if(path != null) {
        BaseXDialog.error(gui, Util.info(NOT_PARSED_X, path));
        return;
      }
      final ArrayList<String> changed = renaming.paths();
      final boolean single = changed.equals(List.of(current));
      // references to files outside the project are unknown
      for(final String pth : changed) {
        if(!single && !view.project.contains(new IOFile(pth))) {
          BaseXDialog.error(gui, Util.info(NOT_IN_PROJECT_X, pth));
          return;
        }
      }
      final DialogText dialog = DialogText.rename(gui, renaming.name(), renaming::valid);
      if(!dialog.ok() || editor.getText() != text || dialog.text().equals(renaming.name())) return;
      final byte[] name = token(dialog.text());
      // changes of a single file can be undone in the editor
      if(single) editor.rename(renaming, name);
      else view.project.change(renaming.apply(name), 0);
    });
  }

  /**
   * Finds or replaces code.
   */
  public void find() {
    final EditorArea editor = view.getEditor();
    final DialogCode dialog = new DialogCode(gui, editor.searchString());
    if(!dialog.ok()) return;
    final CodePattern pattern = dialog.pattern(), replacement = dialog.replacement();
    if(replacement == null) {
      find(editor, FIND_CODE, true, pattern::find);
    } else if(editor.hasDeclarations() && !(editor.opened() &&
        view.project.contains(editor.file())) && !pattern.find(editor.getText()).isEmpty()) {
      // code of the current text would be found, but not replaced
      BaseXDialog.error(gui, Util.info(NOT_IN_PROJECT_X, editor.file().name()));
    } else if(saved()) {
      final TreeMap<String, FileChange> changes = new TreeMap<>();
      run(() -> {
        int skipped = 0;
        for(final String path : view.project.scan(true)) {
          final FileChange change = pattern.replace(new IOFile(path), replacement);
          if(change == null) skipped++;
          else if(change.count() != 0) changes.put(path, change);
        }
        return skipped;
      }, skipped -> {
        if(changes.isEmpty()) {
          gui.status.setText(FIND_CODE + COLS + Util.info(STRINGS_REPLACED_X, 0) + (skipped == 0 ?
            "" : ", " + Util.info(FILES_SKIPPED_X, BaseXLayout.format(skipped))), true);
        } else {
          view.project.change(changes, skipped);
        }
      });
    }
  }

  /**
   * Checks all files and shows the problems.
   */
  public void check() {
    // the checks are based on the saved files, even if the user decides not to save the changes
    saved();
    final EditorArea editor = view.getEditor();
    final String current = editor.file().path();
    final byte[] text = editor.getText();
    final TreeSet<String> paths = new TreeSet<>(IO.COMPARATOR);
    if(editor.hasDeclarations() && editor.opened()) paths.add(current);

    run(() -> {
      paths.addAll(view.project.scan(true));
      // problems of the current file are shown first, errors precede other problems
      final ArrayList<Remark> problems = CodeCheck.check(paths, gui.context);
      problems.sort(Comparator.comparing((Remark problem) ->
        !IO.equals(problem.info().path(), current)).
        thenComparing(Remark::severity, Comparator.reverseOrder()));

      final ArrayList<Target> targets = new ArrayList<>();
      final TreeMap<String, byte[]> texts = new TreeMap<>(IO.COMPARATOR);
      texts.put(current, text);
      for(final Remark problem : problems) {
        final InputInfo ii = problem.info();
        final String path = ii.path();
        final IOFile file = new IOFile(path);
        final byte[] contents = texts.computeIfAbsent(path, p -> contents(file));
        targets.add(new Target(IO.equals(path, current) ? null : file, '[' +
          Enums.string(problem.severity()) + "] " + problem.message(), ii.line(),
          EditorView.pos(contents, ii.line(), ii.column()), null));
      }
      return targets;
    }, targets -> {
      if(targets.isEmpty()) gui.status.setText(CHECK_PROJECT + COLS + OK, true);
      else show(editor, text, CHECK_PROJECT, targets);
    });
  }

  /**
   * Searches the current text and the files of the project.
   * @param editor editor
   * @param title title of the dialog with the result
   * @param global search other texts
   * @param hits returns the start and end positions of the hits in a text
   */
  private void find(final EditorArea editor, final String title, final boolean global,
      final Function<byte[], ArrayList<int[]>> hits) {
    // the contents of opened files may not have been saved yet
    final TreeMap<String, byte[]> texts = new TreeMap<>(IO.COMPARATOR);
    if(global) {
      for(final EditorArea edit : view.editors()) {
        if(edit.hasDeclarations()) texts.put(edit.file().path(), edit.getText());
      }
    }
    final String current = editor.file().path();
    final byte[] text = editor.getText();
    final int max = gui.gopts.get(GUIOptions.MAXHITS);

    run(() -> {
      if(global) {
        for(final String path : view.project.scan(false)) texts.putIfAbsent(path, null);
      }
      texts.remove(current);
      final ArrayList<Target> targets = Target.get(null, text, hits.apply(text));
      texts.forEach((path, contents) -> {
        if(targets.size() >= max) return;
        final IOFile file = new IOFile(path);
        final byte[] txt = contents != null ? contents : contents(file);
        targets.addAll(Target.get(file, txt, hits.apply(txt)));
      });
      return targets;
    }, targets -> show(editor, text, title, targets));
  }

  /**
   * Runs a task in the background and processes its result.
   * @param <T> result type
   * @param task task
   * @param done processes the result
   */
  private <T> void run(final Callable<T> task, final Consumer<T> done) {
    GUIWorker.run(task, done, ex -> {
      Util.debug(ex);
      BaseXDialog.error(gui, Util.message(Util.rootException(ex)));
    });
  }

  /**
   * Shows the result of a task, unless it is outdated.
   * @param editor editor
   * @param text text for which the task was started
   * @param title title of the dialog
   * @param targets targets
   */
  private void show(final EditorArea editor, final byte[] text, final String title,
      final ArrayList<Target> targets) {
    if(unchanged(editor, text)) editor.jump(title, gui.getWidth() / 3, targets);
  }

  /**
   * Checks if an editor is still selected and if its text has not been changed.
   * @param editor editor
   * @param text text for which a task was started
   * @return result of check
   */
  private boolean unchanged(final EditorArea editor, final byte[] text) {
    return view.getEditor() == editor && editor.getText() == text;
  }

  /**
   * Saves all modified editors before the files of the project are checked or changed.
   * @return {@code false} if saving was rejected or failed
   */
  private boolean saved() {
    final ArrayList<EditorArea> modified = new ArrayList<>();
    final StringJoiner names = new StringJoiner(", ");
    for(final EditorArea edit : view.editors()) {
      if(!edit.opened() || !edit.modified()) continue;
      modified.add(edit);
      names.add(edit.file().name());
    }
    // ask before saving the files
    if(!modified.isEmpty() && !gui.gopts.get(GUIOptions.SAVERUN) &&
      !BaseXDialog.confirm(gui, Util.info(CLOSE_FILE_X, names))) return false;

    for(final EditorArea edit : modified) {
      if(!edit.save()) return false;
    }
    return true;
  }

  /**
   * Returns the contents of a file.
   * @param file file
   * @return contents (empty if the file cannot be read)
   */
  public static byte[] contents(final IOFile file) {
    try {
      return new NewlineInput(file).content();
    } catch(final IOException ex) {
      Util.debug(ex);
      return EMPTY;
    }
  }
}
