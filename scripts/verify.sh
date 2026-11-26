#!/usr/bin/env bash
# Checks every change against the project rules (.claude/rules/), then builds
# and runs unit tests. Used by people and by every /feature-pipeline tier.
#
# Usage:
#   scripts/verify.sh           rule checks + build + unit tests
#   scripts/verify.sh --rules   rule checks only (fast, no Gradle)
#
# A line that is a deliberate exception can end with a comment:
#   // verify:allow <reason>
# and is then skipped by the rule checks.

set -uo pipefail
cd "$(dirname "$0")/.."

SRC=app/src/main/java/com/klearly/app
RES=app/src/main
failures=0

if [ -t 1 ]; then
  red()   { printf '\033[31m%s\033[0m\n' "$*"; }
  green() { printf '\033[32m%s\033[0m\n' "$*"; }
else
  red()   { printf '%s\n' "$*"; }
  green() { printf '%s\n' "$*"; }
fi

# check <rule file> <description> <extended regex> <dir> [file regex to skip]
check() {
  local rule=$1 desc=$2 pattern=$3 dir=$4 skip=${5:-}
  [ -d "$dir" ] || return 0
  local hits
  hits=$(grep -rnE "$pattern" "$dir" 2>/dev/null | grep -v 'verify:allow' || true)
  if [ -n "$skip" ] && [ -n "$hits" ]; then
    hits=$(printf '%s\n' "$hits" | grep -vE "$skip" || true)
  fi
  if [ -n "$hits" ]; then
    red "✗ [$rule] $desc"
    printf '%s\n' "$hits" | sed 's/^/    /'
    failures=$((failures + 1))
  fi
}

echo "== Rule checks"

# localized-strings.md
check localized-strings "Hardcoded user-visible text in Kotlin" \
  '(Text|contentDescription|label|placeholder|title|text|message)\s*[=(]\s*\(?\s*"[^"]*[A-Za-z][^"]*"' \
  app/src/main/java
check localized-strings "Hardcoded user-visible text in XML" \
  'android:(label|text|hint|contentDescription|title)="[^@]' \
  "$RES"

# architecture.md
check architecture "Banned import in domain" \
  '^import (android|androidx|okhttp3|retrofit2|io\.ktor|kotlinx\.serialization|org\.koin|dagger|com\.klearly\.app\.(data|presentation))\.' \
  "$SRC/domain"
check architecture "Banned import in data" \
  '^import (androidx\.compose|org\.koin|com\.klearly\.app\.presentation)\.' \
  "$SRC/data"
check architecture "Banned import in presentation" \
  '^import (okhttp3|retrofit2|io\.ktor|kotlinx\.serialization|androidx\.room|com\.klearly\.app\.data)\.' \
  "$SRC/presentation"
vm_koin=$(grep -rnE '^import org\.koin\.' "$SRC/presentation" 2>/dev/null | grep -E '^[^:]*ViewModel\.kt:' | grep -v 'verify:allow' || true)
if [ -n "$vm_koin" ]; then
  red "✗ [architecture] Koin imported in a ViewModel"
  printf '%s\n' "$vm_koin" | sed 's/^/    /'
  failures=$((failures + 1))
fi
stray=$(find "$SRC" -maxdepth 1 -name '*.kt' ! -name 'MainActivity.kt' ! -name 'KlearlyApplication.kt')
if [ -n "$stray" ]; then
  red "✗ [architecture] Files directly in com.klearly.app (only MainActivity/KlearlyApplication allowed)"
  printf '%s\n' "$stray" | sed 's/^/    /'
  failures=$((failures + 1))
fi
outside=$(find "$SRC" -mindepth 1 -maxdepth 1 -type d ! -name domain ! -name data ! -name presentation ! -name di)
if [ -n "$outside" ]; then
  red "✗ [architecture] Package outside domain/data/presentation/di"
  printf '%s\n' "$outside" | sed 's/^/    /'
  failures=$((failures + 1))
fi

# error-handling.md
check error-handling "runCatching / catch Throwable / GlobalScope / withTimeout" \
  'runCatching|catch \(e: Throwable|GlobalScope|withTimeout' \
  app/src/main/java
check error-handling "Error handling inside presentation" \
  'try \{|\.catch \{|CoroutineExceptionHandler' \
  "$SRC/presentation"
check error-handling "catch outside SafeApiCall.kt in data" \
  'catch \(' \
  "$SRC/data" '^[^:]*SafeApiCall\.kt:'

if [ "$failures" -eq 0 ]; then
  green "✓ All rule checks passed"
fi

if [ "${1:-}" != "--rules" ]; then
  echo "== Build and unit tests"
  if ./gradlew :app:assembleDebug :app:testDebugUnitTest --console=plain -q; then
    green "✓ Build and unit tests passed"
  else
    red "✗ Build or unit tests failed"
    failures=$((failures + 1))
  fi
fi

echo
if [ "$failures" -gt 0 ]; then
  red "verify: $failures check(s) failed"
  exit 1
fi
green "verify: all checks passed"
