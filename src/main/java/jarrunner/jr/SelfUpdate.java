package jarrunner.jr;

import static jarrunner.jr.N.*;

/** -Xjr:update: replaces this exe with the newest release on its channel, the yt-dlp way (PRP-30).
 *  Downloads beside the exe, checks the sha256 before touching anything, renames the running exe
 *  to &lt;exe&gt;.jr-replaced (Windows allows renaming a running exe, not overwriting it), moves the
 *  new one into place, and puts the old one back if that fails. A later launch deletes the
 *  .jr-replaced files (Jr.main); one still held by a running window stays, and the next update uses
 *  -2, -3... (PRP-59). Works even when the app's own jar is broken. */
public final class SelfUpdate {
    private static final int MOVEFILE_REPLACE_EXISTING = 1; // winbase.h
    public static final String REPLACED = ".jr-replaced";

    /** What the last run did, for -Xjr:batch (UpdateResult): its status, the version it updated to or found, and what it said. */
    public static String status, latest, said;
    private static int asideError;

    private SelfUpdate() {}

    public static int run(Config c, boolean hasConsole, boolean guiMode) {
        var check = UpdateCheck.run(c);
        if (check.status != UpdateCheck.NEWER) {
            var code = report(hasConsole, check.status == UpdateCheck.ERROR, check.message);
            if (check.status == UpdateCheck.CURRENT) status = UpdateResult.CURRENT;
            return code;
        }
        latest = check.release.get("version").str();
        var key = "aarch64".equals(NativeArch.foojayName()) ? "windows-aarch64" : "windows-x86_64";
        var entry = check.release.path("exe", key);
        if (entry == null && key.equals("windows-aarch64")) entry = check.release.path("exe", "windows-x86_64");
        if (entry == null) return report(hasConsole, true, "The newest release has no exe for " + key + ".");
        var sha = entry.get("sha256") == null ? null : entry.get("sha256").str();
        var urls = entry.get("urls");
        if (sha == null || sha.length() != 64 || urls == null || urls.size() == 0) {
            return report(hasConsole, true, "The update file's entry for " + key + " needs a sha256 and at least one url.");
        }
        var exe = ExeInfo.fullPath();
        var download = exe + ".jr-download";
        var got = false;
        for (var i = 0; i < urls.size() && !got; i++) {
            var url = urls.at(i).str();
            if (url == null || !url.startsWith("https://") && !GitHubSource.is(url)) continue;
            var progress = new Progress(guiMode, hasConsole, ExeInfo.baseNameNoExt() + " - Updating", "Downloading the update...");
            var ok = Http.downloadToFile(url, download, progress, false);
            progress.finish();
            var actual = ok ? Sha256.ofFile(download) : null;
            got = actual != null && AsciiStr.equalsIgnoreCase(actual, sha);
            if (!got) {
                Log.warn("update: " + url + (ok ? " did not match its sha256" : " could not be downloaded"));
                WinApi.deleteFileW(download);
            }
        }
        if (!got) return report(hasConsole, true, "Could not download a verified update. Nothing was changed." + GitHubSource.why(urls.at(0).str()));
        var old = moveAside(exe);
        if (old == null) {
            WinApi.deleteFileW(download);
            return report(hasConsole, true, "Could not move the running exe aside (error " + asideError + "). Nothing was changed.");
        }
        if (WinApi.moveFileExW(download, exe, MOVEFILE_REPLACE_EXISTING) == 0) {
            var err = WinApi.getLastError();
            WinApi.moveFileExW(old, exe, MOVEFILE_REPLACE_EXISTING);
            WinApi.deleteFileW(download);
            return report(hasConsole, true, "Could not move the update into place (error " + err + "). The old exe was restored.");
        }
        return report(hasConsole, false, "Updated: " + c.appVersion + " -> " + check.release.get("version").str()
                + ". The new version runs from the next launch.");
    }

    /** Renames the running exe to &lt;exe&gt;.jr-replaced, or to -2, -3... when an earlier one is still held by a window
     *  that runs from it (it can be neither deleted nor replaced). Returns the name used, or null with asideError set. */
    private static String moveAside(String exe) {
        for (var n = 1; n <= 99; n++) {
            var name = exe + REPLACED + (n == 1 ? "" : "-" + n);
            WinApi.deleteFileW(name);
            if (WinApi.moveFileExW(exe, name, MOVEFILE_REPLACE_EXISTING) != 0) return name;
            asideError = WinApi.getLastError();
            if (!FileIo.exists(name)) return null;
        }
        return null;
    }

    /** Deletes every &lt;exe&gt;.jr-replaced* that no running instance holds (called at launch). */
    static void deleteReplaced(String exe) {
        var slash = exe.lastIndexOf('\\');
        if (slash < 0) return;
        var dir = exe.substring(0, slash);
        for (var name : Dirs.matching(dir, exe.substring(slash + 1) + REPLACED + "*")) WinApi.deleteFileW(dir + "\\" + name);
    }

    private static int report(boolean hasConsole, boolean error, String message) {
        status = error ? UpdateResult.ERROR : UpdateResult.UPDATED;
        said = message;
        if (error) {
            Log.error(message);
            Ui.error(hasConsole, "Update", message);
            return 1;
        }
        Log.info(message);
        Ui.info(hasConsole, "Update", message);
        return 0;
    }
}
