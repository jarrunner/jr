///usr/bin/env java "$0" "$@" ; exit $?
// Standalone Java code (not part of main project) - replaces bash/python/batch scripts with IDE-friendly, maintainable code using JDK 11/21/25 enhancements. To know why, refer to Cay Horstmann's JavaOne 2025 talk "Java for Small Coding Tasks" (https://youtu.be/04wFgshWMdA)
// PRP 0028: jr on macOS and Linux makes an app's binary itself, as on Windows, without jr-maven-plugin:
// jr -Xjr:make=<new binary> -Xjr:resource.RCDATA.JRC=<app.jrc.json>, and -Xjr:edit=<binary> for one that exists.
// Usage: java tests/posix/MakeTest.java <a jr release build for this machine>. Run with a JDK 21+.

import java.util.jar.Attributes;
import javax.tools.ToolProvider;
import static java.nio.charset.StandardCharsets.*;

int pass;
int fail;
int code;
Path work;
String jr;
String javaHome = System.getProperty("java.home");
boolean mac = System.getProperty("os.name").startsWith("Mac");

void main(String[] args) throws Exception {
    jr = Path.of(args[0]).toAbsolutePath().toString();
    work = Files.createTempDirectory("jrmake");
    var app = Files.createDirectories(work.resolve("app"));
    buildJar(app.resolve("hi.jar"));
    var cfg = write("hi.jrc.json", config(""));
    var hi = app.resolve("hi").toString();

    var out = run(jr, "-Xjr:make=" + hi, "-Xjr:resource.RCDATA.JRC=" + cfg);
    check("make: writes the app binary", code == 0 && out.contains("Wrote " + hi));
    checkSigned("make", hi);
    out = run(hi, "a", "b c");
    check("the app runs its own jar (found beside it), args intact", code == 0 && out.contains("hi=a|b c"));
    run(hi, "seven");
    check("the app exit code comes back (7)", code == 7);

    Files.setPosixFilePermissions(Path.of(hi), PosixFilePermissions.fromString("rwxr-x---"));
    out = run(jr, "-Xjr:edit=" + hi, "-Xjr:resource.RCDATA.JRC=" + write("edit.jrc.json", config("\"args\":[\"edited\"],")));
    check("edit: replaces the config", code == 0 && run(hi, "x").contains("hi=edited|x"));
    check("edit: keeps the file's mode", PosixFilePermissions.toString(Files.getPosixFilePermissions(Path.of(hi))).equals("rwxr-x---"));
    checkSigned("edit", hi);

    var again = app.resolve("again").toString();
    run(hi, "-Xjr:make=" + again, "-Xjr:resource.RCDATA.JRC=" + cfg);
    check("make from an app binary: its old config is replaced, not kept", code == 0 && run(again, "y").contains("hi=y"));
    if (!mac) check("Linux: the new binary is jr plus one config", Files.size(Path.of(again)) == Files.size(Path.of(jr)) + Files.size(Path.of(cfg)) + 12);
    checkSigned("make from an app binary", again);

    var bad = app.resolve("bad").toString();
    out = run(jr, "-Xjr:make=" + bad, "-Xjr:resource.RCDATA.JRC=" + write("bad.jrc.json", "not json"));
    check("a config that is not a jrc-json fails, and nothing is written", code == 1 && !Files.exists(Path.of(bad)));
    out = run(jr, "-Xjr:make=" + bad);
    check("make without a config fails and says what is missing", code == 1 && out.contains("RCDATA.JRC"));
    out = run(jr, "-Xjr:icon=x.ico", "-Xjr:make=" + bad);
    check("a Windows-only edit is refused with a reason", code == 1 && out.contains("Windows"));

    IO.println("passed " + pass + ", failed " + fail);
    System.exit(fail == 0 ? 0 : 1);
}

String config(String extraApp) {
    return "{\"app\":{" + extraApp + "\"id\":\"example:hi\",\"name\":\"hi\"},\"aot\":false,\"java\":{\"home\":" + json(javaHome)
            + "},\"jar\":{\"sources\":[{\"path\":\"hi.jar\"}]}}";
}

void checkSigned(String what, String binary) throws Exception {
    if (!mac) return;
    run("codesign", "-v", "--strict", "--all-architectures", binary);
    check(what + ": the signature still verifies (codesign -v)", code == 0);
}

void buildJar(Path jar) throws Exception {
    var src = work.resolve("Hi.java");
    Files.writeString(src, "public class Hi { public static void main(String[] a) { System.out.println(\"hi=\" + String.join(\"|\", a));"
            + " System.exit(a.length > 0 && a[0].equals(\"seven\") ? 7 : 0); } }");
    var classes = work.resolve("classes");
    if (ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "21", "-d", classes.toString(), src.toString()) != 0)
        throw new IllegalStateException("could not compile the test app");
    var manifest = new Manifest();
    manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "Hi");
    try (var out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
        out.putNextEntry(new JarEntry("Hi.class"));
        out.write(Files.readAllBytes(classes.resolve("Hi.class")));
    }
}

String write(String name, String text) throws IOException {
    var p = work.resolve(name);
    Files.writeString(p, text, UTF_8);
    return p.toString();
}

String run(String... cmd) throws Exception {
    var log = Files.createTempFile(work, "out", ".txt");
    var p = new ProcessBuilder(cmd).directory(work.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
    if (!p.waitFor(120, TimeUnit.SECONDS)) {
        p.destroyForcibly();
        code = -1;
        return "timed out";
    }
    code = p.exitValue();
    var out = Files.readString(log);
    out.lines().forEach(l -> IO.println("    " + l));
    return out;
}

String json(String s) {
    return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
}

void check(String name, boolean ok) {
    IO.println((ok ? "PASS " : "FAIL ") + name);
    if (ok) pass++; else fail++;
}
