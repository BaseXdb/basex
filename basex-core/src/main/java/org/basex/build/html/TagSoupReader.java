package org.basex.build.html;

import static org.basex.build.html.HtmlOptions.*;

import java.io.*;

import org.basex.util.*;
import org.ccil.cowan.tagsoup.*;
import org.xml.sax.*;

/**
 * HTML reader via TagSoup.
 * Separate class: refers to an optional external library (see {@link org.basex.util.ExternalLib}).
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class TagSoupReader {
  /** TagSoup URL. */
  private static final String FEATURES = "http://www.ccil.org/~cowan/tagsoup/features/";

  /** Private constructor. */
  private TagSoupReader() { }

  /**
   * Returns a reader instance.
   * @param hopts HTML options
   * @param sw string writer
   * @return reader
   * @throws SAXException SAX exception
   */
  static XMLReader get(final HtmlOptions hopts, final StringWriter sw) throws SAXException {
    final XMLReader reader = new org.ccil.cowan.tagsoup.Parser();
    final XMLWriter writer = new XMLWriter(sw);
    writer.setOutputProperty(ENCODING.name(), Strings.UTF8);
    reader.setContentHandler(writer);

    // set TagSoup options
    if(hopts.get(NONS))
      reader.setFeature("http://xml.org/sax/features/namespaces", false);
    if(hopts.get(NOBOGONS))
      reader.setFeature(FEATURES + "ignore-bogons", true);
    if(hopts.get(NODEFAULTS))
      reader.setFeature(FEATURES + "default-attributes", false);
    if(hopts.get(NOCOLONS))
      reader.setFeature(FEATURES + "translate-colons", true);
    if(hopts.get(NORESTART))
      reader.setFeature(FEATURES + "restart-elements", false);
    if(hopts.get(IGNORABLE))
      reader.setFeature(FEATURES + "ignorable-whitespace", true);
    if(hopts.get(EMPTYBOGONS))
      reader.setFeature(FEATURES + "bogons-empty", true);
    if(hopts.get(ANY))
      reader.setFeature(FEATURES + "bogons-empty", false);
    if(hopts.get(NOROOTBOGONS))
      reader.setFeature(FEATURES + "root-bogons", false);
    if(hopts.get(NOCDATA))
      reader.setFeature(FEATURES + "cdata-elements", false);
    if(hopts.get(LEXICAL))
      reader.setProperty("http://xml.org/sax/properties/lexical-handler", writer);
    if(hopts.get(OMIT_XML_DECLARATION))
      writer.setOutputProperty(OMIT_XML_DECLARATION.name(), "yes");
    if(hopts.contains(DOCTYPE_SYSTEM))
      writer.setOutputProperty(DOCTYPE_SYSTEM.name(), hopts.get(DOCTYPE_SYSTEM));
    if(hopts.contains(DOCTYPE_PUBLIC))
      writer.setOutputProperty(DOCTYPE_PUBLIC.name(), hopts.get(DOCTYPE_PUBLIC));
    return reader;
  }
}
