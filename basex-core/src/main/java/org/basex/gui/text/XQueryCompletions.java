package org.basex.gui.text;

import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import java.util.*;
import java.util.regex.*;

import org.basex.core.*;
import org.basex.data.*;
import org.basex.gui.layout.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.ann.*;
import org.basex.query.edit.*;
import org.basex.query.func.*;
import org.basex.query.func.inspect.*;
import org.basex.query.parse.*;
import org.basex.query.parse.SyntaxTree.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * Code completions for XQuery files.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class XQueryCompletions {
  /** Snippets. */
  private static final ArrayList<Completion> SNIPPETS = new ArrayList<>();
  /** Types and functions, ordered by relevance. */
  private static final ArrayList<ArrayList<Completion>> COMPLETIONS = new ArrayList<>();
  /** Types. */
  private static final ArrayList<Completion> TYPES = new ArrayList<>();
  /** Annotations, ordered by relevance. */
  private static final ArrayList<ArrayList<Completion>> ANNOTATIONS = new ArrayList<>();
  /** Start and snippets of prolog declarations. */
  private static final ArrayList<Completion> DECLARATIONS = new ArrayList<>();
  /** Keywords that follow an operand. */
  private static final ArrayList<Completion> FOLLOWERS = new ArrayList<>();
  /** Documentation tags of a comment. */
  private static final ArrayList<Completion> TAGS = new ArrayList<>();
  /** Names of the variables of a catch clause. */
  private static final TokenList CATCH_VARS = new TokenList();
  /** Placeholder in a snippet for the namespace prefix of a library module. */
  private static final String PLACEHOLDER = "~";
  /** Pattern for abbreviating names: hyphens and colons separate the words of a name. */
  private static final Pattern ABBR = Pattern.compile("(:?.)[^-:]*-?");
  /** Pattern for the URI of an EQName. */
  private static final Pattern BRACED = Pattern.compile("Q\\{.*}");

  static {
    final ArrayList<Completion> abbrs = new ArrayList<>(), names = new ArrayList<>(),
        prefixedAbbrs = new ArrayList<>(), prefixedNames = new ArrayList<>(),
        annAbbrs = new ArrayList<>(), annNames = new ArrayList<>();

    DECLARATIONS.add(new Completion(DECLARE, DECLARE, DECLARE + ' ', false));
    final TokenObjectMap<byte[]> map = Util.properties("completions.properties");
    for(final byte[] key : map) {
      final String value = string(map.get(key));
      final Completion snippet = new Completion(string(key), value, value, false);
      // declarations are no expressions: they are only proposed where a new one may start
      final boolean declare = value.startsWith(DECLARE + ' ');
      (declare || value.startsWith(MODULE + ' ') ||
        value.startsWith(IMPORT + ' ') ? DECLARATIONS : SNIPPETS).add(snippet);
      // declarations are also matched by their keywords: 'declare decimal-format'
      if(declare) DECLARATIONS.add(new Completion(
        value.replaceAll("[^a-z -].*", "").strip(), value, value, true));
    }
    // add the keywords of clauses and operators, ordered by relevance
    for(final String keyword : new String[] { "return", "where", "order by", "group by",
      "stable order by", "then", "else", "in", "at", "as", "satisfies", "case", "default",
      "ascending", "descending", "and", "or", "otherwise", "to", "div", "idiv", "mod", "union",
      "intersect", "except", "instance of", "treat as", "castable as", "cast as" }) {
      FOLLOWERS.add(new Completion(keyword, keyword, keyword + ' ', false));
    }
    // add node kinds and atomic types
    for(final Kind kind : Kind.values()) TYPES.add(Completion.get(kind.toString()));
    for(final BasicType type : BasicType.values()) {
      TYPES.add(Completion.get(type.toString()));
    }
    // add types with a mandatory argument: the cursor is placed inside the parentheses
    for(final String name : new String[] { ARRAY, ENUM, FUNCTION, MAP, RECORD }) {
      TYPES.add(new Completion(name, name + "()", name + "(|)", false));
    }
    // add functions (functions of the default namespace can also be called without prefix)
    for(final FuncDefinition fd : Functions.BUILT_IN.values()) {
      if(Functions.HIDDEN.contains(fd.name)) continue;
      final String prefixed = string(fd.name.prefixId());
      final String args = XQueryCode.SIGNATURES.get(prefixed).toString();
      final String value = fd.params.length > 0 ? "(|)" : "()";
      final boolean deflt = eq(fd.name.uri(), FN_URI);
      if(deflt) add(string(fd.name.local()), args, value, abbrs, names, false);
      add(prefixed, args, value, prefixedAbbrs, prefixedNames, deflt);
    }
    // add annotations (annotations of the XQuery namespace are specified without prefix)
    for(final Annotation ann : Annotation.values()) {
      final String params = ann.paramString, args = params.isEmpty() ? "" : '(' + params + ')';
      add(string(ann.name.prefixId(XQ_URI)), args, params.isEmpty() ? "" : "(|)",
        annAbbrs, annNames, false);
    }
    // add the documentation tags, which are followed by their description
    for(final byte[] tag : Inspect.DOC_TAGS) {
      final String name = string(tag);
      TAGS.add(new Completion(name, name, name + ' ', false));
    }
    TAGS.sort(Comparator.comparing(Completion::match));
    // add the variables of a catch clause
    for(final byte[] field : Records.ERROR_DETAILS.get().fields()) {
      CATCH_VARS.add(concat("$err:", field));
    }
    CATCH_VARS.add("$err:map");

    Collections.addAll(COMPLETIONS, TYPES, abbrs, names, prefixedAbbrs, prefixedNames);
    Collections.addAll(ANNOTATIONS, annAbbrs, annNames);
  }

  /** Code. */
  private final XQueryCode code;
  /** Text. */
  private final byte[] text;
  /** Start position of the completed string. */
  private final int pos;
  /** Syntax tree. */
  private final SyntaxTree tree;

  /**
   * Constructor.
   * @param code code
   * @param pos start position of the completed string
   */
  XQueryCompletions(final XQueryCode code, final int pos) {
    this.code = code;
    this.pos = pos;
    text = code.text;
    tree = code.tree;
  }

  /**
   * Returns the candidates.
   * @param mode mode at the position
   * @param modules resolver for imported modules (URI, optional location)
   * @param data opened database (can be {@code null})
   * @return candidates, ordered by relevance
   */
  ArrayList<ArrayList<Completion>> get(final int mode,
      final ModuleResolver modules, final Data data) {
    final int before = Syntax.prev(text, pos);
    // an at sign introduces a documentation tag; a comment has no other candidates
    if(mode == XQueryTokens.COMMENT) return before == '@' ? Syntax.single(TAGS) : new ArrayList<>();
    // a percent sign introduces an annotation
    if(before == '%') return ANNOTATIONS;
    if(mode == SyntaxMarkup.ETAG) return endTag();
    if(mode == SyntaxMarkup.TAG) return Syntax.single(SyntaxMarkup.tagCandidates(text, pos,
      names(SyntaxKind.DIR_ELEMENT), names(SyntaxKind.DIR_ATTRIBUTE)));
    // a question mark introduces the lookup of a map or array, or of a record field
    if(before == '?') {
      final ArrayList<ArrayList<Completion>> lists = Syntax.single(
        Syntax.candidates(names(SyntaxKind.RECORD_FIELD), ""));
      lists.add(Syntax.candidates(names(SyntaxKind.LOOKUP), ""));
      return lists;
    }
    // a sequence type follows the 'as' and 'instance of' keywords
    final SyntaxNode token = tree.before(pos);
    if(XQueryIndent.is(token, Keyword.AS, Keyword.OF)) {
      final ArrayList<ArrayList<Completion>> lists = Syntax.single(
        Syntax.candidates(names(SyntaxKind.TYPE_DECL, SyntaxKind.RECORD_DECL), ""));
      lists.add(TYPES);
      return lists;
    }
    // snippets adopt the namespace prefix of a library module
    final SyntaxNode module = tree.root.child(SyntaxKind.MODULE_DECL);
    final String prefix = module == null || module.name() == null ? "" :
      tree.name(module.name()) + ':';
    // a declaration is continued by the keywords of its syntax; a new name has no candidates
    final String keywords = keywords();
    if(keywords != null && !keywords.isEmpty())
      return Syntax.single(resolve(continuations(keywords + ' '), prefix));

    final ArrayList<Declaration> declarations = code.declarations();
    declarations.addAll(code.imported(modules));
    final SyntaxScope scope = new SyntaxScope(tree, pos);

    final ArrayList<ArrayList<Completion>> lists = new ArrayList<>();
    if(data != null) lists.add(steps(data, before == '@'));
    // an operand is followed by a keyword; an argument may start with its parameter name
    if(token != null && (token.kind == SyntaxKind.LPAREN || token.kind == SyntaxKind.COMMA)) {
      lists.add(arguments(scope, modules));
    } else {
      final ArrayList<Completion> followers = new ArrayList<>(FOLLOWERS);
      followers.removeIf(follower -> !follows(follower.match()));
      lists.add(followers);
    }
    lists.add(local(scope, XQueryCode.merge(declarations)));
    // a new declaration may be started
    if("".equals(keywords)) lists.add(resolve(DECLARATIONS, prefix));
    lists.add(resolve(SNIPPETS, prefix));
    lists.addAll(COMPLETIONS);
    lists.addAll(importable(modules));
    return lists;
  }

  /**
   * Returns the name of the innermost open element; the typed name of the end tag is ignored.
   * @return candidates
   */
  private ArrayList<ArrayList<Completion>> endTag() {
    final SyntaxTree prefix = QueryParser.parse(Arrays.copyOf(text, pos));
    final int offset = lastIndexOf(prefix.input, '<');
    SyntaxNode element = null;
    for(final SyntaxNode node : new SyntaxScope(prefix, offset).path) {
      if(node.kind == SyntaxKind.DIR_ELEMENT && node.start < offset && node.end > offset)
        element = node;
    }
    return element == null ? new ArrayList<>() :
      Syntax.single(Syntax.candidates(new TokenSet(prefix.text(element.child(0))), ""));
  }

  /**
   * Returns the names that continue a path in the opened database.
   * @param data opened database
   * @param attribute name is preceded by an at sign
   * @return candidates
   */
  private ArrayList<Completion> steps(final Data data, final boolean attribute) {
    final ArrayList<Completion> list = new ArrayList<>();
    final StringList names = new QuerySuggest(string(text, 0, pos), data).suggest();
    // the last string is the input to be completed
    names.pop();
    for(final String name : names) {
      list.add(Completion.get(attribute ? name.substring(1) : name));
    }
    return list;
  }

  /**
   * Returns the declarations of modules that have not been imported yet.
   * @param modules resolver for modules
   * @return candidates, closest modules first
   */
  private ArrayList<ArrayList<Completion>> importable(final ModuleResolver modules) {
    final ArrayList<ArrayList<Completion>> lists = new ArrayList<>();
    final IOFile file = modules.file();
    if(file == null) return lists;
    final IO base = code.base(file);

    // prefixes and URIs that are already in use
    final HashSet<String> prefixes = new HashSet<>(), uris = new HashSet<>();
    for(final Namespace ns : tree.namespaces()) {
      if(ns.prefix() != null) prefixes.add(ns.prefix());
      if(ns.imported() || ns.node().kind == SyntaxKind.MODULE_DECL) uris.add(ns.uri());
    }
    final ArrayList<Library> libraries = new ArrayList<>();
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
    libraries.sort(Comparator.comparingLong(library -> library.location.chars().
      filter(ch -> ch == '/').count()));

    for(final Library library : libraries) {
      final ModuleCache.Module module = library.module;
      final String prefix = module.prefix();
      final String imprt = XQueryImports.declaration(prefix, module.uri(), library.location);
      final String info = Text.MIDDOT + library.file.name() + Text.MIDDOT +
        BaseXLayout.reversePath(library.file);
      final ArrayList<Declaration> declarations = new ArrayList<>();
      for(final Declaration decl : module.declarations()) {
        if(!decl.hidden()) declarations.add(decl.named(prefix + ':', decl.local()));
      }
      final ArrayList<Completion> list = new ArrayList<>();
      for(final Declaration decl : XQueryCode.merge(declarations)) {
        list.add(completion(decl, info, imprt));
      }
      if(!list.isEmpty()) lists.add(list);
    }
    return lists;
  }

  /**
   * Returns the completion for a declaration.
   * @param decl declaration
   * @param info additional information to be displayed after the label
   * @param imprt required module import (can be {@code null})
   * @return candidate
   */
  private static Completion completion(final Declaration decl, final String info,
      final String imprt) {
    // the URI of an EQName is not matched
    final String name = decl.name();
    final String match = BRACED.matcher(name).replaceAll("").toLowerCase(Locale.ENGLISH);
    final Signature signature = decl.signature();
    final String args = signature == null ? "" : signature.toString();
    // the cursor is placed inside the parentheses if a function has parameters
    final String call = signature == null ? "" : signature.params().length > 0 ? "(|)" : "()";
    return new Completion(match, name + args, name + call, false, imprt, info);
  }

  /**
   * Returns the declarations of the module and the local variables that are in scope.
   * @param scope scope
   * @param declarations declarations of the module
   * @return candidates
   */
  private ArrayList<Completion> local(final SyntaxScope scope,
      final ArrayList<Declaration> declarations) {
    final ArrayList<Completion> list = new ArrayList<>();
    // variables are in scope in the whole module
    for(final Declaration decl : declarations) list.add(completion(decl, "", null));
    final TokenSet variables = new TokenSet();
    for(final SyntaxNode variable : scope.variables()) {
      if(variable.name() != null) variables.add(token('$' + tree.name(variable.name())));
    }
    for(final SyntaxNode node : scope.path) {
      if(node.kind == SyntaxKind.CATCH) CATCH_VARS.forEach(variables::add);
    }
    list.addAll(Syntax.candidates(variables, ""));
    return list;
  }

  /**
   * Returns the parameter names of the function whose argument list encloses the position.
   * @param scope scope
   * @param modules resolver for imported modules (URI, optional location)
   * @return candidates
   */
  private ArrayList<Completion> arguments(final SyntaxScope scope, final ModuleResolver modules) {
    final ArrayList<Completion> list = new ArrayList<>();
    // skip missing expressions and the completed string
    int p = scope.path.size() - 1;
    while(p > 0 && (scope.path.get(p).size() == 0 || scope.path.get(p).start >= pos)) p--;
    final SyntaxName called = tree.names().get(scope.path.get(p).function());
    if(called == null) return list;

    final Signature signature = code.signature(called, modules);
    if(signature != null) {
      for(final String param : signature.names()) {
        list.add(new Completion(param, param + " :=", param + " := ", false));
      }
    }
    return list;
  }

  /**
   * Returns the names of all nodes of the specified kinds.
   * @param kinds kinds
   * @return names
   */
  private TokenSet names(final SyntaxKind... kinds) {
    final TokenSet names = new TokenSet();
    names(tree.root, Set.of(kinds), names);
    return names;
  }

  /**
   * Collects the names of all nodes of the specified kinds.
   * @param node node
   * @param kinds kinds
   * @param names names
   */
  private void names(final SyntaxNode node, final Set<SyntaxKind> kinds, final TokenSet names) {
    final SyntaxNode name = kinds.contains(node.kind) ? node.name() : null;
    if(name != null && name.end > name.start) names.add(token(tree.name(name)));
    for(final SyntaxNode child : node.children) {
      if(child.size() != 0) names(child, kinds, names);
    }
  }

  /**
   * Returns the start of the declaration or query body that encloses the position.
   * @return offset
   */
  private int start() {
    int start = 0;
    for(final SyntaxNode child : tree.root.children) {
      if(child.kind == SyntaxKind.SEMICOLON && child.end <= pos) start = child.end;
    }
    return start;
  }

  /**
   * Checks if a keyword can follow the code in front of the position.
   * @param keyword one or more keywords
   * @return result of check
   */
  private boolean follows(final String keyword) {
    // the parser decides if a name is used as keyword
    final int start = start();
    final SyntaxScope scope = new SyntaxScope(QueryParser.parse(concat(substring(text, start, pos),
      token(keyword + ' '))), pos - start);
    return scope.node().keyword != null && scope.parent().kind != SyntaxKind.ERROR;
  }

  /**
   * Returns the keywords of an unfinished declaration.
   * @return keywords, an empty string if a declaration may start, or {@code null} if the position
   *   is preceded by other code
   */
  private String keywords() {
    final StringJoiner keywords = new StringJoiner(" ");
    final int start = start();
    for(final SyntaxNode child : tree.root.children) {
      if(child.start < start || child.start >= pos || child.end == child.start) continue;
      for(final SyntaxNode node : child.size() == 0 ? new SyntaxNode[] { child } : child.children) {
        if(node.start >= pos || node.end == node.start || node.kind == SyntaxKind.ANNOTATION ||
          node.is(Keyword.UPDATING)) continue;
        // a single keyword is parsed as name
        final String string = string(tree.text(node));
        if(node.size() != 0 || node.keyword == null && !Strings.eq(string, DECLARE, IMPORT,
          MODULE)) return null;
        keywords.add(string);
      }
    }
    return keywords.toString();
  }

  /**
   * Replaces the placeholders of the specified candidates with a namespace prefix.
   * @param candidates candidates
   * @param prefix namespace prefix
   * @return candidates
   */
  private static ArrayList<Completion> resolve(final ArrayList<Completion> candidates,
      final String prefix) {
    final ArrayList<Completion> list = new ArrayList<>(candidates.size());
    for(final Completion candidate : candidates) {
      final String label = candidate.label();
      list.add(label.contains(PLACEHOLDER) ? new Completion(candidate.match(),
        label.replace(PLACEHOLDER, prefix), candidate.value().replace(PLACEHOLDER, prefix),
        candidate.alias()) :
        candidate);
    }
    return list;
  }

  /**
   * Returns the snippets that continue a declaration, without the keywords that introduce it.
   * @param keywords keywords of the declaration, followed by a space
   * @return candidates
   */
  private static ArrayList<Completion> continuations(final String keywords) {
    final ArrayList<Completion> list = new ArrayList<>();
    for(final Completion snippet : DECLARATIONS) {
      final String value = snippet.value();
      if(snippet.alias() || !value.startsWith(keywords)) continue;
      // the candidate is matched by the keyword that follows
      final String string = value.substring(keywords.length());
      if(string.isEmpty() || !Character.isLetter(string.charAt(0))) continue;
      final int s = string.indexOf(' ');
      list.add(new Completion(s == -1 ? string : string.substring(0, s), string, string, false));
    }
    return list;
  }

  /**
   * Adds the completions for a built-in function or annotation.
   * @param name function or annotation name
   * @param args argument string to be appended to the label
   * @param value string to be appended to the inserted name
   * @param abbrs completions for the abbreviated name
   * @param names completions for the full name
   * @param alias prefixed name of a function that can also be called without prefix
   */
  private static void add(final String name, final String args, final String value,
      final ArrayList<Completion> abbrs, final ArrayList<Completion> names, final boolean alias) {
    final String label = name + args, insert = name + value;
    abbrs.add(new Completion(ABBR.matcher(name).replaceAll("$1").toLowerCase(Locale.ENGLISH),
      label, insert, alias));
    names.add(new Completion(name.toLowerCase(Locale.ENGLISH), label, insert, alias));
  }

  /**
   * Library module that can be imported.
   * @param module module
   * @param file file of the module
   * @param location location of the module
   */
  private record Library(ModuleCache.Module module, IOFile file, String location) { }
}
