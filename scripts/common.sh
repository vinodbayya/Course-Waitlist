# Shared JDK 25+ resolution and dependency pinning for the project scripts.
# Source this file; do not execute it directly.
#
# Resolution order:
#   1. $JAVA_HOME when its javac is 25 or newer (Linux reviewers / CI)
#   2. macOS /usr/libexec/java_home -v 25
#   3. javac on PATH when it is 25 or newer
#
# On success sets: JAVAC, JAVA (absolute paths derived from the *same* JDK, so
# compilation and execution can never pair two different JDKs). Otherwise prints
# an error and returns non-zero.

# Applies the major-version extraction to a javac -version first line on stdin.
# The prefix class [^0-9]* cannot contain digits, so the FIRST digit run of the
# version token is captured: "javac 25.0.5.1" -> 25, "javac 17.0.9" -> 17,
# "javac 1.8.0_411" -> 1 (rejected as pre-25).
_java_major_from_version_line() {
  sed -E 's/^[^0-9]*([0-9]+).*/\1/'
}

_java_major() {
  # $1 = path to javac; prints the major version (e.g. "25")
  "$1" -version 2>&1 | head -1 | _java_major_from_version_line
}

# Parser smoke test: a regression here would silently reject every JDK (or
# false-accept JDK 8) on the JAVA_HOME/PATH branches, which the macOS
# java_home branch never exercises. Fail fast with a clear message instead.
_assert_java_major_parser() {
  local sample expected actual
  while read -r expected sample; do
    actual="$(printf '%s\n' "$sample" | _java_major_from_version_line)"
    if [[ "$actual" != "$expected" ]]; then
      echo "ERROR: version parser broken: '$sample' -> '$actual' (expected $expected)" >&2
      return 1
    fi
  done <<'EOF'
25 javac 25.0.5.1
17 javac 17.0.9
1 javac 1.8.0_411
25 javac 25
EOF
}

# Sets JAVA alongside JAVAC so both always come from one JDK.
_set_java_from_javac() {
  local java_bin
  java_bin="$(dirname "$1")/java"
  if [[ ! -x "$java_bin" ]]; then
    echo "ERROR: no java next to javac at $1" >&2
    return 1
  fi
  JAVA="$java_bin"
}

resolve_jdk25() {
  local candidate major

  _assert_java_major_parser || return 1

  if [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/javac" ]]; then
    major="$(_java_major "${JAVA_HOME}/bin/javac")"
    if [[ "$major" =~ ^[0-9]+$ ]] && (( major >= 25 )); then
      JAVAC="${JAVA_HOME}/bin/javac"
      _set_java_from_javac "$JAVAC" || return 1
      echo "Using JDK from JAVA_HOME: $JAVA_HOME (javac $major)" >&2
      return 0
    fi
    echo "note: JAVA_HOME javac is $major (need 25+); trying other methods" >&2
  fi

  if [[ -x /usr/libexec/java_home ]]; then
    candidate="$(/usr/libexec/java_home -v 25 2>/dev/null || true)"
    if [[ -n "$candidate" && -x "$candidate/bin/javac" ]]; then
      JAVAC="$candidate/bin/javac"
      _set_java_from_javac "$JAVAC" || return 1
      echo "Using JDK from java_home: $candidate" >&2
      return 0
    fi
  fi

  if command -v javac >/dev/null 2>&1; then
    candidate="$(command -v javac)"
    major="$(_java_major "$candidate")"
    if [[ "$major" =~ ^[0-9]+$ ]] && (( major >= 25 )); then
      JAVAC="$candidate"
      _set_java_from_javac "$JAVAC" || return 1
      echo "Using JDK from PATH: $candidate (javac $major)" >&2
      return 0
    fi
  fi

  echo "ERROR: no JDK 25+ found. Install JDK 25 or set JAVA_HOME to one." >&2
  return 1
}

# --- Pinned test dependency -------------------------------------------------

JUNIT_VERSION="6.1.3"
JUNIT_SHA256="e62b96ac475dbcde8599ea905d088f65d90778f86e259b856a49fa5c4ea256ec"

sha256_of() {
  if command -v shasum >/dev/null 2>&1; then shasum -a 256 "$1" | awk '{print $1}'
  else sha256sum "$1" | awk '{print $1}'; fi
}

# Downloads url to dest through a temporary file and moves it into place only
# after the transfer succeeds, so a failed or interrupted download can never
# leave a partial jar in lib/ that poisons every later run until manually
# deleted. Exits non-zero if the download fails (the partial file is removed).
download_atomic() { # url dest
  local tmp
  tmp="$(mktemp "$2.part.XXXXXX")"
  if ! curl -fsSL -o "$tmp" "$1"; then
    rm -f "$tmp"
    echo "ERROR: download failed: $1 (partial file removed)" >&2
    exit 1
  fi
  mv "$tmp" "$2"
}

# Ensures the pinned JUnit jar exists in lib/ and verifies its SHA-256.
# Sets JUNIT_JAR on success; exits non-zero on checksum mismatch.
ensure_junit_jar() {
  local url actual
  JUNIT_JAR="lib/junit-platform-console-standalone-${JUNIT_VERSION}.jar"
  url="https://repo.maven.apache.org/maven2/org/junit/platform/junit-platform-console-standalone/${JUNIT_VERSION}/junit-platform-console-standalone-${JUNIT_VERSION}.jar"

  if [[ ! -f "$JUNIT_JAR" ]]; then
    echo "Downloading JUnit Platform Console Standalone ${JUNIT_VERSION}..."
    mkdir -p lib
    download_atomic "$url" "$JUNIT_JAR"
  fi

  actual="$(sha256_of "$JUNIT_JAR")"
  if [[ "$actual" != "$JUNIT_SHA256" ]]; then
    echo "ERROR: checksum mismatch for $JUNIT_JAR" >&2
    echo "  expected: $JUNIT_SHA256" >&2
    echo "  actual:   $actual" >&2
    exit 1
  fi
  echo "Checksum OK: $JUNIT_JAR"
}
