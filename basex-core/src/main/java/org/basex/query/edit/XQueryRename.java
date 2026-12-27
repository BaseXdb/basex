package org.basex.query.edit;

import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import java.io.*;
import java.util.*;
import java.util.function.*;

import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.query.parse.*;
import org.basex.query.parse.SyntaxName.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * This class renames functions, types and variables of an XQuery text.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XQueryRename {
  /** Documentation tag for parameters. */
  private static final byte[] PARAM = token("@param");

  /** Code. */
  final XQueryCode code;
  /** Text. */
  private final byte[] text;
  /** Syntax tree. */
  private final SyntaxTree tree;

  /**
   * Constructor.
   * @param code code
   */
  public XQueryRename(final XQueryCode code) {
    this.code = code;
    text = code.text;
    tree = code.tree;
  }

  /**
   * Returns the names that need to be replaced to rename the name at a position in this text.
   * @param pos position
   * @return start and end positions in ascending order (can be {@code null})
   */
  public ArrayList<int[]> renames(final int pos) {
    final SyntaxName name = tree.errors.isEmpty() ? code.name(pos) : null;
    final SyntaxName decl = name != null ? name.decl() : null;
    if(decl == null) return null;
    if(!decl.variable() || decl.global()) return shared(decl) ? null :
      names(code.declaration(decl));

    // variables of map bindings are keys
    final SyntaxNode binding = decl.binding;
    if(binding == null || binding.kind == SyntaxKind.LET_STRUCT &&
      binding.child(SyntaxKind.LBRACE) != null || decl.uri.equals(string(ERROR_URI))) return null;

    final ArrayList<int[]> names = new ArrayList<>();
    for(final int[] range : code.occurrences(decl.start)) names.add(range(range[1], decl.local));
    // parameters of functions are also referenced by comments, annotations and keyword arguments
    final SyntaxNode func = decl.owner;
    if(func != null && func.kind == SyntaxKind.FUNCTION_DECL) {
      final Declaration param = code.declaration(decl);
      documentation(func, param, names);
      for(final SyntaxNode ann : func.children) {
        if(ann.kind == SyntaxKind.ANNOTATION) templates(ann, param, names);
      }
      final SyntaxName function = tree.names().get(func.name());
      arguments(call -> call.decl() == function, param, names);
    }
    return names;
  }

  /**
   * Returns the renaming of a name that can be used in other files.
   * @param pos position
   * @param modules resolver for imported modules (URI, optional location)
   * @return renaming (can be {@code null})
   */
  public Renaming renaming(final int pos, final ModuleResolver modules) {
    final SyntaxName name = tree.errors.isEmpty() ? code.name(pos) : null;
    final SyntaxName decl = name != null ? name.decl() : null;
    if(decl != null) {
      final IOFile file = modules.file();
      if(!decl.variable() || decl.global()) return renaming(decl, null, file);
      // parameters can be referenced by the keyword arguments of other modules
      final SyntaxNode func = decl.owner;
      return func != null && func.kind == SyntaxKind.FUNCTION_DECL ?
        renaming(tree.names().get(func.name()), decl, file) : null;
    }
    if(name == null || name.kind == Kind.ANNOTATION) return null;

    // find the declaration in the imported modules
    final String uri = name.expandedUri();
    for(final IOFile module : code.files(uri, modules)) {
      try {
        final XQueryRename rename = new XQueryRename(
          new XQueryCode(new NewlineInput(module).content()));
        final SyntaxName found = rename.tree.names().find(name, uri);
        if(found != null && (name.variable() || found.signature.accepts(name.arity)))
          return rename.renaming(found, null, module);
      } catch(final IOException ex) {
        // file may not be accessible
        Util.debug(ex);
      }
    }
    return null;
  }

  /**
   * Returns the renaming of a declaration or parameter that can be used in other files.
   * @param decl declared function, type or variable
   * @param param parameter to be renamed (can be {@code null})
   * @param file file with the declaration
   * @return renaming (can be {@code null})
   */
  private Renaming renaming(final SyntaxName decl, final SyntaxName param, final IOFile file) {
    final Declaration declaration = code.declaration(decl);
    return shared(decl) || !declaration.global() ? null :
      new Renaming(declaration, param == null ? null : code.declaration(param), file);
  }

  /**
   * Checks if this code declares a name, or if it imports the file with the declaration.
   * @param renaming renaming
   * @param file file with this code
   * @return result of check
   */
  boolean visible(final Renaming renaming, final IOFile file) {
    final IO base = code.base(file);
    return file.eq(renaming.file) || Checks.any(tree.namespaces(), ns -> ns.imported() &&
      ns.uri().equals(renaming.decl.uri()) && (ns.locations().isEmpty() ||
      Checks.any(ns.locations(), location -> renaming.file.eq(base.merge(location)))));
  }

  /**
   * Returns the names that need to be replaced in a file.
   * @param renaming renaming
   * @param file file with this code
   * @return start and end positions in ascending order
   */
  public ArrayList<int[]> renames(final Renaming renaming, final IOFile file) {
    final Declaration decl = renaming.decl, param = renaming.param;
    if(param == null) return names(decl);
    if(file.eq(renaming.file)) return renames(param.pos());
    final ArrayList<int[]> names = new ArrayList<>();
    arguments(call -> XQueryCode.uses(call, decl), param, names);
    return names;
  }

  /**
   * Checks if a declared name is shared by functions and types.
   * @param decl declared function, type or variable
   * @return result of check
   */
  private boolean shared(final SyntaxName decl) {
    final List<SyntaxName> decls = tree.names().decls(false, decl.local, decl.uri);
    return !decl.variable() && decls.size() > 1 && decls.stream().anyMatch(name ->
      name.parent.kind != SyntaxKind.FUNCTION_DECL);
  }

  /**
   * Returns the ranges of the local names of a function, type or global variable.
   * @param decl declaration
   * @return start and end positions in ascending order
   */
  private ArrayList<int[]> names(final Declaration decl) {
    final String local = decl.local();
    final ArrayList<int[]> names = new ArrayList<>();
    for(final int[] range : code.usages(decl)) names.add(range(range[1], local));
    if(decl.kind() == Kind.FUNCTION) {
      for(final SyntaxNode func : tree.root.children) {
        if(func.kind == SyntaxKind.FUNCTION_DECL) tests(func, decl, names);
      }
      names.sort(Comparator.comparingInt(range -> range[0]));
    }
    return names;
  }

  /**
   * Collects the references to a test function in the annotations of another function.
   * @param func function declaration
   * @param decl declaration of the test function
   * @param names start and end positions of the names
   */
  private void tests(final SyntaxNode func, final Declaration decl, final ArrayList<int[]> names) {
    for(final SyntaxNode ann : func.children) {
      if(ann.kind != SyntaxKind.ANNOTATION) continue;
      final SyntaxName name = tree.names().get(ann.name());
      final SyntaxNode string = ann.child(SyntaxKind.STRING);
      if(name == null || string == null || !name.uri.equals(string(UNIT_URI)) ||
        !Strings.eq(name.local, "before", "after")) continue;
      final byte[] value = token(tree.string(string, true)), prefix = prefix(value);
      final byte[][] expanded = QNm.parseExpanded(value, false);
      if(!eq(expanded != null ? expanded[0] : local(value), token(decl.local()))) continue;
      // unprefixed names are in the namespace of the annotated function
      final String uri = expanded != null ? string(expanded[1]) : prefix.length != 0 ?
        new SyntaxScope(tree, func.name().start).uri(prefix) : tree.names().get(func.name()).uri;
      if(uri.equals(decl.uri())) names.add(range(string.end - 1, decl.local()));
    }
  }

  /**
   * Returns the range of a local name.
   * @param end end position
   * @param local local name
   * @return start and end position
   */
  private static int[] range(final int end, final String local) {
    return new int[] { end - token(local).length, end };
  }

  /**
   * Checks if a name occurs at the specified position.
   * @param pos position
   * @param name name
   * @return result of check
   */
  private boolean name(final int pos, final byte[] name) {
    if(!Token.startsWith(text, name, pos)) return false;
    // a colon is part of the name if it is followed by a local name
    final int end = pos + name.length, tl = text.length;
    return end == tl || !XMLToken.isNCChar(cp(text, end)) && !(text[end] == ':' &&
      end + 1 < tl && XMLToken.isNCStartChar(cp(text, end + 1)));
  }

  /**
   * Collects the references to a parameter in the comments in front of a function.
   * @param func function declaration
   * @param param parameter
   * @param names start and end positions of the names
   */
  private void documentation(final SyntaxNode func, final Declaration param,
      final ArrayList<int[]> names) {
    final SyntaxNode before = tree.before(func.start);
    final byte[] name = token(param.name().substring(1));
    int p = before != null ? before.end : 0;
    while((p = indexOf(text, PARAM, p)) != -1 && p < func.start) {
      p = skipWs(text, p + PARAM.length);
      if(p < func.start && text[p] == '$') p++;
      if(name(p, name)) names.add(range(p + name.length, param.local()));
    }
  }

  /**
   * Collects the references to a parameter in the strings of an annotation.
   * @param ann annotation
   * @param param parameter
   * @param names start and end positions of the names
   */
  private void templates(final SyntaxNode ann, final Declaration param,
      final ArrayList<int[]> names) {
    final byte[] variable = token(param.name());
    for(final SyntaxNode child : ann.children) {
      if(child.kind != SyntaxKind.STRING) continue;
      for(int p = child.start + 1; p < child.end; p++) {
        // references have the form {$name} or {$name=regex}
        if(!name(p, variable)) continue;
        int s = p - 1;
        while(ws(text[s])) s--;
        if(text[s] == '{') names.add(range(p + variable.length, param.local()));
      }
    }
  }

  /**
   * Collects the keyword arguments that refer to a parameter, and sorts all names.
   * @param func checks if a function name refers to the function with the parameter
   * @param param parameter
   * @param names start and end positions of the names
   */
  private void arguments(final Predicate<SyntaxName> func, final Declaration param,
      final ArrayList<int[]> names) {
    for(final SyntaxName call : tree.names().list) {
      if(!call.call() || !func.test(call)) continue;
      for(final SyntaxNode child : call.parent.children) {
        final SyntaxNode arg = child.kind == SyntaxKind.KEYWORD_ARGUMENT ? child.name() : null;
        if(arg != null && tree.local(arg).equals(param.local()) &&
          new SyntaxScope(tree, arg.start).uri(arg, false).equals(param.uri()))
          names.add(range(arg.end, param.local()));
      }
    }
    names.sort(Comparator.comparingInt(range -> range[0]));
  }

  /**
   * Replaces names.
   * @param names start and end positions of the names
   * @param name new name
   * @return edits, or {@code null} if the name conflicts with another one
   */
  public ArrayList<Edit> rename(final ArrayList<int[]> names, final byte[] name) {
    if(!XMLToken.isNCName(name)) return null;
    final ArrayList<Edit> edits = Edit.get(names, name);

    // all names must refer to the same declarations as before
    final XQueryRename renamed = new XQueryRename(new XQueryCode(Edit.apply(text, edits)));
    if(!renamed.tree.errors.isEmpty()) return null;
    final List<SyntaxName> before = tree.names().list, after = renamed.tree.names().list;
    if(before.size() != after.size()) return null;
    final String local = string(name);
    for(final SyntaxName nw : after) {
      final SyntaxName old = before.get(nw.index);
      if(nw.kind != old.kind) return null;
      if(nw.kind == Kind.ANNOTATION || !nw.local.equals(local)) continue;
      if(!nw.variable() && !nw.expandedUri().equals(old.expandedUri())) return null;
      if(nw.declares() ? !renamed.unique(nw) :
        (nw.decl() == null ? null : before.get(nw.decl().index)) != old.decl()) return null;
    }
    return edits;
  }

  /**
   * Checks if no other declaration conflicts with a declared name.
   * @param decl declared function, type or variable
   * @return result of check
   */
  private boolean unique(final SyntaxName decl) {
    final SyntaxNames names = tree.names();
    final List<SyntaxName> same = names.decls(decl.variable(), decl.local, decl.uri);
    if(decl.variable()) {
      if(decl.global()) return same.size() == 1;
      // variables of the same binding
      final List<SyntaxNode> variables = new SyntaxScope(tree, decl.node.start).distinct();
      return !variables.contains(decl.parent) || variables.stream().map(node ->
        names.get(node.name())).noneMatch(name -> name != null && name != decl &&
        name.toString().equals(decl.toString()));
    }
    // only functions with a different number of parameters can have the same name
    final Signature sig = decl.signature;
    return (decl.uri.isEmpty() || !SyntaxNames.builtIn(decl.local, decl.uri)) &&
      same.stream().allMatch(name -> {
        final Signature other = name.signature;
        return name == decl || decl.parent.kind == SyntaxKind.FUNCTION_DECL &&
          name.parent.kind == SyntaxKind.FUNCTION_DECL &&
          (sig.min() > other.max() || other.min() > sig.max());
      });
  }
}
