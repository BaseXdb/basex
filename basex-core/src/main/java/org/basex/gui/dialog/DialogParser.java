package org.basex.gui.dialog;

import static org.basex.core.Text.*;

import java.awt.*;
import java.util.*;

import org.basex.core.*;
import org.basex.gui.*;
import org.basex.gui.layout.*;
import org.basex.io.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.util.*;

/**
 * Parser options panel.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
abstract class DialogParser extends BaseXBack {
  /**
   * Constructor.
   */
  DialogParser() {
    setLayout(new BorderLayout(4, 0));
  }

  /**
   * Reacts on user input.
   * @param active indicates if this panel is currently active
   * @return result of check
   */
  abstract boolean action(boolean active);

  /**
   * Updates the chosen parser options.
   */
  abstract void update();

  /**
   * Sets the global parser options.
   * @param gui gui reference
   */
  abstract void setOptions(GUI gui);

  /**
   * Adapts the parser options to the chosen input.
   * @param io input
   */
  @SuppressWarnings("unused")
  void input(final IO io) { }

  /**
   * Builds a parsing example string.
   * @param format format
   * @param input input string
   * @param value example value
   * @return example string
   * @throws QueryIOException query I/O exception
   */
  static String example(final String format, final String input, final Value value)
      throws QueryIOException {
    final TokenBuilder text = new TokenBuilder();
    text.bold().add(format).add(COL).norm().nline().add(input).nline().nline();
    final String string = value.serialize(SerializerMode.INDENT.get()).toString();
    return text.bold().add("XML").add(COL).norm().nline().add(string).toString();
  }

  /**
   * Builds an error string.
   * @param ex I/O exception
   * @return error string
   */
  static String error(final Exception ex) {
    final TokenBuilder text = new TokenBuilder().bold().add(Text.ERROR).add(COL).norm().nline();
    return text.add(ex.getLocalizedMessage()).toString();
  }

  /**
   * Creates an encoding combo box and selects the specified encoding.
   * @param dialog dialog reference
   * @param encoding original encoding (can be {@code null})
   * @return combo box
   */
  static BaseXCombo encoding(final BaseXDialog dialog, final String encoding) {
    final String[] encodings = Strings.encodings();
    final BaseXCombo cb = new BaseXCombo(dialog, encodings);
    boolean f = false;
    String enc = encoding == null ? Strings.UTF8 : encoding;
    for(final String s : encodings) f |= s.equals(enc);
    if(!f) {
      enc = enc.toUpperCase(Locale.ENGLISH);
      for(final String s : encodings) f |= s.equals(enc);
    }
    if(!f) enc = Strings.UTF8;
    cb.setSelectedItem(enc);
    return cb;
  }
}
