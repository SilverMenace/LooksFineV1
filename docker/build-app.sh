#!/bin/sh
# Builds one sample app (APP, set by its build image) inside the sandbox. The root filesystem is read-only: the submitted sources
# arrive read-only in /src, the build happens in /tmp (tmpfs), and the jar is handed out through /out.
# Exit 10 = doesn't compile. Offline: every dependency is already in the image.
set -u
mkdir -p /tmp/build && cp -r /work/. /tmp/build/ && cp -r /src/. /tmp/build/src/main/java/ || exit 1
cd /tmp/build || exit 1
MVN="mvn -B -o -Daether.syncContext.named.factory=noop -Dsurefire.trimStackTrace=false"
if ! $MVN -q compile > /tmp/compile.log 2>&1; then
    cat /tmp/compile.log
    exit 10
fi
if [ "${INCLUDE_SLOW_TESTS:-0}" = "1" ]; then
    $MVN package -DexcludedGroups=
else
    $MVN package
fi
status=$?
if [ $status -eq 0 ]; then
    cp "target/$APP.jar" /out/app.jar || exit 1
fi
exit $status
