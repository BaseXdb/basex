package org.basex.query.func.db;

import static org.basex.query.QueryError.*;
import static org.basex.util.Token.*;

import org.basex.core.*;
import org.basex.core.users.*;
import org.basex.data.*;
import org.basex.index.resource.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.expr.index.*;
import org.basex.query.expr.path.*;
import org.basex.query.func.*;
import org.basex.query.iter.*;
import org.basex.query.util.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.util.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public abstract class DbAccessFn extends StandardFunc {
  /** QName. */
  public static final QNm Q_BACKUP = new QNm("backup");
  /** QName. */
  static final QNm Q_SIZE = new QNm("size");
  /** QName. */
  static final QNm Q_DATE = new QNm("date");
  /** QName. */
  public static final QNm Q_DATABASE = new QNm("database");
  /** QName. */
  static final QNm Q_COMMENT = new QNm("comment");
  /** QName. */
  public static final QNm Q_RESOURCE = new QNm("resource");
  /** QName. */
  static final QNm Q_RESOURCES = new QNm("resources");
  /** QName. */
  static final QNm Q_CONTENT_TYPE = new QNm("content-type");
  /** QName. */
  static final QNm Q_MODIFIED_DATE = new QNm("modified-date");
  /** QName. */
  public static final QNm Q_DIR = new QNm("dir");
  /** QName. */
  static final QNm Q_TYPE = new QNm("type");
  /** QName. */
  static final QNm Q_PATH = new QNm("path");
  /** QName. */
  public static final QNm Q_SYSTEM = new QNm("system");

  /**
   * Evaluates an expression to a normalized database path.
   * @param expr expression
   * @param qc query context
   * @return normalized path
   * @throws QueryException query exception
   */
  final String toDbPath(final Expr expr, final QueryContext qc) throws QueryException {
    return toDbPath(toString(expr, qc));
  }

  /**
   * Evaluates an expression to a normalized database path.
   * @param expr expression
   * @param qc query context
   * @return normalized path, or {@code null} if the expression yields an empty sequence
   * @throws QueryException query exception
   */
  final String toDbPathOrNull(final Expr expr, final QueryContext qc) throws QueryException {
    final Item item = atomItem(expr, qc);
    return item.isEmpty() ? null : toDbPath(toString(item, expr));
  }

  /**
   * Converts a path to a normalized database path.
   * @param path input path
   * @return normalized path
   * @throws QueryException query exception
   */
  final String toDbPath(final String path) throws QueryException {
    final String norm = MetaData.normPath(path);
    if(norm == null) throw DB_PATH_X.get(info, path);
    return norm;
  }

  /**
   * Evaluates an expression to a database name.
   * @param expr expression
   * @param qc query context
   * @return name of database
   * @throws QueryException query exception
   */
  protected final String toName(final Expr expr, final QueryContext qc) throws QueryException {
    return toName(expr, false, DB_NAME_X, qc);
  }

  /**
   * Checks admin permissions.
   * @param name name of database
   * @param qc query context
   * @throws QueryException query exception
   */
  protected final void checkCreate(final String name, final QueryContext qc) throws QueryException {
    checkPerm(qc, Perm.ADMIN, name);
  }

  /**
   * Checks the permissions for creating or modifying backups.
   * @param name name of database or backup (empty string for general data)
   * @param qc query context
   * @throws QueryException query exception
   */
  protected final void checkBackup(final String name, final QueryContext qc) throws QueryException {
    checkPerm(qc, Perm.ADMIN, Databases.name(name));
  }

  @Override
  public boolean accept(final ASTVisitor visitor) {
    return dataLock(arg(0), false, writeLock(), visitor) && super.accept(visitor);
  }

  /**
   * Indicates if the addressed database will be modified.
   * @return result of check
   */
  protected boolean writeLock() {
    return hasUPD();
  }

  /**
   * Creates a resource element.
   * @param path path to resource
   * @param mdate modified date
   * @param size size
   * @param type resource type
   * @return resource node
   */
  static FNode resource(final String path, final long mdate, final long size,
      final ResourceType type) {

    final FBuilder elem = FElem.build(Q_RESOURCE).text(path);
    elem.attr(Q_TYPE, type);
    elem.attr(Q_CONTENT_TYPE, type.contentType(path));
    elem.attr(Q_MODIFIED_DATE, DateTime.format(mdate));
    elem.attr(Q_SIZE, size);
    return elem.finish();
  }

  /**
   * Performs the attribute function.
   * @param name name of attribute (can be empty sequence)
   * @param data data reference
   * @param ia index access
   * @param qc query context
   * @return iterator
   * @throws QueryException query exception
   */
  final Iter attribute(final Expr name, final Data data, final IndexAccess ia,
      final QueryContext qc) throws QueryException {

    // no attribute specified: return iterator
    final byte[] nm = toTokenOrNull(name, qc);
    if(nm == null) return ia.iter(qc);

    // parse and compile the name test
    final byte[] prefix = prefix(nm);
    final QNm qnm = qc.shared.qName(nm, prefix.length != 0 ? info.ns().uri(prefix) : null);

    // return empty sequence if test will yield no results
    final Test t = Test.get(Kind.ATTRIBUTE, qnm, NameTest.Scope.FULL, info.ns().elemNS());
    if(t.optimize(Kind.ATTRIBUTE, data) == null) return Empty.ITER;

    // wrap iterator with name test
    final Iter iter = ia.iter(qc);
    return new Iter() {
      @Override
      public Item next() throws QueryException {
        Item item;
        while((item = qc.next(iter)) != null) {
          if(item instanceof final XNode node && t.matches(node)) break;
        }
        return item;
      }
    };
  }
}
