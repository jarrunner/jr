///usr/bin/env java "$0" "$@" ; exit $?
// Standalone Java code (not part of main project) - replaces bash/python/batch scripts with IDE-friendly, maintainable code using JDK 11/21/25 enhancements. To know why, refer to Cay Horstmann's JavaOne 2025 talk "Java for Small Coding Tasks" (https://youtu.be/04wFgshWMdA)
// PRP 0025: a Linux jr carrying an app's config appended to the binary (the config, its length as 4 little-endian bytes,
// then "JRCTAIL1"). Usage: java tests/posix/TrailerTest.java <a jr release build for Linux>. Run with a JDK 21+.

import java.util.jar.Attributes;
import javax.tools.ToolProvider;
import static java.nio.charset.StandardCharsets.*;

int pass;
int fail;
int code;
Path work;
String jr;
String javaHome = System.getProperty("java.home");

void main(String[] args) throws Exception {
    jr = Path.of(args[0]).toAbsolutePath().toString();
    work = Files.createTempDirectory("jrtrail");
    var app = Files.createDirectories(work.resolve("app"));
    buildJar(app.resolve("hi.jar"));
    var plain = Files.readAllBytes(Path.of(jr));
    check("the release binary carries no config", !new String(plain, plain.length - 8, 8, ISO_8859_1).equals("JRCTAIL1"));

    var config = "{\"app\":{\"id\":\"example:hi\",\"name\":\"hi\"},\"aot\":false,\"java\":{\"home\":" + json(javaHome)
            + "},\"jar\":{\"sources\":[{\"path\":\"hi.jar\"}]}}";
    var hi = write(app.resolve("hi"), plain, trailer(config.getBytes(UTF_8)));
    var out = run(Path.of("/"), hi, "a", "b c");
    check("an appended config runs its own jar (found beside the binary), args intact", code == 0 && out.contains("hi=a|b c"));
    run(work, hi, "seven");
    check("the app exit code comes back (7)", code == 7);
    IO.println("    release binary " + plain.length + " bytes, with the config " + Files.size(Path.of(hi)) + " bytes");

    var tooLong = write(app.resolve("bad"), plain, "junk".getBytes(UTF_8), le32(-294967296), "JRCTAIL1".getBytes(UTF_8));
    check("a trailer whose length is too big is ignored (plain jr)", runsPlain(tooLong));
    var noMagic = write(app.resolve("tail"), plain, "some bytes that are not a trailer".getBytes(UTF_8));
    check("bytes without the trailer magic are ignored (plain jr)", runsPlain(noMagic));

    IO.println("passed " + pass + ", failed " + fail);
    System.exit(fail == 0 ? 0 : 1);
}

boolean runsPlain(String binary) throws Exception {
    var out = run(work, binary, "-Xjr:java.home=" + javaHome, "-Xjr:aot=false", "app/hi.jar", "plain");
    return code == 0 && out.contains("hi=plain");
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

byte[] trailer(byte[] config) {
    return concat(config, le32(config.length), "JRCTAIL1".getBytes(UTF_8));
}

byte[] le32(int n) {
    return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array();
}

byte[] concat(byte[]... parts) {
    var out = new ByteArrayOutputStream();
    for (var p : parts) out.writeBytes(p);
    return out.toByteArray();
}

String write(Path file, byte[]... parts) throws IOException {
    Files.write(file, concat(parts));
    file.toFile().setExecutable(true);
    return file.toString();
}

String run(Path dir, String... cmd) throws Exception {
    var log = Files.createTempFile(work, "out", ".txt");
    var p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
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
