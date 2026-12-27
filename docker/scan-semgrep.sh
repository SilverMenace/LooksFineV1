#!/bin/sh
# Runs inside the scanner sandbox: the sources are in /src (read-only), no network, only /tmp is writable.
export HOME=/tmp SEMGREP_SEND_METRICS=off SEMGREP_ENABLE_VERSION_CHECK=0
echo "rules: $(cat /rules/*.yml | sha256sum | cut -c1-12)"
semgrep scan --config /rules --metrics=off --disable-version-check --json --quiet --no-git-ignore \
    --output /tmp/semgrep.json /src
status=$?
echo "@@LOOKSFINE-SCAN-BEGIN@@"
cat /tmp/semgrep.json
echo
echo "@@LOOKSFINE-SCAN-END@@"
exit $status
