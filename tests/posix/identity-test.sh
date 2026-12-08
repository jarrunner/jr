#!/bin/bash
# macOS: an app installed with -Xjr:install and started through its command link (~/.local/bin/<name>) must register
# with LaunchServices as the app: its bundle id and display name, run from inside the bundle. Needs a GUI session
# (GitHub's macOS runners have one). $1 = a TEST build of jr (tests/posix/test-build.sh), $2 = a JDK home (21+),
# $3 = fixtures/slot-1.0.bin (its bundle files are reused; only the config in front of them is replaced).
set -u
. "$(dirname "$0")/lib.sh"
[ "$(uname -s)" = Darwin ] || { echo "identity-test is macOS only"; exit 0; }
JR="$1"; J="$2"; SLOT="$3"
W="$(cd /tmp && pwd -P)/jr23id"
rm -rf "$W"; mkdir -p "$W/home" "$W/dl"; export HOME="$W/home"
APP="$HOME/Applications/Hello World.app"; LINK="$HOME/.local/bin/hello"
cat > "$W/Win.java" <<'J'
public class Win {
    public static void main(String[] a) throws Exception {
        var f = new java.awt.Frame("hello");
        f.setSize(200, 100);
        f.setVisible(true);
        java.nio.file.Files.writeString(java.nio.file.Path.of(a[0]), String.join("|", a));
        Thread.sleep(90_000);
        System.exit(0);
    }
}
J
(cd "$W" && "$J/bin/javac" --release 21 Win.java && "$J/bin/jar" --create --file win.jar --main-class Win Win*.class) || { echo "could not build the test jar"; exit 1; }
CONFIG="{\"app\":{\"id\":\"io.github.example:hello\",\"name\":\"hello\",\"version\":\"1.0\"},\"jvm\":{\"javaArgs\":\"-jar $W/win.jar $W/up\"},\"aot\":false}"
perl -e '
    binmode STDIN; binmode STDOUT; local $/; my $slot = <STDIN>; my $c = $ARGV[0];
    my $rest = substr($slot, index($slot, "jrapp1\0\0"));
    print $c, "\0" x (((length($c) + 16) & ~15) - length($c)), $rest;
' "$CONFIG" < "$SLOT" > /tmp/jr-test.slot
cp "$JR" "$W/dl/hello"; chmod 755 "$W/dl/hello"
"$W/dl/hello" -Xjr:install >/dev/null 2>&1 || { echo "install failed"; exit 1; }

JAVA_HOME="$J" PATH="$J/bin:$PATH" "$LINK" "-Xjr:java.home=$J" "two words" "café" >"$W/out" 2>&1 & PID=$!
for i in $(seq 60); do [ -f "$W/up" ] && break; sleep 1; done
sleep 3
info=$(lsappinfo list | awk -v pid="pid = $PID " '/^ *[0-9]+\) /{ if (index(b, pid)) printf "%s", b; b="" } { b = b $0 "\n" } END { if (index(b, pid)) printf "%s", b }')
echo "$info" | sed 's/^/    /'
sed 's/^/    app: /' "$W/out"
ok "through the link: the app started" '[ -f "$W/up" ]'
ok "through the link: registered with the bundle id" 'echo "$info" | grep -q "bundleID=\"io.github.example.hello\""'
ok "through the link: registered with the display name" 'echo "$info" | head -1 | grep -q "\"Hello World\""'
ok "through the link: the executable is the one inside the app" 'echo "$info" | grep -qF "executable path=\"$APP/Contents/MacOS/hello\""'
ok "through the link: arguments arrive unchanged" '[ "$(tail -c 15 "$W/up")" = "two words|café" ]'
kill $PID 2>/dev/null
rm -f /tmp/jr-test.slot
finish
