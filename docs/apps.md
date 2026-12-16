# Installing and updating a jr app

A jr app is one file. On Windows it is `myapp.exe`; on macOS it is the `myapp` binary, which for a GUI app also carries its own `.app` (a command-line tool stays a plain binary: see [macos.md](macos.md)). The user downloads that one file and runs it. No installer, no install script, no package manager. This page is the convention for how such an app installs and updates itself, and for who does what.

## Who does what

jr does what has to happen before Java runs, or while the app's own code cannot:

- replacing its own exe with a newer release (`-Xjr:update`), safely even while it runs, after checking the download's SHA-256;
- fetching Java and the app's jar, and checking the jar;
- the app's identity: the exe's icon and version on Windows; on macOS the `.app` with its icon, its Dock name and its bundle id (`-Xjr:install`), and with `jvm=dll` the JVM inside jr's own process, so the Dock tile and "open with" belong to the app rather than to `java`.

Everything else is the app's, in Java: where it installs, whether it goes on PATH, shortcuts, starting at sign-in, file associations, and anything specific to it (stopping a background process before an update, say). [jr-apputils](https://github.com/jarrunner/jr-apputils) does the common parts once, so each app does not have to.

## An app's own `install` and `update`

Give the app its own `install` and `update` commands (or menu items). They are the ones users see; jr's `-Xjr:` options are the machinery underneath.

- **`update`**: an app with nothing to do around an update just delegates to jr. One that must stop something first, or tidy up after, does that around it:

```java
var check = Updater.check();
if (check.status() == UpdateResult.Status.NEWER) {
    stopBackgroundProcesses();          // only if the app has any
    var r = Updater.update();           // runs <exe> -Xjr:update -Xjr:batch
    if (r.updated()) warmUpNewVersion(); // optional: fetch the new jar now rather than on first use
}
```

- **`install`**: copies the exe that is running to the user's standard place and wires it in:

```java
Install.app("myapp").displayName("My App").description("Does things").desktopShortcut(true).run();
```

On Windows that is `%LOCALAPPDATA%\Programs\myapp\myapp.exe`, first on the user PATH (Explorer is told, so new terminals see it), Start Menu and Desktop shortcuts. On macOS jr writes `~/Applications/My App.app` and links `~/.local/bin/myapp` to the binary inside it, so one file is both the app and the command. No administrator rights anywhere. A receipt makes running it again a repair and `Install.uninstall("myapp")` exact.

## What a user types

On Windows, in a Command Prompt or PowerShell (`curl.exe` ships with Windows 10 and 11):

```
curl.exe -fLo myapp.exe https://github.com/OWNER/REPO/releases/latest/download/myapp.exe
.\myapp.exe install
```

On macOS, in Terminal:

```
curl -fLo /tmp/myapp https://github.com/OWNER/REPO/releases/latest/download/myapp && chmod +x /tmp/myapp && /tmp/myapp install
```

The Mac name above is that of a universal build; a single-architecture build is published as `myapp-macos-arm64` or `myapp-macos-x86_64`. Download to `/tmp`, so the file cannot collide with a folder of the same name in your home.

A file fetched by curl carries no download mark, so the unsigned exe meets neither SmartScreen nor Gatekeeper. On Windows a browser download works too, after one warning; on macOS a browser download of an ad hoc signed file is blocked (see [macos.md](macos.md)).

## `-Xjr:batch`: running jr's updater from the app

`<exe> -Xjr:update-check -Xjr:batch` and `<exe> -Xjr:update -Xjr:batch` show no dialog and no progress window. Their messages go to stderr, and stdout carries exactly one JSON line:

```json
{"status":"updated","version":"1.0","latest":"1.1","message":"Updated: 1.0 -> 1.1. The new version runs from the next launch."}
```

`status` is `current`, `newer` (check only), `updated` or `error`. The exit codes do not change: update-check 0 current, 10 newer, 1 error; update 0 updated or already current, 1 error. If jr stops before it gets that far (a broken config), there is no line and the exit code is 1. jr-apputils' `Updater` reads this for you.

## Betas: channels

The update file has channels. An exe follows the channel named in its config (`updateChannel` in jr-maven-plugin, default `stable`). Build a beta with `updateChannel` set to `beta`, publish its GitHub release as a pre-release, and the release writer adds `"beta": "<version>"` while keeping `stable` as it was. Installed stable copies are never offered the beta, and `releases/latest` still points at the last stable release. A beta copy is offered the final release as soon as stable is newer than its beta (stable's release comes earlier in `releases`), so beta testers end up on the final release without a new beta.

## Private releases: `github://`

(Since 1.9.0, on Windows, macOS and Linux.)

A jar, native library or update file can live in a GitHub release of a private repository. Give jr the address in this form, anywhere an `https://` address is allowed (`jar.sources`, `native`, `update.url`, and the exe addresses in the update file):

```
github://OWNER/REPO/releases/download/TAG/FILE
github://OWNER/REPO/releases/latest/download/FILE
```

and put a GitHub access token in the config, next to them:

```json
"github": { "token": "github_pat_..." }
```

jr-maven-plugin does both (`githubTokenFile` or `githubTokenEnv`, and `github://` in `jarUrl`, `updateUrl` and `releaseBaseUrl`). Everything else is as for a public release: first-run download, SHA-256 check, channels, `-Xjr:update`.

How it works: jr asks GitHub's API for the release, with the token, and downloads the file from the asset's API address. GitHub answers that with a redirect to its storage, and jr follows it without the token. jr never writes the token to its log (on macOS and Linux, where curl does the download, nor onto its command line) and does not pass it to the app (an app's other config values reach it as `io.github.jarrunner.jr.*` properties; the `github` section does not).

**Anyone who has the exe can read the token in it.** Scrambling it would not change that, since the exe has to undo the scrambling. So give the token as little as possible: a fine-grained token with read access to the Contents of one repository that holds only releases, never the source. Then the token gives its holder nothing the exe did not already bring them. Two more things to plan for:
- A token that expires or is revoked stops every installed copy from updating, and no update can reach those copies to fix it. jr then says the token was refused (HTTP 401) and the user needs a fresh exe. So prefer a token without an expiry date, or release with a new one well before the old one runs out.
- Anyone who finds a GitHub token can have GitHub revoke it. Keep the exe, the jrc-json and release scripts with the token out of public places.

A public repository needs no token; jr then reads it without one, within GitHub's limit for anonymous API calls (60 per hour per address).

## The JVM inside jr's process (`jvm=dll`)

On Windows `jvm=dll` has long run the JVM inside the exe. On macOS and Linux it does now too, through the JDK's libjli. On macOS it is the default (tested on an Apple silicon Mac, 2026-10-11); `jvmMode` `exe` (or `-Xjr:jvm=exe`) starts Java as a child instead. On Linux it is used when asked for (`jvmMode` `dll`). It is what a Mac app wants, because the Dock tile, the bundle id and Finder's "open with" then belong to the app's process. When in-process start is not possible (no libjli in that Java, or on Linux an `LD_LIBRARY_PATH` that would make libjli restart the program), jr starts Java as a child as before and says why in its log.

## Linux

Since jr 1.7.0 a Linux binary (`jr-linux-x86_64` or `jr-linux-aarch64`) carries its app's config at its end: the jrc-json text, its length as 4 little-endian bytes, then the 8 bytes `JRCTAIL1`. jr reads it from `/proc/self/exe`, so no section or linker step is needed; a binary that does not end that way is plain jr. A relative `jar` path is taken from the binary's own folder. `tests/posix/TrailerTest.java` appends one by hand and runs it; `tests/posix/MakeTest.java` makes and edits apps with jr on macOS and Linux.

Make one with jr itself, `jr -Xjr:make=myapp -Xjr:resource.RCDATA.JRC=myapp.jrc.json` (1.8.0), or with jr-maven-plugin 1.10.0 or later (`platforms` linux, from any OS). Self-update (`-Xjr:update-check`, `-Xjr:update`) works with the update file's `linux-x86_64` and `linux-aarch64` entries; `-Xjr:install` is macOS only, so a Linux app puts its binary on the PATH itself (`~/.local/bin` is the usual place).

## Native images: a GraalVM native image inside jr's process (`native`, Windows)

jr does not build native images. An app built as a GraalVM native-image shared library (`--shared`, a dll) can run in jr's own process instead of its jar on a JVM: no Java needed on the machine, and jr still brings the exe, the update check, the checksums, the console or GUI handling and the app's icon and version on the Task Manager row. The library comes from GraalVM's `native-image --shared` run for that platform, with the jr entry points (jr-maven-plugin's "Native images" section says how to hand it in). The jar stays in the config as the fallback. Windows only so far; on macOS and Linux a `native` section is ignored with one log line and the jar runs.

Native is enabled per platform, never for all: the config has one entry per platform, keyed with the names the update file uses (`windows-x86_64`, `windows-aarch64`, `macos-arm64`, `macos-x86_64`, `linux-x86_64`, `linux-aarch64`), and an exe takes only the entry of its own platform (an x86_64 exe under emulation on an ARM64 PC is `windows-x86_64`). A platform without an entry runs the jar.

```
"native": {
  "verify": "crc32",
  "platforms": {
    "windows-x86_64": {
      "sha256": "<64 hex: of what is downloaded, the zip>",
      "crc32": "<8 hex: of the dll inside, for the check at every launch>",
      "dllSha256": "<64 hex: of the dll inside>",
      "file": "<the dll inside the zip>",
      "zip": true,
      "sources": [ {"url": "https://.../app-windows-x86_64-1a2b3c4d.dll.zip"} ]
    }
  }
}
```

- A `url` is downloaded on the first run, with jr's progress bar or window, checked against `sha256`, extracted with Windows' `tar.exe` when it ends in `.zip` (or `zip` is true; false is a plain dll, then `file` is the url's file name), and moved whole into `%USERPROFILE%\.jr\cache\native\<sha256>\` (`JR_NATIVE_CACHE_DIR` overrides). `file` defaults to the url's file name without `.zip`; if it is absent from the zip and the zip has exactly one `.dll`, that one. The url must be `https://`, or `http://127.0.0.1` / `http://localhost` (a local mirror: the checksum pins the content either way).
- At every launch jr checks the dll as it does the jar (`jar.verify`): `verify` is `crc32` (default: the CRC32 baked into the exe, a few tens of ms for a large dll), `sha256` (against `dllSha256`, about four times slower) or `none` (size only). `-Xjr:native.verify=sha256` is the one-run override. A dll that fails the check is not used (the slot is rebuilt from the download if it can be, else the jar runs).
- A `path` source (development) is a dll run as it is, nothing downloaded or checked, as for the jar.
- The slot holds the dll and what the zip carried (keep the zip flat), `.jr-native` (jr's record: file, size, CRC32 and SHA-256 of the dll, written once the slot is complete) and `.jr-owner` (the app). jr-apputils `NativeCache` (called by `Updater.update()`, or by the app at startup) prunes the app's old slots, keeping one previous; the running slot is found from `JR_NATIVE_DLL`, which jr sets.
- The dll exports `graal_create_isolate` (from `--shared`) and `jr_main(thread, argc, argv)` (UTF-8 arguments: the config's `app.args`, then the command line); an optional `jr_set_exit_callback(thread, void(*)(void))` lets jr log a `System.exit` (GraalVM's exit skips jr's exit hook). An optional `jr_set_property(thread, key, value)` receives, before `jr_main`, every `io.github.jarrunner.jr.*` property a JVM app gets as a `-D` option (full name and value, UTF-8; `exe` is the exe's real path), so the app sets each with `System.setProperty` and jr-apputils (`JrApp`, `Updater`, `Install`) works as it does on a JVM. Without it the app gets none of them, and jr's log says so (since jr 1.6.0, PRP 001Z; 1.5.0 and earlier pass nothing). The return value of `jr_main` is the exit code. jr never tears the isolate down (it hangs while a daemon thread lives).
- Fallback: anything that goes wrong before `jr_main` is called (download, checksum, a dll that does not load, a missing entry, no isolate) is one log line and the jar runs on the JVM through the normal path; with no jar configured jr shows its usual error and exits 1. After `jr_main` was called jr never runs the jar.
- `-Xjr:runtime=jvm` runs the jar for one run even though a native library is configured; `-Xjr:runtime=native` is the default. `-Xjr:native.url=...` and the other `native.*` keys exist as overrides for the exe's own platform.
- Licence: binaries built with Oracle GraalVM are under the GraalVM Free Terms and Conditions (free redistribution, no fee may be charged for them or for a product that bundles them). Anyone who charges for an app should build it with GraalVM Community Edition instead.

## See also

- [guide.md](guide.md), building an exe with jr-maven-plugin and publishing releases.
- [macos.md](macos.md), jr on macOS.
- jr-apputils also checks for updates by itself (in the background, at most once a day, asking jr) and gives the line to tell the user: `Updater.inBackground` and `Updater.notice`.
