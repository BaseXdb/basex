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
import org.basex.gui.text.*;
import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.query.edit.*;
import org.basex.query.func.inspect.*;
import org.basex.query.func.inspect.CodeCheck.*;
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
    if(decl != null) find(editor, FIND_USAGES, decl.global(), text -> Usage.find(text, decl));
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
      final DialogRename dialog = new DialogRename(gui, renaming.name(), renaming::valid);
      if(!dialog.ok() || editor.getText() != text ||
        eq(dialog.name(), token(renaming.name()))) return;
      // changes of a single file can be undone in the editor
      if(single) editor.rename(renaming, dialog.name());
      else view.project.change(renaming.apply(dialog.name()), 0);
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
      find(editor, FIND_CODE, true, text -> Usage.find(text, pattern));
    } else if(editor.hasDeclarations() && !(editor.opened() &&
        view.project.contains(editor.file())) &&
        !Usage.find(editor.getText(), pattern).isEmpty()) {
      // code of the current text would be found, but not replaced
      BaseXDialog.error(gui, Util.info(NOT_IN_PROJECT_X, editor.file().name()));
    } else if(saved()) {
      final Changes changes = new Changes(pattern, replacement);
      run(() -> {
        for(final String path : view.project.scan(true)) changes.add(new IOFile(path));
        return changes;
      }, result -> {
        final int skipped = result.skipped();
        if(result.files().isEmpty()) {
          gui.status.setText(FIND_CODE + COLS + Util.info(STRINGS_REPLACED_X, 0) + (skipped == 0 ?
            "" : ", " + Util.info(FILES_SKIPPED_X, BaseXLayout.format(skipped))), true);
        } else {
          view.project.change(result.files(), skipped);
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
      final ArrayList<Problem> problems = CodeCheck.check(paths, gui.context);
      problems.sort(Comparator.comparing((Problem problem) -> !problem.path().equals(current)).
        thenComparing(problem -> List.of("error", "warning", "info").indexOf(problem.level())));

      final ArrayList<Target> targets = new ArrayList<>();
      final HashMap<String, byte[]> texts = new HashMap<>();
      texts.put(current, text);
      for(final Problem problem : problems) {
        final String path = problem.path();
        final IOFile file = new IOFile(path);
        final byte[] contents = texts.computeIfAbsent(path, p -> contents(file));
        targets.add(new Target(path.equals(current) ? null : file, problem.line() + ": [" +
          problem.level() + "] " + problem.message(),
          EditorView.pos(contents, problem.line(), problem.column()), null));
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
   * @param usages returns the hits of a text
   */
  private void find(final EditorArea editor, final String title, final boolean global,
      final Function<byte[], ArrayList<Usage>> usages) {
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
      final ArrayList<Target> targets = new ArrayList<>();
      for(final Usage usage : usages.apply(text)) targets.add(new Target(null, usage));
      texts.forEach((path, contents) -> {
        if(targets.size() >= max) return;
        final IOFile file = new IOFile(path);
        for(final Usage usage : usages.apply(contents != null ? contents : contents(file)))
          targets.add(new Target(file, usage));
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
  private static byte[] contents(final IOFile file) {
    try {
      return new NewlineInput(file).content();
    } catch(final IOException ex) {
      Util.debug(ex);
      return EMPTY;
    }
  }
}
