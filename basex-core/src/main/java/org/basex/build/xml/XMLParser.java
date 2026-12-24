package org.basex.build.xml;

import static org.basex.build.BuildText.*;
import static org.basex.util.Token.*;

import java.io.*;

import org.basex.build.*;
import org.basex.core.*;
import org.basex.io.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * This class parses the tokens that are delivered by the {@link XMLScanner} and
 * sends them to the specified database builder. This class is a more
 * tolerant alternative to Java's internal SAX parser, which is used by the
 * {@link SAXWrapper} class.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class XMLParser extends SingleParser {
  /** Strip namespaces. */
  private final boolean stripNS;
  /** Strip whitespace. */
  private final boolean stripWS;
  /** Whitespace handling. */
  private final BoolList strips = new BoolList();
  /** Scanner reference. */
  private final XMLScanner scanner;
  /** Names of opened elements. */
  private final TokenList elms = new TokenList();
  /** Raw names of the attributes of the current element. */
  private final TokenList attNames = new TokenList();
  /** Parse fragment. */
  private final boolean fragment;
  /** Closed root element. */
  private boolean closed;

  /**
   * Constructor.
   * @param source document source
   * @param options main options
   * @throws IOException I/O exception
   */
  public XMLParser(final IO source, final MainOptions options) throws IOException {
    this(source, options, false);
  }

  /**
   * Constructor.
   * @param source document source
   * @param options main options
   * @param fragment parse fragment
   * @throws IOException I/O exception
   */
  public XMLParser(final IO source, final MainOptions options, final boolean fragment)
      throws IOException {
    super(source, options);
    scanner = new XMLScanner(source, options, fragment);
    stripNS = options.get(MainOptions.STRIPNS);
    stripWS = options.get(MainOptions.STRIPWS);
    strips.push(stripWS);
    this.fragment = fragment;
  }

  @Override
  public final void parse() throws IOException {
    // loop until all tokens have been processed
    scanner.more();
    while(true) {
      if(scanner.type == Type.TEXT) {
        final byte[] text = scanner.token.toArray();
        // ignore stripped whitespace, whitespace outside the root element, and ignorable
        // whitespace between the children of an element with element-only content
        // (matching the default parser)
        final boolean ignorable = ws(text) && (strips.peek() || (elms.isEmpty() ? !fragment :
            scanner.elementContent(elms.peek())));
        if(!ignorable) {
          location();
          builder.text(text);
        }
      } else if(scanner.type == Type.COMMENT) {
        location();
        builder.comment(scanner.token.toArray());
      } else if(scanner.type == Type.PI) {
        location();
        builder.pi(scanner.token.toArray());
      } else if(scanner.type == Type.EOF) {
        break;
      } else if(scanner.type != Type.DTD) {
        // L_BR, L_BR_CLOSE
        if(!fragment && closed) throw new BuildException(MOREROOTS, detailedInfo());
        if(!parseElement()) break;
        continue;
      }
      if(!scanner.more()) break;
    }
    scanner.close();
    if(!elms.isEmpty()) throw new BuildException(DOCOPEN, detailedInfo(), elms.pop());
  }

  @Override
  public void close() throws IOException {
    scanner.close();
  }

  /**
   * Assigns the start of the current token to the builder.
   */
  private void location() {
    builder.location(scanner.tokenLine, scanner.tokenColumn);
  }

  /**
   * Parses an XML element name.
   * @return result of scanner step
   * @throws IOException I/O exception
   */
  private boolean parseElement() throws IOException {
    // close element
    if(scanner.type == Type.L_BR_CLOSE) {
      scanner.more();

      // get element name
      byte[] name = consumeToken(Type.ELEMNAME);
      if(stripNS) name = local(name);
      skipSpace();

      if(elms.isEmpty()) throw new BuildException(OPEN, detailedInfo(), name);
      final byte[] open = elms.pop();
      if(!eq(open, name)) throw new BuildException(CLOSINGELEM, detailedInfo(), name, open);
      strips.pop();

      builder.closeElem();
      if(elms.isEmpty()) closed = true;
      return consume(Type.R_BR);
    }

    final int line = scanner.tokenLine, column = scanner.tokenColumn;
    consume(Type.L_BR);
    atts.reset();
    nsp.reset();
    attNames.reset();

    // get element name
    final byte[] raw = consumeToken(Type.ELEMNAME);
    final byte[] en = stripNS ? local(raw) : raw;
    skipSpace();

    // parse optional attributes
    while(scanner.type != Type.R_BR && scanner.type != Type.CLOSE_R_BR) {
      final byte[] an = consumeToken(Type.ATTNAME);
      if(attNames.contains(an)) throw new BuildException(DUPLATT, detailedInfo(), an);
      attNames.add(an);
      skipSpace();
      consume(Type.EQ);
      skipSpace();
      consume(Type.QUOTE);
      byte[] av = EMPTY;
      if(scanner.type == Type.ATTVALUE) {
        av = scanner.token.toArray();
        scanner.more();
      }
      consume(Type.QUOTE);

      if(startsWith(an, XMLNS_COLON)) {
        // prefixes can only be undeclared in XML 1.1
        if(av.length == 0 && !scanner.xml11) throw new BuildException(EMPTYNS, detailedInfo(), an);
        if(!stripNS) nsp.add(local(an), av);
      } else if(eq(an, XMLNS)) {
        // open namespace...
        if(!stripNS) nsp.add(EMPTY, av);
      } else {
        // add attribute
        atts.add(an, av);
      }

      if(scanner.type != Type.R_BR && scanner.type != Type.CLOSE_R_BR) {
        consume(Type.WS);
      }
    }

    // apply DTD-declared attribute defaults and tokenized-type value normalization
    scanner.attributes(raw, atts);
    final Atts attributes = stripNS ? atts.stripNS() : atts;

    // send empty element to builder
    builder.location(line, column);
    if(scanner.type == Type.CLOSE_R_BR) {
      builder.emptyElem(en, attributes, nsp);
      if(elms.isEmpty()) closed = true;
      return scanner.more();
    }

    // send start element
    builder.openElem(en, attributes, nsp);
    elms.push(en);
    boolean strip = strips.peek();
    if(stripWS) {
      final int a = atts.get(XMLToken.XML_SPACE);
      if(a != -1) {
        final byte[] s = atts.value(a);
        if(eq(s, XMLToken.DEFAULT)) strip = true;
        else if(eq(s, XMLToken.PRESERVE)) strip = false;
      }
    }
    strips.push(strip);
    return consume(Type.R_BR);
  }

  /**
   * Checks if the current token matches the specified type.
   * @param type token type to be checked
   * @return result of scanner step
   * @throws IOException I/O exception
   */
  private boolean consume(final Type type) throws IOException {
    if(scanner.type == type) return scanner.more();
    throw new BuildException(PARSEINV, detailedInfo(), type.string, scanner.type.string);
  }

  /**
   * Returns the token for the specified token type. If the current token type
   * is wrong, an exception is thrown.
   * @param type token type
   * @return token
   * @throws IOException I/O exception
   */
  private byte[] consumeToken(final Type type) throws IOException {
    if(scanner.type == type) {
      final byte[] token = scanner.token.toArray();
      scanner.more();
      return token;
    }
    throw new BuildException(PARSEINV, detailedInfo(), type.string, scanner.type.string);
  }

  /**
   * Skips optional whitespace.
   * @throws IOException I/O exception
   */
  private void skipSpace() throws IOException {
    if(scanner.type == Type.WS) scanner.more();
  }

  @Override
  public final String detailedInfo() {
    return scanner.detailedInfo();
  }

  @Override
  public final double progressInfo() {
    return scanner.progressInfo();
  }
}
