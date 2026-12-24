package org.basex.query.util.regex;

import java.util.*;
import java.util.regex.*;

import org.basex.util.*;

/**
 * Escape sequence.
 *
 * @author BaseX Team, BSD License
 * @author Leo Woerteler
 */
public final class Escape extends RegExp {
  /** Word characters (anything but punctuation, separators and "other"; XQuery/XSD {@code \w}). */
  public static final String WORD = "[^\\p{P}\\p{Z}\\p{C}]";
  /** Non-word characters (XQuery/XSD {@code \W}). */
  public static final String NOT_WORD = "[\\p{P}\\p{Z}\\p{C}]";
  /** Whitespace. */
  private static final String SPACE = "[ \\t\\n\\r]";
  /** Everything except whitespace. */
  private static final String NOT_SPACE = "[^ \\t\\n\\r]";
  /** Digits. */
  private static final String DIGIT = "\\p{Nd}";
  /** Everything except digits. */
  private static final String NOT_DIGIT = "\\P{Nd}";
  /** No characters. */
  private static final String NONE = "[^\\x{0}-\\x{10FFFF}]";
  /** All characters. */
  private static final String ALL = "[\\x{0}-\\x{10FFFF}]";
  /** Unicode categories and scripts. */
  private static final Pattern CATEGORY = Pattern.compile("L[ultmo]?|M[nce]?|N[dlo]?" +
      "|P[cdseifo]?|Z[slp]?|S[mcko]?|C[cfon]?" +
      "|Script(?:_Extensions)?=([A-Z][a-z]*(?:_[A-Z][a-z]*)*|SignWriting)");

  /** Initial name characters. */
  private static final String INITIAL;
  /** Everything except initial name characters. */
  private static final String NOT_INITIAL;
  /** Name characters. */
  private static final String CHAR;
  /** Everything except name characters. */
  private static final String NOT_CHAR;
  /** Character ranges of the block escapes. */
  private static final Map<String, CharRange[]> BLOCKS = new HashMap<>();
  /** Code point ranges with script extensions. */
  private static final int[][] SCX_RANGES;
  /** Java names of the script extensions of each range. */
  private static final String[][] SCX_SCRIPTS;

  static {
    // XML names, NameStartChar/NameChar (XML 1.0.5)
    final int[][] nameStartChar = merge(new int[][] {
      { ':', ':' }, { 'A', 'Z' }, { '_', '_' }, { 'a', 'z' }, { 0xC0, 0xD6 }, { 0xD8, 0xF6 },
      { 0xF8, 0x2FF }, { 0x370, 0x37D }, { 0x37F, 0x1FFF }, { 0x200C, 0x200D }, { 0x2070, 0x218F },
      { 0x2C00, 0x2FEF }, { 0x3001, 0xD7FF }, { 0xF900, 0xFDCF }, { 0xFDF0, 0xFFFD },
      { 0x10000, 0xEFFFF }
    });
    INITIAL = serialize(nameStartChar);
    NOT_INITIAL = serialize(invert(nameStartChar));
    final int[][] nameChar = merge(nameStartChar, new int[][] {
      { '-', '-' }, { '.', '.' }, { '0', '9' }, { 0xB7, 0xB7 }, { 0x300, 0x36F }, { 0x203F, 0x2040 }
    });
    CHAR = serialize(nameChar);
    NOT_CHAR = serialize(invert(nameChar));

    // blocks (http://www.w3.org/TR/xsd-unicode-blocknames/#blocks, Blocks.txt, Unicode 18.0)
    final String[] blocks = {
      "BasicLatin 0000-007F",
      "Latin-1Supplement 0080-00FF",
      "LatinExtended-A 0100-017F",
      "LatinExtended-B 0180-024F",
      "IPAExtensions 0250-02AF",
      "SpacingModifierLetters 02B0-02FF",
      "CombiningDiacriticalMarks 0300-036F",
      "Greek 0370-03FF",
      "GreekandCoptic 0370-03FF",
      "Cyrillic 0400-04FF",
      "CyrillicSupplementary 0500-052F",
      "CyrillicSupplement 0500-052F",
      "Armenian 0530-058F",
      "Hebrew 0590-05FF",
      "Arabic 0600-06FF",
      "Syriac 0700-074F",
      "ArabicSupplement 0750-077F",
      "Thaana 0780-07BF",
      "NKo 07C0-07FF",
      "Samaritan 0800-083F",
      "Mandaic 0840-085F",
      "SyriacSupplement 0860-086F",
      "ArabicExtended-B 0870-089F",
      "ArabicExtended-A 08A0-08FF",
      "Devanagari 0900-097F",
      "Bengali 0980-09FF",
      "Gurmukhi 0A00-0A7F",
      "Gujarati 0A80-0AFF",
      "Oriya 0B00-0B7F",
      "Tamil 0B80-0BFF",
      "Telugu 0C00-0C7F",
      "Kannada 0C80-0CFF",
      "Malayalam 0D00-0D7F",
      "Sinhala 0D80-0DFF",
      "Thai 0E00-0E7F",
      "Lao 0E80-0EFF",
      "Tibetan 0F00-0FBF",
      "Tibetan 0F00-0FFF",
      "Myanmar 1000-109F",
      "Georgian 10A0-10FF",
      "HangulJamo 1100-11FF",
      "Ethiopic 1200-137F",
      "EthiopicSupplement 1380-139F",
      "Cherokee 13A0-13FF",
      "UnifiedCanadianAboriginalSyllabics 1400-167F",
      "Ogham 1680-169F",
      "Runic 16A0-16FF",
      "Tagalog 1700-171F",
      "Hanunoo 1720-173F",
      "Buhid 1740-175F",
      "Tagbanwa 1760-177F",
      "Khmer 1780-17FF",
      "Mongolian 1800-18AF",
      "UnifiedCanadianAboriginalSyllabicsExtended 18B0-18FF",
      "Limbu 1900-194F",
      "TaiLe 1950-197F",
      "NewTaiLue 1980-19DF",
      "KhmerSymbols 19E0-19FF",
      "Buginese 1A00-1A1F",
      "TaiTham 1A20-1AAF",
      "CombiningDiacriticalMarksExtended 1AB0-1AFF",
      "Balinese 1B00-1B7F",
      "Sundanese 1B80-1BBF",
      "Batak 1BC0-1BFF",
      "Lepcha 1C00-1C4F",
      "OlChiki 1C50-1C7F",
      "CyrillicExtended-C 1C80-1C8F",
      "GeorgianExtended 1C90-1CBF",
      "SundaneseSupplement 1CC0-1CCF",
      "VedicExtensions 1CD0-1CFF",
      "PhoneticExtensions 1D00-1D7F",
      "PhoneticExtensionsSupplement 1D80-1DBF",
      "CombiningDiacriticalMarksSupplement 1DC0-1DFF",
      "LatinExtendedAdditional 1E00-1EFF",
      "GreekExtended 1F00-1FFF",
      "GeneralPunctuation 2000-206F",
      "SuperscriptsandSubscripts 2070-209F",
      "CurrencySymbols 20A0-20CF",
      "CombiningMarksforSymbols 20D0-20FF",
      "CombiningDiacriticalMarksforSymbols 20D0-20FF",
      "LetterlikeSymbols 2100-214F",
      "NumberForms 2150-218F",
      "Arrows 2190-21FF",
      "MathematicalOperators 2200-22FF",
      "MiscellaneousTechnical 2300-23FF",
      "ControlPictures 2400-243F",
      "OpticalCharacterRecognition 2440-245F",
      "EnclosedAlphanumerics 2460-24FF",
      "BoxDrawing 2500-257F",
      "BlockElements 2580-259F",
      "GeometricShapes 25A0-25FF",
      "MiscellaneousSymbols 2600-26FF",
      "Dingbats 2700-27BF",
      "MiscellaneousMathematicalSymbols-A 27C0-27EF",
      "SupplementalArrows-A 27F0-27FF",
      "BraillePatterns 2800-28FF",
      "SupplementalArrows-B 2900-297F",
      "MiscellaneousMathematicalSymbols-B 2980-29FF",
      "SupplementalMathematicalOperators 2A00-2AFF",
      "MiscellaneousSymbolsandArrows 2B00-2BFF",
      "Glagolitic 2C00-2C5F",
      "LatinExtended-C 2C60-2C7F",
      "Coptic 2C80-2CFF",
      "GeorgianSupplement 2D00-2D2F",
      "Tifinagh 2D30-2D7F",
      "EthiopicExtended 2D80-2DDF",
      "CyrillicExtended-A 2DE0-2DFF",
      "SupplementalPunctuation 2E00-2E7F",
      "CJKRadicalsSupplement 2E80-2EFF",
      "KangxiRadicals 2F00-2FDF",
      "IdeographicDescriptionCharacters 2FF0-2FFF",
      "CJKSymbolsandPunctuation 3000-303F",
      "Hiragana 3040-309F",
      "Katakana 30A0-30FF",
      "Bopomofo 3100-312F",
      "HangulCompatibilityJamo 3130-318F",
      "Kanbun 3190-319F",
      "BopomofoExtended 31A0-31BF",
      "CJKStrokes 31C0-31EF",
      "KatakanaPhoneticExtensions 31F0-31FF",
      "EnclosedCJKLettersandMonths 3200-32FF",
      "CJKCompatibility 3300-33FF",
      "CJKUnifiedIdeographsExtensionA 3400-4DB5",
      "CJKUnifiedIdeographsExtensionA 3400-4DBF",
      "YijingHexagramSymbols 4DC0-4DFF",
      "CJKUnifiedIdeographs 4E00-9FFF",
      "YiSyllables A000-A48F",
      "YiRadicals A490-A4CF",
      "Lisu A4D0-A4FF",
      "Vai A500-A63F",
      "CyrillicExtended-B A640-A69F",
      "Bamum A6A0-A6FF",
      "ModifierToneLetters A700-A71F",
      "LatinExtended-D A720-A7FF",
      "SylotiNagri A800-A82F",
      "CommonIndicNumberForms A830-A83F",
      "Phags-pa A840-A87F",
      "Saurashtra A880-A8DF",
      "DevanagariExtended A8E0-A8FF",
      "KayahLi A900-A92F",
      "Rejang A930-A95F",
      "HangulJamoExtended-A A960-A97F",
      "Javanese A980-A9DF",
      "MyanmarExtended-B A9E0-A9FF",
      "Cham AA00-AA5F",
      "MyanmarExtended-A AA60-AA7F",
      "TaiViet AA80-AADF",
      "MeeteiMayekExtensions AAE0-AAFF",
      "EthiopicExtended-A AB00-AB2F",
      "LatinExtended-E AB30-AB6F",
      "CherokeeSupplement AB70-ABBF",
      "MeeteiMayek ABC0-ABFF",
      "HangulSyllables AC00-D7A3",
      "HangulSyllables AC00-D7AF",
      "HangulJamoExtended-B D7B0-D7FF",
      "HighSurrogates D800-DB7F",
      "HighPrivateUseSurrogates DB80-DBFF",
      "LowSurrogates DC00-DFFF",
      "PrivateUse E000-F8FF",
      "PrivateUseArea E000-F8FF",
      "CJKCompatibilityIdeographs F900-FAFF",
      "AlphabeticPresentationForms FB00-FB4F",
      "ArabicPresentationForms-A FB50-FDFF",
      "VariationSelectors FE00-FE0F",
      "VerticalForms FE10-FE1F",
      "CombiningHalfMarks FE20-FE2F",
      "CJKCompatibilityForms FE30-FE4F",
      "SmallFormVariants FE50-FE6F",
      "ArabicPresentationForms-B FE70-FEFE",
      "ArabicPresentationForms-B FE70-FEFF",
      "Specials FEFF-FEFF",
      "HalfwidthandFullwidthForms FF00-FFEF",
      "Specials FFF0-FFFD",
      "Specials FFF0-FFFF",
      "LinearBSyllabary 10000-1007F",
      "LinearBIdeograms 10080-100FF",
      "AegeanNumbers 10100-1013F",
      "AncientGreekNumbers 10140-1018F",
      "AncientSymbols 10190-101CF",
      "PhaistosDisc 101D0-101FF",
      "Lycian 10280-1029F",
      "Carian 102A0-102DF",
      "CopticEpactNumbers 102E0-102FF",
      "OldItalic 10300-1032F",
      "Gothic 10330-1034F",
      "OldPermic 10350-1037F",
      "Ugaritic 10380-1039F",
      "OldPersian 103A0-103DF",
      "Deseret 10400-1044F",
      "Shavian 10450-1047F",
      "Osmanya 10480-104AF",
      "Osage 104B0-104FF",
      "Elbasan 10500-1052F",
      "CaucasianAlbanian 10530-1056F",
      "Vithkuqi 10570-105BF",
      "Todhri 105C0-105FF",
      "LinearA 10600-1077F",
      "LatinExtended-F 10780-107BF",
      "CypriotSyllabary 10800-1083F",
      "ImperialAramaic 10840-1085F",
      "Palmyrene 10860-1087F",
      "Nabataean 10880-108AF",
      "Hatran 108E0-108FF",
      "Phoenician 10900-1091F",
      "Lydian 10920-1093F",
      "Sidetic 10940-1095F",
      "MeroiticHieroglyphs 10980-1099F",
      "MeroiticCursive 109A0-109FF",
      "Kharoshthi 10A00-10A5F",
      "OldSouthArabian 10A60-10A7F",
      "OldNorthArabian 10A80-10A9F",
      "Manichaean 10AC0-10AFF",
      "Avestan 10B00-10B3F",
      "InscriptionalParthian 10B40-10B5F",
      "InscriptionalPahlavi 10B60-10B7F",
      "PsalterPahlavi 10B80-10BAF",
      "OldTurkic 10C00-10C4F",
      "OldHungarian 10C80-10CFF",
      "HanifiRohingya 10D00-10D3F",
      "Garay 10D40-10D8F",
      "RumiNumeralSymbols 10E60-10E7F",
      "Yezidi 10E80-10EBF",
      "ArabicExtended-C 10EC0-10EFF",
      "OldSogdian 10F00-10F2F",
      "Sogdian 10F30-10F6F",
      "OldUyghur 10F70-10FAF",
      "Chorasmian 10FB0-10FDF",
      "Elymaic 10FE0-10FFF",
      "Brahmi 11000-1107F",
      "Kaithi 11080-110CF",
      "SoraSompeng 110D0-110FF",
      "Chakma 11100-1114F",
      "Mahajani 11150-1117F",
      "Sharada 11180-111DF",
      "SinhalaArchaicNumbers 111E0-111FF",
      "Khojki 11200-1124F",
      "Multani 11280-112AF",
      "Khudawadi 112B0-112FF",
      "Grantha 11300-1137F",
      "Tulu-Tigalari 11380-113FF",
      "Newa 11400-1147F",
      "Tirhuta 11480-114DF",
      "Siddham 11580-115FF",
      "Modi 11600-1165F",
      "MongolianSupplement 11660-1167F",
      "Takri 11680-116CF",
      "MyanmarExtended-C 116D0-116FF",
      "Ahom 11700-1174F",
      "Dogra 11800-1184F",
      "WarangCiti 118A0-118FF",
      "DivesAkuru 11900-1195F",
      "Nandinagari 119A0-119FF",
      "ZanabazarSquare 11A00-11A4F",
      "Soyombo 11A50-11AAF",
      "UnifiedCanadianAboriginalSyllabicsExtended-A 11AB0-11ABF",
      "PauCinHau 11AC0-11AFF",
      "DevanagariExtended-A 11B00-11B5F",
      "SharadaSupplement 11B60-11B7F",
      "Sunuwar 11BC0-11BFF",
      "Bhaiksuki 11C00-11C6F",
      "Marchen 11C70-11CBF",
      "MasaramGondi 11D00-11D5F",
      "GunjalaGondi 11D60-11DAF",
      "TolongSiki 11DB0-11DEF",
      "BengaliSupplement 11DF0-11DFF",
      "Makasar 11EE0-11EFF",
      "Kawi 11F00-11F5F",
      "LisuSupplement 11FB0-11FBF",
      "TamilSupplement 11FC0-11FFF",
      "Cuneiform 12000-123FF",
      "CuneiformNumbersandPunctuation 12400-1247F",
      "EarlyDynasticCuneiform 12480-1254F",
      "ArchaicCuneiformNumerals 12550-1268F",
      "Cypro-Minoan 12F90-12FFF",
      "EgyptianHieroglyphs 13000-1342F",
      "EgyptianHieroglyphFormatControls 13430-1345F",
      "EgyptianHieroglyphsExtended-A 13460-143FF",
      "AnatolianHieroglyphs 14400-1467F",
      "GurungKhema 16100-1613F",
      "BamumSupplement 16800-16A3F",
      "Mro 16A40-16A6F",
      "Tangsa 16A70-16ACF",
      "BassaVah 16AD0-16AFF",
      "PahawhHmong 16B00-16B8F",
      "KiratRai 16D40-16D7F",
      "Medefaidrin 16E40-16E9F",
      "BeriaErfe 16EA0-16EDF",
      "Miao 16F00-16F9F",
      "IdeographicSymbolsandPunctuation 16FE0-16FFF",
      "Tangut 17000-187FF",
      "TangutComponents 18800-18AFF",
      "KhitanSmallScript 18B00-18CFF",
      "TangutSupplement 18D00-18D7F",
      "TangutComponentsSupplement 18D80-18DFF",
      "Jurchen 18E00-1919F",
      "JurchenRadicals 191A0-191DF",
      "KanaExtended-B 1AFF0-1AFFF",
      "KanaSupplement 1B000-1B0FF",
      "KanaExtended-A 1B100-1B12F",
      "SmallKanaExtension 1B130-1B16F",
      "Nushu 1B170-1B2FF",
      "Duployan 1BC00-1BC9F",
      "ShorthandFormatControls 1BCA0-1BCAF",
      "SymbolsforLegacyComputingSupplement 1CC00-1CEBF",
      "MiscellaneousSymbolsSupplement 1CEC0-1CEFF",
      "ZnamennyMusicalNotation 1CF00-1CFCF",
      "ByzantineMusicalSymbols 1D000-1D0FF",
      "MusicalSymbols 1D100-1D1FF",
      "AncientGreekMusicalNotation 1D200-1D24F",
      "MusicalSymbolsSupplement 1D250-1D28F",
      "KaktovikNumerals 1D2C0-1D2DF",
      "MayanNumerals 1D2E0-1D2FF",
      "TaiXuanJingSymbols 1D300-1D35F",
      "CountingRodNumerals 1D360-1D37F",
      "MathematicalAlphanumericSymbols 1D400-1D7FF",
      "SuttonSignWriting 1D800-1DAAF",
      "MiscellaneousSymbolsandArrowsExtended 1DB00-1DBFF",
      "LatinExtended-G 1DF00-1DFFF",
      "GlagoliticSupplement 1E000-1E02F",
      "CyrillicExtended-D 1E030-1E08F",
      "NyiakengPuachueHmong 1E100-1E14F",
      "Toto 1E290-1E2BF",
      "Wancho 1E2C0-1E2FF",
      "NagMundari 1E4D0-1E4FF",
      "OlOnal 1E5D0-1E5FF",
      "TaiYo 1E6C0-1E6FF",
      "EthiopicExtended-B 1E7E0-1E7FF",
      "MendeKikakui 1E800-1E8DF",
      "Adlam 1E900-1E95F",
      "IndicSiyaqNumbers 1EC70-1ECBF",
      "OttomanSiyaqNumbers 1ED00-1ED4F",
      "ArabicMathematicalAlphabeticSymbols 1EE00-1EEFF",
      "MahjongTiles 1F000-1F02F",
      "DominoTiles 1F030-1F09F",
      "PlayingCards 1F0A0-1F0FF",
      "EnclosedAlphanumericSupplement 1F100-1F1FF",
      "EnclosedIdeographicSupplement 1F200-1F2FF",
      "MiscellaneousSymbolsAndPictographs 1F300-1F5FF",
      "MiscellaneousSymbolsandPictographs 1F300-1F5FF",
      "Emoticons 1F600-1F64F",
      "OrnamentalDingbats 1F650-1F67F",
      "TransportAndMapSymbols 1F680-1F6FF",
      "TransportandMapSymbols 1F680-1F6FF",
      "AlchemicalSymbols 1F700-1F77F",
      "GeometricShapesExtended 1F780-1F7FF",
      "SupplementalArrows-C 1F800-1F8FF",
      "SupplementalSymbolsandPictographs 1F900-1F9FF",
      "ChessSymbols 1FA00-1FA6F",
      "SymbolsandPictographsExtended-A 1FA70-1FAFF",
      "SymbolsforLegacyComputing 1FB00-1FBFF",
      "CJKUnifiedIdeographsExtensionB 20000-2A6D6",
      "CJKUnifiedIdeographsExtensionB 20000-2A6DF",
      "CJKUnifiedIdeographsExtensionC 2A700-2B73F",
      "CJKUnifiedIdeographsExtensionD 2B740-2B81F",
      "CJKUnifiedIdeographsExtensionE 2B820-2CEAF",
      "CJKUnifiedIdeographsExtensionF 2CEB0-2EBEF",
      "CJKUnifiedIdeographsExtensionI 2EBF0-2EE5F",
      "CJKCompatibilityIdeographsSupplement 2F800-2FA1F",
      "CJKUnifiedIdeographsExtensionG 30000-3134F",
      "CJKUnifiedIdeographsExtensionH 31350-323AF",
      "CJKUnifiedIdeographsExtensionJ 323B0-3347F",
      "Seal 3D000-3FC3F",
      "Tags E0000-E007F",
      "VariationSelectorsSupplement E0100-E01EF",
      "PrivateUse F0000-FFFFD",
      "SupplementaryPrivateUseArea-A F0000-FFFFF",
      "PrivateUse 100000-10FFFD",
      "SupplementaryPrivateUseArea-B 100000-10FFFF"
    };
    final HashMap<String, int[][]> ranges = new HashMap<>();
    for(final String block : blocks) {
      final String[] entry = Strings.split(block, ' ');
      ranges.merge(entry[0], new int[][] { range(entry[1]) }, (old, add) -> merge(old, add));
    }
    ranges.forEach((name, rng) -> {
      BLOCKS.put("\\p{Is" + name + '}', charRanges(rng));
      BLOCKS.put("\\P{Is" + name + '}', charRanges(invert(rng)));
    });

    // script extensions (ScriptExtensions.txt, Unicode 16.0): code points and script aliases
    final String[] scx = {
      "00B7 Avst Cari Copt Dupl Elba Geor Glag Gong Goth Grek Hani Latn Lydi Mahj Perm Shaw",
      "02BC Beng Cyrl Deva Latn Lisu Thai Toto",
      "02C7 Bopo Latn",
      "02C9-02CB Bopo Latn",
      "02CD Latn Lisu",
      "02D7 Latn Thai",
      "02D9 Bopo Latn",
      "0300 Cher Copt Cyrl Grek Latn Perm Sunu Tale",
      "0301 Cher Cyrl Grek Latn Osge Sunu Tale Todr",
      "0302 Cher Cyrl Latn Tfng",
      "0303 Glag Latn Sunu Syrc Thai",
      "0304 Aghb Cher Copt Cyrl Goth Grek Latn Osge Syrc Tfng Todr",
      "0305 Copt Elba Glag Goth Kana Latn",
      "0306 Cyrl Grek Latn Perm",
      "0307 Copt Dupl Hebr Latn Perm Syrc Tale Tfng Todr",
      "0308 Armn Cyrl Dupl Goth Grek Hebr Latn Perm Syrc Tale",
      "0309 Latn Tfng",
      "030A Dupl Latn Syrc",
      "030B Cher Cyrl Latn Osge",
      "030C Cher Latn Tale",
      "030D Latn Sunu",
      "030E Ethi Latn",
      "0310 Latn Sunu",
      "0311 Cyrl Latn Todr",
      "0313 Grek Latn Perm Todr",
      "0320 Latn Syrc",
      "0323 Cher Dupl Kana Latn Syrc",
      "0324 Cher Dupl Latn Syrc",
      "0325 Latn Syrc",
      "032D Latn Sunu Syrc",
      "032E Latn Syrc",
      "0330 Cher Latn Syrc",
      "0331 Aghb Cher Goth Latn Sunu Thai",
      "0342 Grek",
      "0345 Grek",
      "0358 Latn Osge",
      "035E Aghb Latn Todr",
      "0363-036F Latn",
      "0374-0375 Copt Grek",
      "0483 Cyrl Perm",
      "0484 Cyrl Glag",
      "0485-0486 Cyrl Latn",
      "0487 Cyrl Glag",
      "0589 Armn Geor Glag",
      "060C Arab Gara Nkoo Rohg Syrc Thaa Yezi",
      "061B Arab Gara Nkoo Rohg Syrc Thaa Yezi",
      "061C Arab Syrc Thaa",
      "061F Adlm Arab Gara Nkoo Rohg Syrc Thaa Yezi",
      "0640 Adlm Arab Mand Mani Ougr Phlp Rohg Sogd Syrc",
      "064B-0655 Arab Syrc",
      "0660-0669 Arab Thaa Yezi",
      "0670 Arab Syrc",
      "06D4 Arab Rohg",
      "0951 Beng Deva Gran Gujr Guru Knda Latn Mlym Orya Shrd Taml Telu Tirh",
      "0952 Beng Deva Gran Gujr Guru Knda Latn Mlym Orya Taml Telu Tirh",
      "0964 Beng Deva Dogr Gong Gonm Gran Gujr Guru Knda Mahj Mlym Nand Onao Orya Sind Sinh " +
        "Sylo Takr Taml Telu Tirh",
      "0965 Beng Deva Dogr Gong Gonm Gran Gujr Gukh Guru Knda Limb Mahj Mlym Nand Onao Orya " +
        "Sind Sinh Sylo Takr Taml Telu Tirh",
      "0966-096F Deva Dogr Kthi Mahj",
      "09E6-09EF Beng Cakm Sylo",
      "0A66-0A6F Guru Mult",
      "0AE6-0AEF Gujr Khoj",
      "0BE6-0BF3 Gran Taml",
      "0CE6-0CEF Knda Nand Tutg",
      "1040-1049 Cakm Mymr Tale",
      "10FB Geor Glag Latn",
      "16EB-16ED Runr",
      "1735-1736 Buhd Hano Tagb Tglg",
      "1802-1803 Mong Phag",
      "1805 Mong Phag",
      "1CD0 Beng Deva Gran Knda",
      "1CD1 Deva",
      "1CD2 Beng Deva Gran Knda",
      "1CD3 Deva Gran Knda",
      "1CD4 Deva",
      "1CD5-1CD6 Beng Deva",
      "1CD7 Deva Shrd",
      "1CD8 Beng Deva",
      "1CD9 Deva Shrd",
      "1CDA Deva Knda Mlym Orya Taml Telu",
      "1CDB Deva",
      "1CDC-1CDD Deva Shrd",
      "1CDE-1CDF Deva",
      "1CE0 Deva Shrd",
      "1CE1 Beng Deva",
      "1CE2-1CE8 Deva",
      "1CE9 Deva Nand",
      "1CEA Beng Deva",
      "1CEB-1CEC Deva",
      "1CED Beng Deva",
      "1CEE-1CF1 Deva",
      "1CF2 Beng Deva Gran Knda Mlym Nand Orya Sinh Telu Tirh Tutg",
      "1CF3 Deva Gran",
      "1CF4 Deva Gran Knda Tutg",
      "1CF5-1CF6 Beng Deva",
      "1CF7 Beng",
      "1CF8-1CF9 Deva Gran",
      "1CFA Nand",
      "1DC0-1DC1 Grek",
      "1DF8 Cyrl Latn Syrc",
      "1DFA Syrc",
      "202F Latn Mong Phag",
      "204F Adlm Arab",
      "205A Cari Geor Glag Hung Lyci Orkh",
      "205D Cari Grek Hung Mero",
      "20F0 Deva Gran Latn",
      "2E17 Copt Latn",
      "2E30 Avst Orkh",
      "2E31 Avst Cari Geor Hung Kthi Lydi Samr",
      "2E3C Dupl",
      "2E41 Adlm Arab Hung",
      "2E43 Cyrl Glag",
      "2FF0-2FFF Hani Tang",
      "3001 Bopo Hang Hani Hira Kana Mong Yiii",
      "3002 Bopo Hang Hani Hira Kana Mong Phag Yiii",
      "3003 Bopo Hang Hani Hira Kana",
      "3006 Hani",
      "3008-3009 Bopo Hang Hani Hira Kana Mong Tibt Yiii",
      "300A-300B Bopo Hang Hani Hira Kana Lisu Mong Tibt Yiii",
      "300C-3011 Bopo Hang Hani Hira Kana Yiii",
      "3013 Bopo Hang Hani Hira Kana",
      "3014-301B Bopo Hang Hani Hira Kana Yiii",
      "301C-301F Bopo Hang Hani Hira Kana",
      "302A-302D Bopo Hani",
      "3030 Bopo Hang Hani Hira Kana",
      "3031-3035 Hira Kana",
      "3037 Bopo Hang Hani Hira Kana",
      "303C-303D Hani Hira Kana",
      "303E-303F Hani",
      "3099-309C Hira Kana",
      "30A0 Hira Kana",
      "30FB Bopo Hang Hani Hira Kana Yiii",
      "30FC Hira Kana",
      "3190-319F Hani",
      "31C0-31E5 Hani",
      "31EF Hani Tang",
      "3220-3247 Hani",
      "3280-32B0 Hani",
      "32C0-32CB Hani",
      "32FF Hani",
      "3358-3370 Hani",
      "337B-337F Hani",
      "33E0-33FE Hani",
      "A66F Cyrl Glag",
      "A700-A707 Hani Latn",
      "A830-A832 Deva Dogr Gujr Guru Khoj Knda Kthi Mahj Mlym Modi Nand Shrd Sind Takr Tirh Tutg",
      "A833-A835 Deva Dogr Gujr Guru Khoj Knda Kthi Mahj Modi Nand Shrd Sind Takr Tirh Tutg",
      "A836-A837 Deva Dogr Gujr Guru Khoj Kthi Mahj Modi Sind Takr Tirh",
      "A838 Deva Dogr Gujr Guru Khoj Kthi Mahj Modi Shrd Sind Takr Tirh",
      "A839 Deva Dogr Gujr Guru Khoj Kthi Mahj Modi Sind Takr Tirh",
      "A8F1 Beng Deva Tutg",
      "A8F3 Deva Taml",
      "A92E Kali Latn Mymr",
      "A9CF Bugi Java",
      "FD3E-FD3F Arab Nkoo",
      "FDF2 Arab Thaa",
      "FDFD Arab Thaa",
      "FE45-FE46 Bopo Hang Hani Hira Kana",
      "FF61-FF65 Bopo Hang Hani Hira Kana Yiii",
      "FF70 Hira Kana",
      "FF9E-FF9F Hira Kana",
      "10100-10101 Cpmn Cprt Linb",
      "10102 Cprt Linb",
      "10107-10133 Cprt Lina Linb",
      "10137-1013F Cprt Linb",
      "102E0-102FB Arab Copt",
      "10AF2 Mani Ougr",
      "11301 Gran Taml",
      "11303 Gran Taml",
      "1133B-1133C Gran Taml",
      "11FD0-11FD1 Gran Taml",
      "11FD3 Gran Taml",
      "1BCA0-1BCA3 Dupl",
      "1D360-1D371 Hani",
      "1F250-1F251 Hani"
    };
    final int sl = scx.length;
    SCX_RANGES = new int[sl][];
    SCX_SCRIPTS = new String[sl][];
    for(int s = 0; s < sl; s++) {
      final String[] entry = Strings.split(scx[s], ' ');
      SCX_RANGES[s] = range(entry[0]);
      SCX_SCRIPTS[s] = Arrays.stream(entry, 1, entry.length).map(Escape::javaScript).
        toArray(String[]::new);
    }
  }

  /** Image. */
  private final String img;

  /**
   * Constructor.
   * @param img image string
   */
  private Escape(final String img) {
    this.img = img;
  }

  /**
   * Creates a regular expression from the given escape sequence.
   * @param esc escape sequence
   * @return regular expression
   */
  public static RegExp get(final String esc) {
    if(isScript(esc)) return script(esc);
    final CharRange[] rng = BLOCKS.get(esc);
    return rng != null ? new CharClass(new CharGroup(rng, false), null) : new Escape(java(esc));
  }

  /**
   * Translates the given escape into character ranges if possible.
   * @param esc escape sequence
   * @return array of regular expressions suitable for char groups
   */
  public static RegExp[] inGroup(final String esc) {
    if(isScript(esc)) return new RegExp[] { script(esc) };
    final CharRange[] rng = BLOCKS.get(esc);
    return rng != null ? rng : new RegExp[] { new Escape(java(esc)) };
  }

  /**
   * Checks if the given category escape refers to a known category, block or script.
   * @param esc category escape sequence
   * @return result of check
   */
  public static boolean valid(final String esc) {
    if(BLOCKS.containsKey(esc)) return true;
    final Matcher m = CATEGORY.matcher(esc.substring(3, esc.length() - 1));
    return m.matches() && (m.group(1) == null || javaScript(m.group(1)) != null);
  }

  /**
   * Gets the character escaped by the given single escape.
   * @param single single-char escape sequence
   * @return escaped char
   */
  public static char getCp(final String single) {
    return switch(single.charAt(1)) {
      case 'n' -> '\n';
      case 'r' -> '\r';
      case 't' -> '\t';
      default  -> single.charAt(1);
    };
  }

  /**
   * Returns the Java name of a Unicode script.
   * @param name value name or alias of the Unicode script property (title-cased)
   * @return Java name, empty string for a script without characters (can be {@code null})
   */
  public static String javaScript(final String name) {
    return switch(name) {
      // unknown to Java
      case "Katakana_Or_Hiragana", "Hrkt" -> "";
      case "Qaac" -> "COPTIC";
      case "Qaai" -> "INHERITED";
      // the value name is SignWriting
      case "Signwriting" -> null;
      default -> {
        try {
          yield Character.UnicodeScript.forName(name).name();
        } catch(final IllegalArgumentException ex) {
          yield null;
        }
      }
    };
  }

  /**
   * Escapes code points for use in character ranges.
   * @param cp code point
   * @return char representation
   */
  static char[] escape(final int cp) {
    return switch(cp) {
      case '[', ']', '-', '\\', '^', '&' -> new char[] { '\\', (char) cp };
      case '\n' -> new char[] { '\\', 'n' };
      case '\r' -> new char[] { '\\', 'r' };
      case '\t' -> new char[] { '\\', 't' };
      // adjacent surrogates would be parsed as a single code point
      default -> Character.getType(cp) == Character.SURROGATE ?
        ("\\x{" + Integer.toHexString(cp) + '}').toCharArray() : Character.toChars(cp);
    };
  }

  @Override
  int minLength() {
    return 1;
  }

  @Override
  void toRegEx(final StringBuilder sb) {
    sb.append(img);
  }

  /**
   * Returns the Java representation of an escape sequence.
   * @param esc escape sequence
   * @return Java representation
   */
  private static String java(final String esc) {
    return switch(esc.charAt(1)) {
      case 'i' -> INITIAL;
      case 'I' -> NOT_INITIAL;
      case 'c' -> CHAR;
      case 'C' -> NOT_CHAR;
      case 's' -> SPACE;
      case 'S' -> NOT_SPACE;
      case 'd' -> DIGIT;
      case 'D' -> NOT_DIGIT;
      case 'w' -> WORD;
      case 'W' -> NOT_WORD;
      default  -> esc;
    };
  }

  /**
   * Checks if the given escape sequence refers to a Unicode script or script extension.
   * @param esc escape sequence
   * @return result of check
   */
  private static boolean isScript(final String esc) {
    return esc.startsWith("Script", 3);
  }

  /**
   * Converts a Unicode script or script extension escape sequence to Java syntax.
   * @param esc escape sequence
   * @return escape sequence
   */
  private static Escape script(final String esc) {
    final String name = javaScript(esc.substring(esc.indexOf('=') + 1, esc.length() - 1));
    final boolean pos = esc.charAt(1) == 'p';
    if(name.isEmpty()) return new Escape(pos ? NONE : ALL);
    final boolean ext = esc.startsWith("Script_", 3);
    if(!ext) return new Escape(esc.substring(0, 3) + "sc=" + name + '}');

    // \p: script minus listed characters not extended by it, plus listed characters extended by it
    final Character.UnicodeScript script = Character.UnicodeScript.valueOf(name);
    final ArrayList<int[]> extended = new ArrayList<>(), excluded = new ArrayList<>();
    for(int s = 0; s < SCX_RANGES.length; s++) {
      final int[] rng = SCX_RANGES[s];
      if(Strings.eq(name, SCX_SCRIPTS[s])) {
        extended.add(rng);
      } else {
        for(int cp = rng[0]; cp <= rng[1]; cp++) {
          if(Character.UnicodeScript.of(cp) == script) excluded.add(new int[] { cp, cp });
        }
      }
    }
    final String sub = guarded(excluded), add = guarded(extended);
    String regex = "\\p{sc=" + name + '}';
    if(!sub.isEmpty()) regex = '[' + regex + "&&[^" + sub + "]]";
    if(!add.isEmpty()) regex = '[' + regex + add + ']';
    return new Escape(pos ? regex : "[^" + regex + ']');
  }

  /**
   * Serializes ascending code point ranges as a class guarded by their total range.
   * @param ranges ranges
   * @return class, or empty string if no ranges are given
   */
  private static String guarded(final List<int[]> ranges) {
    if(ranges.isEmpty()) return "";
    final int[][] total = { { ranges.getFirst()[0], ranges.getLast()[1] } };
    return '[' + serialize(total) + "&&[" + serialize(ranges.toArray(int[][]::new)) + "]]";
  }

  /**
   * Parses a hexadecimal code point range ({@code XXXX} or {@code XXXX-YYYY}).
   * @param range range string
   * @return range
   */
  private static int[] range(final String range) {
    final String[] cps = Strings.split(range, '-');
    return new int[] { Integer.parseInt(cps[0], 16), Integer.parseInt(cps[cps.length - 1], 16) };
  }

  /**
   * Converts code point ranges to character ranges.
   * @param ranges ranges
   * @return character ranges
   */
  private static CharRange[] charRanges(final int[][] ranges) {
    return Arrays.stream(ranges).map(r -> new CharRange(r[0], r[1])).toArray(CharRange[]::new);
  }

  /**
   * Merges codepoint ranges.
   * @param rss ranges
   * @return merged ranges
   */
  private static int[][] merge(final int[][]... rss) {
    final ArrayList<int[]> ranges = new ArrayList<>();
    for(final int[][] rs : rss) Collections.addAll(ranges, rs);
    ranges.sort(Comparator.comparingInt(o -> o[0]));
    for(int i = 0; i < ranges.size(); i++) {
      final int[] rng = ranges.get(i);
      while(i + 1 < ranges.size()) {
        final int[] rng2 = ranges.get(i + 1);
        if(rng2[0] - rng[1] > 1) break;
        rng[1] = rng2[1];
        ranges.remove(i + 1);
      }
    }
    return ranges.toArray(int[][]::new);
  }

  /**
   * Inverts code point ranges.
   * @param rng ranges
   * @return inverted ranges
   */
  private static int[][] invert(final int[][] rng) {
    int start = Character.MIN_CODE_POINT;
    final ArrayList<int[]> ranges = new ArrayList<>();
    for(final int[] in : rng) {
      if(in[0] - 1 >= start) ranges.add(new int[] { start, in[0] - 1 });
      start = in[1] + 1;
    }
    if(start <= Character.MAX_CODE_POINT) ranges.add(new int[] { start, Character.MAX_CODE_POINT });
    return ranges.toArray(int[][]::new);
  }

  /**
   * Serializes the given ranges to a character class.
   * @param ranges ranges to serialize
   * @return character class
   */
  private static String serialize(final int[][] ranges) {
    final StringBuilder sb = new StringBuilder().append('[');
    for(final int[] rng : ranges) {
      sb.append(escape(rng[0]));
      if(rng[1] != rng[0]) sb.append('-').append(escape(rng[1]));
    }
    return sb.append(']').toString();
  }
}
