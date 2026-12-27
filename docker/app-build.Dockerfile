# The sandbox that compiles and tests submitted code for one sample app (build arg APP, a folder under
# targets/). Maven and every dependency are baked in, so building needs no internet. src/main/java is
# removed: the judge copies the submitted sources in. WARMUP_TEST is one unit test that needs no database.
FROM maven:3.10.3-eclipse-temurin-25
ARG APP=payments
ARG WARMUP_TEST=AccountTest
ENV APP=${APP}

RUN groupadd -g 10001 builder && useradd -u 10001 -g 10001 -m -d /home/builder builder \
    && mkdir /src /out && chown builder:builder /src /out
COPY --chown=10001:10001 targets/${APP} /work
COPY docker/build-app.sh /usr/local/bin/build-app
RUN chmod 755 /usr/local/bin/build-app

USER builder
WORKDIR /work
# Fetch everything a build and a test run need, including Surefire's JUnit provider, which is only
# resolved when tests are about to run (hence one small unit test that needs no database).
RUN mvn -B -q dependency:go-offline \
    && mvn -B -q package -DskipTests \
    && mvn -B -q test -Dtest=${WARMUP_TEST} \
    && rm -rf target src/main/java && mkdir -p src/main/java

# The sandbox runs with a read-only root filesystem; see build-app.sh for where things are written.
ENTRYPOINT []
CMD ["/usr/local/bin/build-app"]
