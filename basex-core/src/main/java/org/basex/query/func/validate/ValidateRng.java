package org.basex.query.func.validate;

import static org.basex.query.QueryError.*;

import java.io.*;
import java.util.*;

import org.basex.io.*;
import org.basex.query.*;
import org.basex.query.value.*;
import org.basex.query.value.item.*;
import org.basex.util.*;

/**
 * Function implementation.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public class ValidateRng extends ValidateFn {
  @Override
  public Value value(final QueryContext qc) throws QueryException {
    return check(qc);
  }

  @Override
  public final ArrayList<ErrorInfo> errors(final QueryContext qc) throws QueryException {
    return validate(new Validation() {
      @Override
      void validate() throws IOException, QueryException {
        final String missing = ExternalLib.JING.missing();
        if(missing != null) throw BASEX_CLASSPATH_X_X.get(info, definition.name, missing);

        final IO input = read(toNodeOrAtomItem(arg(0), false, qc), arg(0), null);
        final Item schema = toNodeOrAtomItem(arg(1), false, qc);
        final boolean compact = toBooleanOrFalse(arg(2), qc);

        // detect format of schema input
        IO schm;
        try {
          schm = read(schema, arg(1), null);
        } catch(final QueryException ex) {
          // compact schema: treat string as input
          if(!compact || !schema.type.isStringOrUntyped()) throw ex;
          schm = new IOContent(schema.string(info));
        }

        try {
          RngValidator.validate(input, schm, compact, this);
        } catch(final Exception ex) {
          throw VALIDATE_ERROR_X.get(info, Util.rootException(ex));
        }
      }
    });
  }
}
