package org.basex.gui;

import static org.basex.util.Prop.*;

import java.awt.*;

import org.basex.io.*;
import org.basex.util.list.*;
import org.basex.util.options.*;

/**
 * This class contains options which are used in the GUI.
 * They are also stored in the project's home directory.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class GUIOptions extends Options {
  // DATABASE & PROGRAM PATHS =====================================================================

  /** Latest released version. */
  public static final StringOption UPDATEVERSION = new StringOption("UPDATEVERSION",
    VERSION.replaceAll(" .*", ""));
  /** Check for updates. */
  public static final BooleanOption CHECKUPDATES = new BooleanOption("CHECKUPDATES", false);

  /** Current path to database input. */
  public static final StringOption INPUTPATH = new StringOption("INPUTPATH", HOMEDIR);
  /** Current path to additional database input files. */
  public static final StringOption DATAPATH = new StringOption("DATAPATH", HOMEDIR);
  /** Current path to current working directory. */
  public static final StringOption WORKPATH = new StringOption("WORKPATH", HOMEDIR);
  /** Current path to database project. */
  public static final StringOption PROJECTPATH = new StringOption("PROJECTPATH", "");

  /** Default GUI Font. */
  public static final StringOption FONT = new StringOption("FONT", Font.SANS_SERIF);
  /** Default GUI Monospace Font. */
  public static final StringOption MONOFONT = new StringOption("MONOFONT",
    WIN ? "Consolas" : Font.MONOSPACED);
  /** Font size. */
  public static final NumberOption FONTSIZE = new NumberOption("FONTSIZE", 15);
  /** List monospace fonts. */
  public static final BooleanOption LISTMONO = new BooleanOption("LISTMONO", true);
  /** Anti-aliasing type. */
  public static final StringOption ANTIALIAS = new StringOption("ANTIALIAS", "System");

  /** Red GUI color factor. */
  public static final NumberOption COLORRED = new NumberOption("COLORRED", 21);
  /** Green GUI color factor. */
  public static final NumberOption COLORGREEN = new NumberOption("COLORGREEN", 14);
  /** Blue GUI color factor. */
  public static final NumberOption COLORBLUE = new NumberOption("COLORBLUE", 7);

  /** GUI layout. */
  public static final StringOption LAYOUT = new StringOption("LAYOUT", GUIConstants.VIEWS);
  /** Width of the project view (pixels). */
  public static final NumberOption PROJECTSIZE = new NumberOption("PROJECTSIZE", 250);
  /** Height of the debug panel (pixels). */
  public static final NumberOption DEBUGSIZE = new NumberOption("DEBUGSIZE", 200);
  /** Width of the debug panel (pixels). */
  public static final NumberOption DEBUGWIDTH = new NumberOption("DEBUGWIDTH", 400);
  /** Height of the project list (percentage). */
  public static final NumberOption PROJECTLIST = new NumberOption("PROJECTLIST", 30);

  /** GUI size. */
  public static final NumbersOption GUISIZE = new NumbersOption("GUISIZE", 1004, 748);
  /** GUI position. */
  public static final NumbersOption GUILOC = new NumbersOption("GUILOC", 10, 10);
  /** Flag for maximized GUI window. */
  public static final BooleanOption MAXSTATE = new BooleanOption("MAXSTATE", false);

  /** Flag for displaying buttons in the GUI window. */
  public static final BooleanOption SHOWBUTTONS = new BooleanOption("SHOWBUTTONS", true);
  /** Flag for displaying the text field in the GUI window. */
  public static final BooleanOption SHOWINPUT = new BooleanOption("SHOWINPUT", true);

  /** Flag for activated info view. */
  public static final BooleanOption SHOWINFO = new BooleanOption("SHOWINFO", true);
  /** Flag for activated map view. */
  public static final BooleanOption SHOWMAP = new BooleanOption("SHOWMAP", false);
  /** Flag for activated table view. */
  public static final BooleanOption SHOWTABLE = new BooleanOption("SHOWTABLE", false);
  /** Flag for activated result view. */
  public static final BooleanOption SHOWTEXT = new BooleanOption("SHOWTEXT", true);
  /** Flag for activated folder view. */
  public static final BooleanOption SHOWFOLDER = new BooleanOption("SHOWFOLDER", false);
  /** Flag for activated explore view. */
  public static final BooleanOption SHOWEXPLORE = new BooleanOption("SHOWEXPLORE", false);
  /** Flag for activated plot view. */
  public static final BooleanOption SHOWPLOT = new BooleanOption("SHOWPLOT", false);
  /** Flag for activated editor view. */
  public static final BooleanOption SHOWEDITOR = new BooleanOption("SHOWEDITOR", true);
  /** Flag for activated tree view. */
  public static final BooleanOption SHOWTREE = new BooleanOption("SHOWTREE", false);
  /** Flag for activated project structure. */
  public static final BooleanOption SHOWPROJECT = new BooleanOption("SHOWPROJECT", true);
  /** Indent result. */
  public static final BooleanOption INDENTRESULT = new BooleanOption("INDENTRESULT", false);

  /** Preferences tab. */
  public static final NumberOption PREFTAB = new NumberOption("PREFTAB", 0);
  /** Flag for Java look and feel. */
  public static final StringOption LOOKANDFEEL = new StringOption("LOOKANDFEEL", "");
  /** Scaling of the user interface in percent, relative to the system scaling. */
  public static final NumberOption UISCALE = new NumberOption("UISCALE", 100);
  /** Scaling of the operating system in percent, detected at the last startup. */
  public static final NumberOption OSSCALE = new NumberOption("OSSCALE", 100);
  /** Label attributes, separated by comma. */
  public static final StringOption LABELS = new StringOption("LABELS", "name,label,id");
  /** Flag for scrolling editor tabs. */
  public static final BooleanOption SCROLLTABS = new BooleanOption("SCROLLTABS", true);
  /** Focus follows mouse. */
  public static final BooleanOption MOUSEFOCUS = new BooleanOption("MOUSEFOCUS", false);
  /** XML suffixes. */
  public static final StringOption XMLSUFFIXES =
      new StringOption("XMLSUFFIXES", "xml,xsd,svg,rdf,rss,rng,sch,xhtml,xht,xpl,xproc,xspec," +
          "xlf,xliff,dita,ditamap,tei,odd,dbk,atom,wsdl,mml,mathml,kml,gpx");

  /** Sort ascending. */
  public static final BooleanOption ASCSORT = new BooleanOption("ASCSORT", true);
  /** Case-sensitive sorting. */
  public static final BooleanOption CASESORT = new BooleanOption("CASESORT", true);
  /** Merge duplicate lines. */
  public static final BooleanOption MERGEDUPL = new BooleanOption("MERGEDUPL", false);
  /** Column. */
  public static final NumberOption COLUMN = new NumberOption("COLUMN", 1);
  /** Unicode order. */
  public static final BooleanOption UNICODE = new BooleanOption("UNICODE", true);

  /** Clean up: add missing imports. */
  public static final BooleanOption CLEANMISSING = new BooleanOption("CLEANMISSING", true);
  /** Clean up: remove unused code. */
  public static final BooleanOption CLEANCODE = new BooleanOption("CLEANCODE", true);
  /** Clean up: organize imports. */
  public static final BooleanOption CLEANIMPORTS = new BooleanOption("CLEANIMPORTS", true);
  /** Clean up: remove unused namespaces. */
  public static final BooleanOption CLEANNS = new BooleanOption("CLEANNS", true);
  /** Clean up: normalize quotes. */
  public static final BooleanOption CLEANQUOTES = new BooleanOption("CLEANQUOTES", false);
  /** Clean up: update XQDoc. */
  public static final BooleanOption CLEANDOC = new BooleanOption("CLEANDOC", false);
  /** Clean up: format text. */
  public static final BooleanOption CLEANFORMAT = new BooleanOption("CLEANFORMAT", false);

  /** Wrap long lines. */
  public static final BooleanOption WORDWRAP = new BooleanOption("WORDWRAP", true);
  /** Show line margin. */
  public static final BooleanOption SHOWMARGIN = new BooleanOption("SHOWMARGIN", true);
  /** Line margin. */
  public static final NumberOption MARGIN = new NumberOption("MARGIN", 80);
  /** Insert tabs as spaces. */
  public static final BooleanOption TABSPACES = new BooleanOption("TABSPACES", true);
  /** Indentation. */
  public static final NumberOption INDENT = new NumberOption("INDENT", 2);
  /** Show invisible characters. */
  public static final BooleanOption SHOWINVISIBLE = new BooleanOption("SHOWINVISIBLE", true);
  /** Show newlines. */
  public static final BooleanOption SHOWNL = new BooleanOption("SHOWNL", false);
  /** Show line numbers. */
  public static final BooleanOption SHOWLINES = new BooleanOption("SHOWLINES", true);
  /** Mark current line. */
  public static final BooleanOption MARKLINE = new BooleanOption("MARKLINE", true);
  /** Mark occurrences of the name at the caret. */
  public static final BooleanOption MARKOCCURRENCES = new BooleanOption("MARKOCCURRENCES", true);
  /** Show indentation guides. */
  public static final BooleanOption SHOWGUIDES = new BooleanOption("SHOWGUIDES", true);
  /** Save before executing file. */
  public static final BooleanOption SAVERUN = new BooleanOption("SAVERUN", false);
  /** Parse project files. */
  public static final BooleanOption PARSEPROJ = new BooleanOption("PARSEPROJ", true);
  /** Automatically add characters. */
  public static final BooleanOption AUTO = new BooleanOption("AUTO", true);
  /** Default file filter. */
  public static final StringOption FILES = new StringOption("FILES", "*.xml, *.xq*");
  /** Show hidden files. */
  public static final BooleanOption SHOWHIDDEN = new BooleanOption("SHOWHIDDEN", false);
  /** Remove trailing whitespace when saving a file. */
  public static final BooleanOption TRIMLINES = new BooleanOption("TRIMLINES", false);
  /** Append a final newline when saving a file. */
  public static final BooleanOption FINALNL = new BooleanOption("FINALNL", false);
  /** Code completion: proposed always (0) or via shortcut (1). */
  public static final NumberOption COMPLETION = new NumberOption("COMPLETION", 0);
  /** Maximum size of the code completion popup (characters, rows). */
  public static final NumbersOption COMPLETIONSIZE = new NumbersOption("COMPLETIONSIZE", 45, 12);
  /** Maximum number of indexed project files. */
  public static final NumberOption MAXFILES = new NumberOption("MAXFILES", 100000);
  /** Maximum number of files listed by the project filter. */
  public static final NumberOption MAXHITS = new NumberOption("MAXHITS", 1000);

  /** Current input mode in global text field (Search, XQuery, Command). */
  public static final NumberOption SEARCHMODE = new NumberOption("SEARCHMODE", 0);
  /** Flag for real-time context filtering. */
  public static final BooleanOption FILTERRT = new BooleanOption("FILTERRT", false);
  /** Flag for real-time query execution. */
  public static final BooleanOption EXECRT = new BooleanOption("EXECRT", false);
  /** Flag for real-time query compilation. */
  public static final BooleanOption COMPILERT = new BooleanOption("COMPILERT", false);
  /** Flag for showing the debug panel on the right of the editor. */
  public static final BooleanOption DEBUGRIGHT = new BooleanOption("DEBUGRIGHT", true);
  /** Flag for profiling function calls. */
  public static final BooleanOption PROFILE = new BooleanOption("PROFILE", false);
  /** Flag for showing all optimizations in the editor. */
  public static final BooleanOption ALLOPTS = new BooleanOption("ALLOPTS", false);

  /** Name of new database. */
  public static final StringOption DBNAME = new StringOption("DBNAME", "");

  /** Show attributes in treemap. */
  public static final BooleanOption MAPATTS = new BooleanOption("MAPATTS", false);
  /** Treemap Offsets. */
  public static final NumberOption MAPOFFSETS = new NumberOption("MAPOFFSETS", 3);
  /** Map algorithm. */
  public static final NumberOption MAPALGO = new NumberOption("MAPALGO", 0);
  /** number of children - size weight in (0;100). */
  public static final NumberOption MAPWEIGHT = new NumberOption("MAPWEIGHT", 0);

  /** Slim rectangles to text length. */
  public static final BooleanOption TREESLIM = new BooleanOption("TREESLIM", true);
  /** Show attributes in treeview. */
  public static final BooleanOption TREEATTS = new BooleanOption("TREEATTS", false);

  /** Dot sizes in plot. */
  public static final NumberOption PLOTDOTS = new NumberOption("PLOTDOTS", 0);
  /** Logarithmic plot. */
  public static final BooleanOption PLOTXLOG = new BooleanOption("PLOTXLOG", false);
  /** Logarithmic plot. */
  public static final BooleanOption PLOTYLOG = new BooleanOption("PLOTYLOG", false);

  /** Maximum number of bytes to be cached in textual result. */
  public static final NumberOption MAXTEXT = new NumberOption("MAXTEXT", 1 << 23);
  /** Maximum number of items to be displayed. */
  public static final NumberOption MAXRESULTS = new NumberOption("MAXRESULTS", 500000);

  /** Last searched strings. */
  public static final StringsOption SEARCHED = new StringsOption("SEARCHED");
  /** Last replaced strings. */
  public static final StringsOption REPLACED = new StringsOption("REPLACED");
  /** Search mode: match case. */
  public static final BooleanOption MATCHCASE = new BooleanOption("MATCHCASE", false);
  /** Search mode: whole word. */
  public static final BooleanOption WHOLEWORD = new BooleanOption("WHOLEWORD", false);
  /** Search mode: regular expression. */
  public static final BooleanOption REGEX = new BooleanOption("REGEX", false);
  /** Search mode: dot matches all. */
  public static final BooleanOption DOTALL = new BooleanOption("DOTALL", false);

  /** Last command inputs. */
  public static final StringsOption COMMANDS = new StringsOption("COMMANDS");
  /** Last keyword inputs. */
  public static final StringsOption SEARCH = new StringsOption("SEARCH");
  /** Last XQuery inputs. */
  public static final StringsOption XQUERY = new StringsOption("XQUERY");

  /** History of editor files. */
  public static final StringsOption EDITOR = new StringsOption("EDITOR");
  /** Breakpoints (line, negative if disabled; path; condition; hits; message; tab-separated). */
  public static final StringsOption BREAKPOINTS = new StringsOption("BREAKPOINTS");
  /** Expressions that are evaluated by the debugger. */
  public static final StringsOption WATCHES = new StringsOption("WATCHES");
  /** Input/output paths. */
  public static final StringsOption INPUTS = new StringsOption("INPUTS");
  /** Files opened in the editor. */
  public static final StringsOption OPEN = new StringsOption("OPEN");
  /** History of project directories. */
  public static final StringsOption PROJECTS = new StringsOption("PROJECTS");
  /** History of filtered project files. */
  public static final StringsOption PROJFILES = new StringsOption("PROJFILES");
  /** History of filtered project file contents. */
  public static final StringsOption PROJCONTS = new StringsOption("PROJCONTS");
  /** History of project content replacements. */
  public static final StringsOption PROJREPLACE = new StringsOption("PROJREPLACE");
  /** History of code patterns. */
  public static final StringsOption CODEFIND = new StringsOption("CODEFIND");
  /** History of code replacements. */
  public static final StringsOption CODEREPLACE = new StringsOption("CODEREPLACE");
  /** Back up files before replacing their contents. */
  public static final BooleanOption PROJBACKUP = new BooleanOption("PROJBACKUP", true);

  /**
   * Constructor.
   */
  public GUIOptions() {
    super(new IOFile(HOMEDIR + IO.GUISUFFIX));
    // reset real-time operations, profiling (which disables optimizations) and detailed remarks
    set(FILTERRT, false);
    set(EXECRT, false);
    set(PROFILE, false);
    set(ALLOPTS, false);

    // normalize and clean file paths
    for(final StringOption path : new StringOption[] { WORKPATH, PROJECTPATH })
      setFile(path, new IOFile(get(path)));
    for(final StringsOption input : new StringsOption[] { EDITOR, OPEN, PROJECTS })
      setFiles(input, get(input));
  }

  @Override
  protected boolean rewrite() {
    return true;
  }

  /**
   * Sets the string array value of an option. Duplicates and orphaned files will be removed.
   * @param option option to be set
   * @param paths file paths to be assigned
   */
  public synchronized void setFiles(final StringsOption option, final String[] paths) {
    final StringList list = new StringList();
    for(final String path : paths) {
      final IOFile file = new IOFile(path);
      if(file.exists()) list.addUnique(file.path());
    }
    set(option, list.finish());
  }

  /**
   * Sets the string value of an option. The file path will be normalized.
   * @param option option to be set
   * @param file file to be assigned
   */
  public synchronized void setFile(final StringOption option, final IOFile file) {
    set(option, file.normalize().path());
  }

  /**
   * Returns the supported XML suffixes.
   * @return XML suffixes
   */
  public synchronized String[] xmlSuffixes() {
    final StringList list = new StringList();
    for(final String suffix : get(XMLSUFFIXES).split("\\W+")) list.add('.' + suffix);
    return list.finish();
  }
}
