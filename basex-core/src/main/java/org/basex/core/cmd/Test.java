package org.basex.core.cmd;

import static org.basex.core.Text.*;

import java.io.*;
import java.util.*;

import org.basex.core.*;
import org.basex.core.users.*;
import org.basex.io.*;
import org.basex.io.serial.*;
import org.basex.query.QueryInfo.*;
import org.basex.query.func.unit.*;

/**
 * Evaluates the 'test' command and processes an input file.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Test extends Command {
  /** Test suite. */
  private Suite suite = new Suite();

  /**
   * Default constructor.
   * @param path input path
   */
  public Test(final String path) {
    super(Perm.ADMIN, false, path);
  }

  @Override
  protected boolean run() {
    final IOFile root = new IOFile(args[0]);
    if(!root.exists()) return error(RES_NOT_FOUND_X, root);

    suite = new Suite();
    try {
      final SerializerOptions sopts = context.options.get(MainOptions.SERIALIZER);
      suite.test(root, context, this).serialize(Serializer.get(out, sopts));
      out.print(NL);

      final StringBuilder sb = new StringBuilder(RESULT).append(COLS);
      add(sb, "test", suite.tests);
      add(sb, "failure", suite.failures);
      add(sb, "error", suite.errors);
      sb.append(suite.skipped).append(' ').append("skipped.");
      return suite.errors + suite.failures == 0 ? info(sb.toString()) : error(sb.toString());
    } catch(final IOException ex) {
      return error(ex);
    }
  }

  /**
   * Returns the results of the tests.
   * @return remarks on the test functions and the positions of errors
   */
  public ArrayList<Remark> remarks() {
    return suite.remarks;
  }

  /**
   * Adds a string to the test summary.
   * @param sb string builder
   * @param string string
   * @param number number
   */
  private static void add(final StringBuilder sb, final String string, final int number) {
    sb.append(number).append(' ').append(string);
    if(number != 1) sb.append('s');
    sb.append(", ");
  }

  @Override
  public boolean updating(final Context ctx) {
    return true;
  }

  @Override
  public void addLocks() {
    jc().locks.writes.addGlobal();
  }
}
