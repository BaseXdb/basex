package org.basex.query.edit;

import static org.basex.util.Token.*;

import java.nio.file.*;
import java.util.*;

import org.basex.io.*;
import org.basex.query.parse.*;

/**
 * This class adds module imports to an XQuery text.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XQueryImports {
  /** Syntax tree. */
  private final SyntaxTree tree;

  /**
   * Constructor.
   * @param tree syntax tree
   */
  public XQueryImports(final SyntaxTree tree) {
    this.tree = tree;
  }

  /**
   * Returns the relative location of a module.
   * @param uri static base URI of the file that imports the module
   * @param module file of the module
   * @return relative path, or the full path if the files have no common root
   */
  public static String location(final IO uri, final IOFile module) {
    final Path base = uri instanceof IOFile ? Path.of(uri.dir()) : null;
    final Path path = module.file().toPath().toAbsolutePath();
    return base == null || !Objects.equals(base.getRoot(), path.getRoot()) ? module.path() :
      base.relativize(path).toString().replace('\\', '/');
  }

  /**
   * Returns a module import.
   * @param prefix namespace prefix
   * @param uri module URI
   * @param location location
   * @return import with trailing semicolon
   */
  public static String declaration(final String prefix, final String uri, final String location) {
    return "import module namespace " + prefix + " = '" + escape(uri) + "' at '" +
      escape(location) + "';";
  }

  /**
   * Escapes the characters of a string literal.
   * @param string string
   * @return escaped string
   */
  private static String escape(final String string) {
    return string.replace("&", "&amp;").replace("'", "''");
  }

  /**
   * Adds an import after the existing ones.
   * @param imprt import with trailing semicolon
   * @return edits
   */
  public ArrayList<Edit> add(final String imprt) {
    final SyntaxNode[] nodes = tree.root.children;
    int pos = -1;
    boolean imports = false;
    for(int n = 0; n < nodes.length; n++) {
      final SyntaxKind kind = nodes[n].kind;
      if(kind == SyntaxKind.MODULE_IMPORT) imports = true;
      else if(kind != SyntaxKind.MODULE_DECL && kind != SyntaxKind.VERSION_DECL) continue;
      pos = comments(end(n));
    }
    final String text = pos == -1 ? imprt + "\n\n" : (imports ? "\n" : "\n\n") + imprt;
    if(pos == -1) pos = header();
    return new ArrayList<>(List.of(new Edit(pos, pos, token(text))));
  }

  /**
   * Returns the end of a declaration, including its semicolon.
   * @param n index of the declaration
   * @return end position
   */
  private int end(final int n) {
    final SyntaxNode[] nodes = tree.root.children;
    return nodes[n + 1 < nodes.length && nodes[n + 1].kind == SyntaxKind.SEMICOLON ? n + 1 : n].end;
  }

  /**
   * Returns the end of the comments that conclude a line.
   * @param pos end position of a declaration
   * @return position, or the supplied position if the comments are followed by other code
   */
  private int comments(final int pos) {
    final byte[] text = tree.input;
    for(int end = pos;;) {
      final int p = skipWs(text, end), nl = indexOf(text, '\n', end);
      if(p == text.length || nl != -1 && nl < p) return end;
      end = startsWith(text, "(:", p) ? SyntaxTree.comment(text, p) : -1;
      if(end == -1 || nl != -1 && nl < end) return pos;
    }
  }

  /**
   * Returns the position after the leading comments that are followed by an empty line.
   * @return position
   */
  private int header() {
    final byte[] text = tree.input;
    int pos = 0, p = 0;
    while(true) {
      // whitespace with an empty line
      final int start = p, nl = indexOf(text, '\n', start);
      p = skipWs(text, start);
      final int empty = nl == -1 ? -1 : indexOf(text, '\n', nl + 1);
      if(empty != -1 && empty < p) pos = empty + 1;
      p = startsWith(text, "(:", p) ? SyntaxTree.comment(text, p) : -1;
      if(p == -1) return pos;
    }
  }
}
