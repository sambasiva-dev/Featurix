# Featurix API image, used by docker-compose for local development and end-to-end tests.
#
# This is a development and test image. It is NOT a hardened production image: it has no
# TLS, no image scanning and no read-only root filesystem. Review it before any production use.
#
#   docker build -t featurix-api .

# ---- build ---------------------------------------------------------------------------------
FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY server server
# Tests run in the normal build and in CI; the image build only packages.
RUN ./mvnw -B -q -pl server/featurix-api -am -Dmaven.test.skip=true package

# ---- runtime -------------------------------------------------------------------------------
FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S featurix && adduser -S featurix -G featurix
WORKDIR /app
COPY --from=build /workspace/server/featurix-api/target/featurix-api-*.jar app.jar
USER featurix
EXPOSE 8080
# busybox wget ships with the alpine base image; the open health endpoint needs no token.
HEALTHCHECK --interval=5s --timeout=3s --start-period=30s --retries=12 \
  CMD wget -q -O - http://localhost:8080/actuator/health | grep -q '"status":"UP"' || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
