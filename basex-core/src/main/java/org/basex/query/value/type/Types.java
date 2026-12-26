package org.basex.query.value.type;

import static org.basex.query.value.type.BasicType.*;
import static org.basex.query.value.type.ListType.*;
import static org.basex.query.value.type.NodeType.*;
import static org.basex.query.value.type.Occ.*;

import org.basex.query.ann.*;
import org.basex.query.expr.path.*;
import org.basex.query.util.list.*;
import org.basex.query.value.item.*;
import org.basex.query.value.seq.*;

/**
 * Basic types with occurrence variants, and composite types that are used more than once.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class Types {
  /** Zero items (single instance). */
  public static final SeqType EMPTY_SEQUENCE_Z = new SeqType(ITEM, ZERO);

  /** Single item. */
  public static final SeqType ITEM_O = ITEM.seqType();
  /** Zero or one item. */
  public static final SeqType ITEM_ZO = ITEM.seqType(ZERO_OR_ONE);
  /** Zero or more items. */
  public static final SeqType ITEM_ZM = ITEM.seqType(ZERO_OR_MORE);
  /** One or more items. */
  public static final SeqType ITEM_OM = ITEM.seqType(ONE_OR_MORE);

  /** Single xs:anyAtomicType. */
  public static final SeqType ANY_ATOMIC_TYPE_O = ANY_ATOMIC_TYPE.seqType();
  /** Zero or one xs:anyAtomicType. */
  public static final SeqType ANY_ATOMIC_TYPE_ZO = ANY_ATOMIC_TYPE.seqType(ZERO_OR_ONE);
  /** Zero or more xs:anyAtomicType. */
  public static final SeqType ANY_ATOMIC_TYPE_ZM = ANY_ATOMIC_TYPE.seqType(ZERO_OR_MORE);

  /** Error. */
  public static final SeqType ERROR_O = ERROR.seqType();

  /** Numeric. */
  public static final SeqType NUMERIC_O = NUMERIC.seqType();
  /** Zero or one numeric. */
  public static final SeqType NUMERIC_ZO = NUMERIC.seqType(ZERO_OR_ONE);
  /** Zero or more numerics. */
  public static final SeqType NUMERIC_ZM = NUMERIC.seqType(ZERO_OR_MORE);
  /** Double number. */
  public static final SeqType DOUBLE_O = DOUBLE.seqType();
  /** Zero or one double. */
  public static final SeqType DOUBLE_ZO = DOUBLE.seqType(ZERO_OR_ONE);
  /** Zero or more doubles. */
  public static final SeqType DOUBLE_ZM = DOUBLE.seqType(ZERO_OR_MORE);
  /** Float number. */
  public static final SeqType FLOAT_O = FLOAT.seqType();
  /** Decimal number. */
  public static final SeqType DECIMAL_O = DECIMAL.seqType();
  /** Zero or one decimal number. */
  public static final SeqType DECIMAL_ZO = DECIMAL.seqType(ZERO_OR_ONE);
  /** Single integer. */
  public static final SeqType INTEGER_O = INTEGER.seqType();
  /** Zero or one integer. */
  public static final SeqType INTEGER_ZO = INTEGER.seqType(ZERO_OR_ONE);
  /** Zero or more integers. */
  public static final SeqType INTEGER_ZM = INTEGER.seqType(ZERO_OR_MORE);
  /** Positive integer. */
  public static final SeqType POSITIVE_INTEGER_O = POSITIVE_INTEGER.seqType();
  /** Zero or more bytes. */
  public static final SeqType BYTE_ZM = BYTE.seqType(ZERO_OR_MORE);

  /** Single string. */
  public static final SeqType STRING_O = STRING.seqType();
  /** Zero or one strings. */
  public static final SeqType STRING_ZO = STRING.seqType(ZERO_OR_ONE);
  /** Zero or more strings. */
  public static final SeqType STRING_ZM = STRING.seqType(ZERO_OR_MORE);
  /** One or more strings. */
  public static final SeqType STRING_OM = STRING.seqType(ONE_OR_MORE);
  /** Zero or one NCName. */
  public static final SeqType NCNAME_ZO = NCNAME.seqType(ZERO_OR_ONE);
  /** Namespace prefix (NCName or empty string). */
  public static final Type PREFIX = ChoiceItemType.get(NCNAME, EnumType.get(""));
  /** Single language. */
  public static final SeqType LANGUAGE_O = LANGUAGE.seqType();
  /** Single untyped atomic. */
  public static final SeqType UNTYPED_ATOMIC_O = UNTYPED_ATOMIC.seqType();
  /** Zero or more untyped atomics. */
  public static final SeqType UNTYPED_ATOMIC_ZM = UNTYPED_ATOMIC.seqType(ZERO_OR_MORE);

  /** Single URI. */
  public static final SeqType ANY_URI_O = ANY_URI.seqType();
  /** Zero or one URIs. */
  public static final SeqType ANY_URI_ZO = ANY_URI.seqType(ZERO_OR_ONE);
  /** Zero or more URIs. */
  public static final SeqType ANY_URI_ZM = ANY_URI.seqType(ZERO_OR_MORE);

  /** Single QName. */
  public static final SeqType QNAME_O = QNAME.seqType();
  /** Zero or one QNames. */
  public static final SeqType QNAME_ZO = QNAME.seqType(ZERO_OR_ONE);
  /** Zero or more QNames. */
  public static final SeqType QNAME_ZM = QNAME.seqType(ZERO_OR_MORE);

  /** Single xs:boolean. */
  public static final SeqType BOOLEAN_O = BOOLEAN.seqType();
  /** Zero or one xs:boolean. */
  public static final SeqType BOOLEAN_ZO = BOOLEAN.seqType(ZERO_OR_ONE);

  /** Single date. */
  public static final SeqType DATE_O = DATE.seqType();
  /** Zero or one date. */
  public static final SeqType DATE_ZO = DATE.seqType(ZERO_OR_ONE);
  /** One day-time-duration. */
  public static final SeqType DAY_TIME_DURATION_O = DAY_TIME_DURATION.seqType();
  /** Zero or one day-time-duration. */
  public static final SeqType DAY_TIME_DURATION_ZO = DAY_TIME_DURATION.seqType(ZERO_OR_ONE);
  /** One date-time. */
  public static final SeqType DATE_TIME_O = DATE_TIME.seqType();
  /** Zero or one date-time. */
  public static final SeqType DATE_TIME_ZO = DATE_TIME.seqType(ZERO_OR_ONE);
  /** Zero or more date-times. */
  public static final SeqType DATE_TIME_ZM = DATE_TIME.seqType(ZERO_OR_MORE);
  /** One date-time-stamp. */
  public static final SeqType DATE_TIME_STAMP_O = DATE_TIME_STAMP.seqType();
  /** One time. */
  public static final SeqType TIME_O = TIME.seqType();
  /** Zero or one time. */
  public static final SeqType TIME_ZO = TIME.seqType(ZERO_OR_ONE);
  /** Zero or one duration. */
  public static final SeqType DURATION_ZO = DURATION.seqType(ZERO_OR_ONE);

  /** Single binary. */
  public static final SeqType BINARY_O = BINARY.seqType();
  /** Zero or one binary. */
  public static final SeqType BINARY_ZO = BINARY.seqType(ZERO_OR_ONE);
  /** Zero or more binary. */
  public static final SeqType BINARY_ZM = BINARY.seqType(ZERO_OR_MORE);
  /** One xs:hexBinary. */
  public static final SeqType HEX_BINARY_O = HEX_BINARY.seqType();
  /** Zero or one xs:hexBinary. */
  public static final SeqType HEX_BINARY_ZO = HEX_BINARY.seqType(ZERO_OR_ONE);
  /** Single xs:base64Binary. */
  public static final SeqType BASE64_BINARY_O = BASE64_BINARY.seqType();
  /** Zero or one xs:base64Binary. */
  public static final SeqType BASE64_BINARY_ZO = BASE64_BINARY.seqType(ZERO_OR_ONE);
  /** Zero or more xs:base64Binary. */
  public static final SeqType BASE64_BINARY_ZM = BASE64_BINARY.seqType(ZERO_OR_MORE);

  /** String or xs:hexBinary or xs:base64Binary. */
  public static final Type STRING_OR_BINARY = ChoiceItemType.get(STRING, HEX_BINARY, BASE64_BINARY);
  /** Single string or xs:hex-binary or xs:base64-binary. */
  public static final SeqType STRING_OR_BINARY_O = STRING_OR_BINARY.seqType();
  /** Zero or one string or xs:hex-binary or xs:base64-binary. */
  public static final SeqType STRING_OR_BINARY_ZO = STRING_OR_BINARY.seqType(ZERO_OR_ONE);
  /** Single string or xs:base64-binary. */
  public static final SeqType STRING_OR_BASE64_BINARY_O =
      ChoiceItemType.get(STRING, BASE64_BINARY).seqType();
  /** String or node. */
  public static final Type STRING_OR_NODE = ChoiceItemType.get(STRING, XNODE);
  /** Resource type enum, used by db:add and db:create as a per-path override. */
  public static final EnumType DB_RESOURCE_TYPE = EnumType.get("xml", "binary", "value");
  /** Optional sort order. */
  public static final SeqType SORT_ORDER_ZO =
      EnumType.get("ascending", "descending").seqType(ZERO_OR_ONE);
  /** Integer or string. */
  public static final Type INTEGER_OR_STRING = ChoiceItemType.get(INTEGER, STRING);
  /** Zero or more database paths (strings, or single-entry maps binding a path to a type). */
  public static final SeqType DB_PATH_SPEC_ZM = ChoiceItemType.get(STRING,
      MapType.get(STRING, DB_RESOURCE_TYPE.seqType())).seqType(ZERO_OR_MORE);
  /** Update actions, used by fn:update. */
  public static final EnumType UPDATE_ACTION =
      EnumType.get("delete", "replace", "replace-value", "rename", "insert-before", "insert-after");
  /** Single map of update actions. */
  public static final SeqType UPDATE_ACTIONS_O = MapType.get(UPDATE_ACTION, ITEM_ZM).seqType();
  /** Single XNode. */
  public static final SeqType XNODE_O = XNODE.seqType();
  /** Zero or one XNodes. */
  public static final SeqType XNODE_ZO = XNODE.seqType(ZERO_OR_ONE);
  /** Zero or more XNodes. */
  public static final SeqType XNODE_ZM = XNODE.seqType(ZERO_OR_MORE);
  /** One or more XNodes. */
  public static final SeqType XNODE_OM = XNODE.seqType(ONE_OR_MORE);
  /** One attribute node. */
  public static final SeqType ATTRIBUTE_O = ATTRIBUTE.seqType();
  /** Zero or more attributes. */
  public static final SeqType ATTRIBUTE_ZM = ATTRIBUTE.seqType(ZERO_OR_MORE);
  /** One comment node. */
  public static final SeqType COMMENT_O = COMMENT.seqType();
  /** One document node. */
  public static final SeqType DOCUMENT_O = DOCUMENT.seqType();
  /** Zero or one document node. */
  public static final SeqType DOCUMENT_ZO = DOCUMENT.seqType(ZERO_OR_ONE);
  /** Zero or more document nodes. */
  public static final SeqType DOCUMENT_ZM = DOCUMENT.seqType(ZERO_OR_MORE);
  /** One element node. */
  public static final SeqType ELEMENT_O = ELEMENT.seqType();
  /** Zero or one element node. */
  public static final SeqType ELEMENT_ZO = ELEMENT.seqType(ZERO_OR_ONE);
  /** Zero or more element nodes. */
  public static final SeqType ELEMENT_ZM = ELEMENT.seqType(ZERO_OR_MORE);
  /** Namespace node. */
  public static final SeqType NAMESPACE_O = NAMESPACE.seqType();
  /** Processing instruction. */
  public static final SeqType PROCESSING_INSTRUCTION_O = PROCESSING_INSTRUCTION.seqType();
  /** Zero or one text node. */
  public static final SeqType TEXT_ZO = TEXT.seqType(ZERO_OR_ONE);
  /** Zero or more text nodes. */
  public static final SeqType TEXT_ZM = TEXT.seqType(ZERO_OR_MORE);
  /** One element or attribute. */
  public static final SeqType ELEMENT_OR_ATTRIBUTE_O =
      ChoiceItemType.get(ELEMENT, ATTRIBUTE).seqType();

  /** Document with single element. */
  public static final NodeType DOCUMENT_ELEMENT = NodeType.get(new DocTest(NodeTest.ELEMENT));
  /** Zero or one document with single element. */
  public static final SeqType DOCUMENT_ELEMENT_ZO = DOCUMENT_ELEMENT.seqType(ZERO_OR_ONE);
  /** Zero or one document or element. */
  public static final SeqType DOCUMENT_OR_ELEMENT_ZO =
      ChoiceItemType.get(DOCUMENT_ELEMENT, NodeType.ELEMENT).seqType(Occ.ZERO_OR_ONE);

  /** Zero or one html document (any namespace; {@code document-node(*:html)}). */
  public static final SeqType DOCUMENT_HTML_ZO = NodeType.get(new DocTest(
      Test.get(Kind.ELEMENT, new QNm("html"), NameTest.Scope.LOCAL, null))).seqType(ZERO_OR_ONE);

  /** Single GNode. */
  public static final SeqType NODE_O = NODE.seqType();
  /** Zero or one GNode. */
  public static final SeqType NODE_ZO = NODE.seqType(ZERO_OR_ONE);
  /** Zero or more GNodes. */
  public static final SeqType NODE_ZM = NODE.seqType(ZERO_OR_MORE);
  /** One or more GNodes. */
  public static final SeqType NODE_OM = NODE.seqType(ONE_OR_MORE);

  /** Single NMTOKENS. */
  public static final SeqType NMTOKENS_O = NMTOKENS.seqType();

  /** Zero or one Gregorian. */
  public static final SeqType GREGORIAN_ZO = ChoiceItemType.get(DATE_TIME, DATE, TIME,
      G_YEAR, G_YEAR_MONTH, G_MONTH, G_MONTH_DAY, G_DAY).seqType(ZERO_OR_ONE);
  /** Zero or one Gregorian with year and month. */
  public static final SeqType YEAR_MONTH_ZO =
      ChoiceItemType.get(DATE_TIME, DATE, G_YEAR_MONTH).seqType(ZERO_OR_ONE);

  // types that instantiate sequence types must be placed last to avoid circular dependencies

  /** The general function type. */
  public static final FuncType FUNCTION = new FuncType(null, (SeqType[]) null);
  /** Single function. */
  public static final SeqType FUNCTION_O = FUNCTION.seqType();
  /** Zero or one function. */
  public static final SeqType FUNCTION_ZO = FUNCTION.seqType(ZERO_OR_ONE);
  /** Zero or more functions. */
  public static final SeqType FUNCTION_ZM = FUNCTION.seqType(ZERO_OR_MORE);
  /** The general updating function type. */
  public static final FuncType UPDATING_FUNCTION = FuncType.get(
      AnnList.EMPTY.attach(new Ann(null, Annotation.UPDATING, Empty.VALUE)), null,
      (SeqType[]) null);
  /** Single job target: a query string or URI, or a function to be invoked. */
  public static final SeqType QUERY_SPEC_O =
      ChoiceItemType.get(ANY_ATOMIC_TYPE, FUNCTION).seqType();
  /** Predicate function. */
  public static final SeqType PREDICATE_O = FuncType.get(BOOLEAN_ZO, ITEM_O, INTEGER_O).seqType();
  /** Predicate function for sequences. */
  public static final SeqType PREDICATE_SEQ_O =
      FuncType.get(BOOLEAN_ZO, ITEM_ZM, INTEGER_O).seqType();
  /** Binary predicate function. */
  public static final SeqType BIPREDICATE_O = FuncType.get(BOOLEAN_ZO, ITEM_O, ITEM_O).seqType();
  /** Action function. */
  public static final SeqType ACTION_O = FuncType.get(ITEM_ZM, ITEM_O, INTEGER_O).seqType();
  /** Action function for sequences. */
  public static final SeqType ACTION_SEQ_O = FuncType.get(ITEM_ZM, ITEM_ZM, INTEGER_O).seqType();
  /** Binary action function. */
  public static final SeqType BIACTION_O =
      FuncType.get(ITEM_ZM, ITEM_O, ITEM_O, INTEGER_O).seqType();
  /** Binary action function for sequences. */
  public static final SeqType BIACTION_SEQ_O =
      FuncType.get(ITEM_ZM, ITEM_ZM, ITEM_ZM, INTEGER_O).seqType();
  /** Action function for folds. */
  public static final SeqType FOLD_ACTION_O =
      FuncType.get(ITEM_ZM, ITEM_ZM, ITEM_O, INTEGER_O).seqType();
  /** Optional sort key function. */
  public static final SeqType SORT_KEY_ZO =
      FuncType.get(ANY_ATOMIC_TYPE_ZM, ITEM_O).seqType(ZERO_OR_ONE);
  /** Optional sort key function for sequences. */
  public static final SeqType SORT_KEY_SEQ_ZO =
      FuncType.get(ANY_ATOMIC_TYPE_ZM, ITEM_ZM).seqType(ZERO_OR_ONE);
  /** Permute function of a random number generator. */
  public static final FuncType PERMUTE_FUNCTION = FuncType.get(ITEM_ZM, ITEM_ZM);
  /** Single non-negative integer. */
  public static final SeqType NON_NEGATIVE_INTEGER_O = NON_NEGATIVE_INTEGER.seqType();
  /** Take function of a random number generator. */
  public static final FuncType TAKE_FUNCTION = FuncType.get(DOUBLE_ZM, NON_NEGATIVE_INTEGER_O);
  /** Supplier function. */
  public static final SeqType SUPPLIER_O = FuncType.get(ITEM_ZM).seqType();
  /** Java function type. */
  public static final FuncType JAVA = new FuncType(null);

  /** The general map type. */
  public static final MapType MAP = ITEM_ZM.mapType(ANY_ATOMIC_TYPE);
  /** Single map. */
  public static final SeqType MAP_O = MAP.seqType();
  /** Zero or one map. */
  public static final SeqType MAP_ZO = MAP.seqType(ZERO_OR_ONE);
  /** Zero or more maps. */
  public static final SeqType MAP_ZM = MAP.seqType(ZERO_OR_MORE);
  /** Map with string keys and values. */
  public static final MapType STRING_STRING_MAP = MapType.get(STRING, STRING_O);
  /** Single map with string keys and values. */
  public static final SeqType STRING_STRING_MAP_O = STRING_STRING_MAP.seqType();
  /** Map with string keys and string sequences as values. */
  public static final MapType STRING_STRING_SEQ_MAP = MapType.get(STRING, STRING_ZM);
  /** Map with string keys and integer values. */
  public static final MapType STRING_INTEGER_MAP = MapType.get(STRING, INTEGER_O);
  /** Map with string keys and single items as values. */
  public static final MapType STRING_ITEM_MAP = MapType.get(STRING, ITEM_O);
  /** Map with string keys and arbitrary values. */
  public static final MapType STRING_ITEM_SEQ_MAP = MapType.get(STRING, ITEM_ZM);
  /** Map with QName keys and arbitrary values. */
  public static final MapType QNAME_ITEM_SEQ_MAP = MapType.get(QNAME, ITEM_ZM);
  /** Map with QName keys and atomic values. */
  public static final MapType QNAME_ANY_ATOMIC_TYPE_MAP = MapType.get(QNAME, ANY_ATOMIC_TYPE_O);

  /** The general array type. */
  public static final ArrayType ARRAY = ITEM_ZM.arrayType();
  /** Single array. */
  public static final SeqType ARRAY_O = ARRAY.seqType();
  /** Zero or more arrays. */
  public static final SeqType ARRAY_ZM = ARRAY.seqType(ZERO_OR_MORE);

  /** Single string, xs:hex-binary, xs:base64-binary or map. */
  public static final SeqType STRING_OR_BINARY_OR_MAP_O =
      ChoiceItemType.get(STRING_OR_BINARY, MAP).seqType();
  /** Zero or one string or map. */
  public static final SeqType STRING_OR_MAP_ZO = ChoiceItemType.get(STRING, MAP).seqType(
      ZERO_OR_ONE);
  /** Single map with integer keys. */
  public static final SeqType INTEGER_MAP_O = MapType.get(INTEGER, ITEM_ZM).seqType();
  /** Single string or integer. */
  public static final SeqType STRING_OR_INTEGER_O = ChoiceItemType.get(STRING, INTEGER).seqType();
  /** Function that maps a node to nodes. */
  public static final SeqType NODE_STEP_O = FuncType.get(NODE_ZM, NODE_O).seqType();
  /** Map or array. */
  public static final Type MAP_OR_ARRAY = ChoiceItemType.get(MAP, ARRAY);
  /** Zero or one map or array. */
  public static final SeqType MAP_OR_ARRAY_ZO = MAP_OR_ARRAY.seqType(Occ.ZERO_OR_ONE);
  /** GNode, map, or array. */
  public static final Type NODE_OR_MAP_OR_ARRAY = ChoiceItemType.get(NODE, MAP, ARRAY);
  /** Single GNode, map, or array. */
  public static final SeqType NODE_OR_MAP_OR_ARRAY_O = NODE_OR_MAP_OR_ARRAY.seqType();
  /** Zero or more GNodes, maps, or arrays. */
  public static final SeqType NODE_OR_MAP_OR_ARRAY_ZM =
      NODE_OR_MAP_OR_ARRAY.seqType(Occ.ZERO_OR_MORE);

  /** Single JNode. */
  public static final SeqType JNODE_O = JNODE.seqType();
  /** Zero or one JNode. */
  public static final SeqType JNODE_ZO = JNODE.seqType(ZERO_OR_ONE);
  /** Zero or more JNodes. */
  public static final SeqType JNODE_ZM = JNODE.seqType(ZERO_OR_MORE);

  /** Root JNode. */
  public static final NodeType JNODE_ROOT = NodeType.get(Empty.VALUE, null);

  /** Type of fn:schema-type-record member 'variety'. */
  public static final EnumType SCHEMA_TYPE_RECORD_VARIETY =
      EnumType.get("atomic", "list", "union", "empty", "simple", "element-only", "mixed");

  /** The empty record type. */
  public static final ShapeType RECORD = new RecordType();
  /** Single empty record. */
  public static final SeqType RECORD_O = RECORD.seqType();

  /** Expansion of xs:numeric for comparison with choice item types. */
  public static final Type NUMERIC_EXPANSION = ChoiceItemType.get(DOUBLE, FLOAT, DECIMAL);
  /** Decimal or double: numeric conversion of untyped values in general comparisons. */
  public static final Type DECIMAL_OR_DOUBLE = ChoiceItemType.get(DECIMAL, DOUBLE);
  /** Expansion of xs:anyAtomicType for comparison with choice item types. */
  public static final Type ANY_ATOMIC_TYPE_EXPANSION = ChoiceItemType.get(ANY_URI, BASE64_BINARY,
      BOOLEAN, DATE, DATE_TIME, DECIMAL, DOUBLE, DURATION, FLOAT, G_DAY, G_MONTH, G_MONTH_DAY,
      G_YEAR, G_YEAR_MONTH, HEX_BINARY, NOTATION, QNAME, STRING, TIME, UNTYPED_ATOMIC);
  /** Expansion of xnode() for comparison with choice item types. */
  public static final Type XNODE_EXPANSION = ChoiceItemType.get(DOCUMENT, ELEMENT, ATTRIBUTE, TEXT,
      COMMENT, PROCESSING_INSTRUCTION, NAMESPACE);
  /** Expansion of node() for comparison with choice item types. */
  public static final Type NODE_EXPANSION = ChoiceItemType.get(XNODE_EXPANSION, JNODE);
  /** Expansion of item() for comparison with choice item types. */
  public static final Type ITEM_EXPANSION = ChoiceItemType.get(NODE_EXPANSION,
      ANY_ATOMIC_TYPE_EXPANSION, FUNCTION);

  /** Indexed item types. */
  private static final Type[] TYPES = new Type[Type.ID.LAST.asByte()];

  static {
    for(final BasicType type : BasicType.values()) TYPES[type.id().asByte()] = type;
    for(final NodeType type : NodeType.TYPES.values()) TYPES[type.id().asByte()] = type;
    TYPES[Type.ID.FUN.asByte()] = FUNCTION;
    TYPES[Type.ID.MAP.asByte()] = MAP;
    TYPES[Type.ID.ARRAY.asByte()] = ARRAY;
  }

  /** Private constructor. */
  private Types() { }

  /**
   * Returns the type at the specified index.
   * @param index index
   * @return corresponding type if found, {@code null} otherwise
   */
  public static Type type(final int index) {
    return index >= 0 && index < TYPES.length ? TYPES[index] : null;
  }
}
