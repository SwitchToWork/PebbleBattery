#!/bin/bash
# Parser-level check for any .kt file in the app (no Compose or Android jars on the classpath, so only syntax and declaration errors are meaningful).
# usage: tools/syn.sh File1.kt File2.kt ...      (names relative to app/src/main/java/com/pebble/battery)
ROOT=$(cd "$(dirname "$0")/.." && pwd)
D=$ROOT/app/src/main/java/com/pebble/battery
OUT=$(mktemp -d)
for f in "$@"; do
  if [ -x /home/claude/tools-kt/kc.sh ]; then C="bash /home/claude/tools-kt/kc.sh $OUT"; else C="kotlinc -nowarn -d $OUT"; fi   # the first is the compiler bundled in Gradle, used where no kotlinc is installed
  r=$($C $D/$f 2>&1 | grep "error:" | grep -E "Expecting|Unexpected|Unclosed|Missing|Illegal|Unterminated|Redeclaration|Conflicting|Syntax|Modifier .* is not applicable|Only one|Duplicate|already")
  if [ -z "$r" ]; then echo "syntax ok  $f"; else echo "SYNTAX  $f"; echo "$r"; fi
done
