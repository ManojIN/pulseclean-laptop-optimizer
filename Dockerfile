# Stage 1: Build Spring Boot executable JAR with Gradle wrapper
FROM eclipse-temurin:17-jdk-jammy AS build
WORKDIR /app

COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon > /dev/null 2>&1 || true

COPY src ./src
RUN ./gradlew bootJar --no-daemon -x test

# Stage 2: Minimal JRE runtime image tuned for Render Free (512 MB RAM)
FROM eclipse-temurin:17-jre-jammy AS runtime
WORKDIR /app

RUN groupadd -r app && useradd -r -g app app
COPY --from=build /app/build/libs/laptop-optimizer-0.0.1-SNAPSHOT.jar app.jar
RUN chown app:app app.jar
USER app

ENV SPRING_PROFILES_ACTIVE=render
ENV JAVA_OPTS="-Xmx320m -XX:+UseSerialGC -Djava.security.egd=file:/dev/./urandom"
EXPOSE 8090

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -Dserver.address=0.0.0.0 -Dserver.port=${PORT:-8090} -jar app.jar"]
