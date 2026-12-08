#!/usr/bin/env bash
# Builds the debug APK and publishes it as a GitHub release the in-app updater finds (update/UpdateRules):
# tag v<versionName>-<versionCode>, asset BetterAuto-<versionName>-<versionCode>.apk, the "Unreleased" English
# notes of CHANGELOG.md plus a "versionCode: N" line.
#
# A personal build carries your own keys (local.properties: Gemini, Anthropic, Google) and your voice clips
# (app/src/main/assets/voice/): published on a PUBLIC repository anyone could take them. The script refuses that
# unless --force; use a private repository (and a token in the app's Updates settings) for personal builds.
# --public-build leaves out only the Gemini and Anthropic keys and your own TLS certificate: a Google key and the
# voice clips stay in, and the check below still finds them.
#
# Usage: scripts/publish-release.sh [--repo owner/name] [--public-build] [--dry-run] [--force]
#   --repo          where to publish (default TheGeekyM/BetterAuto)
#   --public-build  build with -Pbetterauto.certs=dev: no Gemini/Anthropic keys, our development certificate only
#   --dry-run       build, name and check only: nothing is published
#   --force         publish to a public repository even with personal content inside
#
# The phone installs only a higher versionCode: raise appVersion in app/build.gradle.kts before each release.
set -euo pipefail

repo="TheGeekyM/BetterAuto"
public_build=0
dry_run=0
force=0
while [ $# -gt 0 ]; do
    case "$1" in
        --repo) repo="${2:?--repo needs owner/name}"; shift 2 ;;
        --public-build) public_build=1; shift ;;
        --dry-run) dry_run=1; shift ;;
        --force) force=1; shift ;;
        -h|--help) sed -n '2,/^set -e/{/^set -e/d;s/^# \{0,1\}//;p}' "$0"; exit 0 ;;
        *) echo "Unknown option: $1" >&2; exit 2 ;;
    esac
done

fail() { echo "ERROR: $*" >&2; exit 1; }

root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"
[[ "$repo" =~ ^[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9._-]{1,100}$ ]] || fail "not a repository: $repo (owner/name)"
command -v unzip >/dev/null || fail "unzip is needed to check the APK"
if [ "$dry_run" -eq 0 ]; then
    command -v gh >/dev/null || fail "the GitHub CLI (gh) is needed"
fi

echo "== Building the debug APK"
gradle_args=(-q assembleDebug)
[ "$public_build" -eq 1 ] && gradle_args+=(-Pbetterauto.certs=dev)
sh ./gradlew "${gradle_args[@]}"

out_dir="app/build/outputs/apk/debug"
metadata="$out_dir/output-metadata.json"
[ -f "$metadata" ] || fail "no $metadata: did the build run?"
version_name="$(sed -n 's/.*"versionName"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$metadata" | head -n1)"
version_code="$(sed -n 's/.*"versionCode"[[:space:]]*:[[:space:]]*\([0-9][0-9]*\).*/\1/p' "$metadata" | head -n1)"
built="$(sed -n 's/.*"outputFile"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$metadata" | head -n1)"
[ -n "$version_name" ] && [ -n "$version_code" ] && [ -n "$built" ] || fail "version or APK not found in $metadata"

tag="v$version_name-$version_code"
release_dir="build/release/$version_name-$version_code"
mkdir -p "$release_dir"
apk="$release_dir/BetterAuto-$version_name-$version_code.apk"
cp "$out_dir/$built" "$apk"
echo "== $apk ($(du -h "$apk" | cut -f1))"

# What a public repository must not get: build keys inside the code, voice clips, a TLS identity of your own.
# The key values are only compared, never printed.
personal=()
dex="$(mktemp -d)"
trap 'rm -rf "$dex"' EXIT
unzip -qq -o "$apk" 'classes*.dex' -d "$dex" 2>/dev/null || true
# Nothing to look into would read as "no keys": refuse instead
compgen -G "$dex/classes*.dex" >/dev/null || fail "no classes*.dex in $apk: can't check it for keys"
if [ -f local.properties ]; then
    # The last line counts too when it has no line end
    while IFS='=' read -r name value || [ -n "$name" ]; do
        name="$(echo "$name" | tr -d '[:space:]')"
        value="$(echo "$value" | tr -d '[:space:]')"
        case "$name" in betterauto.*Key) ;; *) continue ;; esac
        [ -n "$value" ] || continue
        if grep -rqF -- "$value" "$dex"; then personal+=("the build key $name"); fi
    done < local.properties
fi
listing="$(unzip -Z1 "$apk")"
if echo "$listing" | grep -q '^assets/voice/'; then personal+=("voice clips (assets/voice/)"); fi
own_certs="$(echo "$listing" | grep -E '^assets/[^/]+\.(pem|crt|cer|key|der|p12|pfx)$' | grep -vE '^assets/phone_(cert|key)\.pem$' || true)"
[ -n "$own_certs" ] && personal+=("a certificate of your own ($(echo "$own_certs" | tr '\n' ' '))")

notes="$release_dir/notes.md"
# The English notes under "Unreleased"
awk '
    /^## / { inside = ($0 ~ /^## Unreleased/); english = 0; next }
    inside && /^### / { english = ($0 ~ /^### English/); next }
    inside && english { print }
' CHANGELOG.md | sed -e :a -e '/^\n*$/{$d;N;ba' -e '}' > "$notes"
[ -s "$notes" ] || echo "BetterAuto $version_name" > "$notes"
printf '\nversionCode: %s\n' "$version_code" >> "$notes"

if [ "${#personal[@]}" -gt 0 ]; then
    echo "== The APK carries personal content:"
    for p in "${personal[@]}"; do echo "   - $p"; done
fi

if [ "$dry_run" -eq 1 ]; then
    echo "== Dry run: $tag, $apk, notes in $notes. Nothing published."
    exit 0
fi

echo "== Checking $repo"
# Unknown visibility (no access, no such repository) counts as public: nothing personal goes out on a guess
visibility="$(gh repo view "$repo" --json visibility -q .visibility 2>/dev/null || true)"
[ -n "$visibility" ] || fail "can't read $repo with gh (gh auth login? the right name?): not published"
if [ "$visibility" != "PRIVATE" ] && [ "${#personal[@]}" -gt 0 ] && [ "$force" -eq 0 ]; then
    fail "$repo is $visibility and the APK carries personal content (above): anyone could download it. \
Publish to a private repository, build with --public-build (and no voice clips), or pass --force."
fi
if gh release view "$tag" --repo "$repo" >/dev/null 2>&1; then
    fail "release $tag exists already on $repo: raise appVersion in app/build.gradle.kts"
fi

echo "== Publishing $tag on $repo"
gh release create "$tag" "$apk" --repo "$repo" --title "BetterAuto $version_name ($version_code)" --notes-file "$notes"
echo "== Done: $tag on $repo"
