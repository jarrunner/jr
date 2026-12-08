# jr on macOS

## Install

```sh
curl -fsSL https://github.com/jarrunner/jr/releases/latest/download/install.sh | sh
```

This installs `jr` into `~/.local/bin`. It is one universal binary that runs on both Apple silicon and Intel Macs, needs macOS 13 or later, and needs no admin rights. The installer checks the binary against the release's `SHA256SUMS` and refuses to install a file that doesn't match. `JR_VERSION=1.2.0` installs a specific release; `JR_INSTALL_DIR=...` installs somewhere else.

Use the installer (or `curl`) rather than a browser download. jr is signed ad hoc, not with an Apple Developer ID. macOS refuses a file like that once a browser has marked it as downloaded, and it keeps refusing that file even after the mark is removed; the launch just hangs on a dialog. `curl` sets no mark. If you did download a copy with a browser, run `xattr -d com.apple.quarantine jr` on it before running it the first time.

## Use

Run any jar with it, the same as on Windows:

```sh
jr /path/to/myapp.jar args...
jr -Xjr:java.home=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home myapp.jar
```

To give an app its own binary, with its config embedded, build it with jr-maven-plugin (below). jr reads nothing from a file beside the binary.

The release assets are `jr-macos` (universal), `jr-macos-arm64` and `jr-macos-x86_64` (thin), and `install.sh`.

## An app or a command-line tool

macOS treats the two differently, and an app's builder chooses which one it is:

- **A GUI app** is a real `.app`: name, icon, bundle id, `Info.plist` with its permission sentences, a signature, a Dock tile. Run `myapp -Xjr:install` (usually through the app's own `install`).
- **A command-line tool** is a plain binary in `~/.local/bin`, with no Dock tile. Do not run `-Xjr:install` on it, nor jr-apputils' `Install` (which calls it): that would make an `.app` of it. Copy the binary there (`mkdir -p ~/.local/bin && mv mytool ~/.local/bin/`); `-Xjr:update` replaces it in place.

## One file: the app and the command

A binary built by jr-maven-plugin carries its own app (Info.plist and icon). `myapp -Xjr:install` puts `My App.app` in `~/Applications` (no admin rights) and makes the command `~/.local/bin/myapp` a link to the binary inside it, so the same file opens from the Dock, Finder and Launchpad and runs in a terminal. Install once with curl, run `-Xjr:install`, and from then on update with `myapp -Xjr:update`; the app follows the binary.

jr signs the app it writes, ad hoc, with the `codesign` that is part of macOS, after everything in it is in place: the signature carries the app's bundle id, binds `Info.plist` and seals `Contents/Resources`, so `codesign --verify --strict` passes after an install and after an update. Because signing rewrites the binary, the copy inside the app is not byte for byte the released one. Nothing else should write into the app afterwards. An app installed by an earlier jr is signed at its first launch with this one. An ad hoc signature names no developer, so macOS treats every new version as a different program: a permission such as the microphone may be asked for again after an update.

Started through the command link, jr first replaces itself with the binary inside the app, because macOS takes an app's identity from the path it was started by.

## Updating an app

An app's binary (or `.app`) built by jr-maven-plugin with an `updateUrl` updates itself, as on Windows: `myapp -Xjr:update-check`, `myapp -Xjr:update`. A bare binary is replaced in place; an `.app` is replaced as a whole bundle. jr needs write access to the folder the binary or app sits in, so keep a binary in `~/.local/bin` rather than a root-owned folder. Details: `development.md`, self-update.

## Making a macOS app with jr-maven-plugin

Add `macos` to the plugin's `platforms` to get, from the same `mvn package` (on Windows too): a single-file binary with the app's config embedded, and/or an `.app` with its icon plus a zip of it to download. You choose arm64, x86_64 or universal. Details are in the plugin's README, under "macOS".

## Build

On a Mac with Xcode or the Command Line Tools, JDK 25 and Maven: `mvn package` in the repository root. The `macos` profile is active by itself on a Mac. It first checks the generated bindings against the real macOS SDK (clang on `bindings/posix/verify-posix-macos_*.c`), then compiles the POSIX sources (`src/main/java-posix`) with the macOS `Os` (`src/main/java-macos`) and the macOS bindings, has TeaVM write the C, and has [teavm-c-maven-plugin](https://github.com/jarrunner/teavm-c-maven-plugin) build `dist/jr-macos-arm64`, `dist/jr-macos-x86_64` and the universal `dist/jr-macos`, each signed ad hoc. `-Dchecks` makes the checks build into `dist-checks/`.

Since 0.16, TeaVM handles macOS in its own C runtime (`<uchar.h>` and the fiber timers), so nothing is patched or shimmed.

Releases (and a manual run of the workflow) build and test the macOS binaries on GitHub's `macos-latest` runner (`.github/workflows/release.yml`, job `macos`): signatures, both architectures, the x86_64 slice under Rosetta, the checks build, `jvm=dll`, self-update, Java download, `-Xjr:install`, and that the installed app passes `codesign --verify --strict` and keeps its identity when started through the command link.

A runner has no person at its screen. Not covered there: permission prompts, the Finder and Launchpad icon, double-click, Gatekeeper on a browser download, start after a real login, and Intel hardware.
