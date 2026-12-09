package org.basex.gui.text;

import static org.basex.gui.GUIConstants.*;
import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import java.awt.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;

import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.ann.*;
import org.basex.query.expr.*;
import org.basex.query.expr.path.*;
import org.basex.query.func.*;
import org.basex.query.func.inspect.*;
import org.basex.query.util.*;
import org.basex.query.value.item.*;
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
  /** Names of built-in functions. */
  private static final HashSet<String> FUNCTIONS = new HashSet<>();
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
  /** Keywords that precede the name of a bound variable. */
  private static final Set<String> BINDERS = Set.of(AT, CASE, COPY, COUNT, END, EVERY, FOR, KEY,
    LET, MEMBER, NEXT, PREVIOUS, SCORE, SOME, START, "value", VARIABLE);
  /** Pattern for the prefix, URI and optional location of an imported module. */
  private static final Pattern MODULE_IMPORT = Pattern.compile("import\\s+module\\s+namespace\\s+" +
    "([^\\s=]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')(?:\\s*at\\s*(?:\"([^\"]*)\"|'([^']*)'))?");
  /** Declarations of imported modules, indexed by their paths. */
  private static final HashMap<String, Imported> MODULES = new HashMap<>();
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
  private static final HashSet<String> INFIX = new HashSet<>(Arrays.asList(
    AND, BUT, CAST, CASTABLE, DIV, EXCEPT, IDIV, INSTANCE, INTERSECT, MOD, OR, OTHERWISE, TO, TREAT,
    UNION, UPDATE));
  /** Keywords that are followed by an expression. */
  private static final HashSet<String> DANGLING = new HashSet<>(Arrays.asList(
    AS, CASE, DEFAULT, ELSE, IN, OF, RETURN, SATISFIES, THEN, WHERE, WITH));
  static {
    // comparison operators are infix operators as well; every infix operator dangles
    for(final CmpOp op : CmpOp.values()) INFIX.add(op.toValueString());
    INFIX.add(CmpOp.EQ.toNodeString());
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

  /** Declaration scan: outside a declaration. */
  private static final int OUTSIDE = 0;
  /** Declaration scan: after the {@code declare} keyword. */
  private static final int DECLARED = 1;
  /** Declaration scan: after the {@code function} keyword. */
  private static final int FUNCTION_NAME = 2;
  /** Declaration scan: after the {@code variable} keyword. */
  private static final int VARIABLE_NAME = 3;
  /** Declaration scan: before the first name of a declaration or the query body. */
  private static final int INITIAL = 4;
  /** Declaration scan: after the {@code default} keyword of a declaration. */
  private static final int DEFAULTED = 5;
  /** Declaration scan: in the parameter list of a function or the field list of a record. */
  private static final int FUNCTION_PARAMS = 6;
  /** Declaration scan: after the {@code record} keyword. */
  private static final int RECORD_NAME = 7;
  /** Declaration scan: after the {@code type} keyword. */
  private static final int TYPE_NAME = 8;

  /** Module scan: before the module declaration. */
  private static final int MODULE_KEYWORD = 0;
  /** Module scan: after the {@code module} keyword. */
  private static final int MODULE_NAMESPACE = 1;
  /** Module scan: after the {@code namespace} keyword. */
  private static final int MODULE_PREFIX = 2;
  /** Module scan: prefix found, or main module. */
  private static final int MODULE_DONE = 3;

  // initialize keywords
  static {
    try {
      for(final Field f : QueryText.class.getFields()) {
        if("IGNORE".equals(f.getName())) break;
        KEYWORDS.add((String) f.get(null));
      }
      for(final BasicType type : BasicType.values()) {
        final QNm name = type.qname();
        final byte[] prefix = NSGlobal.prefix(name.uri());
        KEYWORDS.add((prefix.length != 0 ? string(prefix) + ':' : "") + string(name.local()));
      }
      for(final Axis axis : Axis.values()) KEYWORDS.add(axis.name);
      for(final CmpOp op : CmpOp.values()) {
        KEYWORDS.add(op.toValueString());
        Collections.addAll(KEYWORDS, op.nodes);
      }
      for(final QNm name : Functions.BUILT_IN) {
        if(Functions.HIDDEN.contains(name)) continue;
        final String local = string(name.local());
        final byte[] prefix = NSGlobal.prefix(name.uri());
        if(prefix.length != 0) FUNCTIONS.add(string(prefix) + ':' + local);
        // functions of the default function namespace can be addressed without prefix
        if(eq(name.uri(), QueryText.FN_URI)) FUNCTIONS.add(local);
      }
    } catch(final Exception ex) {
      Util.stack(ex);
    }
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

    Collections.addAll(COMPLETIONS, TYPES, abbrs, names, prefixedAbbrs, prefixedNames);
    Collections.addAll(ANNOTATIONS, annAbbrs, annNames);
  }

  /** Indicates if the last resolved name is a keyword. */
  private boolean nameKeyword;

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
      return prev == '%' || nameKeyword ? blue : plain;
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
      return KEYWORDS.contains(name) || FUNCTIONS.contains(name);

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

  @Override
  ArrayList<Declaration> declarations(final byte[] text) {
    return scan(text, new Context(-1));
  }

  @Override
  ArrayList<ArrayList<Completion>> completions(final byte[] text, final int pos,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    final Context context = new Context(pos);
    final ArrayList<Declaration> declarations = scan(text, context);
    // snippets adopt the namespace prefix of a library module
    final String prefix = context.prefix.isEmpty() ? "" : context.prefix + ":";

    final int before = prev(text, pos);
    // an at sign introduces a documentation tag; a comment has no other candidates
    if(context.mode == COMMENT) return before == '@' ? single(TAGS) : new ArrayList<>();
    // a percent sign introduces an annotation
    if(before == '%') return ANNOTATIONS;
    if(context.mode == TAG) {
      return single(tagCandidates(text, pos, context.elements, context.attributes));
    }
    // an end tag is closed by the name of the innermost open element
    if(context.mode == ETAG) return context.element == null ? new ArrayList<>() :
      single(candidates(new TokenSet(context.element), ""));
    // a question mark introduces the lookup of a map or array, or of a record field
    if(before == '?') {
      final ArrayList<ArrayList<Completion>> lists = single(candidates(context.fields, ""));
      lists.add(candidates(context.lookups, ""));
      return lists;
    }
    // a sequence type follows the 'as' and 'instance of' keywords
    if(Strings.eq(endName(text, pos), AS, OF)) {
      final ArrayList<ArrayList<Completion>> lists = single(candidates(context.types, ""));
      lists.add(TYPES);
      return lists;
    }
    // a declaration is continued by the keywords of its syntax
    if(context.scan == DECLARED) return single(resolve(PROLOG, prefix));
    if(context.scan == DEFAULTED) return single(resolve(DEFAULTS, prefix));
    // the name of a new declaration has no candidates
    if(context.scan == FUNCTION_NAME || context.scan == VARIABLE_NAME) return new ArrayList<>();

    declarations.addAll(imported(text, modules));
    final ArrayList<Declaration> merged = merge(declarations);
    final ArrayList<Completion> local = new ArrayList<>();
    for(final Declaration declaration : merged) {
      // functions are completed with their parameters; variables are in scope in the whole module
      final String name = declaration.name();
      if(name.indexOf('$') != -1) {
        local.add(Completion.get(name, false));
      } else {
        // the cursor is placed inside the parentheses if the function has parameters
        final String args = declaration.args();
        local.add(new Completion(name.toLowerCase(Locale.ENGLISH), name + args,
          name + (args.length() > 2 ? "(|)" : "()"), false));
      }
    }
    local.addAll(candidates(context.variables, ""));

    final ArrayList<ArrayList<Completion>> lists = new ArrayList<>();
    // an operand is followed by a keyword; an argument may start with its parameter name
    final int last = skipWsBack(text, pos), ch = cp(text, last);
    if(operand(text, pos)) lists.add(FOLLOWERS);
    else if(ch == '(' || ch == ',') lists.add(arguments(text, last, merged));
    lists.add(local);
    // a new declaration may be started
    if(context.scan == INITIAL) lists.add(resolve(DECLARATIONS, prefix));
    lists.add(resolve(SNIPPETS, prefix));
    lists.addAll(COMPLETIONS);
    return lists;
  }

  @Override
  Signature signature(final String name) {
    return SIGNATURES.get(name);
  }

  @Override
  Definition definition(final byte[] text, final int pos) {
    // name in code at the specified position, or ending at this position
    reset();
    if(!(pos < text.length && name(text, pos)) && !(pos > 0 && name(text, pos - 1))) return null;
    final int s = nameStart, e = nameEnd;
    // names in strings, comments and element content are ignored
    scan(text, s + 1);
    if(!code()) return null;

    final String word = string(text, s, e - s);
    // a variable name may be separated from its '$' by whitespace, as in the highlighter
    final boolean variable = cp(text, skipWsBack(text, s)) == '$';
    if(!variable && !call(text, e)) return new Definition(null, word, -1, s, e);

    // the closest preceding binding of a local variable (none for the binding itself)
    final String name = variable ? '$' + word : word;
    if(variable) {
      final int binding = binding(text, s, word);
      if(binding != -1) return new Definition(null, name, binding == s ? -1 : binding, s, e);
    }
    // declarations of the module
    final Declaration declaration = declaration(text, name, false);
    if(declaration != null) {
      final int dp = declaration.pos();
      return new Definition(null, name, dp == s ? -1 : dp, s, e);
    }
    // declarations of an imported module
    final int colon = word.indexOf(':');
    if(colon != -1) {
      final Matcher m = MODULE_IMPORT.matcher(string(text));
      final String prefix = word.substring(0, colon), local = word.substring(colon + 1);
      while(m.find()) {
        final String location = group(m, 4);
        if(m.group(1).equals(prefix) && location != null) {
          return new Definition(location, variable ? '$' + local : local, -1, s, e);
        }
      }
    }
    return new Definition(null, name, -1, s, e);
  }

  @Override
  String outline(final byte[] text, final Definition definition,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    final String name = definition.name();
    if(!name.startsWith("$")) {
      // functions are outlined if they are called or referenced, even if they are built-in
      final int s = definition.start(), e = definition.end();
      if(!call(text, e) || Strings.eq(endName(text, s), FUNCTION, RECORD)) return null;
      final String called = string(text, s, e - s);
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
            return outline(file.read(), declaration.pos());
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
    final int dollar = skipWsBack(text, pos);
    reset();
    if(dollar < 0 || text[dollar] != '$' || !name(text, pos)) return null;
    // a clause starts with its keyword, a declaration or parameter with the variable
    final String keyword = endName(text, dollar);
    final int start = keyword.isEmpty() || VARIABLE.equals(keyword) ? dollar :
      skipWsBack(text, dollar) + 1 - keyword.length();
    // the binding ends with the variable name or its type; values are omitted
    int end = nameEnd;
    final int as = skipWs(text, end);
    if(startsWith(text, as, AS) && !XMLToken.isNCChar(cp(text, as + 2))) {
      end = type(text, skipWs(text, as + 2));
    }
    return string(normalize(subtoken(text, start, end)));
  }

  /**
   * Returns the end of the sequence type that starts at the specified position.
   * @param text text
   * @param pos start position
   * @return end position
   */
  private int type(final byte[] text, final int pos) {
    int p = name(text, pos) ? nameEnd : pos;
    // a type may be followed by arguments; a choice of types is parenthesized
    final int open = skipWs(text, p), tl = text.length;
    if(open < tl && text[open] == '(') {
      for(int q = open, depth = 0; q < tl; q++) {
        if(OPENING.indexOf(text[q]) != -1) {
          depth++;
        } else if(CLOSING.indexOf(text[q]) != -1 && --depth == 0) {
          p = q + 1;
          break;
        }
      }
    }
    // occurrence indicator
    return p < tl && "?*+".indexOf(text[p]) != -1 ? p + 1 : p;
  }

  /**
   * Checks if a name is followed by an argument list or a function reference.
   * @param text text
   * @param end end of the name
   * @return result of check
   */
  private static boolean call(final byte[] text, final int end) {
    final int ch = cp(text, skipWs(text, end));
    return ch == '(' || ch == '#';
  }

  /**
   * Returns a string of a module import, which is either double- or single-quoted.
   * @param m matcher of a module import
   * @param group group of the double-quoted string, followed by the one of the single-quoted string
   * @return string, or {@code null} if it does not exist
   */
  private static String group(final Matcher m, final int group) {
    return m.group(group) != null ? m.group(group) : m.group(group + 1);
  }

  @Override
  ArrayList<Declaration> imported(final byte[] text,
      final BiFunction<String, String, ArrayList<IOFile>> modules) {
    final ArrayList<Declaration> list = new ArrayList<>();
    final Matcher m = MODULE_IMPORT.matcher(string(text));
    while(m.find()) {
      final String prefix = m.group(1) + ':';
      for(final IOFile file : modules.apply(group(m, 2), group(m, 4))) {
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
   * @param text text
   * @param last position of the opening parenthesis or comma before the completed string
   * @param declarations declarations of the module
   * @return candidates
   */
  private ArrayList<Completion> arguments(final byte[] text, final int last,
      final ArrayList<Declaration> declarations) {
    final ArrayList<Completion> list = new ArrayList<>();
    final int open = opening(text, last);
    if(open == -1 || text[open] != '(') return list;

    // a variable is a dynamic call
    final int before = skipWsBack(text, open);
    if(!name(text, before) || nameStart > 0 && text[nameStart - 1] == '$') return list;

    // built-in functions take precedence, as in the signature popup
    final String name = string(text, nameStart, nameEnd - nameStart);
    Signature signature = signature(name);
    if(signature == null) signature = signature(declarations, name);
    if(signature != null) {
      for(int p = 0; p < signature.params(); p++) {
        final String param = signature.name(p);
        list.add(new Completion(param, param + " :=", param + " := ", false));
      }
    }
    return list;
  }

  /**
   * Returns the position of the innermost unclosed bracket at or before the specified position.
   * @param text text
   * @param pos position
   * @return position, or {@code -1} if there is none
   */
  private static int opening(final byte[] text, final int pos) {
    int depth = 0;
    for(int p = pos; p >= 0; p--) {
      final int ch = text[p];
      if(ch == ')' || ch == ']' || ch == '}') {
        depth++;
      } else if(ch == '(' || ch == '[' || ch == '{') {
        if(depth == 0) return p;
        depth--;
      }
    }
    return -1;
  }

  /**
   * Returns the closest binding of a variable that precedes or contains the specified position.
   * @param text text
   * @param pos position of the variable name
   * @param name variable name
   * @return position of the bound name, or {@code -1} if none is found
   */
  private int binding(final byte[] text, final int pos, final String name) {
    final byte[] token = token(name);
    final int nl = token.length;
    int binding = -1;
    reset();
    for(int p = 0; p <= pos; p += cl(text, p)) {
      color(text, p, p + cl(text, p));
      if(text[p] != '$' || !code()) continue;
      final int s = skipWs(text, p + 1), e = s + nl;
      if(e <= text.length && Arrays.equals(text, s, e, token, 0, nl) && end(text, e) == e &&
          bound(text, p, e)) binding = s;
    }
    return binding;
  }

  /**
   * Checks if a variable reference binds the variable.
   * @param text text
   * @param dollar position of the dollar sign
   * @param end end of the variable name
   * @return result of check
   */
  private boolean bound(final byte[] text, final int dollar, final int end) {
    // assignment ('let $x := ...'), keyword ('for $x in', 'at $p')
    if(startsWith(text, skipWs(text, end), ":=") || BINDERS.contains(endName(text, dollar)))
      return true;
    // parameter of a declared or inline function
    final int before = skipWsBack(text, dollar);
    if(before < 0 || text[before] != '(' && text[before] != ',') return false;
    final int p = opening(text, before);
    if(p < 0 || text[p] != '(') return false;
    final String fn = endName(text, p);
    if(Strings.eq(fn, FUNCTION, FN)) return true;
    // the name of a declared function may have a prefix
    int q = nameStart(text, skipWsBack(text, p) + 1);
    if(q > 0 && text[q - 1] == ':') q = nameStart(text, q - 1);
    return !fn.isEmpty() && FUNCTION.equals(endName(text, q));
  }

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

  /**
   * Returns the function and variable declarations of the specified text.
   * @param text text
   * @param context context of the code completion
   * @return declarations
   */
  private ArrayList<Declaration> scan(final byte[] text, final Context context) {
    final int pos = context.pos;
    final ArrayList<Declaration> declarations = new ArrayList<>();
    reset();

    // start and line of the current name, nesting depth of the arguments of an annotation
    int begin = -1, beginLine = 1, line = 1, scan = INITIAL, depth = 0, module = MODULE_KEYWORD;
    boolean annotation = false;
    // names of the open elements, name of the last start tag
    final TokenList stack = new TokenList();
    byte[] element = null;
    // parameter names of the current function, their optionality, and flag for the next parameter
    final StringList params = new StringList();
    final BoolList optional = new BoolList();
    boolean parameter = false, record = false;

    final int tl = text.length;
    for(int p = 0; p < tl;) {
      final int cl = cl(text, p), ch = cp(text, p);
      color(text, p, p + cl);

      if(p == pos) {
        context.scan = scan;
        // the mode of a tag is entered by its angle bracket
        context.mode = ch == '<' ? state[MODE] : modeBefore();
        context.element = stack.isEmpty() ? null : stack.peek();
      }

      // a colon continues a name if it separates prefix and local name
      final boolean code = code(), nc = code && (XMLToken.isNCChar(ch) ||
        ch == ':' && begin != -1 && XMLToken.isNCStartChar(cp(text, p + cl)));
      if(nc) {
        if(begin == -1) {
          begin = p;
          beginLine = line;
        }
      } else {
        if(begin != -1) {
          final String word = string(text, begin, p - begin);
          if(begin > 0) {
            final int prev = text[begin - 1];
            // a dollar sign indicates the declaration or reference of a variable
            if(prev == '$') {
              final byte[] var = token('$' + word);
              if(begin < pos && !context.variables.contains(var) && bound(text, begin - 1, p)) {
                context.variables.add(var);
              }
              // the first variable of a parameter is its name; the others occur in default values
              if(scan == FUNCTION_PARAMS && parameter && !record) {
                params.add(word);
                optional.add(false);
                parameter = false;
              }
            }
            // a question mark indicates the lookup of a map or array
            if(prev == '?') context.lookups.add(token(word));
            // in a start tag, the element name follows the angle bracket
            if(tag()) {
              if(prev == '<') {
                element = token(word);
                context.elements.add(element);
              } else {
                context.attributes.add(token(word));
              }
            }
          }
          // the module declaration is the first one of a library module
          if(module != MODULE_DONE) {
            switch(module) {
              case MODULE_KEYWORD -> {
                // the words of a version declaration are skipped
                if(MODULE.equals(word)) {
                  module = MODULE_NAMESPACE;
                } else if(!Strings.eq(word, XQUERY, VERSION, ENCODING)) {
                  module = MODULE_DONE;
                }
              }
              case MODULE_NAMESPACE -> module = NAMESPACE.equals(word) ? MODULE_PREFIX :
                MODULE_DONE;
              default -> {
                context.prefix = word;
                module = MODULE_DONE;
              }
            }
          }
          switch(scan) {
            case OUTSIDE, INITIAL -> {
              if(DECLARE.equals(word)) {
                scan = DECLARED;
                depth = 0;
              } else {
                scan = OUTSIDE;
              }
            }
            case DECLARED -> {
              // the name and the arguments of an annotation are no prolog keywords
              if(annotation || depth > 0) {
                annotation = false;
              } else if(FUNCTION.equals(word)) {
                scan = FUNCTION_NAME;
              } else if(VARIABLE.equals(word)) {
                scan = VARIABLE_NAME;
              } else if(RECORD.equals(word)) {
                scan = RECORD_NAME;
              } else if(TYPE.equals(word)) {
                scan = TYPE_NAME;
              } else if(DEFAULT.equals(word)) {
                scan = DEFAULTED;
              } else if(!UPDATING.equals(word)) {
                scan = OUTSIDE;
              }
            }
            case DEFAULTED -> scan = OUTSIDE;
            case TYPE_NAME -> {
              context.types.add(token(word));
              scan = OUTSIDE;
            }
            case FUNCTION_PARAMS -> {
              // the words of a parameter list are names, types and keywords
              if(record && parameter && depth == 1 && text[begin - 1] != '%') {
                // the first word of a field declaration is its name, unless it is an annotation
                params.add(word);
                optional.add(false);
                parameter = false;
              }
            }
            default -> {
              if(scan == FUNCTION_NAME || scan == RECORD_NAME) {
                // the parameter names are collected until the list is closed
                declarations.add(new Declaration(word, "()", begin, beginLine));
                record = scan == RECORD_NAME;
                scan = FUNCTION_PARAMS;
                params.reset();
                optional.reset();
                depth = 0;
              } else {
                declarations.add(new Declaration('$' + word, "", begin, beginLine));
                scan = OUTSIDE;
              }
            }
          }
          begin = -1;
        }
        if(code && scan == DECLARED) {
          if(ch == '%') annotation = true;
          else if(ch == '(') depth++;
          else if(ch == ')' && depth > 0) depth--;
        } else if(code && scan == FUNCTION_PARAMS) {
          // types and default values may be parenthesized: only the outermost list is relevant
          if(ch == '(') {
            parameter = ++depth == 1;
          } else if(ch == ',') {
            parameter = depth == 1;
          } else if(ch == ':' && p + cl < tl && text[p + cl] == '=' && !params.isEmpty()) {
            // a default value makes the last parameter optional
            optional.set(params.size() - 1, true);
          } else if(ch == ')' && depth > 0 && --depth == 0) {
            // the declaration adopts the collected parameter names
            final Declaration decl = declarations.getLast();
            // records are types with fields
            if(record) {
              context.types.add(token(decl.name()));
              for(final String field : params) context.fields.add(token(field));
            }
            declarations.set(declarations.size() - 1, new Declaration(decl.name(),
              Signature.args(params, optional), decl.pos(), decl.line()));
            parameter = false;
            scan = OUTSIDE;
          }
        }
        if(code && ch == ';') {
          // a semicolon ends a declaration: a new one may follow, its variables are out of scope
          scan = INITIAL;
          if(p < pos) context.variables.clear();
        } else if(code && scan == INITIAL && !ws(ch)) {
          // an expression was started: no declaration can follow
          scan = OUTSIDE;
        }
      }
      openElements(stack, text, p, element);

      if(ch == '\n') line++;
      p += cl;
    }
    if(pos >= tl) {
      context.scan = scan;
      context.mode = state[MODE];
      context.element = stack.isEmpty() ? null : stack.peek();
    }
    return declarations;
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

  /** Names and states that are collected by a text scan for a code completion. */
  private static final class Context {
    /** Start of the completed string ({@code -1} if no completion is requested). */
    private final int pos;
    /** Names of the variables in scope. */
    private final TokenSet variables = new TokenSet();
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
    /** Namespace prefix of a library module. */
    private String prefix = "";
    /** Declaration scan state at the completion position. */
    private int scan = OUTSIDE;
    /** Highlighting mode at the completion position. */
    private int mode = CODE;
    /** Name of the innermost element that is open at the completion position (can be
     * {@code null}). */
    private byte[] element;

    /**
     * Constructor.
     * @param pos start of the completed string
     */
    private Context(final int pos) {
      this.pos = pos;
    }
  }
}
