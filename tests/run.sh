#!/bin/bash
# Compiles every Core*.kt plus tests/*Test.kt with the Kotlin compiler bundled in Gradle (no Android needed) and runs each test main.
D=$(cd "$(dirname "$0")/.." && pwd); L=${GRADLE_LIB:-/opt/gradle-8.14.3/lib}; OUT=$(mktemp -d)
STD=$(ls $L/kotlin-stdlib-2*.jar 2>/dev/null | head -1)
SRC="$D/app/src/main/java/com/pebble/battery/Core*.kt $D/tests/*Test.kt"
if [ -x /home/claude/tools-kt/kc.sh ] && [ -n "$STD" ]; then
  bash /home/claude/tools-kt/kc.sh "$OUT" $SRC
  RUN() { java -cp "$OUT:$STD" "$@"; }
elif command -v kotlinc >/dev/null; then
  kotlinc $SRC -d "$OUT" 2>&1 | grep -v "^warning:" 
  RUN() { kotlin -cp "$OUT" "$@"; }
else echo "Need kotlinc on the PATH (or Gradle's bundled compiler)"; exit 2; fi
FAIL=0
for f in $D/tests/*Test.kt; do
  cls=$(basename "$f" .kt)Kt
  RUN com.pebble.battery.$cls 2>&1 | grep -v "Picked up" || true
  RUN com.pebble.battery.$cls >/dev/null 2>&1 || FAIL=1
done
[ $FAIL = 0 ] && echo "ALL TEST FILES PASSED" || { echo "SOME TESTS FAILED"; exit 1; }
