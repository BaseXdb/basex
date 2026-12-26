package org.basex.query.parse;

import java.util.*;
import java.util.stream.*;

/**
 * Parameters of a function, or of the constructor function of a record or type.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param params parameters with markers ({@code name?}: optional, {@code name...}: variadic)
 * @param min minimum number of arguments
 * @param max maximum number of arguments ({@link Integer#MAX_VALUE}: unknown)
 */
public record Signature(String[] params, int min, int max) {
  /**
   * Returns the names of the parameters.
   * @return names
   */
  public List<String> names() {
    return Stream.of(params).map(param -> param.replace("?", "").replace("...", "")).toList();
  }

  /**
   * Checks if a function can be called with the specified number of arguments.
   * @param arity number of arguments ({@code -1}: unknown)
   * @return result of check
   */
  public boolean accepts(final int arity) {
    return arity == -1 || arity >= min && arity <= max;
  }

  /**
   * Merges this signature with the signature of another arity of the same function.
   * @param sig other signature
   * @return merged signature, or {@code null} if the parameter names differ
   */
  public Signature merge(final Signature sig) {
    if(params.length < sig.params.length) return sig.merge(this);
    final List<String> names = names(), other = sig.names();
    if(!names.subList(0, other.size()).equals(other)) return null;
    // parameters beyond the smallest arity are optional
    final int mn = Math.min(min, sig.min);
    return new Signature(IntStream.range(0, params.length).mapToObj(p -> names.get(p) +
      (p < mn ? "" : "?")).toArray(String[]::new), mn, Math.max(max, sig.max));
  }

  @Override
  public String toString() {
    return '(' + String.join(", ", params) + ')';
  }
}
