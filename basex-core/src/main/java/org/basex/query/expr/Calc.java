package org.basex.query.expr;

import static org.basex.query.QueryError.*;
import static org.basex.query.func.Function.*;
import static org.basex.query.value.type.BasicType.*;
import static org.basex.query.expr.CalcOpt.*;

import java.math.*;

import org.basex.query.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * Calculation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public enum Calc {
  /** Addition. */
  ADD("+") {
    @Override
    public Item eval(final Item item1, final Item item2, final BasicType preferred,
        final InputInfo info) throws QueryException {
      final Type type1 = item1.type, type2 = item2.type;
      final boolean num1 = type1.isNumberOrUntyped(), num2 = type2.isNumberOrUntyped();
      if(num1 && num2) {
        return switch(numType(type1, type2, preferred)) {
          case INTEGER -> addInt(item1, item2, info);
          case DOUBLE  -> addDbl(item1, item2, info);
          case FLOAT   -> addFlt(item1, item2, info);
          default      -> addDec(item1, item2, info);
        };
      } else if(type1 == type2) {
        if(type1 == YEAR_MONTH_DURATION) return new YMDur((YMDur) item1, (YMDur) item2, true, info);
        if(type1 == DAY_TIME_DURATION) return new DTDur((DTDur) item1, (DTDur) item2, true, info);
      } else {
        if(type1.instanceOf(DATE_TIME)) return new Dtm((Dtm) item1, dur(info, item2), true, info);
        if(type2.instanceOf(DATE_TIME)) return new Dtm((Dtm) item2, dur(info, item1), true, info);
        if(type1 == DATE) return new Dat((Dat) item1, dur(info, item2), true, info);
        if(type2 == DATE) return new Dat((Dat) item2, dur(info, item1), true, info);
        if(type1 == TIME && type2 == DAY_TIME_DURATION)
          return new Tim((Tim) item1, (DTDur) item2, true, info);
        if(type2 == TIME && type1 == DAY_TIME_DURATION)
          return new Tim((Tim) item2, (DTDur) item1, true, info);
      }
      throw typeError(info, item1, item2);
    }

    @Override
    public Expr optimize(final Expr expr1, final Expr expr2, final BasicType preferred,
        final InputInfo info, final CompileContext cc) throws QueryException {
      // check for neutral number (-0 + 0 → 0)
      final Type type1 = expr1.seqType().atomType();
      final Type type = numType(type1, expr2.seqType().atomType(), preferred);
      if(expr2 instanceof final ANum num && num.dbl() == 0 &&
          (type1.instanceOf(DECIMAL) || Double.doubleToRawLongBits(num.dbl()) < 0)) {
        return cast(expr1, type, num.type, info, cc);
      }
      // $x + $x → $x * 2
      if(expr1.equals(expr2)) {
        return new Arith(info, expr1, Itr.get(2), MULTIPLY).optimize(cc);
      }
      // $x + -$y → $x - $y
      if(expr2 instanceof final Unary unry && unry.minus) {
        return new Arith(info, expr1, unry.expr, SUBTRACT).optimize(cc);
      }
      // -$x + $y → $y - $x
      if(expr1 instanceof final Unary unry && unry.minus) {
        return new Arith(info, expr2, unry.expr, SUBTRACT).optimize(cc);
      }
      return null;
    }

    @Override
    public Type type(final Type type1, final Type type2, final BasicType preferred) {
      if(type1 == type2) {
        if(type1 == YEAR_MONTH_DURATION) return YEAR_MONTH_DURATION;
        if(type1 == DAY_TIME_DURATION) return DAY_TIME_DURATION;
      }
      if(type1.instanceOf(DATE_TIME)) return type1;
      if(type2.instanceOf(DATE_TIME)) return type2;
      if(type1 == DATE || type2 == DATE) return DATE;
      if(type1 == TIME && type2 == DAY_TIME_DURATION ||
         type1 == DAY_TIME_DURATION && type2 == TIME) return TIME;
      return numOperandType(type1, type2, preferred);
    }

    @Override
    public Calc invert() {
      return SUBTRACT;
    }
  },

  /** Subtraction. */
  SUBTRACT("-") {
    @Override
    public Item eval(final Item item1, final Item item2, final BasicType preferred,
        final InputInfo info) throws QueryException {
      final Type type1 = item1.type, type2 = item2.type;
      final boolean num1 = type1.isNumberOrUntyped(), num2 = type2.isNumberOrUntyped();
      if(num1 && num2) {
        return switch(numType(type1, type2, preferred)) {
          case INTEGER -> subtractInt(item1, item2, info);
          case DOUBLE  -> subtractDbl(item1, item2, info);
          case FLOAT   -> subtractFlt(item1, item2, info);
          default      -> subtractDec(item1, item2, info);
        };
      } else if(type1.instanceOf(DATE_TIME) && type2.instanceOf(DATE_TIME)) {
        // no query context available: implicit timezone is taken from the system clock
        return new DTDur((ADate) item1, (ADate) item2, null, info);
      } else if(type1 == type2) {
        if(type1.oneOf(DATE, TIME)) return new DTDur((ADate) item1, (ADate) item2, null, info);
        if(type1 == DAY_TIME_DURATION) return new DTDur((DTDur) item1, (DTDur) item2, false, info);
        if(type1 == YEAR_MONTH_DURATION)
          return new YMDur((YMDur) item1, (YMDur) item2, false, info);
      } else {
        if(type1.instanceOf(DATE_TIME)) return new Dtm((Dtm) item1, dur(info, item2), false, info);
        if(type1 == DATE) return new Dat((Dat) item1, dur(info, item2), false, info);
        if(type1 == TIME && type2 == DAY_TIME_DURATION)
          return new Tim((Tim) item1, (DTDur) item2, false, info);
      }
      throw typeError(info, item1, item2);
    }

    @Override
    public Expr optimize(final Expr expr1, final Expr expr2, final BasicType preferred,
        final InputInfo info, final CompileContext cc) throws QueryException {

      // check for neutral number (-0 - -0 → 0)
      final Type type1 = expr1.seqType().atomType();
      final Type type = numType(type1, expr2.seqType().atomType(), preferred);
      if(expr2 instanceof final ANum num && num.dbl() == 0 &&
          (type1.instanceOf(DECIMAL) || Double.doubleToRawLongBits(num.dbl()) >= 0)) {
        return cast(expr1, type, num.type, info, cc);
      }
      // replace with neutral number; ignore floating numbers due to special cases (NaN, INF)
      // $x - $x → 0 (no rewrite for decimals, which may be integers at runtime)
      if(expr1.equals(expr2)) return type == INTEGER ? Itr.ZERO : null;
      // $x - -$y → $x + $y
      if(expr2 instanceof final Unary unry && unry.minus) {
        return new Arith(info, expr1, unry.expr, ADD).optimize(cc);
      }
      return null;
    }

    @Override
    public Type type(final Type type1, final Type type2, final BasicType preferred) {
      if(type1.instanceOf(DATE_TIME) && type2.instanceOf(DATE_TIME)) return DAY_TIME_DURATION;
      if(type1 == type2) {
        if(type1.oneOf(DATE, TIME, DAY_TIME_DURATION)) return DAY_TIME_DURATION;
        if(type1 == YEAR_MONTH_DURATION) return YEAR_MONTH_DURATION;
      }
      if(type1.instanceOf(DATE_TIME)) return type1;
      if(type1 == DATE) return DATE;
      if(type1 == TIME && type2 == DAY_TIME_DURATION) return TIME;
      return numOperandType(type1, type2, preferred);
    }

    @Override
    public Calc invert() {
      return ADD;
    }
  },

  /** Multiplication. */
  MULTIPLY("*") {
    @Override
    public Item eval(final Item item1, final Item item2, final BasicType preferred,
        final InputInfo info) throws QueryException {
      final Type type1 = item1.type, type2 = item2.type;
      final boolean num1 = type1.isNumberOrUntyped(), num2 = type2.isNumberOrUntyped();
      if(type1 == YEAR_MONTH_DURATION) {
        if(num2) return new YMDur((Dur) item1, item2.dbl(info), true, info);
      } else if(type2 == YEAR_MONTH_DURATION) {
        if(num1) return new YMDur((Dur) item2, item1.dbl(info), true, info);
      } else if(type1 == DAY_TIME_DURATION) {
        if(num2) return new DTDur((Dur) item1, item2.dbl(info), true, info);
      } else if(type2 == DAY_TIME_DURATION) {
        if(num1) return new DTDur((Dur) item2, item1.dbl(info), true, info);
      } else if(type1 == DURATION) {
        if(num2) return new Dur((Dur) item1, item2.dbl(info), true, info);
      } else if(type2 == DURATION) {
        if(num1) return new Dur((Dur) item2, item1.dbl(info), true, info);
      } else if(num1 && num2) {
        return switch(numType(type1, type2, preferred)) {
          case INTEGER -> multiplyInt(item1, item2, info);
          case DOUBLE  -> multiplyDbl(item1, item2, info);
          case FLOAT   -> multiplyFlt(item1, item2, info);
          default      -> multiplyDec(item1, item2, info);
        };
      }

      throw typeError(info, item1, item2);
    }

    @Override
    public Expr optimize(final Expr expr1, final Expr expr2, final BasicType preferred,
        final InputInfo info, final CompileContext cc) throws QueryException {

      final Type type1 = expr1.seqType().atomType();
      final Type type = numType(type1, expr2.seqType().atomType(), preferred);
      if(expr2 instanceof final ANum num) {
        final double dbl2 = num.dbl();
        // check for neutral number: $x * 1 → $x
        if(dbl2 == 1) return cast(expr1, type, num.type, info, cc);
        // check for absorbing number: $x * 0 → 0
        if(dbl2 == 0) return type == INTEGER ? Itr.ZERO :
          type1.instanceOf(DECIMAL) && num.type == DECIMAL ? Dec.ZERO : null;
      }
      // $x * $x → math:pow($x, 2)
      if(type == DOUBLE && expr1.equals(expr2)) {
        return cc.function(_MATH_POW, info, expr1, Dbl.get(2));
      }
      return unnegate(expr1, expr2, info, cc);
    }

    @Override
    public Type type(final Type type1, final Type type2, final BasicType preferred) {
      if(type1 == YEAR_MONTH_DURATION || type2 == YEAR_MONTH_DURATION) return YEAR_MONTH_DURATION;
      if(type1 == DAY_TIME_DURATION || type2 == DAY_TIME_DURATION) return DAY_TIME_DURATION;
      if(type1 == DURATION || type2 == DURATION) return DURATION;
      return numType(type1, type2, preferred);
    }

    @Override
    public Calc invert() {
      return DIVIDE;
    }
  },

  /** Division. */
  DIVIDE("div") {
    @Override
    public Item eval(final Item item1, final Item item2, final BasicType preferred,
        final InputInfo info) throws QueryException {
      final Type type1 = item1.type, type2 = item2.type;
      final boolean num1 = type1.isNumberOrUntyped(), num2 = type2.isNumberOrUntyped();
      if(type1 == type2) {
        if(type1 == YEAR_MONTH_DURATION) {
          final BigDecimal bd = BigDecimal.valueOf(((YMDur) item2).ymd());
          if(bd.doubleValue() == 0.0) throw DIVZERO_X.get(info, item1);
          return divide(BigDecimal.valueOf(((YMDur) item1).ymd()), bd);
        }
        if(type1 == DAY_TIME_DURATION) {
          final BigDecimal bd = ((DTDur) item2).dtd();
          if(bd.doubleValue() == 0.0) throw DIVZERO_X.get(info, item1);
          return divide(((DTDur) item1).dtd(), bd);
        }
      }
      if(type1 == YEAR_MONTH_DURATION) {
        if(num2) return new YMDur((Dur) item1, item2.dbl(info), false, info);
      } else if(type1 == DAY_TIME_DURATION) {
        if(num2) return new DTDur((Dur) item1, item2.dbl(info), false, info);
      } else if(type1 == DURATION) {
        if(num2) return new Dur((Dur) item1, item2.dbl(info), false, info);
      } else if(num1 && num2) {
        return switch(numType(type1, type2, preferred)) {
          case DOUBLE -> divideDbl(item1, item2, info);
          case FLOAT  -> divideFlt(item1, item2, info);
          default     -> divideDec(item1, item2, info);
        };
      }

      throw typeError(info, item1, item2);
    }

    @Override
    public Expr optimize(final Expr expr1, final Expr expr2, final BasicType preferred,
        final InputInfo info, final CompileContext cc) throws QueryException {

      // check for neutral number
      final Type type1 = expr1.seqType().atomType(), type2 = expr2.seqType().atomType();
      // $x div 1 → xs:decimal($x)
      if(expr2 instanceof final ANum num && num.dbl() == 1) {
        return cast(expr1, type(type1, type2, preferred), DECIMAL, info, cc);
      }
      // check for identical operands; ignore floating numbers due to special cases (NaN, INF)
      // $x div $x → 1
      if(expr1.equals(expr2)) {
        return type1.instanceOf(DECIMAL) ? Dec.ONE : null;
      }
      return unnegate(expr1, expr2, info, cc);
    }

    @Override
    public Type type(final Type type1, final Type type2, final BasicType preferred) {
      if(type1 == type2 && type1.oneOf(YEAR_MONTH_DURATION, DAY_TIME_DURATION)) return DECIMAL;
      if(type1 == YEAR_MONTH_DURATION) return YEAR_MONTH_DURATION;
      if(type1 == DAY_TIME_DURATION) return DAY_TIME_DURATION;
      if(type1 == DURATION) return DURATION;
      final Type type = numType(type1, type2, preferred);
      return type == INTEGER ? DECIMAL : type;
    }

    @Override
    public Calc invert() {
      return MULTIPLY;
    }
  },

  /** Integer division. */
  DIVIDEINT("idiv") {
    @Override
    public Itr eval(final Item item1, final Item item2, final BasicType preferred,
        final InputInfo info) throws QueryException {
      final Type type1 = item1.type, type2 = item2.type;
      final boolean num1 = type1.isNumberOrUntyped(), num2 = type2.isNumberOrUntyped();
      if(num1 && num2) {
        return switch(numType(type1, type2, preferred)) {
          case INTEGER -> divideIntInt(item1, item2, info);
          case DOUBLE  -> divideIntDbl(item1, item2, info);
          case FLOAT   -> divideIntFlt(item1, item2, info);
          default      -> divideIntDec(item1, item2, info);
        };
      }
      throw typeError(info, item1, item2);
    }

    @Override
    public Expr optimize(final Expr expr1, final Expr expr2, final BasicType preferred,
        final InputInfo info, final CompileContext cc) throws QueryException {

      // check for neutral number
      final Type type1 = expr1.seqType().atomType();
      final Type type = numType(type1, expr2.seqType().atomType(), preferred);
      // $x idiv 1 → xs:integer($x)
      if(type1.instanceOf(INTEGER) && expr2 instanceof final ANum num && num.dbl() == 1) {
        return new Cast(info, expr1, Types.INTEGER_O).optimize(cc);
      }
      // check for identical operands; ignore floating numbers due to special cases (NaN, INF)
      // $x idiv $x → 1
      if(expr1.equals(expr2)) {
        return type1.instanceOf(DECIMAL) ? Itr.ONE : null;
      }
      // $x * 6 idiv 3 → $x * 2, $x * 2 idiv 6 → $x idiv 3
      if(type == INTEGER && expr1 instanceof final Arith arth && arth.calc == MULTIPLY &&
          arth.arg(1) instanceof final Itr itr1 && expr2 instanceof final Itr itr2) {
        final long m = itr1.itr(), d = itr2.itr();
        if(m != 0 && d != 0 && m != Long.MIN_VALUE && d != Long.MIN_VALUE) {
          if(m % d == 0) return new Arith(info, arth.arg(0), Itr.get(m / d), MULTIPLY).optimize(cc);
          if(d % m == 0) return new Arith(info, arth.arg(0), Itr.get(d / m), this).optimize(cc);
        }
      }
      return unnegate(expr1, expr2, info, cc);
    }

    @Override
    public Type type(final Type type1, final Type type2, final BasicType preferred) {
      return INTEGER;
    }

    @Override
    public Calc invert() {
      return null;
    }
  },

  /** Modulo. */
  MODULO("mod") {
    @Override
    public Item eval(final Item item1, final Item item2, final BasicType preferred,
        final InputInfo info) throws QueryException {
      final Type type1 = item1.type, type2 = item2.type;
      final boolean num1 = type1.isNumberOrUntyped(), num2 = type2.isNumberOrUntyped();
      if(num1 && num2) {
        return switch(numType(type1, type2, preferred)) {
          case INTEGER -> moduloInt(item1, item2, info);
          case DOUBLE  -> moduloDbl(item1, item2, info);
          case FLOAT   -> moduloFlt(item1, item2, info);
          default      -> moduloDec(item1, item2, info);
        };
      }
      throw typeError(info, item1, item2);
    }

    @Override
    public Expr optimize(final Expr expr1, final Expr expr2, final BasicType preferred,
        final InputInfo info, final CompileContext cc) {

      // check for neutral number
      final Type type = numType(expr1.seqType().atomType(), expr2.seqType().atomType(), preferred);
      // $x mod 1 → 0
      if(type == INTEGER && expr2 == Itr.ONE) return Itr.ZERO;
      // $x mod $x → 0; ignore floating numbers (NaN, INF) and decimals (may be integers)
      if(expr1.equals(expr2)) return type == INTEGER ? Itr.ZERO : null;
      if(expr1 instanceof final Arith arth) {
        // $x * 6 mod 3 → 0
        if(type == INTEGER && arth.calc == MULTIPLY && arth.arg(1) instanceof final Itr itr1 &&
            expr2 instanceof final Itr itr2 && itr2.itr() != 0 && itr1.itr() % itr2.itr() == 0) {
          return Itr.ZERO;
        }
        // $x mod $n mod $n → $x mod $n
        if(arth.calc == this && arth.arg(1).equals(expr2)) return expr1;
      }
      return null;
    }

    @Override
    public Type type(final Type type1, final Type type2, final BasicType preferred) {
      final Type type = numType(type1, type2, preferred);
      return type == ANY_ATOMIC_TYPE ? NUMERIC : type;
    }

    @Override
    public Calc invert() {
      return null;
    }
  };

  /** Name of operation. */
  final String name;

  /**
   * Constructor.
   * @param name name
   */
  Calc(final String name) {
    this.name = name;
  }

  /**
   * Performs the calculation.
   * @param item1 first item
   * @param item2 second item
   * @param preferred preferred numeric type
   * @param info input info (can be {@code null})
   * @return result item
   * @throws QueryException query exception
   */
  public abstract Item eval(Item item1, Item item2, BasicType preferred, InputInfo info)
      throws QueryException;

  /**
   * Optimizes the expressions.
   * @param expr1 first expression
   * @param expr2 second expression
   * @param preferred preferred numeric type
   * @param info input info (can be {@code null})
   * @param cc compilation context
   * @return result expression, or {@code null} if expression cannot be optimized
   * @throws QueryException query exception
   */
  public abstract Expr optimize(Expr expr1, Expr expr2, BasicType preferred, InputInfo info,
      CompileContext cc) throws QueryException;

  /**
   * Returns the result type of this calculation.
   * @param type1 first item type
   * @param type2 second item type
   * @param preferred preferred numeric type
   * @return result type
   */
  public abstract Type type(Type type1, Type type2, BasicType preferred);

  /**
   * Inverts the operator.
   * @return inverted operator or {@code null}
   */
  public abstract Calc invert();

  /**
   * Checks if this is one of the specified candidates.
   * @param candidates candidates
   * @return result of check
   */
  public boolean oneOf(final Calc... candidates) {
    return Enums.oneOf(this, candidates);
  }

  /**
   * Removes the negations of two operands: {@code -$x * -$y → $x * $y}.
   * @param expr1 first expression
   * @param expr2 second expression
   * @param info input info (can be {@code null})
   * @param cc compilation context
   * @return result expression, or {@code null} if expression cannot be optimized
   * @throws QueryException query exception
   */
  final Expr unnegate(final Expr expr1, final Expr expr2, final InputInfo info,
      final CompileContext cc) throws QueryException {
    return expr1 instanceof final Unary unry1 && unry1.minus &&
      expr2 instanceof final Unary unry2 && unry2.minus ?
      new Arith(info, unry1.expr, unry2.expr, this).optimize(cc) : null;
  }

  /**
   * Returns the numeric type with the highest precedence.
   * @param type1 first item type
   * @param type2 second item type
   * @param preferred preferred numeric type
   * @return type
   */
  public static BasicType numType(final Type type1, final Type type2,
      final BasicType preferred) {
    if(!type1.isNumberOrUntyped() || !type2.isNumberOrUntyped()) return ANY_ATOMIC_TYPE;
    // untyped operands are cast to the preferred type, which takes precedence
    final Type tp1 = type1.isUntyped() ? preferred : type1;
    final Type tp2 = type2.isUntyped() ? preferred : type2;
    final boolean int12 = tp1.instanceOf(INTEGER) && tp2.instanceOf(INTEGER);
    if(tp1.instanceOf(preferred) || tp2.instanceOf(preferred)) return int12 ? INTEGER : preferred;
    // other type (decimal or double): no promotion, or promotion to float
    final BasicType other = preferred == DOUBLE ? DECIMAL : DOUBLE;
    final boolean other1 = tp1.instanceOf(other), other2 = tp2.instanceOf(other);
    if(other1 && other2) return int12 ? INTEGER : other;
    return (other1 || tp1 == FLOAT) && (other2 || tp2 == FLOAT) ? FLOAT : NUMERIC;
  }

  /**
   * Returns the static type of an addition or subtraction with a possibly unknown operand type.
   * @param type1 type of first operand
   * @param type2 type of second operand
   * @param preferred preferred numeric type
   * @return result type
   */
  private static Type numOperandType(final Type type1, final Type type2,
      final BasicType preferred) {
    final Type type = numType(type1, type2, preferred);
    if(type != ANY_ATOMIC_TYPE) return type;
    // untyped operands are cast to the preferred type, numbers can only be combined with numbers
    return type1.isUntyped() || type2.isUntyped() ? preferred :
      type1.isNumber() || type2.isNumber() ? NUMERIC : type;
  }

  /**
   * Casts the remaining operand of a simplified calculation to the result type.
   * @param expr operand
   * @param type result type
   * @param lit type of the dropped literal ({@code xs:decimal} for divisions)
   * @param info input info (can be {@code null})
   * @param cc compilation context
   * @return cast expression (can be {@code null} if the result type cannot be preserved)
   * @throws QueryException query exception
   */
  static Expr cast(final Expr expr, final Type type, final Type lit, final InputInfo info,
      final CompileContext cc) throws QueryException {
    // $num * xs:float(1): an xs:numeric operand only keeps its type for integer literals
    if(type == NUMERIC && lit != INTEGER) return null;
    // $dec + 0.0: the result must be a decimal, but $dec may be an integer
    final Type et = expr.seqType().type;
    if(lit == DECIMAL && type == DECIMAL && et == DECIMAL) return null;
    // arithmetic results may have subtypes: $int + 0 → $int, $untyped + 0 → xs:double($untyped)
    return et.eq(type) ? expr : new Cast(info, expr, type.seqType()).optimize(cc);
  }

  /**
   * Returns a type error.
   * @param info input info (can be {@code null})
   * @param item1 first item
   * @param item2 second item
   * @return query exception
   */
  final QueryException typeError(final InputInfo info, final Item item1, final Item item2) {
    return CALCTYPE_X_X_X_X_X.get(info, item1.type, item2.type, item1, name, item2);
  }

  /**
   * Returns a duration or raises a type error.
   * @param info input info (can be {@code null})
   * @param item item
   * @return duration
   * @throws QueryException query exception
   */
  static Dur dur(final InputInfo info, final Item item) throws QueryException {
    final Type type = item.type;
    if(item instanceof final Dur dur) {
      if(type == DURATION) throw NOSUBDUR_X.get(info, item);
      return dur;
    }
    throw NODUR_X_X.get(info, type, item);
  }

  @Override
  public String toString() {
    return name;
  }
}
