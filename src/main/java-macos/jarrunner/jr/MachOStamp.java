package jarrunner.jr;

/**
 * -Xjr:make/edit on macOS (PRP 0028): the config written into every slice's __DATA,__jrc section, the way
 * jr-maven-plugin's MachOStamper does it, so a Mac makes its own app binary. The section is zeroed and the config
 * written there with a NUL, in place: no offset, size or load command changes. What changes is the hash of each 4 KB
 * page holding it, recorded in the binary's CodeDirectory, which arm64 macOS checks; those hash slots are recomputed
 * in every CodeDirectory of every slice. An ad-hoc signature has no CMS blob over the CodeDirectory, so nothing else
 * needs signing. Writing over the section also drops any app bundle files a plugin-built binary carried after its
 * config (AppBundle), which belong to that app, not to the new one.
 */
final class MachOStamp {
    private MachOStamp() {}

    private static final int FAT_MAGIC = 0xCAFEBABE;
    private static final int MH_MAGIC_64 = 0xFEEDFACF;
    private static final int LC_SEGMENT_64 = 0x19;
    private static final int LC_CODE_SIGNATURE = 0x1D;
    private static final int CSMAGIC_EMBEDDED_SIGNATURE = 0xFADE0CC0;
    private static final int CSMAGIC_CODEDIRECTORY = 0xFADE0C02;

    /** Null when done, else why not. */
    static String stamp(Buf b, int size, String config) {
        if (size < 8) return "not a macOS jr binary";
        if (be(b, 0) != FAT_MAGIC) return slice(b, 0, config);
        var n = be(b, 4);
        for (var i = 0; i < n; i++) {
            var err = slice(b, be(b, 8 + i * 20 + 8), config);
            if (err != null) return err;
        }
        return null;
    }

    private static String slice(Buf b, int base, String config) {
        if (b.getInt(base) != MH_MAGIC_64) return "not a 64-bit Mach-O binary";
        var ncmds = b.getInt(base + 16);
        var at = base + 32;
        var sectOff = -1;
        var sectSize = 0;
        var sigOff = -1;
        for (var i = 0; i < ncmds; i++) {
            var cmd = b.getInt(at);
            if (cmd == LC_CODE_SIGNATURE) sigOff = b.getInt(at + 8);
            if (cmd == LC_SEGMENT_64 && name(b, at + 8).equals("__DATA")) {
                var nsects = b.getInt(at + 64);
                for (var j = 0; j < nsects; j++) {
                    var s = at + 72 + j * 80;
                    if (name(b, s).equals("__jrc")) {
                        sectOff = b.getInt(s + 48);
                        sectSize = (int) b.getLong(s + 40);
                    }
                }
            }
            at += b.getInt(at + 4);
        }
        if (sectOff < 0) return "this jr binary has no __DATA,__jrc section, so it cannot carry a config";
        if (sigOff < 0) return "this jr binary is not signed; arm64 macOS would refuse to run it";
        var len = ReRun.utf8Length(config);
        if (len + 1 > sectSize) return "the config is " + len + " bytes; jr's __DATA,__jrc section holds " + (sectSize - 1);
        for (var i = 0; i < sectSize; i++) b.putByte(base + sectOff + i, (byte) 0);
        ReRun.putUtf8(b, base + sectOff, config);
        return resign(b, base, base + sigOff, sectOff, sectSize);
    }

    /** Recomputes the page hashes covering [from, from + len) of the slice at base, in every CodeDirectory. */
    private static String resign(Buf b, int base, int sig, int from, int len) {
        if (be(b, sig) != CSMAGIC_EMBEDDED_SIGNATURE) return "unrecognised code signature";
        var count = be(b, sig + 8);
        var directories = 0;
        for (var i = 0; i < count; i++) {
            var cd = sig + be(b, sig + 12 + i * 8 + 4);
            if (be(b, cd) != CSMAGIC_CODEDIRECTORY) continue;
            directories++;
            var hashOffset = be(b, cd + 16);
            var nCodeSlots = be(b, cd + 28);
            var codeLimit = be(b, cd + 32);
            var hashSize = b.getByte(cd + 36) & 0xFF;
            var hashType = b.getByte(cd + 37) & 0xFF;
            var pageSize = 1 << (b.getByte(cd + 39) & 0xFF);
            if (hashType != 2 && hashType != 3) return "code signature hash type " + hashType + " (jr re-hashes SHA-256 only)";
            for (var page = from / pageSize; page <= (from + len - 1) / pageSize && page < nCodeSlots; page++) {
                var start = page * pageSize;
                var bytes = new byte[Math.min(start + pageSize, codeLimit) - start];
                for (var k = 0; k < bytes.length; k++) bytes[k] = b.getByte(base + start + k);
                var hash = Sha256.digest(bytes);
                for (var k = 0; k < hashSize; k++) b.putByte(cd + hashOffset + page * hashSize + k, hash[k]);
            }
        }
        return directories == 0 ? "the code signature has no CodeDirectory" : null;
    }

    private static int be(Buf b, int off) {
        return Integer.reverseBytes(b.getInt(off));
    }

    private static String name(Buf b, int at) {
        var sb = new StringBuilder();
        for (var i = 0; i < 16; i++) {
            var c = b.getByte(at + i);
            if (c == 0) break;
            sb.append((char) c);
        }
        return sb.toString();
    }
}
