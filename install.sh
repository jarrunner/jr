#!/bin/sh
# Installs jr on macOS or Linux from the GitHub release:
#   curl -fsSL https://github.com/jarrunner/jr/releases/latest/download/install.sh | sh
# It downloads jr for this machine (macOS: the universal jr-macos, Apple silicon and Intel; Linux: jr-linux-x86_64
# or jr-linux-aarch64), checks it against the release's SHA256SUMS, and installs it as ~/.local/bin/jr.
# No admin rights needed.
# Why curl and not a browser download on macOS: jr is signed ad hoc, not with an Apple Developer ID, and
# macOS refuses such a file once a browser has marked it as downloaded (and keeps refusing that
# file after). curl sets no such mark.
# Settings: JR_VERSION=1.2.0 for a specific release (default: the latest; Linux builds start at 1.7.0),
#           JR_INSTALL_DIR=/some/dir for another folder (default: ~/.local/bin),
#           JR_BASE_URL=<url> to download from somewhere other than GitHub.
set -eu

case "$(uname -s)" in
  Darwin) ASSET=jr-macos; RC='~/.zshrc' ;;
  Linux)
    case "$(uname -m)" in
      x86_64|amd64) ASSET=jr-linux-x86_64 ;;
      aarch64|arm64) ASSET=jr-linux-aarch64 ;;
      *) echo "jr: there is no Linux build for $(uname -m); x86_64 and aarch64 are on https://github.com/jarrunner/jr/releases" >&2; exit 1 ;;
    esac
    RC='~/.bashrc (or your shell'"'"'s startup file)' ;;
  *) echo "jr: this installer is for macOS and Linux; Windows builds are on https://github.com/jarrunner/jr/releases" >&2; exit 1 ;;
esac

if [ -n "${JR_BASE_URL:-}" ]; then         # a mirror, or file:///dir for testing
  BASE="$JR_BASE_URL"
elif [ -n "${JR_VERSION:-}" ]; then
  BASE="https://github.com/jarrunner/jr/releases/download/v${JR_VERSION#v}"
else
  BASE="https://github.com/jarrunner/jr/releases/latest/download"
fi
DIR="${JR_INSTALL_DIR:-$HOME/.local/bin}"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

echo "jr: downloading $ASSET from $BASE"
curl -fsSL -o "$TMP/$ASSET" "$BASE/$ASSET"
curl -fsSL -o "$TMP/SHA256SUMS" "$BASE/SHA256SUMS"

WANT=$(awk -v a="$ASSET" '$2 == a { print $1 }' "$TMP/SHA256SUMS")
if command -v sha256sum > /dev/null 2>&1; then
  GOT=$(sha256sum "$TMP/$ASSET" | awk '{ print $1 }')
else
  GOT=$(shasum -a 256 "$TMP/$ASSET" | awk '{ print $1 }')
fi
if [ -z "$WANT" ] || [ "$WANT" != "$GOT" ]; then
  echo "jr: checksum mismatch (expected ${WANT:-none}, got $GOT); nothing installed" >&2
  exit 1
fi

mkdir -p "$DIR"
chmod +x "$TMP/$ASSET"
if [ "$ASSET" = jr-macos ]; then
  xattr -d com.apple.quarantine "$TMP/$ASSET" 2>/dev/null || true
fi
mv -f "$TMP/$ASSET" "$DIR/jr"
echo "jr: installed $DIR/jr (sha256 $GOT)"

case ":$PATH:" in
  *":$DIR:"*) ;;
  *) echo "jr: $DIR is not on your PATH; add this to $RC:  export PATH=\"$DIR:\$PATH\"" ;;
esac
"$DIR/jr" -Xjr:help 2>&1 | head -1 || true
