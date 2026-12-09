package org.basex.util.options;

import static org.basex.query.QueryError.*;
import static org.basex.util.Prop.*;
import static org.basex.util.Token.*;

import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.Map.*;
import java.util.function.*;

import org.basex.core.*;
import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.query.*;
import org.basex.query.expr.Expr;
import org.basex.query.expr.constr.*;
import org.basex.query.util.list.ExprList;
import org.basex.query.value.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.query.value.type.Type;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.http.*;
import org.basex.util.list.*;
import org.basex.util.similarity.*;

/**
 * This class provides methods for accessing, reading and storing options.
 * Options (name/value pairs) may either be instances of the {@link Option} class.
 * If an instance of this class contains no pre-defined options, assigned options will
 * be added as free options.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class Options implements Iterable<Option<?>> {
  /** Yes/No enumeration. */
  public enum YesNo {
    /** Yes. */ YES,
    /** No.  */ NO;

    @Override
    public String toString() {
      return Enums.string(this);
    }
  }

  /** Yes/No/Omit enumeration. */
  public enum YesNoOmit {
    /** Yes.  */ YES,
    /** No.   */ NO,
    /** Omit. */ OMIT;

    @Override
    public String toString() {
      return Enums.string(this);
    }
  }

  /**
   * Cached option metadata (identical for all instances of a subclass).
   * @param definitions option names to definitions
   * @param offset index of the first option (subtracted from option indexes)
   * @param values default values (cloned per instance)
   * @param constructor constructor without arguments (can be {@code null})
   */
  private record Meta(SortedMap<String, Option<?>> definitions, int offset, Object[] values,
      Constructor<?> constructor) { }

  /** Metadata cache, computed once per subclass. */
  private static final ClassValue<Meta> META = new ClassValue<>() {
    @Override
    protected Meta computeValue(final Class<?> clz) {
      final TreeMap<String, Option<?>> definitions = new TreeMap<>();
      int min = Integer.MAX_VALUE, max = -1;
      try {
        for(final Field f : clz.getFields()) {
          if(!Modifier.isStatic(f.getModifiers())) continue;
          if(f.get(null) instanceof final Option opt) {
            definitions.put(opt.name(), opt);
            min = Math.min(min, opt.index());
            max = Math.max(max, opt.index());
          }
        }
      } catch(final IllegalAccessException ex) {
        throw Util.notExpected(ex);
      }
      // options of a class are created consecutively: address them via the smallest index
      final int offset = max == -1 ? 0 : min;
      final Object[] values = new Object[max - offset + 1];
      for(final Option<?> option : definitions.values()) {
        values[option.index() - offset] = option.value();
      }
      Constructor<?> constructor;
      try {
        constructor = clz.getDeclaredConstructor();
      } catch(final NoSuchMethodException ex) {
        constructor = null;
      }
      return new Meta(Collections.unmodifiableSortedMap(definitions), offset, values,
          constructor);
    }
  };

  /** Cached metadata of the options class. */
  private final Meta meta;
  /** Option values, addressed by the index of an option. */
  private final Object[] values;
  /** Free option assignments. */
  private final HashMap<String, String> free;
  /** Number of assignments. */
  private volatile int version;

  /** Values from the options file or system properties, by index (can be {@code null}). */
  private Object[] persisted;
  /** Options file. */
  private IOFile file;
  /** Indicates that the options must not be modified anymore. */
  private boolean sealed;

  /**
   * Default constructor.
   */
  public Options() {
    this(true);
  }

  /**
   * Constructor with options file.
   * @param opts options file (can be {@code null})
   */
  protected Options(final IOFile opts) {
    this(true);
    if(opts != null) read(opts);
  }

  /**
   * Constructor with or without default values.
   * @param defaults assign default values
   */
  protected Options(final boolean defaults) {
    meta = META.get(getClass());
    values = defaults ? meta.values.clone() : new Object[meta.values.length];
    free = new HashMap<>();
  }

  /**
   * Constructor with options to be copied.
   * @param opts options
   */
  @SuppressWarnings("unchecked")
  protected Options(final Options opts) {
    meta = opts.meta;
    values = opts.values.clone();
    free = (HashMap<String, String>) opts.free.clone();
  }

  /**
   * Writes the options to disk.
   */
  public final synchronized void write() {
    if(persisted == null) return;
    final List<Option<?>> changed = meta.definitions.values().stream().filter(option ->
      !Objects.deepEquals(get(option), persisted[index(option)])).toList();
    final boolean exists = file.exists();
    if(changed.isEmpty() && exists) return;

    final StringList lines = new StringList();
    try {
      if(rewrite()) {
        // write non-default options, sorted by name
        for(final Option<?> option : meta.definitions.values()) {
          if(!Objects.deepEquals(get(option), option.value())) lines.add(assignments(option));
        }
      } else {
        if(exists) {
          try(NewlineInput nli = new NewlineInput(file)) {
            for(String line; (line = nli.readLine()) != null;) lines.add(line);
          }
        } else {
          lines.add(fileHeader());
        }
        for(final Option<?> option : changed) {
          patch(lines, option.name(), assignments(option));
        }
      }
      final TokenBuilder tb = new TokenBuilder();
      for(final String line : lines) tb.add(line).add(NL);
      file.write(tb.finish());
      for(final Option<?> option : changed) persisted[index(option)] = get(option);
    } catch(final Exception ex) {
      Util.errln("% could not be written.", file);
      Util.debug(ex);
    }
  }

  /**
   * Returns the assignments of an option in the options file.
   * @param option option
   * @return assignments
   */
  private StringList assignments(final Option<?> option) {
    final String name = option.name();
    final Object value = get(option);
    final StringList lines = new StringList();
    switch(option) {
      case final NumbersOption no -> {
        final int[] ints = (int[]) value;
        final int is = ints == null ? 0 : ints.length;
        for(int i = 0; i < is; i++) lines.add(name + i + " = " + ints[i]);
      }
      case final StringsOption so -> {
        final String[] strings = (String[]) value;
        final int ss = strings == null ? 0 : strings.length;
        lines.add(name + " = " + ss);
        for(int s = 0; s < ss; s++) lines.add(name + (s + 1) + " = " + strings[s]);
      }
      default -> lines.add(name + " = " + value);
    }
    return lines;
  }

  /**
   * Replaces the assignments of an option in the lines of an options file.
   * @param lines lines
   * @param name name of the option
   * @param assignments new assignments
   */
  private static void patch(final StringList lines, final String name,
      final StringList assignments) {
    int pos = -1;
    for(int l = 0; l < lines.size(); l++) {
      if(name.equals(name(lines.get(l).trim()))) {
        if(pos == -1) pos = l;
        lines.remove(l--);
      }
    }
    // insert at the old position or at the end
    lines.insert(pos != -1 ? pos : lines.size(), assignments.finish());
  }

  /**
   * Indicates if the options file is rewritten instead of being patched.
   * @return result of check
   */
  protected boolean rewrite() {
    return false;
  }

  /**
   * Returns the lines of a new options file.
   * @return lines
   */
  protected String[] fileHeader() {
    return new String[0];
  }

  /**
   * Assigns an option of the options file that is not defined by this class.
   * @param name name of the option
   * @param value value
   * @return success flag
   */
  @SuppressWarnings("unused")
  protected boolean assignOther(final String name, final String value) {
    return false;
  }

  /**
   * Returns the option name of an assignment in the options file.
   * @param line line
   * @return name without numeric suffix, or {@code null} if the line is no assignment
   */
  private static String name(final String line) {
    final int d = line.indexOf('=');
    return d == -1 ? null : strip(line.substring(0, d).trim());
  }

  /**
   * Removes the numeric suffix from the key of an assignment in the options file.
   * @param key key
   * @return option name
   */
  private static String strip(final String key) {
    final int kl = key.length();
    for(int k = 0; k < kl; k++) {
      if(Character.isDigit(key.charAt(k))) return key.substring(0, k);
    }
    return key;
  }

  /**
   * Checks if the key of an assignment in the options file refers to an option of a class.
   * @param key key, possibly with numeric suffix
   * @param classes options classes
   * @return result of check
   */
  @SafeVarargs
  public static boolean defined(final String key, final Class<? extends Options>... classes) {
    final String name = strip(key);
    for(final Class<? extends Options> clz : classes) {
      if(META.get(clz).definitions.containsKey(name)) return true;
    }
    return false;
  }

  /**
   * Returns the option with the specified name.
   * @param name name of the option
   * @return option (can be {@code null})
   */
  public final synchronized Option<?> option(final String name) {
    return meta.definitions.get(name);
  }

  /**
   * Returns the value of the specified option.
   * @param option option
   * @return value (can be {@code null})
   */
  public final Object get(final Option<?> option) {
    final int index = index(option);
    return index >= 0 && index < values.length ? values[index] : null;
  }

  /**
   * Returns the value of the specified option.
   * @param name name of option
   * @return value (can be {@code null})
   */
  public final Object get(final String name) {
    final Option<?> option = meta.definitions.get(name);
    return option != null ? get(option) : null;
  }

  /**
   * Sets an option to a value without checking its type.
   * @param option option
   * @param value value to be assigned
   */
  public final synchronized void put(final Option<?> option, final Object value) {
    checkSealed(option.name());
    values[index(option)] = option.normalize(value);
    version++;
  }

  /**
   * Returns the index of an option in the value arrays.
   * @param option option
   * @return index
   */
  private int index(final Option<?> option) {
    return option.index() - meta.offset;
  }

  /**
   * Returns the number of assignments, which can be used to invalidate cached values.
   * @return number of assignments
   */
  public final int version() {
    return version;
  }

  /**
   * Assigns a free option.
   * @param name name of option
   * @param value value to be assigned
   */
  private synchronized void putFree(final String name, final String value) {
    checkSealed(name);
    free.put(name, value);
  }

  /**
   * Rejects all subsequent modifications of these options.
   * @param <E> options type
   * @return self reference
   */
  @SuppressWarnings("unchecked")
  public final synchronized <E extends Options> E seal() {
    sealed = true;
    return (E) this;
  }

  /**
   * Returns a modifiable copy of these options.
   * @param <E> options type
   * @return copy
   */
  @SuppressWarnings("unchecked")
  public final synchronized <E extends Options> E copy() {
    if(meta.constructor == null) throw Util.notExpected("No default constructor: %", getClass());
    final Options options;
    try {
      options = (Options) meta.constructor.newInstance();
    } catch(final ReflectiveOperationException ex) {
      throw Util.notExpected(ex);
    }
    System.arraycopy(values, 0, options.values, 0, values.length);
    options.free.putAll(free);
    return (E) options;
  }

  /**
   * Ensures that the options have not been sealed.
   * @param name name of option to be modified
   */
  private void checkSealed(final String name) {
    if(sealed) throw Util.notExpected("Sealed options, cannot assign '%'.", name);
  }

  /**
   * Checks if a value was set for the specified option.
   * @param option option
   * @return result of check
   */
  public final synchronized boolean contains(final Option<?> option) {
    return get(option) != null;
  }

  /**
   * Checks if the value of the specified option differs from its default value.
   * @param option option
   * @return result of check
   */
  public final synchronized boolean modified(final Option<?> option) {
    final Object value = get(option);
    return value != null && !Objects.deepEquals(value, option.value());
  }

  /**
   * Returns the requested string.
   * @param option option to be found
   * @return value or {@code null}
   */
  public final synchronized String get(final StringOption option) {
    return (String) get((Option<?>) option);
  }

  /**
   * Returns the requested number.
   * @param option option to be found
   * @return value or {@code null}
   */
  public final synchronized Integer get(final NumberOption option) {
    return (Integer) get((Option<?>) option);
  }

  /**
   * Returns the requested boolean.
   * @param option option to be found
   * @return value or {@code null}
   */
  public final synchronized Boolean get(final BooleanOption option) {
    return (Boolean) get((Option<?>) option);
  }

  /**
   * Returns the requested value.
   * @param option option to be found
   * @return value or {@code null}
   */
  public final synchronized Value get(final ValueOption option) {
    return (Value) get((Option<?>) option);
  }

  /**
   * Returns the requested string array.
   * @param option option to be found
   * @return value or {@code null}
   */
  public final synchronized String[] get(final StringsOption option) {
    return (String[]) get((Option<?>) option);
  }

  /**
   * Returns the requested integer array.
   * @param option option to be found
   * @return value or {@code null}
   */
  public final synchronized int[] get(final NumbersOption option) {
    return (int[]) get((Option<?>) option);
  }

  /**
   * Returns the requested options.
   * @param option option to be found
   * @param <O> options
   * @return value or {@code null}
   */
  @SuppressWarnings("unchecked")
  public final synchronized <O extends Options> O get(final OptionsOption<O> option) {
    return (O) get((Option<?>) option);
  }

  /**
   * Returns the requested enum value.
   * @param option option to be found
   * @param <E> enumeration value
   * @return value or {@code null}
   */
  @SuppressWarnings("unchecked")
  public final synchronized <E extends Enum<E>> E get(final EnumOption<E> option) {
    return (E) get((Option<?>) option);
  }

  /**
   * Sets the string value of an option.
   * @param option option to be set
   * @param value value to be written
   */
  public final synchronized void set(final StringOption option, final String value) {
    put(option, value);
  }

  /**
   * Sets the integer value of an option.
   * @param option option to be set
   * @param value value to be written
   */
  public final synchronized void set(final NumberOption option, final int value) {
    put(option, value);
  }

  /**
   * Sets the boolean value of an option.
   * @param option option to be set
   * @param value value to be written
   */
  public final synchronized void set(final BooleanOption option, final boolean value) {
    put(option, value);
  }

  /**
   * Sets the string array value of an option.
   * @param option option to be set
   * @param value value to be written
   */
  public final synchronized void set(final StringsOption option, final String[] value) {
    put(option, value);
  }

  /**
   * Sets the integer array value of an option.
   * @param option option to be set
   * @param value value to be written
   */
  public final synchronized void set(final NumbersOption option, final int[] value) {
    put(option, value);
  }

  /**
   * Sets the options of an option.
   * @param option option to be set
   * @param value value to be set
   * @param <O> options
   */
  public final synchronized <O extends Options> void set(final OptionsOption<O> option,
      final O value) {
    put(option, value);
  }

  /**
   * Sets the enumeration of an option.
   * @param option option to be set
   * @param value value to be set
   * @param <V> enumeration value
   */
  public final synchronized <V extends Enum<V>> void set(final EnumOption<V> option,
      final Enum<V> value) {
    put(option, value);
  }

  /**
   * Sets the enumeration of an option.
   * @param option option to be set
   * @param value string value, which will be converted to an enum value or {@code null}
   * @param <V> enumeration value
   */
  public final synchronized <V extends Enum<V>> void set(final EnumOption<V> option,
      final String value) {
    put(option, option.get(value));
  }

  /**
   * Sets the value of an option.
   * @param option option to be set
   * @param value value to be set
   */
  public final synchronized void set(final ValueOption option, final Value value) {
    put(option, value);
  }

  /**
   * Assigns a value after casting it to the correct type. If the option is unknown,
   * it will be added as free option.
   * @param name name of option
   * @param value value
   * @throws BaseXException database exception
   */
  public synchronized void assign(final String name, final String value) throws BaseXException {
    if(meta.definitions.isEmpty()) {
      putFree(name, value);
    } else if(!assign(name, value, -1)) {
      throw new BaseXException(similar(name));
    }
  }

  /**
   * Assigns a value after casting it to the correct type. If the option is unknown,
   * it will be added as free option.
   * @param name name of option
   * @param value value to be assigned
   * @param qc query context
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  public synchronized void assign(final Item name, final Value value, final QueryContext qc,
      final InputInfo info) throws QueryException {

    final String nm = name(name, info);
    if(meta.definitions.isEmpty()) {
      putFree(nm, serialize(value, info));
    } else {
      assign(nm, value, qc, info);
    }
  }

  /**
   * Returns the name of an option.
   * @param name name (QName or string)
   * @param info input info (can be {@code null})
   * @return name
   * @throws QueryException query exception
   */
  private static String name(final Item name, final InputInfo info) throws QueryException {
    if(name instanceof final QNm qnm) {
      // implementation-defined options must have a non-absent namespace
      if(qnm.uri().length == 0) throw INVALIDOPTION_X.get(info,
          Util.info("Option name has no namespace: '%'.", qnm.local()));
      return string(qnm.unique());
    }
    if(name.type.isStringOrUntyped()) return string(name.string(info));
    throw INVALIDOPTION_X_X_X.get(info, BasicType.STRING, name.type, name);
  }

  /**
   * Creates a string representation of the specified value.
   * @param value value
   * @param info input info (can be {@code null})
   * @return string
   * @throws QueryException query exception
   */
  private static String serialize(final Value value, final InputInfo info) throws QueryException {
    final TokenBuilder tb = new TokenBuilder();
    for(final Item item : value) {
      if(!tb.isEmpty()) tb.add(' ');
      if(item instanceof final XQMap map) {
        map.forEach((key, v) -> {
          if(!tb.isEmpty()) tb.add(',');
          tb.add(escape(string(key.string(info)))).add('=');
          if(v.size() != 1) throw INVALIDOPTION_X_X_X.get(info, BasicType.STRING, v.seqType(), v);
          tb.add(string(((Item) v).string(info)).replace(",", ",,"));
        });
      } else if(item instanceof final XQArray array) {
        // workaround for array options
        for(final Value member : array.members()) {
          if(!tb.isEmpty()) tb.add(' ');
          tb.add(serialize(member, info));
        }
      } else if(item instanceof final QNm qnm) {
        tb.add(qnm.unique());
      } else {
        tb.add(item.string(info));
      }
    }
    return tb.toString();
  }

  /**
   * Escapes the delimiters of a key in a flattened map ({@code %} itself, {@code ,} and {@code =})
   * and characters that may be stripped by whitespace normalization.
   * Names of options and variables are not affected by this conversion.
   * @param key key
   * @return escaped key
   * @see #unescape(String)
   */
  public static String escape(final String key) {
    final StringBuilder sb = new StringBuilder(key.length());
    final int kl = key.length();
    for(int k = 0; k < kl; k++) {
      final char ch = key.charAt(k);
      if(ch == '%' || ch == ',' || ch == '=' || ch <= ' ') {
        sb.append('%').append((char) HEX_TABLE[ch >> 4]).append((char) HEX_TABLE[ch & 0xF]);
      } else {
        sb.append(ch);
      }
    }
    return sb.toString();
  }

  /**
   * Resolves percent-encoded characters in a key. A percent sign that is not followed by two
   * hexadecimal digits is adopted as is.
   * @param key key
   * @return unescaped key
   * @see #escape(String)
   */
  public static String unescape(final String key) {
    final StringBuilder sb = new StringBuilder(key.length());
    final int kl = key.length();
    for(int k = 0; k < kl; k++) {
      final char ch = key.charAt(k);
      final int cp = ch == '%' && k + 2 < kl ? dec(key.charAt(k + 1), key.charAt(k + 2)) : -1;
      if(cp != -1) {
        sb.append((char) cp);
        k += 2;
      } else {
        sb.append(ch);
      }
    }
    return sb.toString();
  }

  /**
   * Returns all name/value pairs without pre-defined option.
   * @return options
   */
  public final synchronized HashMap<String, String> free() {
    return free;
  }

  /**
   * Returns a map representation of the entries of the requested string (separated by commas).
   * @param option option to be found
   * @return map
   */
  public final Map<String, String> toMap(final StringOption option) {
    return toMap(get(option));
  }

  /**
   * Returns an error string for an unknown option.
   * @param option option
   * @return error string
   */
  public final synchronized String similar(final Object option) {
    return similar(option, definitions());
  }

  /**
   * Returns an error string for an unknown option, excluding the supplied options.
   * @param option option
   * @param names names of the supplied options
   * @return error string
   */
  private String similar(final Object option, final StringList names) {
    final TreeMap<String, Option<?>> defs = new TreeMap<>(definitions());
    for(final String name : names) defs.remove(name);
    return similar(option, defs);
  }

  /**
   * Checks if an option is neither defined nor an implementation-defined option.
   * @param name name of option
   * @return result of check
   */
  private boolean undefined(final String name) {
    return !definitions().containsKey(name) && !name.startsWith("Q{");
  }

  /**
   * Returns the options that can be assigned by name.
   * @return options
   */
  protected Map<String, Option<?>> definitions() {
    return meta.definitions;
  }

  /**
   * Returns an error string for an unknown option, followed by a similar or all allowed options.
   * @param option option
   * @param options options
   * @return error string
   */
  private static String similar(final Object option, final Map<String, Option<?>> options) {
    if(Removed.option(string(token(option))) != null) return unknown(option);
    final String[] names = options.keySet().stream().sorted().toArray(String[]::new);
    final String similar = Levenshtein.similar(token(option), names);
    if(similar != null) return Util.info(Text.UNKNOWN_OPT_SIMILAR_X_X, option, similar);
    return names.length == 0 ? unknown(option) :
      Util.info(Text.UNKNOWN_OPT_ONEOF_X_X, option, list((Object[]) names));
  }

  /**
   * Returns an error string for an unknown option.
   * @param option option
   * @return error string
   */
  public static String unknown(final Object option) {
    return removed(Util.info(Text.UNKNOWN_OPTION_X, option),
        Removed.option(string(token(option))));
  }

  /**
   * Appends a hint on a removed feature to an error string.
   * @param string error string
   * @param removed hint (can be {@code null})
   * @return error string
   */
  private static String removed(final String string, final String removed) {
    return removed != null ? string + ' ' + Strings.capitalize(removed) + '.' : string;
  }

  /**
   * Returns an error string for an option that is not supported in the current context.
   * @param option option
   * @return error string
   */
  public static String unknown(final Option<?> option) {
    return unknown(option.name());
  }

  /**
   * Inverts the boolean value of an option.
   * @param option option
   * @return new value
   */
  public final synchronized boolean invert(final BooleanOption option) {
    final boolean val = !get(option);
    set(option, val);
    return val;
  }

  /**
   * Overwrites the options with global options and system properties.
   * All properties starting with {@code org.basex.} will be assigned as options.
   */
  public synchronized void setSystem() {
    // assign global options
    for(final Entry<String, String> entry : entries()) {
      String name = entry.getKey();
      final String value = entry.getValue();
      if(name.startsWith(DBPREFIX)) {
        name = name.substring(DBPREFIX.length()).toUpperCase(Locale.ENGLISH);
        try {
          if(assign(name, value, -1)) {
            Util.debugln(name + Text.COLS + value);
            // overwritten options will not be written to the options file
            if(persisted != null) {
              final Option<?> option = meta.definitions.get(name);
              persisted[index(option)] = get(option);
            }
          }
        } catch(final BaseXException ex) {
          Util.errln(ex);
        }
      }
    }
  }

  /**
   * Parses the specified options.
   * @param type media type
   */
  public final synchronized void assign(final MediaType type) {
    for(final Entry<String, String> entry : type.parameters()) {
      final String name = entry.getKey(), value = entry.getValue();
      if(meta.definitions.isEmpty()) {
        putFree(name, value);
      } else {
        final Option<?> option = meta.definitions.get(name);
        if(option != null) assign(option, value, -1, v -> put(option, v), this);
      }
    }
  }

  /**
   * Parses and assigns options string from the specified string.
   * @param string options string
   * @throws BaseXException database exception
   */
  public final synchronized void assign(final String string) throws BaseXException {
    for(final Map.Entry<String, String> entry : toMap(string).entrySet()) {
      assign(entry.getKey(), entry.getValue());
    }
  }

  /**
   * Parses and assigns options from the specified map.
   * @param map options map
   * @param qc query context
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  public final synchronized void assign(final XQMap map, final QueryContext qc,
      final InputInfo info) throws QueryException {
    // reject unknown options
    if(!definitions().isEmpty() && map.structSize() != 0) {
      for(final Item key : map.keys()) {
        final String nm = name(key, info);
        if(undefined(nm)) {
          final StringList names = new StringList();
          for(final Item k : map.keys()) names.add(name(k, info));
          throw INVALIDOPTION_X.get(info, similar(nm, names));
        }
      }
    }
    map.forEach((key, value) -> assign(key, value, qc, info));
  }

  /**
   * Returns the item type of arguments that supply these options.
   * @return item type
   */
  public Type type() {
    return stringOption() != null ? Types.STRING_OR_MAP_ZO.type : Types.MAP;
  }

  /**
   * Assigns options from an item that is no map.
   * @param item item
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  public void assign(final Item item, final InputInfo info) throws QueryException {
    final StringOption option = stringOption();
    if(option == null) throw typeError(item, Types.MAP_O, info);
    if(!item.type.isStringOrUntyped()) throw typeError(item, Types.STRING_OR_MAP_ZO, info);
    set(option, string(item.string(info)));
  }

  /**
   * Returns the option that can also be supplied as a single string.
   * @return option (can be {@code null})
   */
  protected StringOption stringOption() {
    return null;
  }

  /**
   * Rejects unknown options and invalid constant values in the specified map expression.
   * @param expr map expression
   * @param qc query context
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  public final void check(final Expr expr, final QueryContext qc, final InputInfo info)
      throws QueryException {
    if(definitions().isEmpty()) return;
    check(expr.seqType(), info);

    // constant entries of map constructors are assigned as at runtime
    final ExprList entries = new ExprList();
    if(!CMap.entries(expr, entries)) return;
    final int es = entries.size();
    for(int e = 0; e < es; e += 2) {
      final Expr value = entries.get(e + 1);
      if(value == Empty.UNDEFINED || !(entries.get(e) instanceof final Item key)) continue;
      final String name = name(key, info);
      final Option<?> option = definitions().get(name);
      if(option == null) continue;
      if(value instanceof final Value val) {
        assign(name, val, qc, info);
      } else if(option instanceof final OptionsOption<?> oo) {
        // nested options
        final Options options = oo.newInstance();
        options.check(value, qc, info);
      }
    }
  }

  /**
   * Rejects unknown options in a map of the specified static type.
   * @param seqType static type of the map
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  private void check(final SeqType seqType, final InputInfo info) throws QueryException {
    if(definitions().isEmpty() || !seqType.one() ||
        !(seqType.type.deref() instanceof final ShapeType shape)) return;

    final TokenObjectMap<ShapeField> fields = shape.fields();
    final int fs = fields.size();
    final StringList names = new StringList(fs);
    for(int f = 1; f <= fs; f++) names.add(string(fields.key(f)));
    for(int f = 1; f <= fs; f++) {
      final String name = names.get(f - 1);
      if(definitions().get(name) instanceof final OptionsOption<?> oo) {
        final Options options = oo.newInstance();
        options.check(fields.value(f).seqType(), info);
      } else if(undefined(name)) {
        throw INVALIDOPTION_X.get(info, similar(name, names));
      }
    }
  }

  /**
   * Returns the names of all options.
   * @return names
   */
  public final synchronized String[] names() {
    return meta.definitions.keySet().toArray(String[]::new);
  }

  @Override
  public final synchronized Iterator<Option<?>> iterator() {
    return meta.definitions.values().iterator();
  }

  @Override
  public final synchronized String toString() {
    // only those options are listed whose value differs from default value
    final StringBuilder sb = new StringBuilder();
    for(final Option<?> option : meta.definitions.values()) {
      final Object value = get(option);
      if(value != null) {
        final StringList list = new StringList();
        final Object value2 = option.value();
        if(value instanceof final String[] strings) {
          for(final String s : strings) list.add(s);
        } else if(value instanceof final int[] ints) {
          for(final int i : ints) list.add(Integer.toString(i));
        } else if(value instanceof Options) {
          final String s = value.toString();
          if(value2 == null || !s.equals(value2.toString())) list.add(s);
        } else if(!value.equals(value2)) {
          if(value instanceof final Value val) {
            for(final Item item : val) list.add(lexical(item));
          } else {
            list.add(value.toString());
          }
        }
        for(final String s : list) {
          if(!sb.isEmpty()) sb.append(',');
          sb.append(option.name()).append('=').append(s.replace(",", ",,"));
        }
      }
    }
    return sb.toString();
  }

  /**
   * Returns the lexical representation of an option value. Options are stored in their lexical
   * form; values without such a form (maps, arrays, functions) can only occur in option sets
   * that are never assigned as strings.
   * @param item item
   * @return string
   */
  public static String lexical(final Item item) {
    try {
      return string(item.string(null));
    } catch(final QueryException ex) {
      throw Util.notExpected(ex);
    }
  }

  // STATIC METHODS ===============================================================================

  /**
   * Assigns a value to an option.
   * @param option option
   * @param value value to be assigned
   * @param index index of an array value (optional, can be {@code -1})
   * @param assign function to assign the value
   * @param options current options (can be {@code null})
   * @return error string or {@code null}
   */
  private static String assign(final Option<?> option, final String value, final int index,
      final Consumer<Object> assign, final Options options) {

    final String name = option.name();
    switch(option) {
      case final BooleanOption bo -> {
        Boolean v;
        if(value.isEmpty() && options != null) {
          // no value given: invert current value
          v = options.get(bo);
          if(v != null) v = !v;
        } else {
          v = Strings.toBoolean(value);
        }
        if(v == null) return Util.info(Text.OPT_BOOLEAN_X_X, name, value);
        assign.accept(v);
      }
      case final NumberOption no -> {
        final int v = Strings.toInt(value);
        if(v == Integer.MIN_VALUE) return Util.info(Text.OPT_NUMBER_X_X, name, value);
        assign.accept(v);
      }
      case final StringOption so -> {
        assign.accept(value);
      }
      case final ValueOption vo -> {
        final Boolean b = Strings.toBoolean(value);
        assign.accept(b != null ? Bln.get(b) : Str.get(value));
      }
      case final EnumOption<?> eo -> {
        final Object v = eo.get(normalizeEnum(value));
        if(v == null) return allowed(eo, value, (Object[]) eo.values());
        assign.accept(v);
      }
      case final OptionsOption<?> oo -> {
        final Options o = oo.newInstance();
        try {
          o.assign(value);
        } catch(final BaseXException ex) {
          Util.debug(ex);
          return Util.message(ex);
        }
        assign.accept(o);
      }
      case final NumbersOption no when options != null -> {
        final int v = Strings.toInt(value);
        if(v == Integer.MIN_VALUE) return Util.info(Text.OPT_NUMBER_X_X, name, value);
        int[] ii = (int[]) options.get(option);
        if(index == -1) {
          if(ii == null) ii = new int[0];
          final IntList il = new IntList(ii.length + 1);
          for(final int i : ii) il.add(i);
          assign.accept(il.add(v).finish());
        } else {
          if(index < 0 || index >= ii.length) return Util.info(Text.OPT_OFFSET_X, name);
          // the current value may be the default value, which is shared by all instances
          final int[] copy = ii.clone();
          copy[index] = v;
          assign.accept(copy);
        }
      }
      case final StringsOption so when options != null -> {
        String[] ss = (String[]) options.get(option);
        if(index == -1) {
          if(ss == null) ss = new String[0];
          final StringList sl = new StringList(ss.length + 1);
          for(final String s : ss) sl.add(s);
          assign.accept(sl.add(value).finish());
        } else if(index == 0) {
          final int i = Strings.toInt(value);
          if(i < 0) return Util.info(Text.OPT_NUMBER_X_X, name, value);
          options.put(option, new String[i]);
        } else {
          if(index <= 0 || index > ss.length) return Util.info(Text.OPT_OFFSET_X, name);
          final String[] copy = ss.clone();
          copy[index - 1] = value;
          assign.accept(copy);
        }
      }
      default -> {
        throw Util.notExpected("Unsupported option (%): %", Util.className(option), option);
      }
    }
    return null;
  }

  /**
   * Returns a message with allowed keys.
   * @param option option
   * @param value supplied value
   * @param all allowed values
   * @return error string
   */
  public static String allowed(final Option<?> option, final String value, final Object... all) {
    return removed(Util.info(Text.OPT_ONEOF_X_X_X, option.name(), value, list(all)),
        Removed.value(option.name(), value));
  }

  // PRIVATE METHODS ==============================================================================

  /**
   * Returns a comma-separated list of the specified values.
   * @param values values
   * @return list
   */
  private static String list(final Object... values) {
    final TokenBuilder tb = new TokenBuilder();
    for(final Object value : values) {
      if(!tb.isEmpty()) tb.add(", ");
      tb.add(value);
    }
    return tb.toString();
  }

  /**
   * Reads the configuration file and initializes the options.
   * The file is located in the project home directory.
   * @param io options file
   */
  private synchronized void read(final IOFile io) {
    file = io;
    final boolean exists = file.exists();
    if(exists) {
      try(NewlineInput ni = new NewlineInput(io)) {
        for(String line; (line = ni.readLine()) != null;) {
          line = line.trim();
          if(line.isEmpty() || line.charAt(0) == '#') continue;
          final String name = name(line);
          if(name == null) {
            Util.errln(file + ": line \"" + line + "\" ignored.");
            continue;
          }
          final int d = line.indexOf('=');
          final String key = line.substring(0, d).trim(), val = line.substring(d + 1).trim();
          final String suffix = key.substring(name.length());
          final int num = suffix.isEmpty() ? 0 : Strings.toInt(suffix);

          if(meta.definitions.containsKey(name)) {
            try {
              assign(name, val, num);
            } catch(final BaseXException ex) {
              Util.errln(file + ": " + ex.getMessage());
            }
          } else if(!assignOther(name, val)) {
            final String similar = Removed.option(name) != null ? null :
              Levenshtein.similar(token(name), meta.definitions.keySet().toArray(String[]::new));
            Util.errln(file + ": " + (similar != null ?
              Util.info(Text.UNKNOWN_OPT_SIMILAR_X_X, name, similar) : unknown(name)));
          }
        }
      } catch(final IOException ex) {
        Util.errln(file + ": file could not be parsed.");
        Util.errln(ex);
      }
    }
    persisted = values.clone();
    if(!exists) write();
  }

  /**
   * Assigns the specified name and value.
   * @param name name of option
   * @param value value to be assigned
   * @param qc query context
   * @param info input info (can be {@code null})
   * @throws QueryException query exception
   */
  private synchronized void assign(final String name, final Value value, final QueryContext qc,
      final InputInfo info) throws QueryException {

    final Option<?> option = definitions().get(name);
    if(option == null) {
      if(getClass() == Options.class || name.startsWith("Q{")) return;
      throw INVALIDOPTION_X.get(info, similar(name));
    }

    final QueryFunction<SeqType, QueryException> expected = type -> {
      final SeqType st = value.seqType();
      // suggest a boolean literal for lexical booleans ("yes", "no", ...)
      final Boolean bool = type.type == BasicType.BOOLEAN && value instanceof final Item it &&
        it.type.isStringOrUntyped() ? Strings.toBoolean(string(it.string(info))) : null;
      return bool != null ?
        INVALIDBOOLOPTION_X_X_X_X_X.get(info, name, type, Bln.get(bool), st, value) :
        INVALIDOPTION_X_X_X_X.get(info, name, type, st, value);
    };

    // apply coercion rules if a required type is defined (other values are parsed lexically)
    Value val = value;
    final SeqType required = option.seqType();
    if(required != null) {
      try {
        // without query context, values must already have the required type
        if(qc != null) val = required.coerce(value, qc, info);
        else if(!required.instance(value)) throw expected.apply(required);
      } catch(final QueryException ex) {
        throw ex.error() == INVTYPE_X ? expected.apply(required) : ex;
      }
      // empty sequence: reset option to its default value
      if(val.isEmpty()) {
        put(option, option.copy());
        return;
      }
    }
    final Item item = val.size() == 1 ? (Item) val : null;

    final Object result = switch(option) {
      case final ValueOption vo -> val;
      // coercion has already yielded a single boolean
      case final BooleanOption bo -> item.bool(info);
      case final NumberOption no -> {
        final long l = item.itr(info);
        if(l != (int) l) throw expected.apply(SeqType.get(BasicType.INT, Occ.EXACTLY_ONE));
        yield (int) l;
      }
      case final StringOption so -> serialize(val, info);
      case final StringsOption so -> {
        final StringList list = new StringList();
        for(final Item it :  val) list.add(serialize(it, info));
        yield list.finish();
      }
      case final NumbersOption no -> {
        final IntList list = new IntList();
        // values beyond the int range are clamped (e.g. column positions that cannot exist)
        for(final Item it :  val) {
          list.add(Math.clamp(it.itr(info), Integer.MIN_VALUE, Integer.MAX_VALUE));
        }
        yield list.finish();
      }
      case final EnumOption<?> eo -> {
        final String string = normalizeEnum(serialize(val, info));
        final Object constant = eo.get(string);
        if(constant == null) {
          throw INVALIDOPTIONVALUE_X.get(info, allowed(eo, string, (Object[]) eo.values()));
        }
        yield constant;
      }
      case final OptionsOption<?> oo -> {
        if(!(item instanceof final XQMap map)) throw expected.apply(Types.MAP_O);
        final Options options = oo.newInstance();
        options.assign(map, qc, info);
        yield options;
      }
    };
    put(option, result);
  }

  /**
   * Normalizes an enumeration value.
   * Contains various tweaks for peculiarities of output declarations.
   * @param value value
   * @return normalized value
   */
  private static String normalizeEnum(final String value) {
    String v = value.trim();
    // Boolean properties
    final Boolean b = Strings.toBoolean(v);
    if(b == Boolean.TRUE) return Text.YES;
    if(b == Boolean.FALSE) return Text.NO;
    if(v.isEmpty()) return YesNoOmit.OMIT.toString();
    // QName properties
    if(v.startsWith("Q{")) {
      final byte[][] parsed = QNm.parseExpanded(token(v), false);
      if(parsed != null && parsed[1].length == 0) v = string(parsed[0]);
    }
    return v;
  }

  /**
   * Assigns the specified name and value.
   * @param name name of option
   * @param value value to be assigned
   * @param index index of an array value (optional, can be {@code -1})
   * @return {@code false} if the option is unknown
   * @throws BaseXException database exception
   */
  private synchronized boolean assign(final String name, final String value, final int index)
      throws BaseXException {

    final Option<?> option = meta.definitions.get(name);
    if(option == null) return false;
    final String err = assign(option, value, index, v -> put(option, v), this);
    if(err != null) throw new BaseXException(err);

    return true;
  }

  /**
   * Returns a map representation of the comma-separated options string.
   * @param string options string
   * @return map
   */
  private static Map<String, String> toMap(final String string) {
    return toMap(string, new HashMap<>(), String::trim);
  }

  /**
   * Parses a comma-separated string of key/value pairs. Keys and values are separated by an
   * equals sign; literal commas in values are duplicated.
   * @param string string representation
   * @param map target map (defines the iteration order of the entries)
   * @param name key conversion
   * @return supplied map
   */
  public static Map<String, String> toMap(final String string, final Map<String, String> map,
      final UnaryOperator<String> name) {

    final StringBuilder key = new StringBuilder(), value = new StringBuilder();
    final Runnable add = () -> map.put(name.apply(key.toString()), value.toString());

    boolean left = true;
    final int sl = string.length();
    for(int s = 0; s < sl; s++) {
      final char ch = string.charAt(s);
      if(left) {
        if(ch == '=') {
          left = false;
        } else {
          key.append(ch);
        }
      } else {
        if(ch == ',') {
          if(s + 1 == sl || string.charAt(s + 1) != ',') {
            add.run();
            key.setLength(0);
            value.setLength(0);
            left = true;
            continue;
          }
          // literal commas are escaped by a second comma
          s++;
        }
        value.append(ch);
      }
    }
    if(!left) add.run();
    return map;
  }
}
