package org.basex.query.func.inspect;

import static org.basex.query.QueryText.*;
import static org.basex.util.Token.*;

import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.parse.*;
import org.basex.query.parse.SyntaxTree.*;
import org.basex.query.scope.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.util.*;
import org.basex.util.hash.*;
import org.basex.util.list.*;

/**
 * This class describes the declarations and references of a module. It is based on the syntax tree:
 * imported modules are not loaded, and the module may contain errors.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class CodeDoc extends Inspect {
  /** QName. */
  private static final QNm Q_CODE = new QNm("code");
  /** QName. */
  private static final QNm Q_COLUMN = new QNm("column");
  /** QName. */
  private static final QNm Q_KIND = new QNm("kind");
  /** QName. */
  private static final QNm Q_LINE = new QNm("line");
  /** QName. */
  private static final QNm Q_LOCAL = new QNm("local");
  /** QName. */
  private static final QNm Q_MIN_ARITY = new QNm("min-arity");
  /** QName. */
  private static final QNm Q_REQUIRED = new QNm("required");

  /** Syntax tree. */
  private SyntaxTree tree;
  /** Positions. */
  private InputPositions positions;

  /**
   * Constructor.
   * @param qc query context
   * @param info input info (can be {@code null})
   */
  CodeDoc(final QueryContext qc, final InputInfo info) {
    super(qc, info);
  }

  @Override
  public FNode parse(final IOContent content) throws QueryException {
    final byte[] input = SyntaxTree.input(content.toString());
    tree = QueryParser.parse(input);
    positions = new InputPositions(input, content.path());

    final FBuilder root = FElem.build(InspectModule.Q_MODULE);
    final SyntaxNode module = tree.root.child(SyntaxKind.MODULE_DECL);
    if(module != null) {
      if(module.name() != null) root.attr(Q_PREFIX, tree.name(module.name()));
      final SyntaxNode uri = module.child(SyntaxKind.STRING);
      if(uri != null) root.attr(Q_URI, tree.string(uri, true));
      tags(StaticScope.doc(tree.documentation(module)), root);
    }
    for(final SyntaxError error : tree.errors) {
      final QueryException ex = error.error().get(positions.info(error.offset(), null, null),
        error.args());
      root.node(position(element("error").attr(Q_CODE, ex.qname().local()), error.offset()).
        text(ex.getLocalizedMessage()));
    }

    for(final Namespace ns : tree.namespaces()) {
      final SyntaxNode node = ns.node();
      if(node.kind != SyntaxKind.MODULE_IMPORT) continue;
      final FBuilder elem = element("import").attr(Q_PREFIX, ns.prefix()).attr(Q_URI, ns.uri());
      for(final String location : ns.locations()) elem.node(element("location").text(location));
      root.node(position(elem, node.start));
    }
    for(final SyntaxNode node : tree.root.children) {
      switch(node.kind) {
        case MODULE_DECL, MODULE_IMPORT -> { }
        case VAR_DECL -> declaration("variable", node, node.child(SyntaxKind.VARIABLE), root);
        case FUNCTION_DECL -> declaration("function", node, node, root);
        case RECORD_DECL -> declaration("record", node, node, root);
        case TYPE_DECL -> declaration("type", node, node, root);
        default -> references(node, root);
      }
    }
    return root.finish();
  }

  /**
   * Describes a declaration.
   * @param kind element name
   * @param node declaration
   * @param named node with name (can be {@code null})
   * @param root root element
   * @throws QueryException query exception
   */
  private void declaration(final String kind, final SyntaxNode node, final SyntaxNode named,
      final FBuilder root) throws QueryException {

    final SyntaxNode name = named != null ? named.name() : null;
    if(name == null) return;
    final boolean function = node.kind == SyntaxKind.FUNCTION_DECL;
    final boolean variable = node.kind == SyntaxKind.VAR_DECL;

    final SyntaxName decl = tree.names().get(name);
    final FBuilder elem = names(element(kind), name, decl.uri);
    final Signature signature = decl.signature;
    if(signature != null && signature.max() != Integer.MAX_VALUE)
      elem.attr(Q_MIN_ARITY, signature.min()).attr(Q_ARITY, signature.max());
    if(variable) type(named, elem);
    if(function || variable) elem.attr(Q_EXTERNAL, node.child(SyntaxKind.EXTERNAL) != null);
    position(elem, tree.start(name));

    final TokenObjectMap<TokenList> doc = StaticScope.doc(tree.documentation(node));
    for(final SyntaxNode param : (function ? node.child(SyntaxKind.PARAMETERS) : node).children) {
      final boolean field = param.kind == SyntaxKind.RECORD_FIELD;
      final SyntaxNode var = field ? param : param.kind == SyntaxKind.PARAMETER ?
        param.child(SyntaxKind.VARIABLE) : null;
      if(var == null || var.name() == null) continue;
      final String string = tree.name(var.name());
      final FBuilder argument = element(field ? "field" : "argument").attr(Q_NAME, string);
      final SyntaxNode type = field ? param.child(SyntaxKind.AS_TYPE) : var;
      if(type != null) type(type, argument);
      argument.attr(Q_REQUIRED, param.child(SyntaxKind.ASSIGN) == null);
      final byte[] text = doc(doc, token(string));
      if(text != null) add(text, argument);
      elem.node(argument);
    }
    for(final SyntaxNode child : node.children) {
      if(child.kind == SyntaxKind.ANNOTATION) annotation(child, elem);
      else if(child.is(Keyword.UPDATING)) elem.node(element("annotation").
        attr(Q_NAME, Keyword.UPDATING).attr(Q_URI, XQ_URI));
    }
    tags(doc, elem);
    if(function) {
      final FBuilder rtrn = element("return");
      type(node, rtrn);
      final TokenList texts = doc != null ? doc.get(DOC_RETURN) : null;
      if(texts != null) {
        for(final byte[] text : texts) add(text, rtrn);
      }
      elem.node(rtrn);
    }
    for(final SyntaxNode child : node.children) {
      if(child != name && child.kind != SyntaxKind.ANNOTATION) references(child, elem);
    }
    root.node(elem);
  }

  /**
   * Describes an annotation.
   * @param node annotation
   * @param elem element
   */
  private void annotation(final SyntaxNode node, final FBuilder elem) {
    final SyntaxNode name = node.name();
    if(name == null) return;
    final String uri = tree.names().get(name).uri;
    final FBuilder annotation = element("annotation").attr(Q_NAME, tree.name(name)).
      attr(Q_URI, uri.isEmpty() ? string(XQ_URI) : uri);
    for(final SyntaxNode child : node.children) {
      final String value = switch(child.kind) {
        case STRING -> tree.string(child, false);
        case INTEGER, HEX_INTEGER, BINARY_INTEGER, DECIMAL, DOUBLE, NEGATIVE_LITERAL,
          BOOLEAN_LITERAL -> string(tree.text(child));
        default -> null;
      };
      if(value != null) annotation.node(element("literal").text(value));
    }
    elem.node(annotation);
  }

  /**
   * Describes all references to functions, types, global variables and annotations.
   * @param node node
   * @param elem element
   */
  private void references(final SyntaxNode node, final FBuilder elem) {
    if(node.size() != 0) {
      for(final SyntaxNode child : node.children) references(child, elem);
      return;
    }
    // local variables are ignored
    final SyntaxName name = tree.names().get(node);
    if(name == null || name.declares() || name.variable() && !name.global()) return;

    final boolean function = name.call() && name.parent.kind != SyntaxKind.RECORD_EXTENDS;
    final String kind = switch(name.kind) {
      case FUNCTION -> function ? "function" : "type";
      case VARIABLE -> "variable";
      case ANNOTATION -> "annotation";
    };
    final FBuilder reference = names(element("reference").attr(Q_KIND, kind), node,
      function ? name.expandedUri() : name.uri);
    if(function) reference.attr(Q_ARITY, name.arity);
    elem.node(position(reference, tree.start(node)));
  }

  /**
   * Adds the type that is declared for a variable or the result of a function.
   * @param node node with an optional type
   * @param elem element
   */
  private void type(final SyntaxNode node, final FBuilder elem) {
    boolean as = false;
    for(final SyntaxNode child : node.children) {
      if(as) {
        final boolean occ = child.kind == SyntaxKind.SEQUENCE_TYPE;
        elem.attr(Q_TYPE, normalize(tree.text(occ ? child.child(0) : child)));
        if(occ) elem.attr(Q_OCCURRENCE, tree.text(child.last()));
        return;
      }
      as = child.is(Keyword.AS);
    }
  }

  /**
   * Adds the names of a declaration or reference.
   * @param elem element
   * @param name name
   * @param uri namespace URI
   * @return element
   */
  private FBuilder names(final FBuilder elem, final SyntaxNode name, final String uri) {
    elem.attr(Q_NAME, tree.name(name)).attr(Q_LOCAL, tree.local(name));
    // the URI of an unknown prefix is omitted
    return uri.isEmpty() || uri.equals(tree.name(name).replaceAll(":.*", ":")) ? elem :
      elem.attr(Q_URI, uri);
  }

  /**
   * Adds a position.
   * @param elem element
   * @param offset offset
   * @return element
   */
  private FBuilder position(final FBuilder elem, final int offset) {
    final InputInfo ii = positions.info(offset, null, null);
    return elem.attr(Q_LINE, ii.line()).attr(Q_COLUMN, ii.column());
  }
}
