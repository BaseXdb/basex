package org.basex.build.html;

import static org.basex.build.html.HtmlOptions.*;
import static org.basex.query.QueryError.*;
import static org.basex.util.Token.*;
import static org.basex.util.XMLToken.*;

import java.io.*;

import org.basex.build.xml.*;
import org.basex.core.*;
import org.basex.io.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.xml.sax.*;

/**
 * This class uses the TagSoup or Validator.nu HTML parser to convert HTML input to well-formed
 * XML. If TagSoup should be used, and it is not found in the classpath, the original document
 * is passed on.
 *
 * TagSoup was written by John Cowan and is based on the Apache 2.0 License:
 * {@code http://vrici.lojban.org/~cowan/tagsoup/}
 *
 * The Validator.nu HTML parser was written by Henri Sivonen and is based on the MIT License:
 * {@code https://about.validator.nu/htmlparser/}.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class HtmlParser extends XMLParser {
  /**
   * Constructor.
   * @param source document source
   * @param options main options
   * @param hopts HTML options
   * @throws IOException I/O exception
   */
  public HtmlParser(final IO source, final MainOptions options, final HtmlOptions hopts)
      throws IOException {
    this(source, Parser.of(hopts), options, hopts);
  }

  /**
   * Constructor.
   * @param source document source
   * @param parser parser to be used (can be {@code null})
   * @param options main options
   * @param hopts HTML options
   * @throws IOException I/O exception
   */
  public HtmlParser(final IO source, final Parser parser, final MainOptions options,
      final HtmlOptions hopts) throws IOException {
    super(toXml(source, parser, hopts), options);
  }

  /**
   * Converts an HTML document to XML.
   * @param io io reference
   * @param parser parser to be used (can be {@code null})
   * @param hopts HTML options
   * @return XML input
   * @throws IOException I/O exception
   */
  private static IO toXml(final IO io, final Parser parser, final HtmlOptions hopts)
      throws IOException {

    // parser unavailable: wrap contents as text
    if(parser == null) {
      final TokenBuilder xml = new TokenBuilder().add(ELEM_O).add(HTML).add(ELEM_C).add(
          Serializer.value(io.read(), false, true, false)).add(ELEM_OS).add(HTML).add(ELEM_C);
      return content(xml.finish(), io);
    }

    try {
      // define output
      final StringWriter sw = new StringWriter();
      final XMLReader reader = parser.reader(hopts, sw);

      // check encoding, define input
      final String encoding = Strings.normEncoding(hopts.get(ENCODING), false);
      if(encoding != null) {
        final String error = Strings.checkEncoding(encoding);
        if(error != null) throw INVALIDOPTION_X.getIO(error);
      }
      try(InputStream in = io.inputStream()) {
        final InputSource is = new InputSource(in);
        final String enc = io.encoding() != null ? io.encoding() : encoding;
        if(enc != null) is.setEncoding(enc);
        reader.parse(is);
      }
      return content(token(sw.toString()), io);
    } catch(final SAXException ex) {
      throw INVHTML_X.getIO(ex.getLocalizedMessage());
    }
  }

  /**
   * Returns converted content with the path and name of the original input.
   * @param xml XML content
   * @param io original input
   * @return XML input
   */
  private static IO content(final byte[] xml, final IO io) {
    final IO input = new IOContent(xml, io.path());
    input.name(io.name());
    return input;
  }

  /** Method option values. */
  public enum Method {
    /** TagSoup parser. */
    tagsoup(Parser.TAGSOUP),
    /** Validator.nu parser. */
    nu(Parser.NU);

    /** Parser associated with this method. */
    public final Parser parser;

    /**
     * Constructor.
     * @param parser parser associated with this method
     */
    Method(final Parser parser) {
      this.parser = parser;
    }
  }

  /** Parser type. */
  public enum Parser {
    /** TagSoup parser. */
    TAGSOUP("TagSoup", ExternalLib.TAGSOUP) {
      @Override
      XMLReader reader(final HtmlOptions hopts, final StringWriter sw) throws SAXException {
        return TagSoupReader.get(hopts, sw);
      }
    },

    /** Validator.nu parser. */
    NU("Validator.nu", ExternalLib.VALIDATOR_NU) {
      @Override
      XMLReader reader(final HtmlOptions hopts, final StringWriter sw) throws SAXException {
        return NuReader.get(hopts, sw);
      }

      @Override
      public void ensureAvailable(final HtmlOptions options, final QNm name, final InputInfo info)
          throws QueryException {
        super.ensureAvailable(options, name, info);
        if(options.contains(HEURISTICS)) {
          switch(options.get(HEURISTICS)) {
            case ALL -> {
              ensureAvailable(ExternalLib.ICU, name, info);
              ensureAvailable(ExternalLib.CHARDET, name, info);
            }
            case ICU -> ensureAvailable(ExternalLib.ICU, name, info);
            case CHARDET -> ensureAvailable(ExternalLib.CHARDET, name, info);
            default -> { }
          }
        }
      }

      @Override
      public boolean available(final HtmlOptions options) {
        if(!super.available(options)) return false;
        if(!options.contains(HEURISTICS)) return true;
        return switch(options.get(HEURISTICS)) {
          case ALL -> ExternalLib.ICU.available() && ExternalLib.CHARDET.available();
          case ICU -> ExternalLib.ICU.available();
          case CHARDET -> ExternalLib.CHARDET.available();
          default -> true;
        };
      }
    };

    /** The default parser: TAGSOUP if available, NU if available, {@code null} otherwise. */
    public static final Parser PARSER;

    static {
      final HtmlOptions opts = new HtmlOptions();
      PARSER = TAGSOUP.available(opts) ? TAGSOUP : NU.available(opts) ? NU : null;
    }

    /** String representation. */
    private final String string;
    /** Required library. */
    private final ExternalLib lib;

    /**
     * Returns a reader instance for this parser.
     * @param options HTML options
     * @param writer string writer
     * @return reader
     * @throws SAXException SAX exception
     */
    abstract XMLReader reader(HtmlOptions options, StringWriter writer) throws SAXException;

    /**
     * Constructor.
     * @param string string representation
     * @param lib required library
     */
    Parser(final String string, final ExternalLib lib) {
      this.string = string;
      this.lib = lib;
    }

    /**
     * Checks if this parser is available.
     * @param options HTML options
     * @return result of check
     */
    public boolean available(@SuppressWarnings("unused") final HtmlOptions options) {
      return lib.available();
    }

    /**
     * Throws an exception if the library required for this parser is unavailable.
     * @param options HTML options
     * @param name name of function that is asking for this parser
     * @param info input info (can be {@code null})
     * @throws QueryException query exception
     */
    public void ensureAvailable(@SuppressWarnings("unused") final HtmlOptions options,
        final QNm name, final InputInfo info) throws QueryException {
      ensureAvailable(lib, name, info);
    }

    /**
     * Throws an exception if the specified library is unavailable.
     * @param library external library
     * @param name name of function that is asking for this parser
     * @param info input info (can be {@code null})
     * @throws QueryException query exception
     */
    static void ensureAvailable(final ExternalLib library, final QNm name, final InputInfo info)
        throws QueryException {
      final String missing = library.missing();
      if(missing != null) throw BASEX_CLASSPATH_X_X.get(info, name.prefixString(), missing);
    }

    /**
     * Returns the parser associated with the specified HTML options.
     * @param options HTML options
     * @return parser (can be {@code null})
     */
    public static Parser of(final HtmlOptions options) {
      return of(options, Parser.PARSER);
    }

    /**
     * Returns the parser associated with the specified HTML options, if any, or the specified
     * default parser.
     * @param options HTML options
     * @param parser default parser (can be {@code null})
     * @return parser (can be {@code null})
     */
    public static Parser of(final HtmlOptions options, final Parser parser) {
      return options.contains(METHOD) ? options.get(METHOD).parser : parser;
    }

    @Override
    public String toString() {
      return string;
    }
  }
}
