package org.basex.io.serial.json;

import static org.basex.query.QueryError.*;
import static org.basex.util.Token.*;

import java.io.*;
import java.util.*;
import java.util.regex.*;

import org.basex.build.json.*;
import org.basex.io.parse.json.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.options.*;

/**
 * Abstract JSON serializer class.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class JsonSerializer extends StandardSerializer {
  /** QName: fn:null. */
  private static final QNm FN_NULL = new QNm(JsonConstants.NULL, QueryText.FN_URI);
  /** Valid JSON number. */
  private static final Pattern VALID_NUMBER =
      Pattern.compile("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][-+]?\\d+)?");
  /** Number that can be normalized to a valid JSON number. */
  private static final Pattern NUMBER_INPUT =
      Pattern.compile("[-+]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][-+]?\\d+)?");

  /** JSON options. */
  final JsonSerialOptions jopts;
  /** Escape special characters. */
  final boolean escape;
  /** Escape special solidus. */
  final boolean escapeSolidus;
  /** Lines. */
  final boolean lines;
  /** Allow duplicate names. */
  final boolean nodups;

  /**
   * Returns a JSON serializer for the given serialization options.
   * @param os output stream reference
   * @param so serialization options
   * @return serializer
   * @throws IOException I/O exception
   */
  public static Serializer get(final OutputStream os, final SerializerOptions so)
      throws IOException {
    final JsonSerialOptions jopts = so.get(SerializerOptions.JSON);
    if(jopts.unsupportedMapping()) throw SERPARAM_X.getIO(Options.unknown(JsonOptions.MAPPING));
    return switch(jopts.get(JsonOptions.FORMAT)) {
      case JSONML -> new JsonMLSerializer(os, so);
      case W3_XML -> new JsonW3XmlSerializer(os, so);
      default     -> new JsonNodeSerializer(os, so);
    };
  }

  /**
   * Constructor.
   * @param os output stream
   * @param sopts serialization parameters
   * @throws IOException I/O exception
   */
  JsonSerializer(final OutputStream os, final SerializerOptions sopts) throws IOException {
    super(os, sopts);
    jopts = sopts.get(SerializerOptions.JSON);
    escape = jopts.get(JsonSerialOptions.ESCAPE);
    escapeSolidus = escape && !canonical && jopts.get(JsonSerialOptions.ESCAPE_SOLIDUS) &&
        sopts.yes(SerializerOptions.ESCAPE_SOLIDUS);
    nodups = !sopts.yes(SerializerOptions.ALLOW_DUPLICATE_NAMES);
    lines = sopts.yes(SerializerOptions.JSON_LINES);
    final Boolean ji = jopts.get(JsonSerialOptions.INDENT);
    if(ji != null) indent = ji;
  }

  @Override
  protected void item(final Item item) throws IOException {
    if(sep) {
      if(!lines) throw SERJSON.getIO();
      out.print('\n');
    }
    if(item == null || item instanceof final QNm qnm && qnm.eq(FN_NULL)) {
      out.print(JsonConstants.NULL);
    } else {
      super.item(item);
    }
    sep = true;
  }

  /**
   * Serializes a value.
   * @param value value
   * @throws IOException I/O exception
   */
  private void serialize(final Value value) throws IOException {
    if(value.size() > 1) throw SERJSONSEQ.getIO();
    sep = false;
    item(value.isEmpty() ? null : (Item) value);
  }

  @Override
  public void function(final FItem item) throws IOException {
    try {
      if(item instanceof final XQMap map) {
        level++;
        out.print('{');

        boolean s = false;
        final TokenSet set = nodups ? new TokenSet() : null;
        final int[] order = order(map);
        final long size = map.structSize();
        for(long p = 0; p < size; p++) {
          final long i = order != null ? order[(int) p] : p;
          final byte[] name = map.keyAt(i).string(null);
          if(nodups) {
            if(set.contains(name)) throw SERDUPL_X.getIO(name);
            set.put(name);
          }
          if(s) out.print(',');
          indent();
          string(name);
          out.print(':');
          if(indent) out.print(' ');
          serialize(map.valueAt(i));
          s = true;
        }

        level--;
        indent();
        out.print('}');
      } else if(item instanceof final XQArray array) {
        level++;
        out.print('[');

        boolean s = false;
        for(final Value value : array.members()) {
          if(s) out.print(',');
          indent();
          serialize(value);
          s = true;
        }

        level--;
        indent();
        out.print(']');
      } else {
        throw SERJSONFUNC_X.getIO(item.type);
      }
    } catch(final QueryException ex) {
      throw new QueryIOException(ex);
    }
    sep = true;
  }

  /**
   * Returns the entry positions of the given map in canonical order, if required. Per RFC8785,
   * "property name strings to be sorted are formatted as arrays of UTF-16 [UNICODE] code units.
   * The sorting is based on pure value comparisons, where code units are treated as unsigned
   * integers, independent of locale settings". This is achieved here by sorting the keys as
   * strings.
   * @param map map
   * @return positions, or {@code null} if the entries are serialized in their original order
   * @throws QueryException query exception
   */
  private int[] order(final XQMap map) throws QueryException {
    final int size = (int) map.structSize();
    if(!canonical || size < 2) return null;

    record Key(String string, int index) { }
    final ArrayList<Key> list = new ArrayList<>(size);
    for(int i = 0; i < size; i++) list.add(new Key(Token.string(map.keyAt(i).string(null)), i));
    return list.stream().sorted(Comparator.comparing(Key::string)).mapToInt(Key::index).toArray();
  }

  @Override
  protected void atomic(final Item item) throws IOException {
    try {
      final Type type = item.type;
      if(type.oneOf(BasicType.DOUBLE, BasicType.FLOAT) || canonical && type.isNumber()) {
        final double d = item.dbl(null);
        if(Double.isFinite(d)) {
          final byte[] s = Dbl.string(d);
          out.print(canonical && s == NEGATIVE_ZERO ? token(0) : s);
        } else {
          if(canonical) throw SERNUMBER_X.getIO(d);
          out.print(d == Double.POSITIVE_INFINITY ? JsonConstants.INF :
            d == Double.NEGATIVE_INFINITY ? JsonConstants.NINF : JsonConstants.NULL);
        }
      } else if(type == BasicType.BOOLEAN || type.isNumber()) {
        out.print(item.string(null));
      } else {
        string(item.string(null));
      }
    } catch(final QueryException ex) {
      throw new QueryIOException(ex);
    }
  }

  @Override
  protected void indent() throws IOException {
    if(!lines) super.indent();
    else if(indent) out.print(' ');
  }

  @Override
  protected boolean separate() {
    return false;
  }

  /**
   * Serializes a JSON string.
   * @param string string
   * @throws IOException I/O exception
   */
  protected final void string(final byte[] string) throws IOException {
    out.print('"');
    expand(string, this::printUnmapped);
    out.print('"');
  }

  /**
   * Normalizes a number to the JSON syntax.
   * @param value value
   * @return JSON number, or {@code null} if the value is invalid
   */
  static byte[] number(final byte[] value) {
    final byte[] trimmed = trim(value);
    final String string = Token.string(trimmed);
    if(VALID_NUMBER.matcher(string).matches()) return trimmed;
    if(!NUMBER_INPUT.matcher(string).matches()) return null;

    return token(string.
        replaceAll("^\\+", "").
        replaceAll("^(-?)0+([\\d])", "$1$2").
        replaceAll("^(-?)(\\.)", "$10$2").
        replaceAll("(\\.)([\\D]|$)", "$10$2"));
  }

  /**
   * Prints a character as escape sequence.
   * @param cp codepoint
   * @throws IOException I/O exception
   */
  private void printEscaped(final int cp) throws IOException {
    if(Character.isBmpCodePoint(cp)) {
      printUnicode(cp);
    } else {
      printUnicode(Character.highSurrogate(cp));
      printUnicode(Character.lowSurrogate(cp));
    }
  }

  /**
   * Prints a UTF-16 code unit as Unicode escape sequence.
   * @param cu code unit
   * @throws IOException I/O exception
   */
  private void printUnicode(final int cu) throws IOException {
    // RFC 8785 requires lowercase hexadecimal digits
    final byte[] hex = hex(cu, 4);
    out.print('\\');
    out.print('u');
    out.print(canonical ? lc(hex) : hex);
  }

  @Override
  protected final void print(final int cp) throws IOException {
    if(!encodable(cp)) {
      printEscaped(cp);
    } else if(escape) {
      switch(cp) {
        case '\b' -> {
          out.print('\\');
          out.print('b');
        }
        case '\f' -> {
          out.print('\\');
          out.print('f');
        }
        case '\n' -> {
          out.print('\\');
          out.print('n');
        }
        case '\r' -> {
          out.print('\\');
          out.print('r');
        }
        case '\t' -> {
          out.print('\\');
          out.print('t');
        }
        case '"' -> {
          out.print('\\');
          out.print('"');
        }
        case '/' -> {
          if(escapeSolidus) out.print('\\');
          out.print('/');
        }
        case '\\' -> {
          out.print('\\');
          out.print('\\');
        }
        default -> {
          if(cp < 0x20 || !canonical && cp >= 0x7F && cp <= 0x9F) printEscaped(cp);
          else out.print(cp);
        }
      }
    } else {
      out.print(cp);
    }
  }

  @Override
  public void close() throws IOException {
    if(!sep && !lines) out.print(JsonConstants.NULL);
    super.close();
  }
}
