package org.basex.core;

import static org.basex.core.Lang.*;

import org.basex.core.parse.Commands.CmdAlter;
import org.basex.core.parse.Commands.CmdBinary;
import org.basex.core.parse.Commands.CmdCreate;
import org.basex.core.parse.Commands.CmdDrop;
import org.basex.core.parse.Commands.CmdIndex;
import org.basex.core.parse.Commands.CmdIndexInfo;
import org.basex.core.parse.Commands.CmdInfo;
import org.basex.core.parse.Commands.CmdPerm;
import org.basex.core.parse.Commands.CmdRepo;
import org.basex.core.parse.Commands.CmdShow;
import org.basex.util.*;

/**
 * This class contains internationalized text strings, which are used throughout the project.
 * If this class is called first, the Strings are initialized by the {@link Lang} class.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public interface Text {

  // FIXED STRINGS ================================================================================

  /** Title and version. */
  String TITLE = Prop.NAME + ' ' + Prop.VERSION;
  /** Public URL (used in the GUI). */
  String PUBLIC_URL = "https://" + Prop.PROJECT + ".org";
  /** URL of the community page. */
  String COMMUNITY_URL = PUBLIC_URL + "/open-source/";
  /** URL of the update page. */
  String UPDATE_URL = PUBLIC_URL + "/download/";
  /** URL of the documentation. */
  String DOCS_URL = "https://docs." + Prop.PROJECT + ".org";
  /** Files URL. */
  String FILES_URL = "https://files." + Prop.PROJECT + ".org";
  /** Version URL. */
  String VERSION_URL = FILES_URL + "/version.txt";
  /** Repository URL. */
  String REPO_URL = FILES_URL + "/modules";
  /** Mail. */
  String MAILING_LIST = Prop.PROJECT + "-talk@mailman.uni-konstanz.de";

  /** Main author. */
  String AUTHOR = "Christian Grün";
  /** Co-authors (1). */
  String AUTHORS = "Michael Seiferle, Alexander Holupirek, Gunther Rademacher, Sabine Teubner, "
      + "Dominik Abend, Marc H. Scholl";

  /** Entity. */
  String ORGANIZATION = Prop.NAME + " Team";
  /** Copyright info. */
  String COPYRIGHT = "\u00A9 " + ORGANIZATION;

  /** New line. */
  String NL = Prop.NL;
  /** Colon. */
  String COL = ":";
  /** Colon/space. */
  String COLS = ": ";
  /** Dot. */
  String DOT = ".";
  /** Dots. */
  String DOTS = "...";
  /** Ellipsis (GUI). */
  String ELLIPSIS = "\u2026";
  /** List. */
  String LI = "- ";

  /** OK Keyword. */
  String OK = "OK";
  /** ON flag. */
  String ON = "ON";
  /** OFF flag. */
  String OFF = "OFF";
  /** Yes flag. */
  String YES = "yes";
  /** No flag. */
  String NO = "no";
  /** True flag. */
  String TRUE = "true";
  /** False flag. */
  String FALSE = "false";

  /** Local (standalone) mode. */
  String S_STANDALONE = "Standalone";
  /** Start information. */
  String  S_LOCALINFO =
    " [options...] [input]" + NL +
    "  [input]     XQuery or command file, or query string" + NL +
    "  -b<var>     Bind query variable (name=value)" + NL +
    "  -c<input>   Execute commands from file or string" + NL +
    "  -C<file>    Execute command script file" + NL +
    "  -d          Toggle debugging output" + NL +
    "  -i<input>   Bind file or database to context" + NL +
    "  -I<input>   Bind input string to context" + NL +
    "  -o<path>    Write output to local file" + NL +
    "  -O<option>  Set option (name=value)" + NL +
    "  -q<expr>    Execute XQuery expression" + NL +
    "  -Q<file>    Execute XQuery file" + NL +
    "  -r<num>     Run query multiple times" + NL +
    "  -R          Toggle query execution" + NL +
    "  -s<param>   Set serialization parameter (name=value)" + NL +
    "  -t[path]    Run tests in file or directory" + NL +
    "  -T          Toggle output of function profile" + NL +
    "  -u          Toggle updates in original files" + NL +
    "  -v          Toggle output of progress info" + NL +
    "  -V          Toggle detailed query output" + NL +
    "  -w          Toggle whitespace stripping" + NL +
    "  -W          Enable indentation with whitespace" + NL +
    "  -x          Toggle output of query plan" + NL +
    "  -z          Toggle output of query result";

  /** Client mode. */
  String S_CLIENT = "Client";
  /** Client start information. */
  String S_CLIENTINFO =
    " [options...] [input]" + NL +
    "  [input]     XQuery or command file, or query string" + NL +
    "  -b<var>     Bind query variable (name=value)" + NL +
    "  -c<input>   Execute commands from file or string" + NL +
    "  -C<file>    Execute command script file" + NL +
    "  -d          Toggle debugging output" + NL +
    "  -i<input>   Bind file or database to context" + NL +
    "  -I<input>   Bind input string to context" + NL +
    "  -n<name>    Set server (host) name" + NL +
    "  -o<path>    Write output to local file" + NL +
    "  -O<option>  Set option (name=value)" + NL +
    "  -p<port>    Set server port" + NL +
    "  -P<pass>    Specify user password" + NL +
    "  -q<expr>    Execute XQuery expression" + NL +
    "  -Q<file>    Execute XQuery file" + NL +
    "  -r<num>     Run query multiple times" + NL +
    "  -R          Toggle query execution" + NL +
    "  -s<param>   Set serialization parameter (name=value)" + NL +
    "  -T          Toggle output of function profile" + NL +
    "  -U<name>    Specify username" + NL +
    "  -v          Toggle output of progress info" + NL +
    "  -V          Toggle detailed query output" + NL +
    "  -w          Toggle whitespace stripping" + NL +
    "  -W          Enable indentation with whitespace" + NL +
    "  -x          Toggle output of query plan" + NL +
    "  -z          Toggle output of query result";

  /** Server mode. */
  String S_SERVER = "Server";
  /** Server start information. */
  String S_SERVERINFO =
    " [options...] [stop]" + NL +
    "  stop       Stop running server" + NL +
    "  -c<input>  Execute commands from file or string" + NL +
    "  -C<file>   Execute command script file" + NL +
    "  -d         Enable debugging output" + NL +
    "  -n<name>   Set host the server is bound to" + NL +
    "  -p<port>   Set server port" + NL +
    "  -S         Start as service" + NL +
    "  -z         Suppress logging";

  /** GUI mode. */
  String S_GUI = "GUI";
  /** GUI start information. */
  String S_GUIINFO =
    " [options...] [files...]" + NL +
    "  [files]  Open specified files" + NL +
    "  -d  Enable debugging";

  /** HTTP server mode. */
  String S_HTTP_SERVER = "HTTP Server";
  /** HTTP information. */
  String S_HTTPINFO =
    " [options...] [stop]" + NL +
    "  stop       Stop running server" + NL +
    "  -c<input>  Execute commands from file or string" + NL +
    "  -C<file>   Execute command script file" + NL +
    "  -d         Enable debugging output" + NL +
    "  -g         Enable GZIP support" + NL +
    "  -h<port>   Set port of HTTP server" + NL +
    "  -l         Start in local mode (default)" + NL +
    "  -L         Start database server in addition" + NL +
    "  -n<name>   Set host name of database server" + NL +
    "  -p<port>   Set port of database server" + NL +
    "  -s<port>   Specify port to stop HTTP server" + NL +
    "  -S         Start as service" + NL +
    "  -U<name>   Specify username" + NL +
    "  -z         Suppress logging";

  /** Bug info. */
  String S_BUGINFO = "Improper use? Potential bug? Your feedback is welcome:";
  /** Console text. */
  String S_CONSOLE_X = TITLE + " [%]";

  /** Localhost. */
  String S_LOCALHOST = "localhost";

  /** Command keyword. */
  String S_ALL = "ALL";
  /** Command keyword. */
  String S_TO = "TO";
  /** Command keyword. */
  String S_QUERY = "query";
  /** Command keyword. */
  String S_PATH = "path";
  /** Command keyword. */
  String S_INPUT = "input";
  /** Command keyword. */
  String S_NAME = "name";
  /** Command keyword. */
  String S_COMMENT = "comment";
  /** Command keyword. */
  String S_PW = "password";
  /** Command keyword. */
  String S_DIR = "dir";
  /** Command keyword. */
  String S_STOP = "stop";

  /** Index info. */
  String LI_STRUCTURE = LI + "Structure: ";
  /** Index info. */
  String LI_NAMES = LI + "Names: ";
  /** Index info. */
  String LI_SIZE = LI + "Size: ";
  /** Index info. */
  String LI_ENTRIES = LI + "Entries: ";

  /** Index info. */
  String HASH = "Hash";
  /** Index info. */
  String SORTED_LIST = "Sorted List";

  /** Context. */
  String CONTEXT = "Context";

  /** Options error. */
  String OPT_OFFSET_X = "List counter for '%' is invalid.";
  /** Options error. */
  String OPT_BOOLEAN_X_X = "Invalid '%' value '%'; expected: 'yes', 'no', or boolean.";
  /** Options error. */
  String OPT_NUMBER_X_X = "Invalid '%' value '%'; expected: number.";
  /** Options error. */
  String OPT_ONEOF_X_X_X = "Invalid '%' value '%'; expected: one of %.";

  /** log. */
  String PLOTLOG = "log";

  /** File description: XML Documents. */
  String XML_DOCUMENTS = "XML Documents";
  /** File description: XSL Documents. */
  String XSL_DOCUMENTS = "XSL Documents";
  /** File description: JSON Documents. */
  String JSON_DOCUMENTS = "JSON Documents";
  /** File description: HTML Documents. */
  String HTML_DOCUMENTS = "HTML Documents";
  /** File description: Comma-Separated Values. */
  String CSV_DOCUMENTS = "CSV Documents";
  /** File description: Plain Text. */
  String PLAIN_TEXT = "Plain Text";
  /** File description: ZIP Archives. */
  String ZIP_ARCHIVES = "ZIP Archives";
  /** File description: XML Archives. */
  String XML_ARCHIVES = "XML Archives";
  /** File description: Java archives. */
  String JAVA_ARCHIVES = "Java Archives";
  /** File description: XQuery files. */
  String XQUERY_FILES = "XQuery Files";
  /** File description: Command scripts. */
  String BXS_FILES = "Command Scripts";

  /** Stack Trace. */
  String STACK_TRACE = "Stack Trace";

  // SERVER =======================================================================================

  /** Port info. */
  String PORT_X = " (" + lang("port") + ": %).";
  /** Server was started. */
  String SRV_STARTED_PORT_X = lang("srv_started") + PORT_X;
  /** Server was stopped. */
  String SRV_STOPPED_PORT_X = lang("srv_stopped") + PORT_X;
  /** Server is running or permission was denied. */
  String SRV_RUNNING = lang("srv_running") + '.';
  /** Server is running or permission was denied. */
  String SRV_RUNNING_X = lang("srv_running") + PORT_X;
  /** Connection error. */
  String CONNECTION_ERROR = lang("connection_error") + '.';
  /** Connection error. */
  String CONNECTION_ERROR_X = lang("connection_error") + PORT_X;
  /** Unknown host. */
  String UNKNOWN_HOST_X = lang("unknown_host_%");
  /** Timeout exceeded. */
  String TIMEOUT_EXCEEDED = lang("timeout_exceeded");
  /** Access denied. */
  String ACCESS_DENIED_X = lang("access_denied_%");
  /** Username. */
  String USERNAME = lang("username");
  /** Password. */
  String PASSWORD = lang("password");

  // COMMANDS =====================================================================================

  /** Console text. */
  String TRY_MORE_X = lang("try_more_%", "'help'");
  /** Version information. */
  String VERSINFO = lang("version");

  /** Goodbye information. */
  String[] BYE = { lang("bye1"), lang("bye2"), lang("bye3"), lang("bye4") };

  /** Command help. */
  String[] HELPCREATE = {
    "[" + CmdCreate.BACKUP + '|' + CmdCreate.DATABASE + '|' +
    CmdCreate.INDEX + '|' + CmdCreate.USER + "] [...]",
    lang("c_create1"),
    lang("c_create2") + NL +
    LI + CmdDrop.BACKUP + " ([" + S_NAME + "] ([" + S_COMMENT + "])):" + NL +
    "  " + lang("c_create22", S_NAME) + NL +
    LI + CmdCreate.DATABASE + " [" + S_NAME + "] ([" + S_INPUT + "]):"  + NL +
    "  " + lang("c_create21", S_NAME, S_INPUT) + NL +
    LI + CmdCreate.INDEX + " [" + CmdIndex.TEXT + '|' + CmdIndex.ATTRIBUTE + '|' +
      CmdIndex.TOKEN + '|' + CmdIndex.FULLTEXT + "]:" + NL +
    "  " + lang("c_create23") + NL +
    LI + CmdCreate.USER + " [" + S_NAME + "] ([" + S_PW + "]):" + NL +
    "  " + lang("c_create24")
  };

  /** Command help. */
  String[] HELPCOPY = {
    '[' + S_NAME + "] [new" + S_NAME + ']', lang("c_copy1"), lang("c_copy2")
  };

  /** Command help. */
  String[] HELPCHECK = {
    '[' + S_INPUT + ']', lang("c_check1"), lang("c_check2")
  };
  /** Command help. */
  String[] HELPADD = {
    '(' + S_TO + " [" + S_PATH + "]) [" + S_INPUT + ']',
    lang("c_add1"), lang("c_add2", S_INPUT, S_PATH)
  };
  /** Command help. */
  String[] HELPBINARY = {
      "[" + CmdBinary.GET + '|' + CmdBinary.PUT + ']',
    lang("c_binary1"),
    lang("c_binary2") + NL +
    LI + CmdBinary.GET + " [" + S_PATH + "]" + COLS + lang("c_binary21", S_PATH) + NL +
    LI + CmdBinary.PUT + " (" + S_TO + " [" + S_PATH + "]) [" + S_INPUT + ']' + COLS +
      lang("c_binary22", S_PATH)
  };
  /** Command help. */
  String[] HELPGET = {
    '[' + S_PATH + ']', lang("c_get1"), lang("c_get2", S_PATH)
  };
  /** Command help. */
  String[] HELPDELETE = {
    '[' + S_PATH  + ']', lang("c_delete1"), lang("c_delete2")
  };
  /** Command help. */
  String[] HELPOPEN = {
    '[' + S_NAME + "]", lang("c_open1"), lang("c_open2", S_NAME)
  };
  /** Command help. */
  String[] HELPINFO = {
    "([" + CmdInfo.DATABASE + '|' + CmdInfo.INDEX + '|' +
    CmdInfo.STORAGE + "])",
    lang("c_info1"),
    lang("c_info21") + NL +
    LI + lang("c_info22") + NL +
    LI + CmdInfo.DATABASE + COLS + lang("c_info23") + NL +
    LI + CmdInfo.INDEX + " ([" + CmdIndexInfo.TEXT + '|' + CmdIndexInfo.ATTRIBUTE + '|' +
      CmdIndexInfo.TOKEN + '|' + CmdIndexInfo.FULLTEXT + '|' + CmdIndexInfo.PATH + '|' +
      CmdIndexInfo.ELEMNAME + '|' + CmdIndexInfo.ATTRNAME + "])" + COLS + lang("c_info24") + NL +
    LI + CmdInfo.STORAGE + " ([start] ([end]))" + COLS + lang("c_info25")
  };
  /** Command help. */
  String[] HELPCLOSE = {
    "", lang("c_close1"), lang("c_close2")
  };
  /** Command help. */
  String[] HELPLIST = {
    "([" + S_NAME + "] ([" + S_PATH + "]))", lang("c_list1"), lang("c_list2", S_NAME, S_PATH)
  };
  /** Command help. */
  String[] HELPDIR = {
    "([" + S_PATH  + "])", lang("c_dir1"), lang("c_dir2")
  };
  /** Command help. */
  String[] HELPDROP = {
    "[" + CmdDrop.BACKUP + '|' + CmdDrop.DATABASE + '|' +
      CmdDrop.INDEX + '|' + CmdDrop.USER + "] [...]",
    lang("c_drop1"),
    lang("c_drop2") + NL +
    LI + CmdDrop.BACKUP + " ([" + S_NAME + "]):" + NL +
    "  " + lang("c_drop24") + NL +
    LI + CmdDrop.DATABASE + " [" + S_NAME + "]:" + NL +
    "  " + lang("c_drop21") + NL +
    LI + CmdDrop.INDEX + " [" + CmdIndex.TEXT + '|' + CmdIndex.ATTRIBUTE + '|' +
      CmdIndex.TOKEN + '|' + CmdIndex.FULLTEXT + "]:" + NL +
    "  " + lang("c_drop22") + NL +
    LI + CmdDrop.USER + " [" + S_NAME + "] (" + ON + " [pattern]): " + NL +
      "  " + lang("c_drop23")
  };
  /** Command help. */
  String[] HELPEXPORT = {
    '[' + S_PATH + ']', lang("c_export1"), lang("c_export2", S_PATH)
  };
  /** Command help. */
  String[] HELPOPTIMIZE = {
    '(' + S_ALL + ')', lang("c_optimize1"), lang("c_optimize2", S_ALL)
  };

  /** Command help. */
  String[] HELPXQUERY = {
    '[' + S_QUERY + ']', lang("c_xquery1"), lang("c_xquery2")
  };
  /** Command help. */
  String[] HELPFIND = {
    "[keywords]", lang("c_find1"), lang("c_find2")
  };
  /** Command help. */
  String[] HELPFLUSH = {
    "", lang("c_flush1"), lang("c_flush2")
  };
  /** Command help. */
  String[] HELPRUN = {
    "[file]", lang("c_run1"), lang("c_run2", "file")
  };
  /** Command help. */
  String[] HELPTEST = {
    '[' + S_PATH + ']', lang("c_test1"), lang("c_test2", S_PATH)
  };
  /** Command help. */
  String[] HELPEXECUTE = {
    '[' + S_INPUT + ']', lang("c_execute1"), lang("c_execute2", S_INPUT)
  };
  /** Command help. */
  String[] HELPKILL = {
    "[target]", lang("c_kill1"), lang("c_kill2")
  };
  /** Command help. */
  String[] HELPRENAME = {
    '[' + S_PATH  + "] [newpath]", lang("c_rename1"), lang("c_rename2")
  };
  /** Command help. */
  String[] HELPPUT = {
    '[' + S_PATH  + "] [" + S_INPUT + ']',
    lang("c_put1"), lang("c_put2")
  };
  /** Command help. */
  String[] HELPRESTORE = {
    "([" + S_NAME + "(-date)])", lang("c_restore1"), lang("c_restore2")
  };
  /** Command help. */
  String[] HELPSHOW = {
    "[" + CmdShow.BACKUPS + '|' + CmdShow.OPTIONS + '|' + CmdShow.SESSIONS + '|' + CmdShow.USERS +
    ']',
    lang("c_show1"),
    lang("c_show21") + NL +
    LI + CmdShow.BACKUPS + COLS + lang("c_show25") + NL +
    LI + CmdShow.OPTIONS + " ([name])" + COLS + lang("c_show22") + NL +
    LI + CmdShow.SESSIONS + COLS + lang("c_show23") + NL +
    LI + CmdShow.USERS + " (" + ON + " [database])" + COLS + lang("c_show24")
  };
  /** Command help. */
  String[] HELPGRANT = {
    "[" + CmdPerm.NONE + '|' + CmdPerm.READ + '|' + CmdPerm.WRITE + '|' +
    CmdPerm.ADMIN + "] (" + ON + " [pattern]) " + S_TO +
    " [user]",
    lang("c_grant1"),
    lang("c_grant2")
  };
  /** Command help. */
  String[] HELPALTER = {
    "[" + CmdAlter.BACKUP + '|' + CmdAlter.DATABASE + '|' + CmdAlter.PASSWORD + '|' +
      CmdAlter.USER + "] [...]",
    lang("c_alter1"),
    lang("c_alter2") + NL +
    LI + CmdAlter.BACKUP + " [" + S_NAME + "] [newname]" + NL +
    "  " + lang("c_alterbackup") + NL +
    LI + CmdAlter.DATABASE + " [" + S_NAME + "] [newname]" + NL +
    "  " + lang("c_alterdb") + NL +
    LI + CmdAlter.PASSWORD + " [" + S_NAME + "] ([" + S_PW + "])" + NL +
    "  " + lang("c_alterpw") + NL +
    LI + CmdAlter.USER  + " [" + S_NAME + "] [newname]:" + NL +
    "  " + lang("c_alteruser")
  };
  /** Command help. */
  String[] HELPINSPECT = {
    "([" + S_NAME + "])", lang("c_inspect1"), lang("c_inspect2")
  };
  /** Command help. */
  String[] HELPSET = {
    "[option] ([value])", lang("c_set1"), lang("c_set2")
  };
  /** Command help. */
  String[] HELPPASSWORD = {
    "([" + S_PW + "])", lang("c_password1"), lang("c_password2")
  };
  /** Command help. */
  String[] HELPREPO = {
    "[" + CmdRepo.DELETE + '|' + CmdRepo.INSTALL + '|' + CmdRepo.LIST + ']',
    lang("c_repo1"),
    lang("c_repo2") + NL +
    LI + CmdRepo.DELETE + " [" + S_NAME + '|' + S_DIR + "]:" +  NL +
    "  " + lang("c_repo3", S_NAME, S_DIR) + NL +
    LI + CmdRepo.INSTALL + " [" + S_PATH + "]:" + NL +
    "  " + lang("c_repo4", S_PATH) + NL +
    LI + CmdRepo.LIST + ':' + NL +
    "  " + lang("c_repo5")
  };
  /** Command help. */
  String[] HELPHELP = {
    "([command])", lang("c_help1", Prop.NAME), lang("c_help2", "command")
  };
  /** Command help. */
  String[] HELPEXIT = {
    "", lang("c_exit1"), lang("c_exit2", Prop.NAME)
  };

  // COMMAND INFO =================================================================================

  /** Command timing information. */
  String TIME_REQUIRED = lang("time_required");
  /** Command syntax information. */
  String SYNTAX = lang("syntax");
  /** Command execution error. */
  String EXEC_ERROR_X_X = lang("exec_error_%") + COL + NL + '%';

  /** No database error. */
  String NO_DB_OPENED = lang("no_db_opened");
  /** Main memory error. */
  String NO_MAINMEM = lang("no_mainmem");
  /** Out of memory error. */
  String OUT_OF_MEM = lang("out_of_mem");
  /** Interrupted command execution. */
  String INTERRUPTED = lang("interrupted") + DOT;
  /** Chopped result. */
  String CHOPPED = lang("chopped");

  /** Expecting command. */
  String EXPECTING_CMD = lang("expecting_cmd");
  /** Unknown command: %. */
  String UNKNOWN_CMD_X = lang("unknown_cmd_%");
  /** Single command expected. */
  String SINGLE_CMD = lang("single_cmd");
  /** Unknown command: % (try help). */
  String UNKNOWN_TRY_X = UNKNOWN_CMD_X + ' ' + lang("try_%", "'help'");
  /** Try "help [...]" to get... */
  String TRY_SPECIFIC_X = lang("try_specific_%", "HELP [...]") + NL;
  /** Unknown command: % (similar: %). */
  String UNKNOWN_SIMILAR_X_X = UNKNOWN_CMD_X + ' ' + lang("similar_cmd_%");

  // CREATE COMMAND ===============================================================================

  /** Create database question. */
  String CREATE_DB_FILE = lang("create_db_file");
  /** Create database information. */
  String CREATING_DB = lang("creating_db");
  /** Create index information. */
  String CREATING_INDEXES = lang("creating_indexes");
  /** Possible corruption. */
  String DB_CORRUPT = lang("db_corrupt");
  /** Command was canceled. */
  String COMMAND_CANCELED = lang("command_canceled");
  /** Create database information. */
  String NODES_PARSED_X_X = " \"%\" (" + lang("nodes_parsed_%") + ')';
  /** Scanner position. */
  String SCANPOS_X_X = "\"%\" (" + lang("line") + " %)";
  /** External resource access blocked. */
  String EXTACCESS_BLOCKED_X = "External resources not available, call is untrusted: %.";

  /** Finish database creation. */
  String FINISHING_D = lang("finishing") + DOTS;
  /** Create text index. */
  String INDEX_TEXTS_D = lang("index_texts") + DOTS;
  /** Create attribute index. */
  String INDEX_ATTRIBUTES_D = lang("index_attributes") + DOTS;
  /** Create token index. */
  String INDEX_TOKENS_D = lang("index_tokens") + DOTS;
  /** Create full-text index. */
  String INDEX_FULLTEXT_D = lang("index_fulltext") + DOTS;

  /** Database created. */
  String DB_CREATED_X_X = lang("db_created_%_%");
  /** Parse error. */
  String NOT_PARSED_X = lang("not_parsed_%");
  /** File is not part of the project. */
  String NOT_IN_PROJECT_X = lang("not_in_project_%");

  /** Resource not found. */
  String RES_NOT_FOUND_X = lang("res_not_found_%");
  /** Resource not found. */
  String RES_NOT_FOUND = lang("res_not_found");
  /** Resource deleted. */
  String RES_DELETED_X_X = lang("res_deleted_%_%");
  /** Resource renamed. */
  String RES_RENAMED_X_X = lang("res_renamed_%_%");
  /** Resource replaced. */
  String RES_REPLACED_X_X = lang("res_replaced_%_%");
  /** Resource added. */
  String RES_ADDED_X = lang("res_added_%");
  /** Resource Properties. */
  String RES_PROPS = "Resource Properties";

  /** Skipped corrupt files. */
  String SKIPPED = lang("skipped");
  /** Info on skipped corrupt files. */
  String MORE_SKIPPED_X = lang("more_skipped_%");
  /** Missing database name. */
  String ENTER_DB_NAME = lang("enter_db_name");
  /** No tokenizer found. */
  String NO_TOKENIZER_X = lang("no_tokenizer_%");
  /** No stemmer found. */
  String NO_STEMMER_X = lang("no_stemmer_%");

  // DATABASE COMMANDS ============================================================================

  /** Database not found. */
  String DB_NOT_FOUND_X = lang("db_not_found_%");
  /** Name conflict. */
  String NAME_CONFLICT_X = lang("name_conflict_%");
  /** Name invalid. */
  String NAME_INVALID_X = lang("name_invalid_%");
  /** Path invalid. */
  String PATH_INVALID_X = lang("path_invalid_%");
  /** Path points to a directory. */
  String PATH_IS_DIR_X = lang("path_is_dir_%");
  /** Database pinned. */
  String DB_PINNED_X = lang("db_pinned_%");
  /** Database updated. */
  String DB_UPDATED_X = lang("db_updated_%");
  /** Database closed. */
  String DB_CLOSED_X = lang("db_closed_%");
  /** Database optimized. */
  String DB_OPTIMIZED_X = lang("db_optimized_%");
  /** Database dropped. */
  String DB_DROPPED_X = lang("db_dropped_%");
  /** Database not dropped. */
  String NO_DB_DROPPED = lang("no_db_dropped");
  /** Database not dropped. */
  String DB_NOT_DROPPED_X = lang("db_not_dropped_%");
  /** Database renamed. */
  String DB_RENAMED_X = lang("db_renamed_%");
  /** Database not renamed. */
  String DB_NOT_RENAMED_X = lang("db_not_renamed_%");
  /** Database flushed. */
  String DB_FLUSHED_X = lang("db_flushed_%");
  /** Backup of database created. */
  String DB_BACKUP_X = lang("db_backup_%");
  /** Backup of database not created. */
  String DB_NOT_BACKUP_X = lang("db_not_backup_%");
  /** Copy of database created. */
  String DB_COPIED_X = lang("db_copied_%");
  /** Copy of database not created. */
  String DB_NOT_COPIED_X = lang("db_not_copied_%");
  /** Database restored. */
  String DB_RESTORED_X = lang("db_restored_%");
  /** Database not restored. */
  String DB_NOT_RESTORED_X = lang("db_not_restored_%");
  /** Database opened. */
  String DB_OPENED_X = lang("db_opened_%");
  /** Database exported. */
  String DB_EXPORTED_X = lang("db_exported_%");
  /** Database already exists. */
  String DB_EXISTS_X = lang("db_exists_%");
  /** Backup was renamed. */
  String BACKUP_RENAMED_X = lang("backup_renamed_%");
  /** Backup was not renamed. */
  String BACKUP_NOT_RENAMED_X = lang("backup_not_renamed_%");
  /** Backup was dropped. */
  String BACKUP_DROPPED_X = lang("backup_dropped_%");
  /** Backup was not found. */
  String BACKUP_NOT_FOUND_X = lang("backup_not_found_%");
  /** File could not be deleted. */
  String FILE_NOT_DELETED_X = lang("file_not_deleted_%");
  /** File could not be renamed. */
  String FILE_NOT_RENAMED_X = lang("file_not_renamed_%");
  /** File dialog error. */
  String FILE_NOT_OPENED_X = lang("file_not_opened_%");
  /** File dialog error. */
  String FILE_NOT_SAVED_X = lang("file_not_saved_%");
  /** File dialog replace information. */
  String FILE_EXISTS_X = lang("file_exists_%");
  /** File changed on disk. */
  String FILE_CHANGED_X = lang("file_changed_%");
  /** Dir dialog replace information. */
  String FILES_REPLACE_X = lang("files_replace_%");

  /** Index created. */
  String INDEX_CREATED_X_X = lang("index_created_%_%");
  /** Index dropped. */
  String INDEX_DROPPED_X_X = lang("index_dropped_%_%");
  /** Index not dropped. */
  String INDEX_NOT_DROPPED_X = lang("index_not_dropped_%");
  /** Index not available. */
  String NOT_AVAILABLE = lang("not_available");

  // XQUERY COMMAND ===============================================================================

  /** Query info: query. */
  String QUERY = lang("query");
  /** Query info: parsing. */
  String PARSING = lang("parsing");
  /** Query info: result. */
  String RESULT = lang("result");

  /** Parsing. */
  String PARSING_CC = PARSING + COLS;
  /** Number of results. */
  String RESULTS_X = lang("results_%");
  /** Query executed. */
  String QUERY_EXECUTED_X_X = lang("query_executed_%_%");

  /** Stopped info. */
  String STOPPED_AT = lang("stopped_at") + ' ';
  /** Line info. */
  String LINE_X = lang("line_%");

  // ADMIN COMMANDS ==============================================================================

  /** Show sessions. */
  String SESSIONS_X = lang("sessions_%");
  /** Show packages. */
  String PACKAGES_X = lang("packages_%");
  /** Show resources. */
  String RESOURCES_X = lang("resources_%");
  /** Show entries. */
  String ENTRIES_X = lang("entries_%");
  /** Number of jobs. */
  String JOBS_X = lang("jobs_%");
  /** Permission required. */
  String PERM_REQUIRED_X = lang("perm_required_%");
  /** Invalid permissions. */
  String PERM_UNKNOWN_X = lang("perm_unknown_%");
  /** Permission granted. */
  String GRANTED_X_X = lang("granted_%_%");
  /** Permission granted on database. */
  String GRANTED_ON_X_X_X = lang("granted_%_%_%");
  /** Unknown user. */
  String UNKNOWN_USER_X = lang("unknown_user_%");
  /** User dropped. */
  String USER_DROPPED_X = lang("user_dropped_%");
  /** User dropped from database. */
  String USER_DROPPED_X_X = lang("user_dropped_%_%");
  /** User is logged in. */
  String USER_LOGGED_IN_X = lang("user_logged_in_%");
  /** User added. */
  String USER_CREATED_X = lang("user_created_%");
  /** Password changed. */
  String PW_CHANGED_X = lang("pw_changed_%");
  /** User renamed. */
  String USER_RENAMED_X_X = lang("user_renamed_%_%");
  /** User exists. */
  String USER_EXISTS_X = lang("user_exists_%");
  /** Admin user. */
  String ADMIN_STATIC = lang("admin_static");
  /** Killed sessions. */
  String SESSIONS_KILLED_X = lang("sessions_killed_%");
  /** User kills itself. */
  String KILL_SELF_X = lang("kill_self_%");
  /** Package deleted. */
  String PKG_DELETED_X = lang("pkg_deleted_%");
  /** Package installed. */
  String PKG_INSTALLED_X_X = lang("pkg_installed_%_%");
  /** Package replaced. */
  String PKG_REPLACED_X_X = lang("pkg_replaced_%_%");

  // GENERAL COMMANDS =============================================================================

  /** Global option '%' cannot be set. */
  String GLOBAL_OPTION_X = lang("global_option_%");
  /** Unknown option '%'. */
  String UNKNOWN_OPTION_X = lang("unknown_option_%");
  /** Unknown option error. */
  String UNKNOWN_OPT_SIMILAR_X_X = lang("unknown_option_%") + ' ' + lang("similar_cmd_%");
  /** Unknown option, followed by the allowed options. */
  String UNKNOWN_OPT_ONEOF_X_X = lang("unknown_option_%") + " Allowed: %.";

  // INFO STRINGS =================================================================================

  /** Waiting information. */
  String PLEASE_WAIT_D = lang("please_wait") + DOTS;
  /** Statistics information. */
  String CREATE_STATS_D = lang("create_stats") + DOTS;

  /** All. */
  String ALL = lang("all");
  /** Name. */
  String NAME = lang("name");
  /** Size. */
  String SIZE = lang("size");
  /** Type. */
  String TYPE = lang("type");
  /** Input path. */
  String INPUT_PATH = lang("input_path");
  /** Resources. */
  String RESOURCES = lang("resources");
  /** Encoding. */
  String ENCODING = lang("encoding");
  /** Parameters. */
  String PARAMETERS = lang("parameters");
  /** Path. */
  String PATH = lang("path");
  /** External Variables. */
  String EXTERNAL_VARIABLES = lang("external_variables");
  /** Context value. */
  String CONTEXT_VALUE = lang("context_value");
  /** Indent result. */
  String INDENT_RESULT = lang("indent_result");

  /** Command info. */
  String RECENTLY_OPENED = lang("recently_opened");
  /** Command info. */
  String CHECK_PROJECT = lang("check_project");
  /** Command info. */
  String PROFILE_FUNCTIONS = lang("profile_functions");
  /** Command info. */
  String RUN_QUERY = lang("run_query");
  /** Command info. */
  String RUN_TESTS = lang("run_tests");

  /** Command info. */
  String FIND_REPLACE = lang("find_replace");
  /** Command info. */
  String REPLACE_ALL = lang("replace_all");
  /** Command info. */
  String REPLACE_NEXT = lang("replace_next");
  /** Command info. */
  String REPLACE_WITH = lang("replace_with");
  /** Number of replaced strings. */
  String STRINGS_REPLACED_X = lang("strings_replaced_%");
  /** Confirm the replacement of a number of strings in a number of files. */
  String REPLACE_FILES_X_X = lang("replace_files_%_%");
  /** Back up files before replacing their contents. */
  String CREATE_BACKUP = lang("create_backup");
  /** Undo the last content replacement. */
  String UNDO_REPLACE = lang("undo_replace");
  /** Match case. */
  String MATCH_CASE = lang("match_case");
  /** Whole word. */
  String WHOLE_WORD = lang("whole_word");
  /** Dot matches all. */
  String DOT_ALL = lang("dot_all");
  /** Regular expression. */
  String REGULAR_EXPR = lang("regular_expr");
  /** Number of files found. */
  String FILES_FOUND_X = lang("files_found_%");
  /** Content search result: found, searched, too large, binary. */
  String FILES_FOUND_STATS_X = lang("files_found_%_%_%_%");
  /** Number of restored files. */
  String FILES_REVERTED_X = lang("files_reverted_%");
  /** Number of files that could not be processed. */
  String FILES_SKIPPED_X = lang("files_skipped_%");

  /** Serialization parameters. */
  String SERIALIZATION = lang("serialization");

  /** Info on text index. */
  String TEXT_INDEX = lang("text_index");
  /** Info on attribute index. */
  String ATTRIBUTE_INDEX = lang("attribute_index");
  /** Info on full-text index. */
  String FULLTEXT_INDEX = lang("fulltext_index");
  /** Info on path index. */
  String PATH_INDEX = lang("path_index");
  /** Info on token index. */
  String TOKEN_INDEX = lang("token_index");

  /** Info on elements. */
  String ELEMENTS = lang("elements");
  /** Info on attributes. */
  String ATTRIBUTES = lang("attributes");
  /** Info on namespaces. */
  String NAMESPACES = lang("namespaces");
  /** Info on index. */
  String OUT_OF_DATE = lang("out_of_date");

  /** Database Properties. */
  String DB_PROPS = lang("db_props");

  // INFO OUTPUT: returned by commands and functions, hence not localized ==========================

  /** General Information. */
  String GENERAL_INFO = "General Information";
  /** Global Options. */
  String GLOBAL_OPTIONS = "Global Options";
  /** Local Options. */
  String LOCAL_OPTIONS = "Local Options";
  /** External libraries (not localized: the entries are product names). */
  String LIBRARIES = "Libraries";
  /** Libraries found in the classpath. */
  String AVAILABLE = "Available";
  /** Libraries missing in the classpath. */
  String MISSING = "Missing";
  /** Version ({@link #VERSINFO} is the localized variant). */
  String INFO_VERSION = "Version";
  /** Used memory ({@link #USED_MEM} is the localized variant). */
  String INFO_USED_MEM = "Used Memory";
  /** Database Properties ({@link #DB_PROPS} is the localized variant). */
  String INFO_DB_PROPS = "Database Properties";
  /** Indexes ({@link #INDEXES} is the localized variant). */
  String INFO_INDEXES = "Indexes";

  /** Error. */
  String ERROR = lang("error");

  // MENU ENTRIES =================================================================================

  /** Database. */
  String DATABASE = lang("database");
  /** File. */
  String FILE = lang("file");
  /** Search. */
  String SEARCH = lang("search");
  /** Editor. */
  String EDITOR = lang("editor");
  /** View. */
  String VIEW = lang("view");
  /** Options. */
  String OPTIONS = lang("options");
  /** Visualization. */
  String VISUALIZATION = lang("visualization");
  /** Help. */
  String HELP = lang("help");

  // GUI COMMANDS =================================================================================

  /** Command info. */
  String ABOUT = lang("about_%", Prop.NAME);
  /** Command info. */
  String CLOSE = lang("close");
  /** Command info. */
  String LEAVE_CLOSE = lang("leave_close");
  /** Command info. */
  String GO_TO_LINE = lang("go_to_line");
  /** Command info. */
  String DECLARATIONS = lang("declarations");
  /** Command info. */
  String COLORS = lang("colors");
  /** Command info. */
  String CUT = lang("cut");
  /** Command info. */
  String COPY = lang("copy");
  /** Command info. */
  String SELECT_ALL = lang("select_all");
  /** Command info. */
  String COPY_PATH = lang("copy_path");
  /** Command info. */
  String SET_CONTEXT = lang("set_context");
  /** Command info. */
  String NEW = lang("new");
  /** Command info. */
  String DELETE = lang("delete");
  /** Command info. */
  String INSTALL_FROM_URL = lang("install_from_url");
  /** Command info. */
  String INSTALL = lang("install");
  /** Command info. */
  String OPEN_MANAGE = lang("open_manage");
  /** Command info. */
  String EDIT = lang("edit");
  /** Command info. */
  String EXIT = lang("exit");
  /** Command info. */
  String EXPORT = lang("export");
  /** Command info. */
  String FILTER_SELECTED = lang("filter_selected");
  /** Command info. */
  String GO_BACK = lang("go_back");
  /** Command info. */
  String GO_FORWARD = lang("go_forward");
  /** Command info. */
  String GO_UP = lang("go_up");
  /** Command info. */
  String PROPERTIES = lang("properties");
  /** Command info. */
  String PASTE = lang("paste");
  /** Command info. */
  String PREFERENCES = lang("preferences");
  /** Command info. */
  String REDO = lang("redo");
  /** Command info. */
  String GO_HOME = lang("go_home");
  /** Command info. */
  String RT_EXECUCTION = lang("rt_execution");
  /** Command info. */
  String RT_COMPILATION = lang("rt_compilation");
  /** Command info. */
  String RT_FILTERING = lang("rt_filtering");
  /** Command info. */
  String BUTTONS = lang("buttons");
  /** Command info. */
  String EXPLORER = lang("explorer");
  /** Command info. */
  String FOLDER = lang("folder");
  /** Command info. */
  String PROJECT = lang("project");
  /** Command info. */
  String COMMUNITY = lang("community");
  /** Command info. */
  String CHECK_FOR_UPDATES = lang("check_for_updates");
  /** Command info. */
  String INFO = lang("info");
  /** Command info. */
  String INPUT_BAR = lang("input_bar");
  /** Command info. */
  String MAP = lang("map");
  /** Command info. */
  String PLOT = lang("plot");
  /** Command info. */
  String TABLE = lang("table");
  /** Command info. */
  String TREE = lang("tree");
  /** Command info. */
  String UNDO = lang("undo");
  /** Command info. */
  String OPEN = lang("open");
  /** Command info. */
  String OPEN_EXTERNALLY = lang("open_externally");
  /** Command info. */
  String REVERT = lang("revert");
  /** Command info. */
  String SAVE = lang("save");
  /** Command info. */
  String SAVE_AS = lang("save_as");
  /** Command info. */
  String SAVE_COPY_AS = lang("save_copy_as");
  /** Command info. */
  String PACKAGES = lang("packages");
  /** Command info. */
  String SHOW_HIDDEN_FILES = lang("show_hidden_files");

  /** Fonts. */
  String FONTS = lang("fonts");

  // BUTTONS ======================================================================================

  /** Button: " OK ". */
  String B_OK = "  " + lang("ok") + "  ";
  /** Button: " yes ". */
  String B_YES = "  " + lang("yes") + "  ";
  /** Button: " no ". */
  String B_NO = "  " + lang("no") + "  ";
  /** Button: "cancel". */
  String B_CANCEL = lang("cancel");

  /** Refresh. */
  String REFRESH = lang("refresh");
  /** Find. */
  String FIND = lang("find");
  /** Find files. */
  String FIND_FILES = lang("find_files");
  /** Find contents. */
  String FIND_CONTENTS = lang("find_contents");
  /** Command info. */
  String FIND_CODE = lang("find_code");
  /** Dialog info. */
  String CODE_PLACEHOLDERS = lang("code_placeholders");
  /** Find next. */
  String FIND_NEXT = lang("find_next");
  /** Find previous. */
  String FIND_PREVIOUS = lang("find_previous");
  /** Jump to error. */
  String NEXT_ERROR = lang("next_error");
  /** Jump to file. */
  String JUMP_TO_FILE = lang("jump_to_file");

  /** Command. */
  String COMMAND = lang("command");
  /** Backup. */
  String BACKUP = lang("backup");

  /** Button text for deleting files. */
  String DROP = lang("drop");
  /** Button text for optimization. */
  String OPTIMIZE = lang("optimize");
  /** Button text for optimization. */
  String OPTIMIZE_ALL = lang("optimize_all");
  /** Button text for renaming databases. */
  String RENAME = lang("rename");
  /** Button text for restoring databases. */
  String RESTORE = lang("restore");

  /** Button text for browsing files/directories. */
  String BROWSE_D = lang("browse") + ELLIPSIS;

  /** Button text for creating things. */
  String CREATE = lang("create");
  /** Button for stopping the server. */
  String STOP = lang("stop");
  /** Button for stopping background jobs. */
  String STOP_JOBS = lang("stop_jobs");
  /** Button for dropping all. */
  String DROP_ALL = lang("drop_all");
  /** Button for adding. */
  String PUT = lang("put");
  /** Button for resetting options. */
  String RESET = lang("reset");
  /** Clear button. */
  String CLEAR = lang("clear");
  /** Filter button. */
  String FILTER = lang("filter");

  // VISUALIZATIONS ===============================================================================

  /** No data available. */
  String NO_DATA = lang("no_data");
  /** Not enough pixels. */
  String NO_PIXELS = lang("no_pixels");
  /** Name of new files. */
  String NEW_FILE = lang("new_file");

  // DIALOG WINDOWS ===============================================================================

  /** Open dialog - No database. */
  String INFORMATION = lang("information");
  /** Dialog title for questions. */
  String QUESTION = lang("question");
  /** Dialog title for choosing a directory. */
  String CHOOSE_DIR = lang("choose_dir");
  /** Command info. */
  String NEW_DIR = lang("new_dir");

  /** Dialog title for choosing a file. */
  String FILE_OR_DIR = lang("file_or_dir");
  /** Use Catalog file Checkbox. */
  String USE_CATALOG_FILE = lang("use_catalog_file");
  /** Use XInclude. */
  String USE_XINCLUDE = lang("use_xinclude");

  /** Database creation filter. */
  String FILE_PATTERNS = lang("file_patterns");
  /** Name of database. */
  String NAME_OF_DB = lang("name_of_db");
  /** Name of database copy. */
  String NAME_OF_DB_COPY = lang("name_of_db_copy");
  /** Target path. */
  String TARGET_PATH = lang("target_path");

  /** Dialog title for database options. */
  String CREATE_DATABASE = lang("create_database");
  /** Strip whitespace. */
  String STRIP_WS = lang("strip_ws");
  /** Strip namespaces. */
  String STRIP_NS = lang("strip_ns");
  /** DTD information. */
  String PARSE_DTDS = lang("parse_dtds");
  /** Internal parser. */
  String INT_PARSER = lang("int_parser");
  /** Parse files inside archives. */
  String PARSE_ARCHIVES = lang("parse_archives");
  /** Include name of archive in database path. */
  String ADD_ARCHIVE_NAME = lang("add_archive_name");
  /** Add remaining files as binary files. */
  String ADD_BINARY_FILES = lang("add_binary_files");
  /** Add Resources. */
  String PUT_RESOURCES = lang("put_resources");
  /** Skip corrupt files. */
  String SKIP_CORRUPT_FILES = lang("skip_corrupt_files");
  /** SAX parsing information. */
  String INPUT_FORMAT = lang("input_format") + COLS;

  /** Index creation. */
  String INDEX_CREATION = lang("index_creation");
  /** Auto-optimize. */
  String AUTOOPTIMIZE = lang("autooptimize");
  /** Incremental updates. */
  String UPD_INDEX = lang("upd_index");

  /** Full-text index information. */
  String STEMMING = lang("stemming");
  /** Full-text index information. */
  String LANGUAGE = lang("language");
  /** Full-text index information. */
  String CASE_SENSITIVE = lang("case_sensitive");
  /** Full-text index information. */
  String DIACRITICS = lang("diacritics");
  /** Full-text index using stopword list. */
  String STOPWORD_LIST = lang("stopword_list");
  /** Full-text index information. */
  String MIXED_CONTENT = lang("mixed_content");

  /** Ascending order. */
  String ASCENDING_ORDER = lang("ascending_order");
  /** Merge duplicate lines. */
  String MERGE_DUPLICATES = lang("merge_duplicates");
  /** Unicode order. */
  String UNICODE_ORDER = lang("unicode_order");
  /** Column. */
  String COLUMN = lang("column");

  /** Format. */
  String FORMAT = lang("format");
  /** Sort. */
  String SORT = lang("sort");
  /** Lowercase. */
  String LOWER_CASE = lang("lower_case");
  /** Upper case. */
  String UPPER_CASE = lang("upper_case");
  /** Title case. */
  String TITLE_CASE = lang("title_case");
  /** Jump to bracket. */
  String JUMP_TO_BRACKET = lang("jump_to_bracket");
  /** Join lines. */
  String JOIN_LINES = lang("join_lines");
  /** Split lines. */
  String SPLIT_LINES = lang("split_lines");
  /** Expand selection. */
  String EXPAND_SELECTION = lang("expand_selection");
  /** Shrink selection. */
  String SHRINK_SELECTION = lang("shrink_selection");
  /** Go to definition. */
  String GO_TO_DEFINITION = lang("go_to_definition");
  /** Find usages. */
  String FIND_USAGES = lang("find_usages");
  /** Toggle bookmark. */
  String TOGGLE_BOOKMARK = lang("toggle_bookmark");
  /** Next bookmark. */
  String NEXT_BOOKMARK = lang("next_bookmark");
  /** Previous bookmark. */
  String PREVIOUS_BOOKMARK = lang("previous_bookmark");
  /** Treat first line as header. */
  String FIRST_LINE_HEADER = lang("first_line_header");
  /** Separator. */
  String SEPARATOR = lang("separator") + COL;
  /** Lax name conversion. */
  String LAX_NAME_CONVERSION = lang("lax_name_conversion");
  /** Parse quotes. */
  String PARSE_QUOTES = lang("parse_quotes");
  /** Merge type information. */
  String MERGE_TYPES = lang("merge_types");
  /** Include strings. */
  String INCLUDE_STRINGS = lang("include_strings");
  /** Escape characters. */
  String ESCAPE_CHARS = lang("escape_chars");
  /** Liberal parsing. */
  String LIBERAL_PARSING = lang("liberal_parsing");
  /** Mapping. */
  String MAPPING = lang("mapping");
  /** Backslash. */
  String BACKSLASHES = lang("backslashes");

  /** General info. */
  String GENERAL = lang("general");
  /** Name indexes. */
  String NAMES = lang("names");
  /** Paths. */
  String PATHS = lang("paths");
  /** Value indexes. */
  String INDEXES = lang("indexes");
  /** Full-text index. */
  String FULLTEXT = lang("fulltext");

  /** General info. */
  String PARSER_X = lang("parser_%");

  /** Dialog asking if a new database should be created. */
  String NEW_DB_QUESTION = lang("no_db_found") + NL + lang("new_db_question");

  /** Users. */
  String USERS_X = lang("users_%");
  /** Confirmation. */
  String ARE_YOU_SURE = lang("are_you_sure");

  /** Alter password. */
  String ALTER_PW = lang("alter_pw");
  /** Invalid. */
  String INVALID_X = lang("invalid_%");
  /** Databases. */
  String DATABASES = lang("databases");
  /** Databases. */
  String DATABASES_X = lang("databases_%");
  /** Backups. */
  String BACKUPS = lang("backups");
  /** Backup(s). */
  String BACKUPS_X = lang("backups_%");
  /** Line number. */
  String LINE_NUMBER = lang("line_number");

  /** Dialog title for renaming a database. */
  String RENAME_DB = lang("rename_db");

  /** Dialog title for copying a database. */
  String COPY_DB = lang("copy_db");
  /** Info for overwriting a database. */
  String OVERWRITE_DB = lang("overwrite_db");
  /** Info for creating an empty database. */
  String EMPTY_DB = lang("empty_db");

  /** Dialog title for managing databases. */
  String MANAGE_DB = lang("manage_db");
  /** Dialog text for dropping a database. */
  String DROPPING_DB_X = lang("dropping_db_%") + NL + ARE_YOU_SURE;
  /** Dialog text for dropping an index. */
  String DROPPING_INDEX_X = lang("dropping_index_%") + NL + ARE_YOU_SURE;
  /** Dialog text for stopping background jobs. */
  String STOPPING_JOBS_X = lang("stopping_jobs_%") + NL + ARE_YOU_SURE;
  /** Database only available as backup. */
  String ONLY_BACKUP = lang("only_backup");
  /** Dialog text for dropping a backup. */
  String DROP_BACKUPS_X = lang("drop_backups_%") + NL + ARE_YOU_SURE;
  /** Dialog text for dropping a package. */
  String DELETE_PACKAGES_X = lang("delete_packages_%") + NL + ARE_YOU_SURE;
  /** Dialog text for overwriting a database. */
  String OVERWRITE_DB_QUESTION = OVERWRITE_DB + NL + ARE_YOU_SURE;

  /** Dialog title for closing a file. */
  String CLOSE_FILE_X = lang("close_file_%");
  /** Dialog title for deleting a file. */
  String DELETE_FILE_X = lang("delete_file_%");
  /** Dialog title for deleting files. */
  String DELETE_FILES_X = lang("delete_files_%");
  /** Dialog title for reverting a file. */
  String REVERT_FILE_X = lang("revert_file_%");
  /** Confirm the restoration of a number of files. */
  String REVERT_FILES_X = lang("revert_files_%") + NL + ARE_YOU_SURE;
  /** Close all. */
  String CLOSE_ALL = lang("close_all");

  /** Dialog title for exporting nodes. */
  String OUTPUT_DIR = lang("output_dir");
  /** Dialog title for exporting nodes. */
  String DIR_NOT_EMPTY = lang("dir_not_empty");

  /** Database path. */
  String DATABASE_PATH = lang("database_path");
  /** Repository path. */
  String REPOSITORY_PATH = lang("repository_path");
  /** Suffixes. */
  String FILE_SUFFIXES_X = lang("file_suffixes_%");
  /** Limits. */
  String LIMITS = lang("limits");
  /** Appearance. */
  String APPEARANCE = lang("appearance");
  /** Views. */
  String VIEWS = lang("views");
  /** Look and feel. */
  String LOOK_AND_FEEL = "Look & Feel";
  /** Antialiasing. */
  String ANTIALIASING = lang("antialiasing");
  /** Monospaced fonts. */
  String MONOSPACE = lang("monospace");
  /** Scaling of the user interface. */
  String SCALING = lang("scaling");
  /** Header for preferences that are applied after a restart. */
  String AFTER_RESTART = lang("after_restart");
  /** Focus. */
  String RT_FOCUS = lang("rt_focus");
  /** Label attributes. */
  String LABEL_ATTS = lang("label_atts");
  /** Scroll editor tabs. */
  String SCROLL_TABS = lang("scroll_tabs");
  /** Maximum number of results. */
  String MAX_NO_OF_HITS = lang("max_nr_of_hits");
  /** Size of text result. */
  String SIZE_TEXT_RESULTS = lang("size_text_results");

  /** Wrap long lines. */
  String WORD_WRAP = lang("word_wrap");
  /** Show line numbers. */
  String SHOW_LINE_NUMBERS = lang("show_line_numbers");
  /** Show line margin. */
  String SHOW_LINE_MARGIN = lang("show_line_margin");
  /** Show invisible characters. */
  String SHOW_INVISIBLE = lang("show_invisible");
  /** Show newlines. */
  String SHOW_NEWLINES = lang("show_newlines");
  /** Insert tabs as spaces. */
  String TABS_AS_SPACES = lang("tabs_as_spaces");
  /** Indentation size. */
  String INDENTATION_SIZE = lang("indentation_size");
  /** Mark current line. */
  String MARK_EDITED_LINE = lang("mark_edited_line");
  /** Mark occurrences. */
  String MARK_OCCURRENCES = lang("mark_occurrences");
  /** Show indentation guides. */
  String SHOW_INDENT_GUIDES = lang("show_indent_guides");
  /** Save before executing file. */
  String SAVE_BEFORE_EXECUTE = lang("save_before_execute");
  /** Parse project files. */
  String PARSE_PROJECT_FILES = lang("parse_project_files");
  /** Automatically add characters. */
  String AUTO_ADD_CHARS = lang("auto_add_chars");
  /** Default file filter. */
  String FILE_FILTER = lang("file_filter");
  /** Remove trailing whitespace. */
  String TRIM_LINES = lang("trim_lines");
  /** Append final newline. */
  String FINAL_NEWLINE = lang("final_newline");
  /** Code completion. */
  String CODE_COMPLETION = lang("code_completion");
  /** Modes for proposing code completions. */
  String[] COMPLETIONS = { lang("always"), lang("via_shortcut") };
  /** Maximum number of indexed project files. */
  String INDEXED_FILES = lang("indexed_files");
  /** Maximum number of search results. */
  String SEARCH_RESULTS = lang("search_results");

  /** Comment. */
  String COMMENT = lang("comment");
  /** Insert value. */
  String VALUE = lang("value");

  /** Color schema information. */
  String RED = lang("red");
  /** Color schema information. */
  String GREEN = lang("green");
  /** Color schema information. */
  String BLUE = lang("blue");

  /** Show attributes. */
  String SHOW_ATTS = lang("show_atts");
  /** Algorithm. */
  String ALGORITHM = lang("algorithm");
  /** Predefined number of layouts. */
  String[] MAP_CHOICES = {
    lang("map_choice1"), lang("map_choice2"), lang("map_choice3"),
    lang("map_choice4"), lang("map_choice5")
  };

  /** Predefined number of layouts. */
  String[] MAP_LAYOUTS = { "Split", "Strip", "Squarified", "Slice & Dice", "Binary" };

  /** Map layout-algorithm. */
  String OFFSETS = lang("offsets");
  /** Size depending on... */
  String RATIO = lang("ratio");

  /** Slim rectangles to text length. */
  String ADJUST_NODES = lang("adjust_nodes");

  /** Info on used main memory. */
  String USED_MEM = lang("used_mem");
  /** Memory information. */
  String TOTAL_MEM_C = lang("total_mem") + COLS;
  /** Memory information. */
  String RESERVED_MEM_C = lang("reserved_mem") + COLS;
  /** Memory information. */
  String MEMUSED_C = USED_MEM + COLS;

  /** License info. */
  String LICENSE = lang("license");
  /** Developer info. */
  String CHIEF_ARCHITECT = lang("chief_architect");
  /** Contributors info. */
  String TEAM = lang("team");
  /** Translation. */
  String TRANSLATION = lang("translation");

  // HELP TEXTS ===================================================================================

  /** Memory help. */
  String H_USED_MEM = lang("h_used_mem");
  /** Out of memory error due to database creation. */
  String H_OUT_OF_MEM = NL + lang("h_out_of_mem");

  /** Information on stripping whitespace. */
  String H_STRIP_WS = lang("h_strip_ws");
  /** Internal parser information. */
  String H_INT_PARSER = lang("h_int_parser");

  /** Path index information. */
  String H_PATH_INDEX = lang("h_path_index");
  /** Text index information. */
  String H_TEXT_INDEX = lang("h_text_index");
  /** Attribute value index information. */
  String H_ATTR_INDEX = lang("h_attr_index");
  /** Token index information. */
  String H_TOKEN_INDEX = lang("h_token_index");
  /** Hint for hidden attributes in the tree view. */
  String H_TREE_ATTS = lang("h_tree_atts");
  /** Full-text index information. */
  String H_FULLTEXT_INDEX = lang("h_fulltext_index");
  /** Full-text index information. */
  String H_STEMMING = lang("h_stemming");
  /** Full-text index information. */
  String H_LANGUAGE = lang("h_languauge");
  /** Full-text index information. */
  String H_CASE = lang("h_case");
  /** Full-text index information. */
  String H_DIACRITICS = lang("h_diacritics");
  /** Full-text index information. */
  String H_STOPWORDS = lang("h_stopwords");
  /** Full-text index information. */
  String H_MIXED_CONTENT = lang("h_mixed_content");
  /** Help on database options. */
  String H_DB_OPTIONS_X = lang("h_db_options_%", OPTIMIZE_ALL);

  /** Failed to open a browser. */
  String H_BROWSER_ERROR_X = lang("h_browser_error_%");
  /** Database update. */
  String H_DB_FORMAT = lang("h_db_format");
  /** Index update. */
  String H_INDEX_FORMAT = lang("h_index_format");
  /** Store update. */
  String H_STORE_FORMAT = lang("h_store_format");
  /** Dialog title for opening a large database. */
  String H_LARGE_DB = lang("h_large_db") + NL + ' ';
  /** Dialog title for announcing binary file. */
  String H_FILE_BINARY = lang("h_binary_file") + NL + ' ';
  /** Version dialog: automatic checks. */
  String H_VERSION_CHECK = lang("h_version_check");
  /** Version dialog: latest version. */
  String H_VERSION_LATEST_X = lang("h_version_latest_%");
  /** Version dialog: download new version. */
  String H_VERSION_NEW_X_X = lang("h_version_new_%_%");

  /** HTML Parser. */
  String H_HTML_PARSER_X = lang("h_html_parser_%");
  /** No HTML Parser. */
  String H_NO_HTML_PARSER = lang("h_no_html_parser");

  /** Dummy string to check if all language strings have been assigned. */
  String DUMMY = lang(null);
}
