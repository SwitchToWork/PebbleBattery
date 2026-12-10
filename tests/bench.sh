#!/bin/bash
# Times the per-second derive step on a plain JVM (see tests/DeriveBench.kt). Numbers on a phone are several times slower.
D=$(cd "$(dirname "$0")/.." && pwd); L=${GRADLE_LIB:-/opt/gradle-8.14.3/lib}; OUT=$(mktemp -d); STD=$(ls $L/kotlin-stdlib-2*.jar | head -1)
bash /home/claude/tools-kt/kc.sh "$OUT" $D/app/src/main/java/com/pebble/battery/Core*.kt $D/tests/DeriveBench.kt; java -cp "$OUT:$STD" com.pebble.battery.DeriveBenchKt
