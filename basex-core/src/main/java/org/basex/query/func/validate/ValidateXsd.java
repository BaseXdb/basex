package org.basex.query.func.validate;

import java.io.*;
import java.math.*;
import java.util.*;
import java.util.Map.*;

import javax.xml.*;
import javax.xml.transform.stream.*;
import javax.xml.validation.*;

import org.basex.core.*;
import org.basex.io.*;
import org.basex.io.parse.xml.*;
import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;
import org.w3c.dom.ls.*;
import org.xml.sax.*;

/**
 * Function implementation.
 * Refers to an optional external library (see {@link org.basex.util.ExternalLib}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class ValidateXsd extends ValidateFn {
  /** Schema factory. */
  private static final String FACTORY = "http://www.w3.org/2001/XMLSchema";
  /** Saxon version URI. */
  private static final String SAXON_VERSION_URI = "http://saxon.sf.net/feature/xsd-version";
  /** Saxon URI for resolving xsi:schemaLocation attributes. */
  private static final String SAXON_XSI_URI = "http://saxon.sf.net/feature/useXsiSchemaLocation";

  /** Xerces schema factory for XSD 1.1. */
  private static final String XERCES_11 = "org.apache.xerces.jaxp.validation.XMLSchema11Factory";

  /** Saxon flag. */
  private static final boolean SAXON =
      ExternalLib.SAXON_EE.available() && ValidateXsdSaxon.licensed();
  /** Schema factory class ({@code null} for the JDK implementation). */
  private static final Class<?> IMPL;
  /** Processor name. */
  private static final String PROCESSOR;
  /** Supported XSD version. */
  private static final String VERSION;

  static {
    Class<?> impl = null;
    String processor = "Java", version = "1.0";
    if(SAXON) {
      impl = Reflect.find(ExternalLib.SAXON_EE.clazz(1));
      processor = ExternalLib.SAXON_EE.toString();
      version = "1.1";
    } else if(ExternalLib.XERCES.available()) {
      impl = Reflect.find(XERCES_11);
      if(impl != null) version = "1.1";
      else impl = Reflect.find(ExternalLib.XERCES.clazz());
      processor = ExternalLib.XERCES.toString();
    }
    IMPL = impl;
    PROCESSOR = processor;
    VERSION = version;
  }

  @Override
  public Value value(final QueryContext qc) throws QueryException {
    return check(qc);
  }

  /**
   * Creates a schema factory for the most powerful available XSD implementation.
   * @param options main options
   * @return schema factory
   * @throws BaseXException database exception
   * @throws SAXException SAX exception
   */
  public static SchemaFactory factory(final MainOptions options)
      throws BaseXException, SAXException {

    final SchemaFactory sf;
    if(IMPL == null) {
      sf = SchemaFactory.newInstance(FACTORY);
    } else {
      // catch Saxon errors (e.g. NoClassDefFoundError: org/xmlresolver/Resolver)
      try {
        sf = (SchemaFactory) IMPL.getDeclaredConstructor().newInstance();
      } catch(final ReflectiveOperationException | LinkageError ex) {
        throw new BaseXException(ex);
      }
      // Saxon: use version 1.1
      if(SAXON) sf.setProperty(SAXON_VERSION_URI, version());
    }
    XmlParser.english(sf::setProperty);
    final LSResourceResolver ls = options.resolver().lsResourceResolver();
    if(ls != null) sf.setResourceResolver(ls);
    return sf;
  }

  /**
   * Denies access to schema documents that are referenced by other schema documents.
   * @param factory schema factory
   */
  public static void restrict(final SchemaFactory factory) {
    XmlParser.property(factory::setProperty, XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
    XmlParser.property(factory::setProperty, XMLConstants.ACCESS_EXTERNAL_DTD, "");
  }

  /**
   * Denies access to schema documents that are referenced by the validated document.
   * @param handler validating handler
   */
  public static void restrict(final ValidatorHandler handler) {
    XmlParser.property(handler::setProperty, XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
    // Saxon rejects the JAXP property and supplies its own switch
    XmlParser.property(handler::setProperty, SAXON_XSI_URI, Boolean.FALSE);
  }

  /**
   * Returns the name of the XSD processor.
   * @return processor
   */
  public static String processor() {
    return PROCESSOR;
  }

  /**
   * Returns the supported XSD version.
   * @return version
   */
  public static String version() {
    return VERSION;
  }

  /**
   * Checks if the requested XSD version is supported.
   * @param version requested version
   * @return result of check
   */
  public static boolean supports(final BigDecimal version) {
    return version.compareTo(new BigDecimal(version())) <= 0;
  }

  @Override
  public final ArrayList<ErrorInfo> errors(final QueryContext qc) throws QueryException {
    return validate(new Validation() {
      @Override
      void validate() throws IOException, SAXException, QueryException {
        final IO input = read(toNodeOrAtomItem(arg(0), false, qc), arg(0), null);
        final Item schema = toNodeOrAtomItem(arg(1), true, qc);
        final HashMap<String, String> options = toOptions(arg(2), qc);

        final IO io = schema == null ? null : read(schema, arg(1), null);
        final boolean content = content(io);
        final String url = io == null ? "" : io.url();
        final String caching = options.remove("cache");
        final boolean cache = Strings.isTrue(caching) && !content;

        Schema s = cache ? MAP.get(url) : null;
        if(s == null) {
          final SchemaFactory sf = factory(qc.options());
          sf.setErrorHandler(this);

          // assign parser features
          for(final Entry<String, String> entry : options.entrySet()) {
            sf.setFeature(entry.getKey(), Strings.isTrue(entry.getValue()));
          }
          if(io == null) {
            // schema declaration is included in document
            s = sf.newSchema();
          } else if(content) {
            // schema content: relative locations are resolved against its base URI
            s = sf.newSchema(io.streamSource());
          } else {
            s = sf.newSchema(IOUrl.url(url));
          }
          if(cache) MAP.put(url, s);
        }

        final Validator v = s.newValidator();
        XmlParser.english(v::setProperty);
        v.setErrorHandler(this);
        v.validate(content(input) ? input.streamSource() : new StreamSource(input.url()));
      }
    });
  }
}
