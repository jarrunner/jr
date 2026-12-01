# The native section without GraalVM (PRP 001W): a bogus "library" (a text file named .dll), a wrong checksum and a wrong
# CRC32 must each end with the jar running and one log line saying why; an entry for another platform is ignored; the
# validator knows the per-platform keys. Run from jr's root after `mvn package`: pwsh tests\windows\native-fallbacks.ps1
param([string]$Jr = (Resolve-Path dist\jr-windows-x86_64.exe).Path, [int]$Port = 18651)
$ErrorActionPreference = 'Stop'
$t = Join-Path ([IO.Path]::GetTempPath()) ('nat' + [guid]::NewGuid().ToString('N').Substring(0, 8)); New-Item -ItemType Directory -Force $t | Out-Null
Push-Location $t
try {
  New-Item -ItemType Directory -Force src, cls, srv | Out-Null
  Set-Content src\H.java 'public class H { public static void main(String[] a) { System.out.println("jar ran " + String.join(",", a)); } }'
  javac -d cls src\H.java
  jar --create --file h.jar --main-class H -C cls .
  Set-Content bogus.dll 'this is not a library'
  Set-Content srv\other.dll 'neither is this'
  $sha = (Get-FileHash srv\other.dll -Algorithm SHA256).Hash.ToLower()
  $env:JR_NATIVE_CACHE_DIR = Join-Path $t 'cache'
  $web = Start-Process jwebserver -ArgumentList '-b', '127.0.0.1', '-p', $Port, '-d', (Resolve-Path srv).Path -PassThru -WindowStyle Hidden
  Start-Sleep 3
  function Make($name, $native) {
    $cfg = '{"aot":false,"log":{"file":"' + $name + '.log","overwrite":true},"native":' + $native + ',"jar":{"sources":[{"path":"h.jar"}]}}'
    Set-Content "$name.json" $cfg
    & $Jr "-Xjr:make=$name.exe" "-Xjr:resource.RCDATA.JRC=$name.json" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "could not bake $name" }
  }
  function Run($name, $log) {
    $out = cmd /c ".\$name.exe one 2>&1" | Out-String
    if ($out -notmatch 'jar ran one') { throw "$name did not run the jar: $out" }
    if ($log) {
      $l = Get-Content "$name.log" -Raw
      if ($l -notmatch $log) { throw "$name log lacks '$log':`n$l" }
    }
    "$name ok: the jar ran" + $(if ($log) { ", log says '$log'" } else { '' })
  }
  Make 'a' ('{"platforms":{"macos-arm64":{"sha256":"' + ('0' * 64) + '","sources":[{"url":"https://example.invalid/x.zip"}]}}}')
  Run 'a' $null
  Make 'b' '{"platforms":{"windows-x86_64":{"sources":[{"path":"bogus.dll"}]}}}'
  Run 'b' 'Windows could not load'
  Make 'c' ('{"platforms":{"windows-x86_64":{"sha256":"' + ('ab' * 32) + '","zip":false,"sources":[{"url":"http://127.0.0.1:' + $Port + '/other.dll"}]}}}')
  Run 'c' 'is not native.sha256'
  Make 'd' ('{"platforms":{"windows-x86_64":{"sha256":"' + $sha + '","crc32":"00000000","zip":false,"sources":[{"url":"http://127.0.0.1:' + $Port + '/other.dll"}]}}}')
  Run 'd' 'is not native.crc32'
  Set-Content bad.json '{"native":{"platforms":{"beos-x86":{"sources":[{"url":"https://x/y.zip"}]}}},"jar":{"sources":[{"path":"h.jar"}]}}'
  $chk = & $Jr '-Xjr:check-config=bad.json' 2>&1 | Out-String
  if ($chk -notmatch 'not a platform') { throw "the validator accepted an unknown platform: $chk" }
  'native section without GraalVM: every fallback ran the jar, the validator refuses an unknown platform'
} finally {
  if ($web) { Stop-Process -Id $web.Id -Force -ErrorAction SilentlyContinue }
  Pop-Location
}
exit 0
