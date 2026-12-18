#!/usr/bin/env bash
# Compiles the production sources (JDK 25+ via scripts/common.sh) and runs the
# CLI demonstration: two-seat offering, four learners queued in FIFO order,
# duplicate enrollment and duplicate waitlist joins, FIFO promotion on drop,
# mid-queue cancellation, an ineligible request, eligibility lapses while
# queued (one promoting the next eligible learner, one leaving the seat
# vacant when nobody eligible remains), a vacant seat nobody may take,
# blank-ID rejection (contrasted with a padded ID that normalizes to the
# same learner), and re-enrolment both into the freed seat and into the
# waitlist when the offering is full again. Prints a snapshot after each
# state-changing step.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/common.sh
resolve_jdk25

BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "$BUILD_DIR"' EXIT

find src/main/java -name '*.java' > "$BUILD_DIR/sources.txt"
"$JAVAC" --release 25 -Xlint:all -Werror -d "$BUILD_DIR/classes" @"$BUILD_DIR/sources.txt"

"$JAVA" -cp "$BUILD_DIR/classes" registration.RegistrationCli demo
