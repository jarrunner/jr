package jarrunner.jr;

/** PRP 0021: a GitHub release as a download source, private ones included. An address
 *  {@code github://owner/repo/releases/download/<tag>/<file>} or {@code github://owner/repo/releases/latest/download/<file>}
 *  is looked up through GitHub's API with the config's github.token, and the file is read from the asset's API address;
 *  GitHub answers that with a redirect to its storage, which Http follows WITHOUT the token. The token is sent to the API
 *  host only, never logged, and never passed to the app (the command line builder leaves the github section out).
 *  This file is the same in src/main/java and src/main/java-posix. */
final class GitHubSource {
    private GitHubSource() {}

    static final String SCHEME = "github://";
    static final String JSON = "application/vnd.github+json", OCTET = "application/octet-stream";

    static String token = "";   // github.token
    static String reason = "";  // why the last lookup failed, for the caller's message

    static boolean is(String url) {
        return url != null && url.startsWith(SCHEME);
    }

    /** For a failure message: "\n" and the reason, when url is a github:// address whose lookup failed; else "". */
    static String why(String url) {
        return is(url) && !reason.isEmpty() ? j("\n", reason, "", "", "") : "";
    }

    /** https://api.github.com, or JR_GITHUB_API (tests: a loopback mirror only). */
    static String api() {
        var o = Cstr.readEnv("JR_GITHUB_API");
        return o != null && o.startsWith("http://127.0.0.1:") ? o : "https://api.github.com";
    }

    static String headers(String accept) {
        return j("Accept: ", accept, "\r\nX-GitHub-Api-Version: 2022-11-28\r\n",
                token.isEmpty() ? "" : j("Authorization: Bearer ", token, "\r\n", "", ""), "");
    }

    /** The API address of the asset a github:// address names, or null with {@link #reason} set. */
    static String assetUrl(String url) {
        reason = "";
        var s = url.substring(SCHEME.length());
        var latest = seg(s, 3).equals("latest");
        var file = seg(s, 5);
        var form = latest ? seg(s, 4).equals("download") : seg(s, 3).equals("download") && !seg(s, 4).isEmpty();
        if (seg(s, 0).isEmpty() || seg(s, 1).isEmpty() || !seg(s, 2).equals("releases") || file.isEmpty() || !seg(s, 6).isEmpty() || !form) {
            return fail(j("not a github:// release address (github://owner/repo/releases/download/<tag>/<file>",
                    " or .../releases/latest/download/<file>): ", url, "", ""));
        }
        var repo = s.substring(0, s.indexOf("/releases/"));
        var base = j(api(), "/repos/", repo, "", "");
        var json = Http.get(j(base, latest ? "/releases/latest" : "/releases/tags/", latest ? "" : seg(s, 4), "", ""),
                4 * 1024 * 1024, headers(JSON));
        if (json == null) return fail(refused(repo));
        var assets = JsonReader.parse(json).get("assets");
        for (var i = 0; assets != null && i < assets.size(); i++) {
            var name = assets.at(i).get("name");
            var api = assets.at(i).get("url");
            if (name != null && file.equals(name.str()) && api != null && api.str() != null) {
                return api.str().startsWith(j(base, "/", "", "", "")) ? api.str()
                        : fail(j("GitHub named an asset address on another host: ", api.str(), "", "", ""));
            }
        }
        return fail(j("the release has no file named ", file, ": ", url, ""));
    }

    private static String refused(String repo) {
        var status = Http.lastStatus;
        if (status == 401) return "GitHub refused this app's access token (HTTP 401: revoked or expired). This copy cannot"
                + " download or update any more: install a fresh copy of the app.";
        if (status == 403) return j("GitHub refused the request (HTTP 403): the token may not read ", repo, ", or the rate limit was reached.", "", "");
        if (status == 404) return j("Not found on GitHub (HTTP 404): the release does not exist, or the token cannot read ", repo, ".", "", "");
        return j("Could not reach GitHub's API (HTTP ", String.valueOf(status), ").", "", "");
    }

    private static String fail(String why) {
        reason = why;
        Log.warn(j("github: ", why, "", "", ""));
        return null;
    }

    /** The n-th '/'-separated segment of s (0-based), or "" when there is none. */
    private static String seg(String s, int n) {
        var at = 0;
        for (var i = 0; i < n; i++) {
            at = s.indexOf('/', at) + 1;
            if (at == 0) return "";
        }
        var end = s.indexOf('/', at);
        return end < 0 ? s.substring(at) : s.substring(at, end);
    }

    /** One concatenation site (TeaVM inlines a StringBuilder sequence at each + site). */
    static String j(String a, String b, String c, String d, String e) {
        return new StringBuilder(a).append(b).append(c).append(d).append(e).toString();
    }
}
