package org.basex.core;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.jar.*;

import org.basex.io.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * This class loads language specific texts when the {@link #lang}
 * method is called for the first time.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Lang {
  /** Language suffix. */
  private static final String SUFFIX = "lang";
  /** Cached source files. */
  private static final HashMap<String, String> TEXTS = new HashMap<>();
  /** Checks which strings have been applied. */
  private static final HashMap<String, Boolean> CHECK = new HashMap<>();

  /** Private constructor. */
  private Lang() { }

  /* Reads the language file. */
  static { read(Prop.language); }

  /**
   * Reads the specified language file.
   * @param lang language
   */
  private static synchronized void read(final String lang) {
    TEXTS.clear();
    CHECK.clear();
    final String path = SUFFIX + '/' + lang + '.' + SUFFIX;
    final TokenObjectMap<byte[]> map = Util.properties(path);
    for(final byte[] key : map) {
      final String name = Token.string(key), val = Token.string(map.get(key));
      if(TEXTS.put(name, val.replace("\n", Prop.NL)) != null) {
        Util.errln("%." + SUFFIX + ": '%' is declared twice", lang, name);
      }
      CHECK.put(name, true);
    }
  }

  /**
   * Returns the specified string.
   * @param key key (can be {@code null})
   * @return string
   */
  static synchronized String lang(final String key) {
    if(key == null) {
      for(final String s : CHECK.keySet()) {
        // command help is initialized separately
        if(!s.startsWith("c_")) {
          Util.errln("%." + SUFFIX + ": '%' can be removed", Prop.language, s);
        }
      }
      return "---";
    }

    final String val = TEXTS.get(key);
    if(val == null) {
      Util.errln("%." + SUFFIX + ": '%' is missing", Prop.language, key);
      return '[' + key + ']';
    }
    CHECK.remove(key);
    return val;
  }

  /**
   * Returns the specified string with some text extensions included.
   * @param key key
   * @param ext text extensions
   * @return string
   */
  static String lang(final String key, final Object... ext) {
    return Util.info(lang(key), ext);
  }

  /**
   * Parses all available language files and returns the names and credits.
   * @return language arrays
   */
  public static String[][] parse() {
    final StringList langs = new StringList();
    final StringList creds = new StringList();

    try {
      // supported protocols: jar and file
      final URL url = Lang.class.getResource('/' + SUFFIX);
      if("jar".equals(url.getProtocol())) {
        final JarURLConnection conn = (JarURLConnection) url.openConnection();
        final String pre = conn.getEntryName();
        final JarFile jar = conn.getJarFile();

        for(final JarEntry entry : Collections.list(jar.entries())) {
          final String name = entry.getName();
          if(name.startsWith(pre) && name.endsWith(SUFFIX)) {
            langs.add(name.replaceAll(".*/|." + SUFFIX, ""));
            creds.add(credits(new IOStream(jar.getInputStream(entry)).read()));
          }
        }
      } else {
        for(final IO file : ((IOFile) IO.get(url.toString())).children()) {
          langs.add(file.name().replace('.' + SUFFIX, ""));
          creds.add(credits(file.read()));
        }
      }
    } catch(final IOException ex) {
      Util.errln(ex);
    }
    return new String[][] { langs.finish(), creds.finish() };
  }

  /**
   * Returns the credits from the specified file.
   * @param content file content
   * @return credits
   */
  private static String credits(final byte[] content) {
    return Strings.split(Token.string(content), '\n', 3)[1].replace("# ", "");
  }

  /**
   * Checks the existing language files for correctness and completeness.
   */
  static void check() {
    read(Prop.language);
    final StringBuilder sb = new StringBuilder();
    final HashSet<String> set = new HashSet<>(TEXTS.keySet());

    final IOFile[] files = new IOFile("src/main/resources/lang").children();
    for(final IOFile file : files) {
      final String lang = file.name().replace('.' + SUFFIX, "");
      if(lang.equals(Prop.language)) continue;

      read(lang);
      for(final String text : set.toArray(String[]::new)) {
        if(TEXTS.remove(text) == null) sb.append("- ").append(text).append('\n');
      }
      if(!sb.isEmpty()) {
        Util.err("Missing in %.lang:\n%", lang, sb);
        sb.setLength(0);
      }
      for(final String s : TEXTS.keySet()) {
        sb.append("- ").append(s).append('\n');
      }
      if(!sb.isEmpty()) {
        Util.err("Not defined in %.lang:\n%", lang, sb);
        sb.setLength(0);
      }
    }
    // restore the texts of the current language
    read(Prop.language);
  }
}
