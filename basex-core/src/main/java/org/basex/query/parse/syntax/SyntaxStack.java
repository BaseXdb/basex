package org.basex.query.parse.syntax;

/**
 * Stack of the syntax tree builder.
 *
 * @author BaseX Team, BSD License
 * @author Gunther Rademacher
 * @param nodes nodes
 * @param syms symbols of the nodes
 */
public record SyntaxStack(Node[] nodes, int[] syms) { }
