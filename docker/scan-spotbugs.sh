#!/bin/sh
# Runs inside the scanner sandbox: compiles the case like build-app.sh does, then runs SpotBugs on the classes.
set -u
mkdir -p /tmp/build && cp -r /work/. /tmp/build/ && cp -r /src/. /tmp/build/src/main/java/ || exit 1
cd /tmp/build || exit 1
if ! mvn -B -q -o -Daether.syncContext.named.factory=noop compile > /tmp/compile.log 2>&1; then
    cat /tmp/compile.log
    exit 10
fi
# Only security and correctness bugs (style, bad-practice and performance warnings would swamp the report).
cat > /tmp/include.xml <<'XML'
<FindBugsFilter>
  <Match><Bug category="SECURITY,CORRECTNESS,MT_CORRECTNESS,MALICIOUS_CODE"/></Match>
</FindBugsFilter>
XML
java -Xmx1g -cp '/opt/spotbugs/lib/*' edu.umd.cs.findbugs.FindBugs2 -quiet -effort:max -low \
    -pluginList /opt/spotbugs/plugins/findsecbugs-plugin-1.14.0.jar \
    -auxclasspath "$(cat /home/builder/classpath.txt)" \
    -include /tmp/include.xml -xml:withMessages -output /tmp/spotbugs.xml target/classes
status=$?
echo "@@LOOKSFINE-SCAN-BEGIN@@"
cat /tmp/spotbugs.xml
echo
echo "@@LOOKSFINE-SCAN-END@@"
exit $status
