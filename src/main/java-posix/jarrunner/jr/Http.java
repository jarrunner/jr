package jarrunner.jr;

import java.util.ArrayList;

/** Requests that carry headers: GitHub's API with its token (GitHubSource, PRP 0021), through curl like every download
 *  here. Anyone on the machine can list a running curl's command line, so the address and the headers go into a curl
 *  config file (-K), in a folder made with mode 0700 for that one request and removed after it. curl is told not to
 *  follow redirects: before 7.58 it passes the Authorization header on to the new host. jr reads the answer's headers
 *  back and decides itself. */
final class Http {
    private Http() {}

    /** The HTTP status of the last request, 0 when there was no answer. */
    static int lastStatus;
    private static String location; // the last answer's redirect, absolute, or null

    /** The body as text, or null unless the answer is 200. A redirect is followed on the same host and port only. */
    static String get(String url, int maxBytes, String headers) {
        for (var hops = 0; hops < 5; hops++) {
            var body = ask(url, maxBytes, headers);
            if (lastStatus == 200) return body;
            if (location == null || !sameOrigin(url, location)) return null;
            url = location;
        }
        return null;
    }

    /** Where the file behind url is: another host's address, to be read WITHOUT the headers, or one on url's own host and
     *  port, which streams it itself and wants them. Null when the request is refused. */
    static String locate(String url, String headers) {
        for (var hops = 0; hops < 5; hops++) {
            ask(url, 1, headers); // a file streamed at once stops curl after its headers: only the status is wanted
            if (lastStatus == 200) return url;
            if (location == null) return null;
            if (!sameOrigin(url, location)) return location;
            url = location;
        }
        return null;
    }

    private static String ask(String url, int maxBytes, String headers) {
        lastStatus = 0;
        location = null;
        var dir = privateFolder();
        var request = dir == null ? null : configFile(dir, url, headers);
        String body = null;
        if (request != null) {
            var args = new ArrayList<String>();
            for (var a : new String[] {"-q", maxBytes == 1 ? "-s" : "-sS", "--retry", "2", "--max-filesize", String.valueOf(maxBytes),
                    "-K", request, "-D", in(dir, "/headers"), "-o", in(dir, "/body")}) args.add(a);
            var r = ProcessLauncher.launch(Curl.path(), args);
            readAnswer(FileIo.readAll(in(dir, "/headers")), url);
            if (maxBytes > 1 && r.exitCode != 0) lastStatus = 0; // broken off: not an answer
            if (lastStatus == 200 && maxBytes > 1) body = FileIo.readAll(in(dir, "/body"));
        }
        remove(dir);
        return body;
    }

    /** The status and Location of the last answer in curl's -D file (a proxy or a retry puts others before it). */
    private static void readAnswer(String text, String url) {
        if (text == null) return;
        for (var line : Lines.split(text)) {
            if (line.startsWith("HTTP/")) {
                lastStatus = Atoi.parse(line.substring(line.indexOf(' ') + 1));
                location = null;
            } else if (AsciiStr.startsWithIgnoreCase(line, "location:")) {
                var to = line.substring(9).trim();
                location = to.startsWith("/") ? in(origin(url), to)
                        : to.startsWith("https://") || to.startsWith("http://") && url.startsWith("http://") ? to : null;
            }
        }
        if (lastStatus < 300 || lastStatus > 399) location = null;
    }

    /** curl's config file for one request: the address and the headers ("Name: value\r\n"...). */
    static String configFile(String dir, String url, String headers) {
        var sb = new StringBuilder("url = \"").append(url).append("\"\n");
        for (var h : Lines.split(headers)) {
            var header = h.trim();
            if (!header.isEmpty()) sb.append("header = \"").append(header).append("\"\n");
        }
        var file = in(dir, "/request");
        return FileIo.writeAll(file, sb.toString()) ? file : null;
    }

    /** A new folder only this user can open: mkdir makes it with its mode, so there is no moment when others can. */
    static String privateFolder() {
        var cache = Os.userCacheDir();
        if (cache == null) return null;
        var base = in(cache, "/jr");
        RemoteJar.mkdirs(base);
        var stamp = Timing.startMicros() + Timing.elapsedMicros();
        for (var i = 0; i < 20; i++) {
            var dir = GitHubSource.j(base, "/request-", String.valueOf(stamp + i), "", "");
            if (PosixApi.mkdir(dir, (short) 0700) == 0) return dir;
        }
        Log.error(in("cannot write to ", base));
        return null;
    }

    static void remove(String dir) {
        if (dir == null) return;
        for (var f : new String[] {"/request", "/headers", "/body"}) PosixApi.unlink(in(dir, f));
        PosixApi.rmdir(dir);
    }

    private static String in(String dir, String name) {
        return GitHubSource.j(dir, name, "", "", "");
    }

    static boolean sameOrigin(String a, String b) {
        return origin(a).equals(origin(b));
    }

    private static String origin(String url) {
        var slash = url.indexOf('/', url.indexOf("://") + 3);
        return slash < 0 ? url : url.substring(0, slash);
    }
}
