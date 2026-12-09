package org.basex.gui.text;

import static org.basex.query.parse.gen.Sym.ASSIGN;
import static org.basex.query.parse.gen.Sym.Argument;
import static org.basex.query.parse.gen.Sym.ArgumentList;
import static org.basex.query.parse.gen.Sym.ArrowTarget;
import static org.basex.query.parse.gen.Sym.CaseClause;
import static org.basex.query.parse.gen.Sym.CopyModifyExpr;
import static org.basex.query.parse.gen.Sym.EQName;
import static org.basex.query.parse.gen.Sym.EXTENDS;
import static org.basex.query.parse.gen.Sym.FLWORExpr;
import static org.basex.query.parse.gen.Sym.ForEntryBinding;
import static org.basex.query.parse.gen.Sym.ForItemBinding;
import static org.basex.query.parse.gen.Sym.ForMemberBinding;
import static org.basex.query.parse.gen.Sym.FunctionCall;
import static org.basex.query.parse.gen.Sym.FunctionDecl;
import static org.basex.query.parse.gen.Sym.InlineFunctionExpr;
import static org.basex.query.parse.gen.Sym.ItemTypeDecl;
import static org.basex.query.parse.gen.Sym.KeywordArgument;
import static org.basex.query.parse.gen.Sym.KeywordArguments;
import static org.basex.query.parse.gen.Sym.LabeledFieldDecl;
import static org.basex.query.parse.gen.Sym.LabeledRecordTypeDecl;
import static org.basex.query.parse.gen.Sym.LetArrayBinding;
import static org.basex.query.parse.gen.Sym.LetMapBinding;
import static org.basex.query.parse.gen.Sym.LetSequenceBinding;
import static org.basex.query.parse.gen.Sym.LetValueBinding;
import static org.basex.query.parse.gen.Sym.NamedFunctionRef;
import static org.basex.query.parse.gen.Sym.PERCENT_SIGN;
import static org.basex.query.parse.gen.Sym.ParamList;
import static org.basex.query.parse.gen.Sym.ParamListWithDefaults;
import static org.basex.query.parse.gen.Sym.ParamWithDefault;
import static org.basex.query.parse.gen.Sym.PositionalArguments;
import static org.basex.query.parse.gen.Sym.QuantifiedExpr;
import static org.basex.query.parse.gen.Sym.QuantifierBinding;
import static org.basex.query.parse.gen.Sym.RPAREN;
import static org.basex.query.parse.gen.Sym.SlidingWindowClause;
import static org.basex.query.parse.gen.Sym.TumblingWindowClause;
import static org.basex.query.parse.gen.Sym.TypeName;
import static org.basex.query.parse.gen.Sym.TypeswitchCases;
import static org.basex.query.parse.gen.Sym.UnreservedFunctionEQName;
import static org.basex.query.parse.gen.Sym.VarDecl;
import static org.basex.query.parse.gen.Sym.VarName;
import static org.basex.query.parse.gen.Sym.VarNameAndType;
import static org.basex.query.parse.gen.Sym.VarRef;

import java.util.*;

/**
 * Navigation facts collected from grammar reductions.
 *
 * @author BaseX Team, BSD License
 */
final class XQueryOccurrences {
  /** Name kind. */
  enum Kind {
    /** Variable. */
    VARIABLE,
    /** Function. */
    FUNCTION,
    /** Type. */
    TYPE
  }

  /** Private constructor. */
  private XQueryOccurrences() { }

  /**
   * Declared or referenced name, in byte offsets.
   * @param kind name kind
   * @param name lexical name
   * @param start name start
   * @param end name end
   * @param declaration declaration
   * @param scopeStart first position at which a variable is visible
   * @param scopeEnd scope end
   * @param arity argument or parameter count ({@code -1}: unfinished)
   * @param required required parameters
   * @param keywords keyword arguments
   * @param reference named function reference
   * @param record record constructor
   * @param parent extended record name, or {@code null}
   * @param limit end of the argument or parameter list
   */
  record Occurrence(Kind kind, String name, int start, int end, boolean declaration,
      int scopeStart, int scopeEnd, int arity, int required, boolean keywords, boolean reference,
      boolean record, String parent, int limit) {
    /**
     * Rebases a fact retained within an analysis slice.
     * @param from slice start
     * @param to slice end
     * @param shift offset change
     * @return fact, or {@code null}
     */
    Occurrence slice(final int from, final int to, final int shift) {
      if(start < from || end > to) return null;
      final boolean global = scopeStart == 0 && scopeEnd == Integer.MAX_VALUE;
      final int first = global ? 0 : scopeStart > to ? Integer.MAX_VALUE :
        Math.max(from, scopeStart) + shift;
      final int last = scopeEnd == Integer.MAX_VALUE ? scopeEnd :
        Math.min(to, scopeEnd) + shift;
      return new Occurrence(kind, name, start + shift, end + shift, declaration, first, last,
        limit > to ? -1 : arity, limit > to ? -1 : required, keywords, reference, record, parent,
        Math.min(to, limit) + shift);
    }
  }

  /** Bottom-up occurrence and scope collector. */
  static final class Builder {
    /** Reduction stack. */
    private final ArrayList<Entry> stack = new ArrayList<>();
    /** Collected names. */
    private final ArrayList<Use> uses = new ArrayList<>();
    /** Variable declarations awaiting their enclosing scope. */
    private final ArrayList<Use> open = new ArrayList<>();
    /** Parser input, in code points. */
    private int[] input;

    /**
     * Resets the reduction stack.
     * @param text parser input
     */
    void reset(final int[] text) {
      input = text;
      stack.clear();
    }

    /**
     * Ends scopes cut off by parser recovery.
     * @param pos restart position
     */
    void restart(final int pos) {
      close(0, pos);
    }

    /**
     * Records a terminal.
     * @param sym symbol
     * @param start start
     * @param end end
     */
    void terminal(final int sym, final int start, final int end) {
      stack.add(new Entry(sym, start, end));
    }

    /**
     * Records a reduction and updates the scopes of its declarations.
     * @param sym symbol
     * @param start start
     * @param end end
     * @param count child count
     */
    void nonterminal(final int sym, final int start, final int end, final int count) {
      final int base = stack.size() - count;
      final List<Entry> children = stack.subList(base, stack.size());
      final Entry entry = new Entry(sym, start, end);
      if(count == 1) entry.call = children.getFirst().call;
      switch(sym) {
        case VarRef, VarName, VarNameAndType -> {
          final Entry name = child(children, EQName);
          if(name != null) {
            final Use use = add(Kind.VARIABLE, name, sym != VarRef);
            if(use.declaration) {
              if(sym == VarNameAndType) use.scopeStart = Integer.MAX_VALUE;
              open.add(use);
              entry.variable = use;
            }
          }
        }
        case TypeName -> {
          if(count > 0) add(Kind.TYPE, children.getFirst(), false);
        }
        case Argument, KeywordArgument -> entry.args = 1;
        case PositionalArguments, KeywordArguments, ArgumentList -> {
          for(final Entry c : children) {
            entry.args += c.args;
            entry.keywords |= c.keywords;
          }
          entry.keywords |= sym == KeywordArguments;
        }
        case FunctionCall -> {
          final Entry name = child(children, UnreservedFunctionEQName);
          final Entry args = child(children, ArgumentList);
          if(name != null && args != null) {
            final Use use = add(Kind.FUNCTION, name, false);
            use.arity = args.args;
            use.keywords = args.keywords;
            use.limit = args.end;
            entry.call = use;
          }
        }
        case NamedFunctionRef -> {
          final Entry name = child(children, UnreservedFunctionEQName);
          if(name != null && count > 2) {
            final Use use = add(Kind.FUNCTION, name, false);
            final Entry arity = children.get(2);
            try {
              use.arity = Integer.parseInt(text(arity).replace("_", ""));
            } catch(final NumberFormatException ex) {
              use.arity = -1;
            }
            use.reference = true;
            use.limit = end;
          }
        }
        case ArrowTarget -> {
          if(entry.call != null && entry.call.arity >= 0) entry.call.arity++;
        }
        case ParamWithDefault -> {
          entry.params = 1;
          entry.required = count == 1 ? 1 : 0;
          parameters(start);
        }
        case ParamListWithDefaults, ParamList -> {
          for(final Entry c : children) {
            entry.params += c.params;
            entry.required += c.required;
          }
          parameters(start);
        }
        case LabeledFieldDecl -> {
          if(child(children, PERCENT_SIGN) == null) {
            entry.params = 1;
            entry.required = child(children, ASSIGN) == null ? 1 : 0;
          }
        }
        case FunctionDecl, LabeledRecordTypeDecl, ItemTypeDecl -> {
          final Entry name = child(children,
            sym == FunctionDecl ? UnreservedFunctionEQName : EQName);
          if(name != null) {
            if(sym != FunctionDecl) add(Kind.TYPE, name, true);
            if(sym != ItemTypeDecl) {
              final Use use = add(Kind.FUNCTION, name, true);
              use.arity = 0;
              use.required = 0;
              use.record = sym == LabeledRecordTypeDecl;
              boolean parent = false;
              for(final Entry c : children) {
                use.arity += c.params;
                use.required += c.required;
                if(c.sym == RPAREN) use.limit = c.end;
                if(parent && c.sym == EQName) {
                  use.parent = text(c);
                  parent = false;
                }
                if(c.sym == EXTENDS) parent = true;
              }
            }
          }
          if(sym == FunctionDecl) close(start, end);
        }
        case VarDecl -> {
          for(final Use use : open.subList(since(start), open.size())) use.scopeStart = 0;
          open.subList(since(start), open.size()).clear();
        }
        case CopyModifyExpr -> {
          for(int c = 1; c + 2 < count - 4; c += 4) {
            final Use use = children.get(c).variable;
            if(use != null) use.scopeStart = children.get(c + 2).end;
          }
          close(start, end);
        }
        case ForItemBinding, ForMemberBinding, ForEntryBinding, LetValueBinding,
             LetSequenceBinding, LetArrayBinding, LetMapBinding, QuantifierBinding -> {
          for(final Use use : open.subList(since(start), open.size())) use.scopeStart = end;
        }
        case TumblingWindowClause, SlidingWindowClause -> {
          for(final Entry c : children) {
            if(c.variable != null) c.variable.scopeStart = end;
          }
        }
        case FLWORExpr, QuantifiedExpr, InlineFunctionExpr, CaseClause, TypeswitchCases ->
          close(start, end);
        default -> { }
      }
      children.clear();
      stack.add(entry);
    }

    /**
     * Returns immutable facts in byte offsets.
     * @param offsets byte offsets
     * @return occurrences
     */
    Occurrence[] finish(final int[] offsets) {
      return uses.stream().map(use -> new Occurrence(use.kind,
        (use.kind == Kind.VARIABLE ? "$" : "") + text(use.start, use.end),
        offsets[use.start], offsets[use.end], use.declaration,
        use.scopeStart == Integer.MAX_VALUE ? use.scopeStart : offsets[use.scopeStart],
        use.scopeEnd == Integer.MAX_VALUE ? use.scopeEnd : offsets[use.scopeEnd], use.arity,
        use.required, use.keywords, use.reference, use.record, use.parent, offsets[use.limit])).
        sorted(Comparator.comparingInt(Occurrence::start)).toArray(Occurrence[]::new);
    }

    /**
     * Adds a name.
     * @param kind kind
     * @param name name reduction
     * @param declaration declaration
     * @return mutable fact
     */
    private Use add(final Kind kind, final Entry name, final boolean declaration) {
      final Use use = new Use(kind, name.start, name.end, declaration);
      uses.add(use);
      return use;
    }

    /**
     * Makes parameters visible after their names.
     * @param start list or parameter start
     */
    private void parameters(final int start) {
      for(final Use use : open.subList(since(start), open.size())) {
        if(use.scopeStart == Integer.MAX_VALUE) use.scopeStart = use.end;
      }
    }

    /**
     * Closes declarations within a scope.
     * @param start start
     * @param end end
     */
    private void close(final int start, final int end) {
      final List<Use> closed = open.subList(since(start), open.size());
      for(final Use use : closed) use.scopeEnd = end;
      closed.clear();
    }

    /**
     * Finds the first open declaration inside a construct.
     * @param start start
     * @return index
     */
    private int since(final int start) {
      int o = open.size();
      while(o > 0 && open.get(o - 1).start >= start) o--;
      return o;
    }

    /**
     * Finds a direct grammar child.
     * @param children children
     * @param sym symbol
     * @return child, or {@code null}
     */
    private static Entry child(final List<Entry> children, final int sym) {
      for(final Entry child : children) if(child.sym == sym) return child;
      return null;
    }

    /**
     * Returns a reduction's text.
     * @param entry reduction
     * @return text
     */
    private String text(final Entry entry) {
      return text(entry.start, entry.end);
    }

    /**
     * Returns a code-point range as text.
     * @param start start
     * @param end end
     * @return text
     */
    private String text(final int start, final int end) {
      return new String(input, start, end - start);
    }
  }

  /** Mutable reduction attributes. */
  private static final class Entry {
    /** Symbol. */
    final int sym;
    /** Start. */
    final int start;
    /** End. */
    final int end;
    /** Argument count. */
    int args;
    /** Parameter count. */
    int params;
    /** Required parameters. */
    int required;
    /** Keyword arguments. */
    boolean keywords;
    /** Function call. */
    Use call;
    /** Variable declaration. */
    Use variable;

    /**
     * Constructor.
     * @param sym symbol
     * @param start start
     * @param end end
     */
    Entry(final int sym, final int start, final int end) {
      this.sym = sym;
      this.start = start;
      this.end = end;
    }
  }

  /** Mutable occurrence while its enclosing reductions are pending. */
  private static final class Use {
    /** Kind. */
    final Kind kind;
    /** Name start. */
    final int start;
    /** Name end. */
    final int end;
    /** Declaration. */
    final boolean declaration;
    /** Scope start. */
    int scopeStart;
    /** Scope end. */
    int scopeEnd = Integer.MAX_VALUE;
    /** Arity. */
    int arity = -1;
    /** Required parameters. */
    int required = -1;
    /** End of the argument or parameter list. */
    int limit;
    /** Keyword arguments. */
    boolean keywords;
    /** Reference. */
    boolean reference;
    /** Record. */
    boolean record;
    /** Extended record. */
    String parent;

    /**
     * Constructor.
     * @param kind kind
     * @param start start
     * @param end end
     * @param declaration declaration
     */
    Use(final Kind kind, final int start, final int end, final boolean declaration) {
      this.kind = kind;
      this.start = start;
      this.end = end;
      this.declaration = declaration;
      scopeStart = declaration && kind != Kind.VARIABLE ? 0 : end;
      limit = end;
    }
  }
}
