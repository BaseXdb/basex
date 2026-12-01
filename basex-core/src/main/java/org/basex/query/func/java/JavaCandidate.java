package org.basex.query.func.java;

/**
 * Candidate with function/constructor arguments.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param signature signature
 * @param arguments converted arguments
 */
record JavaCandidate(JavaSignature signature, Object[] arguments) { }
