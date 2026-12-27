# Builds the LooksFine tools, then two images from them:
#   --target checker : runs the functional suite and the attacks inside a run's private network
#   --target cli     : the looksfine command line (the judge), the only part that talks to Docker
FROM maven:3.10.3-eclipse-temurin-25 AS tools-build
WORKDIR /src
COPY pom.xml .
COPY habits/pom.xml habits/
COPY checker/pom.xml checker/
COPY judge/pom.xml judge/
COPY platform/pom.xml platform/
RUN mvn -B -q -pl habits,checker,judge -am dependency:go-offline -DexcludeArtifactIds=habits || true
COPY habits habits
COPY checker checker
COPY judge judge
# The benchmark's and the clinic's tests read the sample apps' sources.
COPY targets/payments/src/main/java targets/payments/src/main/java
COPY targets/clinic/src/main/java targets/clinic/src/main/java
RUN mvn -B -q -pl habits,checker,judge -am package

FROM eclipse-temurin:25-jre AS checker
RUN groupadd -g 10001 checker && useradd -u 10001 -g 10001 -M -s /usr/sbin/nologin checker
COPY --from=tools-build /src/checker/target/checker.jar /opt/looksfine/checker.jar
USER checker
ENTRYPOINT ["java", "-jar", "/opt/looksfine/checker.jar"]

FROM eclipse-temurin:25-jre AS cli
COPY --from=docker:29-cli /usr/local/bin/docker /usr/local/bin/docker
COPY --from=tools-build /src/judge/target/judge.jar /opt/looksfine/judge.jar
COPY targets/payments /opt/looksfine/target/payments
COPY targets/clinic /opt/looksfine/target/clinic
ENTRYPOINT ["java", "-jar", "/opt/looksfine/judge.jar"]
