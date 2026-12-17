#!/usr/bin/env bash
# Zero-dependency acceptance runner: compiles the production sources and the
# dependency-free AcceptanceSelfTest with plain javac (JDK 25+ from
# scripts/common.sh), then executes it. No third-party test framework is
# required; exits non-zero on any failure.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/common.sh
resolve_jdk25

BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "$BUILD_DIR"' EXIT

echo "Compiling production sources and acceptance runner with $("$JAVAC" -version 2>&1)..."
find src/main/java -name '*.java' > "$BUILD_DIR/sources.txt"
echo "src/test/java/registration/AcceptanceSelfTest.java" >> "$BUILD_DIR/sources.txt"
"$JAVAC" --release 25 -Xlint:all -Werror -d "$BUILD_DIR/classes" @"$BUILD_DIR/sources.txt"

echo "Running acceptance checks..."
"$JAVA" -cp "$BUILD_DIR/classes" registration.AcceptanceSelfTest
