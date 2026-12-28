package org.basex.query;

import static org.basex.util.Token.*;

import org.basex.util.*;

/**
 * This class assembles text strings and tokens required by the XQuery processor
 * implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public interface QueryText {

  // PREFIXES =====================================================================================

  /** XQuery prefix. */ byte[] ADMIN_PREFIX = token("admin");
  /** XQuery prefix. */ byte[] ARCHIVE_PREFIX = token("archive");
  /** XQuery prefix. */ byte[] ARRAY_PREFIX = token("array");
  /** XQuery prefix. */ byte[] BASEX_PREFIX = token("basex");
  /** XQuery prefix. */ byte[] BIN_PREFIX = token("bin");
  /** XQuery prefix. */ byte[] BIT_PREFIX = token("bit");
  /** XQuery prefix. */ byte[] CACHE_PREFIX = token("cache");
  /** XQuery prefix. */ byte[] CLIENT_PREFIX = token("client");
  /** XQuery prefix. */ byte[] CONVERT_PREFIX = token("convert");
  /** XQuery prefix. */ byte[] CRYPTO_PREFIX = token("crypto");
  /** XQuery prefix. */ byte[] CSV_PREFIX = token("csv");
  /** XQuery prefix. */ byte[] DB_PREFIX = token("db");
  /** XQuery prefix. */ byte[] ERR_PREFIX = token("err");
  /** XQuery prefix. */ byte[] EXPERR_PREFIX = token("experr");
  /** XQuery prefix. */ byte[] FETCH_PREFIX = token("fetch");
  /** XQuery prefix. */ byte[] FILE_PREFIX = token("file");
  /** XQuery prefix. */ byte[] FN_PREFIX = token("fn");
  /** XQuery prefix. */ byte[] FT_PREFIX = token("ft");
  /** XQuery prefix. */ byte[] HTML_PREFIX = token("html");
  /** XQuery prefix. */ byte[] HTTP_PREFIX = token("http");
  /** XQuery prefix. */ byte[] INDEX_PREFIX = token("index");
  /** XQuery prefix. */ byte[] INPUT_PREFIX = token("input");
  /** XQuery prefix. */ byte[] INSPECT_PREFIX = token("inspect");
  /** XQuery prefix. */ byte[] JAVA_PREFIX = token("java");
  /** XQuery prefix. */ byte[] JOB_PREFIX = token("job");
  /** XQuery prefix. */ byte[] JSON_PREFIX = token("json");
  /** XQuery prefix. */ byte[] LAZY_PREFIX = token("lazy");
  /** XQuery prefix. */ byte[] LOCAL_PREFIX = token("local");
  /** XQuery prefix. */ byte[] MAP_PREFIX = token("map");
  /** XQuery prefix. */ byte[] MATH_PREFIX = token("math");
  /** XQuery prefix. */ byte[] OUTPUT_PREFIX = token("output");
  /** XQuery prefix. */ byte[] PERM_PREFIX = token("perm");
  /** XQuery prefix. */ byte[] PKG_PREFIX = token("pkg");
  /** XQuery prefix. */ byte[] PROC_PREFIX = token("proc");
  /** XQuery prefix. */ byte[] PROF_PREFIX = token("prof");
  /** XQuery prefix. */ byte[] RANDOM_PREFIX = token("random");
  /** XQuery prefix. */ byte[] REPO_PREFIX = token("repo");
  /** XQuery prefix. */ byte[] REQUEST_PREFIX = token("request");
  /** XQuery prefix. */ byte[] REST_PREFIX = token("rest");
  /** XQuery prefix. */ byte[] SESSION_PREFIX = token("session");
  /** XQuery prefix. */ byte[] SESSIONS_PREFIX = token("sessions");
  /** XQuery prefix. */ byte[] SQL_PREFIX = token("sql");
  /** XQuery prefix. */ byte[] STORE_PREFIX = token("store");
  /** XQuery prefix. */ byte[] STRING_PREFIX = token("string");
  /** XQuery prefix. */ byte[] UNIT_PREFIX = token("unit");
  /** XQuery prefix. */ byte[] UPDATE_PREFIX = token("update");
  /** XQuery prefix. */ byte[] USER_PREFIX = token("user");
  /** XQuery prefix. */ byte[] UTIL_PREFIX = token("util");
  /** XQuery prefix. */ byte[] VALIDATE_PREFIX = token("validate");
  /** XQuery prefix. */ byte[] WEB_PREFIX = token("web");
  /** XQuery prefix. */ byte[] WEBDAV_PREFIX = token("webdav");
  /** XQuery prefix. */ byte[] WS_PREFIX = token("ws");
  /** XQuery prefix. */ byte[] XQ_PREFIX = token("xq");
  /** XQuery prefix. */ byte[] XQUERY_PREFIX = token("xquery");
  /** XQuery prefix. */ byte[] XS_PREFIX = token("xs");
  /** XQuery prefix. */ byte[] XSI_PREFIX = token("xsi");
  /** XQuery prefix. */ byte[] XSLT_PREFIX = token("xslt");

  // URIS =========================================================================================

  /** W3 URI. */ String W3_URL = "http://www.w3.org";
  /** W3 URI. */ byte[] XML_URI = token(W3_URL + "/XML/1998/namespace");
  /** W3 URI. */ byte[] FN_URI = token(W3_URL + "/2005/xpath-functions");
  /** W3 URI. */ byte[] MATH_URI = token(W3_URL + "/2005/xpath-functions/math");
  /** W3 URI. */ byte[] XMLNS_URI = token(W3_URL + "/2000/xmlns/");
  /** W3 URI. */ byte[] LOCAL_URI = token(W3_URL + "/2005/xquery-local-functions");
  /** W3 URI. */ byte[] XS_URI = token(W3_URL + "/2001/XMLSchema");
  /** W3 URI. */ byte[] XSI_URI = token(W3_URL + "/2001/XMLSchema-instance");
  /** W3 URI. */ byte[] OUTPUT_URI = token(W3_URL + "/2010/xslt-xquery-serialization");
  /** W3 URI. */ byte[] ERROR_URI = token(W3_URL + "/2005/xqt-errors");
  /** W3 URI. */ byte[] MAP_URI = token(W3_URL + "/2005/xpath-functions/map");
  /** W3 URI. */ byte[] ARRAY_URI = token(W3_URL + "/2005/xpath-functions/array");
  /** W3 URI. */ byte[] XQ_URI = token(W3_URL + "/2012/xquery");
  /** W3 URI. */ byte[] COLLATION_URI = concat(FN_URI, token("/collation/codepoint"));

  /** EXPath URI. */ String EXPATH_URL = "http://expath.org/ns/";
  /** EXPath URI. */ byte[] BIN_URI = token(EXPATH_URL + "binary");
  /** EXPath URI. */ byte[] CRYPTO_URI = token(EXPATH_URL + "crypto");
  /** EXPath URI. */ byte[] FILE_URI = token(EXPATH_URL + "file");
  /** EXPath URI. */ byte[] HTTP_URI = token(EXPATH_URL + "http-client");
  /** EXPath URI. */ byte[] PKG_URI = token(EXPATH_URL + "pkg");
  /** EXPath URI. */ byte[] EXPERROR_URI = token(EXPATH_URL + "error");

  /** EXQuery URI. */ String EXQUERY_URL = "http://exquery.org/ns/";
  /** EXQuery URI. */ byte[] REQUEST_URI = token(EXQUERY_URL + "request");
  /** EXQuery URI. */ byte[] REST_URI = token(EXQUERY_URL + "restxq");

  /** BaseX URI. */ String BASEX_URL = "http://" + Prop.PROJECT + ".org";
  /** BaseX URI. */ byte[] BASEX_URI = token(BASEX_URL);

  /** BaseX URI. */ String BXMODULES_URL = BASEX_URL + "/modules/";
  /** BaseX URI. */ byte[] ADMIN_URI = token(BXMODULES_URL + "admin");
  /** BaseX URI. */ byte[] ARCHIVE_URI = token(BXMODULES_URL + "archive");
  /** BaseX URI. */ byte[] BIT_URI = token(BXMODULES_URL + "bit");
  /** BaseX URI. */ byte[] CACHE_URI = token(BXMODULES_URL + "cache");
  /** BaseX URI. */ byte[] CLIENT_URI = token(BXMODULES_URL + "client");
  /** BaseX URI. */ byte[] CONVERT_URI = token(BXMODULES_URL + "convert");
  /** BaseX URI. */ byte[] CSV_URI = token(BXMODULES_URL + "csv");
  /** BaseX URI. */ byte[] DB_URI = token(BXMODULES_URL + "db");
  /** BaseX URI. */ byte[] FETCH_URI = token(BXMODULES_URL + "fetch");
  /** BaseX URI. */ byte[] FT_URI = token(BXMODULES_URL + "ft");
  /** BaseX URI. */ byte[] HTML_URI = token(BXMODULES_URL + "html");
  /** BaseX URI. */ byte[] INDEX_URI = token(BXMODULES_URL + "index");
  /** BaseX URI. */ byte[] INPUT_URI = token(BXMODULES_URL + "input");
  /** BaseX URI. */ byte[] INSPECT_URI = token(BXMODULES_URL + "inspect");
  /** BaseX URI. */ byte[] JAVA_URI = token(BXMODULES_URL + "java");
  /** BaseX URI. */ byte[] JOB_URI = token(BXMODULES_URL + "job");
  /** BaseX URI. */ byte[] JSON_URI = token(BXMODULES_URL + "json");
  /** BaseX URI. */ byte[] LAZY_URI = token(BXMODULES_URL + "lazy");
  /** BaseX URI. */ byte[] PERM_URI = token(BXMODULES_URL + "perm");
  /** BaseX URI. */ byte[] PROC_URI = token(BXMODULES_URL + "proc");
  /** BaseX URI. */ byte[] PROF_URI = token(BXMODULES_URL + "prof");
  /** BaseX URI. */ byte[] RANDOM_URI = token(BXMODULES_URL + "random");
  /** BaseX URI. */ byte[] REPO_URI = token(BXMODULES_URL + "repo");
  /** BaseX URI. */ byte[] SQL_URI = token(BXMODULES_URL + "sql");
  /** BaseX URI. */ byte[] SESSION_URI = token(BXMODULES_URL + "session");
  /** BaseX URI. */ byte[] SESSIONS_URI = token(BXMODULES_URL + "sessions");
  /** BaseX URI. */ byte[] STORE_URI = token(BXMODULES_URL + "store");
  /** BaseX URI. */ byte[] STRING_URI = token(BXMODULES_URL + "string");
  /** BaseX URI. */ byte[] UNIT_URI = token(BXMODULES_URL + "unit");
  /** BaseX URI. */ byte[] UPDATE_URI = token(BXMODULES_URL + "update");
  /** BaseX URI. */ byte[] USER_URI = token(BXMODULES_URL + "user");
  /** BaseX URI. */ byte[] UTIL_URI = token(BXMODULES_URL + "util");
  /** BaseX URI. */ byte[] VALIDATE_URI = token(BXMODULES_URL + "validate");
  /** BaseX URI. */ byte[] WEB_URI = token(BXMODULES_URL + "web");
  /** BaseX URI. */ byte[] WEBDAV_URI = token(BXMODULES_URL + "webdav");
  /** BaseX URI. */ byte[] WS_URI = token(BXMODULES_URL + "ws");
  /** BaseX URI. */ byte[] XQUERY_URI = token(BXMODULES_URL + "xquery");
  /** BaseX URI. */ byte[] XSLT_URI = token(BXMODULES_URL + "xslt");

  /** "Any" URI. */ byte[] ANY_URI = token("##any");

  // QUERY PLAN ===================================================================================

  /** Query Info. */ String OP = "op";
  /** Query Info. */ String VAR = "var";
  /** Query Info. */ String INDEX = "index";
  /** Query Info. */ String NAME = "name";
  /** Query Info. */ String DIR = "dir";
  /** Query Info. */ String PRE = "pre";
  /** Query Info. */ String SIZE = "size";
  /** Query Info. */ String STRUCT_SIZE = "struct-size";
  /** Query Info. */ String SHAPE = "shape";
  /** Query Info. */ String AXIS = "axis";
  /** Query Info. */ String TEST = "test";
  /** Query Info. */ String MIN = "min";
  /** Query Info. */ String MAX = "max";
  /** Query Info. */ String INCLUDE_MIN = "include-min";
  /** Query Info. */ String INCLUDE_MAX = "include-max";
  /** Query Info. */ String INF = "inf";
  /** Query Info. */ String TAILCALL = "tailCall";
  /** Query Info. */ String ENTRIES = "entries";
  /** Query Info. */ String DATABASE = "database";
  /** Query Info. */ String ITERATIVE = "iterative";
  /** Query Info. */ String SINGLE = "single";
  /** Query Info. */ String LINE = "line";
  /** Query Info. */ String COLUMN = "column";
  /** Query Info. */ String PATH = "path";
  /** Query Info. */ String SKIPCOPY = "skipCopy";
  /** Query Info. */ String MODE = "mode";

  /** Query Info. */ String SEP = ", ";
  /** Query Info. */ String DOTS = "...";
  /** Query Info. */ String ARG = "arg";

  // OPTIMIZATIONS ================================================================================

  /** Optimization info. */ String OPTEVALUATE = "evaluate";
  /** Optimization info. */ String OPTREWRITE = "rewrite";
  /** Optimization info. */ String OPTSIMPLIFY = "simplify";
  /** Optimization info. */ String OPTREWRITE_X_X_X = "rewrite %: % -> %";
  /** Optimization info. */ String OPTTO_X_X_X = "rewrite % to %: %";
  /** Optimization info. */ String OPTMERGE_X_X_X = "merge %: % -> %";
  /** Optimization info. */ String OPTREFINED_X_X = "refine parameter types: % -> %";
  /** Optimization info. */ String OPTTYPE_X_X = "remove % type check: %";
  /** Optimization info. */ String OPTTYPEMOVE_X_X = "move % type check inside: %";
  /** Optimization info. */ String OPTNARROW_X_X = "narrow % to %";
  /** Optimization info. */ String OPTFLAT_X_X = "flatten nested %: %";
  /** Optimization info. */ String OPTTCE_X = "mark as tail call: %";
  /** Optimization info. */ String OPTLET_X = "hoist let clause: %";
  /** Optimization info. */ String OPTSWAP_X_X = "swap operands: % -> %";
  /** Optimization info. */ String OPTBRANCHES_X_X = "swap branches: % -> %";
  /** Optimization info. */ String OPTSIMPLE_X_X_X = "simplify %: % -> %";
  /** Optimization info. */ String OPTINLINE_X = "inline %";
  /** Optimization info. */ String OPTINLINE_X_X = "inline % -> %";
  /** Optimization info. */ String OPTREMOVE_X_X = "remove % from %";
  /** Optimization info. */ String OPTMOVE_X_X = "move % clause: %";
  /** Optimization info. */ String OPTPRED_X_X = "rewrite % to predicate: %";
  /** Optimization info. */ String OPTSPLIT_X = "split predicate: %";
  /** Optimization info. */ String OPTVAR_X = "remove unused variable: %";
  /** Optimization info. */ String OPTSTEP_X = "remove step without results: %";
  /** Optimization info. */ String OPTPATH_X = "remove path without results: %";
  /** Optimization info. */ String OPTINDEX_X_X = "apply % index for %";
  /** Optimization info. */ String OPTFILTER_X_X = "apply % filter for %";
  /** Optimization info. */ String OPTNORESULTS_X = "no index results: %";
  /** Optimization info. */ String OPTUNROLL_X = "unroll: %";
  /** Optimization info. */ String OPTEXIT_X = "enable early exit: %";
  /** Optimization info. */ String OPTVALUES_X = "read values from database table if possible: %";
  /** Optimization info. */ String OPTOPEN_X = "open database \"%\"";
  /** Optimization info. */ String OPTCOND_X_X = "condition is always %: %";
  /** Optimization info. */ String OPTCASE_X = "case never matches: %";
  /** Optimization info. */ String OPTNOINDEX_X_X = "no index access for %: %";

  /** No index access. */ String IDXMISSING_X = "% index does not exist";
  /** No index access. */ String IDXNAME_X = "name is not included in % index";
  /** No index access. */ String IDXKIND_X = "% index does not support these nodes";
  /** No index access. */ String IDXOUTDATED = "database is outdated and needs to be optimized";
  /** No index access. */ String IDXUNKNOWN = "database is unknown at compile time";
  /** No index access. */ String IDXMIXED = "elements may have child elements";
  /** No index access. */ String IDXWILDCARD = "elements are addressed by a wildcard";
  /** No index access. */ String IDXEMPTY = "empty strings are not indexed";
  /** No index access. */ String IDXLENGTH = "string is too long";
  /** No index access. */ String IDXMAXCATS = "too many distinct integers (see MAXCATS)";
  /** No index access. */ String IDXSTRING = "value is no string";
  /** No index access. */ String IDXTYPE = "value may not be a string";
  /** No index access. */ String IDXCONTEXT = "value depends on context or is nondeterministic";
  /** No index access. */ String IDXCOLLATION = "collation is not supported";
  /** No index access. */ String IDXVALUECMP = "value comparison with possibly multiple items";
  /** No index access. */ String IDXOPTIONS = "match options differ from those of the index";
  /** No index access. */ String IDXPOSITION = "step has positional predicates";

  /** Profiling info. */ String PROFCALLS_X_X_X = "%, % (self: %)";
  /** Profiling info. */ String PROFUNCALLED = "Not called";

  // MISCELLANEOUS ================================================================================

  /** JTree. */ byte[] JTREE = token("jtree");
  /** Sequence. */ String SEQUENCE = "sequence";

  /** Base token. */ byte[] BASE = token("base");
  /** Status token. */ byte[] STATUS = token("status");
  /** Language attribute. */ byte[] XML_LANG = token("xml:lang");

  /** Java prefix. */ String JAVA_PREFIX_COLON = "java:";
  /** Java keyword: new. */ String JAVA_NEW = "new";
}
