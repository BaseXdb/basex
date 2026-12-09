package org.basex.gui.text;

import static org.basex.gui.text.XQueryOccurrences.*;
import static org.basex.util.Token.*;

import java.util.*;

/**
 * Resolves navigation occurrences by expanded name, arity and scope.
 *
 * @author BaseX Team, BSD License
 */
final class XQueryResolver {
  /** Namespace bindings. */
  final XQueryNames names;
  /** Names in source order. */
  final ArrayList<Occurrence> occurrences = new ArrayList<>();
  /** Declarations by expanded name. */
  private final HashMap<Key, ArrayList<Occurrence>> declared = new HashMap<>();

  /**
   * Constructor.
   * @param data analysis
   */
  XQueryResolver(final XQueryAnalysis data) {
    names = new XQueryNames(data);
    final HashSet<Integer> positions = new HashSet<>();
    for(final Occurrence use : data.occurrences) {
      if(!data.known(use.start(), use.end()) ||
          data.mode(use.start()) != SyntaxXQuery.CODE) continue;
      occurrences.add(use);
      if(use.declaration()) positions.add(use.start());
    }
    // Keep declarations whose headers have not reduced yet available while editing.
    final XQueryDeclarations fallback = new XQueryDeclarations(data);
    for(final Declaration declaration : fallback.values) {
      final int pos = declaration.pos();
      if(positions.contains(pos)) continue;
      final boolean variable = declaration.name().startsWith("$");
      occurrences.add(new Occurrence(variable ? Kind.VARIABLE : Kind.FUNCTION,
        declaration.name(), pos, pos + token(declaration.name()).length -
          (variable ? 1 : 0), true, 0, Integer.MAX_VALUE, -1, -1, false, false,
        fallback.records.contains(pos), null, pos));
    }
    occurrences.sort(Comparator.comparingInt(Occurrence::start));
    final ArrayList<Occurrence> records = new ArrayList<>();
    for(final Occurrence use : occurrences) {
      if(use.declaration() && use.record()) records.add(use);
    }
    for(final Occurrence record : records) {
      final Occurrence resolved = record(record, records, new HashSet<>());
      final int index = occurrences.indexOf(record);
      if(resolved == null) occurrences.remove(index);
      else occurrences.set(index, resolved);
    }
    for(final Occurrence use : occurrences) {
      if(use.declaration() && !names.key(use).computed())
        declared.computeIfAbsent(key(use), k -> new ArrayList<>()).add(use);
    }
  }

  /**
   * Includes the fields of locally declared parent records in constructor arities.
   * @param use record constructor
   * @param records record constructors
   * @param visiting visited records
   * @return constructor, or {@code null} if its fields are unknown
   */
  private Occurrence record(final Occurrence use, final List<Occurrence> records,
      final Set<Occurrence> visiting) {
    if(use.parent() == null) return use;
    if(!visiting.add(use)) return null;
    final Occurrence parent = new Occurrence(Kind.FUNCTION, use.parent(), use.start(), use.end(),
      false, 0, Integer.MAX_VALUE, -1, -1, false, false, true, null, use.limit());
    final XQueryNames.Name key = names.key(parent);
    for(final Occurrence candidate : records) {
      if(!names.key(candidate).equals(key)) continue;
      final Occurrence inherited = record(candidate, records, visiting);
      if(inherited == null) return null;
      return new Occurrence(use.kind(), use.name(), use.start(), use.end(), true, 0,
        Integer.MAX_VALUE, use.arity() + inherited.arity(), use.required() + inherited.required(),
        false, false, true, use.parent(), use.limit());
    }
    return null;
  }

  /**
   * Finds the occurrence at a cursor position, including the end of its name.
   * @param pos position
   * @return occurrence, or {@code null}
   */
  Occurrence at(final int pos) {
    int lo = 0, hi = occurrences.size();
    while(lo < hi) {
      final int mid = lo + hi >>> 1;
      if(occurrences.get(mid).start() <= pos) lo = mid + 1;
      else hi = mid;
    }
    if(lo == 0) return null;
    final Occurrence use = occurrences.get(lo - 1);
    return pos <= use.end() ? use : null;
  }

  /**
   * Finds declarations matching an occurrence, optionally restricted to module exports.
   * @param use occurrence
   * @param source namespace bindings of the occurrence
   * @param exported global declarations only
   * @return candidates
   */
  ArrayList<Occurrence> candidates(final Occurrence use, final XQueryNames source,
      final boolean exported) {
    final ArrayList<Occurrence> result = new ArrayList<>();
    final XQueryNames.Name name = source.key(use);
    if(name.computed()) return result;
    final ArrayList<Occurrence> list = declared.get(new Key(use.kind(), name));
    if(list != null) {
      for(final Occurrence declaration : list) {
        if(!exported || declaration.scopeStart() == 0 &&
            declaration.scopeEnd() == Integer.MAX_VALUE) result.add(declaration);
      }
    }
    return result;
  }

  /**
   * Resolves a local occurrence.
   * @param use occurrence
   * @return declaration, or {@code null}
   */
  Occurrence resolve(final Occurrence use) {
    if(use.declaration() || names.key(use).computed()) return null;
    final ArrayList<Occurrence> candidates = candidates(use, names, false);
    if(use.kind() == Kind.FUNCTION) return choose(use, candidates);
    if(use.kind() == Kind.TYPE) return candidates.isEmpty() ? null : candidates.getFirst();
    Occurrence found = null;
    for(final Occurrence declaration : candidates) {
      if(declaration.scopeStart() <= use.start() && declaration.scopeEnd() > use.start() &&
          (found == null || declaration.scopeStart() >= found.scopeStart())) found = declaration;
    }
    return found;
  }

  /**
   * Selects an exact arity, then defaults, then a lone declaration as in basex-lsp,
   * preferring complete declarations over unfinished ones.
   * @param use function occurrence
   * @param candidates declarations
   * @return declaration, or {@code null}
   */
  static Occurrence choose(final Occurrence use, final List<Occurrence> candidates) {
    final List<Occurrence> complete = candidates.stream().filter(c -> c.arity() >= 0).toList();
    final List<Occurrence> list = complete.isEmpty() ? candidates : complete;
    if(use.arity() >= 0) {
      for(final Occurrence declaration : list) {
        if(declaration.arity() == use.arity()) return declaration;
      }
      for(final Occurrence declaration : list) {
        if(fits(use, declaration)) return declaration;
      }
    }
    return list.size() == 1 ? list.getFirst() : null;
  }

  /**
   * Checks whether a call fits a declaration's parameter range.
   * @param use call
   * @param declaration declaration
   * @return result
   */
  static boolean fits(final Occurrence use, final Occurrence declaration) {
    return use.arity() >= declaration.required() && use.arity() <= declaration.arity();
  }

  /**
   * Returns the expanded identity of an occurrence.
   * @param use occurrence
   * @return key
   */
  private Key key(final Occurrence use) {
    return new Key(use.kind(), names.key(use));
  }

  /**
   * Identity including the name category.
   * @param kind category
   * @param name expanded name
   */
  private record Key(Kind kind, XQueryNames.Name name) { }
}
