# SpotBugs with Find Security Bugs, for the benchmark. Built on the build sandbox image, which already has the
# payments app's dependencies, so compiling the case needs no network.
FROM looksfine/payments-build:local
USER root
COPY docker/spotbugs/pom.xml /opt/spotbugs/pom.xml
RUN cd /opt/spotbugs && mvn -B -q dependency:copy-dependencies -DoutputDirectory=/opt/spotbugs/lib -Dmaven.repo.local=/tmp/m2 \
    && mkdir /opt/spotbugs/plugins && mv /opt/spotbugs/lib/findsecbugs-plugin-*.jar /opt/spotbugs/plugins/ && rm -rf /tmp/m2
COPY docker/scan-spotbugs.sh /usr/local/bin/scan
RUN chmod 755 /usr/local/bin/scan
USER builder
RUN cd /work && mvn -B -q -o dependency:build-classpath -Dmdep.outputFile=/home/builder/classpath.txt
CMD ["/usr/local/bin/scan"]
