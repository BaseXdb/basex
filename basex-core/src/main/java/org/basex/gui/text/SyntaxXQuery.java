package org.basex.gui.text;

import static org.basex.gui.GUIConstants.*;
import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import java.awt.*;
import java.io.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;

import org.basex.io.*;
import org.basex.query.ann.*;
import org.basex.query.func.*;
import org.basex.query.func.inspect.*;
import org.basex.query.parse.*;
import org.basex.query.util.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * This class defines syntax highlighting for XQuery files.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class SyntaxXQuery extends SyntaxMarkup {
  /** Reserved words and type names. */
  private static final HashSet<String> KEYWORDS = new HashSet<>();
  /** Maximum size of a text for which names are classified with the syntax tree. */
  private static final int MAXTREE = 1 << 21;
  /** Maximum length of a keyword. */
  private static final int MAXKEY = 64;

  /** Code completion snippets. */
  private static final ArrayList<Completion> SNIPPETS = new ArrayList<>();
  /** Code completions (types, functions), ordered by relevance. */
  private static final ArrayList<ArrayList<Completion>> COMPLETIONS = new ArrayList<>();
  /** Code completions (types). */
  private static final ArrayList<Completion> TYPES = new ArrayList<>();
  /** Code completions (annotations), ordered by relevance. */
  private static final ArrayList<ArrayList<Completion>> ANNOTATIONS = new ArrayList<>();
  /** Code completions (declarations that follow the {@code declare} keyword). */
  private static final ArrayList<Completion> PROLOG = new ArrayList<>();
  /** Code completions (declarations that follow the {@code declare default} keywords). */
  private static final ArrayList<Completion> DEFAULTS = new ArrayList<>();
  /** Code completions (start and snippets of prolog declarations). */
  private static final ArrayList<Completion> DECLARATIONS = new ArrayList<>();
  /** Code completions (keywords that follow an operand). */
  private static final ArrayList<Completion> FOLLOWERS = new ArrayList<>();
  /** Signatures of the built-in functions, with and without namespace prefix. */
  private static final HashMap<String, Signature> SIGNATURES = new HashMap<>();
  /** Declarations of imported modules, indexed by their paths. */
  private static final HashMap<String, Imported> MODULES = new HashMap<>();
  /** Names of the variables of a catch clause. */
  private static final TokenList CATCH_VARS = new TokenList();
  /** Code completions (documentation tags of a comment). */
  private static final ArrayList<Completion> TAGS = new ArrayList<>();
  /** Placeholder in a snippet for the namespace prefix of a library module. */
  private static final String PLACEHOLDER = "~";
  /** Pattern for abbreviating names: hyphens and colons separate the words of a name. */
  private static final Pattern ABBR = Pattern.compile("(:?.)[^-:]*-?");

  /** Prolog declaration for boundary whitespace. */
  private static final byte[] BOUNDARY = token("boundary-space");
  /** Clauses of a FLWOR expression (without {@code return}). */
  private static final Set<String> CLAUSES = Set.of(
    COUNT, FOR, GROUP, LET, ORDER, STABLE, WHERE, WINDOW);

  /** Line type: no clause. */
  private static final int NONE = 0;
  /** Line type: clause that is followed by further clauses. */
  private static final int CLAUSE = 1;
  /** Line type: last clause of a FLWOR expression ({@code return}). */
  private static final int FINAL = 2;
  /** Line type: branch of a switch expression whose result starts in the next line. */
  private static final int BRANCH = 3;
  /** Operators that are followed by an expression (no asterisk: '/*', 'xs:string*'). */
  private static final String OPERATORS = "=+-<>|!/";
  /** Operators that may start a line (no '<', '-', '/': constructors, numbers, paths). */
  private static final String LEADING = "=+|!";
  /** Operator keywords that follow an operand. */
  private static final HashSet<String> INFIX = new HashSet<>();
  /** Keywords that are followed by an expression. */
  private static final HashSet<String> DANGLING = new HashSet<>(Arrays.asList(
    AS, CASE, DEFAULT, ELSE, IN, OF, RETURN, SATISFIES, THEN, WHERE, WITH));
  static {
    // 'contains' and 'transform' are usually function names; every infix operator dangles
    for(final Keyword keyword : Keyword.values()) {
      if(keyword.precedence != 0 && keyword != Keyword.CONTAINS && keyword != Keyword.TRANSFORM)
        INFIX.add(keyword.string);
    }
    DANGLING.addAll(INFIX);
  }

  /** Mode: code. */
  private static final int CODE = MODES;
  /** Mode: double-quoted string. */
  private static final int STRING_D = MODES + 1;
  /** Mode: single-quoted string. */
  private static final int STRING_S = MODES + 2;
  /** Mode: string template ({@code `...`}). */
  private static final int TEMPLATE = MODES + 3;
  /** Mode: string constructor ({@code ``[...]``}). */
  private static final int CONSTRUCTOR = MODES + 4;
  /** Mode: comment (nesting is tracked by the mode stack). */
  private static final int COMMENT = MODES + 5;
  /** Mode: pragma. */
  private static final int PRAGMA = MODES + 6;
  /** Mode: URI of an EQName ({@code Q{...}}). */
  private static final int EQNAME = MODES + 7;

  /** Role of a name: decided by the characters that surround it. */
  private static final byte UNKNOWN = 0;
  /** Role of a name: keyword. */
  private static final byte KEYWORD = 1;
  /** Role of a name: name of a step, declaration, parameter or key. */
  private static final byte PLAIN = 2;

  // initialize keywords
  static {
    for(final Keyword keyword : Keyword.values()) KEYWORDS.add(keyword.string);
    for(final BasicType type : BasicType.values()) KEYWORDS.add(string(type.qname().prefixId()));
  }

  // initialize code completions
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
    for(final Kind kind : Kind.values()) TYPES.add(Completion.get(kind.toString(), false));
    for(final BasicType type : BasicType.values()) {
      TYPES.add(Completion.get(type.toString(), false));
    }
    // add types with a mandatory argument: the cursor is placed inside the parentheses
    for(final String name : new String[] { ARRAY, ENUM, FUNCTION, MAP, RECORD }) {
      TYPES.add(new Completion(name, name + "()", name + "(|)", false));
    }
    // add functions (functions of the default namespace can also be called without prefix)
    for(final FuncDefinition fd : Functions.BUILT_IN.values()) {
      if(Functions.HIDDEN.contains(fd.name)) continue;
      final String args = '(' + fd.paramString() + ')', value = fd.params.length > 0 ? "(|)" : "()";
      final boolean deflt = eq(fd.name.uri(), FN_URI);
      final String prefixed = string(fd.name.prefixId());
      final Signature signature = Signature.get(args);
      SIGNATURES.put(prefixed, signature);
      if(deflt) {
        final String local = string(fd.name.local());
        SIGNATURES.put(local, signature);
        add(local, args, value, abbrs, names, false);
      }
      add(prefixed, args, value, prefixedAbbrs, prefixedNames, deflt);
    }
    // add annotations (annotations of the XQuery namespace are specified without prefix)
    for(final Annotation ann : Annotation.values()) {
      final String params = ann.paramString, args = params.isEmpty() ? "" : '(' + params + ')';
      add(string(ann.name.prefixId(XQ_URI)), args, params.isEmpty() ? "" : "(|)",
        annAbbrs, annNames, false);
    }
    // add the declarations of a prolog, which continue the keywords that introduce them
    continuations(PROLOG, DECLARE + ' ');
    continuations(DEFAULTS, DECLARE + ' ' + DEFAULT + ' ');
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

  /** Highlighter of queries that are embedded in another text. */
  private final boolean embedded;
  /** Indicates if the last resolved name is a keyword. */
  private boolean nameKeyword;
  /** Role of the last resolved name. */
  private byte nameRole;
  /** Syntax tree of the last processed text (can be {@code null}). */
  private SyntaxTree tree;
  /** Start offsets of the names in the last processed text. */
  private final IntList starts = new IntList();
  /** Roles of the names. */
  private final ByteList roles = new ByteList();

  /**
   * Constructor.
   */
  SyntaxXQuery() {
    this(false);
  }

  /**
   * Constructor.
   * @param embedded highlighter of queries that are embedded in another text
   */
  SyntaxXQuery(final boolean embedded) {
    this.embedded = embedded;
  }

  @Override
  int initialMode() {
    return CODE;
  }

  @Override
  boolean code(final int mode) {
    // tags are code as well (see SyntaxMarkup)
    return mode == CODE || super.code(mode);
  }

  @Override
  boolean quoteEscape() {
    return true;
  }

  @Override
  boolean completable() {
    // names are completed in the tags of element constructors, tags in comments
    final int after = modeAfter();
    return modeBefore() == CODE && after == CODE || after == TAG || after == ETAG ||
      after == COMMENT;
  }

  @Override
  boolean completeStart(final int ch) {
    // variables, annotations and the lookups of maps and arrays
    return ch == '$' || ch == '%' || ch == '?' || super.completeStart(ch);
  }

  @Override
  Color color(final int mode) {
    return switch(mode) {
      case STRING_D, STRING_S, TEMPLATE, CONSTRUCTOR, EQNAME -> middleGray;
      case COMMENT, PRAGMA -> cyan;
      default -> super.color(mode);
    };
  }

  @Override
  Color mode(final byte[] text, final int pos, final int end, final int ch, final int mode) {
    return switch(mode) {
      case CODE -> code(text, pos, ch);
      case COMMENT -> {
        // comments nest: an inner comment pushes the outer one onto the mode stack
        if(ch == '(' && cp(text, pos + 1) == ':') enter(COMMENT, 1);
        else if(ch == ':' && cp(text, pos + 1) == ')') close(1);
        yield cyan;
      }
      case PRAGMA -> {
        close(text, pos, "#)");
        yield cyan;
      }
      case EQNAME -> {
        if(reference(text, pos)) yield purple;
        if(ch == '}') close(0);
        yield middleGray;
      }
      case STRING_D, STRING_S -> {
        if(reference(text, pos)) yield purple;
        final int quote = mode == STRING_D ? '"' : '\'';
        if(ch == quote) {
          // doubled quotes are escaped
          if(cp(text, pos + 1) == quote) state[SKIP] = 1;
          else close(0);
        }
        yield middleGray;
      }
      case TEMPLATE -> {
        if(ch == '`') {
          if(cp(text, pos + 1) == '`') state[SKIP] = 1;
          else close(0);
        } else if(enclosed(text, pos, TEMPLATE)) {
          yield plain;
        }
        yield middleGray;
      }
      case CONSTRUCTOR -> {
        if(ch == ']' && startsWith(text, pos, "]``")) close(2);
        else if(ch == '`' && cp(text, pos + 1) == '{') enter(CODE, 1);
        yield middleGray;
      }
      default -> super.mode(text, pos, end, ch, mode);
    };
  }

  /**
   * Determines the color of a character in code.
   * @param text text
   * @param pos position
   * @param ch current character
   * @return color
   */
  private Color code(final byte[] text, final int pos, final int ch) {
    if(ch == '(') {
      final int next = cp(text, pos + 1);
      // a pragma is followed by whitespace: '(#name' is a parenthesized QName literal
      if(next == ':' || next == '#' && ws(cp(text, pos + 2))) {
        enter(next == ':' ? COMMENT : PRAGMA, 1);
        return cyan;
      }
      return plain;
    }
    if(ch == '"' || ch == '\'') {
      enter(ch == '"' ? STRING_D : STRING_S, 0);
      return middleGray;
    }
    if(ch == '`') {
      final boolean constr = startsWith(text, pos, "``[");
      enter(constr ? CONSTRUCTOR : TEMPLATE, constr ? 2 : 0);
      return middleGray;
    }
    // URI of an EQName: must not be parsed as code
    if(ch == 'Q' && cp(text, pos + 1) == '{') {
      enter(EQNAME, 1);
      return middleGray;
    }
    if(ch == '<') return open(text, pos);
    if(ch == '{') {
      enter(CODE, 0);
      return plain;
    }
    if(ch == '}') {
      close(0);
      return plain;
    }
    // a variable name may be separated from its '$' by whitespace ('$ x'); comments are ignored
    if(ch == '$' && XMLToken.isNCStartChar(cp(text, skipWs(text, pos + 1)))) return green;
    if(ch == '%' && XMLToken.isNCStartChar(cp(text, pos + 1))) return blue;

    if(name(text, pos)) {
      final int prev = nameStart > 0 ? text[nameStart - 1] : 0;
      if(cp(text, skipWsBack(text, nameStart)) == '$') return green;
      // a name glued to a preceding digit is the tail of a numeric literal: '10_000', '1e5', '0xF'
      if(digit(prev)) return purple;
      return prev == '%' || nameRole == KEYWORD || nameRole == UNKNOWN && nameKeyword ? blue :
        plain;
    }
    // numeric literals (a dot is only a decimal point if it is not part of a name)
    return digit(ch) || ch == '.' && (digit(cp(text, pos + 1)) || digit(prev(text, pos))) ?
      purple : plain;
  }

  @Override
  boolean element(final byte[] text, final int pos) {
    return state[MODE] == CONTENT || !operand(text, pos);
  }

  @Override
  boolean enclosed(final byte[] text, final int pos, final int mode) {
    final int ch = cp(text, pos);
    if(ch != '{' && ch != '}') return false;
    // doubled curly braces are escaped
    if(cp(text, pos + 1) == ch) {
      state[SKIP] = 1;
      return false;
    }
    if(ch == '}') return false;
    enter(CODE, 0);
    return true;
  }

  @Override
  void classify(final byte[] text, final int start, final int end) {
    nameKeyword = keyword(text, start, end);
    nameRole = role(text, start);
  }

  @Override
  boolean operandName(final byte[] text, final int pos) {
    // numbers, variables and user-defined names end an operand; keywords do not
    if(!name(text, pos)) return true;
    if(nameStart > 0 && text[nameStart - 1] == '$') return true;
    return !nameKeyword;
  }

  /**
   * Checks if the specified name is highlighted as a keyword.
   * @param text text
   * @param start start of the name
   * @param end end of the name
   * @return result of check
   */
  private static boolean keyword(final byte[] text, final int start, final int end) {
    if(end - start > MAXKEY) return false;
    String name = string(text, start, end - start);
    int first = start;

    // an EQName is resolved via its braced URI; a lexical prefix is ignored (XQuery 4.0, 'EQName')
    final int brace = braced(text, start);
    if(brace != -1) {
      final byte[] prefix = NSGlobal.prefix(substring(text, brace + 1, start - 1));
      if(prefix.length == 0) return false;
      final int colon = name.indexOf(':');
      name = string(prefix) + ':' + (colon == -1 ? name : name.substring(colon + 1));
      first = brace - 1;
    }

    // built-in functions are only highlighted if they are called: 'count(1)', 'count#1', 'a::b'
    final int next = skipWs(text, end);
    final int nc = cp(text, next);
    if(nc == '(' || nc == '#' || nc == ':' && cp(text, next + 1) == ':')
      return KEYWORDS.contains(name) || SIGNATURES.containsKey(name);

    // reserved words are no keywords in name tests: '//name', '@id', 'child::text', '$map?key'
    final int prev = skipWsBack(text, first), pc = cp(text, prev);
    // a lookup is glued to its name; a detached question mark is an occurrence indicator
    final boolean step = pc == '/' || pc == '@' || pc == '?' && prev + 1 == first ||
      pc == ':' && cp(text, back(text, prev)) == ':';
    return !step && KEYWORDS.contains(name);
  }

  /**
   * Returns the opening brace of the braced URI that precedes an EQName.
   * @param text text
   * @param start start of the name
   * @return position, or {@code -1} if the name has no braced URI
   */
  private static int braced(final byte[] text, final int start) {
    if(start < 3 || text[start - 1] != '}') return -1;
    // a braced URI contains no braces
    for(int p = start - 2; p > 0; p--) {
      if(text[p] == '}') return -1;
      if(text[p] == '{') return text[p - 1] == 'Q' ? p : -1;
    }
    return -1;
  }

  @Override
  boolean hasDeclarations() {
    return true;
  }

  // SYNTAX TREE ==================================================================================

  /**
   * Returns the syntax tree of a text.
   * @param text text
   * @return syntax tree
   */
  private SyntaxTree tree(final byte[] text) {
    if(tree == null || tree.input != text) {
      tree = QueryParser.parse(text);
      starts.reset();
      roles.reset();
      roles(tree.root);
    }
    return tree;
  }

  /**
   * Returns the role of a name.
   * @param text text
   * @param start start of the name
   * @return role
   */
  private byte role(final byte[] text, final int start) {
    if(embedded || text.length > MAXTREE) return UNKNOWN;
    tree(text);
    final int n = starts.sortedIndexOf(start);
    return n < 0 ? UNKNOWN : roles.get(n);
  }

  /**
   * Collects the roles of the names of a node.
   * @param node node
   */
  private void roles(final SyntaxNode node) {
    for(final SyntaxNode child : node.children) {
      if(child.size() != 0) {
        roles(child);
      } else if(child.keyword != null || child.kind.eqName()) {
        starts.add(tree.start(child));
        roles.add(child.keyword != null ? KEYWORD : switch(node.kind) {
          case PATH, STEP, LOOKUP, METHOD_CALL, RECORD_FIELD, MODULE_DECL, MODULE_IMPORT,
            NAMESPACE_DECL -> PLAIN;
          case FUNCTION_DECL, RECORD_DECL, TYPE_DECL, KEYWORD_ARGUMENT ->
            child == node.name() ? PLAIN : UNKNOWN;
          default -> UNKNOWN;
        });
      }
    }
  }

  /**
   * Returns the text of a name, without the braced URI.
   * @param name name
   * @return text
   */
  private String text(final SyntaxNode name) {
    final int start = tree.start(name);
    return string(tree.input, start, name.end - start);
  }

  /**
   * Checks if a name refers to a function.
   * @param name name
   * @param parent parent node
   * @return result of check
   */
  private static boolean call(final SyntaxNode name, final SyntaxNode parent) {
    return switch(parent.kind) {
      case FUNCTION_CALL, FUNCTION_REF, ARROW, MAPPING -> name == parent.child(0);
      case RECORD_EXTENDS -> name == parent.name();
      default -> false;
    };
  }

  // DECLARATIONS =================================================================================

  @Override
  ArrayList<Declaration> declarations(final byte[] text) {
    final ArrayList<Declaration> declarations = new ArrayList<>();
    int line = 1, pos = 0;
    for(final SyntaxNode node : tree(text).root.children) {
      final boolean variable = node.kind == SyntaxKind.VAR_DECL;
      if(!variable && node.kind != SyntaxKind.FUNCTION_DECL && node.kind != SyntaxKind.RECORD_DECL)
        continue;
      final SyntaxNode name = (variable ? node.child(SyntaxKind.VARIABLE) : node).name();
      if(name == null) continue;

      final int start = tree.start(name);
      for(; pos < start; pos++) {
        if(text[pos] == '\n') line++;
      }
      declarations.add(new Declaration((variable ? "$" : "") + text(name),
        variable ? "" : args(node), start, line));
    }
    return declarations;
  }

  /**
   * Returns the parameter names of a function or record declaration.
   * @param node function or record declaration
   * @return argument string
   */
  private String args(final SyntaxNode node) {
    final StringList params = new StringList();
    final BoolList optional = new BoolList();
    final SyntaxNode list = node.kind == SyntaxKind.RECORD_DECL ? node :
      node.child(SyntaxKind.PARAMETERS);
    for(final SyntaxNode param : list.children) {
      // fixed fields are no parameters
      final SyntaxNode name = switch(param.kind) {
        case PARAMETER -> param.child(SyntaxKind.VARIABLE).name();
        case RECORD_FIELD -> param.has(Keyword.FIXED) ? null : param.name();
        default -> null;
      };
      if(name != null) {
        params.add(text(name));
        optional.add(param.child(SyntaxKind.ASSIGN) != null);
      }
    }
    return Signature.args(params, optional);
  }

  @Override
  ArrayList<Declaration> imported(final byte[] text,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    final ArrayList<Declaration> list = new ArrayList<>();
    for(final ModuleImport imprt : imports(text)) {
      final String prefix = imprt.prefix + ':';
      for(final IOFile file : modules.apply(imprt.uri, imprt.location)) {
        for(final Declaration declaration : module(file)) {
          final String local = declaration.local(), name = local.startsWith("$") ?
            '$' + prefix + local.substring(1) : prefix + local;
          list.add(new Declaration(name, declaration.args(), -1, declaration.line()));
        }
      }
    }
    return list;
  }

  /**
   * Returns the imports of modules with a prefix.
   * @param text text
   * @return imports
   */
  private ArrayList<ModuleImport> imports(final byte[] text) {
    final ArrayList<ModuleImport> list = new ArrayList<>();
    for(final SyntaxNode node : tree(text).root.children) {
      if(node.kind != SyntaxKind.MODULE_IMPORT || node.name() == null) continue;
      final StringList strings = new StringList();
      for(final SyntaxNode child : node.children) {
        if(child.kind == SyntaxKind.STRING) strings.add(tree.string(child));
      }
      if(!strings.isEmpty()) list.add(new ModuleImport(text(node.name()), strings.get(0),
        strings.size() > 1 ? strings.get(1) : null));
    }
    return list;
  }

  // COMPLETIONS ==================================================================================

  @Override
  ArrayList<ArrayList<Completion>> completions(final byte[] text, final int pos,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    // the mode of a tag is entered by its angle bracket
    scan(text, cp(text, pos) == '<' ? pos + 1 : pos);
    final int mode = state[MODE], before = prev(text, pos);
    // an at sign introduces a documentation tag; a comment has no other candidates
    if(mode == COMMENT) return before == '@' ? single(TAGS) : new ArrayList<>();
    // a percent sign introduces an annotation
    if(before == '%') return ANNOTATIONS;

    // an end tag is closed by the name of the innermost open element; its typed name is ignored
    if(mode == ETAG) {
      final SyntaxTree prefix = QueryParser.parse(Arrays.copyOf(text, pos));
      final int offset = Token.lastIndexOf(prefix.input, '<');
      SyntaxNode element = null;
      for(final SyntaxNode node : new SyntaxScope(prefix, offset).path) {
        if(node.kind == SyntaxKind.DIR_ELEMENT && node.start < offset && node.end > offset)
          element = node;
      }
      return element == null ? new ArrayList<>() :
        single(candidates(new TokenSet(prefix.text(element.child(0))), ""));
    }
    final SyntaxNode root = tree(text).root;
    final Names nms = new Names();
    collect(root, nms);
    if(mode == TAG) return single(tagCandidates(text, pos, nms.elements, nms.attributes));
    // a question mark introduces the lookup of a map or array, or of a record field
    if(before == '?') {
      final ArrayList<ArrayList<Completion>> lists = single(candidates(nms.fields, ""));
      lists.add(candidates(nms.lookups, ""));
      return lists;
    }
    // a sequence type follows the 'as' and 'instance of' keywords
    if(Strings.eq(endName(text, pos), AS, OF)) {
      final ArrayList<ArrayList<Completion>> lists = single(candidates(nms.types, ""));
      lists.add(TYPES);
      return lists;
    }
    // snippets adopt the namespace prefix of a library module
    final SyntaxNode module = root.child(SyntaxKind.MODULE_DECL);
    final String prefix = module == null || module.name() == null ? "" : text(module.name()) + ':';
    // a declaration is continued by the keywords of its syntax
    final String declaration = declKeyword(root, pos);
    if(DECLARE.equals(declaration)) return single(resolve(PROLOG, prefix));
    if(DEFAULT.equals(declaration)) return single(resolve(DEFAULTS, prefix));
    // the name of a new declaration has no candidates
    if(Strings.eq(declaration, FUNCTION, VARIABLE)) return new ArrayList<>();

    final ArrayList<Declaration> declarations = declarations(text);
    declarations.addAll(imported(text, modules));
    final ArrayList<Declaration> merged = merge(declarations);
    final ArrayList<Completion> local = new ArrayList<>();
    for(final Declaration decl : merged) {
      // functions are completed with their parameters; variables are in scope in the whole module
      final String name = decl.name();
      if(name.indexOf('$') != -1) {
        local.add(Completion.get(name, false));
      } else {
        // the cursor is placed inside the parentheses if the function has parameters
        final String args = decl.args();
        local.add(new Completion(name.toLowerCase(Locale.ENGLISH), name + args,
          name + (args.length() > 2 ? "(|)" : "()"), false));
      }
    }
    final SyntaxScope scope = new SyntaxScope(tree, pos);
    final TokenSet variables = new TokenSet();
    for(final SyntaxNode variable : scope.variables()) {
      if(variable.name() != null) variables.add(token('$' + text(variable.name())));
    }
    for(final SyntaxNode node : scope.path) {
      if(node.kind == SyntaxKind.CATCH) CATCH_VARS.forEach(variables::add);
    }
    local.addAll(candidates(variables, ""));

    final ArrayList<ArrayList<Completion>> lists = new ArrayList<>();
    // an operand is followed by a keyword; an argument may start with its parameter name
    final int ch = cp(text, skipWsBack(text, pos));
    if(operand(text, pos)) lists.add(FOLLOWERS);
    else if(ch == '(' || ch == ',') lists.add(arguments(scope, pos, merged));
    lists.add(local);
    // a new declaration may be started
    if("".equals(declaration)) lists.add(resolve(DECLARATIONS, prefix));
    lists.add(resolve(SNIPPETS, prefix));
    lists.addAll(COMPLETIONS);
    return lists;
  }

  /**
   * Collects the names that are proposed by a code completion.
   * @param node node
   * @param nms names
   */
  private void collect(final SyntaxNode node, final Names nms) {
    final TokenSet set = switch(node.kind) {
      case DIR_ELEMENT -> nms.elements;
      case DIR_ATTRIBUTE -> nms.attributes;
      case LOOKUP -> nms.lookups;
      case RECORD_FIELD -> nms.fields;
      case TYPE_DECL, RECORD_DECL -> nms.types;
      default -> null;
    };
    final SyntaxNode name = set == null ? null : node.name();
    if(name != null && name.end > name.start) set.add(token(text(name)));
    for(final SyntaxNode child : node.children) {
      if(child.size() != 0) collect(child, nms);
    }
  }

  /**
   * Returns the last keyword of an incomplete declaration.
   * @param root root node
   * @param pos position
   * @return {@code declare}, {@code default}, {@code function} or {@code variable}; an empty string
   *   if a declaration may start; {@code null} otherwise
   */
  private String declKeyword(final SyntaxNode root, final int pos) {
    // node between the last semicolon and the position
    SyntaxNode node = null;
    final int rs = root.size();
    for(int r = 0; r < rs && root.child(r).start < pos; r++) {
      final SyntaxNode child = root.child(r);
      if(child.kind == SyntaxKind.SEMICOLON) {
        node = null;
      } else if(child.end > child.start) {
        if(node != null) return null;
        node = child;
      }
    }
    if(node == null) return "";
    // a single keyword is parsed as name, or skipped in a library module
    if(node.kind == SyntaxKind.ERROR && node.size() == 1) node = node.child(0);
    if(node.size() == 0) {
      return node.kind == SyntaxKind.NAME && DECLARE.equals(text(node)) ? DECLARE : null;
    }
    if(!node.child(0).is(Keyword.DECLARE)) return null;
    String last = DECLARE;
    final int ns = node.size();
    for(int n = 1; n < ns && node.child(n).start < pos; n++) {
      final SyntaxNode child = node.child(n);
      if(child.end == child.start || child.kind == SyntaxKind.ANNOTATION ||
          child.is(Keyword.UPDATING)) continue;
      if(!DECLARE.equals(last) || !child.is(Keyword.DEFAULT) && !child.is(Keyword.FUNCTION) &&
          !child.is(Keyword.VARIABLE)) return null;
      last = child.keyword.string;
    }
    return last;
  }

  @Override
  Signature signature(final String name) {
    return SIGNATURES.get(name);
  }

  // DEFINITIONS ==================================================================================

  @Override
  Definition definition(final byte[] text, final int pos) {
    // name at the specified position, or ending at this position
    tree(text);
    SyntaxScope scope = scope(pos);
    if(scope == null) scope = scope(pos - 1);
    if(scope == null) return null;

    final SyntaxNode node = scope.node(), parent = scope.parent();
    final int s = tree.start(node), e = node.end;
    final boolean binding = parent.kind == SyntaxKind.VARIABLE,
        variable = binding || parent.kind == SyntaxKind.VAR_REF;
    final String word = text(node), name = variable ? '$' + word : word;
    // declarations and bindings have no definition
    if(binding || !variable && !call(node, parent)) return new Definition(null, name, -1, s, e);

    final String uri = scope.uri(node, !variable), local = word.substring(word.indexOf(':') + 1);
    if(variable) {
      // the closest preceding binding of a local variable
      for(final SyntaxNode var : scope.variables().reversed()) {
        if(matches(var.name(), local, uri, false)) {
          return new Definition(null, name, tree.start(var.name()), s, e);
        }
      }
    }
    // declarations of the module
    final int found = variable ? varPos(local, uri) : funcPos(local, uri, arity(parent),
      word.equals(local) && SIGNATURES.containsKey(word));
    if(found != -1) return new Definition(null, name, found, s, e);

    // declarations of an imported module
    for(final ModuleImport imprt : imports(text)) {
      if(imprt.uri.equals(uri) && imprt.location != null) {
        return new Definition(imprt.location, variable ? '$' + local : local, -1, s, e);
      }
    }
    return new Definition(null, name, -1, s, e);
  }

  /**
   * Checks if a name has the specified local name and namespace URI.
   * @param name name (can be {@code null})
   * @param local local name
   * @param uri namespace URI
   * @param function function name
   * @return result of check
   */
  private boolean matches(final SyntaxNode name, final String local, final String uri,
      final boolean function) {
    if(name == null) return false;
    final String string = text(name);
    return string.substring(string.indexOf(':') + 1).equals(local) &&
      new SyntaxScope(tree, name.start).uri(name, function).equals(uri);
  }

  /**
   * Returns the position of a declared variable.
   * @param local local name
   * @param uri namespace URI
   * @return position, or {@code -1} if it is not declared
   */
  private int varPos(final String local, final String uri) {
    for(final SyntaxNode node : tree.root.children) {
      final SyntaxNode var = node.kind == SyntaxKind.VAR_DECL ?
        node.child(SyntaxKind.VARIABLE) : null;
      if(var != null && matches(var.name(), local, uri, false)) return tree.start(var.name());
    }
    return -1;
  }

  /**
   * Returns the position of a declared function or record.
   * @param local local name
   * @param uri namespace URI
   * @param arity number of arguments
   * @param builtIn indicates if a built-in function has the same name
   * @return position, or {@code -1} if it is not declared
   */
  private int funcPos(final String local, final String uri, final int arity,
      final boolean builtIn) {
    // functions with a matching number of parameters are preferred, unfinished ones are avoided
    SyntaxNode found = null, unfinished = null;
    for(final SyntaxNode node : tree.root.children) {
      final boolean record = node.kind == SyntaxKind.RECORD_DECL;
      if(!record && node.kind != SyntaxKind.FUNCTION_DECL ||
          !matches(node.name(), local, uri, true)) continue;
      final SyntaxNode body = node.child(SyntaxKind.ENCLOSED);
      if(record || body != null && body.size() != 0 || node.child(SyntaxKind.EXTERNAL) != null) {
        if(Signature.get(args(node)).accepts(arity)) return tree.start(node.name());
        if(found == null) found = node;
      } else if(unfinished == null) {
        unfinished = node;
      }
    }
    if(found == null) found = unfinished;
    return found == null || builtIn ? -1 : tree.start(found.name());
  }

  /**
   * Returns the scope of a name.
   * @param pos position
   * @return scope (can be {@code null})
   */
  private SyntaxScope scope(final int pos) {
    final SyntaxScope scope = new SyntaxScope(tree, pos);
    final SyntaxNode node = scope.node();
    return pos >= 0 && scope.parent() != null && pos < node.end &&
      pos >= tree.start(node) && node.kind.eqName() ? scope : null;
  }

  /**
   * Returns the number of arguments of a function call or reference.
   * @param call function call or reference
   * @return number of arguments, or {@code -1} if it is unknown
   */
  private int arity(final SyntaxNode call) {
    if(call.kind == SyntaxKind.FUNCTION_REF) return toInt(tree.text(call.last()));
    if(call.kind == SyntaxKind.RECORD_EXTENDS) return -1;
    // arguments are separated by commas; the arrow operator supplies the first one
    int arity = call.kind == SyntaxKind.FUNCTION_CALL ? 0 : 1;
    final int cs = call.size();
    for(int c = 1; c < cs; c++) {
      final SyntaxKind kind = call.child(c).kind;
      if(kind != SyntaxKind.LPAREN && kind != SyntaxKind.RPAREN && kind != SyntaxKind.COMMA)
        arity++;
    }
    return arity;
  }

  @Override
  String outline(final byte[] text, final Definition definition,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    final String name = definition.name();
    if(!name.startsWith("$")) {
      // functions are outlined if they are called or referenced, even if they are built-in
      tree(text);
      final SyntaxScope scope = scope(definition.start());
      if(scope == null || !call(scope.node(), scope.parent())) return null;
      final String called = text(scope.node());
      final Signature signature = signature(text, called, modules);
      return signature != null ? called + signature.args() : null;
    }
    final String location = definition.location();
    if(location == null) return definition.found() ? outline(text, definition.pos()) : null;

    // variable of an imported module
    for(final IOFile file : modules.apply(null, location)) {
      for(final Declaration declaration : module(file)) {
        if(declaration.local().equals(name)) {
          try {
            return new SyntaxXQuery().outline(file.read(), declaration.pos());
          } catch(final IOException ex) {
            Util.debug(ex);
          }
        }
      }
    }
    return null;
  }

  /**
   * Returns the binding of the variable whose name starts at the specified position.
   * @param text text
   * @param pos position of the variable name
   * @return binding, or {@code null} if it cannot be determined
   */
  String outline(final byte[] text, final int pos) {
    tree(text);
    final SyntaxScope scope = scope(pos);
    if(scope == null) return null;
    final SyntaxNode variable = scope.parent();
    if(variable.kind != SyntaxKind.VARIABLE && variable.kind != SyntaxKind.VAR_REF) return null;
    // a clause starts with its keyword, a declaration or parameter with the variable
    final int dollar = variable.start;
    final String keyword = endName(text, dollar);
    final int start = keyword.isEmpty() || VARIABLE.equals(keyword) ? dollar :
      skipWsBack(text, dollar) + 1 - keyword.length();
    // the types of a typeswitch case are no part of the variable
    final SyntaxNode cs = scope.path.get(scope.path.size() - 3);
    int end = variable.end;
    if(cs.kind == SyntaxKind.TYPESWITCH_CASE && variable.kind == SyntaxKind.VARIABLE) {
      for(int c = 0; c < cs.size() && !cs.child(c).is(Keyword.RETURN); c++) end = cs.child(c).end;
    }
    return string(normalize(subtoken(text, start, end)));
  }

  /**
   * Returns the declarations of a module file, which are cached until the file is changed.
   * @param file module file
   * @return declarations
   */
  private static ArrayList<Declaration> module(final IOFile file) {
    final String path = file.path();
    final long time = file.timeStamp();
    final Imported cached = MODULES.get(path);
    if(cached != null && cached.time() == time) return cached.declarations();

    ArrayList<Declaration> declarations;
    try {
      declarations = new SyntaxXQuery().declarations(file.read());
    } catch(final IOException ex) {
      Util.debug(ex);
      declarations = new ArrayList<>();
    }
    MODULES.put(path, new Imported(time, declarations));
    return declarations;
  }

  /**
   * Returns the parameter names of the function whose argument list encloses the specified
   * position.
   * @param scope scope
   * @param pos start of the completed string
   * @param declarations declarations of the module
   * @return candidates
   */
  private ArrayList<Completion> arguments(final SyntaxScope scope, final int pos,
      final ArrayList<Declaration> declarations) {
    final ArrayList<Completion> list = new ArrayList<>();
    // skip missing expressions and the completed string
    int p = scope.path.size() - 1;
    while(p > 0 && (scope.path.get(p).size() == 0 || scope.path.get(p).start >= pos)) p--;
    final SyntaxNode call = scope.path.get(p), called = call.name();
    if(called == null || !call(called, call)) return list;

    // built-in functions take precedence, as in the signature popup
    final String name = text(called);
    Signature signature = signature(name);
    if(signature == null) signature = signature(declarations, name);
    if(signature != null) {
      for(int s = 0; s < signature.params(); s++) {
        final String param = signature.name(s);
        list.add(new Completion(param, param + " :=", param + " := ", false));
      }
    }
    return list;
  }

  /**
   * Import of a module.
   * @param prefix namespace prefix
   * @param uri module URI
   * @param location location (can be {@code null})
   */
  private record ModuleImport(String prefix, String uri, String location) { }

  /**
   * Adds the snippets that continue a declaration, without the keywords that introduce it.
   * @param list list to be filled
   * @param keywords keywords of the declaration, followed by a space
   */
  private static void continuations(final ArrayList<Completion> list, final String keywords) {
    for(final Completion snippet : DECLARATIONS) {
      final String value = snippet.value();
      // the keywords themselves continue no declaration
      if(!snippet.alias() && value.length() > keywords.length() && value.startsWith(keywords)) {
        // the candidate is matched by the keyword that follows
        final String string = value.substring(keywords.length());
        final int s = string.indexOf(' ');
        list.add(new Completion(s == -1 ? string : string.substring(0, s), string, string, false));
      }
    }
  }

  /**
   * Returns the name that ends before the specified position.
   * @param text text
   * @param pos position
   * @return name (empty string if the position is preceded by no name)
   */
  private static String endName(final byte[] text, final int pos) {
    final int p = skipWsBack(text, pos);
    if(p < 0) return "";
    final int end = p + cl(text, p), start = nameStart(text, end);
    // a name that is preceded by a dollar sign is a variable
    return start == end || prev(text, start) == '$' ? "" : string(text, start, end - start);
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

  @Override
  public byte[] commentOpen() {
    return XMLToken.XQCOMM_O;
  }

  @Override
  public byte[] commentEnd() {
    return XMLToken.XQCOMM_C;
  }

  @Override
  Indent indent(final byte[] text, final int pos, final int last, final int start,
      final int mode, final int newlines, final Indent previous) {
    // the attributes of a tag are indented, as in XML
    if(tag()) return super.indent(text, pos, last, start, mode, newlines, previous);

    final boolean code = mode == CODE;
    final String name = startName(text, pos);
    final int type = RETURN.equals(name) ? FINAL : clause(text, pos, name) ? CLAUSE : NONE;
    final int ref = previous.reference(), branches = previous.branches();
    // the commas of a clause separate its own operands, not the operands of an enclosing list
    final boolean separates = type != CLAUSE;
    // the branches of a switch expression are indented alike, their results by one more level
    if(Strings.eq(name, CASE, DEFAULT)) {
      final int header = header(text, last, previous);
      final int level = header != -1 ? header : branches;
      if(level != -1) {
        final boolean result = lineKeywords(text, pos).contains(RETURN);
        return new Indent(level, level, result ? NONE : BRANCH, true, level);
      }
    }
    if(type == FINAL && previous.type() == BRANCH)
      return indent(branches + 1, branches + 1, FINAL, true, previous);
    // a conditional branch is aligned with a preceding branch or condition that starts a line
    // (or closes its operand); otherwise, it continues the preceding line, unless that line
    // continues a branch
    if(newlines == 1 && Strings.eq(name, THEN, ELSE)) {
      final String first = startName(text, start);
      final boolean aligned = IF.equals(first) && ELSE.equals(name) ||
        Strings.eq(first, THEN, ELSE) || CLOSING.indexOf(cp(text, start)) != -1;
      final int extra = previous.extra();
      return indent(aligned ? extra : extra > ref ? ref : ref + 1, ref, previous.type(), separates,
        previous);
    }
    // the operands of a logical expression that starts in the first line of a bracket are aligned
    if(code && newlines == 1 && start != -1 && previous.extra() <= ref &&
        Strings.eq(endName(text, last), AND, OR)) {
      final int before = skipWsBack(text, start);
      if(OPENING.indexOf(cp(text, before)) != -1 ||
          Strings.eq(endName(text, before + 1), AND, OR))
        return indent(previous.extra(), ref, previous.type(), separates, previous);
    }
    // a clause continuation opens a new baseline; a non-clause continuation is transparent and
    // preserves the clause context, so that a following clause stays aligned with the continued one
    if(continued(text, pos, name, last, start, code, newlines)) return type != NONE ?
      indent(ref + 1, ref + 1, type, separates, previous) :
      indent(ref + 1, ref, previous.type(), separates, previous);
    // consecutive clauses are indented alike
    if(type != NONE && previous.type() == CLAUSE)
      return indent(ref, ref, type, separates, previous);
    // further operands of a clause are indented; the clause remains the reference
    if(code && prev(text, last) == ',' && previous.type() == CLAUSE)
      return indent(ref + 1, ref, CLAUSE, false, previous);
    return indent(0, 0, type, separates, previous);
  }

  /**
   * Checks if a line starts with a clause that is followed by further clauses.
   * @param text text
   * @param pos start of the line
   * @param name name at the start of the line
   * @return result of check
   */
  private boolean clause(final byte[] text, final int pos, final String name) {
    if(!CLAUSES.contains(name)) return false;
    // names of record fields, functions, steps and map keys
    final int p = skipWs(text, pos + name.length()), ch = cp(text, p);
    if(":,)=/[?".indexOf(ch) != -1 || ch == '(' && !WHERE.equals(name) ||
        AS.equals(startName(text, p))) return false;
    // a FLWOR expression that ends in the same line (each 'for' and 'let' has its 'return')
    if(!Strings.eq(name, FOR, LET)) return true;
    int open = 0;
    for(final String keyword : lineKeywords(text, pos)) {
      if(Strings.eq(keyword, FOR, LET)) open++;
      else if(RETURN.equals(keyword)) open--;
    }
    return open > 0;
  }

  /**
   * Creates an indentation; the branches of a switch expression end with a lower indentation.
   * @param extra additional levels this line is indented by
   * @param reference additional levels of the expression this line belongs to
   * @param type type of the line
   * @param separates separators of the line separate the operands of the enclosing list
   * @param previous indentation of the previous line
   * @return indentation
   */
  private static Indent indent(final int extra, final int reference, final int type,
      final boolean separates, final Indent previous) {
    final int branches = previous.branches();
    return new Indent(extra, reference, type, separates, extra > branches ? branches : -1);
  }

  /**
   * Checks if a line continues the expression of the previous one.
   * @param text text
   * @param pos start of the line
   * @param name name at the start of the line
   * @param last position after the last character of the previous line
   * @param start position of the first character of the previous line
   * @param code indicates if the previous line ends with code
   * @param newlines number of line breaks between the two lines
   * @return result of check
   */
  private boolean continued(final byte[] text, final int pos, final String name, final int last,
      final int start, final boolean code, final int newlines) {
    // annotations continue a declaration
    if(cp(text, pos) == '%') return true;
    if(newlines != 1 || !code) return false;
    // an operator at the start of the line continues the preceding expression
    if(INFIX.contains(name) || LEADING.indexOf(cp(text, pos)) != -1) return true;
    // a predicate continues the preceding operand
    if(cp(text, pos) == '[' && operand(text, pos)) return true;
    // the conditions of a window clause continue the clause
    if(Strings.eq(name, START, END, ONLY)) {
      final int p = skipWs(text, pos + name.length());
      if(cp(text, p) == '$' || Strings.eq(startName(text, p), AT, WHEN, PREVIOUS, NEXT, END))
        return true;
    }
    if(OPERATORS.indexOf(cp(text, skipWsBack(text, last))) != -1) return true;
    final String keyword = endName(text, last);
    // a conditional expression that ends with 'else' is a guard: the alternative is not indented
    if(ELSE.equals(keyword) && IF.equals(startName(text, start))) return false;
    return DANGLING.contains(keyword);
  }

  /**
   * Returns the indentation of the branches if the line that ends at the specified position is
   * the header of a switch expression.
   * @param text text
   * @param last position after the last character of the line
   * @param previous indentation of the line
   * @return additional levels of the branches ({@code -1}: no header)
   */
  private int header(final byte[] text, final int last, final Indent previous) {
    int p = skipWsBack(text, last);
    final boolean braces = cp(text, p) == '{';
    if(braces) p = skipWsBack(text, p);
    if(cp(text, p) != ')') return -1;
    // skip the operand
    for(int depth = 0; p >= 0; p = back(text, p)) {
      final int ch = cp(text, p);
      if(ch == ')') depth++;
      else if(ch == '(' && --depth == 0) break;
    }
    // the name may have a prefix (function call)
    p = skipWsBack(text, p);
    if(p < 0 || !XMLToken.isNCChar(cp(text, p)) || !name(text, p) ||
        !Strings.eq(string(text, nameStart, nameEnd - nameStart), SWITCH, TYPESWITCH)) return -1;
    // braces indent the branches by themselves
    return braces ? 0 : previous.extra() + 1;
  }

  /**
   * Returns the keywords and other names of the rest of a line.
   * @param text text
   * @param pos position
   * @return names
   */
  private static ArrayList<String> lineKeywords(final byte[] text, final int pos) {
    // strings, comments and variable names are skipped
    final ArrayList<String> list = new ArrayList<>();
    final int nl = indexOf(text, '\n', pos), end = nl == -1 ? text.length : nl;
    for(int p = pos; p < end;) {
      final int ch = cp(text, p);
      if(ch == '\'' || ch == '"' || ch == '`') {
        p++;
        while(p < end && text[p] != ch) p++;
        p++;
      } else if(ch == '(' && cp(text, p + 1) == ':') {
        p += 2;
        while(p < end && !(text[p] == ':' && cp(text, p + 1) == ')')) p++;
        p += 2;
      } else if(XMLToken.isNCStartChar(ch)) {
        final int s = p;
        p = end(text, p);
        if(prev(text, s) != '$') list.add(string(text, s, p - s));
      } else {
        p += cl(text, p);
      }
    }
    return list;
  }

  /**
   * Returns the name that starts at the specified position.
   * @param text text
   * @param pos position
   * @return name, or an empty string if no name starts at the position
   */
  private String startName(final byte[] text, final int pos) {
    return name(text, pos) && nameStart == pos ? string(text, nameStart, nameEnd - nameStart) : "";
  }

  @Override
  String separators() {
    // colons are no separators: they occur in QNames, axes, map entries and ':='
    return ",";
  }

  @Override
  String lists() {
    // curly braces enclose no lists: their commas may separate let clauses or map entries
    return "([";
  }

  @Override
  String padded() {
    // array constructors (square brackets that follow no operand)
    return "[";
  }

  @Override
  boolean wrappable(final byte[] text, final int pos, final boolean spans) {
    // conditions keep their lines, unless they start in a new line
    final String name = endName(text, pos);
    if(Strings.eq(name, IF, SWITCH, TYPESWITCH, WHILE)) return spans && newline(text, pos + 1);
    // the parameters of inline functions are only wrapped if they span lines (the bodies are)
    return spans || !Strings.eq(name, FN, FUNCTION) ||
      prev(text, skipWsBack(text, pos) + 1 - name.length()) == ':';
  }

  @Override
  boolean boundarySpace(final byte[] text) {
    // all occurrences are checked: the first one may be part of a comment or a string
    for(int p = indexOf(text, BOUNDARY); p != -1; p = indexOf(text, BOUNDARY, p + 1)) {
      if(startsWith(text, skipWs(text, p + BOUNDARY.length), "preserve")) return false;
    }
    return true;
  }

  /**
   * Declarations of an imported module.
   * @param time timestamp of the module file
   * @param declarations declarations
   */
  private record Imported(long time, ArrayList<Declaration> declarations) { }

  /** Names that are proposed by a code completion. */
  private static final class Names {
    /** Names of all lookups. */
    private final TokenSet lookups = new TokenSet();
    /** Names of declared types and records. */
    private final TokenSet types = new TokenSet();
    /** Names of the fields of declared records. */
    private final TokenSet fields = new TokenSet();
    /** Names of all element constructors. */
    private final TokenSet elements = new TokenSet();
    /** Names of all attribute constructors. */
    private final TokenSet attributes = new TokenSet();
  }
}
