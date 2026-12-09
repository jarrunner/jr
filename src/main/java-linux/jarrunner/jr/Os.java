package jarrunner.jr;

import org.teavm.interop.Address;

import static jarrunner.jr.N.*;

/** The few things Linux and macOS spell differently, kept in one small class so the rest of the
 *  POSIX tree stays shared. This is the Linux version (src/main/java-linux); the macos profile uses
 *  src/main/java-macos/jarrunner/jr/Os.java in its place. */
final class Os {
    private Os() {}

    /** The modification time inside a struct stat: Linux names it st_mtim. */
    static Address statMtime(@Returned Address stat) {
        return PosixOffsets.stat_t.st_mtim(stat);
    }

    /** This executable's resolved path, or "" if it cannot be found. */
    static String exePath() {
        var buf = alloc(PosixApi.PATH_MAX);
        var p = PosixApi.realpath(utf8("/proc/self/exe"), buf);
        return p.toLong() == 0 ? "" : string(buf);
    }

    /** The app config embedded in this binary, or null. */
    static String embeddedConfig() {
        var slot = embeddedSlot();
        if (slot == null) {
            return null;
        }
        var text = string(slot.ptr(), slot.size());
        return text.isEmpty() ? null : text;
    }

    /** What jr-maven-plugin appended to this binary (PRP-0025): the payload, its length as 4 little-endian bytes, then
     *  the 8 bytes "JRCTAIL1". An ELF loader ignores bytes after the last segment, so no section or linker step is
     *  needed. Null when the file does not end that way. The binary is small, so it is read whole. */
    static Buf embeddedSlot() {
        var size = (int) FileInfo.size("/proc/self/exe");
        if (size <= TRAILER) {
            return null;
        }
        var file = Buf.alloc(size);
        var f = PosixApi.fopen("/proc/self/exe", "rb");
        if (f.toLong() == 0) {
            return null;
        }
        var read = PosixApi.fread(file.ptr(), 1, size, f);
        PosixApi.fclose(f);
        var tail = read != size ? 0 : trailerSize(file, size);
        return tail == 0 ? null : file.slice(size - tail, tail - TRAILER);
    }

    /** How many bytes the config and its trailer take at the end of the first size bytes of file; 0 when it does not
     *  end with one (a length that does not fit counts as none, as at launch). */
    private static int trailerSize(Buf file, int size) {
        if (size <= TRAILER || file.getLong(size - 8) != MAGIC) return 0;
        var length = file.getInt(size - TRAILER);
        return length <= 0 || length > size - TRAILER ? 0 : length + TRAILER;
    }

    /** -Xjr:make/edit (PRP 0028): the first size bytes of file with any config there replaced by this one, appended
     *  with its trailer. file holds ReRun.utf8Length(config) + 12 more bytes. Returns the new length. */
    static int stamp(Buf file, int size, String config) {
        var plain = size - trailerSize(file, size);
        if (plain < 4 || file.getInt(0) != 0x464C457F) {
            stampError = "not a Linux jr binary (no ELF header)";
            return -1;
        }
        var n = ReRun.putUtf8(file, plain, config);
        file.putInt(plain + n, n);
        file.putLong(plain + n + 4, MAGIC);
        return plain + n + TRAILER;
    }

    /** Why stamp returned -1. */
    static String stampError;

    private static final int TRAILER = 12;
    private static final long MAGIC = 0x314C49415443524AL; // "JRCTAIL1" read as a little-endian long

    /** -Xjr:install and the bundle refresh are macOS only (AppBundle). */
    static final boolean APP_BUNDLES = false;

    /** No codesign outside macOS. */
    static final boolean CODESIGN = false;

    /** jvm=dll (JliLauncher): where libjli sits in a Java home, and that this is Linux, whose libjli re-executes the program when LD_LIBRARY_PATH needs changing. */
    static final String JLI_LIBRARY = "/lib/libjli.so";
    static final boolean LINUX = true;

    /** The user's cache folder ($XDG_CACHE_HOME, else ~/.cache), or null without HOME. */
    static String userCacheDir() {
        var xdg = Cstr.readEnv("XDG_CACHE_HOME");
        if (xdg != null && xdg.startsWith("/")) return xdg;
        var home = Cstr.readEnv("HOME");
        return home == null || home.isEmpty() ? null : home + "/.cache";
    }

    /** macOS only (the Dock name and icon inside an .app); nothing on Linux. */
    static void bundleVmArgs(java.util.List<String> out) {
    }

    /** The update file's platform key for this machine (SelfUpdate): linux-x86_64 or linux-aarch64. */
    static String[] updateKeys() {
        var arch = NativeArch.machine();
        return new String[] {"linux-" + (arch.equals("aarch64") || arch.equals("arm64") ? "aarch64" : "x86_64")};
    }
}
