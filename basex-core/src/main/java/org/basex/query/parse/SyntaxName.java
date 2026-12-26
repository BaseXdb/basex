package org.basex.query.parse;

import java.util.*;

import org.basex.query.*;
import org.basex.util.*;

/**
 * Name of a function, type, variable or annotation in a syntax tree.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class SyntaxName {
  /** Kinds of names. */
  public enum Kind {
    /** Function, record or type. */ FUNCTION,
    /** Variable. */ VARIABLE,
    /** Annotation. */ ANNOTATION
  }

  /** Token with the name. */
  public final SyntaxNode node;
  /** Parent of the token. */
  public final SyntaxNode parent;
  /** Kind. */
  public final Kind kind;
  /** Local name. */
  public final String local;
  /** Namespace URI, or the prefix followed by a colon if it is unknown. */
  public final String uri;
  /** Start offset, without the braced URI. */
  public final int start;
  /** Number of arguments of a function call or reference ({@code -1}: unknown). */
  public final int arity;
  /** Position in the list of all names. */
  public final int index;
  /** Clause, parameter or declaration that binds a variable (can be {@code null}). */
  public final SyntaxNode binding;
  /** Declaration of a parameter, or parent of another binding (can be {@code null}). */
  public final SyntaxNode owner;
  /** Signature of a declared function, record or type (can be {@code null}). */
  public final Signature signature;
  /** Declaration or binding, which can be this name (can be {@code null}). */
  SyntaxName decl;

  /**
   * Constructor.
   * @param tree syntax tree
   * @param node token with the name
   * @param kind kind
   * @param uri namespace URI
   * @param index position in the list of all names
   * @param path nodes from the root to the parent of the token
   * @param declares the name is declared or bound by its parent
   */
  SyntaxName(final SyntaxTree tree, final SyntaxNode node, final Kind kind, final String uri,
      final int index, final List<SyntaxNode> path, final boolean declares) {
    this.node = node;
    this.kind = kind;
    this.uri = uri;
    this.index = index;
    final int ps = path.size();
    parent = path.getLast();
    local = tree.local(node);
    start = tree.start(node);
    arity = call() ? tree.arity(parent) : -1;
    // path to a parameter: declaration, parameters, parameter, variable
    binding = declares && variable() && ps > 1 ? path.get(ps - 2) : null;
    owner = binding == null ? null :
      path.get(Math.max(0, ps - (binding.kind == SyntaxKind.PARAMETER ? 4 : 3)));
    signature = declares && !variable() ? tree.signature(parent) : null;
    if(declares) decl = this;
  }

  /**
   * Returns the declaration or binding.
   * @return name in the declaration (can be {@code null})
   */
  public SyntaxName decl() {
    return decl;
  }

  /**
   * Checks if this name declares a function, type or variable.
   * @return result of check
   */
  public boolean declares() {
    return this == decl;
  }

  /**
   * Checks if this is the name of a variable.
   * @return result of check
   */
  public boolean variable() {
    return kind == Kind.VARIABLE;
  }

  /**
   * Checks if a function is called or referenced.
   * @return result of check
   */
  public boolean call() {
    return node == parent.function();
  }

  /**
   * Checks if this is a variable that is declared in the prolog or in another module.
   * @return result of check
   */
  public boolean global() {
    return variable() && (decl == null || decl.binding != null &&
      decl.binding.kind == SyntaxKind.VAR_DECL);
  }

  /**
   * Checks if this is the annotation of a private declaration.
   * @return result of check
   */
  public boolean hides() {
    return kind == Kind.ANNOTATION && local.equals("private") &&
      (uri.isEmpty() || uri.equals(Token.string(QueryText.XQ_URI)));
  }

  /**
   * Returns the namespace URI, considering the built-in functions.
   * @return URI, or the prefix followed by a colon if it is unknown
   */
  public String expandedUri() {
    return decl == null && uri.isEmpty() && call() && SyntaxNames.builtIn(local, uri) ?
      Token.string(QueryText.FN_URI) : uri;
  }

  @Override
  public String toString() {
    return string(variable(), local, uri);
  }

  /**
   * Returns the string representation of a name.
   * @param variable name of a variable
   * @param local local name
   * @param uri namespace URI
   * @return string
   */
  static String string(final boolean variable, final String local, final String uri) {
    return (variable ? "$" : "") + "Q{" + uri + '}' + local;
  }
}
