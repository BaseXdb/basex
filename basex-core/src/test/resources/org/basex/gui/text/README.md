`definitions.json` mirrors basex-lsp's `test/shared/definitions.json`. Keep common
cases identical when updating either project; new cases should be shared upstream.
The Java tests use this checked-in copy and do not require a sibling checkout.

`|` marks the use; `‹…›` marks its declaration, including `$` for variables.
Offsets are compared in UTF-16 units, converting the GUI's UTF-8 byte offsets.
