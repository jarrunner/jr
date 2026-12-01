package jarrunner.jr;

import org.teavm.interop.Address;

import static jarrunner.jr.N.*;

/** Opt-in logging to a file, mirroring launcher.c's writeLog/initLog/closeLog. */
public final class Log {
    private Log() {}

    @Handle private static Address file;
    private static boolean enabled;

    public static void init(String path, boolean overwrite) {
        if (path == null || path.isEmpty()) {
            enabled = false;
            return;
        }
        file = FileIo.open(path, overwrite ? "w" : "a");
        if (file.toLong() != 0) {
            enabled = true;
            FileIo.append(file, "\n========================================\n");
            FileIo.append(file, "Java Runner Log - " + Epoch.formatNow() + "\n");
            FileIo.append(file, "========================================\n");
        }
    }

    public static void info(String msg) {
        write("INFO", msg);
    }

    public static void warn(String msg) {
        write("WARNING", msg);
    }

    public static void error(String msg) {
        write("ERROR", msg);
    }

    static void write(String level, String msg) {
        if (!enabled) {
            return;
        }
        FileIo.append(file, "[" + level + "] " + msg + "\n");
    }

    /** The log's C stream as a number, 0 when logging is off (for NativeExitHook, which cannot hold managed state). */
    static long fileAddress() {
        return enabled ? file.toLong() : 0;
    }

    public static void close() {
        if (enabled) {
            FileIo.append(file, "========================================\n\n");
            WinApi.fclose(file);
            enabled = false;
        }
    }
}
