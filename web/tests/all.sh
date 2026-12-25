#!/bin/bash
SP=/tmp/claude-0/s/214586828787/scratchpad; cd $SP
{ for t in apitest apitest2 apitest3 apitest4; do echo "== $t"; node $t.js | grep -E "✘|checks|PASSED" | head -12; done
  echo "== v9api"; node v9api.js 200 | tail -6
  echo "== family"; node family.js 150 12 4711 | tail -6
  echo "== uitest3"; node uitest3.js | grep -E "✘|ui round" | head -8
  echo "== uitest4"; node uitest4.js | grep -E "✘|ui round" | head -8
  echo "== family-ui"; node family-ui.js | grep -E "✘|family ui" | head -8
  echo "== longui"; node longui.js | grep -E "✘|long names" | head -8
  echo "== android"; cd /home/user/veila.z/android && VEILA_LIVE=http://localhost:3100 ./gradlew -q testDebugUnitTest assembleDebug --offline 2>&1 | grep -E "^e:|FAILED" | head -5; python3 $SP/count.py
} > $SP/all.log 2>&1
echo DONE >> $SP/all.log
