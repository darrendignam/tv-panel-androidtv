#!/usr/bin/env bash
# Build the launcher or the panel inside Docker, so this computer needs nothing but Docker.
# Usage: tools/docker-build.sh <launcher | panel> [gradle task ...]
#   default tasks: testReleaseUnitTest lintRelease assembleRelease
# The image is built once from tools/docker/Dockerfile (cleanyourtv's). The Gradle volume keeps the debug signing key,
# so each APK installs over the last; the names are cleanyourtv's, so its builds and these share that key.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PROJECT="${1:?usage: tools/docker-build.sh <launcher | panel> [gradle task ...]}"
shift
TASKS=("$@")
[ ${#TASKS[@]} -gt 0 ] || TASKS=(testReleaseUnitTest lintRelease assembleRelease)
IMAGE="${IMAGE:-cleanyourtv-android-build}"
GRADLE_VOLUME="${GRADLE_VOLUME:-cleanyourtv-gradle}"
# x86-64 even on ARM: the AAPT2 the Android Gradle plugin downloads is published for x86-64 only.
PLATFORM=linux/amd64

PROJECT="${PROJECT%/}"
if [ ! -f "$ROOT/$PROJECT/settings.gradle" ] && [ ! -f "$ROOT/$PROJECT/settings.gradle.kts" ]; then
  echo "ERROR: $PROJECT is not a Gradle project here (launcher or panel)." >&2
  exit 1
fi
command -v docker >/dev/null || { echo "ERROR: docker is not installed or not on PATH." >&2; exit 1; }
if ! docker image inspect "$IMAGE" >/dev/null 2>&1; then
  echo "Building the $IMAGE image once (JDK 17, Android SDK 34; a few minutes)..."
  docker build --platform "$PLATFORM" -t "$IMAGE" "$ROOT/tools/docker"
fi

docker run --rm --platform "$PLATFORM" --user "$(id -u):$(id -g)" \
  -v "$ROOT:/work" -v "$GRADLE_VOLUME:/gradle" -w "/work/$PROJECT" \
  -e ANDROID_USER_HOME=/gradle/.android \
  "$IMAGE" sh ./gradlew --no-daemon --console=plain "${TASKS[@]}"

for apk in "$ROOT/$PROJECT"/app/build/outputs/apk/*/*.apk; do
  [ -f "$apk" ] && echo "APK: ${apk#"$ROOT"/} ($(wc -c < "$apk" | tr -d ' ') B)"
done
exit 0
