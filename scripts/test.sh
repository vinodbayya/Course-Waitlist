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

# 1. Ensure the pinned jar exists and verifies (shared with coverage.sh).
ensure_junit_jar

# 2. Compile main + test sources into a temporary build directory.
BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "$BUILD_DIR"' EXIT

echo "Compiling main sources with $("$JAVAC" -version 2>&1)..."
find src/main/java -name '*.java' > "$BUILD_DIR/main-sources.txt"
"$JAVAC" --release 25 -Xlint:all -Werror -d "$BUILD_DIR/classes" @"$BUILD_DIR/main-sources.txt"

echo "Compiling test sources..."
find src/test/java -name '*.java' > "$BUILD_DIR/test-sources.txt"
"$JAVAC" --release 25 -Xlint:all -Werror -cp "$BUILD_DIR/classes:$JUNIT_JAR" \
  -d "$BUILD_DIR/test-classes" @"$BUILD_DIR/test-sources.txt"

# 3. Execute the JUnit suite (scan both test class dirs).
echo "Running JUnit suite..."
"$JAVA" -jar "$JUNIT_JAR" execute \
  --class-path "$BUILD_DIR/classes:$BUILD_DIR/test-classes" \
  --scan-class-path \
  --fail-if-no-tests
