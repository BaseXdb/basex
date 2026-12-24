(: Pins the latest published basex-lsp release in the root POM. Run from the repository root. :)
let $pom := file:read-text('pom.xml')
let $repository := parse-xml($pom)//*:basex-lsp.repository
let $token := environment-variable('GH_TOKEN')
(: the latest release is never a draft or a prerelease :)
let $release := http:send-request(
  <http:request method='GET' override-media-type='text/plain'>{
    if($token) { <http:header name='Authorization' value='Bearer {$token}'/> }
  }</http:request>,
  `https://api.github.com/repos/{$repository}/releases/latest`
)[2] => parse-json()
let $version := $release?tag_name[matches(., '^\d+\.\d+\.\d+$')]
let $digest := $release?assets?*[?name = `basex-cm6-{$version}.js`]?digest
  => substring-after('sha256:')
return if(not($digest)) then error((), 'No basex-lsp release with a bundle digest found') else (
  file:write-text('pom.xml', $pom
    => replace('<basex-lsp.version>[^<]*', '<basex-lsp.version>' || $version)
    => replace('<basex-lsp.sha256>[^<]*', '<basex-lsp.sha256>' || $digest)),
  let $output := environment-variable('GITHUB_OUTPUT')
  return if($output) { file:append-text($output, `version={$version}{char('\n')}`) }
)
