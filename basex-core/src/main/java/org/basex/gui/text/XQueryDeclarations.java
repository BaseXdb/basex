package org.basex.gui.text;

import static org.basex.gui.text.XQueryDeclarations.Prolog.*;
import static org.basex.query.parse.gen.Sym.*;
import static org.basex.util.Token.*;

import java.util.*;

import org.basex.gui.text.XQueryAnalysis.*;
import org.basex.gui.text.XQueryAnalysis.Token;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * Declarations derived from grammar reductions, with a fallback for unfinished headers.
 *
 * @author BaseX Team, BSD License
 */
final class XQueryDeclarations {
  /** Completion context in the prolog. */
  enum Prolog {
    /** A declaration may start. */ INITIAL,
    /** A declaration keyword may follow. */ DECLARED,
    /** A default declaration may follow. */ DEFAULTED,
    /** A new function or variable name is expected. */ NAME,
    /** Other expression context. */ OUTSIDE
  }

  /** Functions, records and variables, in source order. */
  final ArrayList<Declaration> values = new ArrayList<>();
  /** Declared types and records. */
  final TokenSet types = new TokenSet();
  /** Record fields. */
  final TokenSet fields = new TokenSet();
  /** Parameter binding positions, including unfinished signatures. */
  final IntSet parameters = new IntSet();
  /** Names of record constructors, by position. */
  final IntSet records = new IntSet();
  /** Library module prefix. */
  final String prefix;
  /** Parser analysis. */
  private final XQueryAnalysis data;

  /**
   * Constructor.
   * @param data parser analysis
   */
  XQueryDeclarations(final XQueryAnalysis data) {
    this.data = data;
    final TreeMap<Integer, Header> headers = new TreeMap<>();
    final IntSet reduced = new IntSet();
    for(final Construct node : data.constructs) {
      if(node.sym() == FunctionDecl || node.sym() == VarDecl ||
          node.sym() == LabeledRecordTypeDecl || node.sym() == ItemTypeDecl) {
        if(data.known(node.start(), node.end())) {
          reduced.add(node.start());
          final Header header = reducedHeader(node);
          if(header != null) headers.put(node.start(), header);
        }
      }
    }
    // Unreduced declarations can still supply names and signatures before their bodies are ready.
    for(int t = 0; t < data.tokens.length; t++) {
      final Token item = data.tokens[t];
      if(!reduced.contains(item.start()) && declaration(t)) {
        final Header header = fallbackHeader(t);
        if(header != null) headers.put(item.start(), header);
      }
    }
    int line = 1, offset = 0;
    for(final Header header : headers.values()) {
      final Token name = header.name;
      final String word = string(data.text, name.start(), name.end() - name.start());
      if(header.sym == TYPE) {
        types.add(token(word));
      } else {
        if(header.sym == RECORD) records.add(name.start());
        while(offset < name.start()) if(data.text[offset++] == '\n') line++;
        final boolean variable = header.sym == VARIABLE;
        String args = "";
        if(!variable) {
          final Params signature = header.reduction == null ? fallbackArguments(header) :
            reducedArguments(header.reduction, header.sym == RECORD);
          args = signature.args;
          for(final int binding : signature.bindings) parameters.add(binding);
          if(header.sym == RECORD && signature.complete) types.add(token(word));
          for(final String field : signature.fields) fields.add(token(field));
        }
        values.add(new Declaration(variable ? '$' + word : word, args, name.start(), line));
      }
    }
    int t = 0;
    if(data.tokens.length > 0) {
      final Construct version = data.construct(VersionDecl, data.tokens[0].start());
      if(version != null) t = data.tokenIndex(version.end());
    }
    final Token module = at(t), namespace = at(t + 1), name = at(t + 2);
    prefix = module != null && module.sym() == MODULE && namespace != null &&
      namespace.sym() == NAMESPACE && name != null && name(name) ?
        string(data.text, name.start(), name.end() - name.start()) : "";
  }

  /**
   * Returns completion context for a possibly unfinished declaration header.
   * @param pos completion boundary
   * @return context
   */
  Prolog prolog(final int pos) {
    final Token previous = data.previous(pos);
    if(previous == null || previous.sym() == SEMICOLON) return INITIAL;
    final int declaration = declarationBefore(pos);
    return declaration == -1 ? OUTSIDE : headerContext(declaration, pos);
  }

  /**
   * Finds the last declaration before a completion boundary, stopping at a separator.
   * @param pos completion boundary
   * @return declare terminal index, or {@code -1}
   */
  private int declarationBefore(final int pos) {
    for(int t = data.tokenIndex(pos) - 1; t >= 0; t--) {
      if(data.tokens[t].sym() == SEMICOLON) break;
      if(declaration(t)) return t;
    }
    return -1;
  }

  /**
   * Classifies the unfinished part of a declaration header at a completion boundary.
   * @param index declare terminal index
   * @param pos completion boundary
   * @return context
   */
  private Prolog headerContext(final int index, final int pos) {
    final int t = annotations(index + 1, pos);
    Token next = at(t);
    if(next == null || next.start() >= pos || next.sym() == PERCENT_SIGN || next.sym() == LPAREN)
      return DECLARED;
    final int sym = next.sym();
    next = at(t + 1);
    if(sym == DEFAULT && (next == null || next.start() >= pos)) return DEFAULTED;
    if(sym == VARIABLE && next != null && next.sym() == DOLLAR) next = at(t + 2);
    // The completion boundary can lie inside an EQName, after its braced URI.
    return (sym == FUNCTION || sym == VARIABLE) &&
      (next == null || next.end() >= pos || !name(next)) ?
      NAME : OUTSIDE;
  }

  /**
   * Reads a complete declaration's name from its grammatical role.
   * @param node declaration reduction
   * @return header, or {@code null} if the name fact is unavailable
   */
  private Header reducedHeader(final Construct node) {
    final int sym = switch(node.sym()) {
      case FunctionDecl -> FUNCTION;
      case VarDecl -> VARIABLE;
      case LabeledRecordTypeDecl -> RECORD;
      default -> TYPE;
    };
    final XQueryColors.Kind role = sym == FUNCTION ? XQueryColors.Kind.FNC :
      sym == VARIABLE ? XQueryColors.Kind.VAR : XQueryColors.Kind.TYP;
    final Construct named = sym == VARIABLE ? child(node, VarNameAndType) : node;
    final Token name = named == null ? null : name(named, role);
    return name == null ? null : new Header(sym, name, node);
  }

  /**
   * Reads a complete signature from parameter and field reductions in its declaration.
   * @param declaration declaration reduction
   * @param record record declaration
   * @return signature information
   */
  private Params reducedArguments(final Construct declaration, final boolean record) {
    final StringList params = new StringList();
    final BoolList optional = new BoolList();
    final IntList bindings = new IntList();
    boolean complete = true;
    for(int c = data.constructIndex(declaration.start()); c < data.constructs.length; c++) {
      final Construct param = data.constructs[c];
      if(param.start() >= declaration.end()) break;
      if(param.sym() != (record ? LabeledFieldDecl : ParamWithDefault) ||
          param.end() > declaration.end()) continue;
      final Construct typed = child(param, record ? FieldNameAndType : VarNameAndType);
      final Token name = typed == null ? null : name(typed,
        record ? XQueryColors.Kind.ATR : XQueryColors.Kind.VAR);
      if(name == null) {
        complete = false;
        break;
      }
      params.add(string(data.text, name.start(), name.end() - name.start()));
      // A default value extends the parameter or field beyond its name and type reduction.
      optional.add(param.end() > typed.end());
      if(!record) bindings.add(typed.start());
    }
    return new Params(complete ? Signature.args(params, optional) : "()", bindings.finish(),
      complete && record ? params.toArray() : new String[0], complete);
  }

  /**
   * Finds the first contained reduction of a kind, before reductions nested in its type or value.
   * @param parent parent reduction
   * @param sym child symbol
   * @return child, or {@code null}
   */
  private Construct child(final Construct parent, final int sym) {
    for(int c = data.constructIndex(parent.start()); c < data.constructs.length; c++) {
      final Construct node = data.constructs[c];
      if(node.start() >= parent.end()) break;
      if(node.sym() == sym && node.end() <= parent.end()) return node;
    }
    return null;
  }

  /**
   * Finds the first name token with a grammatical role inside a reduction.
   * @param node reduction
   * @param role name role
   * @return name, or {@code null}
   */
  private Token name(final Construct node, final XQueryColors.Kind role) {
    for(int t = data.tokenIndex(node.start()); t < data.tokens.length; t++) {
      final Token item = data.tokens[t];
      if(item.start() >= node.end()) break;
      if(item.start() >= node.start() && item.end() <= node.end() &&
          item.kind() == role && name(item)) return item;
    }
    return null;
  }

  /**
   * Recovers an unreduced declaration's name, skipping grammar-confirmed annotations.
   * @param index declare terminal
   * @return header, or {@code null}
   */
  private Header fallbackHeader(final int index) {
    final int t = annotations(index + 1, data.text.length);
    final Token kind = at(t);
    if(kind == null || kind.sym() != FUNCTION && kind.sym() != VARIABLE &&
        kind.sym() != RECORD && kind.sym() != TYPE) return null;
    if(kind.sym() == VARIABLE && (at(t + 1) == null || at(t + 1).sym() != DOLLAR)) return null;
    final Token name = at(t + (kind.sym() == VARIABLE ? 2 : 1));
    return name != null && name(name) ? new Header(kind.sym(), name, null) : null;
  }

  /**
   * Skips annotations and the compatibility updating annotation.
   * @param index first terminal
   * @param end boundary
   * @return next terminal index
   */
  private int annotations(final int index, final int end) {
    int t = index;
    for(Token item; (item = at(t)) != null && item.start() < end;) {
      final Construct annotation = data.construct(Annotation, item.start());
      if(annotation != null && annotation.end() <= end) t = data.tokenIndex(annotation.end());
      else if(item.sym() == UPDATING && item.kind() == XQueryColors.Kind.KWD) t++;
      else break;
    }
    return t;
  }

  /**
   * Checks a declare terminal, including one not yet classified by an unfinished prolog.
   * @param index terminal index
   * @return result
   */
  private boolean declaration(final int index) {
    final Token item = data.tokens[index];
    // A grammar-classified function call can also follow the last prolog separator.
    if(item.sym() != DECLARE || item.kind() == XQueryColors.Kind.FNC) return false;
    final Token previous = data.previous(item.start());
    final boolean atBoundary = previous == null || previous.sym() == SEMICOLON &&
      data.known(previous.start(), previous.end());
    final boolean keyword = item.kind() == XQueryColors.Kind.KWD;
    // A name test is only considered at the start of a new declaration.
    if(!keyword && !atBoundary) return false;
    // Recovery can mark an unfinished prolog unknown while retaining its declare keyword.
    if(keyword && atBoundary) return true;
    return data.mode(item.start()) == SyntaxXQuery.CODE && data.known(item.start(), item.end());
  }

  /**
   * Reads a signature and its bindings or fields without changing the collected declarations.
   * @param header declaration header
   * @return signature information, including bindings from unfinished signatures
   */
  private Params fallbackArguments(final Header header) {
    final boolean record = header.sym == RECORD;
    Token item = data.next(header.name.end());
    if(record && item != null && item.sym() == EXTENDS) {
      final Token parent = data.next(item.end());
      item = parent == null ? null : data.next(parent.end());
    }
    if(item == null || item.sym() != LPAREN)
      return new Params("()", new int[0], new String[0], false);
    final StringList params = new StringList();
    final BoolList optional = new BoolList();
    final IntList bindings = new IntList();
    boolean complete = false;
    item = data.next(item.end());
    while(item != null) {
      if(item.sym() == RPAREN) {
        complete = true;
        break;
      }
      if(!record && item.sym() == DOLLAR) {
        final Token name = data.next(item.end());
        if(name != null && name(name)) bindings.add(item.start());
      }
      final Construct param = data.construct(record ? LabeledFieldDecl : ParamWithDefault,
        item.start());
      if(param == null) break;
      if(record && item.sym() == PERCENT_SIGN) {
        final Token fixed = data.next(item.end());
        item = fixed == null ? null : data.next(fixed.end());
        if(item == null) break;
      }
      final Construct typed = data.construct(record ? FieldNameAndType : VarNameAndType,
        item.start());
      if(typed == null) break;
      final Token name = record ? item : data.next(item.end());
      if(name == null || !name(name)) break;
      params.add(string(data.text, name.start(), name.end() - name.start()));
      final Token after = data.next(typed.end());
      optional.add(after != null && after.sym() == ASSIGN);
      item = data.next(param.end());
      if(item != null && item.sym() == COMMA) item = data.next(item.end());
      else {
        complete = item != null && item.sym() == RPAREN;
        break;
      }
    }
    return new Params(complete ? Signature.args(params, optional) : "()", bindings.finish(),
      complete && record ? params.toArray() : new String[0], complete);
  }

  /**
   * Checks that a name belongs to the original input in known code.
   * @param name terminal
   * @return result
   */
  private boolean name(final Token name) {
    return name.end() <= data.text.length && XMLToken.isNCStartChar(cp(data.text, name.start())) &&
      name.kind() != XQueryColors.Kind.STR && name.kind() != XQueryColors.Kind.CMT &&
      data.known(name.start(), name.end());
  }

  /**
   * Returns a terminal by index.
   * @param index index
   * @return terminal, or {@code null}
   */
  private Token at(final int index) {
    return index < data.tokens.length ? data.tokens[index] : null;
  }

  /**
   * Named declaration header, including an unfinished declaration.
   * @param sym declaration keyword
   * @param name name terminal
   * @param reduction complete declaration reduction, or {@code null}
   */
  private record Header(int sym, Token name, Construct reduction) { }

  /**
   * Signature facts read from a declaration header.
   * @param args argument string (empty list if unfinished)
   * @param bindings parameter binding positions, including those in unfinished signatures
   * @param fields field names of a complete record signature
   * @param complete the signature's closing parenthesis was found
   */
  private record Params(String args, int[] bindings, String[] fields, boolean complete) { }
}
