package org.basex.util.similarity;

import org.basex.util.*;

/**
 * Unknown string and the suggestion of a similar one.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 *
 * @param string unknown string
 * @param similar similar string (can be {@code null})
 */
public record Similar(String string, String similar) {
  @Override
  public String toString() {
    return similar == null ? string : Strings.concat(string, " (maybe: ", similar, ')');
  }
}
