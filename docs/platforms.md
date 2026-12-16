# What jr does on each platform

jr is one Java code base compiled for Windows, macOS and Linux. Where the platforms differ, this page says whether the difference is a **real limit** (the platform has no such thing, or it is deliberate) or **not done yet** (possible, just not built). Status: jr 1.8.0.

| | Windows | macOS | Linux |
|---|---|---|---|
| Run a jar: `jr app.jar` | yes | yes | yes |
| An app's own binary, its config baked in | yes | yes | yes |
| jr makes that binary itself: `-Xjr:make`, `-Xjr:edit` | yes | yes (1.8.0) | yes (1.8.0) |
| jr-maven-plugin makes it, every platform from one build | yes, but the Windows exe only when the build runs on Windows | yes, from any OS | yes, from any OS |
| Icon, version info, manifest, Authenticode signing in the binary | yes | real limit: no such resources in a Mach-O; a GUI app is a `.app` (name, icon, Info.plist), which jr-maven-plugin makes | real limit: no such resources in an ELF |
| `-Xjr:install` | - (apps do it through jr-apputils: install folder, PATH, shortcuts) | yes: the `.app` in `~/Applications` and a link in `~/.local/bin` | not done yet: copy the binary to `~/.local/bin` |
| Self-update: `-Xjr:update-check`, `-Xjr:update` | yes | yes (a bare binary or a whole `.app`) | yes |
| Java downloaded when missing (Temurin, into `~/.jbang/cache/jdks`) | yes | yes | yes |
| The JVM inside jr's process (`jvm=dll`) | yes, when asked | yes, the default | yes, when asked |
| AOT cache | yes | yes | yes |
| The jar from Maven Central or a URL (`jar.sources`) | yes | yes | yes |
| A jar from a private Maven repository | not done yet | not done yet | not done yet |
| A private GitHub release (`github://` with `github.token`, [apps.md](apps.md#private-releases-github)) | yes (1.9.0) | yes (1.9.0) | yes (1.9.0) |
| A GraalVM native library run in jr's process | yes (x64) | not done yet: the jar runs | not done yet: the jar runs |
| Dialogs (an error, the Java download question) | yes | yes, when opened from Finder or the Dock | not done yet: messages go to the terminal |
| `-Xjr:doctor`, `-Xjr:repair`, `-Xjr:check-config`, `-Xjr:json-dump` | yes | not done yet | not done yet |
| Code signing | optional Authenticode; releases are unsigned | ad hoc only (no Apple Developer ID), so install with curl, not a browser | not needed |
| Architectures | x64 (tested); arm64 (runs on GitHub's Windows ARM runner) | arm64 (tested); x86_64 (only run under Rosetta) | x86_64 and aarch64 (tested on GitHub's runners, not on a Raspberry Pi) |
| C library | the Windows UCRT | the system's | glibc 2.17 or newer (not musl, so not Alpine) |

## Notes

- **The same options everywhere.** An app's binary is made with the same command on all three: `jr -Xjr:make=myapp -Xjr:resource.RCDATA.JRC=myapp.jrc.json` (on Windows `myapp.exe`). `-Xjr:edit=<binary>` replaces the config of one that exists. On macOS and Linux that is all these options do; the Windows-only resource edits (`-Xjr:icon`, `-Xjr:version`, `-Xjr:sign` ...) are refused with a message saying why.
- **A binary made with `-Xjr:make` is a command-line binary.** On macOS a GUI app also wants a `.app` (name, icon, permissions); jr-maven-plugin makes that, and `-Xjr:install` installs it. On a binary made with `-Xjr:make`, `-Xjr:install` says it carries no app to install.
- **Windows exes are made on Windows** because jr writes their resources through Windows' own API. A resource writer in Java would lift that; it is not done.
- **The config format is the same everywhere** (a jrc-json, [docs/apps.md](apps.md)), and so is where it lives: inside the binary (a resource on Windows, the `__DATA,__jrc` section on macOS, appended to the file on Linux).
