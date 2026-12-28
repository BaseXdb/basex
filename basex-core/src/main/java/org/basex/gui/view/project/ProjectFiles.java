package org.basex.gui.view.project;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

import org.basex.core.*;
import org.basex.core.jobs.*;
import org.basex.gui.*;
import org.basex.gui.text.*;
import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.query.*;
import org.basex.query.edit.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * Project file cache.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class ProjectFiles {
  /** Content match result (success). */
  static final int FOUND = 1;
  /** Content match result (missing). */
  static final int MISSING = 0;
  /** Content match result (binary). */
  static final int BINARY = -1;
  /** Maximum file size for buffered scans (searching, counting). */
  static final long MAXBYTES = 100L << 20;
  /** Regex characters. */
  private static final String REGEX_META = "\\.[]{}()*+?^$|";
  /** Filter ID. */
  private static long filterId;

  /** Project view. */
  private final ProjectView view;
  /** Lock for parse runs. */
  private final Object lock = new Object();
  /** Paths of saved XQuery files that have not been checked yet. */
  private final TreeSet<String> changed = new TreeSet<>(IO.COMPARATOR);

  /** Indicates if all files of the project need to be checked. */
  private volatile boolean full;
  /** Parse ID. */
  private volatile long parseId;
  /** Results of the last check. */
  private volatile ProjectChecks checks = new ProjectChecks(List.of());
  /** Paths of the parsed XQuery files. */
  private volatile TreeSet<String> parsed = new TreeSet<>(IO.COMPARATOR);
  /** Current file cache (can be {@code null}). */
  private volatile ProjectCache cache;

  /**
   * Project files.
   * @param view project view
   */
  ProjectFiles(final ProjectView view) {
    this.view = view;
  }

  /**
   * Invalidates the file cache.
   */
  void reset() {
    cache = null;
    // stop currently running search
    ++filterId;
  }

  /**
   * Returns the errors of all erroneous files.
   * @return errors, indexed by file paths
   */
  TreeMap<String, ArrayList<QueryException>> errors() {
    return checks.errors;
  }

  /**
   * Returns the paths of the parsed XQuery files.
   * @return paths
   */
  ArrayList<String> modules() {
    return new ArrayList<>(parsed);
  }

  /**
   * Chooses files that match the specified pattern.
   * @param files files filter
   * @param content contents filter
   * @param root root directory
   * @return sorted file paths
   * @throws InterruptedException interrupted exception
   */
  String[] filter(final String files, final ContentFilter content, final IOFile root)
      throws InterruptedException {
    return filter(files, content, root, view.gui.gopts.get(GUIOptions.MAXHITS), null);
  }

  /**
   * Chooses files that match the specified pattern.
   * @param files files filter
   * @param content contents filter
   * @param root root directory
   * @param max maximum number of hits
   * @param job job to be checked for interruptions (can be {@code null})
   * @return sorted file paths
   * @throws InterruptedException interrupted exception
   */
  String[] filter(final String files, final ContentFilter content, final IOFile root,
      final int max, final Job job) throws InterruptedException {

    // jobs must not interrupt the background search
    final long id = job == null ? ++filterId : filterId;
    final StringList results = new StringList();

    // glob pattern
    final ProjectCache pc = cache(root);
    if(files.contains("*") || files.contains("?")) {
      final Pattern pt = Pattern.compile(IOFile.regex(files));
      for(final String path : pc) {
        if(id != filterId) throw new InterruptedException();
        if(job != null) job.checkStop();
        if(pt.matcher(path).matches() && content.matches(path) && add(path, results, max)) break;
      }
    } else {
      filter(files, content, id, results, pc, max, job);
    }
    return results.finish();
  }

  /**
   * Returns the number of cached files.
   * @return number of files, or {@code 0} if no cache exists yet
   */
  int cacheSize() {
    final ProjectCache pc = cache;
    return pc == null ? 0 : pc.size();
  }

  /**
   * Stops the current parse run and starts a new one.
   * @param all parse all files (otherwise, only if a complete run has not been finished yet)
   * @return parse ID
   */
  synchronized long start(final boolean all) {
    full |= all;
    return ++parseId;
  }

  /**
   * Stops the current parse run and starts a new one for a saved file of the project.
   * @param file XQuery file
   * @return parse ID
   */
  synchronized long start(final IOFile file) {
    changed.add(file.path());
    parsed.add(file.path());
    return start(false);
  }

  /**
   * Parses all XQuery files of the project, or saved files and all files that import them.
   * @param id parse ID
   * @param root root directory
   * @param ctx database context
   * @return {@code false} if the run was superseded (the next run will parse the remaining files)
   * @throws InterruptedException interrupted exception
   */
  boolean parse(final long id, final IOFile root, final Context ctx) throws InterruptedException {
    // superseded runs are finished first, as their results are adopted
    synchronized(lock) {
      final TreeSet<String> paths = full ? paths(id, root) : null;
      final ArrayList<String> saved;
      final ProjectChecks old;
      synchronized(this) {
        if(id != parseId) throw new InterruptedException();
        // paths of saved files may be added after the assignment
        old = paths != null ? new ProjectChecks(paths) : checks;
        if(paths != null) parsed = paths;
        // files that are saved later start a new run
        saved = new ArrayList<>(changed);
        changed.clear();
        full = false;
      }
      saved.removeIf(path -> !root.contains(new IOFile(path).normalize()));
      checks = old.update(saved, ctx, () -> id != parseId);
      return id == parseId;
    }
  }

  // PRIVATE METHODS ==============================================================================

  /**
   * Returns the paths of all XQuery files of the project, and caches their declarations.
   * @param id parse ID
   * @param root root directory
   * @return paths
   * @throws InterruptedException interrupted exception
   */
  private TreeSet<String> paths(final long id, final IOFile root) throws InterruptedException {
    final TreeSet<String> paths = new TreeSet<>(IO.COMPARATOR);
    for(final String path : cache(root)) {
      if(id != parseId) throw new InterruptedException();
      final IOFile file = new IOFile(path);
      if(file.hasSuffix(IO.XQSUFFIXES)) {
        ModuleCache.declarations(file);
        paths.add(path);
      }
    }
    return paths;
  }

  /**
   * Returns the current file cache.
   * @param root root directory
   * @return file cache
   * @throws InterruptedException interrupted exception
   */
  private ProjectCache cache(final IOFile root) throws InterruptedException {
    final ProjectCache pc;
    final boolean create;
    // filter and parse workers may request the cache at the same time: only one may create it
    synchronized(this) {
      create = cache == null;
      if(create) {
        final GUIOptions gopts = view.gui.gopts;
        cache = new ProjectCache(gopts.get(GUIOptions.SHOWHIDDEN), gopts.get(GUIOptions.MAXFILES));
      }
      pc = cache;
    }
    if(create) {
      // no file cache available: populate new one
      pc.scan(Paths.get(root.path()), p -> p != cache);
    } else {
      // wait until file cache is initialized
      while(!pc.valid()) {
        Performance.sleep(1);
        // file cache was replaced with newer version
        if(pc != cache) throw new InterruptedException();
      }
    }
    return pc;
  }

  /**
   * Chooses tokens from the file cache that match the specified pattern.
   * @param files files filter
   * @param content content filter
   * @param id search ID
   * @param results search result
   * @param cache file cache
   * @param max maximum number of hits
   * @param job job to be checked for interruptions (can be {@code null})
   * @throws InterruptedException interrupted exception
   */
  private static void filter(final String files, final ContentFilter content, final long id,
      final StringList results, final ProjectCache cache, final int max, final Job job)
          throws InterruptedException {

    final String query = files.replace('\\', '/');
    final HashSet<String> exclude = new HashSet<>();
    for(final boolean onlyName : new boolean[] { true, false }) {
      for(int mode = 0; mode < 3; mode++) {
        for(final String path : cache) {
          if(id != filterId) throw new InterruptedException();
          if(job != null) job.checkStop();
          // skip files that were already added or whose contents were already scanned
          if(exclude.contains(path)) continue;
          // check if the file name (or path) matches the pattern
          final String file = onlyName ? path.substring(path.lastIndexOf('/') + 1) : path;
          if(nameMatches(mode, file, query)) {
            if(content.matches(path) && add(path, results, max)) return;
            exclude.add(path);
          }
        }
      }
    }
  }

  /**
   * Checks if a file name or path matches the query with the specified strategy.
   * @param mode match strategy (0: prefix, 1: substring, 2: characters)
   * @param file file name or path
   * @param query search query
   * @return result of check
   */
  private static boolean nameMatches(final int mode, final String file, final String query) {
    return mode == 0 ? SmartStrings.startsWith(file, query) :
           mode == 1 ? SmartStrings.contains(file, query) :
           SmartStrings.containsChars(file, query);
  }

  /**
   * Adds a matching path to the results.
   * @param path file path
   * @param results result list
   * @param max maximum number of hits
   * @return {@code true} if the hit limit has been reached
   */
  private static boolean add(final String path, final StringList results, final int max) {
    results.add(path);
    return results.size() >= max;
  }

  /** Content matcher. */
  static final class ContentFilter {
    /** Streaming search codepoints ({@code null} for the buffered or trivial matcher). */
    private final int[] cps;
    /** KMP prefix function of {@link #cps} ({@code null} if {@link #cps} is {@code null}). */
    private final int[] lps;
    /** Fold characters to lower case (streaming matcher). */
    private final boolean fold;
    /** Search pattern ({@code null} for the streaming or trivial matcher). */
    private final Pattern pattern;
    /** Error message of an invalid regular expression ({@code null} otherwise). */
    private final String error;
    /** Number of files whose contents were examined. */
    private int searched;
    /** Number of files skipped because they exceed {@link ProjectFiles#MAXBYTES}. */
    private int tooLarge;
    /** Number of files skipped because they are binary. */
    private int binary;

    /**
     * Constructor.
     * @param cps streaming search codepoints (can be {@code null})
     * @param fold fold characters to lower case
     * @param pattern search pattern (can be {@code null})
     * @param error error of an invalid expression (can be {@code null})
     */
    private ContentFilter(final int[] cps, final boolean fold, final Pattern pattern,
        final String error) {
      this.cps = cps;
      this.lps = cps != null ? prefixes(cps) : null;
      this.fold = fold;
      this.pattern = pattern;
      this.error = error;
    }

    /**
     * Checks if the contents of a file match.
     * @param path file path
     * @return result of check
     */
    boolean matches(final String path) {
      if(cps != null) {
        // streaming scan: distinguish a binary file from a plain non-match
        final int result = filterContent(path, cps, lps, fold);
        if(result == BINARY) binary++;
        else searched++;
        return result == FOUND;
      }
      // no pattern: an empty search matches every file, an invalid expression none
      if(pattern == null) return error == null;
      final IOFile file = new IOFile(path);
      // skip files that are too large to scan
      if(file.length() > MAXBYTES) {
        tooLarge++;
        return false;
      }
      final String text = read(file, true);
      if(text == null) {
        binary++;
        return false;
      }
      searched++;
      return pattern.matcher(text).find();
    }

    /**
     * Returns the number of files whose contents were examined.
     * @return count
     */
    int searched() {
      return searched;
    }

    /**
     * Returns the number of files that were skipped because they were too large.
     * @return count
     */
    int tooLarge() {
      return tooLarge;
    }

    /**
     * Returns the number of files that were skipped because they were binary.
     * @return count
     */
    int binary() {
      return binary;
    }

    /**
     * Returns the error message of an invalid regular expression.
     * @return error message or {@code null}
     */
    String error() {
      return error;
    }
  }

  /**
   * Creates a filter for the file contents.
   * @param contents contents search string
   * @param flags search flags
   * @return content filter
   */
  ContentFilter contentFilter(final String contents, final SearchFlags flags) {
    // empty search string matches every file
    if(contents.isEmpty()) return new ContentFilter(null, false, null, null);

    // fast path: literal searches (incl. regex mode without metacharacters) use a streaming scan
    if(!flags.word() && (!flags.regex() || literal(contents))) {
      final boolean mcase = flags.mcase();
      final String search = mcase ? contents : contents.toLowerCase(Locale.ENGLISH);
      return new ContentFilter(search.codePoints().toArray(), !mcase, null, null);
    }

    // buffered path: reuse the editor's pattern logic
    try {
      final Pattern pattern = SearchContext.pattern(contents, flags);
      return new ContentFilter(null, false, pattern, null);
    } catch(final PatternSyntaxException ex) {
      // invalid expression: match no file, remember the error
      return new ContentFilter(null, false, null, ex.getDescription());
    }
  }

  /**
   * Checks if a regular expression is a plain literal.
   * @param string regular expression
   * @return result of check
   */
  private static boolean literal(final String string) {
    return string.chars().noneMatch(ch -> REGEX_META.indexOf(ch) != -1);
  }

  /**
   * Searches a string in a file with a memory-light, single-pass KMP scan.
   * @param path file path
   * @param search codepoints of search string
   * @param lps KMP prefix function of the search string
   * @param fold fold characters to lower case (case-insensitive search)
   * @return match result ({@link #FOUND}, {@link #MISSING} or {@link #BINARY})
   */
  static int filterContent(final String path, final int[] search, final int[] lps,
      final boolean fold) {
    final int cl = search.length;
    if(cl == 0) return FOUND;

    // parse input as UTF-8
    try(TextInput ti = new TextInput(new IOFile(path))) {
      int j = 0;
      while(true) {
        final int i = ti.read();
        if(i == -1) return MISSING;
        if(!XMLToken.valid10(i)) return BINARY;
        final int cp = fold ? Token.lc(i) : i;
        while(j > 0 && cp != search[j]) j = lps[j - 1];
        if(cp == search[j] && ++j == cl) return FOUND;
      }
    } catch(final IOException ex) {
      // file may not be accessible
      Util.debug(ex);
      return BINARY;
    }
  }

  /**
   * Computes the KMP prefix function of a search string.
   * @param search codepoints of search string
   * @return prefix function
   */
  static int[] prefixes(final int[] search) {
    final int cl = search.length;
    final int[] lps = new int[cl];
    for(int i = 1, len = 0; i < cl;) {
      if(search[i] == search[len]) {
        lps[i++] = ++len;
      } else if(len > 0) {
        len = lps[len - 1];
      } else {
        lps[i++] = 0;
      }
    }
    return lps;
  }

  /**
   * Counts how often a pattern matches in a file.
   * @param file file
   * @param pattern search pattern
   * @return number of matches, or {@code -1} if the file could not be processed
   */
  static int count(final IOFile file, final Pattern pattern) {
    return replace(file, pattern, null, null);
  }

  /**
   * Replaces all matches of a pattern in a file, and backs up its original contents.
   * @param file file
   * @param pattern search pattern
   * @param replacement Java replacement string ({@code null} to count the matches)
   * @param backup backup file for the original contents (can be {@code null})
   * @return number of matches, or {@code -1} if the file could not be processed
   */
  static int replace(final IOFile file, final Pattern pattern, final String replacement,
      final IOFile backup) {
    try {
      // files with an invalid encoding must not be changed
      final String text = read(file, replacement == null);
      if(text == null) return -1;

      final Matcher matcher = pattern.matcher(text);
      final StringBuilder sb = new StringBuilder();
      int count = 0;
      while(matcher.find()) {
        count++;
        if(replacement != null) matcher.appendReplacement(sb, replacement);
      }
      if(count == 0 || replacement == null) return count;
      matcher.appendTail(sb);

      if(backup != null) file.copyTo(backup);
      file.write(sb.toString());
      return count;
    } catch(final IOException ex) {
      Util.debug(ex);
      return -1;
    } catch(final OutOfMemoryError ex) {
      // the file does not fit into main memory
      Performance.gc(2);
      Util.debug(ex);
      return -1;
    }
  }

  /**
   * Tries to read a file as text for a regular-expression search.
   * @param file file
   * @param fallback replace invalid characters
   * @return file contents or {@code null}
   */
  private static String read(final IOFile file, final boolean fallback) {
    try(TextInput ti = new TextInput(file).fallback(fallback)) {
      final StringBuilder sb = new StringBuilder();
      for(int i; (i = ti.read()) != -1;) {
        if(!XMLToken.valid10(i)) return null;
        sb.appendCodePoint(i);
      }
      return sb.toString();
    } catch(final IOException ex) {
      // file may not be accessible
      Util.debug(ex);
      return null;
    }
  }
}
