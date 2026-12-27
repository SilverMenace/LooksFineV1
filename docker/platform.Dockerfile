# The platform: the web app (built here) served by the Spring Boot API. No Docker access, ever.
FROM node:24-alpine AS web-build
WORKDIR /web
COPY web/package.json web/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY web ./
RUN npm run build

FROM maven:3.10.3-eclipse-temurin-25 AS platform-build
WORKDIR /src
COPY pom.xml .
COPY habits/pom.xml habits/
COPY checker/pom.xml checker/
COPY judge/pom.xml judge/
COPY platform/pom.xml platform/
RUN mvn -B -q -pl habits,platform -am dependency:go-offline -DexcludeArtifactIds=habits || true
COPY habits habits
COPY platform platform
COPY --from=web-build /web/dist platform/src/main/resources/static
RUN mvn -B -q -pl habits,platform -am package -DskipTests

FROM eclipse-temurin:25-jre
RUN groupadd -g 10001 platform && useradd -u 10001 -g 10001 -M -s /usr/sbin/nologin platform
COPY --from=platform-build /src/platform/target/platform.jar /opt/looksfine/platform.jar
COPY targets/payments /opt/looksfine/target/payments
COPY targets/clinic /opt/looksfine/target/clinic
USER platform
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60", "-jar", "/opt/looksfine/platform.jar"]
