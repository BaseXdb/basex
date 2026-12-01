package org.basex.query.func.xslt;

import java.util.function.*;

import javax.xml.transform.*;

import net.sf.saxon.*;
import net.sf.saxon.jaxp.*;

/**
 * Saxon-specific features of the XSLT functions.
 * Separate class: refers to an optional external library (see {@link org.basex.util.ExternalLib}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class XsltSaxon {
  /** Private constructor. */
  private XsltSaxon() { }

  /**
   * Returns the Saxon edition.
   * @return edition (can be {@code null})
   */
  static String edition() {
    return Version.softwareEdition;
  }

  /**
   * Registers a message handler.
   * @param tr transformer
   * @param messages consumer for serialized messages
   */
  static void register(final Transformer tr, final Consumer<String> messages) {
    if(tr instanceof final TransformerImpl ti) {
      ti.getUnderlyingController().setMessageHandler(
          msg -> messages.accept(msg.getContent().toString()));
    }
  }
}
