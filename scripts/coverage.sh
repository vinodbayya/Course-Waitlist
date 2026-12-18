#!/usr/bin/env bash
# Measures line/branch coverage of the production sources with JaCoCo while
# running the JUnit suite. Pinned JaCoCo jars are downloaded from Maven
# Central if missing and verified against pinned SHA-256 checksums.
#
# Outputs:
#   coverage/report.html   browsable report
#   coverage/report.csv    raw per-class data
#   stdout                per-class + total coverage summary
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/common.sh
resolve_jdk25

JACOCO_VERSION="0.8.16"
AGENT_JAR="lib/jacocoagent-${JACOCO_VERSION}.jar"
CLI_JAR="lib/jacococli-${JACOCO_VERSION}.jar"
AGENT_SHA256="37ae2f374ad77e85c59c6e5b46565226c3ac3cb460ac19de0bcb844ac2f43e33"
CLI_SHA256="1f2a806225623fbd9f53d1ee0e42a6975323de0adebe01c12fc464ed147d756a"
AGENT_URL="https://repo.maven.apache.org/maven2/org/jacoco/org.jacoco.agent/${JACOCO_VERSION}/org.jacoco.agent-${JACOCO_VERSION}-runtime.jar"
CLI_URL="https://repo.maven.apache.org/maven2/org/jacoco/org.jacoco.cli/${JACOCO_VERSION}/org.jacoco.cli-${JACOCO_VERSION}-nodeps.jar"

fetch() { # url dest expected_sha256
  if [[ ! -f "$2" ]]; then
    echo "Downloading $(basename "$2")..."
    mkdir -p lib
    download_atomic "$1" "$2"   # temp file + move: no partial jar on failure
  fi
  local actual
  actual="$(sha256_of "$2")"
  if [[ "$actual" != "$3" ]]; then
    echo "ERROR: checksum mismatch for $2" >&2
    echo "  expected: $3" >&2
    echo "  actual:   $actual" >&2
    exit 1
  fi
  echo "Checksum OK: $2"
}

fetch "$AGENT_URL" "$AGENT_JAR" "$AGENT_SHA256"
fetch "$CLI_URL" "$CLI_JAR" "$CLI_SHA256"

# Pinned JUnit jar: same download + checksum gate as scripts/test.sh.
ensure_junit_jar

BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "$BUILD_DIR"' EXIT
mkdir -p coverage

echo "Compiling with $("$JAVAC" -version 2>&1)..."
find src/main/java -name '*.java' > "$BUILD_DIR/main-sources.txt"
"$JAVAC" --release 25 -Xlint:all -Werror -d "$BUILD_DIR/classes" @"$BUILD_DIR/main-sources.txt"
find src/test/java -name '*.java' > "$BUILD_DIR/test-sources.txt"
"$JAVAC" --release 25 -Xlint:all -Werror \
  -cp "$BUILD_DIR/classes:$JUNIT_JAR" \
  -d "$BUILD_DIR/test-classes" @"$BUILD_DIR/test-sources.txt"

echo "Running JUnit suite under the JaCoCo agent..."
"$JAVA" -javaagent:"$AGENT_JAR"=destfile="$BUILD_DIR/jacoco.exec",output=file \
  -jar "$JUNIT_JAR" execute \
  --class-path "$BUILD_DIR/classes:$BUILD_DIR/test-classes" \
  --scan-class-path --fail-if-no-tests --disable-ansi-colors > "$BUILD_DIR/junit.out" 2>&1 \
  || { cat "$BUILD_DIR/junit.out"; exit 1; }
grep -E "tests (successful|failed)" "$BUILD_DIR/junit.out" || true

echo "Generating coverage report..."
"$JAVA" -jar "$CLI_JAR" report "$BUILD_DIR/jacoco.exec" \
  --classfiles "$BUILD_DIR/classes" \
  --sourcefiles src/main/java \
  --csv coverage/report.csv \
  --html coverage/report.html \
  >/dev/null

echo ""
echo "Coverage summary (JaCoCo ${JACOCO_VERSION}, line coverage):"
echo "CLASS                                INSTR    BRANCH   LINE"
awk -F, '
NR > 1 {
  # CSV columns: GROUP,PACKAGE,CLASS,INSTRUCTION_MISSED,INSTRUCTION_COVERED,
  # BRANCH_MISSED,BRANCH_COVERED,LINE_MISSED,LINE_COVERED,...
  im=$4+0; ic=$5+0; bm=$6+0; bc=$7+0; lm=$8+0; lc=$9+0;
  ti+=im+ic; tb+=bm+bc; tl+=lm+lc;
  tim+=im; tib+=bm; til+=lm;
  linePct = (lm+lc>0) ? 100*lc/(lm+lc) : 100;
  printf "%-36s %8.1f%% %8.1f%% %6.1f%%\n", $3, (im+ic>0)?100*ic/(im+ic):100, (bm+bc>0)?100*bc/(bm+bc):100, linePct;
}
END {
  printf "%-36s %8.1f%% %8.1f%% %6.1f%%\n", "TOTAL",
    (ti>0)?100*(ti-tim)/ti:100, (tb>0)?100*(tb-tib)/tb:100, (tl>0)?100*(tl-til)/tl:100;
}' coverage/report.csv
echo ""
echo "HTML report: coverage/report.html"
