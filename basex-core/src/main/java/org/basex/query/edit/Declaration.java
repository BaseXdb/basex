package org.basex.query.edit;

import java.util.*;

import org.basex.query.parse.*;
import org.basex.query.parse.SyntaxName.*;
import org.basex.util.*;

/**
 * Function, type, variable or annotation that is declared in a text or searched in other ones.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param kind kind of the name
 * @param name lexical name (variables are prefixed with a dollar sign)
 * @param local local name
 * @param uri namespace URI
 * @param signature signature of a function ({@code null}: variable, type without constructor, or
 *   unknown)
 * @param outline name and type of a variable ({@code null} for a function)
 * @param pos position of the name in the text
 * @param hidden private declaration or local variable
 * @param type declaration of a record or type
 */
public record Declaration(Kind kind, String name, String local, String uri, Signature signature,
    String outline, int pos, boolean hidden, boolean type) {
  /**
   * Returns the declaration with the specified local name.
   * @param declarations declarations
   * @param kind kind of the name
   * @param local local name
   * @param arity number of arguments of a function ({@code -1}: unknown)
   * @return declaration (can be {@code null})
   */
  public static Declaration find(final ArrayList<Declaration> declarations, final Kind kind,
      final String local, final int arity) {
    // functions with a matching number of parameters are preferred
    Declaration found = null;
    for(final Declaration declaration : declarations) {
      if(declaration.kind != kind || !declaration.local().equals(local)) continue;
      if(declaration.accepts(arity)) return declaration;
      if(found == null) found = declaration;
    }
    return found;
  }

  /**
   * Finds the usages of this name in an XQuery text.
   * @param text text
   * @return start and end positions in ascending order
   */
  public ArrayList<int[]> usages(final byte[] text) {
    // most texts do not need to be parsed
    return Token.contains(text, Token.token(local())) ? new XQueryCode(text).usages(this) :
      new ArrayList<>(0);
  }

  /**
   * Checks if a function can be called with the specified number of arguments.
   * @param arity number of arguments ({@code -1}: unknown)
   * @return result of check
   */
  boolean accepts(final int arity) {
    return signature == null || signature.accepts(arity);
  }

  /**
   * Returns this declaration with another name.
   * @param prefix prefix with colon, braced URI, or empty string
   * @param ncname local name
   * @return declaration
   */
  public Declaration named(final String prefix, final String ncname) {
    return new Declaration(kind, (kind == Kind.VARIABLE ? "$" : "") + prefix + ncname, ncname, uri,
      signature, outline, pos, hidden, type);
  }

  /**
   * Returns the number of parameters.
   * @return number of parameters, or {@code -1} for a variable
   */
  public int arity() {
    return signature == null ? -1 : signature.params().length;
  }

  /**
   * Indicates if the name can be used in other texts.
   * @return result of check
   */
  public boolean global() {
    return !hidden && (kind == Kind.ANNOTATION || !uri.isEmpty() && !uri.equals(XQueryCode.LOCAL));
  }

  @Override
  public String toString() {
    return name;
  }
}
