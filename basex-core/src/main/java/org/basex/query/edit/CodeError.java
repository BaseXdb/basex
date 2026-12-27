package org.basex.query.edit;

/**
 * Error in an XQuery text.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 *
 * @param start start position
 * @param end end position
 * @param message error message
 * @param fix string that replaces the erroneous code (can be {@code null})
 */
public record CodeError(int start, int end, String message, String fix) { }
