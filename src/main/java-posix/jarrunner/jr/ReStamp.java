package jarrunner.jr;

/**
 * The POSIX side of the Windows ReStamp (PRP-13/PRP-20 phase 2). Since PRP 0028, jr on macOS and Linux makes an app's
 * binary itself, with the same options as on Windows: -Xjr:make=&lt;new binary&gt; (a copy of this jr) or
 * -Xjr:edit=&lt;binary&gt; (one that exists), with -Xjr:resource.RCDATA.JRC=&lt;app.jrc.json&gt;, the config to bake in
 * (ReRun does it). The Windows resource edits (icon, version, manifest, signing) have no meaning on these platforms and
 * are refused with a clear message, so they are never mistaken for an unknown option or silently ignored.
 */
public final class ReStamp {
    public String error;
    String make;
    String edit;
    String config;

    public int parseOption(String opt) {
        var eq = opt.indexOf('=');
        var key = eq < 0 ? opt : opt.substring(0, eq);
        var value = eq < 0 ? null : opt.substring(eq + 1);
        switch (AsciiStr.lower(key)) {
            case "make", "edit", "resource.rcdata.jrc" -> {
                if (value == null || value.isEmpty()) {
                    error = "-Xjr:" + key + " needs a path: -Xjr:make=<new binary> or -Xjr:edit=<binary>,"
                            + " with -Xjr:resource.RCDATA.JRC=<app.jrc.json>";
                    return -1;
                }
                switch (AsciiStr.lower(key)) {
                    case "make" -> make = value;
                    case "edit" -> edit = value;
                    default -> config = value;
                }
                return 1;
            }
            case "list-resources", "icon", "version", "manifest", "execution-level", "sign", "sign.thumbprint", "sign.timestamp" -> {
                return windowsOnly(key);
            }
            default -> {
                if (key.startsWith("version.") || key.startsWith("string.") || key.startsWith("resource.")) return windowsOnly(key);
                return 0;
            }
        }
    }

    private int windowsOnly(String key) {
        error = "-Xjr:" + key + " edits a Windows .exe's resources and has no meaning here (this is the Linux/macOS"
                + " build of jr). Here -Xjr:make and -Xjr:edit bake in the config only: -Xjr:resource.RCDATA.JRC=<app.jrc.json>.";
        return -1;
    }

    public boolean hasAction() { return make != null || edit != null || config != null; }
    public boolean hasEdits() { return false; }
}
