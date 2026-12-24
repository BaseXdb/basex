package org.basex.api.dom;

import org.basex.query.value.node.*;
import org.basex.util.*;
import org.w3c.dom.*;
import org.w3c.dom.CharacterData;

/**
 * DOM - Character data implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class BXChar extends BXNode implements CharacterData {
  /**
   * Constructor.
   * @param node node reference
   */
  BXChar(final XNode node) {
    super(node);
  }

  @Override
  public final String getData() {
    return getNodeValue();
  }

  @Override
  public final String getNodeValue() {
    return Token.string(nd.string());
  }

  @Override
  public final int getLength() {
    return getNodeValue().length();
  }

  @Override
  public final String substringData(final int offset, final int count) {
    final String val = getNodeValue();
    final int length = val.length();
    if(count < 0 || offset < 0 || offset > length) throw new DOMException(
        DOMException.INDEX_SIZE_ERR, "Invalid size values.");
    return val.substring(offset, offset + Math.min(length - offset, count));
  }

  @Override
  public final void appendData(final String arg) {
    throw readOnly();
  }

  @Override
  public final void deleteData(final int offset, final int count) {
    throw readOnly();
  }

  @Override
  public final void insertData(final int offset, final String arg) {
    throw readOnly();
  }

  @Override
  public final void replaceData(final int offset, final int count, final String arg) {
    throw readOnly();
  }

  @Override
  public final void setData(final String value) {
    throw readOnly();
  }
}
