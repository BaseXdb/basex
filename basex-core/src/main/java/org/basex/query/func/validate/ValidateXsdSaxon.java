package org.basex.query.func.validate;

import org.basex.util.*;

import net.sf.saxon.*;

/**
 * Saxon-specific features of the XSD validation functions.
 * Separate class: refers to an optional external library (see {@link org.basex.util.ExternalLib}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class ValidateXsdSaxon {
  /** Private constructor. */
  private ValidateXsdSaxon() { }

  /**
   * Checks if Saxon is licensed for schema validation.
   * @return result of check
   */
  static boolean licensed() {
    try {
      return Configuration.newConfiguration().isLicensedFeature(
          Configuration.LicenseFeature.SCHEMA_VALIDATION);
    } catch(final LinkageError ex) {
      Util.debug(ex);
      return false;
    }
  }
}
