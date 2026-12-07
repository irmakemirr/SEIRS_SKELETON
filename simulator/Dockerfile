# The Compose file uses the repository root as the build context for the Gradle wrapper.
# ---- build ----
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace
COPY gradlew ./
COPY gradle gradle
COPY simulator/settings.gradle.kts simulator/build.gradle.kts ./
COPY simulator/src src
# Share the Gradle cache with the RBI image build.
RUN --mount=type=cache,id=radar-gradle,sharing=locked,target=/root/.gradle \
    chmod +x gradlew && ./gradlew --no-daemon \
      "-Dorg.gradle.jvmargs=-Xmx1g -XX:MaxMetaspaceSize=384m" \
      -Pkotlin.compiler.execution.strategy=in-process \
      bootJar -x test

# ---- runtime ----
FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app app
WORKDIR /app
COPY --from=build /workspace/build/libs/radar-simulator-*.jar app.jar
USER app
EXPOSE 3100
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
