package org.basex.query.value.item;

import static org.basex.query.QueryError.*;

import java.util.function.*;

import org.basex.data.*;
import org.basex.query.*;
import org.basex.query.CompileContext.*;
import org.basex.query.expr.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.hash.*;

/**
 * String item ({@code xs:string}, {@code xs:normalizedString}, {@code xs:language}, etc.).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Str extends AStr {
  /** Zero-length string. */
  public static final Str EMPTY = new Str(Token.EMPTY);
  /** Wildcard of lookup expressions. */
  public static final Str WILDCARD = new Str(Token.cpToken('*'));

  /** Unicode character cache. */
  private static final IntObjectMap<Str> CACHE = new IntObjectMap<>();
  /** Single ASCII characters. */
  private static final Str[] CHAR;

  // caches single ASCII characters
  static {
    final int nl = 128;
    CHAR = new Str[nl];
    for(int n = 0; n < nl; n++) CHAR[n] = new Str(Token.cpToken(n));
  }

  /**
   * Constructor.
   * @param value value
   */
  private Str(final byte[] value) {
    this(value, BasicType.STRING);
  }

  /**
   * Constructor.
   * @param value value
   * @param type item type
   */
  private Str(final byte[] value, final Type type) {
    super(value, type);
  }

  /**
   * Returns an instance of this class.
   * @param value value
   * @return instance
   */
  public static Str get(final byte[] value) {
    final int vl = value.length;
    if(vl == 0) return EMPTY;
    if(vl == 1) return CHAR[value[0]];
    if(vl > 4 || vl > Token.cl(value, 0)) return new Str(value);
    // cache single characters
    synchronized(CACHE) {
      return CACHE.computeIfAbsent(Token.cp(value, 0), () -> new Str(value));
    }
  }

  /**
   * Returns an instance of this class.
   * @param cp codepoint
   * @return instance
   */
  public static Str get(final int cp) {
    if(cp < 128) return CHAR[cp];
    synchronized(CACHE) {
      return CACHE.computeIfAbsent(cp, () -> new Str(Token.cpToken(cp)));
    }
  }

  /**
   * Returns an instance of this class.
   * @param value value
   * @param type type
   * @return instance
   */
  public static Str get(final byte[] value, final Type type) {
    return type == BasicType.STRING ? get(value) : new Str(value, type);
  }

  /**
   * Returns the original item if it is a string whose value is unchanged, or a new string.
   * @param item original item
   * @param token string value of the original item
   * @param value resulting value
   * @return original item or new string
   */
  public static Item get(final Item item, final byte[] token, final byte[] value) {
    return value == token && item.type.instanceOf(BasicType.STRING) ? item : get(value);
  }

  /**
   * Returns an instance of this class.
   * @param value string
   * @return instance
   */
  public static Str get(final String value) {
    return get(Token.token(value));
  }

  /**
   * Returns a valid string representation of the specified value.
   * @param value object (can be {@code null}, will be converted to token otherwise)
   * @param info input info
   * @return instance
   * @throws QueryException query exception
   */
  public static Str get(final Object value, final InputInfo info) throws QueryException {
    return get(token(value, info));
  }

  /**
   * Returns a valid token representation of the specified value.
   * @param value object (can be {@code null}, will be converted to token otherwise)
   * @param info input info
   * @return token
   * @throws QueryException query exception
   */
  public static byte[] token(final Object value, final InputInfo info) throws QueryException {
    final byte[] token = value == null ? Token.EMPTY : Token.token(value);
    if(!XMLToken.isValid(token)) throw INVCODE_X.get(info, value);
    return token;
  }

  @Override
  public byte[] string(final InputInfo ii) {
    return value;
  }

  /**
   * Returns the string value.
   * @return string value
   */
  public byte[] string() {
    return value;
  }

  @Override
  public Expr simplifyFor(final Simplify mode, final CompileContext cc) throws QueryException {
    Expr expr = this;
    if(mode.conditional()) {
      // E['x'] → E[true()]
      expr = Bln.get(value.length != 0);
    }
    return cc.simplify(this, expr, mode);
  }

  @Override
  public Item materialize(final Predicate<Data> test, final boolean funcs, final InputInfo ii,
      final QueryContext qc) {
    return type instanceof EnumType ? get(string()) : this;
  }

  @Override
  public boolean materialized(final Predicate<Data> test, final boolean funcs, final InputInfo ii) {
    return !(type instanceof EnumType);
  }

  @Override
  public String toJava() {
    return Token.string(value);
  }
}
