# Build the jar first:  ./mvnw -pl gateway package -DskipTests
# Then from backend/:   docker build -f gateway/Dockerfile -t mailpilot/gateway .

FROM eclipse-temurin:21-jre-alpine AS extract
WORKDIR /work
COPY gateway/target/gateway.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S -g 10001 mailpilot && adduser -S -u 10001 -G mailpilot mailpilot
WORKDIR /app
COPY --from=extract /work/extracted/dependencies/ ./
COPY --from=extract /work/extracted/spring-boot-loader/ ./
COPY --from=extract /work/extracted/snapshot-dependencies/ ./
COPY --from=extract /work/extracted/application/ ./
USER 10001
EXPOSE 9080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
