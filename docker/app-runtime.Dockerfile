# Runs a built sample app. The judge mounts the jar as /app/app.jar; nothing else is added.
FROM eclipse-temurin:25-jre

RUN groupadd -g 10001 app && useradd -u 10001 -g 10001 -M -s /usr/sbin/nologin app \
    && mkdir /app && chown app:app /app
USER app
WORKDIR /app
CMD ["java", "-XX:MaxRAMPercentage=70", "-Djava.io.tmpdir=/tmp", "-jar", "/app/app.jar"]
