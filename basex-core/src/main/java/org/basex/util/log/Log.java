package org.basex.util.log;

import java.io.*;
import java.time.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;

import org.basex.core.*;
import org.basex.core.users.*;
import org.basex.io.*;
import org.basex.query.*;
import org.basex.util.*;
import org.basex.util.options.*;

/**
 * This class processes log entries. The log format:
 * <ul>
 *   <li><b>Time</b>: timestamp (format: {@code xs:time})</li>
 *   <li><b>Address</b>: host name and port of the requesting client</li>
 *   <li><b>User</b>: username</li>
 *   <li><b>Type</b>: Type of log message: REQUEST, OK or ERROR</li>
 *   <li><b>Info</b>: Log message</li>
 *   <li><b>Performance</b>: Measured time in milliseconds</li>
 * </ul>
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Log implements QueryTracer {
  /** Server string. */
  private static final String SERVER = "SERVER";
  /** Whitespace sequences. */
  private static final Pattern WS = Pattern.compile("\\s+");

  /** Static options. */
  private final StaticOptions sopts;
  /** Log messages to exclude. */
  private final Pattern exclude;
  /** Log messages to cut. */
  private final Pattern cut;
  /** Cached filtered entries. */
  private final HashMap<String, Long> cache = new HashMap<>();
  /** Mask IP address. */
  private final boolean maskip;
  /** Maximum length of log messages. */
  private final int maxLen;

  /** Log targets (can be {@code null}). */
  private Set<LogTarget> targets;
  /** Current (daily) log file (can be {@code null}). */
  volatile LogFile file;

  /**
   * Constructor.
   * @param sopts static options
   */
  public Log(final StaticOptions sopts) {
    this.sopts = sopts;

    final Function<StringOption, Pattern> pattern = option -> {
      final String value = sopts.get(option);
      try {
        return value.isEmpty() ? null : Pattern.compile(value);
      } catch(final IllegalArgumentException ex) {
        Util.debug(ex);
        Util.errln("Invalid % pattern: %", option, value);
      }
      return null;
    };
    exclude = pattern.apply(StaticOptions.LOGEXCLUDE);
    cut = pattern.apply(StaticOptions.LOGCUT);
    maxLen = sopts.get(StaticOptions.LOGMSGMAXLEN);
    maskip = sopts.get(StaticOptions.LOGMASKIP);
  }

  /**
   * Returns a log file for the specified name (current or new instance).
   * @param name name of log file
   * @return log file, or {@code null} if it does not exist
   */
  public LogFile file(final String name) {
    LogFile lf = file;
    if(lf == null || !lf.valid(name)) lf = new LogFile(name, sopts.logPath());
    return lf.exists() ? lf : null;
  }

  /**
   * Writes a server entry to the log file.
   * @param type log type
   * @param info info string (can be {@code null})
   */
  public void writeServer(final LogType type, final String info) {
    write(type, info, null, null, (String) null);
  }

  /**
   * Writes an entry to the log file.
   * @param type type ({@link LogType}, HTTP status code or custom string)
   * @param info info string (can be {@code null})
   * @param perf performance object (can be {@code null})
   * @param ctx database context
   */
  public void write(final Object type, final String info, final Performance perf,
      final Context ctx) {
    write(type, info, perf, ctx.clientAddress(), ctx);
  }

  /**
   * Writes an entry to the log file.
   * @param type type ({@link LogType}, HTTP status code or custom string)
   * @param info info string (can be {@code null})
   * @param perf performance object (can be {@code null})
   * @param address address/source (can be {@code null})
   * @param ctx database context
   */
  public void write(final Object type, final String info, final Performance perf,
      final String address, final Context ctx) {
    write(type, info, perf != null ? perf.toString() : null, address, ctx.clientName());
  }

  /**
   * Writes an entry with a measured runtime to the log file.
   * @param type type ({@link LogType}, HTTP status code or custom string)
   * @param info info string (can be {@code null})
   * @param nano runtime in nanoseconds
   * @param address address/source (can be {@code null})
   * @param ctx database context
   */
  public void write(final Object type, final String info, final long nano,
      final String address, final Context ctx) {
    write(type, info, Performance.formatNano(nano), address, ctx.clientName());
  }

  /**
   * Writes an entry to the log file.
   * @param type type ({@link LogType}, HTTP status code or custom string)
   * @param info info string (can be {@code null})
   * @param runtime formatted runtime (can be {@code null})
   * @param address address/source ({@code SERVER} is written if value is {@code null})
   * @param user user ({@code admin} is written if value is {@code null})
   */
  private synchronized void write(final Object type, final String info, final String runtime,
      final String address, final String user) {

    if(noTargets()) return;

    String inf = normalize(info);
    if(exclude(type, inf, address)) return;

    // normalize info string
    if(cut != null) inf = cut.matcher(inf).replaceAll("");
    final int len = inf.codePointCount(0, inf.length());
    if(len > maxLen) inf = inf.substring(0, inf.offsetByCodePoints(0, maxLen)) + "...";

    String addr = address == null ? SERVER : address.substring(address.startsWith("/") ? 1 : 0);
    if(maskip) {
      // examples for input strings:
      // IPv4: 192.128.0.1:54321
      // IPv6: [2001:db8:abcd:0012:0000:0000:1234:5678]:54321
      addr = addr.replaceAll("\\.\\d+:", ".0:").replaceAll("(\\w*:\\w*:\\w*)(:\\w*){5}", "$1::");
    }

    final LogEntry entry = new LogEntry();
    entry.date = LocalDateTime.now();
    entry.time = DateTime.TIME.format(entry.date);
    entry.address = addr;
    // tabs and newlines would break the columns of the log file
    entry.user = user != null ? normalize(user) : UserText.ADMIN;
    entry.type = type.toString();
    entry.info = inf;
    entry.runtime = runtime;

    // write log entry to requested targets
    for(final LogTarget target : targets) {
      try {
        target.write(this, entry);
      } catch(final IOException ex) {
        Util.stack(ex);
      }
    }
  }

  /**
   * Checks if logging is requested. Initializes the log targets if not done yet
   * (not part of the constructor to consider command-line arguments).
   * @return result of check
   */
  private boolean noTargets() {
    if(targets == null) {
      final String log = sopts.get(StaticOptions.LOG);
      final Set<LogTarget> set = EnumSet.noneOf(LogTarget.class);
      for(final String target : log.trim().toUpperCase(Locale.ENGLISH).split("\\s*,\\s*")) {
        final Boolean enable = Strings.toBoolean(target);
        if(enable == null) {
          for(final LogTarget lt : LogTarget.values()) {
            if(target.equals(lt.name())) set.add(lt);
          }
        } else if(enable) {
          set.add(LogTarget.DATA);
        } else {
          set.clear();
          break;
        }
      }
      targets = set;
    }
    return targets.isEmpty();
  }

  /**
   * Checks if a log entry is filtered out.
   * Maintains a cache to filter out matching log entries.
   * @param type type ({@link LogType}, HTTP status code or custom string)
   * @param info info string (can be {@code null})
   * @param address address/source ({@code SERVER} is written if value is {@code null})
   * @return result of check
   */
  private boolean exclude(final Object type, final String info, final String address) {
    if(exclude == null) return false;

    final boolean found = exclude.matcher(info).find();

    // the entry that concludes an excluded request is excluded as well (see AdminLogs#logs)
    if(address != null) {
      final long ms = System.currentTimeMillis();
      cache.values().removeIf(time -> ms - time >= 3_600_000);
      if(type == LogType.REQUEST) {
        if(found) cache.put(address, ms);
        else cache.remove(address);
      } else if(type == LogType.OK || type == LogType.ERROR || type.toString().matches("\\d+")) {
        if(cache.remove(address) != null) return true;
      }
    }
    return found;
  }

  /**
   * Normalizes a string to a single line.
   * @param string string (can be {@code null})
   * @return normalized string
   */
  private static String normalize(final String string) {
    return string != null ? WS.matcher(string.trim()).replaceAll(" ") : "";
  }

  /**
   * Closes the log file.
   */
  public synchronized void close() {
    try {
      if(file != null) file.close();
    } catch(final IOException ex) {
      Util.stack(ex);
    } finally {
      file = null;
    }
  }

  /**
   * Returns the dates and sizes of all log files, most recent first.
   * @return dates and sizes
   */
  public Map<String, Long> files() {
    final TreeMap<String, Long> files = new TreeMap<>(Comparator.reverseOrder());
    sopts.logPath().children((name, attrs) -> {
      if(name.endsWith(IO.LOGSUFFIX)) files.put(name.replace(IO.LOGSUFFIX, ""), attrs.size());
    });
    return files;
  }

  /**
   * Writes an entry to the daily database log file.
   * @param entry log entry
   * @throws IOException I/O exception
   */
  public void write(final LogEntry entry) throws IOException {
    final String name = DateTime.DATE.format(entry.date);
    if(file != null && !file.valid(name)) close();
    if(file == null) file = LogFile.create(name, sopts.logPath());
    try {
      file.write(Token.token(entry + Prop.NL));
    } catch(final IOException ex) {
      // stream may be invalid (e.g. after a drive was disconnected): reopen file with next entry
      close();
      throw ex;
    }
  }

  @Override
  public void printTrace(final String message) {
    writeServer(LogType.TRACE, message);
  }

  @Override
  public boolean cacheTrace() {
    return false;
  }

  @Override
  public boolean moreTraces(final int count) {
    return count <= 100;
  }
}
