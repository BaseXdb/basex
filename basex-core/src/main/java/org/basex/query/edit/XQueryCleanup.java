package org.basex.query.edit;

import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import java.util.*;
import java.util.List;

import org.basex.query.expr.*;
import org.basex.query.edit.XQueryImports.*;
import org.basex.query.func.*;
import org.basex.query.parse.*;
import org.basex.query.parse.SyntaxName.*;
import org.basex.query.util.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * This class cleans up an XQuery text without syntax errors. A cleanup may allow for further ones:
 * it needs to be repeated with the resulting text until no more edits are returned.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class XQueryCleanup {
  /** Declarations that can be documented. */
  private static final Set<SyntaxKind> DECLARATIONS = EnumSet.of(SyntaxKind.VAR_DECL,
    SyntaxKind.FUNCTION_DECL, SyntaxKind.TYPE_DECL, SyntaxKind.RECORD_DECL);

  /** Code. */
  private final XQueryCode code;
  /** Syntax tree. */
  private final SyntaxTree tree;
  /** Unused code. */
  private final XQueryUnused unused;
  /** Module imports. */
  private final XQueryImports imports;

  /**
   * Constructor.
   * @param code code without syntax errors
   */
  public XQueryCleanup(final XQueryCode code) {
    this.code = code;
    tree = code.tree;
    unused = new XQueryUnused(tree);
    imports = new XQueryImports(tree);
  }

  /**
   * Adds the import of a module if it is the only one that declares all names with its prefix.
   * @param modules resolver for modules
   * @return edits
   */
  public List<Edit> missing(final ModuleResolver modules) {
    final HashMap<String, ArrayList<SyntaxName>> unbound = new LinkedHashMap<>();
    for(final SyntaxName name : tree.names().list) {
      final String prefix = string(prefix(tree.text(name.node)));
      if(name.decl() == null && name.kind != Kind.ANNOTATION && name.uri.equals(prefix + ':'))
        unbound.computeIfAbsent(prefix, k -> new ArrayList<>()).add(name);
    }
    if(unbound.isEmpty()) return List.of();

    final ArrayList<Library> libraries = code.importable(modules);
    for(final Map.Entry<String, ArrayList<SyntaxName>> entry : unbound.entrySet()) {
      final List<Library> list = libraries.stream().filter(library ->
        Checks.all(entry.getValue(), name -> library.declares(name, entry.getKey()))).toList();
      if(list.size() == 1) return imports.add(list.getFirst().imprt());
    }
    return List.of();
  }

  /**
   * Encloses string literals in single quotes.
   * @return edits in ascending order
   */
  public List<Edit> quotes() {
    final ArrayList<Edit> edits = new ArrayList<>();
    quotes(tree.root, edits);
    return edits;
  }

  /**
   * Encloses the string literals of a node in single quotes.
   * @param node node
   * @param edits edits
   */
  private void quotes(final SyntaxNode node, final ArrayList<Edit> edits) {
    for(final SyntaxNode child : node.children) {
      if(child.kind == SyntaxKind.STRING) {
        // double quotes are preserved if single ones would need to be escaped
        final String string = string(tree.text(child));
        if(string.startsWith("\"") && !string.contains("'")) edits.add(new Edit(child.start,
          child.end, token('\'' + string.substring(1, string.length() - 1).replace("\"\"", "\"") +
          '\'')));
      } else if(child.kind != SyntaxKind.DIR_ATTRIBUTE) {
        quotes(child, edits);
      }
    }
  }

  /**
   * Adds missing documentation to the module and its declarations, and adapts existing parameters.
   * @return edits in ascending order
   */
  public List<Edit> docs() {
    final ArrayList<Edit> edits = new ArrayList<>();
    final Edit module = module();
    if(module != null) edits.add(module);
    for(final SyntaxNode decl : tree.root.children) {
      if(!DECLARATIONS.contains(decl.kind)) continue;
      final boolean function = decl.kind == SyntaxKind.FUNCTION_DECL;
      final int[] doc = doc(decl);
      if(doc == null) {
        final String tags = tags(decl);
        edits.add(new Edit(decl.start, decl.start, token(function || !tags.isEmpty() ?
          "(:~\n :" + XQueryDoc.TODO + '\n' + tags + " :)\n" : "(:~" + XQueryDoc.TODO + " :)\n")));
        continue;
      }
      // existing tags may refer to inherited fields, the names of which are unknown
      final String text = string(tree.input, doc[0], doc[1] - doc[0]);
      if(function || decl.kind == SyntaxKind.RECORD_DECL && !(text.contains("@param") &&
          decl.child(SyntaxKind.RECORD_EXTENDS) != null)) {
        final String updated = XQueryDoc.update(text, params(decl), function ? "@param $" :
          "@param ");
        if(!updated.equals(text)) edits.add(new Edit(doc[0], doc[1], token(updated)));
      }
    }
    return edits;
  }

  /**
   * Completes an empty documentation comment with the tags of the declaration that follows.
   * @param pos position behind the opening characters of the comment
   * @return edit, or {@code null} if there is no empty comment
   */
  public Edit comment(final int pos) {
    final int s = pos - 3;
    if(!Checks.any(tree.comments(), comment -> comment[0] == s)) return null;
    final byte[] text = tree.input;
    final int e = SyntaxTree.comment(text, s);
    if(e == -1 || text[s + 2] != '~' || skipWs(text, pos) != e - 2) return null;

    String tags = "";
    for(final SyntaxNode node : tree.root.children) {
      final int[] doc = DECLARATIONS.contains(node.kind) ? tree.doc(node.start) : null;
      if(doc != null && doc[0] == s) tags = tags(node);
    }
    final int bol = lastIndexOf(substring(text, 0, s), '\n') + 1;
    final String indent = " ".repeat(skipWs(text, bol) - bol);
    return new Edit(s, e, token(("(:~\n : \n" + tags + " :)").replace("\n", '\n' + indent)));
  }

  /**
   * Returns the documentation tags for the parameters or fields, and the result of a declaration.
   * @param decl declaration
   * @return lines with tags (can be empty)
   */
  private String tags(final SyntaxNode decl) {
    final boolean function = decl.kind == SyntaxKind.FUNCTION_DECL;
    final StringBuilder sb = new StringBuilder();
    for(final String param : params(decl)) sb.append(" : @param ").append(function ? "$" : "").
      append(param).append(XQueryDoc.TODO).append('\n');
    if(function && decl.child(SyntaxKind.EMPTY_SEQUENCE) == null)
      sb.append(" : @return").append(XQueryDoc.TODO).append('\n');
    return sb.toString();
  }

  /**
   * Returns the distinct names of the parameters of a function or the fields of a record.
   * @param decl declaration
   * @return names
   */
  private List<String> params(final SyntaxNode decl) {
    return (decl.kind == SyntaxKind.FUNCTION_DECL ? tree.signature(decl).names().stream() :
      Arrays.stream(decl.children).filter(child -> child.kind == SyntaxKind.RECORD_FIELD &&
      child.name() != null).map(field -> tree.name(field.name()))).distinct().toList();
  }

  /**
   * Adds missing documentation to the module.
   * @return edit, or {@code null} if the module is documented or starts with a declaration
   */
  private Edit module() {
    int n = 0;
    while(Enums.oneOf(tree.root.child(n).kind, SyntaxKind.VERSION_DECL, SyntaxKind.SEMICOLON)) n++;
    final SyntaxNode first = tree.root.child(n);
    if(DECLARATIONS.contains(first.kind)) return null;

    // the first comment may belong to the first declaration
    final SyntaxNode[] nodes = tree.root.children;
    final int d = Checks.index(nodes, node -> DECLARATIONS.contains(node.kind));
    final int[] doc = d != -1 ? doc(nodes[d]) : null;
    final int limit = doc != null ? doc[0] : d != -1 ? nodes[d].start : tree.input.length;
    return Checks.any(tree.comments(), comment -> comment[0] < limit &&
      tree.input[comment[0] + 2] == '~') ? null :
      new Edit(first.start, first.start, token("(:~\n :" + XQueryDoc.TODO + "\n :)\n"));
  }

  /**
   * Removes an unused variable, function, record or type.
   * @return edits
   */
  public List<Edit> code() {
    for(final SyntaxName name : unused.names()) {
      final Edit edit = name.variable() ? variable(name) : declaration(name.parent);
      if(edit != null) return List.of(edit);
    }
    return List.of();
  }

  /**
   * Removes unused module imports and sorts the remaining ones.
   * @return edits in ascending order
   */
  public List<Edit> imports() {
    return imports.organize(unused.imports());
  }

  /**
   * Removes an unused or redundant namespace declaration.
   * @return edits
   */
  public List<Edit> namespaces() {
    final ArrayList<SyntaxNode> decls = unused.namespaces();
    return decls.isEmpty() ? List.of() :
      List.of(imports.remove(decls.getFirst().start, imports.end(decls.getFirst())));
  }

  /**
   * Removes an unused variable.
   * @param name name of the variable
   * @return edit, or {@code null} if the variable must be preserved
   */
  private Edit variable(final SyntaxName name) {
    final SyntaxNode var = name.parent, binding = name.binding;
    return switch(binding.kind) {
      case VAR_DECL -> declaration(binding);
      case COUNT_CLAUSE -> clause(binding);
      case LET_BINDING, LET_STRUCT -> {
        Edit edit = binding.kind == SyntaxKind.LET_STRUCT ? item(binding, var) : null;
        if(edit == null && pure(binding)) {
          edit = item(name.owner, binding);
          if(edit == null) edit = clause(name.owner);
        }
        yield edit;
      }
      // the variable is followed by a keyword
      case TYPESWITCH_CASE -> imports.remove(var.start,
        binding.child(binding.index(var.start) + 1).end);
      default -> {
        // the keyword of an optional variable is removed as well
        final SyntaxNode before = tree.before(var.start);
        yield imports.remove((before.is(Keyword.START) || before.is(Keyword.END) ||
          before.is(Keyword.DEFAULT) ? var : before).start, var.end);
      }
    };
  }

  /**
   * Removes a function or variable declaration and its documentation.
   * @param decl declaration
   * @return edit
   */
  private Edit declaration(final SyntaxNode decl) {
    final int[] doc = doc(decl);
    return imports.remove(doc == null ? decl.start : doc[0], imports.end(decl));
  }

  /**
   * Returns the documentation comment of a declaration.
   * @param decl declaration
   * @return start and end position (can be {@code null})
   */
  private int[] doc(final SyntaxNode decl) {
    // the first comment belongs to the module if it precedes the first declaration
    final int[] doc = tree.doc(decl.start);
    return doc != null && imports.emptyLine(doc[1], decl.start) && !Checks.any(tree.comments(),
      comment -> comment[0] < doc[0] && tree.input[comment[0] + 2] == '~') && !Checks.any(
      tree.root.children, node -> node.start < decl.start && (node.kind == SyntaxKind.MODULE_DECL ||
      DECLARATIONS.contains(node.kind))) ? null : doc;
  }

  /**
   * Removes a clause from a FLWOR expression.
   * @param clause clause
   * @return edit, or {@code null} if the remaining expression would be invalid
   */
  private Edit clause(final SyntaxNode clause) {
    final List<SyntaxNode> path = new SyntaxScope(tree, clause.start).path;
    final SyntaxNode flwor = path.get(path.indexOf(clause) - 1);
    // expression with a single clause: preserve the result
    final int end = imports.comments(clause.end);
    final SyntaxNode next = flwor.child(1);
    if(flwor.child(0) == clause && next.is(Keyword.RETURN)) return
      skipWs(tree.input, end) == next.start ? imports.remove(clause.start, next.end) : null;

    return flwor.child(0) != clause || Enums.oneOf(next.kind, SyntaxKind.FOR_CLAUSE,
      SyntaxKind.LET_CLAUSE, SyntaxKind.WINDOW_CLAUSE) ? imports.remove(clause.start, end) : null;
  }

  /**
   * Removes an item from a comma-separated list.
   * @param list parent of the item
   * @param item item
   * @return edit, or {@code null} if this is the only item
   */
  private Edit item(final SyntaxNode list, final SyntaxNode item) {
    final int i = list.index(item.start);
    if(i + 1 < list.size() && list.child(i + 1).kind == SyntaxKind.COMMA)
      return new Edit(item.start, skipWs(tree.input, imports.comments(list.child(i + 1).end)),
        EMPTY);
    // last item: preserve the comments of the preceding one
    final SyntaxNode comma = list.child(i - 1);
    if(comma.kind != SyntaxKind.COMMA) return null;
    final String gap = string(tree.input, comma.end, item.start - comma.end).stripTrailing();
    final int end = imports.comments(item.end);
    return new Edit(comma.start, end, token(letter(tree.input[end]) ? gap + ' ' : gap));
  }

  /**
   * Checks if a node has no side effects.
   * @param node node
   * @return result of check
   */
  private boolean pure(final SyntaxNode node) {
    return switch(node.kind) {
      case ARGUMENTS, METHOD_CALL, UPDATING_CALL, INSERT, DELETE, RENAME, REPLACE, EXTENSION,
        TRACE_CLAUSE -> false;
      case FUNCTION_CALL, FUNCTION_REF, ARROW, MAPPING -> pure(tree.names().get(node.function()));
      default -> true;
    } && Checks.all(node.children, this::pure);
  }

  /**
   * Checks if a function is a built-in one without side effects.
   * @param name name of the function (can be {@code null})
   * @return result of check
   */
  private static boolean pure(final SyntaxName name) {
    if(name == null || name.decl() != null) return false;
    final byte[] uri = token(name.expandedUri());
    if(eq(uri, XS_URI)) return true;
    final FuncDefinition fd = Functions.builtIn(new QNm(token(name.local), uri));
    if(fd == null) return false;
    // supplied functions and options may have side effects; keywords can refer to any parameter
    final int max = fd.types.length;
    final Expr[] args = new Expr[name.parent.child(SyntaxKind.KEYWORD_ARGUMENT) != null ? max :
      Math.clamp(name.arity, 0, max)];
    Arrays.fill(args, new ContextValue(null));
    return !fd.get(null, args).has(Flag.NDT);
  }
}
