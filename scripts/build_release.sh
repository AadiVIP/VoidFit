#!/usr/bin/env bash
#
# Build, verify and collect the local ABI-split release APKs for VoidFit.
#
# This script deliberately does not publish anything. It stops one step short of
# `gh release create` and prints the command, because the APKs should be
# installed on a real device before a tag is minted. A tag is cheap to create and
# expensive to un-create once someone has downloaded from it.
#
# Runs on desktop Linux and on Android/Termux with the same code path: only
# POSIX sh built-ins plus coreutils that Termux ships by default are used.
#
#   ./scripts/build_release.sh              # tests + lint, then build
#   ./scripts/build_release.sh --skip-tests # build only (much faster)
#
# Signing is optional. With no keystore configured the build still succeeds and
# the copied APKs carry an `-unsigned` suffix, so nobody accidentally ships
# something they did not sign.

set -Eeuo pipefail

REPO_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

DIST_DIR="$REPO_ROOT/dist"
APP_BUILD_DIR="$REPO_ROOT/app/build/outputs/apk/release"

SKIP_TESTS=0
for arg in "$@"; do
    case "$arg" in
        --skip-tests) SKIP_TESTS=1 ;;
        -h|--help)
            sed -n '2,20p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
            exit 0
            ;;
        *)
            echo "Unknown option: $arg (try --help)" >&2
            exit 2
            ;;
    esac
done

# ---------------------------------------------------------------- presentation

if [ -t 1 ] && [ -z "${NO_COLOR:-}" ]; then
    BOLD=$'\033[1m'; DIM=$'\033[2m'; RED=$'\033[31m'
    GREEN=$'\033[32m'; YELLOW=$'\033[33m'; RESET=$'\033[0m'
else
    BOLD=''; DIM=''; RED=''; GREEN=''; YELLOW=''; RESET=''
fi

step()  { printf '\n%s==>%s %s%s%s\n' "$BOLD" "$RESET" "$BOLD" "$1" "$RESET"; }
info()  { printf '    %s\n' "$1"; }
warn()  { printf '%s warn%s %s\n' "$YELLOW" "$RESET" "$1"; }
die()   { printf '%s error%s %s\n' "$RED" "$RESET" "$1" >&2; exit 1; }

trap 'die "failed at line ${LINENO} — see the output above"' ERR

# ------------------------------------------------------------------- gradle

GRADLEW="$REPO_ROOT/gradlew"
[ -f "$GRADLEW" ] || die "gradlew not found at $GRADLEW"
chmod +x "$GRADLEW" 2>/dev/null || true

# JAVA_HOME / ANDROID_HOME are respected if exported; nothing is hardcoded, so
# the same script works on a desktop SDK and on Termux.

# ------------------------------------------------------------------ versions

# Read the version straight out of the build file so it cannot drift from the
# artefact names. No silent fallback: a wrong filename is worse than a stop.
VERSION_NAME="$(sed -n 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"\([^"]*\)".*/\1/p' \
    "$REPO_ROOT/app/build.gradle.kts" | head -n1)"
[ -n "$VERSION_NAME" ] || die "could not read versionName from app/build.gradle.kts"

TAG="v$VERSION_NAME"

printf '%sVoidFit%s local release build — %s%s%s\n' "$BOLD" "$RESET" "$BOLD" "$TAG" "$RESET"

# ------------------------------------------------------- optional keystore check

SIGNING_STATE="unsigned"
if [ -n "${VOIDFIT_KEYSTORE_PATH:-}${VOIDFIT_STORE_PASSWORD:-}${VOIDFIT_KEY_ALIAS:-}${VOIDFIT_KEY_PASSWORD:-}" ] \
   || [ -f "$REPO_ROOT/keystore.properties" ]; then
    SIGNING_STATE="configured"
    info "signing credentials detected (env or keystore.properties)"
else
    info "no signing credentials — APKs will be UNSIGNED (this is fine for testing)"
fi

# ------------------------------------------------------------- verification gate

if [ "$SKIP_TESTS" -eq 1 ]; then
    warn "verification gate skipped (--skip-tests)"
else
    step "Verification gate: unit tests + lint"
    # Wipe previous results so a passing run cannot be a stale cached report.
    rm -rf "$REPO_ROOT"/core/domain/build/test-results \
           "$REPO_ROOT"/core/database/build/test-results \
           "$REPO_ROOT"/core/data/build/test-results \
           "$REPO_ROOT"/app/build/test-results
    info "removed stale test-results"
    "$GRADLEW" \
        :core:domain:test \
        :core:database:test \
        :core:data:test \
        :app:testDebugUnitTest \
        lintDebug \
        --console=plain
    info "${GREEN}gate passed${RESET}"
fi

# ------------------------------------------------------------------ the build

step "Building ABI-split release APKs (R8 shrinking on)"
rm -rf "$APP_BUILD_DIR"
"$GRADLEW" :app:assembleRelease -PabiSplits=true --console=plain
info "${GREEN}release build complete${RESET}"

# ------------------------------------------------------------- collect outputs

step "Collecting artefacts into dist/"

mkdir -p "$DIST_DIR"
# Only clear prior VoidFit APKs; anything else the user put in dist/ is theirs.
rm -f "$DIST_DIR"/VoidFit-v*.apk "$DIST_DIR"/SHA256SUMS.txt

# Resolve the actual output filename, which differs between signed and unsigned
# builds (`app-arm64-v8a-release.apk` vs `app-arm64-v8a-release-unsigned.apk`).
find_apk() {
    local abi="$1" candidate
    for candidate in \
        "$APP_BUILD_DIR/app-${abi}-release.apk" \
        "$APP_BUILD_DIR/app-${abi}-release-unsigned.apk"; do
        if [ -f "$candidate" ]; then
            printf '%s\n' "$candidate"
            return 0
        fi
    done
    return 1
}

# Sizes in exact bytes; `wc -c` reads the same everywhere, unlike `stat`.
byte_size() { wc -c < "$1" | tr -d ' '; }
# Bytes -> decimal MB with 2 places, computed without bc (Termux has it, some
# minimal images do not).
to_mb() {
    local bytes="$1"
    awk -v b="$bytes" 'BEGIN { printf "%.2f", b / 1048576 }'
}

declare -a COLLECTED=()
for abi in arm64-v8a armeabi-v7a universal; do
    source_apk="$(find_apk "$abi")" || die "missing release APK for abi '$abi' in $APP_BUILD_DIR"
    # The name has to carry the signing state, because a tester flashing the
    # wrong one and wondering why installs fail is a bad use of an evening.
    if [[ "$(basename "$source_apk")" == *-unsigned.apk ]]; then
        target="$DIST_DIR/VoidFit-${TAG}-${abi}-unsigned.apk"
    else
        target="$DIST_DIR/VoidFit-${TAG}-${abi}.apk"
        SIGNING_STATE="signed"
    fi
    cp -f "$source_apk" "$target"
    COLLECTED+=("$target")
done

info "signing state: $SIGNING_STATE"

# ------------------------------------------------------------- checksum file

step "Generating SHA256SUMS.txt"
# Run from dist/ so the paths inside the file are bare filenames: a checksum file
# full of absolute paths is useless to anyone who downloads the release.
(
    cd "$DIST_DIR"
    # `sha256sum *.apk` would include a stale APK from an earlier version; name
    # the files explicitly so the manifest matches exactly what this run built.
    for apk in "${COLLECTED[@]}"; do
        sha256sum "$(basename "$apk")"
    done > SHA256SUMS.txt
)
info "$(wc -l < "$DIST_DIR/SHA256SUMS.txt" | tr -d ' ') checksums written"

# ------------------------------------------------------------ signatures

step "Signature verification"

find_apksigner() {
    if command -v apksigner >/dev/null 2>&1; then
        command -v apksigner
        return 0
    fi
    # Fall back to the SDK's build-tools, newest last.
    local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    [ -n "$sdk" ] || return 1
    local found
    found="$(find "$sdk/build-tools" -name apksigner -type f 2>/dev/null | sort -V | tail -n1)"
    [ -n "$found" ] && { printf '%s\n' "$found"; return 0; }
    return 1
}

APKSIGNER="$(find_apksigner || true)"
if [ -n "$APKSIGNER" ]; then
    info "using $APKSIGNER"
    for apk in "${COLLECTED[@]}"; do
        name="$(basename "$apk")"
        if out="$("$APKSIGNER" verify --print-certs "$apk" 2>&1)"; then
            signer="$(printf '%s\n' "$out" | sed -n 's/^Signer #1 certificate DN: //p' | head -n1)"
            info "${GREEN}verified${RESET} $name${signer:+  ($signer)}"
        else
            # Expected on the unsigned path: an unsigned APK cannot verify.
            if [[ "$name" == *-unsigned.apk ]]; then
                info "${DIM}unsigned${RESET} $name (no signature to verify)"
            else
                warn "$name failed signature verification"
                printf '%s\n' "$out" | sed 's/^/        /'
            fi
        fi
    done
else
    warn "apksigner not found on PATH or in \$ANDROID_HOME/build-tools — skipping"
fi

# ------------------------------------------------------------------ summary

step "Artefacts"

printf '    %-52s %10s\n' "FILE" "SIZE"
printf '    %s\n' "$(printf '%.0s-' {1..64})"
total_bytes=0
for apk in "${COLLECTED[@]}"; do
    bytes="$(byte_size "$apk")"
    total_bytes=$((total_bytes + bytes))
    printf '    %-52s %7s MB\n' "$(basename "$apk")" "$(to_mb "$bytes")"
done
printf '    %-52s %7s MB\n' "TOTAL" "$(to_mb "$total_bytes")"

step "Next step (not run automatically)"
cat <<EOF

    # Install on a connected device first, then publish:
    adb install -r dist/$(basename "${COLLECTED[0]}")

    gh release create ${TAG} \\
        dist/VoidFit-${TAG}-*.apk \\
        dist/SHA256SUMS.txt \\
        --title "VoidFit ${TAG}" \\
        --notes "See the commit history for what changed."

    # If the tag already exists, add the files to it:
    gh release upload ${TAG} dist/VoidFit-${TAG}-*.apk dist/SHA256SUMS.txt --clobber
EOF

printf '\n%s%s%s\n' "$GREEN" "Done." "$RESET"
