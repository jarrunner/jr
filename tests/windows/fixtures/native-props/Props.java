import java.nio.charset.StandardCharsets;

import org.graalvm.nativeimage.IsolateThread;
import org.graalvm.nativeimage.c.function.CEntryPoint;
import org.graalvm.nativeimage.c.type.CCharPointer;
import org.graalvm.nativeimage.c.type.CCharPointerPointer;
import org.graalvm.nativeimage.c.type.CTypeConversion;
import org.graalvm.word.WordFactory;

/** A native-image library for jr's native tests (PRP-001Z): prints the io.github.jarrunner.jr.* properties it got. */
public class Props {
    public static void main(String[] args) {
        for (var k : new String[] { "exe", "app.id", "app.name", "app.version", "update.url", "startMicros", "jvm.vmArgs.0" })
            System.out.println(k + "=" + System.getProperty("io.github.jarrunner.jr." + k));
        var name = String.valueOf(System.getProperty("io.github.jarrunner.jr.app.name"));
        System.out.println("app.name.codepoints=" + String.join(" ", name.codePoints().mapToObj(Integer::toHexString).toList()));
        System.out.println("args=" + String.join(",", args));
    }

    @CEntryPoint(name = "jr_main")
    static int jrMain(IsolateThread thread, int argc, CCharPointerPointer argv) {
        var args = new String[argc];
        for (var i = 0; i < argc; i++) args[i] = utf8(argv.read(i));
        main(args);
        return 0;
    }

    static String utf8(CCharPointer p) {
        var n = 0;
        while (p.read(n) != 0) n++;
        return CTypeConversion.toJavaString(p, WordFactory.unsigned(n), StandardCharsets.UTF_8);
    }
}
