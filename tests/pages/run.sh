#!/bin/sh
# Tests the scripts in app/src/main/assets in Chromium, on a copy of the site's structure.
# All, or only the ones named: tests/pages/run.sh focus pictures
# Needs Node and once: npm install playwright && npx playwright install chromium
cd "$(dirname "$0")" || exit 1
node server.js & server=$!
trap 'kill $server' EXIT
sleep 1
kill -0 $server 2>/dev/null || { echo "The test server did not start. Is port 8099 or 8098 in use?"; exit 1; }
# The tests wait for fixed times, which can be too short on a slow computer. A real error fails every time.
passes() {
  node $1.js > /tmp/che-tv-$1.log 2>&1 || return 1
  if [ $1 = navigation ]; then ! grep ERR /tmp/che-tv-$1.log; else grep -q '^all passed' /tmp/che-tv-$1.log; fi
}
failed=0
for test in ${*:-fullscreen ending alone ahead focus first-press pictures previews stream offline navigation}; do
  if passes $test; then echo "== $test: passed"
  elif grep -E 'FAIL|ERR|Error' /tmp/che-tv-$test.log; echo "== $test: failed, once more"; passes $test; then echo "== $test: passed the second time"
  elif grep -E 'FAIL|ERR|Error' /tmp/che-tv-$test.log; passes $test; then echo "== $test: passed the third time"
  else grep -E 'FAIL|ERR|Error' /tmp/che-tv-$test.log; echo "== $test: FAILED three times"; failed=1; fi
done
[ $failed = 0 ] && echo "ALL PAGE TESTS PASSED" || echo "SOMETHING FAILED, see /tmp/che-tv-*.log"
exit $failed
