package org.basex.gui.view.project;

import static org.basex.core.Text.*;

import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.event.*;
import javax.swing.tree.*;

import org.basex.gui.*;
import org.basex.gui.layout.*;
import org.basex.gui.layout.BaseXFileChooser.*;
import org.basex.gui.listener.*;
import org.basex.gui.text.*;
import org.basex.gui.view.editor.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.edit.*;
import org.basex.util.*;

/**
 * Project file tree.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ProjectView extends BaseXPanel {
  /** Cached file paths. */
  final ProjectFiles files;
  /** Root directory. */
  final ProjectDir root;
  /** Tree. */
  final ProjectTree tree;
  /** Filter list. */
  final ProjectList list;

  /** Filter field. */
  private final ProjectFilter filter;
  /** Root path. */
  private final BaseXCombo rootPath;
  /** Splitter. */
  private final BaseXSplit split;

  /** Last focused component. */
  private Component last;
  /** Indicates if the project files will be parsed as soon as the view is visible. */
  private boolean pending = true;
  /** Indicates if the root path combo box is being reset. */
  private boolean resetting;

  /** Remembers the last focused component. */
  final FocusGainedListener lastfocus = e -> last = e.getComponent();

  /**
   * Constructor.
   * @param view editor view
   */
  public ProjectView(final EditorView view) {
    super(view.gui);
    setLayout(new BorderLayout());

    files = new ProjectFiles(this);

    final String project = gui.gopts.get(GUIOptions.PROJECTPATH);
    final IOFile dir = new IOFile(project.isEmpty() ? Prop.HOMEDIR : project).normalize();
    root = new ProjectDir(dir, this);

    tree = new ProjectTree(this);
    tree.init(root);

    filter = new ProjectFilter(this);
    list = new ProjectList(this);
    BaseXLayout.addInteraction(list, gui);

    final BaseXBack back = new BaseXBack(new BorderLayout(2, 4));
    back.setBorder(new CompoundBorder(new MatteBorder(0, 0, 1, 0, GUIConstants.gray),
        BaseXLayout.border(5, 3, 5, 4)));

    rootPath = new BaseXCombo(gui, false).history(GUIOptions.PROJECTS, gui.gopts);
    rootPath.addActionListener(e -> changeRoot());
    rootPath.addPopupMenuListener(new PopupMenuListener() {
      @Override public void popupMenuWillBecomeVisible(final PopupMenuEvent e) { }
      @Override public void popupMenuWillBecomeInvisible(final PopupMenuEvent e) {
        rootPath.updateHistory();
      }
      @Override public void popupMenuCanceled(final PopupMenuEvent e) { }
    });

    final BaseXToolBar buttons = new BaseXToolBar();

    final AbstractButton browse = BaseXButton.get("c_edit_open", OPEN, false, gui);
    browse.setToolTipText(CHOOSE_DIR + ELLIPSIS);
    browse.addActionListener(e -> chooseRoot());
    browse.setFocusable(true);
    buttons.add(browse);

    back.add(rootPath, BorderLayout.CENTER);
    back.add(buttons, BorderLayout.EAST);
    back.add(filter, BorderLayout.SOUTH);

    // add scroll bars
    final JScrollPane lscroll = new JScrollPane(list);
    lscroll.setBorder(BaseXLayout.border(0, 0, 0, 0));
    final JScrollPane tscroll = new JScrollPane(tree);
    tscroll.setBorder(BaseXLayout.border(0, 0, 0, 0));

    final BaseXBack listPanel = new BaseXBack(false).layout(new BorderLayout(0, 2));
    listPanel.add(lscroll, BorderLayout.CENTER);
    listPanel.add(filter.replaceRow(), BorderLayout.SOUTH);

    split = new BaseXSplit(false);
    split.setOpaque(false);
    split.add(listPanel);
    split.add(tscroll);
    final double lh = gui.gopts.get(GUIOptions.PROJECTLIST) / 100d;
    split.init(new double[] { lh, 1 - lh }, new double[] { 0, 1});
    split.resized(sizes -> gui.gopts.set(GUIOptions.PROJECTLIST, (int) Math.round(sizes[0] * 100)));
    split.visible(false);
    showList(false);

    add(back, BorderLayout.NORTH);
    add(split, BorderLayout.CENTER);

    last = tree;
    tree.addFocusListener(lastfocus);
    list.addFocusListener(lastfocus);

    addComponentListener(new ComponentAdapter() {
      @Override
      public void componentResized(final ComponentEvent e) {
        // parse project files as soon as the view is visible; the filter must not be refreshed
        if(pending) parseAll();
      }
    });
    gui.addWindowListener(new WindowAdapter() {
      @Override
      public void windowActivated(final WindowEvent e) {
        // files may have been changed by other applications; ignore closed dialogs
        if(e.getOppositeWindow() == null && !pending && isShowing())
          parse(files.start(false), false);
      }
    });

    rootPath.select(dir.path());
  }

  /**
   * Makes the list (in)visible.
   * @param vis visibility flag
   */
  void showList(final boolean vis) {
    split.visible(vis);
  }

  /**
   * Refreshes the view after a file has been saved.
   * @param file file to be opened
   * @param rename file has been renamed
   */
  public void save(final IOFile file, final boolean rename) {
    final boolean xquery = file.hasSuffix(IO.XQSUFFIXES);
    SwingUtilities.invokeLater(() -> {
      final IOFile io = file.normalize();
      final boolean own = root.file.contains(io);
      if(own) refreshTree(io);
      if(rename) files.reset();
      filter.refresh(true);
      // unfinished runs are restarted, as the reset of the file cache may have stopped them
      if(xquery || rename) parse(xquery && own ? files.start(file) : files.start(false), true);
    });
  }

  /**
   * Returns the errors of all erroneous files.
   * @return errors, indexed by file paths
   */
  public TreeMap<String, ArrayList<QueryException>> errors() {
    return files.errors();
  }

  /**
   * Returns the paths of the parsed XQuery files.
   * @return paths
   */
  public ArrayList<String> modules() {
    return files.modules();
  }

  /**
   * Returns the paths of all XQuery files that currently exist in the project directory.
   * @param complete raise an error if the project has too many files
   * @return paths
   * @throws InterruptedException interrupted exception
   * @throws IOException I/O exception
   */
  public ArrayList<String> scan(final boolean complete) throws InterruptedException, IOException {
    // the file cache may be outdated
    final int max = gui.gopts.get(GUIOptions.MAXFILES);
    final ProjectCache pc = new ProjectCache(gui.gopts.get(GUIOptions.SHOWHIDDEN), max);
    pc.scan(Paths.get(root.file.path()), p -> false);
    if(complete && pc.size() == max)
      throw new IOException(INDEXED_FILES + COLS + "\u2265 " + BaseXLayout.format(max));
    final ArrayList<String> paths = new ArrayList<>();
    for(final String path : pc) {
      if(new IOFile(path).hasSuffix(IO.XQSUFFIXES)) paths.add(path);
    }
    return paths;
  }

  /**
   * Checks if a file is contained in the project directory.
   * @param file file
   * @return result of check
   */
  public boolean contains(final IOFile file) {
    return root.file.contains(file);
  }

  /**
   * Changes the contents of files after a confirmation.
   * @param changes changes, indexed by file paths
   * @param skipped number of files that cannot be changed
   */
  public void change(final TreeMap<String, FileChange> changes, final int skipped) {
    filter.change(changes, skipped);
  }

  /**
   * Finds nodes to be highlighted and refreshes the tree.
   * @param node node to start from
   */
  void refreshHighlight(final ProjectNode node) {
    final TreeMap<String, ArrayList<QueryException>> errors = errors();
    // loop through all tree nodes
    for(final TreeNode tn : Collections.list(node.depthFirstEnumeration())) {
      final ProjectNode child = (ProjectNode) tn;
      final IOFile file = child.file;
      if(file == null) continue;
      // the paths of all files in a directory succeed the directory path
      final String key = errors.ceilingKey(file.path());
      child.error = key != null && file.contains(new IOFile(key));
    }
    repaint();
  }

  /**
   * Refreshes the project view.
   */
  void refresh() {
    files.reset();
    filter.refresh(true);
    parseAll();
  }

  /**
   * Parses all project files, or defers parsing until the view is visible.
   */
  private void parseAll() {
    pending = getWidth() == 0;
    if(!pending) parse(files.start(true), true);
  }

  /**
   * Parses the project files in the background.
   * @param id parse ID
   * @param report report the parsing time in the status bar
   */
  private void parse(final long id, final boolean report) {
    GUIWorker.run(() -> {
      final Performance perf = new Performance();
      if(files.parse(id, root.file, gui.context) && report)
        gui.status.setText(PARSING_CC + perf.formatRuntime(), true);
      return root;
    }, this::refreshHighlight, Util::stack);
  }

  /**
   * Jumps to the specified file.
   * @param file file to be focused (can be {@code null})
   * @param focus focus tree
   */
  public void jumpTo(final IOFile file, final boolean focus) {
    // ignore call if project view is not visible
    if(getWidth() == 0) return;

    if(file != null) {
      // keep paths below links to the root unresolved
      final IOFile fl = root.file.contains(file) ? file : file.normalize();
      if(root.file.contains(fl)) tree.expand(root, fl);
    }
    if(focus) tree.requestFocusInWindow();
  }

  /**
   * Refreshes the rendering of the specified file, and its parents, in the tree.
   * It may, possibly, be hidden in the current tree.
   * @param file file to be refreshed
   */
  private void refreshTree(final IOFile file) {
    final ProjectNode node = find(file);
    if(node != null) node.refresh();

    final IOFile parent = file.parent();
    if(parent != null) refreshTree(parent);
  }

  /**
   * Returns the node for the specified file.
   * @param file file to be found
   * @return node or {@code null}
   */
  private ProjectNode find(final IOFile file) {
    for(final TreeNode tn : Collections.list(root.depthFirstEnumeration())) {
      final ProjectNode node = (ProjectNode) tn;
      if(node.file != null && node.file.eq(file)) return node;
    }
    return null;
  }

  /**
   * Called when GUI design has changed.
   */
  public void refreshLayout() {
    filter.refreshLayout();
  }

  /**
   * Finds files with the text selected in the specified editor area.
   * @param ea calling editor
   */
  public void findFiles(final EditorArea ea) {
    filter.find(ea);
  }

  /**
   * Focuses the project view.
   */
  public void focus() {
    last.requestFocusInWindow();
  }

  /**
   * Renames a file or directory in the tree.
   * @param node source node
   * @param name new name of file or directory
   * @return new file reference or {@code null} if operation failed
   */
  IOFile rename(final ProjectNode node, final String name) {
    final IOFile old = node.file;
    if(name.equals(old.name())) return null;
    // check if chosen file name is valid
    if(!IOFile.isValidName(name)) {
      BaseXDialog.error(gui, Util.info(NAME_INVALID_X, name));
      return null;
    }
    // directory paths end with a slash
    final IOFile updated = new IOFile(old.file().getParent(),
        node instanceof ProjectDir ? name + '/' : name);
    // rename file or show error dialog
    try {
      old.moveTo(updated, false);
      // update tab references if file or directory could be renamed
      gui.editor.rename(old, updated);
      // invalidate file cache, filter list and errors
      refresh();
      return updated;
    } catch(final IOException ex) {
      Util.debug(ex);
      BaseXDialog.error(gui, Util.info(FILE_NOT_RENAMED_X, old));
    }
    return null;
  }

  /**
   * Opens the selected file.
   * @param file file to be opened
   * @param search search string
   */
  void open(final IOFile file, final String search) {
    final EditorArea ea = gui.editor.open(file);
    if(ea != null && !search.isEmpty()) {
      final SearchFlags flags = filter.listFlags();
      SwingUtilities.invokeLater(() -> ea.jump(search, flags));
    }
  }

  /**
   * Shows a dialog for changing the root directory.
   */
  private void chooseRoot() {
    final BaseXFileChooser fc = new BaseXFileChooser(gui, CHOOSE_DIR, root.file.path());
    final IOFile io = fc.select(Mode.DOPEN);
    if(io != null) {
      rootPath.select(io.normalize().path());
      changeRoot();
    }
  }

  /**
   * Changes the root directory. Called when another directory is chosen in the root path combo box.
   */
  private void changeRoot() {
    final String text = rootPath.getText();
    final IOFile path = new IOFile(text).normalize();
    if(resetting || root.file.eq(path)) return;

    if(!path.isDir()) {
      // directory does not exist anymore: report it, drop it from the history, restore the root
      BaseXDialog.error(gui, Util.info(FILE_NOT_OPENED_X, path));
      SwingUtilities.invokeLater(() -> {
        resetting = true;
        rootPath.removeHistory(text);
        rootPath.select(root.file.path());
        resetting = false;
      });
      return;
    }

    // the pending replacement backup mirrors the old root; invalidate it
    filter.discardBackups();

    gui.gopts.setFile(GUIOptions.PROJECTPATH, path);
    gui.saveOptions();

    root.file = path;
    root.expand();
    tree.expandPath(root.path());
    refresh();
  }
}
