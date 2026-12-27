package org.basex.query.edit;

import static org.basex.util.Token.*;

import java.io.*;
import java.util.*;

import org.basex.io.*;

/**
 * Renaming of a function, type, global variable or parameter in all files that refer to it.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Renaming {
  /** Name to be changed, or function whose parameter is to be renamed. */
  final Declaration decl;
  /** Parameter with its position in the declaring file (can be {@code null}). */
  final Declaration param;
  /** File with the declaration. */
  public final IOFile file;
  /** Files in which the declaration is visible, indexed by their paths. */
  private final TreeMap<String, Text> texts = new TreeMap<>();

  /**
   * Constructor.
   * @param decl name to be changed, or function whose parameter is to be renamed
   * @param param parameter with its position in the declaring file (can be {@code null})
   * @param file file with the declaration
   */
  Renaming(final Declaration decl, final Declaration param, final IOFile file) {
    this.decl = decl;
    this.param = param;
    this.file = file;
  }

  /**
   * Returns the old local name.
   * @return name
   */
  public String name() {
    return (param != null ? param : decl).local();
  }

  /**
   * Finds the names to be changed.
   * @param paths paths of XQuery files
   * @return path of a file that needs to be changed, but that has errors (can be {@code null})
   * @throws IOException I/O exception
   */
  public String find(final Iterable<String> paths) throws IOException {
    final byte[] local = token(name()), uri = token(decl.uri());
    // a URI can be written differently: with doubled quotes, additional whitespace or references
    final boolean plain = !contains(uri, '\'') && !contains(uri, '"') && !contains(uri, ' ');
    texts.clear();
    for(final String path : paths) {
      final IOFile io = new IOFile(path);
      final FileText text = new FileText(io);
      // the name of a parameter only needs to be changed if it occurs
      if(!io.eq(file) && (plain && !contains(text.input, uri) && !contains(text.input, '&') ||
        param != null && !contains(text.input, local))) continue;
      final XQueryRename rename = new XQueryRename(new XQueryCode(text.input));
      if(!rename.visible(this, io)) continue;
      ArrayList<int[]> names = new ArrayList<>();
      if(contains(text.input, local)) {
        if(!rename.code.tree.errors.isEmpty()) return path;
        names = rename.renames(this, io);
        if(!names.isEmpty() && !text.writable) return path;
      }
      texts.put(path, new Text(text, rename, names));
    }
    return null;
  }

  /**
   * Returns the paths of the files to be changed.
   * @return paths
   */
  public ArrayList<String> paths() {
    final ArrayList<String> paths = new ArrayList<>();
    texts.forEach((path, text) -> {
      if(!text.names.isEmpty()) paths.add(path);
    });
    return paths;
  }

  /**
   * Checks if a new name is valid and does not conflict with other names.
   * @param name new name
   * @return result of check
   */
  public boolean valid(final byte[] name) {
    if(eq(name, token(name()))) return true;
    final Declaration renamed = decl.named("", string(name));
    for(final Text text : texts.values()) {
      if(param == null && contains(text.file.input, name) &&
        !text.rename.code.usages(renamed).isEmpty() || !text.names.isEmpty() &&
        text.rename.rename(text.names, name) == null) return false;
    }
    return true;
  }

  /**
   * Returns the files to be changed.
   * @param name new name
   * @return changes, indexed by file paths
   */
  public TreeMap<String, FileChange> apply(final byte[] name) {
    final TreeMap<String, FileChange> files = new TreeMap<>();
    for(final String path : paths()) {
      final Text text = texts.get(path);
      files.put(path, text.file.apply(Edit.get(text.names, name)));
    }
    return files;
  }

  /**
   * File in which the declaration is visible.
   * @param file text of the file
   * @param rename renaming code of the file
   * @param names start and end positions of the names
   */
  private record Text(FileText file, XQueryRename rename, ArrayList<int[]> names) { }
}
