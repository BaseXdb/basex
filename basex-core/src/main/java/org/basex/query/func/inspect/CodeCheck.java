package org.basex.query.func.inspect;

import java.io.*;
import java.util.*;

import org.basex.core.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * This class checks the XQuery files of a project. The checks are implemented in XQuery.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class CodeCheck {
  /** Query with the checks. */
  private static final String QUERY = "/xquery/checks.xq";

  /** Hidden constructor. */
  private CodeCheck() { }

  /**
   * Checks XQuery files.
   * @param paths paths of the files, including those with additional checks (.check.xq)
   * @param ctx database context
   * @return problems, sorted by path and position
   * @throws QueryException query exception
   * @throws IOException I/O exception
   */
  public static ArrayList<Problem> check(final Iterable<String> paths, final Context ctx)
      throws QueryException, IOException {

    final TokenList files = new TokenList();
    for(final String path : paths) files.add(path);
    final String query;
    try(InputStream is = CodeCheck.class.getResourceAsStream(QUERY)) {
      if(is == null) throw new FileNotFoundException(QUERY);
      query = Token.string(new IOStream(is).read());
    }
    final ArrayList<Problem> problems = new ArrayList<>();
    try(QueryProcessor qp = new QueryProcessor(query, ctx)) {
      qp.variable("files", StrSeq.get(files));
      for(final Item item : qp.value()) problems.add(new Problem((XNode) item));
    }
    return problems;
  }

  /**
   * Problem in an XQuery file.
   * @param path path of the file
   * @param line line
   * @param column column
   * @param level level (error, warning, info)
   * @param message message
   */
  public record Problem(String path, int line, int column, String level, String message) {
    /**
     * Constructor.
     * @param node description of the problem
     */
    private Problem(final XNode node) {
      this(string(node, "path"), Math.max(1, Strings.toInt(string(node, "line"))),
        Math.max(1, Strings.toInt(string(node, "column"))), string(node, "level"),
        Token.string(Token.normalize(node.string())));
    }

    /**
     * Returns the value of an attribute.
     * @param node node
     * @param name attribute name
     * @return value (empty if the attribute does not exist)
     */
    private static String string(final XNode node, final String name) {
      final byte[] value = node.attribute(new QNm(name));
      return value == null ? "" : Token.string(value);
    }

    @Override
    public String toString() {
      return path + ", " + line + '/' + column + ": [" + level + "] " + message;
    }
  }
}
