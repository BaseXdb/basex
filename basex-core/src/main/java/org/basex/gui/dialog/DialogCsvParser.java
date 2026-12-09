package org.basex.gui.dialog;

import static org.basex.core.Text.*;

import java.awt.*;
import java.io.*;
import java.util.*;

import org.basex.build.csv.*;
import org.basex.build.csv.CsvOptions.*;
import org.basex.core.*;
import org.basex.core.MainOptions.MainParser;
import org.basex.gui.*;
import org.basex.gui.layout.*;
import org.basex.gui.text.*;
import org.basex.io.*;
import org.basex.io.parse.csv.*;
import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * CSV parser panel.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class DialogCsvParser extends DialogParser {
  /** CSV example string ({@code |} is replaced with the chosen separator). */
  private static final String EXAMPLE = "Name|Born?|Comment\n\"John, Adam\"|1984|Tab\\tStop";

  /** Options. */
  private final CsvParserOptions copts;
  /** Example. */
  private final TextPanel example;
  /** Encoding. */
  private final BaseXCombo encoding;
  /** Use header. */
  private final BaseXCheckBox header;
  /** Format. */
  private final BaseXCombo format;
  /** Separator. */
  private final BaseXCombo separator;
  /** Lax name conversion. */
  private final BaseXCheckBox lax;
  /** Parse quotes. */
  private final BaseXCheckBox quotes;
  /** Backslashes. */
  private final BaseXCheckBox backslashes;

  /**
   * Constructor.
   * @param dialog dialog reference
   * @param opts main options
   */
  DialogCsvParser(final BaseXDialog dialog, final MainOptions opts) {
    copts = new CsvParserOptions(opts.get(MainOptions.CSVPARSER));

    encoding = encoding(dialog, copts.get(CsvParserOptions.ENCODING));

    final StringList csv = new StringList();
    final int sep = copts.separator();
    String selected = null;
    for(final CsvSep cs : CsvSep.values()) {
      csv.add(cs.toString());
      if(cs.sep == sep) selected = cs.toString();
    }
    separator = new BaseXCombo(dialog, csv.finish());
    if(selected != null) separator.setSelectedItem(selected);

    final String[] formats = Arrays.stream(new CsvFormat[] {
        CsvFormat.DIRECT, CsvFormat.ATTRIBUTES, CsvFormat.W3_XML
      }).map(CsvFormat::toString).toArray(String[]::new);
      format = new BaseXCombo(dialog, formats);
      format.setSelectedItem(copts.get(CsvOptions.FORMAT));

    header = new BaseXCheckBox(dialog, FIRST_LINE_HEADER, copts.header() == Boolean.TRUE);
    quotes = new BaseXCheckBox(dialog, PARSE_QUOTES, CsvOptions.QUOTES, copts);
    backslashes = new BaseXCheckBox(dialog, BACKSLASHES, CsvOptions.BACKSLASHES, copts);
    lax = new BaseXCheckBox(dialog, LAX_NAME_CONVERSION, CsvOptions.LAX, copts);
    example = new TextPanel(dialog);

    final BaseXBack pp = new BaseXBack(new RowLayout(8));
    BaseXBack p = new BaseXBack(new TableLayout(3, 2, 8, 4));
    p.add(new BaseXLabel(ENCODING + COL, true, true));
    p.add(encoding);
    p.add(new BaseXLabel(SEPARATOR, true, true));
    p.add(separator);
    p.add(new BaseXLabel(FORMAT + COL, true, true));
    p.add(format);
    pp.add(p);
    p = new BaseXBack(new RowLayout());
    p.add(header);
    p.add(quotes);
    p.add(backslashes);
    p.add(lax);
    pp.add(p);
    add(pp, BorderLayout.WEST);
    add(example, BorderLayout.CENTER);
    action(true);
  }

  @Override
  boolean action(final boolean active) {
    try {
      final int sep = copts.separator();
      final String csv = EXAMPLE.replace("|", sep == -1 ? "," : Character.toString(sep));
      final Value value = CsvConverter.get(copts).convert(new IOContent(csv));
      example.setText(example(MainParser.CSV.name(), csv, value));
    } catch(final QueryException | IOException ex) {
      example.setText(error(ex));
    }
    return true;
  }

  @Override
  void update() {
    final String enc = encoding.getSelectedItem();
    copts.set(CsvParserOptions.ENCODING, enc.equals(Strings.UTF8) ? null : enc);
    copts.set(CsvOptions.HEADER, Bln.get(header.isSelected()));
    copts.set(CsvOptions.FORMAT, format.getSelectedItem());
    copts.set(CsvOptions.LAX, lax.isSelected());
    copts.set(CsvOptions.QUOTES, quotes.isSelected());
    copts.set(CsvOptions.BACKSLASHES, backslashes.isSelected());

    final CsvSep cs = Enums.get(CsvSep.class, separator.getText());
    if(cs != null) copts.set(CsvOptions.SEPARATOR, String.valueOf(cs.sep));
  }

  @Override
  void input(final IO io) {
    if(io.hasSuffix(IO.TSVSUFFIX)) {
      separator.setSelectedItem(CsvSep.TAB.toString());
    } else if(io.hasSuffix(IO.CSVSUFFIX) && separator.getText().equals(CsvSep.TAB.toString())) {
      separator.setSelectedItem(CsvSep.COMMA.toString());
    }
  }

  @Override
  void setOptions(final GUI gui) {
    gui.set(MainOptions.CSVPARSER, copts);
  }
}
