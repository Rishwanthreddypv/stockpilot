FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
# Keep the wrapper runnable even when the build context comes from Windows.
RUN sed -i 's/\r$//' mvnw && sh ./mvnw --batch-mode --no-transfer-progress dependency:go-offline
COPY src/ src/
RUN sh ./mvnw --batch-mode --no-transfer-progress -DskipTests package

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S stockpilot && adduser -S -G stockpilot stockpilot
WORKDIR /app
COPY --from=build --chown=stockpilot:stockpilot /workspace/target/stockpilot-*.jar /app/stockpilot.jar
ENV PORT=8082
EXPOSE 8082
USER stockpilot
HEALTHCHECK --interval=15s --timeout=5s --start-period=45s --retries=4 \
    CMD wget -q -T 4 -O /dev/null "http://127.0.0.1:${PORT}/actuator/health" || exit 1
ENTRYPOINT ["java", "-jar", "/app/stockpilot.jar"]
