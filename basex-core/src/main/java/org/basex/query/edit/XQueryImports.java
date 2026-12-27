package org.basex.query.edit;

import static org.basex.util.Token.*;

import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

import org.basex.io.*;
import org.basex.query.parse.*;
import org.basex.util.*;

/**
 * This class adds and organizes the module imports of an XQuery text.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XQueryImports {
  /**
   * Library module that can be imported.
   * @param module module
   * @param file file of the module
   * @param location location of the module
   */
  public record Library(ModuleCache.Module module, IOFile file, String location) {
    /**
     * Returns the module import.
     * @return import with trailing semicolon
     */
    public String imprt() {
      return "import module namespace " + module.prefix() + " = '" + escape(module.uri()) +
        "' at '" + escape(location) + "';";
    }

    /**
     * Checks if this module has the prefix of a name and declares it.
     * @param name name
     * @param prefix prefix of the name
     * @return result of check
     */
    boolean declares(final SyntaxName name, final String prefix) {
      return module.prefix().equals(prefix) && Checks.any(module.declarations(), decl ->
        !decl.hidden() && decl.kind() == name.kind && decl.local().equals(name.local) &&
        decl.accepts(name.arity));
    }
  }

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
  static String location(final IO uri, final IOFile module) {
    final Path base = uri instanceof IOFile ? Path.of(uri.dir()) : null;
    final Path path = module.file().toPath().toAbsolutePath();
    return base == null || !Objects.equals(base.getRoot(), path.getRoot()) ? module.path() :
      base.relativize(path).toString().replace('\\', '/');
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
   * Adds the import of a library module if it is the only one that declares all names.
   * @param libraries library modules
   * @param names names
   * @param prefix prefix of the names
   * @return edits (empty if there is no such module, or more than one)
   */
  List<Edit> add(final List<Library> libraries, final List<SyntaxName> names, final String prefix) {
    final List<Library> list = libraries.stream().filter(library ->
      Checks.all(names, name -> library.declares(name, prefix))).toList();
    return list.size() == 1 ? add(list.getFirst().imprt()) : List.of();
  }

  /**
   * Adds an import after the existing ones.
   * @param imprt import with trailing semicolon
   * @return edits
   */
  public List<Edit> add(final String imprt) {
    int pos = -1;
    boolean imports = false;
    for(final SyntaxNode node : tree.root.children) {
      if(node.kind == SyntaxKind.MODULE_IMPORT) imports = true;
      else if(node.kind != SyntaxKind.MODULE_DECL && node.kind != SyntaxKind.VERSION_DECL) continue;
      pos = end(node);
    }
    final String text = pos == -1 ? imprt + "\n\n" : (imports ? "\n" : "\n\n") + imprt;
    if(pos == -1) pos = header();
    return List.of(new Edit(pos, pos, token(text)));
  }

  /**
   * Removes unused imports and the empty lines between imports, and sorts the remaining ones by
   * their URIs, preserving groups that start with a comment.
   * @param unused unused imports
   * @return edits in ascending order
   */
  ArrayList<Edit> organize(final ArrayList<SyntaxNode> unused) {
    final ArrayList<Edit> edits = new ArrayList<>();
    final byte[] text = tree.input;
    final ArrayList<Import> group = new ArrayList<>();
    for(final SyntaxNode node : tree.root.children) {
      if(node.kind != SyntaxKind.MODULE_IMPORT) {
        if(node.kind != SyntaxKind.SEMICOLON) organize(group, edits);
        continue;
      }
      int start = node.start;
      if(!group.isEmpty()) {
        // comments in other lines belong to the next import
        final int end = group.getLast().end, p = skipWs(text, end), nl = indexOf(text, '\n', end);
        if(p != start && (nl == -1 || nl > p || emptyLine(end, start))) organize(group, edits);
        else start = p;
      }
      final String uri = tree.string(node.child(SyntaxKind.STRING), true);
      group.add(new Import(start, end(node), uri, unused.contains(node)));
    }
    organize(group, edits);
    return edits;
  }

  /**
   * Removes unused imports of a group and sorts the remaining ones.
   * @param group group (will be cleared)
   * @param edits edits
   */
  private void organize(final ArrayList<Import> group, final ArrayList<Edit> edits) {
    final List<Import> imports = group.stream().filter(imprt -> !imprt.unused).
      sorted(Comparator.comparing(Import::uri)).toList();
    if(!imports.equals(group) || IntStream.range(1, group.size()).anyMatch(i ->
        emptyLine(group.get(i - 1).end, group.get(i).start))) {
      final TokenBuilder tb = new TokenBuilder();
      for(final Import imprt : imports) {
        if(imprt != imports.getFirst()) tb.add('\n');
        tb.add(tree.input, imprt.start, imprt.end);
      }
      final int start = group.getFirst().start, end = group.getLast().end;
      edits.add(imports.isEmpty() ? remove(start, end) : new Edit(start, end, tb.finish()));
    }
    group.clear();
  }

  /**
   * Removes a range and the whitespace behind or before it.
   * @param start start position
   * @param end end position
   * @return edit
   */
  Edit remove(final int start, final int end) {
    final byte[] text = tree.input;
    final int e = skipWs(text, end);
    int s = start;
    while(s > 0 && ws(text[s - 1])) s--;
    // preserve empty lines and the end of the text
    if(e == text.length || s > 0 && !emptyLine(s, start) && emptyLine(end, e))
      return new Edit(s, end, EMPTY);
    // do not assign preceding documentation to the next declaration
    final int[] doc = tree.doc(start);
    if(doc != null && !emptyLine(doc[1], start)) return new Edit(s, e, token("\n\n"));
    // do not join the preceding character with the next token
    final int prev = start > 0 ? text[start - 1] : 0, next = text[e];
    return new Edit(start, e, letter(prev) || prev == '{' && next == '{' ||
      prev == '(' && next == '#' ? cpToken(' ') : EMPTY);
  }

  /**
   * Checks if a range contains an empty line.
   * @param start start position
   * @param end end position
   * @return result of check
   */
  boolean emptyLine(final int start, final int end) {
    return string(tree.input, start, end - start).matches("(?s).*\n[ \t]*\n.*");
  }

  /**
   * Returns the end of a declaration, including its semicolon and the comments behind it.
   * @param decl declaration (child of the root node)
   * @return end position
   */
  int end(final SyntaxNode decl) {
    final SyntaxNode[] nodes = tree.root.children;
    final int n = tree.root.index(decl.start) + 1;
    return comments((n < nodes.length && nodes[n].kind == SyntaxKind.SEMICOLON ?
      nodes[n] : decl).end);
  }

  /**
   * Returns the end of the comments that conclude a line and are no documentation.
   * @param pos end position of a declaration
   * @return position, or the supplied position if the comments are followed by other code
   */
  int comments(final int pos) {
    final byte[] text = tree.input;
    for(int end = pos;;) {
      final int p = skipWs(text, end), nl = indexOf(text, '\n', end);
      if(p == text.length || nl != -1 && nl < p) return end;
      end = startsWith(text, "(:", p) && !startsWith(text, "(:~", p) ?
        SyntaxTree.comment(text, p) : -1;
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

  /**
   * Import with its comments.
   * @param start start position
   * @param end end position
   * @param uri module URI
   * @param unused import is not used
   */
  private record Import(int start, int end, String uri, boolean unused) { }
}
