package org.basex.query.func.java;

import static org.basex.query.value.type.BasicType.*;
import static org.basex.query.value.type.NodeType.*;

import java.math.*;
import java.net.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.AbstractMap.*;
import java.util.Map.*;

import javax.xml.namespace.*;

import org.basex.query.*;
import org.basex.query.value.array.*;
import org.basex.query.value.item.*;
import org.basex.query.value.map.*;
import org.basex.query.value.node.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.w3c.dom.*;

/**
 * Pre-defined Java/XQuery type mappings.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
@SuppressWarnings({ "rawtypes", "unchecked" })
final class JavaMapping {
  /** Private constructor. */
  private JavaMapping() { }

  /** Pairs with simple type conversions. */
  private static final Entry[] ATOMIC = {
    new SimpleEntry(BigDecimal.class, DECIMAL),
    new SimpleEntry(BigInteger.class, UNSIGNED_LONG),
    new SimpleEntry(boolean.class, BOOLEAN),
    new SimpleEntry(Boolean.class, BOOLEAN),
    new SimpleEntry(byte.class, BYTE),
    new SimpleEntry(Byte.class, BYTE),
    new SimpleEntry(char.class, UNSIGNED_SHORT),
    new SimpleEntry(Character.class, UNSIGNED_SHORT),
    new SimpleEntry(double.class, DOUBLE),
    new SimpleEntry(Double.class, DOUBLE),
    new SimpleEntry(float.class, FLOAT),
    new SimpleEntry(Float.class, FLOAT),
    new SimpleEntry(int.class, INT),
    new SimpleEntry(Integer.class, INT),
    new SimpleEntry(long.class, INTEGER),
    new SimpleEntry(Long.class, INTEGER),
    new SimpleEntry(QName.class, QNAME),
    new SimpleEntry(short.class, SHORT),
    new SimpleEntry(Short.class, SHORT),
    new SimpleEntry(String.class, STRING),
    new SimpleEntry(URI.class, ANY_URI),
    new SimpleEntry(URL.class, ANY_URI),
  };
  /** Node pairs. */
  private static final Entry[] NODES = {
    new SimpleEntry(Attr.class, ATTRIBUTE),
    new SimpleEntry(Comment.class, COMMENT),
    new SimpleEntry(Document.class, DOCUMENT),
    new SimpleEntry(DocumentFragment.class, DOCUMENT),
    new SimpleEntry(Element.class, ELEMENT),
    new SimpleEntry(ProcessingInstruction.class, PROCESSING_INSTRUCTION),
    new SimpleEntry(Text.class, TEXT),
    new SimpleEntry(Node.class, XNODE),
  };
  /** XQuery pairs (no conversion required). */
  private static final Entry[] XQUERY = {
    // atomic types
    new SimpleEntry(ANum.class, NUMERIC),
    new SimpleEntry(Atm.class, UNTYPED_ATOMIC),
    new SimpleEntry(B64.class, BASE64_BINARY),
    new SimpleEntry(Bln.class, BOOLEAN),
    new SimpleEntry(Dat.class, DATE),
    new SimpleEntry(Dbl.class, DOUBLE),
    new SimpleEntry(Dec.class, DECIMAL),
    new SimpleEntry(DTDur.class, DAY_TIME_DURATION),
    new SimpleEntry(Dtm.class, DATE_TIME),
    new SimpleEntry(Dur.class, DURATION),
    new SimpleEntry(Flt.class, FLOAT),
    new SimpleEntry(Hex.class, HEX_BINARY),
    new SimpleEntry(Itr.class, INTEGER),
    new SimpleEntry(Item.class, ITEM),
    new SimpleEntry(QNm.class, QNAME),
    new SimpleEntry(Str.class, STRING),
    new SimpleEntry(Tim.class, TIME),
    new SimpleEntry(Uri.class, ANY_URI),
    new SimpleEntry(YMDur.class, YEAR_MONTH_DURATION),
    // node types
    new SimpleEntry(XNode.class, XNODE),
    new SimpleEntry(DBNode.class, XNODE),
    new SimpleEntry(FAttr.class, ATTRIBUTE),
    new SimpleEntry(FComm.class, COMMENT),
    new SimpleEntry(FDoc.class, DOCUMENT),
    new SimpleEntry(FElem.class, ELEMENT),
    new SimpleEntry(FNode.class, XNODE),
    new SimpleEntry(FNSpace.class, NAMESPACE),
    new SimpleEntry(FPI.class, PROCESSING_INSTRUCTION),
    new SimpleEntry(FTxt.class, TEXT),
    // function types
    new SimpleEntry(XQArray.class, Types.ARRAY),
    new SimpleEntry(XQMap.class, Types.MAP),
  };

  /** Date and time pairs. */
  private static final Entry[] TEMPORAL = {
    new SimpleEntry(Duration.class, DAY_TIME_DURATION),
    new SimpleEntry(Instant.class, DATE_TIME),
    new SimpleEntry(LocalDate.class, DATE),
    new SimpleEntry(LocalDateTime.class, DATE_TIME),
    new SimpleEntry(LocalTime.class, TIME),
    new SimpleEntry(MonthDay.class, G_MONTH_DAY),
    new SimpleEntry(OffsetDateTime.class, DATE_TIME),
    new SimpleEntry(OffsetTime.class, TIME),
    new SimpleEntry(Period.class, DURATION),
    new SimpleEntry(Year.class, G_YEAR),
    new SimpleEntry(YearMonth.class, G_YEAR_MONTH),
    new SimpleEntry(ZonedDateTime.class, DATE_TIME),
  };

  /** Atomic mappings. */
  private static final Map<Class<?>, Type> ATOMIC_MAP = Map.ofEntries(ATOMIC);
  /** XQuery mappings. */
  private static final Map<Class<?>, Type> XQUERY_MAP = Map.ofEntries(XQUERY);
  /** Date and time mappings. */
  private static final Map<Class<?>, Type> TEMPORAL_MAP = Map.ofEntries(TEMPORAL);
  /** Formatter for years. */
  private static final DateTimeFormatter YEAR = DateTimeFormatter.ofPattern("uuuu");

  /**
   * Returns an appropriate XQuery type for the specified Java class.
   * @param clazz Java class
   * @param atomic only check atomic mappings
   * @return type or {@code null}
   */
  static Type type(final Class<?> clazz, final boolean atomic) {
    Type type = ATOMIC_MAP.get(clazz);
    if(type == null && !atomic) {
      type = XQUERY_MAP.get(clazz);
      if(type == null) type = TEMPORAL_MAP.get(clazz);
      if(type == null) type = nodeType(clazz);
    }
    return type;
  }

  /**
   * Indicates if the specified Java class belongs to the Java date and time API.
   * @param clazz Java class
   * @return result of check
   */
  static boolean temporal(final Class<?> clazz) {
    return clazz.getPackageName().startsWith("java.time");
  }

  /**
   * Converts a Java date, time or duration to an XQuery item.
   * @param object Java object
   * @param info input info (can be {@code null})
   * @return item, or {@code null} if the object is no date, time or duration (can be {@code null})
   * @throws QueryException query exception
   */
  static Item item(final Object object, final InputInfo info) throws QueryException {
    Type type = TEMPORAL_MAP.get(object.getClass());
    if(type == null) return null;
    if(object instanceof final Duration duration) {
      return new DTDur(BigDecimal.valueOf(duration.getSeconds()).add(
        BigDecimal.valueOf(duration.getNano(), 9).stripTrailingZeros()), info);
    }

    final String string = switch(object) {
      case final Period period -> {
        final long months = period.toTotalMonths();
        final int days = period.getDays();
        if(days == 0) type = YEAR_MONTH_DURATION;
        // mixed signs: invalid lexical representation, rejected by the cast
        yield months < 0 && days > 0 || months > 0 && days < 0 ? period.toString() :
          (months < 0 || days < 0 ? "-P" : "P") + Math.abs(months) + 'M' +
          (days != 0 ? Math.abs(days) + "D" : "");
      }
      case final LocalDateTime dateTime -> DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(dateTime);
      case final LocalTime time -> DateTimeFormatter.ISO_LOCAL_TIME.format(time);
      case final OffsetDateTime dateTime -> DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(dateTime);
      case final OffsetTime time -> DateTimeFormatter.ISO_OFFSET_TIME.format(time);
      case final ZonedDateTime dateTime -> DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(dateTime);
      case final Year year -> YEAR.format(year);
      // Instant, LocalDate, YearMonth, MonthDay: ISO representation
      default -> object.toString();
    };
    // years with more than four digits: drop the sign that Java prepends
    return (Item) type.cast(Str.get(string.startsWith("+") ? string.substring(1) : string),
        null, info);
  }

  /**
   * Converts an XQuery date, time or duration to a Java object of the specified class.
   * @param item item
   * @param clazz Java class
   * @return Java object, or {@code null} if the item cannot be converted (can be {@code null})
   * @throws QueryException query exception
   */
  static Object java(final Item item, final Class<?> clazz) throws QueryException {
    try {
      // natural mapping, alternatives for specific classes
      final Object natural;
      Object other = null;
      if(item instanceof final Dur dur) {
        natural = dur.type.instanceOf(DAY_TIME_DURATION) && clazz != Period.class ?
          dur.toDuration() : dur.toPeriod();
      } else if(item instanceof final ADate date) {
        final Type type = date.type;
        final ZoneOffset offset = date.has(ADate.ZON) ?
          ZoneOffset.ofTotalSeconds(date.tz() * 60) : null;
        if(type.instanceOf(DATE_TIME)) {
          final LocalDateTime dateTime = date.toLocalDateTime();
          natural = offset != null ? OffsetDateTime.of(dateTime, offset) : dateTime;
          other = clazz == LocalDateTime.class ? dateTime :
            clazz == Instant.class ? date.toInstant(null) :
            clazz == ZonedDateTime.class && offset != null ? ZonedDateTime.of(dateTime, offset) :
            null;
        } else if(type == TIME) {
          final LocalTime time = date.toLocalDateTime().toLocalTime();
          natural = offset != null ? OffsetTime.of(time, offset) : time;
          other = clazz == LocalTime.class ? time : null;
        } else {
          natural = type == DATE ? date.toLocalDate() :
            type == G_YEAR ? Year.of(Math.toIntExact(date.yea())) :
            type == G_YEAR_MONTH ? YearMonth.of(Math.toIntExact(date.yea()), (int) date.mon()) :
            type == G_MONTH_DAY ? MonthDay.of((int) date.mon(), (int) date.day()) : null;
        }
      } else {
        return null;
      }
      return clazz.isInstance(natural) ? natural : other;
    } catch(final DateTimeException | ArithmeticException ex) {
      Util.debug(ex);
      return null;
    }
  }

  /**
   * Returns an appropriate XQuery node type for the specified Java class.
   * @param clazz Java class
   * @return type or {@code null}
   */
  private static Type nodeType(final Class<?> clazz) {
    for(final Entry<Class<?>, Type> pair : NODES) {
      if(pair.getKey().isAssignableFrom(clazz)) return pair.getValue();
    }
    return null;
  }
}
