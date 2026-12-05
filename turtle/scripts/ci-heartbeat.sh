#!/usr/bin/env bash
# One line every few minutes while a long, silent CI step runs: the Kotlin/Native release link
# prints nothing for hours, and a run that ends at its time limit otherwise leaves no trace of how
# far it got or what held it. Each line says how many library caches exist and the newest one,
# memory pressure and swap, the Java processes' memory and CPU, and where the compiler is.
# Every sixth line is also a notice on the run, which can be read while the job is still going
# (a job's log cannot); GitHub shows ten notices a step, enough for five hours.
# Start it in the background (`bash turtle/scripts/ci-heartbeat.sh &`); it never fails the step.
# macOS only (sysctl vm.swapusage, memory_pressure).
set -u
interval="${1:-300}"
started=$SECONDS
while sleep "$interval"; do
  minutes=$(( (SECONDS - started) / 60 ))
  caches="$(find "$HOME/.konan" -type d -name '*-cache' 2>/dev/null)"
  count="$(printf '%s\n' "$caches" | grep -c . || true)"
  newest="$(printf '%s\n' "$caches" | grep . | xargs ls -dt 2>/dev/null | head -n 1 | xargs -n 1 basename 2>/dev/null || true)"
  free="$(memory_pressure 2>/dev/null | awk -F': ' '/free percentage/ { print $2 }' || true)"
  swap="$(sysctl -n vm.swapusage 2>/dev/null | awk '{ print $6 }' || true)"
  java="$(ps -axo rss=,pcpu=,comm= | awk '$3 ~ /java$/ { rss += $1; cpu += $2 } END { printf "%.1f GB, %d%% CPU", rss / 1048576, cpu }')"
  phase=""
  for pid in $(pgrep -f 'GradleDaemon|GradleWorkerMain|gradle-launcher' 2>/dev/null); do
    phase="$("${JAVA_HOME:-/usr}/bin/jcmd" "$pid" Thread.print 2>/dev/null \
      | grep -o 'backend\.konan\.[A-Za-z.]*' | awk '!seen[$0]++' | head -n 3 | tr '\n' ' ' || true)"
    [[ -n "$phase" ]] && break
  done
  line="heartbeat ${minutes}m: ${count} library caches (newest ${newest:-none}); memory free ${free:-?}, swap used ${swap:-?}; java ${java}; compiler in ${phase:-?}"
  echo "$line"
  beats=$(( ${beats:-0} + 1 ))
  if (( beats % 6 == 0 )); then echo "::notice title=iOS app build::${line}"; fi
done
