package jarrunner.jr;

/** The jrc-json form of the config (PRP-30): jr's settings as JSON (once a key=value .jrc), so
 *  the maven plugin can write it and the JVM side can read it with the same classes. Detected by
 *  its first character; mapped onto Config.applyKey so every launch path is unchanged. Unknown
 *  keys are ignored here and reported by JrcCheck before baking. */
public final class JrcJson {
    private JrcJson() {}

    /** True if the text (decoded, BOM already dropped - see N.text) starts with '{' after whitespace. */
    public static boolean looksLikeJson(String text) {
        var i = 0;
        while (i < text.length() && text.charAt(i) <= ' ') i++;
        return i < text.length() && text.charAt(i) == '{';
    }

    /** Parses and applies; returns null, or the parse error. */
    public static String load(String text, Config c) {
        var root = JsonReader.parse(text);
        if (root.isError()) return root.error();
        if (root.kind() != JsonValue.OBJECT) return "the config must be a JSON object";
        apply(root, c);
        c.jsonRoot = root;
        return null;
    }

    static void apply(JsonValue r, Config c) {
        applyJava(r, c);
        text(c, "java.type", r.path("java", "type"));
        text(c, "java.home", r.path("java", "home"));
        text(c, "java.autoinstall", r.path("java", "autoinstall"));
        text(c, "jvm", r.path("jvm", "mode"));
        args(c, "vm.args", r.path("jvm", "vmArgs"));
        text(c, "java.args", r.path("jvm", "javaArgs"));
        args(c, "app.args", r.path("app", "args"));
        for (var k : new String[] {"name", "email", "issues", "url"}) text(c, "support." + k, r.path("support", k));
        text(c, "log.file", r.path("log", "file"));
        text(c, "log.level", r.path("log", "level"));
        text(c, "log.overwrite", r.path("log", "overwrite"));
        c.appId = str(r.path("app", "id"));
        c.appVersion = str(r.path("app", "version"));
        c.updateUrl = str(r.path("update", "url"));
        c.updateChannel = str(r.path("update", "channel"));
        text(c, "github.token", r.path("github", "token"));
        applyNative(r, c);
        text(c, "run.sha256", r.path("jar", "sha256"));
        text(c, "run.crc32", r.path("jar", "crc32"));
        text(c, "run.verify", r.path("jar", "verify"));
        // jar.sources (PRP-30): the first path whose file exists is run as it is, wherever it is
        // listed, since it needs no network. Otherwise maven and url entries are the download list
        // RemoteJar tries in order. A missing path is passed on only when nothing else is listed,
        // so that java reports it.
        var sources = r.path("jar", "sources");
        String lastPath = null;
        for (var i = 0; sources != null && i < sources.size(); i++) {
            var s = sources.at(i);
            if (s.get("path") != null) {
                lastPath = resolve(str(s.get("path")));
                if (FileIo.exists(lastPath)) {
                    c.sources = "";
                    c.applyKey("java.args", "-jar " + WinQuote.quote(lastPath));
                    return;
                }
            } else {
                var maven = s.get("maven") != null;
                c.sources += (maven ? "m" : "u") + str(s.get(maven ? "maven" : "url")) + "\n";
            }
        }
        if (c.sources.isEmpty() && lastPath != null) c.applyKey("java.args", "-jar " + WinQuote.quote(lastPath));
    }

    /** PRP-001W: native.platforms.<platform> (windows-x86_64, windows-aarch64, ...), each shaped like the jar (sha256 + sources). A path whose file exists is the dll as it
     *  is (development: no download, no check); url entries are downloaded, in order, and pinned by native.sha256. */
    private static void applyNative(JsonValue r, Config c) {
        text(c, "native.verify", r.path("native", "verify"));
        var e = r.path("native", "platforms", NativeApp.platform()); // only this exe's own platform; none: the jar runs
        if (e == null) return;
        text(c, "native.sha256", e.get("sha256"));
        text(c, "native.crc32", e.get("crc32"));
        text(c, "native.dllSha256", e.get("dllSha256"));
        text(c, "native.file", e.get("file"));
        text(c, "native.zip", e.get("zip"));
        var sources = e.get("sources");
        for (var i = 0; sources != null && i < sources.size(); i++) {
            var s = sources.at(i);
            if (s.get("path") != null) {
                var path = resolve(str(s.get("path")));
                if (FileIo.exists(path)) {
                    c.nativeUrls = "";
                    c.applyKey("native.path", path);
                    return;
                }
            } else if (s.get("url") != null) {
                c.nativeUrls += "u" + str(s.get("url")) + "\n";
            }
        }
    }

    /** The keys that decide which Java runs (PRP-31), also used by JrcCheck to check them before baking. */
    static void applyJava(JsonValue r, Config c) {
        text(c, "java.version", r.path("java", "version"));
        text(c, "java.min", r.path("java", "min"));
        text(c, "java.preferred", r.path("java", "preferred"));
        text(c, "java.max", r.path("java", "max"));
        text(c, "aot", r.get("aot"));
    }

    /** A string, number or boolean value as the text Config.applyKey takes. */
    private static void text(Config c, String key, JsonValue v) {
        if (v == null) return;
        var t = v.str() != null ? v.str() : v.num() != null ? v.num() : v.bool() == 1 ? "true" : v.bool() == 0 ? "false" : null;
        if (t != null) c.applyKey(key, t);
    }

    /** An array of strings as one command-line string, each element quoted only if it needs it. */
    private static void args(Config c, String key, JsonValue v) {
        if (v == null || v.kind() != JsonValue.ARRAY) return;
        var sb = new StringBuilder();
        for (var i = 0; i < v.size(); i++) {
            var s = v.at(i).str();
            if (s == null) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(WinQuote.quote(s));
        }
        c.applyKey(key, sb.toString());
    }

    private static String str(JsonValue v) {
        return v == null || v.str() == null ? "" : v.str();
    }

    /** %VAR% expanded; a relative path taken from the exe's own folder. */
    static String resolve(String path) {
        var sb = new StringBuilder();
        var i = 0;
        while (i < path.length()) {
            var c = path.charAt(i);
            var end = c == '%' ? path.indexOf('%', i + 1) : -1;
            var val = end > i + 1 ? Cstr.readEnv(path.substring(i + 1, end)) : null;
            if (val != null) {
                sb.append(val);
                i = end + 1;
            } else {
                sb.append(c);
                i++;
            }
        }
        var p = sb.toString();
        var absolute = p.startsWith("\\") || p.startsWith("/") || (p.length() > 1 && p.charAt(1) == ':');
        if (absolute) return p;
        var exe = ExeInfo.fullPath();
        var slash = Math.max(exe.lastIndexOf('\\'), exe.lastIndexOf('/'));
        return (slash < 0 ? "" : exe.substring(0, slash + 1)) + p;
    }
}
