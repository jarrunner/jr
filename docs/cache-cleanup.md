# Cleaning up jr's jar cache

A jr app that names its jar by URL keeps the downloaded jar in jr's jar cache. An update brings a new jar, and the old one stays where it was, together with its AOT cache (often as large as the jar again). After a few updates the folder holds hundreds of megabytes of versions nobody runs. This page says where they are, who clears them, and how a person or an AI agent clears what is left, safely.

## Who cleans, normally

The app does, not jr. jr only records who owns each slot; what to keep is the app's decision. An app built on [jr-apputils](https://github.com/jarrunner/jr-apputils) gets the default for free: `Updater.update()` removes old versions after an update took effect and keeps one previous version as a rollback. The app can change that (`JarCache.keepPrevious(n)`, or a negative number for never) and can call `JarCache.prune()` at startup. An app that does not use jr-apputils keeps its old versions until someone follows the steps below.

## What is in the cache

`%USERPROFILE%\.jr\cache\jars\` on Windows, `~/.jr/cache/jars/` on macOS and Linux, or the folder named by the environment variable `JR_JAR_CACHE_DIR`. Each version is one folder, named by the jar's SHA-256 (64 lowercase hex characters), and holds only:

- `<name>.jar`, the jar.
- `<name>.jar.jr-sha256`, jr's record that it checked the jar.
- `<name>.jar.jr-owner`, the app the slot belongs to (first line: `app.id`, or the exe's name when the config has none). Its file date is when this version first ran. jr releases after 1.4.2 write it; a slot made earlier has none, and gets one the next time that version is launched.
- `<name>.<hash>.aot`, the AOT cache, and sometimes `<name>.<hash>.aot.config` left by an interrupted training run.
- `<name>.jar.part`, a half-finished download.

Jars that `run.maven` names live in Maven's own `~/.m2/repository` and are not part of this: Maven's cache is not jr's to clear.

## Steps for an agent

1. **List before anything else.** For each folder under the cache root whose name is 64 hex characters: its files, its size, its owner (first line of the `.jr-owner` file, if any) and its date (the owner file's, else the jar's). Group by owner. For a slot with no owner file, group by the jar's name with a trailing `-<8 hex characters>` removed (`myapp-win-79cdd052.jar` belongs with `myapp-win`) and tell the user that this grouping is an inference.
2. **Keep, per app, the newest version and one previous.** That is the default; use a different number when the user names one. Never remove the newest slot of any app.
3. **Show the user the plan and its size** (which folders go, which stay, how many megabytes) and wait for a yes. The user's standing instruction for an app, if there is one, replaces the question.
4. **Remove a slot by deleting its files, jar first, then the folder without recursion** (`Remove-Item` on each known file then `Remove-Item <folder>`; `rm` on the files then `rmdir`). Never `rm -rf` or `Remove-Item -Recurse` on the cache root or on a slot.
5. **A slot with any other file or folder in it stays whole.** Say which file made you leave it.
6. **A jar that cannot be deleted is in use** (Windows refuses to delete a running jar). Leave that slot exactly as it was, do not stop the program, do not retry in a loop, and report it.
7. **Touch nothing outside the cache root.** Not the JDKs jr downloaded (`~/.jbang/cache/jdks`), not `~/.m2`, not the app's installed exe, not `~/.jr/update-check`.

A removed version is not lost for good: the app downloads it again when an exe that needs it runs, checked against its SHA-256, and a deleted AOT cache is rebuilt on the next run. A version kept as the previous one is what lets a user step back after a bad update, so keep at least one unless the user says otherwise.

## Listing the slots

Windows (PowerShell):

```
Get-ChildItem "$env:USERPROFILE\.jr\cache\jars" -Directory | Where-Object Name -Match '^[0-9a-f]{64}$' | ForEach-Object {
  $o = Get-ChildItem $_.FullName -Filter *.jr-owner | Select-Object -First 1
  [pscustomobject]@{ Slot = $_.Name.Substring(0,12); Owner = if ($o) { (Get-Content $o.FullName -TotalCount 1) } else { '(none)' }
    Date = if ($o) { $o.LastWriteTime } else { $_.LastWriteTime }; MB = [math]::Round((Get-ChildItem $_.FullName -File | Measure-Object Length -Sum).Sum / 1MB, 1) }
} | Sort-Object Owner, Date | Format-Table -AutoSize
```

macOS and Linux:

```
for d in ~/.jr/cache/jars/*/; do o=$(ls "$d"*.jr-owner 2>/dev/null | head -1); printf '%s  %s  %s  %s\n' "$(basename "$d" | cut -c1-12)" "$( [ -n "$o" ] && head -1 "$o" || echo '(none)')" "$(stat -c %y "${o:-$d}" 2>/dev/null | cut -d. -f1 || stat -f %Sm "${o:-$d}")" "$(du -sm "$d" | cut -f1) MB"; done | sort -k2,3
```

## The native cache

An app that runs a GraalVM native image (docs/apps.md, "A GraalVM native image inside jr's process") keeps it in `%USERPROFILE%\.jr\cache\native\<sha256>\` (`JR_NATIVE_CACHE_DIR`), one folder per version: the dll, `.jr-native` (jr's record that the folder is complete) and `.jr-owner` (the app, first line). jr-apputils `NativeCache` prunes it by the same rules as the jar cache (this page's steps apply unchanged: list, keep the newest and one previous per owner, delete files before the folder, never recursively, leave a slot that holds anything else or whose dll is in use). Folders named `.tmp-*` and files `<sha256>.part` in the root are a download in progress or its leftover.
