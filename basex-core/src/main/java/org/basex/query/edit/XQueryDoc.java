package org.basex.query.edit;

import java.util.*;
import java.util.regex.*;

import org.basex.query.func.inspect.*;
import org.basex.util.*;

/**
 * This class adapts the parameter tags of a documentation comment to the signature of a function.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
final class XQueryDoc {
  /** Description of a new comment or tag. */
  static final String TODO = " TODO";
  /** Prefix of a line, followed by its contents. */
  private static final Pattern LINE = Pattern.compile("(\\s*:?\\s*)([^\\s:].*)");
  /** Parameter tag: prefix, start, name, description. */
  private static final Pattern PARAM =
    Pattern.compile("(?s)(\\s*:?\\s*)(@param\\s+\\$?)(\\S+?)([:,]?(?:\\s.*)?)");

  /**
   * Documentation tag.
   * @param prefix prefix of a parameter tag (empty for other tags)
   * @param start start of a parameter tag, or the complete text of another tag
   * @param param name of the parameter (empty for other tags)
   * @param desc description of the parameter
   */
  private record Tag(String prefix, String start, String param, String desc) { }

  /** Hidden constructor. */
  private XQueryDoc() { }

  /**
   * Adds missing parameter tags, fixes their order, and removes those of unknown parameters.
   * @param doc documentation comment
   * @param params names of the parameters
   * @param start start of a new parameter tag
   * @return new comment, or the supplied one if nothing needs to be changed
   */
  static String update(final String doc, final List<String> params, final String start) {
    final String body = doc.substring(3, doc.length() - 2);
    final String content = body.replaceFirst("\n?[ \t]*\\z", "");
    final String[] lines = content.split("\n");

    final String prefix = Arrays.stream(lines).skip(1).map(LINE::matcher).
      filter(Matcher::matches).map(line -> line.group(1)).findFirst().orElse(" : ");

    // split the comment into its description and its tags
    final StringJoiner desc = new StringJoiner("\n");
    final ArrayList<String> texts = new ArrayList<>();
    for(int l = 0; l < lines.length; l++) {
      final Matcher line = LINE.matcher(lines[l]);
      // the tags start with a known one: a description may contain names of attributes
      if(line.matches() && line.group(2).startsWith("@") && (!texts.isEmpty() || Token.eq(
        Token.token(line.group(2).replaceAll("^@|\\W.*$", "")), Inspect.DOC_TAGS))) {
        texts.add((l > 0 ? line.group(1) : prefix) + line.group(2));
      } else if(texts.isEmpty()) {
        desc.add(lines[l]);
      } else {
        texts.add(texts.removeLast() + '\n' + lines[l]);
      }
    }
    final ArrayList<Tag> tags = new ArrayList<>();
    for(final String text : texts) {
      final Matcher param = PARAM.matcher(text);
      tags.add(param.matches() ? new Tag(param.group(1), param.group(2), param.group(3),
        param.group(4)) : new Tag("", text, "", ""));
    }
    final List<Tag> old = tags.stream().filter(tag -> !tag.param.isEmpty()).toList();
    // parameter tags inside other lines cannot be assigned safely
    if(content.split("@param", -1).length - 1 != old.size()) return doc;

    final List<Tag> unknown = old.stream().filter(tag -> !params.contains(tag.param)).toList();
    final List<String> missing = params.stream().filter(param ->
      !Checks.any(old, tag -> tag.param.equals(param))).toList();
    // a missing parameter replaces the only unknown one, or is formatted like existing ones
    final boolean renamed = unknown.size() == 1 && missing.size() == 1;
    // do not lose descriptions that are attached to a name
    if(!Checks.all(unknown, tag -> XMLToken.isNCName(Token.token(tag.param)))) return doc;
    // do not lose descriptions if several parameters may have been renamed
    if(!renamed && !missing.isEmpty() && Checks.any(unknown, tag ->
      tag.desc.length() > 1 && !tag.desc.stripTrailing().equals(TODO)))
      return doc;
    final Tag added = renamed ? unknown.getFirst() :
      new Tag(prefix, old.isEmpty() ? start : old.getFirst().start, "", TODO);
    final ArrayList<Tag> list = new ArrayList<>();
    for(final String param : params) {
      if(missing.contains(param)) list.add(new Tag(added.prefix, added.start, param, added.desc));
      else for(final Tag tag : old) if(tag.param.equals(param)) list.add(tag);
    }
    if(list.equals(old)) return doc;

    // the first parameter keeps its position; otherwise, the parameters precede other tags
    final int pos = old.isEmpty() ? 0 : tags.indexOf(old.getFirst());
    tags.removeAll(old);
    tags.addAll(pos, list);

    // the description of a single line is moved to a new one
    final String text = desc.toString();
    final StringBuilder sb = new StringBuilder("(:~").append(lines.length > 1 || text.isBlank() ?
      text : '\n' + prefix + text.strip());
    for(final Tag tag : tags) {
      sb.append('\n').append(tag.prefix).append(tag.start).append(tag.param).append(tag.desc);
    }
    return sb.append(lines.length > 1 ? body.substring(content.length()) : "\n ").append(":)").
      toString();
  }
}
