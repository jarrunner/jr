<p align="center"><img src="icon/jr-icon.svg" width="112" alt="jr"></p>

# jr: run your Java app like a native program

jr is a small native launcher for Java apps on Windows and macOS. Your jar gets its own exe or Mac app with your name and icon. jr finds Java or downloads it, starts the app faster from the second run, and can update it in place.

- **Its own exe, its own name.** An exe (or a macOS app) with your icon and version. It can run the JVM inside that process, so Task Manager shows `myapp.exe`, not another `java.exe`.
- **Java is taken care of.** jr uses an installed Java that fits the app. If there is none, it asks, then downloads Eclipse Temurin into the same cache jbang uses, checked against its SHA-256.
- **Faster from the second run.** On Java 25 and newer, jr keeps an AOT cache for each jar and rebuilds it when the jar changes.
- **Or no JVM at all.** An app can also ship a GraalVM native-image shared library. jr downloads it once, checks its SHA-256 and runs it inside its own process; where there is no library, or it fails to load, the jar runs on a JVM as usual. Windows so far: see [Native images](#native-images-no-jvm-needed-windows).
- **Small, nothing to install.** About 650 KB, no runtime bundled. Double-clicked, the app opens with no console window; run from a terminal, its output shows there.

## Try it

Windows:

```
curl.exe -fLo jr.exe https://github.com/jarrunner/jr/releases/latest/download/jr.exe
.\jr.exe myapp.jar
```

macOS (installs `jr` into `~/.local/bin`, see [docs/macos.md](docs/macos.md)):

```
curl -fsSL https://github.com/jarrunner/jr/releases/latest/download/install.sh | sh
jr myapp.jar
```

To give your own app its own launcher, add [jr-maven-plugin](https://github.com/jarrunner/jr-maven-plugin) to its build: the [getting-started guide](docs/guide.md) takes you through it.

[Guide](docs/guide.md) · [macOS](docs/macos.md) · [jr-maven-plugin](https://github.com/jarrunner/jr-maven-plugin) · [jr-apputils](https://github.com/jarrunner/jr-apputils) · [Releases](../../releases) · [jarrunner.github.io](https://jarrunner.github.io)

## Windows, macOS and Linux

jr ships for **Windows, macOS and Linux** (Linux x86_64 and aarch64 since 1.7.0).

- **Windows:** an app is one exe with its config, icon and version inside. `jvm` is `exe` (Java as a child process) unless the config says `dll`.
- **macOS:** an app is one binary with its config inside. A GUI app also carries its `.app`; a command-line tool stays a plain binary. `jvm` is `dll` (the JVM inside jr's process) unless the config says `exe`.
- **Linux:** an app is one binary with its config appended to it ([docs/apps.md](docs/apps.md#linux) has the format). `jvm` is `exe` unless the config says `dll`.

On every platform jr makes an app's binary itself, with the same options: `jr -Xjr:make=myapp -Xjr:resource.RCDATA.JRC=myapp.jrc.json` (on Windows `myapp.exe`; on macOS and Linux since 1.8.0). jr-maven-plugin does the same from a Maven build, for all three platforms at once. What differs between the platforms, and which differences are real limits: [docs/platforms.md](docs/platforms.md).

## Install and update an app

An app built with jr-maven-plugin is downloaded as that one file. It installs and updates itself: no installer, archive or install script.

- `-Xjr:update-check` and `-Xjr:update` (Windows, macOS and Linux) read the update file named in the app's config, verify the download's SHA-256 and replace the exe, the binary or the app.
- `-Xjr:install` (macOS) writes `~/Applications/<Name>.app` and links `~/.local/bin/<name>` to the binary in it.
- Apps usually offer their own `install` and `update` commands through [jr-apputils](https://github.com/jarrunner/jr-apputils), which on Windows also handles the install folder, PATH and shortcuts. See [docs/apps.md](docs/apps.md).

jr itself is written in Java and compiled to a native program (see [Java compiled to a native exe](#java-compiled-to-a-native-exe)). The rest of this page is the reference.

## Download

**Pre-built executables are in [GitHub Releases](../../releases):**

- **`jr.exe`** (about 650 KB) - Windows x64. Nothing to install: it needs only DLLs that ship with Windows.
- **`jr-windows-arm64.exe`** - Windows on ARM64. Runs on GitHub's Windows ARM runner (as jbx, which installs and runs a JDK app with it); not yet tried on a person's ARM PC.
- **`jr-noicon-*.exe`** - the same without jr's icon, for tools that stamp their own (this is what `jr-maven-plugin` bundles).
- **`jr-macos`** - macOS, one binary for Apple Silicon and Intel (also as `jr-macos-arm64` and `jr-macos-x86_64`), signed ad hoc. Install with `curl -fsSL https://github.com/jarrunner/jr/releases/latest/download/install.sh | sh`; see [docs/macos.md](docs/macos.md).
- **`jr-linux-x86_64`** and **`jr-linux-aarch64`** (about 600 KB each) - Linux, for any distribution with glibc 2.17 or newer (not musl/Alpine). The same `install.sh` line picks the binary for the machine and installs it as `~/.local/bin/jr`.
- **`SHA256SUMS`** - check a download against it. The release binaries are not code-signed.

Download, rename if you like, and use it: nothing to install. Tested on Windows 11 and macOS 26, and on Linux x86_64 and aarch64 runners.

**New to jr? Read the [getting-started guide](docs/guide.md):** run any jar with jr, then give your own app its own exe with jr-maven-plugin, in your Maven build and in CI.

## Related repositories

- [jr-maven-plugin](https://github.com/jarrunner/jr-maven-plugin) builds a jr launcher for your own app in its Maven build: your icon, your version, your config baked in. It bundles the jr binaries of a jr release.
- [jr-apputils](https://github.com/jarrunner/jr-apputils) is the optional library for an app launched by jr: typed access to what jr passes it (`JrApp`), and the app's own `install` and `update` commands on top of jr, with the standard per-OS folders, the Windows PATH and shortcuts, a receipt for uninstall, a once-a-day update notice, and pruning of old versions from jr's caches. The convention is in [docs/apps.md](docs/apps.md).
- [aot](https://github.com/jarrunner/aot) trains the AOT cache on what your app really does, not on `--help` (see [below](#aot--making-the-cache-worth-having-companion-library)).

The tools jr itself is built with, each usable on its own:

- [teavm-native-check](https://github.com/jarrunner/teavm-native-check): a javac plugin that turns the rules for native memory into compile errors (a pointer that outlives its scope, a handle not closed on every path, a failure value used before it is tested).
- [jextract, `teavm` branch](https://github.com/jarrunner/jextract/tree/teavm): generates TeaVM bindings from the real C headers, and has the C compiler check every size and offset.
- [teavm-c-maven-plugin](https://github.com/jarrunner/teavm-c-maven-plugin): compiles TeaVM's generated C into executables for several targets from `mvn package`.
- [teavm (fork)](https://github.com/jarrunner/teavm): TeaVM 0.17.0 with a few C-backend fixes, one commit each (not yet upstream, see below), on Maven Central as `io.github.jarrunner.teavm`.

## Building from Source

`mvn package` in this folder, needing JDK 25, Maven and [llvm-mingw](https://github.com/mstorsjo/llvm-mingw/releases) (the `ucrt` build) on PATH. Details are in [docs/development.md](docs/development.md). The release workflow (`.github/workflows/release.yml`) runs the same Maven build on a clean Windows machine, so a release contains nothing built on a developer's machine.

jr began as a hand-written C launcher. That version lives on in its own repository, [jarrunner/jr_legacy_c](https://github.com/jarrunner/jr_legacy_c), but it has far fewer features than this one and is no longer developed.

## Java compiled to a native exe

jr is written in Java. [TeaVM](https://teavm.org) compiles it to C, and an LLVM toolchain compiles that C to a native exe: llvm-mingw on Windows (x64 and ARM64), Apple clang on macOS, zig cc on Linux. The Windows API bindings (functions, constants, struct layouts) are not written by hand: [jextract-teavm](https://github.com/jarrunner/jextract/tree/teavm/teavm) generates them from the real system headers, and the C compiler checks every size and offset again on each build. [teavm-native-check](https://github.com/jarrunner/teavm-native-check), a javac plugin, makes the rules for native memory compile errors, so a dangling pointer or a leaked handle stops the build instead of crashing a user's program. TeaVM itself comes from [our fork](https://github.com/jarrunner/teavm): TeaVM 0.17.0 plus a few C-backend fixes, one commit each, listed in its JARRUNNER.md; one is reported upstream so far (konsoletyper/teavm#1428), the others are still to be offered.

The result, measured rather than claimed:

- **On Windows it is a real, shipping native program.** jr runs real tools every day. It has a GUI error dialog, progress windows, an HTTPS downloader, resource editing, Authenticode signing, an in-process JVM and an in-process GraalVM native library, all in Java, in about 650 KB.
- **Size.** A hand-written C launcher would be smaller, but less so than you might think. When the Java port reached feature parity with the old C launcher it was about 4.8x its size (370 KB against 77 KB). Most of that is a fixed cost: TeaVM's runtime is paid for once. Packed with UPX, the 626 KB exe of October 2026 came to about 162 KB, roughly what a C launcher with those features would be, by our estimate. See [docs/upx.md](docs/upx.md) for the numbers.
- **Speed.** A jr launch costs about 30 ms on its own. Next to starting a JVM that is noise.
- **Cross-platform.** macOS runs: tested on GitHub's Mac runners and on an Apple silicon Mac (macOS 26), including the Java download, dialogs when opened from Finder or the Dock, self-update of a binary and of an app, and the JVM inside jr's own process. Linux x86_64 and aarch64 are tested on GitHub's runners of each architecture: an app's appended config, the JVM inside jr's process, self-update and the Java download. Windows is the most used.

### What the code looks like

To a Java developer who already knows the OS functions they are calling, it reads as ordinary modern Java (`var`, lambdas, switch expressions, small final classes) with native calls that look like static methods. About a third of the source files contain no native code at all. A typical native piece, shortened from `Crc32.java`:

```java
var crc32 = (RtlComputeCrc32Fn) (Object) fn;      // a function pointer from GetProcAddress
return memScoped(() -> {                           // native memory, freed when the block ends
    var f = WinApi.fopen(cstr(path), cstr("rb"));
    var buf = alloc(READ_CHUNK);
    var crc = 0;
    long n;
    while ((n = WinApi.fread(buf, 1, READ_CHUNK, f)) > 0) {
        crc = crc32.invoke(crc, buf, (int) n);
    }
    WinApi.fclose(f);
    return hex(crc);
});
```

What will feel unfamiliar, in rough order:

1. **Some everyday JDK calls are avoided on purpose.** TeaVM compiles in everything a call can reach, so `String.format` costs about 580 KB, and `String.split` or `toLowerCase` pull in the regex engine and Unicode tables. jr uses small hand-written helpers instead. This surprises Java developers more than anything native does.
2. **C structs are read through generated accessors by offset**, for example `WinOffsets.FILETIME.dwLowDateTime(addr)`. The offsets are checked against the real compiler, so this is safe, but it reads more like C than Java.
3. **Function pointers and callbacks** are small abstract classes extending TeaVM's `Function`, and a function pointer is cast to one.
4. **No reflection**, and C structs cannot be passed by value (a header macro is the workaround).
5. **No Java threads.** Since TeaVM 0.17 async support is off by default, so a build that reaches `Thread.sleep`, `wait` or `join` does not compile, and jr leaves it off. Real OS threads are fine for native work, but Java code must not run on them, because TeaVM's runtime (its garbage collector included) is not thread-safe.

The rules for native memory are short and written at the top of `N.java`: everything is allocated outside the garbage-collected heap, and a pointer never outlives its `memScoped` block.

### What comes next

Planned, not done:

- **macOS**: more testing on real Macs by a person, especially of installed apps and permission prompts. Intel is tested only under Rosetta.
- **Linux apps**: an installer path like macOS' `-Xjr:install`, and dialogs outside a terminal.
- **Native images on macOS and Linux**: today a GraalVM native library is used on Windows only, and the jar runs elsewhere.
- **The POSIX launcher catches up** with the Windows one (for example `-Xjr:doctor` and `-Xjr:repair`).
- **Windows on ARM64**: run on real hardware.
- **Fixes in the bindings generator**, so that the code needs fewer workarounds.

The Windows feature set is essentially complete. Size is watched carefully, but it is no longer the main goal.

## Quick Start - Make JARs Executable System-Wide

The most powerful way to use jr is to make ALL jar files on your system executable like native .exe files:

### Step 1: Set Up File Association

Associate `.jar` files with `jr.exe`:

```batch
# Windows Registry approach (run as Administrator)
ftype jarfile="C:\path\to\jr.exe" "%1" %*
assoc .jar=jarfile
```

Or use Windows Settings:
- Right-click any `.jar` file → Open with → Choose another app
- Browse to `jr.exe` → Check "Always use this app" → OK

### Step 2: Add .JAR to PATHEXT (Optional but Recommended)

This allows running JARs by name without typing `.jar` extension:

```batch
# Add to System Environment Variables
setx PATHEXT "%PATHEXT%;.JAR"
```

Or manually:
- Open System Properties → Environment Variables
- Edit `PATHEXT` variable
- Append `;.JAR` to the end
- Original: `.COM;.EXE;.BAT;.CMD;.VBS;.VBE;.JS;.JSE;.WSF;.WSH;.MSC`
- Updated: `.COM;.EXE;.BAT;.CMD;.VBS;.VBE;.JS;.JSE;.WSF;.WSH;.MSC;.JAR`

**What this gives you:**

```batch
# Double-click JARs from Windows Explorer - they just work!
# (with automatic console/GUI detection and AOT caching)

# Run JARs from command line by name (if in PATH)
myapp.jar arg1 arg2

# Or even without .jar extension
myapp arg1 arg2

# Works everywhere, with automatic AOT speedup (JDK 25+)
```

**No more fragile batch files!** Your JARs become first-class citizens like .exe files.

## Usage

### jr's own options: `-Xjr:`

An app's settings are baked into its exe by [jr-maven-plugin](docs/guide.md). For a one-off override, jr takes options in the style of java's own `-X` options, and they must come **first**, before the jar or the app's arguments:

```batch
jr.exe [-Xjr:options] <jar-file> [app args...]
myapp.exe [-Xjr:options] [app args...]          (an app's own exe, its config baked in)
```

- `-Xjr:<key>=<value>` sets any config key for this run, overriding the config: `-Xjr:jvm=dll`, `-Xjr:aot=false`, `-Xjr:java.home=C:\Java\jdk-25`, `-Xjr:java.version=25+`. Quote values with spaces either way: `"-Xjr:java.home=C:\Program Files\Java\jdk-25"` or `-Xjr:java.home="C:\Program Files\Java\jdk-25"`.
- `-Xjr:yes` don't ask before auto-installing Java.
- `-Xjr:update-check`, `-Xjr:update` check for, or install, the app's next release. With `-Xjr:batch`: no dialogs, one JSON line on stdout.
- `-Xjr:install` (macOS) write the app into `~/Applications` and link the command.
- `-Xjr:doctor`, `-Xjr:repair` (Windows) show, or fix, which Java a launch uses and the state of the jar and AOT cache.
- `-Xjr:runtime=jvm` (Windows) run the app's jar for this run even though a native library is configured.
- `-Xjr:help` show help.

jr reads only the leading run of `-Xjr:` tokens and stops at the first token that is not one. Everything from there on goes to the app exactly as typed, so an app's own `--yes`, `-jar` or even `-Xjr:...` argument is never taken for a jr option and never removed. An unknown `-Xjr:` option is an error, not silently ignored.

These replace the old `--jvm-dll`, `--jvm-exe`, `--enable-aot`, `--disable-aot`, `--java-home=`, `--yes` and `--create-config` flags, which were matched anywhere on the command line and collided with apps' own arguments. Passing one of them where the jar should be gives an error naming its replacement.

### Mode 1: Traditional Mode (Simple JAR Launcher)

Use `jr.exe` directly to launch any JAR file:

```batch
# Basic usage
jr.exe myapp.jar

# With arguments
jr.exe myapp.jar --arg1 value1 --arg2 value2

# Disable AOT cache
jr.exe -Xjr:aot=false myapp.jar

# Specify Java location
jr.exe -Xjr:java.home=C:\Java\jdk-21 myapp.jar

# Run the JVM inside jr.exe itself, instead of spawning java.exe
jr.exe -Xjr:jvm=dll myapp.jar

# No Java found? jr offers to download one - skip the prompt for unattended use
jr.exe -Xjr:yes myapp.jar

# Combined
jr.exe -Xjr:aot=false -Xjr:java.home=C:\Java\jdk-25 myapp.jar --verbose
```

**How it works:**
- When double-clicked from Explorer → runs with `javaw.exe` (no console)
- When run from terminal → runs with `java.exe` (console output visible)
- AOT cache enabled by default for faster subsequent launches

### Mode 2: Your App's Own exe, Its Config Baked In

For an app you ship or run often, [jr-maven-plugin](docs/guide.md) builds `myapp.exe`: a copy of jr with your app's name, icon and version, and the app's config baked into it as a jrc-json. Every `mvn package` builds it again, on your machine or in CI.

```batch
# Simply run the app's exe
myapp.exe

# Command-line arguments are appended to the config's app.args
myapp.exe --extra-arg value
```

The config cannot be overridden by a file placed beside the exe. jr 1.2 and earlier also read a `key=value` file named after the exe (`myapp.jrc`); jr 1.3.0 and later do not. An exe built with an older jr keeps the behaviour of the jr it was built from, so existing exes are unaffected until they are rebuilt.

### Config Keys

These are the settings an app's config carries. In jr-maven-plugin each has a parameter of its own (see [its README](https://github.com/jarrunner/jr-maven-plugin#parameters)), and any of them can be set for one run with `-Xjr:<key>=<value>`.

| Key | Description | Example |
|-----|-------------|---------|
| `vm.args` | JVM arguments (before `-jar`) | `-Xmx512m -Xms128m -Dkey=value` |
| `java.args` | Java arguments (`-jar`, `-cp`, main class) | `-jar myapp.jar` or `-cp lib/*;app.jar com.Main` |
| `app.args` | Application arguments (after jar/class) | `--config app.xml --verbose` |
| `aot` | Enable/disable AOT cache | `true` or `false` |
| `jvm` | How the JVM is started | `exe` (default on Windows and Linux) or `dll` (default on macOS) |
| `log.file` | Debug log file path | `myapp.log` |
| `log.level` | Log verbosity | `info`, `warning`, `error`, `none` |
| `log.overwrite` | Overwrite log on each run | `true` or `false` (default: append) |
| `java.version` | Required Java: `NN` and `NN+` both mean at least NN, with NN preferred | `25`, `21+` (default: any Java; installs 25 if none) |
| `java.min`, `java.preferred`, `java.max` | The same, set separately (not together with `java.version`) | `21`, `25`, `25` |
| `java.type` | What auto-install downloads | `jre` (default) or `jdk` |
| `java.autoinstall` | Enable/disable auto-installing a missing JDK | `true` (default) or `false` |
| `java.home` | Use exactly this JDK: no PATH lookup, no version check, no install | `C:\Java\jdk-25` |

#### Priority System

Settings are applied in this order (later overrides earlier):
1. Built-in defaults
2. The config baked into the exe
3. Environment variables (`JR_JAVA_AUTOINSTALL`, `JR_ASSUME_YES`)
4. `-Xjr:` options on the command line

The app's own arguments are not overridden but appended: with `app.args` set to `--mode production` in the config, `myapp.exe --debug` runs the app with `--mode production --debug`.

### Launch Mode: One Process Per App (`jvm=dll`)

On Windows, by default `jr` spawns `java.exe` as a child process. That works, but every Java
application on the machine then shows up as an indistinguishable `java.exe`:

```
myapp.exe          <- the launcher, exits immediately in GUI mode
  java.exe         <- your application actually lives here
java.exe           <- somebody else's application
java.exe           <- a build tool
```

Killing one application by name (`taskkill /IM java.exe`) kills all of them.

Setting `jvm=dll` loads the JVM into the launcher process instead, so the
application *is* the executable:

```
myapp.exe          <- the JVM and your application, one process
otherapp.exe       <- a different application, separately killable
```

Now `taskkill /IM myapp.exe` targets exactly one application, Task Manager shows
a meaningful name, and per-application firewall rules, window grouping and
process monitoring all work the way they do for native programs.

**How it works:** `java.exe` is itself a ~30 KB stub whose `main()` loads
`jli.dll` and calls `JLI_Launch()`, which loads `bin\server\jvm.dll`. In
`jvm=dll` mode `jr` does exactly the same thing from its own `main()`. Because
the real JDK launcher does the work, every `java.exe` feature is preserved:
`-jar` manifest handling (`Main-Class`, `Class-Path`), classpath wildcards,
`--module`, `@argfiles`, `JDK_JAVA_OPTIONS`, AOT cache flags, exit codes,
stdin/stdout/stderr and redirection.

**Enable it per-application** in the app's config (jr-maven-plugin's `jvmMode`), or per-invocation on the command
line:

```batch
jr.exe -Xjr:jvm=dll myapp.jar        # force in-process
jr.exe -Xjr:jvm=exe myapp.jar        # force child process (the Windows default)
```

`-Xjr:` options override the app's config.

**Notes:**
- `jli.dll` is located next to the `java.exe`/`javaw.exe` that was resolved from
  `PATH` or `java.home`, following symlinks (such as the Oracle `javapath`
  shim) and falling back to `%JAVA_HOME%`.
- If `jli.dll` cannot be found or loaded, `jr` logs a warning and falls back to
  spawning `java.exe`, so enabling this can not stop an application from
  starting.
- In GUI mode there is no console, so the standard streams are pointed at `NUL`.
  Unlike `javaw.exe`, `System.console()` is therefore non-null; writes to
  `System.out` succeed and are discarded rather than failing.
- The launcher no longer exits early in GUI mode - it can't, it is the
  application. This is the point of the mode, but it means the process stays in
  the process list for the application's whole lifetime.

### Native images: no JVM needed (Windows)

An app built with GraalVM `native-image --shared` can ship that library next to its jar. jr-maven-plugin puts it in the app's config, one entry per platform, and jr then:

- downloads it on the first run (with its progress bar or window), checks the download's SHA-256, unpacks it and keeps it in `%USERPROFILE%\.jr\cache\native\<sha256>\`, one folder per version, named by that checksum;
- checks the library at every launch (CRC32 by default) and runs it inside its own process: no Java needed on the machine, and the app keeps its own exe, icon, update check and console or GUI handling;
- runs the jar on a JVM instead if anything fails before the app starts (download, checksum, a library that does not load), on a platform the config has no library for, or with `-Xjr:runtime=jvm`.

The details, including the entry points the library exports, are in [docs/apps.md](docs/apps.md#native-images-a-graalvm-native-image-inside-jrs-process-native-windows). jr-apputils prunes old library versions after an update, as it does for jars.

### The jar cache and old versions

An app whose config names its jar by URL keeps the downloaded jar in `~/.jr/cache/jars/<sha256>/` (`%USERPROFILE%\.jr\cache\jars\<sha256>\` on Windows), and an update leaves the old version there. jr records which app owns each slot (a `.jr-owner` file) and never deletes anything itself: the app decides what to keep. [jr-apputils](https://github.com/jarrunner/jr-apputils) does it for an app by default, keeping one previous version after each update. To clear what is left by hand, or to let an AI agent do it, follow [docs/cache-cleanup.md](docs/cache-cleanup.md).

### AOT Cache Management

**How AOT Works:**

The launcher automatically manages AOT (Ahead-of-Time) cache files for JDK 25+:

1. **First Run**: Creates AOT cache file
   - The file name encodes the JAR size and modification time, and on Windows also which Java made it
   - Takes a bit longer to start

2. **Subsequent Runs**: Reuses existing cache
   - Starts faster
   - Automatic cache invalidation when JAR changes

3. **JAR Update**: Detects changes automatically
   - Old cache files are cleaned up
   - New cache created on next run

**AOT Cache Filename Format:**
```
<jarname>.<size>.<modtime>.<java>.aot     Windows
<jarname>.<size>.<modtime>.aot            macOS and Linux
```

The cache sits beside the jar. On macOS, if that folder is inside an `.app` or not writable, it goes to `~/Library/Caches/jr/aot`.

**Control AOT:**

```batch
# Disable for a single run (command-line)
jr.exe -Xjr:aot=false myapp.jar
```

To disable it for good, set `aot=false` in the app's config (jr-maven-plugin's `<aot>false</aot>`).

### Automatic Java Installation

If no Java is found (not on PATH, no `java.home`, no matching config), or the Java on PATH doesn't satisfy the config's `java.version`, jr offers to download one instead of just failing:

```batch
# Normal use - asks first (console: Y/n prompt, GUI: Yes/No dialog)
jr.exe myapp.jar

# Skip the prompt (unattended/scripted use)
jr.exe -Xjr:yes myapp.jar
```

**How it works:**
1. Downloads a matching **Eclipse Temurin** build for the requested major version (default: 25), for the machine's native architecture, via the [Foojay Disco API](https://api.foojay.io) - the same API [jbang](https://www.jbang.dev/) itself uses. On Windows on ARM64 it installs a native ARM64 JDK: Temurin where one is published, otherwise **Azul Zulu** (Temurin has no Windows ARM64 build of some versions, 25 among them), and Temurin x64 under emulation only if neither exists.
2. Installs it into `%USERPROFILE%\.jbang\cache\jdks\<version>\` (on macOS and Linux `~/.jbang/cache/jdks/<version>`, from Temurin's `.tar.gz`; on macOS the question is a dialog when the app was opened from Finder or the Dock) - **the exact same cache location jbang uses**, so the two tools share downloads. If jbang already installed that version, jr uses it directly with no download; if jr installs one first, `jbang jdk list` picks it up automatically.
3. Verifies the download's SHA256 checksum before extracting anything.
4. Extracts with the `tar.exe` already bundled with Windows (10 1803+) - no bundled archive library.
5. Shows progress matching how jr was launched: a text progress bar in console mode, a small native progress window in GUI mode.

This makes an app's own exe + its shaded jar a genuinely standalone distributable - it works even on a machine with no JDK installed at all.

**Control it** with config keys (see [Config Keys](#config-keys)), baked in by jr-maven-plugin (`javaVersion`, `javaMin` / `javaPreferred` / `javaMax`, `javaType`, `javaAutoinstall`) or given for one run as `-Xjr:` options:

- `java.version=25` (or `25+`) means at least 25, with 25 preferred; `java.min` / `java.preferred` / `java.max` set the three separately. jr uses an installed Java of exactly the preferred version; if there is none it offers to download one; only then does it take an installed newer (or older, down to the minimum) Java. The version is read from the JDK's own `release` file, so the check costs no extra JVM start. `java.home` is an explicit choice and is never version-checked.
- `java.autoinstall=false` turns the whole feature off: jr fails immediately instead of downloading.

### Branding a Launcher: Icon, Version Info, Signing

jr can turn a copy of itself into a branded launcher - its own icon, its own name in Task Manager, its own version, signed - with no rcedit or signtool. It uses only Windows' own machinery (the resource-update API, and `mssign32.dll`, which is what signtool itself calls), so it adds no dependency.

```batch
# A branded copy of jr.exe: icon, version info, and the name Task Manager shows
jr.exe -Xjr:make=myapp.exe -Xjr:icon=myapp.ico -Xjr:version=1.4.0.0 ^
       "-Xjr:version.FileDescription=My App" -Xjr:version.ProductName=MyApp ^
       "-Xjr:version.CompanyName=Example Ltd"

# ...and signed, with a timestamp (password comes from the environment, never the command line)
set JR_SIGN_PASSWORD=...
jr.exe -Xjr:make=myapp.exe -Xjr:icon=myapp.ico -Xjr:sign=codesign.pfx -Xjr:sign.timestamp=http://timestamp.digicert.com

# Edit an existing exe in place instead of making a copy
jr.exe -Xjr:edit=myapp.exe -Xjr:version=1.4.1.0

# See what is in an exe
jr.exe -Xjr:list-resources=myapp.exe
```

Then bake the config in with `-Xjr:resource.RCDATA.JRC=myapp.jrc.json` (see the [guide](docs/guide.md#without-maven); jr-maven-plugin does all of this for you). With `jvm=dll`, Task Manager shows the app under its own description and icon.

| Option | What it does |
|--------|--------------|
| `-Xjr:make=<out.exe>` | Copy this exe to `out.exe`, then apply the options below |
| `-Xjr:edit=<exe>` | Apply them to an existing exe, in place |
| `-Xjr:icon=<file.ico>` | Replace the main icon (the one Explorer and the taskbar show) |
| `-Xjr:version=<a.b.c.d>` | File and product version; `-Xjr:file-version=` / `-Xjr:product-version=` set one |
| `-Xjr:version.<Name>=<text>` | Any version string: `FileDescription` (Task Manager's name), `ProductName`, `CompanyName`, `LegalCopyright`, `OriginalFilename`, ... |
| `-Xjr:manifest=<file>` | The application manifest |
| `-Xjr:execution-level=<level>` | `asInvoker`, `highestAvailable` or `requireAdministrator` - changed inside the existing manifest, or a minimal one is generated |
| `-Xjr:string.<id>=<text>` | A string-table entry |
| `-Xjr:resource.<type>.<name>=<file>` | Any other resource, raw from a file. Type: a number, `RCDATA`, `HTML`, `MANIFEST`, or a custom name |
| `-Xjr:sign=<file.pfx>` | Authenticode-sign (SHA-256). Password from `JR_SIGN_PASSWORD`. The key is used in memory only and never lands in the Windows key store |
| `-Xjr:sign.thumbprint=<sha1>` | Sign with a certificate from the Windows Personal store (current user, then machine) instead - e.g. one on a hardware token |
| `-Xjr:sign.timestamp=<url>` | RFC 3161 timestamp server, so the signature outlives the certificate |
| `-Xjr:list-resources=<exe>` | Print an exe's resources |

The order is always copy, remove any old signature, resources, sign. Signing comes last because any later change to the file invalidates the signature. For the same reason, editing an already-signed exe removes its signature (and says so), rather than leaving a broken one behind. Existing resources are replaced in their own language rather than duplicated, and version fields you don't set are kept.

### Debug Logging

Logging is **opt-in only** and never happens automatically:

Set `log.file` (and optionally `log.level`, `log.overwrite`) in the app's config, or for one run:

```batch
jr.exe -Xjr:log.file=myapp.log -Xjr:log.level=info myapp.jar
```

**Log Content:**
```
========================================
Java Runner Log - 2025-11-21 17:05:06
========================================
[INFO] Launcher started: myapp.exe
[INFO] Execution mode: Console
[INFO] Java executable: java.exe
[INFO] AOT enabled: true
[INFO] Found Java in PATH: C:\Java\jdk-25\bin\java.exe
[INFO] Using config-based mode
[INFO] Creating new AOT cache: myapp.g2.4ZBZgN.aot
[INFO] Final command: "C:\Java\jdk-25\bin\java.exe" -Dio.github.jarrunner.jr.startMicros=0 ...
[INFO] Java process started successfully (PID: 2680)
[INFO] Java process exited with code: 0
========================================
```

**Perfect for troubleshooting:**
- Configuration parsing
- Java detection
- AOT decisions
- Full command line executed
- Exit codes

## Use Cases

**Primary Use Case (Recommended):**
1. **System-wide JAR execution** - Set up file association + PATHEXT, make ALL jars executable like .exe files (with automatic AOT!)

**Other Use Cases:**
2. **Branded Application Launchers** - Build `yourapp.exe` with jr-maven-plugin (name, icon, version, config baked in) and distribute it with the jar, or let it download the jar
3. **Multi-Java Environments** - Test JARs with different Java versions using `-Xjr:java.home=`
4. **Complex Launch Configurations** - Bake JVM settings, Java version and arguments into the app's exe
5. **Desktop Shortcuts** - Create shortcuts that work both ways (console and GUI)
6. **Batch Scripts** - Use in automation where you need proper exit codes
7. **Individually manageable services/apps** - Set `jvm=dll` so each app is its own named process you can kill, monitor or firewall on its own

## Testing

`tests/windows/` holds PowerShell checks (self-update, native images; see its README). `tests/posix/` holds the checks for macOS and Linux: `jvm=dll`, self-update, Java download, `-Xjr:install` and the installed app's signature and identity, and `TrailerTest.java` (run with `java`) for a Linux app's appended config. The release workflow runs them on GitHub's Mac runner and on Linux x86_64 and aarch64 runners.

## Technical Details

- **Language**: Java, compiled to C by TeaVM and to a native exe by llvm-mingw (see [Java compiled to a native exe](#java-compiled-to-a-native-exe))
- **Size**: about 650 KB (Windows x64)
- **Dependencies**: only DLLs that ship with Windows (kernel32, user32, the Universal C Runtime that is part of Windows 10 and 11, winhttp, bcrypt and a few more)
- **Config**: a jrc-json baked into the exe (an `RCDATA/JRC` resource; a `__DATA,__jrc` section on macOS), written by jr-maven-plugin
- **Behavior** (`jvm=exe`, default):
  - Console mode: Waits for process, returns exit code
  - GUI mode: Launches and exits immediately
- **Behavior** (`jvm=dll`):
  - Both modes: the JVM runs in the launcher process, which returns the
    application's exit code when the JVM is done

## How It Works (Windows)

1. **Console Detection**: Uses Windows API to detect if the process has an attached console
   - `AttachConsole(ATTACH_PARENT_PROCESS)` - tries to attach to parent console
   - `GetConsoleMode()` - checks if console already exists

2. **Java Selection**:
   - Console detected → uses `java.exe`
   - No console → uses `javaw.exe`

3. **Java Location**:
   - If `java.home` is set (in the config or `-Xjr:java.home=`) → uses `<java.home>\bin\java[w].exe`
   - Otherwise → searches PATH environment variable

4. **Config Loading**:
   - Reads the jrc-json baked into its own exe; a file beside the exe is never read
   - If there is none: traditional mode (the first argument is the jar)

5. **AOT Cache Management** (if enabled):
   - Calculates AOT cache filename: `<jarname>.<size>.<modtime>.<java>.aot` (size and time in base 52)
   - Checks if cache exists for current JAR version
   - If exists: passes `-XX:AOTCache=<path>` to JVM
   - If not: passes `-XX:AOTCacheOutput=<path>` to create new cache
   - Automatically cleans up outdated AOT files from previous JAR versions

6. **Performance Timing**:
   - Records start time using high-resolution performance counter
   - Records time before JVM invocation
   - Passes `-Dio.github.jarrunner.jr.*` properties: `startMicros`, `beforeJvmMicros`, `exe` (its own path), and the whole jrc-json, one property per leaf named by its path (`app.id`, `app.version`, `update.url`, `jvm.vmArgs.0`, ...), so an app can read its own config and show its own update notice (the C launcher, `jr_legacy_c`, still passes the old `jarrunner.start.micros` / `jarrunner.beforejvm.micros`)
   - Java code can read these properties to measure launcher overhead

7. **Execution**:
   - Constructs command: `"path\to\java.exe" [timing-props] [vm.args] [aot-cache] [java.args] [app.args] [cmdline-args]`
   - `jvm=exe` (default): runs it with `CreateProcess()` using handle
     inheritance for proper I/O, waits for completion and returns the same exit
     code
   - `jvm=dll`: hands the identical command string to the JDK's own
     `JLI_CmdToArgs()` + `JLI_Launch()` in `jli.dll`, which loads
     `bin\server\jvm.dll` into this process. Same string in both modes, so
     argument parsing, quoting and precedence can not drift apart.

## Examples

Each example is jr-maven-plugin configuration in the app's `pom.xml` (see the [guide](docs/guide.md) for the whole plugin block). `mvn package` then builds `target/jr/<name>.exe` with these settings baked in.

### Example 1: Simple Web Server

```xml
<configuration>
  <name>webserver</name>
  <vmArgs><vmArg>-Xmx1g</vmArg><vmArg>-Xms256m</vmArg></vmArgs>
  <appArgs><appArg>--port</appArg><appArg>8080</appArg><appArg>--host</appArg><appArg>0.0.0.0</appArg></appArgs>
  <javaVersion>25</javaVersion>
</configuration>
```

```batch
webserver.exe
```

### Example 2: Development Tool with Custom JDK

```xml
<configuration>
  <name>devtool</name>
  <vmArgs><vmArg>-Xmx512m</vmArg><vmArg>-Ddev.mode=true</vmArg></vmArgs>
  <aot>false</aot>
</configuration>
```

Run with a custom JDK and a debug log, for one run:
```batch
devtool.exe -Xjr:java.home=C:\Java\jdk-21 -Xjr:log.file=devtool-debug.log -Xjr:log.overwrite=true
```

### Example 3: Classpath-Based Application

```xml
<configuration>
  <vmArgs><vmArg>-Xmx2g</vmArg></vmArgs>
  <javaArgs>-cp lib/*;app.jar com.example.Main</javaArgs>
  <appArgs><appArg>--config</appArg><appArg>production.xml</appArg></appArgs>
</configuration>
```

## Comparison with Other Tools

**vs Launch4j / WinRun4J:**
- One exe with nothing to install alongside it (about 650 KB)
- Automatic AOT cache support (faster startup with JDK 25+)
- Automatic console/GUI detection (no manual config needed)
- Finds or downloads a suitable Java by itself
- Works without config files (can also work with config when needed)
- The same build also gives the app a macOS binary or `.app`

**vs jpackage (bundled JRE approach):**
- About 100x smaller (doesn't bundle a JRE - about 650 KB vs 50+ MB)
- Users can use any Java version they want
- Easier updates (just replace the JAR, no need to rebuild the entire package)
- Still gets AOT performance benefits with JDK 25+

**vs GraalVM native-image:**
- Your app stays an ordinary jar: no native-image build, no reflection or JNI configuration
- Much faster build times (only jr itself is compiled ahead of time, once, not your app)
- Flexibility to swap Java versions
- Works with all Java code
- Not either-or: an app that does have a native-image build can ship it too, and jr runs it where there is one and the jar everywhere else (see [Native images](#native-images-no-jvm-needed-windows))

**The Philosophy:**
jr doesn't try to hide that your app is Java. It embraces it. It just makes the execution experience feel native - double-click to run, automatic console handling, fast startup with AOT, executable from command line. Best of both worlds.

## Privacy & Security

- **No Embedded Paths**: Executable doesn't contain build machine paths
- **Portable**: Can be moved between directories/systems
- **No Telemetry**: No data collection or phone-home features (see [Privacy](#privacy))
- **Source Available**: The full Java source is in this repository, and release builds are made from it by GitHub Actions
- **Checksums**: Each release carries `SHA256SUMS`. The release exes are not code-signed; `-Xjr:sign` signs copies you brand yourself with your own certificate

### Privacy

This program will not transfer any information to other networked systems unless specifically requested by the user or the person installing or operating it. jr uses the network only for these, and only when asked to:

- **Java auto-install**: when no suitable Java is found, jr asks first (console Y/n or a dialog), and only on a yes contacts the [Foojay Disco API](https://api.foojay.io) and downloads an Eclipse Temurin JDK or JRE (on Windows on ARM64, an Azul Zulu build where Temurin publishes none). It can be turned off with `java.autoinstall=false`.
- **Downloading the app's jar**, when its config names a URL or Maven coordinates for it instead of a local file. The download is checked against the sha256 in the config.
- **Update checks and self-update**, only when run with `-Xjr:update-check` or `-Xjr:update`, from the update URL in the app's config.

## License

Apache License 2.0 - see [LICENSE](LICENSE).

## Contributing

Contributions welcome! Please ensure:
- Code follows existing style
- Test on Windows 10/11
- Update documentation for new features

## aot — making the cache worth having (companion library)

`aot=true` in an app's config tells jr to build an AOT cache, but jr cannot decide *what goes in it*: the JVM
assembles the cache from whatever the training run happened to load. A cache trained on `mytool --help` is
worse than no cache at all, because naming a cache also switches off the default CDS archive.

[jarrunner/aot](https://github.com/jarrunner/aot) is the Java side of that — a dependency-free library
(`io.github.jarrunner:aot`) an application uses to load itself on purpose during jr's training run.
It is what jr signals with `JR_AOT_STATE=creating`. See **[its README](https://github.com/jarrunner/aot#readme)** for how to wire it in, how to choose what to
load (measured: bigger is *not* automatically better), how to record method profiles as well as classes
(JEP 515), and how to build the cache in the Maven lifecycle.

Two things documented there that bite in `jr` itself:

- **jr's AOT is jar-only, and that is a JVM restriction, not a jr one.** The JVM refuses to dump a cache
  when the classpath holds a non-empty directory (`Cannot have non-empty directory in paths`). So a config
  with `aot=true` that launches `-cp target\classes;lib\*` has never had a cache. Worth surfacing in jr:
  today it silently does nothing.
- The cache is keyed on the jar's size and mtime (`<name>.<size>.<mtime>.aot`), which is why it retrains
  automatically after a rebuild.

## Support

For issues, questions, or feature requests, please file an issue in the repository.
