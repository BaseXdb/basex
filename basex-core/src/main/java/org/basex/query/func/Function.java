package org.basex.query.func;

import static org.basex.query.QueryText.*;
import static org.basex.query.func.FuncDefinition.*;
import static org.basex.query.util.Flag.*;
import static org.basex.query.value.type.Types.*;
import static org.basex.util.http.HTTPText.*;

import java.util.*;
import java.util.function.*;

import org.basex.build.csv.*;
import org.basex.build.html.HtmlOptions;
import org.basex.build.json.*;
import org.basex.core.jobs.*;
import org.basex.core.users.*;
import org.basex.io.serial.*;
import org.basex.query.expr.path.*;
import org.basex.query.func.admin.*;
import org.basex.query.func.archive.*;
import org.basex.query.func.array.*;
import org.basex.query.func.bin.*;
import org.basex.query.func.bit.*;
import org.basex.query.func.cache.*;
import org.basex.query.func.client.*;
import org.basex.query.func.convert.*;
import org.basex.query.func.crypto.*;
import org.basex.query.func.csv.*;
import org.basex.query.func.db.*;
import org.basex.query.func.fetch.*;
import org.basex.query.func.file.*;
import org.basex.query.func.fn.*;
import org.basex.query.func.fn.FnParseUri.*;
import org.basex.query.func.ft.*;
import org.basex.query.func.html.*;
import org.basex.query.func.http.*;
import org.basex.query.func.index.*;
import org.basex.query.func.inspect.*;
import org.basex.query.func.job.*;
import org.basex.query.func.json.*;
import org.basex.query.func.lazy.*;
import org.basex.query.func.map.*;
import org.basex.query.func.math.*;
import org.basex.query.func.proc.*;
import org.basex.query.func.prof.*;
import org.basex.query.func.random.*;
import org.basex.query.func.repo.*;
import org.basex.query.func.sql.*;
import org.basex.query.func.store.*;
import org.basex.query.func.string.*;
import org.basex.query.func.unit.*;
import org.basex.query.func.update.*;
import org.basex.query.func.user.*;
import org.basex.query.func.util.*;
import org.basex.query.func.validate.*;
import org.basex.query.func.web.*;
import org.basex.query.func.xquery.*;
import org.basex.query.func.xslt.*;
import org.basex.query.util.*;
import org.basex.query.util.format.*;
import org.basex.query.value.item.*;
import org.basex.query.value.type.*;
import org.basex.util.http.RequestOptions;

/**
 * Definitions of all built-in XQuery functions.
 * New namespace mappings for function prefixes and URIs must be added to the static initializer of
 * the {@link NSGlobal} class.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public enum Function implements AFunction {

  // Standard functions

  /** XQuery function. */
  ABS(FnAbs::new, "abs(value)",
      params(NUMERIC_ZO), NUMERIC_ZO),
  /** XQuery function. */
  ADJUST_DATE_TO_TIMEZONE(FnAdjustDateToTimezone::new, "adjust-date-to-timezone(value, timezone?)",
      params(DATE_ZO, DAY_TIME_DURATION_ZO), DATE_ZO),
  /** XQuery function. */
  ADJUST_DATETIME_TO_TIMEZONE(FnAdjustDateTimeToTimezone::new,
      "adjust-dateTime-to-timezone(value, timezone?)",
      params(DATE_TIME_ZO, DAY_TIME_DURATION_ZO), DATE_TIME_ZO),
  /** XQuery function. */
  ADJUST_TIME_TO_TIMEZONE(FnAdjustTimeToTimezone::new, "adjust-time-to-timezone(value, timezone?)",
      params(TIME_ZO, DAY_TIME_DURATION_ZO), TIME_ZO),
  /** XQuery function. */
  ALL_DIFFERENT(FnAllDifferent::new, "all-different(values, collation?)",
      params(ANY_ATOMIC_TYPE_ZM, STRING_ZO), BOOLEAN_O),
  /** XQuery function. */
  ALL_EQUAL(FnAllEqual::new, "all-equal(values, collation?)",
      params(ANY_ATOMIC_TYPE_ZM, STRING_ZO), BOOLEAN_O),
  /** XQuery function. */
  ANALYZE_STRING(FnAnalyzeString::new, "analyze-string(value, pattern, flags?)",
      params(STRING_ZO, STRING_O, STRING_ZO),
      NodeType.get(FnAnalyzeString.Q_ANALYZE_STRING_RESULT).seqType(), flag(CNS)),
  /** XQuery function. */
  APPLY(FnApply::new, "apply(function, arguments)",
      params(FUNCTION_O, ARRAY_O), ITEM_ZM, flag(POS, CTX, NDT)),
  /** XQuery function. */
  ATOMIC_EQUAL(FnAtomicEqual::new, "atomic-equal(value1, value2)",
      params(ANY_ATOMIC_TYPE_O, ANY_ATOMIC_TYPE_O), BOOLEAN_O),
  /** XQuery function. */
  ATOMIC_TYPE_ANNOTATION(FnAtomicTypeAnnotation::new, "atomic-type-annotation(value)",
      params(ANY_ATOMIC_TYPE_O), Records.SCHEMA_TYPE.get().seqType()),
  /** XQuery function. */
  AVAILABLE_ENVIRONMENT_VARIABLES(FnAvailableEnvironmentVariables::new,
      "available-environment-variables()",
      params(), STRING_ZM, flag()),
  /** XQuery function. */
  AVG(FnAvg::new, "avg(values)",
      params(ANY_ATOMIC_TYPE_ZM), ANY_ATOMIC_TYPE_ZO),
  /** XQuery function. */
  BASE_URI(FnBaseUri::new, "base-uri(node?)",
      params(XNODE_ZO), ANY_URI_ZO),
  /** XQuery function. */
  BOOLEAN(FnBoolean::new, "boolean(input)",
      params(ITEM_ZM), BOOLEAN_O),
  /** XQuery function. */
  BUILD_DATETIME(FnBuildDateTime::new, "build-dateTime(value)",
      params(Records.DATETIME.get().seqType()), GREGORIAN_ZO),
  /** XQuery function. */
  BUILD_URI(FnBuildUri::new, "build-uri(parts, options?)",
      params(Records.URI_STRUCTURE.get().seqType(), options(UriOptions::new)), STRING_O),
  /** XQuery function. */
  CEILING(FnCeiling::new, "ceiling(value)",
      params(NUMERIC_ZO), NUMERIC_ZO),
  /** XQuery function. */
  CHAR(FnChar::new, "char(value)", params(STRING_OR_INTEGER_O), STRING_O),
  /** XQuery function. */
  CHARACTERS(FnCharacters::new, "characters(value)", params(STRING_ZO), STRING_ZM),
  /** XQuery function. */
  CIVIL_TIMEZONE(FnCivilTimezone::new, "civil-timezone(value, place?)",
      params(DATE_TIME_O, STRING_ZO), DAY_TIME_DURATION_O),
  /** XQuery function. */
  CODEPOINT_EQUAL(FnCodepointEqual::new, "codepoint-equal(value1, value2)",
      params(STRING_ZO, STRING_ZO), BOOLEAN_ZO),
  /** XQuery function. */
  CODEPOINTS_TO_STRING(FnCodepointsToString::new, "codepoints-to-string(values)",
      params(INTEGER_ZM), STRING_O),
  /** XQuery function. */
  COLLATION(FnCollation::new, "collation(options)",
      params(MAP_O), STRING_O),
  /** XQuery function. */
  COLLATION_AVAILABLE(FnCollationAvailable::new, "collation-available(collation)",
      params(STRING_O), BOOLEAN_O),
  /** XQuery function. */
  COLLATION_KEY(FnCollationKey::new, "collation-key(value, collation?)",
      params(STRING_O, STRING_ZO), BASE64_BINARY_O),
  /** XQuery function. */
  COLLECTION(FnCollection::new, "collection(source?, options?)",
      params(ANY_URI_ZO, options(CollectionOptions::new)), ITEM_ZM, flag(DYN)),
  /** XQuery function. */
  COMPARE(FnCompare::new, "compare(value1, value2, collation?)",
      params(ANY_ATOMIC_TYPE_ZO, ANY_ATOMIC_TYPE_ZO, STRING_ZO), INTEGER_ZO),
  /** XQuery function. */
  CONCAT(FnConcat::new, "concat(values...)",
      params(ANY_ATOMIC_TYPE_ZM), STRING_O),
  /** XQuery function. */
  CONTAINS(FnContains::new, "contains(value, substring, collation?)",
      params(STRING_ZO, STRING_ZO, STRING_ZO), BOOLEAN_O),
  /** XQuery function. */
  CONTAINS_SUBSEQUENCE(FnContainsSubsequence::new,
      "contains-subsequence(input, subsequence, compare?)",
      params(ITEM_ZM, ITEM_ZM, BIPREDICATE_O.with(Occ.ZERO_OR_ONE)), BOOLEAN_O),
  /** XQuery function. */
  CONTAINS_TOKEN(FnContainsToken::new, "contains-token(value, token, collation?)",
      params(STRING_ZM, STRING_O, STRING_ZO), BOOLEAN_O),
  /** XQuery function. */
  COUNT(FnCount::new, "count(input)",
      params(ITEM_ZM), INTEGER_O),
  /** XQuery function. */
  CSV_DOC(FnCsvDoc::new, "csv-doc(source, options?)",
      params(STRING_ZO, options(W3CsvOptions::w3)),
      Records.PARSED_CSV_STRUCTURE.get().seqType(Occ.ZERO_OR_ONE), flag(NDT), FN_URI, Perm.ADMIN),
  /** XQuery function. */
  CSV_TO_XML(FnCsvToXml::new, "csv-to-xml(value, options?)",
      params(STRING_ZO, options(W3CsvOptions::w3Xml)),
      NodeType.get(new DocTest(NameTest.get(new QNm("csv", FN_URI)))).seqType(Occ.ZERO_OR_ONE),
      flag(CNS)),
  /** XQuery function. */
  CURRENT_DATE(FnCurrentDate::new, "current-date()",
      params(), DATE_O, flag(DYN)),
  /** XQuery function. */
  CURRENT_DATETIME(FnCurrentDateTime::new, "current-dateTime()",
      params(), DATE_TIME_STAMP_O, flag(DYN)),
  /** XQuery function. */
  CURRENT_TIME(FnCurrentTime::new, "current-time()",
      params(), TIME_O, flag(DYN)),
  /** XQuery function. */
  DATA(FnData::new, "data(input?)",
      params(ITEM_ZM), ANY_ATOMIC_TYPE_ZM),
  /** XQuery function. */
  DATETIME(FnDateTime::new, "dateTime(date, time)",
      params(DATE_ZO, TIME_ZO), DATE_TIME_ZO),
  /** XQuery function. */
  DAY_FROM_DATE(FnDayFromDate::new, "day-from-date(value)",
      params(DATE_ZO), INTEGER_ZO),
  /** XQuery function. */
  DAY_FROM_DATETIME(FnDayFromDateTime::new, "day-from-dateTime(value)",
      params(GREGORIAN_ZO), INTEGER_ZO),
  /** XQuery function. */
  DAYS_FROM_DURATION(FnDaysFromDuration::new, "days-from-duration(value)",
      params(DURATION_ZO), INTEGER_ZO),
  /** XQuery function. */
  DAYS_IN_MONTH(FnDaysInMonth::new, "days-in-month(value)",
      params(YEAR_MONTH_ZO), INTEGER_ZO),
  /** XQuery function. */
  DECODE_FROM_URI(FnDecodeFromUri::new, "decode-from-uri(value)",
      params(STRING_ZO), STRING_O),
  /** XQuery function. */
  DEEP_EQUAL(FnDeepEqual::new, "deep-equal(input1, input2, options?)",
      params(ITEM_ZM, ITEM_ZM, options(DeepEqualOptions::new)), BOOLEAN_O),
  /** XQuery function. */
  DEFAULT_COLLATION(FnDefaultCollation::new, "default-collation()",
      params(), STRING_O),
  /** XQuery function. */
  DEFAULT_LANGUAGE(FnDefaultLanguage::new, "default-language()",
      params(), LANGUAGE_O),
  /** XQuery function. */
  DISTINCT_ORDERED_NODES(FnDistinctOrderedNodes::new, "distinct-ordered-nodes(nodes)",
      params(NODE_ZM), NODE_ZM),
  /** XQuery function. */
  DISTINCT_VALUES(FnDistinctValues::new, "distinct-values(values, collation?)",
      params(ANY_ATOMIC_TYPE_ZM, STRING_ZO), ANY_ATOMIC_TYPE_ZM),
  /** XQuery function. */
  DIVIDE_DECIMALS(FnDivideDecimals::new, "divide-decimals(value, divisor, precision?)",
      params(DECIMAL_O, DECIMAL_O, INTEGER_ZO), Records.DIVISION.get().seqType()),
  /** XQuery function. */
  DOC(FnDoc::new, "doc(source, options?)",
      params(STRING_ZO, options(DocOptions::new)), DOCUMENT_ZO, flag(DYN)),
  /** XQuery function. */
  DOC_AVAILABLE(FnDocAvailable::new, "doc-available(source, options?)",
      params(STRING_ZO, options(DocOptions::new)), BOOLEAN_O, flag(DYN)),
  /** XQuery function. */
  DOCUMENT_URI(FnDocumentUri::new, "document-uri(node?)",
      params(XNODE_ZO), ANY_URI_ZO),
  /** XQuery function. */
  DO_UNTIL(FnDoUntil::new, "do-until(input, action, predicate)",
      params(ITEM_ZM, ACTION_SEQ_O, PREDICATE_SEQ_O), ITEM_ZM),
  /** XQuery function. */
  DROP_WHILE(FnDropWhile::new, "drop-while(input, predicate)",
      params(ITEM_ZM, PREDICATE_O), ITEM_ZM),
  /** XQuery function. */
  DUPLICATE_VALUES(FnDuplicateValues::new, "duplicate-values(values, collation?)",
      params(ANY_ATOMIC_TYPE_ZM, STRING_ZO), ANY_ATOMIC_TYPE_ZM),
  /** XQuery function. */
  DURATION_TO_SECONDS(FnDurationToSeconds::new, "duration-to-seconds(value)",
      params(DAY_TIME_DURATION_ZO), DECIMAL_ZO),
  /** XQuery function. */
  ELEMENT_TO_MAP(FnElementToMap::new, "element-to-map(element, options?)",
      params(DOCUMENT_OR_ELEMENT_ZO, options(PlanFn.ElementsOptions::new)),
      ITEM_ZO.mapType(BasicType.STRING).seqType(Occ.ZERO_OR_ONE)),
  /** XQuery function. */
  ELEMENT_TO_MAP_PLAN(FnElementToMapPlan::new, "element-to-map-plan(input)",
      params(ChoiceItemType.get(NodeType.DOCUMENT, NodeType.ELEMENT).seqType(Occ.ZERO_OR_MORE)),
      ChoiceItemType.get(Records.ELEMENT_CONVERSION_PLAN.get(),
          Records.ATTRIBUTE_CONVERSION_PLAN.get()).seqType().mapType(BasicType.STRING).seqType()),
  /** XQuery function. */
  ELEMENT_WITH_ID(FnElementWithId::new, "element-with-id(values, node?)",
      params(STRING_ZM, XNODE_O), ELEMENT_ZM),
  /** XQuery function. */
  EMPTY(FnEmpty::new, "empty(input)",
      params(ITEM_ZM), BOOLEAN_O),
  /** XQuery function. */
  ENCODE_FOR_URI(FnEncodeForUri::new, "encode-for-uri(value)",
      params(STRING_ZO), STRING_O),
  /** XQuery function. */
  ENDS_WITH(FnEndsWith::new, "ends-with(value, substring, collation?)",
      params(STRING_ZO, STRING_ZO, STRING_ZO), BOOLEAN_O),
  /** XQuery function. */
  ENDS_WITH_SUBSEQUENCE(FnEndsWithSubsequence::new,
      "ends-with-subsequence(input, subsequence, compare?)",
      params(ITEM_ZM, ITEM_ZM, BIPREDICATE_O.with(Occ.ZERO_OR_ONE)), BOOLEAN_O),
  /** XQuery function. */
  ENVIRONMENT_VARIABLE(FnEnvironmentVariable::new, "environment-variable(name)",
      params(STRING_O), STRING_ZO, flag()),
  /** XQuery function. */
  ERROR(FnError::new, "error(code?, description?, value?)",
      params(QNAME_ZO, STRING_ZO, ITEM_ZM), ERROR_O, flag(NDT)),
  /** XQuery function. */
  ESCAPE_HTML_URI(FnEscapeHtmlUri::new, "escape-html-uri(value)",
      params(STRING_ZO), STRING_O),
  /** XQuery function. */
  EVERY(FnEvery::new, "every(input, predicate?)",
      params(ITEM_ZM, PREDICATE_O.with(Occ.ZERO_OR_ONE)), BOOLEAN_O),
  /** XQuery function. */
  EXACTLY_ONE(FnExactlyOne::new, "exactly-one(input)",
      params(ITEM_ZM), ITEM_O),
  /** XQuery function. */
  EXISTS(FnExists::new, "exists(input)",
      params(ITEM_ZM), BOOLEAN_O),
  /** XQuery function. */
  EXPANDED_QNAME(FnExpandedQName::new, "expanded-QName(value)",
      params(QNAME_ZO), STRING_ZO),
  /** XQuery function. */
  FALSE(FnFalse::new, "false()",
      params(), BOOLEAN_O),
  /** XQuery function. */
  FILTER(FnFilter::new, "filter(input, predicate)",
      params(ITEM_ZM, PREDICATE_O), ITEM_ZM),
  /** XQuery function. */
  FLOOR(FnFloor::new, "floor(value)",
      params(NUMERIC_ZO), NUMERIC_ZO),
  /** XQuery function. */
  FOLD_LEFT(FnFoldLeft::new, "fold-left(input, init, action)",
      params(ITEM_ZM, ITEM_ZM, FOLD_ACTION_O), ITEM_ZM),
  /** XQuery function. */
  FOLD_RIGHT(FnFoldRight::new, "fold-right(input, init, action)",
      params(ITEM_ZM, ITEM_ZM, FuncType.get(ITEM_ZM, ITEM_O, ITEM_ZM, INTEGER_O).seqType()),
      ITEM_ZM),
  /** XQuery function. */
  FOOT(FnFoot::new, "foot(input)",
      params(ITEM_ZM), ITEM_ZO),
  /** XQuery function. */
  FOR_EACH(FnForEach::new, "for-each(input, action)",
      params(ITEM_ZM, ACTION_O), ITEM_ZM),
  /** XQuery function. */
  FOR_EACH_PAIR(FnForEachPair::new, "for-each-pair(input1, input2, action)",
      params(ITEM_ZM, ITEM_ZM, BIACTION_O), ITEM_ZM),
  /** XQuery function. */
  FORMAT_DATE(FnFormatDate::new, "format-date(value, picture, language?, calendar?, place?)",
      params(DATE_ZO, STRING_O, STRING_ZO, STRING_ZO, STRING_ZO), STRING_ZO),
  /** XQuery function. */
  FORMAT_DATETIME(FnFormatDateTime::new,
      "format-dateTime(value, picture, language?, calendar?, place?)",
      params(DATE_TIME_ZO, STRING_O, STRING_ZO, STRING_ZO, STRING_ZO), STRING_ZO),
  /** XQuery function. */
  FORMAT_INTEGER(FnFormatInteger::new, "format-integer(value, picture, language?)",
      params(INTEGER_ZO, STRING_O, STRING_ZO), STRING_O),
  /** XQuery function. */
  FORMAT_NUMBER(FnFormatNumber::new, "format-number(value, picture, options?)",
      params(NUMERIC_ZO, STRING_O, options(DecFormatOptions::new)), STRING_O),
  /** XQuery function. */
  FORMAT_TIME(FnFormatTime::new, "format-time(value, picture, language?, calendar?, place?)",
      params(TIME_ZO, STRING_O, STRING_ZO, STRING_ZO, STRING_ZO), STRING_ZO),
  /** XQuery function. */
  FUNCTION_ANNOTATIONS(FnFunctionAnnotations::new, "function-annotations(function)",
      params(FUNCTION_O), ANY_ATOMIC_TYPE_ZM.mapType(BasicType.QNAME).seqType(Occ.ZERO_OR_MORE)),
  /** XQuery function. */
  FUNCTION_ARITY(FnFunctionArity::new, "function-arity(function)",
      params(FUNCTION_O), INTEGER_O),
  /** XQuery function. */
  FUNCTION_LOOKUP(FnFunctionLookup::new, "function-lookup(name, arity)",
      params(QNAME_O, INTEGER_O), FUNCTION_ZO, flag(POS, CTX, CNS, NDT, HOF)),
  /** XQuery function. */
  FUNCTION_NAME(FnFunctionName::new, "function-name(function)",
      params(FUNCTION_O), QNAME_ZO),
  /** XQuery function. */
  GENERATE(FnGenerate::new, "generate(init, step)",
      params(ITEM_O, FuncType.get(ITEM_ZO, ITEM_O, INTEGER_O).seqType()), ITEM_ZM),
  /** XQuery function. */
  GENERATE_ID(FnGenerateId::new, "generate-id(node?)",
      params(NODE_ZO), STRING_O),
  /** XQuery function. */
  GRAPHEMES(FnGraphemes::new, "graphemes(value)",
      params(STRING_ZO), STRING_ZM),
  /** XQuery function. */
  HAS_CHILDREN(FnHasChildren::new, "has-children(node?)",
      params(NODE_ZO), BOOLEAN_O),
  /** XQuery function. */
  HASH(FnHash::new, "hash(value, algorithm?, options?)",
      params(STRING_OR_BINARY_ZO, STRING_ZO, MAP_ZO), HEX_BINARY_ZO),
  /** XQuery function. */
  HEAD(FnHead::new, "head(input)",
      params(ITEM_ZM), ITEM_ZO),
  /** XQuery function. */
  HIGHEST(FnHighest::new, "highest(input, collation?, key?)",
      params(ITEM_ZM, STRING_ZO, SORT_KEY_ZO), ITEM_ZM),
  /** XQuery function. */
  HOURS_FROM_DATETIME(FnHoursFromDateTime::new, "hours-from-dateTime(value)",
      params(GREGORIAN_ZO), INTEGER_ZO),
  /** XQuery function. */
  HOURS_FROM_DURATION(FnHoursFromDuration::new, "hours-from-duration(value)",
      params(DURATION_ZO), INTEGER_ZO),
  /** XQuery function. */
  HOURS_FROM_TIME(FnHoursFromTime::new, "hours-from-time(value)",
      params(TIME_ZO), INTEGER_ZO),
  /** XQuery function. */
  HTML_DOC(FnHtmlDoc::new, "html-doc(source, options?)",
      params(STRING_ZO, options(HtmlOptions::new)), DOCUMENT_HTML_ZO, flag(NDT), FN_URI,
      Perm.ADMIN),
  /** XQuery function. */
  ID(FnId::new, "id(values, node?)",
      params(STRING_ZM, XNODE_O), ELEMENT_ZM),
  /** XQuery function. */
  IDENTITY(FnIdentity::new, "identity(input)", params(ITEM_ZM), ITEM_ZM),
  /** XQuery function. */
  IDREF(FnIdref::new, "idref(values, node?)",
      params(STRING_ZM, XNODE_O), XNODE_ZM),
  /** XQuery function. */
  IMPLICIT_TIMEZONE(FnImplicitTimezone::new, "implicit-timezone()",
      params(), DAY_TIME_DURATION_O, flag(DYN)),
  /** XQuery function. */
  INDEX_OF(FnIndexOf::new, "index-of(input, target, collation?)",
      params(ANY_ATOMIC_TYPE_ZM, ANY_ATOMIC_TYPE_O, STRING_ZO), INTEGER_ZM),
  /** XQuery function. */
  INDEX_OF_SUBSTRING(FnIndexOfSubstring::new, "index-of-substring(value, substring)",
      params(STRING_ZO, STRING_ZO), INTEGER_ZM),
  /** XQuery function. */
  INDEX_WHERE(FnIndexWhere::new, "index-where(input, predicate)",
      params(ITEM_ZM, PREDICATE_O), INTEGER_ZM),
  /** XQuery function. */
  INNERMOST(FnInnermost::new, "innermost(nodes)",
      params(NODE_ZM), NODE_ZM),
  /** XQuery function. */
  IN_SCOPE_NAMESPACES(FnInScopeNamespaces::new, "in-scope-namespaces(element)",
      params(ELEMENT_O), ANY_URI_O.mapType(PREFIX).seqType()),
  /** XQuery function. */
  IN_SCOPE_PREFIXES(FnInScopePrefixes::new, "in-scope-prefixes(element)",
      params(ELEMENT_O), STRING_ZM),
  /** XQuery function. */
  INSERT_BEFORE(FnInsertBefore::new, "insert-before(input, position, insert)",
      params(ITEM_ZM, INTEGER_O, ITEM_ZM), ITEM_ZM),
  /** XQuery function. */
  INSERT_SEPARATOR(FnInsertSeparator::new, "insert-separator(input, separator)",
      params(ITEM_ZM, ITEM_ZM), ITEM_ZM),
  /** XQuery function. */
  INVISIBLE_XML(FnInvisibleXml::new, "invisible-xml(grammar?, options?)",
      params(FnInvisibleXml.ARG_TYPE, options(FnInvisibleXml.IxmlOptions::new)),
      FuncType.get(DOCUMENT_O, STRING_O).seqType(), flag(HOF)),
  /** XQuery function. */
  IRI_TO_URI(FnIriToUri::new, "iri-to-uri(value)",
      params(STRING_ZO), STRING_O),
  /** XQuery function. */
  IS_NAN(FnIsNaN::new, "is-NaN(value)", params(ANY_ATOMIC_TYPE_O), BOOLEAN_O),
  /** XQuery function. */
  ITEMS_AT(FnItemsAt::new, "items-at(input, at, ~sorted?)",
      params(ITEM_ZM, INTEGER_ZM, BOOLEAN_ZO), ITEM_ZM),
  /** XQuery function. */
  JKEY(FnJkey::new, "jkey(input?)",
      params(JNODE_ZO), ANY_ATOMIC_TYPE_ZO),
  /** XQuery function. */
  JSON_DOC(FnJsonDoc::new, "json-doc(source, options?)",
      params(STRING_ZO, options(W3JsonOptions::w3)), ITEM_ZO, flag(NDT), FN_URI,
      Perm.ADMIN),
  /** XQuery function. */
  JSON_TO_XML(FnJsonToXml::new, "json-to-xml(value, options?)",
      params(STRING_ZO, options(W3JsonOptions::w3Xml)),
      NodeType.get(new DocTest(Test.get(Kind.ELEMENT, new QNm("", FN_URI), NameTest.Scope.URI,
      null))).seqType(Occ.ZERO_OR_ONE), flag(CNS)),
  /** XQuery function. */
  JTREE(FnJtree::new, "jtree(input)",
      params(ITEM_ZM), JNODE_ROOT.seqType(), flag(CNS)),
  /** XQuery function. */
  JVALUE(FnJvalue::new, "jvalue(input?)",
      params(ITEM_ZO), ITEM_ZM),
  /** XQuery function. */
  LANG(FnLang::new, "lang(language, node?)",
      params(STRING_ZO, XNODE_O), BOOLEAN_O),
  /** XQuery function. */
  LAST(FnLast::new, "last()",
      params(), INTEGER_O, flag(POS, CTX)),
  /** XQuery function. */
  LOAD_XQUERY_MODULE(FnLoadXQueryModule::new, "load-xquery-module(module-uri, options?)",
      params(STRING_O, options(FnLoadXQueryModule.LoadXQueryModuleOptions::new)),
      Records.LOAD_XQUERY_MODULE.get().seqType(),
      flag(NDT, HOF), FN_URI),
  /** XQuery function. */
  LOCAL_NAME(FnLocalName::new, "local-name(node?)",
      params(XNODE_ZO), STRING_O),
  /** XQuery function. */
  LOCAL_NAME_FROM_QNAME(FnLocalNameFromQName::new, "local-name-from-QName(value)",
      params(QNAME_ZO), NCNAME_ZO),
  /** XQuery function. */
  LOCATION(FnLocation::new, "location(node?)",
      params(XNODE_ZO), Records.LOCATION.get().seqType(Occ.ZERO_OR_ONE)),
  /** XQuery function. */
  LOWER_CASE(FnLowerCase::new, "lower-case(value)",
      params(STRING_ZO), STRING_O),
  /** XQuery function. */
  LOWEST(FnLowest::new, "lowest(input, collation?, key?)",
      params(ITEM_ZM, STRING_ZO, SORT_KEY_ZO), ITEM_ZM),
  /** XQuery function. */
  MAP_TO_ELEMENT(FnMapToElement::new, "map-to-element(map, options?)",
      params(MAP_ZO, options(PlanFn.ElementsOptions::new)), ELEMENT_ZO, flag(CNS)),
  /** XQuery function. */
  MATCHES(FnMatches::new, "matches(value, pattern, flags?)",
      params(STRING_ZO, STRING_O, STRING_ZO), BOOLEAN_O),
  /** XQuery function. */
  MATCHING_SEGMENTS(FnMatchingSegments::new, "matching-segments(value, pattern, flags?)",
      params(STRING_ZO, STRING_O, STRING_ZO),
      Records.MATCHING_SEGMENT.get().seqType(Occ.ZERO_OR_MORE)),
  /** XQuery function. */
  MAX(FnMax::new, "max(values, collation?)",
      params(ANY_ATOMIC_TYPE_ZM, STRING_ZO), ANY_ATOMIC_TYPE_ZO),
  /** XQuery function. */
  MESSAGE(FnMessage::new, "message(input, label?)",
      params(ITEM_ZM, STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT)),
  /** XQuery function. */
  MIN(FnMin::new, "min(values, collation?)",
      params(ANY_ATOMIC_TYPE_ZM, STRING_ZO), ANY_ATOMIC_TYPE_ZO),
  /** XQuery function. */
  MINUTES_FROM_DATETIME(FnMinutesFromDateTime::new, "minutes-from-dateTime(value)",
      params(GREGORIAN_ZO), INTEGER_ZO),
  /** XQuery function. */
  MINUTES_FROM_DURATION(FnMinutesFromDuration::new, "minutes-from-duration(value)",
      params(DURATION_ZO), INTEGER_ZO),
  /** XQuery function. */
  MINUTES_FROM_TIME(FnMinutesFromTime::new, "minutes-from-time(value)",
      params(TIME_ZO), INTEGER_ZO),
  /** XQuery function. */
  MONTH_FROM_DATE(FnMonthFromDate::new, "month-from-date(value)",
      params(DATE_ZO), INTEGER_ZO),
  /** XQuery function. */
  MONTH_FROM_DATETIME(FnMonthFromDateTime::new, "month-from-dateTime(value)",
      params(GREGORIAN_ZO), INTEGER_ZO),
  /** XQuery function. */
  MONTHS_FROM_DURATION(FnMonthsFromDuration::new, "months-from-duration(value)",
      params(DURATION_ZO), INTEGER_ZO),
  /** XQuery function. */
  NAME(FnName::new, "name(node?)",
      params(XNODE_ZO), STRING_O),
  /** XQuery function. */
  NAMESPACE_URI(FnNamespaceUri::new, "namespace-uri(node?)",
      params(XNODE_ZO), ANY_URI_O),
  /** XQuery function. */
  NAMESPACE_URI_FOR_PREFIX(FnNamespaceUriForPrefix::new, "namespace-uri-for-prefix(value, element)",
      params(PREFIX.seqType(Occ.ZERO_OR_ONE), ELEMENT_O), ANY_URI_ZO),
  /** XQuery function. */
  NAMESPACE_URI_FROM_QNAME(FnNamespaceUriFromQName::new, "namespace-uri-from-QName(value)",
      params(QNAME_ZO), ANY_URI_ZO),
  /** XQuery function. */
  NILLED(FnNilled::new, "nilled(node?)",
      params(XNODE_ZO), BOOLEAN_ZO),
  /** XQuery function. */
  NODE_NAME(FnNodeName::new, "node-name(node?)",
      params(XNODE_ZO), QNAME_ZO),
  /** XQuery function. */
  NODE_TYPE_ANNOTATION(FnNodeTypeAnnotation::new, "node-type-annotation(node)",
      params(ELEMENT_OR_ATTRIBUTE_O), Records.SCHEMA_TYPE.get().seqType()),
  /** XQuery function. */
  NORMALIZE_SPACE(FnNormalizeSpace::new, "normalize-space(value?)",
      params(ANY_ATOMIC_TYPE_ZO), STRING_O),
  /** XQuery function. */
  NORMALIZE_UNICODE(FnNormalizeUnicode::new, "normalize-unicode(value, form?)",
      params(STRING_ZO, STRING_ZO), STRING_O),
  /** XQuery function. */
  NOT(FnNot::new, "not(input)",
      params(ITEM_ZM), BOOLEAN_O),
  /** XQuery function. */
  NUMBER(FnNumber::new, "number(value?)",
      params(ANY_ATOMIC_TYPE_ZO), DOUBLE_O),
  /** XQuery function. */
  ONE_OR_MORE(FnOneOrMore::new, "one-or-more(input)",
      params(ITEM_ZM), ITEM_OM),
  /** XQuery function. */
  OP(FnOp::new, "op(operator)",
      params(STRING_O), FuncType.get(ITEM_ZM, ITEM_ZM, ITEM_ZM).seqType()),
  /** XQuery function. */
  OUTERMOST(FnOutermost::new, "outermost(nodes)",
      params(NODE_ZM), NODE_ZM),
  /** XQuery function. */
  PAD_STRING(FnPadString::new, "pad-string(value, length, options?)",
      params(ANY_ATOMIC_TYPE_ZO, INTEGER_O, options(FnPadString.PadOptions::new)), STRING_O),
  /** XQuery function. */
  PARSE_CSV(FnParseCsv::new, "parse-csv(value, options?)",
      params(STRING_OR_BINARY_ZO, options(W3CsvOptions::w3)),
      Records.PARSED_CSV_STRUCTURE.get().seqType(Occ.ZERO_OR_ONE)),
  /** XQuery function. */
  PARSE_HTML(FnParseHtml::new, "parse-html(value, options?)",
      params(STRING_OR_BINARY_ZO, options(HtmlOptions::new)), DOCUMENT_HTML_ZO, flag(CNS)),
  /** XQuery function. */
  PARSE_IETF_DATE(FnParseIetfDate::new, "parse-ietf-date(value)",
      params(STRING_ZO), DATE_TIME_ZO),
  /** XQuery function. */
  PARSE_INTEGER(FnParseInteger::new, "parse-integer(value, radix?)",
      params(STRING_ZO, INTEGER_ZO), INTEGER_ZO),
  /** XQuery function. */
  PARSE_JSON(FnParseJson::new, "parse-json(value, options?)",
      params(STRING_OR_BINARY_ZO, options(W3JsonOptions::w3)), ITEM_ZO, flag(CNS)),
  /** XQuery function. */
  PARSE_QNAME(FnParseQName::new, "parse-QName(value)",
      params(STRING_ZO), QNAME_ZO),
  /** XQuery function. */
  PARSE_URI(FnParseUri::new, "parse-uri(value, options?)",
      params(STRING_ZO, options(UriOptions::new)),
      Records.URI_STRUCTURE.get().seqType(Occ.ZERO_OR_ONE)),
  /** XQuery function. */
  PARSE_XML(FnParseXml::new, "parse-xml(value, options?)",
      params(STRING_OR_BINARY_ZO, options(FnParseXml.ParseXmlOptions::new)), DOCUMENT_ELEMENT_ZO,
      flag(CNS)),
  /** XQuery function. */
  PARSE_XML_FRAGMENT(FnParseXmlFragment::new, "parse-xml-fragment(value, options?)",
      params(STRING_OR_BINARY_ZO, options(FnParseXmlFragment.ParseXmlFragmentOptions::new)),
      DOCUMENT_ZO, flag(CNS)),
  /** XQuery function. */
  PARTIAL_APPLY(FnPartialApply::new, "partial-apply(function, arguments)",
      params(FUNCTION_O, INTEGER_MAP_O), FUNCTION_O),
  /** XQuery function. */
  PARTITION(FnPartition::new, "partition(input, split-when)",
      params(ITEM_ZM, FuncType.get(BOOLEAN_ZO, ITEM_ZM, ITEM_O, INTEGER_O).seqType()), ARRAY_ZM),
  /** XQuery function. */
  PARTS_OF_DATETIME(FnPartsOfDateTime::new, "parts-of-dateTime(value)",
      params(GREGORIAN_ZO), Records.DATETIME.get().seqType(Occ.ZERO_OR_ONE)),
  /** XQuery function. */
  PATH(FnPath::new, "path(node?, options?)",
      params(NODE_ZO, options(FnPath.PathOptions::new)), STRING_ZO),
  /** XQuery function. */
  POSITION(FnPosition::new, "position()",
      params(), INTEGER_O, flag(POS, CTX)),
  /** XQuery function. */
  PREFIX_FROM_QNAME(FnPrefixFromQName::new, "prefix-from-QName(value)",
      params(QNAME_ZO), NCNAME_ZO),
  /** XQuery function. */
  PUT(FnPut::new, "put(node, source, options?)",
      params(XNODE_O, STRING_ZO, options(SerializerOptions::xml)), EMPTY_SEQUENCE_Z, flag(UPD),
      FN_URI, Perm.ADMIN),
  /** XQuery function. */
  QNAME(FnQName::new, "QName(uri, qname)",
      params(STRING_ZO, STRING_O), QNAME_O),
  /** XQuery function. */
  RANDOM_NUMBER_GENERATOR(FnRandomNumberGenerator::new, "random-number-generator(seed?)",
      params(ANY_ATOMIC_TYPE_ZO), Records.RANDOM_NUMBER_GENERATOR.get().seqType(), flag(DYN)),
  /** XQuery function. */
  REGEX(FnRegex::new, "regex(pattern, flags?)",
      params(STRING_O, STRING_ZO), Records.COMPILED_REGEX.get().seqType()),
  /** XQuery function. */
  REMOVE(FnRemove::new, "remove(input, positions)",
      params(ITEM_ZM, INTEGER_ZM), ITEM_ZM),
  /** XQuery function. */
  REPLACE(FnReplace::new, "replace(value, pattern, replacement?, flags?)",
      params(STRING_ZO, STRING_O, FnReplace.REPLACEMENT_TYPE, STRING_ZO), STRING_O),
  /** XQuery function. */
  REPLICATE(FnReplicate::new, "replicate(input, count, ~multiple?)",
      params(ITEM_ZM, NON_NEGATIVE_INTEGER_O, BOOLEAN_ZO), ITEM_ZM),
  /** XQuery function. */
  RESOLVE_QNAME(FnResolveQName::new, "resolve-QName(value, element)",
      params(STRING_ZO, ELEMENT_O), QNAME_ZO),
  /** XQuery function. */
  RESOLVE_URI(FnResolveUri::new, "resolve-uri(href, base?)",
      params(STRING_ZO, STRING_ZO), ANY_URI_ZO),
  /** XQuery function. */
  REVERSE(FnReverse::new, "reverse(input)",
      params(ITEM_ZM), ITEM_ZM),
  /** XQuery function. */
  ROOT(FnRoot::new, "root(node?)",
      params(NODE_ZO), NODE_ZO),
  /** XQuery function. */
  ROUND(FnRound::new, "round(value, precision?, mode?)",
      params(NUMERIC_ZO, INTEGER_ZO, FnRound.MODE_TYPE), NUMERIC_ZO),
  /** XQuery function. */
  ROUND_HALF_TO_EVEN(FnRoundHalfToEven::new, "round-half-to-even(value, precision?)",
      params(NUMERIC_ZO, INTEGER_ZO), NUMERIC_ZO),
  /** XQuery function. */
  SCAN(FnScan::new, "scan(input, init, action)",
      params(ITEM_ZM, ITEM_ZM, FOLD_ACTION_O), ARRAY_ZM),
  /** XQuery function. */
  SCHEMA_TYPE(FnSchemaType::new, "schema-type(name)",
      params(QNAME_O), Records.SCHEMA_TYPE.get().seqType(Occ.ZERO_OR_ONE)),
  /** XQuery function. */
  SECONDS(FnSeconds::new, "seconds(value)",
      params(DECIMAL_ZO), DAY_TIME_DURATION_ZO),
  /** XQuery function. */
  SECONDS_FROM_DATETIME(FnSecondsFromDateTime::new, "seconds-from-dateTime(value)",
      params(GREGORIAN_ZO), DECIMAL_ZO),
  /** XQuery function. */
  SECONDS_FROM_DURATION(FnSecondsFromDuration::new, "seconds-from-duration(value)",
      params(DURATION_ZO), DECIMAL_ZO),
  /** XQuery function. */
  SECONDS_FROM_TIME(FnSecondsFromTime::new, "seconds-from-time(value)",
      params(TIME_ZO), DECIMAL_ZO),
  /** XQuery function. */
  SERIALIZE(FnSerialize::new, "serialize(input, options?)",
      params(ITEM_ZM, options(SerializerOptions::xmlString)), STRING_O),
  /** XQuery function. */
  SIBLINGS(FnSiblings::new, "siblings(node?)",
      params(NODE_ZO), NODE_ZM),
  /** XQuery function. */
  SLICE(FnSlice::new, "slice(input, start?, end?, step?)",
      params(ITEM_ZM, INTEGER_ZO, INTEGER_ZO, INTEGER_ZO), ITEM_ZM),
  /** XQuery function. */
  SOME(FnSome::new, "some(input, predicate?)",
      params(ITEM_ZM, PREDICATE_O.with(Occ.ZERO_OR_ONE)), BOOLEAN_O),
  /** XQuery function. */
  SORT(FnSort::new, "sort(input, collation?, key?)",
      params(ITEM_ZM, STRING_ZO, SORT_KEY_ZO), ITEM_ZM),
  /** XQuery function. */
  SORT_BY(FnSortBy::new, "sort-by(input, keys)",
      params(ITEM_ZM, Records.SORT_KEY.get().seqType(Occ.ZERO_OR_MORE)), ITEM_ZM),
  /** XQuery function. */
  SORT_WITH(FnSortWith::new, "sort-with(input, comparators)",
      params(ITEM_ZM, FuncType.get(INTEGER_O, ITEM_O, ITEM_O).seqType(Occ.ONE_OR_MORE)),
      ITEM_ZM),
  /** XQuery function. */
  STARTS_WITH(FnStartsWith::new, "starts-with(value, substring, collation?)",
      params(STRING_ZO, STRING_ZO, STRING_ZO), BOOLEAN_O),
  /** XQuery function. */
  STARTS_WITH_SUBSEQUENCE(FnStartsWithSubsequence::new,
      "starts-with-subsequence(input, subsequence, compare?)",
      params(ITEM_ZM, ITEM_ZM, BIPREDICATE_O.with(Occ.ZERO_OR_ONE)), BOOLEAN_O),
  /** XQuery function. */
  STATIC_BASE_URI(FnStaticBaseUri::new, "static-base-uri()",
      params(), ANY_URI_ZO),
  /** XQuery function. */
  STRING(FnString::new, "string(value?)",
      params(ITEM_ZO), STRING_O),
  /** XQuery function. */
  STRING_JOIN(FnStringJoin::new, "string-join(values, separator?)",
      params(ANY_ATOMIC_TYPE_ZM, STRING_ZO), STRING_O),
  /** XQuery function. */
  STRING_LENGTH(FnStringLength::new, "string-length(value?)",
      params(ANY_ATOMIC_TYPE_ZO), INTEGER_O),
  /** XQuery function. */
  STRING_TO_CODEPOINTS(FnStringToCodepoints::new, "string-to-codepoints(value)",
      params(STRING_ZO), INTEGER_ZM),
  /** XQuery function. */
  SUBSEQUENCE(FnSubsequence::new, "subsequence(input, start, length?)",
      params(ITEM_ZM, NUMERIC_O, NUMERIC_ZO), ITEM_ZM),
  /** XQuery function. */
  SUBSTRING(FnSubstring::new, "substring(value, start, length?)",
      params(STRING_ZO, NUMERIC_O, NUMERIC_ZO), STRING_O),
  /** XQuery function. */
  SUBSTRING_AFTER(FnSubstringAfter::new, "substring-after(value, substring, collation?)",
      params(STRING_ZO, STRING_ZO, STRING_ZO), STRING_O),
  /** XQuery function. */
  SUBSTRING_AFTER_LAST(FnSubstringAfterLast::new,
      "substring-after-last(value, substring, collation?)",
      params(STRING_ZO, STRING_ZO, STRING_ZO), STRING_O),
  /** XQuery function. */
  SUBSTRING_BEFORE(FnSubstringBefore::new, "substring-before(value, substring, collation?)",
      params(STRING_ZO, STRING_ZO, STRING_ZO), STRING_O),
  /** XQuery function. */
  SUBSTRING_BEFORE_LAST(FnSubstringBeforeLast::new,
      "substring-before-last(value, substring, collation?)",
      params(STRING_ZO, STRING_ZO, STRING_ZO), STRING_O),
  /** XQuery function. */
  SUM(FnSum::new, "sum(values, zero?)",
      params(ANY_ATOMIC_TYPE_ZM, ANY_ATOMIC_TYPE_ZO), ANY_ATOMIC_TYPE_ZO),
  /** XQuery function. */
  SYSTEM_PROPERTIES(FnSystemProperties::new, "system-properties()", params(),
      QNAME_ANY_ATOMIC_TYPE_MAP.seqType()),
  /** XQuery function. */
  TAIL(FnTail::new, "tail(input)",
      params(ITEM_ZM), ITEM_ZM),
  /** XQuery function. */
  TAKE_WHILE(FnTakeWhile::new, "take-while(input, predicate)",
      params(ITEM_ZM, PREDICATE_O), ITEM_ZM),
  /** XQuery function. */
  TIMEZONE_FROM_DATE(FnTimezoneFromDate::new, "timezone-from-date(value)",
      params(DATE_ZO), DAY_TIME_DURATION_ZO),
  /** XQuery function. */
  TIMEZONE_FROM_DATETIME(FnTimezoneFromDateTime::new, "timezone-from-dateTime(value)",
      params(GREGORIAN_ZO), DAY_TIME_DURATION_ZO),
  /** XQuery function. */
  TIMEZONE_FROM_TIME(FnTimezoneFromTime::new, "timezone-from-time(value)",
      params(TIME_ZO), DAY_TIME_DURATION_ZO),
  /** XQuery function. */
  TOKENIZE(FnTokenize::new, "tokenize(value, pattern?, flags?)",
      params(STRING_ZO, STRING_ZO, STRING_ZO), STRING_ZM),
  /** XQuery function. */
  TRACE(FnTrace::new, "trace(input, label?)",
      params(ITEM_ZM, STRING_ZO), ITEM_ZM, flag(NDT)),
  /** XQuery function. */
  TRANSFORM(FnTransform::new, "transform(options)",
      params(options(FnTransform.TransformOptions::new)), MAP_O, flag(NDT), FN_URI, Perm.ADMIN),
  /** XQuery function. */
  TRANSITIVE_CLOSURE(FnTransitiveClosure::new, "transitive-closure(node, step)",
      params(NODE_ZO, NODE_STEP_O), NODE_ZM),
  /** XQuery function. */
  TRANSLATE(FnTranslate::new, "translate(value, replace, with)",
      params(STRING_ZO, STRING_O, STRING_O), STRING_O),
  /** XQuery function. */
  TRIM_SPACE(FnTrimSpace::new, "trim-space(value?, options?)",
      params(ANY_ATOMIC_TYPE_ZO, options(FnTrimSpace.TrimOptions::new)), STRING_O),
  /** XQuery function. */
  TRUE(FnTrue::new, "true()",
      params(), BOOLEAN_O),
  /** XQuery function. */
  TRUNK(FnTrunk::new, "trunk(input)",
      params(ITEM_ZM), ITEM_ZM),
  /** XQuery function. */
  TYPE_OF(FnTypeOf::new, "type-of(value)",
      params(ITEM_ZM), STRING_O),
  /** XQuery function. */
  UNIX_DATETIME(FnUnixDateTime::new, "unix-dateTime(value?)",
      params(INTEGER_ZO), DATE_TIME_STAMP_O),
  /** XQuery function. */
  UNORDERED(FnUnordered::new, "unordered(input)",
      params(ITEM_ZM), ITEM_ZM),
  /** XQuery function. */
  UNPARSED_BINARY(FnUnparsedBinary::new, "unparsed-binary(source)",
      params(STRING_ZO), BASE64_BINARY_ZO, flag(NDT), FN_URI, Perm.ADMIN),
  /** XQuery function. */
  UNPARSED_TEXT(FnUnparsedText::new, "unparsed-text(source, options?)",
      params(STRING_ZO, options(FnUnparsedTextAvailable.ParseOptions::new)), STRING_ZO,
      flag(NDT), FN_URI, Perm.ADMIN),
  /** XQuery function. */
  UNPARSED_TEXT_AVAILABLE(FnUnparsedTextAvailable::new, "unparsed-text-available(source, options?)",
      params(STRING_ZO, options(FnUnparsedTextAvailable.ParseOptions::new)), BOOLEAN_O,
      flag(NDT)),
  /** XQuery function. */
  UNPARSED_TEXT_LINES(FnUnparsedTextLines::new, "unparsed-text-lines(source, options?)",
      params(STRING_ZO, options(FnUnparsedTextAvailable.ParseOptions::new)), STRING_ZM,
      flag(NDT), FN_URI, Perm.ADMIN),
  /** XQuery function. */
  UPDATE(FnUpdate::new, "update(value, select, actions)",
      params(NODE_OR_MAP_OR_ARRAY_O, NODE_STEP_O, UPDATE_ACTIONS_O),
      NODE_OR_MAP_OR_ARRAY_O, flag(HOF, CNS)),
  /** XQuery function. */
  UPPER_CASE(FnUpperCase::new, "upper-case(value)",
      params(STRING_ZO), STRING_O),
  /** XQuery function. */
  URI_COLLECTION(FnUriCollection::new, "uri-collection(source?, options?)",
      params(ANY_URI_ZO, options(CollectionOptions::new)), ANY_URI_ZM, flag(DYN)),
  /** XQuery function. */
  VOID(FnVoid::new, "void(input?, ~skip?)",
      params(ITEM_ZM, BOOLEAN_ZO), EMPTY_SEQUENCE_Z, flag(NDT)),
  /** XQuery function. */
  WHILE_DO(FnWhileDo::new, "while-do(input, predicate, action)",
      params(ITEM_ZM, PREDICATE_SEQ_O, ACTION_SEQ_O), ITEM_ZM),
  /** XQuery function. */
  XML_TO_JSON(FnXmlToJson::new, "xml-to-json(node, options?)",
      params(XNODE_ZO, options(JsonSerialOptions::w3Xml)), STRING_ZO),
  /** XQuery function. */
  XSD_VALIDATOR(FnXsdValidator::new, "xsd-validator(options?)",
      params(options(FnXsdValidator.XsdValidatorOptions::new)),
      FnXsdValidator.VALIDATOR_TYPE.seqType()),
  /** XQuery function. */
  YEAR_FROM_DATE(FnYearFromDate::new, "year-from-date(value)",
      params(DATE_ZO), INTEGER_ZO),
  /** XQuery function. */
  YEAR_FROM_DATETIME(FnYearFromDateTime::new, "year-from-dateTime(value)",
      params(GREGORIAN_ZO), INTEGER_ZO),
  /** XQuery function. */
  YEARS_FROM_DURATION(FnYearsFromDuration::new, "years-from-duration(value)",
      params(DURATION_ZO), INTEGER_ZO),
  /** XQuery function. */
  ZERO_OR_ONE(FnZeroOrOne::new, "zero-or-one(input)",
      params(ITEM_ZM), ITEM_ZO),

  // Map Module

  /** XQuery function. */
  _MAP_BUILD(MapBuild::new, "build(input, key?, value?, options?)",
      params(ITEM_ZM, FuncType.get(ANY_ATOMIC_TYPE_ZM, ITEM_O, INTEGER_O).seqType(Occ.ZERO_OR_ONE),
      ACTION_O.with(Occ.ZERO_OR_ONE), options(MapMerge.MergeOptions::new)), MAP_O, MAP_URI),
  /** XQuery function. */
  _MAP_CONTAINS(MapContains::new, "contains(map, key)",
      params(MAP_O, ANY_ATOMIC_TYPE_O), BOOLEAN_O, MAP_URI),
  /** XQuery function. */
  _MAP_EMPTY(MapEmpty::new, "empty(map)",
      params(MAP_O), BOOLEAN_O, MAP_URI),
  /** XQuery function. */
  _MAP_ENTRIES(MapEntries::new, "entries(map)",
      params(MAP_O), MAP_ZM, MAP_URI),
  /** XQuery function. */
  _MAP_ENTRY(MapEntry::new, "entry(key, value)",
      params(ANY_ATOMIC_TYPE_O, ITEM_ZM), MAP_O, MAP_URI),
  /** XQuery function. */
  _MAP_FILTER(MapFilter::new, "filter(map, predicate)",
      params(MAP_O, FuncType.get(BOOLEAN_ZO, ANY_ATOMIC_TYPE_O, ITEM_ZM, INTEGER_O).seqType()),
      MAP_O, MAP_URI),
  /** XQuery function. */
  _MAP_FIND(MapFind::new, "find(input, key)",
      params(ITEM_ZM, ANY_ATOMIC_TYPE_O), ARRAY_O, MAP_URI),
  /** XQuery function. */
  _MAP_FOR_EACH(MapForEach::new, "for-each(map, action)",
      params(MAP_O, FuncType.get(ITEM_ZM, ANY_ATOMIC_TYPE_O, ITEM_ZM, INTEGER_O).seqType()),
      ITEM_ZM, MAP_URI),
  /** XQuery function. */
  _MAP_GET(MapGet::new, "get(map, key, default?)",
      params(MAP_O, ANY_ATOMIC_TYPE_O, ITEM_ZM), ITEM_ZM, MAP_URI),
  /** XQuery function. */
  _MAP_ITEMS(MapItems::new, "items(map)",
      params(MAP_O), ITEM_ZM, MAP_URI),
  /** XQuery function. */
  _MAP_KEYS(MapKeys::new, "keys(map)",
      params(MAP_O), ANY_ATOMIC_TYPE_ZM, MAP_URI),
  /** XQuery function. */
  _MAP_MERGE(MapMerge::new, "merge(maps, options?)",
      params(MAP_ZM, options(MapMerge.MergeOptions::new)), MAP_O, MAP_URI),
  /** XQuery function. */
  _MAP_PUT(MapPut::new, "put(map, key, value)",
      params(MAP_O, ANY_ATOMIC_TYPE_O, ITEM_ZM), MAP_O, MAP_URI),
  /** XQuery function. */
  _MAP_REMOVE(MapRemove::new, "remove(map, keys)",
      params(MAP_O, ANY_ATOMIC_TYPE_ZM), MAP_O, MAP_URI),
  /** XQuery function. */
  _MAP_SIZE(MapSize::new, "size(map)",
      params(MAP_O), INTEGER_O, MAP_URI),

  // Array Module

  /** XQuery function. */
  _ARRAY_APPEND(ArrayAppend::new, "append(array, member)",
      params(ARRAY_O, ITEM_ZM), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_BUILD(ArrayBuild::new, "build(input, action?)",
      params(ITEM_ZM, ACTION_O.with(Occ.ZERO_OR_ONE)), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_EMPTY(ArrayEmpty::new, "empty(array)",
      params(ARRAY_O), BOOLEAN_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_FILTER(ArrayFilter::new, "filter(array, predicate)",
      params(ARRAY_O, PREDICATE_SEQ_O), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_FLATTEN(ArrayFlatten::new, "flatten(input)",
      params(ITEM_ZM), ITEM_ZM, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_FOLD_LEFT(ArrayFoldLeft::new, "fold-left(array, init, action)",
      params(ARRAY_O, ITEM_ZM, BIACTION_SEQ_O), ITEM_ZM, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_FOLD_RIGHT(ArrayFoldRight::new, "fold-right(array, init, action)",
      params(ARRAY_O, ITEM_ZM, BIACTION_SEQ_O), ITEM_ZM, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_FOOT(ArrayFoot::new, "foot(array)",
      params(ARRAY_O), ITEM_ZM, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_FOR_EACH(ArrayForEach::new, "for-each(array, action)",
      params(ARRAY_O, ACTION_SEQ_O), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_FOR_EACH_PAIR(ArrayForEachPair::new, "for-each-pair(array1, array2, action)",
      params(ARRAY_O, ARRAY_O, BIACTION_SEQ_O), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_GET(ArrayGet::new, "get(array, position, default?)",
      params(ARRAY_O, INTEGER_O, ITEM_ZM), ITEM_ZM, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_HEAD(ArrayHead::new, "head(array)",
      params(ARRAY_O), ITEM_ZM, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_INDEX_OF(ArrayIndexOf::new, "index-of(array, target, collation?)",
      params(ARRAY_O, ITEM_ZM, STRING_ZO), INTEGER_ZM, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_INDEX_WHERE(ArrayIndexWhere::new, "index-where(array, predicate)",
      params(ARRAY_O, PREDICATE_SEQ_O), INTEGER_ZM, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_INSERT_BEFORE(ArrayInsertBefore::new, "insert-before(array, position, member)",
      params(ARRAY_O, INTEGER_O, ITEM_ZM), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_ITEMS(ArrayItems::new, "items(array)",
      params(ARRAY_O), ITEM_ZM, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_JOIN(ArrayJoin::new, "join(arrays)",
      params(ARRAY_ZM), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_MEMBERS(ArrayMembers::new, "members(array)",
      params(ARRAY_O), JNODE_ZM, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_OF_MEMBERS(ArrayOfMembers::new, "of-members(input)",
      params(JNODE_ZM), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_PUT(ArrayPut::new, "put(array, position, member)",
      params(ARRAY_O, INTEGER_O, ITEM_ZM), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_REMOVE(ArrayRemove::new, "remove(array, positions)",
      params(ARRAY_O, INTEGER_ZM), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_REVERSE(ArrayReverse::new, "reverse(array)",
      params(ARRAY_O), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_SIZE(ArraySize::new, "size(array)",
      params(ARRAY_O), INTEGER_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_SLICE(ArraySlice::new, "slice(array, start?, end?, step?)",
      params(ARRAY_O, INTEGER_ZO, INTEGER_ZO, INTEGER_ZO), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_SORT(ArraySort::new, "sort(array, collation?, key?)", params(ARRAY_O, STRING_ZO,
      SORT_KEY_SEQ_ZO), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_SORT_BY(ArraySortBy::new, "sort-by(array, keys)",
      params(ARRAY_O, Records.ARRAY_SORT_KEY.get().seqType(Occ.ZERO_OR_MORE)),
      ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_SORT_WITH(ArraySortWith::new, "sort-with(array, comparators)",
      params(ARRAY_O, FuncType.get(INTEGER_O, ITEM_ZM, ITEM_ZM).seqType(Occ.ONE_OR_MORE)),
      ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_SPLIT(ArraySplit::new, "split(array)",
      params(ARRAY_O), ARRAY_ZM, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_SUBARRAY(ArraySubarray::new, "subarray(array, start, length?)",
      params(ARRAY_O, INTEGER_O, INTEGER_ZO), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_TAIL(ArrayTail::new, "tail(array)",
      params(ARRAY_O), ARRAY_O, ARRAY_URI),
  /** XQuery function. */
  _ARRAY_TRUNK(ArrayTrunk::new, "trunk(array)",
      params(ARRAY_O), ARRAY_O, ARRAY_URI),

  // Math Module

  /** XQuery function. */
  _MATH_ACOS(MathAcos::new, "acos(value)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_ASIN(MathAsin::new, "asin(value)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_ATAN(MathAtan::new, "atan(value)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_ATAN2(MathAtan2::new, "atan2(y, x)",
      params(DOUBLE_O, DOUBLE_O), DOUBLE_O, MATH_URI),
  /** XQuery function. */
  _MATH_COS(MathCos::new, "cos(radians)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_COSH(MathCosh::new, "cosh(value)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_E(MathE::new, "e()",
      params(), DOUBLE_O, MATH_URI),
  /** XQuery function. */
  _MATH_EXP(MathExp::new, "exp(value)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_EXP10(MathExp10::new, "exp10(value)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_LOG(MathLog::new, "log(value)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_LOG10(MathLog10::new, "log10(value)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_PI(MathPi::new, "pi()",
      params(), DOUBLE_O, MATH_URI),
  /** XQuery function. */
  _MATH_POW(MathPow::new, "pow(x, y)",
      params(DOUBLE_ZO, NUMERIC_O), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_SIN(MathSin::new, "sin(radians)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_SINH(MathSinh::new, "sinh(value)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_SQRT(MathSqrt::new, "sqrt(value)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_TAN(MathTan::new, "tan(radians)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),
  /** XQuery function. */
  _MATH_TANH(MathTanh::new, "tanh(value)",
      params(DOUBLE_ZO), DOUBLE_ZO, MATH_URI),

  // Admin Module

  /** XQuery function. */
  _ADMIN_CLOSE_SESSIONS(AdminCloseSessions::new, "close-sessions(target)",
      params(STRING_O), EMPTY_SEQUENCE_Z, flag(NDT), ADMIN_URI, Perm.ADMIN),
  /** XQuery function. */
  _ADMIN_DELETE_LOGS(AdminDeleteLogs::new, "delete-logs(date)",
      params(STRING_O), EMPTY_SEQUENCE_Z, flag(NDT), ADMIN_URI, Perm.ADMIN),
  /** XQuery function. */
  _ADMIN_LOGS(AdminLogs::new, "logs(date?, merge?)",
      params(STRING_O, BOOLEAN_ZO), NodeType.get(AdminFn.Q_ENTRY).seqType(Occ.ZERO_OR_MORE),
      flag(NDT), ADMIN_URI, Perm.ADMIN),
  /** XQuery function. */
  _ADMIN_SESSIONS(AdminSessions::new, "sessions()",
      params(), NodeType.get(AdminFn.Q_SESSION).seqType(Occ.ZERO_OR_MORE), flag(NDT), ADMIN_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _ADMIN_WRITE_LOG(AdminWriteLog::new, "write-log(message, type?)",
      params(STRING_O, STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), ADMIN_URI, Perm.ADMIN),

  // Archive Module

  /** XQuery function. */
  _ARCHIVE_CREATE(ArchiveCreate::new, "create(entries, contents, options?)",
      params(ITEM_ZM, ITEM_ZM, options(CreateOptions::new)), BASE64_BINARY_O, flag(NDT),
      ARCHIVE_URI, Perm.ADMIN),
  /** XQuery function. */
  _ARCHIVE_CREATE_FROM(ArchiveCreateFrom::new, "create-from(path, options?, entries?)",
      params(STRING_O, options(CreateFromOptions::new), ITEM_ZM), BASE64_BINARY_O, flag(NDT),
      ARCHIVE_URI, Perm.ADMIN),
  /** XQuery function. */
  _ARCHIVE_DELETE(ArchiveDelete::new, "delete(archive, entries)",
      params(ANY_ATOMIC_TYPE_O, STRING_ZM), BASE64_BINARY_O, flag(NDT), ARCHIVE_URI, Perm.ADMIN),
  /** XQuery function. */
  _ARCHIVE_ENTRIES(ArchiveEntries::new, "entries(archive)",
      params(ANY_ATOMIC_TYPE_O), NodeType.get(ArchiveText.Q_ENTRY).seqType(Occ.ZERO_OR_MORE),
      flag(NDT), ARCHIVE_URI, Perm.ADMIN),
  /** XQuery function. */
  _ARCHIVE_EXTRACT_BINARY(ArchiveExtractBinary::new, "extract-binary(archive, entries?)",
      params(ANY_ATOMIC_TYPE_O, STRING_ZM), BASE64_BINARY_ZM, flag(NDT), ARCHIVE_URI, Perm.ADMIN),
  /** XQuery function. */
  _ARCHIVE_EXTRACT_TEXT(ArchiveExtractText::new, "extract-text(archive, entries?, encoding?)",
      params(ANY_ATOMIC_TYPE_O, STRING_ZM, STRING_ZO), STRING_ZM, flag(NDT), ARCHIVE_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _ARCHIVE_EXTRACT_TO(ArchiveExtractTo::new, "extract-to(path, archive, entries?)",
      params(STRING_O, ANY_ATOMIC_TYPE_O, STRING_ZM),
      EMPTY_SEQUENCE_Z, flag(NDT), ARCHIVE_URI, Perm.ADMIN),
  /** XQuery function. */
  _ARCHIVE_OPTIONS(ArchiveOptions::new, "options(archive)",
      params(ANY_ATOMIC_TYPE_O), Records.ARCHIVE_OPTIONS.get().seqType(), flag(NDT),
      ARCHIVE_URI, Perm.ADMIN),
  /** XQuery function. */
  _ARCHIVE_REFRESH(ArchiveRefresh::new, "refresh(path, entries, contents)",
      params(STRING_O, ITEM_ZM, ITEM_ZM),
      EMPTY_SEQUENCE_Z, flag(NDT), ARCHIVE_URI, Perm.ADMIN),
  /** XQuery function. */
  _ARCHIVE_UPDATE(ArchiveUpdate::new, "update(archive, entries, contents)",
      params(ANY_ATOMIC_TYPE_O, ITEM_ZM, ITEM_ZM),
      BASE64_BINARY_O, flag(NDT), ARCHIVE_URI, Perm.ADMIN),
  /** XQuery function. */
  _ARCHIVE_WRITE(ArchiveWrite::new, "write(path, entries, contents, options?)",
      params(STRING_O, ITEM_ZM, ITEM_ZM, options(CreateOptions::new)), EMPTY_SEQUENCE_Z,
      flag(NDT), ARCHIVE_URI, Perm.ADMIN),

  // Binary Module

  /** XQuery function. */
  _BIN_AND(BinAnd::new, "and(value1, value2)",
      params(BINARY_ZO, BINARY_ZO), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_BIN(BinBin::new, "bin(value)",
      params(STRING_ZO), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_COUNT_BITS_SET(BinCountBitsSet::new, "count-bits-set(value)",
      params(BINARY_ZO), INTEGER_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_DECODE_STRING(BinDecodeString::new, "decode-string(value, encoding?, offset?, size?)",
      params(BINARY_ZO, STRING_ZO, INTEGER_ZO, INTEGER_ZO), STRING_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_ENCODE_STRING(BinEncodeString::new, "encode-string(value, encoding?)",
      params(STRING_ZO, STRING_ZO), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_FIND(BinFind::new, "find(value, offset, search)",
      params(BINARY_ZO, INTEGER_O, BASE64_BINARY_O), INTEGER_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_FROM_BASE64URL(BinFromBase64url::new, "from-base64url(value)",
      params(STRING_ZO), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_FROM_OCTETS(BinFromOctets::new, "from-octets(values)",
      params(INTEGER_ZM), BASE64_BINARY_O, BIN_URI),
  /** XQuery function. */
  _BIN_HEX(BinHex::new, "hex(value)",
      params(STRING_ZO), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_INFER_ENCODING(BinInferEncoding::new, "infer-encoding(value, encoding?)",
      params(BINARY_O, STRING_ZO), Records.INFER_ENCODING.get().seqType(), BIN_URI),
  /** XQuery function. */
  _BIN_INSERT_BEFORE(BinInsertBefore::new, "insert-before(value, offset, extra)",
      params(BINARY_ZO, INTEGER_O, BINARY_ZO), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_IS_BIT_SET(BinIsBitSet::new, "is-bit-set(value, index)",
      params(BINARY_ZO, INTEGER_O), BOOLEAN_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_JOIN(BinJoin::new, "join(values)",
      params(BINARY_ZM), BASE64_BINARY_O, BIN_URI),
  /** XQuery function. */
  _BIN_LENGTH(BinLength::new, "length(value)",
      params(BINARY_O), INTEGER_O, BIN_URI),
  /** XQuery function. */
  _BIN_NOT(BinNot::new, "not(value)",
      params(BINARY_ZO), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_OCTAL(BinOctal::new, "octal(value)",
      params(STRING_ZO), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_OR(BinOr::new, "or(value1, value2)",
      params(BINARY_ZO, BINARY_ZO), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_PACK_DOUBLE(BinPackDouble::new, "pack-double(value, order?)",
      params(DOUBLE_O, STRING_ZO), BASE64_BINARY_O, BIN_URI),
  /** XQuery function. */
  _BIN_PACK_FLOAT(BinPackFloat::new, "pack-float(value, order?)",
      params(FLOAT_O, STRING_ZO), BASE64_BINARY_O, BIN_URI),
  /** XQuery function. */
  _BIN_PACK_INTEGER(BinPackInteger::new, "pack-integer(value, size, order?)",
      params(INTEGER_O, INTEGER_O, STRING_ZO), BASE64_BINARY_O, BIN_URI),
  /** XQuery function. */
  _BIN_PAD_LEFT(BinPadLeft::new, "pad-left(value, size, octet?)",
      params(BINARY_ZO, INTEGER_O, INTEGER_ZO), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_PAD_RIGHT(BinPadRight::new, "pad-right(value, size, octet?)",
      params(BINARY_ZO, INTEGER_O, INTEGER_ZO), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_PART(BinPart::new, "part(value, offset, size?)",
      params(BINARY_ZO, INTEGER_O, INTEGER_ZO), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_ROTATE(BinRotate::new, "rotate(value, by)",
      params(BINARY_ZO, INTEGER_O), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_SET_BITS(BinSetBits::new, "set-bits(value, indices, set)",
      params(BINARY_ZO, INTEGER_ZM, BOOLEAN_O), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_SHIFT(BinShift::new, "shift(value, by)",
      params(BINARY_ZO, INTEGER_O), BASE64_BINARY_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_TO_BASE64URL(BinToBase64url::new, "to-base64url(value)",
      params(BINARY_ZO), STRING_ZO, BIN_URI),
  /** XQuery function. */
  _BIN_TO_OCTETS(BinToOctets::new, "to-octets(value)",
      params(BINARY_O), INTEGER_ZM, BIN_URI),
  /** XQuery function. */
  _BIN_UNPACK_DOUBLE(BinUnpackDouble::new, "unpack-double(value, offset, order?)",
      params(BINARY_O, INTEGER_O, STRING_ZO), DOUBLE_O, BIN_URI),
  /** XQuery function. */
  _BIN_UNPACK_FLOAT(BinUnpackFloat::new, "unpack-float(value, offset, order?)",
      params(BINARY_O, INTEGER_O, STRING_ZO), FLOAT_O, BIN_URI),
  /** XQuery function. */
  _BIN_UNPACK_INTEGER(BinUnpackInteger::new, "unpack-integer(value, offset, size, order?)",
      params(BINARY_O, INTEGER_O, INTEGER_O, STRING_ZO), INTEGER_O, BIN_URI),
  /** XQuery function. */
  _BIN_UNPACK_UNSIGNED_INTEGER(BinUnpackUnsignedInteger::new,
      "unpack-unsigned-integer(value, offset, size, order?)",
      params(BINARY_O, INTEGER_O, INTEGER_O, STRING_ZO), INTEGER_O, BIN_URI),
  /** XQuery function. */
  _BIN_XOR(BinXor::new, "xor(value1, value2)",
      params(BINARY_ZO, BINARY_ZO), BASE64_BINARY_ZO, BIN_URI),

  // Bit Module

  /** XQuery function. */
  _BIT_AND(BitAnd::new, "and(value1, value2)",
      params(INTEGER_ZO, INTEGER_ZO), INTEGER_ZO, BIT_URI),
  /** XQuery function. */
  _BIT_COUNT(BitCount::new, "count(value)",
      params(INTEGER_ZO), INTEGER_ZO, BIT_URI),
  /** XQuery function. */
  _BIT_NOT(BitNot::new, "not(value)",
      params(INTEGER_ZO), INTEGER_ZO, BIT_URI),
  /** XQuery function. */
  _BIT_OR(BitOr::new, "or(value1, value2)",
      params(INTEGER_ZO, INTEGER_ZO), INTEGER_ZO, BIT_URI),
  /** XQuery function. */
  _BIT_ROTATE(BitRotate::new, "rotate(value, by, size)",
      params(INTEGER_ZO, INTEGER_O, INTEGER_O), INTEGER_ZO, BIT_URI),
  /** XQuery function. */
  _BIT_SHIFT(BitShift::new, "shift(value, by)",
      params(INTEGER_ZO, INTEGER_O), INTEGER_ZO, BIT_URI),
  /** XQuery function. */
  _BIT_SIGNED(BitSigned::new, "signed(value, size)",
      params(INTEGER_ZO, INTEGER_O), INTEGER_ZO, BIT_URI),
  /** XQuery function. */
  _BIT_TEST(BitTest::new, "test(value, index)",
      params(INTEGER_ZO, INTEGER_O), BOOLEAN_ZO, BIT_URI),
  /** XQuery function. */
  _BIT_UNSIGNED(BitUnsigned::new, "unsigned(value, size)",
      params(INTEGER_ZO, INTEGER_O), INTEGER_ZO, BIT_URI),
  /** XQuery function. */
  _BIT_XOR(BitXor::new, "xor(value1, value2)",
      params(INTEGER_ZO, INTEGER_ZO), INTEGER_ZO, BIT_URI),

  // Cache Module

  /** XQuery function. */
  _CACHE_CLEAR(CacheClear::new, "clear()",
      params(), EMPTY_SEQUENCE_Z, flag(NDT), CACHE_URI, Perm.ADMIN),
  /** XQuery function. */
  _CACHE_DELETE(CacheDelete::new, "delete(name?)",
      params(STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), CACHE_URI, Perm.ADMIN),
  /** XQuery function. */
  _CACHE_GET(CacheGet::new, "get(key, name?)",
      params(STRING_O, STRING_ZO), ITEM_ZM, flag(NDT), CACHE_URI, Perm.ADMIN),
  /** XQuery function. */
  _CACHE_GET_OR_PUT(CacheGetOrPut::new, "get-or-put(key, put, name?)",
      params(STRING_O, SUPPLIER_O, STRING_ZO), ITEM_ZM, flag(NDT), CACHE_URI, Perm.ADMIN),
  /** XQuery function. */
  _CACHE_INFO(CacheInfo::new, "info(name?)",
      params(STRING_ZO), Records.CACHE_INFO.get().seqType(), flag(NDT), CACHE_URI, Perm.ADMIN),
  /** XQuery function. */
  _CACHE_INIT(CacheInit::new, "init(options?, name?)",
      params(options(CacheOptions::new), STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), CACHE_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _CACHE_KEYS(CacheKeys::new, "keys(name?)",
      params(STRING_ZO), STRING_ZM, flag(NDT), CACHE_URI, Perm.ADMIN),
  /** XQuery function. */
  _CACHE_LIST(CacheList::new, "list()",
      params(), STRING_ZM, flag(NDT), CACHE_URI, Perm.ADMIN),
  /** XQuery function. */
  _CACHE_PUT(CachePut::new, "put(key, value, name?)",
      params(STRING_O, ITEM_ZM, STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), CACHE_URI, Perm.ADMIN),
  /** XQuery function. */
  _CACHE_REMOVE(CacheRemove::new, "remove(key, name?)",
      params(STRING_O, STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), CACHE_URI, Perm.ADMIN),
  /** XQuery function. */
  _CACHE_SIZE(CacheSize::new, "size(name?)",
      params(STRING_ZO), INTEGER_O, flag(NDT), CACHE_URI, Perm.ADMIN),

  // Client Module

  /** XQuery function. */
  _CLIENT_CLOSE(ClientClose::new, "close(id)",
      params(ANY_URI_O), EMPTY_SEQUENCE_Z, flag(NDT), CLIENT_URI, Perm.ADMIN),
  /** XQuery function. */
  _CLIENT_CONNECT(ClientConnect::new, "connect(host, port, username, password)",
      params(STRING_O, INTEGER_O, STRING_O, STRING_O),
      ANY_URI_O, flag(NDT), CLIENT_URI, Perm.ADMIN),
  /** XQuery function. */
  _CLIENT_EXECUTE(ClientExecute::new, "execute(id, command)",
      params(ANY_URI_O, STRING_O), STRING_O, flag(NDT), CLIENT_URI, Perm.ADMIN),
  /** XQuery function. */
  _CLIENT_INFO(ClientInfo::new, "info(id)",
      params(ANY_URI_O), STRING_O, flag(NDT), CLIENT_URI, Perm.ADMIN),
  /** XQuery function. */
  _CLIENT_QUERY(ClientQuery::new, "query(id, query, bindings?)",
      params(ANY_URI_O, STRING_O, MAP_ZO), ITEM_ZM, flag(NDT), CLIENT_URI, Perm.ADMIN),

  // Conversion Module

  /** XQuery function. */
  _CONVERT_BINARY_TO_BYTES(ConvertBinaryToBytes::new, "binary-to-bytes(value)",
      params(BINARY_O), BYTE_ZM, CONVERT_URI),
  /** XQuery function. */
  _CONVERT_BINARY_TO_INTEGERS(ConvertBinaryToIntegers::new, "binary-to-integers(value)",
      params(BINARY_O), INTEGER_ZM, CONVERT_URI),
  /** XQuery function. */
  _CONVERT_DATETIME_TO_INTEGER(ConvertDateTimeToInteger::new, "dateTime-to-integer(value)",
      params(DATE_TIME_O), INTEGER_O, CONVERT_URI),
  /** XQuery function. */
  _CONVERT_DECODE_KEY(ConvertDecodeKey::new, "decode-key(key, lax?)",
      params(STRING_O, BOOLEAN_ZO), STRING_O, CONVERT_URI),
  /** XQuery function. */
  _CONVERT_ENCODE_KEY(ConvertEncodeKey::new, "encode-key(key, lax?)",
      params(STRING_O, BOOLEAN_ZO), STRING_O, CONVERT_URI),
  /** XQuery function. */
  _CONVERT_INTEGER_FROM_BASE(ConvertIntegerFromBase::new, "integer-from-base(value, base)",
      params(STRING_O, INTEGER_O), INTEGER_O, CONVERT_URI),
  /** XQuery function. */
  _CONVERT_INTEGERS_TO_BASE64(ConvertIntegersToBase64::new, "integers-to-base64(input)",
      params(INTEGER_ZM), BASE64_BINARY_O, CONVERT_URI),
  /** XQuery function. */
  _CONVERT_INTEGERS_TO_HEX(ConvertIntegersToHex::new, "integers-to-hex(input)",
      params(INTEGER_ZM), HEX_BINARY_O, CONVERT_URI),
  /** XQuery function. */
  _CONVERT_INTEGER_TO_BASE(ConvertIntegerToBase::new, "integer-to-base(value, base)",
      params(INTEGER_O, INTEGER_O), STRING_O, CONVERT_URI),
  /** XQuery function. */
  _CONVERT_INTEGER_TO_DATETIME(ConvertIntegerToDateTime::new, "integer-to-dateTime(value)",
      params(INTEGER_O), DATE_TIME_STAMP_O, CONVERT_URI),

  // Cryptographic Module

  /** XQuery function. */
  _CRYPTO_DECRYPT(CryptoDecrypt::new, "decrypt(value, type, key, algorithm, options?)",
      params(STRING_OR_BINARY_O, STRING_O, STRING_OR_BINARY_OR_MAP_O,
      options(AlgorithmOptions::new), MAP_ZO),
      STRING_OR_BASE64_BINARY_O, CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_DERIVE(CryptoDerive::new, "derive(key, algorithm, length?)",
      params(STRING_OR_BINARY_OR_MAP_O, options(AlgorithmOptions::new), INTEGER_ZO),
      BASE64_BINARY_O, CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_ENCRYPT(CryptoEncrypt::new, "encrypt(value, type, key, algorithm)",
      params(STRING_OR_BINARY_O, STRING_O, STRING_OR_BINARY_OR_MAP_O,
      options(AlgorithmOptions::new)), BASE64_BINARY_O, flag(NDT), CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_EQUAL(CryptoEqual::new, "equal(value1, value2)",
      params(STRING_OR_BINARY_O, STRING_OR_BINARY_O), BOOLEAN_O, CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_EXPORT_KEY(CryptoExportKey::new, "export-key(key, format)",
      params(STRING_OR_BINARY_OR_MAP_O, CryptoExportKey.FORMAT_TYPE), ITEM_O, CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_GENERATE_KEY(CryptoGenerateKey::new, "generate-key(algorithm)",
      params(options(AlgorithmOptions::new)), MAP_O, flag(NDT), CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_GENERATE_SIGNATURE(CryptoGenerateSignature::new,
      "generate-signature(node, canonicalization, digest, signature, prefix, type, ext1?, ext2?)",
      params(XNODE_O, STRING_O, STRING_O, STRING_O, STRING_O, STRING_O, ITEM_ZO, XNODE_ZO),
      DOCUMENT_O, flag(CNS), CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_HASH_PASSWORD(CryptoHashPassword::new, "hash-password(password, options?)",
      params(STRING_O, options(PasswordOptions::new)), STRING_O, flag(NDT), CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_HMAC(CryptoHmac::new, "hmac(value, key, algorithm, encoding?)",
      params(STRING_OR_BINARY_O, STRING_OR_BINARY_O, STRING_O, STRING_ZO), STRING_O, CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_PBKDF2(CryptoPbkdf2::new, "pbkdf2(password, salt, iterations, length, algorithm?)",
      params(STRING_O, STRING_OR_BINARY_O, INTEGER_O, INTEGER_O, STRING_ZO), HEX_BINARY_O,
      CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_RANDOM_BYTES(CryptoRandomBytes::new, "random-bytes(length)",
      params(INTEGER_O), BASE64_BINARY_O, flag(NDT), CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_SIGN(CryptoSign::new, "sign(value, key, algorithm)",
      params(STRING_OR_BINARY_O, STRING_OR_BINARY_OR_MAP_O, options(AlgorithmOptions::new)),
      BASE64_BINARY_O, flag(NDT), CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_THUMBPRINT(CryptoThumbprint::new, "thumbprint(key)",
      params(STRING_OR_BINARY_OR_MAP_O), STRING_O, CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_VALIDATE_SIGNATURE(CryptoValidateSignature::new, "validate-signature(node)",
      params(XNODE_O), BOOLEAN_O, CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_VERIFY(CryptoVerify::new, "verify(value, signature, key, algorithm)",
      params(STRING_OR_BINARY_O, BINARY_O, STRING_OR_BINARY_OR_MAP_O,
      options(AlgorithmOptions::new)), BOOLEAN_O, CRYPTO_URI),
  /** XQuery function. */
  _CRYPTO_VERIFY_PASSWORD(CryptoVerifyPassword::new, "verify-password(password, hash)",
      params(STRING_O, STRING_O), BOOLEAN_O, CRYPTO_URI),

  // CSV Module

  /** XQuery function. */
  _CSV_DOC(CsvDoc::new, "doc(source, options?)",
      params(STRING_ZO, options(CsvParserOptions::new)), ITEM_ZO, flag(NDT), CSV_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _CSV_PARSE(CsvParse::new, "parse(value, options?)",
      params(STRING_OR_BINARY_ZO, options(CsvParserOptions::new)), ITEM_ZO, flag(CNS), CSV_URI),
  /** XQuery function. */
  _CSV_SERIALIZE(CsvSerialize::new, "serialize(input, options?)",
      params(ITEM_ZO, options(CsvOptions::new)), STRING_O, CSV_URI),

  // Database Module

  /** XQuery function. */
  _DB_ADD(DbAdd::new, "add(database, inputs, paths?, options?)",
      params(STRING_O, ITEM_ZM, DB_PATH_SPEC_ZM, options(DbOptions.Parsing::new)),
      EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_ALTER(DbAlter::new, "alter(database, newname)",
      params(STRING_O, STRING_O), EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_ALTER_BACKUP(DbAlterBackup::new, "alter-backup(name, newname)",
      params(STRING_O, STRING_O), EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_ATTRIBUTE(DbAttribute::new, "attribute(database, values, name?)",
      params(STRING_O, ITEM_ZM, STRING_ZO), ATTRIBUTE_ZM, flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_ATTRIBUTE_RANGE(DbAttributeRange::new, "attribute-range(database, min, max, name?)",
      params(STRING_O, ITEM_O, ITEM_O, STRING_ZO), ATTRIBUTE_ZM, flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_BACKUPS(DbBackups::new, "backups(database?)",
      params(STRING_ZO), NodeType.get(DbAccessFn.Q_BACKUP).seqType(Occ.ZERO_OR_MORE),
      flag(DYN, CNS), DB_URI, Perm.ADMIN),
  /** XQuery function. */
  _DB_CONTENT_TYPE(DbContentType::new, "content-type(database, path)",
      params(STRING_O, STRING_O), STRING_O, flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_COPY(DbCopy::new, "copy(database, newname)",
      params(STRING_O, STRING_O), EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_COUNTS(DbCounts::new, "counts(nodes, values, options?)",
      params(NODE_ZM, FuncType.get(ANY_ATOMIC_TYPE_ZM, NODE_O).seqType(),
      options(DbCounts.CountsOptions::new)),
      MapType.get(BasicType.ANY_ATOMIC_TYPE, INTEGER_O).seqType(), DB_URI),
  /** XQuery function. */
  _DB_CREATE(DbCreate::new, "create(database, inputs?, paths?, options?)",
      params(STRING_O, ITEM_ZM, DB_PATH_SPEC_ZM, options(DbOptions.Create::new)),
      EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_CREATE_BACKUP(DbCreateBackup::new, "create-backup(database?, options?)",
      params(STRING_ZO, options(CreateBackupOptions::new)), EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_DELETE(DbDelete::new, "delete(database, path)",
      params(STRING_O, STRING_O), EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_DIR(DbDir::new, "dir(database, path)",
      params(STRING_O, STRING_O),
      NodeType.get(DbAccessFn.Q_RESOURCE, DbAccessFn.Q_DIR).seqType(Occ.ZERO_OR_MORE),
      flag(DYN, CNS), DB_URI),
  /** XQuery function. */
  _DB_DROP(DbDrop::new, "drop(database)",
      params(ITEM_O), EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_DROP_BACKUP(DbDropBackup::new, "drop-backup(name?)",
      params(STRING_ZO), EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_EXISTS(DbExists::new, "exists(database, path?)",
      params(STRING_O, STRING_ZO), BOOLEAN_O, flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_EXPORT(DbExport::new, "export(database, path, options?)",
      params(STRING_O, STRING_O, options(SerializerOptions::xml)), EMPTY_SEQUENCE_Z, flag(NDT),
      DB_URI, Perm.ADMIN),
  /** XQuery function. */
  _DB_FLUSH(DbFlush::new, "flush(database)",
      params(ITEM_O), EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_GET(DbGet::new, "get(database, path?)",
      params(STRING_O, STRING_ZO), DOCUMENT_ZM, flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_GET_BINARY(DbGetBinary::new, "get-binary(database, path?)",
      params(STRING_O, STRING_ZO), ITEM_O, flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_GET_ID(DbGetId::new, "get-id(database, values)",
      params(STRING_O, INTEGER_ZM), XNODE_ZM, flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_GET_PRE(DbGetPre::new, "get-pre(database, values)",
      params(STRING_O, INTEGER_ZM), XNODE_ZM, flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_GET_VALUE(DbGetValue::new, "get-value(database, path?)",
      params(STRING_O, STRING_ZO), ITEM_ZM, flag(DYN, CNS), DB_URI),
  /** XQuery function. */
  _DB_INFO(DbInfo::new, "info(database)",
      params(STRING_O), NodeType.get(DbAccessFn.Q_DATABASE).seqType(), flag(DYN, CNS), DB_URI),
  /** XQuery function. */
  _DB_INSPECT(DbInspect::new, "inspect(database)",
      params(STRING_O), Records.INSPECTION_RESULT.get().seqType(), flag(NDT), DB_URI),
  /** XQuery function. */
  _DB_LIST(DbList::new, "list(database?, path?)",
      params(STRING_ZO, STRING_ZO), STRING_ZM, flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_LIST_DETAILS(DbListDetails::new, "list-details(database?, path?)",
      params(STRING_ZO, STRING_ZO),
      NodeType.get(DbAccessFn.Q_DATABASE, DbAccessFn.Q_RESOURCE).seqType(Occ.ZERO_OR_MORE),
      flag(DYN, CNS), DB_URI),
  /** XQuery function. */
  _DB_NAME(DbName::new, "name(node)",
      params(XNODE_O), STRING_O, DB_URI),
  /** XQuery function. */
  _DB_NODE_ID(DbNodeId::new, "node-id(nodes)",
      params(XNODE_ZM), INTEGER_ZM, DB_URI),
  /** XQuery function. */
  _DB_NODE_PRE(DbNodePre::new, "node-pre(nodes)",
      params(XNODE_ZM), INTEGER_ZM, DB_URI),
  /** XQuery function. */
  _DB_OPTIMIZE(DbOptimize::new, "optimize(database, all?, options?)",
      params(STRING_O, BOOLEAN_ZO, options(DbOptions.Indexing::new)), EMPTY_SEQUENCE_Z,
      flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_OPTION(DbOption::new, "option(key)",
      params(STRING_O), ITEM_O, flag(NDT), DB_URI),
  /** XQuery function. */
  _DB_OPTION_MAP(DbOptionMap::new, "option-map()",
      params(), STRING_ITEM_SEQ_MAP.seqType(), flag(NDT), DB_URI),
  /** XQuery function. */
  _DB_PATH(DbPath::new, "path(node)",
      params(XNODE_O), STRING_O, DB_URI),
  /** XQuery function. */
  _DB_PROPERTY(DbProperty::new, "property(database, key)",
      params(STRING_O, STRING_O), ANY_ATOMIC_TYPE_O, flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_PROPERTY_MAP(DbPropertyMap::new, "property-map(database)",
      params(STRING_O), STRING_ITEM_SEQ_MAP.seqType(), flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_PUT(DbPut::new, "put(database, input, path, options?)",
      params(STRING_O, ChoiceItemType.get(NodeType.XNODE, STRING_OR_BINARY).seqType(), STRING_O,
      options(DbOptions.Put::new)), EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_PUT_BINARY(DbPutBinary::new, "put-binary(database, input, path, options?)",
      params(STRING_O, STRING_OR_BINARY_O, STRING_O, options(DbOptions.Replace::new)),
      EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_PUT_VALUE(DbPutValue::new, "put-value(database, input, path, options?)",
      params(STRING_O, ITEM_ZM, STRING_O, options(DbOptions.Replace::new)), EMPTY_SEQUENCE_Z,
      flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_RENAME(DbRename::new, "rename(database, source, target)",
      params(STRING_O, STRING_O, STRING_O), EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_RESTORE(DbRestore::new, "restore(name?)",
      params(STRING_ZO), EMPTY_SEQUENCE_Z, flag(UPD), DB_URI),
  /** XQuery function. */
  _DB_SYSTEM(DbSystem::new, "system()",
      params(), NodeType.get(DbAccessFn.Q_SYSTEM).seqType(), flag(CNS), DB_URI),
  /** XQuery function. */
  _DB_TEXT(DbText::new, "text(database, values)",
      params(STRING_O, ITEM_ZM), TEXT_ZM, flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_TEXT_RANGE(DbTextRange::new, "text-range(database, min, max)",
      params(STRING_O, ITEM_O, ITEM_O), TEXT_ZM, flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_TOKEN(DbToken::new, "token(database, tokens, name?)",
      params(STRING_O, ITEM_ZM, STRING_ZO), ATTRIBUTE_ZM, flag(DYN), DB_URI),
  /** XQuery function. */
  _DB_TYPE(DbType::new, "type(database, path)",
      params(STRING_O, STRING_O), DB_RESOURCE_TYPE.seqType(), flag(DYN), DB_URI),

  // Fetch Module

  /** XQuery function. */
  _FETCH_BINARY(FetchBinary::new, "binary(source)",
      params(STRING_O), BASE64_BINARY_O, flag(NDT), FETCH_URI, Perm.ADMIN),
  /** XQuery function. */
  _FETCH_BINARY_DOC(FetchBinaryDoc::new, "binary-doc(source, options?)",
      params(BINARY_O, options(DbOptions.Parsing::new)), DOCUMENT_O, flag(NDT), FETCH_URI),
  /** XQuery function. */
  _FETCH_CONTENT_TYPE(FetchContentType::new, "content-type(source)",
      params(STRING_O), STRING_O, flag(NDT), FETCH_URI, Perm.ADMIN),
  /** XQuery function. */
  _FETCH_DOC(FetchDoc::new, "doc(source, options?)",
      params(STRING_O, options(DbOptions.Parsing::new)), DOCUMENT_O, flag(NDT), FETCH_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _FETCH_TEXT(FetchText::new, "text(source, encoding?, fallback?)",
      params(STRING_O, STRING_ZO, BOOLEAN_ZO), STRING_O, flag(NDT), FETCH_URI, Perm.ADMIN),

  // File Module

  /** XQuery function. */
  _FILE_APPEND(FileAppend::new, "append(file, input, options?)",
      params(STRING_O, ITEM_ZM, options(SerializerOptions::xml)), EMPTY_SEQUENCE_Z, flag(NDT),
      FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_APPEND_BINARY(FileAppendBinary::new, "append-binary(file, value)",
      params(STRING_O, BINARY_O), EMPTY_SEQUENCE_Z, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_APPEND_TEXT(FileAppendText::new, "append-text(file, value, encoding?)",
      params(STRING_O, STRING_O, STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_APPEND_TEXT_LINES(FileAppendTextLines::new, "append-text-lines(file, lines, encoding?)",
      params(STRING_O, STRING_ZM, STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_BASE_DIR(FileBaseDir::new, "base-dir()",
      params(), STRING_ZO, flag(), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_CHILDREN(FileChildren::new, "children(dir)",
      params(STRING_O), STRING_ZM, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_COPY(FileCopy::new, "copy(source, target)",
      params(STRING_O, STRING_O), EMPTY_SEQUENCE_Z, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_CREATE_DIR(FileCreateDir::new, "create-dir(dir)",
      params(STRING_O), EMPTY_SEQUENCE_Z, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_CREATE_TEMP_DIR(FileCreateTempDir::new, "create-temp-dir(prefix?, suffix?, dir?)",
      params(STRING_ZO, STRING_ZO, STRING_ZO), STRING_O, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_CREATE_TEMP_FILE(FileCreateTempFile::new, "create-temp-file(prefix?, suffix?, dir?)",
      params(STRING_ZO, STRING_ZO, STRING_ZO), STRING_O, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_CURRENT_DIR(FileCurrentDir::new, "current-dir()",
      params(), STRING_O, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_DELETE(FileDelete::new, "delete(path, recursive?)",
      params(STRING_O, BOOLEAN_ZO), EMPTY_SEQUENCE_Z, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_DESCENDANTS(FileDescendants::new, "descendants(dir, options?)",
      params(STRING_O, options(FileDescendants.DescendantsOptions::new)), STRING_ZM,
      flag(NDT, HOF), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_DIR_SEPARATOR(FileDirSeparator::new, "dir-separator()",
      params(), STRING_O, FILE_URI),
  /** XQuery function. */
  _FILE_EXISTS(FileExists::new, "exists(path)",
      params(STRING_O), BOOLEAN_O, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_IS_ABSOLUTE(FileIsAbsolute::new, "is-absolute(path)",
      params(STRING_O), BOOLEAN_O, FILE_URI),
  /** XQuery function. */
  _FILE_IS_DIR(FileIsDir::new, "is-dir(path)",
      params(STRING_O), BOOLEAN_O, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_IS_FILE(FileIsFile::new, "is-file(path)",
      params(STRING_O), BOOLEAN_O, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_LAST_MODIFIED(FileLastModified::new, "last-modified(path)",
      params(STRING_O), DATE_TIME_STAMP_O, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_LINE_SEPARATOR(FileLineSeparator::new, "line-separator()",
      params(), STRING_O, FILE_URI),
  /** XQuery function. */
  _FILE_LIST(FileList::new, "list(dir, recursive?, pattern?)",
      params(STRING_O, BOOLEAN_ZO, STRING_ZO), STRING_ZM, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_LIST_ROOTS(FileListRoots::new, "list-roots()",
      params(), STRING_ZM, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_MOVE(FileMove::new, "move(source, target)",
      params(STRING_O, STRING_O), EMPTY_SEQUENCE_Z, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_NAME(FileName::new, "name(path)",
      params(STRING_O), STRING_O, FILE_URI),
  /** XQuery function. */
  _FILE_PARENT(FileParent::new, "parent(path)",
      params(STRING_O), STRING_ZO, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_PATH_SEPARATOR(FilePathSeparator::new, "path-separator()",
      params(), STRING_O, FILE_URI),
  /** XQuery function. */
  _FILE_PATH_TO_NATIVE(FilePathToNative::new, "path-to-native(path)",
      params(STRING_O), STRING_O, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_PATH_TO_URI(FilePathToUri::new, "path-to-uri(path)",
      params(STRING_O), ANY_URI_O, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_READ_BINARY(FileReadBinary::new, "read-binary(file, offset?, length?)",
      params(STRING_O, INTEGER_ZO, INTEGER_ZO), BASE64_BINARY_O, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_READ_TEXT(FileReadText::new, "read-text(file, options?, ~fallback?)",
      params(STRING_O, options(ReadTextOptions::new), BOOLEAN_ZO), STRING_O, flag(NDT),
      FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_READ_TEXT_LINES(FileReadTextLines::new,
      "read-text-lines(file, options?, ~fallback?, ~offset?, ~length?)",
      params(STRING_O, options(ReadTextOptions::new), BOOLEAN_ZO, INTEGER_ZO, INTEGER_ZO),
      STRING_ZM, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_RESOLVE_PATH(FileResolvePath::new, "resolve-path(path, base?)",
      params(STRING_O, STRING_ZO), STRING_O, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_SIZE(FileSize::new, "size(path, recursive?)",
      params(STRING_O, BOOLEAN_ZO), INTEGER_O, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_TEMP_DIR(FileTempDir::new, "temp-dir()",
      params(), STRING_O, flag(), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_WRITE(FileWrite::new, "write(file, input, options?)",
      params(STRING_O, ITEM_ZM, options(SerializerOptions::xml)), EMPTY_SEQUENCE_Z, flag(NDT),
      FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_WRITE_BINARY(FileWriteBinary::new, "write-binary(file, value, offset?)",
      params(STRING_O, BINARY_O, INTEGER_ZO), EMPTY_SEQUENCE_Z, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_WRITE_TEXT(FileWriteText::new, "write-text(file, value, encoding?)",
      params(STRING_O, STRING_O, STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), FILE_URI, Perm.ADMIN),
  /** XQuery function. */
  _FILE_WRITE_TEXT_LINES(FileWriteTextLines::new, "write-text-lines(file, lines, encoding?)",
      params(STRING_O, STRING_ZM, STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), FILE_URI, Perm.ADMIN),

  // Fulltext Module

  /** XQuery function. */
  _FT_CONTAINS(FtContains::new, "contains(input, terms, options?)",
      params(ITEM_ZM, ITEM_ZM, options(FtContainsOptions::new)), BOOLEAN_O, flag(DYN), FT_URI),
  /** XQuery function. */
  _FT_COUNT(FtCount::new, "count(nodes)",
      params(XNODE_ZM), INTEGER_O, FT_URI),
  /** XQuery function. */
  _FT_EXTRACT(FtExtract::new, "extract(nodes, name?, length?)",
      params(XNODE_ZM, STRING_ZO, INTEGER_ZO), XNODE_ZM, flag(CNS), FT_URI),
  /** XQuery function. */
  _FT_LANGUAGES(FtLanguages::new, "languages()",
      params(), Records.LANGUAGE.get().seqType(Occ.ZERO_OR_MORE), FT_URI),
  /** XQuery function. */
  _FT_MARK(FtMark::new, "mark(nodes, name?)",
      params(XNODE_ZM, STRING_ZO), XNODE_ZM, flag(CNS), FT_URI),
  /** XQuery function. */
  _FT_NORMALIZE(FtNormalize::new, "normalize(value, options?)",
      params(STRING_ZO, options(FtLexerOptions::new)), STRING_O, FT_URI),
  /** XQuery function. */
  _FT_SCORE(FtScore::new, "score(input)",
      params(ITEM_ZM), DOUBLE_ZM, FT_URI),
  /** XQuery function. */
  _FT_SEARCH(FtSearch::new, "search(database, terms, options?)",
      params(STRING_O, ITEM_ZM, options(FtIndexOptions::new)), XNODE_ZM, flag(DYN), FT_URI),
  /** XQuery function. */
  _FT_THESAURUS(FtThesaurus::new, "thesaurus(node, term, options?)",
      params(XNODE_O, STRING_O, options(FtThesaurusOptions::new)), STRING_ZM, flag(NDT), FT_URI),
  /** XQuery function. */
  _FT_TOKENIZE(FtTokenize::new, "tokenize(value, options?)",
      params(STRING_ZO, options(FtLexerOptions::new)), STRING_ZM, FT_URI),
  /** XQuery function. */
  _FT_TOKENS(FtTokens::new, "tokens(database, prefix?, options?)",
      params(STRING_O, STRING_ZO, options(FtFuzzyOptions::new)),
      NodeType.get(IndexFn.Q_ENTRY).seqType(Occ.ZERO_OR_MORE), flag(DYN, CNS), FT_URI),

  // HTML Module

  /** XQuery function. */
  _HTML_DOC(HtmlDoc::new, "doc(source, options?)",
      params(STRING_ZO, options(HtmlOptions::new)), DOCUMENT_ZO, flag(NDT), HTML_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _HTML_PARSE(HtmlParse::new, "parse(value, options?)",
      params(STRING_OR_BINARY_ZO, options(HtmlOptions::new)), DOCUMENT_ZO, flag(CNS), HTML_URI),
  /** XQuery function. */
  _HTML_PARSER(HtmlParser::new, "parser()",
      params(), STRING_O, HTML_URI),

  // HTTP Module

  /** XQuery function. */
  _HTTP_DELETE(HttpDelete::new, "delete(href, options?)",
      params(STRING_O, options(RequestOptions::new)), Records.HTTP_RESPONSE.get().seqType(),
      flag(NDT), HTTP_URI, Perm.ADMIN),
  /** XQuery function. */
  _HTTP_GET(HttpGet::new, "get(href, options?)",
      params(STRING_O, options(RequestOptions::new)), Records.HTTP_RESPONSE.get().seqType(),
      flag(NDT), HTTP_URI, Perm.ADMIN),
  /** XQuery function. */
  _HTTP_HEAD(HttpHead::new, "head(href, options?)",
      params(STRING_O, options(RequestOptions::new)), Records.HTTP_RESPONSE.get().seqType(),
      flag(NDT), HTTP_URI, Perm.ADMIN),
  /** XQuery function. */
  _HTTP_OPTIONS(HttpOptions::new, "options(href, options?)",
      params(STRING_O, options(RequestOptions::new)), Records.HTTP_RESPONSE.get().seqType(),
      flag(NDT), HTTP_URI, Perm.ADMIN),
  /** XQuery function. */
  _HTTP_PATCH(HttpPatch::new, "patch(href, body?, options?)",
      params(STRING_O, ITEM_ZM, options(RequestOptions::new)),
      Records.HTTP_RESPONSE.get().seqType(), flag(NDT), HTTP_URI, Perm.ADMIN),
  /** XQuery function. */
  _HTTP_POST(HttpPost::new, "post(href, body?, options?)",
      params(STRING_O, ITEM_ZM, options(RequestOptions::new)),
      Records.HTTP_RESPONSE.get().seqType(), flag(NDT), HTTP_URI, Perm.ADMIN),
  /** XQuery function. */
  _HTTP_PUT(HttpPut::new, "put(href, body?, options?)",
      params(STRING_O, ITEM_ZM, options(RequestOptions::new)),
      Records.HTTP_RESPONSE.get().seqType(), flag(NDT), HTTP_URI, Perm.ADMIN),
  /** XQuery function. */
  _HTTP_QUERY(HttpQuery::new, "query(href, body?, options?)",
      params(STRING_O, ITEM_ZM, options(RequestOptions::new)),
      Records.HTTP_RESPONSE.get().seqType(), flag(NDT), HTTP_URI, Perm.ADMIN),
  /** XQuery function. */
  _HTTP_SEND(HttpSend::new, "send(href, method, body?, options?)",
      params(STRING_O, STRING_O, ITEM_ZM, options(RequestOptions::new)),
      Records.HTTP_RESPONSE.get().seqType(),
      flag(NDT), HTTP_URI, Perm.ADMIN),
  /** XQuery function. */
  _HTTP_SEND_REQUEST(HttpSendRequest::new, "send-request(request, href?, bodies?)",
      params(XNODE_ZO, STRING_ZO, ITEM_ZM), ITEM_OM, flag(NDT), HTTP_URI, Perm.ADMIN),

  // Index Module

  /** XQuery function. */
  _INDEX_ATTRIBUTE_NAMES(IndexAttributeNames::new, "attribute-names(database)",
      params(STRING_O), NodeType.get(IndexFn.Q_ENTRY).seqType(Occ.ZERO_OR_MORE), flag(DYN, CNS),
      INDEX_URI),
  /** XQuery function. */
  _INDEX_ATTRIBUTES(IndexAttributes::new, "attributes(database, prefix?, ascending?)",
      params(STRING_O, STRING_ZO, BOOLEAN_ZO),
      NodeType.get(IndexFn.Q_ENTRY).seqType(Occ.ZERO_OR_MORE), flag(DYN, CNS), INDEX_URI),
  /** XQuery function. */
  _INDEX_ELEMENT_NAMES(IndexElementNames::new, "element-names(database)",
      params(STRING_O), NodeType.get(IndexFn.Q_ENTRY).seqType(Occ.ZERO_OR_MORE), flag(DYN, CNS),
      INDEX_URI),
  /** XQuery function. */
  _INDEX_FACETS(IndexFacets::new, "facets(database, type?)",
      params(STRING_O, STRING_ZO), DOCUMENT_O, flag(DYN, CNS), INDEX_URI),
  /** XQuery function. */
  _INDEX_TEXTS(IndexTexts::new, "texts(database, prefix?, ascending?)",
      params(STRING_O, STRING_ZO, BOOLEAN_ZO),
      NodeType.get(IndexFn.Q_ENTRY).seqType(Occ.ZERO_OR_MORE), flag(DYN, CNS), INDEX_URI),
  /** XQuery function. */
  _INDEX_TOKENS(IndexTokens::new, "tokens(database)",
      params(STRING_O), NodeType.get(IndexFn.Q_ENTRY).seqType(Occ.ZERO_OR_MORE), flag(DYN, CNS),
      INDEX_URI),

  // Inspection Module

  /** XQuery function. */
  _INSPECT_CODE(InspectCode::new, "code(source)",
      params(STRING_O), NodeType.get(InspectModule.Q_MODULE).seqType(), flag(NDT), INSPECT_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _INSPECT_CONTEXT(InspectContext::new, "context()",
      params(), NodeType.get(InspectContext.Q_CONTEXT).seqType(), flag(NDT), INSPECT_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _INSPECT_FUNCTION(InspectFunction::new, "function(function)",
      params(FUNCTION_O), NodeType.get(InspectFunction.Q_FUNCTION).seqType(), flag(NDT),
      INSPECT_URI),
  /** XQuery function. */
  _INSPECT_FUNCTIONS(InspectFunctions::new, "functions(source?)",
      params(STRING_ZO), FUNCTION_ZM, flag(POS, CTX, CNS, NDT, HOF), INSPECT_URI),
  /** XQuery function. */
  _INSPECT_MODULE(InspectModule::new, "module(source)",
      params(STRING_O), NodeType.get(InspectModule.Q_MODULE).seqType(), flag(NDT), INSPECT_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _INSPECT_STATIC_CONTEXT(InspectStaticContext::new, "static-context(function, key)",
      params(FUNCTION_ZO, STRING_O), ITEM_ZM, INSPECT_URI),
  /** XQuery function. */
  _INSPECT_TYPE(InspectType::new, "type(input, options?)",
      params(ITEM_ZM, options(InspectType.InspectOptions::new)), STRING_O, INSPECT_URI),
  /** XQuery function. */
  _INSPECT_XQDOC(InspectXqdoc::new, "xqdoc(source)",
      params(STRING_O), NodeType.get(InspectXqdoc.Q_XQDOC).seqType(), flag(NDT), INSPECT_URI,
      Perm.ADMIN),

  // Jobs Module

  /** XQuery function. */
  _JOB_BINDINGS(JobBindings::new, "bindings(id)",
      params(STRING_O), STRING_ITEM_SEQ_MAP.seqType(), flag(NDT), JOB_URI, Perm.ADMIN),
  /** XQuery function. */
  _JOB_CURRENT(JobCurrent::new, "current()",
      params(), STRING_O, flag(NDT), JOB_URI),
  /** XQuery function. */
  _JOB_EVAL(JobEval::new, "eval(query, bindings?, options?)",
      params(QUERY_SPEC_O, MAP_OR_ARRAY_ZO, options(JobEval.EvalOptions::new)), STRING_O,
      flag(NDT), JOB_URI, Perm.ADMIN),
  /** XQuery function. */
  _JOB_EXECUTE(JobExecute::new, "execute(query, bindings?)",
      params(QUERY_SPEC_O, MAP_OR_ARRAY_ZO), ITEM_ZM, flag(NDT), JOB_URI, Perm.ADMIN),
  /** XQuery function. */
  _JOB_FINISHED(JobFinished::new, "finished(id)",
      params(STRING_O), BOOLEAN_O, flag(NDT), JOB_URI, Perm.ADMIN),
  /** XQuery function. */
  _JOB_INFO(JobInfo::new, "info(id)",
      params(STRING_O), STRING_ITEM_MAP.seqType(Occ.ZERO_OR_ONE), flag(NDT), JOB_URI, Perm.ADMIN),
  /** XQuery function. */
  _JOB_LIST(JobList::new, "list()",
      params(), STRING_ZM, flag(NDT), JOB_URI, Perm.ADMIN),
  /** XQuery function. */
  _JOB_LIST_DETAILS(JobListDetails::new, "list-details(id?)",
      params(STRING_ZO), NodeType.get(JobsText.Q_JOB).seqType(Occ.ZERO_OR_MORE), flag(NDT), JOB_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _JOB_NEXT(JobNext::new, "next(cron, count?)",
      params(STRING_O, INTEGER_ZO), DATE_TIME_ZM, flag(NDT), JOB_URI),
  /** XQuery function. */
  _JOB_REMOVE(JobRemove::new, "remove(id, options?)",
      params(STRING_O, options(JobRemove.RemoveOptions::new)), EMPTY_SEQUENCE_Z, flag(NDT),
      JOB_URI, Perm.ADMIN),
  /** XQuery function. */
  _JOB_RESULT(JobResult::new, "result(id, options?)",
      params(STRING_O, options(JobResult.ResultOptions::new)), ITEM_ZM, flag(NDT), JOB_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _JOB_SERVICES(JobServices::new, "services()",
      params(), NodeType.get(JobsText.Q_JOB).seqType(Occ.ZERO_OR_MORE), flag(NDT), JOB_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _JOB_WAIT(JobWait::new, "wait(id)",
      params(STRING_O), EMPTY_SEQUENCE_Z, flag(NDT), JOB_URI, Perm.ADMIN),

  // JSON Module

  /** XQuery function. */
  _JSON_DOC(JsonDoc::new, "doc(source, options?)",
      params(STRING_O, options(JsonParserOptions::new)), ITEM_ZM, flag(NDT), JSON_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _JSON_PARSE(JsonParse::new, "parse(value, options?)",
      params(STRING_OR_BINARY_ZO, options(JsonParserOptions::new)), ITEM_ZM, flag(CNS),
      JSON_URI),
  /** XQuery function. */
  _JSON_SERIALIZE(JsonSerialize::new, "serialize(input, options?)",
      params(ITEM_ZO, options(JsonSerialOptions::new)), STRING_O, JSON_URI),

  // Lazy Module

  /** XQuery function. */
  _LAZY_CACHE(LazyCache::new, "cache(input, lazy?)",
      params(ITEM_ZM, BOOLEAN_ZO), ITEM_ZM, LAZY_URI),
  /** XQuery function. */
  _LAZY_IS_CACHED(LazyIsCached::new, "is-cached(value)",
      params(ITEM_O), BOOLEAN_O, LAZY_URI),
  /** XQuery function. */
  _LAZY_IS_LAZY(LazyIsLazy::new, "is-lazy(value)",
      params(ITEM_O), BOOLEAN_O, LAZY_URI),

  // Process Module

  /** XQuery function. */
  _PROC_EXECUTE(ProcExecute::new, "execute(command, arguments?, options?)",
      params(STRING_O, STRING_ZM, options(ProcOptions::new)),
      NodeType.get(ProcExecute.Q_RESULT).seqType(), flag(NDT), PROC_URI, Perm.ADMIN),
  /** XQuery function. */
  _PROC_FORK(ProcFork::new, "fork(command, arguments?, options?)",
      params(STRING_O, STRING_ZM, options(ProcOptions::new)),
      EMPTY_SEQUENCE_Z, flag(NDT), PROC_URI, Perm.ADMIN),
  /** XQuery function. */
  _PROC_PROPERTY(ProcProperty::new, "property(name)",
      params(STRING_O), STRING_ZO, flag(NDT), PROC_URI, Perm.ADMIN),
  /** XQuery function. */
  _PROC_PROPERTY_MAP(ProcPropertyMap::new, "property-map()",
      params(), STRING_STRING_MAP_O, flag(NDT), PROC_URI, Perm.ADMIN),
  /** XQuery function. */
  _PROC_PROPERTY_NAMES(ProcPropertyNames::new, "property-names()",
      params(), STRING_ZM, flag(NDT), PROC_URI, Perm.ADMIN),
  /** XQuery function. */
  _PROC_SYSTEM(ProcSystem::new, "system(command, arguments?, options?)",
      params(STRING_O, STRING_ZM, options(ProcOptions::new)),
      ChoiceItemType.get(BasicType.STRING, BasicType.BASE64_BINARY).seqType(), flag(NDT), PROC_URI,
      Perm.ADMIN),

  // Profiling Module

  /** XQuery function. */
  _PROF_CURRENT_MS(ProfCurrentMs::new, "current-ms()",
      params(), INTEGER_O, flag(NDT), PROF_URI),
  /** XQuery function. */
  _PROF_CURRENT_NS(ProfCurrentNs::new, "current-ns()",
      params(), INTEGER_O, flag(NDT), PROF_URI),
  /** XQuery function. */
  _PROF_GC(ProfGc::new, "gc(count?)",
      params(INTEGER_ZO), EMPTY_SEQUENCE_Z, flag(NDT), PROF_URI),
  /** XQuery function. */
  _PROF_HUMAN(ProfHuman::new, "human(value)",
      params(ANY_ATOMIC_TYPE_O), STRING_O, PROF_URI),
  /** XQuery function. */
  _PROF_MEMORY(ProfMemory::new, "memory(input, label?, aggregate?)",
      params(ITEM_ZM, STRING_ZO, BOOLEAN_ZO), ITEM_ZM, flag(NDT), PROF_URI),
  /** XQuery function. */
  _PROF_RUNTIME(ProfRuntime::new, "runtime(option?)",
      params(EnumType.get("used", "total", "max", "processors").seqType(Occ.ZERO_OR_ONE)), ITEM_O,
      flag(NDT), PROF_URI),
  /** XQuery function. */
  _PROF_SHRINK(ProfShrink::new, "shrink(input)",
      params(ITEM_ZM), ITEM_ZM, PROF_URI),
  /** XQuery function. */
  _PROF_SLEEP(ProfSleep::new, "sleep(ms)",
      params(INTEGER_O), EMPTY_SEQUENCE_Z, flag(NDT), PROF_URI),
  /** XQuery function. */
  _PROF_TIME(ProfTime::new, "time(input, label?, aggregate?)",
      params(ITEM_ZM, STRING_ZO, BOOLEAN_ZO), ITEM_ZM, flag(NDT), PROF_URI),
  /** XQuery function. */
  _PROF_TRACK(ProfTrack::new, "track(input, options?)",
      params(ITEM_ZM, options(ProfTrack.TrackOptions::new)), Records.PROF_TRACK.get().seqType(),
      flag(NDT), PROF_URI),
  /** XQuery function. */
  _PROF_TYPE(ProfType::new, "type(input, label?)",
      params(ITEM_ZM, STRING_ZO), ITEM_ZM, flag(NDT), PROF_URI),
  /** XQuery function. */
  _PROF_VARIABLES(ProfVariables::new, "variables(bindings?, label?)",
      params(MAP_ZM, STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), PROF_URI),

  // Random Module

  /** XQuery function. */
  _RANDOM_DOUBLE(RandomDouble::new, "double()",
      params(), DOUBLE_O, flag(NDT), RANDOM_URI),
  /** XQuery function. */
  _RANDOM_GAUSSIAN(RandomGaussian::new, "gaussian(count)",
      params(INTEGER_O), DOUBLE_ZM, flag(NDT), RANDOM_URI),
  /** XQuery function. */
  _RANDOM_INTEGER(RandomInteger::new, "integer(max?)",
      params(INTEGER_ZO), INTEGER_O, flag(NDT), RANDOM_URI),
  /** XQuery function. */
  _RANDOM_SEEDED_DOUBLE(RandomSeededDouble::new, "seeded-double(seed, count)",
      params(INTEGER_O, INTEGER_O), DOUBLE_ZM, RANDOM_URI),
  /** XQuery function. */
  _RANDOM_SEEDED_INTEGER(RandomSeededInteger::new, "seeded-integer(seed, count, max?)",
      params(INTEGER_O, INTEGER_O, INTEGER_ZO), INTEGER_ZM, RANDOM_URI),
  /** XQuery function. */
  _RANDOM_SEEDED_PERMUTATION(RandomSeededPermutation::new, "seeded-permutation(seed, input)",
      params(INTEGER_O, ITEM_ZM), ITEM_ZM, RANDOM_URI),
  /** XQuery function. */
  _RANDOM_UUID(RandomUuid::new, "uuid()",
      params(), STRING_O, flag(NDT), RANDOM_URI),

  // Repository Module

  /** XQuery function. */
  _REPO_DELETE(RepoDelete::new, "delete(package)",
      params(STRING_O), EMPTY_SEQUENCE_Z, flag(NDT), REPO_URI, Perm.ADMIN),
  /** XQuery function. */
  _REPO_INSTALL(RepoInstall::new, "install(source)",
      params(STRING_O), EMPTY_SEQUENCE_Z, flag(NDT), REPO_URI, Perm.ADMIN),
  /** XQuery function. */
  _REPO_LIST(RepoList::new, "list()",
      params(), NodeType.get(RepoFn.Q_PACKAGE).seqType(Occ.ZERO_OR_MORE), flag(NDT), REPO_URI,
      Perm.ADMIN),

  // SQL Module

  /** XQuery function. */
  _SQL_CLOSE(SqlClose::new, "close(id)",
      params(ANY_URI_O), EMPTY_SEQUENCE_Z, flag(NDT), SQL_URI, Perm.ADMIN),
  /** XQuery function. */
  _SQL_COMMIT(SqlCommit::new, "commit(id)",
      params(ANY_URI_O), EMPTY_SEQUENCE_Z, flag(NDT), SQL_URI, Perm.ADMIN),
  /** XQuery function. */
  _SQL_CONNECT(SqlConnect::new, "connect(url, username?, password?, options?)",
      params(STRING_O, STRING_ZO, STRING_ZO, MAP_ZO), ANY_URI_O, flag(NDT), SQL_URI, Perm.ADMIN),
  /** XQuery function. */
  _SQL_EXECUTE(SqlExecute::new, "execute(id, statement, options?)",
      params(ANY_URI_O, STRING_O, options(StatementOptions::new)), ITEM_ZM, flag(NDT), SQL_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _SQL_EXECUTE_BATCH(SqlExecuteBatch::new, "execute-batch(id, params?, options?)",
      params(ANY_URI_O, ITEM_ZM, options(StatementOptions::new)), INTEGER_ZM, flag(NDT), SQL_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _SQL_EXECUTE_PREPARED(SqlExecutePrepared::new, "execute-prepared(id, params?, options?)",
      params(ANY_URI_O, ITEM_ZO, options(StatementOptions::new)), ITEM_ZM, flag(NDT), SQL_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _SQL_INIT(SqlInit::new, "init(class)",
      params(STRING_O), EMPTY_SEQUENCE_Z, flag(NDT), SQL_URI, Perm.ADMIN),
  /** XQuery function. */
  _SQL_PREPARE(SqlPrepare::new, "prepare(id, statement, options?)",
      params(ANY_URI_O, STRING_O, options(StatementOptions::new)), ANY_URI_O, flag(NDT), SQL_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _SQL_ROLLBACK(SqlRollback::new, "rollback(id)",
      params(ANY_URI_O), EMPTY_SEQUENCE_Z, flag(NDT), SQL_URI, Perm.ADMIN),

  // Store Module

  /** XQuery function. */
  _STORE_CLEAR(StoreClear::new, "clear()",
      params(), EMPTY_SEQUENCE_Z, flag(NDT), STORE_URI, Perm.ADMIN),
  /** XQuery function. */
  _STORE_CLOSE(StoreClose::new, "close(name?)",
      params(STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), STORE_URI, Perm.ADMIN),
  /** XQuery function. */
  _STORE_DELETE(StoreDelete::new, "delete(name?)",
      params(STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), STORE_URI, Perm.ADMIN),
  /** XQuery function. */
  _STORE_GET(StoreGet::new, "get(key, name?)",
      params(STRING_O, STRING_ZO), ITEM_ZM, flag(NDT), STORE_URI, Perm.ADMIN),
  /** XQuery function. */
  _STORE_GET_OR_PUT(StoreGetOrPut::new, "get-or-put(key, put, name?)",
      params(STRING_O, SUPPLIER_O, STRING_ZO), ITEM_ZM, flag(NDT), STORE_URI, Perm.ADMIN),
  /** XQuery function. */
  _STORE_INFO(StoreInfo::new, "info(name?)",
      params(STRING_ZO), Records.STORE_INFO.get().seqType(), flag(NDT), STORE_URI, Perm.ADMIN),
  /** XQuery function. */
  _STORE_KEYS(StoreKeys::new, "keys(name?)",
      params(STRING_ZO), STRING_ZM, flag(NDT), STORE_URI, Perm.ADMIN),
  /** XQuery function. */
  _STORE_LIST(StoreList::new, "list()", params(), STRING_ZM, flag(NDT), STORE_URI, Perm.ADMIN),
  /** XQuery function. */
  _STORE_PUT(StorePut::new, "put(key, value, name?)",
      params(STRING_O, ITEM_ZM, STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), STORE_URI, Perm.ADMIN),
  /** XQuery function. */
  _STORE_READ(StoreRead::new, "read(name?)",
      params(STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), STORE_URI, Perm.ADMIN),
  /** XQuery function. */
  _STORE_REMOVE(StoreRemove::new, "remove(key, name?)",
      params(STRING_O, STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), STORE_URI, Perm.ADMIN),
  /** XQuery function. */
  _STORE_WRITE(StoreWrite::new, "write(name?)",
      params(STRING_ZO), EMPTY_SEQUENCE_Z, flag(NDT), STORE_URI, Perm.ADMIN),

  // Strings Module

  /** XQuery function. */
  _STRING_CLOSEST(StringClosest::new, "closest(value, candidates, options?)",
      params(STRING_O, STRING_ZM, options(StringClosest.ClosestOptions::new)),
      Records.STRING_CLOSEST.get().seqType(Occ.ZERO_OR_MORE), STRING_URI),
  /** XQuery function. */
  _STRING_COLOGNE_PHONETIC(StringColognePhonetic::new, "cologne-phonetic(value)",
      params(STRING_O), STRING_O, STRING_URI),
  /** XQuery function. */
  _STRING_JARO_WINKLER(StringJaroWinkler::new, "jaro-winkler(value1, value2, options?)",
      params(STRING_O, STRING_O, options(StringOptions::new)), DOUBLE_O, STRING_URI),
  /** XQuery function. */
  _STRING_LEVENSHTEIN(StringLevenshtein::new, "levenshtein(value1, value2, options?)",
      params(STRING_O, STRING_O, options(StringOptions::new)), DOUBLE_O, STRING_URI),
  /** XQuery function. */
  _STRING_LEVENSHTEIN_DISTANCE(StringLevenshteinDistance::new,
      "levenshtein-distance(value1, value2, options?)",
      params(STRING_O, STRING_O, options(StringLevenshteinDistance.LevenshteinOptions::new)),
      INTEGER_ZO, STRING_URI),
  /** XQuery function. */
  _STRING_NGRAM_SIMILARITY(StringNgramSimilarity::new,
      "ngram-similarity(value1, value2, options?)",
      params(STRING_O, STRING_O, options(NgramOptions::new)), DOUBLE_O, STRING_URI),
  /** XQuery function. */
  _STRING_NGRAMS(StringNgrams::new, "ngrams(value, options?)",
      params(STRING_O, options(NgramOptions::new)), STRING_ZM, STRING_URI),
  /** XQuery function. */
  _STRING_PARTIAL_RATIO(StringPartialRatio::new, "partial-ratio(value1, value2, options?)",
      params(STRING_O, STRING_O, options(StringOptions::new)), DOUBLE_O, STRING_URI),
  /** XQuery function. */
  _STRING_SOUNDEX(StringSoundex::new, "soundex(value)",
      params(STRING_O), STRING_O, STRING_URI),
  /** XQuery function. */
  _STRING_TOKEN_SET_RATIO(StringTokenSetRatio::new, "token-set-ratio(value1, value2, options?)",
      params(STRING_O, STRING_O, options(StringOptions::new)), DOUBLE_O, STRING_URI),
  /** XQuery function. */
  _STRING_TOKEN_SORT_RATIO(StringTokenSortRatio::new, "token-sort-ratio(value1, value2, options?)",
      params(STRING_O, STRING_O, options(StringOptions::new)), DOUBLE_O, STRING_URI),

  // Unit Module

  /** XQuery function. */
  _UNIT_ASSERT(UnitAssert::new, "assert(test, info?)",
      params(ITEM_ZM, ITEM_ZO), EMPTY_SEQUENCE_Z, flag(NDT), UNIT_URI),
  /** XQuery function. */
  _UNIT_ASSERT_EQUALS(UnitAssertEquals::new, "assert-equals(returned, expected, info?)",
      params(ITEM_ZM, ITEM_ZM, ITEM_ZO), EMPTY_SEQUENCE_Z, flag(NDT), UNIT_URI),
  /** XQuery function. */
  _UNIT_FAIL(UnitFail::new, "fail(info?)",
      params(ITEM_ZO), EMPTY_SEQUENCE_Z, flag(NDT), UNIT_URI),

  // Update Module

  /** XQuery function. */
  _UPDATE_APPLY(UpdateApply::new, "apply(function, arguments)",
      params(FUNCTION_O, ARRAY_O),
      EMPTY_SEQUENCE_Z, flag(POS, CTX, UPD), UPDATE_URI),
  /** XQuery function. */
  _UPDATE_CACHE(UpdateCache::new, "cache(reset?)",
      params(BOOLEAN_ZO), ITEM_ZM, flag(NDT), UPDATE_URI),
  /** XQuery function. */
  _UPDATE_FOR_EACH(UpdateForEach::new, "for-each(input, action)",
      params(ITEM_ZM, ACTION_O), EMPTY_SEQUENCE_Z, flag(UPD), UPDATE_URI),
  /** XQuery function. */
  _UPDATE_FOR_EACH_PAIR(UpdateForEachPair::new, "for-each-pair(input1, input2, action)",
      params(ITEM_ZM, ITEM_ZM, BIACTION_O), EMPTY_SEQUENCE_Z, flag(UPD), UPDATE_URI),
  /** XQuery function. */
  _UPDATE_MAP_FOR_EACH(UpdateMapForEach::new, "map-for-each(map, action)",
      params(MAP_O, FuncType.get(ITEM_ZM, ANY_ATOMIC_TYPE_O, ITEM_ZM).seqType()),
      EMPTY_SEQUENCE_Z, flag(UPD), UPDATE_URI),
  /** XQuery function. */
  _UPDATE_OUTPUT(UpdateOutput::new, "output(input)",
      params(ITEM_ZM), EMPTY_SEQUENCE_Z, flag(UPD), UPDATE_URI),

  // User Module

  /** XQuery function. */
  _USER_ALTER(UserAlter::new, "alter(name, newname)",
      params(STRING_O, STRING_O), EMPTY_SEQUENCE_Z, flag(UPD), USER_URI, Perm.ADMIN),
  /** XQuery function. */
  _USER_CHECK(UserCheck::new, "check(name, password)",
      params(STRING_O, STRING_O), EMPTY_SEQUENCE_Z, flag(NDT), USER_URI),
  /** XQuery function. */
  _USER_CREATE(UserCreate::new, "create(name, password, permissions?, patterns?, info?)",
      params(STRING_O, STRING_O, STRING_ZM, STRING_ZM, ELEMENT_ZO),
      EMPTY_SEQUENCE_Z, flag(UPD), USER_URI, Perm.ADMIN),
  /** XQuery function. */
  _USER_CURRENT(UserCurrent::new, "current()",
      params(), STRING_O, USER_URI),
  /** XQuery function. */
  _USER_DROP(UserDrop::new, "drop(name, patterns?)",
      params(STRING_O, STRING_ZM), EMPTY_SEQUENCE_Z, flag(UPD), USER_URI, Perm.ADMIN),
  /** XQuery function. */
  _USER_EXISTS(UserExists::new, "exists(name)",
      params(STRING_O), BOOLEAN_O, flag(DYN), USER_URI, Perm.ADMIN),
  /** XQuery function. */
  _USER_GRANT(UserGrant::new, "grant(name, permissions, patterns?)",
      params(STRING_O, STRING_ZM, STRING_ZM), EMPTY_SEQUENCE_Z, flag(UPD), USER_URI, Perm.ADMIN),
  /** XQuery function. */
  _USER_INFO(UserInfo::new, "info(name?)",
      params(STRING_ZO), NodeType.get(UserText.Q_INFO).seqType(), flag(CNS), USER_URI),
  /** XQuery function. */
  _USER_LIST(UserList::new, "list()",
      params(), STRING_ZM, flag(DYN), USER_URI),
  /** XQuery function. */
  _USER_LIST_DETAILS(UserListDetails::new, "list-details(name?)",
      params(STRING_ZO), NodeType.get(UserText.Q_USER).seqType(Occ.ZERO_OR_MORE), flag(DYN, CNS),
      USER_URI),
  /** XQuery function. */
  _USER_PASSWORD(UserPassword::new, "password(name, password)",
      params(STRING_O, STRING_O), EMPTY_SEQUENCE_Z, flag(UPD), USER_URI),
  /** XQuery function. */
  _USER_UPDATE_INFO(UserUpdateInfo::new, "update-info(info, name?)",
      params(ELEMENT_O, STRING_ZO), EMPTY_SEQUENCE_Z, flag(UPD), USER_URI),

  // Utility Module

  /** XQuery function. */
  _UTIL_ARRAY_MEMBER(UtilArrayMember::new, "array-member(input)",
      params(ITEM_ZM), ARRAY_O, UTIL_URI),
  /** XQuery function. */
  _UTIL_COUNT_WITHIN(UtilCountWithin::new, "count-within(input, min, max?)",
      params(ITEM_ZM, INTEGER_O, INTEGER_ZO), BOOLEAN_O, UTIL_URI),
  /** XQuery function. */
  _UTIL_IF(UtilIf::new, "if(condition, then, else?)",
      params(ITEM_ZM, ITEM_ZM, ITEM_ZM), ITEM_ZM, UTIL_URI),
  /** XQuery function. */
  _UTIL_RANGE(UtilRange::new, "range(input, first, last)",
      params(ITEM_ZM, NUMERIC_O, NUMERIC_O), ITEM_ZM, UTIL_URI),
  /** XQuery function. */
  _UTIL_ROOT(UtilRoot::new, "root(nodes)",
      params(NODE_OR_MAP_OR_ARRAY_ZM), NODE_ZM, flag(CNS), UTIL_URI),
  /** XQuery function. */
  _UTIL_STRIP_NAMESPACES(UtilStripNamespaces::new, "strip-namespaces(node, prefixes?)",
      params(XNODE_O, STRING_ZM), XNODE_O, flag(CNS), UTIL_URI),
  /** XQuery function. */
  _UTIL_VALUES_EXCEPT(UtilValuesExcept::new, "values-except(values, except, collation?)",
      params(ANY_ATOMIC_TYPE_ZM, ANY_ATOMIC_TYPE_ZM, STRING_ZO), ANY_ATOMIC_TYPE_ZM, UTIL_URI),

  // Validate Module

  /** XQuery function. */
  _VALIDATE_DTD(ValidateDtd::new, "dtd(input, dtd?)",
      params(ITEM_O, ITEM_ZO), EMPTY_SEQUENCE_Z, flag(NDT), VALIDATE_URI, Perm.ADMIN),
  /** XQuery function. */
  _VALIDATE_DTD_INFO(ValidateDtdInfo::new, "dtd-info(input, dtd?)",
      params(ITEM_O, ITEM_ZO), STRING_ZM, flag(NDT), VALIDATE_URI, Perm.ADMIN),
  /** XQuery function. */
  _VALIDATE_DTD_REPORT(ValidateDtdReport::new, "dtd-report(input, dtd?)",
      params(ITEM_O, ITEM_ZO), NodeType.get(ValidateFn.Q_REPORT).seqType(), flag(NDT), VALIDATE_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _VALIDATE_RNG(ValidateRng::new, "rng(input, schema, compact?)",
      params(ITEM_O, ITEM_O, BOOLEAN_ZO), EMPTY_SEQUENCE_Z, flag(NDT), VALIDATE_URI, Perm.ADMIN),
  /** XQuery function. */
  _VALIDATE_RNG_INFO(ValidateRngInfo::new, "rng-info(input, schema, compact?)",
      params(ITEM_O, ITEM_O, BOOLEAN_ZO), STRING_ZM, flag(NDT), VALIDATE_URI, Perm.ADMIN),
  /** XQuery function. */
  _VALIDATE_RNG_REPORT(ValidateRngReport::new, "rng-report(input, schema, compact?)",
      params(ITEM_O, ITEM_O, BOOLEAN_ZO), NodeType.get(ValidateFn.Q_REPORT).seqType(), flag(NDT),
      VALIDATE_URI, Perm.ADMIN),
  /** XQuery function. */
  _VALIDATE_XSD(ValidateXsd::new, "xsd(input, schema?, options?)",
      params(ITEM_O, ITEM_ZO, MAP_ZO), EMPTY_SEQUENCE_Z, flag(NDT), VALIDATE_URI, Perm.ADMIN),
  /** XQuery function. */
  _VALIDATE_XSD_INFO(ValidateXsdInfo::new, "xsd-info(input, schema?, options?)",
      params(ITEM_O, ITEM_ZO, MAP_ZO), STRING_ZM, flag(NDT), VALIDATE_URI, Perm.ADMIN),
  /** XQuery function. */
  _VALIDATE_XSD_INIT(ValidateXsdInit::new, "xsd-init()",
      params(), EMPTY_SEQUENCE_Z, flag(NDT), VALIDATE_URI, Perm.ADMIN),
  /** XQuery function. */
  _VALIDATE_XSD_PROCESSOR(ValidateXsdProcessor::new, "xsd-processor()",
      params(), STRING_O, VALIDATE_URI),
  /** XQuery function. */
  _VALIDATE_XSD_REPORT(ValidateXsdReport::new, "xsd-report(input, schema?, options?)",
      params(ITEM_O, ITEM_ZO, MAP_ZO), NodeType.get(ValidateFn.Q_REPORT).seqType(), flag(NDT),
      VALIDATE_URI, Perm.ADMIN),
  /** XQuery function. */
  _VALIDATE_XSD_VERSION(ValidateXsdVersion::new, "xsd-version()",
      params(), STRING_O, VALIDATE_URI),

  // Web Module

  /** XQuery function. */
  _WEB_CONTENT_TYPE(WebContentType::new, "content-type(path)",
      params(STRING_O), STRING_O, WEB_URI),
  /** XQuery function. */
  _WEB_CREATE_URL(WebCreateUrl::new, "create-url(href, parameters?, anchor?)",
      params(STRING_O, MAP_ZO, STRING_ZO), STRING_O, WEB_URI),
  /** XQuery function. */
  _WEB_DECODE_URL(WebDecodeUrl::new, "decode-url(value)",
      params(STRING_O), STRING_O, WEB_URI),
  /** XQuery function. */
  _WEB_ENCODE_URL(WebEncodeUrl::new, "encode-url(value)",
      params(STRING_O), STRING_O, WEB_URI),
  /** XQuery function. */
  _WEB_ERROR(WebError::new, "error(status, message, options?)",
      params(INTEGER_O, ITEM_ZM, options(SerializerOptions::new)), ERROR_O, flag(NDT), WEB_URI),
  /** XQuery function. */
  _WEB_REDIRECT(WebRedirect::new, "redirect(url, parameters?, anchor?, status?)",
      params(STRING_O, MAP_ZO, STRING_ZO, INTEGER_ZO), NodeType.get(Q_REST_RESPONSE).seqType(),
      flag(CNS), WEB_URI),
  /** XQuery function. */
  _WEB_RESPONSE_HEADER(WebResponseHeader::new, "response-header(output?, headers?, response?)",
      params(MAP_ZO, MAP_ZO, options(WebFn.ResponseOptions::new)),
      NodeType.get(Q_REST_RESPONSE).seqType(), flag(CNS), WEB_URI),

  // XQuery Module

  /** XQuery function. */
  _XQUERY_EVAL(XQueryEval::new, "eval(query, bindings?, options?)",
      params(QUERY_SPEC_O, MAP_OR_ARRAY_ZO, options(XQueryEval.XQueryOptions::new)), ITEM_ZM,
      flag(NDT), XQUERY_URI),
  /** XQuery function. */
  _XQUERY_EVAL_UPDATE(XQueryEvalUpdate::new, "eval-update(query, bindings?, options?)",
      params(QUERY_SPEC_O, MAP_OR_ARRAY_ZO, options(XQueryEval.XQueryOptions::new)),
      EMPTY_SEQUENCE_Z,
      flag(UPD), XQUERY_URI),
  /** XQuery function. */
  _XQUERY_FOR_EACH(XQueryForEach::new, "for-each(input, action, options?)",
      params(ITEM_ZM, FUNCTION_O, options(TaskOptions::new)), ITEM_ZM, flag(), XQUERY_URI,
      Perm.ADMIN),
  /** XQuery function. */
  _XQUERY_FORK_ANY(XQueryForkAny::new, "fork-any(functions, options?)",
      params(FUNCTION_ZM, options(TaskOptions::new)), ITEM_ZM, flag(NDT), XQUERY_URI, Perm.ADMIN),
  /** XQuery function. */
  _XQUERY_FORK_JOIN(XQueryForkJoin::new, "fork-join(functions, options?)",
      params(FUNCTION_ZM, options(TaskOptions::new)), ITEM_ZM, flag(), XQUERY_URI, Perm.ADMIN),
  /** XQuery function. */
  _XQUERY_PARSE(XQueryParse::new, "parse(query, options?)",
      params(ANY_ATOMIC_TYPE_O, options(XQueryParse.XQueryParseOptions::new)),
      NodeType.get(XQueryParse.Q_MAIN_MODULE, XQueryParse.Q_LIBRARY_MODULE).seqType(), flag(NDT),
      XQUERY_URI),
  /** XQuery function. */
  _XQUERY_REDUCE(XQueryReduce::new, "reduce(input, init, action, combine, options?)",
      params(ITEM_ZM, ITEM_ZM, FUNCTION_O, FUNCTION_O, options(TaskOptions::new)), ITEM_ZM,
      flag(), XQUERY_URI, Perm.ADMIN),

  // XSLT Module

  /** XQuery function. */
  _XSLT_INIT(XsltInit::new, "init()",
      params(), EMPTY_SEQUENCE_Z, flag(NDT), XSLT_URI, Perm.ADMIN),
  /** XQuery function. */
  _XSLT_PROCESSOR(XsltProcessor::new, "processor()",
      params(), STRING_O, XSLT_URI),
  /** XQuery function. */
  _XSLT_TRANSFORM(XsltTransform::new, "transform(input, stylesheet, arguments?, options?)",
      params(ITEM_O, ITEM_O, MAP_ZO, options(XsltTransform.XsltOptions::new)), DOCUMENT_O,
      flag(NDT), XSLT_URI, Perm.ADMIN),
  /** XQuery function. */
  _XSLT_TRANSFORM_REPORT(XsltTransformReport::new,
      "transform-report(input, stylesheet, arguments?, options?)",
      params(ITEM_O, ITEM_O, MAP_ZO, options(XsltTransform.XsltOptions::new)),
      Records.XSLT_TRANSFORM_REPORT.get().seqType(), flag(NDT), XSLT_URI, Perm.ADMIN),
  /** XQuery function. */
  _XSLT_TRANSFORM_TEXT(XsltTransformText::new,
      "transform-text(input, stylesheet, arguments?, options?)",
      params(ITEM_O, ITEM_O, MAP_ZO, options(XsltTransform.XsltOptions::new)), STRING_O,
      flag(NDT), XSLT_URI, Perm.ADMIN),
  /** XQuery function. */
  _XSLT_VERSION(XsltVersion::new, "version()",
      params(), STRING_O, XSLT_URI);

  /** Function definition. */
  private final FuncDefinition definition;

  /**
   * Constructs a function signature; calls
   * {@link #Function(Supplier, String, Params, SeqType, EnumSet)}.
   * @param supplier function implementation constructor
   * @param desc descriptive function string
   * @param params parameter types and options
   * @param seqType return type
   */
  Function(final Supplier<? extends StandardFunc> supplier, final String desc,
      final Params params, final SeqType seqType) {
    this(supplier, desc, params, seqType, EnumSet.noneOf(Flag.class));
  }

  /**
   * Constructs a function signature; calls
   * {@link #Function(Supplier, String, Params, SeqType, EnumSet, byte[])}.
   * @param supplier function implementation constructor
   * @param desc descriptive function string
   * @param params parameter types and options
   * @param type return type
   * @param uri URI
   */
  Function(final Supplier<? extends StandardFunc> supplier, final String desc,
      final Params params, final SeqType type, final byte[] uri) {
    this(supplier, desc, params, type, EnumSet.noneOf(Flag.class), uri);
  }

  /**
   * Constructs a function signature; calls
   * {@link #Function(Supplier, String, Params, SeqType, EnumSet, byte[])}.
   * @param supplier function implementation constructor
   * @param desc descriptive function string
   * @param params parameter types and options
   * @param seqType return type
   * @param flag static function properties
   */
  Function(final Supplier<? extends StandardFunc> supplier, final String desc,
      final Params params, final SeqType seqType, final EnumSet<Flag> flag) {
    this(supplier, desc, params, seqType, flag, FN_URI);
  }

  /**
   * Constructs a function signature.
   * @param supplier function implementation constructor
   * @param desc descriptive function string, containing the function name and its parameters in
   *   parentheses. Optional parameters are suffixed with a question mark; three dots
   *   indicate that the number of parameters of a function is not limited.
   * @param params parameter types and options
   * @param seqType return type
   * @param flags static function properties
   * @param uri URI
   */
  Function(final Supplier<? extends StandardFunc> supplier, final String desc,
      final Params params, final SeqType seqType, final EnumSet<Flag> flags, final byte[] uri) {
    this(supplier, desc, params, seqType, flags, uri, Perm.NONE);
  }

  /**
   * Constructs a function signature.
   * @param supplier function implementation constructor
   * @param desc descriptive function string, containing the function name and its parameters in
   *   parentheses. Optional parameters are suffixed with a question mark; three dots
   *   indicate that the number of parameters of a function is not limited.
   * @param params parameter types and options
   * @param seqType return type
   * @param flags static function properties ({@link Flag#HOF} can be omitted if there is a
   *   parameter of type {@link FuncType}, or if {@link StandardFunc#hofOffsets} is overridden
   *   in the implementation)
   * @param uri URI
   * @param perm minimum permission
   */
  Function(final Supplier<? extends StandardFunc> supplier, final String desc,
      final Params params, final SeqType seqType, final EnumSet<Flag> flags, final byte[] uri,
      final Perm perm) {
    this(new FuncDefinition(supplier, desc, params, seqType, flags, uri, perm));
  }

  /**
   * Constructs a function signature.
   * @param definition function definition
   */
  Function(final FuncDefinition definition) {
    this.definition = definition;
  }

  @Override
  public FuncDefinition definition() {
    return definition;
  }

  /**
   * Returns a set representation of the specified compiler flags.
   * @param flags flags
   * @return set
   */
  private static EnumSet<Flag> flag(final Flag... flags) {
    final EnumSet<Flag> set = EnumSet.noneOf(Flag.class);
    Collections.addAll(set, flags);
    return set;
  }

  /**
   * Adds function signatures to the list. Called at initialization time.
   * @param list list of function signatures
   */
  public static void init(final ArrayList<FuncDefinition> list) {
    for(final Function function : values()) list.add(function.definition);
  }

  @Override
  public final String toString() {
    return definition.toString();
  }
}
