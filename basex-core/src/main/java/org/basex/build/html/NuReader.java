package org.basex.build.html;

import static org.basex.build.html.HtmlOptions.*;
import static org.basex.util.Token.*;
import static org.basex.util.XMLToken.*;

import java.io.*;

import org.xml.sax.*;
import org.xml.sax.helpers.*;

import nu.validator.htmlparser.common.Heuristics;
import nu.validator.htmlparser.common.XmlViolationPolicy;
import nu.validator.htmlparser.sax.*;

/**
 * HTML reader via the Validator.nu HTML parser.
 * Separate class: refers to an optional external library (see {@link org.basex.util.ExternalLib}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class NuReader {
  /** Private constructor. */
  private NuReader() { }

  /**
   * Returns a reader instance.
   * @param hopts HTML options
   * @param sw string writer
   * @return reader
   * @throws SAXException SAX exception
   */
  static XMLReader get(final HtmlOptions hopts, final StringWriter sw) throws SAXException {
    final nu.validator.htmlparser.sax.HtmlParser reader =
        new nu.validator.htmlparser.sax.HtmlParser();
    if(hopts.get(FAIL_ON_ERROR)) {
      reader.setErrorHandler(new ErrorHandler() {
        @Override
        public void warning(final SAXParseException e) {
        }

        @Override
        public void error(final SAXParseException e) throws SAXException {
          throw e;
        }

        @Override
        public void fatalError(final SAXParseException e) throws SAXException {
          throw e;
        }
      });
    } else {
      reader.setXmlPolicy(XmlViolationPolicy.ALTER_INFOSET);
    }
    final XmlSerializer writer = new XmlSerializer(sw);
    reader.setContentHandler(new XmlAttributes(writer));
    reader.setProperty("http://xml.org/sax/properties/lexical-handler", writer);

    if(hopts.get(UNICODE_NORMALIZATION_CHECKING))
      reader.setCheckingNormalization(true);
    if(hopts.get(MAPPING_LANG_TO_XML_LANG))
      reader.setMappingLangToXmlLang(true);
    if(hopts.get(SCRIPTING_ENABLED))
      reader.setScriptingEnabled(true);
    if(hopts.contains(CONTENT_SPACE_POLICY))
      reader.setContentSpacePolicy(
          XmlViolationPolicy.valueOf(hopts.get(CONTENT_SPACE_POLICY).name()));
    if(hopts.contains(CONTENT_NON_XML_CHAR_POLICY))
      reader.setContentNonXmlCharPolicy(XmlViolationPolicy.valueOf(
          hopts.get(CONTENT_NON_XML_CHAR_POLICY).name()));
    if(hopts.contains(COMMENT_POLICY))
      reader.setCommentPolicy(XmlViolationPolicy.valueOf(hopts.get(COMMENT_POLICY).name()));
    if(hopts.contains(XMLNS_POLICY))
      reader.setXmlnsPolicy(XmlViolationPolicy.valueOf(hopts.get(XMLNS_POLICY).name()));
    if(hopts.contains(NAME_POLICY))
      reader.setNamePolicy(XmlViolationPolicy.valueOf(hopts.get(NAME_POLICY).name()));
    if(hopts.contains(STREAMABILITY_VIOLATION_POLICY))
      reader.setStreamabilityViolationPolicy(
          XmlViolationPolicy.valueOf(hopts.get(STREAMABILITY_VIOLATION_POLICY).name()));
    if(hopts.contains(XML_POLICY))
      reader.setXmlPolicy(XmlViolationPolicy.valueOf(hopts.get(XML_POLICY).name()));
    if(hopts.contains(HEURISTICS))
      reader.setHeuristics(Heuristics.valueOf(hopts.get(HEURISTICS).name()));
    return reader;
  }

  /** SAX filter that retains attributes in the XML namespace, dropped by the XML serializer. */
  private static final class XmlAttributes extends XMLFilterImpl {
    /** XML namespace URI. */
    private static final String XML_NS = string(XML_URI);

    /**
     * Constructor.
     * @param handler content handler
     */
    private XmlAttributes(final ContentHandler handler) {
      setContentHandler(handler);
    }

    @Override
    public void startElement(final String uri, final String local, final String name,
        final Attributes attrs) throws SAXException {
      Attributes atts = attrs;
      final int al = attrs.getLength();
      for(int a = 0; a < al && atts == attrs; a++) {
        if(!XML_NS.equals(attrs.getURI(a))) continue;
        // pass on attributes in the XML namespace via their prefixed name
        final AttributesImpl list = new AttributesImpl();
        for(int b = 0; b < al; b++) {
          final String u = attrs.getURI(b);
          if(XML_NS.equals(u)) {
            final String qname = "xml:" + attrs.getLocalName(b);
            list.addAttribute("", qname, qname, attrs.getType(b), attrs.getValue(b));
          } else {
            list.addAttribute(u, attrs.getLocalName(b), attrs.getQName(b), attrs.getType(b),
                attrs.getValue(b));
          }
        }
        atts = list;
      }
      super.startElement(uri, local, name, atts);
    }
  }
}
