# PRP-59: -Xjr:update while a window opened before the PREVIOUS update still runs from <exe>.jr-replaced.
# Usage: selfupdate-twice.ps1 <path to the jr exe under test> [update-file url]
# Needs a JDK on PATH (javac) and the internet: the update file and the exe it names are read over real https.
param([Parameter(Mandatory)][string]$Jr, [string]$Fixture = 'https://raw.githubusercontent.com/jarrunner/jr/main/tests/windows/fixtures/selfupdate-twice.update.json')
$ErrorActionPreference = 'Stop'
$Jr = (Resolve-Path $Jr).Path
$W = Join-Path $env:TEMP "jr59-$PID"
New-Item -ItemType Directory $W | Out-Null
$script:bad = 0
function ok($name, $cond) { if ($cond) { "ok   $name" } else { "FAIL $name"; $script:bad++ } }
function make($out, $json) { $json | ConvertTo-Json -Depth 5 -Compress | Set-Content "$out.json" -Encoding ascii; & $Jr "-Xjr:make=$out" "-Xjr:resource.RCDATA.JRC=$out.json" | Out-Null }
$holder = $null
try {
    Set-Content "$W\Sleep.java" 'public class Sleep { public static void main(String[] a) throws Exception { Thread.sleep(600000); } }'
    javac -d $W "$W\Sleep.java"
    $jvm = @{ javaArgs = "-cp $W Sleep" }
    make "$W\t.exe" @{ app = @{ id = 't:app59'; version = '1.0' }; jvm = $jvm }
    $holder = Start-Process "$W\t.exe" -PassThru -WindowStyle Hidden
    Start-Sleep 3
    ok 'a window of the old exe is running' (-not $holder.HasExited)

    # what the PREVIOUS update did: the running exe was renamed aside and a new exe put in its place
    Move-Item "$W\t.exe" "$W\t.exe.jr-replaced"
    make "$W\t.exe" @{ app = @{ id = 't:app59'; version = '1.1' }; jvm = $jvm; update = @{ url = $Fixture } }

    $out = cmd /c "`"$W\t.exe`" -Xjr:update -Xjr:batch 2>nul"
    $code = $LASTEXITCODE
    "     $out"
    ok 'update: exit 0, status updated' ($code -eq 0 -and "$out" -match '"status":"updated"')
    $want = '7dea9727617e79fab1d6e6be35e11f18a06f872f7a4fe80a49dd5881d79944a1'
    ok 'update: the exe is the new release' ((Get-FileHash "$W\t.exe").Hash -eq $want)
    ok 'update: the held file stays, a second one holds the replaced exe' ((Test-Path "$W\t.exe.jr-replaced") -and (Test-Path "$W\t.exe.jr-replaced-2"))
    ok 'update: no .jr-download left' (-not (Test-Path "$W\t.exe.jr-download"))

    # launch-time clean-up removes every .jr-replaced* a launch can delete
    New-Item -ItemType Directory "$W\c" | Out-Null
    Copy-Item $Jr "$W\c\c.exe"
    'x' | Set-Content "$W\c\c.exe.jr-replaced"; 'x' | Set-Content "$W\c\c.exe.jr-replaced-2"; 'x' | Set-Content "$W\c\c.exe.jr-replaced-3"
    & "$W\c\c.exe" -Xjr:help | Out-Null
    ok 'launch: every .jr-replaced* is deleted' (-not (Get-ChildItem "$W\c" -Filter 'c.exe.jr-replaced*'))
}
finally {
    if ($holder) { taskkill /PID $holder.Id /T /F 2>$null | Out-Null }
    Start-Sleep 1
    Remove-Item $W -Recurse -Force -ErrorAction SilentlyContinue
}
if ($script:bad) { "$script:bad FAILED"; exit 1 }
'all passed'
