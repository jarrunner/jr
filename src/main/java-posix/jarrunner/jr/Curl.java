package jarrunner.jr;

import java.util.ArrayList;

/** Every download on POSIX runs curl (in /usr/bin on macOS and on every common Linux): the jar (RemoteJar), the
 *  update file (UpdateCheck) and the update itself (SelfUpdate). curl follows GitHub's redirect to its CDN, turns an
 *  HTTP error into a failure rather than a saved error page, and shows its own progress bar on a terminal. A github://
 *  address (GitHubSource) is looked up through GitHub's API first, see Http. */
final class Curl {
    private Curl() {}

    /** Downloads url to file. With resume, a .part left by a dropped connection is continued (-C -), and a server that
     *  refuses to resume (curl exit 33) gets one fresh start; without it, the file is written from scratch. */
    static boolean download(String url, String file, boolean resume) {
        var args = new ArrayList<String>();
        args.add(PosixApi.isatty(2) != 0 ? "-#" : "-sS");
        args.add("--retry");
        args.add("2");
        if (resume) {
            args.add("-C");
            args.add("-");
        } else {
            PosixApi.unlink(file);
        }
        args.add("-o");
        args.add(file);
        return fetch(url, args, resume ? file : null);
    }

    /** A small text file (at most maxBytes), fetched quietly into file and read back; null if it could not be fetched.
     *  curl creates file's folder. */
    static String text(String url, String file, int maxBytes) {
        var args = new ArrayList<String>();
        args.add("-sS");
        args.add("--retry");
        args.add("2");
        args.add("--max-filesize");
        args.add(String.valueOf(maxBytes));
        args.add("--create-dirs");
        args.add("-o");
        args.add(file);
        PosixApi.unlink(file);
        return fetch(url, args, null) ? FileIo.readAll(file) : null;
    }

    /** Runs curl with args for url. resumed: the partly downloaded file to start over when the server refuses to resume. */
    private static boolean fetch(String url, ArrayList<String> args, String resumed) {
        if (!GitHubSource.is(url)) {
            args.add("-fL");
            args.add(url);
            return run(args, resumed);
        }
        var asset = GitHubSource.assetUrl(url);
        var headers = GitHubSource.headers(GitHubSource.OCTET);
        var from = asset == null ? null : Http.locate(asset, headers);
        var dir = from == null ? null : Http.privateFolder();
        if (dir == null) return false;
        // GitHub's storage gets no headers, and its signed address stays off the command line too; the API host itself,
        // when it streams the file, gets them and is not followed anywhere
        var api = Http.sameOrigin(asset, from);
        var request = Http.configFile(dir, from, api ? headers : "");
        args.add(0, "-q"); // no ~/.curlrc, which could log or redirect a request that carries the token
        args.add(api ? "-f" : "-fL");
        args.add("-K");
        args.add(request);
        var ok = request != null && run(args, resumed);
        Http.remove(dir);
        return ok;
    }

    private static boolean run(ArrayList<String> args, String resumed) {
        var curl = path();
        var r = ProcessLauncher.launch(curl, args);
        if (resumed != null && r.started && r.exitCode == 33) {
            PosixApi.unlink(resumed);
            r = ProcessLauncher.launch(curl, args);
        }
        if (!r.started) Log.error("could not start " + curl);
        return r.started && r.exitCode == 0;
    }

    static String path() {
        var curl = JavaFinder.findInPath("curl");
        return curl == null || curl.isEmpty() ? "/usr/bin/curl" : curl;
    }
}
