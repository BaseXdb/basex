package org.basex.query.edit;

import java.io.*;
import java.util.*;

import org.basex.io.*;
import org.basex.util.*;

/**
 * Changes of several XQuery files.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Changes {
  /** Pattern of the code to be replaced. */
  private final CodePattern pattern;
  /** Pattern of the new code. */
  private final CodePattern replacement;
  /** Changed files, indexed by their paths. */
  private final TreeMap<String, FileChange> files = new TreeMap<>();
  /** Number of files that cannot be changed. */
  private int skipped;

  /**
   * Constructor.
   * @param pattern pattern of the code to be replaced
   * @param replacement pattern of the new code
   */
  public Changes(final CodePattern pattern, final CodePattern replacement) {
    this.pattern = pattern;
    this.replacement = replacement;
  }

  /**
   * Adds a file.
   * @param file file
   */
  public void add(final IOFile file) {
    try {
      final FileText text = new FileText(file);
      final ArrayList<Edit> list = pattern.replace(text.input, replacement);
      if(list != null && list.isEmpty()) return;
      if(list != null && text.writable) {
        files.put(file.path(), text.apply(list));
        return;
      }
    } catch(final IOException ex) {
      // file may not be accessible
      Util.debug(ex);
    }
    skipped++;
  }

  /**
   * Returns the files to be changed.
   * @return changes, indexed by file paths
   */
  public TreeMap<String, FileChange> files() {
    return files;
  }

  /**
   * Returns the number of files that cannot be read, parsed or changed.
   * @return number of files
   */
  public int skipped() {
    return skipped;
  }
}
