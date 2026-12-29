package org.basex.query.func.fn;

import static org.basex.query.QueryError.*;

import java.util.*;
import java.util.regex.*;

import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.func.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.seq.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.basex.util.options.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class FnParseUri extends StandardFunc {
  /** URI options. */
  public static final class UriOptions extends Options {
    /** Option. */
    public static final BooleanOption ALLOW_DEPRECATED_FEATURES =
        new BooleanOption("allow-deprecated-features", false);
    /** Option. */
    public static final BooleanOption OMIT_DEFAULT_PORTS =
        new BooleanOption("omit-default-ports", false);
    /** Option. */
    public static final BooleanOption UNC_PATH = new BooleanOption("unc-path", false);
  }

  /** URI part. */
  static final String SCHEME = "scheme";
  /** URI part. */
  static final String HIERARCHICAL = "hierarchical";
  /** URI part. */
  static final String AUTHORITY = "authority";
  /** URI part. */
  static final String USERINFO = "userinfo";
  /** URI part. */
  static final String HOST = "host";
  /** URI part. */
  static final String PORT = "port";
  /** URI part. */
  static final String PATH = "path";
  /** URI part. */
  static final String QUERY = "query";
  /** URI part. */
  static final String FRAGMENT = "fragment";
  /** URI part. */
  static final String PATH_SEGMENTS = "path-segments";
  /** URI part. */
  static final String QUERY_PARAMETERS = "query-parameters";

  /** Non-hierarchical schemes. */
  static final Set<String> NON_HIERARCHICAL = Set.of("jar", "mailto", "news", "tag", "tel", "urn");
  /** Scheme/port mappings. */
  static final Map<String, Long> PORTS = Map.of(
      "http", 80L, "https", 443L, "ftp", 21L, "ssh", 22L);

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    final String value = toStringOrNull(arg(0), qc);
    final UriOptions options = toOptions(qc);
    if(value == null) return Empty.VALUE;

    String string = value.replace('\\', '/'), fragment = "", query = "", scheme = "";
    String filepath = "", authority = "", userinfo = "", host = "", path;

    // strip off the fragment identifier and any query
    final Regex r = new Regex();
    if(r.has(string, "^(.*?)#(.*)$")) {
      string = r.group(1);
      fragment = XMLToken.decodeUri(r.group(2));
    }
    if(r.has(string, "^(.*?)\\?(.*)$")) {
      string = r.group(1);
      query = r.group(2);
    }

    // attempt to identify the scheme
    if(r.has(string, "^([a-zA-Z][-+.A-Za-z0-9]+):(.*)$")) {
      scheme = r.group(1);
      string = r.group(2);
    }
    boolean absolute = !scheme.isEmpty() && fragment.isEmpty();

    if(scheme.isEmpty() || scheme.equalsIgnoreCase(IO.FILESCHEME)) {
      if(r.has(string, "^/*([a-zA-Z][:|].*)$")) {
        scheme = IO.FILESCHEME;
        string = '/' + r.group(1).replaceAll("^(.)\\|", "$1:");
      } else if(options.get(UriOptions.UNC_PATH)) {
        scheme = IO.FILESCHEME;
      }
    }

    // determine if the URI is hierarchical
    final Item hierarchical = NON_HIERARCHICAL.contains(scheme) ? Bln.FALSE :
      string.isEmpty() ? Empty.VALUE : Bln.get(string.startsWith("/"));
    if(hierarchical == Bln.FALSE) absolute = false;

    // identify the remaining components
    if(scheme.equalsIgnoreCase(IO.FILESCHEME)) {
      if(options.get(UriOptions.UNC_PATH) && r.has(string, "^/*(//[^/].*)$")) {
        string = r.group(1);
        filepath = string;
      } else if(r.has(string, "^/+[A-Za-z]:/.*$")) {
        string = string.replaceAll("^/+", "/");
        filepath = string.replaceAll("^/", "");
      } else {
        string = string.replaceAll("^/+", "/");
        filepath = string;
      }
    } else if(hierarchical == Bln.TRUE) {
      if(r.has(string, "^//([^/]+)$")) {
        authority = r.group(1);
        string = "";
      } else if(r.has(string, "^//([^/]*)(/.*)$")) {
        authority = r.group(1);
        string = r.group(2);
      }
    }

    // parse userinfo
    if(r.has(authority, "^(([^@]*)@)(.*)(:([^:]*))?$")) {
      userinfo = r.group(2);
      if(!options.get(UriOptions.ALLOW_DEPRECATED_FEATURES) && userinfo.contains(":")) {
        userinfo = "";
      }
    }
    // parse host and port (an IPv6/IPvFuture address may contain a colon)
    String port = null;
    if(r.has(authority, "^(([^@]*)@)?(\\[[^\\]]*\\])(:([^:]*))?$")) {
      host = r.group(3);
      port = r.group(5);
    } else if(r.has(authority, "^(([^@]*)@)?\\[.*$")) {
      throw PARSE_URI_X.get(info, value);
    } else if(r.has(authority, "^(([^@]*)@)?([^:]+)(:([^:]*))?$")) {
      host = r.group(3);
      port = r.group(5);
    }
    Item prt = Empty.VALUE;
    if(port != null) {
      final long p = Strings.toInt(port);
      prt = omitPort(p, scheme, options) ? Empty.VALUE : Itr.get(p);
    }

    path = string;
    if(filepath.isEmpty() && (scheme.isEmpty() || scheme.equalsIgnoreCase(IO.FILESCHEME))) {
      filepath = string;
    }

    final TokenList segments = new TokenList();
    if(!string.isEmpty()) {
      for(final String s : string.split("/", -1)) segments.add(XMLToken.decodeUri(s));
    }

    XQMap queries = XQMap.empty();
    if(!query.isEmpty()) {
      for(final String q : query.split("&")) {
        final int eq = q.indexOf('=');
        final Str key = eq == -1 ? Str.EMPTY :
          Str.get(XMLToken.decodeUri(q.substring(0, eq), true));
        final Str val = Str.get(XMLToken.decodeUri(q.substring(eq + 1), true));
        queries = queries.put(key, queries.get(key).append(val, qc));
      }
    }
    filepath = XMLToken.decodeUri(filepath);

    return XQMap.get(Records.URI_STRUCTURE.get(),
      toValue(value), toValue(scheme), absolute ? Bln.TRUE : Empty.VALUE, toValue(hierarchical),
      toValue(authority), toValue(userinfo), toValue(host), toValue(prt),
      toValue(path), toValue(query), toValue(fragment), toValue(StrSeq.get(segments)),
      toValue(queries), toValue(filepath));
  }

  /**
   * Returns the value for a record field.
   * @param value value object (a string or a value)
   * @return field value
   */
  static Value toValue(final Object value) {
    final Value v = value instanceof final Value vl ? vl : value.toString().isEmpty() ?
        Empty.VALUE : Str.get(value.toString());
    return v.isEmpty() || v == XQMap.empty() ? Empty.VALUE : v;
  }

  /**
   * Checks if the port can be omitted.
   * @param port port
   * @param scheme scheme
   * @param options options
   * @return result of check
   */
  static boolean omitPort(final long port, final String scheme, final UriOptions options) {
    return options.get(UriOptions.OMIT_DEFAULT_PORTS) &&
        Objects.equals(PORTS.get(scheme), port);
  }

  /** Helper class for regex matching. */
  private static final class Regex {
    /** Current matcher. */
    private Matcher m;

    /**
     * Checks if the input contains a match of the regular expression.
     * @param input input
     * @param regex regular expression
     * @return result of check
     */
    boolean has(final String input, final String regex) {
      m = Pattern.compile(regex).matcher(input);
      return m.find();
    }

    /**
     * Returns the specified group.
     * @param i index
     * @return string
     */
    String group(final int i) {
      return m.group(i);
    }
  }
}
