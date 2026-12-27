package org.basex.query.func.inspect;

import static org.basex.query.QueryError.*;
import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import java.io.*;
import java.util.*;

import org.basex.core.*;
import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.query.*;
import org.basex.query.QueryInfo.*;
import org.basex.query.func.*;
import org.basex.query.parse.*;
import org.basex.query.parse.SyntaxTree.*;
import org.basex.query.util.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.basex.util.similarity.*;

/**
 * This class checks the XQuery files of a project. It is based on the syntax trees of the files.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CodeCheck {
  /** Files, indexed by their paths. */
  private final LinkedHashMap<String, CodeFile> files = new LinkedHashMap<>();
  /** Messages for functions with built-in namespaces (empty: function exists). */
  private final HashMap<String, String> functions = new HashMap<>();
  /** Problems. */
  private final ArrayList<Remark> problems = new ArrayList<>();
  /** Query context. */
  private final QueryContext qc;
  /** Input info for looking up functions. */
  private final InputInfo info;

  /**
   * Constructor.
   * @param qc query context
   */
  private CodeCheck(final QueryContext qc) {
    this.qc = qc;
    info = new InputPositions(EMPTY, null).info(0, new NSScope(new StaticContext(qc)), null);
  }

  /**
   * Checks XQuery files.
   * @param paths paths of the files
   * @param ctx database context
   * @return problems, sorted by path and position
   */
  public static ArrayList<Remark> check(final Iterable<String> paths, final Context ctx) {
    try(QueryContext qc = new QueryContext(ctx)) {
      final CodeCheck check = new CodeCheck(qc);
      for(final String path : paths) check.files.put(path, check.new CodeFile(path));
      for(final CodeFile file : check.files.values()) file.imports();
      for(final CodeFile file : check.files.values()) file.references();
      check.unused();
      check.problems.sort(Comparator.comparing((Remark problem) -> problem.info().path()).
        thenComparing(problem -> problem.info().line()).
        thenComparing(problem -> problem.info().column()));
      return check.problems;
    }
  }

  /**
   * Reports public functions of library modules that are not referenced in the project.
   */
  private void unused() {
    final HashSet<String> used = new HashSet<>();
    for(final CodeFile file : files.values()) {
      for(final SyntaxName ref : file.references) used.add(ref.toString());
    }
    for(final CodeFile file : files.values()) {
      if(file.uri == null) continue;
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

  /**
   * Checks a function with a built-in namespace.
   * @param name function name
   * @param arity number of arguments
   * @return error message (empty if the function exists)
   */
  private String function(final QNm name, final int arity) {
    return functions.computeIfAbsent(string(name.unique()) + '#' + arity, k -> {
      try {
        Functions.item(name, arity, false, info, qc);
        return "";
      } catch(final QueryException ex) {
        return ex.getLocalizedMessage();
      }
    });
  }

  /** XQuery file. */
  private final class CodeFile {
    /** Path. */
    private final String path;
    /** Syntax tree. */
    private final SyntaxTree tree;
    /** Positions. */
    private final InputPositions positions;
    /** Namespace URI of a library module (can be {@code null}). */
    private String uri;
    /** Imported files by module URI ({@code null} entries: unknown files). */
    private final HashMap<String, List<CodeFile>> imported = new HashMap<>();
    /** References to functions and global variables. */
    private final ArrayList<SyntaxName> references = new ArrayList<>();

    /**
     * Constructor.
     * @param path path
     */
    private CodeFile(final String path) {
      this.path = path;
      byte[] input = null;
      try {
        input = new NewlineInput(new IOFile(path)).content();
      } catch(final IOException ex) {
        problems.add(new Remark(new InputInfo(path, 1, 1), Util.message(ex), Severity.ERROR));
      }
      final byte[] text = input != null ? input : EMPTY;
      tree = QueryParser.parse(text);
      positions = new InputPositions(text, path);
      if(input == null) return;

      for(final SyntaxError error : tree.errors)
        problem(error.offset(), error.message(), Severity.ERROR);
      // local variables are ignored
      for(final SyntaxName name : tree.names().list) {
        if(!name.declares() && (name.global() || name.call() &&
          name.parent.kind != SyntaxKind.RECORD_EXTENDS)) references.add(name);
      }
    }

    /**
     * Resolves the module imports, and reports files that do not exist.
     */
    private void imports() {
      final IO base = tree.base(new IOFile(path));
      for(final Namespace ns : tree.namespaces()) {
        if(ns.node().kind == SyntaxKind.MODULE_DECL) uri = ns.uri();
        if(!ns.imported()) continue;
        final List<CodeFile> list = imported.computeIfAbsent(ns.uri(), k -> new ArrayList<>(1));
        if(ns.locations().isEmpty()) list.add(null);
        for(final String location : ns.locations()) {
          final IO io = base.merge(location);
          final CodeFile file = files.get(io.path());
          list.add(file);
          if(file == null && io instanceof IOFile && !io.exists())
            problem(ns.node().start, message(WHICHMODFILE_X, location), Severity.ERROR);
        }
      }
    }

    /**
     * Checks if this file is another one, or if it directly or indirectly imports it.
     * @param target file to be found
     * @param visited visited files
     * @return result of check
     */
    private boolean imports(final CodeFile target, final HashSet<CodeFile> visited) {
      return this == target || visited.add(this) && Checks.any(imported.values(), list ->
        Checks.any(list, file -> file != null && file.imports(target, visited)));
    }

    /**
     * Reports circular imports, unknown functions and variables, wrong numbers of arguments and
     * references to private declarations.
     */
    private void references() {
      for(final Namespace ns : tree.namespaces()) {
        if(ns.imported() && Checks.any(imported.get(ns.uri()), file ->
          file != null && file.imports(this, new HashSet<>())))
          problem(ns.node().start, "Circular import: " + ns.uri(), Severity.INFO);
      }
      for(final SyntaxName ref : references) {
        final String message = check(ref);
        if(!message.isEmpty()) problem(ref.start, message, Severity.ERROR);
      }
    }

    /**
     * Checks a reference to a function or variable.
     * @param ref reference
     * @return error message (empty if the reference is valid)
     */
    private String check(final SyntaxName ref) {
      final boolean variable = ref.variable();
      final String ns = ref.expandedUri(), lexical = tree.name(ref.node);
      final String name = (variable ? "$" : "") + lexical;
      // an unknown prefix is returned as URI, followed by a colon
      if(lexical.contains(":") && (ns.isEmpty() || ns.endsWith(":") && lexical.startsWith(ns)))
        return message(NOURI_X, name);
      // error variables are implicitly declared, imported files may be unknown
      final List<CodeFile> imports = imported.getOrDefault(ns, List.of());
      if(ns.equals(string(ERROR_URI)) || Checks.any(imports, Objects::isNull)) return "";
      if(!variable && ref.arity == -1) return "";

      // declarations of the current file and imported files
      final ArrayList<CodeFile> modules = new ArrayList<>(imports);
      modules.addFirst(this);
      final IntList arities = new IntList();
      boolean hidden = false;
      for(final CodeFile file : modules) {
        for(final SyntaxName decl : file.tree.names().decls(variable, ref.local, ns)) {
          final Signature sig = decl.signature;
          if(file != this && Checks.any(file.tree.names().annotations(decl), SyntaxName::hides)) {
            hidden = true;
          } else if(variable || sig.max() == Integer.MAX_VALUE || sig.accepts(ref.arity)) {
            // the number of fields of an extended record is unknown
            return "";
          } else {
            for(int a = sig.min(); a <= sig.max(); a++) arities.add(a);
          }
        }
      }
      if(!arities.isEmpty())
        return wrongArity(name, ref.arity, arities.ddo(), false, null).getLocalizedMessage();
      if(hidden) return message(variable ? VARPRIVATE_X : FUNCPRIVATE_X, name);

      if(ns.equals(string(LOCAL_URI)) || ns.equals(uri) || imported.containsKey(ns) ||
        variable && ns.isEmpty()) {
        final ArrayList<String> names = new ArrayList<>();
        for(final CodeFile file : modules) {
          for(final SyntaxName decl : file.tree.names().list) {
            if(decl.declares() && decl.uri.equals(ns) &&
              (variable ? decl.global() : !decl.variable())) names.add(decl.local);
          }
        }
        return message(variable ? VARUNDEF_X : WHICHFUNC_X, Strings.similar(name,
          Levenshtein.similarOrPrefix(token(ref.local), names.toArray(String[]::new))));
      }
      if(variable) return message(INVISIBLEVAR_X, name);
      if(ns.isEmpty() || NSGlobal.prefix(token(ns)).length != 0)
        return function(new QNm(lexical, ns.isEmpty() ? null : ns), ref.arity);
      // other functions may belong to external libraries or Java classes
      return Checks.any(files.values(), file -> ns.equals(file.uri)) ?
        message(INVISIBLEFUNC_X, name) : "";
    }

    /**
     * Returns the message of an error.
     * @param error error
     * @param args error arguments
     * @return message
     */
    private static String message(final QueryError error, final Object... args) {
      return error.get(null, args).getLocalizedMessage();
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
