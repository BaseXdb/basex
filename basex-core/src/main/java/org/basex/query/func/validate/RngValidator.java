package org.basex.query.func.validate;

import java.io.*;

import org.basex.io.*;
import org.xml.sax.*;

import com.thaiopensource.util.*;
import com.thaiopensource.validate.*;
import com.thaiopensource.validate.prop.rng.*;
import com.thaiopensource.validate.rng.*;

/**
 * RELAX NG validation via Jing.
 * Separate class: refers to an optional external library (see {@link org.basex.util.ExternalLib}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class RngValidator {
  /** Private constructor. */
  private RngValidator() { }

  /**
   * Validates a document against a RELAX NG schema.
   * @param input document
   * @param schema schema
   * @param compact compact syntax
   * @param handler error handler
   * @throws IOException I/O exception
   * @throws SAXException SAX exception
   */
  static void validate(final IO input, final IO schema, final boolean compact,
      final ErrorHandler handler) throws IOException, SAXException {
    final PropertyMapBuilder pmb = new PropertyMapBuilder();
    pmb.put(ValidateProperty.ERROR_HANDLER, handler);
    pmb.put(RngProperty.CHECK_ID_IDREF, Flag.PRESENT);

    final SchemaReader sr = compact ? CompactSchemaReader.getInstance() : null;
    final ValidationDriver vd = new ValidationDriver(pmb.toPropertyMap(), sr);
    if(vd.loadSchema(schema.inputSource())) vd.validate(input.inputSource());
  }
}
