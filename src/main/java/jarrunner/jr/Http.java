package jarrunner.jr;

import org.teavm.interop.Address;

import static jarrunner.jr.N.*;

/** Minimal WinHTTP GET client - just enough for the two small Foojay Disco API JSON calls and
 *  the one big JDK zip download JavaInstall needs. No URL-cracking struct (WinHttpCrackUrl) is
 *  used - every URL here is plain https://host/path, so a hand string-split is enough and avoids
 *  marshaling yet another WinAPI struct for no real benefit. The two methods below deliberately
 *  don't share a common "open the request" helper: bundling the session/connect/request Address
 *  handles into a returned holder object is untested territory in this port (see the Address[]
 *  array bug in guidelines.teavmcpp.md) - each stays a flat sequence of local variables instead,
 *  matching JliLauncher's own style, at the cost of a little duplication. */
public final class Http {
    private Http() {}

    private static final int READ_CHUNK = 65536;

    /** The HTTP status of the last request sent with headers (GitHub's API), 0 when there was no answer. */
    static int lastStatus;
    private static int hops; // redirects followed for one download

    /** The body as text (decoded, see N.text), at most maxBytes of it, or null. A github:// address is read through
     *  GitHub's API (GitHubSource). */
    public static String getToBuffer(String url, int maxBytes) {
        if (!GitHubSource.is(url)) return get(url, maxBytes, null);
        hops = 0;
        var asset = GitHubSource.assetUrl(url);
        return asset == null ? null : get(asset, maxBytes, GitHubSource.headers(GitHubSource.OCTET));
    }

    /** headers: extra request headers ("Name: value\r\n"...), or null. With headers, only a 200 answer counts, and a
     *  redirect is followed here instead of by WinHTTP, keeping the headers only on the same host and port: they carry
     *  GitHub's token, which its storage host must never see. */
    static String get(String url, int maxBytes, String headers) {
        var host = hostOf(url);
        var path = pathOf(url);
        var https = url.startsWith("https://");

        return memScoped(() -> {
            var session = WinApi.winHttpOpen(wcstr("jr-launcher/1.0"), WinApi.WINHTTP_ACCESS_TYPE_DEFAULT_PROXY,
                    NULL, NULL, 0);
            if (session.toLong() == 0) {
                return null;
            }
            var connect = WinApi.winHttpConnect(session, host, (short) portOf(url, https), 0);
            if (connect.toLong() == 0) {
                WinApi.winHttpCloseHandle(session);
                return null;
            }
            var request = WinApi.winHttpOpenRequest(connect, wcstr("GET"), wcstr(path), NULL,
                    NULL, NULL, https ? WinApi.WINHTTP_FLAG_SECURE : 0);
            if (request.toLong() == 0 || !sendAndReceive(request, headers)) {
                if (request.toLong() != 0) WinApi.winHttpCloseHandle(request); // opened, but the request failed
                WinApi.winHttpCloseHandle(connect);
                WinApi.winHttpCloseHandle(session);
                if (headers != null) lastStatus = 0;
                return null;
            }
            if (headers != null) {
                var status = (int) queryNumber(request, WinApi.WINHTTP_QUERY_STATUS_CODE);
                lastStatus = status;
                var to = redirect(status) ? location(request, url) : null;
                if (status != 200) {
                    WinApi.winHttpCloseHandle(request);
                    WinApi.winHttpCloseHandle(connect);
                    WinApi.winHttpCloseHandle(session);
                    return to == null ? null : get(to, maxBytes, sameOrigin(url, to) ? headers : null);
                }
            }

            var sb = new StringBuilder();
            var buf = alloc(READ_CHUNK);
            var available = intVar();
            var read = intVar();
            while (sb.length() < maxBytes) {
                if (WinApi.winHttpQueryDataAvailable(request, available) == 0 || intOf(available) == 0) {
                    break;
                }
                var toRead = Math.min(intOf(available), READ_CHUNK);
                if (WinApi.winHttpReadData(request, buf, toRead, read) == 0 || intOf(read) == 0) {
                    break;
                }
                for (var b : bytesOf(buf, intOf(read))) sb.append((char) (b & 0xFF));
            }

            WinApi.winHttpCloseHandle(request);
            WinApi.winHttpCloseHandle(connect);
            WinApi.winHttpCloseHandle(session);
            return text(sb.toString()); // UTF-8 (a BOM dropped); see N.text
        });
    }

    public static boolean downloadToFile(String url, String outPath, Progress progress) {
        return downloadToFile(url, outPath, progress, false);
    }

    /** With resume, an existing outPath is continued with a Range request: a 206 appends to it, a
     *  200 (the server ignored the range) starts over, anything else fails and leaves the partial
     *  file for the next attempt. Only 200/206 count as success, so an error page is never written
     *  as if it were the file. The caller verifies the finished file (a hash), which also catches
     *  a partial file that no longer matches what the server now holds. */
    public static boolean downloadToFile(String url, String outPath, Progress progress, boolean resume) {
        if (!GitHubSource.is(url)) return download(url, outPath, progress, resume, null);
        hops = 0;
        var asset = GitHubSource.assetUrl(url);
        return asset != null && download(asset, outPath, progress, resume, GitHubSource.headers(GitHubSource.OCTET));
    }

    /** headers as for {@link #get}: with them, a redirect is followed here, keeping them only on the same origin. */
    private static boolean download(String url, String outPath, Progress progress, boolean resume, String headers) {
        var host = hostOf(url);
        var path = pathOf(url);
        var https = url.startsWith("https://");
        var existingSize = resume ? FileInfo.size(outPath) : -1;
        var existing = existingSize > 0 ? existingSize : 0L;

        return memScoped(() -> {
            var session = WinApi.winHttpOpen(wcstr("jr-launcher/1.0"), WinApi.WINHTTP_ACCESS_TYPE_DEFAULT_PROXY,
                    NULL, NULL, 0);
            if (session.toLong() == 0) {
                return false;
            }
            var connect = WinApi.winHttpConnect(session, host, (short) portOf(url, https), 0);
            if (connect.toLong() == 0) {
                WinApi.winHttpCloseHandle(session);
                return false;
            }
            var request = WinApi.winHttpOpenRequest(connect, wcstr("GET"), wcstr(path), NULL,
                    NULL, NULL, https ? WinApi.WINHTTP_FLAG_SECURE : 0);
            var range = existing > 0 ? "Range: bytes=" + existing + "-\r\n" : null;
            var extra = headers == null ? range : range == null ? headers : GitHubSource.j(range, headers, "", "", "");
            if (request.toLong() == 0 || !sendAndReceive(request, extra, headers != null)) {
                if (request.toLong() != 0) WinApi.winHttpCloseHandle(request); // opened, but the request failed
                WinApi.winHttpCloseHandle(connect);
                WinApi.winHttpCloseHandle(session);
                return false;
            }

            var status = queryNumber(request, WinApi.WINHTTP_QUERY_STATUS_CODE);
            var to = headers != null && redirect((int) status) ? location(request, url) : null;
            if (to != null) {
                WinApi.winHttpCloseHandle(request);
                WinApi.winHttpCloseHandle(connect);
                WinApi.winHttpCloseHandle(session);
                return download(to, outPath, progress, resume, sameOrigin(url, to) ? headers : null);
            }
            var appending = existing > 0 && status == 206;
            if (status != 200 && !appending) {
                Log.warn("download: HTTP " + status + " for " + url);
                WinApi.winHttpCloseHandle(request);
                WinApi.winHttpCloseHandle(connect);
                WinApi.winHttpCloseHandle(session);
                return false;
            }
            var offset = appending ? existing : 0L;
            if (appending) {
                Log.info("download: resuming at byte " + existing);
            }
            var remaining = queryNumber(request, WinApi.WINHTTP_QUERY_CONTENT_LENGTH);
            var totalBytes = remaining > 0 ? offset + remaining : 0L;

            var out = FileIo.open(outPath, appending ? "ab" : "wb");
            if (out.toLong() == 0) {
                WinApi.winHttpCloseHandle(request);
                WinApi.winHttpCloseHandle(connect);
                WinApi.winHttpCloseHandle(session);
                return false;
            }

            var buf = alloc(READ_CHUNK);
            var available = intVar();
            var read = intVar();
            var totalRead = offset;
            var ok = true;
            while (true) {
                if (WinApi.winHttpQueryDataAvailable(request, available) == 0 || intOf(available) == 0) {
                    break;
                }
                var toRead = Math.min(intOf(available), READ_CHUNK);
                if (WinApi.winHttpReadData(request, buf, toRead, read) == 0) {
                    ok = false;
                    break;
                }
                var got = intOf(read);
                if (got == 0) {
                    break;
                }
                WinApi.fwrite(buf, 1, got, out);
                totalRead += got;
                if (progress != null) {
                    progress.update(totalRead, totalBytes);
                }
            }

            WinApi.fclose(out);
            WinApi.winHttpCloseHandle(request);
            WinApi.winHttpCloseHandle(connect);
            WinApi.winHttpCloseHandle(session);
            return ok;
        });
    }

    private static boolean sendAndReceive(Address request, String headers) {
        return sendAndReceive(request, headers, headers != null);
    }

    /** headers: extra request headers ("Name: value\r\n"), or null. -1 as the length tells WinHTTP
     *  the string is NUL-terminated. noRedirect: WinHTTP does not follow a redirect itself (the caller does). */
    private static boolean sendAndReceive(Address request, String headers, boolean noRedirect) {
        if (noRedirect) {
            var off = intVar();
            setInt(off, WinApi.WINHTTP_DISABLE_REDIRECTS);
            WinApi.winHttpSetOption(request, WinApi.WINHTTP_OPTION_DISABLE_FEATURE, off, 4);
        }
        var h = headers == null ? NULL : wcstr(headers);
        return WinApi.winHttpSendRequest(request, h, headers == null ? 0 : -1, NULL, 0, 0, 0L) != 0
                && WinApi.winHttpReceiveResponse(request, NULL) != 0;
    }

    private static boolean redirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    /** The answer's Location, made absolute against url; null when there is none, it leads from https to plain http, or
     *  it is the sixth in a row. */
    private static String location(Address request, String url) {
        var size = intVar();
        setInt(size, 8192);
        var buf = alloc(8192);
        if (WinApi.winHttpQueryHeaders(request, WinApi.WINHTTP_QUERY_LOCATION, NULL, buf, size, NULL) == 0) return null;
        var to = wstring(buf);
        if (++hops > 5) return null;
        if (to.startsWith("https://") || to.startsWith("http://") && url.startsWith("http://")) return to;
        return to.startsWith("/") ? GitHubSource.j(origin(url), to, "", "", "") : null;
    }

    private static String origin(String url) {
        var rest = url.startsWith("https://") ? url.substring(8) : url.substring(7);
        var slash = rest.indexOf('/');
        return GitHubSource.j(url.substring(0, url.length() - rest.length()), slash < 0 ? rest : rest.substring(0, slash), "", "", "");
    }

    private static boolean sameOrigin(String a, String b) {
        return origin(a).equals(origin(b));
    }

    private static long queryNumber(Address request, int header) {
        var value = intVar();
        var size = intVar();
        setInt(size, 4);
        if (WinApi.winHttpQueryHeaders(request, header | WinApi.WINHTTP_QUERY_FLAG_NUMBER, NULL, value, size, NULL) == 0) {
            return -1;
        }
        return intOf(value) & 0xFFFFFFFFL;
    }

    private static String hostOf(String url) {
        var rest = url.startsWith("https://") ? url.substring(8) : url.substring(7);
        var slash = rest.indexOf('/');
        var host = slash < 0 ? rest : rest.substring(0, slash);
        var colon = host.lastIndexOf(':');
        return colon < 0 ? host : host.substring(0, colon);
    }

    private static String pathOf(String url) {
        var rest = url.startsWith("https://") ? url.substring(8) : url.substring(7);
        var slash = rest.indexOf('/');
        return slash < 0 ? "/" : rest.substring(slash);
    }

    /** An explicit ":port" after the host (PRP-001W: a loopback mirror, for tests), else 443 / 80. */
    private static int portOf(String url, boolean https) {
        var rest = url.startsWith("https://") ? url.substring(8) : url.substring(7);
        var slash = rest.indexOf('/');
        var host = slash < 0 ? rest : rest.substring(0, slash);
        var colon = host.lastIndexOf(':');
        var port = colon < 0 ? 0 : Atoi.parse(host.substring(colon + 1));
        return port > 0 && port < 65536 ? port : https ? 443 : 80;
    }
}
