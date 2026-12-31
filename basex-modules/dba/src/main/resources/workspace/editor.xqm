(:~
 : Open and save the file of the editor.
 :
 : @author Christian Grün, BaseX Team, BSD License
 :)
module namespace dba = 'dba/editor';

import module namespace config = 'dba/lib/config' at '../lib/config.xqm';
import module namespace utils = 'dba/lib/utils' at '../lib/utils.xqm';

(:~
 : Returns the content of a file.
 : @param  $name  name of file
 : @param  $dir   directory of the file panel
 : @return content
 :)
declare
  %rest:path('/dba/editor-open')
  %rest:query-param('name', '{$name}')
  %rest:query-param('dir',  '{$dir}')
function dba:editor-open(
  $name  as xs:string,
  $dir   as xs:string?
) as xs:string {
  try {
    file:read-text(utils:file-path($dir, $name))
  } catch file:io-error {
    (: the client previews an image; any other error is reported :)
    if (starts-with(web:content-type($name), 'image/')) then (
      web:error(415, $err:description)
    ) else (
      error($err:code, $err:description, $err:value)
    )
  }
};

(:~
 : Returns a module that the document of the editor imports, for going to a definition in it. The
 : document is not read: the editor may hold changes, and it supplies what it imports.
 : The request comes without the user doing anything: nothing is asked of another host, and a
 : file that is too long for the editor is not read.
 : @param  $dir   directory of the document
 : @param  $base  base URI that the prolog of the document declares
 : @param  $hint  location hint of the import
 : @param  $path  for an import without hint: path of the module in the repository, without suffix
 : @param  $stamp stamp of the module that the client has already
 : @return directory, name and stamp of the module, and its content if the stamp is another one;
 :         an empty map if there is no such file
 :)
declare
  %rest:path('/dba/editor-module')
  %rest:query-param('dir',  '{$dir}')
  %rest:query-param('base', '{$base}')
  %rest:query-param('hint', '{$hint}')
  %rest:query-param('path', '{$path}')
  %rest:query-param('stamp', '{$stamp}')
  %output:method('json')
function dba:editor-module(
  $dir   as xs:string?,
  $base  as xs:string?,
  $hint  as xs:string?,
  $path  as xs:string?,
  $stamp as xs:string?
) as map(*) {
  (: as BaseX does with URI literals :)
  let $location := normalize-space($hint)
  let $declared := normalize-space($base)
  return try {
    let $directory := config:resolve-dir($dir)
    (: checked before anything is resolved, which would already access the host :)
    let $remote := some $uri in ($location, $declared) satisfies (
      exists(dba:share($uri)[not(. = dba:share($directory))]) or
      (: in a file URI, encoded slashes and backslashes become separators: they can name a host :)
      matches($uri, '^file:.*%(2f|5c)', 'i')
    )
    let $file := if ($location) then (
      if (not($remote)) { dba:hint-file($directory, $declared, $location) }
    ) else if ($path) {
      dba:repository-file($path)
    }
    return if (exists($file) and file:is-file($file) and file:size($file) <= config:get($config:MAXCHARS)) then (
      (: the native path is canonical: one file is not opened twice under two spellings :)
      let $native := file:path-to-native($file)
      let $current := string-join(($native, file:size($native), file:last-modified($native)), '|')
      return map:merge((
        {
          'dir': file:parent($native),
          'name': file:name($native),
          'stamp': $current
        },
        (: lazy items in maps are not cached by the try clause :)
        if (not($stamp = $current)) { { 'content': lazy:cache(file:read-text($native)) } }
      ))
    ) else {}
  } catch file:* {
    (: no valid path, a location that is no file, such as a web address, or no readable text :)
    {}
  }
};

(:~
 : Returns the host and share of a location that is on another host, written as a UNC path or
 : a file URI.
 : @param  $location  path or URI
 : @return host and share; nothing for a local location
 :)
declare %private function dba:share(
  $location  as xs:string?
) as xs:string? {
  let $path := lower-case(translate($location, '\', '/'))
  where matches($path, '^(//|file:(//|////+)[^/])') and not(matches($path, '^file://[a-z]:'))
  return string-join(tokenize(replace($path, '^(file:)?/+', ''), '/')[position() <= 2], '/')
};

(:~
 : Resolves a location hint as BaseX does: against the base URI of the document, which is its
 : location, or the declared one, itself relative to that location.
 : @param  $dir   directory of the document
 : @param  $base  declared base URI
 : @param  $hint  location hint
 : @return path of the file
 :)
declare %private function dba:hint-file(
  $dir   as xs:string,
  $base  as xs:string?,
  $hint  as xs:string
) as xs:string {
  (: an absolute hint does not depend on the base URI, which may be no file at all :)
  file:resolve-path($hint, if ($base and not(matches($hint, '^([a-z][a-z0-9+.\-]+:|[a-z]:|[/\\])', 'i'))) then (
    (: as in BaseX, the declared URI names a directory if it ends with a slash or a dot step;
       file:resolve-path also appends a slash to other existing directories :)
    let $path := replace(file:resolve-path($base, $dir), '[/\\]+$', '')
    return if (matches($base, '[./\\]$')) then $path || '/' else $path
  ) else $dir)
};

(:~
 : Returns the file of a module in the repository.
 : @param  $path  path of the module, without suffix
 : @return path of the file, if there is one
 :)
declare %private function dba:repository-file(
  $path  as xs:string
) as xs:string? {
  head(
    for $suffix in $utils:XQUERY-SUFFIXES
    let $file := utils:safe-path(db:option('repopath'), `{ $path }.{ $suffix }`)
    where file:is-file($file)
    return $file
  )
};

(:~
 : Returns the raw content of a file, for previewing it.
 : @param  $name  name of file
 : @param  $dir   directory of the file panel
 : @return rest response and binary data
 :)
declare
  %rest:GET
  %rest:path('/dba/file-raw')
  %rest:query-param('name', '{$name}')
  %rest:query-param('dir',  '{$dir}')
function dba:file-raw(
  $name  as xs:string,
  $dir   as xs:string?
) as item()+ {
  utils:inline(file:read-binary(utils:file-path($dir, $name)), web:content-type($name))
};

(:~
 : Saves a file.
 : @param  $name     name of file
 : @param  $dir      directory of the file panel
 : @param  $replace  replace an existing file
 : @param  $content  file content
 : @return empty response
 :)
declare
  %rest:POST('{$content}')
  %rest:path('/dba/editor-save')
  %rest:query-param('name',    '{$name}')
  %rest:query-param('dir',     '{$dir}')
  %rest:query-param('replace', '{$replace}', 'false')
function dba:editor-save(
  $name     as xs:string,
  $dir      as xs:string?,
  $replace  as xs:string,
  $content  as xs:string?
) as xs:string {
  let $path := utils:file-path($dir, $name)
  let $string := string($content)
  return if ($replace != 'true' and file:exists($path)) then (
    (: the client asks before it replaces a file that it did not open :)
    web:error(409, `File “{ $name }” already exists.`)
  ) else (
    (: validate file :)
    if (matches($path, $utils:XQUERY-REGEX, 'i')) { void(utils:query-parse($string, $path)) },
    file:write-text($path, $string),
    ''
  )
};
