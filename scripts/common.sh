# Shared JDK 25+ resolution for the project scripts. Source this file; do not
# execute it directly.
#
# Resolution order:
#   1. $JAVA_HOME when its javac is 25 or newer (Linux reviewers / CI)
#   2. macOS /usr/libexec/java_home -v 25
#   3. javac/java on PATH when they are 25 or newer
#
# On success sets: JAVAC, JAVA (absolute paths). Otherwise prints an error and
# returns non-zero.

_java_major() {
  # $1 = path to javac; prints the major version (e.g. "25")
  "$1" -version 2>&1 | head -1 | sed -E 's/.*[^0-9]([0-9]+)(\.[0-9]+)*.*/\1/'
}

resolve_jdk25() {
  local candidate major

  if [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/javac" ]]; then
    major="$(_java_major "${JAVA_HOME}/bin/javac")"
    if [[ "$major" =~ ^[0-9]+$ ]] && (( major >= 25 )); then
      JAVAC="${JAVA_HOME}/bin/javac"
      JAVA="${JAVA_HOME}/bin/java"
      echo "Using JDK from JAVA_HOME: $JAVA_HOME (javac $major)" >&2
      return 0
    fi
    echo "note: JAVA_HOME javac is $major (need 25+); trying other methods" >&2
  fi

  if [[ -x /usr/libexec/java_home ]]; then
    candidate="$(/usr/libexec/java_home -v 25 2>/dev/null || true)"
    if [[ -n "$candidate" && -x "$candidate/bin/javac" ]]; then
      JAVAC="$candidate/bin/javac"
      JAVA="$candidate/bin/java"
      echo "Using JDK from java_home: $candidate" >&2
      return 0
    fi
  fi

  if command -v javac >/dev/null 2>&1; then
    candidate="$(command -v javac)"
    major="$(_java_major "$candidate")"
    if [[ "$major" =~ ^[0-9]+$ ]] && (( major >= 25 )); then
      JAVAC="$candidate"
      JAVA="$(command -v java)"
      echo "Using JDK from PATH: $candidate (javac $major)" >&2
      return 0
    fi
  fi

  echo "ERROR: no JDK 25+ found. Install JDK 25 or set JAVA_HOME to one." >&2
  return 1
}
