package jarrunner.jr;

import static jarrunner.jr.N.*;

/**
 * -Xjr:make and -Xjr:edit on macOS and Linux (PRP 0028): an app's binary made by jr itself, without jr-maven-plugin.
 * The config file is checked first with the same reader jr uses at launch, so a bad config fails here rather than at
 * the user's first start. make copies this jr (minus any config it carries); edit replaces the config of a binary that
 * exists. The result is written beside the target and renamed over it, so a failure never leaves half a binary, and on
 * macOS the new file is a new inode (the kernel caches a running file's code signature by inode). How the config goes
 * in is the platform's own: Os.stamp.
 */
final class ReRun {
    private ReRun() {}

    static int run(ReStamp s) {
        var make = s.make != null;
        if (make && s.edit != null) return fail("Use one of -Xjr:make=<new binary> and -Xjr:edit=<binary>, not both.");
        if (!make && s.edit == null) return fail("-Xjr:resource.RCDATA.JRC needs -Xjr:make=<new binary> or -Xjr:edit=<binary>.");
        var target = make ? s.make : s.edit;
        if (s.config == null) return fail("-Xjr:" + (make ? "make" : "edit") + " needs the config to bake in: -Xjr:resource.RCDATA.JRC=<app.jrc.json>");
        var text = FileIo.readAll(s.config);
        if (text == null) return fail("Cannot read " + s.config);
        var err = JrcJson.looksLikeJson(text) ? JrcJson.load(text, new Config()) : "it is not a jrc-json (a JSON object).\n" + Config.GUIDE;
        if (err != null) return fail(s.config + ": " + err);
        var source = make ? ExeInfo.fullPath() : target;
        var size = (int) FileInfo.size(source);
        if (size <= 0) return fail("Cannot read " + source);
        var file = Buf.alloc(size + utf8Length(text) + 12);
        if (!readInto(source, file, size)) return fail("Cannot read " + source);
        var n = Os.stamp(file, size, text);
        if (n < 0) return fail(target + ": " + Os.stampError);
        var mode = make ? 0755 : SelfUpdate.mode(target);
        var tmp = target + ".jr-new";
        if (!write(tmp, file, n) || PosixApi.chmod(tmp, (short) (mode < 0 ? 0755 : mode)) != 0 || PosixApi.rename(tmp, target) != 0) {
            PosixApi.unlink(tmp);
            return fail("Cannot write " + target);
        }
        Stderr.out("Wrote " + target + " with the config from " + s.config + "\n");
        return 0;
    }

    /** Writes s as UTF-8 at dst[at..] and returns its length in bytes; dst must hold utf8Length(s) more bytes. */
    @Unsafe("trusts N.utf8's allocation: at most 3 bytes per char plus the NUL")
    static int putUtf8(Buf dst, int at, String s) {
        return memScoped(() -> {
            var src = Buf.wrap(utf8(s), s.length() * 3 + 1);
            var n = 0;
            for (byte b; (b = src.getByte(n)) != 0; n++) dst.putByte(at + n, b);
            return n;
        });
    }

    /** The UTF-8 length of s, counted the way N.utf8 encodes it (an unpaired surrogate is U+FFFD, 3 bytes). */
    static int utf8Length(String s) {
        var n = 0;
        for (var i = 0; i < s.length(); i++) {
            int c = s.charAt(i);
            if (c < 0x80) n += 1;
            else if (c < 0x800) n += 2;
            else if (c >= 0xD800 && c <= 0xDBFF && i + 1 < s.length() && s.charAt(i + 1) >= 0xDC00 && s.charAt(i + 1) <= 0xDFFF) {
                n += 4;
                i++;
            } else n += 3;
        }
        return n;
    }

    private static boolean readInto(String path, Buf dst, int size) {
        var f = PosixApi.fopen(path, "rb");
        if (f.toLong() == 0) return false;
        var got = PosixApi.fread(dst.ptr(), 1, size, f);
        PosixApi.fclose(f);
        return got == size;
    }

    private static boolean write(String path, Buf src, int size) {
        var f = PosixApi.fopen(path, "wb");
        if (f.toLong() == 0) return false;
        var put = PosixApi.fwrite(src.ptr(), 1, size, f);
        return PosixApi.fclose(f) == 0 && put == size;
    }

    private static int fail(String message) {
        Ui.error(true, "jr", message);
        return 1;
    }
}
