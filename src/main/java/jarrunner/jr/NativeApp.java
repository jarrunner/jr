package jarrunner.jr;

import org.teavm.interop.Address;
import java.util.ArrayList;
import java.util.List;

import static jarrunner.jr.N.*;

/**
 * PRP-001W: runs an app built as a GraalVM native-image shared library (a dll) in this process, instead of its jar
 * on a JVM. Configured like the jar: {@code native.sources} (url or path entries) pinned by {@code native.sha256}.
 *
 * Where it lives: {@code %USERPROFILE%\.jr\cache\native\<sha256>\} (JR_NATIVE_CACHE_DIR overrides), a folder named by
 * the SHA-256 of what was downloaded (the zip, or the dll itself when it is not zipped). The folder is built in a
 * temp folder beside it and moved into place whole, so a slot that exists is complete. It holds the dll (and whatever
 * else the zip carried, flat), {@code .jr-native} ("&lt;dll&gt; &lt;size&gt;", written once the download was verified and
 * extracted; a launch only compares the size, a 67 MB dll is not hashed per launch) and {@code .jr-owner} (the app, as
 * for the jar cache, so the app can prune its old versions: jr-apputils NativeCache).
 *
 * jr never falls back once the app's {@code jr_main} was called: everything that can go wrong before it (no network,
 * a wrong checksum, a dll that does not load or lacks the entry, an isolate that cannot be created) returns null and
 * the caller runs the jar. After it, the app's return value is the exit code, whatever it did.
 */
public final class NativeApp {
    private NativeApp() {}

    /** Why the last {@link #run} returned null. */
    static String reason = "";

    /** This exe's own platform, as the plugin names it in the update file: windows-x86_64 or windows-aarch64. It is the
     *  EXE's architecture (a dll must match the process), not the machine's: an x64 exe under emulation on ARM64 is x86_64. */
    static String platform() {
        return JavaHomeProbe.selfMachine() == WinApi.IMAGE_FILE_MACHINE_ARM64 ? "windows-aarch64" : "windows-x86_64";
    }

    /** The native.* and runtime keys of Config.applyKey (lower case). */
    static void applyKey(Config c, String key, String value) {
        switch (key) {
            case "native.sha256" -> c.nativeSha256 = AsciiStr.lower(value);
            case "native.crc32" -> c.nativeCrc32 = AsciiStr.lower(value);
            case "native.dllsha256" -> c.nativeDllSha256 = AsciiStr.lower(value);
            case "native.file" -> c.nativeFile = value;
            case "native.zip" -> c.nativeZip = AsciiStr.equalsIgnoreCase(value, "true") ? "true" : "false";
            case "native.path" -> c.nativePath = value;
            case "native.url" -> c.nativeUrls = "u" + value + "\n";
            case "native.verify" -> c.nativeVerify = AsciiStr.lower(value);
            default -> c.runtime = AsciiStr.lower(value); // "runtime": jvm, or native
        }
    }

    /** An https address, or http to this machine itself (a local mirror, for tests): the SHA-256 pins the content either way. */
    static boolean urlAllowed(String url) {
        return url != null && (url.startsWith("https://") || GitHubSource.is(url) || loopback(url, "http://127.0.0.1") || loopback(url, "http://localhost"));
    }

    private static boolean loopback(String url, String prefix) {
        return url.startsWith(prefix) && (url.length() == prefix.length() || url.charAt(prefix.length()) == ':' || url.charAt(prefix.length()) == '/');
    }

    /** The app's exit code, or null when the library could not be used (nothing of the app ran; {@link #reason} says why). */
    @Unsafe("trusts that the library's graal_create_isolate and jr_main have the signatures the Graal*Fn classes declare")
    static Integer run(Config config, List<String> typedArgs, boolean hasConsole, boolean guiMode) {
        var dll = locate(config, hasConsole, guiMode);
        if (dll == null) {
            return skip(reason);
        }
        note("loading ", dll);
        var lib = WinApi.loadLibraryExW(dll, NULL, WinApi.LOAD_WITH_ALTERED_SEARCH_PATH);
        if (lib.toLong() == 0) {
            return skip(j("Windows could not load ", dll, ", error ", String.valueOf(WinApi.getLastError()), ""));
        }
        var createAddr = WinApi.getProcAddress(lib, "graal_create_isolate");
        var entryAddr = WinApi.getProcAddress(lib, "jr_main");
        if (createAddr.toLong() == 0 || entryAddr.toLong() == 0) {
            WinApi.freeLibrary(lib);
            return skip(j(dll, " lacks graal_create_isolate or jr_main", "", "", ""));
        }
        handOver(lib); // stays loaded until the process ends: the app runs from it
        // The app's std handles, as for an in-process JVM: bound to the console, or to NUL when there is none.
        ConsoleMode.rebindConsoleStdStreams(hasConsole);
        var isolate = ptrVar();
        var thread = ptrVar();
        var created = ((GraalCreateIsolateFn) (Object) createAddr).invoke(NULL, isolate, thread);
        if (created != 0) {
            return skip(j("graal_create_isolate failed with ", String.valueOf(created), "", "", ""));
        }
        Log.info("native: isolate created");
        var args = new ArrayList<String>(splitArgs(config.appArgs));
        args.addAll(typedArgs);
        var argv = Buf.alloc((args.size() + 1) * Address.sizeOf());
        for (var i = 0; i < args.size(); i++) {
            argv.putAddress(i * Address.sizeOf(), utf8(args.get(i)));
        }
        argv.putAddress(args.size() * Address.sizeOf(), NULL);
        var setExit = WinApi.getProcAddress(lib, "jr_set_exit_callback");
        if (setExit.toLong() != 0) {
            NativeExitHook.install(setExit, ptrOf(thread));
        }
        note("exit hook ", NativeExitHook.armed ? "armed" : "not available");
        var setProperty = WinApi.getProcAddress(lib, "jr_set_property");
        note("properties ", setProperty.toLong() == 0 ? "not passed: the library has no jr_set_property"
                : j("passed: ", String.valueOf(passProperties(config, setProperty, ptrOf(thread))), "", "", ""));
        Cstr.setEnv("JR_NATIVE_DLL", dll); // for the app (jr-apputils NativeCache): which slot is running
        note("calling jr_main, arguments: ", String.valueOf(args.size()));
        var code = ((GraalEntryFn) (Object) entryAddr).invoke(ptrOf(thread), args.size(), argv.ptr());
        NativeExitHook.armed = false;
        // no graal_tear_down_isolate: it hangs while a daemon thread lives (PRP-001W, measured); the process ends next
        return code;
    }

    /** Hands the app what a JVM gets as -Dio.github.jarrunner.jr.* options (PRP-001Z): one jr_set_property call per
     *  property, full name and value in UTF-8, the exe's real path (no 8.3 short form: nothing reads it in a code page).
     *  The library copies each string, so the arena is reset after every call. The number of properties passed. */
    @Unsafe("trusts that the library's jr_set_property has the signature GraalSetPropertyFn declares")
    private static int passProperties(Config config, Address fn, Address thread) {
        var props = new ArrayList<String>();
        CmdLineBuilder.appProperties(config, ExeInfo.fullPath(), props);
        var set = (GraalSetPropertyFn) (Object) fn;
        for (var i = 0; i < props.size(); i += 2) {
            var mark = mark();
            try {
                set.invoke(thread, utf8(CmdLineBuilder.PROPERTY_PREFIX + props.get(i)), utf8(props.get(i + 1)));
            } finally {
                release(mark);
            }
        }
        return props.size() / 2;
    }

    /** One concatenation site for every message (TeaVM inlines a StringBuilder sequence at each + site). */
    private static String j(String a, String b, String c, String d, String e) {
        return new StringBuilder(a).append(b).append(c).append(d).append(e).toString();
    }

    private static void note(String what, String detail) {
        Log.info(j("native: ", what, detail, "", ""));
    }

    private static Integer skip(String why) {
        reason = why;
        Log.warn(j("native: not used, the jar runs instead: ", why, "", "", ""));
        return null;
    }

    /** The config's app.args (one string, quoted where needed) split by Windows' own rules. */
    @Unsafe("trusts CommandLineToArgvW's count n for the length of the pointer array it returns")
    private static List<String> splitArgs(String text) {
        if (text.isBlank()) {
            return new ArrayList<>();
        }
        return memScoped(() -> {
            var out = new ArrayList<String>();
            var count = intVar();
            var argv = WinApi.commandLineToArgvW(wcstr(j("x ", text, "", "", "")), count);
            var n = argv.toLong() == 0 ? 0 : intOf(count);
            var array = Buf.wrap(argv, n * Address.sizeOf());
            for (var i = 1; i < n; i++) {
                out.add(wstring(array.getAddress(i * Address.sizeOf())));
            }
            if (argv.toLong() != 0) WinApi.localFree(argv);
            return out;
        });
    }

    // ---- finding (and, on first use, fetching) the dll ----

    /** The dll's path, or null with {@link #reason} set. */
    private static String locate(Config config, boolean hasConsole, boolean guiMode) {
        reason = "";
        if (!config.nativePath.isEmpty()) {
            if (!FileIo.exists(config.nativePath)) {
                reason = j("native path ", config.nativePath, " does not exist", "", "");
                return null;
            }
            note("local library, as it is: ", config.nativePath);
            return config.nativePath;
        }
        var sha = config.nativeSha256;
        if (!isSha256(sha)) {
            reason = j("native.sha256 must be 64 hex characters, got '", sha, "'", "", "");
            return null;
        }
        var root = cacheRoot();
        if (root == null) {
            reason = "USERPROFILE is not set, so there is nowhere to keep the native library";
            return null;
        }
        var slot = j(root, "\\", sha, "", "");
        var cached = fromSlot(config, slot);
        if (cached != null) {
            note("cached: ", cached);
            return cached;
        }
        var list = config.nativeUrls;
        for (var at = 0; at < list.length(); ) {
            var end = list.indexOf('\n', at);
            var url = list.substring(at + 1, end);
            at = end + 1;
            if (!urlAllowed(url)) {
                reason = j("native url must be https://, got ", url, "", "", "");
                continue;
            }
            if (fetch(config, url, sha, root, slot, hasConsole, guiMode)) {
                var made = fromSlot(config, slot);
                if (made != null) return made;
                reason = j("the slot ", slot, " is not usable", "", "");
            }
        }
        if (reason.isEmpty()) reason = "no native url is configured";
        return null;
    }

    /** The dll of a complete slot, or null: the record must be there and the dll must have the recorded size. */
    private static String fromSlot(Config config, String slot) {
        var record = FileIo.readAll(j(slot, "\\.jr-native", "", "", ""));
        if (record == null) return null;
        // "<file> <size> <crc32> <sha256>", split from the end (the file name may hold spaces)
        var line = record.strip();
        var s3 = line.lastIndexOf(' ');
        var s2 = s3 < 1 ? -1 : line.lastIndexOf(' ', s3 - 1);
        var s1 = s2 < 1 ? -1 : line.lastIndexOf(' ', s2 - 1);
        if (s1 <= 0) return null;
        var dll = j(slot, "\\", line.substring(0, s1), "", "");
        if (!FileIo.exists(dll) || Atoi.parse(line.substring(s1 + 1, s2)) != FileInfo.size(dll)) return null;
        // The per-launch check, as for the jar: crc32 by default (the exe's baked value, else the record's), sha256 when
        // asked, none reads nothing. The size above is always compared.
        var mode = config.nativeVerify;
        if (mode.equals("none")) return dll;
        var sha = mode.equals("sha256");
        var expected = sha ? (config.nativeDllSha256.isEmpty() ? line.substring(s3 + 1) : config.nativeDllSha256)
                : (config.nativeCrc32.isEmpty() ? line.substring(s2 + 1, s3) : config.nativeCrc32);
        var actual = sha ? Sha256.ofFile(dll) : Crc32.ofFile(dll);
        if (actual != null && AsciiStr.equalsIgnoreCase(actual, expected)) return dll;
        Log.warn(j("native: ", dll, " has changed since it was verified (", sha ? "SHA-256" : "CRC32", ")"));
        return null;
    }

    private static boolean fetch(Config config, String url, String sha, String root, String slot, boolean hasConsole, boolean guiMode) {
        Dirs.mkdirRecursive(root);
        var name = fileNameOf(url);
        var zipped = config.nativeZip.isEmpty() ? AsciiStr.lower(name).endsWith(".zip") : config.nativeZip.equals("true");
        var part = j(root, "\\", sha, ".part", "");
        note("downloading ", url);
        var progress = new Progress(guiMode, hasConsole, j(ExeInfo.baseNameNoExt(), " - Downloading", "", "", ""), j("Downloading ", name, "...", "", ""));
        var ok = Http.downloadToFile(url, part, progress, true);
        progress.finish();
        if (!ok) {
            reason = j("could not download ", url, " (the next run resumes)", GitHubSource.why(url), "");
            return false;
        }
        var actual = Sha256.ofFile(part);
        if (actual == null || !AsciiStr.equalsIgnoreCase(actual, sha)) {
            WinApi.deleteFileW(part);
            reason = j("the download of ", url, " is not native.sha256: ", String.valueOf(actual), "");
            return false;
        }
        note("download verified", "");
        var tmp = j(root, "\\.tmp-", sha.substring(0, 8), "-", String.valueOf(WinApi.getTickCount64()));
        Dirs.removeDirTree(tmp);
        Dirs.mkdirRecursive(tmp);
        var file = config.nativeFile.isEmpty() ? (zipped ? name.substring(0, name.length() - 4) : name) : config.nativeFile;
        if (zipped) {
            if (!extract(part, tmp)) {
                return failBuild(tmp, j("tar.exe could not extract ", part, "", "", ""));
            }
            WinApi.deleteFileW(part);
            if (!FileIo.exists(j(tmp, "\\", file, "", ""))) {
                var dlls = Dirs.matching(tmp, "*.dll");
                if (dlls.size() != 1) {
                    return failBuild(tmp, j("the zip has no ", file, " and not one other .dll (native.file)", "", ""));
                }
                file = dlls.get(0);
            }
        } else if (WinApi.moveFileExW(part, j(tmp, "\\", file, "", ""), 0) == 0) {
            return failBuild(tmp, j("could not move the download into ", tmp, "", "", ""));
        }
        var dll = j(tmp, "\\", file, "", "");
        var own = Sha256.ofFile(dll);
        var crc = Crc32.ofFile(dll);
        if (own == null || crc == null || (!config.nativeDllSha256.isEmpty() && !AsciiStr.equalsIgnoreCase(own, config.nativeDllSha256))) {
            return failBuild(tmp, j(file, " is not native.dllSha256: ", String.valueOf(own), "", ""));
        }
        if (!config.nativeCrc32.isEmpty() && !AsciiStr.equalsIgnoreCase(crc, config.nativeCrc32)) {
            return failBuild(tmp, j(file, " is not native.crc32: ", crc, "", ""));
        }
        FileIo.writeAll(j(tmp, "\\.jr-owner", "", "", ""), j(config.appId.isEmpty() ? ExeInfo.baseNameNoExt() : config.appId, "\n", "", "", ""));
        FileIo.writeAll(j(tmp, "\\.jr-native", "", "", ""), j(file, " ", String.valueOf(FileInfo.size(dll)), j(" ", crc, " ", own, "\n"), ""));
        // A slot that is there but not complete (no record, wrong size) is a leftover: clear it. Complete ones never get here.
        if (FileIo.exists(slot)) Dirs.removeDirTree(slot);
        if (WinApi.moveFileExW(tmp, slot, 0) == 0) {
            if (fromSlot(config, slot) != null) { // another launch of this app finished first: use its slot
                Dirs.removeDirTree(tmp);
                return true;
            }
            return failBuild(tmp, j("could not move ", tmp, " to ", slot, ""));
        }
        note("moved into ", slot);
        return true;
    }

    private static boolean failBuild(String tmp, String why) {
        Dirs.removeDirTree(tmp);
        reason = why;
        return false;
    }

    private static boolean extract(String zip, String dest) {
        var buf = alloc(261 * 2);
        var sys = wstring(buf, WinApi.getSystemDirectoryW(buf, 261));
        return ProcessLauncher.runHiddenAndWait(j("\"", sys, "\\tar.exe\" -xf \"", zip, j("\" -C \"", dest, "\"", "", "")));
    }

    /** JR_NATIVE_CACHE_DIR (tests), else %USERPROFILE%\.jr\cache\native; null without a user profile. */
    static String cacheRoot() {
        var o = Cstr.readEnv("JR_NATIVE_CACHE_DIR");
        if (o != null && !o.isEmpty()) return o;
        var profile = Cstr.readEnv("USERPROFILE");
        return profile == null || profile.isEmpty() ? null : j(profile, "\\.jr\\cache\\native", "", "", "");
    }

    private static String fileNameOf(String url) {
        var end = url.indexOf('?');
        var path = end < 0 ? url : url.substring(0, end);
        var name = path.substring(path.lastIndexOf('/') + 1);
        return name.isEmpty() ? "app.dll" : name;
    }

    private static boolean isSha256(String s) {
        if (s.length() != 64) return false;
        for (var i = 0; i < 64; i++) {
            var c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
        }
        return true;
    }
}
