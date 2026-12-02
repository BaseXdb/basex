# Security Policy

## Supported versions

Security fixes go into `main` and are shipped with the next release. Please make sure the issue can be reproduced with the [latest release](https://basex.org/download/) or a recent snapshot.

## Reporting a vulnerability

Please do **not** use the issue tracker, the mailing list or other public channels. Report vulnerabilities privately via [GitHub’s private vulnerability reporting](https://github.com/BaseXdb/basex/security/advisories/new).

Please include:

* the BaseX and Java versions,
* the affected component (e.g. client/server, REST, RESTXQ, WebDAV, DBA),
* the permissions of the user involved (none, read, write, admin),
* a minimal reproducer and the impact you see.

We will confirm the report, keep you informed about the fix and credit you in the advisory unless you prefer otherwise.

## What counts as a vulnerability

BaseX is a database and a general-purpose XQuery processor. Users with admin permissions are fully trusted: their queries can access the file system, start processes and call Java code. Applications that evaluate untrusted queries must restrict the permissions of the executing user.

Examples of valid reports:

* a user gains permissions or data access beyond the assigned ones (e.g. a read user modifies a database, or reaches admin-only functions),
* authentication of the client/server protocol, REST, WebDAV or DBA can be bypassed,
* a request to a RESTXQ, REST or WebDAV service reads or writes files outside the intended directories,
* remote code execution without admin permissions.

Not considered vulnerabilities:

* behavior that requires admin permissions, including the documented features of the File, Process and Java modules,
* applications that evaluate untrusted queries as admin, or protect DBA or the HTTP services with weak credentials,
* resource exhaustion through expensive queries; use the `TIMEOUT` option and the JVM memory settings,
* issues in third-party dependencies that are not reachable through BaseX.
