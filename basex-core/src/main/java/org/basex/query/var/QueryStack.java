package org.basex.query.var;

import java.util.*;

import org.basex.query.func.*;
import org.basex.query.func.prof.*;
import org.basex.query.value.*;
import org.basex.query.value.seq.*;
import org.basex.util.*;

/**
 * The query stack, containing local variable bindings of all active scopes.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class QueryStack {
  /** Initial stack size. */
  private static final int INIT = 1 << 5;
  /** Assigned values. */
  private Value[] values = new Value[INIT];
  /** Frame pointer, marking the start of the current stack frame. */
  private int start;
  /** Stack limit, marking the end of the current stack frame. */
  private int end;
  /** Function of the pending tail call (can be {@code null}). */
  private XQFunction tcFunc;
  /** Arguments of the pending tail call (can be {@code null}). */
  private Value[] tcArgs;

  /**
   * Enters a new stack frame.
   * @param size size of this frame
   * @return stack pointer of the old frame
   */
  public int enterFrame(final int size) {
    final int e = end, ne = e + size;
    ensureCapacity(ne);
    final int s = start;
    start = e;
    end = ne;
    return s;
  }

  /**
   * Returns the pointer to the current stack frame.
   * @return frame pointer
   */
  public int frame() {
    return start;
  }

  /**
   * Assigns the stack frame that is accessed by variable references.
   * @param fp frame pointer
   */
  public void frame(final int fp) {
    start = fp;
  }

  /**
   * Prepares the current stack frame to be reused.
   * @param size new frame size
   */
  public void reuseFrame(final int size) {
    final int s = start;
    ensureCapacity(s + size);
    final Value[] vls = values;
    Arrays.fill(vls, s, end, null);
    end = s + size;
  }

  /**
   * Exits a stack frame and makes all bound variables eligible for garbage collection.
   * @param fp frame pointer of the underlying stack frame
   */
  public void exitFrame(final int fp) {
    final int s = start;
    final Value[] vls = values;
    Arrays.fill(vls, s, end, null);
    end = s;
    start = fp;

    final int vl = vls.length;
    int ns = vl;
    while(ns > INIT && end <= ns / 4) ns /= 2;
    if(ns != vl) resize(ns);
  }

  /**
   * Checks if tail calls should be eliminated.
   * @param size new frame size
   * @return result of check
   */
  public boolean tco(final int size) {
    return end + size * 2 > INIT;
  }

  /**
   * Registers a tail call.
   * @param func function to be called
   * @param args arguments
   */
  public void tailCall(final XQFunction func, final Value[] args) {
    tcFunc = func;
    tcArgs = args;
  }

  /**
   * Checks if a tail call is pending.
   * @return result of check
   */
  public boolean tailCall() {
    return tcFunc != null;
  }

  /**
   * Returns and removes the function of the pending tail call.
   * @return function (can be {@code null})
   */
  public XQFunction tailFunc() {
    final XQFunction func = tcFunc;
    tcFunc = null;
    return func;
  }

  /**
   * Returns and removes the arguments of the pending tail call.
   * @return arguments (can be {@code null})
   */
  public Value[] tailArgs() {
    final Value[] args = tcArgs;
    tcArgs = null;
    return args;
  }

  /**
   * Ensures that the query stack has at least the given size.
   * @param size required stack size
   */
  private void ensureCapacity(final int size) {
    final int vl = values.length;
    int ns = vl;
    while(size > ns) ns <<= 1;
    if(ns != vl) resize(ns);
  }

  /**
   * Resizes the stack.
   * @param size new size
   */
  private void resize(final int size) {
    final Value[] vls = new Value[size];
    Array.copy(values, end, vls);
    values = vls;
  }

  /**
   * Gets the value bound to the given variable in the current stack frame.
   * @param var variable
   * @return bound value, or {@link Empty#UNDEFINED} reference (required for {@link ProfVariables})
   */
  public Value get(final Var var) {
    final int vs = var.slot;
    final Value value = vs == -1 ? null : values[start + vs];
    return value != null ? value : Empty.UNDEFINED;
  }

  /**
   * Sets the value of the given variable in the current stack frame.
   * @param var variable to bind the value to
   * @param value value to bind
   */
  public void set(final Var var, final Value value) {
    values[start + var.slot] = value;
  }

  @Override
  public String toString() {
    return new TokenBuilder().add(getClass()).add('[').addAll(values, ", ").add(']').toString();
  }
}
