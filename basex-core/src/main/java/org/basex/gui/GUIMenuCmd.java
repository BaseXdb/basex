package org.basex.gui;

import static org.basex.core.Text.*;

import java.awt.*;
import java.util.function.*;

import org.basex.core.*;
import org.basex.core.cmd.*;
import org.basex.data.*;
import org.basex.gui.dialog.*;
import org.basex.gui.layout.*;
import org.basex.gui.text.TextEditor.*;
import org.basex.gui.view.*;
import org.basex.gui.view.editor.*;
import org.basex.io.*;
import org.basex.io.serial.*;
import org.basex.query.debug.*;
import org.basex.query.value.seq.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.basex.util.options.*;
import org.basex.util.options.Options.*;

/**
 * This enumeration encapsulates all commands that are triggered by GUI operations.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public enum GUIMenuCmd implements GUICommand {

  /* DATABASE MENU */

  /** Opens a dialog to create a new database. */
  C_CREATE(NEW + ELLIPSIS, "% N", Requires.NOTHING) {
    @Override
    public void execute(final GUI gui) {
      // open file chooser for XML creation
      final DialogNew dialog = new DialogNew(gui);
      if(!dialog.ok()) return;
      final String in = gui.gopts.get(GUIOptions.INPUTPATH);
      final String db = gui.gopts.get(GUIOptions.DBNAME);
      DialogProgress.execute(gui, new CreateDB(db, in.isEmpty() ? null : in));
    }
  },

  /** Opens a dialog to manage databases. */
  C_OPEN_MANAGE(OPEN_MANAGE + ELLIPSIS, "% M", Requires.NOTHING) {
    @Override
    public void execute(final GUI gui) {
      if(new DialogManage(gui).nodb() && BaseXDialog.confirm(gui, NEW_DB_QUESTION))
        C_CREATE.execute(gui);
    }
  },

  /** Shows database info. */
  C_PROPERTIES(PROPERTIES + ELLIPSIS, "% shift M", Requires.DATA, gui -> new DialogProps(gui)),

  /** Exports a database. */
  C_EXPORT(EXPORT + ELLIPSIS, null, Requires.DATA) {
    @Override
    public void execute(final GUI gui) {
      final DialogExport dialog = new DialogExport(gui);
      if(!dialog.ok()) return;

      final IOFile root = new IOFile(dialog.path());

      // check if existing files will be overwritten
      if(root.exists()) {
        IOFile file = null;
        boolean overwrite = false;
        final Data data = gui.context.data();
        final IntList docs = data.resources.docs();
        final int ds = docs.size();
        for(int d = 0; d < ds; d++) {
          final IOFile target = root.resolve(Token.string(data.text(docs.get(d), true)));
          if(target.exists()) {
            if(overwrite) {
              // more than one file will be overwritten; check remaining tests
              file = null;
              break;
            }
            file = target;
            overwrite = true;
          }
        }
        if(overwrite) {
          // show message for overwriting files or directories
          final String msg = file == null ? FILES_REPLACE_X : FILE_EXISTS_X;
          if(file == null) file = root;
          if(!BaseXDialog.confirmDestructive(gui, Util.info(msg, file))) return;
        }
      }
      DialogProgress.execute(gui, new Export(root.path()));
    }
  },

  /** Closes the database. */
  C_CLOSE(CLOSE, Prop.MAC ? null : "% Q", Requires.DATA, gui -> gui.execute(new Close())),

  /** Creates a new file in the editor. */
  C_EDIT_NEW(NEW, "% T", Requires.NOTHING, gui -> gui.editor.newFile()),

  /** Opens a new file in the editor. */
  C_EDIT_OPEN(OPEN + ELLIPSIS, "% O", Requires.NOTHING, gui -> gui.editor.open()),

  /** Reverts the current editor file. */
  C_EDIT_REVERT(REVERT + ELLIPSIS, null, Requires.VISIBLE_EDITOR,
      gui -> gui.editor.getEditor().reopen(true)) {
    @Override
    boolean available(final GUI gui) {
      final EditorArea ea = gui.editor.getEditor();
      return ea.opened() && ea.modified();
    }
  },

  /** Saves the current file in the editor. */
  C_EDIT_SAVE(SAVE, "% S", Requires.VISIBLE_EDITOR, gui -> gui.editor.save()) {
    @Override
    boolean available(final GUI gui) {
      final EditorArea ea = gui.editor.getEditor();
      return ea.modified() || !ea.opened();
    }
  },

  /** Saves the current editor file under a new name. */
  C_EDIT_SAVE_AS(SAVE_AS + ELLIPSIS, "% shift S", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.saveAs()),

  /** Saves a copy of the current editor file. */
  C_EDIT_SAVE_COPY_AS(SAVE_COPY_AS + ELLIPSIS, null, Requires.VISIBLE_EDITOR,
      gui -> gui.editor.saveCopyAs()),

  /** Closes the current editor file. */
  C_EDIT_CLOSE(CLOSE, "% W", Requires.VISIBLE_EDITOR, gui -> gui.editor.close(null)),

  /** Closes all editor files. */
  C_EDIT_CLOSE_ALL(CLOSE_ALL, "% shift W", Requires.VISIBLE_EDITOR, gui -> gui.editor.closeAll()),

  /** Runs the currently opened query. */
  C_GO(RUN_QUERY, "% ENTER", Requires.VISIBLE_EDITOR, gui -> gui.editor.run(Action.EXECUTE)),

  /** Runs the tests of the currently opened file. */
  C_TEST(RUN_TESTS, "% shift ENTER", Requires.VISIBLE_EDITOR, gui -> gui.editor.run(Action.TEST)) {
    @Override
    boolean available(final GUI gui) {
      return gui.editor.testable();
    }
  },

  /** Debugs the currently opened query, or continues or pauses a debugged query. */
  C_DEBUG(DEBUG_QUERY, "% alt ENTER", Requires.VISIBLE_EDITOR, gui -> gui.editor.debug()) {
    @Override
    boolean available(final GUI gui) {
      return gui.editor.debug.active() || gui.editor.debuggable();
    }
  },

  /** Continues or pauses a debugged query. */
  C_RESUME(RESUME + '/' + PAUSE, "F8", Requires.VISIBLE_EDITOR, gui -> gui.editor.debug.resume()) {
    @Override
    boolean available(final GUI gui) {
      return gui.editor.debug.active();
    }
  },

  /** Steps over the current expression. */
  C_STEP_OVER(STEP_OVER, "F6", Requires.PAUSED_QUERY,
      gui -> gui.editor.debug.command(QueryDebugger.Command.OVER)),

  /** Steps into the current expression. */
  C_STEP_INTO(STEP_INTO, "F5", Requires.PAUSED_QUERY,
      gui -> gui.editor.debug.command(QueryDebugger.Command.INTO)),

  /** Steps out of the current function. */
  C_STEP_OUT(STEP_OUT, "F7", Requires.PAUSED_QUERY,
      gui -> gui.editor.debug.command(QueryDebugger.Command.OUT)),

  /** Debugs the current query, or continues it, until the line with the caret is reached. */
  C_RUN_TO_CURSOR(RUN_TO_CURSOR, "shift F8", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.runToCursor()) {
    @Override
    boolean available(final GUI gui) {
      return gui.editor.debug.active() ? gui.editor.debug.paused() : gui.editor.debuggable();
    }
  },

  /** Selects the previous call of a debugged query. */
  C_PREVIOUS_CALL(PREVIOUS_CALL, "% alt UP", Requires.PAUSED_QUERY,
      gui -> gui.editor.debug.selectCall(false)),

  /** Selects the next call of a debugged query. */
  C_NEXT_CALL(NEXT_CALL, "% alt DOWN", Requires.PAUSED_QUERY,
      gui -> gui.editor.debug.selectCall(true)),

  /** Adds or removes a breakpoint. */
  C_TOGGLE_BREAKPOINT(TOGGLE_BREAKPOINT, "% F8", Requires.XQUERY_EDITOR,
      gui -> gui.editor.getEditor().toggleBreakpoint()),

  /** Enables or disables a breakpoint. */
  C_DISABLE_BREAKPOINT(DISABLE_BREAKPOINT, null, Requires.XQUERY_EDITOR,
      gui -> gui.editor.getEditor().disableBreakpoint()),

  /** Edits the condition of a breakpoint. */
  C_BREAKPOINT_CONDITION(BREAKPOINT_CONDITION + ELLIPSIS, "% shift F8", Requires.XQUERY_EDITOR,
      gui -> gui.editor.getEditor().breakpointCondition()),

  /** Shows the breakpoints of all files. */
  C_BREAKPOINTS(BREAKPOINTS + ELLIPSIS, "% alt F8", Requires.VISIBLE_EDITOR,
      gui -> new DialogBreakpoints(gui)),

  /** Checks the XQuery files of the project. */
  C_CHECK(CHECK_PROJECT + ELLIPSIS, "% shift COMMA", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.code.check()),

  /** Stops the current command, or closes the debug panel after a query has failed. */
  C_STOP(STOP, "shift ESCAPE", Requires.NOTHING, gui -> {
    if(gui.stoppable()) gui.stop();
    else if(gui.editor.debug.failed()) gui.editor.debugged(null);
  }) {
    @Override
    boolean available(final GUI gui) {
      return gui.stoppable() || visible(gui) && gui.editor.debug.failed();
    }
  },

  /** Edits external variables. */
  C_EXTERNAL_VARIABLES(EXTERNAL_VARIABLES + ELLIPSIS, "% shift E", Requires.VISIBLE_EDITOR,
      gui -> new DialogBindings(gui)),

  /** Indent result. */
  C_INDENT_RESULT(INDENT_RESULT, "% shift I", Requires.NOTHING, GUIOptions.INDENTRESULT) {
    @Override
    void toggled(final GUI gui, final boolean on) {
      final SerializerOptions sopts = gui.context.options.get(MainOptions.SERIALIZER);
      sopts.put(SerializerOptions.INDENT, on ? YesNo.YES : YesNo.NO);
      DialogPrefs.refresh();
      gui.layoutViews();
    }
  },

  /** Jumps to the next error. */
  C_NEXT_ERROR(NEXT_ERROR, "% PERIOD", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.jumpToError(true)),

  /** Jumps to the previous error. */
  C_PREVIOUS_ERROR(PREVIOUS_ERROR, Prop.MAC ? "% shift PERIOD" : "% COMMA",
      Requires.VISIBLE_EDITOR, gui -> gui.editor.jumpToError(false)),

  /** Corrects the error at the caret. */
  C_QUICK_FIX(QUICK_FIX, Prop.MAC ? "% alt PERIOD" : "% shift PERIOD", Requires.XQUERY_EDITOR,
      gui -> gui.editor.getEditor().quickFix()),

  /** Wraps long lines. */
  C_WORD_WRAP(WORD_WRAP, null, Requires.VISIBLE_EDITOR, GUIOptions.WORDWRAP) {
    @Override
    void toggled(final GUI gui, final boolean on) {
      gui.notify.layout();
    }
  },

  /** Adds or removes a comment. */
  C_COMMENT(COMMENT, "% K", Requires.VISIBLE_EDITOR, gui -> gui.editor.getEditor().comment()),

  /** Formats text in the editor. */
  C_FORMAT(FORMAT, "% shift F", Requires.VISIBLE_EDITOR, gui -> gui.editor.getEditor().format()),

  /** Renames a function, type or variable. */
  C_RENAME(RENAME + ELLIPSIS, "% shift R", Requires.XQUERY_EDITOR,
      gui -> gui.editor.getEditor().rename()),

  /** Cleans up XQuery code. */
  C_CLEAN_UP(CLEAN_UP + ELLIPSIS, null, Requires.XQUERY_EDITOR,
      gui -> gui.editor.getEditor().cleanUp()),

  /** Sorts text. */
  C_SORT(SORT + ELLIPSIS, "% U", Requires.VISIBLE_EDITOR, gui -> gui.editor.getEditor().sort()),

  /** Lower case. */
  C_LOWER_CASE(LOWER_CASE, "% shift L", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.getEditor().toCase(Case.LOWER)),

  /** Upper case. */
  C_UPPER_CASE(UPPER_CASE, "% shift U", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.getEditor().toCase(Case.UPPER)),

  /** Title case. */
  C_TITLE_CASE(TITLE_CASE, "% shift T", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.getEditor().toCase(Case.TITLE)),

  /** Jump to matching bracket. */
  C_JUMP_TO_BRACKET(JUMP_TO_BRACKET, "% shift B", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.getEditor().bracket()),

  /** Duplicates lines. */
  C_DUPLICATE_LINES(DUPLICATE_LINES, () -> BaseXKeys.DUPLLINES,
      gui -> gui.editor.getEditor().duplicateLines()),

  /** Deletes lines. */
  C_DELETE_LINES(DELETE_LINES, () -> BaseXKeys.DELLINES,
      gui -> gui.editor.getEditor().deleteLines()),

  /** Moves lines up. */
  C_MOVE_LINES_UP(MOVE_LINES_UP, () -> BaseXKeys.MOVEUP,
      gui -> gui.editor.getEditor().moveLines(false)),

  /** Moves lines down. */
  C_MOVE_LINES_DOWN(MOVE_LINES_DOWN, () -> BaseXKeys.MOVEDOWN,
      gui -> gui.editor.getEditor().moveLines(true)),

  /** Joins lines. */
  C_JOIN_LINES(JOIN_LINES, null, Requires.VISIBLE_EDITOR,
      gui -> gui.editor.getEditor().joinLines()),

  /** Splits lines that exceed the line margin. */
  C_SPLIT_LINES(SPLIT_LINES, null, Requires.VISIBLE_EDITOR,
      gui -> gui.editor.getEditor().splitLines()),

  /** Expands the selection. */
  C_EXPAND_SELECTION(EXPAND_SELECTION, Prop.MAC ? "ctrl shift % RIGHT" : "alt shift RIGHT",
      Requires.VISIBLE_EDITOR, gui -> gui.editor.getEditor().expandSelection()),

  /** Shrinks the selection. */
  C_SHRINK_SELECTION(SHRINK_SELECTION, Prop.MAC ? "ctrl shift % LEFT" : "alt shift LEFT",
      Requires.VISIBLE_EDITOR, gui -> gui.editor.getEditor().shrinkSelection()),

  /** Jumps to the definition of a function or variable. */
  C_GO_TO_DEFINITION(GO_TO_DEFINITION, "% shift J", Requires.XQUERY_EDITOR,
      gui -> gui.editor.getEditor().gotoDefinition()),

  /** Finds and replaces code in the current text and all files of the project. */
  C_FIND_CODE(FIND_CODE + ELLIPSIS, Prop.MAC ? "% alt F" : "% shift H",
      Requires.VISIBLE_EDITOR, gui -> gui.editor.code.find()),

  /** Finds the usages of a function, type, variable or annotation. */
  C_FIND_USAGES(FIND_USAGES + ELLIPSIS, "% shift K", Requires.XQUERY_EDITOR,
      gui -> gui.editor.code.usages()),

  /** Returns to the previously visited position. */
  C_VISIT_BACK(GO_BACK, Prop.MAC ? "ctrl % LEFT" : "alt LEFT", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.visit(false)),

  /** Returns to the next visited position. */
  C_VISIT_FORWARD(GO_FORWARD, Prop.MAC ? "ctrl % RIGHT" : "alt RIGHT", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.visit(true)),

  /** Adds or removes a bookmark. */
  C_TOGGLE_BOOKMARK(TOGGLE_BOOKMARK, "% F2", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.getEditor().toggleBookmark()),

  /** Jumps to the next bookmark. */
  C_NEXT_BOOKMARK(NEXT_BOOKMARK, "F2", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.getEditor().bookmark(true)),

  /** Jumps to the previous bookmark. */
  C_PREVIOUS_BOOKMARK(PREVIOUS_BOOKMARK, "shift F2", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.getEditor().bookmark(false)),

  /** Undoes the last modification. */
  C_UNDO(UNDO, () -> BaseXKeys.UNDOSTEP, gui -> gui.editor.getEditor().history(true)) {
    @Override
    boolean available(final GUI gui) {
      return gui.editor.getEditor().hasHistory(true);
    }
  },

  /** Redoes the last modification. */
  C_REDO(REDO, () -> BaseXKeys.REDOSTEP, gui -> gui.editor.getEditor().history(false)) {
    @Override
    boolean available(final GUI gui) {
      return gui.editor.getEditor().hasHistory(false);
    }
  },

  /** Opens the search bar. */
  C_FIND(FIND + ELLIPSIS, () -> BaseXKeys.FIND, gui -> gui.editor.getEditor().find()),

  /** Jumps to the next search hit. */
  C_FIND_NEXT(FIND_NEXT, () -> BaseXKeys.FINDNEXT, gui -> gui.editor.getEditor().search(true)),

  /** Jumps to the previous search hit. */
  C_FIND_PREVIOUS(FIND_PREVIOUS, () -> BaseXKeys.FINDPREV,
      gui -> gui.editor.getEditor().search(false)),

  /** Jumps to a specific line. */
  C_GO_TO_LINE(GO_TO_LINE + ELLIPSIS, "% L", Requires.VISIBLE_EDITOR,
      gui -> gui.editor.getEditor().gotoLine()),

  /** Jumps to a declaration. */
  C_DECLARATIONS(DECLARATIONS + ELLIPSIS, "% shift O", Requires.XQUERY_EDITOR,
      gui -> gui.editor.getEditor().gotoDeclaration()),

  /** Exits the application. */
  C_EXIT(EXIT, null, Requires.NOTHING, gui -> gui.quit()),

  /* EDIT COMMANDS */

  /** Copies the current database path to the clipboard. */
  C_COPY_PATH(COPY_PATH, null, Requires.DATA) {
    @Override
    public void execute(final GUI gui) {
      final int pre = gui.context.marked.pre(0);
      BaseXLayout.toClipboard(Token.string(ViewData.path(gui.context.data(), pre)));
    }

    @Override
    boolean available(final GUI gui) {
      return marked(gui.context.marked);
    }
  },

  /** Filters the currently marked nodes. */
  C_FILTER_NODES(FILTER_SELECTED, null, Requires.DATA) {
    @Override
    public void execute(final GUI gui) {
      final Context ctx = gui.context;
      DBNodes marked = ctx.marked;
      if(marked.isEmpty()) {
        final int pre = gui.context.focused;
        if(pre == -1) return;
        marked = new DBNodes(ctx.data(), pre);
      }
      gui.notify.context(marked, false, null);
    }

    @Override
    boolean available(final GUI gui) {
      return marked(gui.context.marked);
    }
  },

  /** Shows the editor view. */
  C_SHOW_EDITOR(EDITOR, "% E", Requires.NOTHING, GUIOptions.SHOWEDITOR),

  /** Jumps to the currently edited file. */
  C_JUMP_TO_FILE(JUMP_TO_FILE, "% J", Requires.VISIBLE_EDITOR) {
    @Override
    public void execute(final GUI gui) {
      gui.editor.showProject();
      gui.editor.jumpToFile();
    }
  },

  /** Finds files. */
  C_FIND_CONTENTS(FIND_CONTENTS + ELLIPSIS, Prop.MAC ? "% shift H" : "% H",
      Requires.VISIBLE_EDITOR) {
    @Override
    public void execute(final GUI gui) {
      gui.editor.showProject();
      gui.editor.findFiles();
    }
  },

  /** Shows the XQuery project structure. */
  C_SHOW_PROJECT(PROJECT, "% P", Requires.VISIBLE_EDITOR, GUIOptions.SHOWPROJECT) {
    @Override
    void toggled(final GUI gui, final boolean on) {
      gui.editor.toggleProject();
    }
  },

  /** Shows info. */
  C_SHOW_INFO(INFO, "% I", Requires.NOTHING, GUIOptions.SHOWINFO),

  /** Repository manager. */
  C_PACKAGES(PACKAGES + ELLIPSIS, null, Requires.NOTHING, gui -> new DialogPackages(gui)),

  /* VIEW MENU */

  /** Shows the buttons. */
  C_SHOW_BUTTONS(BUTTONS, null, Requires.NOTHING, GUIOptions.SHOWBUTTONS) {
    @Override
    void toggled(final GUI gui, final boolean on) {
      gui.updateControl(gui.buttons, on, BorderLayout.CENTER);
    }
  },

  /** Show Input Field. */
  C_SHOW_INPUT_BAR(INPUT_BAR, null, Requires.NOTHING, GUIOptions.SHOWINPUT) {
    @Override
    void toggled(final GUI gui, final boolean on) {
      gui.updateControl(gui.nav, on, BorderLayout.SOUTH);
    }
  },

  /** Shows the text view. */
  C_SHOW_RESULT(RESULT, "% R", Requires.NOTHING, GUIOptions.SHOWTEXT),

  /** Shows the map. */
  C_SHOW_MAP(MAP, "% 1", Requires.DATA, GUIOptions.SHOWMAP),

  /** Shows the tree view. */
  C_SHOW_TREE(TREE, "% 2", Requires.DATA, GUIOptions.SHOWTREE),

  /** Shows the folder view. */
  C_SHOW_FOLDER(FOLDER, "% 3", Requires.DATA, GUIOptions.SHOWFOLDER),

  /** Shows the plot view. */
  C_SHOW_PLOT(PLOT, "% 4", Requires.DATA, GUIOptions.SHOWPLOT),

  /** Shows the table view. */
  C_SHOW_TABLE(TABLE, "% 5", Requires.DATA, GUIOptions.SHOWTABLE),

  /** Shows the explorer view. */
  C_SHOW_EXPLORE(EXPLORER, "% 6", Requires.DATA, GUIOptions.SHOWEXPLORE),

  /** Shows used memory. */
  C_SHOW_MEM(USED_MEM + ELLIPSIS, null, Requires.NOTHING, gui -> DialogMem.show(gui)),

  /* OPTION MENU */

  /** Profiling of function calls on/off. */
  C_PROFILE(PROFILE_FUNCTIONS, null, Requires.NOTHING, GUIOptions.PROFILE),

  /** Remarks on all optimizations on/off. */
  C_SHOW_ALL_OPTS(SHOW_ALL_OPTS, null, Requires.NOTHING, GUIOptions.ALLOPTS),

  /** Real-time compilation on/off. */
  C_RT_COMPILATION(RT_COMPILATION, null, Requires.NOTHING, GUIOptions.COMPILERT),

  /** Real-time execution on/off. */
  C_RT_EXECUTION(RT_EXECUCTION, null, Requires.NOTHING, GUIOptions.EXECRT) {
    @Override
    void toggled(final GUI gui, final boolean on) {
      gui.stop();
    }
  },

  /** Real-time filtering on/off. */
  C_RT_FILTERING(RT_FILTERING, null, Requires.DATA, GUIOptions.FILTERRT) {
    @Override
    void toggled(final GUI gui, final boolean on) {
      gui.stop();

      final Context ctx = gui.context;
      final boolean root = ctx.root();
      final Data data = ctx.data();
      if(on) {
        if(root) {
          gui.notify.mark(new DBNodes(data), null);
        } else {
          final DBNodes mark = ctx.marked;
          ctx.marked = new DBNodes(data);
          gui.notify.context(mark, true, null);
        }
      } else if(!root) {
        gui.notify.context(new DBNodes(data, 0), true, null);
        gui.notify.mark(ctx.current(), null);
      }
    }
  },

  /** Shows a preference dialog. */
  C_PREFERENCES(PREFERENCES + ELLIPSIS, Prop.MAC ? null : "% shift P", Requires.NOTHING,
      gui -> DialogPrefs.show(gui)),

  /* HELP MENU */

  /** Shows the documentation web page. */
  C_HELP(HELP, "F1", Requires.NOTHING, gui -> BaseXDialog.browse(gui, DOCS_URL)),

  /** Opens the community web page. */
  C_COMMUNITY(COMMUNITY, null, Requires.NOTHING, gui -> BaseXDialog.browse(gui, COMMUNITY_URL)),

  /** Opens the update web page. */
  C_CHECK_FOR_UPDATES(CHECK_FOR_UPDATES + ELLIPSIS, null, Requires.NOTHING,
      gui -> gui.checkVersion(true)),

  /** Shows the "about" information. */
  C_ABOUT(ABOUT + ELLIPSIS, null, Requires.NOTHING, gui -> DialogAbout.show(gui)),

  /* BROWSE COMMANDS */

  /** Goes one step back. */
  C_GO_BACK(GO_BACK, null, Requires.DATA, gui -> gui.notify.hist(false)) {
    @Override
    boolean available(final GUI gui) {
      return gui.notify.query(true) != null;
    }
  },

  /** Goes one step forward. */
  C_GO_FORWARD(GO_FORWARD, null, Requires.DATA, gui -> gui.notify.hist(true)) {
    @Override
    boolean available(final GUI gui) {
      return gui.notify.query(false) != null;
    }
  },

  /** Goes one level up. */
  C_GO_UP(GO_UP, null, Requires.DATA) {
    @Override
    public void execute(final GUI gui) {
      // skip operation for root context
      final Context ctx = gui.context;
      if(ctx.root()) return;
      // check if all nodes are document nodes
      boolean doc = true;
      final Data data = ctx.data();
      for(final int pre : ctx.current().pres()) doc &= data.kind(pre) == Data.DOC;
      final DBNodes nodes;
      if(doc) {
        // if yes, jump to database root
        ctx.invalidate();
        nodes = ctx.current();
      } else {
        // otherwise, jump to parent nodes
        final IntList pres = new IntList();
        for(final int pre : ctx.current().pres()) {
          final int k = data.kind(pre);
          pres.add(k == Data.DOC ? pre : data.parent(pre, k));
        }
        nodes = new DBNodes(data, pres.ddo().finish());
        ctx.current(nodes);
      }
      gui.notify.context(nodes, false, null);
    }

    @Override
    boolean available(final GUI gui) {
      return !gui.context.root();
    }
  },

  /** Goes to the root node. */
  C_GO_HOME(GO_HOME, Prop.MAC ? null : "alt HOME", Requires.DATA) {
    @Override
    public void execute(final GUI gui) {
      // jump to database root
      final Context ctx = gui.context;
      if(!ctx.root()) {
        ctx.invalidate();
        gui.notify.context(ctx.current(), false, null);
      }
      // highlight root nodes in all views
      final Data data = ctx.data();
      gui.notify.mark(new DBNodes(data, true, data.resources.docs().toArray()), null);
    }
  };

  /** Menu label. */
  private final String label;
  /** Key shortcut (can be {@code null}). */
  private final String key;
  /** Requirement for enabling the command. */
  private final Requires requires;
  /** Option that is toggled by the command (can be {@code null}). */
  private final BooleanOption option;
  /** Action (can be {@code null}). */
  private final Consumer<GUI> action;
  /** Supplier of a shortcut, resolved after class initialization (can be {@code null}). */
  private final Supplier<BaseXKeys> textKey;

  /**
   * Constructor.
   * @param label    label of the menu item
   * @param key      shortcut (can be {@code null})
   * @param requires requirement for enabling the command
   */
  GUIMenuCmd(final String label, final String key, final Requires requires) {
    this(label, key, requires, null, null, null);
  }

  /**
   * Constructor.
   * @param label    label of the menu item
   * @param key      shortcut (can be {@code null})
   * @param requires requirement for enabling the command
   * @param action   action
   */
  GUIMenuCmd(final String label, final String key, final Requires requires,
      final Consumer<GUI> action) {
    this(label, key, requires, null, action, null);
  }

  /**
   * Constructor.
   * @param label    label of the menu item
   * @param key      shortcut (can be {@code null})
   * @param requires requirement for enabling the command
   * @param option   option that is toggled by the command
   */
  GUIMenuCmd(final String label, final String key, final Requires requires,
      final BooleanOption option) {
    this(label, key, requires, option, null, null);
  }

  /**
   * Constructor for commands that share their shortcut with the text panel.
   * @param label   label of the menu item
   * @param textKey supplier of the shortcut
   * @param action  action
   */
  GUIMenuCmd(final String label, final Supplier<BaseXKeys> textKey, final Consumer<GUI> action) {
    this(label, null, Requires.VISIBLE_EDITOR, null, action, textKey);
  }

  /**
   * Constructor.
   * @param label    label of the menu item
   * @param key      shortcut (can be {@code null})
   * @param requires requirement for enabling the command
   * @param option   option that is toggled by the command (can be {@code null})
   * @param action   action (can be {@code null})
   * @param textKey  supplier of the shortcut (can be {@code null})
   */
  GUIMenuCmd(final String label, final String key, final Requires requires,
      final BooleanOption option, final Consumer<GUI> action, final Supplier<BaseXKeys> textKey) {
    this.label = label;
    this.key = key;
    this.requires = requires;
    this.option = option;
    this.action = action;
    this.textKey = textKey;
  }

  /**
   * Runs the action, or inverts the option of a toggle command.
   * @param gui reference to the main window
   */
  @Override
  public void execute(final GUI gui) {
    if(action != null) action.accept(gui);
    else toggled(gui, gui.gopts.invert(option));
  }

  /**
   * Called after the option of a toggle command has been inverted.
   * @param gui reference to the main window
   * @param on new option value
   */
  void toggled(final GUI gui, @SuppressWarnings("unused") final boolean on) {
    gui.layoutViews();
  }

  @Override
  public final boolean enabled(final GUI gui) {
    return switch(requires) {
      case DATA -> gui.context.data() != null;
      case VISIBLE_EDITOR -> visible(gui);
      case XQUERY_EDITOR -> visible(gui) && gui.editor.getEditor().hasDeclarations();
      case PAUSED_QUERY -> visible(gui) && gui.editor.debug.paused();
      case NOTHING -> true;
    } && available(gui);
  }

  /**
   * Checks if the command is available once its requirement is met.
   * @param gui reference to the main window
   * @return result of check
   */
  boolean available(@SuppressWarnings("unused") final GUI gui) {
    return true;
  }

  @Override
  public final boolean selected(final GUI gui) {
    return option != null && gui.gopts.get(option);
  }

  @Override
  public final String label() { return label; }

  @Override
  public final boolean toggle() { return option != null; }

  @Override
  public final String shortCut() {
    return textKey == null ? BaseXLayout.addShortcut(label, key) :
      BaseXLayout.addShortcut(label, textKey.get());
  }

  @Override
  public final Object shortcuts() {
    return textKey == null ? key : new BaseXKeys[] { textKey.get() };
  }

  /**
   * Checks if the shortcut is only processed by the focused text panel.
   * @return result of check
   */
  boolean focused() {
    return Enums.oneOf(this, C_DUPLICATE_LINES, C_DELETE_LINES, C_MOVE_LINES_UP,
      C_MOVE_LINES_DOWN);
  }

  // STATIC METHODS ===============================================================================

  /**
   * Checks if nodes are marked.
   * @param nodes marked nodes (can be {@code null})
   * @return result of check
   */
  private static boolean marked(final DBNodes nodes) {
    return nodes != null && !nodes.isEmpty();
  }

  /**
   * Checks if an editor is visible.
   * @param gui reference to the main window
   * @return result of check
   */
  private static boolean visible(final GUI gui) {
    return gui.gopts.get(GUIOptions.SHOWEDITOR) && gui.editor.getEditor() != null;
  }

  /** Requirements for enabling a command. */
  private enum Requires {
    /** No requirement. */ NOTHING,
    /** Opened database. */ DATA,
    /** Visible editor. */ VISIBLE_EDITOR,
    /** Visible editor with XQuery code. */ XQUERY_EDITOR,
    /** Debugged query that has been stopped. */ PAUSED_QUERY
  }
}
