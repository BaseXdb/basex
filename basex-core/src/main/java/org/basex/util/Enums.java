package org.basex.util;

import java.util.*;

/**
 * <p>This class provides convenience operations for enums.</p>
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Enums {
  /** Enum values, indexed by their string representation. */
  private static final ClassValue<Map<String, Object>> VALUES = new ClassValue<>() {
    @Override
    protected Map<String, Object> computeValue(final Class<?> type) {
      final Map<String, Object> map = new HashMap<>();
      for(final Object value : type.getEnumConstants()) map.putIfAbsent(value.toString(), value);
      return map;
    }
  };

  /** Hidden constructor. */
  private Enums() { }

  /**
   * Returns the specified enum value.
   * @param <V> enum value
   * @param type enum class
   * @param value value to be found
   * @return enum or {@code null}
   */
  public static <V extends Enum<V>> V get(final Class<V> type, final String value) {
    return type.cast(VALUES.get(type).get(value));
  }

  /**
   * Checks if this is one of the specified errors.
   * @param <V> enum value
   * @param value value to be found
   * @param candidates candidates
   * @return result of check
   */
  @SafeVarargs
  public static <V extends Enum<V>> boolean oneOf(final V value, final V... candidates) {
    for(final V c : candidates) {
      if(value == c) return true;
    }
    return false;
  }

  /**
   * Helper function for converting enumeration names to strings.
   * @param en enumeration
   * @return lower-case string with '_' replaced by '-'
   */
  public static String string(final Enum<?> en) {
    return en.name().toLowerCase(Locale.ENGLISH).replace('_', '-');
  }
}
