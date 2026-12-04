# A native-image library gets the io.github.jarrunner.jr.* properties a JVM gets (PRP 001Z): jr calls its optional
# jr_set_property once per property before jr_main. A library without that entry (built before it existed) still runs,
# and jr's log says the properties were not passed. Builds two small libraries from fixtures\native-props with GraalVM.
#
# Run from jr's root after `mvn package`, with GRAALVM_25_4 (an Oracle GraalVM 25.x folder) and VS_DEVCMD (a script that
# sets INCLUDE, LIB and the MSVC PATH) set:   pwsh tests\windows\native-properties.ps1
param([string]$Jr = (Resolve-Path dist\jr-windows-x86_64.exe).Path, [string]$SdkVersion = '25.0.4.1.1')
$ErrorActionPreference = 'Stop'
if (-not $env:GRAALVM_25_4 -or -not $env:VS_DEVCMD) { throw 'set GRAALVM_25_4 and VS_DEVCMD (see the comment at the top)' }
$fixtures = Join-Path $PSScriptRoot 'fixtures\native-props'
$t = Join-Path ([IO.Path]::GetTempPath()) ('nprops' + [guid]::NewGuid().ToString('N').Substring(0, 8)); New-Item -ItemType Directory -Force $t | Out-Null
Push-Location $t
try {
  New-Item -ItemType Directory -Force sdk, new, old, jarsrc, jarcls | Out-Null
  foreach ($a in 'nativeimage', 'word', 'collections') {
    & mvn -q dependency:copy "-Dartifact=org.graalvm.sdk:${a}:$SdkVersion" '-DoutputDirectory=sdk' 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "could not fetch org.graalvm.sdk:${a}:$SdkVersion" }
  }
  $sdk = (Get-ChildItem sdk\*.jar | ForEach-Object { $_.FullName }) -join ';'
  $javac = Join-Path $env:GRAALVM_25_4 'bin\javac.exe'
  $jar = Join-Path $env:GRAALVM_25_4 'bin\jar.exe'
  & $javac -cp $sdk -d new\cls "$fixtures\Props.java" "$fixtures\SetProperty.java"; if ($LASTEXITCODE) { throw 'javac (new) failed' }
  & $javac -cp $sdk -d old\cls "$fixtures\Props.java"; if ($LASTEXITCODE) { throw 'javac (old) failed' }
  foreach ($v in 'new', 'old') {
    & $jar --create --file "$v\props.jar" -C "$v\cls" .
    $ni = Join-Path $env:GRAALVM_25_4 'bin\native-image.cmd'
    cmd /c "call `"$env:VS_DEVCMD`" >nul && `"$ni`" --shared -Ob -cp `"$v\props.jar;$sdk`" -o $v\props > $v\build.log 2>&1"
    if (-not (Test-Path "$v\props.dll")) { throw "native-image ($v) failed:`n$(Get-Content $v\build.log -Raw)" }
  }
  Set-Content jarsrc\H.java 'public class H { public static void main(String[] a) { System.out.println("jar ran"); } }'
  javac -d jarcls jarsrc\H.java
  jar --create --file h.jar --main-class H -C jarcls .
  $name = 'Pr' + [char]0xF8 + 'ps ' + [char]0x0428 + [char]0x0438
  function Make($exe, $dll) {
    $cfg = [ordered]@{ app = [ordered]@{ id = 'test:props'; name = $name; version = '1.2.3' }; aot = $false
      log = [ordered]@{ file = "$exe.log"; overwrite = $true }; update = @{ url = 'https://example.invalid/props.update.json' }
      jvm = @{ vmArgs = @('-Xss1m') }; jar = @{ sources = @(@{ path = 'h.jar' }) }
      native = @{ platforms = @{ 'windows-x86_64' = @{ sources = @(@{ path = (Resolve-Path $dll).Path }) } } } }
    [IO.File]::WriteAllText("$t\$exe.json", ($cfg | ConvertTo-Json -Depth 8), [Text.UTF8Encoding]::new($false))
    & $Jr "-Xjr:make=$exe.exe" "-Xjr:resource.RCDATA.JRC=$exe.json" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "could not bake $exe" }
  }
  function Props($exe) {
    $lines = cmd /c ".\$exe.exe one `"two words`" 2>&1"
    $m = @{}; foreach ($l in $lines) { if ($l -match '^([^=]+)=(.*)$') { $m[$Matches[1]] = $Matches[2] } }
    $m
  }
  Make 'n' 'new\props.dll'
  $p = Props 'n'
  $expect = @{ 'exe' = (Resolve-Path n.exe).Path; 'app.id' = 'test:props'; 'app.version' = '1.2.3'
    'update.url' = 'https://example.invalid/props.update.json'; 'jvm.vmArgs.0' = '-Xss1m'; 'args' = 'one,two words'
    'app.name.codepoints' = '50 72 f8 70 73 20 428 438' }
  foreach ($k in $expect.Keys) { if ($p[$k] -ne $expect[$k]) { throw "new library: $k is '$($p[$k])', expected '$($expect[$k])'" } }
  if ($p['startMicros'] -notmatch '^\d+$') { throw "new library: startMicros is '$($p['startMicros'])'" }
  if ((Get-Content n.log -Raw) -notmatch 'properties passed: \d+') { throw "new library: jr's log does not say the properties were passed" }
  'new library: every property arrived (the non-ASCII app name intact, as UTF-8), jr logged how many'
  Make 'o' 'old\props.dll'
  $q = Props 'o'
  if ($q['args'] -ne 'one,two words') { throw "old library did not run: $($q | Out-String)" }
  if ($q['app.id'] -ne 'null') { throw "old library got properties it cannot receive: app.id=$($q['app.id'])" }
  if ((Get-Content o.log -Raw) -notmatch 'properties not passed: the library has no jr_set_property') { throw "old library: jr's log does not say why" }
  'old library (no jr_set_property): runs as before, jr logged that it passed nothing'
} finally {
  Pop-Location
}
exit 0
