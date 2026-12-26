(:~
 : Utility functions.
 :
 : @author Christian Grün, BaseX Team, BSD License
 :)
module namespace utils = 'dba/lib/utils';

import module namespace config = 'dba/lib/config' at 'config.xqm';

(:~ WebSocket attribute: id of the job that runs for the current connection. :)
declare variable $utils:JOB := 'dba-job';

(:~ Request parameters that state what a page shows; see utils:dispatch. :)
declare %private variable $utils:SELECTION := ('name', 'path', 'resource', 'dir');

(:~ Suffixes of XQuery files, in the order of IO.XQSUFFIXES. :)
declare variable $utils:XQUERY-SUFFIXES := ('xq', 'xqm', 'xqy', 'xql', 'xqu', 'xquery', 'xpath');

(:~ Regular expression for XQuery files. :)
declare variable $utils:XQUERY-REGEX := `\.({ string-join($utils:XQUERY-SUFFIXES, '|') })$`;

(:~ Regular expression for the file names of backups. :)
declare variable $utils:BACKUP-ZIP-REGEX := '^(.*)-(\d{4}-\d\d-\d\d)-(\d\d)-(\d\d)-(\d\d)\.zip$';

(:~ Action of a page, as returned for the request parameters; see utils:dispatch. :)
declare record utils:action(
  run     as %updating fn() as item()*,
  params  as map(*)?,
  (: parameters of the page if the action fails; by default, the ones it succeeds with :)
  failed  as map(*)?,
  info    as xs:string?
);

(:~ Value that an editor shows, and what can be done with it. :)
declare record utils:editor(
  exists    as xs:boolean,
  text      as xs:string,
  editable  as xs:boolean,
  note      as xs:string?,
  xml       as xs:boolean?,
  image     as xs:boolean?
);

(:~
 : Parses a query.
 : @param  $query  query string
 : @param  $uri    base URI
 : @return parse result
 :)
declare function utils:query-parse(
  $query  as xs:string,
  $uri    as xs:string
) as element() {
  xquery:parse($query, {
    'base-uri': $uri,
    'plan'    : false(),
    'pass'    : true()
  })
};

(:~
 : Evaluates a query, considering the configured limits.
 : @param  $query  query string
 : @param  $noun   what the query supplies, as named in the error for a missing one
 : @return result
 :)
declare function utils:evaluate(
  $query  as xs:string?,
  $noun   as xs:string := 'value'
) as item()* {
  (: an empty sequence is supplied as (); an empty field was left out :)
  if (normalize-space($query)) then (
    xquery:eval($query, (), { config:limits(), 'pass': true() })
  ) else (
    error((), `No { $noun } was supplied.`)
  )
};

(:~
 : Serializes a value as the expression that yields it again, so that what is shown can be
 : stored back.
 : @param  $value  value
 : @return expression text, and whether it was truncated
 :)
declare function utils:expression(
  $value  as item()*
) as map(*) {
  let $max := config:get($config:MAXCHARS)
  (: what holds further values is laid out over several lines :)
  let $serialized := serialize($value, {
    'method': 'adaptive', 'typed': true(), 'indent': true(), 'limit': $max * 2 + 1
  })
  (: a single item is an expression of its own: the parentheses that the expression method puts
     around every sequence are dropped for it. A truncated text has lost its closing one, and is
     left as it is :)
  let $text := if (count($value) = 1 and starts-with($serialized, '(') and
      ends-with($serialized, ')')) then (
    substring($serialized, 2, string-length($serialized) - 2)
  ) else (
    $serialized
  )
  let $truncated := string-length($text) > $max
  return {
    'text': substring($text, 1, $max),
    'truncated': $truncated
  }
};

(:~
 : Returns a value as the expression that yields it again.
 : @param  $value  value
 : @return expression, and the reason why it cannot be edited
 :)
declare function utils:value(
  $value  as item()*
) as map(*) {
  let $expression := utils:expression($value)
  return if ($expression?truncated) then (
    { 'text': '', 'note': 'Value too large to show; supply a new one.' }
  ) else (
    { 'text': $expression?text, 'note': '' }
  )
};

(:~
 : Returns what an editor shows, and what can be done with it.
 : @param  $text     text the editor shows
 : @param  $reasons  reasons why the value cannot be edited, as sentence fragments
 : @return properties: whether the value can be edited, the reason why it cannot, and its text
 :)
declare function utils:editable(
  $text     as xs:string,
  $reasons  as xs:string*
) as utils:editor {
  (: everything that speaks against editing is stated in one note; a value that nothing
     speaks against is edited in place :)
  {
    'exists'  : true(),
    'editable': empty($reasons),
    'text'    : $text,
    'note'    : `Read-only: { string-join($reasons, '; ') }.`[exists($reasons)]
  }
};

(:~
 : Serializes the beginning of a value: what is shown of it where a whole one has no room.
 : @param  $value  value
 : @param  $max    maximum number of characters
 : @return string
 :)
declare function utils:preview(
  $value  as item()*,
  $max    as xs:integer
) as xs:string {
  (: serialize more characters than requested, because limit represents number of bytes :)
  utils:chop(serialize($value, { 'method': 'basex', 'limit': $max * 2 + 1 }), $max)
};

(:~
 : Sends a message to the client of the current WebSocket connection.
 : @param  $message  message
 :)
declare function utils:ws-send(
  $message  as map(*)
) as empty-sequence() {
  ws:send(serialize($message, { 'method': 'json' }), ws:id())
};

(:~
 : Renders a panel and pushes it to the client, optionally with the value of its editor.
 : @param  $id        id of the panel
 : @param  $contents  panel contents
 : @param  $value     properties of the editor value: its text, and whether it can be edited
 :)
declare function utils:ws-panel(
  $id        as xs:string,
  $contents  as element()*,
  $value     as utils:editor? := ()
) as empty-sequence() {
  (: the panel is named by the block it is filled into, so that the client needs no table of
     its own to tell one from another. Empty contents hide the panel, which is why the message
     is sent even then :)
  utils:ws-send({
    'type': if (exists($value)) then 'editor' else 'panel',
    'id'  : $id,
    'html': utils:html($contents),
    $value ! { 'text': ?text, 'editable': ?editable, 'note': ?note }
  })
};

(:~
 : Serializes nodes as the HTML that the client inserts into a panel.
 : @param  $nodes  nodes
 : @return HTML
 :)
declare function utils:html(
  $nodes  as node()*
) as xs:string {
  serialize($nodes, { 'method': 'html' })
};

(:~
 : Logs an error of a WebSocket connection and reports it to the client.
 : @param  $category  category of the connection
 : @param  $message   error message
 :)
declare function utils:ws-error(
  $category  as xs:string,
  $message   as xs:string
) as empty-sequence() {
  (: the log keeps the full text, the client is sent the code and its description :)
  admin:write-log(`{ $category }: { $message }`, 'DBA'),
  let $text := replace($message, '\s*Stack Trace:.*', '', 's')
  let $line := tokenize($text, '\n')[starts-with(., '[')]
  return utils:ws-send({ 'type': 'error', 'message': head($line) otherwise $text })
};

(:~
 : Starts a job that pushes the outcome of a query to the client, and registers both jobs for the
 : current connection.
 : @param  $id    id of the job to wait for
 : @param  $run   number of the run (echoed to the client, which drops outdated results)
 : @param  $chop  chop the serialized result
 :)
declare function utils:ws-start(
  $id    as xs:string,
  $run   as xs:integer,
  $chop  as xs:boolean
) as empty-sequence() {
  let $maxchars := config:get($config:MAXCHARS)
  (: the reader is registered as well: it must be gone before the ID is assigned again :)
  return ws:set(ws:id(), $utils:JOB, {
    'reader': ws:eval(fn() {
      job:wait($id),
      (: the information is read first: fetching the result discards the cached job :)
      let $info := job:info($id)
      return {
        try {
          (: the job returns a serialized result; the bytes of a binary one are shown as text :)
          let $result := job:result($id)
          let $string := if ($result instance of xs:string) then (
            $result
          ) else (
            serialize($result, { 'method': 'basex' })
          )
          return {
            'type'  : 'result',
            'run'   : $run,
            'result': if ($chop) then utils:chop($string, $maxchars) else $string,
            { 'items': xs:integer($info?result?items) }[exists($info)]
          }
        } catch * {
          {
            'type'   : 'error',
            'run'    : $run,
            'message': $err:description,
            'line'   : $err:line-number,
            'column' : $err:column-number
          }
        },
        { 'info': utils:html(utils:query-info($info)), 'time': $info?timing?total }[exists($info)]
      }
    (: named after the query: the name cannot be taken by another job of the DBA :)
    }, (), { 'id': $id || '/reader', 'serializer': { 'method': 'json' } }),
    'query': $id
  })
};

(:~
 : Returns the name with which a key is displayed.
 : @param  $key  key
 : @return name
 :)
declare %private function utils:title(
  $key  as xs:string
) as xs:string {
  string-join(tokenize($key, '-') ! utils:capitalize(.), ' ')
};

(:~
 : Renders the query information of a job.
 : @param  $info  query information
 : @return sections
 :)
declare function utils:query-info(
  $info  as map(*)
) as element(dl) {
  <dl class='query-info'>{
    for key $key value $value in $info
    return (
      <dt>{ utils:title($key) }:</dt>,
      <dd>{
        switch () {
          case $value instance of map(*) return <ul>{
            for key $name value $entry in $value return <li>{ utils:title($name) }: { $entry }</li>
          }</ul>
          case $value instance of array(map(*)) return <ul>{
            for $entry in $value?*
            return <li>{
              string-join(
                for key $name value $item in $entry return `{ utils:title($name) }: { $item }`, ', '
              )
            }</li>
          }</ul>
          case $value instance of array(*) return <ul>{ $value?* ! <li>{ . }</li> }</ul>
          default return <pre>{ $value }</pre>
        }
      }</dd>
    )
  }</dl>
};

(:~
 : Stops the jobs that run for the current connection.
 : @param  $query  also stop the query. A query that is left running keeps its result cached,
 :                 and can be watched and read in the activity view
 :)
declare function utils:ws-stop(
  $query  as xs:boolean := true()
) as empty-sequence() {
  (: the reader is always stopped: once the connection is gone, it has nothing left to push
     its outcome to :)
  let $jobs := ws:get(ws:id(), $utils:JOB)
  return (
    ws:delete(ws:id(), $utils:JOB),
    (: wait for the jobs to be unregistered before new ones are started :)
    for $id in ($jobs?reader, $jobs?query[$query])
    return (job:remove($id), job:wait($id))
  )
};

(:~
 : Returns an ID for a job with the specified label.
 : @param  $label  label of the job
 : @return job ID
 :)
declare function utils:job-id(
  $label  as xs:string
) as xs:string {
  (: the connection completes the name: a name is only reserved once the job starts, so two
     connections that choose the same one at the same time would collide. A connection starts
     one job at a time, and gives up the name before it asks for the next one.
     The prefix of a connection id is a constant; only its number identifies the connection :)
  `dba:{ $label }-{ replace(ws:id(), '^websocket', '') }`
};

(:~
 : Returns the options for running a query as job.
 : @param  $label     label of the job
 : @param  $base-uri  base URI against which the query resolves relative paths
 : @param  $indent    indent the serialized result
 : @return options
 :)
declare function utils:job-options(
  $label     as xs:string,
  $base-uri  as xs:string?,
  $indent    as xs:boolean
) as map(*) {
  {
    config:limits(),
    { 'cache': true(), 'id': utils:job-id($label) },
    { 'base-uri': $base-uri }[$base-uri],
    (: serialize more characters than requested, because limit represents number of bytes :)
    'serializer': {
      'limit' : config:get($config:MAXCHARS) * 2 + 1,
      'indent': $indent,
      'method': 'basex'
    }
  }
};

(:~
 : Returns the entries of the shown pages.
 : @param  $entries  all entries
 : @param  $page     number of shown pages
 : @param  $sort     sort key
 : @param  $presort  key of the order the entries are already sorted by
 : @return entries to display
 :)
declare function utils:slice(
  $entries  as item()*,
  $page     as xs:integer,
  $sort     as xs:string,
  $presort  as xs:string? := ()
) as item()* {
  (: while a table is being sorted, all entries are returned: sorting and slicing are then
     performed by the table itself :)
  if ($page and (not($sort) or $sort = $presort)) then (
    subsequence($entries, 1, min(($page * $config:ROWS, $config:MAX-SHOWN)))
  ) else (
    $entries
  )
};

(:~
 : Chops a string result to the maximum number of allowed characters.
 : @param  $string  string
 : @param  $max     maximum number of characters
 : @return string
 :)
declare function utils:chop(
  $string  as xs:string,
  $max     as xs:integer
) as xs:string {
  if (string-length($string) > $max) then (
    substring($string, 1, $max) || '...'
  ) else (
    $string
  )
};

(:~
 : Resolves a relative path against a base directory.
 : @param  $dir   base directory
 : @param  $name  relative path
 : @return resolved native path, located within the base directory
 :)
declare function utils:safe-path(
  $dir   as xs:string,
  $name  as xs:string
) as xs:string {
  (: guards file access against path traversal, independent of the servlet container: a path
     that escapes the base is a bad request, never a file :)
  (: the base ends with a separator: a name is resolved within it, even if it does not exist,
     and a sibling whose name starts with the same characters is not taken for a part of it :)
  let $sep := file:dir-separator()
  let $base := file:resolve-path($dir) ! (if (ends-with(., $sep)) then . else . || $sep)
  let $path := file:resolve-path($name, $base)
  return if (starts-with($path, $base)) then (
    $path
  ) else (
    web:error(400, 'Invalid path: ' || $name)
  )
};

(:~
 : Resolves a file of the file panel: the directory the client supplies, and a name below it.
 : @param  $dir   directory supplied by the client (empty: use the default)
 : @param  $name  relative path
 : @return resolved native path, located within the directory
 :)
declare function utils:file-path(
  $dir   as xs:string?,
  $name  as xs:string
) as xs:string {
  (: the two belong together, so that the traversal guard cannot be skipped by resolving apart :)
  utils:safe-path(config:files-dir($dir), $name)
};

(:~
 : Returns the files of an upload: a form parameter is a map of names and contents if files
 : were chosen, and anything else if none were.
 : @param  $value  value of the form parameter
 : @return files, keyed by their name
 :)
declare function utils:files(
  $value  as item()*
) as map(*) {
  head($value[. instance of map(*)]) otherwise {}
};

(:~
 : Returns the selected files of a directory as a download; see utils:archive.
 : @param  $page     page the files belong to
 : @param  $dir      directory of the files
 : @param  $names    names of the files
 : @param  $noun     noun for a single file in the message that none was selected
 : @param  $archive  name of the archive, without suffix
 : @return rest response and binary data, or redirection
 :)
declare function utils:download(
  $page     as xs:string,
  $dir      as xs:string,
  $names    as xs:string*,
  $noun     as xs:string,
  $archive  as xs:string
) as item()+ {
  let $paths :=
    for $name in $names
    let $path := utils:safe-path($dir, $name)
    where file:is-file($path)
    return $path
  return utils:archive($page, {}, $noun, $paths ! file:name(.),
    fn() { $paths ! file:read-binary(.) }, $archive)
};

(:~
 : Returns named contents as a download, or redirects to the page if there are none or it fails.
 : @param  $page      page the contents belong to
 : @param  $params    query parameters of the page
 : @param  $noun      noun for a single entry in the message that none was selected
 : @param  $names     names of the entries
 : @param  $contents  function that returns the contents of the entries
 : @param  $archive   name of the archive, without suffix
 : @return rest response and binary data, or redirection
 :)
declare function utils:archive(
  $page      as xs:string,
  $params    as map(*),
  $noun      as xs:string,
  $names     as xs:string*,
  $contents  as fn() as item()*,
  $archive   as xs:string
) as item()+ {
  if (empty($names)) then (
    utils:outcome($page, $params, { 'error': `No { $noun } was selected.` })
  ) else (
    (: a single entry is downloaded as it is, several are packed into an archive :)
    try {
      if (count($names) = 1) then (
        utils:attachment($names, $contents())
      ) else (
        utils:attachment($archive || '.zip', archive:create($names, $contents()))
      )
    } catch * {
      utils:outcome($page, $params, { 'error': 'Download failed: ' || $err:description })
    }
  )
};

(:~
 : Returns data as a downloadable attachment.
 : @param  $name  name of the file
 : @param  $data  data of the file
 : @param  $type  media type; derived from the name if none is supplied
 : @return rest response and file content
 :)
declare function utils:attachment(
  $name  as xs:string,
  $data  as item()*,
  $type  as xs:string? := ()
) as item()+ {
  web:response-header(
    { 'media-type': $type otherwise web:content-type($name) },
    (: the name is encoded: a resource path may contain spaces, commas and characters outside
       ASCII, all of which a bare name would truncate or misrepresent :)
    { 'Content-Disposition': "attachment; filename*=UTF-8''" || encode-for-uri($name) }
  ),
  $data
};

(:~
 : Returns data that the browser shows in place, such as the image of a preview.
 : @param  $data  data
 : @param  $type  media type
 : @return rest response and data
 :)
declare function utils:inline(
  $data  as item()*,
  $type  as xs:string
) as item()+ {
  web:response-header(
    { 'media-type': $type },
    (: the data may change under the same address, and an opened SVG must not run scripts :)
    { 'Cache-Control': 'no-store', 'Content-Security-Policy': 'sandbox' }
  ),
  $data
};

(:~
 : Returns the label of a store or a cache, whose default one is named by the empty string.
 : @param  $name  name
 : @return label
 :)
declare function utils:label(
  $name  as xs:string
) as xs:string {
  $name[.] otherwise '(default)'
};

(:~
 : Returns an info message for the specified items: a single item is named, others are counted.
 : @param  $items   items
 : @param  $name    name of item (singular form)
 : @param  $action  action label (past tense)
 : @return message
 :)
declare function utils:info(
  $items   as item()*,
  $name    as xs:string,
  $action  as xs:string
) as xs:string {
  let $count := count($items)
  return if ($count = 1) then (
    `{ utils:capitalize($name) } “{ $items }” was { $action }.`
  ) else (
    `{ utils:count($count, $name) } were { $action }.`
  )
};

(:~
 : Returns a noun in the form that a number requires.
 : @param  $count  number of items
 : @param  $noun   name of item (singular form)
 : @return noun
 :)
declare function utils:plural(
  $count  as xs:integer,
  $noun   as xs:string
) as xs:string {
  (: a noun that ends with a consonant and y is pluralized with -ies :)
  if ($count = 1) then $noun else replace($noun, 'y$', 'ie') || 's'
};

(:~
 : Returns how many items there are, and what they are called.
 : @param  $count  number of items
 : @param  $noun   name of item (singular form)
 : @return count and noun
 :)
declare function utils:count(
  $count  as xs:integer,
  $noun   as xs:string
) as xs:string {
  `{ $count } { utils:plural($count, $noun) }`
};

(:~
 : Returns the message of an error that stopped a query: where it happened, and what it says.
 : @param  $module       module (can be {@code null})
 : @param  $line         line number (can be {@code null})
 : @param  $column       column number (can be {@code null})
 : @param  $description  error description (can be {@code null})
 : @return message
 :)
declare function utils:error-message(
  $module       as xs:string?,
  $line         as xs:integer?,
  $column       as xs:integer?,
  $description  as xs:string?
) as xs:string {
  `Stopped at { $module }, { $line }/{ $column }:{ char('\n') }{ $description }`
};

(:~
 : Capitalizes a string.
 : @param  $string  string
 : @return capitalized string
 :)
declare function utils:capitalize(
  $string  as xs:string
) as xs:string {
  upper-case(substring($string, 1, 1)) || substring($string, 2)
};

(:~
 : Returns the redirection that reports the outcome of an action.
 : @param  $page     page the action belongs to
 : @param  $params   query parameters of the target page
 : @param  $message  outcome: an 'info' or an 'error' entry; empty if there is nothing to report
 : @return redirection
 :)
declare function utils:outcome(
  $page     as xs:string,
  $params   as map(*),
  $message  as map(*)?
) as element(rest:response) {
  (: every action ends in one of these, whether it is run by the dispatcher or by an endpoint
     of its own: the page it belongs to, with what it did or why it failed :)
  web:redirect('/dba/' || $page, map:merge(($params, $message)))
};

(:~
 : Runs an action and redirects to the page it belongs to.
 : @param  $page    page the action belongs to
 : @param  $action  function that takes the request parameters and returns the action
 :)
declare %updating function utils:dispatch(
  $page    as xs:string,
  $action  as fn(map(*)) as utils:action
) {
  (: a single action is passed: the locks of a request are derived from all code it can reach,
     so a request that touches no database must not reach the actions of others :)
  (: an action can fail before it runs: a parameter that is evaluated is reported like the
     update it was meant for, not as a server error :)
  let $args := request:parameter-map()
  let $target := try {
    $action($args)
  } catch * {
    $err:description
  }
  (: an info message is shown if the action succeeds, the error description if it fails :)
  return if ($target instance of xs:string) then (
    (: what was selected when the request was sent stays selected :)
    let $selection := map:filter($args, fn($key, $value) {
      $key = $utils:SELECTION and count($value) = 1 and $value != ''
    })
    return update:output(utils:outcome($page, $selection, { 'error': $target }))
  ) else (
    let $params := $target?params otherwise {}
    let $run := $target?run
    return try {
      updating $run(),
      update:output(utils:outcome($page, $params, { 'info': $target?info }[$target?info]))
    } catch * {
      update:output(utils:outcome($page, $target?failed otherwise $params,
        { 'error': $err:description }))
    }
  )
};
