package org.basex.query.func.inspect;

import java.io.*;
import java.util.*;

import org.basex.core.*;
import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.query.*;
import org.basex.query.QueryInfo.*;
import org.basex.query.parse.*;
import org.basex.query.parse.SyntaxTree.*;
import org.basex.util.*;

/**
 * This class checks the XQuery files of a project. Files without syntax errors are checked by the
 * query engine; in addition, circular imports and unused functions are reported.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CodeCheck {
  /** Files, indexed by their paths. */
  private final TreeMap<String, CodeFile> files = new TreeMap<>(IO.COMPARATOR);
  /** Problems, one per position: files also return the errors of the modules they import. */
  private final TreeSet<Remark> problems = new TreeSet<>(
    Comparator.comparing((Remark problem) -> problem.info().path(), IO.COMPARATOR).
    thenComparing(problem -> problem.info().line()).
    thenComparing(problem -> problem.info().column()));

  /** Private constructor. */
  private CodeCheck() { }

  /**
   * Checks XQuery files.
   * @param paths paths of the files
   * @param ctx database context
   * @return problems, sorted by path and position
   */
  public static ArrayList<Remark> check(final Iterable<String> paths, final Context ctx) {
    final CodeCheck check = new CodeCheck();
    try(SharedModules shared = new SharedModules(ctx)) {
      for(final String path : paths) {
        try {
          check.files.put(path, check.new CodeFile(path, shared));
        } catch(final IOException ex) {
          check.problems.add(new Remark(new InputInfo(path, 1, 1), Util.message(ex),
            Severity.ERROR));
        }
      }
    }
    check.circular();
    check.unused();
    return new ArrayList<>(check.problems);
  }

  /**
   * Reports circular imports.
   */
  private void circular() {
    for(final CodeFile file : files.values()) {
      final String path = file.file.normalize().path();
      for(final Namespace ns : file.tree.namespaces()) {
        if(ns.imported() && Checks.any(file.tree.locations(ns, file.file), io -> {
          final CodeFile imported = files.get(io.path());
          return imported != null && imported.modules.contains(path);
        })) file.problem(ns.node().start, "Circular import: " + ns.uri(), Severity.INFO);
      }
    }
  }

  /**
   * Reports public functions of library modules that are not referenced in the project.
   */
  private void unused() {
    final HashSet<String> used = new HashSet<>();
    for(final CodeFile file : files.values()) {
      for(final SyntaxName name : file.tree.names().list) {
        if(name.call()) used.add(name.toString());
      }
    }
    for(final CodeFile file : files.values()) {
      if(file.tree.root.child(SyntaxKind.MODULE_DECL) == null) continue;
      for(final SyntaxName name : file.tree.names().list) {
        // functions with annotations may be called by the processor
        if(name.declares() && name.parent.kind == SyntaxKind.FUNCTION_DECL &&
          !used.contains(name.toString()) &&
          Checks.all(file.tree.names().annotations(name), ann ->
            ann.local.equals(Keyword.UPDATING.string)))
          file.problem(name.start, "Function is not used: " + file.tree.name(name.node),
            Severity.INFO);
      }
    }
  }

  /** XQuery file. */
  private final class CodeFile {
    /** File. */
    private final IOFile file;
    /** Syntax tree. */
    private final SyntaxTree tree;
    /** Positions. */
    private final InputPositions positions;
    /** Normalized paths of all imported modules (empty if the file has syntax errors). */
    private Set<String> modules = Set.of();

    /**
     * Constructor.
     * @param path path
     * @param shared shared library modules
     * @throws IOException I/O exception
     */
    private CodeFile(final String path, final SharedModules shared) throws IOException {
      file = new IOFile(path);
      final byte[] text = new NewlineInput(file).content();
      tree = QueryParser.parse(text);
      positions = new InputPositions(text, path);
      for(final SyntaxError error : tree.errors)
        problem(error.offset(), error.message(), Severity.ERROR);
      // the engine only reports the first syntax error
      if(!tree.errors.isEmpty()) return;
      final SharedModules.Check check = shared.check(file);
      modules = check.modules();
      for(final QueryException ex : check.errors()) {
        // errors of remote modules are assigned to this file
        problems.add(new Remark(IO.get(ex.path()) instanceof IOFile ? ex.info() :
          positions.info(0, null, null), ex.getLocalizedMessage(), Severity.ERROR));
      }
    }

    /**
     * Adds a problem.
     * @param offset offset
     * @param message message
     * @param severity severity
     */
    private void problem(final int offset, final String message, final Severity severity) {
      problems.add(new Remark(positions.info(offset, null, null), message, severity));
    }
  }
}
