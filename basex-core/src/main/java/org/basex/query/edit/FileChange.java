package org.basex.query.edit;

/**
 * Change of a file.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 * @param before contents from which the change was computed
 * @param after new contents
 * @param count number of replaced strings
 */
public record FileChange(byte[] before, byte[] after, int count) { }
