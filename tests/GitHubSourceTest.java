///usr/bin/env java "$0" "$@" ; exit $?
// Standalone Java code (not part of main project) - replaces bash/python/batch scripts with IDE-friendly, maintainable code using JDK 11/21/25 enhancements. To know why, refer to Cay Horstmann's JavaOne 2025 talk "Java for Small Coding Tasks" (https://youtu.be/04wFgshWMdA)
// PRP 0021: github:// sources, on Windows, macOS and Linux. The jar, the update file and the new binary come from a GitHub
// release through GitHub's API with the config's github.token, against a stand-in for GitHub started here (JR_GITHUB_API).
// The token goes to the API and nowhere else: not to the storage host the API redirects to, not into jr's log, not to the
// app, and on macOS and Linux not onto curl's command line.
// Usage: java tests/GitHubSourceTest.java <a jr release build for this machine>. Run with a JDK 25+.

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import javax.tools.ToolProvider;

static final String TOKEN = "test_token_0021";

int pass;
int fail;
int code;
boolean windows = System.getProperty("os.name").startsWith("Windows");
boolean mac = System.getProperty("os.name").startsWith("Mac");
Path work;
Path served;
String jr;
HttpServer api;
HttpServer storage;
List<String> requests = Collections.synchronizedList(new ArrayList<>());
volatile boolean streams; // the API host sends the file itself
volatile boolean loops;   // the API host redirects to itself for ever

void main(String[] args) throws Exception {
    jr = Path.of(args[0]).toAbsolutePath().toString();
    work = Files.createTempDirectory("jrgithub").toRealPath();
    served = Files.createDirectories(work.resolve("served"));
    buildJar(served.resolve("h.jar"));
    api = server(this::api);
    storage = server(this::storage);
    try {
        if (!windows) curlSpy();
        tests();
    } finally {
        api.stop(0);
        storage.stop(0);
    }
    IO.println("passed " + pass + ", failed " + fail + (fail == 0 ? "" : " (work folder: " + work + ")"));
    System.exit(fail == 0 ? 0 : 1);
}

void tests() throws Exception {
    var newer = make("newer", "1.1", TOKEN, "v1");
    Files.copy(newer, served.resolve("newer.bin"));
    Files.writeString(served.resolve("t.update.json"), "{\"format\":1,\"app\":\"t:gh\",\"channels\":{\"stable\":\"1.1\"},\"releases\":[{\"version\":\"1.1\",\"exe\":{"
            + "\"" + platform() + "\":{\"sha256\":\"" + sha(newer) + "\",\"urls\":[\"github://acme/dist/releases/download/v1/newer.bin\"]}}},{\"version\":\"1.0\"}]}");
    var app = make("app", "1.0", TOKEN, "v1");

    var out = run("c1", app);
    check("first run: the jar comes from the release and runs", code == 0 && out.contains("jar ran"));
    check("the app gets no token", !out.contains("LEAK"));
    check("the API is asked with the token", requests("api /repos/acme/dist/releases/tags/v1 auth=yes accept=application/vnd.github.json") == 1
            && requests("api /repos/acme/dist/releases/assets/.* auth=yes accept=application/octet-stream") >= 1);
    check("the storage host gets neither the token nor the API's headers", requests("storage /h.jar auth=no accept=(null|\\*/\\*)") == 1);

    run("c1", app, "-Xjr:update-check", "-Xjr:batch");
    check("update-check reads releases/latest and sees 1.1 (exit 10)", code == 10 && requests("api /repos/acme/dist/releases/latest .*") == 1);
    run("c1", app, "-Xjr:update", "-Xjr:batch");
    check("update replaces the binary", code == 0 && sha(app).equals(sha(newer)));

    var again = make("again", "1.0", TOKEN, "v1");
    var part = Files.createDirectories(work.resolve("c2").resolve(sha(served.resolve("h.jar")))).resolve("h.jar.part");
    Files.write(part, Arrays.copyOf(Files.readAllBytes(served.resolve("h.jar")), 100));
    out = run("c2", again);
    check("a broken-off download is resumed at the storage host", out.contains("jar ran") && requests("storage /h.jar .* range=bytes=100-") == 1);
    streams = true;
    out = run("c3", again);
    check("a file the API host streams itself is taken too", out.contains("jar ran") && requests("api .*/assets/.*") >= 1 && requests("storage.*") == 0);
    streams = false;
    loops = true;
    out = run("c4", again);
    check("an endless redirect stops, and nothing runs", code != 0 && !out.contains("jar ran") && requests.size() < 20);
    loops = false;

    out = run("c5", make("revoked", "1.0", "revoked_token", "v1"));
    check("a refused token says so (401), and nothing runs", code != 0 && out.contains("HTTP 401") && !out.contains("jar ran"));
    out = run("c5", make("missing", "1.0", TOKEN, "v404"));
    check("a missing release says so (404)", code != 0 && out.contains("HTTP 404"));

    check("the token is not in jr's log", !Files.readString(work.resolve("jr.log")).contains(TOKEN));
    if (windows) return;
    var spied = Files.readString(work.resolve("curl.log"));
    check("curl ran, without the token or a signed address on its command line", spied.contains("-K") && !spied.contains(TOKEN) && !spied.contains("sig="));
    check("the request's folder is closed to others", spied.contains("drwx------") && !spied.contains("drwxr"));
    try (var s = Files.walk(work.resolve("home"))) {
        check("no request folder is left behind", s.noneMatch(p -> p.getFileName().toString().startsWith("request-")));
    }
}

/** GitHub's API: wants the token, lists the release's files, and answers an asset with a redirect to the storage host. */
void api(HttpExchange x) throws IOException {
    var path = note("api", x);
    var files = files();
    if (!("Bearer " + TOKEN).equals(x.getRequestHeaders().getFirst("Authorization"))) {
        send(x, 401, "{\"message\":\"Bad credentials\"}".getBytes());
    } else if (path.startsWith("/repos/acme/dist/releases/assets/")) {
        var file = files.get(Integer.parseInt(path.substring(path.lastIndexOf('/') + 1)));
        if (streams) { send(x, 200, Files.readAllBytes(file)); return; }
        x.getResponseHeaders().add("Location", loops ? path : "http://127.0.0.1:" + storage.getAddress().getPort() + "/" + file.getFileName() + "?sig=signed");
        x.sendResponseHeaders(302, -1);
        x.close();
    } else if (path.equals("/repos/acme/dist/releases/latest") || path.equals("/repos/acme/dist/releases/tags/v1")) {
        var assets = new ArrayList<String>();
        for (var i = 0; i < files.size(); i++) assets.add("{\"id\":" + i + ",\"name\":\"" + files.get(i).getFileName() + "\",\"url\":\"http://127.0.0.1:"
                + api.getAddress().getPort() + "/repos/acme/dist/releases/assets/" + i + "\"}");
        send(x, 200, ("{\"tag_name\":\"v1\",\"assets\":[" + String.join(",", assets) + "]}").getBytes());
    } else {
        send(x, 404, "{\"message\":\"Not Found\"}".getBytes());
    }
}

/** GitHub's storage: refuses a request that carries the token, as the real one does. */
void storage(HttpExchange x) throws IOException {
    var path = note("storage", x);
    if (x.getRequestHeaders().getFirst("Authorization") != null) { send(x, 400, "the token reached the storage host".getBytes()); return; }
    var bytes = Files.readAllBytes(served.resolve(path.substring(1)));
    var range = x.getRequestHeaders().getFirst("Range");
    if (range == null) { send(x, 200, bytes); return; }
    var from = Integer.parseInt(range.substring("bytes=".length(), range.length() - 1));
    x.getResponseHeaders().add("Content-Range", "bytes " + from + "-" + (bytes.length - 1) + "/" + bytes.length);
    send(x, 206, Arrays.copyOfRange(bytes, from, bytes.length));
}

String note(String host, HttpExchange x) {
    var h = x.getRequestHeaders();
    var path = x.getRequestURI().getPath();
    requests.add(host + " " + path + " auth=" + (h.getFirst("Authorization") != null ? "yes" : "no") + " accept=" + h.getFirst("Accept")
            + (h.getFirst("Range") != null ? " range=" + h.getFirst("Range") : ""));
    return path;
}

long requests(String regex) {
    return List.copyOf(requests).stream().filter(r -> r.matches(regex)).count();
}

void send(HttpExchange x, int status, byte[] body) throws IOException {
    x.sendResponseHeaders(status, body.length);
    try (var out = x.getResponseBody()) { out.write(body); } catch (IOException e) { /* curl hangs up once it has the status */ }
}

HttpServer server(com.sun.net.httpserver.HttpHandler handler) throws IOException {
    var s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    s.createContext("/", handler);
    s.start();
    return s;
}

List<Path> files() throws IOException {
    try (var s = Files.list(served)) { return s.sorted().toList(); }
}

/** First on PATH: logs curl's command line, and the folder its -K file is in, then runs the real curl. */
void curlSpy() throws Exception {
    var real = run(null, Path.of("/bin/sh"), "-c", "command -v curl").strip();
    var spy = Files.createDirectories(work.resolve("spy")).resolve("curl");
    Files.writeString(spy, "#!/bin/sh\necho \"$@\" >> '" + work + "/curl.log'\np=\nfor a; do [ \"$p\" = -K ] && ls -ld \"$(dirname \"$a\")\" >> '" + work + "/curl.log'; p=$a; done\nexec '" + real + "' \"$@\"\n");
    Files.setPosixFilePermissions(spy, PosixFilePermissions.fromString("rwxr-xr-x"));
}

String platform() {
    var arm = System.getProperty("os.arch").equals("aarch64");
    return (windows ? "windows-" : mac ? "macos-" : "linux-") + (arm ? mac ? "arm64" : "aarch64" : "x86_64");
}

Path make(String name, String version, String token, String tag) throws Exception {
    var config = "{\"app\":{\"id\":\"t:gh\",\"version\":\"" + version + "\"},\"aot\":false,\"java\":{\"home\":" + json(System.getProperty("java.home")) + "},"
            + "\"log\":{\"file\":" + json(work.resolve("jr.log").toString()) + "},"
            + "\"jar\":{\"sha256\":\"" + sha(served.resolve("h.jar")) + "\",\"sources\":[{\"url\":\"github://acme/dist/releases/download/" + tag + "/h.jar\"}]},"
            + "\"update\":{\"url\":\"github://acme/dist/releases/latest/download/t.update.json\"},\"github\":{\"token\":\"" + token + "\"}}";
    var json = Files.writeString(work.resolve(name + ".json"), config);
    var exe = work.resolve(name + (windows ? ".exe" : ""));
    var out = run(null, Path.of(jr), "-Xjr:make=" + exe, "-Xjr:resource.RCDATA.JRC=" + json);
    if (code != 0 || !Files.exists(exe)) throw new IllegalStateException("could not make " + exe + ":\n" + out);
    return exe;
}

void buildJar(Path jar) throws Exception {
    var src = Files.writeString(work.resolve("H.java"), "public class H { public static void main(String[] a) { System.out.println(\"jar ran\");"
            + " for (var k : System.getProperties().stringPropertyNames()) if (k.endsWith(\"github.token\") || System.getProperty(k).contains(\"" + TOKEN + "\")) System.out.println(\"LEAK \" + k);"
            + " for (var e : System.getenv().entrySet()) if (e.getValue().contains(\"" + TOKEN + "\")) System.out.println(\"LEAK \" + e.getKey()); } }");
    var classes = work.resolve("classes");
    if (ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "21", "-d", classes.toString(), src.toString()) != 0)
        throw new IllegalStateException("could not compile the test app");
    var manifest = new Manifest();
    manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
    manifest.getMainAttributes().putValue("Main-Class", "H");
    try (var out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
        out.putNextEntry(new JarEntry("H.class"));
        out.write(Files.readAllBytes(classes.resolve("H.class")));
    }
}

/** Runs a program with a jar cache of its own (null: a helper, not an app under test), forgetting earlier requests. */
String run(String cache, Path program, String... args) throws Exception {
    var cmd = new ArrayList<>(List.of(program.toString()));
    cmd.addAll(List.of(args));
    var pb = new ProcessBuilder(cmd).redirectErrorStream(true);
    if (cache != null) {
        requests.clear();
        pb.environment().put("JR_GITHUB_API", "http://127.0.0.1:" + api.getAddress().getPort());
        pb.environment().put("JR_JAR_CACHE_DIR", work.resolve(cache).toString());
        pb.environment().put("NO_PROXY", "127.0.0.1");
        if (!windows) {
            pb.environment().put("HOME", Files.createDirectories(work.resolve("home")).toString());
            pb.environment().remove("XDG_CACHE_HOME");
            pb.environment().put("PATH", work.resolve("spy") + ":" + System.getenv("PATH"));
        }
    }
    var p = pb.start();
    p.getOutputStream().close();
    var killer = Thread.ofVirtual().start(() -> { try { if (!p.waitFor(90, TimeUnit.SECONDS)) p.destroyForcibly(); } catch (InterruptedException e) { /* done */ } });
    var out = new String(p.getInputStream().readAllBytes());
    code = p.waitFor();
    killer.interrupt();
    return out;
}

String sha(Path file) throws Exception {
    return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
}

String json(String s) {
    return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
}

void check(String what, boolean ok) {
    IO.println((ok ? "ok   " : "FAIL ") + what);
    if (ok) pass++; else fail++;
}
