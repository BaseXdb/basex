package org.basex.query.edit;

import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import java.util.*;

import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.edit.XQueryImports.*;
import org.basex.query.func.*;
import org.basex.query.parse.*;
import org.basex.query.parse.SyntaxName.*;
import org.basex.query.parse.SyntaxTree.*;
import org.basex.query.util.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.basex.util.similarity.*;

/**
 * Code of an XQuery text: declarations, references, signatures and imports.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XQueryCode {
  /** Signatures of the built-in functions, with and without namespace prefix. */
  public static final HashMap<String, Signature> SIGNATURES = new HashMap<>();
  /** Errors whose suggestions refer to the name at the error position. */
  private static final Set<QueryError> NAME_ERRORS = EnumSet.of(QueryError.VARUNDEF_X,
    QueryError.GVARNOTDEFINED_X, QueryError.TYPEUNDEF_X, QueryError.TYPEUNKNOWN_X,
    QueryError.WHICHTYPE_X, QueryError.WHICHFUNC_X);
  /** Namespace URI of local functions. */
  static final String LOCAL = string(LOCAL_URI);
  /** Maximum size of a text that is analyzed while it is rendered. */
  public static final int MAX = 1 << 22;

  static {
    // functions of the default namespace can also be called without prefix
    for(final FuncDefinition fd : Functions.BUILT_IN.values()) {
      if(Functions.HIDDEN.contains(fd.name)) continue;
      final String params = fd.paramString();
      final int[] arity = FuncDefinition.minMax(params);
      final Signature signature = new Signature(params.isEmpty() ? new String[0] :
        params.split(", "), arity[0], arity[1]);
      SIGNATURES.put(string(fd.name.prefixId()), signature);
      if(eq(fd.name.uri(), FN_URI)) SIGNATURES.put(string(fd.name.local()), signature);
    }
  }

  /**
   * Function call that encloses a position.
   * @param name name of the function
   * @param arg index of the parameter at the position ({@code -1} if keyword arguments are
   *   supplied, as these can be specified in any order)
   * @param keyword parameter name that introduces the argument at the position
   *   (can be {@code null})
   */
  public record Call(SyntaxName name, int arg, String keyword) { }

  /** Text. */
  public final byte[] text;
  /** Syntax tree. */
  public final SyntaxTree tree;
  /** Unused code (can be {@code null}). */
  private ArrayList<int[]> unused;

  /**
   * Constructor.
   * @param text text
   */
  public XQueryCode(final byte[] text) {
    this.text = text;
    tree = QueryParser.parse(text);
  }

  // ERRORS =======================================================================================

  /**
   * Returns the syntax errors.
   * @return errors in ascending order
   */
  public ArrayList<CodeError> errors() {
    final ArrayList<CodeError> list = new ArrayList<>();
    for(final SyntaxError error : tree.errors) {
      final int offset = error.offset();
      list.add(new CodeError(offset, offset + 1, error.message(), null));
    }
    return list;
  }

  /**
   * Returns the error for an exception.
   * @param pos position of the exception
   * @param ex exception
   * @return error, covering the name at the position
   */
  public CodeError error(final int pos, final QueryException ex) {
    final int[] range = erroneous(pos);
    final Similar similar = ex.similar();
    final int start = range[0], end = range[1];
    // suggestions of other errors refer to parameters or values
    return new CodeError(start, end, ex.getLocalizedMessage(), similar != null &&
      NAME_ERRORS.contains(ex.error()) && end <= text.length &&
      similar.string().equals(string(text, start, end - start)) && bound(similar.similar()) ?
      similar.similar() : null);
  }

  /**
   * Checks if the prefix of a suggested name is bound.
   * @param name name (can be {@code null})
   * @return result of check
   */
  private boolean bound(final String name) {
    final String prefix = name == null ? "" : string(prefix(token(name.replace("$", ""))));
    return prefix.isEmpty() || NSGlobal.uri(token(prefix)) != null ||
      Checks.any(tree.namespaces(), ns -> prefix.equals(ns.prefix()));
  }

  /**
   * Returns the range of the name to which an error position refers.
   * @param pos position
   * @return start and end position
   */
  private int[] erroneous(final int pos) {
    final SyntaxScope scope = new SyntaxScope(tree, pos);
    // the arrow operator precedes the name of a function
    for(final SyntaxNode node : scope.path) {
      if(node.start == pos && node.function() != null)
        return new int[] { node.function().start, node.function().end };
    }
    final SyntaxName name = name(pos);
    if(name != null) {
      final int[] range = range(name, name.node.start);
      if(range[0] <= pos && pos < range[1]) return range;
    }
    final SyntaxNode node = scope.node();
    return node.kind.eqName() && node.start <= pos && pos < node.end ?
      new int[] { node.start, node.end } : new int[] { pos, pos + 1 };
  }

  /**
   * Adds the import of the module that declares the name at a position.
   * @param pos position
   * @param modules resolver for modules
   * @return edits (empty if there is no such module, or more than one)
   */
  public List<Edit> missing(final int pos, final ModuleResolver modules) {
    final SyntaxName name = name(pos);
    if(name == null || name.decl() != null || !tree.errors.isEmpty()) return List.of();
    final String prefix = string(prefix(tree.text(name.node)));
    return name.uri.equals(prefix + ':') ? new XQueryImports(tree).add(importable(modules),
      List.of(name), prefix) : List.of();
  }

  // UNUSED CODE ==================================================================================

  /**
   * Returns variables, functions and imports that are not used.
   * @return start and end positions in ascending order
   */
  public ArrayList<int[]> unused() {
    if(unused == null) unused = tree.errors.isEmpty() ? new XQueryUnused(tree).get() :
      new ArrayList<>(0);
    return unused;
  }

  /**
   * Returns the smallest expression that encloses and exceeds a range.
   * @param start start of the range
   * @param end end of the range
   * @return start and end of the expression (can be {@code null})
   */
  public int[] enclosing(final int start, final int end) {
    int[] range = null;
    SyntaxNode[] nodes = { tree.root };
    for(int n = 0; n < nodes.length; n++) {
      final SyntaxNode node = nodes[n];
      if(node.encloses(start, end)) {
        range = new int[] { node.start, node.end };
        nodes = node.children;
        n = -1;
      }
    }
    return range;
  }

  // DECLARATIONS =================================================================================

  /**
   * Returns the declarations of functions, records, types and variables.
   * @return declarations
   */
  public ArrayList<Declaration> declarations() {
    final ArrayList<Declaration> declarations = new ArrayList<>();
    for(final SyntaxName name : tree.names().list) {
      if(name.declares() && (!name.variable() || name.global()))
        declarations.add(declaration(name));
    }
    return declarations;
  }

  /**
   * Returns the description of a declaration or binding.
   * @param name declared name
   * @return declaration
   */
  Declaration declaration(final SyntaxName name) {
    final boolean variable = name.variable();
    final boolean hidden = variable && !name.global() ||
      Checks.any(tree.names().annotations(name), SyntaxName::hides);
    final boolean type = name.parent.kind == SyntaxKind.TYPE_DECL;
    return new Declaration(name.kind, (variable ? "$" : "") + tree.name(name.node),
      name.local, name.uri.intern(), type && !atomic(name.parent.last()) ? null : name.signature,
      variable ? outline(name) : null, name.start, hidden,
      type || name.parent.kind == SyntaxKind.RECORD_DECL);
  }

  /**
   * Checks if a type may be atomic, in which case it has a constructor function.
   * @param type item type
   * @return result of check
   */
  private boolean atomic(final SyntaxNode type) {
    final HashSet<SyntaxNode> types = new HashSet<>();
    SyntaxNode node = type;
    while(node.kind.eqName()) {
      final SyntaxName name = tree.names().get(node);
      if(name == null) return true;
      final SyntaxName decl = name.decl();
      // abstract types have no constructor, imported types are unknown
      if(decl == null) return !name.uri.equals(string(XS_URI)) ||
        !Strings.eq(name.local, "anyAtomicType", "NOTATION");
      if(decl.parent.kind != SyntaxKind.TYPE_DECL || !types.add(node)) return false;
      node = decl.parent.last();
    }
    return node.kind == SyntaxKind.CHOICE_TYPE || node.kind == SyntaxKind.ENUM_TYPE;
  }

  /**
   * Returns the namespace of a library module.
   * @return prefix and URI ({@code null} references: main module or incomplete declaration)
   */
  String[] namespace() {
    final SyntaxNode decl = tree.root.child(SyntaxKind.MODULE_DECL);
    final SyntaxNode name = decl == null ? null : decl.name();
    final SyntaxNode uri = decl == null ? null : decl.child(SyntaxKind.STRING);
    return name == null || uri == null ? new String[2] :
      new String[] { tree.name(name), tree.string(uri, true) };
  }

  /**
   * Merges the declarations of functions with the same name if their parameter names match.
   * @param declarations declarations
   * @return merged declarations
   */
  public static ArrayList<Declaration> merge(final ArrayList<Declaration> declarations) {
    final ArrayList<Declaration> list = new ArrayList<>();
    next:
    for(final Declaration declaration : declarations) {
      final String name = declaration.name();
      for(int d = list.size() - 1; d >= 0 && declaration.signature() != null; d--) {
        final Declaration old = list.get(d);
        if(!old.name().equals(name) || old.signature() == null) continue;
        final Signature merged = old.signature().merge(declaration.signature());
        if(merged != null) {
          list.set(d, new Declaration(old.kind(), name, old.local(), old.uri(), merged, null,
            old.pos(), old.hidden(), old.type()));
          continue next;
        }
      }
      list.add(declaration);
    }
    return list;
  }

  // IMPORTS ======================================================================================

  /**
   * Returns the declarations of the imported modules.
   * @param modules resolver for imported modules
   * @return declarations, with the namespace prefixes or URIs of the imports
   */
  public ArrayList<Declaration> imported(final ModuleResolver modules) {
    final ArrayList<Declaration> list = new ArrayList<>();
    for(final Namespace ns : tree.namespaces()) {
      if(!ns.imported()) continue;
      final String prefix = ns.prefix() == null ? QNm.eqName(ns.uri(), "") : ns.prefix() + ':';
      for(final IOFile file : files(ns, modules)) {
        for(final Declaration decl : ModuleCache.declarations(file)) {
          if(!decl.hidden()) list.add(decl.named(prefix, decl.local()));
        }
      }
    }
    return list;
  }

  /**
   * Returns the files of a module import.
   * @param ns module import
   * @param modules resolver for imported modules
   * @return module files (empty if none exist)
   */
  private ArrayList<IOFile> files(final Namespace ns, final ModuleResolver modules) {
    if(ns.locations().isEmpty()) return modules.apply(ns.uri());
    final ArrayList<IOFile> files = new ArrayList<>();
    final IOFile file = modules.file();
    if(file != null) {
      for(final IO io : tree.locations(ns, file)) {
        if(io instanceof final IOFile module && module.exists()) files.add(module);
      }
    }
    return files;
  }

  /**
   * Returns the files of an imported module.
   * @param uri module URI
   * @param modules resolver for imported modules
   * @return module files (empty if none exist)
   */
  ArrayList<IOFile> files(final String uri, final ModuleResolver modules) {
    final ArrayList<IOFile> files = new ArrayList<>();
    for(final Namespace ns : tree.namespaces()) {
      if(ns.imported() && ns.uri().equals(uri)) files.addAll(files(ns, modules));
    }
    return files;
  }

  /**
   * Returns the library modules that have not been imported yet.
   * @param modules resolver for modules
   * @return modules, closest ones first
   */
  public ArrayList<Library> importable(final ModuleResolver modules) {
    final ArrayList<Library> libraries = new ArrayList<>();
    final IOFile file = modules.file();
    if(file == null) return libraries;
    final IO base = tree.base(file);

    // prefixes and URIs that are already in use
    final HashSet<String> prefixes = new HashSet<>(), uris = new HashSet<>();
    for(final Namespace ns : tree.namespaces()) {
      if(ns.prefix() != null) prefixes.add(ns.prefix());
      if(ns.imported() || ns.node().kind == SyntaxKind.MODULE_DECL) uris.add(ns.uri());
    }
    for(final String path : modules.libraries()) {
      final ModuleCache.Module module = IO.equals(path, file.path()) ? null :
        ModuleCache.cached(path);
      if(module != null && module.uri() != null && !prefixes.contains(module.prefix()) &&
        !uris.contains(module.uri())) {
        final IOFile target = new IOFile(path);
        libraries.add(new Library(module, target, XQueryImports.location(base, target)));
      }
    }
    // the number of path segments indicates the distance of a module
    libraries.sort(Comparator.comparingLong(library -> library.location().chars().
      filter(ch -> ch == '/').count()));
    return libraries;
  }

  // SIGNATURES ===================================================================================

  /**
   * Returns the function call whose argument list encloses the specified position.
   * @param pos position
   * @return function call, or {@code null} if the innermost bracket belongs to none
   */
  public Call call(final int pos) {
    // the innermost bracket that is open at the position must be the one of an argument list
    for(final SyntaxNode node : new SyntaxScope(tree, pos).path.reversed()) {
      // the arrow operator supplies the first argument
      int arg = node.kind == SyntaxKind.FUNCTION_CALL ? 0 : 1;
      boolean open = false, keywords = false;
      String keyword = null;
      for(final SyntaxNode child : node.children) {
        if(child.start >= pos) break;
        switch(child.kind) {
          case LPAREN, LBRACKET, LBRACE -> open = true;
          case RPAREN, RBRACKET, RBRACE -> open = false;
          case COMMA -> {
            arg++;
            keyword = null;
          }
          case KEYWORD_ARGUMENT -> {
            if(child.child(1).end <= pos) {
              keywords = true;
              keyword = tree.name(child.name());
            }
          }
          default -> { }
        }
      }
      if(!open) continue;
      final SyntaxName name = tree.names().get(node.function());
      return name == null ? null : new Call(name, keywords ? -1 : arg, keyword);
    }
    return null;
  }

  /**
   * Returns the signature of the built-in, declared or imported function that is called.
   * @param name name of the function
   * @param modules resolver for imported modules
   * @return signature, or {@code null} if the function is unknown
   */
  public Signature signature(final SyntaxName name, final ModuleResolver modules) {
    final String local = name.local, uri = name.uri;
    final ArrayList<Signature> list = new ArrayList<>();
    for(final SyntaxName decl : tree.names().decls(false, local, uri)) list.add(decl.signature);
    // built-in functions are hidden by declared functions, the arguments may be incomplete
    final Signature builtIn = SIGNATURES.get(
      string(new QNm(local, uri).prefixId()));
    if(builtIn != null && list.stream().noneMatch(sig -> sig.params().length >= name.arity))
      return builtIn;

    for(final IOFile file : files(uri, modules)) {
      for(final Declaration decl : ModuleCache.declarations(file)) {
        if(decl.signature() != null && decl.local().equals(local)) list.add(decl.signature());
      }
    }
    Signature signature = null;
    for(final Signature sig : list) {
      final Signature merged = signature == null ? sig : signature.merge(sig);
      if(merged != null) signature = merged;
    }
    return signature;
  }

  // DEFINITIONS ==================================================================================

  /**
   * Returns the name at the specified position, or ending at this position.
   * @param pos position
   * @return name (can be {@code null})
   */
  public SyntaxName name(final int pos) {
    // the dollar sign is part of a variable name
    final SyntaxNames names = tree.names();
    final SyntaxName name = names.at(pos >= 0 && pos < text.length && text[pos] == '$' ?
      skipWs(text, pos + 1) : pos);
    return name != null ? name : names.at(pos - 1);
  }

  /**
   * Returns the files of the imported module that contains the definition of a name.
   * @param name name
   * @param modules resolver for imported modules
   * @return module files (empty: the definition is contained in the text, or unknown)
   */
  public ArrayList<IOFile> files(final SyntaxName name, final ModuleResolver modules) {
    return name.decl() != null || name.kind == Kind.ANNOTATION ? new ArrayList<>() :
      files(name.uri, modules);
  }

  /**
   * Returns the outline of a referenced function or variable.
   * @param name name
   * @param modules resolver for imported modules
   * @return signature of a function, binding of a variable, or {@code null}
   */
  public String outline(final SyntaxName name, final ModuleResolver modules) {
    if(name.call()) {
      final Signature signature = signature(name, modules);
      return signature != null ? tree.name(name.node) + signature : null;
    }
    if(!name.variable() || name.declares()) return null;
    if(name.decl() != null) return outline(name.decl());

    // variable of an imported module
    for(final IOFile file : files(name, modules)) {
      final Declaration decl = Declaration.find(ModuleCache.declarations(file), name.kind,
        name.local, -1);
      if(decl != null) return decl.outline();
    }
    return null;
  }

  /**
   * Returns the binding of a variable.
   * @param name name of the variable
   * @return binding
   */
  public String outline(final SyntaxName name) {
    // a clause starts with its keyword, a declaration or parameter with the variable
    final SyntaxNode variable = name.parent, before = tree.before(variable.start);
    final String keyword = before == null || before.keyword == null ||
      before.is(Keyword.VARIABLE) ? "" : before.keyword.string + ' ';
    // the types of a typeswitch case are no part of the variable
    final SyntaxNode cs = name.binding;
    int end = variable.end;
    if(cs != null && cs.kind == SyntaxKind.TYPESWITCH_CASE) {
      for(int c = 0; c < cs.size() && !cs.child(c).is(Keyword.RETURN); c++) end = cs.child(c).end;
    }
    return keyword + string(normalize(subtoken(text, variable.start, end)));
  }

  /**
   * Checks if a name refers to the local variable that is visible at a position.
   * @param name name of a local variable
   * @param pos position
   * @return result of check
   */
  public boolean visible(final SyntaxName name, final int pos) {
    return tree.names().local(name, new SyntaxScope(tree, pos).variables()) == name.decl();
  }

  // USAGES =======================================================================================

  /**
   * Returns the occurrences of the function or variable at the specified position.
   * @param pos position
   * @return start and end positions in ascending order (can be {@code null})
   */
  public ArrayList<int[]> occurrences(final int pos) {
    final SyntaxName name = name(pos);
    if(name == null || !occurs(name)) return null;
    final ArrayList<int[]> occurrences = new ArrayList<>();
    final SyntaxName decl = name.decl();
    for(final SyntaxName other : tree.names().list) {
      if(other.local.equals(name.local) && other.kind == name.kind && other.decl() == decl &&
          occurs(other) && (decl != null || other.expandedUri().equals(name.expandedUri())))
        occurrences.add(range(other, other.start));
    }
    return occurrences;
  }

  /**
   * Checks if the occurrences of a name are highlighted.
   * @param name name
   * @return result of check
   */
  private static boolean occurs(final SyntaxName name) {
    // records and types are also referenced by types
    final SyntaxName decl = name.decl();
    return name.variable() || (name.call() || name.parent.kind == SyntaxKind.FUNCTION_DECL &&
      name == decl) && (decl == null || decl.parent.kind == SyntaxKind.FUNCTION_DECL);
  }

  /**
   * Returns the range of a name, including the dollar sign of a variable.
   * @param name name
   * @param start start of a name that is no variable
   * @return start and end position
   */
  static int[] range(final SyntaxName name, final int start) {
    return new int[] { name.variable() ? name.parent.start : start, name.node.end };
  }

  /**
   * Returns the function, type, variable or annotation at the specified position.
   * @param pos position
   * @param modules resolver for imported modules
   * @return name (can be {@code null})
   */
  public Declaration symbol(final int pos, final ModuleResolver modules) {
    final SyntaxName name = name(pos);
    if(name == null) return null;
    if(name.decl() != null) return declaration(name.decl());

    // functions: consider the number of arguments
    final IOFile file = name.call() ? ModuleCache.find(files(name, modules), name.kind, name.local,
      name.arity) : null;
    final Signature signature = file == null ? null : Declaration.find(
      ModuleCache.declarations(file), name.kind, name.local, name.arity).signature();
    return new Declaration(name.kind, (name.variable() ? "$" : "") + tree.name(name.node),
      name.local, name.expandedUri(), signature, null, name.start, false, false);
  }

  /**
   * Returns the usages of a name, including its declarations.
   * @param decl name to be found
   * @return start and end positions in ascending order
   */
  public ArrayList<int[]> usages(final Declaration decl) {
    if(decl.kind() == Kind.VARIABLE && decl.hidden()) return occurrences(decl.pos());
    final ArrayList<int[]> usages = new ArrayList<>();
    for(final SyntaxName name : tree.names().list) {
      if(uses(name, decl)) usages.add(range(name, name.node.start));
    }
    return usages;
  }

  /**
   * Checks if a name refers to a function, type, variable or annotation.
   * @param name name
   * @param decl name to be found
   * @return result of check
   */
  static boolean uses(final SyntaxName name, final Declaration decl) {
    if(name.kind != decl.kind() || !name.local.equals(decl.local()) ||
      !name.expandedUri().equals(decl.uri())) return false;
    if(name.variable()) return name.global();
    // records and types have a single declaration
    if(name.decl() != null && name.decl().parent.kind != SyntaxKind.FUNCTION_DECL) return true;
    return decl.accepts(name.declares() ? name.signature.params().length : name.arity);
  }
}
