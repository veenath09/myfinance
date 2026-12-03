#!/usr/bin/env bash
# Build and verify a signed APK on your own machine, exactly as the release pipeline would.
# Use it to test a release before merging, or to install on your phone directly.
# It never publishes: releases only go live through main → live (see docs/RELEASING.md).
# Needs signing/keystore.properties + signing/release.jks (git-ignored).
#
#   scripts/release.sh     # tests + signed build + verify + checksum + notes into dist/
#
# Extra Gradle flags can be passed with GRADLE_ARGS="...".
set -euo pipefail
cd "$(dirname "$0")/.."

version=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
tag="v$version"
echo "==> MyFinance $tag"

[ -f signing/keystore.properties ] || { echo "Missing signing/keystore.properties (see docs/RELEASING.md)"; exit 1; }
grep -q "^## \[$version\]" CHANGELOG.md || { echo "Add a '## [$version] - $(date +%F)' section to CHANGELOG.md first"; exit 1; }
git rev-parse "$tag" >/dev/null 2>&1 && echo "Note: $tag is already released; bump versionName/versionCode for a new release."

./gradlew --no-daemon ${GRADLE_ARGS:-} testDebugUnitTest assembleRelease

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$(sed -n 's/^sdk.dir=//p' local.properties 2>/dev/null)}}"
bt=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
mkdir -p dist
apk="dist/myfinance-$tag.apk"
cp app/build/outputs/apk/release/app-release.apk "$apk"
"$bt/apksigner" verify --print-certs "$apk" | tee dist/signer.txt
(cd dist && sha256sum "$(basename "$apk")" > "$(basename "$apk").sha256")
awk -v v="$version" '$0 ~ "^## \\[" v "\\]" {f=1; next} /^## \[/ {f=0} f' CHANGELOG.md > dist/notes-$tag.md
cert=$(sed -n 's/.*certificate SHA-256 digest: //p' dist/signer.txt | head -1)
printf '\n---\n**Verify:** `sha256sum -c %s.sha256`. Signing certificate SHA-256: `%s`\n' "$(basename "$apk")" "$cert" >> dist/notes-$tag.md

echo "==> Built $apk"
cat "$apk.sha256"
echo "==> Not published. To release: merge the version bump into main, then main into live."
