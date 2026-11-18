# RBI backend imajı.
#
# Build context: REPO KÖKÜ olmalı (Gradle wrapper ve kök build dosyaları kökte):
#   docker build -f rbi/Dockerfile -t seirs-rbi .
#
# Çalışma zamanı ortam değişkenleri:
#   SPRING_MONGODB_URI   (zorunlu) örn. mongodb://user:pass@mongo:27017/radar?authSource=radar
# Portlar:
#   8080/tcp  HTTP API (+ /actuator/health)
#   9000/tcp  radar mesaj girişi, her mesaj 4 byte big-endian uzunluk önekli
#   9001/udp  radar mesaj girişi, datagram başına bir mesaj
# Ek ayarlar (Spring property, env ile override edilebilir): radar.ingest.* -> RADAR_INGEST_TCP_PORT vb.

# ---- build ----
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
COPY rbi/build.gradle.kts rbi/
COPY rbi/src rbi/src
# /root/.gradle (Gradle dağıtımı + bağımlılıklar) "radar-gradle" adlı BuildKit cache mount'unda tutulur:
# Dockerfile/kaynak değişse bile tekrar indirilmez (BuildKit gerekir; Docker 20.10+ varsayılan).
# Docker VM belleği kısıtlı olabileceği için Kotlin ayrı daemon açmadan, sınırlı tek JVM'de derlenir.
# Testler imaj içinde koşmaz (Docker gerektirir); CI'da ayrıca ./gradlew :rbi:test çalıştırılmalı.
RUN --mount=type=cache,id=radar-gradle,sharing=locked,target=/root/.gradle \
    chmod +x gradlew && ./gradlew --no-daemon \
      "-Dorg.gradle.jvmargs=-Xmx1g -XX:MaxMetaspaceSize=384m" \
      -Pkotlin.compiler.execution.strategy=in-process \
      :rbi:bootJar -x test

# ---- runtime ----
FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app app
WORKDIR /app
COPY --from=build /workspace/rbi/build/libs/rbi-*.jar app.jar
USER app
EXPOSE 8080 9000/tcp 9001/udp
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
