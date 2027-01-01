package org.basex.query.func.crypto;

import static org.basex.query.QueryError.*;
import static org.basex.util.Token.*;

import java.io.*;
import java.security.*;
import java.security.cert.*;
import java.util.*;

import javax.xml.crypto.*;
import javax.xml.crypto.dom.*;
import javax.xml.crypto.dsig.*;
import javax.xml.crypto.dsig.dom.*;
import javax.xml.crypto.dsig.keyinfo.*;
import javax.xml.crypto.dsig.spec.*;
import javax.xml.parsers.*;
import javax.xml.xpath.*;

import org.basex.core.users.*;
import org.basex.query.*;
import org.basex.query.value.node.*;
import org.basex.query.value.type.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.w3c.dom.*;
import org.xml.sax.*;

/**
 * This class generates and validates digital signatures for XML data.
 *
 * @author BaseX Team, BSD License
 * @author Lukas Kircher
 */
final class DigitalSignature {
  /** Canonicalization algorithms. */
  private static final TokenObjectMap<byte[]> CANONICALS = new TokenObjectMap<>();
  /** Signature digest algorithms. */
  private static final TokenObjectMap<byte[]> DIGESTS = new TokenObjectMap<>();
  /** Signature algorithms. */
  private static final TokenObjectMap<byte[]> SIGNATURES = new TokenObjectMap<>();
  /** Signature types. */
  private static final TokenSet TYPES = new TokenSet();
  /** Default canonicalization algorithm. */
  private static final byte[] DEFC = token("inclusive-with-comments");
  /** Default digest algorithm. */
  private static final byte[] DEFD = token("sha256");
  /** Default signature algorithm. */
  private static final byte[] DEFS = token("rsa_sha256");
  /** Default signature type enveloped. */
  private static final byte[] DEFT = token("enveloped");
  /** Signature type enveloping. */
  private static final byte[] ENVT = token("enveloping");

  // initializations
  static {
    CANONICALS.put(token("inclusive-with-comments"),
        token(CanonicalizationMethod.INCLUSIVE_WITH_COMMENTS));
    CANONICALS.put(token("exclusive-with-comments"),
        token(CanonicalizationMethod.EXCLUSIVE_WITH_COMMENTS));
    CANONICALS.put(token("inclusive"), token(CanonicalizationMethod.INCLUSIVE));
    CANONICALS.put(token("exclusive"), token(CanonicalizationMethod.EXCLUSIVE));

    DIGESTS.put(token("sha1"), token(DigestMethod.SHA1));
    DIGESTS.put(token("sha256"), token(DigestMethod.SHA256));
    DIGESTS.put(token("sha512"), token(DigestMethod.SHA512));

    SIGNATURES.put(token("rsa_sha1"), token(SignatureMethod.RSA_SHA1));
    SIGNATURES.put(token("rsa_sha256"), token(SignatureMethod.RSA_SHA256));
    SIGNATURES.put(token("rsa_sha512"), token(SignatureMethod.RSA_SHA512));
    SIGNATURES.put(token("dsa_sha1"), token(SignatureMethod.DSA_SHA1));
    SIGNATURES.put(token("dsa_sha256"), token(SignatureMethod.DSA_SHA256));

    TYPES.add(DEFT);
    TYPES.add(ENVT);
  }

  /** Input info (can be {@code null}). */
  private final InputInfo info;

  /**
   * Constructor.
   * @param info input info (can be {@code null})
   */
  DigitalSignature(final InputInfo info) {
    this.info = info;
  }

  /**
   * Generates a signature.
   * @param node node to be signed
   * @param can canonicalization algorithm
   * @param dig digest algorithm
   * @param sig signature algorithm
   * @param ns signature element namespace prefix
   * @param tp signature type (enveloped, enveloping, detached)
   * @param path XPath expression which specifies node to be signed
   * @param cert certificate which contains keystore information for signing the node, may be null
   * @param qc query context
   * @return signed node
   * @throws QueryException query exception
   */
  GNode generate(final XNode node, final byte[] can, final byte[] dig, final byte[] sig,
      final byte[] ns, final byte[] tp, final byte[] path, final XNode cert, final QueryContext qc)
      throws QueryException {

    // checking input variables
    byte[] b = can;
    if(b.length == 0) b = DEFC;
    b = CANONICALS.get(lc(b));
    if(b == null) throw CX_CANINV_X.get(info, can);
    final String canonicalization = string(b);

    b = dig;
    if(b.length == 0) b = DEFD;
    b = DIGESTS.get(lc(b));
    if(b == null) throw CX_DIGINV_X.get(info, dig);
    final String digest = string(b);

    b = sig;
    if(b.length == 0) b = DEFS;
    final byte[] tsig = b;
    b = SIGNATURES.get(lc(b));
    if(b == null) throw CX_SIGINV_X.get(info, sig);
    final String signature = string(b);
    final String keytype = string(lc(tsig)).substring(0, 3);

    b = tp;
    if(b.length == 0) b = DEFT;
    final byte[] type = lc(b);
    if(!TYPES.contains(type)) throw CX_SIGTYPINV_X.get(info, tp);

    final GNode signedNode;
    try {
      final XMLSignatureFactory fac = XMLSignatureFactory.getInstance("DOM");
      final PrivateKey pk;
      final KeyInfo ki;

      // dealing with given certificate details to initialize the keystore
      if(cert != null) {
        final Document ceDOM = toDOMNode(cert);
        final String ceName = ceDOM.getDocumentElement().getNodeName();
        if(!"digital-certificate".equals(ceName)) throw CX_INVNM_X.get(info, ceName);
        // iterate child axis to retrieve keystore setup
        final HashMap<String, String> children = new HashMap<>();
        final NodeList ceChildren = ceDOM.getDocumentElement().getChildNodes();
        final int s = ceChildren.getLength();
        for(int c = 0; c < s; c++) {
          final Node cn = ceChildren.item(c);
          children.put(cn.getNodeName(), cn.getTextContent());
        }

        // initialize the keystore (local files require ADMIN permission)
        qc.checkPerm(Perm.ADMIN, null, children.get("keystore-uri"), info);
        final String ksTY = child(children, "keystore-type");
        final String ksPW = child(children, "keystore-password");
        final String kAlias = child(children, "key-alias");
        final String pkPW = child(children, "private-key-password");
        final String ksURI = child(children, "keystore-uri");
        final KeyStore ks;
        try {
          ks = KeyStore.getInstance(ksTY);
        } catch(final KeyStoreException ex) {
          throw CX_KSNULL_X.get(info, ex);
        }

        try(FileInputStream fis = new FileInputStream(ksURI)) {
          ks.load(fis, ksPW.toCharArray());
        }
        pk = (PrivateKey) ks.getKey(kAlias, pkPW.toCharArray());
        final X509Certificate x509ce = (X509Certificate) ks.getCertificate(kAlias);
        if(x509ce == null) throw CX_ALINV_X.get(info, kAlias);
        final PublicKey puk = x509ce.getPublicKey();
        final KeyInfoFactory kifactory = fac.getKeyInfoFactory();
        final KeyValue keyValue = kifactory.newKeyValue(puk);
        final ArrayList<XMLStructure> kiCont = new ArrayList<>();
        kiCont.add(keyValue);
        final List<Object> x509Content = new ArrayList<>();
        final X509IssuerSerial issuer = kifactory.newX509IssuerSerial(x509ce.
            getIssuerX500Principal().getName(), x509ce.getSerialNumber());
        x509Content.add(x509ce.getSubjectX500Principal().getName());
        x509Content.add(issuer);
        x509Content.add(x509ce);
        final X509Data x509Data = kifactory.newX509Data(x509Content);
        kiCont.add(x509Data);
        ki = kifactory.newKeyInfo(kiCont);

      // auto-generate keys if no certificate is provided
      } else {
        final KeyPairGenerator gen = KeyPairGenerator.getInstance(keytype);
        // SHA-1 with DSA is limited to 1024-bit keys
        gen.initialize(signature.equals(SignatureMethod.DSA_SHA1) ? 1024 : 2048);
        final KeyPair kp = gen.generateKeyPair();
        final KeyInfoFactory kif = fac.getKeyInfoFactory();
        final KeyValue kv = kif.newKeyValue(kp.getPublic());
        ki = kif.newKeyInfo(Collections.singletonList(kv));
        pk = kp.getPrivate();
      }

      final Document inputNode = toDOMNode(node);
      final List<Transform> tfList;

      // validating a given XPath expression to get nodes to be signed
      if(path.length > 0) {
        final XPathFactory xpf = XPathFactory.newInstance();
        final XPathExpression xExpr = xpf.newXPath().compile(string(path));
        final NodeList xRes = (NodeList) xExpr.evaluate(inputNode, XPathConstants.NODESET);
        if(xRes.getLength() < 1) throw CX_XPINV_X.get(info, path);
        tfList = new ArrayList<>(2);
        tfList.add(fac.newTransform(Transform.XPATH, new XPathFilterParameterSpec(string(path))));
        tfList.add(fac.newTransform(Transform.ENVELOPED, (TransformParameterSpec) null));
      } else {
        tfList = Collections.singletonList(fac.newTransform(
            Transform.ENVELOPED, (TransformParameterSpec) null));
      }

      // creating reference element
      final Reference ref = fac.newReference("",
          fac.newDigestMethod(digest, null), tfList, null, null);

      // creating signed info element
      final SignedInfo si = fac.newSignedInfo(fac.newCanonicalizationMethod(
          canonicalization, (C14NMethodParameterSpec) null),
          fac.newSignatureMethod(signature, null), Collections.singletonList(ref));

      // prepare document signature
      final DOMSignContext signContext;
      final XMLSignature xmlSig;

      // enveloped signature
      if(eq(type, DEFT)) {
        signContext = new DOMSignContext(pk, inputNode.getDocumentElement());
        xmlSig = fac.newXMLSignature(si, ki);
      } else {
        final XMLStructure cont = new DOMStructure(inputNode.getDocumentElement());
        final XMLObject obj = fac.newXMLObject(Collections.singletonList(cont), "", null, null);
        xmlSig = fac.newXMLSignature(si, ki, Collections.singletonList(obj), null, null);
        signContext = new DOMSignContext(pk, inputNode);
      }

      // set Signature element namespace prefix if given
      if(ns.length > 0) signContext.setDefaultNamespacePrefix(string(ns));

      // actually sign the document
      xmlSig.sign(signContext);
      signedNode = NodeType.DOCUMENT.cast(inputNode, qc, info);
    } catch(final XPathExpressionException ex) {
      throw CX_XPINV_X.get(info, path).cause(ex);
    } catch(final SAXException | IOException | ParserConfigurationException ex) {
      throw CX_IOEXC_X.get(info, ex);
    } catch(final KeyStoreException ex) {
      throw CX_KSEXC_X.get(info, ex);
    } catch(final MarshalException | XMLSignatureException ex) {
      throw CX_SIGEXC_X.get(info, ex);
    } catch(final NoSuchAlgorithmException | CertificateException |
        InvalidAlgorithmParameterException ex) {
      throw CX_ALGEXC_X.get(info, ex);
    } catch(final UnrecoverableKeyException | KeyException ex) {
      throw CX_NOKEY_X.get(info, ex);
    }
    return signedNode;
  }

  /**
   * Validates a signature.
   * @param node input node
   * @param qc query context
   * @return boolean result of validation
   * @throws QueryException query exception
   */
  boolean validateSignature(final XNode node, final QueryContext qc) throws QueryException {
    try {
      final Document doc = toDOMNode(node);
      final DOMValidateContext valContext = new DOMValidateContext(new MyKeySelector(), doc);
      final NodeList signl = doc.getElementsByTagNameNS(XMLSignature.XMLNS, "Signature");
      if(signl.getLength() < 1) throw CX_NOSIG.get(info);
      valContext.setNode(signl.item(0));
      final XMLSignatureFactory fac = XMLSignatureFactory.getInstance("DOM");
      final XMLSignature signature = fac.unmarshalXMLSignature(valContext);
      // references to external resources require ADMIN permission
      for(final Reference ref : signature.getSignedInfo().getReferences()) {
        final String uri = ref.getURI();
        if(uri != null && !uri.isEmpty() && uri.charAt(0) != '#') {
          qc.checkPerm(Perm.ADMIN, null, uri, info);
        }
      }
      return signature.validate(valContext);
    } catch(final XMLSignatureException | SAXException | ParserConfigurationException |
        IOException ex) {
      throw CX_IOEXC_X.get(info, ex);
    } catch(final MarshalException ex) {
      throw CX_SIGEXC_X.get(info, ex);
    }
  }

  /**
   * Returns the text of a required child of the digital certificate.
   * @param children texts of the child elements, indexed by name
   * @param name name of the child
   * @return text
   * @throws QueryException query exception
   */
  private String child(final Map<String, String> children, final String name)
      throws QueryException {
    final String text = children.get(name);
    if(text == null) throw CX_NOCHILD_X.get(info, name);
    return text;
  }

  /**
   * Creates a DOM node for the given input node.
   * @param node node
   * @return DOM node representation of input node
   * @throws SAXException SAX exception
   * @throws IOException I/O exception
   * @throws ParserConfigurationException parser configuration exception
   */
  private static Document toDOMNode(final XNode node) throws SAXException, IOException,
      ParserConfigurationException {

    final DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
    dbf.setNamespaceAware(true);
    return dbf.newDocumentBuilder().parse(new ByteArrayInputStream(node.serialize().finish()));
  }
}
