#!/bin/sh
set -eu
cd "$(dirname "$0")"
out=$(mktemp -d)
echo "$out"
sed "s/loops\">1</loops\">${LOOPS:-25}</" flow.jmx > "$out/run.jmx"
jmeter -n -t "$out/run.jmx" -Jport="${WEB_PORT:-8080}" -Jplayers="${PLAYERS:-4}" \
  -Jmethod="${METHOD:-GET}" -Jpath="${API_PATH:-skin-campaigns}" -Jprefix="${SESSION_PREFIX:-player-}" \
  -l "$out/results.jtl" -j "$out/jmeter.log" -e -o "$out/report"
