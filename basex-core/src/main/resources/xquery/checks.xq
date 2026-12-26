(:~
 : Checks the XQuery files of a project.
 :
 : The files are described with inspect:code. The descriptions are the children of a 'project'
 : element and have an additional 'path' attribute. Additional checks are evaluated with this
 : element as context value. All checks return 'problem' elements with the attributes 'path',
 : 'line', 'column' and 'level' (error, warning, info), and the message as text.
 :
 : @author BaseX Team, BSD License
 :)

(:~ Paths of the XQuery files. :)
declare variable $files as xs:string* external;

(:~ Descriptions of all files. :)
declare variable $project as element(project) := element project {
  for $file in $files
  return try {
    <module path='{ $file }'>{ inspect:code($file)/(@*, node()) }</module>
  } catch * {
    <module path='{ $file }'>
      <error line='1' column='1' code='{ local-name-from-QName($err:code) }'>{
        $err:description
      }</error>
    </module>
  }
};
(:~ Descriptions by path. :)
declare variable $modules as map(xs:string, element(module)) := map:build(
  $project/module, fn { @path }
);
(:~ Declarations by path and expanded name. :)
declare variable $declarations as map(xs:string, map(xs:string, element()*)) := map:for-each(
  $modules, fn($path, $module) {
    map:entry($path, map:build($module/(function | record | type | variable), key#1, fn { . }))
  }
) => map:merge();
(:~ Imported files by path of the importing file and module URI (empty string: unknown file). :)
declare variable $imports as map(xs:string, map(xs:string, xs:string*)) := map:for-each(
  $modules, fn($path, $module) {
    map:entry($path, map:build(
      for $import in $module/import
      for $location in ($import/location ! string(), ''[empty($import/location)])
      return { 'uri': string($import/@uri), 'file': file($location, $path) },
      fn { ?uri }, fn { ?file }
    ))
  }
) => map:merge();
(:~ Paths of all files that are directly or indirectly imported by an imported file. :)
declare variable $reachable as map(xs:string, xs:string*) := map:build(
  distinct-values($imports?*?*)[.], (), fn { reachable(., map:build(.)) }
);

(:~ Namespace of functions that are declared in main modules. :)
declare variable $LOCAL := 'http://www.w3.org/2005/xquery-local-functions';
(:~ Namespaces of built-in functions. :)
declare variable $BUILT-IN := inspect:static-context((), 'namespaces')?*[. != $LOCAL];
(:~ Namespace of error variables. :)
declare variable $ERROR := 'http://www.w3.org/2005/xqt-errors';

(:~
 : Returns the key of a declaration or reference.
 : @param $node declaration or reference
 : @return key
 :)
declare function key(
  $node  as element()
) as xs:string {
  let $kind := if (name($node) = 'variable' or $node/@kind = 'variable') then '$' else ''
  return `{ $kind }Q{{{ $node/@uri }}}{ $node/@local }`
};

(:~
 : Returns the path of an imported file.
 : @param $location location of the import
 : @param $path path of the importing file
 : @return path, or empty string if the file is not part of the project
 :)
declare function file(
  $location  as xs:string,
  $path      as xs:string
) as xs:string {
  let $file := try {
    if ($location) then file:resolve-path($location, file:parent($path)) else ''
  } catch * { '' }
  let $normalized := translate($file, '\', '/')
  return if (map:contains($modules, $normalized)) then $normalized else ''
};

(:~
 : Creates a problem.
 : @param $node node with a position
 : @param $level level
 : @param $message message
 : @return problem
 :)
declare function problem(
  $node     as element(),
  $level    as xs:string,
  $message  as xs:string
) as element(problem) {
  <problem path='{ $node/ancestor-or-self::module/@path }' line='{ $node/@line }'
    column='{ $node/@column }' level='{ $level }'>{ $message }</problem>
};

(:~
 : Checks if a function can be called with the specified number of arguments.
 : @param $declaration function, record or type
 : @param $arity number of arguments
 : @return result of check
 :)
declare function accepts(
  $declaration  as element(),
  $arity        as xs:integer
) as xs:boolean {
  not($declaration/@arity) or $arity >= $declaration/@min-arity and $arity <= $declaration/@arity
};

(:~
 : Checks if a declaration is private.
 : @param $declaration declaration
 : @return result of check
 :)
declare function private(
  $declaration  as element()
) as xs:boolean {
  exists($declaration/annotation[@name = 'private' and @uri = 'http://www.w3.org/2012/xquery'])
};

(:~
 : Returns the most similar name.
 : @param $name name
 : @param $candidates candidates
 : @return string to be appended to a message
 :)
declare function similar(
  $name        as xs:string,
  $candidates  as xs:string*
) as xs:string {
  let $best := (
    for $candidate in distinct-values($candidates)
    let $similarity := string:levenshtein($name, $candidate)
    where $similarity > 0.6 and $candidate != $name
    order by $similarity descending
    return $candidate
  )[1]
  return if (exists($best)) then ` (maybe: { $best })` else ''
};

(:~
 : Reports syntax errors, and files that could not be read.
 : @return problems
 :)
declare function errors() as element(problem)* {
  for $error in $modules?*/error
  return problem($error, 'error', $error)
};

(:~
 : Reports unknown functions and variables, wrong numbers of arguments and private declarations.
 : @return problems
 :)
declare function references() as element(problem)* {
  for $module in $modules?*
  let $path := string($module/@path), $own := $declarations($path), $imported := $imports($path)
  for $reference in $module//reference[@kind = ('function', 'variable')]
  let $uri := string($reference/@uri), $key := key($reference)
  let $function := $reference/@kind = 'function'
  let $name := (if ($function) then '' else '$') || $reference/@name
  let $files := $imported($uri)
  return switch () {
    case contains($reference/@name, ':') and not($uri) return
      problem($reference, 'error', 'Unknown namespace prefix: ' || $name)
    (: error variables are implicitly declared, imported files may be unknown :)
    case $uri = $ERROR or $files = '' return ()
    default return (
      (: declarations of the current file and imported files :)
      let $others := $files ! $declarations(.)($key)
      let $visible := ($own($key), $others[not(private(.))])
      return switch () {
        case $function return (
          let $arity := xs:integer($reference/@arity)
          where not(some $declaration in $visible satisfies accepts($declaration, $arity))
          return switch () {
            case exists($visible) return
              problem($reference, 'error', `{ $name }: { $arity } arguments supplied, {
                string-join(distinct-values($visible/@arity), ' or ') } expected`)
            case exists($others) return problem($reference, 'error', $name || ' is private')
            default return built-in($reference, $uri, $arity, $name, $module)
          }
        )
        case exists($visible) return ()
        case exists($others) return problem($reference, 'error', $name || ' is private')
        case not($uri) or $uri = ($LOCAL, $module/@uri) or map:contains($imported, $uri) return (
          let $names := ($own?*, $files ! $declarations(.)?*)[self::variable]/@local
          return problem($reference, 'error', `Unknown variable: { $name }{
            similar($reference/@local, $names) }`)
        )
        default return
          problem($reference, 'error', 'Unknown variable or missing import: ' || $name)
      }
    )
  }
};

(:~
 : Checks a reference to a function that is not declared in the project.
 : @param $reference reference
 : @param $uri namespace URI
 : @param $arity number of arguments
 : @param $name name
 : @param $module module
 : @return problem
 :)
declare function built-in(
  $reference  as element(reference),
  $uri        as xs:string,
  $arity      as xs:integer,
  $name       as xs:string,
  $module     as element(module)
) as element(problem)? {
  let $qname := QName($uri, $reference/@local)
  (: functions without namespace would be found in this query :)
  let $exists := fn($arity) { $uri and exists(function-lookup($qname, $arity)) }
  where not($exists($arity))
  let $arities := (0 to 10)[$exists(.)]
  return switch () {
    case exists($arities) return
      problem($reference, 'error', `{ $name }: { $arity } arguments supplied, { string-join(
        distinct-values(($arities[1], $arities[last()])), ' to ') } expected`)
    case not($uri) or $uri = ($LOCAL, $module/@uri) or
      map:contains($imports($module/@path), $uri) return (
      let $names := ($declarations($module/@path)?*, $imports($module/@path)($uri)[.] !
        $declarations(.)?*)[not(self::variable)][string(@uri) = $uri]/@local
      return problem($reference, 'error', `Unknown function: { $name }#{ $arity }{
        similar($reference/@local, $names) }`)
    )
    case $uri = $BUILT-IN return
      problem($reference, 'error', `Unknown function: { $name }#{ $arity }`)
    case $uri = $modules?*/@uri return
      problem($reference, 'error', 'Missing import: ' || $name)
    (: functions of external libraries, Java classes :)
    default return ()
  }
};

(:~
 : Reports imported files that do not exist, and circular imports.
 : @return problems
 :)
declare function imports() as element(problem)* {
  for $module in $modules?*
  let $path := string($module/@path)
  for $import in $module/import
  for $location in $import/location
  let $file := file($location, $path)
  return switch () {
    case $file != '' return
      if ($path = $reachable($file)) { problem($import, 'info', 'Circular import: ' || $location) }
    case matches($location, '^\w\w+:') return ()
    case try {
      file:exists(file:resolve-path($location, file:parent($path)))
    } catch * { false() } return ()
    default return problem($import, 'error', 'File does not exist: ' || $location)
  }
};

(:~
 : Returns the paths of all files that are directly or indirectly imported by files.
 : @param $new paths of files whose imports have not been visited yet
 : @param $all paths of all files that have been found
 : @return paths, including the supplied ones
 :)
declare function reachable(
  $new  as xs:string*,
  $all  as map(xs:string, xs:string)
) as xs:string* {
  if (empty($new)) then map:keys($all) else (
    let $next := distinct-values($new ! $imports(.)?*[.])[not(map:contains($all, .))]
    return reachable($next, map:merge(($all, map:build($next))))
  )
};

(:~
 : Reports public functions of library modules that are not referenced in the project.
 : @return problems
 :)
declare function unused() as element(problem)* {
  let $used := $modules?*//reference[@kind = 'function'] ! key(.) => distinct-values()
  let $keys := map:build($used)
  for $function in $modules?*[@uri]/function
  (: functions with annotations may be called by the processor :)
  where empty($function/annotation[not(@name = 'updating')])
  where not(map:contains($keys, key($function)))
  return problem($function, 'info',
    `Function is not used: { $function/@name }#{ $function/@arity }`)
};

(:~
 : Evaluates a query with additional checks.
 : @param $path path of the query
 : @return problems
 :)
declare function check(
  $path  as xs:string
) as element(problem)* {
  try {
    let $result := xquery:eval(xs:anyURI($path), { '': $project }, { 'pass': true() })
    return if ($result instance of element(problem)*) then $result else (
      <problem path='{ $path }' line='1' column='1'
        level='error'>Query must return 'problem' elements.</problem>
    )
  } catch * {
    (: the error may have been raised in an imported module (URL: error without position) :)
    let $module := $err:module[. and not(starts-with(., 'file:'))] otherwise $path
    return <problem path='{ $module }' line='{ $err:line-number }'
      column='{ $err:column-number }' level='error'>{ $err:description }</problem>
  }
};

for $problem in (
  errors(), references(), imports(), unused(),
  $files[ends-with(., '.check.xq')] ! check(.)
)
order by $problem/@path, number($problem/@line), number($problem/@column)
return $problem
