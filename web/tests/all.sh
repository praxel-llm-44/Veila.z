#!/bin/bash
SP=/tmp/claude-0/s/214586828787/scratchpad; cd $SP
{ node apitest.js | tail -1; node apitest2.js | tail -1; node apitest3.js | tail -1; node apitest4.js | tail -1
  node family.js 250 12 31337 | tail -4
  node uitest3.js | tail -1; node uitest4.js | tail -3; node family-ui.js | grep -E "✘|family ui" | tail -8
  cd /home/user/veila.z/android && VEILA_LIVE=http://localhost:3100 ./gradlew -q testDebugUnitTest --offline 2>&1 | grep -E "^e:|FAILED" | head -5; python3 $SP/count.py
} > $SP/all.log 2>&1
echo DONE >> $SP/all.log
