#!/usr/bin/env bash
# Compiles the production sources and the JUnit suite with the project JDK
# (25+), then runs the JUnit tests using the pinned JUnit Platform Console
# Standalone jar.
#
# - Resolves the JDK via scripts/common.sh (JAVA_HOME, then macOS java_home,
#   then PATH) so Linux reviewers are not locked to macOS tooling.
# - Downloads the jar from Maven Central if missing (pinned version).
# - Verifies the jar against a pinned SHA-256 checksum before use.
# - Exits non-zero if compilation or any test fails.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/common.sh
resolve_jdk25

JUNIT_VERSION="6.1.3"
JUNIT_SHA256="e62b96ac475dbcde8599ea905d088f65d90778f86e259b856a49fa5c4ea256ec"
JUNIT_JAR="lib/junit-platform-console-standalone-${JUNIT_VERSION}.jar"
JUNIT_URL="https://repo.maven.apache.org/maven2/org/junit/platform/junit-platform-console-standalone/${JUNIT_VERSION}/junit-platform-console-standalone-${JUNIT_VERSION}.jar"

# 1. Ensure the pinned jar exists.
if [[ ! -f "$JUNIT_JAR" ]]; then
  echo "Downloading JUnit Platform Console Standalone ${JUNIT_VERSION}..."
  mkdir -p lib
  curl -fsSL -o "$JUNIT_JAR" "$JUNIT_URL"
fi

# 2. Verify checksum (fail hard on mismatch or missing tool).
if command -v shasum >/dev/null 2>&1; then
  actual_sha256="$(shasum -a 256 "$JUNIT_JAR" | awk '{print $1}')"
else
  actual_sha256="$(sha256sum "$JUNIT_JAR" | awk '{print $1}')"
fi
if [[ "$actual_sha256" != "$JUNIT_SHA256" ]]; then
  echo "ERROR: checksum mismatch for $JUNIT_JAR" >&2
  echo "  expected: $JUNIT_SHA256" >&2
  echo "  actual:   $actual_sha256" >&2
  exit 1
fi
echo "Checksum OK: $JUNIT_JAR"

# 3. Compile main + test sources into a temporary build directory.
BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "$BUILD_DIR"' EXIT

echo "Compiling main sources with $("$JAVAC" -version 2>&1)..."
find src/main/java -name '*.java' > "$BUILD_DIR/main-sources.txt"
"$JAVAC" --release 25 -Xlint:all -Werror -d "$BUILD_DIR/classes" @"$BUILD_DIR/main-sources.txt"

echo "Compiling test sources..."
find src/test/java -name '*.java' > "$BUILD_DIR/test-sources.txt"
"$JAVAC" --release 25 -Xlint:all -cp "$BUILD_DIR/classes:$JUNIT_JAR" \
  -d "$BUILD_DIR/test-classes" @"$BUILD_DIR/test-sources.txt"

# 4. Execute the JUnit suite (scan both test class dirs).
echo "Running JUnit suite..."
"$JAVA" -jar "$JUNIT_JAR" execute \
  --class-path "$BUILD_DIR/classes:$BUILD_DIR/test-classes" \
  --scan-class-path \
  --fail-if-no-tests
