package org.basex.core.cmd;

import static org.basex.core.Text.*;

import java.io.*;

import org.basex.core.*;
import org.basex.core.users.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.basex.util.options.*;

/**
 * Evaluates the 'info' command and returns general database information.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Info extends AInfo {
  /**
   * Default constructor.
   */
  public Info() {
    super(false);
  }

  @Override
  protected boolean run() throws IOException {
    out.print(info(context, options, context.user().has(Perm.ADMIN)));
    return true;
  }

  @Override
  public void addLocks() {
    // no locks needed
  }

  /**
   * Creates a database information string.
   * @param context database context
   * @param opts main options
   * @param admin include global options
   * @return info string
   */
  public static String info(final Context context, final MainOptions opts, final boolean admin) {
    final TokenBuilder tb = new TokenBuilder();
    tb.add(GENERAL_INFO + COL + NL);
    info(tb, INFO_VERSION, Prop.VERSION);

    info(tb, INFO_USED_MEM, Performance.formatMemory());

    if(admin) {
      final StaticOptions sopts = context.soptions;
      tb.add(NL + GLOBAL_OPTIONS + COL + NL);
      for(final Option<?> o : sopts) info(tb, o.name(), sopts.get(o));
    }

    tb.add(NL + LOCAL_OPTIONS + NL);
    for(final Option<?> o : opts) info(tb, o.name(), opts.get(o));

    final StringList found = new StringList(), missing = new StringList();
    for(final ExternalLib lib : ExternalLib.values()) {
      if(lib.edition()) continue;
      if(lib.available()) found.add(lib.best().toString());
      else missing.add(lib.toString());
    }
    tb.add(NL + LIBRARIES + NL);
    info(tb, AVAILABLE, String.join(", ", found.finish()));
    info(tb, MISSING, String.join(", ", missing.finish()));
    return tb.toString();
  }
}
