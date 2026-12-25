#!/bin/sh
# Tests the scripts in app/src/main/assets in Chromium, on a copy of the site's structure.
# Needs Node and once: npm install playwright && npx playwright install chromium
cd "$(dirname "$0")" || exit 1
node server.js & server=$!
trap 'kill $server' EXIT
sleep 1
kill -0 $server 2>/dev/null || { echo "The test server did not start. Is port 8099 or 8098 in use?"; exit 1; }
failed=0
for test in fullscreen focus first-press pictures previews navigation; do
  echo "== $test"
  node $test.js > /tmp/che-tv-$test.log 2>&1 || failed=1
  if [ $test = navigation ]; then grep -c . /tmp/che-tv-$test.log; grep ERR /tmp/che-tv-$test.log && failed=1
  else grep FAIL /tmp/che-tv-$test.log; tail -1 /tmp/che-tv-$test.log; grep -q '^all passed' /tmp/che-tv-$test.log || failed=1; fi
done
[ $failed = 0 ] && echo "ALL PAGE TESTS PASSED" || echo "SOMETHING FAILED, see /tmp/che-tv-*.log"
exit $failed
