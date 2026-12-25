#!/bin/bash
# Rebuilds the web app against the mock database and restarts it on port 3100.
SP=/tmp/claude-0/s/214586828787/scratchpad
[ -f $SP/next.pid ] && kill $(cat $SP/next.pid) 2>/dev/null; pkill -f "next-server" -P $(cat $SP/next.pid 2>/dev/null) 2>/dev/null
for p in $(pgrep -f "next-server|next start -p 3100"); do kill $p 2>/dev/null; done
sleep 1
cd /home/user/veila.z/web
export NEXT_PUBLIC_SUPABASE_URL=http://127.0.0.1:54321 SUPABASE_URL=http://127.0.0.1:54321 SUPABASE_SECRET_KEY=sb_secret_test PUSH_TEST_SINK=http://127.0.0.1:54321/__push/
[ "$1" != "nobuild" ] && { npm run build > $SP/build.log 2>&1 || { tail -20 $SP/build.log; exit 1; }; }
pgrep -f mocksb.js >/dev/null || (cd $SP && MOCK_LAG=${MOCK_LAG:-0} nohup node mocksb.js > mock.log 2>&1 &)
nohup npx next start -p 3100 > $SP/next.log 2>&1 &
echo $! > $SP/next.pid
sleep 5; curl -s localhost:3100/api/health; echo
