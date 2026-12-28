package org.basex.http.web;

import java.io.*;
import java.util.*;

import org.basex.io.*;
import org.basex.query.util.*;
import org.basex.query.util.pkg.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * This class caches the contents of an installed web application archive.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class WebArchive implements UriResolver {
  /** Archive file. */
  private final IOFile file;
  /** Virtual root path of the archive contents. */
  private final String root;
  /** Time stamp of the archive (see {@link IOFile#cacheStamp()}). */
  private final long time;
  /** Cached archive entries. */
  private final HashMap<String, byte[]> entries;

  /**
   * Constructor.
   * @param file archive file
   * @throws IOException I/O exception
   */
  WebArchive(final IOFile file) throws IOException {
    this.file = file;
    root = file.path() + '/';
    time = file.cacheStamp();
    entries = RepoArchive.entries(file);
  }

  /**
   * Indicates if the archive has been modified since it was cached.
   * @return result of check
   */
  boolean outdated() {
    return file.timeStamp() != time;
  }

  /**
   * Returns references to all XQuery modules of the archive.
   * @return module references
   */
  ArrayList<IO> modules() {
    final ArrayList<IO> list = new ArrayList<>();
    for(final String entry : entries.keySet()) {
      if(IO.checkSuffix(entry, IO.XQSUFFIXES)) list.add(io(entry));
    }
    return list;
  }

  @Override
  public IO resolve(final String path, final String uri, final Uri base) {
    if(base == null || base == Uri.EMPTY) return null;
    final String target = IO.get(Token.string(base.string())).merge(path).path();
    if(!target.startsWith(root)) return null;

    final String entry = target.substring(root.length());
    return entries.containsKey(entry) ? io(entry) : null;
  }

  /**
   * Returns an IO reference for an archive entry.
   * @param entry entry path
   * @return IO reference
   */
  private IO io(final String entry) {
    return new IOContent(entries.get(entry), root + entry);
  }
}
