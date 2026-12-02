# Contributing to BaseX

## Where to go

* **Questions, feature requests, unconfirmed bugs:** the [basex-talk](https://basex.org/open-source/) mailing list ([archive](https://www.mail-archive.com/basex-talk@mailman.uni-konstanz.de/)).
* **Confirmed, reproducible bugs:** the [issue tracker](https://github.com/BaseXdb/basex/issues/new?template=Bug.yml).
* **Security issues:** never in public – see the [security policy](SECURITY.md).
* **Documentation:** [docs.basex.org](https://docs.basex.org/); improvements are welcome.
* **XQuery 4.0 specifications and tests:** [qtspecs](https://github.com/qt4cg/qtspecs) and [qt4tests](https://github.com/qt4cg/qt4tests). If BaseX deviates from the specification, a BaseX issue is right; if the specification itself is unclear, please raise it there.

## Reporting bugs

A good report contains:

* the BaseX and Java versions,
* a minimal, self-contained reproducer: a query, a command script or an HTTP request that works on an empty database or with an inline document,
* the actual and the expected result.

## Building and running

JDK 21 and Maven are required. See the [README](../README.md) for the main classes and the Eclipse setup.

```bash
mvn install -DskipTests    # build all modules
mvn install                # build and run the JUnit tests
```

| Directory        | Contents                                                             |
|------------------|----------------------------------------------------------------------|
| `basex-core`     | Storage, indexes, XQuery processor, commands, GUI, client/server     |
| `basex-api`      | HTTP server: REST, RESTXQ, WebSockets                                |
| `basex-modules`  | Separate modules: DBA, WebDAV, Geo, Mail, SFTP, Chat demo            |
| `basex-examples` | Example code (not in the main build)                                 |
| `basex-tests`    | Long-running tests, W3C suite drivers (not in the main build)        |

## Pull requests

For anything beyond a small fix – new features, behavior changes, API changes – please discuss the idea on the mailing list or in an issue first. This saves both sides work.

* Keep a pull request focused on one change and base it on `main`.
* Add a JUnit test next to the existing tests of the affected code (e.g. `basex-core/src/test/java/…`). Bug fixes should come with a test that fails without the fix.
* Follow the existing code style. The Eclipse settings and the Checkstyle configuration are part of the sources (`basex-core/.settings`); Checkstyle warnings are printed during `mvn install`.
* Make sure `mvn install` passes.
* Describe what the change does and why, and link related issues.

## License

BaseX is released under the [BSD 3-Clause License](../LICENSE). By contributing, you agree that your contributions are licensed under the same terms.
