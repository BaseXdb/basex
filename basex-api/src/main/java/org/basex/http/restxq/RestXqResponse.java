package org.basex.http.restxq;

import static jakarta.servlet.http.HttpServletResponse.*;
import static org.basex.http.web.WebText.*;
import static org.basex.util.Token.*;

import java.io.*;
import java.util.*;

import jakarta.servlet.http.*;

import org.basex.core.*;
import org.basex.http.*;
import org.basex.http.web.*;
import org.basex.io.out.*;
import org.basex.io.serial.*;
import org.basex.query.*;
import org.basex.query.expr.*;
import org.basex.query.iter.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.query.value.node.*;
import org.basex.query.value.seq.*;
import org.basex.query.value.type.*;
import org.basex.util.http.*;

/**
 * This class creates a new HTTP response.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class RestXqResponse extends WebResponse {
  /** HTTP connection. */
  private final HTTPConnection conn;

  /** Singleton (can be {@code null}). */
  private RestXqSingleton singleton;
  /** Function. */
  private RestXqFunction func;
  /** Status code (can be {@code null}). */
  private Integer status;
  /** Explicitly assigned content type (can be {@code null}). */
  private String contentType;
  /** Explicitly assigned headers. */
  private final ArrayList<Map.Entry<String, String>> headers = new ArrayList<>();
  /** Previous values of the headers that have been assigned to the response. */
  private final TreeMap<String, Collection<String>> previous =
      new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

  /**
   * Constructor.
   * @param conn HTTP connection
   */
  public RestXqResponse(final HTTPConnection conn) {
    super(conn.context);
    this.conn = conn;
  }

  @Override
  protected Expr[] init(final WebFunction function, final Object data)
      throws QueryException, IOException {

    qc = function.module.qc(ctx, function.function);
    qc.jc().type(RESTXQ);
    qc.jc().listed = true;
    ctx.setExternal(conn.requestCtx);

    final RestXqFunction rxf = (RestXqFunction) function;
    func = new RestXqFunction(rxf.function, rxf.module, qc, rxf.index);
    final MainOptions mopts = new MainOptions(ctx.options);
    func.parseAnnotations(mopts);

    if(func.singleton != null) {
      singleton = new RestXqSingleton(conn, func.singleton, qc);
    }
    return func.bind(data, conn, qc, mopts);
  }

  @Override
  public Response serialize(final boolean body) throws QueryException, IOException {
    ArrayOutput cache = singleton != null ? new ArrayOutput() : null;
    final MediaType type;
    boolean response;

    qc.register(ctx);
    try {
      qc.optimize();

      // evaluate query
      final ResultIter iter = new ResultIter(qc.iter());
      Item item = iter.next();
      response = item != null;

      boolean head = true;

      // handle special cases
      if(response(item)) {
        // custom response
        build((XNode) item);
        item = iter.next();
        head = item != null;
      }
      if(head && func.methods.size() == 1 && func.methods.contains(Method.HEAD.name()))
        throw func.error(HEAD_METHOD);
      // materialized result (e.g. of updating queries): reject misplaced responses in advance
      final Value value = iter.eagerValue();
      if(value != null) {
        final long size = value.size();
        for(long i = 1; i < size; i++) {
          if(response(value.itemAt(i))) throw func.error(RESPONSE_FIRST);
        }
      }

      // single map or array: output as JSON, cache result to report values that JSON rejects
      final boolean single = item != null && iter.finished();
      final SerializerOptions so = single ? func.sopts.json(item.seqType()) : func.sopts;
      if(so != func.sopts) cache = new ArrayOutput();

      // initialize serializer
      conn.sopts(so);
      // several items: same type as empty result
      type = item != null ? so.mediaType(single ? item : Empty.VALUE) : null;
      if(cache == null) {
        head(type);
        conn.timing(qc.info);
      }

      // serialize result
      if(item != null && body) {
        final OutputStream out = cache != null ? cache : conn.response.getOutputStream();
        try(Serializer ser = Serializer.get(out, so)) {
          for(; item != null; item = qc.next(iter)) {
            if(response(item)) throw func.error(RESPONSE_FIRST);
            ser.serialize(item);
          }
        } catch(final IOException ex) {
          // serialization error: can be handled by error functions
          if(ex instanceof final QueryIOException qe) throw qe.getCause();
          // client has disconnected: stop the query
          qc.stop();
          throw ex;
        }
      }
    } catch(final QueryException ex) {
      reset();
      throw ex;
    } finally {
      if(cache != null) conn.timing(qc.info);
    }

    // write cached result: nothing is assigned to the response if serialization fails
    if(cache != null) {
      head(type);
      final int size = (int) cache.size();
      if(size > 0) conn.response.getOutputStream().write(cache.buffer(), 0, size);
    }

    return status != null ? Response.CUSTOM :
      response ? Response.STANDARD : Response.NONE;
  }

  @Override
  public void finish() {
    if(qc != null) {
      qc.close();
      qc.unregister(ctx);
    }
    if(singleton != null) singleton.unregister();
  }

  /**
   * Assigns the headers, the content type and the status to the response.
   * @param type media type of the result (can be {@code null})
   * @throws IOException I/O exception
   */
  private void head(final MediaType type) throws IOException {
    for(final Map.Entry<String, String> header : headers) {
      final String name = header.getKey(), value = header.getValue();
      final boolean first = previous.putIfAbsent(name,
          new ArrayList<>(conn.response.getHeaders(name))) == null;
      // multiple Set-Cookie headers must be added one by one
      if(name.equalsIgnoreCase(HTTPText.SET_COOKIE) || !first) {
        conn.response.addHeader(name, value);
      } else {
        conn.response.setHeader(name, value);
      }
    }
    // an explicitly assigned content type is sent unchanged
    if(contentType != null) {
      conn.response.setContentType(contentType);
    } else if(type != null) {
      conn.initResponse(type);
    }
    if(status != null) {
      final int s = status;
      conn.log(s, s == 302 ? HTTPText.LOCATION + ": " +
        conn.response.getHeader(HTTPText.LOCATION) : "");
      conn.status(s, null, null);
    }
  }

  /**
   * Discards the headers and the content type that have been assigned to the response.
   */
  private void reset() {
    final HttpServletResponse response = conn.response;
    if(response.isCommitted()) return;

    final TreeMap<String, Collection<String>> map = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    for(final String name : response.getHeaderNames()) {
      map.put(name, new ArrayList<>(response.getHeaders(name)));
    }
    map.remove(HTTPText.CONTENT_TYPE);
    previous.forEach((name, values) -> {
      if(name.equalsIgnoreCase(HTTPText.SET_COOKIE)) {
        // the session may have been created later: only discard cookies of the function
        headers.forEach(header -> map.get(name).remove(header.getValue()));
      } else {
        map.put(name, values);
      }
    });
    // single headers cannot be removed in all servlet containers
    response.reset();
    map.forEach((name, values) -> {
      for(final String value : values) {
        if(!response.getHeaders(name).contains(value)) response.addHeader(name, value);
      }
    });
  }

  /**
   * Checks if the specified item is a response element.
   * @param item item (can be {@code null})
   * @return result of check
   */
  private static boolean response(final Item item) {
    return item != null && item.type == NodeType.ELEMENT && T_REST_RESPONSE.matches((XNode) item);
  }

  /**
   * Processes a response element and assigns the serialization parameters.
   * @param response response element
   * @throws QueryException query exception
   */
  private void build(final GNode response) throws QueryException {
    // don't allow attributes
    final GNode attr = response.attributeIter().next();
    if(attr != null) throw func.error(UNEXP_NODE_X, attr);

    // parse response and serialization parameters
    final SerializerOptions sopts = func.sopts;
    for(final GNode node : response.childIter()) {
      // process http:response element
      if(T_HTTP_RESPONSE.matches(node)) {
        // check status (other attributes are ignored)
        final byte[] sta = ((XNode) node).attribute(Q_STATUS);
        if(sta != null) {
          // the status code is validated as in web:error
          final int code = toInt(sta);
          if(!HTTPText.validStatus(code)) {
            throw QueryError.WEB_STATUS_X.get(func.function.info, sta);
          }
          status = code;
        }

        for(final GNode gchild : node.childIter()) {
          final XNode child = (XNode) gchild;
          // process http:header elements
          if(T_HTTP_HEADER.matches(child)) {
            final byte[] name = child.attribute(Q_NAME), value = child.attribute(Q_VALUE);
            if(name != null && value != null) {
              final String n = string(name), v = string(value);
              if(n.equalsIgnoreCase(HTTPText.CONTENT_TYPE)) {
                contentType = v;
              } else {
                headers.add(Map.entry(n,
                    n.equalsIgnoreCase(HTTPText.LOCATION) ? conn.resolve(v) : v));
              }
            }
          } else {
            throw func.error(UNEXP_NODE_X, child);
          }
        }
      } else if(T_OUTPUT_SERIAL.matches(node)) {
        // parse output:serialization-parameters
        sopts.assign(node, func.function.info);
      } else {
        throw func.error(UNEXP_NODE_X, node);
      }
    }
    if(status == null) status = SC_OK;

    // set content type and serialize data
    if(contentType != null) sopts.set(SerializerOptions.MEDIA_TYPE, contentType);
  }
}
