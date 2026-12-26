package org.basex.core;

import static org.basex.core.Lang.*;
import static org.basex.core.Text.*;

import java.util.*;

import org.basex.core.parse.Commands.*;
import org.basex.util.*;

/**
 * This class contains the internationalized help texts of all commands. The texts are kept apart
 * from {@link Text}, as they are only required if help is requested.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class HelpText {
  /** Hidden constructor. */
  private HelpText() { }

  /**
   * Returns the help texts of a command.
   * @param cmd command
   * @return arguments, short description, details
   */
  public static String[] get(final Cmd cmd) {
    return switch(cmd) {
      case ADD -> texts(cmd, '(' + S_TO + " [" + S_PATH + "]) [" + S_INPUT + ']', S_INPUT, S_PATH);
      case ALTER -> new String[] {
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
      case BINARY -> new String[] {
        "[" + CmdBinary.GET + '|' + CmdBinary.PUT + ']',
        lang("c_binary1"),
        lang("c_binary2") + NL +
        LI + CmdBinary.GET + " [" + S_PATH + "]" + COLS + lang("c_binary21", S_PATH) + NL +
        LI + CmdBinary.PUT + " (" + S_TO + " [" + S_PATH + "]) [" + S_INPUT + ']' + COLS +
          lang("c_binary22", S_PATH)
      };
      case CHECK -> texts(cmd, '[' + S_INPUT + ']');
      case CLOSE, FLUSH -> texts(cmd, "");
      case COPY -> texts(cmd, '[' + S_NAME + "] [new" + S_NAME + ']');
      case CREATE -> new String[] {
        "[" + CmdCreate.BACKUP + '|' + CmdCreate.DATABASE + '|' +
          CmdCreate.INDEX + '|' + CmdCreate.USER + "] [...]",
        lang("c_create1"),
        lang("c_create2") + NL +
        LI + CmdCreate.BACKUP + " ([" + S_NAME + "] ([" + S_COMMENT + "])):" + NL +
        "  " + lang("c_create22", S_NAME) + NL +
        LI + CmdCreate.DATABASE + " [" + S_NAME + "] ([" + S_INPUT + "]):"  + NL +
        "  " + lang("c_create21", S_NAME, S_INPUT) + NL +
        LI + CmdCreate.INDEX + " [" + CmdIndex.TEXT + '|' + CmdIndex.ATTRIBUTE + '|' +
          CmdIndex.TOKEN + '|' + CmdIndex.FULLTEXT + "]:" + NL +
        "  " + lang("c_create23") + NL +
        LI + CmdCreate.USER + " [" + S_NAME + "] ([" + S_PW + "]):" + NL +
        "  " + lang("c_create24")
      };
      case DELETE -> texts(cmd, '[' + S_PATH + ']');
      case DIR -> texts(cmd, "([" + S_PATH + "])");
      case DROP -> new String[] {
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
      case EXECUTE -> texts(cmd, '[' + S_INPUT + ']', S_INPUT);
      case EXIT, QUIT -> texts(Cmd.EXIT, "", Prop.NAME);
      case EXPORT, GET, TEST -> texts(cmd, '[' + S_PATH + ']', S_PATH);
      case FIND -> texts(cmd, "[keywords]");
      case GRANT -> texts(cmd, "[" + CmdPerm.NONE + '|' + CmdPerm.READ + '|' + CmdPerm.WRITE + '|' +
        CmdPerm.ADMIN + "] (" + ON + " [pattern]) " + S_TO + " [user]");
      case HELP -> new String[] {
        "([command])", lang("c_help1", Prop.NAME), lang("c_help2", "command")
      };
      case INFO -> new String[] {
        "([" + CmdInfo.DATABASE + '|' + CmdInfo.INDEX + '|' + CmdInfo.STORAGE + "])",
        lang("c_info1"),
        lang("c_info21") + NL +
        LI + lang("c_info22") + NL +
        LI + CmdInfo.DATABASE + COLS + lang("c_info23") + NL +
        LI + CmdInfo.INDEX + " ([" + CmdIndexInfo.TEXT + '|' + CmdIndexInfo.ATTRIBUTE + '|' +
          CmdIndexInfo.TOKEN + '|' + CmdIndexInfo.FULLTEXT + '|' + CmdIndexInfo.PATH + '|' +
          CmdIndexInfo.ELEMNAME + '|' + CmdIndexInfo.ATTRNAME + "])" + COLS +
          lang("c_info24") + NL +
        LI + CmdInfo.STORAGE + " ([start] ([end]))" + COLS + lang("c_info25")
      };
      case INSPECT -> texts(cmd, "([" + S_NAME + "])");
      case KILL -> texts(cmd, "[target]");
      case LIST -> texts(cmd, "([" + S_NAME + "] ([" + S_PATH + "]))", S_NAME, S_PATH);
      case OPEN -> texts(cmd, '[' + S_NAME + ']', S_NAME);
      case OPTIMIZE -> texts(cmd, '(' + S_ALL + ')', S_ALL);
      case PASSWORD -> texts(cmd, "([" + S_PW + "])");
      case PUT -> texts(cmd, '[' + S_PATH + "] [" + S_INPUT + ']');
      case RENAME -> texts(cmd, '[' + S_PATH + "] [newpath]");
      case REPO -> new String[] {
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
      case RESTORE -> texts(cmd, "([" + S_NAME + "(-date)])");
      case RUN -> texts(cmd, "[file]", "file");
      case SET -> texts(cmd, "[option] ([value])");
      case SHOW -> new String[] {
        "[" + CmdShow.BACKUPS + '|' + CmdShow.OPTIONS + '|' + CmdShow.SESSIONS + '|' +
          CmdShow.USERS + ']',
        lang("c_show1"),
        lang("c_show21") + NL +
        LI + CmdShow.BACKUPS + COLS + lang("c_show25") + NL +
        LI + CmdShow.OPTIONS + " ([name])" + COLS + lang("c_show22") + NL +
        LI + CmdShow.SESSIONS + COLS + lang("c_show23") + NL +
        LI + CmdShow.USERS + " (" + ON + " [database])" + COLS + lang("c_show24")
      };
      case XQUERY -> texts(cmd, '[' + S_QUERY + ']');
    };
  }

  /**
   * Returns the help texts of a command without subcommands.
   * @param cmd command
   * @param args arguments
   * @param ext text extensions for the details
   * @return arguments, short description, details
   */
  private static String[] texts(final Cmd cmd, final String args, final Object... ext) {
    final String key = "c_" + cmd.name().toLowerCase(Locale.ENGLISH);
    return new String[] { args, lang(key + 1), lang(key + 2, ext) };
  }
}
