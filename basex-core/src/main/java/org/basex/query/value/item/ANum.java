package org.basex.query.value.item;

import java.math.*;

import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.*;
import org.basex.query.func.fn.FnRound.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * Abstract super class for all numeric items.
 * Useful for removing exceptions and unifying hash values.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public abstract class ANum extends Item {
  /** Limit up to which all integers have an exact double representation. */
  public static final long EXACT = 1L << 53;

  /**
   * Constructor.
   * @param type type
   */
  ANum(final Type type) {
    super(type);
  }

  /* Removing "throws QueryException" */

  @Override
  public final byte[] string(final InputInfo ii) {
    return string();
  }

  @Override
  public final double dbl(final InputInfo ii) {
    return dbl();
  }

  @Override
  public final long itr(final InputInfo ii) {
    return itr();
  }

  @Override
  public final float flt(final InputInfo ii) {
    return flt();
  }

  @Override
  public final boolean atomicEqual(final Item item) throws QueryException {
    return this == item || item instanceof ANum && compare(item, null, true, null, null) == 0;
  }

  /**
   * Returns a string representation of the value.
   * @return string value
   */
  public abstract byte[] string();

  /**
   * Returns a string representation of the value in JavaScript notation.
   * @return string value
   */
  public byte[] jsonString() {
    return string();
  }

  /**
   * Returns the value as long, truncated and saturated at the long limits (NaN: {@code 0}).
   * @return long value
   */
  public abstract long itr();

  /**
   * Returns a double representation of the value.
   * @return double value
   */
  public abstract double dbl();

  /**
   * Returns the 32-bit integer that is equal to this number.
   * @return integer or {@link Integer#MIN_VALUE}
   */
  public int toInt() {
    final double d = dbl();
    final int i = (int) d;
    return d == i ? i : Integer.MIN_VALUE;
  }

  /**
   * Returns a float representation of the value.
   * @return float value
   */
  protected abstract float flt();

  /**
   * Returns an absolute value.
   * @return absolute value
   */
  public abstract ANum abs();

  /**
   * Returns a ceiling value.
   * @return ceiling value
   */
  public abstract ANum ceiling();

  /**
   * Returns a floor value.
   * @return floor value
   */
  public abstract ANum floor();

  /**
   * Returns a rounded value.
   * @param prec precision
   * @param mode rounding mode
   * @return rounded value
   */
  public abstract ANum round(int prec, RoundMode mode);

  /**
   * Adds a number, using the arithmetic of the promoted type (integer overflow: decimal).
   * @param num number to be added
   * @return sum
   * @throws QueryException query exception
   */
  public final ANum add(final ANum num) throws QueryException {
    if(this instanceof Dbl || num instanceof Dbl) return Dbl.get(dbl() + num.dbl());
    if(this instanceof Flt || num instanceof Flt) return Flt.get(flt() + num.flt());
    if(this instanceof Itr && num instanceof Itr) {
      final long sum = Util.add(itr(), num.itr());
      if(sum != Long.MIN_VALUE) return Itr.get(sum);
    }
    return Dec.get(dec(null).add(num.dec(null)));
  }

  @Override
  public final boolean comparable(final Item item) {
    return item instanceof ANum;
  }

  /**
   * Returns the numeric value of an item, converting untyped values to integers, decimals or, if
   * this fails, to doubles.
   * @param item item
   * @param ii input info (can be {@code null})
   * @return number
   * @throws QueryException query exception
   */
  public static ANum decimal(final Item item, final InputInfo ii) throws QueryException {
    if(item instanceof final ANum num) return num;
    final byte[] string = item.string(ii);
    final long l = Token.toLong(string);
    if(l != Long.MIN_VALUE) return Itr.get(l);
    final BigDecimal bd = Dec.parse(string, ii, false);
    return bd != null ? Dec.get(bd) : Dbl.get(Dbl.parse(string, ii));
  }

  /**
   * Checks if this is a floating-point number.
   * @return result of check
   */
  public final boolean floating() {
    return this instanceof Dbl || this instanceof Flt;
  }

  /**
   * Checks if {@link #itr()} returns the exact value of this number.
   * @return result of check
   * @throws QueryException query exception
   */
  public final boolean integral() throws QueryException {
    return this instanceof Itr || atomicEqual(Itr.get(itr()));
  }

  /**
   * Compares a number with the numeric value of an item.
   * @param item value to be compared
   * @param transitive transitive comparison
   * @param ii input info
   * @return difference
   * @throws QueryException query exception
   */
  final int compare(final Item item, final boolean transitive, final InputInfo ii)
      throws QueryException {
    final ANum num = decimal(item, ii);
    if(this instanceof Itr && num instanceof Itr) return Long.compare(itr(), num.itr());
    if(num.floating()) {
      final double d = num.dbl();
      // integers and decimals are finite
      if(!Double.isFinite(d)) return Dbl.compare(0, d, transitive);
      // integers in the exact double range can be compared without decimal conversion
      if(this instanceof Itr && Math.abs(dbl()) < EXACT) return Dbl.compare(dbl(), d, transitive);
    }
    return dec(ii).compareTo(num.dec(ii));
  }

  @Override
  public boolean predicate(final QueryContext qc, final InputInfo ii, final long pos) {
    return dbl() == pos;
  }

  @Override
  public final Expr simplifyFor(final Simplify mode, final CompileContext cc)
      throws QueryException {
    Expr expr = this;
    if(mode == Simplify.PREDICATE && Pos.position(this) == 0 ||
        mode == Simplify.EBV && !bool(null)) {
      // predicate: E[0] → E[false()]
      // EBV: if(0) → if(false())
      expr = Bln.FALSE;
    }
    return cc.simplify(this, expr, mode);
  }

  @Override
  public final Expr optimizePos(final CmpOp op, final CompileContext cc) throws QueryException {
    final double d = dbl();
    // exact position, or 0 if the number is fractional or out of range
    final long l = Pos.position(this);
    // position() = 1.5 → false(), position() != 0 → true(), position() >= 0 → true()
    final Bln result = switch(op) {
      case EQ -> l <= 0 ? Bln.FALSE : null;
      case NE -> l <= 0 ? Bln.TRUE : null;
      case LE, LT -> d < 1 ? Bln.FALSE : null;
      case GE, GT -> d < 1 ? Bln.TRUE : null;
    };
    if(result != null) return result;
    // convert numbers without fractional part
    // position() = 2.0 → position() = 2
    return this instanceof Itr || l <= 0 ? this : Itr.get(l);
  }

  @Override
  public final int hashCode() {
    // equal values for different numeric types must return identical hash values!
    // 0.0 and -0.0 must yield the same hash
    final double d = dbl() + 0.0;
    final int i = (int) d;
    // fast path: value fits in int
    if(d == i) return i;
    // general path: distribute bits to improve hashing
    final long bits = Double.doubleToLongBits(d);
    int h = (int) (bits ^ bits >>> 32);
    h ^= h >>> 20 ^ h >>> 12;
    return h ^ h >>> 7 ^ h >>> 4;
  }

  /**
   * Returns the value as numeric literal.
   * @return literal, or {@code null} if the type has no literal form
   */
  public final byte[] literal() {
    // decimal point and exponent tell a decimal and a double from an integer literal
    if(type == BasicType.INTEGER) return string();
    final String suffix;
    if(type == BasicType.DECIMAL) suffix = ".0";
    else if(type == BasicType.DOUBLE && Double.isFinite(dbl())) suffix = "E0";
    else return null;
    final byte[] string = string();
    return Token.contains(string, suffix.charAt(0)) ? string : Token.concat(string, suffix);
  }

  @Override
  public final void toString(final QueryString qs) {
    final byte[] literal = qs.error() ? string() : literal();
    if(literal == null) qs.constructor(type, string());
    else if(literal[0] == '-') qs.open().token(literal).close();
    else qs.token(literal);
  }
}
