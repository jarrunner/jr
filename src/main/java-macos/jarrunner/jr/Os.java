package jarrunner.jr;

import org.teavm.interop.Address;

import static jarrunner.jr.N.*;

/** macOS version of Os (the Linux one is src/main/java-linux/jarrunner/jr/Os.java), used by
 *  the pom's macos profile. Needs the macOS bindings: nsGetExecutablePath is bound only from
 *  jr-posix-macos.h / posix-macos.symbols. */
final class Os {
    private Os() {}

    /** The modification time inside a struct stat: macOS names it st_mtimespec. */
    static Address statMtime(@Returned Address stat) {
        return PosixOffsets.stat_t.st_mtimespec(stat);
    }

    /** This executable's resolved path, or "" if it cannot be found. macOS has no /proc, so this
     *  asks dyld. _NSGetExecutablePath returns -1 and stores the size it needs when the buffer is
     *  too small; one retry at that size. Its answer may still contain symlinks, so it then goes
     *  through realpath, as the Linux /proc/self/exe answer effectively does. */
    static String exePath() {
        var size = intVar();
        setInt(size, PosixApi.PATH_MAX);
        var buf = alloc(PosixApi.PATH_MAX);
        if (PosixApi.nsGetExecutablePath(buf, size) != 0) {
            buf = alloc(intOf(size));
            if (PosixApi.nsGetExecutablePath(buf, size) != 0) {
                return "";
            }
        }
        var resolved = PosixApi.realpath(buf, alloc(PosixApi.PATH_MAX));
        return resolved.toLong() == 0 ? string(buf) : string(resolved);
    }

    /** The app config the maven plugin wrote into this binary (PRP-36), or null if there is none. The macos profile
     *  links an empty (all-zero) __DATA,__jrc section into every jr; the plugin fills it with the config text,
     *  NUL-terminated, and re-signs. dyld maps it with the rest of the image, so this reads memory, not the file. */
    static String embeddedConfig() {
        var slot = embeddedSlot();
        if (slot == null) {
            return null;
        }
        var text = string(slot.ptr(), slot.size());
        return text.isEmpty() ? null : text;
    }

    /** The whole __DATA,__jrc section: the config, a NUL, then the app's bundle files if the plugin added them
     *  (AppBundle, PRP-42). Null when there is none. */
    @Unsafe("getsectiondata returns the section's address and stores its size; dyld maps exactly that many bytes")
    static Buf embeddedSlot() {
        var header = PosixApi.dyldGetImageHeader(0);
        if (header.toLong() == 0) {
            return null;
        }
        var size = longVar();
        var data = PosixApi.getsectiondata(header64(header), utf8("__DATA"), utf8("__jrc"), size);
        return data.toLong() == 0 || longOf(size) <= 0 ? null : Buf.wrap(data, (int) longOf(size));
    }

    /** -Xjr:make/edit (PRP 0028): the config written into the section in place (MachOStamp); the size does not
     *  change. Returns the length, or -1 with stampError. */
    static int stamp(Buf file, int size, String config) {
        stampError = MachOStamp.stamp(file, size, config);
        return stampError == null ? size : -1;
    }

    /** Why stamp returned -1. */
    static String stampError;

    /** -Xjr:install and the bundle refresh are for macOS app bundles (AppBundle). */
    static final boolean APP_BUNDLES = true;

    /** An .app jr writes is signed ad hoc with Apple's codesign, which is part of every macOS (AppBundle.seal). */
    static final boolean CODESIGN = true;

    /** jvm=dll (JliLauncher): where libjli sits in a Java home (Contents/Home in a JDK bundle). */
    static final String JLI_LIBRARY = "/lib/libjli.dylib";
    static final boolean LINUX = false;

    /** The user's cache folder, ~/Library/Caches, or null without HOME. */
    static String userCacheDir() {
        var home = Cstr.readEnv("HOME");
        return home == null || home.isEmpty() ? null : home + "/Library/Caches";
    }

    /** Inside an .app (this binary in X.app/Contents/MacOS/), the Dock name and icon for the java child process,
     *  which would otherwise appear as "java" with Java's own icon. The icon is the one jr-maven-plugin puts in
     *  Contents/Resources/&lt;binary name&gt;.icns. Nothing outside a bundle. */
    static void bundleVmArgs(java.util.List<String> out) {
        var exe = exePath();
        var at = exe.lastIndexOf(".app/Contents/MacOS/");
        if (at < 0) {
            return;
        }
        var bundle = exe.substring(0, at + 4);
        out.add("-Xdock:name=" + Paths.fileNameOf(bundle.substring(0, at)));
        var icns = bundle + "/Contents/Resources/" + ExeInfo.baseNameNoExt() + ".icns";
        if (FileIo.exists(icns)) {
            out.add("-Xdock:icon=" + icns);
        }
    }

    /** The update file's platform keys for this Mac, in the order -Xjr:update tries them (SelfUpdate): the universal
     *  build, which runs on every Mac, then this machine's own architecture. */
    static String[] updateKeys() {
        var arch = NativeArch.machine();
        return new String[] {"macos-universal", "macos-" + (arch.equals("arm64") || arch.equals("aarch64") ? "arm64" : "x86_64")};
    }

    @Unsafe("dyld declares every image header as struct mach_header; jr is built only as 64-bit, where the main "
            + "image's header is a struct mach_header_64, which is what getsectiondata takes")
    private static @CType("struct mach_header_64") Address header64(@Returned @CType("struct mach_header") Address header) {
        return header;
    }
}
