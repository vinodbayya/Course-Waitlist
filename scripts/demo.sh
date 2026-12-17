#!/usr/bin/env bash
# Compiles the production sources (JDK 25+ via scripts/common.sh) and runs the
# CLI demonstration: two-seat offering, enroll two learners, queue a third and
# fourth, drop one enrolled learner, observe FIFO promotion, then exercise
# duplicate and cancellation paths.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/common.sh
resolve_jdk25

BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "$BUILD_DIR"' EXIT

find src/main/java -name '*.java' > "$BUILD_DIR/sources.txt"
"$JAVAC" --release 25 -Xlint:all -Werror -d "$BUILD_DIR/classes" @"$BUILD_DIR/sources.txt"

"$JAVA" -cp "$BUILD_DIR/classes" registration.RegistrationCli demo
